package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class NightShelter {
    private final Shaft shaft = new Shaft();
    private final Pillar exit = new Pillar();
    private final Map<Pos, Integer> badSpots = new HashMap<>();
    private final Map<Pos, Integer> seenLava = new HashMap<>();
    private Pos start;
    private Pos coveredShaft;
    private int digUntil;
    private int dawn;
    private int retry;
    private int coverUntil;
    private Pos ceiling;
    private Pos anchor;
    private int nextUse;
    private int lastTick = -100;
    private int lastDepth;
    private int digNoSwing;
    private int digProgressTick;
    private int coverSweeps;

    boolean active() {
        return start != null || coveredShaft != null;
    }

    private Controls waitInShaft(Observation player) {
        int now = player.tick();
        var feet = Pos.feet(player);
        if (!player.onGround() || player.inWater() || player.burning() || player.inLava()
                || player.freezing() || Combat.immediateThreat(player)
                || coveredShaft != null && (now >= dawn || !coveredShaft.equals(feet))) {
            coveredShaft = null;
            return null;
        }
        if (coveredShaft == null) {
            int time = now % 24000;
            if (time < 11700 || time > 22900 || player.pitch() > -80
                    || feet.distance(player) > 0.24 || !roofed(player, feet)) {
                return null;
            }
            coveredShaft = feet;
            dawn = now + 24300 - time;
        }
        return Controls.look(player.yaw(), -90).sneaking();
    }

    private static boolean roofed(Observation player, Pos feet) {
        var hit = player.view().crosshair();
        if (hit == null || !hit.face().equals("down") || !Navigator.dryGround(hit.block())
                || Mining.falling(hit.block())
                || !feet.offset(0, 3, 0).matches(hit) && !feet.offset(0, 2, 0).matches(hit)) {
            return false;
        }
        int wallY = hit.y() - 1;
        int sides = 0;
        for (var face : player.view().blocks()) {
            int dx = face.x() - feet.x();
            int dz = face.z() - feet.z();
            if (Math.abs(dx) + Math.abs(dz) != 1) {
                continue;
            }
            if (Mining.liquid(face.block()) && Math.abs(face.y() - feet.y()) <= 3) {
                return false;
            }
            if (face.y() == wallY && Navigator.dryGround(face.block())) {
                sides |= dx > 0 ? 1 : dx < 0 ? 2 : dz > 0 ? 4 : 8;
            }
        }
        return sides == 15;
    }

    Controls step(Observation player, Workshop shop) {
        return step(player, shop, false);
    }

    Controls step(Observation player, Workshop shop, boolean ascending) {
        if (start == null && (ascending || coveredShaft != null)) {
            var wait = waitInShaft(player);
            if (wait != null) {
                return wait;
            }
        }
        int now = player.tick();
        var feet = Pos.feet(player);
        if (now % 64 == 0) {
            if (!badSpots.isEmpty()) {
                badSpots.values().removeIf(until -> until <= now);
            }
            if (!seenLava.isEmpty()) {
                seenLava.values().removeIf(until -> until <= now);
            }
        }
        observeLava(player, feet, now);
        if (player.inWater() || player.inLava() || player.burning() || player.freezing()) {
            if (start != null && start.y() - feet.y() <= 0) {
                badSpots.put(start, now + 1200);
            }
            reset(now, 120);
            return null;
        }
        if (start != null && now - lastTick > 20 && start.y() - feet.y() <= 0) {
            reset(now, 40);
        }
        lastTick = now;
        if (start == null) {
            int time = now % 24000;
            if (now < retry || time < 11700 || time > 21700 || !player.onGround() || player.y() < 58
                    || player.equipped("minecraft:shield")
                    && player.find(item -> item.endsWith("_sword")) != null && Food.ready(player) >= 18) {
                return null;
            }
            if (badSpots.getOrDefault(feet, 0) > now) {
                return null;
            }
            if (liquidAdjacent(player, feet, now)) {
                badSpots.put(feet, now + 600);
                retry = now + 45;
                return null;
            }
            var pack = shop.pack(player);
            if (pack != null) {
                return pack;
            }
            var down = Controls.look(player.yaw(), 90);
            if (!Mining.aligned(player, down)) {
                return down;
            }
            var hit = player.view().crosshair();
            if (hit != null && feet.matches(hit) && Mining.vegetation(hit.block())) {
                return player.still().mine();
            }
            if (liquidAdjacent(player, feet, now)) {
                badSpots.put(feet, now + 600);
                retry = now + 45;
                return null;
            }
            if (!feet.offset(0, -1, 0).matches(hit) || !ground(player, hit.block())) {
                badSpots.put(feet, now + 300);
                retry = now + 45;
                return null;
            }
            start = feet;
            digUntil = now + (Mining.pick(player) == null ? 860 : 560);
            dawn = now + 24300 - time;
            lastDepth = 0;
            digNoSwing = 0;
            digProgressTick = now;
            coverSweeps = 0;
        }
        if (start.distance(player) > 3 || now > dawn + 650 || feet.y() < start.y() - 6) {
            reset(now, 120);
            return null;
        }
        int depth = start.y() - feet.y();
        if (now >= dawn) {
            if (player.onGround() && depth <= 0) {
                reset(now, 120);
                return null;
            }
            var stack = player.find(NightShelter::building);
            return stack != null && now < dawn + 140 ? exit.rise(player, stack) : exit.climb(player);
        }
        if (now < digUntil && depth < 4 && coverUntil == 0) {
            if (depth > lastDepth) {
                lastDepth = depth;
                digNoSwing = 0;
                digProgressTick = now;
            }
            if (lavaWithin(player, feet, now, 2, 2, Math.max(1, depth))
                    || depth == 0 && liquidAdjacent(player, feet, now)) {
                return abortDig(player, feet, depth, now);
            }
            var hit = player.view().crosshair();
            if (hit != null && Mining.vegetation(hit.block()) && hit.y() >= feet.y()
                    && hit.y() <= feet.y() + 1 && Pos.of(hit).distance(player) < 2.3) {
                digNoSwing = 0;
                return player.still().mine().sneaking();
            }
            var dig = shaft.descend(player).sneaking();
            if (dig.attack() && hit != null && liquidNearBlock(player, Pos.of(hit), now)) {
                return abortDig(player, feet, depth, now);
            }
            digNoSwing = dig.attack() ? 0 : digNoSwing + 1;
            if (depth == 0 && (digNoSwing >= 55 || now - digProgressTick > 160)) {
                badSpots.put(start, now + 1800);
                badSpots.put(feet, now + 1800);
                reset(now, 90);
                return null;
            }
            int progressLimit = Mining.pick(player) == null && hit != null && hardGround(hit.block()) ? 380 : 220;
            if (depth > 0 && depth < 3 && (digNoSwing >= 85 || now - digProgressTick > progressLimit)) {
                badSpots.put(start, now + 1800);
                dawn = now;
                return player.still().sneaking();
            }
            return dig;
        }
        if (!player.onGround()) {
            return player.still();
        }
        if (depth < 3) {
            badSpots.put(start, now + 1800);
            dawn = now;
            return player.still();
        }
        if (coverUntil == 0) {
            coverUntil = now + 140;
            coverSweeps = 0;
        }
        if (now < coverUntil) {
            var cap = cover(player, shop, feet, depth);
            if (cap != null) {
                return cap;
            }
        }
        return Controls.look(player.yaw(), -80);
    }

    private Controls cover(Observation player, Workshop shop, Pos feet, int depth) {
        if (player.count(NightShelter::building) <= depth) {
            return null;
        }
        var stack = player.find(NightShelter::solidCover);
        boolean canCraftSandstone = stack == null && player.count("minecraft:sand") >= depth + 4;
        if (stack == null && !canCraftSandstone) {
            return null;
        }
        if (anchor != null) {
            if (player.tick() < nextUse) {
                return player.still();
            }
            if (stack == null) {
                return shop.craft(player, Crafting.Recipe.SANDSTONE);
            }
            if (stack.slot() != player.selectedSlot()) {
                return Crafting.equip(player, stack.slot());
            }
            var aim = Pos.aim(player, (anchor.x() + ceiling.x() + 1) / 2.0, anchor.y() + 0.5,
                    (anchor.z() + ceiling.z() + 1) / 2.0);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            var hit = player.view().crosshair();
            boolean matches = anchor.matches(hit) && ceiling.equals(Pos.adjacent(hit));
            anchor = null;
            if (matches) {
                nextUse = player.tick() + 5;
                coverSweeps = 0;
                return player.still().interact();
            }
        }
        if (player.pitch() > -45) {
            return Controls.look(player.yaw(), -60);
        }
        double best = 1.65;
        for (var face : player.view().blocks()) {
            if (!Navigator.dryGround(face.block()) || face.y() != feet.y() + 2
                    || face.face().equals("up") || face.face().equals("down")) {
                continue;
            }
            Pos target = Pos.adjacent(face);
            if (Math.abs(target.x() - feet.x()) + Math.abs(target.z() - feet.z()) > 1
                    || occupied(player, target)) {
                continue;
            }
            double dist = target.distance(player);
            if (dist < best) {
                ceiling = target;
                anchor = Pos.of(face);
                best = dist;
            }
        }
        if (anchor == null) {
            if (++coverSweeps >= 4) {
                coverUntil = player.tick();
                return null;
            }
            return Controls.look(player.yaw() + 90, -55);
        }
        if (stack == null) {
            return shop.craft(player, Crafting.Recipe.SANDSTONE);
        }
        if (stack.slot() != player.selectedSlot()) {
            return Crafting.equip(player, stack.slot());
        }
        return Pos.aim(player, (anchor.x() + ceiling.x() + 1) / 2.0, anchor.y() + 0.5,
                (anchor.z() + ceiling.z() + 1) / 2.0);
    }

    private static boolean occupied(Observation player, Pos pos) {
        for (var face : player.view().blocks()) {
            if (pos.matches(face) && Navigator.dryGround(face.block())) {
                return true;
            }
        }
        return false;
    }

    private Controls abortDig(Observation player, Pos feet, int depth, int now) {
        int ban = depth > 0 ? 1800 : 1200;
        badSpots.put(start, now + ban);
        badSpots.put(feet, now + ban);
        if (depth <= 0) {
            reset(now, 60);
            return null;
        }
        dawn = now;
        var stack = player.find(NightShelter::building);
        return stack != null ? exit.rise(player, stack) : exit.climb(player);
    }

    private void observeLava(Observation player, Pos feet, int now) {
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava")
                    && Math.abs(face.x() - feet.x()) <= 10 && Math.abs(face.z() - feet.z()) <= 10
                    && Math.abs(face.y() - feet.y()) <= 8) {
                seenLava.put(Pos.of(face), now + 400);
            }
        }
    }

    private boolean lavaWithin(Observation player, Pos origin, int now, int radius, int below, int above) {
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava")
                    && Math.abs(face.x() - origin.x()) <= radius && Math.abs(face.z() - origin.z()) <= radius
                    && face.y() >= origin.y() - below && face.y() <= origin.y() + above) {
                return true;
            }
        }
        for (var entry : seenLava.entrySet()) {
            if (entry.getValue() <= now) {
                continue;
            }
            var pos = entry.getKey();
            if (Math.abs(pos.x() - origin.x()) <= radius && Math.abs(pos.z() - origin.z()) <= radius
                    && pos.y() >= origin.y() - below && pos.y() <= origin.y() + above) {
                return true;
            }
        }
        return false;
    }

    private boolean liquidNearBlock(Observation player, Pos target, int now) {
        if (lavaWithin(player, target, now, 1, 1, 1)) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (Mining.liquid(face.block()) && face.y() >= target.y() && face.y() <= target.y() + 1
                    && Math.abs(face.x() - target.x()) + Math.abs(face.z() - target.z()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private boolean liquidAdjacent(Observation player, Pos feet, int now) {
        if (lavaWithin(player, feet, now, 3, 5, 2)) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (Mining.liquid(face.block()) && face.y() >= feet.y() - 2 && face.y() <= feet.y() + 1
                    && Math.abs(face.x() - feet.x()) <= 1 && Math.abs(face.z() - feet.z()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean ground(Observation player, String block) {
        return softGround(block) || Mining.pick(player) != null && hardGround(block);
    }

    private static boolean softGround(String block) {
        return switch (block) {
            case "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
                    "minecraft:rooted_dirt", "minecraft:podzol", "minecraft:mud",
                    "minecraft:clay", "minecraft:moss_block", "minecraft:mycelium",
                    "minecraft:snow_block", "minecraft:dirt_path", "minecraft:farmland",
                    "minecraft:sand", "minecraft:red_sand", "minecraft:gravel" -> true;
            default -> false;
        };
    }

    private static boolean hardGround(String block) {
        return Mining.filler(block) || block.equals("minecraft:stone") || block.equals("minecraft:deepslate")
                || block.equals("minecraft:sandstone") || block.equals("minecraft:red_sandstone")
                || block.equals("minecraft:terracotta") || block.endsWith("_terracotta");
    }

    private static boolean solidCover(String item) {
        return Mining.filler(item) || item.equals("minecraft:sandstone") || item.equals("minecraft:red_sandstone")
                || item.equals("minecraft:terracotta") || item.endsWith("_terracotta")
                || item.equals("minecraft:coarse_dirt") || item.equals("minecraft:rooted_dirt")
                || item.equals("minecraft:mud") || item.equals("minecraft:moss_block");
    }

    private static boolean building(String item) {
        return solidCover(item) || Mining.falling(item);
    }

    private void reset(int now, int delay) {
        start = anchor = null;
        retry = now + delay;
        coverUntil = 0;
        digNoSwing = 0;
        lastDepth = 0;
        coverSweeps = 0;
        shaft.reset();
    }
}
