package dev.heurimc.core;

final class CaveExit {
    private static final int[][] DIRS = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
    private final Pillar lift = new Pillar();
    private Pos boxAnchor;
    private int confinedTicks;
    private int checkAfter;
    private boolean checkingRoof;
    private int roofChecks;
    private boolean active;
    private int dir;
    private int stage; // 0=headroom, 1=lower, 2=upper, 3=climb
    private Pos stepBase;
    private Pos prevStep;
    private Pos evadeFrom;
    private Pos evadeTo;
    private Pos lastEvadeCol;
    private int evadeUntil;
    private int evadeCount;
    private int waitSettleUntil;
    private int lipDigTicks;
    private int stepStart;
    private int digTicks;
    private int stageDigTicks;
    private String stageBlock;
    private int climbed;
    private int startY;
    private int lastTick = -100;
    private int dirTries;
    private int skyChecks;
    private boolean openSkyHere;
    private boolean pillarMode;
    private int pillarTicks;
    private Pos pillarCol;
    private int pillarBaseY;
    private int dropDirs;
    private boolean descendingPillar;
    private Pos lastSoft;
    private int lastSoftTick = -1000;

    boolean active() {
        return active || checkingRoof;
    }

    Controls step(Observation player, boolean sawTree) {
        int now = player.tick();
        boolean gap = now - lastTick > 10;
        lastTick = now;
        if (gap) {
            digTicks = 0;
            if (active && (player.inWater() || player.inLava())) {
                abort(now + 120);
                return null;
            }
        }
        var feet = Pos.feet(player);
        if (Mining.pick(player) != null || player.inWater() || player.inLava() || player.burning()
                || sawTree && !active && feet.y() >= 58) {
            reset(now + 160);
            return null;
        }
        rememberSoft(player, feet, now);
        if (!active && !checkingRoof) {
            if (boxAnchor == null || feet.y() >= 40 && boxAnchor.distance(player) > 42 || feet.y() >= boxAnchor.y() + 6) {
                boxAnchor = feet;
                confinedTicks = 0;
            }
            if (player.onGround()) {
                confinedTicks++;
            }
            int threshold = feet.y() < 40 ? 40 : feet.y() < 56 ? 160 : 320;
            if (now < checkAfter || confinedTicks < threshold || !player.onGround()) {
                return null;
            }
            checkingRoof = true;
            roofChecks = 0;
            return Controls.look(player.yaw(), -88);
        }
        if (checkingRoof) {
            var up = Controls.look(player.yaw(), -88);
            if (!Mining.aligned(player, up) && ++roofChecks < 5) {
                return up;
            }
            checkingRoof = false;
            boolean roof = hasSolidRoof(player, feet);
            if (!roof && feet.y() >= 60) {
                boxAnchor = feet;
                confinedTicks = 0;
                checkAfter = now + 260;
                return null;
            }
            active = true;
            startY = feet.y();
            climbed = 0;
            dirTries = 0;
            skyChecks = 0;
            pillarMode = !roof && canPillarSafely(player, feet);
            pillarTicks = 0;
            if (pillarMode) {
                pillarCol = feet;
                pillarBaseY = feet.y();
            }
            dir = chooseDirection(player, feet);
            beginStep(feet, now);
        }
        if (pillarMode) {
            var stack = player.find(CaveExit::softBlock);
            if (stack == null || ++pillarTicks > 220 || feet.y() >= 62 && !hasSolidRoof(player, feet)) {
                pillarMode = false;
                if (feet.y() >= 62 && !hasSolidRoof(player, feet) && hasAdjacentGround(player, feet)) {
                    reset(now + 300);
                    return null;
                }
                dir = chooseDirection(player, feet);
                beginStep(feet, now);
            } else {
                return lift.rise(player, stack);
            }
        }
        if (feet.y() > startY + climbed && player.onGround()) {
            climbed = feet.y() - startY;
            dirTries = 0;
            evadeCount = 0;
        }
        if (evadeFrom != null) {
            if (feet.x() == evadeFrom.x() && feet.z() == evadeFrom.z()) {
                if (now >= evadeUntil || evadeTo == null) {
                    evadeFrom = null;
                    evadeTo = null;
                    rotateDir(feet, now);
                    return player.still();
                }
                var look = Pos.aim(player, evadeTo.x() + 0.5, player.eyeY(), evadeTo.z() + 0.5);
                boolean jump = evadeTo.y() > feet.y() && player.onGround();
                return Controls.look(look.yaw(), 28).move(true, jump);
            }
            if (now < waitSettleUntil) {
                var watch = Pos.aim(player, evadeFrom.x() + 0.5, feet.y() + 1.2, evadeFrom.z() + 0.5);
                return watch.sneaking();
            }
            boolean repeat = evadeCount >= 2;
            evadeFrom = null;
            evadeTo = null;
            beginStep(feet, now);
            if (repeat) {
                evadeCount = 0;
                rotateDir(feet, now);
                return player.still();
            }
        }
        if (stepBase == null || player.onGround() && !stepBase.equals(feet)) {
            if (player.onGround() && stepBase != null && !stepBase.equals(feet)
                    && (lastEvadeCol == null || stepBase.x() != lastEvadeCol.x() || stepBase.z() != lastEvadeCol.z())
                    && Math.abs(stepBase.x() - feet.x()) + Math.abs(stepBase.z() - feet.z()) == 1
                    && Math.abs(stepBase.y() - feet.y()) <= 2) {
                prevStep = stepBase;
            }
            beginStep(feet, now);
            if (climbed == 0 && lastSoft != null && now - lastSoftTick < 450 && lastSoft.distance(player) < 18) {
                int rdx = lastSoft.x() - feet.x(), rdz = lastSoft.z() - feet.z();
                if (DIRS[dir][0] == 0 && rdz == 0 && rdx != 0) {
                    int c = rdx > 0 ? 1 : 3;
                    if (!hazardInDir(player, feet, c)) {
                        dir = c;
                    }
                } else if (DIRS[dir][1] == 0 && rdx == 0 && rdz != 0) {
                    int c = rdz > 0 ? 0 : 2;
                    if (!hazardInDir(player, feet, c)) {
                        dir = c;
                    }
                }
            }
        }
        if (descendingPillar) {
            if (!player.onGround()) {
                return player.still().sneaking();
            }
            var down = Controls.look(player.yaw(), 90).sneaking();
            if (!Mining.aligned(player, down)) {
                return down;
            }
            var below = stepBase.offset(0, -1, 0);
            var hit = player.view().crosshair();
            boolean ownPillar = pillarCol != null && stepBase.x() == pillarCol.x()
                    && stepBase.z() == pillarCol.z() && stepBase.y() > pillarBaseY;
            boolean safeBlock = below.matches(hit)
                    && (gravityPillar(hit.block()) || ownPillar && softBlock(hit.block()));
            if (!safeBlock || lavaBelow(player, stepBase) || ++digTicks > 45) {
                descendingPillar = false;
                abort(now + 240);
                return null;
            }
            return down.mine();
        }
        if (dirTries >= 8) {
            abort(now + 240);
            return null;
        }
        if (hazardAhead(player, stepBase)) {
            rotateDir(stepBase, now);
            return player.still();
        }
        int dx = DIRS[dir][0], dz = DIRS[dir][1];
        Pos headroom = stepBase.offset(0, 2, 0);
        Pos lower = stepBase.offset(dx, 1, dz);
        Pos upper = stepBase.offset(dx, 2, dz);
        Pos stepBlock = stepBase.offset(dx, 0, dz);
        Pos floorAhead = stepBase.offset(dx, -1, dz);
        var cross = player.view().crosshair();

        if (stage == 0) {
            var aim = Pos.aim(player, headroom.x() + 0.5, headroom.y() + 0.05, headroom.z() + 0.5);
            if (!Mining.aligned(player, aim)) {
                digTicks = 0;
                return aim;
            }
            if (headroom.matches(cross) && breakable(cross.block())) {
                return dig(player, cross.block());
            }
            if (headroom.matches(cross) && !breakable(cross.block())) {
                rotateDir(stepBase, now);
                return player.still();
            }
            boolean fallingOverhead = stageBlock != null && Mining.falling(stageBlock)
                    || fallingAbove(player, stepBase, stepBase.y() + 2, stepBase.y() + 8);
            if (fallingOverhead && startEvacuate(player, stepBase, now)) {
                resetDig();
                var look = Pos.aim(player, evadeTo.x() + 0.5, player.eyeY(), evadeTo.z() + 0.5);
                return Controls.look(look.yaw(), 28).move(true, evadeTo.y() > feet.y() && player.onGround());
            }
            openSkyHere = !hasSolidRoof(player, stepBase);
            if (player.pitch() <= -78 && openSkyHere && canPillarSafely(player, stepBase)) {
                pillarMode = true;
                pillarTicks = 0;
                pillarCol = stepBase;
                pillarBaseY = stepBase.y();
                return player.still();
            }
            resetDig();
            stage = 1;
        }
        if (stage == 1) {
            var aim = lower.aim(player);
            if (!Mining.aligned(player, aim)) {
                digTicks = 0;
                return aim;
            }
            if (cross != null && clearableCover(cross.block()) && Pos.of(cross).distance(player) <= 2.5) {
                return player.still().mine();
            }
            if (lower.matches(cross)) {
                openSkyHere = false;
                waitSettleUntil = 0;
                return dig(player, cross.block());
            }
            if (stageBlock != null && (Mining.falling(stageBlock)
                    || fallingAbove(player, lower, lower.y() + 1, lower.y() + 7))) {
                waitSettleUntil = now + 18;
                digTicks = 0;
                stageBlock = null;
                return aim;
            }
            if (now < waitSettleUntil) {
                return aim;
            }
            resetDig();
            stage = 2;
        }
        if (stage == 2) {
            var aim = upper.aim(player);
            if (!Mining.aligned(player, aim)) {
                digTicks = 0;
                return aim;
            }
            if (cross != null && clearableCover(cross.block()) && Pos.of(cross).distance(player) <= 2.5) {
                return player.still().mine();
            }
            if (upper.matches(cross)) {
                openSkyHere = false;
                waitSettleUntil = 0;
                return dig(player, cross.block());
            }
            if (lower.matches(cross) && breakable(cross.block())) {
                resetDig();
                stage = 1;
                return player.still().mine();
            }
            if (stageBlock != null && (Mining.falling(stageBlock)
                    || fallingAbove(player, upper, upper.y() + 1, upper.y() + 7))) {
                waitSettleUntil = now + 18;
                digTicks = 0;
                stageBlock = null;
                stage = 1;
                return lower.aim(player);
            }
            resetDig();
            stage = 3;
            lipDigTicks = 0;
            stepStart = now;
        }
        if (now < waitSettleUntil) {
            return lower.aim(player).sneaking();
        }
        Pos lip = unfixedGravityLip(player, stepBlock, stepBase.y() + 2, stepBase.y() + 5);
        if (lip != null && player.onGround()) {
            var aimLip = Pos.aim(player, lip.x() + 0.5, lip.y() + 0.05, lip.z() + 0.5).sneaking();
            if (!Mining.aligned(player, aimLip)) {
                if (now - stepStart > 35) {
                    rotateDir(stepBase, now);
                    return player.still();
                }
                return aimLip;
            }
            if (lip.matches(cross) && Mining.falling(cross.block())) {
                if (++lipDigTicks > 45) {
                    rotateDir(stepBase, now);
                    return player.still();
                }
                stepStart = now;
                return aimLip.mine();
            }
            if (lipDigTicks == 0) {
                rotateDir(stepBase, now);
                return player.still();
            }
            waitSettleUntil = now + 20;
            stage = 1;
            lipDigTicks = 0;
            return lower.aim(player).sneaking();
        }
        if (now - stepStart > 35) {
            rotateDir(stepBase, now);
            return player.still();
        }
        var lookStep = Pos.aim(player, floorAhead.x() + 0.5, floorAhead.y() + 0.95, floorAhead.z() + 0.5);
        boolean solidStep = hasSolidAt(player, stepBlock) || stepBlock.matches(cross) && solidTerrain(cross.block());
        boolean solidFloor = hasSolidAt(player, floorAhead) || floorAhead.matches(cross) && solidTerrain(cross.block());
        if (!solidStep && !solidFloor && player.onGround()) {
            if (!Mining.aligned(player, lookStep)) {
                return lookStep.sneaking();
            }
            if (stepBlock.matches(cross) && solidTerrain(cross.block())) {
                solidStep = true;
            } else if (floorAhead.matches(cross) && solidTerrain(cross.block())) {
                solidFloor = true;
            } else {
                dropDirs |= 1 << dir;
                if (dropDirs == 0b1111) {
                    descendingPillar = true;
                    resetDig();
                    return Controls.look(player.yaw(), 90).sneaking();
                }
                rotateDir(stepBase, now);
                return player.still().sneaking();
            }
        }
        if (openSkyHere && stepBase.y() >= 60 && !solidStep && solidFloor
                && (climbed >= 2 || seesSurfaceBlock(player) || ++skyChecks >= 2)) {
            reset(now + 300);
            return null;
        }
        float yaw = Pos.aim(player, stepBlock.x() + 0.5, player.eyeY(), stepBlock.z() + 0.5).yaw();
        if (solidStep || !player.onGround()) {
            boolean leap = player.onGround() && (stepBlock.distance(player) < 1.35 || player.horizontalCollision());
            return Controls.look(yaw, 24).move(true, leap);
        }
        return Controls.look(yaw, 38).move(true, false).sneaking();
    }

