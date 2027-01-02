package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

import java.util.HashMap;
import java.util.Map;

final class WaterPocket {
    private static final int DOWN = 1;
    private static final int UP = 2;
    private static final int NORTH = 4;
    private static final int SOUTH = 8;
    private static final int WEST = 16;
    private static final int EAST = 32;
    private static final int OPEN_POCKET = 5;
    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private enum PendingKind { PLATFORM, FOOTHOLD, EXIT_LEDGE }

    private record Seen(String block, int faces, int tick) {}

    private final Map<Pos, Seen> memory = new HashMap<>();
    private final Map<Pos, Integer> skipped = new HashMap<>();
    private int lastAir = 300;
    private double lastY = Double.NaN;
    private double floatLowY = Double.NaN;
    private int stallTicks;
    private Pos airPocket;
    private Pos airCandidate;
    private int airTick;
    private int pocketUntil;
    private int returnUntil;
    private Pos highTarget;
    private int highUntil;
    private double highDist;
    private int highHops;
    private int highWindowUntil;
    private Pos miningCeiling;
    private int miningTicks;
    private int lastBreakX = Integer.MIN_VALUE;
    private int lastBreakZ = Integer.MIN_VALUE;
    private int sameColBreaks;
    private Pos wallTarget;
    private int wallUntil;
    private Pos foothold;
    private Pos anchorPos;
    private String anchorFace;
    private int footholdUntil;
    private Pos scanFootholdCeil;
    private int footholdScan;
    private Pos pocket;
    private int exitDir;
    private int exitStage;
    private int exitUntil;
    private int exitTries;
    private int sidestepUntil;
    private float sidestepYaw;
    private boolean sidestepNoJump;
    private int sidestepSteps;
    private int sidestepBoxed;
    private Pos sidestepOrigin;
    private int sidestepLastTick = -100;
    private Pos platTarget;
    private Pos platAnchor;
    private String platFace;
    private boolean platThroughWater;
    private Pos platStand;
    private int platUntil;
    private int platTries;
    private int platScan;
    private int platCooldown;
    private int platColumnClicks;
    private int platDiveUntil;
    private boolean platDived;
    private int platWaterY;
    private PendingKind pendingKind;
    private Pos pendingPos;
    private String pendingItem;
    private int pendingCount;
    private int pendingUntil;
    private boolean pendingThroughWater;
    private int pendingOpenMask;

    void reset() {
        memory.clear();
        skipped.clear();
        lastAir = 300;
        lastY = Double.NaN;
        floatLowY = Double.NaN;
        stallTicks = 0;
        airPocket = null;
        airCandidate = null;
        pocketUntil = 0;
        returnUntil = 0;
        highTarget = null;
        highUntil = 0;
        highDist = 0;
        highHops = 0;
        highWindowUntil = 0;
        miningCeiling = null;
        miningTicks = 0;
        lastBreakX = Integer.MIN_VALUE;
        lastBreakZ = Integer.MIN_VALUE;
        sameColBreaks = 0;
        wallTarget = null;
        wallUntil = 0;
        foothold = null;
        anchorPos = null;
        anchorFace = null;
        footholdUntil = 0;
        scanFootholdCeil = null;
        footholdScan = 0;
        pocket = null;
        exitDir = 0;
        exitStage = 0;
        exitUntil = 0;
        exitTries = 0;
        sidestepUntil = 0;
        sidestepYaw = 0;
        sidestepSteps = 0;
        sidestepBoxed = 0;
        sidestepOrigin = null;
        platTarget = null;
        platAnchor = null;
        platFace = null;
        platThroughWater = false;
        platStand = null;
        platUntil = 0;
        platTries = 0;
        platScan = 0;
        platCooldown = 0;
        platColumnClicks = 0;
        platDiveUntil = 0;
        platDived = false;
        platWaterY = 0;
        clearPending();
    }

    void resetTransient() {
        lastAir = 300;
        lastY = Double.NaN;
        stallTicks = 0;
        highTarget = null;
        highUntil = 0;
        highDist = 0;
        highHops = 0;
        highWindowUntil = 0;
        miningCeiling = null;
        miningTicks = 0;
        lastBreakX = Integer.MIN_VALUE;
        lastBreakZ = Integer.MIN_VALUE;
        sameColBreaks = 0;
        wallTarget = null;
        wallUntil = 0;
        foothold = null;
        anchorPos = null;
        anchorFace = null;
        footholdUntil = 0;
        scanFootholdCeil = null;
        footholdScan = 0;
        sidestepUntil = 0;
        sidestepSteps = 0;
        sidestepBoxed = 0;
        sidestepOrigin = null;
        if (pendingKind == PendingKind.FOOTHOLD || pendingKind == PendingKind.EXIT_LEDGE) {
            clearPending();
        }
    }

    boolean buildingPlatform(Observation player) {
        return platStand != null || platTarget != null || pendingKind == PendingKind.PLATFORM
                || platScan > 0 || player.tick() < platDiveUntil;
    }

    boolean hasPlatform() {
        return platStand != null || pocket != null;
    }

    private void beginPending(PendingKind kind, Pos pos, String item, int count, int until,
                              boolean throughWater, int openMask) {
        pendingKind = kind;
        pendingPos = pos;
        pendingItem = item;
        pendingCount = count;
        pendingUntil = until;
        pendingThroughWater = throughWater;
        pendingOpenMask = openMask;
    }

    private void clearPending() {
        pendingKind = null;
        pendingPos = null;
        pendingItem = null;
        pendingCount = 0;
        pendingUntil = 0;
        pendingThroughWater = false;
        pendingOpenMask = 0;
    }

    private BlockFace seenSolidAt(Observation player, Pos pos) {
        var hit = player.view().crosshair();
        if (pos.matches(hit) && !Mining.liquid(hit.block())) {
            return hit;
        }
        for (var face : player.view().blocks()) {
            if (pos.matches(face) && !Mining.liquid(face.block())) {
                return face;
            }
        }
        return null;
    }

    private int openMask(Pos center) {
        int mask = knownSolid(center) ? 0 : 1;
        for (int i = 0; i < DIRS.length; i++) {
            if (!knownSolid(center.offset(DIRS[i][0], 0, DIRS[i][1]))) {
                mask |= 1 << (i + 1);
            }
        }
        return mask;
    }

    private Pos seenPlacedNeighbor(Observation player, Pos center, int waterY, String item, int mask) {
        for (int i = 0; i < DIRS.length; i++) {
            if ((mask & (1 << (i + 1))) == 0) {
                continue;
            }
            Pos nbr = center.offset(DIRS[i][0], 0, DIRS[i][1]);
            if (nbr.y() != waterY || nbr.distance(player) > 3.3 || skipped.containsKey(nbr)) {
                continue;
            }
            if (!headroomAllowed(player, nbr)) {
                continue;
            }
            for (var face : player.view().blocks()) {
                if (nbr.matches(face) && face.face().equals("up") && face.block().equals(item)) {
                    return nbr;
                }
            }
        }
        return null;
    }

    private boolean headroomAllowed(Observation player, Pos target) {
        if (knownSolid(target.offset(0, 1, 0))) {
            return false;
        }
        Pos head = target.offset(0, 2, 0);
        return Mining.pick(player) != null || !knownSolid(head) || !hardBlock(memoryBlock(head));
    }

    void rememberAir(Observation player) {
        // Air can still read full on the first tick across a flooded boundary.
        var here = Pos.feet(player);
        if (here.equals(airCandidate) && player.tick() == airTick + 1) {
            airPocket = here;
            pocketUntil = player.tick() + 170;
            returnUntil = 0;
        }
        airCandidate = here;
        airTick = player.tick();
    }

