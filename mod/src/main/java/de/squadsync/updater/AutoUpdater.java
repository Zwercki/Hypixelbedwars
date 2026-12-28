package de.squadsync.updater;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.squadsync.SquadSyncConstants;
import de.squadsync.SquadSyncMod;
import de.squadsync.network.SslHelper;
import de.squadsync.util.ChatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import javax.net.ssl.HttpsURLConnection;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

/**
 * Checks GitHub Releases asynchronously on startup, shows a clickable update prompt
 * once in-game, and performs safe self-updates with detached post-exit JAR cleanup.
 */
public class AutoUpdater {

    private static final String LATEST_API_URL = "https://api.github.com/repos/Zwercki/Hypixelbedwars/releases/latest";
    private static final String RELEASES_FALLBACK_URL = "https://github.com/Zwercki/Hypixelbedwars/releases/latest";
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final int MAX_REDIRECTS = 6;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private final ExecutorService executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "squadsync-updater");
            t.setDaemon(true);
            return t;
        }
    });

    private final AtomicBoolean updateInProgress = new AtomicBoolean(false);
    private final AtomicBoolean notificationShown = new AtomicBoolean(false);

    private volatile UpdateInfo availableUpdate = null;
    private volatile boolean updateReadyForRestart = false;
    private volatile File pendingOldJarToDelete = null;

    public void checkForUpdatesAsync() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    UpdateInfo latest = fetchLatestRelease();
                    if (latest != null && VersionComparator.isNewer(latest.getTagName(), SquadSyncConstants.MOD_VERSION)) {
                        availableUpdate = latest;
                    }
                } catch (Exception ignored) {
                    // Silent on startup check (no offline spam or startup delay).
                }
            }
        });
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || event.entity == null || event.entity != mc.thePlayer) {
            return;
        }
        UpdateInfo info = this.availableUpdate;
        if (info == null || updateReadyForRestart) {
            return;
        }
        if (notificationShown.compareAndSet(false, true)) {
            sendUpdateNotification(info);
        }
    }

    public void startSelfUpdate() {
        if (updateReadyForRestart) {
            ChatUtil.sendSuccess("Update wurde bereits heruntergeladen! Starte Minecraft neu, um es zu aktivieren.");
            return;
        }
        if (!updateInProgress.compareAndSet(false, true)) {
            ChatUtil.sendInfo("Ein Update wird bereits heruntergeladen...");
            return;
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                File partFile = null;
                String releaseUrl = RELEASES_FALLBACK_URL;
                try {
                    UpdateInfo info = availableUpdate;
                    if (info == null) {
                        ChatUtil.sendInfo("Pr\u00FCfe GitHub auf neue Version...");
                        info = fetchLatestRelease();
                        if (info == null || !VersionComparator.isNewer(info.getTagName(), SquadSyncConstants.MOD_VERSION)) {
                            ChatUtil.sendSuccess("Du nutzt bereits die neueste Version (v" + SquadSyncConstants.MOD_VERSION + ").");
                            return;
                        }
                        availableUpdate = info;
                    }

                    releaseUrl = info.getReleaseUrl() != null ? info.getReleaseUrl() : RELEASES_FALLBACK_URL;
                    if (info.getDownloadUrl() == null || info.getAssetName() == null) {
                        sendUpdateError("Im Release wurde keine .jar-Datei gefunden.", releaseUrl);
                        return;
                    }

                    ChatUtil.sendInfo("Lade Update " + info.getTagName() + " herunter...");

                    File currentJar = resolveCurrentModJar();
                    File modsDir = resolveModsDirectory(currentJar);
                    if (!modsDir.exists() && !modsDir.mkdirs()) {
                        sendUpdateError("Konnte den mods-Ordner nicht erstellen.", releaseUrl);
                        return;
                    }

                    String safeAssetName = new File(info.getAssetName()).getName();
                    File targetFile = new File(modsDir, safeAssetName);
                    partFile = new File(modsDir, safeAssetName + ".part");

                    downloadWithRedirects(info.getDownloadUrl(), partFile);

                    if (!isValidModJar(partFile)) {
                        safeDelete(partFile);
                        sendUpdateError("Heruntergeladene Datei ist keine g\u00FCltige Mod-JAR.", releaseUrl);
                        return;
                    }

                    Files.move(partFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    partFile = null;

                    if (currentJar != null
                            && currentJar.exists()
                            && currentJar.isFile()
                            && currentJar.getName().toLowerCase().endsWith(".jar")
                            && !currentJar.getCanonicalFile().equals(targetFile.getCanonicalFile())) {
                        pendingOldJarToDelete = currentJar;
                    }

                    updateReadyForRestart = true;
                    ChatUtil.sendRaw(new ChatComponentText(
                            EnumChatFormatting.DARK_GRAY + "["
                                    + EnumChatFormatting.AQUA + "Squad"
                                    + EnumChatFormatting.DARK_GRAY + "] "
                                    + EnumChatFormatting.GREEN + "Update auf "
                                    + EnumChatFormatting.GOLD + info.getTagName()
                                    + EnumChatFormatting.GREEN + " bereit! Starte Minecraft neu, um die neue Version zu nutzen."
                    ));
                } catch (Exception e) {
                    if (partFile != null) {
                        safeDelete(partFile);
                    }
                    String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    sendUpdateError("Update fehlgeschlagen: " + msg, releaseUrl);
                } finally {
                    updateInProgress.set(false);
                }
            }
        });
    }

    public void onJvmShutdown() {
        executor.shutdownNow();
        File oldJar = this.pendingOldJarToDelete;
        if (oldJar == null) {
            return;
        }
        try {
            String path = oldJar.getAbsolutePath();
            String os = System.getProperty("os.name", "").toLowerCase();
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("cmd", "/c", "ping 127.0.0.1 -n 3 > nul & del /f /q \"" + path + "\"");
            } else {
                String escaped = path.replace("'", "'\\''");
                pb = new ProcessBuilder("sh", "-c", "sleep 2 && rm -f '" + escaped + "'");
            }
            pb.start();
        } catch (Exception ignored) {
        }
    }

    private UpdateInfo fetchLatestRelease() throws Exception {
        HttpURLConnection conn = openConnectionWithSsl(LATEST_API_URL);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            int status = conn.getResponseCode();
            if (status != 200) {
                return null;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();

            JsonElement parsed = new JsonParser().parse(sb.toString());
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has("draft") && obj.get("draft").isJsonPrimitive() && obj.get("draft").getAsBoolean()) {
                return null;
            }

            String tagName = getString(obj, "tag_name", null);
            if (tagName == null || tagName.trim().isEmpty()) {
                return null;
            }
            String releaseUrl = getString(obj, "html_url", RELEASES_FALLBACK_URL);

            String assetName = null;
            String downloadUrl = null;
            if (obj.has("assets") && obj.get("assets").isJsonArray()) {
                JsonArray assets = obj.getAsJsonArray("assets");
                for (JsonElement el : assets) {
                    if (!el.isJsonObject()) {
                        continue;
                    }
                    JsonObject asset = el.getAsJsonObject();
                    String name = getString(asset, "name", "");
                    String url = getString(asset, "browser_download_url", "");
                    if (!name.toLowerCase().endsWith(".jar") || url.isEmpty()) {
                        continue;
                    }
                    if (name.toLowerCase().startsWith("squadsync-")) {
                        assetName = name;
                        downloadUrl = url;
                        break;
                    }
                    if (assetName == null) {
                        assetName = name;
                        downloadUrl = url;
                    }
                }
            }

            return new UpdateInfo(tagName, VersionComparator.clean(tagName), releaseUrl, assetName, downloadUrl);
        } finally {
            conn.disconnect();
        }
    }

    private void downloadWithRedirects(String initialUrl, File outFile) throws Exception {
        String currentUrl = initialUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection conn = openConnectionWithSsl(currentUrl);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            try {
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.isEmpty()) {
                        throw new IllegalStateException("Redirect ohne Location-Header (HTTP " + code + ")");
                    }
                    currentUrl = new URL(new URL(currentUrl), location).toString();
                    continue;
                }
                if (code != 200) {
                    throw new IllegalStateException("Download-Fehler (HTTP " + code + ")");
                }

                BufferedInputStream in = new BufferedInputStream(conn.getInputStream());
                BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile));
                try {
                    byte[] buf = new byte[8192];
                    int read;
                    while ((read = in.read(buf)) != -1) {
                        out.write(buf, 0, read);
                    }
                    out.flush();
                } finally {
                    out.close();
                    in.close();
                }
                return;
            } finally {
                conn.disconnect();
            }
        }
        throw new IllegalStateException("Zu viele Redirects beim Download");
    }

    private static HttpURLConnection openConnectionWithSsl(String urlStr) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        if (conn instanceof HttpsURLConnection) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(SslHelper.getSocketFactory());
        }
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", "SquadSync/" + SquadSyncConstants.MOD_VERSION);
        return conn;
    }

    private static boolean isValidModJar(File file) {
        if (file == null || !file.exists() || file.length() < 1024L) {
            return false;
        }
        ZipFile zip = null;
        try {
            zip = new ZipFile(file);
            return zip.getEntry("mcmod.info") != null;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (zip != null) {
                try {
                    zip.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static File resolveCurrentModJar() {
        try {
            URL location = SquadSyncMod.class.getProtectionDomain().getCodeSource().getLocation();
            if (location == null) {
                return null;
            }
            String raw = location.toString();
            if (raw.startsWith("jar:")) {
                int bang = raw.indexOf("!/");
                if (bang > 4) {
                    raw = raw.substring(4, bang);
                }
            }
            URI uri = new URI(raw);
            File file = new File(uri);
            if (file.isFile() && file.getName().toLowerCase().endsWith(".jar")) {
                return file;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static File resolveModsDirectory(File currentJar) {
        if (currentJar != null && currentJar.getParentFile() != null) {
            return currentJar.getParentFile();
        }
        return new File(Minecraft.getMinecraft().mcDataDir, "mods");
    }

    private static void sendUpdateNotification(UpdateInfo info) {
        IChatComponent line1 = new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "["
                        + EnumChatFormatting.AQUA + "SquadSync"
                        + EnumChatFormatting.DARK_GRAY + "] "
                        + EnumChatFormatting.GREEN + "Update verf\u00FCgbar: "
                        + EnumChatFormatting.GRAY + "v" + SquadSyncConstants.MOD_VERSION
                        + EnumChatFormatting.DARK_GRAY + " -> "
                        + EnumChatFormatting.GOLD + "" + EnumChatFormatting.BOLD + info.getTagName()
        );

        IChatComponent updateBtn = new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "[" + EnumChatFormatting.GREEN + "Jetzt automatisch updaten" + EnumChatFormatting.DARK_GRAY + "]"
        );
        updateBtn.setChatStyle(new ChatStyle()
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/squad update"))
                .setChatHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText(EnumChatFormatting.GREEN + "L\u00E4dt " + info.getTagName() + " automatisch herunter")
                )));

        IChatComponent githubBtn = new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "[" + EnumChatFormatting.AQUA + "Auf GitHub \u00F6ffnen" + EnumChatFormatting.DARK_GRAY + "]"
        );
        githubBtn.setChatStyle(new ChatStyle()
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, info.getReleaseUrl()))
                .setChatHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText(EnumChatFormatting.GRAY + info.getReleaseUrl())
                )));

        IChatComponent line2 = new ChatComponentText("  ");
        line2.appendSibling(updateBtn);
        line2.appendSibling(new ChatComponentText("  "));
        line2.appendSibling(githubBtn);

        ChatUtil.sendRaw(line1);
        ChatUtil.sendRaw(line2);
    }

    private static void sendUpdateError(String message, String releaseUrl) {
        ChatUtil.sendError(message);
        IChatComponent link = new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "[" + EnumChatFormatting.AQUA + "Auf GitHub \u00F6ffnen" + EnumChatFormatting.DARK_GRAY + "]"
        );
        link.setChatStyle(new ChatStyle()
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, releaseUrl))
                .setChatHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText(EnumChatFormatting.GRAY + releaseUrl)
                )));
        IChatComponent row = new ChatComponentText(SquadSyncConstants.CHAT_PREFIX + EnumChatFormatting.GRAY + "Manueller Download: ");
        row.appendSibling(link);
        ChatUtil.sendRaw(row);
    }

    private static void safeDelete(File file) {
        try {
            if (file != null && file.exists()) {
                file.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsString();
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
