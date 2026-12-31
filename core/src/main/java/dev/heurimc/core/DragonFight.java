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
    private final Map<Pos, Integer> breath = new HashMap<>();

    private boolean ashore;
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
    private int endermanAlertUntil;
    private int endermanScan;
    private SeenEntity nearEnderman;
    private int nearEndermanSeen;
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
    private int flankFlipAt;
    private double flyX, flyY, flyZ;
    private double flyVx, flyVy, flyVz;
    private int flySeen = -100;
    private int dragonDrawn;
    private int dragonShotAfter;

    private int lastTick = -2;
    private int lastGroundTick;
    private float lastHealth;

    DragonFight(Combat combat) {
        this.combat = combat;
    }

    Controls step(Observation player, Food food) {
        int now = player.tick();
        if (player.onGround()) {
            lastGroundTick = now;
        }
        boolean consecutive = now == lastTick + 1;
        boolean hurt = consecutive && player.health() < lastHealth;
        lastTick = now;
        lastHealth = player.health();
        if (!consecutive) {
            target = null;
            drawn = 0;
            dragonDrawn = 0;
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

        if (!ashore) {
            if (anchor != null && (anchor.distance(player) > 2.5
                    || Math.abs(player.y() - anchor.y() - 1) > 1.5)) {
                anchor = null;
                destination = null;
                walkingUntil = 0;
                edging = false;
                clearance = 0;
            }
            if (!player.onGround() && !player.inWater() && Math.hypot(player.x(), player.z()) > 24
                    && (now - lastGroundTick > 10 || player.y() < 46)) {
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
            var action = cage.step(player);
            if (action != null) {
                return action;
            }
        }
        if (player.y() < 56 && player.onGround() && !player.inWater()) {
            Pos feet = Pos.feet(player);
            boolean ceiling = false;
            for (var face : player.view().blocks()) {
                if (END_STONE.equals(face.block()) && face.y() >= feet.y() + 2 && face.y() <= feet.y() + 6
                        && Math.abs(face.x() - feet.x()) <= 1 && Math.abs(face.z() - feet.z()) <= 1) {
                    ceiling = true;
                    break;
                }
            }
            if (ceiling) {
                return climbOut.climb(player);
            }
        }
        if (!player.onGround() && !player.inWater() && Math.hypot(player.x(), player.z()) > 24
                && (now - lastGroundTick > 10 || player.y() < 54)) {
            target = null;
            return Pos.aim(player, 0.5, player.eyeY(), 0.5).move(true, false);
        }

        if (player.health() < 13.5f && (player.food() >= 18 || Food.ready(player) > 0)) {
            healing = true;
        } else if (player.health() >= 16.5f || player.food() < 18 && Food.ready(player) == 0) {
            healing = false;
        }

        if (cloudClose || cloudTargeted) {
            double cx = nearCloud != null ? nearCloud.hitX() : player.x();
            double cz = nearCloud != null ? nearCloud.hitZ() : player.z();
            dodge(player, cx, cz, true, false);
        } else if (hurt) {
            boolean dragonClose = dragon != null && now - dragonSeen <= 6 && dragon.distance(player) < 11.5;
            if (dragonClose && player.health() < 13) {
                dodge(player, 0.5, 0.5, true, true);
            } else if (!dragonClose) {
                endermanAlertUntil = now + 70;
                if (nearEnderman == null || nearEndermanSeen < now) {
                    endermanScan = 5;
                }
            }
        }

        boolean swimming = player.inWater();
        if (swimming && now >= dodgeUntil) {
            double radius = Math.hypot(player.x(), player.z());
            float outward = Pos.aim(player, 0, player.eyeY(), 0).yaw() + 180;
            escapeYaw = safestHeading(player, radius < 15 ? outward : outward + 90, false);
            dodgeUntil = now + 12;
        }
        if (now < dodgeUntil) {
            target = null;
            if (player.horizontalCollision()) {
                if (now >= wallTurnAfter) {
                    escapeYaw = (escapeYaw + 105) % 360;
                    wallTurnAfter = now + 10;
                    dodgeLockUntil = Math.max(dodgeLockUntil, wallTurnAfter);
                }
            } else if (now >= dodgeLockUntil && now % 4 == 0 && now >= wallTurnAfter) {
                escapeYaw = safestHeading(player, escapeYaw, false);
            }
            double radius = Math.hypot(player.x(), player.z());
            boolean safeEdge = radius < 36 || !Explore.unsafe(player, escapeYaw);
            if (!safeEdge && now >= wallTurnAfter) {
                escapeYaw = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
                wallTurnAfter = now + 10;
                dodgeLockUntil = wallTurnAfter;
            }
            var escape = Controls.look(escapeYaw, 42).move(true,
                    swimming || player.horizontalCollision() && player.onGround());
            return swimming ? escape : escape.run();
        }

        if (now < endermanAlertUntil) {
            var defense = defendEnderman(player, now);
            if (defense != null) {
                target = null;
                return defense;
            }
        }

        if (healing) {
            double radius = Math.hypot(player.x(), player.z());
            if (radius < 16.5) {
                target = null;
                float outward = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw() + 180;
                float safeYaw = safestHeading(player, outward, true);
                var step = Controls.look(safeYaw, 40).move(true,
                        player.horizontalCollision() && player.onGround());
                return player.food() > 6 ? step.run() : step;
            }
            var meal = food.eat(player);
            if (meal != null) {
                target = null;
                return meal;
            }
            if (player.food() >= 18) {
                return patrol(player);
            }
        }

        boolean dragonPerched = dragon != null && now - dragonSeen <= 12
                && Math.hypot(dragon.hitX(), dragon.hitZ()) < 9.5;
        if (!dragonPerched || player.health() < 12 || player.food() <= 10) {
            var meal = food.eat(player);
            if (meal != null) {
                target = null;
                return meal;
            }
        }

        if (target == null && scan >= 24) {
            var action = cage.step(player);
            if (action != null) {
                return action;
            }
        }

        if (!healing && cage.firingAt() == null && dragon != null && now - dragonSeen <= 14
                && (dragonPerched || dragon.distance(player) < 3.8)) {
            target = null;
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            return melee(player);
        }

        var shot = shoot(player);
        if (shot != null) {
            dragonDrawn = 0;
            return shot;
        }
        var volley = shootDragon(player);
        return volley != null ? volley : patrol(player);
    }

    private Controls defendEnderman(Observation player, int now) {
        if (nearEnderman != null && now - nearEndermanSeen <= 8 && nearEnderman.distance(player) < 4.4) {
            endermanScan = 0;
            if (nearEnderman.distance(player) < 3.6) {
                endermanAlertUntil = Math.max(endermanAlertUntil, now + 35);
                return combat.strike(player, nearEnderman);
            }
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            var aim = nearEnderman.aim(player);
            return player.equipped("minecraft:shield")
                    ? aim.move(false, false).interact()
                    : aim.move(!Explore.unsafe(player, aim.yaw()), false);
        }
        if (endermanScan > 0) {
            endermanScan--;
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            var turn = Controls.look(player.yaw() + 72, 26);
            return player.equipped("minecraft:shield") ? turn.interact() : turn;
        }
        return null;
    }

    private Controls evadeOnBridge(Observation player) {
        if (!player.onGround()) {
            return null;
        }
        double r = Math.hypot(player.x(), player.z());
        if (r < 76 && stoneFloor && endStoneSteps >= 2) {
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
                return below.aim(player).sneaking();
            }
            anchor = below;
            boolean onEnd = END_STONE.equals(hit.block());
            endStoneSteps = onEnd ? endStoneSteps + 1 : 0;
            stoneFloor = onEnd && (Math.hypot(player.x(), player.z()) < 76 || endStoneSteps >= 3);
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
        double progress = (player.x() - anchor.x() - 0.5) * dx
                + (player.z() - anchor.z() - 0.5) * dz;
        if (progress < 0.65) {
            return next.aim(player).move(true, false).sneaking();
        }
        var look = Pos.aim(player, anchor.x() + 0.5 + dx * 0.5,
                anchor.y() + 0.55, anchor.z() + 0.5 + dz * 0.5);
        if (player.tick() < useAfter) {
            return look.sneaking();
        }
        var material = player.find(Mining::filler);
        if (material == null) {
            return look.sneaking();
        }
        if (material.slot() != player.selectedSlot()) {
            return Crafting.equip(player, material.slot()).sneaking();
        }
        var hit = player.view().crosshair();
        if (Mining.aligned(player, look) && anchor.matches(hit) && next.equals(Pos.adjacent(hit))) {
            useAfter = player.tick() + 2;
            return look.interact().sneaking();
        }
        return look.sneaking();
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
        for (var entity : player.view().entities()) {
            double range = entity.distance(player);
            switch (entity.type()) {
                case "minecraft:end_crystal" -> {
                    lastCrystalSeen = now;
                    remember(player, entity);
                }
                case "minecraft:dragon_fireball", "minecraft:area_effect_cloud" -> {
                    boolean incoming = entity.type().endsWith("fireball");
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
                    sumDragX += entity.hitX();
                    sumDragY += entity.hitY();
                    sumDragZ += entity.hitZ();
                    dragParts++;
                    double refY = fountain != null ? fountain.y() + 2.5 : player.eyeY();
                    boolean low = Math.abs(entity.hitY() - refY) < 6.5 || Math.abs(entity.hitY() - player.eyeY()) < 6.0;
                    boolean central = Math.hypot(entity.hitX(), entity.hitZ()) < 9.5;
                    if (range < 4.2 || low && central && range < 28) {
                        double centerDist = Math.hypot(entity.hitX(), entity.hitZ());
                        double score = centerDist * 1.4 + range * 0.6
                                + Math.max(0, entity.hitY() - player.eyeY()) * 0.35
                                - (entity.equals(targeted) && centerDist < 5.5 ? 6.0 : 0);
                        if (score < bestDragonScore) {
                            bestDragonScore = score;
                            dragon = entity;
                            dragonSeen = now;
                        }
                    }
                }
            }
        }
        if (dragParts > 0) {
            double cx = sumDragX / dragParts;
            double cy = sumDragY / dragParts;
            double cz = sumDragZ / dragParts;
            int dt = now - flySeen;
            if (dt >= 1 && dt <= 4) {
                double vx = (cx - flyX) / dt;
                double vy = (cy - flyY) / dt;
                double vz = (cz - flyZ) / dt;
                double speed = Math.hypot(Math.hypot(vx, vz), vy);
                if (speed < 1.2) {
                    double cap = speed > 0.75 ? 0.75 / speed : 1.0;
                    flyVx = flyVx * 0.75 + vx * cap * 0.25;
                    flyVy = flyVy * 0.75 + vy * cap * 0.25;
                    flyVz = flyVz * 0.75 + vz * cap * 0.25;
                }
            } else {
                flyVx = flyVy = flyVz = 0;
            }
            flyX = cx;
            flyY = cy;
            flyZ = cz;
            flySeen = now;
        }
        for (var face : player.view().blocks()) {
            cage.observe(face);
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
        float away;
        if (outward && Math.hypot(player.x(), player.z()) < 26) {
            away = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw() + 180;
        } else if (Math.hypot(dx, dz) > 0.3) {
            away = (float) Math.toDegrees(Math.atan2(-dx, dz));
        } else {
            double angle = Math.atan2(player.z(), player.x());
            away = (float) Math.toDegrees(Math.atan2(-Math.sin(angle + Math.PI / 2), Math.cos(angle + Math.PI / 2)));
        }
        if (Math.hypot(player.x(), player.z()) > 34) {
            away = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
        }
        escapeYaw = safestHeading(player, away, urgent);
        dodgeUntil = now + (urgent ? 24 : 30);
        dodgeLockUntil = now + 18;
        dodgeAfter = now + 8;
        navigator.reset();
    }

    private float safestHeading(Observation player, float preferred, boolean urgent) {
        float bestYaw = preferred;
        double best = Double.NEGATIVE_INFINITY;
        double currentRadius = Math.hypot(player.x(), player.z());
        int now = player.tick();
        for (int turn = 0; turn < 360; turn += 30) {
            float yaw = (preferred + turn) % 360;
            double angle = Math.toRadians(yaw);
            double dx = -Math.sin(angle);
            double dz = Math.cos(angle);
            double score = (urgent ? 1.5 : 2.5) * Math.cos(Math.toRadians(turn));
            if (currentRadius > 32 && Explore.unsafe(player, yaw)) {
                score -= 60;
            }
            for (int step : new int[]{1, 2, 4, 7, 10}) {
                double x = player.x() + dx * step;
                double z = player.z() + dz * step;
                double radius = Math.hypot(x, z);
                if (currentRadius > 32) {
                    score -= Math.max(0, radius - currentRadius) * 4.0;
                } else {
                    score -= Math.max(0, radius - 28) * 1.2 + Math.max(0, 4.5 - radius);
                }
                double clearance = 7.0;
                for (var mark : breath.keySet()) {
                    clearance = Math.min(clearance, Math.hypot(mark.x() + 0.5 - x, mark.z() + 0.5 - z));
                }
                if (nearCloud != null && now - nearCloudSeen <= 6) {
                    clearance = Math.min(clearance, Math.hypot(nearCloud.hitX() - x, nearCloud.hitZ() - z));
                }
                if (step <= 4 && clearance < 3.6) {
                    score -= (3.6 - clearance) * 18;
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

    private Controls melee(Observation player) {
        int now = player.tick();
        double flat = Math.hypot(dragon.hitX() - player.x(), dragon.hitZ() - player.z());
        double radius = Math.hypot(player.x(), player.z());
        var hit = player.view().targeted();
        if (hit != null && "minecraft:ender_dragon".equals(hit.type())) {
            if (player.attackReady()) {
                closestApproach = radius;
                approachProgress = now;
                return player.still().mine();
            }
            if (radius <= 4.8) {
                closestApproach = radius;
                approachProgress = now;
                return hit.aim(player);
            }
        }
        if (radius > 16.5) {
            closestApproach = radius;
            approachProgress = now;
            double goalX = 0.5;
            double goalZ = 0.5;
            if (nearCloud != null && now - nearCloudSeen <= 15) {
                double cloudToCenter = Math.hypot(nearCloud.hitX(), nearCloud.hitZ());
                if (cloudToCenter > 0.5 && cloudToCenter < 10) {
                    goalX = -nearCloud.hitX() / cloudToCenter * 3.5;
                    goalZ = -nearCloud.hitZ() / cloudToCenter * 3.5;
                }
            }
            return travel(player, goalX, goalZ, 2.5, true);
        }
        if (radius + 0.45 < closestApproach) {
            closestApproach = radius;
            approachProgress = now;
        } else if (radius > 4.2 && now - approachProgress > 10) {
            flankUntil = now + 22;
            if (now >= flankFlipAt) {
                flankSide = -flankSide;
                flankFlipAt = now + 75;
            }
            approachProgress = now;
            closestApproach = radius;
        }
        if (now < flankUntil) {
            float toCenter = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
            float tangent = toCenter + flankSide * (radius > 9.5 ? 72 : 55);
            float safeYaw = safestHeading(player, tangent, false);
            var flank = Controls.look(safeYaw, 22).move(true,
                    player.horizontalCollision() && player.onGround());
            return player.food() > 6 ? flank.run() : flank;
        }
        boolean jump = player.onGround() && (player.horizontalCollision()
                || flat < 2.6 && dragon.hitY() > player.eyeY() + 1.8);
        var aim = radius > 4.8 ? Pos.aim(player, 0.5, dragon.hitY(), 0.5) : dragon.aim(player);
        var step = aim.move(radius > 3.6 && flat > 1.7, jump);
        return radius > 4.8 && player.food() > 6 ? step.run() : step;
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
                if (crystal.seen != now || crystal.ready > now) {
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
                || now - target.seen > 8 || !player.onGround()) {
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
        double estX = flyX + flyVx * Math.min(stale, 8);
        double estY = flyY + flyVy * Math.min(stale, 8);
        double estZ = flyZ + flyVz * Math.min(stale, 8);
        double dist = Math.hypot(Math.hypot(estX - player.x(), estZ - player.z()), estY - player.eyeY());
        double refY = fountain != null ? fountain.y() + 2.5 : player.eyeY();
        boolean perched = Math.hypot(estX, estZ) < 8.5 && Math.abs(estY - refY) < 6.0;
        if (stale > 12 || perched || dist < 9 || dist > 38) {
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
        double lead = Math.clamp(dist / 2.85, 2.0, 12.0) * 0.55;
        double px = estX + flyVx * lead;
        double py = estY + flyVy * Math.min(lead, 2.5);
        double pz = estZ + flyVz * lead;
        var arc = ballisticAim(player, px, py, pz);
        if (arc == null) {
            dragonDrawn = 0;
            return null;
        }
        if (dragonDrawn < 20) {
            var track = Pos.aim(player, estX, estY, estZ);
            if (dragonDrawn == 0 && !Mining.aligned(player, track)) {
                return track;
            }
            dragonDrawn++;
            return (dragonDrawn >= 16 ? arc : track).interact();
        }
        if (dragonDrawn++ == 20 || !Mining.aligned(player, arc)) {
            return arc.interact();
        }
        dragonDrawn = 0;
        dragonShotAfter = now + 10;
        return arc;
    }

    private static Controls ballisticAim(Observation player, double x, double y, double z) {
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
                return Pos.aim(player, x, y + correction, z);
            }
            previous = error;
            drop = nextDrop;
        }
        return null;
    }

    private Controls patrol(Observation player) {
        int now = player.tick();
        double radius = Math.hypot(player.x(), player.z());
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
        boolean huntingCrystals = now - lastCrystalSeen < 350 || scan < 24;
        if (now >= scanAfter) {
            int cycle = huntingCrystals ? 24 : 12;
            int frame = scan++ % cycle;
            if (frame == cycle - 1) {
                scanAfter = now + (huntingCrystals ? 44 : 14);
                if (radius < 22) {
                    bearing = currentAngle + 0.72;
                }
            }
            if (!huntingCrystals) {
                float pitch = frame < 6 ? -22 : -44;
                return Controls.look((frame * 60) % 360, pitch);
            }
            float pitch = switch (frame / 8) {
                case 0 -> -30;
                case 1 -> -58;
                default -> 38;
            };
            return Controls.look((scan * 47) % 360, pitch);
        }
        double orbit = healing ? 19 : huntingCrystals ? 9.5 : 10.5;
        double x = 0.5 + orbit * Math.cos(bearing);
        double z = 0.5 + orbit * Math.sin(bearing);
        if (Math.hypot(player.x() - x, player.z() - z) > 1.2) {
            return travel(player, x, z, 0.8, radius > 12);
        }
        if (!huntingCrystals && now - flySeen < 80) {
            return Pos.aim(player, flyX, flyY, flyZ);
        }
        return Pos.aim(player, 0.5, player.y() + 6.0, 0.5);
    }

    private Controls travel(Observation player, double x, double z, double stop, boolean sprint) {
        if (Math.hypot(player.x(), player.z()) < 30 && Math.hypot(x, z) < 30) {
            var aim = Pos.aim(player, x, player.y(), z);
            float yaw = breath.isEmpty() ? aim.yaw() : safestHeading(player, aim.yaw(), false);
            boolean advance = Math.hypot(player.x() - x, player.z() - z) > stop;
            var move = Controls.look(yaw, 35).move(advance,
                    player.horizontalCollision() && player.onGround());
            return sprint && advance && player.food() > 6 ? move.run() : move;
        }
        var move = navigator.toward(player, x, z, stop);
        if (move.forward() && move.pitch() < 18 && !move.attack() && !move.use()
                && move.click() == null && move.hotbar() < 0) {
            var res = Controls.look(move.yaw(), 24).move(true, move.jump());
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
        int ready;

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
            double bias = switch (shots % 3) {
                case 1 -> 0.35;
                case 2 -> -0.35;
                default -> 0;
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
