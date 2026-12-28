package de.squadsync.bedwars;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.EnumChatFormatting;

import java.util.List;

/**
 * Periodically scans entities in render distance to discover Emerald spawners,
 * Diamond spawners, Enemy bases (ITEM SHOP / UPGRADES NPCs), and enemy team colors.
 */
public class BedwarsScanner {

    private final MapData mapData;

    public BedwarsScanner(MapData mapData) {
        this.mapData = mapData;
    }

    /**
     * Scans loaded entities in the current world and returns true if any new
     * landmark or enemy base color was learned.
     */
    public boolean scan() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) {
            return false;
        }

        boolean changed = false;
        Scoreboard scoreboard = mc.theWorld.getScoreboard();
        List<Entity> entities = mc.theWorld.loadedEntityList;
        if (entities == null) {
            return false;
        }

        BedwarsTeamColor ownColor = mapData.getOwnTeamColor();

        for (int i = 0; i < entities.size(); i++) {
            Entity entity = entities.get(i);
            if (entity == null || entity.isDead) {
                continue;
            }

            if (entity instanceof EntityArmorStand) {
                String rawName = entity.getCustomNameTag();
                if (rawName == null || rawName.isEmpty()) {
                    continue;
                }
                String clean = EnumChatFormatting.getTextWithoutFormattingCodes(rawName);
                if (clean == null || clean.isEmpty()) {
                    continue;
                }
                String lower = clean.toLowerCase();

                if (isEmeraldHologram(lower)) {
                    changed |= mapData.addEmeraldSpawner(entity.posX, entity.posZ);
                } else if (isDiamondHologram(lower)) {
                    changed |= mapData.addDiamondSpawner(entity.posX, entity.posZ);
                } else if (isShopHologram(lower)) {
                    changed |= mapData.addEnemyBase(entity.posX, entity.posZ, null);
                }
            } else if (entity instanceof EntityPlayer) {
                if (entity == mc.thePlayer) {
                    continue;
                }
                EntityPlayer player = (EntityPlayer) entity;
                if (player.isInvisible() && player.capabilities != null && player.capabilities.allowFlying) {
                    // Likely spectator
                    continue;
                }
                BedwarsTeamColor teamColor = BedwarsMatchDetector.detectPlayerTeamColor(scoreboard, player);
                if (teamColor != null && teamColor != ownColor) {
                    changed |= mapData.assignEnemyBaseColorNear(
                            player.posX,
                            player.posZ,
                            teamColor,
                            MapData.ENEMY_COLOR_ASSIGN_RADIUS
                    );
                }
            }
        }

        return changed;
    }

    private static boolean isEmeraldHologram(String lower) {
        return lower.contains("emerald")
                && !lower.contains("tier")
                && !lower.contains("spawns in")
                && !lower.contains("shop")
                && !lower.contains("upgrade");
    }

    private static boolean isDiamondHologram(String lower) {
        return lower.contains("diamond")
                && !lower.contains("tier")
                && !lower.contains("spawns in")
                && !lower.contains("shop")
                && !lower.contains("upgrade");
    }

    private static boolean isShopHologram(String lower) {
        return lower.contains("item shop") || lower.contains("upgrades") || lower.contains("team upgrades");
    }
}
