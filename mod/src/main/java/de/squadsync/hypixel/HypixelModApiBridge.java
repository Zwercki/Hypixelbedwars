package de.squadsync.hypixel;

import de.squadsync.util.UuidUtil;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.network.play.server.S45PacketTitle;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Collision-free, zero-dependency bridge speaking the official Hypixel Mod API
 * plugin message protocol (hypixel:hello & hypixel:party_info v2 + v1 fallback).
 *
 * Uses a read-only ByteBuf.copy() in a Netty inbound listener so other mods
 * (including an installed HypixelModAPI mod) are never disturbed or crashed.
 */
public class HypixelModApiBridge {

    private static final String CHANNEL_HELLO = "hypixel:hello";
    private static final String CHANNEL_PARTY_INFO = "hypixel:party_info";
    private static final String PIPELINE_HANDLER_NAME = "squadsync_hypixel_listener";
    private static final int PARTY_INFO_PROTOCOL_VERSION = 2;
    private static final long REQUEST_COOLDOWN_MS = 2500L;
    private static final long FORCE_MIN_INTERVAL_MS = 1000L;
    private static final int MAX_PARTY_MEMBERS = 256;

    public interface Listener {
        void onHypixelConnected();
        void onServerDisconnected();
        void onPartyInfoReceived(PartyInfo info);
        void onPartyInfoError(int errorId);
    }

    public interface TitleListener {
        void onTitleReceived(String rawTitle);
    }

