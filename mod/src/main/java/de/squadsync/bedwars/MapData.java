package de.squadsync.bedwars;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Shared Bedwars map intelligence learned dynamically during a match.
 * Reset cleanly at the start of every new round.
 */
public class MapData {

    public static final double SPAWNER_DEDUP_RADIUS = 6.0;
    public static final double ENEMY_BASE_DEDUP_RADIUS = 22.0;
    public static final double OWN_BASE_EXCLUSION_RADIUS = 25.0;
    public static final double ENEMY_COLOR_ASSIGN_RADIUS = 25.0;

    public static final class Point2D {
        public final double x;
        public final double z;

        public Point2D(double x, double z) {
            this.x = x;
            this.z = z;
        }

        public double distSq(double ox, double oz) {
            double dx = this.x - ox;
            double dz = this.z - oz;
            return dx * dx + dz * dz;
        }
    }

    public static final class EnemyBase {
        public final double x;
        public final double z;
        public BedwarsTeamColor color;

        public EnemyBase(double x, double z, BedwarsTeamColor color) {
            this.x = x;
            this.z = z;
            this.color = color;
        }

        public double distSq(double ox, double oz) {
            double dx = this.x - ox;
            double dz = this.z - oz;
            return dx * dx + dz * dz;
        }
    }

    private boolean hasOwnBase = false;
    private double ownBaseX = 0.0;
    private double ownBaseZ = 0.0;
    private BedwarsTeamColor ownTeamColor = null;
    private boolean ownBedDestroyed = false;

    private final List<Point2D> emeraldSpawners = new ArrayList<Point2D>();
    private final List<Point2D> diamondSpawners = new ArrayList<Point2D>();
    private final List<EnemyBase> enemyBases = new ArrayList<EnemyBase>();

    public synchronized void reset() {
        hasOwnBase = false;
        ownBaseX = 0.0;
        ownBaseZ = 0.0;
        ownTeamColor = null;
        ownBedDestroyed = false;
        emeraldSpawners.clear();
        diamondSpawners.clear();
        enemyBases.clear();
    }

    public synchronized boolean hasOwnBase() {
        return hasOwnBase;
    }

    public synchronized double getOwnBaseX() {
        return ownBaseX;
    }

    public synchronized double getOwnBaseZ() {
        return ownBaseZ;
    }

    public synchronized BedwarsTeamColor getOwnTeamColor() {
        return ownTeamColor;
    }

    public synchronized boolean isOwnBedDestroyed() {
        return ownBedDestroyed;
    }

    public synchronized boolean setOwnBase(double x, double z) {
        if (hasOwnBase) {
            return false;
        }
        this.hasOwnBase = true;
        this.ownBaseX = x;
        this.ownBaseZ = z;
        // Remove any enemy base accidentally detected near our own spawn
        double exclSq = OWN_BASE_EXCLUSION_RADIUS * OWN_BASE_EXCLUSION_RADIUS;
        for (int i = enemyBases.size() - 1; i >= 0; i--) {
            if (enemyBases.get(i).distSq(x, z) < exclSq) {
                enemyBases.remove(i);
            }
        }
        return true;
    }

    public synchronized boolean setOwnTeamColor(BedwarsTeamColor color) {
        if (color == null || color == this.ownTeamColor) {
            return false;
        }
        this.ownTeamColor = color;
        return true;
    }

    public synchronized void setOwnBedDestroyed(boolean destroyed) {
        this.ownBedDestroyed = destroyed;
    }

    public synchronized Point2D getMidPoint() {
        if (emeraldSpawners.isEmpty()) {
            return new Point2D(0.0, 0.0);
        }
        double sx = 0.0;
        double sz = 0.0;
        for (Point2D p : emeraldSpawners) {
            sx += p.x;
            sz += p.z;
        }
        return new Point2D(sx / emeraldSpawners.size(), sz / emeraldSpawners.size());
    }

    public synchronized List<Point2D> getEmeraldSpawners() {
        return Collections.unmodifiableList(new ArrayList<Point2D>(emeraldSpawners));
    }

    public synchronized List<Point2D> getDiamondSpawners() {
        return Collections.unmodifiableList(new ArrayList<Point2D>(diamondSpawners));
    }

    public synchronized List<EnemyBase> getEnemyBases() {
        List<EnemyBase> copy = new ArrayList<EnemyBase>(enemyBases.size());
        for (EnemyBase base : enemyBases) {
            copy.add(new EnemyBase(base.x, base.z, base.color));
        }
        return copy;
    }

    public synchronized boolean addEmeraldSpawner(double x, double z) {
        return addDeduplicatedPoint(emeraldSpawners, x, z, SPAWNER_DEDUP_RADIUS);
    }

    public synchronized boolean addDiamondSpawner(double x, double z) {
        return addDeduplicatedPoint(diamondSpawners, x, z, SPAWNER_DEDUP_RADIUS);
    }

