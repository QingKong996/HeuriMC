package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Explore {
    private final Map<Pos, Integer> visits = new HashMap<>();
    private final Map<Pos, Integer> coarseVisits = new HashMap<>();
    private final Navigator detour = new Navigator();
    private final boolean trees;
    private int detourUntil;
    private float heading;
    private float candidate;
    private double best;
    private boolean candidateFoliage;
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
    private int lastStepTick = -100;
    private boolean wasInWater;
    private float avoidWaterYaw;
    private int avoidWaterUntil;
    private Pos roamAnchor;
    private int roamAnchorTick;
    private int waterTurns;
    private float crossYaw;
    private int crossStartTick;
    private int crossUntil;
    private boolean crossEnteredWater;
    private Pos crossStart;
    private Pos crossProgressPos;
    private int crossProgressTick;
    private int crossCooldown;
    private int crossIndex;

    Explore(boolean trees) {
        this.trees = trees;
    }

    boolean crossingWater(Observation player) {
        if (!trees || player.tick() >= crossUntil || player.air() < 275 || player.y() < 58) {
            return false;
        }
        if (crossProgressTick > 0 && player.tick() - crossProgressTick > 85) {
            return false;
        }
        return true;
    }

    Controls step(Observation player) {
        int now = player.tick();
        boolean resumedFromWater = lastStepTick >= 0 && now - lastStepTick > 10
                && wasInWater && !player.inWater() && player.onGround();
        lastStepTick = now;
        wasInWater = player.inWater();

        if (trees) {
            if (roamAnchor == null || roamAnchor.distance(player) > 28) {
                roamAnchor = Pos.feet(player);
                roamAnchorTick = now;
                waterTurns = 0;
            }
            if (now < crossUntil) {
                if (player.inWater()) {
                    crossEnteredWater = true;
                }
                if (crossProgressPos == null || crossProgressPos.distance(player) > 2.5) {
                    crossProgressPos = Pos.feet(player);
                    crossProgressTick = now;
                    if (player.inWater() && now - crossStartTick < 2600) {
                        crossUntil = Math.max(crossUntil, now + 200);
                    }
                }
                boolean landedFar = crossEnteredWater && !player.inWater() && player.onGround()
                        && crossStart != null && crossStart.distance(player) > 10;
                boolean stalled = now - crossProgressTick > 85 || player.air() < 275 || player.y() < 58;
                if (landedFar || stalled) {
                    crossUntil = 0;
                    crossEnteredWater = false;
                    if (landedFar) {
                        roamAnchor = Pos.feet(player);
                        roamAnchorTick = now;
                        waterTurns = 0;
                        heading = crossYaw;
                        nextScan = walkTicks;
                    } else {
                        crossCooldown = now + 260;
                        avoidWaterYaw = crossYaw;
                        avoidWaterUntil = now + 220;
                        heading = (crossYaw + 115) % 360;
                        nextScan = walkTicks;
                    }
                } else {
                    if (player.inWater()) {
                        return Controls.look(crossYaw, 10).move(true, true);
                    }
                    if (!unsafe(player, crossYaw)) {
                        return Controls.look(crossYaw, 28).move(true, jump(player));
                    }
                    crossUntil = 0;
                    crossCooldown = now + 180;
                }
            }
        }

        if (resumedFromWater && !crossingWater(player)) {
            avoidWaterYaw = heading;
            avoidWaterUntil = now + 260;
            waterTurns++;
            heading = (heading + 115) % 360;
            scan = 0;
            nextScan = walkTicks;
            detourUntil = 0;
        }

        var escape = clearPath(player);
        if (escape != null) {
            return escape;
        }
        if (now < detourUntil) {
            return detour.wander(player);
        }
        if (walkTicks == 0 && scan == 0) {
            heading = player.yaw();
            lastX = player.x();
            lastZ = player.z();
        }
        if (walkTicks >= nextScan && scan == 0 && !player.inWater()) {
            if (walkTicks > 0 && Math.hypot(lastX - player.x(), lastZ - player.z()) < 2.5) {
                heading = (heading + 112) % 360;
            }
            if (now < avoidWaterUntil && Math.cos(Math.toRadians(heading - avoidWaterYaw)) > 0.35) {
                heading = (avoidWaterYaw + 115) % 360;
            }
            lastX = player.x();
            lastZ = player.z();
            visits.values().removeIf(until -> until <= now);
            coarseVisits.values().removeIf(until -> until <= now);
            visits.put(region(player.x(), player.z()), now + 1200);
            coarseVisits.put(coarseRegion(player.x(), player.z()), now + 6000);
            candidate = heading;
            best = -100;
            candidateFoliage = false;
            scan = 360;
        }
        if (scan > 0) {
            consider(player);
            double step = Math.clamp(player.view().horizontalFov() * 0.8, 12, 72);
            scan = Math.max(0, scan - step);
            nextScan = walkTicks + 42;
            if (scan == 0) {
                heading = candidate;
                if (trees && candidateFoliage && now >= crossCooldown && player.y() >= 58
                        && player.air() >= 275 && waterInDirection(player, heading)) {
                    startCrossing(player, heading, 360);
                }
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
        if (player.onGround() && !player.inWater() && waterImmediatelyAhead(player, heading)) {
            avoidWaterYaw = heading;
            avoidWaterUntil = now + 180;
            waterTurns++;
            if (trees && now >= crossCooldown && player.y() >= 58 && player.air() >= 275
                    && roamAnchor != null && now - roamAnchorTick > 420 && waterTurns >= 3) {
                float dir = (avoidWaterYaw + (crossIndex++ % 2 == 0 ? 0 : 90)) % 360;
                startCrossing(player, dir, 1100);
                return Controls.look(crossYaw, 28).move(true, jump(player));
            }
            heading = (heading + 115) % 360;
            nextScan = walkTicks;
            return Controls.look(heading, 25);
        }
        if (player.onGround() && !player.inWater() && !player.horizontalCollision() && !support(player, heading)) {
            var down = Controls.look(heading, 58);
            if (!Mining.aligned(player, down)) {
                return down.sneaking();
            }
            detourUntil = now + 40;
            nextScan = walkTicks;
            return detour.wander(player);
        }
        return Controls.look(heading, 38).move(true, jump(player));
    }

    private void startCrossing(Observation player, float yaw, int duration) {
        crossYaw = yaw;
        crossStartTick = player.tick();
        crossUntil = player.tick() + duration;
        crossEnteredWater = player.inWater();
        crossStart = Pos.feet(player);
        crossProgressPos = Pos.feet(player);
        crossProgressTick = player.tick();
        heading = yaw;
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
            if (coarseVisits.containsKey(coarseRegion(face.x(), face.z()))) {
                score -= 9;
            }
            if (!foliage && waterInDirection(player, yaw)) {
                score -= 18;
            }
            if (!foliage && player.tick() < avoidWaterUntil
                    && Math.cos(Math.toRadians(yaw - avoidWaterYaw)) > 0.35) {
                score -= 22;
            }
            if (foliage) {
                score += trees ? 20 : -12;
            } else if (!trees && face.block().equals("minecraft:grass_block")) {
                score += 6;
            }
            if (score > best) {
                best = score;
                candidate = yaw;
                candidateFoliage = foliage;
            }
        }
    }

    private static boolean waterImmediatelyAhead(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle);
        double cos = Math.cos(angle);
        boolean nearWater = false;
        int prevX = Integer.MIN_VALUE;
        int prevZ = Integer.MIN_VALUE;
        for (int step = 1; step <= 2; step++) {
            int x = (int) Math.floor(player.x() - sin * step);
            int z = (int) Math.floor(player.z() + cos * step);
            if (x == prevX && z == prevZ) {
                continue;
            }
            prevX = x;
            prevZ = z;
            boolean dryStep = false;
            boolean wetStep = false;
            for (var face : player.view().blocks()) {
                if (face.x() != x || face.z() != z
                        || face.y() < player.y() - 3 || face.y() > player.y() + 1) {
                    continue;
                }
                if (face.block().equals("minecraft:water")) {
                    wetStep = true;
                } else if (face.face().equals("up") && Navigator.dryGround(face.block())) {
                    dryStep = true;
                }
            }
            if (step == 1 && dryStep && !wetStep) {
                return false;
            }
            if (wetStep && !dryStep) {
                nearWater = true;
            }
        }
        return nearWater && waterInDirection(player, yaw);
    }

    private static boolean waterInDirection(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle);
        double cos = Math.cos(angle);
        int wetCells = 0;
        int prevX = (int) Math.floor(player.x());
        int prevZ = (int) Math.floor(player.z());
        for (int step = 1; step <= 6; step++) {
            int x = (int) Math.floor(player.x() - sin * step);
            int z = (int) Math.floor(player.z() + cos * step);
            if (x == prevX && z == prevZ) {
                continue;
            }
            prevX = x;
            prevZ = z;
            boolean dryStep = false;
            boolean wetStep = false;
            for (var face : player.view().blocks()) {
                if (face.x() != x || face.z() != z
                        || face.y() < player.y() - 3 || face.y() > player.y() + 1) {
                    continue;
                }
                if (face.block().equals("minecraft:water")) {
                    wetStep = true;
                } else if (face.face().equals("up") && Navigator.dryGround(face.block())) {
                    dryStep = true;
                }
            }
            if (wetStep && !dryStep) {
                wetCells++;
            } else if (dryStep && wetCells > 0 && wetCells < 3) {
                return false;
            }
        }
        return wetCells >= 3;
    }

    private static Pos region(double x, double z) {
        return new Pos((int) Math.floor(x / 6), 0, (int) Math.floor(z / 6));
    }

    private static Pos coarseRegion(double x, double z) {
        return new Pos((int) Math.floor(x / 16), 0, (int) Math.floor(z / 16));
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
