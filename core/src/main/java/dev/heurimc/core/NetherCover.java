package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class NetherCover {
    private final Map<Pos, Integer> footing = new HashMap<>();
    private Pos lip;
    private int lipUntil;
    private Pos support;
    private Pos origin;
    private int placeAfter;
    private int buildUntil;
    private int retry;
    private int recoverUntil;
    private float screenYaw;
    private final Set<Pos> exits = new HashSet<>();
    private boolean reinforced;
    private boolean forcedCover;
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
    private int hoglinImpact = -100;
    private int hoglinUntil = -100;
    private int archerUntil = -100;
    private SeenEntity enderman;
    private int endermanSeen = -100;
    private int rushUntil = -100;

    void observe(Observation player, int struckAt, boolean shieldHit) {
        int now = player.tick();
        if (shieldHit && now < archerUntil) {
            archerUntil = now;
        }
        if (now % 20 == 0) {
            footing.values().removeIf(until -> until <= now);
        }
        var feet = Pos.feet(player);
        if (player.onGround() && !player.inLava() && feet.distance(player) < 0.2) {
            footing.put(feet, now + 90);
        } else if (player.onGround() && !player.inLava()) {
            // Sneaking can leave the player's center over air with just one edge still supported.
            for (var face : player.view().blocks()) {
                if (face.y() != feet.y() - 1 || !face.face().equals("up")
                        || Math.abs(face.x() + 0.5 - player.x()) > 0.81 || Math.abs(face.z() + 0.5 - player.z()) > 0.81
                        || !Navigator.dryGround(face.block()) || Mining.falling(face.block())) {
                    continue;
                }
                if (face.x() == feet.x() && face.z() == feet.z()) {
                    footing.put(feet, now + 90);
                    break;
                }
                var tile = Pos.of(face).offset(0, 1, 0);
                if (lipUntil <= now || tile.distance(player) <= lip.distance(player)) {
                    lip = tile;
                    lipUntil = now + 12;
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
            if ((shieldHit || now == struckAt) && entity.type().equals("minecraft:hoglin")
                    && entity.distance(player) < 2.5) {
                hoglinImpact = now;
            }
            if (entity.type().equals("minecraft:wither_skeleton") && entity.distance(player) <= 3.5) {
                withers++;
                nearestWither = Math.min(nearestWither, entity.distance(player));
            }
            if (entity.type().endsWith("fireball") && entity.distance(player) < 4
                    || entity.type().equals("minecraft:arrow") && entity.distance(player) < 5) {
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
            boolean crossbow = piglin.distance(player) >= 3.2 || projectile;
            boolean urgentMeal = crossbow && player.health() <= 12 && player.food() < 18 && Food.ready(player) > 0;
            reloadAt = shotAt + (urgentMeal ? 40 : 32);
            braceUntil = Math.max(braceUntil, struckAt + (urgentMeal ? 4 : 30));
        }
        if (shieldHit && (now < braceUntil || now - shotAt <= 72)) {
            shotAt = now;
            impact = feet;
            // A close hit can be followed by another swing. A distant block leaves time for a meal.
            boolean close = piglin.distance(player) < 4.6 && !projectile;
            braceUntil = close ? Math.max(braceUntil, now + 26) : now;
            reloadAt = now + (close ? 32 : 36);
        }
    }

    boolean braceHoglin(Observation player, double distance) {
        int now = player.tick();
        // A ready sword can coincide with the next toss. Counter after contact, with a timeout for a stalled hoglin.
        if (now - hoglinImpact < 31 || distance > 2.1) {
            return false;
        }
        if (now >= hoglinUntil + 15) {
            hoglinUntil = now + 18;
        }
        return now < hoglinUntil;
    }

    Controls crossingGuard(Observation player) {
        int now = player.tick();
        SeenEntity approaching = null;
        SeenEntity archer = null;
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:enderman") && entity.distance(player) < 4.5
                    && (approaching == null || entity.distance(player) < approaching.distance(player))) {
                approaching = entity;
            }
            if (entity.type().equals("minecraft:skeleton") && entity.distance(player) > 9 && entity.distance(player) <= 13
                    && Math.abs(entity.hitY() - player.y()) < 2
                    && (archer == null || entity.distance(player) < archer.distance(player))) {
                archer = entity;
            }
        }
        if (approaching == null && archer == null) {
            return null;
        }
        boolean placing = player.inventory().stream().anyMatch(stack -> stack.slot() == player.selectedSlot()
                && Mining.filler(stack.item()));
        if (approaching != null) {
            if (placing && endermanSeen == now - 1 && now >= rushUntil + 20) {
                double before = Math.hypot(enderman.hitX() - player.x(), enderman.hitZ() - player.z());
                double after = Math.hypot(approaching.hitX() - player.x(), approaching.hitZ() - player.z());
                if (before - after > 0.25 && Math.hypot(enderman.hitX() - approaching.hitX(),
                        enderman.hitZ() - approaching.hitZ()) < 1.2) {
                    rushUntil = now + 12;
                }
            }
            enderman = approaching;
            endermanSeen = now;
            if (now < rushUntil) {
                return approaching.aim(player).pitch(40);
            }
        }
        // On a span the first visible arrow can be less than five ticks away.
        if (archer != null && player.onGround()) {
            if (placing && now >= archerUntil + 40) {
                archerUntil = now + 40;
            }
            if (now < archerUntil) {
                return archer.aim(player);
            }
        }
        return null;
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
        if (!wearingGold(player) && now - piglinSeen <= 24 && piglin.distance(player) <= 8.5) {
            return piglin;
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
        int elapsed = now - Math.max(witherSince, lastHit);
        boolean counter = witherBlock > lastHit && sinceBlock <= 2
                && (!crowded || sinceBlock >= 1 && (player.health() > 12 || target.distance(player) >= 2.0 || elapsed >= 24));
        boolean reach = !crowded && target.distance(player) >= 2.35 && sinceBlock > 22;
        boolean timeout = (!crowded && (player.health() > 12 || target.distance(player) >= 2.2) && elapsed >= 22)
                || crowded && elapsed >= 42 && player.attackReady();
        boolean centered = player.view().targeted() != null
                && player.view().targeted().type().equals("minecraft:wither_skeleton");
        if (timeout || now == swingAt && centered) {
            return null;
        }
        if ((counter || reach) && centered && player.attackReady() && now - lastHit >= 10) {
            swingAt = now + 1;
            return null;
        }
        var aim = centered ? player.still() : target.aim(player);
        return target.distance(player) < 2.2 && !counter ? shield(player, aim) : aim.interact().sneaking();
    }

    boolean supported(Observation player) {
        return footing.getOrDefault(Pos.feet(player), 0) > player.tick();
    }

    Controls regainFooting(Observation player, Controls aim) {
        if (lip == null || player.tick() >= lipUntil || lip.y() != Pos.feet(player).y()
                || lip.distance(player) > 1.15 || lip.distance(player) < 0.25
                || supported(player) && !lip.equals(Pos.feet(player))) {
            return null;
        }
        float yaw = lip.aim(player).yaw();
        double angle = Math.abs(Math.IEEEremainder(aim.yaw() - yaw, 360));
        if (Explore.unsafe(player, yaw) || angle > 65 && angle < 115) {
            return null;
        }
        var look = Controls.look(angle <= 65 ? yaw : yaw + 180, aim.pitch()).interact().sneaking();
        return angle <= 65 ? look.move(true, false) : look.retreat();
    }

    boolean canJump(Observation player, float yaw) {
        if (!supported(player)) {
            return false;
        }
        var here = Pos.feet(player);
        double angle = Math.toRadians(yaw);
        int x = (int) Math.floor(player.x() - Math.sin(angle));
        int z = (int) Math.floor(player.z() + Math.cos(angle));
        // At a corner the wall can stop one component of a diagonal jump over a gap.
        if (Math.abs(x - here.x()) + Math.abs(z - here.z()) != 1) {
            return false;
        }
        int required = player.horizontalCollision() ? 0 : -1;
        int top = -2;
        for (var face : player.view().blocks()) {
            int dy = face.y() - here.y();
            if (face.x() == here.x() && face.z() == here.z() && dy == 2) {
                return false;
            }
            if (face.x() != x || face.z() != z || dy < -1 || dy > 2) {
                continue;
            }
            if (dy > 0 || !Navigator.dryGround(face.block()) || Mining.falling(face.block())) {
                return false;
            }
            required = Math.max(required, dy);
            if (face.face().equals("up")) {
                top = Math.max(top, dy);
            }
        }
        return top >= required;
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

    private Pos base(Observation player, SeenEntity enemy) {
        double yaw = Math.toRadians(enemy.aim(player).yaw());
        double dx = -Math.sin(yaw);
        double dz = Math.cos(yaw);
        int sx = Math.abs(dx) >= Math.abs(dz) ? (dx >= 0 ? 1 : -1) : 0;
        int sz = Math.abs(dx) >= Math.abs(dz) ? 0 : (dz >= 0 ? 1 : -1);
        return new Pos(origin.x() + sx, origin.y() - 1, origin.z() + sz);
    }

    boolean reinforce(Observation player, SeenEntity enemy) {
        if (reinforced || exits.size() < 2 || player.count(Mining::filler) < 10
                || Math.abs(Math.IEEEremainder(enemy.aim(player).yaw() - screenYaw, 360)) < 25) {
            return false;
        }
        for (var face : player.view().blocks()) {
            if (face.y() == origin.y() || face.y() == origin.y() + 1) {
                exits.remove(new Pos(face.x(), origin.y() - 1, face.z()));
            }
        }
        if (exits.size() < 2) {
            return false;
        }
        var flank = base(player, enemy);
        if (!exits.contains(flank)) {
            double yaw = Math.toRadians(enemy.aim(player).yaw());
            double dx = -Math.sin(yaw);
            double dz = Math.cos(yaw);
            int sx = Math.abs(dx) < Math.abs(dz) ? (dx >= 0 ? 1 : -1) : 0;
            int sz = Math.abs(dx) < Math.abs(dz) ? 0 : (dz >= 0 ? 1 : -1);
            flank = new Pos(origin.x() + sx, origin.y() - 1, origin.z() + sz);
        }
        if (!exits.contains(flank)) {
            return false;
        }
        // Cover one exposed side at most, leaving a separate observed way out.
        reinforced = true;
        support = flank;
        buildUntil = player.tick() + 16;
        return true;
    }

    Controls screen(Observation player, SeenEntity enemy, boolean lull, boolean withdrawing) {
        return screen(player, enemy, lull, withdrawing, false);
    }

    Controls screen(Observation player, SeenEntity enemy, boolean lull, boolean withdrawing, boolean force) {
        int now = player.tick();
        if (support == null) {
            if (now < retry || !lull || enemy == null || !enemy.type().equals("minecraft:blaze")
                    || !player.onGround() || !force && player.health() >= (withdrawing ? 16 : 15)
                    || player.count(Mining::filler) < 10) {
                return null;
            }
            origin = Pos.feet(player);
            if (Math.abs(player.y() - origin.y()) > 0.15) {
                return null;
            }
            support = base(player, enemy);
            reinforced = false;
            forcedCover = force;
            exits.clear();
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
                forcedCover = false;
                return null;
            }
            retry = now + 140;
            screenYaw = look.yaw();
            recoverUntil = now + (forcedCover ? 55 : player.food() < 18 && Food.ready(player) == 0 ? 24 : 90);
            return look;
        }
        var stack = player.find(Mining::filler);
        // A fortress step or the cage itself can form the bottom half of the screen.
        boolean cage = hit != null && hit.block().equals("minecraft:spawner") && hit.y() == origin.y();
        if (support.y() < origin.y() && support.offset(0, 1, 0).matches(hit)
                && (cage || hit.block().equals("minecraft:nether_bricks")
                || Mining.filler(hit.block()) && Navigator.dryGround(hit.block()))
                && player.view().targeted() == null && (forcedCover || openFlank(player))) {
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
            if (!forcedCover && !openFlank(player)) {
                support = null;
                return null;
            }
            // A few centimetres of overlap with the player's body can reject the first block.
            if (Math.abs(support.x() + 0.5 - player.x()) < 0.82 && Math.abs(support.z() + 0.5 - player.z()) < 0.82) {
                if (!reinforced && !player.horizontalCollision() && buildUntil - now > 15) {
                    return look.retreat();
                }
                support = null;
                retry = now + 80;
                return null;
            }
            footing.remove(support.offset(0, 1, 0));
        }
        var equip = Mining.equip(player, stack);
        if (equip != null) {
            return equip.sneaking();
        }
        if (!reinforced && support.y() < origin.y()) {
            for (var face : player.view().blocks()) {
                if (face.y() == support.y() && !support.matches(face) && face.face().equals("up")
                        && Math.abs(face.x() - origin.x()) + Math.abs(face.z() - origin.z()) == 1
                        && Navigator.dryGround(face.block()) && !Mining.falling(face.block())) {
                    exits.add(Pos.of(face));
                }
            }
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
        return support == null && player.tick() < recoverUntil && player.onGround() && origin.equals(Pos.feet(player))
                && (player.health() < 16 || forcedCover || player.burning());
    }

    Controls watchOpening(Observation player) {
        return player.food() < 18 && Food.ready(player) == 0
                ? Controls.look(screenYaw + 180, 32) : player.still().pitch(0);
    }
}
