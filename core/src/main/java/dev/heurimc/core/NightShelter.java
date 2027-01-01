package dev.heurimc.core;

final class NightShelter {
    private final Shaft shaft = new Shaft();
    private final Pillar exit = new Pillar();
    private Pos start;
    private int digUntil;
    private int dawn;
    private int retry;
    private int coverUntil;
    private Pos ceiling;
    private Pos anchor;
    private int nextUse;

    Controls step(Observation player, Workshop shop) {
        int now = player.tick();
        if (player.inWater() || player.inLava() || player.burning() || player.freezing()) {
            reset(now);
            return null;
        }
        var feet = Pos.feet(player);
        if (start == null) {
            int time = now % 24000;
            if (now < retry || time < 11700 || time > 21700 || !player.onGround() || player.y() < 58
                    || player.find(item -> item.endsWith("_sword")) != null && Food.ready(player) >= 18) {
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
            if (!feet.offset(0, -1, 0).matches(hit) || !ground(hit.block())) {
                retry = now + 45;
                return null;
            }
            start = feet;
            digUntil = now + 560;
            dawn = now + 24300 - time;
        }
        if (start.distance(player) > 3 || now > dawn + 650 || feet.y() < start.y() - 6) {
            reset(now);
            return null;
        }
        int depth = start.y() - feet.y();
        if (now >= dawn) {
            if (player.onGround() && depth <= 0) {
                reset(now);
                return null;
            }
            var stack = player.find(NightShelter::building);
            return stack != null ? exit.rise(player, stack) : exit.climb(player);
        }
        if (now < digUntil && depth < 4 && coverUntil == 0) {
            return shaft.descend(player).sneaking();
        }
        if (!player.onGround()) {
            return player.still();
        }
        if (depth < 3) {
            dawn = now;
            return player.still();
        }
        if (coverUntil == 0) {
            coverUntil = now + 100;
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
        var stack = player.find(item -> Mining.filler(item) || item.equals("minecraft:sandstone"));
        if (stack == null && player.count("minecraft:sand") >= depth + 4) {
            return shop.craft(player, Crafting.Recipe.SANDSTONE);
        }
        if (stack == null || player.count(NightShelter::building) <= depth) {
            return null;
        }
        if (stack.slot() != player.selectedSlot()) {
            return Crafting.equip(player, stack.slot());
        }
        if (anchor != null) {
            if (player.tick() < nextUse) {
                return player.still();
            }
            var hit = player.view().crosshair();
            boolean matches = anchor.matches(hit) && ceiling.equals(Pos.adjacent(hit));
            anchor = null;
            if (matches) {
                nextUse = player.tick() + 5;
                return player.still().interact();
            }
        }
        if (player.pitch() > -60) {
            return Controls.look(player.yaw(), -80);
        }
        double best = 1.15;
        for (var face : player.view().blocks()) {
            if (!Navigator.dryGround(face.block()) || face.y() != feet.y() + 2
                    || face.face().equals("up") || face.face().equals("down")) {
                continue;
            }
            Pos target = Pos.adjacent(face);
            if (target.distance(player) < best) {
                ceiling = target;
                anchor = Pos.of(face);
                best = target.distance(player);
            }
        }
        if (anchor == null) {
            return Controls.look(player.yaw() + 90, -70);
        }
        return Pos.aim(player, (anchor.x() + ceiling.x() + 1) / 2.0, anchor.y() + 0.5,
                (anchor.z() + ceiling.z() + 1) / 2.0);
    }

    private static boolean ground(String block) {
        return building(block) || block.equals("minecraft:grass_block") || block.equals("minecraft:podzol");
    }

    private static boolean building(String item) {
        return Mining.filler(item) || Mining.falling(item) || item.equals("minecraft:sandstone");
    }

    private void reset(int now) {
        start = anchor = null;
        retry = now + 120;
        coverUntil = 0;
        shaft.reset();
    }
}
