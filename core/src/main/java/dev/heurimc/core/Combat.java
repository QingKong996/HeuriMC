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
    private int caveWatch;
    private int turns;
    private float facing;
    private Pos checked;
    private int lastHit = -100;
    private int fighting;
    private int ignoreUntil;
    private int bypassUntil;
    private SeenEntity bypassed;
    private SeenEntity leaper;
    private int guardJumpUntil;
    private int meleeUntil;
    private int escapeUntil;
    private float escapeYaw;
    private float away;
    private int colliding;
    private int escapeTurns;
    private int guarding = -10;
    private int alert;
    private SeenEntity lastCreeper;
    private int protectUntil;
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
    private int blazeJump;
    private float blazeYaw;
    private Pos advanceFrom;
    private int checkFooting;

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

    boolean imminentHit(Observation player) {
        if (player.tick() < guardUntil || player.tick() < deflectUntil || player.tick() < guardJumpUntil
                || player.tick() < meleeUntil || player.health() < health && !player.burning()) {
            return true;
        }
        for (var entity : player.view().entities()) {
            if (entity.type().endsWith("fireball") || !ranged(entity.type())
                    && HOSTILES.contains(entity.type()) && entity.distance(player) < 4.5
                    || player.tick() < alert && entity.type().equals("minecraft:enderman")
                    && entity.distance(player) < 5.8
                    || entity.distance(player) < 3 && (HOSTILES.contains(entity.type())
                    || entity.type().equals("minecraft:enderman") || entity.type().equals("minecraft:piglin"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean coversEyes(Observation player, Observation.BlockFace block) {
        // The eye slice is 80% of the 0.6-block player width. Mere contact with a wall is outside it.
        return block != null && block.y() == (int) Math.floor(player.eyeY())
                && Math.abs(block.x() + 0.5 - player.x()) < 0.74
                && Math.abs(block.z() + 0.5 - player.z()) < 0.74
                && Mining.falling(block.block());
    }

    Controls defend(Observation player, boolean deferScan) {
        if (player.health() < health) {
            if (!player.burning()) {
                scan = 6;
                meleeUntil = player.tick() + 26;
            }
            alert = player.tick() + 80;
            ignoreUntil = 0;
            bypassUntil = 0;
        }
        health = player.health();
        var block = player.view().crosshair();
        if (coversEyes(player, block) || block != null && Mining.falling(block.block())
                && player.onGround() && Pos.feet(player).matches(block)) {
            scan = 0;
            turns = 0;
            return Mining.breakBlock(player);
        }
        if (player.tick() < alert) {
            for (var face : player.view().blocks()) {
                if (coversEyes(player, face)) {
                    return Pos.of(face).aim(player).pitch(0);
                }
            }
        }
        if (player.tick() < escapeUntil && !player.inWater()) {
            colliding = player.horizontalCollision() ? colliding + 1 : 0;
            if (colliding >= 6 || Explore.unsafe(player, escapeYaw)) {
                escapeYaw = away + switch (escapeTurns++ % 5) {
                    case 0 -> 72;
                    case 1 -> -72;
                    case 2 -> 127;
                    case 3 -> -127;
                    default -> 0;
                };
                colliding = 0;
            }
            var escape = Controls.look(escapeYaw, 32).move(true, Explore.jump(player));
            return Explore.support(player, escapeYaw) ? escape.run() : escape;
        }
        if (player.inWater() && player.air() < 210) {
            return null;
        }
        boolean nether = player.dimension().equals("minecraft:the_nether");
        boolean leavingBlazes = nether && Nether.enoughRods(player);
        if (leavingBlazes && lastRanged != null && lastRanged.type().equals("minecraft:blaze")) {
            lastRanged = null;
        }
        SeenEntity threat = null;
        SeenEntity creeper = null;
        SeenEntity bear = null;
        double nearest = 14;
        for (var entity : player.view().entities()) {
            if (leavingBlazes && entity.type().equals("minecraft:blaze") && entity.distance(player) > 3.1) {
                continue;
            }
            if (entity.type().equals("minecraft:polar_bear") && entity.distance(player) < 10
                    && (bear == null || entity.distance(player) < bear.distance(player))) {
                bear = entity;
            }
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
            if (nether && player.tick() < bypassUntil && entity.type().equals(bypassed.type())
                    && entity.distance(player) > 3 && Math.abs(entity.hitY() - bypassed.hitY()) < 0.72
                    && Math.hypot(entity.hitX() - bypassed.hitX(), entity.hitZ() - bypassed.hitZ()) < 1.15) {
                continue;
            }
            boolean witch = entity.type().equals("minecraft:witch");
            double radius = switch (entity.type()) {
                case "minecraft:creeper" -> 6;
                case "minecraft:blaze" -> 13;
                case "minecraft:magma_cube" -> 5.4;
                case "minecraft:enderman" -> 5.8;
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
        if (bear != null && !player.inWater() && (threat == null || threat == bear)
                && (!player.equipped("minecraft:shield") || bear.distance(player) > 3.6 && player.tick() >= alert)) {
            return flee(player, bear, 40);
        }
        if (creeper != null && !player.inWater()) {
            threat = creeper;
            nearest = creeper.distance(player);
            lastCreeper = creeper;
            protectUntil = player.tick() + 18;
        } else if (player.tick() < protectUntil && lastCreeper != null && !player.inWater()
                && player.equipped("minecraft:shield") && lastCreeper.distance(player) < 5.5) {
            var equip = arm(player);
            return equip != null ? equip : lastCreeper.aim(player).interact().sneaking();
        } else if (player.tick() < ignoreUntil && nearest > 4.5) {
            return null;
        }
        var centered = player.view().targeted();
        if (threat != null && centered != null && centered.type().equals(threat.type())
                && centered.distance(player) <= 3
                && !threat.type().equals("minecraft:creeper")) {
            threat = centered;
            nearest = centered.distance(player);
        }
        if (nether && (nearest > 3.1 || threat != null && threat.type().equals("minecraft:blaze"))) {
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
            if (nether && player.tick() < guardJumpUntil && player.equipped("minecraft:shield")) {
                var equip = arm(player);
                return equip != null ? equip : leaper.aim(player).pitch(5).interact().sneaking();
            }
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
                return approachRanged(player, aim, advance, lastRanged);
            }
            fighting = 0;
            if (scan > 0) {
                scan--;
                var look = Controls.look(player.yaw() + 65, 10).move(false, player.inWater());
                return nether && player.tick() < meleeUntil && player.equipped("minecraft:shield")
                        && player.inventory().stream().anyMatch(stack -> stack.slot() == player.selectedSlot()
                        && stack.item().endsWith("_sword")) ? look.interact() : look;
            }
            return deferScan ? null : checkRear(player);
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
        if (nether && !ranged(threat.type()) && nearest > 3 && fighting > 40) {
            // A hostile across a ledge can stay in view indefinitely without entering melee range.
            bypassUntil = player.tick() + 180;
            bypassed = threat;
            fighting = 0;
            guardJumpUntil = 0;
            return null;
        }
        if (nether && threat.type().equals("minecraft:magma_cube")) {
            leaper = threat;
            guardJumpUntil = player.tick() + 20;
            if (nearest <= 3) {
                bypassUntil = 0;
            }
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
                return approachRanged(player, aim, advance, threat);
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
        escapeTurns = 0;
        return Controls.look(away, 38).move(true, false);
    }

    private Controls approachRanged(Observation player, Controls aim, boolean advance, SeenEntity target) {
        if (player.dimension().equals("minecraft:the_nether")) {
            if (target.type().equals("minecraft:blaze") && advance) {
                if (advanceFrom == null || advanceFrom.distance(player) > 1
                        || Math.abs(advanceFrom.y() - player.y()) > 1.5) {
                    advanceFrom = Pos.feet(player);
                    checkFooting = player.tick() + 16;
                }
                if (player.onGround() && player.tick() >= checkFooting) {
                    checkFooting = player.tick() + 25;
                    return aim.pitch(67).interact().sneaking();
                }
                if (player.tick() < blazeJump && !player.onGround()) {
                    return Controls.look(blazeYaw, aim.pitch()).move(true, false).interact().sneaking();
                }
                if (player.onGround() && (player.horizontalCollision()
                        || aim.pitch() < -15 && target.distance(player) < 3.9) && aim.pitch() < 4
                        && aim.pitch() > -62 && target.distance(player) < 6 && player.tick() >= blazeJump) {
                    blazeJump = player.tick() + 16;
                    blazeYaw = aim.yaw();
                    return aim.move(true, true).interact().sneaking();
                }
                if (aim.pitch() > -42 && target.distance(player) > 3) {
                    if (deflectUntil > 0 && player.tick() >= deflectUntil && player.tick() < deflectUntil + 54
                            && target.distance(player) > 3.65 && player.onGround()) {
                        return aim.move(true, false);
                    }
                    return aim.move(true, false).interact();
                }
            }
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
            if (underground && player.tick() >= caveWatch && player.tick() % 6 == 0) {
                for (var face : player.view().blocks()) {
                    if (face.y() < player.y() - 4 || face.y() >= player.y() + 5) {
                        caveWatch = player.tick() + 130;
                        break;
                    }
                }
            }
            boolean cave = underground && player.tick() < caveWatch;
            if (player.tick() < checkBehind || !nether && !underground && idle && player.tick() >= alert
                    || underground && !cave && player.tick() >= alert && (idle || player.view().blocks().size() < 26)) {
                return null;
            }
            checked = Pos.feet(player);
            checkBehind = player.tick() + (nether || cave ? 48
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
                || threat.type().equals("minecraft:blaze") && distance < 4.5 && threat.hitY() < player.eyeY() + 1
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
            if (entity.type().equals("minecraft:small_fireball") && entity.distance(player) < 12
                    && (now >= deflectUntil || entity.distance(player) < fireCharge.distance(player) + 1.5)) {
                fireCharge = entity;
                deflectUntil = now + 12;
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
            var aim = lastRanged != null && lastRanged.type().equals("minecraft:blaze")
                    && now - lastRangedSeen < 24 && fireCharge.distance(player) < 3.5
                    ? lastRanged.aim(player) : fireCharge.aim(player);
            return equip != null ? equip : aim.interact().sneaking();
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
            if (projectile.distance(player) >= 4.1 && player.equipped("minecraft:shield")) {
                var equip = arm(player);
                return equip != null ? equip : aim.interact().sneaking();
            }
            return aim.sneaking();
        }
        if (now - deflectedAt <= 14 && ghast != null && now - ghastSeen < 100) {
            return ghast.aim(player).sneaking();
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
        boolean counter = switch (target.type()) {
            case "minecraft:enderman", "minecraft:polar_bear", "minecraft:piglin" -> true;
            default -> false;
        };
        if (counter && target.distance(player) <= 4.5) {
            meleeUntil = player.tick() + 26;
        }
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
        if (player.equipped("minecraft:shield") && (counter || target.type().equals("minecraft:magma_cube")
                || distance < 3.25 && !player.attackReady() && HOSTILES.contains(target.type()))) {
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