    private Controls dig(Observation player, String block) {
        if (!block.equals(stageBlock)) {
            digTicks = 0;
            if (stageBlock == null || !Mining.falling(block)) {
                stageDigTicks = 0;
            }
            stageBlock = block;
        }
        int limit = breakLimit(block);
        int stageLimit = Mining.falling(block) ? limit * 4 : limit * 2;
        if (!breakable(block) || ++digTicks > limit || ++stageDigTicks > stageLimit) {
            rotateDir(stepBase, player.tick());
            return player.still();
        }
        return player.still().mine();
    }

    private boolean startEvacuate(Observation player, Pos feet, int now) {
        Pos retreat = chooseRetreat(player, feet);
        if (retreat == null) {
            return false;
        }
        if (lastEvadeCol != null && lastEvadeCol.x() == feet.x() && lastEvadeCol.z() == feet.z()) {
            evadeCount++;
        } else {
            lastEvadeCol = feet;
            evadeCount = 1;
        }
        evadeFrom = feet;
        evadeTo = retreat;
        evadeUntil = now + 30;
        waitSettleUntil = now + 26;
        return true;
    }

    private Pos chooseRetreat(Observation player, Pos feet) {
        if (prevStep != null && Math.abs(prevStep.x() - feet.x()) + Math.abs(prevStep.z() - feet.z()) == 1
                && prevStep.y() <= feet.y() && prevStep.y() >= feet.y() - 2
                && !hasSolidAt(player, prevStep) && !hasSolidAt(player, prevStep.offset(0, 1, 0))
                && !lavaAt(player, prevStep)) {
            return prevStep;
        }
        int back = (dir + 2) % 4;
        for (int i = 0; i < 4; i++) {
            int d = (back + i) % 4;
            int rx = DIRS[d][0], rz = DIRS[d][1];
            for (int dy : new int[]{0, -1, -2}) {
                Pos cand = feet.offset(rx, dy, rz);
                if (hasSolidAt(player, cand.offset(0, -1, 0))
                        && !hasSolidAt(player, cand) && !hasSolidAt(player, cand.offset(0, 1, 0))
                        && !lavaAt(player, cand)
                        && !fallingAbove(player, cand, cand.y() + 2, cand.y() + 6)) {
                    return cand;
                }
            }
        }
        return null;
    }

