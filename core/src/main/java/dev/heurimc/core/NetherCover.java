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
    private SeenEntity piglin;
    private int piglinSeen = -100;
    private int closeAt = -100;
    private int braceUntil;
    private int shotAt = -100;

    void observe(Observation player, int struckAt, boolean shieldHit) {
        int now = player.tick();
        if (now % 20 == 0) {
            footing.values().removeIf(until -> until <= now);
        }
        var feet = Pos.feet(player);
        if (player.onGround() && !player.inLava() && feet.distance(player) < 0.3) {
            footing.put(feet, now + 90);
        } else if (player.onGround() && !player.inLava() && player.pitch() > 38) {
            // A footing check can confirm support even when crossing the edge of a tile.
            for (var face : player.view().blocks()) {
                if (face.x() == feet.x() && face.z() == feet.z() && face.y() == feet.y() - 1 && face.face().equals("up")
                        && Navigator.dryGround(face.block()) && !Mining.falling(face.block())) {
                    footing.put(feet, now + 90);
                    break;
                }
            }
        }
        if (support != null && !building(player)) {
            support = null;
        }
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:piglin") && entity.distance(player) < 8
                    && (now != piglinSeen || entity.distance(player) < piglin.distance(player))) {
                piglin = entity;
                piglinSeen = now;
            }
        }
        if (piglin == null || now - piglinSeen > 12) {
            return;
        }
        if (piglinSeen == now && piglin.distance(player) < 4.6) {
            if (approachingPiglin(player, piglin)) {
                braceUntil = Math.max(braceUntil, now + 18);
            }
            closeAt = now;
        }
        if (now - struckAt < 30 && struckAt > shotAt) {
            shotAt = struckAt;
            braceUntil = Math.max(braceUntil, struckAt + 30);
        }
        if (shieldHit && (now < braceUntil || now - shotAt <= 72)) {
            shotAt = now;
            braceUntil = now + (piglin.distance(player) < 4 ? 8 : 0);
        }
    }

    private static boolean wearingGold(Observation player) {
        return player.inventory().stream().anyMatch(stack ->
                stack.slot() >= 36 && stack.slot() < 40 && stack.item().startsWith("minecraft:golden_"));
    }

    boolean approachingPiglin(Observation player, SeenEntity entity) {
        return entity.type().equals("minecraft:piglin") && player.tick() - closeAt > 40
                && entity.distance(player) < 4.6 && !wearingGold(player);
    }

    SeenEntity guardPiglin(Observation player) {
        int now = player.tick();
        if (piglin == null || piglin.distance(player) > 9) {
            return null;
        }
        // Eating can hide the shooter for an entire reload. Predict only one follow-up near the last sighting.
        int elapsed = now - shotAt;
        boolean reloaded = elapsed >= 39 && elapsed <= 72 && piglinSeen >= shotAt - 12;
        return now < braceUntil && now - piglinSeen <= 24 || reloaded ? piglin : null;
    }

    Controls backstep(Observation player, Controls aim) {
        // Back up only along recently witnessed, level ground.
        double angle = Math.toRadians(aim.yaw());
        Pos behind = new Pos((int) Math.floor(player.x() + Math.sin(angle)), Pos.feet(player).y(),
                (int) Math.floor(player.z() - Math.cos(angle)));
        if (player.onGround() && !player.horizontalCollision() && footing.getOrDefault(behind, 0) > player.tick()
                && !Explore.unsafe(player, aim.yaw() + 180)) {
            return aim.retreat().sneaking();
        }
        return null;
    }

    Controls shield(Observation player, Controls aim) {
        var step = backstep(player, aim);
        if (step != null) {
            aim = step;
        }
        return player.equipped("minecraft:shield") ? aim.interact().sneaking() : aim.sneaking();
    }

    boolean building(Observation player) {
        return support != null && player.tick() < buildUntil && player.onGround() && origin.equals(Pos.feet(player));
    }

    Controls screen(Observation player, SeenEntity enemy, boolean lull, boolean withdrawing) {
        int now = player.tick();
        if (support == null) {
            if (now < retry || !lull || enemy == null || !enemy.type().equals("minecraft:blaze")
                    || !player.onGround() || player.health() >= (withdrawing ? 16 : 15)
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
            buildUntil = now + 21;
            retry = now + 40;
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
            retry = now + 140;
            recoverUntil = now + 90;
            return look;
        }
        var stack = player.find(Mining::filler);
        if (stack == null || player.view().targeted() != null || !support.matches(hit)
                || !hit.face().equals("up") || !Navigator.dryGround(hit.block()) || Mining.falling(hit.block())) {
            support = null;
            return null;
        }
        if (support.y() < origin.y()) {
            if (!openFlank(player)) {
                support = null;
                return null;
            }
            // A few centimetres of overlap with the player's body can reject the first block.
            if (Math.abs(support.x() + 0.5 - player.x()) < 0.82 && Math.abs(support.z() + 0.5 - player.z()) < 0.82) {
                return look.retreat();
            }
            footing.remove(support.offset(0, 1, 0));
        }
        var equip = Mining.equip(player, stack);
        if (equip != null) {
            return equip.sneaking();
        }
        support = support.offset(0, 1, 0);
        placeAfter = now + 3;
        return look.interact();
    }

    private boolean openFlank(Observation player) {
        int dx = support.x() - origin.x();
        int dz = support.z() - origin.z();
        for (var face : player.view().blocks()) {
            int x = face.x() - support.x();
            int z = face.z() - support.z();
            if (face.y() == support.y() && Math.abs(x) + Math.abs(z) == 1 && dx * z != dz * x
                    && face.face().equals("up") && Navigator.dryGround(face.block()) && !Mining.falling(face.block())) {
                return true;
            }
        }
        return false;
    }

    boolean sheltered(Observation player) {
        return player.tick() < recoverUntil && player.onGround() && origin.equals(Pos.feet(player))
                && player.health() < 16;
    }
}