    void observe(Observation player) {
        int tick = player.tick();
        if (tick % 32 == 0) {
            memory.values().removeIf(s -> tick - s.tick() > 180);
            skipped.values().removeIf(until -> until <= tick);
        }
        int px = (int) Math.floor(player.x());
        int py = (int) Math.floor(player.y());
        int pz = (int) Math.floor(player.z());
        if (player.onGround() || Double.isNaN(floatLowY)) {
            floatLowY = player.y();
        } else {
            floatLowY = Math.min(floatLowY, player.y());
        }
        if (player.onGround()) {
            Pos under = new Pos(px, py - 1, pz);
            var prev = memory.get(under);
            if (prev == null || Mining.liquid(prev.block())) {
                memory.put(under, new Seen("minecraft:stone", UP, tick));
            } else {
                memory.put(under, new Seen(prev.block(), prev.faces() | UP, tick));
            }
        }
        for (var face : player.view().blocks()) {
            recordFace(face, px, py, pz, tick);
        }
        var hit = player.view().crosshair();
        if (hit != null) {
            recordFace(hit, px, py, pz, tick);
        }
    }

    private void recordFace(BlockFace face, int px, int py, int pz, int tick) {
        if (Math.abs(face.x() - px) > 7 || Math.abs(face.y() - py) > 7 || Math.abs(face.z() - pz) > 7) {
            return;
        }
        var pos = Pos.of(face);
        int bit = faceBit(face.face());
        var prev = memory.get(pos);
        int faces = prev != null && prev.block().equals(face.block()) ? (prev.faces() | bit) : bit;
        memory.put(pos, new Seen(face.block(), faces, tick));
    }

    boolean exiting(Observation player) {
        if (pocket == null || !player.inWater() && player.onGround()) {
            return false;
        }
        if (pocket.distance(player) > 2.6 || Math.abs(player.y() - (pocket.y() - 0.8)) > 2.2) {
            pocket = null;
            exitStage = 0;
            return false;
        }
        return true;
    }

    Controls buildPlatform(Observation player) {
        if (!player.inWater() && player.onGround()) {
            clearPending();
            platTarget = null;
            platAnchor = null;
            platFace = null;
            platThroughWater = false;
            platScan = 0;
            platDiveUntil = 0;
            return null;
        }

        if (pendingKind == PendingKind.PLATFORM) {
            int waterY = platWaterY;
            var seen = seenSolidAt(player, pendingPos);
            boolean invDelta = player.count(pendingItem) < pendingCount;
            if (seen != null) {
                memory.put(pendingPos, new Seen(seen.block(), UP, player.tick()));
                Pos placed = pendingPos;
                clearPending();
                platColumnClicks = 0;
                advancePlatform(player, placed, waterY);
                return player.still().move(false, stayAfloat(player, waterY));
            }
            if (invDelta) {
                if (!pendingThroughWater) {
                    if (player.tick() >= pendingUntil - 3) {
                        memory.put(pendingPos, new Seen(pendingItem, UP, player.tick()));
                        Pos placed = pendingPos;
                        clearPending();
                        platColumnClicks = 0;
                        advancePlatform(player, placed, waterY);
                        return player.still().move(false, stayAfloat(player, waterY));
                    }
                } else {
                    Pos nbr = seenPlacedNeighbor(player, pendingPos, waterY, pendingItem, pendingOpenMask);
                    if (nbr != null) {
                        memory.put(nbr, new Seen(pendingItem, UP, player.tick()));
                        clearPending();
                        platColumnClicks = 0;
                        advancePlatform(player, nbr, waterY);
                        return player.still().move(false, stayAfloat(player, waterY));
                    }
                    if (player.tick() >= pendingUntil - 3) {
                        clearPending();
                        if (++platColumnClicks < 4 && platTarget != null) {
                            platUntil = player.tick() + 24;
                            return aimFace(player, platAnchor, platFace).move(false, stayAfloat(player, waterY));
                        }
                        if (platTarget != null) {
                            skipped.put(platTarget, player.tick() + 180);
                        }
                        clearPlatTarget();
                        platTries++;
                        return null;
                    }
                }
            } else if (player.tick() >= pendingUntil) {
                skipped.put(pendingPos, player.tick() + 160);
                clearPending();
                clearPlatTarget();
                platTries++;
                return null;
            }
            return Pos.aim(player, pendingPos.x() + 0.5, pendingPos.y() + 0.85, pendingPos.z() + 0.5)
                    .move(false, stayAfloat(player, waterY));
        }

        if (platStand != null) {
            if (player.tick() >= platUntil || platStand.distance(player) > 4.2) {
                skipped.put(platStand.offset(0, -1, 0), player.tick() + 160);
                platStand = null;
                platTries++;
                return null;
            }
            Pos headBlock = platStand.offset(0, 1, 0);
            Pos aboveSelf = new Pos((int) Math.floor(player.x()), platStand.y() + 1, (int) Math.floor(player.z()));
            var hit = player.view().crosshair();
            for (Pos clear : new Pos[]{aboveSelf, headBlock}) {
                if (player.inWater() && knownSolid(clear)
                        && (Mining.pick(player) != null || !hardBlock(memoryBlock(clear)))) {
                    boolean keepAfloat = player.air() < 296
                            || (!player.onGround() && clear.y() + 0.5 - player.eyeY() > 3.2);
                    if (clear.matches(hit) && !Mining.liquid(hit.block()) && !Mining.falling(hit.block())
                            && !hit.block().equals("minecraft:bedrock") && !nearLava(player, clear)) {
                        return mineBlock(player, hit, keepAfloat);
                    }
                    var aimClear = clear.equals(aboveSelf)
                            ? Controls.look(player.yaw(), -90)
                            : clear.aim(player);
                    if (!Mining.aligned(player, aimClear)) {
                        return aimClear.move(false, keepAfloat);
                    }
                    memory.remove(clear);
                }
            }
            double horiz = platStand.distance(player);
            var aim = Pos.aim(player, platStand.x() + 0.5, platStand.y() + 0.2, platStand.z() + 0.5);
            if (horiz <= 0.25 && player.y() >= platStand.y() - 0.05) {
                return aim.move(false, false).sneaking();
            }
            if (horiz <= 0.55 && !player.inWater() && player.y() >= platStand.y() - 0.05) {
                return aim.move(true, false).sneaking();
            }
            return aim.move(true, player.inWater() || player.y() < platStand.y() + 0.05);
        }

        if (player.tick() < platDiveUntil) {
            if (!player.inWater() || player.onGround() || player.air() < 296) {
                platDiveUntil = 0;
            } else if (findPlatformSpot(player, platWaterY, true)) {
                platDiveUntil = 0;
                return aimFace(player, platAnchor, platFace).move(false, stayAfloat(player, platWaterY));
            } else {
                return Controls.look((player.yaw() + 90) % 360, 40).move(false, false);
            }
        }

        if (player.air() < 292 || player.tick() < platCooldown) {
            return null;
        }
        if (platTarget == null && platScan == 0 && !player.inWater()) {
            return null;
        }

        if (platTries >= 4) {
            platCooldown = player.tick() + 120;
            platTries = 0;
            platDived = false;
            return null;
        }

        if (platTarget == null && !platDived && platTries >= 2
                && player.inWater() && !player.onGround() && player.air() >= 296) {
            int waterY = surfaceWaterY(player);
            if (walledAboveWater(player, waterY)) {
                platWaterY = waterY;
                platDiveUntil = player.tick() + 12;
                platDived = true;
                platScan = 0;
                return Controls.look(player.yaw(), 40).move(false, false);
            }
        }

        var filler = platformFiller(player);
        if (filler == null) {
            clearPlatTarget();
            platScan = 0;
            return null;
        }

        var hit = player.view().crosshair();
        if (platTarget != null) {
            int waterY = platWaterY;
            if (player.tick() >= platUntil) {
                skipped.put(platTarget, player.tick() + 160);
                clearPlatTarget();
                platTries++;
                return null;
            }
            var alreadySolid = seenSolidAt(player, platTarget);
            if (alreadySolid != null) {
                memory.put(platTarget, new Seen(alreadySolid.block(), UP, player.tick()));
                Pos done = platTarget;
                platColumnClicks = 0;
                advancePlatform(player, done, waterY);
                return player.still().move(false, stayAfloat(player, waterY));
            }
            boolean overlaps = Math.abs(player.x() - (platTarget.x() + 0.5)) < 0.82
                    && Math.abs(player.z() - (platTarget.z() + 0.5)) < 0.82
                    && player.y() < platTarget.y() + 1.02;
            if (overlaps) {
                if (platTarget.y() < Math.floor(player.y())) {
                    return Controls.look(player.yaw(), 70).move(false, true);
                }
                skipped.put(platTarget, player.tick() + 80);
                clearPlatTarget();
                return null;
            }
            var aim = aimFace(player, platAnchor, platFace);
            boolean bob = stayAfloat(player, waterY);
            boolean directHit = hit != null && !Mining.liquid(hit.block()) && platTarget.equals(Pos.adjacent(hit));
            boolean liquidLine = (platThroughWater || platTarget.y() <= waterY)
                    && aimClose(player, aim) && hit != null && Mining.liquid(hit.block());
            if (directHit || liquidLine) {
                if (filler.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, filler.slot()).move(false, bob);
                }
                beginPending(PendingKind.PLATFORM, platTarget, filler.item(), player.count(filler.item()),
                        player.tick() + 5, platThroughWater || liquidLine && !directHit, openMask(platTarget));
                return aim.interact().move(false, bob);
            }
            if (Mining.aligned(player, aim)) {
                skipped.put(platTarget, player.tick() + 160);
                clearPlatTarget();
                platTries++;
                return null;
            }
            return aim.move(false, bob);
        }

