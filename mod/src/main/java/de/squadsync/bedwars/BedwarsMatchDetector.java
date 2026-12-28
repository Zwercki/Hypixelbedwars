package de.squadsync.bedwars;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

import java.util.Collection;

/**
 * Detects start/end of Hypixel Bedwars matches via sidebar scoreboard,
 * world changes, and system chat messages. Resets MapData on every match start.
 */
public class BedwarsMatchDetector {

    public interface MatchListener {
        void onMatchStart();
        void onMatchEnd();
    }

    private final MapData mapData;
    private final MatchListener listener;

    private volatile boolean inActiveMatch = false;
    private int tickCounter = 0;

    public BedwarsMatchDetector(MapData mapData, MatchListener listener) {
        this.mapData = mapData;
        this.listener = listener;
    }

    public boolean isInActiveMatch() {
        return inActiveMatch;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tickCounter++;
        if (tickCounter < 10) {
            return;
        }
        tickCounter = 0;

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) {
            if (inActiveMatch) {
                endMatch();
            }
            return;
        }

        Scoreboard scoreboard = mc.theWorld.getScoreboard();
        if (scoreboard == null) {
            return;
        }
        ScoreObjective sidebar = scoreboard.getObjectiveInDisplaySlot(1);
        if (sidebar == null || sidebar.getDisplayName() == null) {
            if (inActiveMatch) {
                endMatch();
            }
            return;
        }

        String title = stripColors(sidebar.getDisplayName()).toUpperCase();
        boolean isBedwarsBoard = title.contains("BED WARS") || title.contains("BEDWARS");
        if (!isBedwarsBoard) {
            if (inActiveMatch) {
                endMatch();
            }
            return;
        }

        boolean looksLikeLobby = false;
        boolean hasTeamLine = false;
        Collection<Score> scores = scoreboard.getSortedScores(sidebar);
        for (Score score : scores) {
            ScorePlayerTeam team = scoreboard.getPlayersTeam(score.getPlayerName());
            String lineRaw = ScorePlayerTeam.formatPlayerName(team, score.getPlayerName());
            String clean = stripColors(lineRaw).trim();
            String lower = clean.toLowerCase();

            if (lower.contains("waiting...")
                    || lower.contains("starting in")
                    || lower.contains("players:")
                    || lower.contains("coins:")
                    || lower.contains("level:")
                    || lower.contains("winstreak:")
                    || lower.contains("slumber")) {
                looksLikeLobby = true;
            }

            BedwarsTeamColor lineTeam = BedwarsTeamColor.fromScoreboardLine(clean);
            if (lineTeam != null) {
                hasTeamLine = true;
                if (clean.contains("YOU")) {
                    mapData.setOwnTeamColor(lineTeam);
                    // Own bed is destroyed if YOU line no longer has the checkmark symbol (✔ / \u2713)
                    boolean hasCheckmark = clean.contains("\u2713") || clean.contains("\u2714");
                    boolean hasCross = clean.contains("\u2717") || clean.contains("\u2718") || clean.contains("X");
                    if (!hasCheckmark && hasCross) {
                        mapData.setOwnBedDestroyed(true);
                    }
                }
            }
        }

        boolean shouldBeActive = hasTeamLine && !looksLikeLobby;
        if (shouldBeActive && !inActiveMatch) {
            startMatch(mc.thePlayer);
        } else if (!shouldBeActive && looksLikeLobby && inActiveMatch) {
            endMatch();
        }

        if (inActiveMatch) {
            if (!mapData.hasOwnBase()) {
                mapData.setOwnBase(mc.thePlayer.posX, mc.thePlayer.posZ);
            }
            if (mapData.getOwnTeamColor() == null) {
                BedwarsTeamColor fallbackColor = detectPlayerTeamColor(scoreboard, mc.thePlayer);
                if (fallbackColor != null) {
                    mapData.setOwnTeamColor(fallbackColor);
                }
            }
        }
    }

    @SubscribeEvent
    public void onChatReceived(ClientChatReceivedEvent event) {
        if (event.type != 0 || event.message == null) {
            return;
        }
        String clean = stripColors(event.message.getUnformattedText());
        if (clean == null || clean.isEmpty() || clean.contains(": ")) {
            return;
        }
        String lower = clean.toLowerCase();

        if (lower.contains("protect your bed and destroy the enemy beds")) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.thePlayer != null) {
                startMatch(mc.thePlayer);
            }
        } else if (inActiveMatch && (lower.contains("your bed was destroyed") || (lower.contains("bed destruction") && lower.contains("your bed")))) {
            mapData.setOwnBedDestroyed(true);
        }
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && event.entity != null && event.entity == mc.thePlayer && inActiveMatch) {
            endMatch();
        }
    }

    @SubscribeEvent
    public void onServerDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        if (inActiveMatch) {
            endMatch();
        }
    }

    private void startMatch(EntityPlayerSP player) {
        mapData.reset();
        inActiveMatch = true;
        if (player != null) {
            mapData.setOwnBase(player.posX, player.posZ);
        }
        if (listener != null) {
            listener.onMatchStart();
        }
    }

    private void endMatch() {
        inActiveMatch = false;
        mapData.reset();
        if (listener != null) {
            listener.onMatchEnd();
        }
    }

    public static BedwarsTeamColor detectPlayerTeamColor(Scoreboard scoreboard, net.minecraft.entity.player.EntityPlayer player) {
        if (player == null) {
            return null;
        }
        if (scoreboard != null) {
            ScorePlayerTeam team = scoreboard.getPlayersTeam(player.getName());
            if (team != null && team.getColorPrefix() != null) {
                BedwarsTeamColor fromPrefix = BedwarsTeamColor.fromTeamPrefix(team.getColorPrefix());
                if (fromPrefix != null) {
                    return fromPrefix;
                }
            }
        }
        // Fallback: leather chestplate/boots color
        for (int slot = 0; slot < 4; slot++) {
            ItemStack armor = player.inventory != null ? player.inventory.armorInventory[slot] : null;
            if (armor != null && armor.getItem() instanceof ItemArmor) {
                ItemArmor itemArmor = (ItemArmor) armor.getItem();
                if (itemArmor.getArmorMaterial() == ItemArmor.ArmorMaterial.LEATHER) {
                    BedwarsTeamColor fromArmor = BedwarsTeamColor.fromLeatherArmorColor(itemArmor.getColor(armor));
                    if (fromArmor != null) {
                        return fromArmor;
                    }
                }
            }
        }
        return null;
    }

    private static String stripColors(String raw) {
        if (raw == null) {
            return "";
        }
        String stripped = EnumChatFormatting.getTextWithoutFormattingCodes(raw);
        return stripped != null ? stripped : "";
    }
}
