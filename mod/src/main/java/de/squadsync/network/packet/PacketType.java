package de.squadsync.network.packet;

import java.util.HashMap;
import java.util.Map;

/**
 * Packet types supported by the SquadSync wire protocol.
 *
 * Phase 2 packets (e.g. PLAYER_POS, CHEST_UPDATE, BED_ALERT) can be added here
 * and registered in {@link PacketRegistry} without changing the transport layer.
 */
public enum PacketType {
    WELCOME("WELCOME"),
    MEMBER_JOIN("MEMBER_JOIN"),
    MEMBER_LEAVE("MEMBER_LEAVE"),
    ROOM_STATE_REQ("ROOM_STATE_REQ"),
    ROOM_STATE("ROOM_STATE"),
    PING("PING"),
    PONG("PONG"),
    ERROR("ERROR"),
    TEST_MESSAGE("TEST_MESSAGE"),
    PLAYER_STATUS("PLAYER_STATUS"),
    LANDMARK_SYNC("LANDMARK_SYNC");

    private static final Map<String, PacketType> BY_WIRE_NAME = new HashMap<String, PacketType>();

    static {
        for (PacketType type : values()) {
            BY_WIRE_NAME.put(type.wireName, type);
        }
    }

    private final String wireName;

    PacketType(String wireName) {
        this.wireName = wireName;
    }

    public String getWireName() {
        return wireName;
    }

    public static PacketType fromWireName(String raw) {
        if (raw == null) {
            return null;
        }
        return BY_WIRE_NAME.get(raw.trim().toUpperCase());
    }
}
