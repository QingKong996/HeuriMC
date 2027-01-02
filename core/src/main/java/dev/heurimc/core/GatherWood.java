package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class GatherWood {
    private final Explore explore = new Explore(true);
    private final Navigator navigator = new Navigator();
    private final Map<Pos, Integer> avoid = new HashMap<>();
    private Pos target;
    private int deadline;
    private int mining;
    private int pickupUntil;
    private int stuck;
    private int leafStuck;
    private int leafLookUntil;
    private int leafProbeAfter;
    private Pos clearingLeaf;
    private int clearLeafUntil;
    private int initialLogs;
    private int chasing;
    private int ignoreDrops;
    private int nextProbe;
    private int probeUntil;
    private Pos probe;
    private int withoutWood;
    private int lastStock;
    private int lastActiveTick = -100;
    private double bestTargetDist = Double.POSITIVE_INFINITY;
    private int lastTargetProgress;
    private Pos lastTree;
    private int treeLookUntil;
    private int navUntil;
    private Pos failSpot;
    private int consecutiveFails;
    private int exploreUntil;
    private double prevY = Double.NaN;

    static boolean log(String item) {
        return item != null && (item.endsWith("_log")
                || item.equals("minecraft:crimson_stem")
                || item.equals("minecraft:stripped_crimson_stem")
                || item.equals("minecraft:warped_stem")
                || item.equals("minecraft:stripped_warped_stem"));
    }

    static int logs(Observation player) {
        return player.count(GatherWood::log);
    }

    boolean swimmingToTree(Observation player) {
        if (player.tick() - lastActiveTick > 6 || player.air() < 275 || player.y() < 58 || explore.escapingCave()) {
            return false;
        }
        if (target != null && target.distance(player) < 28 && player.tick() < deadline
                && logs(player) <= initialLogs && player.tick() - lastTargetProgress < 95) {
            return true;
        }
        return explore.crossingWater(player);
    }

    Controls step(Observation player) {
        lastActiveTick = player.tick();
        boolean falling = !Double.isNaN(prevY) && player.y() < prevY - 0.02;
        prevY = player.y();
        if (player.inWater() && player.air() < 200) {
            if (target != null) {
                forget(player, true);
            }
            return explore.step(player);
        }
        if (clearingLeaf != null) {
            if (player.tick() < clearLeafUntil && !player.inWater() && clearingLeaf.distance(player) <= 3.1) {
                var cross = player.view().crosshair();
                if (cross != null && cross.block().endsWith("_leaves")
                        && Pos.of(cross).distance(player) <= 3.1) {
                    return player.still().mine();
                }
                var aimLeaf = clearingLeaf.aim(player);
                if (!Mining.aligned(player, aimLeaf)) {
                    return aimLeaf;
                }
            }
            clearingLeaf = null;
            leafStuck = 0;
        }
        if (player.tick() < leafLookUntil) {
            var clearLeaf = clearBlockingLeaves(player, player.yaw());
            if (clearLeaf != null) {
                leafLookUntil = 0;
                return clearLeaf;
            }
        }
        if (target != null && logs(player) > initialLogs) {
            lastTree = target;
            forget(player, false);
        } else if (target != null && (player.tick() >= deadline
                || mining == 0 && (player.tick() - lastTargetProgress > 120 || target.y() - player.y() > 5.5))) {
            forget(player, true);
        }
        for (var entity : player.view().entities()) {
            if (entity.item() != null && log(entity.item()) && player.tick() >= ignoreDrops) {
                var look = Pos.aim(player, entity.hitX(), entity.hitY(), entity.hitZ());
                if (!Explore.unsafe(player, look.yaw())) {
                    leafStuck = player.horizontalCollision() ? leafStuck + 1 : 0;
                    var clearLeaf = clearBlockingLeaves(player, look.yaw());
                    if (clearLeaf != null) {
                        return clearLeaf;
                    }
                    if (++chasing > 55) {
                        chasing = 0;
                        ignoreDrops = player.tick() + 140;
                        break;
                    }
                    var obstruction = player.view().crosshair();
                    if (player.horizontalCollision() && obstruction != null && obstruction.block().endsWith("_leaves")) {
                        return look.mine();
                    }
                    return look.move(Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z()) > 0.45,
                            Explore.jump(player));
                }
            }
        }
        chasing = 0;
        int stock = logs(player);
        if (stock != lastStock) {
            if (stock > lastStock && lastTree != null && lastTree.distance(player) < 6.5) {
                treeLookUntil = player.tick() + 6;
            }
            if (stock > lastStock) {
                consecutiveFails = 0;
                failSpot = null;
                exploreUntil = 0;
                leafProbeAfter = 0;
            }
            lastStock = stock;
            withoutWood = 0;
        }
        if (failSpot != null && (failSpot.distance(player) > 5.0 || Pos.feet(player).y() >= failSpot.y() + 2)) {
            consecutiveFails = 0;
            failSpot = null;
            exploreUntil = 0;
        }
        withoutWood++;
        if (probe != null || withoutWood > 85 && (target == null || target.distance(player) > 3.2)) {
            var below = inspectCanopy(player);
            if (below != null) {
                if (target != null) {
                    forget(player, false);
                }
                return below;
            }
        }
        if (target == null && player.tick() >= exploreUntil) {
            find(player, explore.escapingCave());
        }
        if (target == null) {
            leafStuck = 0;
            if (lastTree != null && player.tick() < treeLookUntil && lastTree.distance(player) < 5.5
                    && player.onGround() && !player.inWater()) {
                return Pos.aim(player, lastTree.x() + 0.5, lastTree.y() + 2.5, lastTree.z() + 0.5);
            }
            return explore.step(player);
        }
        double distance = target.distance(player);
        if (distance + 0.4 < bestTargetDist || mining > 0) {
            bestTargetDist = Math.min(bestTargetDist, distance);
            lastTargetProgress = player.tick();
        }
        var cross = player.view().crosshair();
        var aim = target.aim(player);
        double horiz = Math.hypot(target.x() + 0.5 - player.x(), target.z() + 0.5 - player.z());
        if (target.matches(cross) && log(cross.block())) {
            mining++;
            leafStuck = 0;
            if (mining >= 15) {
                lastTree = target;
            }
            boolean stepIn = horiz > 1.65;
            if (stepIn && player.onGround() && !player.inWater()
                    && (aim.pitch() < -15 || !Explore.support(player, aim.yaw()))) {
                return aim.move(true, false).sneaking().mine();
            }
            return aim.move(stepIn, player.inWater() && !player.onGround()).mine();
        }
        if (mining >= 45 && pickupUntil == 0) {
            pickupUntil = player.tick() + 40;
        }
        if (pickupUntil > 0) {
            if (player.tick() < pickupUntil) {
                leafStuck = player.horizontalCollision() ? leafStuck + 1 : 0;
                var clearLeaf = clearBlockingLeaves(player, aim.yaw());
                if (clearLeaf != null) {
                    return clearLeaf;
                }
                boolean step = horiz > 0.42;
                if (step && player.onGround() && !player.inWater()
                        && (aim.pitch() < -10 || !Explore.support(player, aim.yaw()))) {
                    return aim.move(true, false).sneaking();
                }
                return aim.move(step, Explore.jump(player));
            }
            forget(player, false);
            return explore.step(player);
        }
        stuck = player.horizontalCollision() ? stuck + 1 : Math.max(0, stuck - 1);
        leafStuck = player.horizontalCollision() ? leafStuck + 1 : 0;
        if (Explore.unsafe(player, aim.yaw()) || stuck > 75) {
            forget(player, true);
            return explore.step(player);
        }
        if (distance > 3.2 && !player.inWater()) {
            if (player.onGround() && !Explore.support(player, aim.yaw())) {
                navUntil = Math.max(navUntil, player.tick() + 24);
            }
            if (player.tick() < navUntil) {
                return navigator.toward(player, target.x() + 0.5, target.z() + 0.5, 2.5);
            }
        }
        if (cross != null && Math.abs(aim.pitch() - player.pitch()) < 5
                && Math.cos(Math.toRadians(aim.yaw() - player.yaw())) > 0.99) {
            if (log(cross.block())) {
                target = Pos.of(cross);
                mining = 0;
                bestTargetDist = target.distance(player);
                lastTargetProgress = player.tick();
                return target.aim(player);
            }
            if (cross.block().endsWith("_leaves") || cross.block().endsWith("_grass")
                    || cross.block().equals("minecraft:vine") || cross.block().equals("minecraft:fern")
                    || cross.block().equals("minecraft:snow")) {
                return aim.move(distance > 1.7, player.inWater()).mine();
            }
            if ((cross.block().equals("minecraft:dirt") || cross.block().equals("minecraft:grass_block")
                    || cross.block().equals("minecraft:snow_block"))
                    && cross.y() >= player.y() && Pos.of(cross).distance(player) < distance + 0.6) {
                return aim.mine();
            }
        }
        var clearLeaf = clearBlockingLeaves(player, aim.yaw());
        if (clearLeaf != null) {
            return clearLeaf;
        }
        if (distance > 2.6 && !player.inWater() && !player.onGround() && falling && !Explore.support(player, aim.yaw())) {
            return aim.move(false, false).sneaking();
        }
        boolean step = distance > 0.9;
        if (step && player.onGround() && !player.inWater()
                && (aim.pitch() < -15 || distance <= 3.2 && !Explore.support(player, aim.yaw()))) {
            return aim.move(true, false).sneaking();
        }
        return aim.move(step, Explore.jump(player));
    }

    private Controls clearBlockingLeaves(Observation player, float moveYaw) {
        if (player.inWater() || (!player.horizontalCollision() || leafStuck < 4) && player.tick() >= leafLookUntil) {
            return null;
        }
        var feet = Pos.feet(player);
        Pos best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (var face : player.view().blocks()) {
            if (!face.block().endsWith("_leaves")) {
                continue;
            }
            Pos pos = Pos.of(face);
            if (pos.y() < feet.y() || pos.y() > feet.y() + 2) {
                continue;
            }
            double dist = pos.distance(player);
            if (dist > 2.6) {
                continue;
            }
            boolean overhead = pos.x() == feet.x() && pos.z() == feet.z() && pos.y() == feet.y() + 2;
            boolean ahead = Math.cos(Math.toRadians(pos.aim(player).yaw() - moveYaw)) > 0.50;
            if (!overhead && !ahead) {
                continue;
            }
            double cost = (overhead ? -2.0 : 0.0) + dist + Math.abs(pos.y() - (feet.y() + 1.5)) * 0.4;
            if (cost < bestCost) {
                bestCost = cost;
                best = pos;
            }
        }
        if (best == null) {
            if (player.horizontalCollision() && (leafStuck == 8 || leafStuck == 16)
                    && player.tick() >= leafProbeAfter) {
                leafLookUntil = player.tick() + 3;
                leafProbeAfter = player.tick() + 45;
                return Controls.look(moveYaw, -75);
            }
            return null;
        }
        clearingLeaf = best;
        clearLeafUntil = player.tick() + 18;
        leafLookUntil = 0;
        var cross = player.view().crosshair();
        if (cross != null && cross.block().endsWith("_leaves") && Pos.of(cross).distance(player) <= 3.1) {
            return player.still().mine();
        }
        return best.aim(player);
    }

    private Controls inspectCanopy(Observation player) {
        if (!player.onGround() || player.inWater() || player.tick() < nextProbe) {
            return null;
        }
        var feet = Pos.feet(player);
        var hit = player.view().crosshair();
        if (probe != null) {
            if (player.tick() < probeUntil && probe.distance(player) < 3.1) {
                if (probe.matches(hit) && hit.block().endsWith("_leaves")) {
                    return player.still().mine().sneaking();
                }
                var aim = probe.aim(player);
                if (!Mining.aligned(player, aim)) {
                    return aim.sneaking();
                }
            }
            probe = null;
            nextProbe = player.tick() + 35;
            return null;
        }
        var below = feet.offset(0, -1, 0);
        if (withoutWood > 210 && player.health() > 14 && feet.distance(player) < 0.23) {
            boolean highDrop = feet.y() >= 90;
            boolean nearFloor = false;
            boolean standingOnLeaf = false;
            for (var face : player.view().blocks()) {
                if (below.matches(face) && face.block().endsWith("_leaves") && face.face().equals("up")) {
                    standingOnLeaf = true;
                }
                if (face.face().equals("up") && Navigator.dryGround(face.block())
                        && !face.block().endsWith("_leaves") && Pos.of(face).distance(player) <= 12) {
                    if (face.y() <= feet.y() - 6) {
                        highDrop = true;
                    } else if (face.y() >= feet.y() - 4 && face.y() <= feet.y() - 1
                            && Pos.of(face).distance(player) <= 3.5) {
                        nearFloor = true;
                    }
                }
            }
            if (standingOnLeaf && (!highDrop || nearFloor)) {
                probe = below;
                probeUntil = player.tick() + 23;
                return Controls.look(player.yaw(), 90).sneaking();
            }
        }
        for (var face : player.view().blocks()) {
            if (face.y() != feet.y() - 1 || !face.block().endsWith("_leaves")
                    || !face.face().equals("up") || Pos.of(face).distance(player) > 2
                    || Math.abs(face.x() + 0.5 - player.x()) < 0.88
                    && Math.abs(face.z() + 0.5 - player.z()) < 0.88) {
                continue;
            }
            probe = Pos.of(face);
            probeUntil = player.tick() + 20;
            return probe.aim(player).sneaking();
        }
        return null;
    }

    private void find(Observation player, boolean escapingCave) {
        avoid.values().removeIf(until -> until <= player.tick());
        var feet = Pos.feet(player);
        double best = Double.POSITIVE_INFINITY;
        for (var face : player.view().blocks()) {
            if (!log(face.block())) {
                continue;
            }
            Pos pos = Pos.of(face);
            double distance = pos.distance(player);
            if (escapingCave && (pos.y() < feet.y() - 1 || pos.y() > feet.y() + 1 || distance > 4.5)) {
                continue;
            }
            double height = Math.abs(pos.y() + 0.5 - player.eyeY());
            double cost = distance + height * 1.25;
            if (cost < best && !avoid.containsKey(pos) && height < 4.5 + distance * 0.6) {
                best = cost;
                target = pos;
            }
        }
        if (target != null) {
            initialLogs = logs(player);
            bestTargetDist = target.distance(player);
            lastTargetProgress = player.tick();
            deadline = player.tick() + 235 + (int) (target.distance(player) * 12);
        }
    }

    private void forget(Observation player, boolean failed) {
        if (target != null) {
            int duration = failed ? 420 : 60;
            avoid.put(target, player.tick() + duration);
            if (failed && mining == 0) {
                avoid.put(target.offset(0, 1, 0), player.tick() + duration);
                avoid.put(target.offset(0, -1, 0), player.tick() + duration);
                var feet = Pos.feet(player);
                if (failSpot == null || failSpot.distance(player) > 4.5
                        || Math.abs(failSpot.y() - feet.y()) > 1) {
                    failSpot = feet;
                    consecutiveFails = 1;
                } else if (++consecutiveFails >= 2) {
                    int pause = feet.y() < 56 ? 220 : feet.y() < 60 || consecutiveFails >= 4 ? 380 : 120;
                    exploreUntil = Math.max(exploreUntil, player.tick() + pause);
                }
            }
        }
        if (!failed) {
            leafProbeAfter = 0;
        }
        target = null;
        mining = 0;
        pickupUntil = 0;
        stuck = 0;
        leafStuck = 0;
        navUntil = 0;
        bestTargetDist = Double.POSITIVE_INFINITY;
    }
}
