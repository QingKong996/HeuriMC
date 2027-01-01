package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;

import java.util.HashMap;
import java.util.Map;

final class NetherCover {
    private final Map<Pos, Integer> footing = new HashMap<>();
    private Pos support;
    private Pos origin;
    private int placeAfter;
    private int buildUntil;
    private int retry;
    private int recoverUntil;

    void observe(Observation player) {
        int now = player.tick();
        if (now % 20 == 0) {
            footing.values().removeIf(until -> until <= now);
        }
        var feet = Pos.feet(player);
        if (player.onGround() && !player.inLava() && feet.distance(player) < 0.3) {
            footing.put(feet, now + 90);
        }
        if (now >= buildUntil || !player.onGround() || !feet.equals(origin)) {
            support = null;
        }
    }

    Controls shield(Observation player, Controls aim) {
        // Back up under the shield only along recently walked, level ground.
        double angle = Math.toRadians(aim.yaw());
        Pos behind = new Pos((int) Math.floor(player.x() + Math.sin(angle)), Pos.feet(player).y(),
                (int) Math.floor(player.z() - Math.cos(angle)));
        if (player.onGround() && !player.horizontalCollision() && footing.getOrDefault(behind, 0) > player.tick()) {
            aim = aim.retreat();
        }
        return aim.interact().sneaking();
    }

    Controls screen(Observation player, SeenEntity enemy, boolean lull) {
        int now = player.tick();
        if (support == null) {
            if (now < retry || !lull || enemy == null || !enemy.type().equals("minecraft:blaze")
                    || !player.onGround() || player.health() >= 15
                    || player.count(Mining::filler) < 10) {
                return null;
            }
            origin = Pos.feet(player);
            if (Math.abs(player.y() - origin.y()) > 0.15) {
                return null;
            }
            double yaw = Math.toRadians(enemy.aim(player).yaw());
            int x = (int) Math.floor(player.x() - 1.25 * Math.sin(yaw));
            int z = (int) Math.floor(player.z() + 1.25 * Math.cos(yaw));
            support = new Pos(x, origin.y() - 1, z);
            buildUntil = now + 14;
            retry = now + 140;
        }
        if (now < placeAfter) {
            return player.still().sneaking();
        }
        boolean finished = support.y() > origin.y();
        double y = support.y() + (finished ? 0.5 : 0.99);
        var look = Pos.aim(player, support.x() + 0.5, y, support.z() + 0.5).sneaking();
        if (!Mining.aligned(player, look)) {
            return look;
        }
        // Recheck the top face after the first placement. Never extend a bridge as part of a screen.
        var hit = player.view().crosshair();
        if (finished) {
            boolean placed = support.matches(hit) && Navigator.dryGround(hit.block());
            support = null;
            if (!placed) {
                return null;
            }
            recoverUntil = now + 90;
            return look;
        }
        var stack = player.find(Mining::filler);
        if (stack == null || player.view().targeted() != null || !support.matches(hit)
                || !hit.face().equals("up") || !Navigator.dryGround(hit.block()) || Mining.falling(hit.block())) {
            support = null;
            return null;
        }
        var equip = Mining.equip(player, stack);
        if (equip != null) {
            return equip.sneaking();
        }
        support = support.offset(0, 1, 0);
        placeAfter = now + 3;
        return look.interact();
    }

    boolean sheltered(Observation player) {
        return player.tick() < recoverUntil && player.onGround() && origin.equals(Pos.feet(player))
                && player.health() < 16;
    }
}
