package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Explore {
    private final Map<Pos, Integer> visits = new HashMap<>();
    private final Navigator detour = new Navigator();
    private final boolean trees;
    private int detourUntil;
    private float heading;
    private float candidate;
    private double best;
    private double scan;
    private int nextScan;
    private int stuck;
    private int walkTicks;
    private double lastX;
    private double lastZ;

    Explore(boolean trees) {
        this.trees = trees;
    }

    Controls step(Observation player) {
        if (player.tick() < detourUntil) {
            return detour.wander(player);
        }
        if (walkTicks == 0 && scan == 0) {
            heading = player.yaw();
            lastX = player.x();
            lastZ = player.z();
        }
        if (walkTicks >= nextScan && scan == 0) {
            if (walkTicks > 0 && Math.hypot(lastX - player.x(), lastZ - player.z()) < 2.5) {
                heading = (heading + 112) % 360;
            }
            lastX = player.x();
            lastZ = player.z();
            visits.values().removeIf(until -> until <= player.tick());
            visits.put(region(player.x(), player.z()), player.tick() + 700);
            candidate = heading;
            best = -100;
            scan = 360;
        }
        if (scan > 0) {
            consider(player);
            double step = Math.clamp(player.view().horizontalFov() * 0.8, 12, 72);
            scan = Math.max(0, scan - step);
            nextScan = walkTicks + 42;
            if (scan == 0) {
                heading = candidate;
            }
            return Controls.look((float) (heading + scan), 8).move(false, player.inWater());
        }
        walkTicks++;
        stuck = player.horizontalCollision() ? stuck + 1 : 0;
        if (stuck > 14 || unsafe(player, heading)) {
            heading = (heading + 109) % 360;
            stuck = 0;
            return Controls.look(heading, 25).move(false, player.inWater());
        }
        if (player.onGround() && !player.inWater() && !player.horizontalCollision() && !support(player, heading)) {
            var down = Controls.look(heading, 58);
            if (!Mining.aligned(player, down)) {
                return down.sneaking();
            }
            detourUntil = player.tick() + 40;
            nextScan = walkTicks;
            return detour.wander(player);
        }
        return Controls.look(heading, 38).move(true, jump(player));
    }

    private void consider(Observation player) {
        for (var face : player.view().blocks()) {
            var point = Pos.of(face);
            boolean foliage = face.block().endsWith("_leaves");
            if (!foliage && (!face.face().equals("up") || Mining.liquid(face.block()))) {
                continue;
            }
            double distance = point.distance(player);
            if (distance < 4 || face.y() < player.y() - 3 || !foliage && face.y() > player.y() + 5) {
                continue;
            }
            float yaw = point.aim(player).yaw();
            double score = 6 * Math.cos(Math.toRadians(heading - yaw)) + Math.min(12, distance) / 5;
            if (visits.containsKey(region(face.x(), face.z()))) {
                score -= 12;
            }
            if (foliage) {
                score += trees ? 20 : -12;
            } else if (!trees && face.block().equals("minecraft:grass_block")) {
                score += 6;
            }
            if (score > best) {
                best = score;
                candidate = yaw;
            }
        }
    }

    private static Pos region(double x, double z) {
        return new Pos((int) Math.floor(x / 6), 0, (int) Math.floor(z / 6));
    }

    static boolean jump(Observation player) {
        return player.inWater() || player.onGround() && player.horizontalCollision();
    }

    static boolean support(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        int x = (int) Math.floor(player.x() - Math.sin(angle));
        int z = (int) Math.floor(player.z() + Math.cos(angle));
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() >= player.y() - 3 && face.y() <= player.y()
                    && !face.block().equals("minecraft:lava") && !face.block().equals("minecraft:powder_snow")) {
                return true;
            }
        }
        return false;
    }

    static boolean unsafe(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        int x = (int) Math.floor(player.x() - 1.25 * Math.sin(angle));
        int z = (int) Math.floor(player.z() + 1.25 * Math.cos(angle));
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && (face.block().equals("minecraft:lava")
                    || face.block().equals("minecraft:powder_snow")
                    || face.face().equals("up") && face.y() + 1 < player.y() - 3
                    && !face.block().equals("minecraft:water"))) {
                return true;
            }
        }
        return false;
    }
}
