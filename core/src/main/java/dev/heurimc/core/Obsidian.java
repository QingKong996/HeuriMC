package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Obsidian {
    private static final String OBSIDIAN = "minecraft:obsidian";
    private static final String WATER = "minecraft:water_bucket";
    private static final String LAVA = "minecraft:lava";
    private final OreMiner tunnel = new OreMiner(-54);
    private final Navigator shore = new Navigator();
    private final Map<Pos, Integer> cooled = new HashMap<>();
    private final Map<Pos, Integer> missed = new HashMap<>();
    private final Map<Pos, Integer> skipped = new HashMap<>();
    private Pos lake;
    private Pos source;
    private Pos target;
    private int attempts;
    private int poured;
    private int draining;
    private int deadline;
    private int approachUntil;
    private int approachDeadline;
    private Pos deposit;
    private int picked;
    private int pickupUntil;
    private int scan;
    private boolean mining;
    private Pos wetTarget;
    private int toolBefore;
    private int waterAfter;
    private int stopDigging;

    boolean digging(Observation player) {
        return target != null && mining && player.tick() <= deadline
                && (Backpack.occupied(player) < 36 || player.count(OBSIDIAN) > 0);
    }

    Controls tend(Observation player) {
        if (source == null) {
            return player.tick() < draining ? player.still().sneaking() : null;
        }
        int age = player.tick() - poured;
        if (wetTarget != null && age >= 2 && player.count(WATER) == 0) {
            var pick = player.find("minecraft:diamond_pickaxe"::equals);
            if (stopDigging == 0 && (pick == null || pick.durability() < toolBefore
                    || player.count(OBSIDIAN) > picked || source.distance(player) > 1.5 || age > 220)) {
                stopDigging = age + 12;
            }
            if (stopDigging == 0) {
                if (pick.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, pick.slot()).sneaking();
                }
                var mine = Pos.aim(player, wetTarget.x() + 0.5, wetTarget.y() + 0.92,
                        wetTarget.z() + 0.5).sneaking();
                return mine.mine();
            }
            if (age < stopDigging) {
                return wetTarget.aim(player).sneaking();
            }
        }
        if (player.count(WATER) > 0 && age > 4 || age > (wetTarget != null ? 310 : 110)) {
            var look = wetTarget != null ? wetTarget : lake;
            if (wetTarget != null) {
                wetTarget = null;
                target = null;
                mining = false;
                stopDigging = 0;
            }
            source = null;
            draining = player.tick() + (age < 10 ? 0 : 45);
            scan = 5;
            return look.aim(player).sneaking();
        }
        var aim = Pos.aim(player, source.x() + 0.5, source.y() + 0.6, source.z() + 0.5);
        var bucket = player.find("minecraft:bucket"::equals);
        if (age < 14 || bucket == null) {
            return aim.sneaking();
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot()).sneaking();
        }
        var hit = player.view().crosshair();
        if (age % 5 == 4 && source.distance(player) < 4
                && (player.inWater() || hit != null && hit.block().equals("minecraft:water"))) {
            return aim.interact().sneaking();
        }
        boolean closer = source.distance(player) > 1.6 && !Explore.unsafe(player, aim.yaw());
        return closer ? aim.move(true, player.inWater()) : aim.sneaking();
    }

    Controls step(Observation player) {
        if (target != null) {
            return extract(player);
        }
        if (player.tick() % 100 == 0) {
            skipped.values().removeIf(end -> end < player.tick());
            cooled.values().removeIf(end -> end < player.tick());
            missed.values().removeIf(end -> end < player.tick());
        }
        double nearest = 13;
        for (var face : player.view().blocks()) {
            if (!face.block().equals(OBSIDIAN)) {
                continue;
            }
            Pos pos = Pos.of(face);
            if (supporting(player, pos)) {
                continue;
            }
            double distance = Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY());
            if (distance < nearest && skipped.getOrDefault(pos, -1) < player.tick()) {
                nearest = distance;
                if (distance < 4.15) {
                    target = pos;
                } else if (Math.abs(pos.y() + 1 - player.y()) < 2 && deposit == null) {
                    deposit = pos;
                    approachDeadline = player.tick() + 210;
                }
            }
        }
        if (target != null) {
            deposit = null;
            approachUntil = player.tick() + 34;
            deadline = player.tick() + 319;
            picked = player.count(OBSIDIAN);
            mining = false;
            return target.aim(player);
        }
        if (deposit != null) {
            if (player.tick() < approachDeadline && deposit.distance(player) > 2.8) {
                return shore.toward(player, deposit.x() + 0.5, deposit.z() + 0.5, 2.5);
            }
            skipped.put(deposit, player.tick() + 240);
            deposit = null;
            scan = 5;
        }
        if (scan > 0) {
            return Controls.look(--scan * 72, 41);
        }
        if (player.onGround() && player.count(WATER) > 0) {
            var pour = cool(player);
            if (pour != null) {
                return pour;
            }
        }
        return tunnel.step(player);
    }

    private Controls cool(Observation player) {
        if (lake == null || attempts++ > 65) {
            if (lake != null) {
                cooled.put(lake, player.tick() + 200);
            }
            lake = null;
            attempts = 0;
            double best = 7;
            for (var face : player.view().blocks()) {
                if (!face.block().equals(LAVA) || !face.face().equals("up")
                        || face.y() >= player.y() || face.y() < player.y() - 2.1) {
                    continue;
                }
                Pos pos = Pos.of(face);
                if (pos.distance(player) < best && cooled.getOrDefault(pos, -1) < player.tick()) {
                    best = pos.distance(player);
                    lake = pos;
                }
            }
        }
        if (lake == null) {
            return null;
        }
        if (lake.distance(player) > 3.2 && attempts < 48) {
            return shore.toward(player, lake.x() + 0.5, lake.z() + 0.5, 2.8);
        }
        Pos best = null;
        double nearest = 3.7;
        for (var face : player.view().blocks()) {
            if (!face.face().equals("up") || face.y() < lake.y() || face.y() > lake.y() + 1
                    || Mining.liquid(face.block()) || Mining.vegetation(face.block())) {
                continue;
            }
            Pos position = Pos.of(face);
            double distance = Math.hypot(face.x() - lake.x(), face.z() - lake.z());
            double score = distance + 0.25 * position.distance(player);
            if (score < nearest && position.distance(player) < 3.5 && missed.getOrDefault(position, -1) < player.tick()) {
                nearest = score;
                best = position;
            }
        }
        if (best == null) {
            return Pos.aim(player, (player.x() + lake.x() + 0.5) / 2, lake.y(), (player.z() + lake.z() + 0.5) / 2);
        }
        var equip = Mining.equip(player, player.find(WATER::equals));
        if (equip != null) {
            return equip;
        }
        var aim = Pos.aim(player, best.x() + 0.5, best.y() + 1, best.z() + 0.5);
        var hit = player.view().crosshair();
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        if (!best.matches(hit) || !hit.face().equals("up")) {
            missed.put(best, player.tick() + 135);
            return lake.aim(player);
        }
        source = best.offset(0, 1, 0);
        poured = player.tick();
        cooled.put(lake, player.tick() + 450);
        attempts = 70;
        return player.still().interact();
    }

    private static boolean supporting(Observation player, Pos pos) {
        return pos.y() < player.y() && Math.abs(pos.x() + 0.5 - player.x()) < 0.82
                && Math.abs(pos.z() + 0.5 - player.z()) < 0.82;
    }

    private Controls soak(Observation player) {
        var water = player.find(WATER::equals);
        var pick = player.find("minecraft:diamond_pickaxe"::equals);
        var feet = Pos.feet(player);
        if (water == null || pick == null || player.tick() > approachUntil
                || feet.distance(player) > 0.65 || target.y() != feet.y() - 1
                || target.distance(player) > 1.6) {
            waterAfter = player.tick() + 55;
            return target.aim(player).sneaking();
        }
        if (feet.distance(player) > 0.12) {
            return feet.aim(player).move(true, false).sneaking();
        }
        var down = Controls.look(player.yaw(), 90).sneaking();
        if (!Mining.aligned(player, down)) {
            return down;
        }
        var hit = player.view().crosshair();
        if (!feet.offset(0, -1, 0).matches(hit) || !hit.face().equals("up") || !Navigator.dryGround(hit.block())) {
            waterAfter = player.tick() + 55;
            return target.aim(player).sneaking();
        }
        if (water.slot() != player.selectedSlot()) {
            return Crafting.equip(player, water.slot()).sneaking();
        }
        wetTarget = target;
        source = feet;
        poured = player.tick();
        toolBefore = pick.durability();
        stopDigging = 0;
        return down.interact();
    }

    private Controls extract(Observation player) {
        if (player.count(OBSIDIAN) > picked || player.tick() > deadline || supporting(player, target)) {
            skipped.put(target, player.tick() + 250);
            target = null;
            scan = 5;
            return player.still();
        }
        var hit = player.view().crosshair();
        var aim = Pos.aim(player, target.x() + 0.5, target.y() + 0.95, target.z() + 0.5);
        Pos feet = Pos.feet(player);
        if (!mining && player.tick() >= waterAfter && player.onGround()
                && target.y() == feet.y() - 1 && target.distance(player) <= 1.6
                && Math.abs(target.x() - feet.x()) <= 1 && Math.abs(target.z() - feet.z()) <= 1) {
            return soak(player);
        }
        if (target.matches(hit) && hit.block().equals(OBSIDIAN)) {
            if (!mining && player.tick() < approachUntil && player.onGround() && target.distance(player) > 1.2
                    && target.y() == Pos.feet(player).y() - 1 && !Explore.unsafe(player, aim.yaw())) {
                return aim.move(true, false).sneaking();
            }
            mining = true;
            pickupUntil = player.tick() + 45;
            return Mining.breakBlock(player).sneaking();
        }
        if (!Mining.aligned(player, aim)) {
            return aim.sneaking();
        }
        if (!mining && hit != null && hit.y() >= Pos.feet(player).y() && Navigator.dryGround(hit.block())
                && !hit.block().equals("minecraft:bedrock") && !hit.block().equals(OBSIDIAN)
                && !supporting(player, Pos.of(hit)) && !Explore.unsafe(player, player.yaw())) {
            return Mining.breakBlock(player).sneaking();
        }
        if (mining && player.tick() < pickupUntil) {
            for (var entity : player.view().entities()) {
                if (OBSIDIAN.equals(entity.item())) {
                    aim = entity.aim(player);
                    break;
                }
            }
            return aim.move(target.distance(player) > 0.52 && !Explore.unsafe(player, aim.yaw()), false).sneaking();
        }
        skipped.put(target, player.tick() + 160);
        target = null;
        return player.still();
    }
}