    public synchronized boolean addEnemyBase(double x, double z, BedwarsTeamColor color) {
        if (hasOwnBase) {
            double exclSq = OWN_BASE_EXCLUSION_RADIUS * OWN_BASE_EXCLUSION_RADIUS;
            double dx = x - ownBaseX;
            double dz = z - ownBaseZ;
            if (dx * dx + dz * dz < exclSq) {
                return false;
            }
        }
        if (color != null && color == ownTeamColor) {
            return false;
        }

        double dedupSq = ENEMY_BASE_DEDUP_RADIUS * ENEMY_BASE_DEDUP_RADIUS;
        for (EnemyBase existing : enemyBases) {
            if (existing.distSq(x, z) < dedupSq) {
                if (existing.color == null && color != null) {
                    existing.color = color;
                    return true;
                }
                return false;
            }
        }

        enemyBases.add(new EnemyBase(x, z, color));
        return true;
    }

    public synchronized boolean assignEnemyBaseColorNear(double px, double pz, BedwarsTeamColor color, double radius) {
        if (color == null || color == ownTeamColor) {
            return false;
        }
        double maxDistSq = radius * radius;
        EnemyBase closest = null;
        double closestDistSq = maxDistSq;
        for (EnemyBase base : enemyBases) {
            double dSq = base.distSq(px, pz);
            if (dSq < closestDistSq) {
                closestDistSq = dSq;
                closest = base;
            }
        }
        if (closest != null && closest.color == null) {
            closest.color = color;
            return true;
        }
        return false;
    }

    public synchronized JsonObject toSyncJson() {
        JsonObject data = new JsonObject();

        if (hasOwnBase) {
            JsonObject own = new JsonObject();
            own.addProperty("x", round1(ownBaseX));
            own.addProperty("z", round1(ownBaseZ));
            if (ownTeamColor != null) {
                own.addProperty("color", ownTeamColor.name());
            }
            data.add("ownBase", own);
        }

        JsonArray emeralds = new JsonArray();
        for (Point2D p : emeraldSpawners) {
            emeralds.add(pointToJson(p));
        }
        data.add("emeralds", emeralds);

        JsonArray diamonds = new JsonArray();
        for (Point2D p : diamondSpawners) {
            diamonds.add(pointToJson(p));
        }
        data.add("diamonds", diamonds);

        JsonArray bases = new JsonArray();
        for (EnemyBase b : enemyBases) {
            JsonObject obj = new JsonObject();
            obj.addProperty("x", round1(b.x));
            obj.addProperty("z", round1(b.z));
            if (b.color != null) {
                obj.addProperty("color", b.color.name());
            }
            bases.add(obj);
        }
        data.add("bases", bases);

        return data;
    }

    public synchronized boolean mergeFromSyncJson(JsonObject data) {
        if (data == null) {
            return false;
        }
        boolean changed = false;

        if (data.has("ownBase") && data.get("ownBase").isJsonObject()) {
            JsonObject own = data.getAsJsonObject("ownBase");
            if (own.has("x") && own.has("z") && !hasOwnBase) {
                changed |= setOwnBase(own.get("x").getAsDouble(), own.get("z").getAsDouble());
            }
            if (own.has("color") && own.get("color").isJsonPrimitive() && ownTeamColor == null) {
                BedwarsTeamColor c = BedwarsTeamColor.fromWireName(own.get("color").getAsString());
                if (c != null) {
                    changed |= setOwnTeamColor(c);
                }
            }
        }

        if (data.has("emeralds") && data.get("emeralds").isJsonArray()) {
            for (JsonElement el : data.getAsJsonArray("emeralds")) {
                if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("x") && obj.has("z")) {
                        changed |= addEmeraldSpawner(obj.get("x").getAsDouble(), obj.get("z").getAsDouble());
                    }
                }
            }
        }

        if (data.has("diamonds") && data.get("diamonds").isJsonArray()) {
            for (JsonElement el : data.getAsJsonArray("diamonds")) {
                if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("x") && obj.has("z")) {
                        changed |= addDiamondSpawner(obj.get("x").getAsDouble(), obj.get("z").getAsDouble());
                    }
                }
            }
        }

        if (data.has("bases") && data.get("bases").isJsonArray()) {
            for (JsonElement el : data.getAsJsonArray("bases")) {
                if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("x") && obj.has("z")) {
                        BedwarsTeamColor color = null;
                        if (obj.has("color") && obj.get("color").isJsonPrimitive()) {
                            color = BedwarsTeamColor.fromWireName(obj.get("color").getAsString());
                        }
                        changed |= addEnemyBase(obj.get("x").getAsDouble(), obj.get("z").getAsDouble(), color);
                    }
                }
            }
        }

        return changed;
    }

    private static boolean addDeduplicatedPoint(List<Point2D> list, double x, double z, double radius) {
        double radiusSq = radius * radius;
        for (Point2D existing : list) {
            if (existing.distSq(x, z) < radiusSq) {
                return false;
            }
        }
        list.add(new Point2D(x, z));
        return true;
    }

    private static JsonObject pointToJson(Point2D p) {
        JsonObject obj = new JsonObject();
        obj.addProperty("x", round1(p.x));
        obj.addProperty("z", round1(p.z));
        return obj;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
