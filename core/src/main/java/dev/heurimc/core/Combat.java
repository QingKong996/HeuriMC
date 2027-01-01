package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.Stack;

import java.util.Set;

final class Combat {
    private static final Set<String> HOSTILES = Set.of(
            "minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk", "minecraft:creeper",
            "minecraft:skeleton", "minecraft:spider", "minecraft:cave_spider", "minecraft:drowned",
            "minecraft:witch", "minecraft:stray", "minecraft:bogged", "minecraft:slime",
            "minecraft:silverfish", "minecraft:endermite", "minecraft:phantom", "minecraft:pillager",
            "minecraft:wither_skeleton", "minecraft:magma_cube", "minecraft:hoglin", "minecraft:piglin_brute",
            "minecraft:blaze", "minecraft:parched", "minecraft:frostbite");
    private float health = 20;
    private int scan;
    private int checkBehind;
    private int turns;
    private float facing;
    private Pos checked;
    private int lastHit = -100;
    private int fighting;
    private int ignoreUntil;
    private int escapeUntil;
    private float escapeYaw;
    private float away;
    private int colliding;
    private int guarding = -10;
    private int alert;
    private SeenEntity ghast;
    private int ghastSeen = -100;
    private SeenEntity projectile;
    private int deflectedAt = -100;
    private int lookBackAt;
    private int watchUntil = -100;
    private int guardUntil;
    private int drawUntil;
    private int shootAfter;
    private int arrowSeen = -60;
    private SeenEntity lastRanged;
    private int lastRangedSeen = -100;
    private int drawStart = -100;
    private int releaseAfter;
    private String drawingAt;
    private int deflectUntil;
    private SeenEntity fireCharge;

    static boolean immediateThreat(Observation player) {
        for (var entity : player.view().entities()) {
            if (HOSTILES.contains(entity.type()) && entity.distance(player) < switch (entity.type()) {
                case "minecraft:creeper" -> 6;
                case "minecraft:spider" -> 3;
                default -> ranged(entity.type()) ? 8 : 4;
            }) {
                return true;
            }
        }
        return false;
    }

