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
    private int initialLogs;
    private int chasing;
    private int ignoreDrops;
    private int nextProbe;
    private int probeUntil;
    private Pos probe;
    private int withoutWood;
    private int lastStock;

    static boolean log(String item) {
        return item.endsWith("_log");
    }

    static int logs(Observation player) {
        return player.count(GatherWood::log);
    }

    boolean swimmingToTree(Observation player) {
        return target != null && target.distance(player) < 10 && player.tick() < deadline
                && player.air() >= 275 && logs(player) <= initialLogs;
    }

    Controls step(Observation player) {
        if (player.inWater() && player.air() < 200) {
            if (target != null) {
                forget(player);
            }
            return explore.step(player);
        }
        if (target != null && (player.tick() >= deadline || logs(player) > initialLogs)) {
            forget(player);
        }
        for (var entity : player.view().entities()) {
            if (entity.item() != null && log(entity.item()) && player.tick() >= ignoreDrops) {
                if (++chasing > 55) {
                    chasing = 0;
                    ignoreDrops = player.tick() + 140;
                    break;
                }
                var look = Pos.aim(player, entity.hitX(), entity.hitY(), entity.hitZ());
                if (!Explore.unsafe(player, look.yaw())) {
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
            lastStock = stock;
            withoutWood = 0;
        }
        withoutWood++;
        if (probe != null || withoutWood > 85 && (target == null || target.distance(player) > 3.2)) {
            var below = inspectCanopy(player);
            if (below != null) {
                if (target != null) {
                    forget(player);
                }
                return below;
            }
        }
        if (target == null) {
            find(player);
        }
        if (target == null) {
            return explore.step(player);
        }
        double distance = target.distance(player);
        var cross = player.view().crosshair();
        var aim = target.aim(player);
        if (target.matches(cross) && log(cross.block())) {
            mining++;
            return aim.move(distance > 1.65, player.inWater() && !player.onGround()).mine();
        }
        if (mining >= 45 && pickupUntil == 0) {
            pickupUntil = player.tick() + 40;
        }
        if (pickupUntil > 0) {
            if (player.tick() < pickupUntil) {
                return aim.move(distance > 0.42, Explore.jump(player));
            }
            forget(player);
            return explore.step(player);
        }
        stuck = player.horizontalCollision() ? stuck + 1 : Math.max(0, stuck - 1);
        if (Explore.unsafe(player, aim.yaw()) || stuck > 75) {
            forget(player);
            return explore.step(player);
        }
        if (distance > 3.2 && !player.inWater() && !Explore.support(player, aim.yaw())) {
            return navigator.toward(player, target.x() + 0.5, target.z() + 0.5, 2.5);
        }
        if (cross != null && Math.abs(aim.pitch() - player.pitch()) < 5
                && Math.cos(Math.toRadians(aim.yaw() - player.yaw())) > 0.99) {
            if (log(cross.block())) {
                target = Pos.of(cross);
                mining = 0;
                return target.aim(player);
            }
            if (cross.block().endsWith("_leaves") || cross.block().endsWith("_grass")
                    || cross.block().equals("minecraft:vine") || cross.block().equals("minecraft:fern")) {
                return aim.move(distance > 1.7, player.inWater()).mine();
            }
            if ((cross.block().equals("minecraft:dirt") || cross.block().equals("minecraft:grass_block"))
                    && cross.y() >= player.y() && Pos.of(cross).distance(player) < distance + 0.6) {
                return aim.mine();
            }
        }
        return aim.move(distance > 0.9, Explore.jump(player));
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
            for (var face : player.view().blocks()) {
                if (below.matches(face) && face.block().endsWith("_leaves") && face.face().equals("up")) {
                    probe = below;
                    probeUntil = player.tick() + 23;
                    return Controls.look(player.yaw(), 90).sneaking();
                }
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

    private void find(Observation player) {
        avoid.values().removeIf(until -> until <= player.tick());
        double best = Double.POSITIVE_INFINITY;
        for (var face : player.view().blocks()) {
            if (!log(face.block())) {
                continue;
            }
            Pos pos = Pos.of(face);
            double height = Math.abs(pos.y() + 0.5 - player.eyeY());
            double distance = pos.distance(player);
            double cost = distance + height * 1.25;
            if (cost < best && !avoid.containsKey(pos) && height < 4 + distance * 0.6) {
                best = cost;
                target = pos;
            }
        }
        if (target != null) {
            initialLogs = logs(player);
            deadline = player.tick() + 235 + (int) (target.distance(player) * 9);
        }
    }

    private void forget(Observation player) {
        avoid.put(target, player.tick() + 240);
        target = null;
        mining = 0;
        pickupUntil = 0;
        stuck = 0;
    }
}
