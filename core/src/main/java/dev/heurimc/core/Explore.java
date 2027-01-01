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
    private Pos area;
    private int searching;
    private Pos opening;
    private int cutUntil;
    private int cutDirection;
    private Pos landing;
    private int landBy;

    Explore(boolean trees) {
        this.trees = trees;
    }

    Controls step(Observation player) {
        var escape = clearPath(player);
        if (escape != null) {
            return escape;
        }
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

    private Controls clearPath(Observation player) {
        if (landing != null) {
            if (player.tick() < landBy && !player.inWater() && player.y() > landing.y() + 1.02
                    && landing.distance(player) < 2) {
                return landing.aim(player).move(landing.distance(player) > 0.46, false);
            }
            landing = null;
        }
        if (!player.onGround() || player.inWater()) {
            return null;
        }
        var feet = Pos.feet(player);
        if (area == null || area.distance(player) > 6 || Math.abs(area.y() - feet.y()) > 2) {
            area = feet;
            searching = 0;
            opening = null;
        }
        if (opening == null && ++searching >= 140) {
            searching = 90;
            for (var face : player.view().blocks()) {
                if (face.face().equals("up") && Navigator.dryGround(face.block())
                        && face.y() <= feet.y() - 2 && face.y() >= feet.y() - 4
                        && Math.abs(face.x() - feet.x()) + Math.abs(face.z() - feet.z()) == 1
                        && !unsafe(player, Pos.of(face).aim(player).yaw())) {
                    landing = Pos.of(face);
                    landBy = player.tick() + 15;
                    return landing.aim(player).move(true, false);
                }
            }
            double angle = Math.toRadians(90 * (cutDirection++ % 4));
            opening = feet.offset((int) -Math.round(Math.sin(angle)), 0, (int) Math.round(Math.cos(angle)));
            cutUntil = player.tick() + 42;
        }
        if (opening == null) {
            return null;
        }
        if (player.tick() >= cutUntil || opening.distance(player) > 2.4 || opening.distance(player) < 0.45) {
            opening = null;
            return null;
        }
        var hit = player.view().crosshair();
        var look = opening.offset(0, -1, 0).aim(player);
        if (hit != null && hit.x() == opening.x() && hit.z() == opening.z()) {
            if (Mining.vegetation(hit.block()) && hit.y() >= feet.y() - 1
                    && (hit.y() >= feet.y() || Pos.of(hit).distance(player) > 0.9)) {
                return player.still().mine().sneaking();
            }
            if (hit.y() < feet.y() && hit.y() >= feet.y() - 3 && Navigator.dryGround(hit.block())
                    && hit.face().equals("up") && !player.horizontalCollision()) {
                return look.move(true, false);
            }
        }
        if (!Mining.aligned(player, look)) {
            return look.sneaking();
        }
        opening = null;
        return null;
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
