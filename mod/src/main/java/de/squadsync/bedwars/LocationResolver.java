package de.squadsync.bedwars;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Resolves any 2D (X, Z) player coordinate to the strictly nearest learned
 * Bedwars landmark. Always returns a concrete location label for alive players.
 */
public final class LocationResolver {

    public static final class ResolvedLocation {
        public final String label;
        public final int colorArgb;

        public ResolvedLocation(String label, int colorArgb) {
            this.label = label;
            this.colorArgb = colorArgb;
        }
    }

    private static final int COLOR_BASE = 0xFFAAAAAA;
    private static final int COLOR_MID = 0xFF55FF55;
    private static final int COLOR_DIAMOND = 0xFF55FFFF;
    private static final int COLOR_UNKNOWN_ENEMY = 0xFFFFAA00;

    private LocationResolver() {
    }

    public static ResolvedLocation resolve(double px, double pz, MapData mapData) {
        MapData.Point2D mid = mapData.getMidPoint();
        boolean hasOwn = mapData.hasOwnBase();
        double ownX = mapData.getOwnBaseX();
        double ownZ = mapData.getOwnBaseZ();

        double bestDistSq = Double.MAX_VALUE;
        ResolvedLocation best = new ResolvedLocation("Mitte", COLOR_MID);

        // 1. Own Base
        if (hasOwn) {
            double dSq = distSq(px, pz, ownX, ownZ);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = new ResolvedLocation("Base", COLOR_BASE);
            }
        }

        // 2. Mid (average of emeralds or fallback (0, 0))
        double midDistSq = distSq(px, pz, mid.x, mid.z);
        if (midDistSq < bestDistSq) {
            bestDistSq = midDistSq;
            best = new ResolvedLocation("Mitte", COLOR_MID);
        }

        // 3. Diamond Spawners
        List<MapData.Point2D> diamonds = mapData.getDiamondSpawners();
        List<MapData.EnemyBase> enemies = mapData.getEnemyBases();

