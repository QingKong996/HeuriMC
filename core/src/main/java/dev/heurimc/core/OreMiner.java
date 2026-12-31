package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class OreMiner {
    private final Shaft shaft = new Shaft();
    private final Map<Pos, Integer> skip = new HashMap<>();
    private final Map<Pos, Integer> visited = new HashMap<>();
    private final int depth;
    private final String ore;
    private final String drop;
    private Pos target;
    private int deadline;
    private int lastLevel = Integer.MAX_VALUE;
    private int nextDescent;
    private int scan;
    private int chase;
    private int ignoreDrops;
    private int heading;
    private int stalled;
    private Pos previous;
    private int atLevel;
    private int mined;
    private int before;
    private int wetUntil;
    private int scanLevel = Integer.MAX_VALUE;

    OreMiner(int depth, String ore, String drop) {
        this.depth = depth;
        this.ore = ore;
        this.drop = drop;
    }

    Controls step(Observation player) {
        if (player.inWater()) {
            wetUntil = player.tick() + 240;
            shaft.follow(heading);
            return Controls.look(heading, -8).move(true, true);
        }
        var feet = Pos.feet(player);
        if (!player.onGround()) {
            return player.still();
        }
        if (feet.y() < lastLevel) {
            lastLevel = feet.y();
            atLevel = player.tick();
        }
        if (scanLevel != feet.y()) {
            scanLevel = feet.y();
            scan = 4;
        }
        if (mined > 0 && target != null && player.count(drop) > before) {
            target = null;
            mined = 0;
            scan = 6;
        }
        if (player.tick() >= ignoreDrops) {
            for (var entity : player.view().entities()) {
                if (!drop.equals(entity.item())) {
                    continue;
                }
                if (++chase > 35) {
                    ignoreDrops = player.tick() + 100;
                    break;
                }
                var aim = entity.aim(player);
                if (Explore.unsafe(player, aim.yaw())) {
                    continue;
                }
                double distance = Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z());
                return aim.move(distance > 0.48, entity.hitY() > player.y() + 1.6).sneaking();
            }
        }
        chase = 0;
        if (target != null && player.tick() > deadline) {
            skip.put(target, player.tick() + 240);
            target = null;
        }
        if (target == null) {
            find(player);
        }
        if (target != null) {
            var aim = target.aim(player);
            var hit = player.view().crosshair();
            if (target.matches(hit) && hit.block().endsWith(ore)) {
                if (mined == 0) {
                    before = player.count(drop);
                }
                mined = player.tick();
                return Mining.breakBlock(player);
            }
            if (mined > 0 && !visible(player) && player.tick() - mined <= 18
                    && target.distance(player) < 3.5 && !Explore.unsafe(player, aim.yaw())) {
                return aim.move(target.distance(player) > 0.65, false).sneaking();
            }
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            if (hit == null || Mining.liquid(hit.block()) || target.matches(hit) || !visible(player)) {
                skip.put(target, player.tick() + 100);
                if (mined > 0) {
                    scan = 6;
                    mined = 0;
                }
                target = null;
            } else if (hit.y() >= feet.y() && !hit.block().equals("minecraft:bedrock")) {
                return Mining.breakBlock(player);
            } else {
                return aim.move(true, false).sneaking();
            }
        }
        if (scan > 0) {
            scan--;
            return scan >= 4 ? Controls.look(player.yaw(), scan == 4 ? -65 : 68) : Controls.look(90 * scan, 15);
        }
        if (feet.y() > depth && player.tick() >= nextDescent && player.tick() >= wetUntil) {
            if (player.tick() - atLevel < 185) {
                return shaft.descend(player);
            }
            nextDescent = player.tick() + 320;
            atLevel = nextDescent;
            shaft.follow(heading);
        }
        return tunnel(player, feet);
    }

    private boolean visible(Observation player) {
        for (var face : player.view().blocks()) {
            if (target.matches(face) && face.block().endsWith(ore)) {
                return true;
            }
        }
        return false;
    }

    private void find(Observation player) {
        var pick = Mining.pick(player);
        if (pick == null || pick.item().equals("minecraft:wooden_pickaxe")) {
            return;
        }
        double nearest = 4.2;
        skip.values().removeIf(tick -> tick <= player.tick());
        for (var face : player.view().blocks()) {
            if (!face.block().endsWith(ore)) {
                continue;
            }
            var pos = Pos.of(face);
            double distance = Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY());
            if (distance < nearest && !skip.containsKey(pos)) {
                nearest = distance;
                target = pos;
                mined = 0;
                deadline = player.tick() + 175;
            }
        }
    }

    private Controls tunnel(Observation player, Pos feet) {
        if (feet.equals(previous)) {
            stalled++;
        } else {
            if (previous != null) {
                visited.put(previous, player.tick() + 2200);
                visited.values().removeIf(until -> until <= player.tick());
            }
            previous = feet;
            stalled = 0;
            if (visited.containsKey(feet)) {
                heading = (heading + 90) % 360;
            }
            if (feet.y() <= depth + 3) {
                scan = 5;
                return Controls.look(heading, -75);
            }
        }
        if (stalled > 140 || Explore.unsafe(player, heading)) {
            heading = (heading + 90) % 360;
            stalled = 0;
            return Controls.look(heading, 0);
        }
        int dx = (int) Math.round(-Math.sin(Math.toRadians(heading)));
        int dz = (int) Math.round(Math.cos(Math.toRadians(heading)));
        Pos front = feet.offset(dx, 0, dz);
        Pos upper = front.offset(0, 1, 0);
        var hit = player.view().crosshair();
        if (front.matches(hit) || upper.matches(hit)) {
            if (Mining.liquid(hit.block()) || hit.block().equals("minecraft:bedrock")) {
                heading = (heading + 90) % 360;
                return Controls.look(heading, 0);
            }
            return Mining.breakBlock(player);
        }
        for (var face : player.view().blocks()) {
            if (front.matches(face) || upper.matches(face)) {
                return Pos.of(face).aim(player);
            }
        }
        var ahead = Pos.aim(player, front.x() + 0.5, feet.y(), front.z() + 0.5);
        if (!Mining.aligned(player, ahead)) {
            return ahead;
        }
        if (hit != null && hit.x() == front.x() && hit.z() == front.z() && hit.y() < feet.y()
                && hit.y() >= feet.y() - 2 && hit.face().equals("up") && !Mining.liquid(hit.block())) {
            return ahead.move(true, false);
        }
        if (hit != null && hit.y() >= feet.y() && !Mining.liquid(hit.block())
                && !hit.block().equals("minecraft:obsidian") && !hit.block().equals("minecraft:bedrock")) {
            return Mining.breakBlock(player);
        }
        if (stalled % 8 == 7) {
            return Controls.look(heading, 0);
        }
        return ahead;
    }
}
