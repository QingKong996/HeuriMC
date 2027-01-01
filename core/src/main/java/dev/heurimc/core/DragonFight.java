package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class DragonFight {
    private static final String END_STONE = "minecraft:end_stone";
    private static final String PORTAL = "minecraft:end_portal";
    private static final String BEDROCK = "minecraft:bedrock";
    private final Navigator navigator = new Navigator();
    private final Pillar climbOut = new Pillar();
    private final List<Crystal> crystals = new ArrayList<>();
    private final CrystalCage cage = new CrystalCage();
    private final SpikeRim rim = new SpikeRim();
    private int rimShots;
    private int rimDraw;
    private int rimLastTick = -2;
    private int rimRetry;
    private final Map<Pos, Integer> breath = new HashMap<>();
    private final java.util.Set<Pos> failedWater = new java.util.HashSet<>();

    private boolean ashore;
    private boolean stranded;
    private boolean stoneFloor;
    private int endStoneSteps;
    private boolean edging;
    private Pos anchor;
    private Pos destination;
    private int clearance;
    private int walkingUntil;
    private int useAfter;

    private Pos portal;
    private Pos fountain;
    private Crystal target;
    private int drawn;
    private SeenEntity dragon;
    private int dragonSeen;
    private int lastCrystalSeen = -1000;
    private final Combat combat;
    private int dodgeUntil;
    private int dodgeLockUntil;
    private float escapeYaw;
    private int dodgeAfter;
    private int wallTurnAfter;
    private int dodgeStuck;
    private int endermanAlertUntil;
    private int endermanScan;
    private int defendingAt = -1;
    private SeenEntity nearEnderman;
    private int nearEndermanSeen;
    private Pos moat;
    private Pos lostWater;
    private int lostWaterSince;
    private int recoverClicks;
    private int waterRecoveries;
    private int moatPlacedAt;
    private int moatUntil;
    private int moatPickAfter;
    private int moatUseAfter;
    private int moatAfter;
    private boolean needMoat;
    private int perchTicks;
    private int lastCentralDragon = -100;
    private SeenEntity nearCloud;
    private int nearCloudSeen;
    private int scan;
    private int scanAfter;
    private double bearing;
    private boolean healing;
    private double closestApproach = Double.POSITIVE_INFINITY;
    private int approachProgress;
    private int flankUntil;
    private int flankSide = 1;
    private int perchAngleIdx;
    private double prevMeleeRadius;
    private int lastMeleeTick = -100;
    private double flyX, flyY, flyZ;
    private double flyVx, flyVy, flyVz;
    private int flySeen = -100;
    private int dragonDrawn;
    private int lastDragonDraw = -2;
    private int dragonShotAfter;
    private int guardedUntil;
    private float guardYaw;

    private record Shot(Controls aim, int ticks) {}

    private int lastTick = -2;
    private int lastGroundTick;
    private float lastHealth;
    private double prevY;
    private double prevRadius;
    private boolean launched;
    private int lastStrike = -100;
    private int headSince;
    private int headSeen = -100;
    private int lookDownUntil;
    private int arrivalSide;

    DragonFight(Combat combat) {
        this.combat = combat;
    }

    Controls step(Observation player, Food food) {
        var action = act(player, food);
        if (defendingAt == player.tick()) {
            return action;
        }
        if (ashore && !cage.elevated() && Math.hypot(player.x(), player.z()) > 32 && player.onGround()
                && action.forward() && !action.sneak() && !action.use() && !action.attack()
                && action.pitch() > 35 && player.tick() % 5 == 0) {
            return action.pitch(21);
        }
        if (action.pitch() >= 32 || action.pitch() < -70 || action.attack() || action.click() != null) {
            return action;
        }
        if (ashore && !cage.elevated() && action.forward() && !action.use() && !action.sneak()
                && (dragon == null || dragonSeen != player.tick() || dragon.distance(player) > 4.5)) {
            return action.pitch(38);
        }
        boolean tracking = dragonDrawn > 0 || target != null || rimDraw > 0 && rimLastTick == player.tick();
        if (player.tick() < lookDownUntil && !tracking && action.pitch() > -40) {
            return action.pitch(46);
        }
        for (var mob : player.view().entities()) {
            if (!"minecraft:enderman".equals(mob.type())) {
                continue;
            }
            double distance = Math.hypot(mob.hitX() - player.x(), mob.hitZ() - player.z());
            double angle = Math.toRadians(action.yaw() - mob.aim(player).yaw());
            double height = player.eyeY() - distance * Math.tan(Math.toRadians(action.pitch()));
            double margin = 0.5 + 0.25 * Math.sqrt(distance);
            if (Math.cos(angle) > 0 && Math.abs(Math.sin(angle)) * distance < margin
                    && height > mob.hitY() - margin && height < mob.hitY() + 2.6 + margin) {
                lookDownUntil = player.tick() + 5;
                if (tracking) {
                    if (target != null) {
                        target.ready = player.tick() + 40;
                        target = null;
                    }
                    dragonDrawn = 0;
                    dragonShotAfter = player.tick() + 10;
                    rimDraw = 0;
                    return Controls.look(action.yaw(), 52).select((player.selectedSlot() + 1) % 9);
                }
                return action.pitch(46);
            }
        }
        return action;
    }

    private Controls act(Observation player, Food food) {
        int now = player.tick();
        boolean landed = player.onGround() && now - lastGroundTick > 8;
        if (player.onGround()) {
            lastGroundTick = now;
        }
        boolean consecutive = now == lastTick + 1;
        double islandRadius = Math.hypot(player.x(), player.z());
        if (player.onGround() || player.inWater() || !consecutive) {
            launched = false;
        } else if (islandRadius - prevRadius > 0.45) {
            launched = true;
        }
        prevRadius = islandRadius;
        float damage = consecutive ? lastHealth - player.health() : 0;
        boolean hurt = damage > 0;
        boolean falling = consecutive && !player.onGround() && player.y() < prevY - 0.02;
        lastTick = now;
        lastHealth = player.health();
        prevY = player.y();
        if (now != lastDragonDraw + 1) {
            dragonDrawn = 0;
        }
        if (!consecutive) {
            target = null;
            drawn = 0;
        }

        observe(player);
        for (var face : player.view().blocks()) {
            if (PORTAL.equals(face.block())) {
                Pos pos = Pos.of(face);
                if (portal == null || pos.distance(player) < portal.distance(player)) {
                    portal = pos;
                }
            } else if (BEDROCK.equals(face.block()) && Math.hypot(face.x(), face.z()) < 4.5
                    && face.y() >= 45 && face.y() <= 80) {
                if (fountain == null || face.y() < fountain.y()) {
                    fountain = new Pos(0, face.y(), 0);
                }
            }
        }

        boolean cloudClose = nearCloud != null && nearCloudSeen == now && nearCloud.distance(player) < 5.0;
        boolean cloudTargeted = player.view().targeted() != null
                && "minecraft:area_effect_cloud".equals(player.view().targeted().type());
        if (launched && islandRadius > 32) {
            target = null;
            if (cage.elevated()) {
                cage.finish(player, 180);
            }
            return Pos.aim(player, 0.5, player.y(), 0.5).pitch(55).run();
        }
        if (ashore && player.onGround() && islandRadius > 48 && player.y() < 51) {
            stranded = true;
            ashore = false;
            stoneFloor = false;
            endStoneSteps = 0;
            target = null;
        }
        if (stranded) {
            if (player.y() < 55 || !player.onGround()) {
                return climbOut.climb(player);
            }
            stranded = false;
        }
        // An island can extend past the usual bridge landing. Once on solid ground, run from breath.
        if (!ashore && stoneFloor && endStoneSteps >= 2 && player.y() >= 56 && now < dodgeUntil) {
            leaveBridge();
        }
        if (!cloudClose && !cloudTargeted && !cage.elevated() && islandRadius > 31
                && (!ashore || islandRadius < 55 || now >= dodgeUntil)
                && player.equipped("minecraft:shield")) {
            var guard = guardEdge(player, now);
            if (guard != null) {
                target = null;
                return guard;
            }
        }

        if (!ashore) {
            if (player.onGround() && Math.hypot(player.x(), player.z()) < 54 && player.y() < 46) {
                return climbOut.climb(player);
            }
            if (anchor != null && (anchor.distance(player) > 2.5
                    || Math.abs(player.y() - anchor.y() - 1) > 1.5)) {
                anchor = null;
                destination = null;
                walkingUntil = 0;
                edging = false;
                clearance = 0;
            }
            if (!player.onGround() && !player.inWater() && Math.hypot(player.x(), player.z()) > 24
                    && (now - lastGroundTick >= 2 || player.y() < 46)) {
                return Pos.aim(player, 0.5, player.eyeY(), 0.5).move(true, false);
            }
            if (cloudClose || cloudTargeted || hurt) {
                var evade = evadeOnBridge(player);
                if (evade != null) {
                    return evade;
                }
            }
            if (!ashore) {
                var approach = approach(player);
                if (approach != null) {
                    return approach;
                }
            }
        }

        if (portal != null) {
            target = null;
            double dist = portal.distance(player);
            if (dist < 4.2) {
                boolean jump = player.onGround() && (player.horizontalCollision()
                        || dist < 2.6 && player.y() < portal.y() + 0.9);
                return portal.aim(player).move(true, jump);
            }
            return travel(player, portal.x() + 0.5, portal.z() + 0.5, 0.2, true);
        }

        if (cage.elevated()) {
            var action = cage.step(player, cloudTargeted || cloudClose && nearCloud.distance(player) < 2.5);
            if (action != null) {
                return action;
            }
        }
        if (!player.onGround() && !player.inWater()
                && Math.hypot(player.x(), player.z()) > 44
                && (now - lastGroundTick >= 12 || player.y() < 46)) {
            target = null;
            return Pos.aim(player, 0.5, player.eyeY(), 0.5).move(true, false);
        }

        if (player.health() < 11.5f && (player.food() >= 18 || Food.ready(player) > 0)) {
            healing = true;
        } else if (player.health() >= 17.5f || player.food() < 18 && Food.ready(player) == 0) {
            healing = false;
        }

        if (cloudClose || cloudTargeted) {
            double cx = nearCloud != null ? nearCloud.hitX() : player.x();
            double cz = nearCloud != null ? nearCloud.hitZ() : player.z();
            dodge(player, cx, cz, true, false);
        } else if (hurt) {
            boolean dragonClose = now - flySeen <= 8
                    && Math.hypot(flyX - player.x(), flyZ - player.z()) < 15;
            // A passing dragon and its breath often hit us beside a passive Enderman.
            boolean possibleEnderman = !landed && damage >= 3.4 && damage < 4.8;
            if (possibleEnderman) {
                endermanAlertUntil = now + 80;
                needMoat = true;
                endermanScan = 5;
                dodgeUntil = now;
            }
            if (!possibleEnderman && dragonClose && player.health() < 9.5f) {
                dodge(player, 0.5, 0.5, true, true);
            }
        }

        if (player.count("minecraft:water_bucket") > 0) {
            lostWater = null;
            lostWaterSince = 0;
            recoverClicks = 0;
            waterRecoveries = 0;
            failedWater.clear();
        }
        if (!cloudClose && !cloudTargeted && moat != null) {
            var pool = tendMoat(player, food, now);
            if (pool != null) {
                target = null;
                return pool;
            }
        }
        if (cloudClose || cloudTargeted) {
            if (moat != null && player.count("minecraft:water_bucket") == 0) {
                lostWater = moat;
                lostWaterSince = now;
                if (moat.distance(player) < 2.8 && now >= moatUseAfter) {
                    var bucket = player.find("minecraft:bucket"::equals);
                    if (bucket != null) {
                        if (bucket.slot() != player.selectedSlot()) {
                            return Crafting.equip(player, bucket.slot());
                        }
                        moatUseAfter = now + 4;
                        moat = null;
                        return lostWater.aim(player).interact();
                    }
                }
            }
            moat = null;
            needMoat = false;
        }
        if (!cloudClose && !cloudTargeted && moat == null && needMoat
                && (player.onGround() || now - lastGroundTick <= 12) && !player.inWater()
                && player.count("minecraft:water_bucket") > 0) {
            var pool = startMoat(player, now);
            if (pool != null) {
                target = null;
                return pool;
            }
        }
        if (now >= endermanAlertUntil) {
            needMoat = false;
        }
        boolean swimming = player.inWater();
        if (swimming && now >= dodgeUntil && lostWater != null && lostWater.distance(player) <= 3.0) {
            var scoop = recoverWater(player, now);
            if (scoop != null) {
                return scoop;
            }
        }
        if (swimming && now >= dodgeUntil) {
            double radius = Math.hypot(player.x(), player.z());
            float outward = Pos.aim(player, 0, player.eyeY(), 0).yaw() + 180;
            escapeYaw = safestHeading(player, radius < 15 ? outward : outward + 90, false, true);
            dodgeUntil = now + 12;
        }
        if (now < dodgeUntil) {
            target = null;
            double radius = Math.hypot(player.x(), player.z());
            if (player.horizontalCollision()) {
                dodgeStuck++;
                if (dodgeStuck >= 6 && now >= wallTurnAfter) {
                    float candidate;
                    if (radius < 22) {
                        float outward = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw() + 180;
                        candidate = (outward + ((now / 10) % 2 == 0 ? 55 : -55) + 360) % 360;
                    } else {
                        candidate = (escapeYaw + 105) % 360;
                    }
                    escapeYaw = safestHeading(player, candidate, true, true);
                    wallTurnAfter = now + 10;
                    dodgeLockUntil = Math.max(dodgeLockUntil, wallTurnAfter);
                    dodgeStuck = 0;
                }
            } else {
                dodgeStuck = 0;
            }
            boolean safeEdge = radius < 36 || !Explore.unsafe(player, escapeYaw);
            if (!safeEdge && now >= wallTurnAfter) {
                escapeYaw = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
                wallTurnAfter = now + 10;
                dodgeLockUntil = wallTurnAfter;
                dodgeStuck = 0;
            }
            boolean hop = swimming || player.onGround() && (player.horizontalCollision() || radius < 38);
            var escape = Controls.look(escapeYaw, 48).move(true, hop);
            return swimming ? escape : escape.run();
        }
        dodgeStuck = 0;

        if (now < endermanAlertUntil) {
            var defense = defendEnderman(player, now);
            if (defense != null) {
                target = null;
                return defense;
            }
        }

        if (healing) {
            double radius = Math.hypot(player.x(), player.z());
            if (radius < 15.5) {
                target = null;
                float outward = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw() + 180;
                float safeYaw = safestHeading(player, outward, true, true);
                var step = Controls.look(safeYaw, 40).move(true,
                        player.horizontalCollision() && player.onGround());
                return player.food() > 6 ? step.run() : step;
            }
            var meal = safeEat(player, food);
            if (meal != null) {
                target = null;
                return meal;
            }
            if (player.food() >= 18) {
                return patrol(player);
            }
        }

        boolean dragonSitting = dragon != null && now - lastCentralDragon <= 14 && perchTicks >= 12;
        boolean dragonPerched = dragon != null && now - dragonSeen <= 12
                && Math.hypot(dragon.hitX(), dragon.hitZ()) < 9.5;
        if (!cloudClose && !cloudTargeted && !dragonSitting && !dragonPerched && moat == null && lostWater != null
                && player.count("minecraft:water_bucket") == 0 && player.count("minecraft:bucket") > 0) {
            var scoop = recoverWater(player, now);
            if (scoop != null) {
                target = null;
                return scoop;
            }
        }

        if (!dragonPerched || player.health() < 14 || player.food() <= 14) {
            var meal = safeEat(player, food);
            if (meal != null) {
                target = null;
                return meal;
            }
        }
        if (player.y() < 53 && player.onGround() && !player.inWater()
                && Math.hypot(player.x(), player.z()) < 54) {
            return climbOut.climb(player);
        }
        if (player.x() > 35 && Math.abs(player.z()) < 16 && player.y() >= 53 && scan == 0) {
            if (arrivalSide == 0) {
                arrivalSide = player.z() < 0 ? -1 : 1;
            }
            double x = player.x() > 46 && Math.abs(player.z()) < 9 ? 47 : 32;
            return travel(player, x, arrivalSide * 12, 0.8, true);
        }

        if (target == null && scan >= 24) {
            var action = cage.step(player, false);
            if (action != null) {
                return action;
            }
        }

        var shot = shoot(player);
        if (shot == null && target == null && cage.firingAt() == null && !healing && !dragonSitting) {
            shot = shootOverRim(player);
        }
        if (shot != null) {
            dragonDrawn = 0;
            return shot;
        }

        boolean safeMelee = player.health() >= 8.0f || player.count(DragonFight::arrow) == 0
                || player.count("minecraft:bow") == 0;
        if (!healing && safeMelee && cage.firingAt() == null && dragon != null && now - dragonSeen <= 14
                && (dragonSitting || dragon.distance(player) < 3.5)) {
            target = null;
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            return melee(player, falling);
        }

        var volley = shootDragon(player);
        return volley != null ? volley : patrol(player);
    }

    private Controls tendMoat(Observation player, Food food, int now) {
        if (now >= moatPickAfter - 16 && player.count("minecraft:water_bucket") > 0) {
            moat = null;
            lostWater = null;
            moatAfter = now + 110;
            return null;
        }
        if (now > moatUntil + 65 || moat.distance(player) > 5.5) {
            if (player.count("minecraft:water_bucket") == 0) {
                lostWater = moat;
                lostWaterSince = now;
            }
            moat = null;
            return null;
        }
        boolean threatened = nearEnderman != null && now - nearEndermanSeen <= 12
                && nearEnderman.distance(player) < 4.0;
        boolean resting = player.health() < 17 && (player.food() >= 18 || Food.ready(player) > 0);
        if ((threatened || resting) && now < moatUntil) {
            moatPickAfter = Math.max(moatPickAfter, now + 36);
        }
        if (now < moatPickAfter) {
            double distance = moat.distance(player);
            var inward = moat.aim(player);
            if (threatened && now < endermanAlertUntil && now - nearEndermanSeen <= 3
                    && nearEnderman.distance(player) < 3.2) {
                var defense = defendEnderman(player, now);
                if (defense != null) {
                    return defense;
                }
            }
            if (distance > 0.72) {
                return inward.move(true, player.horizontalCollision() && player.inWater());
            }
            if (now >= moatPlacedAt + 6) {
                var meal = food.eat(player);
                if (meal != null) {
                    return meal.use() ? inward.move(distance > 0.35, false).interact() : meal;
                }
            }
            return distance > 0.35 ? inward.move(true, false) : Controls.look(player.yaw() + 55, 35);
        }
        var bucket = player.find("minecraft:bucket"::equals);
        if (bucket == null) {
            moat = null;
            return null;
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot());
        }
        var aim = moat.aim(player);
        if (now >= moatUseAfter) {
            moatUseAfter = now + 4;
            return aim.interact();
        }
        return aim;
    }

    private Controls safeEat(Observation player, Food food) {
        var meal = food.eat(player);
        if (meal != null && meal.use() && !player.inWater()) {
            return Controls.look(player.yaw(), 52).interact();
        }
        return meal;
    }

    private Controls recoverWater(Observation player, int now) {
        if (Math.hypot(lostWater.x(), lostWater.z()) > 54 || now - lostWaterSince > 440 || recoverClicks >= 3) {
            failedWater.add(lostWater);
            lostWater = null;
            recoverClicks = 0;
            waterRecoveries++;
            return null;
        }
        double dist = lostWater.distance(player);
        if (dist > 2.8) {
            for (var mark : breath.keySet()) {
                if (Math.hypot(mark.x() - lostWater.x(), mark.z() - lostWater.z()) < 5.0) {
                    return null;
                }
            }
            return travel(player, lostWater.x() + 0.5, lostWater.z() + 0.5, 1.5, true);
        }
        var bucket = player.find("minecraft:bucket"::equals);
        if (bucket == null) {
            lostWater = null;
            recoverClicks = 0;
            return null;
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot());
        }
        var aim = lostWater.aim(player);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        if (now >= moatUseAfter) {
            moatUseAfter = now + 4;
            recoverClicks++;
            return aim.interact();
        }
        return aim;
    }

    private Controls startMoat(Observation player, int now) {
        if (now < moatAfter && player.health() >= 10.0f) {
            return null;
        }
        var bucket = player.find("minecraft:water_bucket"::equals);
        if (bucket == null) {
            return null;
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot());
        }
        var down = Controls.look(player.yaw(), 90);
        if (!Mining.aligned(player, down)) {
            return down;
        }
        var hit = player.view().crosshair();
        if (hit != null && "up".equals(hit.face()) && Navigator.dryGround(hit.block())) {
            moat = Pos.adjacent(hit);
            lostWater = moat;
            lostWaterSince = now;
            moatPlacedAt = now;
            moatPickAfter = now + 105;
            moatUntil = now + 320;
            moatUseAfter = now + 4;
            needMoat = false;
            return down.interact();
        }
        return null;
    }

    private Controls defendEnderman(Observation player, int now) {
        if (nearEnderman != null && now - nearEndermanSeen <= 3 && nearEnderman.distance(player) < 4.4) {
            endermanScan = 0;
            if (nearEnderman.distance(player) < 3.0 && now == nearEndermanSeen
                    && player.count("minecraft:water_bucket") == 0) {
                var strike = combat.strike(player, nearEnderman).move(false, false);
                defendingAt = now;
                return strike.attack() ? strike : strike.pitch(12);
            }
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            var aim = nearEnderman.aim(player).pitch(34);
            return player.equipped("minecraft:shield") ? aim.interact() : aim;
        }
        if (endermanScan > 0) {
            endermanScan--;
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            var turn = Controls.look(player.yaw() + 72, 35);
            return player.equipped("minecraft:shield") ? turn.interact() : turn;
        }
        return null;
    }

    private Controls guardEdge(Observation player, int now) {
        double nearest = 16;
        for (var entity : player.view().entities()) {
            if ("minecraft:ender_dragon".equals(entity.type()) && !"tail".equals(entity.part())
                    && entity.distance(player) < nearest && entity.hitY() < player.eyeY() + 7) {
                nearest = entity.distance(player);
                guardYaw = entity.aim(player).yaw();
                guardedUntil = now + 18;
            }
        }
        if (now >= guardedUntil) {
            return null;
        }
        var equip = Combat.arm(player);
        if (equip != null) {
            return equip.sneaking();
        }
        var guard = Controls.look(guardYaw, 24).interact();
        if (!ashore) {
            return guard.sneaking();
        }
        float inward = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
        double facing = Math.cos(Math.toRadians(inward - guardYaw));
        return facing < -0.5 ? guard.retreat() : guard.move(facing > 0.5, false);
    }

    private Controls evadeOnBridge(Observation player) {
        if (!player.onGround()) {
            return null;
        }
        double r = Math.hypot(player.x(), player.z());
        if ((r < 84 || player.y() >= 56) && stoneFloor && endStoneSteps >= 2 && player.y() >= 46) {
            return leaveBridge();
        }
        Pos feet = Pos.feet(player);
        boolean alongX = Math.abs(player.x()) >= Math.abs(player.z());
        int dx = alongX ? (player.x() > 0 ? -1 : 1) : 0;
        int dz = alongX ? 0 : (player.z() > 0 ? -1 : 1);
        double cx = nearCloud != null ? nearCloud.hitX() : player.x() + dx;
        double cz = nearCloud != null ? nearCloud.hitZ() : player.z() + dz;
        Pos bestStep = null;
        double bestDist = -1;
        for (var face : player.view().blocks()) {
            if (!"up".equals(face.face()) || !solid(face) || Math.abs(face.y() + 1 - feet.y()) > 1) {
                continue;
            }
            Pos pos = Pos.of(face);
            double d = pos.distance(player);
            if (d < 0.8 || d > 4.5) {
                continue;
            }
            double away = Math.hypot(pos.x() + 0.5 - cx, pos.z() + 0.5 - cz);
            if (away > bestDist) {
                bestDist = away;
                bestStep = pos;
            }
        }
        if (bestStep != null) {
            return bestStep.aim(player).move(true, bestStep.y() + 1 > feet.y()).sneaking();
        }
        float retreatYaw = Pos.aim(player, player.x() - dx * 4.0, player.eyeY(), player.z() - dz * 4.0).yaw();
        return Controls.look(retreatYaw, 40).move(true, player.horizontalCollision()).sneaking();
    }

    private Controls approach(Observation player) {
        var hit = player.view().crosshair();
        if (walkingUntil != 0 && destination != null) {
            boolean arrived = player.onGround() && destination.distance(player) < 0.34
                    && Math.abs(player.y() - destination.y() - 1) < 0.1;
            if (!arrived && player.tick() < walkingUntil) {
                return advance(player);
            }
            anchor = null;
            destination = null;
            walkingUntil = 0;
        }

        if (!player.onGround()) {
            return player.still().sneaking();
        }
        if (anchor == null) {
            Pos below = Pos.feet(player).offset(0, -1, 0);
            if (!below.matches(hit) || !"up".equals(hit.face())) {
                var down = below.aim(player).sneaking();
                if (Mining.aligned(player, down)) {
                    // At a ledge our feet can be supported by a neighbouring block.
                    for (var face : player.view().blocks()) {
                        if ("up".equals(face.face()) && face.y() == below.y() && solid(face)
                                && Math.abs(face.x() + 0.5 - player.x()) <= 0.81
                                && Math.abs(face.z() + 0.5 - player.z()) <= 0.81) {
                            return Pos.of(face).aim(player).move(true, false).sneaking();
                        }
                    }
                }
                return down;
            }
            anchor = below;
            boolean onEnd = END_STONE.equals(hit.block());
            endStoneSteps = onEnd ? endStoneSteps + 1 : 0;
            stoneFloor = onEnd && player.y() >= 46 && (Math.hypot(player.x(), player.z()) < 84 || endStoneSteps >= 2);
            edging = false;
            clearance = 0;
        }

        boolean alongX = Math.abs(anchor.x()) >= Math.abs(anchor.z());
        int dx = alongX ? (anchor.x() > 0 ? -1 : 1) : 0;
        int dz = alongX ? 0 : (anchor.z() > 0 ? -1 : 1);
        Pos next = anchor.offset(dx, 0, dz);

        if (edging) {
            Pos head = next.offset(0, 2, 0);
            if (head.matches(hit) && END_STONE.equals(hit.block())) {
                return Mining.breakBlock(player).sneaking();
            }
            if (player.view().blocks().stream().anyMatch(face -> head.matches(face) && END_STONE.equals(face.block()))) {
                return head.aim(player).sneaking();
            }
            Pos foot = next.offset(0, 1, 0);
            if (foot.matches(hit) && solid(hit)) {
                destination = foot;
                edging = false;
            } else if (player.horizontalCollision()) {
                return foot.aim(player).sneaking();
            }
        }

        if (destination == null && !edging) {
            var look = Pos.aim(player, next.x() + 0.5, next.y() + 0.95, next.z() + 0.5);
            if (!Mining.aligned(player, look)) {
                return look.sneaking();
            }
            if (next.matches(hit) && solid(hit)) {
                destination = next;
            } else if (next.offset(0, 1, 0).matches(hit) && solid(hit)) {
                // Keep the roof over a narrow landing until there's room behind us for knockback.
                double radius = Math.hypot(player.x(), player.z());
                if (radius > 56 && radius < 76 && player.y() < 54 && END_STONE.equals(hit.block())) {
                    return Mining.breakBlock(player).sneaking();
                }
                destination = next.offset(0, 1, 0);
            } else if (next.offset(0, 2, 0).matches(hit) && END_STONE.equals(hit.block())) {
                return Mining.breakBlock(player).sneaking();
            } else {
                for (var face : player.view().blocks()) {
                    if ("up".equals(face.face()) && END_STONE.equals(face.block())
                            && face.x() == next.x() && face.z() == next.z()
                            && face.y() < next.y() && face.y() >= next.y() - 2) {
                        destination = Pos.of(face);
                        break;
                    }
                }
                edging = destination == null;
            }
        }

        if (edging) {
            if (next.matches(hit) && solid(hit) && "up".equals(hit.face())) {
                destination = next;
                edging = false;
            } else {
                return extend(player, next, dx, dz);
            }
        }

        if (!stoneFloor && destination != null && destination.y() == anchor.y() && next.equals(destination)) {
            clearance = 1;
        }
        boolean climb = destination.y() > anchor.y();
        Pos roof = anchor.offset(0, 3, 0);
        while (clearance < (climb ? 3 : 1)) {
            Pos check = switch (clearance) {
                case 0 -> next.offset(0, 2, 0);
                case 1 -> roof;
                default -> next.offset(0, 3, 0);
            };
            var look = check.aim(player);
            if (!Mining.aligned(player, look)) {
                return look.sneaking();
            }
            if (check.matches(hit) || roof.matches(hit)) {
                if (END_STONE.equals(hit.block()) || Crafting.cobble(hit.block())) {
                    return Mining.breakBlock(player).sneaking();
                }
                if (stoneFloor) {
                    return leaveBridge();
                }
                return look.sneaking();
            }
            if (stoneFloor && !climb && (hit == null || !END_STONE.equals(hit.block()))) {
                return leaveBridge();
            }
            clearance++;
        }
        walkingUntil = player.tick() + 35;
        return advance(player);
    }

    private Controls leaveBridge() {
        ashore = true;
        anchor = null;
        destination = null;
        walkingUntil = 0;
        edging = false;
        clearance = 0;
        navigator.reset();
        return null;
    }

    private static boolean solid(BlockFace face) {
        return Mining.filler(face.block())
                || "minecraft:obsidian".equals(face.block()) || BEDROCK.equals(face.block());
    }

    private Controls advance(Observation player) {
        boolean climb = destination.y() > anchor.y();
        boolean descend = destination.y() < anchor.y();
        double distance = destination.distance(player);
        var move = destination.aim(player).move(distance > (descend ? 0.12 : 0.27),
                climb && player.onGround() && player.y() < destination.y() + 0.9);
        return descend ? move : move.sneaking();
    }

    private Controls extend(Observation player, Pos next, int dx, int dz) {
        var material = player.find(Mining::filler);
        if (material == null) {
            return player.still().sneaking();
        }
        if (material.slot() != player.selectedSlot()) {
            return Crafting.equip(player, material.slot()).sneaking();
        }
        float backYaw = (float) Math.toDegrees(Math.atan2(dx, -dz));
        var look = Controls.look(backYaw, 80.5f);
        var hit = player.view().crosshair();
        double progress = (player.x() - anchor.x() - 0.5) * dx
                + (player.z() - anchor.z() - 0.5) * dz;
        if (progress >= 0.95) {
            anchor = Pos.feet(player).offset(0, -1, 0);
            if (Math.hypot(player.x(), player.z()) < 54) {
                edging = false;
                anchor = null;
            }
            return look.retreat().sneaking();
        }
        if (player.horizontalCollision()) {
            edging = false;
            anchor = null;
            return next.aim(player).sneaking();
        }
        if (progress >= 0.52 && Mining.aligned(player, look) && player.tick() >= useAfter
                && anchor.matches(hit) && next.equals(Pos.adjacent(hit))) {
            useAfter = player.tick() + 2;
            return look.retreat().sneaking().interact();
        }
        return look.retreat().sneaking();
    }

    private void observe(Observation player) {
        int now = player.tick();
        double bestDragonScore = Double.POSITIVE_INFINITY;
        double bestCloudDist = Double.POSITIVE_INFINITY;
        double bestEnderDist = Double.POSITIVE_INFINITY;
        if (now % 20 == 0) {
            breath.values().removeIf(until -> until <= now);
        }
        var targeted = player.view().targeted();
        double sumDragX = 0, sumDragY = 0, sumDragZ = 0;
        int dragParts = 0;
        SeenEntity body = null;
        boolean sawCentralLow = false;
        for (var entity : player.view().entities()) {
            double range = entity.distance(player);
            switch (entity.type()) {
                case "minecraft:end_crystal" -> {
                    lastCrystalSeen = now;
                    remember(player, entity);
                }
                case "minecraft:dragon_fireball", "minecraft:area_effect_cloud" -> {
                    boolean incoming = entity.type().endsWith("fireball");
                    if (incoming && range < 24 && moat != null) {
                        moatUntil = now;
                        moatPickAfter = now;
                    }
                    if (!incoming && Math.abs(entity.hitY() - player.y()) < 3.5) {
                        var position = new Pos((int) Math.floor(entity.hitX()), 0, (int) Math.floor(entity.hitZ()));
                        breath.put(position, now + 220);
                        if (range < bestCloudDist) {
                            bestCloudDist = range;
                            nearCloud = entity;
                            nearCloudSeen = now;
                        }
                    }
                    double danger = incoming ? 28 : 5.0;
                    if (range < danger && now >= dodgeAfter) {
                        dodge(player, entity.hitX(), entity.hitZ(), incoming || range < 3.8, false);
                    }
                }
                case "minecraft:enderman" -> {
                    if (range < bestEnderDist && range < 7.0) {
                        bestEnderDist = range;
                        nearEnderman = entity;
                        nearEndermanSeen = now;
                    }
                }
                case "minecraft:ender_dragon" -> {
                    if ("body".equals(entity.part())) {
                        body = entity;
                    }
                    if ("head".equals(entity.part()) && range < 3.1) {
                        if (now - headSeen > 2) {
                            headSince = now;
                        }
                        headSeen = now;
                    }
                    sumDragX += entity.hitX();
                    sumDragY += entity.hitY();
                    sumDragZ += entity.hitZ();
                    dragParts++;
                    double refY = fountain != null ? fountain.y() + 2.0 : player.eyeY();
                    boolean low = Math.abs(entity.hitY() - refY) < 7.0 || Math.abs(entity.hitY() - player.eyeY()) < 6.5;
                    boolean central = Math.hypot(entity.hitX(), entity.hitZ()) < 9.5;
                    if (low && central) {
                        sawCentralLow = true;
                    }
                    if (range < 4.5 || low && central && range < 30) {
                        double centerDist = Math.hypot(entity.hitX(), entity.hitZ());
                        double score = range * 2.0 + centerDist * 0.25
                                + Math.max(0, entity.hitY() - player.eyeY() - 2.6) * 1.5
                                - (entity.equals(targeted) ? 4.0 : 0)
                                - ("head".equals(entity.part()) ? 34.0 : 0);
                        if (score < bestDragonScore) {
                            bestDragonScore = score;
                            dragon = entity;
                            dragonSeen = now;
                        }
                    }
                }
            }
        }
        if (sawCentralLow) {
            perchTicks = now - lastCentralDragon <= 16 ? Math.min(200, perchTicks + Math.max(1, now - lastCentralDragon)) : 1;
            lastCentralDragon = now;
        } else if (now - lastCentralDragon > 16) {
            perchTicks = 0;
        }
        if (dragParts > 0) {
            double cx = sumDragX / dragParts;
            double cy = sumDragY / dragParts;
            double cz = sumDragZ / dragParts;
            if (body != null) {
                // A wing or tail entering the view can shift the average several blocks.
                double depth = 1.25 / Math.max(1, body.distance(player));
                cx = body.hitX() + (body.hitX() - player.x()) * depth;
                cy = body.hitY() + (body.hitY() - player.eyeY()) * depth;
                cz = body.hitZ() + (body.hitZ() - player.z()) * depth;
            }
            int dt = now - flySeen;
            if (dt >= 1 && dt <= 4) {
                double jump = Math.hypot(Math.hypot(cx - flyX, cz - flyZ), cy - flyY);
                if (jump < 3.5 * dt) {
                    double vx = (cx - flyX) / dt;
                    double vy = (cy - flyY) / dt;
                    double vz = (cz - flyZ) / dt;
                    double speed = Math.hypot(Math.hypot(vx, vz), vy);
                    double cap = speed > 1.2 ? 1.2 / speed : 1.0;
                    double alpha = jump > 1.8 * dt ? 0.08 : 0.21;
                    flyVx = flyVx * (1 - alpha) + vx * cap * alpha;
                    flyVy = flyVy * (1 - alpha) + vy * cap * alpha;
                    flyVz = flyVz * (1 - alpha) + vz * cap * alpha;
                }
            } else {
                flyVx = flyVy = flyVz = 0;
            }
            flyX = cx;
            flyY = cy;
            flyZ = cz;
            flySeen = now;
        }
        boolean needWater = lostWater == null && waterRecoveries < 2
                && player.count("minecraft:water_bucket") == 0
                && player.count("minecraft:bucket") > 0;
        for (var face : player.view().blocks()) {
            cage.observe(face);
            rim.observe(face);
            if (needWater && "minecraft:water".equals(face.block()) && face.y() >= 48
                    && Math.hypot(face.x(), face.z()) < 50) {
                Pos wp = Pos.of(face);
                boolean nearFailed = false;
                for (Pos fw : failedWater) {
                    if (Math.hypot(fw.x() - wp.x(), fw.z() - wp.z()) < 9.0) {
                        nearFailed = true;
                        break;
                    }
                }
                if (!nearFailed && (lostWater == null || wp.distance(player) < lostWater.distance(player))) {
                    lostWater = wp;
                    lostWaterSince = now;
                    recoverClicks = 0;
                }
            }
            if (("minecraft:fire".equals(face.block()) || "minecraft:lava".equals(face.block()))
                    && Math.abs(face.y() - player.y()) < 2 && Pos.of(face).distance(player) < 2.5) {
                dodge(player, face.x() + 0.5, face.z() + 0.5, true, false);
            }
        }
    }

    private void dodge(Observation player, double x, double z, boolean urgent, boolean outward) {
        int now = player.tick();
        if (now < wallTurnAfter || now < dodgeLockUntil) {
            return;
        }
        if (!urgent && now < dodgeUntil) {
            return;
        }
        double dx = player.x() - x;
        double dz = player.z() - z;
        double currentRadius = Math.hypot(player.x(), player.z());
        float away;
        if ((outward && currentRadius < 26) || currentRadius < 5.5) {
            away = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw() + 180;
        } else if (Math.hypot(dx, dz) > 0.3) {
            away = (float) Math.toDegrees(Math.atan2(-dx, dz));
        } else {
            double angle = Math.atan2(player.z(), player.x());
            away = (float) Math.toDegrees(Math.atan2(-Math.sin(angle + Math.PI / 2), Math.cos(angle + Math.PI / 2)));
        }
        if (currentRadius > 55) {
            away = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
        }
        escapeYaw = safestHeading(player, away, urgent, true);
        dodgeUntil = now + (urgent ? 28 : 32);
        dodgeLockUntil = dodgeUntil;
        dodgeAfter = now + 8;
        dodgeStuck = 0;
        navigator.reset();
    }

    private float safestHeading(Observation player, float preferred, boolean urgent, boolean avoidCenter) {
        float bestYaw = preferred;
        double best = Double.NEGATIVE_INFINITY;
        double currentRadius = Math.hypot(player.x(), player.z());
        int now = player.tick();
        for (int turn = 0; turn < 360; turn += 30) {
            float yaw = (preferred + turn) % 360;
            double angle = Math.toRadians(yaw);
            double dx = -Math.sin(angle);
            double dz = Math.cos(angle);
            double score = (urgent ? 1.5 : 2.5) * Math.cos(Math.toRadians(turn))
                    + (urgent ? 1.2 : 1.8) * Math.cos(Math.toRadians(yaw - player.yaw()));
            if (player.horizontalCollision() && Math.cos(Math.toRadians(yaw - player.yaw())) > 0.4) {
                score -= 90;
            }
            if (currentRadius > 32 && Explore.unsafe(player, yaw)) {
                score -= 60;
            }
            for (int step : new int[]{1, 2, 4, 7, 10}) {
                double x = player.x() + dx * step;
                double z = player.z() + dz * step;
                double radius = Math.hypot(x, z);
                if (currentRadius > 32) {
                    score -= Math.max(0, radius - currentRadius) * 2.5;
                } else if (avoidCenter) {
                    if (currentRadius < 6.0) {
                        score += (radius - currentRadius) * 3.5;
                    } else {
                        score -= Math.max(0, radius - 28) * 1.2 + Math.max(0, 12.0 - radius) * 6.5;
                    }
                }
                double clearance = 7.0;
                for (var mark : breath.keySet()) {
                    clearance = Math.min(clearance, Math.hypot(mark.x() + 0.5 - x, mark.z() + 0.5 - z));
                }
                if (nearCloud != null && now - nearCloudSeen <= 6) {
                    clearance = Math.min(clearance, Math.hypot(nearCloud.hitX() - x, nearCloud.hitZ() - z));
                }
                if (step <= 4 && clearance < 4.0) {
                    score -= (4.0 - clearance) * 30;
                } else {
                    score += clearance;
                }
            }
            if (score > best) {
                best = score;
                bestYaw = yaw;
            }
        }
        return bestYaw;
    }

    private Controls melee(Observation player, boolean falling) {
        int now = player.tick();
        double flat = Math.hypot(dragon.hitX() - player.x(), dragon.hitZ() - player.z());
        double radius = Math.hypot(player.x(), player.z());
        boolean freshPerch = now - lastMeleeTick > 12;
        if (freshPerch) {
            closestApproach = radius;
            approachProgress = now;
            flankUntil = 0;
        } else if (now >= flankUntil && now - lastMeleeTick <= 4 && !player.onGround()
                && radius - prevMeleeRadius > 0.18 && radius > 5.0) {
            perchAngleIdx = (perchAngleIdx + 1) % 4;
            flankUntil = now + 30;
            closestApproach = radius;
            approachProgress = now;
        }
        prevMeleeRadius = radius;
        lastMeleeTick = now;

        var hit = player.view().targeted();
        double d3 = Math.hypot(flat, dragon.hitY() - player.eyeY());
        boolean head = "head".equals(dragon.part()) && now - dragonSeen <= 2;
        boolean onHead = hit != null && "head".equals(hit.part());
        boolean facingHead = head || "neck".equals(dragon.part()) && now == dragonSeen;
        if (perchTicks >= 12 && radius < 13 && facingHead && flat < 5.5) {
            var aim = dragon.aim(player);
            boolean underHead = flat < 1.75 && radius > 4;
            boolean inReach = hit != null && "minecraft:ender_dragon".equals(hit.type());
            boolean liningUp = head && headSeen == now && now - headSince < 4;
            if (inReach && player.attackReady() && now - lastStrike >= 10
                    && (onHead || !liningUp && (falling || now - lastStrike >= 16))) {
                lastStrike = now;
                return player.still().mine();
            }
            if (liningUp) {
                return aim;
            }
            if (underHead) {
                var back = aim.retreat();
                return player.equipped("minecraft:shield") && now - lastStrike < 9 ? back.interact() : back;
            }
            boolean stepIn = flat > 2.65 || !inReach && flat > 2.35 && d3 > 3.0;
            boolean jump = player.onGround() && (player.horizontalCollision()
                    || !head && !onHead && flat < 3.1 && now - lastStrike >= 5 && dragon.hitY() > player.eyeY());
            return aim.move(stepIn, jump);
        }
        if (head && !onHead) {
            var aim = dragon.aim(player);
            boolean close = flat <= 2.5;
            boolean jump = player.onGround() && (player.horizontalCollision()
                    || d3 > 2.9 && flat < 3.0 && dragon.hitY() > player.eyeY());
            var step = aim.move(!close, jump);
            return flat > 4.5 && player.food() > 6 ? step.run() : step;
        }
        if (hit != null && "minecraft:ender_dragon".equals(hit.type())) {
            closestApproach = radius;
            approachProgress = now;
            flankUntil = 0;
            boolean perched = perchTicks >= 12 && radius < 11;
            boolean ready = player.attackReady() && now - lastStrike >= 10;
            if (ready && (falling || !perched || player.inWater() || now - lastStrike >= 20)) {
                lastStrike = now;
                return player.still().mine();
            }
            if (perched) {
                boolean jump = player.onGround() && now - lastStrike >= 5;
                if (!onHead && radius > 4.0) {
                    return Pos.aim(player, 0.5, player.eyeY() + 1.5, 0.5).move(true, jump);
                }
                return player.still().move(false, jump);
            }
        }
        if (now - dragonSeen <= 3 && d3 <= 4.35 && flat <= 3.1 && !player.inWater()) {
            closestApproach = radius;
            approachProgress = now;
            flankUntil = 0;
            boolean stepIn = flat > 1.7 && radius > 3.9;
            return dragon.aim(player).move(stepIn, player.onGround());
        }
        double targetAngle = perchAngleIdx * (Math.PI / 2.0);
        if (nearCloud != null && now - nearCloudSeen <= 15 && Math.hypot(nearCloud.hitX(), nearCloud.hitZ()) < 10) {
            targetAngle = Math.atan2(-nearCloud.hitZ(), -nearCloud.hitX());
        }
        double entryX = 0.5 + 2.2 * Math.cos(targetAngle);
        double entryZ = 0.5 + 2.2 * Math.sin(targetAngle);
        if (radius > 16.5) {
            closestApproach = radius;
            approachProgress = now;
            return travel(player, 0.5 + 4.8 * Math.cos(targetAngle), 0.5 + 4.8 * Math.sin(targetAngle), 2.5, true);
        }
        if (radius + 0.4 < closestApproach) {
            closestApproach = radius;
            approachProgress = now;
        } else if (now >= flankUntil && radius > 4.2 && now - approachProgress > 22) {
            perchAngleIdx = (perchAngleIdx + 1) % 4;
            flankUntil = now + 34;
            approachProgress = now;
            closestApproach = radius;
        }
        if (now < flankUntil && radius > 4.2) {
            closestApproach = radius;
            approachProgress = now;
            float toCenter = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
            float offset = radius > 11.5 ? 74 : (radius < 6.5 ? 88 : 82);
            float orbitYaw = toCenter + flankSide * offset;
            if (nearCloud != null && now - nearCloudSeen <= 8) {
                double rad = Math.toRadians(orbitYaw);
                double nx = player.x() - Math.sin(rad) * 3.0;
                double nz = player.z() + Math.cos(rad) * 3.0;
                if (Math.hypot(nx - nearCloud.hitX(), nz - nearCloud.hitZ()) < 4.2) {
                    flankSide = -flankSide;
                    orbitYaw = toCenter + flankSide * offset;
                }
            }
            var flank = Controls.look(orbitYaw, 42).move(true,
                    player.horizontalCollision() && player.onGround());
            return player.food() > 6 ? flank.run() : flank;
        }
        boolean stepOverRim = player.onGround() && player.horizontalCollision() && radius > 1.5;
        if (radius > 5.5) {
            var aim = Pos.aim(player, entryX, dragon.hitY(), entryZ);
            var step = aim.move(true, stepOverRim);
            return player.food() > 6 && radius > 6.2 ? step.run() : step;
        }
        double targetY = now - dragonSeen <= 3 ? dragon.hitY()
                : (fountain != null ? fountain.y() + 3.4 : player.y() + 3.4);
        var aim = now - dragonSeen <= 3 ? dragon.aim(player)
                : Pos.aim(player, 0.5, targetY, 0.5);
        boolean moveIn = radius > 1.35 && flat > 1.4;
        if (moveIn) {
            return Controls.look(aim.yaw(), aim.pitch()).move(true, stepOverRim);
        }
        return aim;
    }

    private void remember(Observation player, SeenEntity entity) {
        cage.sight(entity, player.tick());
        for (var crystal : crystals) {
            if (Math.hypot(Math.hypot(crystal.x - entity.hitX(), crystal.z - entity.hitZ()),
                    crystal.y - entity.hitY()) < 3) {
                crystal.observe(player, entity);
                return;
            }
        }
        var crystal = new Crystal();
        crystal.observe(player, entity);
        crystals.add(crystal);
    }

    static boolean arrow(String item) {
        return "minecraft:arrow".equals(item) || "minecraft:spectral_arrow".equals(item);
    }

    private Controls shoot(Observation player) {
        int now = player.tick();
        if (target == null) {
            if (!player.onGround() || player.count(DragonFight::arrow) == 0 || player.count("minecraft:bow") == 0) {
                return null;
            }
            Pos focus = cage.firingAt();
            double best = Double.POSITIVE_INFINITY;
            for (var crystal : crystals) {
                if (crystal.ready > now || crystal.seen != now && !crystal.unanswered(now)) {
                    continue;
                }
                if (focus != null) {
                    if (Math.hypot(focus.x() + 0.5 - crystal.x, focus.z() + 0.5 - crystal.z) < 2.5) {
                        target = crystal;
                        break;
                    }
                    continue;
                }
                if (cage.behindBars(crystal.x, crystal.z)) {
                    continue;
                }
                if (crystal.shots >= 3 && Math.hypot(crystal.lastX - player.x(), crystal.lastZ - player.z()) < 10) {
                    continue;
                }
                double flat = Math.hypot(crystal.x - player.x(), crystal.z - player.z());
                double rise = crystal.y - player.eyeY();
                if (rise > 24 && flat < 38.0 || rise > 18 && flat < rise * 1.12 || flat > 60) {
                    continue;
                }
                double range = crystal.range(player);
                double cost = range + crystal.shots * 16;
                if (range > 14 && cost < best && crystal.arc(player) != null) {
                    target = crystal;
                    best = cost;
                }
            }
            drawn = 0;
        }
        if (target == null) {
            return null;
        }
        var bow = player.find("minecraft:bow"::equals);
        if (cage.firingAt() != null) {
            target.align(cage.firingAt());
        }
        var arc = target.arc(player);
        if (bow == null || arc == null || target.range(player) <= 14
                || now - target.seen > 8 && !target.unanswered(now) || !player.onGround()) {
            target.ready = now + 35;
            target = null;
            return drawn > 0 ? player.still().select((player.selectedSlot() + 1) % 9) : null;
        }
        if (bow.slot() != player.selectedSlot()) {
            drawn = 0;
            return Crafting.equip(player, bow.slot());
        }
        if (drawn < 20) {
            var look = Pos.aim(player, target.x, target.y, target.z);
            if (drawn == 0 && !Mining.aligned(player, look)) {
                return look;
            }
            drawn++;
            return look.interact();
        }
        if (drawn++ == 20 || !Mining.aligned(player, arc)) {
            return arc.interact();
        }
        if (Math.hypot(target.lastX - player.x(), target.lastZ - player.z()) >= 10) {
            target.shots = 0;
        }
        target.lastX = player.x();
        target.lastZ = player.z();
        target.shots++;
        target.shotAt = now;
        target.ready = now + (target.shots < 2 ? 55 : target.shots < 4 ? 140 : 280);
        if (cage.firingAt() != null) {
            cage.finish(player, 420);
        }
        target = null;
        return arc;
    }

    private Controls shootDragon(Observation player) {
        int now = player.tick();
        if (healing || cage.firingAt() != null || now - lastCrystalSeen <= 350 || now < dragonShotAfter
                || !player.onGround() || player.count(DragonFight::arrow) == 0 || player.count("minecraft:bow") == 0) {
            dragonDrawn = 0;
            return null;
        }
        int stale = now - flySeen;
        int maxStale = dragonDrawn >= 14 ? 5 : 3;
        double maxRange = dragonDrawn >= 14 ? 42 : 38;
        double estX = flyX + flyVx * Math.min(stale, 4);
        double estY = flyY + flyVy * Math.min(stale, 4);
        double estZ = flyZ + flyVz * Math.min(stale, 4);
        double dist = Math.hypot(Math.hypot(estX - player.x(), estZ - player.z()), estY - player.eyeY());
        double refY = fountain != null ? fountain.y() + 2.5 : player.eyeY();
        boolean perched = perchTicks >= 8 || Math.hypot(estX, estZ) < 9.5 && Math.abs(estY - refY) < 7.5;
        if (stale > maxStale || perched || dist < 8 || dist > maxRange
                || dist > 32 && dragonDrawn >= 20 && player.count(DragonFight::arrow) < 18) {
            if (dragonDrawn > 0) {
                dragonDrawn = 0;
                return player.still().select((player.selectedSlot() + 1) % 9);
            }
            return null;
        }
        var bow = player.find("minecraft:bow"::equals);
        if (bow == null) {
            dragonDrawn = 0;
            return null;
        }
        if (bow.slot() != player.selectedSlot()) {
            dragonDrawn = 0;
            return Crafting.equip(player, bow.slot());
        }
        var baseShot = ballisticShot(player, estX, estY, estZ);
        if (baseShot == null) {
            dragonDrawn = 0;
            return null;
        }
        double lead = Math.min(baseShot.ticks(), 15) * 0.92;
        double leadY = Math.min(baseShot.ticks(), 10) * 0.8;
        double hSpd = Math.hypot(flyVx, flyVz);
        double px = estX + flyVx * lead;
        double py = estY + flyVy * leadY + 0.1;
        double pz = estZ + flyVz * lead;
        // Correct the flight time for targets moving toward or away from us.
        if (hSpd > 0.12) {
            var intercept = ballisticShot(player, px, py, pz);
            if (intercept != null) {
                double extra = Math.clamp(intercept.ticks() - baseShot.ticks(), -3, 3) * 0.8;
                px += flyVx * extra;
                pz += flyVz * extra;
            }
        }
        var shot = ballisticShot(player, px, py, pz);
        if (shot == null) {
            dragonDrawn = 0;
            return null;
        }
        var arc = shot.aim();
        lastDragonDraw = now;
        if (dragonDrawn < 20) {
            var track = Pos.aim(player, estX, estY, estZ);
            dragonDrawn++;
            return (dragonDrawn >= 16 ? arc : track).interact();
        }
        if (dragonDrawn++ == 20) {
            return arc.interact();
        }
        dragonDrawn = 0;
        dragonShotAfter = now + 4;
        return arc;
    }

    private Controls shootOverRim(Observation player) {
        Pos top = rim.center();
        int now = player.tick();
        var bow = player.find("minecraft:bow"::equals);
        if (top == null || bow == null || player.count(DragonFight::arrow) == 0
                || now < rimRetry || rimShots >= 4 || !player.onGround()) {
            return null;
        }
        if (rimLastTick + 1 != now) {
            rimDraw = 0;
        }
        rimLastTick = now;
        double range = top.distance(player);
        if (range < 55 || range > 62) {
            double x = top.x() + 0.5;
            double z = top.z() + 0.5;
            double scale = 1 - 59 / Math.hypot(x, z);
            rimDraw = 0;
            return travel(player, x * scale, z * scale, 1.5, true);
        }
        if (bow.slot() != player.selectedSlot()) {
            rimDraw = 0;
            return Crafting.equip(player, bow.slot());
        }
        // Aim above the measured rim. The far side of the arc clears the lip even from ground level.
        double height = switch (rimShots) {
            case 1 -> 3.45;
            case 2 -> 2.65;
            default -> 3.1;
        };
        var shot = ballisticShot(player, top.x() + 0.5, top.y() + height, top.z() + 0.5);
        if (shot == null) {
            rimRetry = now + 60;
            return null;
        }
        if (rimDraw++ < 22 || !Mining.aligned(player, shot.aim())) {
            return shot.aim().interact();
        }
        rimDraw = 0;
        rimShots++;
        rimRetry = now + 2;
        return shot.aim();
    }

    private static Shot ballisticShot(Observation player, double x, double y, double z) {
        double flat = Math.hypot(x - player.x(), z - player.z());
        double rise = y - player.eyeY();
        double previous = Math.hypot(flat, rise);
        double sum = 0;
        double drop = 0;
        for (int tick = 1; tick <= 60; tick++) {
            sum = 1 + 0.99 * sum;
            double nextDrop = 5 * (tick - sum);
            double error = Math.hypot(flat, rise + nextDrop) - 3 * sum;
            if (error <= 0) {
                double fraction = previous / (previous - error);
                double correction = drop + fraction * (nextDrop - drop);
                return new Shot(Pos.aim(player, x, y + correction, z), tick);
            }
            previous = error;
            drop = nextDrop;
        }
        return null;
    }

    private Controls patrol(Observation player) {
        int now = player.tick();
        double radius = Math.hypot(player.x(), player.z());
        Crystal vantage = null;
        for (var crystal : crystals) {
            if (crystal.seen > 0 && now - crystal.seen < 1200 && crystal.ready <= now
                    && !cage.behindBars(crystal.x, crystal.z)) {
                vantage = crystal;
                break;
            }
        }
        if (vantage != null && !healing && player.count(DragonFight::arrow) > 0 && player.count("minecraft:bow") > 0) {
            double flat = Math.hypot(vantage.x - player.x(), vantage.z - player.z());
            double rise = vantage.y - player.eyeY();
            double d3 = Math.hypot(flat, rise);
            boolean needReposition = rise > 24 && flat < 38.0 || rise > 18 && flat < rise * 1.12
                    || d3 > 64.0 || flat > 60 || flat < 16.0
                    || vantage.shots >= 3 && Math.hypot(vantage.lastX - player.x(), vantage.lastZ - player.z()) < 10.5;
            if (needReposition) {
                double cr = Math.max(1.0, Math.hypot(vantage.x, vantage.z));
                double ux = vantage.x / cr;
                double uz = vantage.z / cr;
                double sideSign = (vantage.shots % 2 == 0) ? 1.0 : -1.0;
                double standoff = rise > 32 ? 53 : 46;
                double vx = vantage.x - ux * standoff - uz * 10.0 * sideSign;
                double vz = vantage.z - uz * standoff + ux * 10.0 * sideSign;
                if (Math.hypot(player.x() - vx, player.z() - vz) > 3.5) {
                    return travel(player, vx, vz, 2.5, true);
                }
            }
            var aim = Pos.aim(player, vantage.x, vantage.y, vantage.z);
            if (Mining.aligned(player, aim) && now - vantage.seen > 4) {
                vantage.seen = -10000;
            }
            return aim;
        }
        boolean periodicSweep = now % 500 < 16 && !healing;
        boolean huntingCrystals = now - lastCrystalSeen < 350 || scan < 24 || periodicSweep;
        if (!huntingCrystals && !healing) {
            if (radius > 13.5) {
                return travel(player, 0.5, 0.5, 10.5, true);
            }
            if (radius < 8.5) {
                float outward = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw() + 180;
                float safeYaw = safestHeading(player, outward, false, true);
                var step = Controls.look(safeYaw, 48).move(true,
                        player.horizontalCollision() && player.onGround());
                return player.food() > 6 ? step.run() : step;
            }
            if (now - flySeen <= 26) {
                return Pos.aim(player, flyX, Math.max(flyY, player.eyeY() + 2.6), flyZ);
            }
            int frame = scan++ % 16;
            if (frame < 4) {
                double fy = fountain != null ? fountain.y() + 4.5 : player.eyeY() + 3.2;
                return Pos.aim(player, 0.5, fy, 0.5);
            }
            float pitch = frame < 10 ? -36 : -56;
            return Controls.look((frame * 45) % 360, pitch);
        }
        if (radius > 20) {
            return travel(player, 0.5, 0.5, 6.5, true);
        }
        var equip = Combat.arm(player);
        if (equip != null) {
            return equip;
        }
        double currentAngle = Math.atan2(player.z(), player.x());
        if (scan == 0 || Math.cos(bearing - currentAngle) < 0.35) {
            bearing = currentAngle + 0.45;
        }
        if (now >= scanAfter) {
            int cycle = 24;
            int frame = scan++ % cycle;
            if (frame == cycle - 1) {
                scanAfter = now + 24;
                if (radius < 22) {
                    bearing = currentAngle + 0.72;
                }
            }
            float pitch = switch (frame / 8) {
                case 0 -> -36;
                case 1 -> -60;
                default -> 48;
            };
            return Controls.look((scan * 47) % 360, pitch);
        }
        double orbit = healing ? 19 : ((scan / 24) % 2 == 1 ? 22 : 11);
        double x = 0.5 + orbit * Math.cos(bearing);
        double z = 0.5 + orbit * Math.sin(bearing);
        if (Math.hypot(player.x() - x, player.z() - z) > 1.2) {
            return travel(player, x, z, 0.8, radius > 12);
        }
        return Pos.aim(player, 0.5, player.y() + 6.0, 0.5);
    }

    private Controls travel(Observation player, double x, double z, double stop, boolean sprint) {
        if (Math.hypot(player.x(), player.z()) < 30 && Math.hypot(x, z) < 30) {
            var aim = Pos.aim(player, x, player.y(), z);
            float yaw = breath.isEmpty() ? aim.yaw() : safestHeading(player, aim.yaw(), false, false);
            boolean advance = Math.hypot(player.x() - x, player.z() - z) > stop;
            var move = Controls.look(yaw, 48).move(advance,
                    player.horizontalCollision() && player.onGround());
            return sprint && advance && player.food() > 6 ? move.run() : move;
        }
        var move = navigator.toward(player, x, z, stop);
        if (move.forward() && move.pitch() < 42 && !move.attack() && !move.use()
                && move.click() == null && move.hotbar() < 0) {
            var res = Controls.look(move.yaw(), 46).move(true, move.jump());
            return sprint && Math.hypot(player.x(), player.z()) < 40 ? res.run() : res;
        }
        return move;
    }

    private static final class Crystal {
        double x;
        double y;
        double z;
        double lastX = Double.NaN;
        double lastZ = Double.NaN;
        int samples;
        int seen;
        int shots;
        int shotAt = -100;
        int ready;

        boolean unanswered(int now) {
            return seen > shotAt + 38 && now - seen <= 500 && y > 90;
        }

        void align(Pos center) {
            x = center.x() + 0.5;
            y = center.y() + 1.25;
            z = center.z() + 0.5;
        }

        void observe(Observation player, SeenEntity entity) {
            double depth = 0.7 / Math.max(1, entity.distance(player));
            double weight = 1.0 / Math.min(16, ++samples);
            x += (entity.hitX() + (entity.hitX() - player.x()) * depth - x) * weight;
            y += (entity.hitY() + (entity.hitY() - player.eyeY()) * depth - y) * weight;
            z += (entity.hitZ() + (entity.hitZ() - player.z()) * depth - z) * weight;
            seen = player.tick();
        }

        double range(Observation player) {
            return Math.hypot(Math.hypot(x - player.x(), z - player.z()), y - player.eyeY());
        }

        Controls arc(Observation player) {
            double flat = Math.hypot(x - player.x(), z - player.z());
            boolean tall = y - player.eyeY() > 24;
            double bias = tall ? switch (shots % 4) {
                case 0 -> 0.4;
                case 1 -> 0.8;
                case 2 -> 0.05;
                default -> 1.15;
            } : switch (shots % 4) {
                case 0 -> 0.2;
                case 1 -> 0.6;
                case 2 -> -0.15;
                default -> 1.0;
            };
            double rise = y + bias + 0.1 - player.eyeY();
            double previous = Math.hypot(flat, rise);
            double sum = 0;
            double drop = 0;
            for (int tick = 1; tick <= 70; tick++) {
                sum = 1 + 0.99 * sum;
                double nextDrop = 5 * (tick - sum);
                double error = Math.hypot(flat, rise + nextDrop) - 3 * sum;
                if (error <= 0) {
                    double fraction = previous / (previous - error);
                    double correction = drop + fraction * (nextDrop - drop);
                    return Pos.aim(player, x, y + bias + 0.1 + correction, z);
                }
                previous = error;
                drop = nextDrop;
            }
            return null;
        }
    }
}
