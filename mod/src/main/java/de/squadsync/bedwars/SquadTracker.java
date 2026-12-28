package de.squadsync.bedwars;

import com.google.gson.JsonObject;
import de.squadsync.network.SquadManager;
import de.squadsync.network.SquadMember;
import de.squadsync.network.packet.PacketHandler;
import de.squadsync.network.packet.PacketType;
import de.squadsync.network.packet.SquadPacket;
import de.squadsync.util.UuidUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Orchestrates Bedwars match detection, landmark scanning, death/final-kill tracking,
 * 250ms PLAYER_STATUS broadcasts, and LANDMARK_SYNC sharing across the squad.
 */
public class SquadTracker implements BedwarsMatchDetector.MatchListener, DeathTracker.Listener {

    private static final long STATUS_SEND_INTERVAL_MS = 250L;
    private static final int SCAN_INTERVAL_TICKS = 10;

    public static final class DisplayEntry {
        public final String name;
        public final String statusText;
        public final int statusColorArgb;
        public final int dotColorArgb;
        public final boolean strikethrough;

        public DisplayEntry(String name, String statusText, int statusColorArgb, int dotColorArgb, boolean strikethrough) {
            this.name = name;
            this.statusText = statusText;
            this.statusColorArgb = statusColorArgb;
            this.dotColorArgb = dotColorArgb;
            this.strikethrough = strikethrough;
        }
    }

    private static final class PlayerTrackState {
        String uuid;
        String name;
        double x;
        double z;
        boolean hasPos;
        DeathTracker.LifeState lifeState = DeathTracker.LifeState.ALIVE;
        long respawnAtMs;
        long lastUpdateMs;

        PlayerTrackState(String uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    private final SquadManager squadManager;
    private final MapData mapData = new MapData();
    private final BedwarsMatchDetector matchDetector;
    private final BedwarsScanner scanner;
    private final DeathTracker deathTracker;

    private final Map<String, PlayerTrackState> statesByUuid = new ConcurrentHashMap<String, PlayerTrackState>();
    private long lastStatusSendMs = 0L;
    private int scanTickCounter = 0;

    public SquadTracker(SquadManager squadManager) {
        this.squadManager = squadManager;
        this.matchDetector = new BedwarsMatchDetector(mapData, this);
        this.scanner = new BedwarsScanner(mapData);
        this.deathTracker = new DeathTracker(mapData, matchDetector, this);
        registerPacketHandlers();
    }

    public MapData getMapData() {
        return mapData;
    }

    public BedwarsMatchDetector getMatchDetector() {
        return matchDetector;
    }

    public DeathTracker getDeathTracker() {
        return deathTracker;
    }

    public boolean isInActiveMatch() {
        return matchDetector.isInActiveMatch();
    }

    private void registerPacketHandlers() {
        squadManager.getRegistry().register(PacketType.PLAYER_STATUS, new PacketHandler() {
            @Override
            public void handle(SquadPacket packet, SquadManager manager) {
                handlePlayerStatus(packet);
            }
        });

        squadManager.getRegistry().register(PacketType.LANDMARK_SYNC, new PacketHandler() {
            @Override
            public void handle(SquadPacket packet, SquadManager manager) {
                if (matchDetector.isInActiveMatch()) {
                    mapData.mergeFromSyncJson(packet.getData());
                }
            }
        });

        squadManager.getRegistry().register(PacketType.MEMBER_JOIN, new PacketHandler() {
            @Override
            public void handle(SquadPacket packet, SquadManager manager) {
                // Share already-learned map landmarks with newly joined/reconnected squadmates.
                if (matchDetector.isInActiveMatch() && manager.isConnected()) {
                    broadcastLandmarks();
                    sendLocalStatusNow();
                }
            }
        });

        squadManager.getRegistry().register(PacketType.ROOM_STATE, new PacketHandler() {
            @Override
            public void handle(SquadPacket packet, SquadManager manager) {
                pruneDisconnected(manager.getMembers());
            }
        });
    }

    @Override
    public void onMatchStart() {
        statesByUuid.clear();
        deathTracker.reset();
        lastStatusSendMs = 0L;
        scanTickCounter = 0;
        if (squadManager.isConnected()) {
            sendLocalStatusNow();
        }
    }

    @Override
    public void onMatchEnd() {
        statesByUuid.clear();
        deathTracker.reset();
    }

    @Override
    public void onLocalLifeStateChanged(DeathTracker.LifeState state, long respawnAtMs) {
        if (matchDetector.isInActiveMatch() && squadManager.isConnected()) {
            sendLocalStatusNow();
        }
    }

    @Override
    public void onTeammateFinalKilledByName(String playerName) {
        if (playerName == null || playerName.isEmpty()) {
            return;
        }
        for (PlayerTrackState state : statesByUuid.values()) {
            if (state.name != null && state.name.equalsIgnoreCase(playerName)) {
                state.lifeState = DeathTracker.LifeState.FINAL_KILLED;
                state.respawnAtMs = 0L;
                state.lastUpdateMs = System.currentTimeMillis();
                break;
            }
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!matchDetector.isInActiveMatch()) {
            return;
        }

        // 1. Periodic landmark scan (~500ms)
        scanTickCounter++;
        if (scanTickCounter >= SCAN_INTERVAL_TICKS) {
            scanTickCounter = 0;
            if (scanner.scan() && squadManager.isConnected()) {
                broadcastLandmarks();
            }
        }

        // 2. Send local PLAYER_STATUS every 250ms
        long now = System.currentTimeMillis();
        if (squadManager.isConnected() && (now - lastStatusSendMs) >= STATUS_SEND_INTERVAL_MS) {
            sendLocalStatusNow();
        }
    }

    public void broadcastLandmarks() {
        if (!squadManager.isConnected()) {
            return;
        }
        squadManager.sendPacket(PacketType.LANDMARK_SYNC, mapData.toSyncJson());
    }

    private void sendLocalStatusNow() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        long now = System.currentTimeMillis();
        lastStatusSendMs = now;

        DeathTracker.LifeState lifeState = deathTracker.getLocalState();
        long respawnMs = lifeState == DeathTracker.LifeState.DEAD
                ? Math.max(0L, deathTracker.getLocalRespawnAtMs() - now)
                : 0L;

        // Update local entry for instant HUD display
        String localUuid = UuidUtil.normalize(squadManager.getLocalPlayerUuid());
        String localName = squadManager.getLocalPlayerName();
        if (!localUuid.isEmpty()) {
            PlayerTrackState local = getOrCreateState(localUuid, localName);
            local.x = player.posX;
            local.z = player.posZ;
            local.hasPos = true;
            local.lifeState = lifeState;
            local.respawnAtMs = lifeState == DeathTracker.LifeState.DEAD ? (now + respawnMs) : 0L;
            local.lastUpdateMs = now;
        }

        JsonObject data = new JsonObject();
        data.addProperty("x", Math.round(player.posX * 10.0) / 10.0);
        data.addProperty("z", Math.round(player.posZ * 10.0) / 10.0);
        data.addProperty("state", lifeState.name());
        data.addProperty("respawnMs", respawnMs);

        squadManager.sendPacket(PacketType.PLAYER_STATUS, data);
    }