    private static boolean fallingAbove(Observation player, Pos col, int minY, int maxY) {
        var cross = player.view().crosshair();
        if (cross != null && cross.x() == col.x() && cross.z() == col.z()
                && cross.y() >= minY && cross.y() <= maxY && Mining.falling(cross.block())) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (face.x() == col.x() && face.z() == col.z()
                    && face.y() >= minY && face.y() <= maxY && Mining.falling(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static Pos unfixedGravityLip(Observation player, Pos col, int minY, int maxY) {
        Pos lowest = null;
        for (var face : player.view().blocks()) {
            if (face.x() == col.x() && face.z() == col.z()
                    && face.y() >= minY && face.y() <= maxY
                    && face.face().equals("down") && Mining.falling(face.block())) {
                if (lowest == null || face.y() < lowest.y()) {
                    lowest = Pos.of(face);
                }
            }
        }
        return lowest;
    }

    private static boolean lavaAt(Observation player, Pos pos) {
        for (var face : player.view().blocks()) {
            if ((face.block().equals("minecraft:lava") || face.block().equals("minecraft:magma_block"))
                    && Math.abs(face.x() - pos.x()) <= 1 && Math.abs(face.z() - pos.z()) <= 1
                    && face.y() >= pos.y() - 1 && face.y() <= pos.y() + 2) {
                return true;
            }
        }
        return false;
    }

    private void resetDig() {
        digTicks = 0;
        stageDigTicks = 0;
        stageBlock = null;
    }

    private void beginStep(Pos feet, int now) {
        if (!feet.equals(stepBase)) {
            dropDirs = 0;
            descendingPillar = false;
        }
        stepBase = feet;
        stepStart = now;
        stage = 0;
        waitSettleUntil = 0;
        lipDigTicks = 0;
        resetDig();
    }

    private void rotateDir(Pos feet, int now) {
        dir = (dir + 1) % 4;
        dirTries++;
        beginStep(feet, now);
    }

    private void abort(int nextCheck) {
        active = false;
        checkingRoof = false;
        pillarMode = false;
        descendingPillar = false;
        dropDirs = 0;
        stepBase = null;
        prevStep = null;
        evadeFrom = null;
        evadeTo = null;
        lastEvadeCol = null;
        evadeUntil = 0;
        evadeCount = 0;
        waitSettleUntil = 0;
        lipDigTicks = 0;
        resetDig();
        checkAfter = nextCheck;
        confinedTicks = 0;
    }

    private void reset(int nextCheck) {
        abort(nextCheck);
        boxAnchor = null;
        pillarCol = null;
    }

    private void rememberSoft(Observation player, Pos feet, int now) {
        double bestDist = lastSoft != null && now - lastSoftTick < 300 ? lastSoft.distance(player) : 16.0;
        for (var face : player.view().blocks()) {
            if (!softBlock(face.block()) && !face.block().equals("minecraft:grass_block")) {
                continue;
            }
            if (face.y() < feet.y() || face.y() > feet.y() + 6) {
                continue;
            }
            Pos pos = Pos.of(face);
            double d = pos.distance(player);
            if (d < bestDist) {
                bestDist = d;
                lastSoft = pos;
                lastSoftTick = now;
            }
        }
    }

    private int chooseDirection(Observation player, Pos feet) {
        if (lastSoft != null && player.tick() - lastSoftTick < 450 && lastSoft.distance(player) < 18) {
            int rdx = lastSoft.x() - feet.x(), rdz = lastSoft.z() - feet.z();
            int first = -1;
            int second = -1;
            if (rdx != 0 && rdz != 0) {
                if (Math.abs(rdx) <= Math.abs(rdz)) {
                    first = rdx > 0 ? 1 : 3;
                    second = rdz > 0 ? 0 : 2;
                } else {
                    first = rdz > 0 ? 0 : 2;
                    second = rdx > 0 ? 1 : 3;
                }
            } else if (rdx != 0) {
                first = rdx > 0 ? 1 : 3;
            } else if (rdz != 0) {
                first = rdz > 0 ? 0 : 2;
            }
            if (first >= 0 && !hazardInDir(player, feet, first)) {
                return first;
            }
            if (second >= 0 && !hazardInDir(player, feet, second)) {
                return second;
            }
        }
        int bestDir = Math.floorMod(Math.round(player.yaw() / 90f), 4);
        double bestScore = -1e9;
        for (int d = 0; d < 4; d++) {
            int dx = DIRS[d][0], dz = DIRS[d][1];
            double score = 0;
            boolean hazard = false;
            boolean hasWall = false;
            for (var face : player.view().blocks()) {
                int rx = face.x() - feet.x(), rz = face.z() - feet.z();
                int forward = rx * dx + rz * dz;
                int lateral = Math.abs(rx * dz - rz * dx);
                if (forward <= 0 || forward > 5 || lateral > 2 || face.y() < feet.y() - 1 || face.y() > feet.y() + 4) {
                    continue;
                }
                if (Mining.liquid(face.block()) || face.block().equals("minecraft:bedrock")) {
                    if (forward <= 3) {
                        hazard = true;
                    }
                    continue;
                }
                if (forward == 1 && lateral == 0 && face.y() >= feet.y() && face.y() <= feet.y() + 2
                        && solidTerrain(face.block())) {
                    hasWall = true;
                }
                if (softBlock(face.block()) && face.y() >= feet.y()) {
                    score += 14.0 / forward;
                } else if (face.block().equals("minecraft:grass_block") && face.y() >= feet.y()) {
                    score += 22.0 / forward;
                }
            }
            if (hazard) {
                score -= 100;
            }
            if (hasWall) {
                score += 4;
            }
            if (score > bestScore) {
                bestScore = score;
                bestDir = d;
            }
        }
        return bestDir;
    }

    private boolean hazardAhead(Observation player, Pos feet) {
        return hazardInDir(player, feet, dir);
    }

    private boolean hazardInDir(Observation player, Pos feet, int d) {
        int dx = DIRS[d][0], dz = DIRS[d][1];
        for (var face : player.view().blocks()) {
            if (!Mining.liquid(face.block()) && !face.block().equals("minecraft:magma_block")) {
                continue;
            }
            int rx = face.x() - feet.x(), rz = face.z() - feet.z();
            int forward = rx * dx + rz * dz;
            int lateral = Math.abs(rx * dz - rz * dx);
            if (forward >= 0 && forward <= 2 && lateral <= 1 && face.y() >= feet.y() && face.y() <= feet.y() + 3) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSolidRoof(Observation player, Pos feet) {
        var cross = player.view().crosshair();
        if (cross != null && cross.x() == feet.x() && cross.z() == feet.z() && cross.y() > feet.y() + 1
                && solidRoofBlock(cross.block())) {
            return true;
        }
        for (var face : player.view().blocks()) {
            boolean directlyAbove = face.x() == feet.x() && face.z() == feet.z();
            boolean ceilingFace = face.face().equals("down")
                    && Math.abs(face.x() - feet.x()) <= 1 && Math.abs(face.z() - feet.z()) <= 1;
            if ((directlyAbove || ceilingFace) && face.y() > feet.y() + 1 && face.y() <= feet.y() + 18
                    && solidRoofBlock(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean clearableCover(String block) {
        return block.equals("minecraft:glow_lichen") || Mining.vegetation(block);
    }

    private static boolean solidRoofBlock(String block) {
        return !Mining.liquid(block) && !Mining.vegetation(block) && !GatherWood.log(block)
                && !block.equals("minecraft:glow_lichen") && !block.equals("minecraft:cobweb");
    }

    private static boolean seesSurfaceBlock(Observation player) {
        for (var face : player.view().blocks()) {
            String b = face.block();
            if (b.equals("minecraft:grass_block") || b.equals("minecraft:sand") || b.equals("minecraft:red_sand")
                    || b.equals("minecraft:snow") || b.equals("minecraft:snow_block")
                    || b.endsWith("_leaves") || GatherWood.log(b)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSolidAt(Observation player, Pos pos) {
        for (var face : player.view().blocks()) {
            if (pos.matches(face) && solidTerrain(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean solidTerrain(String block) {
        return Navigator.dryGround(block) && !Mining.vegetation(block);
    }

    private static boolean breakable(String block) {
        return !Mining.liquid(block) && !block.equals("minecraft:bedrock")
                && !block.equals("minecraft:obsidian") && !block.equals("minecraft:crying_obsidian");
    }

    private static int breakLimit(String block) {
        if (softBlock(block) || Mining.vegetation(block) || block.equals("minecraft:grass_block")) {
            return 45;
        }
        if (block.endsWith("deepslate") || block.endsWith("_ore")) {
            return 360;
        }
        return 220;
    }

    static boolean softBlock(String block) {
        return switch (block) {
            case "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:rooted_dirt", "minecraft:podzol",
                    "minecraft:gravel", "minecraft:sand", "minecraft:red_sand", "minecraft:clay",
                    "minecraft:mud", "minecraft:moss_block", "minecraft:snow_block", "minecraft:mycelium" -> true;
            default -> false;
        };
    }

    private static boolean canPillarSafely(Observation player, Pos feet) {
        int blocks = fillerCount(player);
        if (feet.y() >= 58 || blocks < 4) {
            return false;
        }
        if (feet.y() + blocks >= 62) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (Math.abs(face.x() - feet.x()) + Math.abs(face.z() - feet.z()) == 1
                    && face.y() >= feet.y() + 1 && face.y() <= feet.y() + blocks - 1
                    && solidTerrain(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAdjacentGround(Observation player, Pos feet) {
        for (var dir : DIRS) {
            if (hasSolidAt(player, feet.offset(dir[0], 0, dir[1]))
                    || hasSolidAt(player, feet.offset(dir[0], -1, dir[1]))) {
                return true;
            }
        }
        return false;
    }

    private static boolean gravityPillar(String block) {
        return block.equals("minecraft:sand") || block.equals("minecraft:red_sand")
                || block.equals("minecraft:gravel");
    }

    private static boolean lavaBelow(Observation player, Pos feet) {
        for (var face : player.view().blocks()) {
            if ((face.block().equals("minecraft:lava") || face.block().equals("minecraft:magma_block"))
                    && face.y() < feet.y()
                    && Math.abs(face.x() - feet.x()) <= 2 && Math.abs(face.z() - feet.z()) <= 2) {
                return true;
            }
        }
        return false;
    }

    private static int fillerCount(Observation player) {
        return player.count(CaveExit::softBlock);
    }
}