    private final Listener listener;
    private volatile TitleListener titleListener;
    private final HypixelChannelListener channelListener = new HypixelChannelListener();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "squadsync-hypixel-scheduler");
            t.setDaemon(true);
            return t;
        }
    });

    private volatile NetHandlerPlayClient netHandler;
    private volatile boolean onHypixel;
    private volatile long lastRequestMs;
    private volatile ScheduledFuture<?> deferredRequest;

    public HypixelModApiBridge(Listener listener) {
        this.listener = listener;
    }

    public void setTitleListener(TitleListener titleListener) {
        this.titleListener = titleListener;
    }

    public boolean isOnHypixel() {
        return onHypixel;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onServerConnect(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        if (event.handler instanceof NetHandlerPlayClient) {
            this.netHandler = (NetHandlerPlayClient) event.handler;
        }
        this.onHypixel = isHypixelServerAddress();

        try {
            ChannelPipeline pipeline = event.manager.channel().pipeline();
            if (pipeline.get(PIPELINE_HANDLER_NAME) == null) {
                if (pipeline.get("packet_handler") != null) {
                    pipeline.addBefore("packet_handler", PIPELINE_HANDLER_NAME, channelListener);
                } else {
                    pipeline.addLast(PIPELINE_HANDLER_NAME, channelListener);
                }
            }
        } catch (Exception ignored) {
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onServerDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        this.netHandler = null;
        this.onHypixel = false;
        cancelDeferredRequest();
        if (listener != null) {
            listener.onServerDisconnected();
        }
    }

    public void requestPartyInfo(long initialDelayMs, final boolean force) {
        if (!isOnHypixel() || netHandler == null) {
            return;
        }

        long now = System.currentTimeMillis();
        long minInterval = force ? FORCE_MIN_INTERVAL_MS : REQUEST_COOLDOWN_MS;
        long cooldownRemaining = Math.max(0L, (lastRequestMs + minInterval) - now);
        long delayMs = Math.max(initialDelayMs, cooldownRemaining);

        cancelDeferredRequest();

        if (delayMs <= 0L) {
            dispatchSendRequest();
            return;
        }

        deferredRequest = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                dispatchSendRequest();
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    public void shutdown() {
        cancelDeferredRequest();
        scheduler.shutdownNow();
    }

    private void cancelDeferredRequest() {
        ScheduledFuture<?> task = deferredRequest;
        if (task != null) {
            task.cancel(false);
            deferredRequest = null;
        }
    }

    private void dispatchSendRequest() {
        final Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        Runnable sendTask = new Runnable() {
            @Override
            public void run() {
                NetHandlerPlayClient handler = netHandler;
                if (!onHypixel || handler == null) {
                    return;
                }
                if (!handler.getNetworkManager().isChannelOpen()) {
                    return;
                }
                lastRequestMs = System.currentTimeMillis();
                PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
                buf.writeVarIntToBuffer(PARTY_INFO_PROTOCOL_VERSION);
                handler.addToSendQueue(new C17PacketCustomPayload(CHANNEL_PARTY_INFO, buf));
            }
        };
        if (mc.isCallingFromMinecraftThread()) {
            sendTask.run();
        } else {
            mc.addScheduledTask(sendTask);
        }
    }

    private void handlePayload(String channel, ByteBuf payloadCopy) {
        try {
            if (CHANNEL_HELLO.equals(channel)) {
                boolean wasOnHypixel = this.onHypixel;
                this.onHypixel = true;
                if (listener != null && !wasOnHypixel) {
                    listener.onHypixelConnected();
                } else if (listener != null) {
                    // Always notify on fresh hello packet even if IP matched already
                    listener.onHypixelConnected();
                }
                return;
            }

            if (CHANNEL_PARTY_INFO.equals(channel)) {
                PacketBuffer buf = new PacketBuffer(payloadCopy);
                if (!buf.isReadable()) {
                    return;
                }
                boolean success = buf.readBoolean();
                if (!success) {
                    int errorId = buf.isReadable() ? buf.readVarIntFromBuffer() : -1;
                    if (listener != null) {
                        listener.onPartyInfoError(errorId);
                    }
                    return;
                }
                PartyInfo info = decodePartyInfo(buf);
                if (info != null && listener != null) {
                    listener.onPartyInfoReceived(info);
                }
            }
        } catch (Exception ignored) {
            // Never crash the client on malformed or future protocol versions.
        } finally {
            payloadCopy.release();
        }
    }

    private static PartyInfo decodePartyInfo(PacketBuffer buf) {
        if (!buf.isReadable()) {
            return null;
        }
        int version = buf.readVarIntFromBuffer();
        if (!buf.isReadable()) {
            return null;
        }

        if (version == 2) {
            boolean inParty = buf.readBoolean();
            if (!inParty) {
                return PartyInfo.notInParty();
            }
            int count = buf.readVarIntFromBuffer();
            if (count < 0 || count > MAX_PARTY_MEMBERS) {
                return null;
            }
            Map<String, PartyInfo.PartyRole> members = new LinkedHashMap<String, PartyInfo.PartyRole>();
            String leaderUuid = null;
            for (int i = 0; i < count; i++) {
                UUID uuid = readUuid(buf);
                int roleId = buf.readVarIntFromBuffer();
                PartyInfo.PartyRole role = PartyInfo.PartyRole.fromId(roleId);
                String normUuid = UuidUtil.normalize(uuid);
                members.put(normUuid, role);
                if (role == PartyInfo.PartyRole.LEADER) {
                    leaderUuid = normUuid;
                }
            }
            return new PartyInfo(true, leaderUuid, members);
        }

        if (version == 1) {
            boolean inParty = buf.readBoolean();
            if (!inParty) {
                return PartyInfo.notInParty();
            }
            String leaderUuid = UuidUtil.normalize(readUuid(buf));
            int count = buf.readVarIntFromBuffer();
            if (count < 0 || count > MAX_PARTY_MEMBERS) {
                return null;
            }
            Map<String, PartyInfo.PartyRole> members = new LinkedHashMap<String, PartyInfo.PartyRole>();
            for (int i = 0; i < count; i++) {
                String normUuid = UuidUtil.normalize(readUuid(buf));
                PartyInfo.PartyRole role = normUuid.equals(leaderUuid)
                        ? PartyInfo.PartyRole.LEADER
                        : PartyInfo.PartyRole.MEMBER;
                members.put(normUuid, role);
            }
            return new PartyInfo(true, leaderUuid, members);
        }

        // Unsupported future version: ignore cleanly
        return null;
    }

    private static UUID readUuid(PacketBuffer buf) {
        return new UUID(buf.readLong(), buf.readLong());
    }

    private static boolean isHypixelServerAddress() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) {
                ServerData data = mc.getCurrentServerData();
                if (data != null && data.serverIP != null) {
                    String ip = data.serverIP.toLowerCase();
                    return ip.contains("hypixel.net");
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    @ChannelHandler.Sharable
    private final class HypixelChannelListener extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof S3FPacketCustomPayload) {
                S3FPacketCustomPayload packet = (S3FPacketCustomPayload) msg;
                final String channel = packet.getChannelName();
                if (CHANNEL_HELLO.equals(channel) || CHANNEL_PARTY_INFO.equals(channel)) {
                    PacketBuffer data = packet.getBufferData();
                    if (data != null) {
                        final ByteBuf copy = data.copy();
                        Minecraft mc = Minecraft.getMinecraft();
                        if (mc != null) {
                            mc.addScheduledTask(new Runnable() {
                                @Override
                                public void run() {
                                    handlePayload(channel, copy);
                                }
                            });
                        } else {
                            copy.release();
                        }
                    }
                }
            } else if (msg instanceof S45PacketTitle) {
                final TitleListener tl = titleListener;
                if (tl != null) {
                    S45PacketTitle titlePacket = (S45PacketTitle) msg;
                    if (titlePacket.getType() == S45PacketTitle.Type.TITLE && titlePacket.getMessage() != null) {
                        final String text = titlePacket.getMessage().getUnformattedText();
                        Minecraft mc = Minecraft.getMinecraft();
                        if (mc != null && text != null && !text.isEmpty()) {
                            mc.addScheduledTask(new Runnable() {
                                @Override
                                public void run() {
                                    tl.onTitleReceived(text);
                                }
                            });
                        }
                    }
                }
            }
            ctx.fireChannelRead(msg);
        }
    }
}