    private void handlePlayerStatus(SquadPacket packet) {
        String uuid = UuidUtil.normalize(packet.getSenderUuid());
        String name = packet.getSender() != null ? packet.getSender() : "Unbekannt";
        if (uuid.isEmpty()) {
            return;
        }

        PlayerTrackState state = getOrCreateState(uuid, name);
        state.name = name;
        state.lastUpdateMs = System.currentTimeMillis();

        JsonObject data = packet.getData();
        if (data.has("x") && data.has("z") && data.get("x").isJsonPrimitive() && data.get("z").isJsonPrimitive()) {
            try {
                state.x = data.get("x").getAsDouble();
                state.z = data.get("z").getAsDouble();
                state.hasPos = true;
            } catch (Exception ignored) {
            }
        }

        String rawState = packet.getString("state", "ALIVE");
        DeathTracker.LifeState incomingState = DeathTracker.LifeState.ALIVE;
        if ("DEAD".equalsIgnoreCase(rawState)) {
            incomingState = DeathTracker.LifeState.DEAD;
        } else if ("FINAL_KILLED".equalsIgnoreCase(rawState)) {
            incomingState = DeathTracker.LifeState.FINAL_KILLED;
        }

        // Preserve FINAL_KILLED permanently for the remainder of the match
        if (state.lifeState != DeathTracker.LifeState.FINAL_KILLED) {
            state.lifeState = incomingState;
            if (incomingState == DeathTracker.LifeState.DEAD) {
                long respawnMs = packet.getLong("respawnMs", 5000L);
                state.respawnAtMs = System.currentTimeMillis() + Math.max(0L, respawnMs);
            } else {
                state.respawnAtMs = 0L;
            }
        }
    }

    private void pruneDisconnected(List<SquadMember> connectedMembers) {
        Set<String> activeUuids = new HashSet<String>();
        for (SquadMember member : connectedMembers) {
            if (!member.getUuid().isEmpty()) {
                activeUuids.add(member.getUuid());
            }
        }
        String localUuid = UuidUtil.normalize(squadManager.getLocalPlayerUuid());
        if (!localUuid.isEmpty()) {
            activeUuids.add(localUuid);
        }
        statesByUuid.keySet().retainAll(activeUuids);
    }

    private PlayerTrackState getOrCreateState(String uuid, String name) {
        PlayerTrackState existing = statesByUuid.get(uuid);
        if (existing != null) {
            return existing;
        }
        PlayerTrackState created = new PlayerTrackState(uuid, name);
        PlayerTrackState raced = statesByUuid.putIfAbsent(uuid, created);
        return raced != null ? raced : created;
    }

    public List<DisplayEntry> getDisplayEntries() {
        List<DisplayEntry> entries = new ArrayList<DisplayEntry>();
        List<SquadMember> members = squadManager.getMembers();
        long now = System.currentTimeMillis();

        for (SquadMember member : members) {
            String uuid = member.getUuid();
            PlayerTrackState state = uuid.isEmpty() ? null : statesByUuid.get(uuid);

            if (state == null) {
                // Player connected in room, awaiting first position packet: show Base as fallback
                entries.add(new DisplayEntry(member.getName(), "Base", 0xFFAAAAAA, 0xFF55FF55, false));
                continue;
            }

            if (state.lifeState == DeathTracker.LifeState.FINAL_KILLED) {
                entries.add(new DisplayEntry(member.getName(), "Final Kill", 0xFFAA0000, 0xFFAA0000, true));
                continue;
            }

            if (state.lifeState == DeathTracker.LifeState.DEAD) {
                long remainingMs = Math.max(0L, state.respawnAtMs - now);
                int remainingSec = Math.max(1, (int) Math.ceil(remainingMs / 1000.0));
                entries.add(new DisplayEntry(member.getName(), "Tot (" + remainingSec + "s)", 0xFFFF5555, 0xFFFF5555, false));
                continue;
            }

            double px = state.hasPos ? state.x : mapData.getOwnBaseX();
            double pz = state.hasPos ? state.z : mapData.getOwnBaseZ();
            LocationResolver.ResolvedLocation loc = LocationResolver.resolve(px, pz, mapData);
            entries.add(new DisplayEntry(member.getName(), loc.label, loc.colorArgb, 0xFF55FF55, false));
        }

        return entries;
    }
}