    Controls defend(Observation player) {
        if (player.health() < health) {
            if (!player.burning()) {
                scan = 6;
            }
            alert = player.tick() + 80;
            ignoreUntil = 0;
        }
        health = player.health();
        var block = player.view().crosshair();
        if (block != null && Mining.falling(block.block())
                && block.y() == (int) Math.floor(player.eyeY())
                && Math.abs(block.x() + 0.5 - player.x()) < 0.81
                && Math.abs(block.z() + 0.5 - player.z()) < 0.81) {
            scan = 0;
            return Mining.breakBlock(player);
        }
        if (player.tick() < escapeUntil && !player.inWater()) {
            colliding = player.horizontalCollision() ? colliding + 1 : 0;
            if (colliding >= 6 || Explore.unsafe(player, escapeYaw)) {
                escapeYaw = away + (escapeYaw > away ? -76 : 76);
                colliding = 0;
            }
            var escape = Controls.look(escapeYaw, 32).move(true, Explore.jump(player));
            return Explore.support(player, escapeYaw) ? escape.run() : escape;
        }
        if (player.tick() < ignoreUntil || player.inWater() && player.air() < 210) {
            return null;
        }
        boolean nether = player.dimension().equals("minecraft:the_nether");
        SeenEntity threat = null;
        SeenEntity creeper = null;
        double nearest = 14;
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:creeper") && entity.distance(player) < 4.6
                    && (creeper == null || entity.distance(player) < creeper.distance(player))) {
                creeper = entity;
            }
            if (entity.type().equals("minecraft:spider")
                    && player.dimension().equals("minecraft:overworld")
                    && player.tick() >= alert && entity.distance(player) > 3) {
                continue;
            }
            boolean ranged = ranged(entity.type());
            boolean witch = entity.type().equals("minecraft:witch");
            double radius = switch (entity.type()) {
                case "minecraft:creeper" -> 6;
                case "minecraft:blaze" -> 13;
                case "minecraft:skeleton", "minecraft:stray", "minecraft:bogged" -> 9;
                default -> 4.5;
            };
            if (!witch && entity.distance(player) > radius && (!ranged || player.tick() >= alert)) {
                continue;
            }
            boolean retaliate = player.tick() < alert && (entity.type().equals("minecraft:polar_bear")
                    || entity.type().equals("minecraft:piglin") || entity.type().equals("minecraft:enderman"));
            if ((HOSTILES.contains(entity.type()) || retaliate) && entity.distance(player) < nearest) {
                threat = entity;
                nearest = entity.distance(player);
            }
        }
        if (creeper != null && !player.inWater()) {
            threat = creeper;
            nearest = creeper.distance(player);
        }
        if (nether && nearest > 3.1) {
            var response = fireball(player, threat == null);
            if (response != null) {
                drawingAt = null;
                return response;
            }
        }
        if (nearest <= 3 || threat == null || !ranged(threat.type())) {
            drawingAt = null;
        }
        if (threat == null) {
            if (lastRanged != null && player.tick() - lastRangedSeen <= 45
                    && player.tick() - lastHit > 12 && lastRanged.distance(player) > 2.8
                    && player.onGround() && !player.inWater()
                    && player.equipped("minecraft:shield")
                    && !lastRanged.type().equals("minecraft:witch")) {
                var equip = arm(player);
                if (equip != null) {
                    return equip;
                }
                var aim = lastRanged.aim(player);
                var hit = player.view().crosshair();
                if (hit != null && Mining.vegetation(hit.block()) && Pos.of(hit).distance(player) < 3.2) {
                    return aim.mine();
                }
                boolean advance = lastRanged.distance(player) > 2.2 && !Explore.unsafe(player, aim.yaw());
                return approachRanged(player, aim, advance);
            }
            fighting = 0;
            if (scan > 0) {
                scan--;
                return Controls.look(player.yaw() + 65, 10).move(false, player.inWater());
            }
            return checkRear(player);
        }
        if (ranged(threat.type())) {
            lastRanged = threat;
            lastRangedSeen = player.tick();
        } else {
            lastRanged = null;
        }
        turns = 0;
        scan = 3;
        boolean armed = player.find(item -> item.endsWith("_sword")) != null;
        if (threat.type().equals("minecraft:creeper") && !player.inWater()) {
            if (player.equipped("minecraft:shield")) {
                var equip = arm(player);
                if (equip != null) {
                    return equip;
                }
                var aim = threat.aim(player);
                if (nearest < 2.9 && !Explore.unsafe(player, aim.yaw() + 180)) {
                    return aim.retreat().interact().sneaking();
                }
                boolean closer = nearest > 3.2 && !Explore.unsafe(player, aim.yaw());
                return aim.move(closer, false).interact().sneaking();
            }
            return flee(player, threat, 48);
        }
        if (!player.inWater() && (threat.type().equals("minecraft:witch")
                || !player.equipped("minecraft:shield") && (!armed || player.health() < 8 && player.y() > 58))) {
            return flee(player, threat, 90);
        }
        if (++fighting > 170 && nearest > 5.0) {
            ignoreUntil = player.tick() + 50;
            fighting = 0;
            return null;
        }
        if (nearest > 3 && player.equipped("minecraft:shield")
                && ranged(threat.type()) && !threat.type().equals("minecraft:witch")) {
            if (nearest > 3.25 && player.onGround() && !player.inWater()) {
                var shot = returnFire(player, threat, nearest);
                if (shot != null) {
                    return shot;
                }
            }
            var equip = arm(player);
            if (equip != null) {
                return equip;
            }
            var aim = threat.aim(player);
            if (player.view().entities().stream().anyMatch(entity -> entity.type().equals("minecraft:arrow")
                    && entity.distance(player) < 3)) {
                arrowSeen = player.tick();
            }
            boolean advance = !Explore.unsafe(player, aim.yaw());
            if (player.dimension().equals("minecraft:the_nether")) {
                return approachRanged(player, aim, advance);
            }
            var move = aim.move(advance, advance && player.horizontalCollision());
            int sinceArrow = player.tick() - arrowSeen;
            if (advance && sinceArrow >= 4 && sinceArrow < 21
                    && Explore.support(player, aim.yaw())) {
                return move.run();
            }
            return move.interact();
        }
        return strike(player, threat);
    }

    private Controls flee(Observation player, SeenEntity threat, int ticks) {
        escapeUntil = player.tick() + ticks;
        away = 180 + threat.aim(player).yaw();
        escapeYaw = away;
        colliding = 0;
        return Controls.look(away, 38).move(true, false);
    }

    private static Controls approachRanged(Observation player, Controls aim, boolean advance) {
        if (player.dimension().equals("minecraft:the_nether")) {
            return aim.move(advance && aim.pitch() > -42, false).interact().sneaking();
        }
        return aim.move(advance, advance && player.horizontalCollision()).interact();
    }

    private static boolean ranged(String type) {
        return switch (type) {
            case "minecraft:skeleton", "minecraft:stray", "minecraft:blaze", "minecraft:pillager",
                    "minecraft:bogged", "minecraft:witch", "minecraft:parched" -> true;
            default -> false;
        };
    }

    private Controls checkRear(Observation player) {
        if (!player.onGround() || player.inWater()) {
            turns = 0;
            return null;
        }
        if (turns == 0) {
            boolean nether = player.dimension().equals("minecraft:the_nether");
            boolean underground = !nether && player.y() < 55;
            boolean idle = checked != null && checked.distance(player) < 2.8;
            if (player.tick() < checkBehind || !nether && !underground && idle && player.tick() >= alert
                    || underground && player.tick() >= alert && (idle || player.view().blocks().size() < 26)) {
                return null;
            }
            checked = Pos.feet(player);
            checkBehind = player.tick() + (nether ? 48
                    : !underground && player.tick() >= alert && player.tick() % 24000 < 11500 ? 80 : 36);
            facing = player.yaw();
            turns = 4;
        }
        int turn = --turns * 90;
        return Controls.look(facing + turn, 18).sneaking();
    }

    private Controls returnFire(Observation player, SeenEntity threat, double distance) {
        int now = player.tick();
        var bow = player.find("minecraft:bow"::equals);
        if (bow == null || now < releaseAfter || player.count("minecraft:arrow") == 0
                || !threat.type().equals("minecraft:blaze") && distance < 5.5) {
            drawingAt = null;
            return null;
        }
        if (bow.slot() != player.selectedSlot()) {
            drawingAt = null;
            return Crafting.equip(player, bow.slot()).sneaking();
        }
        var aim = Pos.aim(player, threat.hitX(), threat.hitY() + distance * distance / 335,
                threat.hitZ()).sneaking();
        if (!threat.type().equals(drawingAt) || now > drawStart + 28) {
            drawStart = now;
            drawingAt = threat.type();
        }
        if (now - drawStart < 21) {
            return aim.interact();
        }
        drawingAt = null;
        releaseAfter = now + 10;
        return aim;
    }

    private Controls fireball(Observation player, boolean watchGhast) {
        int now = player.tick();
        boolean visible = false;
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:small_fireball") && entity.distance(player) < 12) {
                fireCharge = entity;
                deflectUntil = now + 6;
            }
            if (entity.type().equals("minecraft:ghast") && entity.distance(player) < 63) {
                ghast = entity;
                ghastSeen = now;
                visible = true;
            }
            if (entity.type().equals("minecraft:fireball") && entity.distance(player) < 34
                    && now - deflectedAt > 24) {
                projectile = entity;
                guardUntil = now + 12;
                lookBackAt = now + 42;
            }
        }
        if (now < deflectUntil && player.equipped("minecraft:shield")) {
            var equip = arm(player);
            return equip != null ? equip : fireCharge.aim(player).interact().sneaking();
        }
        if (now < guardUntil && projectile != null) {
            drawUntil = 0;
            var aim = projectile.aim(player);
            var hit = player.view().targeted();
            if (hit != null && hit.type().equals("minecraft:fireball")) {
                deflectedAt = now;
                guardUntil = 0;
                return player.still().mine().sneaking();
            }
            if (projectile.distance(player) >= 5.5 && player.equipped("minecraft:shield")) {
                var equip = arm(player);
                return equip != null ? equip : aim.interact().sneaking();
            }
            return aim.sneaking();
        }
        if (projectile != null && now >= lookBackAt && now <= lookBackAt + 26 && !visible) {
            if (ghast != null && now - ghastSeen <= 100) {
                return ghast.aim(player).sneaking();
            }
            return projectile.aim(player).sneaking();
        }
        if (ghast == null || !watchGhast) {
            drawUntil = 0;
            return null;
        }
        var aim = ghast.aim(player);
        var bow = player.find("minecraft:bow"::equals);
        int arrows = player.count("minecraft:arrow");
        boolean close = ghast.distance(player) < 30;
        if ((visible || drawUntil > 0 && now - ghastSeen <= 6)
                && bow != null && !player.burning() && (close || player.health() >= 10)
                && (arrows > 20 || arrows > 0 && (close || now < alert)) && now >= shootAfter) {
            if (bow.slot() != player.selectedSlot()) {
                drawUntil = 0;
                return Crafting.equip(player, bow.slot());
            }
            if (drawUntil == 0) {
                drawUntil = now + 21;
            }
            if (now < drawUntil) {
                return aim.interact();
            }
            drawUntil = 0;
            shootAfter = now + 18;
            return Pos.aim(player, ghast.hitX(), ghast.hitY() + 0.55 + Math.pow(ghast.distance(player), 2) / 327,
                    ghast.hitZ());
        }
        drawUntil = 0;
        if (visible && now >= watchUntil + (close ? 16 : 55)) {
            watchUntil = now + (close ? 95 : 48);
        }
        return now < watchUntil ? aim.sneaking() : null;
    }

    static Controls arm(Observation player) {
        Stack weapon = player.find("minecraft:diamond_sword"::equals);
        if (weapon == null) {
            weapon = player.find("minecraft:iron_sword"::equals);
        }
        if (weapon == null) {
            weapon = player.find(item -> item.endsWith("_sword"));
        }
        if (weapon == null) {
            weapon = player.find(item -> item.endsWith("_axe"));
        }
        if (weapon == null) {
            weapon = Mining.pick(player);
        }
        return weapon == null ? null : Mining.equip(player, weapon);
    }

    Controls strike(Observation player, SeenEntity target) {
        var equip = arm(player);
        if (equip != null) {
            return equip;
        }
        double distance = target.distance(player);
        var aim = target.aim(player);
        var centered = player.view().targeted();
        if (target.equals(centered)) {
            aim = player.still();
            if (player.attackReady() && player.tick() - lastHit >= 10) {
                if (player.tick() == guarding + 1) {
                    return aim;
                }
                lastHit = player.tick();
                fighting = 0;
                return aim.move(false, player.inWater()).mine();
            }
        }
        if (distance < 3.25 && player.equipped("minecraft:shield") && !player.attackReady()
                && (HOSTILES.contains(target.type()) || target.type().equals("minecraft:enderman"))) {
            guarding = player.tick();
            return aim.interact();
        }
        if (player.dimension().equals("minecraft:the_nether")) {
            if (target.type().equals("minecraft:enderman")) {
                return aim;
            }
            boolean step = distance >= 2.45 && player.pitch() >= 10
                    && !Explore.unsafe(player, aim.yaw()) && Explore.support(player, aim.yaw());
            return aim.move(step, false).sneaking();
        }
        boolean close = distance < 2.45;
        return aim.move(!close && !Explore.unsafe(player, aim.yaw()), player.inWater() || !close && Explore.jump(player));
    }
}
