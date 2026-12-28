package de.squadsync.util;

import java.util.UUID;

/**
 * Helpers for canonicalizing Minecraft UUIDs (32-char lowercase hex without dashes)
 * and generating deterministic Hypixel party room IDs.
 */
public final class UuidUtil {

    public static final String PARTY_ROOM_PREFIX = "party_";
    private static final int HEX_UUID_LENGTH = 32;

    private UuidUtil() {
    }

    public static String normalize(UUID uuid) {
        if (uuid == null) {
            return "";
        }
        return uuid.toString().replace("-", "").toLowerCase();
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replace("-", "").toLowerCase();
    }

    public static boolean isCanonicalHexUuid(String value) {
        if (value == null || value.length() != HEX_UUID_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    public static String toPartyRoomId(String normalizedLeaderUuid) {
        String norm = normalize(normalizedLeaderUuid);
        return PARTY_ROOM_PREFIX + norm;
    }

    public static boolean isPartyRoomId(String roomId) {
        if (roomId == null) {
            return false;
        }
        String lower = roomId.trim().toLowerCase();
        if (!lower.startsWith(PARTY_ROOM_PREFIX) || lower.length() != PARTY_ROOM_PREFIX.length() + HEX_UUID_LENGTH) {
            return false;
        }
        return isCanonicalHexUuid(lower.substring(PARTY_ROOM_PREFIX.length()));
    }

    public static String shortUuid(String normalizedUuid) {
        String norm = normalize(normalizedUuid);
        if (norm.length() <= 8) {
            return norm;
        }
        return norm.substring(0, 8) + "...";
    }
}