        for (int i = 0; i < diamonds.size(); i++) {
            MapData.Point2D dia = diamonds.get(i);
            double dSq = distSq(px, pz, dia.x, dia.z);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                String diaLabel = formatDiamondLabel(dia, diamonds, enemies, mapData, hasOwn, ownX, ownZ, mid.x, mid.z);
                best = new ResolvedLocation(diaLabel, COLOR_DIAMOND);
            }
        }

        // 4. Enemy Bases
        for (MapData.EnemyBase enemy : enemies) {
            double dSq = enemy.distSq(px, pz);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                if (enemy.color != null) {
                    best = new ResolvedLocation(enemy.color.getDisplayName(), enemy.color.getArgb());
                } else {
                    String dir = formatRelativeDirection(enemy.x, enemy.z, hasOwn, ownX, ownZ, mid.x, mid.z);
                    best = new ResolvedLocation("Gegner " + dir, COLOR_UNKNOWN_ENEMY);
                }
            }
        }

        return best;
    }

    private static String formatDiamondLabel(
            final MapData.Point2D target,
            List<MapData.Point2D> allDiamonds,
            List<MapData.EnemyBase> enemies,
            MapData mapData,
            boolean hasOwn,
            final double ownX,
            final double ownZ,
            double midX,
            double midZ
    ) {
        if (hasOwn && !allDiamonds.isEmpty()) {
            // Find the 2 diamond spawners closest to our own base
            List<MapData.Point2D> sorted = new ArrayList<MapData.Point2D>(allDiamonds);
            Collections.sort(sorted, new Comparator<MapData.Point2D>() {
                @Override
                public int compare(MapData.Point2D a, MapData.Point2D b) {
                    return Double.compare(a.distSq(ownX, ownZ), b.distSq(ownX, ownZ));
                }
            });

            int nearCount = Math.min(2, sorted.size());
            boolean isNearOwn = false;
            for (int i = 0; i < nearCount; i++) {
                if (sorted.get(i).distSq(target.x, target.z) < 1.0) {
                    isNearOwn = true;
                    break;
                }
            }

            if (isNearOwn) {
                double fx = midX - ownX;
                double fz = midZ - ownZ;
                if (fx * fx + fz * fz < 0.01) {
                    fx = 0.0;
                    fz = -1.0;
                }

                if (nearCount == 2) {
                    MapData.Point2D first = sorted.get(0);
                    MapData.Point2D second = sorted.get(1);
                    double cFirst = cross2D(fx, fz, first.x - ownX, first.z - ownZ);
                    double cSecond = cross2D(fx, fz, second.x - ownX, second.z - ownZ);
                    boolean targetIsFirst = first.distSq(target.x, target.z) < 1.0;
                    if (cFirst <= cSecond) {
                        return targetIsFirst ? "Dia Links" : "Dia Rechts";
                    } else {
                        return targetIsFirst ? "Dia Rechts" : "Dia Links";
                    }
                } else {
                    double cross = cross2D(fx, fz, target.x - ownX, target.z - ownZ);
                    return cross < 0.0 ? "Dia Links" : "Dia Rechts";
                }
            }
        }

        // Far diamond spawner: label by the 2 nearest known base colors (e.g. "Dia Rot-Gelb")
        List<BaseWithDist> candidates = new ArrayList<BaseWithDist>();
        for (MapData.EnemyBase base : enemies) {
            if (base.color != null) {
                candidates.add(new BaseWithDist(base.color, base.distSq(target.x, target.z)));
            }
        }
        if (hasOwn && mapData.getOwnTeamColor() != null) {
            candidates.add(new BaseWithDist(mapData.getOwnTeamColor(), distSq(ownX, ownZ, target.x, target.z)));
        }

        if (candidates.size() >= 2) {
            Collections.sort(candidates, new Comparator<BaseWithDist>() {
                @Override
                public int compare(BaseWithDist a, BaseWithDist b) {
                    return Double.compare(a.distSq, b.distSq);
                }
            });
            BedwarsTeamColor c1 = candidates.get(0).color;
            BedwarsTeamColor c2 = candidates.get(1).color;
            if (c1.ordinal() > c2.ordinal()) {
                BedwarsTeamColor tmp = c1;
                c1 = c2;
                c2 = tmp;
            }
            if (c1 != c2) {
                return "Dia " + c1.getDisplayName() + "-" + c2.getDisplayName();
            }
        }

        return "Dia Fern";
    }

    private static String formatRelativeDirection(
            double targetX, double targetZ,
            boolean hasOwn, double ownX, double ownZ,
            double midX, double midZ
    ) {
        if (!hasOwn) {
            return "Fern";
        }
        double fx = midX - ownX;
        double fz = midZ - ownZ;
        if (fx * fx + fz * fz < 0.01) {
            return "Fern";
        }
        double wx = targetX - ownX;
        double wz = targetZ - ownZ;
        double cross = cross2D(fx, fz, wx, wz);
        double dot = fx * wx + fz * wz;

        if (dot > 0.0 && Math.abs(cross) < Math.abs(dot) * 0.45) {
            return "Gegen\u00FCber";
        }
        return cross < 0.0 ? "Links" : "Rechts";
    }

    /**
     * 2D cross product in Minecraft's (X=East, Z=South) horizontal plane.
     * Negative values indicate LEFT when facing forward (fx, fz); positive values indicate RIGHT.
     */
    private static double cross2D(double fx, double fz, double wx, double wz) {
        return fx * wz - fz * wx;
    }

    private static double distSq(double x1, double z1, double x2, double z2) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        return dx * dx + dz * dz;
    }

    private static final class BaseWithDist {
        final BedwarsTeamColor color;
        final double distSq;

        BaseWithDist(BedwarsTeamColor color, double distSq) {
            this.color = color;
            this.distSq = distSq;
        }
    }
}
