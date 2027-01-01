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

    private enum Mode { IDLE, CENTER, SCAN, WALK, DIAGONAL, BRIDGE_PLACE }

    private final Map<Pos, Integer> badSpots = new HashMap<>();
    private final Map<Pos, Integer> skipSteps = new HashMap<>();
    private final Set<Pos> dryTop = new HashSet<>();
    private final Set<Pos> solidBody = new HashSet<>();
    private final Set<Pos> hazards = new HashSet<>();
    private final Set<Pos> lavaSeen = new HashSet<>();
    private Mode mode = Mode.IDLE;
    private Pos startSpot;
    private Pos origin;
    private Pos prevOrigin;
    private Pos dest;
    private Pos gapFloor;
    private Pos landFloor;
    private int dx;
    private int dz;
    private int scanStep;
    private int stepDeadline;
    private int hops;
    private int placeWait;
    private int placeTries;
    private boolean centered;
    private boolean cornerReached;
    private boolean tryNearEdge;
    private Pos cooldownPos;
    private int cooldownUntil;

    boolean active() {
        return mode != Mode.IDLE;
    }

    boolean relocated(Pos feet) {
        return startSpot != null && !startSpot.equals(feet);
    }

    void reset() {
        mode = Mode.IDLE;
        origin = dest = prevOrigin = gapFloor = landFloor = null;
        centered = false;
        cornerReached = false;
        tryNearEdge = false;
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
        int now = player.tick();
        if (cooldownPos != null && cooldownPos.equals(feet) && now < cooldownUntil) {
            return false;
        }
        dryTop.clear();
        solidBody.clear();
        hazards.clear();
        lavaSeen.clear();
        observe(player);
        Pos footing = supportingFoot(player, feet);
        mode = Mode.CENTER;
        startSpot = footing;
        origin = footing;
        prevOrigin = null;
        dest = gapFloor = landFloor = null;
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
                return Controls.look(yaw, 25).move(true, false);
            }
            return player.still();
        }
        return switch (mode) {
            case CENTER -> stepCenter(player, banks);
            case SCAN -> stepScan(player, banks);
            case WALK -> stepWalk(player, banks);
            case DIAGONAL -> stepDiagonal(player, banks);
            case BRIDGE_PLACE -> stepBridgePlace(player, banks);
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
            stepDeadline = player.tick() + 14;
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
            if (along >= 1 && along <= 3 && cross <= 1 && face.y() >= feet.y() - 2 && face.y() <= feet.y() + 1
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

    private Controls chooseNextStep(Observation player, Map<Pos, Integer> banks) {
        int now = player.tick();
        skipSteps.values().removeIf(until -> until <= now);
        origin = Pos.feet(player);
        int curFresh = freshCardinalDry(origin, now);
        if (hops >= 1 && !isBadSpot(origin, now) && (curFresh >= 3 || hops >= 3 && curFresh >= 1)) {
            reset();
            return null;
        }
        if (hops >= 3) {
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
                if (hops >= 1 && curFresh >= 1 && (fresh < curFresh || fresh == curFresh && area <= curArea)) {
                    continue;
                }
                int score = fresh * 25 + area * 4 - Math.abs(dy) * 18;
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

        if (hops >= 1 && !isBadSpot(origin, now) && curFresh >= 1) {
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

        // Tier 3: bounded 1-to-2-block air-gap bridge ONLY toward legally seen safe dry ground
        int avail = bridgeBlockCount(player);
        if (avail >= 1) {
            int bestGap = 0;
            int bestDx = 0;
            int bestDz = 0;
            int bestDy = 0;
            int bestBridgeScore = Integer.MIN_VALUE;
            for (int gap = 1; gap <= Math.min(2, avail); gap++) {
                for (int[] dir : CARDINALS) {
                    Pos stepCell = origin.offset(dir[0], 0, dir[1]);
                    if (skipSteps.getOrDefault(stepCell, 0) > now || stepCell.equals(prevOrigin)) {
                        continue;
                    }
                    if (!airGapClear(origin, dir[0], dir[1], gap, banks, now)) {
                        continue;
                    }
                    for (int dy : gap == 1 ? new int[]{0, -1} : new int[]{0}) {
                        Pos land = origin.offset(dir[0] * (gap + 1), dy, dir[1] * (gap + 1));
                        if (isBadSpot(land, now) || !safeLanding(land, banks, now)) {
                            continue;
                        }
                        int score = freshCardinalDry(land, now) * 25 + areaDryCount(land) * 4
                                - gap * 30 - Math.abs(dy) * 12;
                        if (score > bestBridgeScore) {
                            bestBridgeScore = score;
                            bestGap = gap;
                            bestDx = dir[0];
                            bestDz = dir[1];
                            bestDy = dy;
                        }
                    }
                }
            }
            if (bestGap > 0) {
                mode = Mode.BRIDGE_PLACE;
                dx = bestDx;
                dz = bestDz;
                dest = origin.offset(dx, 0, dz);
                gapFloor = origin.offset(dx, -1, dz);
                landFloor = bestGap == 1 && bestDy == 0 ? origin.offset(2 * dx, -1, 2 * dz) : null;
                tryNearEdge = landFloor == null;
                placeTries = 0;
                placeWait = 0;
                stepDeadline = now + 80;
                return stepBridgePlace(player, banks);
            }
        }

        finishWithoutTarget(origin, now);
        return null;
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
        if (!tryNearEdge && landFloor != null) {
            if (origin.distance(player) > 0.35) {
                return origin.aim(player).move(true, false).sneaking();
            }
            var look = Pos.aim(player, gapFloor.x() + 0.5 + dx * 0.5, gapFloor.y() + 0.55,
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
        var look = Pos.aim(player, support.x() + 0.5 + dx * 0.5, support.y() + 0.55,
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
        reset();
    }

    private void observe(Observation player) {
        Pos ref = origin != null ? origin : Pos.feet(player);
        for (BlockFace face : player.view().blocks()) {
            if (Math.abs(face.x() - ref.x()) > 6 || Math.abs(face.z() - ref.z()) > 6
                    || Math.abs(face.y() - ref.y()) > 7) {
                continue;
            }
            Pos pos = Pos.of(face);
            String block = face.block();
            if (block.equals("minecraft:lava")) {
                lavaSeen.add(pos);
                hazards.add(pos);
                continue;
            }
            if (isHazard(block)) {
                hazards.add(pos);
                continue;
            }
            if (!Mining.vegetation(block) || block.endsWith("_leaves")) {
                solidBody.add(pos);
            }
            if (face.face().equals("up") && safeFloor(block)) {
                dryTop.add(pos);
            }
        }
    }

    private boolean walkableCardinal(Pos from, Pos to, int sdx, int dy, int sdz,
                                     Map<Pos, Integer> banks, int now) {
        if (!safeLanding(to, banks, now)) {
            return false;
        }
        if (dy > 0 && (solidBody.contains(from.offset(0, 2, 0)) || hazards.contains(from.offset(0, 2, 0)))) {
            return false;
        }
        if (dy < 0) {
            for (int y = dy + 1; y <= 1; y++) {
                Pos pass = from.offset(sdx, y, sdz);
                if (solidBody.contains(pass) || hazards.contains(pass)) {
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

    private boolean airGapClear(Pos from, int sdx, int sdz, int gap, Map<Pos, Integer> banks, int now) {
        for (int k = 1; k <= gap; k++) {
            Pos mid = from.offset(sdx * k, 0, sdz * k);
            Pos floor = mid.offset(0, -1, 0);
            if (dryTop.contains(floor) || solidBody.contains(floor) || hazards.contains(floor)
                    || nearLava(floor, banks, now) || !clearFootAndHead(mid, banks, now)) {
                return false;
            }
        }
        return true;
    }

    private boolean safeLanding(Pos land, Map<Pos, Integer> banks, int now) {
        Pos floor = land.offset(0, -1, 0);
        return dryTop.contains(floor) && !hazards.contains(floor) && !nearLava(floor, banks, now)
                && clearFootAndHead(land, banks, now);
    }

    private boolean clearFootAndHead(Pos pos, Map<Pos, Integer> banks, int now) {
        Pos head = pos.offset(0, 1, 0);
        return !solidBody.contains(pos) && !solidBody.contains(head)
                && !hazards.contains(pos) && !hazards.contains(head)
                && !nearLava(pos, banks, now);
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
            if (dryTop.contains(nb.offset(0, -1, 0)) && !isBadSpot(nb, now)) {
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
        int filler = player.count(Mining::filler);
        int sparePlanks = Math.max(0, player.count(Crafting::planks) - 6);
        return filler + sparePlanks;
    }

    private static Stack pickBridgeMaterial(Observation player) {
        Stack nonCobble = player.find(item -> Mining.filler(item) && !Crafting.cobble(item));
        if (nonCobble != null) {
            return nonCobble;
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
        return Mining.liquid(block)
                || block.equals("minecraft:powder_snow")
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
