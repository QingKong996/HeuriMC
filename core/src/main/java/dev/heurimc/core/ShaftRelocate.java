package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class ShaftRelocate {
    private static final int[][] CARDINALS = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};
    private static final int[][] DIAGONALS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private enum Mode { IDLE, CENTER, SCAN, BANK_SCAN, WALK, DIAGONAL, CLEAR_STEP, BRIDGE_PLACE, SWIM_ENTRY }
    private enum Bridge { STRAIGHT, TURN, ISOLATED }

    private final Map<Pos, Integer> badSpots = new HashMap<>();
    private final Map<Pos, Integer> skipSteps = new HashMap<>();
    private final Set<Pos> dryTop = new HashSet<>();
    private final Set<Pos> solidBody = new HashSet<>();
    private final Map<Pos, String> solidBlock = new HashMap<>();
    private final Set<Pos> hazards = new HashSet<>();
    private final Set<Pos> lavaSeen = new HashSet<>();
    private final Set<Pos> waterTop = new HashSet<>();
    private final Set<Pos> waterBody = new HashSet<>();
    private final Set<Pos> bankDryTop = new HashSet<>();
    private final Set<Pos> bankSolids = new HashSet<>();
    private final Set<Pos> bankLava = new HashSet<>();
    private final Set<Pos> placedBridge = new HashSet<>();
    private final Map<Pos, Integer> bridgeFloors = new HashMap<>();
    private Mode mode = Mode.IDLE;
    private Pos startSpot;
    private Pos origin;
    private Pos prevOrigin;
    private Pos dest;
    private Pos gapFloor;
    private Pos landFloor;
    private Pos swimBank;
    private Pos swimEntry;
    private int swimWaterY = Integer.MIN_VALUE;
    private int dx;
    private int dz;
    private int scanStep;
    private int stepDeadline;
    private int hops;
    private int placeWait;
    private int placeTries;
    private int clearPhase;
    private int clearWait;
    private boolean centered;
    private boolean cornerReached;
    private boolean tryNearEdge;
    private boolean allowWaterSwim;
    private boolean bankScanned;
    private boolean waterGap;
    private boolean crossedWater;
    private boolean usedBridge;
    private Pos cooldownPos;
    private int cooldownUntil;
    private boolean cooldownAllowedSwim;

    boolean active() {
        return mode != Mode.IDLE;
    }

    boolean relocated(Pos feet) {
        return startSpot != null && !startSpot.equals(feet);
    }

    Pos swimTarget() {
        return mode == Mode.SWIM_ENTRY ? swimBank : null;
    }

    boolean crossedWater() {
        return crossedWater;
    }

    boolean usedBridge() {
        return usedBridge;
    }

    boolean bridgeFloor(Observation player) {
        var hit = player.view().crosshair();
        return hit != null && bridgeFloors.getOrDefault(Pos.of(hit), 0) > player.tick();
    }

    boolean onBridge(Pos feet, int tick) {
        return bridgeFloors.getOrDefault(feet.offset(0, -1, 0), 0) > tick;
    }

    void rememberBridgeFloor(Pos floor, int tick) {
        if (floor != null) {
            bridgeFloors.values().removeIf(until -> until <= tick);
            bridgeFloors.put(floor, tick + 1200);
        }
    }

    int movedHeading(Pos feet, int fallback) {
        if (startSpot == null || startSpot.equals(feet)) {
            return fallback;
        }
        int mdx = feet.x() - startSpot.x();
        int mdz = feet.z() - startSpot.z();
        if (Math.abs(mdx) >= Math.abs(mdz)) {
            return mdx > 0 ? 270 : 90;
        }
        return mdz > 0 ? 0 : 180;
    }

    void reset() {
        mode = Mode.IDLE;
        origin = dest = prevOrigin = gapFloor = landFloor = swimBank = swimEntry = null;
        swimWaterY = Integer.MIN_VALUE;
        centered = false;
        cornerReached = false;
        tryNearEdge = false;
        allowWaterSwim = false;
        bankScanned = false;
        waterGap = false;
        clearPhase = 0;
        clearWait = 0;
        placedBridge.clear();
    }

    void markBad(Pos feet, int tick) {
        badSpots.put(feet, tick + 1200);
    }

    boolean isBadSpot(Pos feet, int tick) {
        if (!badSpots.isEmpty() && tick % 64 == 0) {
            badSpots.values().removeIf(until -> until <= tick);
        }
        return badSpots.getOrDefault(feet, 0) > tick;
    }

    boolean begin(Observation player, Pos feet) {
        return begin(player, feet, false);
    }

    boolean begin(Observation player, Pos feet, boolean allowWaterSwim) {
        int now = player.tick();
        if (cooldownPos != null && cooldownPos.equals(feet) && now < cooldownUntil
                && (!allowWaterSwim || cooldownAllowedSwim)) {
            return false;
        }
        dryTop.clear();
        solidBody.clear();
        solidBlock.clear();
        hazards.clear();
        lavaSeen.clear();
        waterTop.clear();
        waterBody.clear();
        bankDryTop.clear();
        bankSolids.clear();
        bankLava.clear();
        placedBridge.clear();
        observe(player);
        Pos footing = supportingFoot(player, feet);
        mode = Mode.CENTER;
        startSpot = footing;
        origin = footing;
        prevOrigin = null;
        dest = gapFloor = landFloor = swimBank = swimEntry = null;
        swimWaterY = Integer.MIN_VALUE;
        this.allowWaterSwim = allowWaterSwim;
        bankScanned = false;
        waterGap = false;
        crossedWater = false;
        usedBridge = false;
        clearPhase = 0;
        clearWait = 0;
        hops = 0;
        scanStep = 0;
        stepDeadline = now + 24;
        return true;
    }

    Controls step(Observation player, Map<Pos, Integer> banks) {
        if (mode == Mode.IDLE) {
            return null;
        }
        if (player.inWater() || player.inLava()) {
            reset();
            return null;
        }
        observe(player);
        if (!player.onGround()) {
            if (mode == Mode.WALK && dest != null && dest.y() != origin.y() && player.tick() <= stepDeadline) {
                float yaw = Pos.aim(player, dest.x() + 0.5, dest.y(), dest.z() + 0.5).yaw();
                return Controls.look(yaw, 25).move(dest.distance(player) > 0.32, false);
            }
            if (mode == Mode.SWIM_ENTRY && swimEntry != null && player.tick() <= stepDeadline) {
                return stepSwimEntry(player);
            }
            return player.still();
        }
        return switch (mode) {
            case CENTER -> stepCenter(player, banks);
            case SCAN -> stepScan(player, banks);
            case BANK_SCAN -> stepBankScan(player, banks);
            case WALK -> stepWalk(player, banks);
            case DIAGONAL -> stepDiagonal(player, banks);
            case CLEAR_STEP -> stepClearStep(player, banks);
            case BRIDGE_PLACE -> stepBridgePlace(player, banks);
            case SWIM_ENTRY -> stepSwimEntry(player);
            case IDLE -> null;
        };
    }

    private Pos supportingFoot(Observation player, Pos feet) {
        Pos best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var face : player.view().blocks()) {
            if (face.y() != feet.y() - 1 || !face.face().equals("up") || !safeFloor(face.block())) {
                continue;
            }
            if (Math.abs(face.x() + 0.5 - player.x()) <= 0.81 && Math.abs(face.z() + 0.5 - player.z()) <= 0.81) {
                Pos p = Pos.of(face).offset(0, 1, 0);
                if (p.equals(feet)) {
                    return feet;
                }
                double d = p.distance(player);
                if (d < nearest) {
                    nearest = d;
                    best = p;
                }
            }
        }
        return best != null ? best : feet;
    }

    private Controls stepCenter(Observation player, Map<Pos, Integer> banks) {
        Pos footing = supportingFoot(player, Pos.feet(player));
        if (!footing.equals(origin) && footing.distance(player) < origin.distance(player)) {
            origin = footing;
            startSpot = footing;
        }
        if (origin.distance(player) <= 0.24 || player.tick() > stepDeadline) {
            mode = Mode.SCAN;
            scanStep = 0;
            stepDeadline = player.tick() + 20;
            return stepScan(player, banks);
        }
        return origin.aim(player).move(true, false).sneaking();
    }

    static boolean hasVisibleLanding(Observation player, Pos feet, int heading) {
        int stepX = heading == 90 ? -1 : heading == 270 ? 1 : 0;
        int stepZ = heading == 0 ? 1 : heading == 180 ? -1 : 0;
        if (stepX == 0 && stepZ == 0) {
            return false;
        }
        boolean landing = false;
        for (var face : player.view().blocks()) {
            int relX = face.x() - feet.x();
            int relZ = face.z() - feet.z();
            int along = relX * stepX + relZ * stepZ;
            int cross = Math.abs(relX * stepZ - relZ * stepX);
            if (along >= 1 && along <= 3 && cross <= 1 && face.y() >= feet.y() - 4 && face.y() <= feet.y() + 1
                    && (face.block().equals("minecraft:lava") || face.block().equals("minecraft:powder_snow"))) {
                return false;
            }
            if ((along == 2 || along == 3) && cross == 0
                    && (face.y() == feet.y() - 1 || face.y() == feet.y() - 2)
                    && face.face().equals("up") && safeFloor(face.block())) {
                landing = true;
            }
        }
        return landing;
    }

    private Controls stepScan(Observation player, Map<Pos, Integer> banks) {
        if (origin.distance(player) > 0.9 || player.tick() > stepDeadline) {
            return chooseNextStep(player, banks);
        }
        var look = Controls.look(scanStep * 90, 54).sneaking();
        if (!Mining.aligned(player, look)) {
            return look;
        }
        if (++scanStep < 4) {
            return Controls.look(scanStep * 90, 54).sneaking();
        }
        return chooseNextStep(player, banks);
    }

    private Controls stepBankScan(Observation player, Map<Pos, Integer> banks) {
        if (scanStep >= CARDINALS.length || origin.distance(player) > 0.9 || player.tick() > stepDeadline) {
            return chooseNextStep(player, banks);
        }
        var look = Controls.look(scanStep * 90, 18).sneaking();
        if (!Mining.aligned(player, look)) {
            return look;
        }
        int[] dir = CARDINALS[scanStep++];
        // From a crouch the survey can see only the side of a one-block rise across a gap.
        Pos lip = origin.offset(2 * dir[0], 0, 2 * dir[1]);
        if (waterBody.isEmpty() && solidBody.contains(lip) && !dryTop.contains(lip)
                && player.eyeY() > lip.y() + 1 && clearFootAndHead(lip.offset(0, 1, 0), banks, player.tick())
                && gapClear(origin, dir[0], dir[1], 1, false, banks, player.tick())) {
            return Pos.aim(player, lip.x() + 0.5, lip.y() + 1.0, lip.z() + 0.5).sneaking();
        }
        if (scanStep < CARDINALS.length) {
            return Controls.look(scanStep * 90, 18).sneaking();
        }
        return chooseNextStep(player, banks);
    }

    private Controls chooseNextStep(Observation player, Map<Pos, Integer> banks) {
        int now = player.tick();
        skipSteps.values().removeIf(until -> until <= now);
        origin = Pos.feet(player);
        int curFresh = freshCardinalDry(origin, now);
        boolean onBridge = placedBridge.contains(origin);
        boolean byWater = waterAdjacent(origin);
        int maxHops = crossedWater || !placedBridge.isEmpty() ? 4 : 3;
        if (hops >= 1 && !onBridge && !isBadSpot(origin, now)
                && (curFresh >= 3 && (!crossedWater || !byWater)
                || hops >= maxHops && (curFresh >= 1 || !placedBridge.isEmpty()))) {
            reset();
            return null;
        }
        if (hops >= maxHops) {
            if (!onBridge && !isBadSpot(origin, now) && !placedBridge.isEmpty()) {
                reset();
                return null;
            }
            finishWithoutTarget(origin, now);
            return null;
        }

        // Tier 1: cardinal safe step onto legally seen dry ground (dy in {0, -1, +1, -2})
        Pos bestWalk = null;
        int bestWalkScore = Integer.MIN_VALUE;
        int curArea = areaDryCount(origin);
        for (int[] dir : CARDINALS) {
            for (int dy : new int[]{0, -1, 1, -2}) {
                Pos cand = origin.offset(dir[0], dy, dir[1]);
                if (skipSteps.getOrDefault(cand, 0) > now || cand.equals(prevOrigin)
                        || isBadSpot(cand, now) || !walkableCardinal(origin, cand, dir[0], dy, dir[1], banks, now)) {
                    continue;
                }
                int fresh = freshCardinalDry(cand, now);
                int area = areaDryCount(cand);
                boolean candWet = crossedWater && waterAdjacent(cand);
                if (hops >= 1 && !onBridge && (!crossedWater || !byWater) && curFresh >= 1
                        && (fresh < curFresh || fresh == curFresh && area <= curArea)) {
                    continue;
                }
                int score = fresh * 25 + area * 4 - Math.abs(dy) * 18 - (candWet ? 14 : 0);
                if (score > bestWalkScore) {
                    bestWalkScore = score;
                    bestWalk = cand;
                }
            }
        }
        if (bestWalk != null) {
            mode = Mode.WALK;
            dest = bestWalk;
            dx = bestWalk.x() - origin.x();
            dz = bestWalk.z() - origin.z();
            centered = false;
            stepDeadline = now + 50;
            return stepWalk(player, banks);
        }

        if (hops >= 1 && !onBridge && !isBadSpot(origin, now) && curFresh >= 1) {
            reset();
            return null;
        }

        // Tier 2: diagonal same-level sneak walk across shared corner (0 blocks placed)
        Pos bestDiag = null;
        int bestDiagScore = Integer.MIN_VALUE;
        for (int[] dir : DIAGONALS) {
            Pos cand = origin.offset(dir[0], 0, dir[1]);
            if (skipSteps.getOrDefault(cand, 0) > now || cand.equals(prevOrigin)
                    || isBadSpot(cand, now) || !walkableDiagonal(origin, cand, dir[0], dir[1], banks, now)) {
                continue;
            }
            int score = freshCardinalDry(cand, now) * 25 + areaDryCount(cand) * 4;
            if (score > bestDiagScore) {
                bestDiagScore = score;
                bestDiag = cand;
            }
        }
        if (bestDiag != null) {
            mode = Mode.DIAGONAL;
            dest = bestDiag;
            dx = bestDiag.x() - origin.x();
            dz = bestDiag.z() - origin.z();
            cornerReached = false;
            stepDeadline = now + 65;
            return stepDiagonal(player, banks);
        }

        if (hops >= 1 && !onBridge && !crossedWater && !isBadSpot(origin, now) && !placedBridge.isEmpty()) {
            reset();
            return null;
        }

        if (!bankScanned && (byWater || bridgeBlockCount(player) > 0)) {
            bankScanned = true;
            mode = Mode.BANK_SCAN;
            scanStep = 0;
            stepDeadline = now + 20;
            return stepBankScan(player, banks);
        }

        // Tier 1b: adjacent dry shelf or wall blocked by 1-2 safely removable blocks
        if (startClearStep(player, banks, now)) {
            return stepClearStep(player, banks);
        }

        // Tier 3a: bounded bridge over air gap (open landing) or water gap (real bank)
        int avail = bridgeBlockCount(player);
        if (avail >= 1 && startBridge(player, banks, now, avail, Bridge.STRAIGHT, false)) {
            return stepBridgePlace(player, banks);
        }

        // Tier 3b: bounded bridge over air gap (or water to real bank) to a diggable dry shelf/wall
        if (avail >= 1 && startBridge(player, banks, now, avail, Bridge.STRAIGHT, true)) {
            return stepBridgePlace(player, banks);
        }

        // A side landing may only become reachable from the last bridge block.
        if (avail >= 1 && (startBridge(player, banks, now, avail, Bridge.TURN, false)
                || startBridge(player, banks, now, avail, Bridge.TURN, true))) {
            return stepBridgePlace(player, banks);
        }

        // Tier 4: on water-surrounded platform, safely step into water toward best visible bank
        if (allowWaterSwim && byWater && startSwim(player, banks, now)) {
            return stepSwimEntry(player);
        }

        // Tier 3c: fallback bridge over water even to an isolated stepping stone if no bigger bank was found
        if (avail >= 1 && byWater && startBridge(player, banks, now, avail, Bridge.ISOLATED, false)) {
            return stepBridgePlace(player, banks);
        }

        finishWithoutTarget(origin, now);
        return null;
    }

    private boolean startClearStep(Observation player, Map<Pos, Integer> banks, int now) {
        Pos best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int[] dir : CARDINALS) {
            Pos cand = origin.offset(dir[0], 0, dir[1]);
            if (skipSteps.getOrDefault(cand, 0) > now || cand.equals(prevOrigin)
                    || isBadSpot(cand, now) || !diggableLanding(player, cand, banks, now)) {
                continue;
            }
            Pos floor = cand.offset(0, -1, 0);
            int cluster = bankCluster(floor, origin, dir[0], dir[1], 0);
            int digs = (solidBody.contains(cand) ? 1 : 0) + (solidBody.contains(cand.offset(0, 1, 0)) ? 1 : 0);
            int score = freshCardinalDry(cand, now) * 25 + areaDryCount(cand) * 4 + cluster * 8
                    + (dryTop.contains(floor) ? 20 : 0) - digs * 15;
            if (score > bestScore) {
                bestScore = score;
                best = cand;
            }
        }
        if (best == null) {
            return false;
        }
        mode = Mode.CLEAR_STEP;
        dest = best;
        dx = best.x() - origin.x();
        dz = best.z() - origin.z();
        clearPhase = 0;
        clearWait = 0;
        stepDeadline = now + 130;
        return true;
    }

    private Controls stepClearStep(Observation player, Map<Pos, Integer> banks) {
        int now = player.tick();
        if (now > stepDeadline || origin.distance(player) > 1.1 || Math.abs(player.y() - origin.y()) > 0.5) {
            skipSteps.put(dest, now + 400);
            reset();
            return null;
        }
        if (origin.distance(player) > 0.25) {
            return origin.aim(player).move(true, false).sneaking();
        }
        if (clearPhase < 2) {
            Pos target = clearPhase == 0 ? dest.offset(0, 1, 0) : dest;
            var look = target.aim(player).sneaking();
            if (!Mining.aligned(player, look)) {
                return look;
            }
            var hit = player.view().crosshair();
            if (target.matches(hit)) {
                if (!removableBlock(hit.block(), player) || clearHazardAbove(player, target, banks, now)) {
                    skipSteps.put(dest, now + 400);
                    reset();
                    return null;
                }
                if (Mining.falling(hit.block())) {
                    clearWait = now + 14;
                }
                return Mining.breakBlock(player).sneaking();
            }
            if (now < clearWait) {
                return look;
            }
            solidBody.remove(target);
            solidBlock.remove(target);
            bankSolids.remove(target);
            clearPhase++;
            return look;
        }
        Pos floor = dest.offset(0, -1, 0);
        if (!dryTop.contains(floor)) {
            var look = Pos.aim(player, floor.x() + 0.5, floor.y() + 0.96, floor.z() + 0.5).sneaking();
            if (!Mining.aligned(player, look)) {
                return look;
            }
            var hit = player.view().crosshair();
            if (!floor.matches(hit) || !hit.face().equals("up") || !safeFloor(hit.block())
                    || nearLava(floor, banks, now)) {
                skipSteps.put(dest, now + 400);
                reset();
                return null;
            }
            dryTop.add(floor);
        }
        mode = Mode.WALK;
        centered = true;
        stepDeadline = now + 45;
        return stepWalk(player, banks);
    }

    private boolean startBridge(Observation player, Map<Pos, Integer> banks, int now,
                                int avail, Bridge route, boolean allowDig) {
        boolean turn = route == Bridge.TURN;
        int maxGap = turn ? Math.min(allowDig ? 2 : 3, Math.min(avail, 3 - hops)) : Math.min(3, avail);
        int bestGap = 0;
        int bestDx = 0;
        int bestDz = 0;
        int bestDy = 0;
        int bestScore = Integer.MIN_VALUE;
        for (int gap = 1; gap <= maxGap; gap++) {
            for (int[] dir : CARDINALS) {
                Pos stepCell = origin.offset(dir[0], 0, dir[1]);
                if (skipSteps.getOrDefault(stepCell, 0) > now || stepCell.equals(prevOrigin)
                        || turn && placedBridge.contains(stepCell)) {
                    continue;
                }
                boolean hasWater = gapHasWater(origin, dir[0], dir[1], gap);
                if (hasWater && gap > 2) {
                    continue;
                }
                if (!gapClear(origin, dir[0], dir[1], gap, hasWater, banks, now)) {
                    continue;
                }
                int[] dys = hasWater || allowDig ? new int[]{0} : new int[]{0, -1, 1, -2};
                Pos last = origin.offset(dir[0] * gap, 0, dir[1] * gap);
                for (int[] exit : CARDINALS) {
                    int alignment = dir[0] * exit[0] + dir[1] * exit[1];
                    if (alignment != (turn ? 0 : 1)) {
                        continue;
                    }
                    for (int dy : dys) {
                        if (turn && gap == 3 && dy > 0) {
                            continue;
                        }
                        Pos land = last.offset(exit[0], dy, exit[1]);
                        if (isBadSpot(land, now) || turn && (land.equals(prevOrigin) || land.equals(startSpot)
                                || placedBridge.contains(land) || skipSteps.getOrDefault(land, 0) > now)) {
                            continue;
                        }
                        boolean ok = allowDig
                                ? diggableLanding(player, land, banks, now)
                                : walkableCardinal(last, land, exit[0], dy, exit[1], banks, now);
                        if (!ok) {
                            continue;
                        }
                        Pos floor = land.offset(0, -1, 0);
                        int cluster = bankCluster(floor, origin, dir[0], dir[1], gap);
                        if (hasWater && route != Bridge.ISOLATED && cluster == 0) {
                            continue;
                        }
                        int digs = allowDig ? (solidBody.contains(land) ? 1 : 0)
                                + (solidBody.contains(land.offset(0, 1, 0)) ? 1 : 0) : 0;
                        int score = freshCardinalDry(land, now) * 25 + areaDryCount(land) * 4 + cluster * 8
                                + (dryTop.contains(floor) ? 20 : 0) - gap * 30 - Math.abs(dy) * 12 - digs * 15;
                        if (score > bestScore) {
                            bestScore = score;
                            bestGap = gap;
                            bestDx = dir[0];
                            bestDz = dir[1];
                            bestDy = dy;
                        }
                    }
                }
            }
        }
        if (bestGap <= 0) {
            return false;
        }
        mode = Mode.BRIDGE_PLACE;
        dx = bestDx;
        dz = bestDz;
        dest = origin.offset(dx, 0, dz);
        gapFloor = origin.offset(dx, -1, dz);
        waterGap = waterBody.contains(gapFloor);
        landFloor = !turn && bestGap == 1 && bestDy == 0 ? origin.offset(2 * dx, -1, 2 * dz) : null;
        tryNearEdge = landFloor == null;
        placeTries = 0;
        placeWait = 0;
        stepDeadline = now + 80;
        return true;
    }

    private boolean startSwim(Observation player, Map<Pos, Integer> banks, int now) {
        if (player.air() < 290) {
            return false;
        }
        int waterY = waterLevel(origin);
        if (waterY == Integer.MIN_VALUE) {
            return false;
        }
        Pos bestBank = null;
        Pos bestEntry = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Pos floor : bankDryTop) {
            if (floor.y() != waterY) {
                continue;
            }
            Pos stand = floor.offset(0, 1, 0);
            if (stand.equals(origin) || stand.equals(startSpot)
                    || skipSteps.getOrDefault(stand, 0) > now || isBadSpot(stand, now)) {
                continue;
            }
            double dist = Math.hypot(stand.x() - origin.x(), stand.z() - origin.z());
            if (dist < 1.5 || dist > 18.0) {
                continue;
            }
            if (!swimBankSafe(stand, floor, banks, now)) {
                continue;
            }
            int cluster = bankCluster(floor, origin, 0, 0, 0);
            if (cluster == 0) {
                continue;
            }
            Pos entry = bestWaterEntry(player, stand, waterY, banks, now);
            if (entry == null || !swimPathClear(entry, stand, waterY, banks, now)) {
                continue;
            }
            double ex = stand.x() - origin.x();
            double ez = stand.z() - origin.z();
            double dot = ((entry.x() - origin.x()) * ex + (entry.z() - origin.z()) * ez) / dist;
            double score = 40.0 + Math.min(cluster, 6) * 8.0 - dist * 5.0 + dot * 6.0;
            if (hostileNear(player, stand, 4.5)) {
                score -= 60.0;
            }
            if (score > bestScore) {
                bestScore = score;
                bestBank = stand;
                bestEntry = entry;
            }
        }
        // Fallback: if no y==waterY climbable bank was seen, swim toward a solid shoreline wall when carrying a pick
        if (bestBank == null && Mining.pick(player) != null) {
            for (Pos wall : bankSolids) {
                if (wall.y() != waterY || wall.equals(origin) || wall.equals(origin.offset(0, -1, 0))
                        || !bankSolids.contains(wall.offset(0, 1, 0))) {
                    continue;
                }
                Pos stand = wall.offset(0, 1, 0);
                double dist = Math.hypot(stand.x() - origin.x(), stand.z() - origin.z());
                if (dist < 2.0 || dist > 14.0 || skipSteps.getOrDefault(stand, 0) > now) {
                    continue;
                }
                if (nearBankLava(stand, banks, now) || hostileNear(player, stand, 4.5)) {
                    continue;
                }
                Pos entry = bestWaterEntry(player, stand, waterY, banks, now);
                if (entry == null || !swimPathClear(entry, stand, waterY, banks, now)) {
                    continue;
                }
                double score = 10.0 - dist * 4.0;
                if (score > bestScore) {
                    bestScore = score;
                    bestBank = stand;
                    bestEntry = entry;
                }
            }
        }
        if (bestBank == null || bestEntry == null) {
            return false;
        }
        mode = Mode.SWIM_ENTRY;
        swimBank = bestBank;
        swimEntry = bestEntry;
        swimWaterY = waterY;
        stepDeadline = now + 45;
        return true;
    }

    private Controls stepSwimEntry(Observation player) {
        int now = player.tick();
        if (now > stepDeadline || origin.distance(player) > 2.2) {
            if (swimBank != null) {
                skipSteps.put(swimBank, now + 300);
            }
            reset();
            return null;
        }
        Pos aimPos = directSwimClear() ? swimBank : swimEntry;
        float yaw = Pos.aim(player, aimPos.x() + 0.5, origin.y(), aimPos.z() + 0.5).yaw();
        if (player.onGround() && Math.cos(Math.toRadians(player.yaw() - yaw)) < 0.96) {
            return Controls.look(yaw, 16).sneaking();
        }
        return Controls.look(yaw, 16).move(true, false);
    }

    private boolean directSwimClear() {
        int sx = Integer.compare(swimBank.x(), origin.x());
        int sz = Integer.compare(swimBank.z(), origin.z());
        if (sx == 0 || sz == 0) {
            return true;
        }
        int waterY = swimWaterY == Integer.MIN_VALUE ? origin.y() - 1 : swimWaterY;
        Pos a = origin.offset(sx, 0, 0);
        Pos b = origin.offset(0, 0, sz);
        Pos diag = origin.offset(sx, 0, sz);
        return swimCellOpen(a, waterY) && swimCellOpen(b, waterY) && swimCellOpen(diag, waterY);
    }

    private boolean swimCellOpen(Pos cell, int waterY) {
        Pos water = new Pos(cell.x(), waterY, cell.z());
        if (!waterTop.contains(water) || solidBody.contains(water) || hazards.contains(water)) {
            return false;
        }
        Pos above = new Pos(cell.x(), waterY + 1, cell.z());
        if (solidBody.contains(above) || waterBody.contains(above) || hazards.contains(above)) {
            return false;
        }
        if (waterY == origin.y() - 1) {
            Pos head = above.offset(0, 1, 0);
            return !solidBody.contains(head) && !waterBody.contains(head) && !hazards.contains(head);
        }
        return true;
    }

    private Controls stepWalk(Observation player, Map<Pos, Integer> banks) {
        int now = player.tick();
        if (Pos.feet(player).equals(dest) && dest.distance(player) < 0.35) {
            prevOrigin = origin;
            origin = dest;
            hops++;
            return chooseNextStep(player, banks);
        }
        if (now > stepDeadline || origin.distance(player) > 2.3) {
            skipSteps.put(dest, now + 400);
            reset();
            return null;
        }
        int dy = dest.y() - origin.y();
        if (dy != 0 && !centered && Pos.feet(player).equals(origin)) {
            if (origin.distance(player) > 0.22) {
                return origin.aim(player).move(true, false).sneaking();
            }
            centered = true;
        }
        float yaw = Pos.aim(player, dest.x() + 0.5, dest.y(), dest.z() + 0.5).yaw();
        if (dy == 0) {
            return Controls.look(yaw, 25).move(true, false).sneaking();
        }
        if (Math.cos(Math.toRadians(player.yaw() - yaw)) < 0.99) {
            return Controls.look(yaw, dy > 0 ? 15 : 35).sneaking();
        }
        return Controls.look(yaw, dy > 0 ? 15 : 35).move(true, dy > 0 && player.onGround());
    }

    private Controls stepDiagonal(Observation player, Map<Pos, Integer> banks) {
        int now = player.tick();
        if (Pos.feet(player).equals(dest) && dest.distance(player) < 0.35) {
            prevOrigin = origin;
            origin = dest;
            hops++;
            return chooseNextStep(player, banks);
        }
        if (now > stepDeadline || origin.distance(player) > 2.4 || Math.abs(player.y() - origin.y()) > 0.5) {
            skipSteps.put(dest, now + 400);
            reset();
            return null;
        }
        double cornerX = origin.x() + (dx > 0 ? 1.0 : 0.0);
        double cornerZ = origin.z() + (dz > 0 ? 1.0 : 0.0);
        if (!cornerReached) {
            if (Pos.feet(player).equals(dest) || Math.hypot(player.x() - cornerX, player.z() - cornerZ) <= 0.18) {
                cornerReached = true;
            } else {
                float yaw = Pos.aim(player, cornerX, player.y(), cornerZ).yaw();
                boolean move = Math.cos(Math.toRadians(player.yaw() - yaw)) > 0.95;
                return Controls.look(yaw, 25).move(move, false).sneaking();
            }
        }
        float yaw = Pos.aim(player, dest.x() + 0.5, player.y(), dest.z() + 0.5).yaw();
        boolean move = Math.cos(Math.toRadians(player.yaw() - yaw)) > 0.95;
        return Controls.look(yaw, 25).move(move, false).sneaking();
    }

    private Controls stepBridgePlace(Observation player, Map<Pos, Integer> banks) {
        int now = player.tick();
        if (gapConfirmedSolid(player)) {
            dryTop.add(gapFloor);
            waterTop.remove(gapFloor);
            waterBody.remove(gapFloor);
            placedBridge.add(dest);
            bridgeFloors.values().removeIf(until -> until <= now);
            bridgeFloors.put(gapFloor, now + 1200);
            usedBridge = true;
            if (waterGap) {
                crossedWater = true;
            }
            mode = Mode.WALK;
            centered = true;
            stepDeadline = now + 45;
            return stepWalk(player, banks);
        }
        if (now > stepDeadline || placeTries >= 4 || origin.distance(player) > 1.2
                || Math.abs(player.y() - origin.y()) > 0.5) {
            skipSteps.put(dest, now + 400);
            reset();
            return null;
        }
        if (now < placeWait) {
            return player.still().sneaking();
        }
        Stack mat = pickBridgeMaterial(player);
        if (mat == null) {
            skipSteps.put(dest, now + 400);
            reset();
            return null;
        }
        if (mat.slot() != player.selectedSlot()) {
            return Crafting.equip(player, mat.slot()).sneaking();
        }
        double faceY = waterGap ? 0.96 : 0.55;
        if (!tryNearEdge && landFloor != null) {
            if (origin.distance(player) > 0.35) {
                return origin.aim(player).move(true, false).sneaking();
            }
            var look = Pos.aim(player, gapFloor.x() + 0.5 + dx * 0.5, gapFloor.y() + faceY,
                    gapFloor.z() + 0.5 + dz * 0.5).sneaking();
            if (!Mining.aligned(player, look)) {
                return look;
            }
            var hit = player.view().crosshair();
            if (landFloor.matches(hit) && gapFloor.equals(Pos.adjacent(hit))) {
                placeWait = now + 5;
                placeTries++;
                return look.interact();
            }
            tryNearEdge = true;
        }
        double progress = (player.x() - origin.x() - 0.5) * dx + (player.z() - origin.z() - 0.5) * dz;
        if (progress < 0.65) {
            return dest.aim(player).move(true, false).sneaking();
        }
        Pos support = origin.offset(0, -1, 0);
        var look = Pos.aim(player, support.x() + 0.5 + dx * 0.5, support.y() + faceY,
                support.z() + 0.5 + dz * 0.5).sneaking();
        if (!Mining.aligned(player, look)) {
            return look;
        }
        var hit = player.view().crosshair();
        if (support.matches(hit) && gapFloor.equals(Pos.adjacent(hit))) {
            placeWait = now + 5;
            placeTries++;
            return look.interact();
        }
        placeTries++;
        return look;
    }

    private boolean gapConfirmedSolid(Observation player) {
        var hit = player.view().crosshair();
        if (gapFloor.matches(hit) && safeFloor(hit.block())) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (gapFloor.matches(face) && safeFloor(face.block())) {
                return true;
            }
        }
        return false;
    }

    private void finishWithoutTarget(Pos feet, int now) {
        cooldownPos = feet;
        cooldownUntil = now + 160;
        cooldownAllowedSwim = allowWaterSwim;
        reset();
    }

    private void observe(Observation player) {
        Pos ref = origin != null ? origin : Pos.feet(player);
        for (BlockFace face : player.view().blocks()) {
            int rdx = Math.abs(face.x() - ref.x());
            int rdz = Math.abs(face.z() - ref.z());
            int rdy = Math.abs(face.y() - ref.y());
            if (rdx > 19 || rdz > 19 || rdy > 7) {
                continue;
            }
            Pos pos = Pos.of(face);
            String block = face.block();
            if (block.equals("minecraft:lava")) {
                bankLava.add(pos);
                if (rdx <= 6 && rdz <= 6) {
                    lavaSeen.add(pos);
                    hazards.add(pos);
                }
                continue;
            }
            if (block.equals("minecraft:water")) {
                if (rdx <= 6 && rdz <= 6) {
                    waterBody.add(pos);
                    if (face.face().equals("up")) {
                        waterTop.add(pos);
                    }
                }
                continue;
            }
            if (isHazard(block)) {
                if (rdx <= 6 && rdz <= 6) {
                    hazards.add(pos);
                }
                continue;
            }
            boolean solid = (!Mining.vegetation(block) && !isPassableFoliage(block)) || block.endsWith("_leaves");
            if (solid && rdy <= 4) {
                bankSolids.add(pos);
            }
            if (face.face().equals("up") && safeFloor(block) && rdx <= 18 && rdz <= 18 && rdy <= 3) {
                bankDryTop.add(pos);
            }
            if (rdx <= 6 && rdz <= 6) {
                if (solid) {
                    solidBody.add(pos);
                    solidBlock.put(pos, block);
                }
                if (face.face().equals("up") && safeFloor(block)) {
                    dryTop.add(pos);
                }
            }
        }
    }

    private int waterLevel(Pos feet) {
        for (int[] dir : CARDINALS) {
            if (waterTop.contains(feet.offset(dir[0], -1, dir[1]))) {
                return feet.y() - 1;
            }
        }
        for (int[] dir : CARDINALS) {
            if (waterTop.contains(feet.offset(dir[0], 0, dir[1]))) {
                return feet.y();
            }
        }
        return Integer.MIN_VALUE;
    }

    private boolean waterAdjacent(Pos feet) {
        return waterLevel(feet) != Integer.MIN_VALUE;
    }

    private boolean gapHasWater(Pos from, int sdx, int sdz, int gap) {
        for (int k = 1; k <= gap; k++) {
            if (waterBody.contains(from.offset(sdx * k, -1, sdz * k))) {
                return true;
            }
        }
        return false;
    }

    private boolean walkableCardinal(Pos from, Pos to, int sdx, int dy, int sdz,
                                     Map<Pos, Integer> banks, int now) {
        if (!safeLanding(to, banks, now)) {
            return false;
        }
        if (dy > 0) {
            Pos ceil = from.offset(0, 2, 0);
            if (solidBody.contains(ceil) || hazards.contains(ceil) || waterBody.contains(ceil)) {
                return false;
            }
        }
        if (dy < 0) {
            for (int y = dy + 1; y <= 1; y++) {
                Pos pass = from.offset(sdx, y, sdz);
                if (solidBody.contains(pass) || hazards.contains(pass) || waterBody.contains(pass)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean walkableDiagonal(Pos from, Pos to, int sdx, int sdz,
                                     Map<Pos, Integer> banks, int now) {
        if (!safeLanding(to, banks, now)) {
            return false;
        }
        Pos sideA = from.offset(sdx, 0, 0);
        Pos sideB = from.offset(0, 0, sdz);
        return clearFootAndHead(sideA, banks, now) && clearFootAndHead(sideB, banks, now);
    }

    private boolean gapClear(Pos from, int sdx, int sdz, int gap, boolean allowWater,
                             Map<Pos, Integer> banks, int now) {
        for (int k = 1; k <= gap; k++) {
            Pos mid = from.offset(sdx * k, 0, sdz * k);
            Pos floor = mid.offset(0, -1, 0);
            if (dryTop.contains(floor) || solidBody.contains(floor) || hazards.contains(floor)
                    || nearLava(floor, banks, now) || !clearFootAndHead(mid, banks, now)) {
                return false;
            }
            if (waterBody.contains(floor) && (!allowWater || !waterTop.contains(floor))) {
                return false;
            }
        }
        return true;
    }

    private boolean safeLanding(Pos land, Map<Pos, Integer> banks, int now) {
        Pos floor = land.offset(0, -1, 0);
        return dryTop.contains(floor) && !hazards.contains(floor) && !waterBody.contains(floor)
                && !nearLava(floor, banks, now) && clearFootAndHead(land, banks, now);
    }

    private boolean clearFootAndHead(Pos pos, Map<Pos, Integer> banks, int now) {
        Pos head = pos.offset(0, 1, 0);
        return !solidBody.contains(pos) && !solidBody.contains(head)
                && !waterBody.contains(pos) && !waterBody.contains(head)
                && !hazards.contains(pos) && !hazards.contains(head)
                && !nearLava(pos, banks, now);
    }

    private boolean diggableLanding(Observation player, Pos land, Map<Pos, Integer> banks, int now) {
        Pos floor = land.offset(0, -1, 0);
        Pos head = land.offset(0, 1, 0);
        Pos above = land.offset(0, 2, 0);
        boolean floorSafe = dryTop.contains(floor)
                || solidBody.contains(land) && safeFloor(solidBlock.getOrDefault(floor, ""));
        if (!floorSafe || hazards.contains(floor) || waterBody.contains(floor) || nearLava(floor, banks, now)) {
            return false;
        }
        if (waterBody.contains(land) || waterBody.contains(head) || waterBody.contains(above)
                || hazards.contains(land) || hazards.contains(head) || hazards.contains(above)
                || nearLava(land, banks, now) || nearLava(head, banks, now)) {
            return false;
        }
        String aboveBlock = solidBlock.get(above);
        if (aboveBlock != null && Mining.falling(aboveBlock)) {
            return false;
        }
        boolean needFoot = solidBody.contains(land);
        boolean needHead = solidBody.contains(head);
        if (!needFoot && !needHead) {
            return false;
        }
        if (needFoot && !removableBlock(solidBlock.get(land), player)) {
            return false;
        }
        return !needHead || removableBlock(solidBlock.get(head), player);
    }

    private boolean clearHazardAbove(Observation player, Pos target, Map<Pos, Integer> banks, int now) {
        Pos above = target.offset(0, 1, 0);
        if (waterBody.contains(above) || hazards.contains(above) || nearLava(target, banks, now)
                || nearLava(above, banks, now)) {
            return true;
        }
        for (BlockFace face : player.view().blocks()) {
            if (above.matches(face) && (Mining.liquid(face.block()) || isHazard(face.block()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean removableBlock(String block, Observation player) {
        if (block == null || block.equals("minecraft:bedrock") || block.endsWith("obsidian")
                || block.equals("minecraft:spawner") || block.equals("minecraft:chest")
                || block.equals("minecraft:trapped_chest") || block.equals("minecraft:ender_chest")
                || block.equals("minecraft:reinforced_deepslate") || isHazard(block) || Mining.liquid(block)) {
            return false;
        }
        if (Mining.vegetation(block) || isPassableFoliage(block) || softBlock(block)) {
            return true;
        }
        return Navigator.dryGround(block) && Mining.pick(player) != null;
    }

    private static boolean softBlock(String block) {
        return block.equals("minecraft:dirt") || block.equals("minecraft:grass_block")
                || block.equals("minecraft:coarse_dirt") || block.equals("minecraft:rooted_dirt")
                || block.equals("minecraft:podzol") || block.equals("minecraft:clay")
                || block.equals("minecraft:mud") || block.equals("minecraft:moss_block")
                || block.equals("minecraft:sand") || block.equals("minecraft:red_sand")
                || block.equals("minecraft:gravel") || block.equals("minecraft:snow_block")
                || block.equals("minecraft:mycelium") || block.equals("minecraft:soul_sand")
                || block.equals("minecraft:soul_soil");
    }

    private static boolean isPassableFoliage(String block) {
        return block.startsWith("minecraft:cave_vines") || block.equals("minecraft:hanging_roots")
                || block.equals("minecraft:glow_lichen") || block.equals("minecraft:spore_blossom")
                || block.equals("minecraft:small_dripleaf");
    }

    private boolean swimBankSafe(Pos stand, Pos floor, Map<Pos, Integer> banks, int now) {
        Pos head = stand.offset(0, 1, 0);
        return !bankSolids.contains(stand) && !bankSolids.contains(head)
                && !waterBody.contains(stand) && !waterBody.contains(head)
                && !hazards.contains(floor) && !hazards.contains(stand) && !hazards.contains(head)
                && !nearBankLava(stand, banks, now);
    }

    private Pos bestWaterEntry(Observation player, Pos bankStand, int waterY, Map<Pos, Integer> banks, int now) {
        double ex = bankStand.x() - origin.x();
        double ez = bankStand.z() - origin.z();
        double len = Math.hypot(ex, ez);
        if (len < 0.01) {
            return null;
        }
        Pos best = null;
        double bestDot = -0.35;
        for (int[] dir : CARDINALS) {
            Pos cand = origin.offset(dir[0], 0, dir[1]);
            if (!swimCellOpen(cand, waterY) || nearBankLava(cand, banks, now)
                    || hostileBlocksStep(player, origin, cand, 3.8)) {
                continue;
            }
            double dot = (dir[0] * ex + dir[1] * ez) / len;
            if (dot > bestDot) {
                bestDot = dot;
                best = cand;
            }
        }
        return best;
    }

    private boolean swimPathClear(Pos entry, Pos bankStand, int waterY, Map<Pos, Integer> banks, int now) {
        double sx = entry.x() + 0.5;
        double sz = entry.z() + 0.5;
        double tx = bankStand.x() + 0.5;
        double tz = bankStand.z() + 0.5;
        double dist = Math.hypot(tx - sx, tz - sz);
        int steps = Math.max(1, (int) Math.ceil(dist * 2.0));
        for (int i = 0; i < steps; i++) {
            double frac = i / (double) steps;
            if (frac * dist > dist - 0.65) {
                break;
            }
            int bx = (int) Math.floor(sx + (tx - sx) * frac);
            int bz = (int) Math.floor(sz + (tz - sz) * frac);
            if (bx == bankStand.x() && bz == bankStand.z()) {
                break;
            }
            Pos water = new Pos(bx, waterY, bz);
            Pos air = new Pos(bx, waterY + 1, bz);
            if (waterY == origin.y() && bankSolids.contains(water)
                    || bankSolids.contains(air)
                    || waterY == origin.y() - 1 && bankSolids.contains(air.offset(0, 1, 0))
                    || waterBody.contains(air)
                    || hazards.contains(water) || hazards.contains(air)
                    || nearBankLava(air, banks, now)) {
                return false;
            }
        }
        return true;
    }

    private boolean nearBankLava(Pos pos, Map<Pos, Integer> banks, int now) {
        if (nearLava(pos, banks, now)) {
            return true;
        }
        for (Pos lava : bankLava) {
            if (Math.abs(lava.x() - pos.x()) <= 2 && Math.abs(lava.z() - pos.z()) <= 2
                    && Math.abs(lava.y() - pos.y()) <= 2) {
                return true;
            }
        }
        return false;
    }

    private static boolean hostileNear(Observation player, Pos pos, double radius) {
        for (var entity : player.view().entities()) {
            if (isHostile(entity)
                    && Math.hypot(entity.hitX() - (pos.x() + 0.5), entity.hitZ() - (pos.z() + 0.5)) < radius) {
                return true;
            }
        }
        return false;
    }

    private static boolean hostileBlocksStep(Observation player, Pos from, Pos step, double radius) {
        for (var entity : player.view().entities()) {
            if (!isHostile(entity)) {
                continue;
            }
            double dStep = Math.hypot(entity.hitX() - (step.x() + 0.5), entity.hitZ() - (step.z() + 0.5));
            double dFrom = Math.hypot(entity.hitX() - (from.x() + 0.5), entity.hitZ() - (from.z() + 0.5));
            if (dStep < 1.8 || dStep < radius && dStep < dFrom + 0.15) {
                return true;
            }
        }
        return false;
    }

    private static boolean isHostile(Observation.SeenEntity entity) {
        if (entity.item() != null) {
            return false;
        }
        String t = entity.type();
        return t.equals("minecraft:zombie") || t.equals("minecraft:drowned")
                || t.equals("minecraft:skeleton") || t.equals("minecraft:creeper")
                || t.equals("minecraft:spider") || t.equals("minecraft:witch")
                || t.equals("minecraft:husk") || t.equals("minecraft:stray")
                || t.equals("minecraft:phantom");
    }

    private int bankCluster(Pos floor, Pos from, int bdx, int bdz, int gap) {
        int count = 0;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                for (int oy = 0; oy <= 1; oy++) {
                    if (ox == 0 && oz == 0 && oy == 0) {
                        continue;
                    }
                    Pos p = floor.offset(ox, oy, oz);
                    if (p.equals(from.offset(0, -1, 0))) {
                        continue;
                    }
                    boolean isBridgeCell = false;
                    for (int k = 1; k <= gap; k++) {
                        if (p.equals(from.offset(bdx * k, -1, bdz * k))) {
                            isBridgeCell = true;
                            break;
                        }
                    }
                    if (!isBridgeCell && (bankSolids.contains(p) || bankDryTop.contains(p))) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private boolean nearLava(Pos pos, Map<Pos, Integer> banks, int now) {
        if (banks != null && (banks.getOrDefault(pos, 0) > now
                || banks.getOrDefault(pos.offset(0, -1, 0), 0) > now)) {
            return true;
        }
        for (Pos lava : lavaSeen) {
            if (Math.abs(lava.x() - pos.x()) <= 1 && Math.abs(lava.z() - pos.z()) <= 1
                    && Math.abs(lava.y() - pos.y()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private int freshCardinalDry(Pos feet, int now) {
        int count = 0;
        for (int[] dir : CARDINALS) {
            Pos nb = feet.offset(dir[0], 0, dir[1]);
            if (dryTop.contains(nb.offset(0, -1, 0)) && !isBadSpot(nb, now)
                    && !nb.equals(startSpot) && !placedBridge.contains(nb)) {
                count++;
            }
        }
        return count;
    }

    private int areaDryCount(Pos feet) {
        int count = 0;
        for (int ox = -2; ox <= 2; ox++) {
            for (int oz = -2; oz <= 2; oz++) {
                if (ox == 0 && oz == 0) {
                    continue;
                }
                if (dryTop.contains(feet.offset(ox, -1, oz))) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int bridgeBlockCount(Observation player) {
        int filler = player.count(Mining::filler) + player.count("minecraft:moss_block"::equals);
        int sparePlanks = Math.max(0, player.count(Crafting::planks) - 6);
        return filler + sparePlanks;
    }

    private static Stack pickBridgeMaterial(Observation player) {
        Stack nonCobble = player.find(item -> Mining.filler(item) && !Crafting.cobble(item));
        if (nonCobble != null) {
            return nonCobble;
        }
        Stack moss = player.find("minecraft:moss_block"::equals);
        if (moss != null) {
            return moss;
        }
        Stack anyFiller = player.find(Mining::filler);
        if (anyFiller != null) {
            return anyFiller;
        }
        return player.count(Crafting::planks) >= 7 ? player.find(Crafting::planks) : null;
    }

    private static boolean safeFloor(String block) {
        return Navigator.dryGround(block) && !block.endsWith("_leaves")
                && !block.equals("minecraft:bedrock");
    }

    private static boolean isHazard(String block) {
        return block.equals("minecraft:lava")
                || block.equals("minecraft:powder_snow")
                || block.equals("minecraft:bubble_column")
                || block.equals("minecraft:cactus")
                || block.equals("minecraft:magma_block")
                || block.equals("minecraft:fire")
                || block.equals("minecraft:soul_fire")
                || block.equals("minecraft:campfire")
                || block.equals("minecraft:soul_campfire")
                || block.equals("minecraft:sweet_berry_bush")
                || block.equals("minecraft:wither_rose");
    }
}
