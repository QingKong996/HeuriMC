package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

final class ObsidianApproach {
    private static final int[][] CARDINALS = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};

    private enum Mode { IDLE, STEP_WALK, STEP_DOWN, CLEAR_BLOCK }

    private final Map<Pos, Integer> dryFloor = new HashMap<>();
    private final Map<Pos, String> solids = new HashMap<>();
    private final Map<Pos, Integer> solidUntil = new HashMap<>();
    private final Map<Pos, Integer> lava = new HashMap<>();
    private final Map<Pos, Integer> water = new HashMap<>();
    private final Map<Pos, Integer> falling = new HashMap<>();
    private final Map<Pos, Integer> failedSteps = new HashMap<>();

    private Mode mode = Mode.IDLE;
    private Pos origin;
    private Pos stepTarget;
    private Pos clearTarget;
    private int lastObserved = -1;
    private int stepDeadline;
    private int dx;
    private int dz;
    private int clearsDone;
    private int stepsDone;
    private boolean progressed;
    private boolean miningClear;
    private boolean launchReady;

    boolean active() {
        return mode != Mode.IDLE;
    }

    boolean madeProgress() {
        return progressed;
    }

    void reset() {
        mode = Mode.IDLE;
        origin = stepTarget = clearTarget = null;
        miningClear = false;
        launchReady = false;
    }

    void resetSession() {
        reset();
        clearsDone = 0;
        stepsDone = 0;
        progressed = false;
    }

    void observe(Observation player) {
        int now = player.tick();
        if (now == lastObserved) {
            return;
        }
        lastObserved = now;
        if (now % 32 == 0) {
            dryFloor.values().removeIf(u -> u <= now);
            solidUntil.values().removeIf(u -> u <= now);
            solids.keySet().removeIf(k -> !solidUntil.containsKey(k));
            lava.values().removeIf(u -> u <= now);
            water.values().removeIf(u -> u <= now);
            falling.values().removeIf(u -> u <= now);
            failedSteps.values().removeIf(u -> u <= now);
        }
        Pos feet = Pos.feet(player);
        for (BlockFace face : player.view().blocks()) {
            if (Math.abs(face.x() - feet.x()) > 14 || Math.abs(face.z() - feet.z()) > 14
                    || Math.abs(face.y() - feet.y()) > 6) {
                continue;
            }
            Pos pos = Pos.of(face);
            String block = face.block();
            if (block.equals("minecraft:lava")) {
                lava.put(pos, now + 180);
                dryFloor.remove(pos);
                solids.remove(pos);
                solidUntil.remove(pos);
                continue;
            }
            if (block.equals("minecraft:water")) {
                water.put(pos, now + 120);
                dryFloor.remove(pos);
                solids.remove(pos);
                solidUntil.remove(pos);
                continue;
            }
            if (Mining.falling(block)) {
                falling.put(pos, now + 180);
            }
            if (!Mining.vegetation(block) || block.endsWith("_leaves")) {
                solids.put(pos, block);
                solidUntil.put(pos, now + 120);
                lava.remove(pos);
            }
            if (face.face().equals("up") && safeFloor(block)) {
                dryFloor.put(pos, now + 140);
            }
        }
    }

    boolean begin(Observation player, Pos deposit, double bestDist) {
        observe(player);
        int now = player.tick();
        if (player.inWater() || player.inLava() || !player.onGround() || stepsDone >= 6) {
            return false;
        }
        Pos footing = supportingFoot(player, Pos.feet(player), now);
        progressed = false;
        Pos firstStep = planRouteStep(footing, deposit, bestDist, now);
        if (firstStep != null) {
            origin = footing;
            stepTarget = firstStep;
            dx = firstStep.x() - footing.x();
            dz = firstStep.z() - footing.z();
            launchReady = false;
            mode = firstStep.y() < footing.y() ? Mode.STEP_DOWN : Mode.STEP_WALK;
            stepDeadline = now + 55;
            stepsDone++;
            return true;
        }

        if (clearsDone < 2 && Mining.pick(player) != null) {
            Pos obstruct = findClearableBlocker(player, footing, deposit, now);
            if (obstruct != null) {
                origin = footing;
                clearTarget = obstruct;
                miningClear = false;
                mode = Mode.CLEAR_BLOCK;
                stepDeadline = now + 80;
                stepsDone++;
                return true;
            }
        }
        return false;
    }

    Controls step(Observation player) {
        if (mode == Mode.IDLE) {
            return null;
        }
        if (player.inWater() || player.inLava()) {
            reset();
            return null;
        }
        observe(player);
        return switch (mode) {
            case STEP_WALK -> stepWalk(player);
            case STEP_DOWN -> stepDown(player);
            case CLEAR_BLOCK -> stepClear(player);
            case IDLE -> null;
        };
    }

    private Controls stepWalk(Observation player) {
        int now = player.tick();
        if (player.onGround() && Pos.feet(player).equals(stepTarget)
                && Math.abs(player.y() - stepTarget.y()) < 0.25 && stepTarget.distance(player) < 0.35) {
            progressed = true;
            reset();
            return null;
        }
        if (now > stepDeadline || origin.distance(player) > 2.4) {
            failedSteps.put(stepTarget, now + 300);
            reset();
            return null;
        }
        int dy = stepTarget.y() - origin.y();
        float yaw = Pos.aim(player, stepTarget.x() + 0.5, stepTarget.y(), stepTarget.z() + 0.5).yaw();
        if (!player.onGround()) {
            return Controls.look(yaw, dy > 0 ? 15 : 42).move(stepTarget.distance(player) > 0.25, false);
        }
        if (dy == 0) {
            return Controls.look(yaw, 42).move(true, false).sneaking();
        }
        if (Math.cos(Math.toRadians(player.yaw() - yaw)) < 0.98) {
            return Controls.look(yaw, 18).sneaking();
        }
        return Controls.look(yaw, 18).move(true, true);
    }

    private Controls stepDown(Observation player) {
        int now = player.tick();
        if (player.onGround() && Pos.feet(player).equals(stepTarget)
                && Math.abs(player.y() - stepTarget.y()) < 0.25) {
            progressed = true;
            reset();
            return null;
        }
        if (now > stepDeadline || origin.distance(player) > 2.5 || player.y() < stepTarget.y() - 0.5) {
            failedSteps.put(stepTarget, now + 300);
            reset();
            return null;
        }
        float stepYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        if (!player.onGround()) {
            double along = (player.x() - (stepTarget.x() + 0.5)) * dx
                    + (player.z() - (stepTarget.z() + 0.5)) * dz;
            if (along >= -0.25) {
                return Controls.look(stepYaw, 55).retreat();
            }
            return Controls.look(stepYaw, 55);
        }
        float yaw = Pos.aim(player, stepTarget.x() + 0.5, stepTarget.y(), stepTarget.z() + 0.5).yaw();
        double cross = Math.abs((player.x() - (origin.x() + 0.5)) * dz
                - (player.z() - (origin.z() + 0.5)) * dx);
        double progress = (player.x() - (origin.x() + 0.5)) * dx
                + (player.z() - (origin.z() + 0.5)) * dz;
        if (!launchReady) {
            if (cross > 0.20 || progress > 0.72) {
                return Pos.aim(player, origin.x() + 0.5 + dx * 0.55, origin.y(),
                        origin.z() + 0.5 + dz * 0.55).move(true, false).sneaking();
            }
            if (progress < 0.50) {
                return Controls.look(yaw, 55).move(true, false).sneaking();
            }
            launchReady = true;
        }
        if (Math.cos(Math.toRadians(player.yaw() - yaw)) < 0.985 || Math.abs(player.pitch() - 55) > 8) {
            return Controls.look(yaw, 55).sneaking();
        }
        return Controls.look(yaw, 55).move(true, false);
    }

    private Controls stepClear(Observation player) {
        int now = player.tick();
        if (now > stepDeadline || !player.onGround() || origin.distance(player) > 1.8) {
            failedSteps.put(clearTarget, now + 300);
            reset();
            return null;
        }
        if (!safeToMine(player, clearTarget, now)) {
            failedSteps.put(clearTarget, now + 300);
            reset();
            return null;
        }
        var aim = clearTarget.aim(player).sneaking();
        var hit = player.view().crosshair();
        if (clearTarget.matches(hit)) {
            if (!clearableBlock(hit.block())) {
                failedSteps.put(clearTarget, now + 300);
                reset();
                return null;
            }
            miningClear = true;
            return Mining.breakBlock(player).sneaking();
        }
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        if (miningClear) {
            solids.remove(clearTarget);
            solidUntil.remove(clearTarget);
            clearsDone++;
            progressed = true;
            reset();
            return null;
        }
        failedSteps.put(clearTarget, now + 300);
        reset();
        return null;
    }

    private Pos planRouteStep(Pos start, Pos deposit, double bestDist, int now) {
        record Node(Pos at, Pos first, int depth) {}
        var queue = new ArrayDeque<Node>();
        var visited = new HashSet<Pos>();
        queue.add(new Node(start, null, 0));
        visited.add(start);

        double refDist = Math.min(dist3d(start, deposit), bestDist);
        Pos bestFirst = null;
        double bestScore = Double.POSITIVE_INFINITY;

        while (!queue.isEmpty() && visited.size() < 64) {
            Node cur = queue.remove();
            if (cur.first != null) {
                double d3 = dist3d(cur.at, deposit);
                boolean inReach = d3 < 4.05;
                boolean closer = d3 < refDist - 0.45;
                boolean stepLower = cur.at.y() < start.y() && deposit.y() < start.y() - 1
                        && d3 <= refDist + 0.5;
                if (inReach || closer || stepLower) {
                    double lavaPen = adjacentLava(cur.at.offset(0, -1, 0), now) ? 0.6 : 0.0;
                    double score = (inReach ? -10.0 : 0.0) + d3 + cur.depth * 0.35 + lavaPen;
                    if (score < bestScore) {
                        bestScore = score;
                        bestFirst = cur.first;
                    }
                }
            }
            if (cur.depth >= 7) {
                continue;
            }
            for (int[] dir : CARDINALS) {
                for (int dy : new int[]{0, -1, 1}) {
                    Pos nb = cur.at.offset(dir[0], dy, dir[1]);
                    if (visited.contains(nb) || failedSteps.getOrDefault(nb, 0) > now) {
                        continue;
                    }
                    if (!canTransition(cur.at, nb, dir[0], dy, dir[1], now)) {
                        continue;
                    }
                    visited.add(nb);
                    queue.add(new Node(nb, cur.first == null ? nb : cur.first, cur.depth + 1));
                }
            }
        }
        return bestFirst;
    }

    private boolean canTransition(Pos from, Pos to, int sdx, int dy, int sdz, int now) {
        Pos floor = to.offset(0, -1, 0);
        if (dryFloor.getOrDefault(floor, 0) <= now || lava.getOrDefault(floor, 0) > now) {
            return false;
        }
        if (!clearBody(to, now)) {
            return false;
        }
        if (dy < 0) {
            Pos passFoot = from.offset(sdx, 0, sdz);
            Pos passHead = from.offset(sdx, 1, sdz);
            return !isSolid(passFoot, now) && !isSolid(passHead, now)
                    && lava.getOrDefault(passFoot, 0) <= now && lava.getOrDefault(passHead, 0) <= now;
        }
        if (dy > 0) {
            Pos ceil = from.offset(0, 2, 0);
            return !isSolid(ceil, now) && lava.getOrDefault(ceil, 0) <= now && !adjacentLava(from, now);
        }
        return true;
    }

    private Pos findClearableBlocker(Observation player, Pos footing, Pos deposit, int now) {
        double dirX = deposit.x() - footing.x();
        double dirZ = deposit.z() - footing.z();
        double len = Math.hypot(dirX, dirZ);
        if (len < 0.01) {
            return null;
        }
        Pos best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (int[] dir : CARDINALS) {
            double dot = (dir[0] * dirX + dir[1] * dirZ) / len;
            if (dot < 0.1) {
                continue;
            }
            for (int dy : new int[]{1, 0}) {
                Pos cand = footing.offset(dir[0], dy, dir[1]);
                if (!isSolid(cand, now) || failedSteps.getOrDefault(cand, 0) > now) {
                    continue;
                }
                if (!safeToMine(player, cand, now)) {
                    continue;
                }
                double reach = Math.hypot(cand.distance(player), cand.y() + 0.5 - player.eyeY());
                if (reach > 3.9) {
                    continue;
                }
                double score = -dot * 3.0 + reach * 0.5 + (dy == 0 ? 0.2 : 0.0);
                if (score < bestScore) {
                    bestScore = score;
                    best = cand;
                }
            }
        }
        return best;
    }

    boolean safeToMine(Observation player, Pos pos) {
        observe(player);
        return safeToMine(player, pos, player.tick());
    }

    private boolean safeToMine(Observation player, Pos pos, int now) {
        String name = solids.get(pos);
        if (name == null || !clearableBlock(name)) {
            return false;
        }
        if (pos.y() < player.y() && Math.abs(pos.x() + 0.5 - player.x()) < 0.82
                && Math.abs(pos.z() + 0.5 - player.z()) < 0.82) {
            return false;
        }
        Pos above = pos.offset(0, 1, 0);
        if (lava.getOrDefault(above, 0) > now || water.getOrDefault(above, 0) > now
                || falling.getOrDefault(above, 0) > now) {
            return false;
        }
        for (int[] dir : CARDINALS) {
            Pos nb = pos.offset(dir[0], 0, dir[1]);
            if (lava.getOrDefault(nb, 0) > now || water.getOrDefault(nb, 0) > now) {
                return false;
            }
        }
        return lava.getOrDefault(pos.offset(0, -1, 0), 0) <= now;
    }

    private boolean clearBody(Pos pos, int now) {
        Pos head = pos.offset(0, 1, 0);
        return !isSolid(pos, now) && !isSolid(head, now)
                && lava.getOrDefault(pos, 0) <= now && lava.getOrDefault(head, 0) <= now
                && water.getOrDefault(pos, 0) <= now && water.getOrDefault(head, 0) <= now;
    }

    private boolean isSolid(Pos pos, int now) {
        return solidUntil.getOrDefault(pos, 0) > now;
    }

    private boolean adjacentLava(Pos pos, int now) {
        if (lava.getOrDefault(pos, 0) > now) {
            return true;
        }
        for (int[] dir : CARDINALS) {
            if (lava.getOrDefault(pos.offset(dir[0], 0, dir[1]), 0) > now) {
                return true;
            }
        }
        return false;
    }

    private Pos supportingFoot(Observation player, Pos feet, int now) {
        if (dryFloor.getOrDefault(feet.offset(0, -1, 0), 0) > now) {
            return feet;
        }
        Pos best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var entry : dryFloor.entrySet()) {
            if (entry.getValue() <= now) {
                continue;
            }
            Pos floor = entry.getKey();
            if (floor.y() != feet.y() - 1) {
                continue;
            }
            if (Math.abs(floor.x() + 0.5 - player.x()) <= 0.81 && Math.abs(floor.z() + 0.5 - player.z()) <= 0.81) {
                Pos stand = floor.offset(0, 1, 0);
                double d = stand.distance(player);
                if (d < nearest) {
                    nearest = d;
                    best = stand;
                }
            }
        }
        return best != null ? best : feet;
    }

    private static double dist3d(Pos stand, Pos target) {
        double dx = target.x() - stand.x();
        double dz = target.z() - stand.z();
        double dy = (target.y() + 0.5) - (stand.y() + 1.62);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static boolean safeFloor(String block) {
        return Navigator.dryGround(block) && !block.endsWith("_leaves")
                && !block.equals("minecraft:bedrock");
    }

    private static boolean clearableBlock(String block) {
        return Navigator.dryGround(block)
                && !block.equals("minecraft:bedrock")
                && !block.equals("minecraft:obsidian")
                && !block.equals("minecraft:crying_obsidian");
    }
}
