package de.squadsync.network;

import com.google.gson.JsonObject;
import de.squadsync.SquadSyncConstants;
import de.squadsync.hypixel.PartySyncController;
import de.squadsync.network.handlers.MemberPacketHandler;
import de.squadsync.network.handlers.PongPacketHandler;
import de.squadsync.network.handlers.TestMessagePacketHandler;
import de.squadsync.network.handlers.WelcomePacketHandler;
import de.squadsync.network.packet.PacketRegistry;
import de.squadsync.network.packet.PacketType;
import de.squadsync.network.packet.SquadPacket;
import de.squadsync.util.ChatUtil;
import de.squadsync.util.UuidUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

public class SquadManager {

    public enum ConnectionState {
        DISCONNECTED("Getrennt"),
        CONNECTING("Verbinde..."),
        CONNECTED("Verbunden"),
        RECONNECTING("Verbinde erneut...");

        private final String displayName;

        ConnectionState(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private static final int[] RECONNECT_BACKOFF_SECONDS = {2, 4, 8, 15, 30};
    private static final long KEEPALIVE_INTERVAL_SECONDS = 25L;
    private static final Pattern ROOM_CODE_PATTERN = Pattern.compile("^[A-Z0-9]{4,8}$");

    private static final SquadManager INSTANCE = new SquadManager();

    private final PacketRegistry registry = new PacketRegistry();
    private final SecureRandom random = new SecureRandom();
    private final AtomicLong generationCounter = new AtomicLong(0);
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "squadsync-net");
            t.setDaemon(true);
            return t;
        }
    });

    private volatile ConnectionState state = ConnectionState.DISCONNECTED;
    private volatile String serverUrl = SquadSyncConstants.DEFAULT_SERVER_URL;
    private volatile String roomCode = null;
    private volatile boolean autoPartyRoom = false;
    private volatile boolean pendingCreateNotification = false;
    private volatile boolean intentionalDisconnect = false;
    private volatile int reconnectAttempt = 0;
    private volatile List<SquadMember> members = Collections.emptyList();
    private volatile Map<String, SquadMember> membersByUuid = Collections.emptyMap();
    private volatile PartySyncController partySyncController = null;
    private volatile SquadWebSocketClient activeClient = null;
    private volatile ScheduledFuture<?> keepaliveTask = null;
    private volatile ScheduledFuture<?> reconnectTask = null;

    private SquadManager() {
        registerDefaultHandlers();
    }

    public static SquadManager getInstance() {
        return INSTANCE;
    }

    public void setPartySyncController(PartySyncController controller) {
        this.partySyncController = controller;
    }

    private void registerDefaultHandlers() {
        registry.register(PacketType.WELCOME, new WelcomePacketHandler());
        MemberPacketHandler memberHandler = new MemberPacketHandler();
        registry.register(PacketType.MEMBER_JOIN, memberHandler);
        registry.register(PacketType.MEMBER_LEAVE, memberHandler);
        registry.register(PacketType.ROOM_STATE, memberHandler);
        registry.register(PacketType.PONG, new PongPacketHandler());
        registry.register(PacketType.TEST_MESSAGE, new TestMessagePacketHandler());
        registry.register(PacketType.ERROR, new de.squadsync.network.packet.PacketHandler() {
            @Override
            public void handle(SquadPacket packet, SquadManager manager) {
                ChatUtil.sendError("Server-Fehler: " + packet.getString("message", packet.getString("code", "Unbekannt")));
            }
        });
    }

    public PacketRegistry getRegistry() {
        return registry;
    }

    public ConnectionState getState() {
        return state;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public String getRoomCode() {
        return roomCode;
    }

    public boolean isAutoPartyRoom() {
        return autoPartyRoom;
    }

    public List<SquadMember> getMembers() {
        return members;
    }

    public Map<String, SquadMember> getConnectedMembersByUuid() {
        return membersByUuid;
    }

    public boolean consumePendingCreateNotification() {
        boolean value = pendingCreateNotification;
        pendingCreateNotification = false;
        return value;
    }

    public void updateMembers(List<SquadMember> newMembers) {
        if (newMembers == null || newMembers.isEmpty()) {
            this.members = Collections.emptyList();
            this.membersByUuid = Collections.emptyMap();
            return;
        }
        List<SquadMember> copy = new ArrayList<SquadMember>(newMembers);
        Map<String, SquadMember> byUuid = new LinkedHashMap<String, SquadMember>();
        for (SquadMember member : copy) {
            if (member.getUuid() != null && !member.getUuid().isEmpty()) {
                byUuid.put(member.getUuid(), member);
            }
        }
        this.members = Collections.unmodifiableList(copy);
        this.membersByUuid = Collections.unmodifiableMap(byUuid);
    }

    public void notifyRoomStateUpdated(String room, List<SquadMember> updatedMembers) {
        PartySyncController controller = this.partySyncController;
        if (controller != null) {
            controller.onRoomStateUpdated(room, updatedMembers);
        }
    }

    public String createRoom() {
        String code = generateRoomCode();
        ChatUtil.sendInfo("Erstelle Raum " + code + "...");
        connectToRoom(code, true, false);
        return code;
    }

    public boolean joinRoom(String rawCode) {
        if (rawCode == null) {
            ChatUtil.sendError("Bitte gib einen Raum-Code an: /squad join <code>");
            return false;
        }
        String normalized = rawCode.trim().toUpperCase();
        if (!ROOM_CODE_PATTERN.matcher(normalized).matches()) {
            ChatUtil.sendError("Ung\u00FCltiger Raum-Code (4-8 Buchstaben/Zahlen).");
            return false;
        }
        ChatUtil.sendInfo("Verbinde mit Raum " + normalized + "...");
        connectToRoom(normalized, false, false);
        return true;
    }

    public void joinAutoPartyRoom(String partyRoomId) {
        if (!UuidUtil.isPartyRoomId(partyRoomId)) {
            return;
        }
        connectToRoom(partyRoomId.trim().toLowerCase(), false, true);
    }

    public void leaveRoom() {
        if (state == ConnectionState.DISCONNECTED && roomCode == null) {
            ChatUtil.sendInfo("Du bist in keinem Squad-Raum.");
            return;
        }
        disconnectInternal(true);
    }

    public void leaveRoomSilent() {
        if (state == ConnectionState.DISCONNECTED && roomCode == null) {
            return;
        }
        disconnectInternal(false);
    }

    private void disconnectInternal(final boolean notifyChat) {
        intentionalDisconnect = true;
        pendingCreateNotification = false;
        reconnectAttempt = 0;
        cancelScheduledTasks();

        final long nextGen = generationCounter.incrementAndGet();
        final SquadWebSocketClient oldClient = activeClient;
        activeClient = null;
        roomCode = null;
        autoPartyRoom = false;
        members = Collections.emptyList();
        membersByUuid = Collections.emptyMap();
        state = ConnectionState.DISCONNECTED;

        executor.execute(new Runnable() {
            @Override
            public void run() {
                closeQuietly(oldClient);
                if (notifyChat && generationCounter.get() == nextGen) {
                    ChatUtil.sendInfo("Verbindung zum Squad-Raum getrennt.");
                }
            }
        });
    }

    public void sendPing() {
        if (!isConnected()) {
            ChatUtil.sendError("Nicht verbunden. Nutze /squad sync, /squad create oder /squad join <code>.");
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("clientTime", System.currentTimeMillis());
        sendPacket(PacketType.PING, data);
    }

    public void sendTestMessage(String message) {
        if (!isConnected()) {
            ChatUtil.sendError("Nicht verbunden. Nutze /squad sync, /squad create oder /squad join <code>.");
            return;
        }
        if (message == null || message.trim().isEmpty()) {
            ChatUtil.sendError("Bitte gib eine Nachricht an: /squad test <nachricht>");
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("message", message.trim());
        if (sendPacket(PacketType.TEST_MESSAGE, data)) {
            ChatUtil.sendSquadMessage(getLocalPlayerName() + " (du)", message.trim());
        }
    }

    public boolean sendPacket(PacketType type, JsonObject data) {
        if (type == null) {
            return false;
        }
        return sendRaw(SquadPacket.create(type, data).toJsonString());
    }

    public boolean sendRaw(final String payload) {
        final SquadWebSocketClient client = activeClient;
        if (client == null || !client.isOpen()) {
            return false;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (client.isOpen()) {
                        client.send(payload);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });
        return true;
    }

    public boolean isConnected() {
        SquadWebSocketClient client = activeClient;
        return state == ConnectionState.CONNECTED && client != null && client.isOpen();
    }

    public void shutdown() {
        intentionalDisconnect = true;
        cancelScheduledTasks();
        generationCounter.incrementAndGet();
        closeQuietly(activeClient);
        activeClient = null;
        executor.shutdownNow();
    }

    private void connectToRoom(final String code, final boolean isCreate, final boolean isAutoParty) {
        intentionalDisconnect = false;
        cancelScheduledTasks();
        this.roomCode = code;
        this.autoPartyRoom = isAutoParty;
        this.pendingCreateNotification = isCreate;
        this.reconnectAttempt = 0;
        this.members = Collections.emptyList();
        this.membersByUuid = Collections.emptyMap();
        this.state = ConnectionState.CONNECTING;

        final long gen = generationCounter.incrementAndGet();
        final SquadWebSocketClient oldClient = activeClient;
        activeClient = null;

        executor.execute(new Runnable() {
            @Override
            public void run() {
                closeQuietly(oldClient);
                openSocket(gen, code);
            }
        });
    }

    private void openSocket(long gen, String code) {
        if (gen != generationCounter.get() || intentionalDisconnect) {
            return;
        }
        try {
            String base = serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl;
            String player = urlEncode(getLocalPlayerName());
            String uuid = urlEncode(UuidUtil.normalize(getLocalPlayerUuid()));
            URI uri = URI.create(base + "/room/" + code + "?player=" + player + "&uuid=" + uuid);

            SquadWebSocketClient client = new SquadWebSocketClient(uri, this, gen);
            activeClient = client;
            client.connect();
        } catch (Exception e) {
            if (gen == generationCounter.get()) {
                if (!autoPartyRoom) {
                    ChatUtil.sendError("Verbindungsfehler: " + e.getMessage());
                }
                scheduleReconnect(gen, code);
            }
        }
    }

    void handleOpen(long gen) {
        if (gen != generationCounter.get()) {
            return;
        }
        state = ConnectionState.CONNECTED;
        reconnectAttempt = 0;
        startKeepalive(gen);
    }

    void handleMessage(long gen, String raw) {
        if (gen != generationCounter.get() || raw == null) {
            return;
        }
        if ("pong".equals(raw)) {
            return;
        }
        final SquadPacket packet;
        try {
            packet = SquadPacket.fromJson(raw);
        } catch (Exception e) {
            return;
        }
        if (packet == null || packet.getType() == null) {
            return;
        }

        final SquadManager self = this;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && !mc.isCallingFromMinecraftThread()) {
            mc.addScheduledTask(new Runnable() {
                @Override
                public void run() {
                    registry.dispatch(packet, self);
                }
            });
        } else {
            registry.dispatch(packet, self);
        }
    }

    void handleClose(long gen, int code, String reason, boolean remote) {
        if (gen != generationCounter.get()) {
            return;
        }
        stopKeepalive();
        activeClient = null;
        if (intentionalDisconnect) {
            state = ConnectionState.DISCONNECTED;
            return;
        }
        String currentRoom = this.roomCode;
        if (currentRoom != null) {
            scheduleReconnect(gen, currentRoom);
        } else {
            state = ConnectionState.DISCONNECTED;
        }
    }

    void handleError(long gen, Exception ex) {
        if (gen != generationCounter.get() || intentionalDisconnect) {
            return;
        }
        if (!autoPartyRoom && reconnectAttempt == 0 && ex != null && ex.getMessage() != null) {
            ChatUtil.sendError("Netzwerkfehler: " + ex.getMessage());
        }
    }

    private void scheduleReconnect(final long expectedGen, final String targetRoom) {
        if (intentionalDisconnect || expectedGen != generationCounter.get()) {
            return;
        }
        stopReconnect();
        int idx = Math.min(reconnectAttempt, RECONNECT_BACKOFF_SECONDS.length - 1);
        int delaySeconds = RECONNECT_BACKOFF_SECONDS[idx];
        reconnectAttempt++;
        state = ConnectionState.RECONNECTING;

        if (!autoPartyRoom && reconnectAttempt == 1) {
            ChatUtil.sendInfo("Verbindung verloren. Neuer Versuch in " + delaySeconds + "s...");
        }

        reconnectTask = executor.schedule(new Runnable() {
            @Override
            public void run() {
                if (intentionalDisconnect || expectedGen != generationCounter.get()) {
                    return;
                }
                long nextGen = generationCounter.incrementAndGet();
                openSocket(nextGen, targetRoom);
            }
        }, delaySeconds, TimeUnit.SECONDS);
    }

    private void startKeepalive(final long expectedGen) {
        stopKeepalive();
        keepaliveTask = executor.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                if (expectedGen != generationCounter.get() || intentionalDisconnect) {
                    return;
                }
                SquadWebSocketClient client = activeClient;
                if (client != null && client.isOpen()) {
                    try {
                        client.send("ping");
                    } catch (Exception ignored) {
                    }
                }
            }
        }, KEEPALIVE_INTERVAL_SECONDS, KEEPALIVE_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void cancelScheduledTasks() {
        stopKeepalive();
        stopReconnect();
    }

    private void stopKeepalive() {
        ScheduledFuture<?> task = keepaliveTask;
        if (task != null) {
            task.cancel(false);
            keepaliveTask = null;
        }
    }

    private void stopReconnect() {
        ScheduledFuture<?> task = reconnectTask;
        if (task != null) {
            task.cancel(false);
            reconnectTask = null;
        }
    }

    private void closeQuietly(SquadWebSocketClient client) {
        if (client == null) {
            return;
        }
        try {
            client.close();
        } catch (Exception ignored) {
        }
    }

    private String generateRoomCode() {
        StringBuilder sb = new StringBuilder(SquadSyncConstants.ROOM_CODE_LENGTH);
        String alphabet = SquadSyncConstants.ROOM_CODE_ALPHABET;
        for (int i = 0; i < SquadSyncConstants.ROOM_CODE_LENGTH; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    public String getLocalPlayerName() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSession() != null) {
                Session session = mc.getSession();
                if (session.getUsername() != null && !session.getUsername().isEmpty()) {
                    return session.getUsername();
                }
            }
        } catch (Exception ignored) {
        }
        return "Player";
    }

    public String getLocalPlayerUuid() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSession() != null) {
                String playerId = mc.getSession().getPlayerID();
                if (playerId != null && !playerId.isEmpty()) {
                    return playerId;
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static String urlEncode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return value == null ? "" : value;
        }
    }
}
