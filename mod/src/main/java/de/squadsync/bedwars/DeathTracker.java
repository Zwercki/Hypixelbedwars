package de.squadsync.bedwars;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tracks local death state, 5-second respawn countdown, respawn events,
 * and Final Kills (both local and teammates via Hypixel chat messages).
 */
public class DeathTracker {

    public enum LifeState {
        ALIVE,
        DEAD,
        FINAL_KILLED
    }

    public interface Listener {
        void onLocalLifeStateChanged(LifeState state, long respawnAtMs);
        void onTeammateFinalKilledByName(String playerName);
    }

    private static final Pattern RESPAWN_SECONDS_PATTERN = Pattern.compile("you will respawn in (\\d+) second", Pattern.CASE_INSENSITIVE);
    private static final long DEFAULT_RESPAWN_MS = 5000L;

    private final MapData mapData;
    private final BedwarsMatchDetector matchDetector;
    private final Listener listener;

    private volatile LifeState localState = LifeState.ALIVE;
    private volatile long localRespawnAtMs = 0L;

    public DeathTracker(MapData mapData, BedwarsMatchDetector matchDetector, Listener listener) {
        this.mapData = mapData;
        this.matchDetector = matchDetector;
        this.listener = listener;
    }

    public LifeState getLocalState() {
        return localState;
    }

    public long getLocalRespawnAtMs() {
        return localRespawnAtMs;
    }

    public void reset() {
        localState = LifeState.ALIVE;
        localRespawnAtMs = 0L;
    }

    public void onTitleReceived(String rawTitle) {
        if (!matchDetector.isInActiveMatch() || rawTitle == null) {
            return;
        }
        String clean = EnumChatFormatting.getTextWithoutFormattingCodes(rawTitle);
        if (clean == null) {
            return;
        }
        String upper = clean.toUpperCase();
        if (upper.contains("YOU DIED")) {
            if (mapData.isOwnBedDestroyed()) {
                setLocalState(LifeState.FINAL_KILLED, 0L);
            } else {
                long respawnAt = localState == LifeState.DEAD && localRespawnAtMs > System.currentTimeMillis()
                        ? localRespawnAtMs
                        : System.currentTimeMillis() + DEFAULT_RESPAWN_MS;
                setLocalState(LifeState.DEAD, respawnAt);
            }
        } else if (upper.contains("RESPAWNED")) {
            if (localState != LifeState.FINAL_KILLED) {
                setLocalState(LifeState.ALIVE, 0L);
            }
        }
    }

    @SubscribeEvent
    public void onChatReceived(ClientChatReceivedEvent event) {
        if (event.type != 0 || event.message == null || !matchDetector.isInActiveMatch()) {
            return;
        }
        String clean = EnumChatFormatting.getTextWithoutFormattingCodes(event.message.getUnformattedText());
        if (clean == null || clean.isEmpty() || clean.contains(": ")) {
            return;
        }
        String lower = clean.toLowerCase();

        // 1. Countdown message
        Matcher respawnMatcher = RESPAWN_SECONDS_PATTERN.matcher(clean);
        if (respawnMatcher.find()) {
            int seconds = 5;
            try {
                seconds = Math.max(1, Math.min(10, Integer.parseInt(respawnMatcher.group(1))));
            } catch (NumberFormatException ignored) {
            }
            if (localState != LifeState.FINAL_KILLED) {
                setLocalState(LifeState.DEAD, System.currentTimeMillis() + seconds * 1000L);
            }
            return;
        }

        // 2. Respawn message
        if (lower.contains("you have respawned")) {
            if (localState != LifeState.FINAL_KILLED) {
                setLocalState(LifeState.ALIVE, 0L);
            }
            return;
        }

        // 3. Final Kill message (victim is the first token in Hypixel kill messages)
        if (clean.contains("FINAL KILL!")) {
            String trimmed = clean.trim();
            int spaceIdx = trimmed.indexOf(' ');
            if (spaceIdx > 0) {
                String victim = trimmed.substring(0, spaceIdx);
                Minecraft mc = Minecraft.getMinecraft();
                String localName = (mc != null && mc.thePlayer != null) ? mc.thePlayer.getName() : "";
                if (victim.equalsIgnoreCase(localName)) {
                    setLocalState(LifeState.FINAL_KILLED, 0L);
                } else if (listener != null) {
                    listener.onTeammateFinalKilledByName(victim);
                }
            }
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !matchDetector.isInActiveMatch()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        boolean spectatorLike = player.capabilities != null && player.capabilities.allowFlying && player.isInvisible();
        long now = System.currentTimeMillis();

        if (localState == LifeState.ALIVE && spectatorLike) {
            if (mapData.isOwnBedDestroyed()) {
                setLocalState(LifeState.FINAL_KILLED, 0L);
            } else {
                setLocalState(LifeState.DEAD, now + DEFAULT_RESPAWN_MS);
            }
        } else if (localState == LifeState.DEAD) {
            if (!spectatorLike || now > localRespawnAtMs + 1500L) {
                setLocalState(LifeState.ALIVE, 0L);
            }
        }
    }

    private void setLocalState(LifeState newState, long respawnAtMs) {
        boolean changed = (this.localState != newState) || (Math.abs(this.localRespawnAtMs - respawnAtMs) > 600L);
        this.localState = newState;
        this.localRespawnAtMs = respawnAtMs;
        if (changed && listener != null) {
            listener.onLocalLifeStateChanged(newState, respawnAtMs);
        }
    }
}
