package de.squadsync.network.packet;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Wire-level JSON packet envelope compatible with Gson 2.2.4 (bundled in MC 1.8.9).
 */
public class SquadPacket {

    private final PacketType type;
    private final String rawType;
    private final String sender;
    private final String senderUuid;
    private final long ts;
    private final JsonObject data;

    public SquadPacket(PacketType type, String rawType, String sender, String senderUuid, long ts, JsonObject data) {
        this.type = type;
        this.rawType = rawType;
        this.sender = sender;
        this.senderUuid = senderUuid;
        this.ts = ts;
        this.data = data != null ? data : new JsonObject();
    }

    public static SquadPacket create(PacketType type, JsonObject data) {
        return new SquadPacket(type, type.getWireName(), null, null, System.currentTimeMillis(), data);
    }

    public PacketType getType() {
        return type;
    }

    public String getRawType() {
        return rawType;
    }

    public String getSender() {
        return sender;
    }

    public String getSenderUuid() {
        return senderUuid;
    }

    public long getTs() {
        return ts;
    }

    public JsonObject getData() {
        return data;
    }

    public String getString(String key, String fallback) {
        JsonElement el = data.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return el.getAsString();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    public long getLong(String key, long fallback) {
        JsonElement el = data.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return el.getAsLong();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    public String toJsonString() {
        JsonObject root = new JsonObject();
        root.addProperty("type", rawType != null ? rawType : (type != null ? type.getWireName() : ""));
        if (sender != null && !sender.isEmpty()) {
            root.addProperty("sender", sender);
        }
        if (senderUuid != null && !senderUuid.isEmpty()) {
            root.addProperty("senderUuid", senderUuid);
        }
        root.addProperty("ts", ts);
        if (data != null) {
            root.add("data", data);
        }
        return root.toString();
    }

    public static SquadPacket fromJson(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        JsonElement element = new JsonParser().parse(raw);
        if (!element.isJsonObject()) {
            return null;
        }
        JsonObject obj = element.getAsJsonObject();
        if (!obj.has("type") || obj.get("type").isJsonNull()) {
            return null;
        }

        String rawType = obj.get("type").getAsString();
        PacketType type = PacketType.fromWireName(rawType);
        String sender = getOptionalString(obj, "sender");
        String senderUuid = getOptionalString(obj, "senderUuid");
        long ts = obj.has("ts") && obj.get("ts").isJsonPrimitive() ? obj.get("ts").getAsLong() : System.currentTimeMillis();
        JsonObject data = obj.has("data") && obj.get("data").isJsonObject() ? obj.get("data").getAsJsonObject() : new JsonObject();

        return new SquadPacket(type, rawType, sender, senderUuid, ts, data);
    }

    private static String getOptionalString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return null;
        }
        return el.getAsString();
    }
}
