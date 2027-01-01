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
    private float exposedYaw;
    private SeenEntity piglin;
    private int piglinSeen = -100;
    private int closeAt = -100;
    private int braceUntil;
    private int shotAt = -100;
    private Pos impact;
    private int reloadAt;
    private int witherSeen = -100;
    private int witherSince;
    private int witherBlock = -100;
    private int crowdedUntil;
    private int swingAt = -100;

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
        int withers = 0;
        double nearestWither = 4;
        boolean projectile = false;
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:wither_skeleton") && entity.distance(player) <= 3.5) {
                withers++;
                nearestWither = Math.min(nearestWither, entity.distance(player));
            }
            if (entity.type().endsWith("fireball") && entity.distance(player) < 4
                    || entity.type().equals("minecraft:arrow") && entity.distance(player) < 1) {
                projectile = true;
            }
            if (entity.type().equals("minecraft:piglin") && entity.distance(player) < 8
                    && (now != piglinSeen || entity.distance(player) < piglin.distance(player))) {
                piglin = entity;
                piglinSeen = now;
            }
        }
        if (withers > 0) {
            if (now - witherSeen > 8) {
                witherSince = now;
                witherBlock = -100;
            }
            witherSeen = now;
            if (withers > 1) {
                crowdedUntil = now + 8;
            }
            if (shieldHit && nearestWither < 2.5 && !projectile) {
                witherBlock = now;
            }
        }
        if (piglin == null || withers > 0 || now - piglinSeen > 12 && !reloading(player)) {
            return;
        }
        if (piglinSeen == now && piglin.distance(player) < 4.6) {
            if (approachingPiglin(player, piglin)) {
                braceUntil = Math.max(braceUntil, now + 18);
            }
            closeAt = now;
        }
        if (now - struckAt < 12 && struckAt > shotAt) {
            shotAt = struckAt;
            impact = feet;
            reloadAt = shotAt + 32;
            braceUntil = Math.max(braceUntil, struckAt + 30);
        }
        if (shieldHit && (now < braceUntil || now - shotAt <= 72)) {
            shotAt = now;
            impact = feet;
            // A close hit can be followed by another swing. A distant block leaves time for a meal.
            boolean close = piglin.distance(player) < 4.6;
            braceUntil = close ? Math.max(braceUntil, now + 26) : now;
            reloadAt = now + (close ? 32 : 36);
        }
    }

    private static boolean wearingGold(Observation player) {
        return player.inventory().stream().anyMatch(stack ->
                stack.slot() >= 36 && stack.slot() < 40 && stack.item().startsWith("minecraft:golden_"));
    }

    boolean approachingPiglin(Observation player, SeenEntity entity) {
        int now = player.tick();
        return entity.type().equals("minecraft:piglin") && entity.distance(player) < 4.6
                && (now - closeAt > 40 || now - closeAt > 6 && now - shotAt <= 72)
                && !wearingGold(player);
    }

    private boolean reloading(Observation player) {
        int now = player.tick();
        return impact != null && now >= reloadAt && now - shotAt <= 72 && now - piglinSeen <= 100
                && impact.distance(player) < 4 && Math.abs(impact.y() - player.y()) < 2
                && player.equipped("minecraft:shield");
    }

    SeenEntity guardPiglin(Observation player) {
        int now = player.tick();
        if (piglin == null || piglin.distance(player) > 9 || now == witherSeen) {
            return null;
        }
        return now < braceUntil && now - piglinSeen <= 24 || reloading(player) ? piglin : null;
    }

    Controls guardWither(Observation player, SeenEntity target, int lastHit) {
        int now = player.tick();
        if (now != witherSeen || !target.type().equals("minecraft:wither_skeleton")
                || !player.equipped("minecraft:shield") || target.distance(player) > 3) {
            return null;
        }
        int sinceBlock = now - witherBlock;
        boolean crowded = now < crowdedUntil;
        // Allow time to lower the shield and swing, then raise it before the next melee contact.
        boolean counter = witherBlock > lastHit && sinceBlock <= 3 && (!crowded || sinceBlock >= 1);
        boolean reach = !crowded && target.distance(player) >= 2.5 && sinceBlock > 22;
        boolean timeout = now - Math.max(witherSince, lastHit) >= (crowded ? 26 : 22);
        boolean centered = target.equals(player.view().targeted());
        if (timeout || now == swingAt && centered) {
            return null;
        }
        if ((counter || reach) && centered && player.attackReady() && now - lastHit >= 10) {
            swingAt = now + 1;
            return null;
        }
        var aim = centered ? player.still() : target.aim(player);
        return target.distance(player) < 1.8 && !counter ? shield(player, aim) : aim.interact().sneaking();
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
            exposedYaw = look.yaw() + 180;
            recoverUntil = now + (player.food() < 18 && Food.ready(player) == 0 ? 24 : 90);
            return look;
        }
        var stack = player.find(Mining::filler);
        // A landing block or the cage itself can form the bottom half of the screen.
        boolean cage = hit != null && hit.block().equals("minecraft:spawner") && hit.y() == origin.y();
        if (support.y() < origin.y() && support.offset(0, 1, 0).matches(hit)
                && (cage || Mining.filler(hit.block()) && Navigator.dryGround(hit.block()))
                && player.view().targeted() == null && openFlank(player)) {
            support = Pos.of(hit);
            footing.remove(support);
            return Pos.aim(player, support.x() + 0.5, support.y() + 0.99, support.z() + 0.5).sneaking();
        }
        if (stack == null || player.view().targeted() != null || !support.matches(hit)
                || !hit.face().equals("up") || Mining.falling(hit.block())
                || !cage && !Navigator.dryGround(hit.block())) {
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

    Controls watchOpening(Observation player) {
        return player.food() < 18 && Food.ready(player) == 0
                ? Controls.look(exposedYaw, 32) : player.still().pitch(0);
    }
}