        int waterY = surfaceWaterY(player);
        if (findPlatformSpot(player, waterY, false)) {
            platWaterY = waterY;
            platScan = 0;
            return aimFace(player, platAnchor, platFace).move(false, stayAfloat(player, waterY));
        }
        if (platScan < 4) {
            platScan++;
            return Controls.look((player.yaw() + 90) % 360, 32).move(false, stayAfloat(player, waterY));
        }
        platScan = 0;
        if (player.inWater() && !player.onGround() && player.air() >= 296 && !platDived
                && walledAboveWater(player, waterY)) {
            platWaterY = waterY;
            platDiveUntil = player.tick() + 12;
            platDived = true;
            return Controls.look(player.yaw(), 40).move(false, false);
        }
        platCooldown = player.tick() + 90;
        platDived = false;
        return null;
    }

    private void clearPlatTarget() {
        platTarget = null;
        platAnchor = null;
        platFace = null;
        platThroughWater = false;
        platColumnClicks = 0;
    }

    private void advancePlatform(Observation player, Pos placed, int waterY) {
        if (placed.y() >= waterY) {
            platStand = placed.offset(0, 1, 0);
            clearPlatTarget();
            platUntil = player.tick() + 45;
        } else {
            platAnchor = placed;
            platFace = "up";
            platTarget = placed.offset(0, 1, 0);
            platThroughWater = false;
            platUntil = player.tick() + 20;
        }
    }

    private boolean findPlatformSpot(Observation player, int waterY, boolean solidOnly) {
        if (!walledAboveWater(player, waterY)) {
            return false;
        }
        Pos bestTarget = null;
        Pos bestAnchor = null;
        String bestFace = null;
        boolean bestThroughWater = false;
        double bestScore = Double.POSITIVE_INFINITY;

        for (var entry : memory.entrySet()) {
            Pos anchor = entry.getKey();
            Seen seen = entry.getValue();
            if (Mining.liquid(seen.block()) || nearLava(player, anchor)) {
                continue;
            }
            for (String face : new String[]{"up", "north", "south", "east", "west", "down"}) {
                if ((seen.faces() & faceBit(face)) == 0) {
                    continue;
                }
                Pos target = offsetByFace(anchor, face);
                if (target.y() != waterY && target.y() != waterY - 1) {
                    continue;
                }
                if (skipped.containsKey(target) || knownSolid(target) || nearLava(player, target)) {
                    continue;
                }
                if (!headroomAllowed(player, target)) {
                    continue;
                }
                double dx = Math.abs(player.x() - (target.x() + 0.5));
                double dz = Math.abs(player.z() - (target.z() + 0.5));
                double horiz = Math.hypot(dx, dz);
                if (horiz > 3.3) {
                    continue;
                }
                boolean clearOfFeet = dx >= 0.85 || dz >= 0.85 || player.y() >= target.y() + 1.02;
                if (!clearOfFeet) {
                    continue;
                }
                double dyEye = Math.abs(anchor.y() + 0.5 - player.eyeY());
                if (Math.hypot(anchor.distance(player), dyEye) > 3.9) {
                    continue;
                }
                double score = horiz + (target.y() == waterY ? 0.0 : 3.0)
                        + (horiz < 1.15 ? 1.5 : 0.0)
                        + (knownSolid(target.offset(0, 2, 0)) ? 4.0 : 0.0);
                if (score < bestScore) {
                    bestScore = score;
                    bestTarget = target;
                    bestAnchor = anchor;
                    bestFace = face;
                    bestThroughWater = false;
                }
            }
        }

        if (!solidOnly) {
            for (var entry : memory.entrySet()) {
                Pos target = entry.getKey();
                Seen seen = entry.getValue();
                if (!seen.block().equals("minecraft:water") || (seen.faces() & UP) == 0 || target.y() != waterY) {
                    continue;
                }
                if (skipped.containsKey(target) || knownSolid(target) || nearLava(player, target)) {
                    continue;
                }
                if (!headroomAllowed(player, target)) {
                    continue;
                }
                double dx = Math.abs(player.x() - (target.x() + 0.5));
                double dz = Math.abs(player.z() - (target.z() + 0.5));
                double horiz = Math.hypot(dx, dz);
                if (horiz > 3.0 || dx < 0.85 && dz < 0.85) {
                    continue;
                }
                double headPen = knownSolid(target.offset(0, 2, 0)) ? 4.0 : 0.0;
                double closePen = horiz < 1.15 ? 1.5 : 0.0;
                for (var dir : DIRS) {
                    Pos wallAbove = target.offset(dir[0], 1, dir[1]);
                    String face = oppositeFace(dir[0], dir[1]);
                    var wallSeen = memory.get(wallAbove);
                    if (wallSeen == null || Mining.liquid(wallSeen.block())
                            || (wallSeen.faces() & faceBit(face)) == 0 || nearLava(player, wallAbove)) {
                        continue;
                    }
                    if (!onFaceSide(player, target, dir[0], dir[1])) {
                        continue;
                    }
                    Pos wallWater = target.offset(dir[0], 0, dir[1]);
                    double ax = target.x() + 0.5 + dir[0] * 0.5;
                    double az = target.z() + 0.5 + dir[1] * 0.5;
                    double dist3d = Math.hypot(Math.hypot(ax - player.x(), az - player.z()),
                            (waterY + 0.5) - player.eyeY());
                    if (dist3d > 3.9) {
                        continue;
                    }
                    double score = 1.0 + horiz + headPen + closePen
                            - ((wallSeen.faces() & UP) != 0 ? 0.5 : 0.0);
                    if (score < bestScore) {
                        bestScore = score;
                        bestTarget = target;
                        bestAnchor = wallWater;
                        bestFace = face;
                        bestThroughWater = true;
                    }
                }
                if (horiz <= 2.4) {
                    double dist3d = Math.hypot(horiz, waterY - player.eyeY());
                    if (dist3d <= 3.8) {
                        double score = 5.0 + horiz + headPen + closePen;
                        if (score < bestScore) {
                            bestScore = score;
                            bestTarget = target;
                            bestAnchor = target.offset(0, -1, 0);
                            bestFace = "up";
                            bestThroughWater = true;
                        }
                    }
                }
            }
        }

        if (bestTarget == null) {
            return false;
        }
        platTarget = bestTarget;
        platAnchor = bestAnchor;
        platFace = bestFace;
        platThroughWater = bestThroughWater;
        platColumnClicks = 0;
        platUntil = player.tick() + 24;
        return true;
    }

    private boolean walledAboveWater(Observation player, int waterY) {
        for (var face : player.view().blocks()) {
            if (face.y() > waterY && solidEnclosure(face.block())
                    && Pos.of(face).distance(player) <= 10.0) {
                return true;
            }
        }
        for (var entry : memory.entrySet()) {
            Pos pos = entry.getKey();
            if (pos.y() > waterY && solidEnclosure(entry.getValue().block())
                    && pos.distance(player) <= 8.0) {
                return true;
            }
        }
        return false;
    }

    static boolean solidEnclosure(String block) {
        return !Mining.liquid(block) && !Mining.vegetation(block)
                && !block.equals("minecraft:lily_pad")
                && !block.equals("minecraft:kelp")
                && !block.equals("minecraft:kelp_plant")
                && !block.equals("minecraft:seagrass")
                && !block.equals("minecraft:tall_seagrass");
    }

    private static boolean onFaceSide(Observation player, Pos target, int wallDx, int wallDz) {
        if (wallDx == -1) {
            return player.x() > target.x() + 0.15;
        }
        if (wallDx == 1) {
            return player.x() < target.x() + 0.85;
        }
        if (wallDz == -1) {
            return player.z() > target.z() + 0.15;
        }
        return player.z() < target.z() + 0.85;
    }

    private static boolean stayAfloat(Observation player, int waterY) {
        return player.air() < 298 || !player.onGround() && player.y() < waterY + 0.28;
    }

    private static boolean aimClose(Observation player, Controls aim) {
        return Math.abs(player.pitch() - aim.pitch()) < 4.5
                && Math.cos(Math.toRadians(player.yaw() - aim.yaw())) > 0.9965;
    }

    private static int surfaceWaterY(Observation player) {
        int base = (int) Math.floor(player.y() + 0.1);
        int highest = Integer.MIN_VALUE;
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:water") && face.face().equals("up")
                    && Pos.of(face).distance(player) <= 2.6
                    && face.y() >= base - 1 && face.y() <= base + 1) {
                highest = Math.max(highest, face.y());
            }
        }
        return highest == Integer.MIN_VALUE ? base : highest;
    }

    private String memoryBlock(Pos pos) {
        var seen = memory.get(pos);
        return seen == null ? "minecraft:stone" : seen.block();
    }

    private static Pos offsetByFace(Pos pos, String face) {
        return switch (face) {
            case "up" -> pos.offset(0, 1, 0);
            case "down" -> pos.offset(0, -1, 0);
            case "east" -> pos.offset(1, 0, 0);
            case "west" -> pos.offset(-1, 0, 0);
            case "south" -> pos.offset(0, 0, 1);
            case "north" -> pos.offset(0, 0, -1);
            default -> pos;
        };
    }

    Controls exit(Observation player) {
        if (player.air() < 292) {
            // A shallow pocket can force us back up before the ledge face comes into view.
            if (exitStage == 0 && exitUntil > player.tick() && pendingKind == null
                    && pocket.distance(player) < 0.45 && knownSolid(pocket.offset(0, 1, 0))) {
                exitStage = OPEN_POCKET;
                exitUntil = player.tick() + 180;
            }
            return centerAndRise(player, pocket);
        }
        if (exitTries >= 4) {
            pocket = null;
            exitStage = 0;
            return null;
        }
        if (exitUntil == 0) {
            exitStage = 0;
            exitUntil = player.tick() + 140;
        }
        if (player.tick() >= exitUntil) {
            exitDir = (exitDir + 1) % 4;
            exitStage = 0;
            exitTries++;
            exitUntil = player.tick() + 140;
        }
        int dx = DIRS[exitDir][0];
        int dz = DIRS[exitDir][1];
        Pos above = pocket.offset(0, 1, 0);
        Pos ledgeFloor = pocket.offset(dx, -1, dz);
        Pos ledgeLow = pocket.offset(dx, 0, dz);
        Pos ledgeHigh = pocket.offset(dx, 1, dz);

        if (nearLava(player, above) || nearLava(player, ledgeLow) || nearLava(player, ledgeHigh)) {
            exitDir = (exitDir + 1) % 4;
            exitStage = 0;
            exitTries++;
            exitUntil = player.tick() + 140;
            return centerAndRise(player, pocket);
        }

        var hit = player.view().crosshair();
        if (exitStage == 0) {
            if (pendingKind == PendingKind.EXIT_LEDGE) {
                var seen = seenSolidAt(player, pendingPos);
                boolean invDelta = player.count(pendingItem) < pendingCount;
                if (seen != null || invDelta) {
                    memory.put(pendingPos, new Seen(seen != null ? seen.block() : pendingItem, UP, player.tick()));
                    clearPending();
                    exitStage = 1;
                    exitUntil = player.tick() + 180;
                    return centerAndRise(player, pocket);
                }
                if (player.tick() >= pendingUntil) {
                    clearPending();
                    exitDir = (exitDir + 1) % 4;
                    exitTries++;
                    exitUntil = player.tick() + 140;
                    return centerAndRise(player, pocket);
                }
                return pendingPos.aim(player).move(false, player.eyeY() < pocket.y() - 0.5);
            }
            if (knownSolid(ledgeFloor)) {
                exitStage = 1;
                exitUntil = player.tick() + 180;
            } else {
                var filler = player.find(Mining::filler);
                if (filler == null) {
                    exitDir = (exitDir + 1) % 4;
                    exitTries++;
                    exitUntil = player.tick() + 140;
                    return centerAndRise(player, pocket);
                }
                if (player.eyeY() >= pocket.y() - 0.15 && !player.onGround()) {
                    return Controls.look(player.yaw(), 20).move(false, false);
                }
                var aim = player.eyeY() < pocket.y() - 0.1
                        ? Pos.aim(player, ledgeLow.x() + 0.5, ledgeLow.y(), ledgeLow.z() + 0.5)
                        : Pos.aim(player, ledgeFloor.x() + 0.5, ledgeFloor.y(), ledgeFloor.z() + 0.5);
                var existing = seenSolidAt(player, ledgeFloor);
                if (existing != null) {
                    memory.put(ledgeFloor, new Seen(existing.block(), UP, player.tick()));
                    exitStage = 1;
                    exitUntil = player.tick() + 180;
                    return centerAndRise(player, pocket);
                }
                boolean placeable = hit != null && !Mining.liquid(hit.block())
                        && ledgeFloor.equals(Pos.adjacent(hit));
                if (placeable) {
                    if (filler.slot() != player.selectedSlot()) {
                        return Crafting.equip(player, filler.slot());
                    }
                    beginPending(PendingKind.EXIT_LEDGE, ledgeFloor, filler.item(), player.count(filler.item()),
                            player.tick() + 5, false, 0);
                    exitUntil = Math.max(exitUntil, player.tick() + 10);
                    return aim.interact();
                }
                if (Mining.aligned(player, aim)) {
                    exitDir = (exitDir + 1) % 4;
                    exitTries++;
                    exitUntil = player.tick() + 140;
                }
                return aim.move(false, player.eyeY() < pocket.y() - 0.5);
            }
        }

        if (exitStage == 1 || exitStage == OPEN_POCKET) {
            if (above.matches(hit) && !Mining.liquid(hit.block()) && !Mining.falling(hit.block())
                    && !hit.block().equals("minecraft:bedrock")
                    && (exitStage == 1 || !hardBlock(hit.block()) || Mining.pick(player) != null)) {
                return mineBlock(player, hit, true);
            }
            var up = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, up)) {
                return up.move(false, true);
            }
            if (exitStage == OPEN_POCKET) {
                // There is no verified ledge yet. Resume the normal surface/platform search.
                if (pocket.distance(player) < 0.45 && !above.matches(hit)) {
                    memory.remove(above);
                }
                pocket = null;
                exitStage = 0;
                return null;
            }
            memory.remove(above);
            exitStage = 2;
            exitUntil = player.tick() + 180;
        }

        if (exitStage == 2) {
            if (ledgeHigh.matches(hit) && !Mining.liquid(hit.block()) && !Mining.falling(hit.block())
                    && !hit.block().equals("minecraft:bedrock")) {
                return mineBlock(player, hit, true);
            }
            var aim = ledgeHigh.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim.move(false, true);
            }
            memory.remove(ledgeHigh);
            exitStage = 3;
            exitUntil = player.tick() + 180;
        }

        if (exitStage == 3) {
            if (ledgeLow.matches(hit) && !Mining.liquid(hit.block()) && !Mining.falling(hit.block())
                    && !hit.block().equals("minecraft:bedrock")) {
                return mineBlock(player, hit, true);
            }
            var aim = ledgeLow.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim.move(false, true);
            }
            memory.remove(ledgeLow);
            exitStage = 4;
            exitUntil = player.tick() + 60;
        }

        return ledgeLow.aim(player).move(true, player.inWater());
    }

    Controls breathe(Observation player) {
        var up = Controls.look(player.yaw(), -90);
        boolean recovering = player.air() > 0 && player.air() > lastAir;
        lastAir = player.air();
        boolean rose = !Double.isNaN(lastY) && player.y() > lastY + 0.015;
        stallTicks = rose ? 0 : stallTicks + 1;
        lastY = player.y();

        if (lavaOverhead(player)) {
            miningCeiling = null;
            miningTicks = 0;
            return startSidestep(player, false);
        }

        if (recovering) {
            miningCeiling = null;
            miningTicks = 0;
            sameColBreaks = 0;
            wallTarget = null;
            wallUntil = 0;
            foothold = null;
            anchorPos = null;
            anchorFace = null;
            scanFootholdCeil = null;
            footholdScan = 0;
            highTarget = null;
            highHops = 0;
            highWindowUntil = 0;
            sidestepUntil = 0;
            sidestepBoxed = 0;
            if (pendingKind == PendingKind.FOOTHOLD) {
                clearPending();
            }
            if (pocket == null) {
                var head = new Pos((int) Math.floor(player.x()), (int) Math.floor(player.eyeY()),
                        (int) Math.floor(player.z()));
                if (knownSolid(head.offset(0, 1, 0))) {
                    pocket = head;
                    exitStage = 0;
                    exitTries = 0;
                    exitUntil = 0;
                }
            }
            return pocket != null ? centerAndRise(player, pocket) : up.move(false, true);
        }

        if (player.tick() < sidestepUntil) {
            return Controls.look(sidestepYaw, sidestepNoJump ? 0 : -15).move(true, !sidestepNoJump);
        }
        if (wallTarget != null) {
            if (player.tick() >= wallUntil || player.onGround() || wallTarget.distance(player) <= 1.25
                    || player.horizontalCollision()) {
                wallTarget = null;
            } else {
                var aim = Pos.aim(player, wallTarget.x() + 0.5, player.y() + 0.3, wallTarget.z() + 0.5);
                return Controls.look(aim.yaw(), -15).move(true, true);
            }
        }

        if (foothold != null) {
            var action = placeFoothold(player);
            if (action != null) {
                return action;
            }
        }
        if (scanFootholdCeil != null) {
            if (player.onGround() || knownSolid(scanFootholdCeil.offset(0, -3, 0))
                    || player.find(Mining::filler) == null) {
                scanFootholdCeil = null;
                footholdScan = 0;
            } else if (tryPlanFoothold(player, scanFootholdCeil)) {
                scanFootholdCeil = null;
                footholdScan = 0;
                var action = placeFoothold(player);
                if (action != null) {
                    return action;
                }
            } else if (footholdScan < 4) {
                footholdScan++;
                return Controls.look(player.yaw() + 90, 66).move(false, true);
            } else {
                scanFootholdCeil = null;
            }
        }

        int fx = (int) Math.floor(player.x());
        int fz = (int) Math.floor(player.z());
        int headY = (int) Math.floor(player.y() + 1.80 + 0.06);
        var hit = player.view().crosshair();

        if (miningCeiling != null) {
            var action = continueMining(player, up, hit);
            if (action != null) {
                return action;
            }
        }

        if (highTarget != null) {
            var action = swimToHighCeiling(player);
            if (action != null) {
                return action;
            }
        }

        if (stallTicks >= 3) {
            if (!Mining.aligned(player, up)) {
                return up.move(false, true);
            }
            if (hit == null || hit.y() > headY || !hit.face().equals("down") || Mining.liquid(hit.block())) {
                double dx = player.x() - (fx + 0.5);
                double dz = player.z() - (fz + 0.5);
                if (Math.abs(dx) > 0.14 || Math.abs(dz) > 0.14) {
                    return Controls.look(Pos.aim(player, fx + 0.5, player.y(), fz + 0.5).yaw(), -90)
                            .move(true, true);
                }
                if (stallTicks >= 12) {
                    return startSidestep(player);
                }
                return up.move(false, true);
            }

            if (airPocket != null && player.tick() < pocketUntil
                    && airPocket.y() >= Math.floor(player.y()) - 0.2
                    && airPocket.distance(player) > 0.45 && airPocket.distance(player) < 10) {
                if (returnUntil == 0) {
                    returnUntil = player.tick() + 18 + (int) (airPocket.distance(player) * 9);
                }
                if (player.tick() < returnUntil) {
                    return airPocket.aim(player).move(true, true);
                }
            }

            int now = player.tick();
            if (now >= highWindowUntil) {
                highHops = 0;
            }
            Pos ceilPos = Pos.of(hit);
            boolean unmineable = Mining.falling(hit.block()) && player.air() > 130
                    || hit.block().equals("minecraft:bedrock")
                    || nearLava(player, ceilPos) || Mining.pick(player) == null && hardBlock(hit.block())
                    || skipped.getOrDefault(ceilPos, 0) > now && player.air() >= 30;
            int minHopAir = unmineable ? 40 : player.onGround() || hasFloorInReach(ceilPos) ? 95 : 150;
            Pos higher = highHops < 3 && player.air() >= minHopAir
                    ? findHigherCeiling(player, headY) : null;
            if (higher != null) {
                highTarget = higher;
                highDist = Math.hypot(higher.x() + 0.5 - player.x(), higher.z() + 0.5 - player.z());
                highUntil = now + 34;
                highHops++;
                highWindowUntil = now + 220;
                return swimToHighCeiling(player);
            }

            if (unmineable) {
                skipped.put(ceilPos, player.tick() + 160);
                return startSidestep(player);
            }

            double dx = player.x() - (ceilPos.x() + 0.5);
            double dz = player.z() - (ceilPos.z() + 0.5);
            boolean centered = Math.abs(dx) <= 0.18 && Math.abs(dz) <= 0.18;
            if (!centered && stallTicks < 10) {
                return ceilPos.aim(player).pitch(-90).move(true, true);
            }

            boolean slowFloat = floatingTooSlow(player, hit.block());
            boolean needFoothold = hardBlock(hit.block()) || slowFloat
                    || player.air() < 160 && !hit.block().equals("minecraft:ice")
                    && !hit.block().equals("minecraft:frosted_ice");
            if (centered && !player.onGround() && needFoothold
                    && !knownSolid(ceilPos.offset(0, -3, 0))
                    && player.find(Mining::filler) != null) {
                if (tryPlanFoothold(player, ceilPos)) {
                    var action = placeFoothold(player);
                    if (action != null) {
                        return action;
                    }
                } else if (footholdScan == 0) {
                    scanFootholdCeil = ceilPos;
                    footholdScan = 1;
                    return Controls.look(player.yaw(), 66).move(false, true);
                } else if ((slowFloat && (player.air() >= 40 || deepHard(hit.block()))
                        || hardBlock(hit.block()) && player.air() >= 80) && !hasFloorInReach(ceilPos)) {
                    footholdScan = 0;
                    Pos nearWall = findNearbyWall(player, ceilPos);
                    if (nearWall != null) {
                        wallTarget = nearWall;
                        wallUntil = player.tick() + 26;
                        skipped.put(ceilPos, player.tick() + 160);
                        var aim = Pos.aim(player, nearWall.x() + 0.5, player.y() + 0.3, nearWall.z() + 0.5);
                        return Controls.look(aim.yaw(), -15).move(true, true);
                    }
                    skipped.put(ceilPos, player.tick() + 160);
                    return startSidestep(player);
                }
            } else if (centered && !player.onGround() && (hardBlock(hit.block()) || slowFloat)
                    && !knownSolid(ceilPos.offset(0, -3, 0)) && !hasFloorInReach(ceilPos)
                    && player.find(Mining::filler) == null && player.air() >= (slowFloat ? 40 : 80)) {
                skipped.put(ceilPos, player.tick() + 160);
                return startSidestep(player);
            }

            if (sameColBreaks >= 2 && ceilPos.x() == lastBreakX && ceilPos.z() == lastBreakZ
                    && player.air() <= 20 && hardBlock(hit.block())
                    && !player.horizontalCollision() && sidestepBoxed < 4) {
                skipped.put(ceilPos, player.tick() + 160);
                return startSidestep(player);
            }
            miningCeiling = ceilPos;
            miningTicks = 0;
            floatLowY = player.y();
            return mineCeiling(player, hit);
        }

        return up.move(false, true);
    }

    private Controls continueMining(Observation player, Controls up, BlockFace hit) {
        if (Math.floor(player.x()) != miningCeiling.x() || Math.floor(player.z()) != miningCeiling.z()) {
            // After knockback, inspect the new column without marking the old roof as cleared.
            miningCeiling = null;
            miningTicks = 0;
            return null;
        }
        if (!Mining.aligned(player, up)) {
            return up.move(false, shouldJumpWhileMining(player, miningCeiling, "minecraft:stone"));
        }
        if (hit == null || !miningCeiling.matches(hit) || Mining.liquid(hit.block())) {
            memory.remove(miningCeiling);
            if (miningCeiling.x() == lastBreakX && miningCeiling.z() == lastBreakZ) {
                sameColBreaks++;
            } else {
                lastBreakX = miningCeiling.x();
                lastBreakZ = miningCeiling.z();
                sameColBreaks = 1;
            }
            Pos doneCeil = miningCeiling;
            pocket = doneCeil;
            exitStage = 0;
            exitTries = 0;
            exitUntil = 0;
            miningCeiling = null;
            miningTicks = 0;
            stallTicks = 0;
            footholdScan = 0;
            scanFootholdCeil = null;
            floatLowY = player.y();
            return centerAndRise(player, pocket);
        }
        if (Mining.falling(hit.block()) && player.air() > 130 || hit.block().equals("minecraft:bedrock")
                || nearLava(player, miningCeiling)) {
            skipped.put(miningCeiling, player.tick() + 160);
            miningCeiling = null;
            miningTicks = 0;
            return startSidestep(player);
        }
        var curPick = Mining.pick(player);
        if (!player.onGround() && miningTicks >= 24 && miningTicks <= 36 && hardBlock(hit.block())
                && (deepHard(hit.block()) || curPick == null || !curPick.item().equals("minecraft:diamond_pickaxe"))
                && !hasFloorInReach(miningCeiling) && !Double.isNaN(floatLowY)
                && miningCeiling.y() - (floatLowY + 1.62) > 3.6 && player.air() >= 20) {
            skipped.put(miningCeiling, player.tick() + 160);
            miningCeiling = null;
            miningTicks = 0;
            return startSidestep(player);
        }
        if (!player.onGround() && miningTicks >= 24 && floatingTooSlow(player, hit.block())
                && !hasFloorInReach(miningCeiling)
                && (deepHard(hit.block()) || player.air() >= 80 && miningTicks < 55)
                && (!Double.isNaN(floatLowY) && miningCeiling.y() - (floatLowY + 1.62) > 2.2 || miningTicks >= 95
                || deepHard(hit.block()) && miningTicks >= 32)) {
            Pos nearWall = player.find(Mining::filler) != null ? findNearbyWall(player, miningCeiling) : null;
            skipped.put(miningCeiling, player.tick() + 240);
            miningCeiling = null;
            miningTicks = 0;
            if (nearWall != null) {
                wallTarget = nearWall;
                wallUntil = player.tick() + 28;
                var aim = Pos.aim(player, nearWall.x() + 0.5, player.y() + 0.3, nearWall.z() + 0.5);
                return Controls.look(aim.yaw(), -15).move(true, true);
            }
            return startSidestep(player);
        }
        // Reaching the floor speeds up the remaining break, even after a long submerged start.
        if (++miningTicks > 320) {
            skipped.put(miningCeiling, player.tick() + 160);
            miningCeiling = null;
            miningTicks = 0;
            return startSidestep(player);
        }
        return mineCeiling(player, hit);
    }

    private Controls mineCeiling(Observation player, BlockFace hit) {
        boolean lift = shouldJumpWhileMining(player, miningCeiling, hit.block());
        var action = mineBlock(player, hit, lift);
        if (action.attack() && (Math.abs(player.x() - miningCeiling.x() - 0.5) > 0.28
                || Math.abs(player.z() - miningCeiling.z() - 0.5) > 0.28)) {
            // Yaw can correct drift without releasing attack on the same straight-up hit.
            return miningCeiling.aim(player).pitch(-90).move(true, lift).mine();
        }
        return action;
    }

    private Controls swimToHighCeiling(Observation player) {
        double dist = Math.hypot(highTarget.x() + 0.5 - player.x(), highTarget.z() + 0.5 - player.z());
        if (dist <= 0.35) {
            highTarget = null;
            stallTicks = 0;
            return Controls.look(player.yaw(), -90).move(false, true);
        }
        if (dist + 0.25 < highDist) {
            highDist = dist;
            highUntil = player.tick() + 24;
        }
        if (player.air() < 35 || player.tick() >= highUntil || player.horizontalCollision() && stallTicks > 10) {
            if (player.air() >= 35) {
                skipped.put(highTarget, player.tick() + 160);
            }
            highTarget = null;
            return null;
        }
        var aim = Pos.aim(player, highTarget.x() + 0.5, player.y() + 0.4, highTarget.z() + 0.5);
        return Controls.look(aim.yaw(), -15).move(true, true);
    }

    private Pos findHigherCeiling(Observation player, int headY) {
        Pos best = null;
        int bestY = headY;
        double bestDist = Double.POSITIVE_INFINITY;
        for (var entry : memory.entrySet()) {
            Pos pos = entry.getKey();
            Seen seen = entry.getValue();
            if ((seen.faces() & DOWN) == 0 || Mining.liquid(seen.block())
                    || pos.y() <= headY || pos.y() > headY + 4
                    || skipped.containsKey(pos) || nearLava(player, pos)) {
                continue;
            }
            double dist = Math.hypot(pos.x() + 0.5 - player.x(), pos.z() + 0.5 - player.z());
            if (dist < 0.55 || dist > 5.5) {
                continue;
            }
            if (knownSolid(pos.offset(0, -1, 0)) || knownSolid(pos.offset(0, -2, 0))) {
                continue;
            }
            if (pos.y() > bestY || pos.y() == bestY && dist < bestDist) {
                best = pos;
                bestY = pos.y();
                bestDist = dist;
            }
        }
        return best;
    }

    private Pos findNearbyWall(Observation player, Pos ceiling) {
        Pos best = null;
        double bestDist = 5.5;
        for (var entry : memory.entrySet()) {
            Pos pos = entry.getKey();
            Seen seen = entry.getValue();
            if (Mining.liquid(seen.block()) || Mining.vegetation(seen.block()) || nearLava(player, pos)) {
                continue;
            }
            if (pos.y() < ceiling.y() - 4 || pos.y() > ceiling.y() - 1) {
                continue;
            }
            double dist = Math.hypot(pos.x() + 0.5 - player.x(), pos.z() + 0.5 - player.z());
            if (dist >= 1.35 && dist < bestDist) {
                bestDist = dist;
                best = pos;
            }
        }
        return best;
    }

    private boolean hasFloorInReach(Pos ceiling) {
        for (int dy = 3; dy <= 5; dy++) {
            if (knownSolid(ceiling.offset(0, -dy, 0))) {
                return true;
            }
        }
        return false;
    }

    private boolean tryPlanFoothold(Observation player, Pos ceiling) {
        for (int dy : new int[]{3, 4, 5}) {
            Pos target = ceiling.offset(0, -dy, 0);
            if (skipped.containsKey(target) || knownSolid(target)) {
                continue;
            }
            for (var dir : DIRS) {
                Pos wall = target.offset(dir[0], 0, dir[1]);
                String face = oppositeFace(dir[0], dir[1]);
                var seen = memory.get(wall);
                if (seen != null && !Mining.liquid(seen.block()) && (seen.faces() & faceBit(face)) != 0) {
                    foothold = target;
                    anchorPos = wall;
                    anchorFace = face;
                    footholdUntil = player.tick() + 14;
                    return true;
                }
            }
            Pos below = target.offset(0, -1, 0);
            var seenBelow = memory.get(below);
            if (seenBelow != null && !Mining.liquid(seenBelow.block()) && (seenBelow.faces() & UP) != 0) {
                foothold = target;
                anchorPos = below;
                anchorFace = "up";
                footholdUntil = player.tick() + 14;
                return true;
            }
        }
        return false;
    }

    private Controls placeFoothold(Observation player) {
        if (pendingKind == PendingKind.FOOTHOLD) {
            if (player.onGround()) {
                clearPending();
                foothold = null;
                anchorPos = null;
                anchorFace = null;
                return null;
            }
            var seen = seenSolidAt(player, pendingPos);
            boolean invDelta = player.count(pendingItem) < pendingCount;
            if (seen != null || invDelta) {
                memory.put(pendingPos, new Seen(seen != null ? seen.block() : pendingItem, UP, player.tick()));
                clearPending();
                foothold = null;
                anchorPos = null;
                anchorFace = null;
                return null;
            }
            if (player.tick() >= pendingUntil) {
                skipped.put(pendingPos, player.tick() + 120);
                clearPending();
                foothold = null;
                anchorPos = null;
                anchorFace = null;
                return null;
            }
            return pendingPos.aim(player).move(false, true);
        }
        if (player.onGround() || player.tick() >= footholdUntil) {
            if (foothold != null && !player.onGround()) {
                skipped.put(foothold, player.tick() + 120);
            }
            foothold = null;
            anchorPos = null;
            anchorFace = null;
            return null;
        }
        if (player.y() < foothold.y() + 1.02) {
            return Controls.look(player.yaw(), -45).move(false, true);
        }
        var filler = platformFiller(player);
        if (filler == null) {
            foothold = null;
            return null;
        }
        var existing = seenSolidAt(player, foothold);
        if (existing != null) {
            memory.put(foothold, new Seen(existing.block(), UP, player.tick()));
            foothold = null;
            anchorPos = null;
            anchorFace = null;
            return null;
        }
        var hit = player.view().crosshair();
        var aim = aimFace(player, anchorPos, anchorFace);
        if (hit != null && !Mining.liquid(hit.block()) && foothold.equals(Pos.adjacent(hit))) {
            if (filler.slot() != player.selectedSlot()) {
                return Crafting.equip(player, filler.slot()).move(false, true);
            }
            beginPending(PendingKind.FOOTHOLD, foothold, filler.item(), player.count(filler.item()),
                    player.tick() + 5, false, 0);
            footholdUntil = Math.max(footholdUntil, player.tick() + 6);
            return aim.interact();
        }
        if (Mining.aligned(player, aim)) {
            skipped.put(foothold, player.tick() + 120);
            foothold = null;
            anchorPos = null;
            anchorFace = null;
            return null;
        }
        return aim.move(false, true);
    }

    private Controls startSidestep(Observation player) {
        return startSidestep(player, true);
    }

    private Controls startSidestep(Observation player, boolean jump) {
        int now = player.tick();
        boolean stalled = sidestepOrigin != null && sidestepOrigin.distance(player) < 0.85;
        if (stalled || player.horizontalCollision()) {
            sidestepBoxed++;
        } else if (sidestepOrigin != null) {
            sidestepBoxed = 0;
        }
        if (now - sidestepLastTick > 40 || sidestepOrigin == null
                || player.horizontalCollision() || stalled || ++sidestepSteps >= 4) {
            sidestepYaw = (sidestepOrigin == null ? player.yaw() : sidestepYaw) + 90;
            sidestepYaw %= 360;
            sidestepSteps = 0;
        }
        sidestepOrigin = Pos.feet(player);
        sidestepLastTick = now;
        sidestepNoJump = !jump || sidestepBoxed >= 2;
        sidestepUntil = now + 16;
        stallTicks = 0;
        return Controls.look(sidestepYaw, sidestepNoJump ? 0 : -15).move(true, !sidestepNoJump);
    }

    boolean lavaOverhead(Observation player) {
        int fx = (int) Math.floor(player.x());
        int fz = (int) Math.floor(player.z());
        int headY = (int) Math.floor(player.y() + 1.80 + 0.06);
        var hit = player.view().crosshair();
        if (hit != null && hit.block().equals("minecraft:lava")
                && Math.abs(hit.x() - fx) <= 1 && Math.abs(hit.z() - fz) <= 1
                && hit.y() >= headY - 1 && hit.y() <= headY + 2) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava") && face.x() == fx && face.z() == fz
                    && face.y() >= headY && face.y() <= headY + 2) {
                return true;
            }
        }
        return false;
    }

    private static Observation.Stack platformFiller(Observation player) {
        var filler = player.find(Mining::filler);
        if (filler != null || Mining.pick(player) != null) {
            return filler;
        }
        filler = player.find(item -> item.equals("minecraft:sandstone") || item.equals("minecraft:red_sandstone"));
        if (filler != null) {
            return filler;
        }
        return player.count(Crafting::planks) >= 2 ? player.find(Crafting::planks) : null;
    }

    private static boolean floatingTooSlow(Observation player, String block) {
        if (block.equals("minecraft:ice") || block.equals("minecraft:frosted_ice")
                || block.equals("minecraft:packed_ice") || block.endsWith("_leaves")
                || block.endsWith("_wool")) {
            return false;
        }
        if (!hardBlock(block)) {
            return player.find(item -> item.endsWith("_shovel")) == null;
        }
        var pick = Mining.pick(player);
        if (pick != null && pick.item().equals("minecraft:diamond_pickaxe")) {
            return deepHard(block);
        }
        return true;
    }

    private static boolean deepHard(String block) {
        return switch (block) {
            case "minecraft:deepslate", "minecraft:cobbled_deepslate", "minecraft:obsidian",
                 "minecraft:crying_obsidian", "minecraft:basalt", "minecraft:blackstone",
                 "minecraft:ancient_debris", "minecraft:reinforced_deepslate" -> true;
            default -> block.startsWith("minecraft:deepslate_") || block.endsWith("_ore");
        };
    }

    private static Controls centerAndRise(Observation player, Pos column) {
        double dx = player.x() - (column.x() + 0.5);
        double dz = player.z() - (column.z() + 0.5);
        if (Math.abs(dx) > 0.16 || Math.abs(dz) > 0.16) {
            return Controls.look(Pos.aim(player, column.x() + 0.5, player.y(), column.z() + 0.5).yaw(), -90)
                    .move(true, true);
        }
        return Controls.look(player.yaw(), -90).move(false, true);
    }

    private boolean shouldJumpWhileMining(Observation player, Pos ceiling, String block) {
        double dist = ceiling.y() - player.eyeY();
        if (player.onGround()) {
            return dist > 4.1;
        }
        if (!hasFloorInReach(ceiling)) {
            return dist > 3.9;
        }
        if (!Double.isNaN(floatLowY) && ceiling.y() - (floatLowY + 1.62) > 3.7) {
            return true;
        }
        return dist > 3.7;
    }

    private static Controls mineBlock(Observation player, BlockFace hit, boolean jump) {
        boolean pickNeeded = pickBlock(hit.block());
        if (player.air() < 200) {
            if (!pickNeeded) {
                var shovel = player.find(item -> item.endsWith("_shovel"));
                if (shovel != null) {
                    if (shovel.slot() != player.selectedSlot()) {
                        return Crafting.equip(player, shovel.slot()).move(false, jump);
                    }
                    return player.still().move(false, jump).mine();
                }
            } else {
                Observation.Stack bestPick = null;
                for (var stack : player.inventory()) {
                    if (stack.item().endsWith("_pickaxe")
                            && (bestPick == null || pickRank(stack.item()) > pickRank(bestPick.item()))) {
                        bestPick = stack;
                    }
                }
                if (bestPick != null) {
                    if (bestPick.slot() != player.selectedSlot()) {
                        return Crafting.equip(player, bestPick.slot()).move(false, jump);
                    }
                    return player.still().move(false, jump).mine();
                }
            }
        }
        var pick = Mining.pick(player);
        if (pick != null && pickNeeded) {
            if (pick.slot() != player.selectedSlot()) {
                return Crafting.equip(player, pick.slot()).move(false, jump);
            }
            return player.still().move(false, jump).mine();
        }
        return Mining.breakBlock(player).move(false, jump);
    }

    private static boolean pickBlock(String block) {
        return hardBlock(block) || block.equals("minecraft:ice")
                || block.equals("minecraft:frosted_ice") || block.equals("minecraft:packed_ice");
    }

    private static int pickRank(String item) {
        return switch (item) {
            case "minecraft:diamond_pickaxe" -> 4;
            case "minecraft:iron_pickaxe" -> 3;
            case "minecraft:stone_pickaxe" -> 2;
            default -> 1;
        };
    }

    static boolean hardBlock(String block) {
        return switch (block) {
            case "minecraft:dirt", "minecraft:grass_block", "minecraft:coarse_dirt",
                 "minecraft:rooted_dirt", "minecraft:podzol", "minecraft:mud",
                 "minecraft:clay", "minecraft:snow_block", "minecraft:soul_sand",
                 "minecraft:soul_soil", "minecraft:netherrack", "minecraft:moss_block",
                 "minecraft:hay_block", "minecraft:melon", "minecraft:pumpkin",
                 "minecraft:mycelium", "minecraft:ice", "minecraft:frosted_ice",
                 "minecraft:packed_ice", "minecraft:glass",
                 "minecraft:sand", "minecraft:red_sand", "minecraft:gravel" -> false;
            default -> !block.endsWith("_leaves") && !block.endsWith("_wool");
        };
    }

    boolean knownSolid(Pos pos) {
        var seen = memory.get(pos);
        return seen != null && !Mining.liquid(seen.block());
    }

    boolean nearLava(Observation player, Pos target) {
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava")
                    && Math.abs(face.x() - target.x()) + Math.abs(face.y() - target.y())
                    + Math.abs(face.z() - target.z()) <= 2) {
                return true;
            }
        }
        for (var entry : memory.entrySet()) {
            if (entry.getValue().block().equals("minecraft:lava")) {
                Pos p = entry.getKey();
                if (Math.abs(p.x() - target.x()) + Math.abs(p.y() - target.y())
                        + Math.abs(p.z() - target.z()) <= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Controls aimFace(Observation player, Pos pos, String face) {
        double x = pos.x() + 0.5;
        double y = pos.y() + 0.5;
        double z = pos.z() + 0.5;
        switch (face) {
            case "up" -> y = pos.y() + 1.0;
            case "down" -> y = pos.y();
            case "north" -> z = pos.z();
            case "south" -> z = pos.z() + 1.0;
            case "west" -> x = pos.x();
            case "east" -> x = pos.x() + 1.0;
            default -> {}
        }
        return Pos.aim(player, x, y, z);
    }

    private static String oppositeFace(int dx, int dz) {
        if (dx == 1) {
            return "west";
        }
        if (dx == -1) {
            return "east";
        }
        return dz == 1 ? "north" : "south";
    }

    private static int faceBit(String face) {
        return switch (face) {
            case "down" -> DOWN;
            case "up" -> UP;
            case "north" -> NORTH;
            case "south" -> SOUTH;
            case "west" -> WEST;
            case "east" -> EAST;
            default -> 0;
        };
    }
}
