package de.squadsync.hypixel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import de.squadsync.network.SquadMember;
import de.squadsync.network.SslHelper;
import de.squadsync.util.UuidUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.util.Session;

import javax.net.ssl.HttpsURLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Resolves canonical Minecraft UUIDs to player names using local session data,
 * active SquadSync ROOM_STATE entries, the Minecraft tab list, and (as a silent
 * background fallback) Mojang's sessionserver profile endpoint.
 */
public class PlayerNameResolver {

    private final ConcurrentHashMap<String, String> cache = new ConcurrentHashMap<String, String>();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "squadsync-name-lookup");
            t.setDaemon(true);
            return t;
        }
    });

    public void remember(String uuid, String name) {
        String norm = UuidUtil.normalize(uuid);
        if (!norm.isEmpty() && name != null && !name.trim().isEmpty()) {
            cache.put(norm, name.trim());
        }
    }

    public String resolveDisplayName(String canonicalUuid, Map<String, SquadMember> connectedByUuid) {
        String norm = UuidUtil.normalize(canonicalUuid);
        if (norm.isEmpty()) {
            return "Unbekannt";
        }

        // 1. Local player session
        String localName = resolveFromLocalSession(norm);
        if (localName != null) {
            cache.put(norm, localName);
            return localName;
        }

        // 2. Active SquadSync ROOM_STATE member
        if (connectedByUuid != null) {
            SquadMember connected = connectedByUuid.get(norm);
            if (connected != null && connected.getName() != null && !connected.getName().isEmpty()) {
                cache.put(norm, connected.getName());
                return connected.getName();
            }
        }

        // 3. Cached lookup
        String cached = cache.get(norm);
        if (cached != null) {
            return cached;
        }

        // 4. Active tab list
        String tabName = resolveFromTabList(norm);
        if (tabName != null) {
            cache.put(norm, tabName);
            return tabName;
        }

        // 5. Fallback short UUID
        return UuidUtil.shortUuid(norm);
    }

    public void prefetchMissing(Collection<String> uuids, Map<String, SquadMember> connectedByUuid) {
        if (uuids == null || uuids.isEmpty()) {
            return;
        }
        for (String raw : uuids) {
            final String norm = UuidUtil.normalize(raw);
            if (!UuidUtil.isCanonicalHexUuid(norm)) {
                continue;
            }
            if (cache.containsKey(norm)) {
                continue;
            }
            String localName = resolveFromLocalSession(norm);
            if (localName != null) {
                cache.put(norm, localName);
                continue;
            }
            if (connectedByUuid != null && connectedByUuid.containsKey(norm)) {
                cache.put(norm, connectedByUuid.get(norm).getName());
                continue;
            }
            String tabName = resolveFromTabList(norm);
            if (tabName != null) {
                cache.put(norm, tabName);
                continue;
            }
            if (inFlight.add(norm)) {
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            String fetched = fetchFromMojang(norm);
                            if (fetched != null && !fetched.isEmpty()) {
                                cache.put(norm, fetched);
                            }
                        } catch (Exception ignored) {
                            // Silent fallback: keep short UUID without spamming chat.
                        } finally {
                            inFlight.remove(norm);
                        }
                    }
                });
            }
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    private String resolveFromLocalSession(String normUuid) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSession() != null) {
                Session session = mc.getSession();
                String localUuid = UuidUtil.normalize(session.getPlayerID());
                if (normUuid.equals(localUuid) && session.getUsername() != null && !session.getUsername().isEmpty()) {
                    return session.getUsername();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String resolveFromTabList(String normUuid) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null || !mc.isCallingFromMinecraftThread()) {
                return null;
            }
            NetHandlerPlayClient handler = mc.getNetHandler();
            if (handler == null) {
                return null;
            }
            Collection<NetworkPlayerInfo> playerInfoMap = handler.getPlayerInfoMap();
            if (playerInfoMap == null) {
                return null;
            }
            for (NetworkPlayerInfo info : playerInfoMap) {
                GameProfile profile = info.getGameProfile();
                if (profile != null && profile.getId() != null) {
                    if (normUuid.equals(UuidUtil.normalize(profile.getId()))) {
                        if (profile.getName() != null && !profile.getName().isEmpty()) {
                            return profile.getName();
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String fetchFromMojang(String canonicalUuid) throws Exception {
        URL url = new URL("https://sessionserver.mojang.com/session/minecraft/profile/" + canonicalUuid);
        HttpsURLConnection conn = (HttpsURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(4000);
        conn.setSSLSocketFactory(SslHelper.getSocketFactory());
        try {
            int status = conn.getResponseCode();
            if (status != 200) {
                return null;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), Charset.forName("UTF-8")));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();

            JsonElement parsed = new JsonParser().parse(sb.toString());
            if (parsed.isJsonObject()) {
                JsonObject obj = parsed.getAsJsonObject();
                if (obj.has("name") && obj.get("name").isJsonPrimitive()) {
                    return obj.get("name").getAsString();
                }
            }
            return null;
        } finally {
            conn.disconnect();
        }
    }
}
