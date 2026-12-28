package de.squadsync;

public final class SquadSyncConstants {

    public static final String MOD_ID = "squadsync";
    public static final String MOD_NAME = "SquadSync";
    public static final String MOD_VERSION = BuildInfo.VERSION;

    // Production Cloudflare Workers relay URL (zero-config for players).
    public static final String DEFAULT_SERVER_URL = "wss://bedwars-squad-sync.squad-sync-server.workers.dev";

    public static final String CHAT_PREFIX = "\u00A78[\u00A76SquadSync\u00A78]\u00A7r ";

    public static final int ROOM_CODE_LENGTH = 5;
    public static final String ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private SquadSyncConstants() {
    }
}
