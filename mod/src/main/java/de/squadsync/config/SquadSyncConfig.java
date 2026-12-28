package de.squadsync.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;

/**
 * Persistent JSON configuration stored at config/squadsync.json.
 * Compatible with Gson 2.2.4 (bundled in Minecraft 1.8.9).
 */
public class SquadSyncConfig {

    public static final class HudConfigEntry {
        public float relX;
        public float relY;
        public float scale;
        public boolean enabled;

        public HudConfigEntry(float relX, float relY, float scale, boolean enabled) {
            this.relX = relX;
            this.relY = relY;
            this.scale = scale;
            this.enabled = enabled;
        }
    }

    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final File configFile;
    private final Map<String, HudConfigEntry> hudEntries = new HashMap<String, HudConfigEntry>();

    public SquadSyncConfig() {
        File mcDir = Minecraft.getMinecraft().mcDataDir;
        File configDir = new File(mcDir, "config");
        this.configFile = new File(configDir, "squadsync.json");
    }

    public HudConfigEntry getHudEntry(String id) {
        return hudEntries.get(id);
    }

    public void setHudEntry(String id, float relX, float relY, float scale, boolean enabled) {
        hudEntries.put(id, new HudConfigEntry(relX, relY, scale, enabled));
    }

    public synchronized void load() {
        hudEntries.clear();
        if (!configFile.exists()) {
            return;
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(configFile), UTF_8));
            JsonElement parsed = new JsonParser().parse(reader);
            if (!parsed.isJsonObject()) {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            if (!root.has("hud") || !root.get("hud").isJsonObject()) {
                return;
            }
            JsonObject hudObj = root.getAsJsonObject("hud");
            for (Map.Entry<String, JsonElement> entry : hudObj.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject obj = entry.getValue().getAsJsonObject();
                float relX = getFloat(obj, "relX", 0.02f);
                float relY = getFloat(obj, "relY", 0.2f);
                float scale = getFloat(obj, "scale", 1.0f);
                boolean enabled = getBoolean(obj, "enabled", true);
                hudEntries.put(entry.getKey(), new HudConfigEntry(relX, relY, scale, enabled));
            }
        } catch (Exception ignored) {
            // Leave defaults on missing/corrupt config.
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    public synchronized void save() {
        BufferedWriter writer = null;
        try {
            File parent = configFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            JsonObject root = new JsonObject();
            JsonObject hudObj = new JsonObject();
            for (Map.Entry<String, HudConfigEntry> entry : hudEntries.entrySet()) {
                HudConfigEntry value = entry.getValue();
                JsonObject obj = new JsonObject();
                obj.addProperty("relX", value.relX);
                obj.addProperty("relY", value.relY);
                obj.addProperty("scale", value.scale);
                obj.addProperty("enabled", value.enabled);
                hudObj.add(entry.getKey(), obj);
            }
            root.add("hud", hudObj);

            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(configFile), UTF_8));
            writer.write(GSON.toJson(root));
        } catch (Exception ignored) {
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static float getFloat(JsonObject obj, String key, float fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsFloat();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static boolean getBoolean(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
