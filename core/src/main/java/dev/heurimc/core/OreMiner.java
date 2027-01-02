package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class OreMiner {
    private final Shaft shaft = new Shaft();
    private final Navigator approach = new Navigator();
    private final Map<Pos, Integer> skip = new HashMap<>();
    private final Map<Pos, Integer> visited = new HashMap<>();
    private final Map<Pos, Integer> blocked = new HashMap<>();
    private final Map<Pos, Integer> banks = new HashMap<>();
    private final LavaSeal seal = new LavaSeal();
    private final ShaftRelocate relocate = new ShaftRelocate();
    private final Explore surfaceEscape = new Explore(false);
    private int surfaceEscapeUntil;
    private Pos surfaceEscapeFrom;
    private int surfaceEscapeFails;
    private Pos relocateAnchor;
    private int relocateLoopCount;
    private Pos loopAnchor;
    private int loopTurns;
    private final int depth;
    private final String ore;
    private final String drop;
    private Pos target;
    private int deadline;
    private int descentTicks;
    private int descentNoSwing;
    private int nextDescent;
    private int scan;
    private int chase;
    private int lastChaseTick = -100;
    private int lastDropCount = -1;
    private int ignoreDrops;
    private int heading;
    private int stalled;
    private int emptyAhead;
    private Pos previous;
    private Pos turnSpot;
    private int turnsAtFeet;
    private int mined;
    private int before;
    private int wetUntil;
    private int scanLevel = Integer.MAX_VALUE;
    private int fallingUntil;
    private Passage bridge;
    private Pos bridgeGap;
    private Pos swimBank;
    private int swimUntil;
    private int lastSwimTick = -100;
    private int leavePadUntil;
    private int openWaterUntil;
    private int bankSeenUntil;
    private Pos danger;
    private Pos escapeStep;
    private int quietUntil;
    private int quietCooldown;
    private float lastHealth = 20;
    private int stepUntil;
    private int chamberUntil;
    private Pos chamberFront;
    private int chamberAway = -1;
    private Pillar escapePillar;
    private int escapeTargetY;
    private int escapeUntil;
    private Pos escapeCol;
    private int escapeRises;

    OreMiner(int depth) {
        this(depth, null, null);
    }

    OreMiner(int depth, String ore, String drop) {
        this.depth = depth;
        this.ore = ore;
        this.drop = drop;
    }

    Controls step(Observation player) {
        return step(player, false);
    }

    Controls step(Observation player, boolean visibleOnly) {
        if (player.inWater()) {
            return mine(player, visibleOnly);
        }
        int now = player.tick();
        if (!banks.isEmpty() && now % 32 == 0) {
            banks.values().removeIf(until -> until <= now);
        }
        Pos warden = nearbyWarden(player);
        boolean sonicBoom = player.dimension().equals("minecraft:overworld") && player.y() < 0
                && !player.inLava() && !player.burning()
                && lastHealth - player.health() >= 8.0f && warden == null;
        lastHealth = player.health();
        Pos shrieker = null;
        boolean surface = !visibleOnly && player.y() > 57 && player.onGround();
        for (var face : player.view().blocks()) {
            if (surface && face.y() >= player.y() - 1.1 && face.face().equals("up")) {
                if (face.block().equals("minecraft:water")) {
                    if (Pos.of(face).distance(player) >= WaterEscape.SHORE_RANGE) {
                        openWaterUntil = now + 60;
                    }
                } else if (!WaterEscape.placedPadBlock(face.block()) && WaterPocket.solidEnclosure(face.block())
                        && Pos.of(face).distance(player) < WaterEscape.SHORE_RANGE) {
                    bankSeenUntil = now + 100;
                }
            }
            boolean sculkThreat = face.block().equals("minecraft:sculk_shrieker")
                    || face.block().equals("minecraft:sculk_sensor")
                    || face.block().equals("minecraft:calibrated_sculk_sensor")
                    || face.block().equals("minecraft:sculk_catalyst")
                    || player.y() < 0 && face.block().equals("minecraft:sculk") && Pos.of(face).distance(player) <= 6;
            if (sculkThreat && Math.abs(face.y() - player.y()) <= 5) {
                Pos at = Pos.of(face);
                if (at.distance(player) <= 10 && (shrieker == null || at.distance(player) < shrieker.distance(player))) {
                    shrieker = at;
                }
                banks.put(at, now + 3600);
            }
            if (face.block().equals("minecraft:lava") && Math.abs(face.y() - player.y()) < 5
                    && Pos.of(face).distance(player) < 6) {
                Pos lava = Pos.of(face);
                banks.put(lava, now + 1200);
                banks.put(lava.offset(0, -1, 0), now + 1200);
                for (int yaw = 0; yaw < 360; yaw += 90) {
                    banks.put(ahead(lava, yaw), now + 1200);
                }
            }
        }
        Pos threat = warden != null ? warden : sonicBoom ? Pos.feet(player) : shrieker;
        if (threat != null && (warden != null || sonicBoom || now >= quietUntil && now >= quietCooldown)) {
            if (now >= quietUntil || !threat.equals(danger)) {
                escapeStep = null;
            }
            if (now >= quietUntil) {
                abandonDig(now);
                approach.reset();
                scan = 0;
                previous = null;
            }
            danger = threat;
            quietUntil = now + (warden != null || sonicBoom ? 320 : 360);
        }
        var close = seal.closeBreach(player);
        if (close != null) {
            return close;
        }
        if (now < quietUntil) {
            return withdraw(player);
        }
        var action = mine(player, visibleOnly);
        if (action == null) {
            return null;
        }
        var hit = player.view().crosshair();
        if (action.attack() && hit != null && banks.getOrDefault(Pos.of(hit), 0) > now) {
            abandonDig(now);
            return turn(player, Pos.feet(player));
        }
        seal.watch(player, action);
        return action;
    }

    private void abandonDig(int now) {
        if (target != null) {
            skip.put(target, now + 1200);
            target = null;
            mined = 0;
        }
        bridge = null;
        bridgeGap = null;
        swimBank = null;
        chamberFront = null;
        chamberAway = -1;
        escapePillar = null;
        escapeUntil = 0;
        relocate.reset();
        shaft.reset();
        descentTicks = descentNoSwing = 0;
        nextDescent = now + 180;
    }

    static Pos nearbyWarden(Observation player) {
        var nearest = player.view().targeted();
        if (nearest != null && !nearest.type().equals("minecraft:warden")) {
            nearest = null;
        }
        for (var mob : player.view().entities()) {
            if (mob.type().equals("minecraft:warden")
                    && (nearest == null || mob.distance(player) < nearest.distance(player))) {
                nearest = mob;
            }
        }
        return nearest == null || nearest.distance(player) > 18 ? null
                : new Pos((int) Math.floor(nearest.hitX()), (int) Math.floor(nearest.hitY()),
                (int) Math.floor(nearest.hitZ()));
    }

    private Controls withdraw(Observation player) {
        int now = player.tick();
        if (!player.onGround()) {
            return player.still().sneaking();
        }
        Pos feet = Pos.feet(player);
        if (escapeStep != null && (now >= stepUntil || escapeStep.y() != feet.y() || unsafeBank(escapeStep, now)
                || Math.abs(feet.x() - escapeStep.x()) + Math.abs(feet.z() - escapeStep.z()) != 1)) {
            if (now >= stepUntil) {
                blocked.put(escapeStep, now + 40);
            }
            escapeStep = null;
        }
        if (escapeStep == null) {
            // Prefer retracing the tunnel and verify each floor again before stepping.
            int best = Integer.MIN_VALUE;
            for (int yaw = 0; yaw < 360; yaw += 90) {
                Pos next = ahead(feet, yaw);
                int away = (next.x() - feet.x()) * (feet.x() - danger.x())
                        + (next.z() - feet.z()) * (feet.z() - danger.z());
                if (away < 0 || blocked.getOrDefault(next, 0) > now || unsafeBank(next, now)) {
                    continue;
                }
                int score = away + (visited.getOrDefault(next, 0) > now ? 24 : 0);
                if (score > best) {
                    best = score;
                    escapeStep = next;
                }
            }
            if (escapeStep == null) {
                int toward = cardinalToward(feet, danger, heading);
                blocked.put(ahead(feet, toward), now + 3600);
                heading = cardinalToward(danger, feet, (toward + 180) % 360);
                quietUntil = now;
                quietCooldown = now + 400;
                return Controls.look(heading, 0).sneaking();
            }
            stepUntil = now + 36;
        }
        var look = escapeStep.offset(0, -1, 0).aim(player).sneaking();
        boolean floor = false;
        for (var face : player.view().blocks()) {
            if (face.x() != escapeStep.x() || face.z() != escapeStep.z()) {
                continue;
            }
            if (face.y() == feet.y() || face.y() == feet.y() + 1) {
                floor = false;
                break;
            }
            if (face.y() == feet.y() - 1 && face.face().equals("up")
                    && (Navigator.dryGround(face.block()) || face.block().equals("minecraft:sculk"))) {
                floor = true;
            }
        }
        if (!floor || Explore.unsafe(player, look.yaw())) {
            if (Mining.aligned(player, look)) {
                blocked.put(escapeStep, now + 40);
                escapeStep = null;
            }
            return look;
        }
        heading = cardinalToward(feet, escapeStep, heading);
        blocked.put(feet, quietUntil + 300);
        return look.move(true, false);
    }

    private Controls mine(Observation player, boolean visibleOnly) {
        if (player.inWater()) {
            leavePadUntil = 0;
            bridge = null;
            bridgeGap = null;
            chamberFront = null;
            chamberAway = -1;
            if (descentTicks > 0) {
                relocate.markBad(Pos.feet(player), player.tick());
                descentTicks = descentNoSwing = 0;
            }
            Pos targetBank = relocate.swimTarget();
            if (targetBank != null) {
                swimBank = targetBank;
                swimUntil = player.tick() + 140;
                heading = cardinalToward(Pos.feet(player), targetBank, heading);
            }
            relocate.reset();
            wetUntil = player.tick() + 240;
            lastSwimTick = player.tick();
            shaft.follow(heading);
            if (swimBank != null && player.tick() < swimUntil) {
                if (swimBank.distance(player) < 0.45) {
                    swimBank = null;
                } else {
                    float yaw = Pos.aim(player, swimBank.x() + 0.5, swimBank.y(), swimBank.z() + 0.5).yaw();
                    return Controls.look(yaw, 16).move(true, true);
                }
            }
            int now = player.tick();
            boolean headingToHazard = false;
            for (var face : player.view().blocks()) {
                if (face.block().equals("minecraft:lava") && Math.abs(face.y() - player.y()) <= 2.5
                        && Pos.of(face).distance(player) < 5.5
                        && Math.cos(Math.toRadians(Pos.of(face).aim(player).yaw() - heading)) > 0.35) {
                    headingToHazard = true;
                    break;
                }
            }
            if (!headingToHazard && !banks.isEmpty()) {
                for (var entry : banks.entrySet()) {
                    Pos p = entry.getKey();
                    if (entry.getValue() > now && Math.abs(p.y() - player.y()) <= 2.5
                            && p.distance(player) < 5.5
                            && Math.cos(Math.toRadians(p.aim(player).yaw() - heading)) > 0.35) {
                        headingToHazard = true;
                        break;
                    }
                }
            }
            if (headingToHazard) {
                heading = (heading + 180) % 360;
                shaft.follow(heading);
            }
            return Controls.look(heading, -8).move(true, true);
        }
        var feet = Pos.feet(player);
        if (!visibleOnly && player.tick() < surfaceEscapeUntil && feet.y() >= 55) {
            if (surfaceEscapeFrom != null && surfaceEscapeFrom.distance(player) >= 6.0) {
                surfaceEscapeUntil = 0;
                surfaceEscapeFrom = null;
                turnsAtFeet = 0;
                stalled = 0;
                relocate.reset();
                shaft.reset();
            } else {
                return surfaceEscape.step(player);
            }
        }
        if (!visibleOnly && feet.y() > 57 && player.tick() < openWaterUntil && player.tick() >= bankSeenUntil
                && !player.inLava() && !player.burning() && player.air() >= 296 && !Combat.immediateThreat(player)
                && banks.isEmpty()) {
            if (player.tick() < leavePadUntil && !player.horizontalCollision() && !Explore.unsafe(player, heading)) {
                return Controls.look(heading, 32).move(true, false);
            }
            if (player.onGround() && WaterEscape.standingOnFloatingPad(player, feet)) {
                var exit = leavePad(player, feet);
                if (exit != null) {
                    return exit;
                }
            }
        }
        if (escapePillar != null) {
            var stack = player.find(Mining::filler);
            if (stack == null || player.inLava() || player.burning() || player.tick() >= escapeUntil
                    || player.onGround() && feet.y() >= escapeTargetY
                    || banks.getOrDefault(feet.offset(0, 2, 0), 0) > player.tick()) {
                escapePillar = null;
                escapeUntil = 0;
                turnsAtFeet = 0;
                stalled = 0;
                blocked.clear();
            } else {
                return escapePillar.rise(player, stack);
            }
        }
        if (relocate.active()) {
            var action = relocate.step(player, banks);
            if (action != null) {
                return action;
            }
            shaft.reset();
            descentTicks = 0;
            descentNoSwing = 0;
            stalled = 0;
            emptyAhead = 0;
            turnsAtFeet = 0;
            if (relocate.relocated(feet)) {
                if (relocateAnchor == null || feet.y() != relocateAnchor.y() || relocateAnchor.distance(player) > 6) {
                    relocateAnchor = feet;
                    relocateLoopCount = 1;
                } else {
                    relocateLoopCount++;
                }
                if (loopAnchor == null || feet.y() != loopAnchor.y() || loopAnchor.distance(player) > 3.5) {
                    loopAnchor = feet;
                    loopTurns = 1;
                } else {
                    loopTurns += 2;
                }
                if (relocate.crossedWater() || relocate.usedBridge()) {
                    heading = relocate.movedHeading(feet, heading);
                    shaft.follow(heading);
                }
                nextDescent = relocateLoopCount >= 4 ? Math.max(nextDescent, player.tick() + 320)
                        : relocate.usedBridge() && !relocate.crossedWater()
                        ? Math.max(nextDescent, player.tick() + 50) : 0;
            } else {
                nextDescent = Math.max(nextDescent, player.tick() + 160);
            }
        }
        if (!player.onGround()) {
            if (swimBank != null && player.tick() < swimUntil && player.tick() - lastSwimTick <= 12) {
                float yaw = Pos.aim(player, swimBank.x() + 0.5, swimBank.y(), swimBank.z() + 0.5).yaw();
                return Controls.look(yaw, 16).move(true, false);
            }
            return player.still();
        }
        if (swimBank != null) {
            swimBank = null;
            stalled = 0;
            turnsAtFeet = 0;
            shaft.follow(heading);
        }
        if (bridge != null) {
            if (bridge.gap() != null) {
                bridgeGap = bridge.gap();
            }
            var action = bridge.advance(player);
            if (bridge.gap() != null) {
                bridgeGap = bridge.gap();
            }
            if (action != null) {
                return action;
            }
            boolean crossed = bridge.crossed(player);
            Pos gap = bridgeGap;
            bridge = null;
            bridgeGap = null;
            shaft.follow(heading);
            if (!crossed) {
                return turn(player, feet);
            }
            if (gap != null) {
                relocate.rememberBridgeFloor(gap, player.tick());
            }
            stalled = 0;
            emptyAhead = 0;
            nextDescent = Math.max(nextDescent, player.tick() + 45);
            scan = 4;
        }
        if (player.pitch() > 35 && overDrop(player, feet)) {
            for (var face : player.view().blocks()) {
                if (face.y() != feet.y() - 1 || !face.face().equals("up") || !Navigator.dryGround(face.block())) {
                    continue;
                }
                Pos ground = Pos.of(face);
                if (Math.abs(ground.x() + 0.5 - player.x()) <= 0.81 && Math.abs(ground.z() + 0.5 - player.z()) <= 0.81) {
                    shaft.reset();
                    nextDescent = player.tick() + 160;
                    return ground.aim(player).move(true, false).sneaking();
                }
            }
        }
        if (scanLevel != feet.y()) {
            scanLevel = feet.y();
            descentTicks = 0;
            descentNoSwing = 0;
            scan = 4;
        }
        if (drop != null) {
            int have = player.count(drop);
            if (lastDropCount >= 0 && have > lastDropCount) {
                chase = 0;
            }
            lastDropCount = have;
        }
        if (mined > 0 && target != null && player.count(drop) > before) {
            target = null;
            mined = 0;
            scan = 6;
        }
        var activeHit = player.view().crosshair();
        boolean breakingOre = mined > 0 && target != null && player.tick() - mined <= 4
                && target.matches(activeHit) && activeHit.block().endsWith(ore);
        if (drop != null && !breakingOre && player.tick() >= ignoreDrops) {
            for (var entity : player.view().entities()) {
                if (!drop.equals(entity.item()) || Math.abs(entity.hitY() - player.y()) > 2.2) {
                    continue;
                }
                var aim = entity.aim(player);
                if (Explore.unsafe(player, aim.yaw())) {
                    continue;
                }
                double distance = Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z());
                boolean stepDown = safeDropStep(player, feet, entity);
                chase += !stepDown && distance <= 0.48 && Math.abs(entity.hitY() - player.y()) > 0.35 ? 3 : 1;
                if (chase > 35) {
                    ignoreDrops = player.tick() + 240;
                    chase = 0;
                    break;
                }
                lastChaseTick = player.tick();
                if (stepDown && (player.y() >= 55 || !overDrop(player, feet))) {
                    return player.y() < 55 ? aim.move(distance > 0.15, false).sneaking() : aim.move(distance > 0.15, false);
                }
                boolean jump = distance < 0.8 && entity.hitY() > player.y() + 1.6
                        && !overDrop(player, feet) && feet.distance(player) < 0.25
                        && Explore.support(player, aim.yaw());
                return aim.move(distance > 0.48, jump).sneaking();
            }
        }
        if (player.tick() - lastChaseTick > 45) {
            chase = 0;
        }
        boolean iron = "iron_ore".equals(ore) && player.y() < 55;
        if (iron) {
            observeChamber(player, feet);
        }
        boolean chamber = iron && player.tick() < chamberUntil;
        boolean cautious = chamber || iron && !player.equipped("minecraft:shield");
        if (target != null && player.tick() > deadline) {
            skip.put(target, player.tick() + 240);
            target = null;
        }
        if (target == null && ore != null) {
            find(player, feet, cautious, chamber);
        }
        if (target != null) {
            double reach = Math.hypot(target.distance(player), target.y() + 0.5 - player.eyeY());
            if (mined == 0 && cautious && !allowOre(player, feet, target, reach, chamber)) {
                skip.put(target, player.tick() + 240);
                target = null;
                approach.reset();
            }
        }
        if (target != null) {
            var aim = target.aim(player);
            var hit = player.view().crosshair();
            double reach = Math.hypot(target.distance(player), target.y() + 0.5 - player.eyeY());
            if (mined == 0 && !target.matches(hit) && reach > 4.2 && target.distance(player) > 2.6) {
                return approach.toward(player, target.x() + 0.5, target.z() + 0.5, 2.5);
            }
            if (target.matches(hit) && hit.block().endsWith(ore)) {
                if (hit.y() < player.y() && Math.abs(hit.x() + 0.5 - player.x()) < 0.81
                        && Math.abs(hit.z() + 0.5 - player.z()) < 0.81) {
                    return aim.retreat().sneaking();
                }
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
            } else if (chamber && mined == 0 && target.distance(player) > 2.2) {
                skip.put(target, player.tick() + 240);
                target = null;
            } else {
                return aim.move(true, false).sneaking();
            }
        }
        if (visibleOnly) {
            return null;
        }
        if (scan > 0) {
            scan--;
            return scan >= 4 ? Controls.look(player.yaw(), scan == 4 ? -65 : 68) : Controls.look(90 * scan, 15);
        }
        if (feet.y() > depth && player.tick() >= nextDescent && player.tick() >= wetUntil) {
            boolean allowWaterSwim = player.count(Mining::filler) < 3 || relocateLoopCount >= 3;
            if (relocate.isBadSpot(feet, player.tick())) {
                if (relocate.begin(player, feet, allowWaterSwim)) {
                    var move = relocate.step(player, banks);
                    if (move != null) {
                        return move;
                    }
                }
                nextDescent = player.tick() + 160;
            } else if (++descentTicks <= 185) {
                int now = player.tick();
                var descent = shaft.descend(player, floor -> unsafeBank(floor.offset(0, -1, 0), now)
                        || unsafeBank(floor.offset(0, 1, 0), now));
                if (descent == null) {
                    relocate.markBad(feet, now);
                    descentTicks = descentNoSwing = 0;
                    nextDescent = now + 180;
                    return turn(player, feet).sneaking();
                }
                var action = descent.sneaking();
                if (action.attack() && relocate.bridgeFloor(player)) {
                    shaft.reset();
                    relocate.markBad(feet, player.tick());
                    descentTicks = descentNoSwing = 0;
                    return Controls.look(heading, 48).sneaking();
                }
                descentNoSwing = action.attack() ? 0 : descentNoSwing + 1;
                if (descentNoSwing < 75) {
                    return action;
                }
                relocate.markBad(feet, player.tick());
                descentTicks = 0;
                descentNoSwing = 0;
                if (relocate.begin(player, feet, allowWaterSwim)) {
                    var move = relocate.step(player, banks);
                    if (move != null) {
                        return move;
                    }
                }
                nextDescent = player.tick() + 240;
            } else {
                relocate.markBad(feet, player.tick());
                nextDescent = player.tick() + 320;
            }
        }
        descentTicks = 0;
        descentNoSwing = 0;
        var action = tunnel(player, feet, chamber);
        shaft.follow(heading);
        return action;
    }

    private Controls leavePad(Observation player, Pos feet) {
        // A few blocks surrounded by open water cannot support a dry shaft.
        var floor = feet.offset(0, -1, 0);
        int water = 0;
        int adjacent = 0;
        int beyond = 0;
        for (var face : player.view().blocks()) {
            if (face.y() != floor.y() || !face.face().equals("up") || !face.block().equals("minecraft:water")) {
                continue;
            }
            water++;
            int dx = face.x() - floor.x();
            int dz = face.z() - floor.z();
            if (dx != 0 && dz != 0) {
                continue;
            }
            int bit = dx > 0 ? 8 : dx < 0 ? 2 : dz > 0 ? 1 : 4;
            if (Math.abs(dx) + Math.abs(dz) == 1) {
                adjacent |= bit;
            } else if (Math.abs(dx) + Math.abs(dz) == 2) {
                beyond |= bit;
            }
        }
        if (water < 10) {
            return null;
        }
        for (int turn : new int[]{0, 90, 270, 180}) {
            int yaw = (heading + turn) % 360;
            if ((adjacent & beyond & (1 << (yaw / 90))) != 0 && !Explore.unsafe(player, yaw)) {
                abandonDig(player.tick());
                heading = yaw;
                leavePadUntil = player.tick() + 10;
                return Controls.look(yaw, 32).move(true, false);
            }
        }
        return null;
    }

    private boolean safeDropStep(Observation player, Pos feet, Observation.SeenEntity entity) {
        if (entity.hitY() >= player.y() - 0.35 || entity.hitY() < player.y() - 1.2) {
            return false;
        }
        int tx = (int) Math.floor(entity.hitX());
        int tz = (int) Math.floor(entity.hitZ());
        if (Math.abs(tx - feet.x()) + Math.abs(tz - feet.z()) > 1) {
            return false;
        }
        Pos dropFloor = new Pos(tx, feet.y() - 2, tz);
        if (banks.getOrDefault(dropFloor, 0) > player.tick()
                || banks.getOrDefault(dropFloor.offset(0, 1, 0), 0) > player.tick()) {
            return false;
        }
        boolean seenFloor = false;
        for (var face : player.view().blocks()) {
            if (Math.abs(face.x() - tx) <= 1 && Math.abs(face.z() - tz) <= 1
                    && face.y() >= feet.y() - 3 && face.y() <= feet.y() + 1
                    && (Mining.liquid(face.block()) || face.block().equals("minecraft:powder_snow")
                    || face.block().equals("minecraft:magma_block") || face.block().equals("minecraft:cactus")
                    || face.block().equals("minecraft:pointed_dripstone"))) {
                return false;
            }
            if (dropFloor.matches(face) && face.face().equals("up")
                    && Navigator.dryGround(face.block())
                    && !Mining.falling(face.block()) && !face.block().endsWith("_leaves")) {
                seenFloor = true;
            }
        }
        return seenFloor;
    }

    private static boolean overDrop(Observation player, Pos feet) {
        for (var face : player.view().blocks()) {
            if (face.x() == feet.x() && face.z() == feet.z() && face.y() < feet.y() - 3) {
                return true;
            }
        }
        return false;
    }

    private boolean visible(Observation player) {
        for (var face : player.view().blocks()) {
            if (target.matches(face) && face.block().endsWith(ore)) {
                return true;
            }
        }
        return false;
    }

    // A strip tunnel can be long, but it has neither a wide skyline nor a deep floor.
    private void observeChamber(Observation player, Pos feet) {
        if (Math.abs(player.pitch()) >= 60 || player.view().blocks().size() < 10) {
            return;
        }
        int yaw = Math.floorMod(Math.round(player.yaw() / 90), 4) * 90;
        var front = ahead(feet, yaw);
        int dx = front.x() - feet.x(), dz = front.z() - feet.z();
        int far = 0, left = 0, right = 0, bias = 0;
        boolean tall = false;
        boolean mineshaft = false;
        boolean unshielded = !player.equipped("minecraft:shield");
        for (var face : player.view().blocks()) {
            if (unshielded && (face.block().equals("minecraft:oak_planks")
                    || face.block().equals("minecraft:oak_fence")
                    || face.block().equals("minecraft:cobweb")
                    || face.block().equals("minecraft:rail"))
                    && Pos.of(face).distance(player) <= 10) {
                mineshaft = true;
            }
            int x = face.x() - feet.x(), z = face.z() - feet.z();
            if (x * dx + z * dz < 2 || x * x + z * z < (unshielded ? 20 : 36)) {
                continue;
            }
            int side = z * dx - x * dz;
            if (far++ == 0) {
                left = right = side;
            }
            left = Math.min(left, side);
            right = Math.max(right, side);
            bias += side;
            tall |= face.y() >= feet.y() + 4 || face.y() < feet.y() - 2;
        }
        if (!mineshaft && (!tall || far < (unshielded ? 6 : 10) || right - left < (unshielded ? 3 : 4))) {
            return;
        }
        chamberUntil = player.tick() + (unshielded ? 160 : 80);
        if (wallFaces(player, front) == 3) {
            return;
        }
        if (yaw == heading) {
            chamberFront = front;
            chamberAway = bias == 0 ? (heading + 180) % 360 : (heading + (bias > 0 ? 270 : 90)) % 360;
        } else if (blocked.getOrDefault(front, 0) <= player.tick()) {
            blocked.put(front, player.tick() + 240);
        }
    }

    private static boolean allowOre(Observation player, Pos feet, Pos pos, double distance, boolean chamber) {
        if (!chamber) {
            return pos.y() >= feet.y() || distance <= 4.2
                    && (pos.y() == feet.y() - 1 || pos.distance(player) <= 2.2);
        }
        return distance <= 4.2 && pos.y() >= feet.y() - 1
                && pos.distance(player) <= (pos.y() < feet.y() ? 2.2 : 3.2);
    }

    private void find(Observation player, Pos feet, boolean cautious, boolean chamber) {
        var pick = Mining.pick(player);
        if (pick == null || pick.item().equals("minecraft:wooden_pickaxe")) {
            return;
        }
        if ((ore.equals("diamond_ore") || ore.equals("gold_ore"))
                && !pick.item().equals("minecraft:iron_pickaxe")
                && !pick.item().equals("minecraft:diamond_pickaxe")) {
            return;
        }
        double nearest = ore.equals("gravel") || chamber ? 4.2 : player.equipped("minecraft:shield") ? 14 : 7;
        skip.values().removeIf(tick -> tick <= player.tick());
        for (var face : player.view().blocks()) {
            if (!face.block().endsWith(ore)) {
                continue;
            }
            var pos = Pos.of(face);
            double height = Math.abs(pos.y() + 0.5 - player.eyeY());
            double distance = Math.hypot(pos.distance(player), height);
            if (cautious && !allowOre(player, feet, pos, distance, chamber)) {
                continue;
            }
            if (distance < nearest && (distance <= 4.2 || height < 3.5) && !skip.containsKey(pos)
                    && banks.getOrDefault(pos, 0) <= player.tick()) {
                nearest = distance;
                target = pos;
                mined = 0;
                deadline = player.tick() + 175 + (int) (Math.max(0, distance - 4.2) * 22);
            }
        }
    }

    private Controls tunnel(Observation player, Pos feet, boolean chamber) {
        stalled++;
        if (!feet.equals(previous)) {
            if (previous != null) {
                visited.put(previous, player.tick() + 2200);
                visited.values().removeIf(until -> until <= player.tick());
            }
            previous = feet;
            turnsAtFeet = 0;
            emptyAhead = 0;
            if (!visited.containsKey(feet)) {
                stalled = 0;
                if (feet.y() <= depth + 3) {
                    scan = 5;
                    return Controls.look(heading, -75);
                }
            } else if (visited.containsKey(ahead(feet, heading))) {
                heading = choose(feet, player.tick());
            }
        }
        Pos front = ahead(feet, heading);
        if (unsafeBank(front, player.tick())) {
            return turn(player, feet);
        }
        if (chamber && front.equals(chamberFront) && wallFaces(player, front) != 3) {
            int away = chamberAway;
            chamberFront = null;
            chamberAway = -1;
            return turn(player, feet, 240, away);
        }
        var hit = player.view().crosshair();
        if (hit != null && hit.block().equals("minecraft:snow") && hit.face().equals("up")
                && hit.y() < feet.y() && hit.y() >= feet.y() - 2 && player.view().targeted() == null
                && (hit.x() == front.x() && hit.z() == front.z()
                || hit.x() == 2 * front.x() - feet.x() && hit.z() == 2 * front.z() - feet.z())) {
            // Clear the thin layer so the next scan can verify the actual landing block.
            return player.still().mine().sneaking();
        }
        if (stalled > 140 || Explore.unsafe(player, heading)) {
            if (!chamber && !hazardAhead(player, front) && player.count(Mining::filler) >= 3
                    && blocked.getOrDefault(front, 0) <= player.tick()
                    && (feet.y() <= depth || ShaftRelocate.hasVisibleLanding(player, feet, heading))) {
                bridge = new Passage();
                bridge.start(player, front.x() + 0.5, front.z() + 0.5);
                return player.still().sneaking();
            }
            return turn(player, feet);
        }
        Pos upper = front.offset(0, 1, 0);
        if (front.matches(hit) || upper.matches(hit)) {
            emptyAhead = 0;
            if (Mining.liquid(hit.block()) || hit.block().equals("minecraft:bedrock")
                    || hit.block().equals("minecraft:obsidian")) {
                return turn(player, feet);
            }
            if (Mining.falling(hit.block())) {
                fallingUntil = player.tick() + 15;
            }
            return Mining.breakBlock(player);
        }
        for (var face : player.view().blocks()) {
            if (front.matches(face) || upper.matches(face)) {
                emptyAhead = 0;
                return Pos.of(face).aim(player);
            }
        }
        var ahead = Pos.aim(player, front.x() + 0.5, feet.y(), front.z() + 0.5);
        // Pitch changes with each stride. Still line up precisely along a narrow bridge.
        boolean aligned = Mining.aligned(player, ahead);
        if (hit != null && hit.x() == front.x() && hit.z() == front.z() && hit.y() < feet.y()
                && hit.y() >= feet.y() - 2 && hit.face().equals("up") && Navigator.dryGround(hit.block())
                && (aligned || !relocate.onBridge(feet, player.tick()) && !relocate.bridgeFloor(player)
                && Math.cos(Math.toRadians(player.yaw() - ahead.yaw())) > 0.98)) {
            emptyAhead = 0;
            if (player.tick() < fallingUntil) {
                return ahead;
            }
            return ahead.move(true, false);
        }
        if (!aligned) {
            return ahead;
        }
        if (hit == null && player.view().targeted() != null && player.view().targeted().item() != null) {
            Pos floor = front.offset(0, -1, 0);
            for (var face : player.view().blocks()) {
                if (floor.matches(face) && face.face().equals("up") && !Mining.liquid(face.block())
                        && player.tick() >= fallingUntil) {
                    emptyAhead = 0;
                    return ahead.move(true, false);
                }
            }
        }
        if (hit != null && Mining.liquid(hit.block())) {
            emptyAhead = 0;
            if (hit.block().equals("minecraft:water") && front.offset(0, -1, 0).matches(hit)
                    && hit.face().equals("up") && player.count(Mining::filler) >= 3
                    && blocked.getOrDefault(front, 0) <= player.tick()
                    && !relocate.isBadSpot(front, player.tick())
                    && (ShaftRelocate.hasVisibleLanding(player, feet, heading)
                    || wallFaces(player, ahead(front, heading)) != 0)) {
                bridge = new Passage();
                bridge.start(player, front.x() + 0.5, front.z() + 0.5);
                return player.still().sneaking();
            }
            return turn(player, feet);
        }
        if (hit != null && hit.y() >= feet.y() && Mining.vegetation(hit.block())) {
            emptyAhead = 0;
            return Mining.breakBlock(player);
        }
        if (player.tick() < fallingUntil) {
            return ahead;
        }
        if (++emptyAhead == 2) {
            return Controls.look(heading, 0);
        }
        if (emptyAhead >= 4) {
            if (!chamber && !hazardAhead(player, front) && player.count(Mining::filler) >= 3
                    && blocked.getOrDefault(front, 0) <= player.tick()
                    && ShaftRelocate.hasVisibleLanding(player, feet, heading)) {
                emptyAhead = 0;
                bridge = new Passage();
                bridge.start(player, front.x() + 0.5, front.z() + 0.5);
                return player.still().sneaking();
            }
            return turn(player, feet);
        }
        if (feet.y() > depth && stalled >= 28) {
            return turn(player, feet);
        }
        if (stalled % 8 == 7) {
            return Controls.look(heading, 0);
        }
        return ahead;
    }

    private static Pos ahead(Pos feet, int yaw) {
        return switch (yaw) {
            case 0 -> feet.offset(0, 0, 1);
            case 90 -> feet.offset(-1, 0, 0);
            case 180 -> feet.offset(0, 0, -1);
            case 270 -> feet.offset(1, 0, 0);
            default -> throw new IllegalArgumentException("Expected a cardinal direction");
        };
    }

    private boolean unsafeBank(Pos front, int tick) {
        return !banks.isEmpty() && (banks.getOrDefault(front, 0) > tick
                || banks.getOrDefault(front.offset(0, 1, 0), 0) > tick);
    }

    private static boolean hazardAhead(Observation player, Pos front) {
        for (var face : player.view().blocks()) {
            if (face.x() == front.x() && face.z() == front.z() && face.y() >= front.y() - 1
                    && (Mining.liquid(face.block()) || face.block().equals("minecraft:powder_snow"))) {
                return true;
            }
        }
        return false;
    }

    // A single dry face can anchor a crossing. Only a full wall closes a cavern entrance.
    private static int wallFaces(Observation player, Pos bank) {
        int wall = 0;
        for (var face : player.view().blocks()) {
            if (Math.abs(face.x() - bank.x()) + Math.abs(face.z() - bank.z()) > 1
                    || face.y() < bank.y() - 3 || face.y() > bank.y() + 1) {
                continue;
            }
            if (face.block().equals("minecraft:lava") || face.block().equals("minecraft:powder_snow")) {
                return 0;
            }
            if (face.x() == bank.x() && face.z() == bank.z() && face.y() >= bank.y()
                    && Navigator.dryGround(face.block()) && !Mining.falling(face.block())
                    && !face.block().equals("minecraft:bedrock")) {
                wall |= 1 << (face.y() - bank.y());
            }
        }
        return wall;
    }

    private Controls turn(Observation player, Pos feet) {
        return turn(player, feet, 1200, -1);
    }

    private Controls turn(Observation player, Pos feet, int delay, int prefer) {
        if (feet.equals(turnSpot)) {
            turnsAtFeet++;
        } else {
            turnSpot = feet;
            turnsAtFeet = 1;
        }
        if (loopAnchor == null || feet.y() != loopAnchor.y() || loopAnchor.distance(player) > 3.5) {
            loopAnchor = feet;
            loopTurns = 1;
        } else {
            loopTurns++;
        }
        blocked.merge(ahead(feet, heading), player.tick() + delay, Math::max);
        heading = choose(feet, player.tick(), prefer);
        stalled = 0;
        emptyAhead = 0;
        if (loopTurns >= 16 && (feet.y() < 58 || surfaceEscapeFails >= 2 || relocateLoopCount >= 4)
                && player.tick() >= quietCooldown
                && player.onGround() && !player.inWater() && !player.inLava()
                && player.find(Mining::filler) != null
                && player.view().blocks().stream().noneMatch(f -> f.block().startsWith("minecraft:sculk"))
                && banks.getOrDefault(feet.offset(0, 2, 0), 0) <= player.tick()
                && banks.getOrDefault(feet.offset(0, 3, 0), 0) <= player.tick()
                && banks.getOrDefault(feet.offset(0, 4, 0), 0) <= player.tick()) {
            escapePillar = new Pillar();
            escapeTargetY = feet.y() + 3;
            escapeUntil = player.tick() + 150;
            escapeCol = feet;
            loopTurns = 0;
            relocateLoopCount = 0;
            turnsAtFeet = 0;
            return escapePillar.rise(player, player.find(Mining::filler));
        }
        if (loopTurns >= 16 && feet.y() < 58 && player.onGround() && !player.inWater() && !player.inLava()
                && player.count(Mining::filler) >= 3) {
            int now = player.tick();
            int bestYaw = -1;
            int bestCost = Integer.MAX_VALUE;
            for (int off = 0; off < 360; off += 90) {
                int yaw = (heading + off) % 360;
                Pos cand = ahead(feet, yaw);
                if (unsafeBank(cand, now) || hazardAhead(player, cand)) {
                    continue;
                }
                int cost = blocked.getOrDefault(cand, 0);
                if (cost < bestCost) {
                    bestCost = cost;
                    bestYaw = yaw;
                }
            }
            if (bestYaw >= 0) {
                heading = bestYaw;
                Pos cand = ahead(feet, bestYaw);
                blocked.remove(cand);
                bridge = new Passage();
                bridge.start(player, cand.x() + 0.5, cand.z() + 0.5);
                loopTurns = 0;
                turnsAtFeet = 0;
                stalled = 0;
                return player.still().sneaking();
            }
        }
        if (turnsAtFeet >= 4) {
            relocate.markBad(feet, player.tick());
            if (relocate.begin(player, feet, true)) {
                turnsAtFeet = 0;
                var move = relocate.step(player, banks);
                if (move != null) {
                    return move;
                }
            }
            if (turnsAtFeet >= 8 && feet.y() >= 58 && player.onGround() && !player.inWater() && !player.inLava()) {
                if (surfaceEscapeFrom != null && surfaceEscapeFrom.distance(player) < 1.5) {
                    surfaceEscapeFails++;
                } else {
                    surfaceEscapeFails = 0;
                }
                if (surfaceEscapeFails < 2) {
                    surfaceEscapeFrom = feet;
                    surfaceEscapeUntil = player.tick() + 180;
                    turnsAtFeet = 0;
                    stalled = 0;
                    nextDescent = player.tick() + 180;
                    return surfaceEscape.step(player);
                }
            }
            if (turnsAtFeet >= 8 && player.onGround() && !player.inWater() && !player.inLava()
                    && player.find(Mining::filler) != null
                    && banks.getOrDefault(feet.offset(0, 2, 0), 0) <= player.tick()
                    && banks.getOrDefault(feet.offset(0, 3, 0), 0) <= player.tick()
                    && canPillarEscape(player, feet)) {
                escapePillar = new Pillar();
                escapeTargetY = feet.y() + 2;
                escapeUntil = player.tick() + 120;
                escapeRises = escapeCol != null && escapeCol.x() == feet.x() && escapeCol.z() == feet.z()
                        ? escapeRises + 1 : 1;
                escapeCol = feet;
                turnsAtFeet = 0;
                return escapePillar.rise(player, player.find(Mining::filler));
            }
            boolean surfaceStuck = false;
            if (turnsAtFeet >= 12 && feet.y() >= 55 && player.onGround() && !player.inWater() && !player.inLava()) {
                if (surfaceEscapeFrom != null && surfaceEscapeFrom.distance(player) < 1.5) {
                    surfaceEscapeFails++;
                } else {
                    surfaceEscapeFails = 0;
                }
                if (surfaceEscapeFails >= 2 && player.count(Mining::filler) >= 3) {
                    surfaceStuck = true;
                } else {
                    surfaceEscapeFrom = feet;
                    surfaceEscapeUntil = player.tick() + 180;
                    turnsAtFeet = 0;
                    stalled = 0;
                    nextDescent = player.tick() + 180;
                    return surfaceEscape.step(player);
                }
            }
            if ((turnsAtFeet >= 8 && feet.y() < 58 || surfaceStuck)
                    && player.onGround() && !player.inWater() && !player.inLava()
                    && player.count(Mining::filler) >= 3) {
                int now = player.tick();
                int bestYaw = -1;
                int bestCost = Integer.MAX_VALUE;
                for (int off = 0; off < 360; off += 90) {
                    int yaw = (heading + off) % 360;
                    Pos cand = ahead(feet, yaw);
                    if (unsafeBank(cand, now) || hazardAhead(player, cand)) {
                        continue;
                    }
                    int cost = blocked.getOrDefault(cand, 0);
                    if (cost < bestCost) {
                        bestCost = cost;
                        bestYaw = yaw;
                    }
                }
                if (bestYaw >= 0) {
                    heading = bestYaw;
                    Pos cand = ahead(feet, bestYaw);
                    blocked.remove(cand);
                    bridge = new Passage();
                    bridge.start(player, cand.x() + 0.5, cand.z() + 0.5);
                    turnsAtFeet = 0;
                    stalled = 0;
                    return player.still().sneaking();
                }
            }
        }
        return Controls.look(heading, 0);
    }

    private boolean canPillarEscape(Observation player, Pos feet) {
        if (escapeCol != null && escapeCol.x() == feet.x() && escapeCol.z() == feet.z() && escapeRises >= 2) {
            return false;
        }
        for (var face : player.view().blocks()) {
            int dx = Math.abs(face.x() - feet.x());
            int dz = Math.abs(face.z() - feet.z());
            if (dx <= 2 && dz <= 2 && (dx > 0 || dz > 0) && face.y() >= feet.y()
                    && Navigator.dryGround(face.block()) && !face.block().endsWith("_leaves")) {
                return true;
            }
        }
        return false;
    }

    private static int cardinalToward(Pos from, Pos to, int fallback) {
        int dx = to.x() - from.x();
        int dz = to.z() - from.z();
        if (dx == 0 && dz == 0) {
            return fallback;
        }
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx > 0 ? 270 : 90;
        }
        return dz > 0 ? 0 : 180;
    }

    private int choose(Pos feet, int tick) {
        return choose(feet, tick, -1);
    }

    private int choose(Pos feet, int tick, int prefer) {
        blocked.values().removeIf(until -> until <= tick);
        int best = Integer.MAX_VALUE;
        int direction = heading;
        for (int turn = 0; turn < 360; turn += 90) {
            int yaw = (heading + turn) % 360;
            Pos front = ahead(feet, yaw);
            int cost = Math.max(0, visited.getOrDefault(front, 0) - tick);
            if (unsafeBank(front, tick)) {
                cost += 10000;
            }
            if (blocked.containsKey(front)) {
                cost += 3000 + blocked.get(front) - tick;
            }
            if (yaw == prefer) {
                cost -= 1;
            }
            if (cost < best) {
                best = cost;
                direction = yaw;
            }
        }
        return direction;
    }
}
