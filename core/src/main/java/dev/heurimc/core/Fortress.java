package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

final class Fortress {
    private static final String ROD = "minecraft:blaze_rod";
    private static final int SEARCH_Y = 65;
    private static final int RESERVE = 4;
    private static final int KEEP_PLANKS = 8;
    private static final int PICK_RESERVE = 12;
    private static final int DECK_MEMORY = 24000;
    private static final int[][] STEPS = {{1, 0}, {0, 1}, {0, -1}, {-1, 0}};
    private static final int[] SPIRAL = {0, 1, 3, 2};

    private enum Kind { BRICKS, SPAWNER, BLAZE, DROP }

    private record Region(Kind kind, int x, int y, int z) {}

    private record Goal(Kind kind, Pos at, int until) {
        Region region() {
            if (kind == Kind.DROP) {
                return new Region(kind, at.x() >> 1, at.y() >> 1, at.z() >> 1);
            }
            int y = kind == Kind.BRICKS ? 0 : at.y() >> 3;
            return new Region(kind, at.x() >> 3, y, at.z() >> 3);
        }

        int level() {
            return at.y() + (kind == Kind.BRICKS ? 1 : 0);
        }
    }

    private final Combat combat;
    private final Navigator navigator = new Navigator();
    private final Map<Region, Goal> leads = new LinkedHashMap<>();
    private final Map<Region, Integer> ignored = new HashMap<>();
    private final Map<Region, Integer> sightings = new HashMap<>();
    private final Map<Pos, Integer> hazards = new HashMap<>();
    private final Map<Pos, Integer> surfaces = new HashMap<>();
    private final Map<Pos, Integer> occupied = new HashMap<>();
    private final Map<Pos, Integer> mined = new HashMap<>();
    private final Map<Pos, Integer> recent = new HashMap<>();
    private final Map<Pos, Integer> blockedSteps = new HashMap<>();
    private final Map<Pos, Integer> deck = new HashMap<>();
    private final Map<Pos, Integer> built = new HashMap<>();
    private final ArrayDeque<Pos> walkway = new ArrayDeque<>();
    private int routeAfter;

    private Goal goal;
    private int rods;
    private int cleanup;
    private int survey;
    private int scan;
    private int progress;
    private double best;

    private int heading;
    private int primaryDir;
    private int legStart;
    private int legTarget = 430;
    private int legCount;
    private int stuckSwaps;
    private int detourStart;
    private int maxAxis = Integer.MIN_VALUE;
    private int axisProgressTick;
    private int walkUntil;
    private int lastGround;
    private int pickUses;
    private int handMiningTick;
    private int plantHits;
    private int side = 1;
    private Passage passage;
    private Pos next;
    private Pos safe;
    private int recoverUntil;

    private Pillar pillar;
    private Shaft shaft;
    private int heightUntil;
    private Pos heightStart;
    private int heightAfter;
    private int roofCheck;
    private boolean gravelLift;
    private int descendAfter;
    private int jumpUntil;
    private int bricksCooldown;
    private Pos lastProgress;
    private int climbAfter;
    private int lastBlaze;
    private int eyesDownUntil;
    private int exposedUntil;
    private int inspectAfter;
    private int pauseUntil;
    private int placedUntil;
    private Pos pendingFloor;
    private int confirmBy;
    private int placementAttempts;
    private Pos bank;
    private int bankUntil;
    private Pos lastDeck;
    private Pos lastStep;
    private Pos previousStep;
    private int reversals;
    private int detourUntil;
    private Pos strandedAt;
    private int strandedCount;

    Fortress(Combat combat) {
        this.combat = combat;
    }

    void observe(Observation player) {
        int now = player.tick();
        pickUses = Mining.pickUses(player);
        if (now > confirmBy) {
            pendingFloor = null;
        }
        if (player.inLava()) {
            // FireEscape can take over the entire recovery before step runs again.
            shaft = null;
            pillar = null;
            passage = null;
            walkUntil = 0;
            recoverUntil = 0;
            jumpUntil = 0;
            descendAfter = now + 320;
            navigator.reset();
        }
        if (player.count(ROD) != rods) {
            leads.keySet().removeIf(region -> region.kind() == Kind.DROP);
            ignored.keySet().removeIf(region -> region.kind() == Kind.DROP);
            rods = player.count(ROD);
        }
        if (now >= cleanup) {
            leads.values().removeIf(mark -> mark.until() <= now);
            ignored.values().removeIf(until -> until <= now);
            sightings.values().removeIf(until -> until <= now);
            hazards.values().removeIf(until -> until <= now);
            surfaces.values().removeIf(until -> until <= now);
            occupied.values().removeIf(until -> until <= now);
            mined.values().removeIf(until -> until <= now);
            recent.values().removeIf(until -> until <= now);
            blockedSteps.values().removeIf(until -> until <= now);
            deck.values().removeIf(seen -> now - seen >= DECK_MEMORY);
            built.values().removeIf(until -> until <= now);
            cleanup = now + 20;
        }
        for (var face : player.view().blocks()) {
            see(face, now);
        }
        if (player.view().crosshair() != null) {
            see(player.view().crosshair(), now);
        }
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:enderman") && entity.distance(player) < 7) {
                eyesDownUntil = now + 35;
            }
            if ((entity.type().equals("minecraft:blaze") || entity.type().equals("minecraft:small_fireball"))
                    && entity.distance(player) < 20) {
                exposedUntil = now + 180;
            }
            if (entity.type().equals("minecraft:piglin_brute") && entity.distance(player) < 16) {
                Pos brute = new Pos((int) Math.floor(entity.hitX()), (int) Math.floor(entity.hitY()),
                        (int) Math.floor(entity.hitZ()));
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        hazards.put(brute.offset(dx, 0, dz), now + 1200);
                    }
                }
            }
            remember(entity, now);
        }
        if (player.onGround() && !player.inLava()) {
            var here = Pos.feet(player);
            boolean settled = now == lastGround + 1 || firm(player, here);
            lastGround = now;
            // Hand control back at each confirmed landing, including on long runs of flat ground.
            if (settled && walkUntil != 0 && here.equals(next) && here.distance(player) < 0.34) {
                safe = here;
                walkUntil = 0;
            }
            if (deck.containsKey(here.offset(0, -1, 0))) {
                lastDeck = here;
            }
            if (settled && Math.abs(here.x() + 0.5 - player.x()) < 0.2 && Math.abs(here.z() + 0.5 - player.z()) < 0.2) {
                surfaces.put(here, now + 120);
            }
        }
    }

    boolean firm(Observation player, Pos feet) {
        return surfaces.getOrDefault(feet, 0) > player.tick() + 60
                && !hazards.containsKey(feet.offset(0, -1, 0));
    }

    void mining(BlockFace hit, int now) {
        Pos at = Pos.of(hit);
        surfaces.remove(at.offset(0, 1, 0));
        occupied.remove(at);
        deck.remove(at);
        if (Navigator.dryGround(hit.block())) {
            mined.put(at, now + 160);
        }
    }

    boolean minedGap(Observation player, Pos next) {
        if (mined.isEmpty()) {
            return false;
        }
        boolean removed = false;
        for (int dy = 0; dy >= -2; dy--) {
            Pos floor = next.offset(0, dy, 0);
            if (firm(player, floor.offset(0, 1, 0))) {
                return false;
            }
            removed |= mined.getOrDefault(floor, 0) > player.tick();
        }
        return removed;
    }

    boolean landingBelow(Observation player) {
        var column = Pos.feet(player);
        for (int dy = 0; dy <= 3; dy++) {
            if (firm(player, column.offset(0, -dy, 0))) {
                return true;
            }
        }
        return walkUntil > player.tick() && next != null && next.distance(player) < 1.4
                && next.y() <= player.y() && supported(player, next);
    }

    void backtrack(Observation player, Pos footing) {
        if (next != null && !next.equals(footing)) {
            blockedSteps.put(next, player.tick() + 420);
        }
        safe = footing;
        passage = null;
        walkUntil = 0;
        recoverUntil = player.tick() + 18;
        survey = player.tick();
        navigator.reset();
    }

    private void see(BlockFace face, int now) {
        remember(face, now);
        Pos pos = Pos.of(face);
        String block = face.block();
        if (!Mining.vegetation(block) && !Mining.liquid(block)) {
            occupied.put(pos, now + 120);
        }
        Pos feet = pos.offset(0, 1, 0);
        if (!Navigator.dryGround(block) || Mining.falling(block)) {
            surfaces.remove(feet);
        } else if (face.face().equals("up")) {
            mined.remove(pos);
            surfaces.put(feet, now + 120);
            if (pos.equals(pendingFloor)) {
                built.put(pos, now + DECK_MEMORY);
                pendingFloor = null;
            }
        }
    }

    private void remember(BlockFace face, int now) {
        String block = face.block();
        Pos at = Pos.of(face);
        if (Mining.liquid(block)
                || block.equals("minecraft:nether_portal")
                || block.equals("minecraft:magma_block")
                || block.equals("minecraft:fire") || block.equals("minecraft:soul_fire")) {
            // A plug on one face of a lava pocket does not make its other walls safe to cut.
            hazards.put(at, now + (block.equals("minecraft:lava") ? 280 : 40));
        } else {
            hazards.remove(at);
        }
        boolean cage = block.equals("minecraft:spawner");
        if (!cage && !bricks(block)) {
            return;
        }
        if (face.face().equals("up") && (block.equals("minecraft:nether_bricks")
                || block.equals("minecraft:nether_brick_stairs"))) {
            deck.put(at, now);
        }
        boolean top = deck.containsKey(at);
        var mark = new Goal(cage ? Kind.SPAWNER : Kind.BRICKS, at, now + (cage || top ? DECK_MEMORY : 6000));
        var old = leads.get(mark.region());
        // Until a top is visible, follow the upper wall instead of the first part of a support column.
        boolean higherWall = old != null && !top && !deck.containsKey(old.at()) && !cage
                && at.y() > old.at().y() && !face.face().equals("down");
        if (old != null && old.until() > now && !higherWall && (cage || old.at().equals(at) || !top
                || width(old.at()) >= width(at))) {
            mark = new Goal(old.kind(), old.at(), Math.max(old.until(), mark.until()));
        } else if (old != null && top && !deck.containsKey(old.at())) {
            ignored.remove(mark.region());
        }
        leads.put(mark.region(), mark);
    }

    private void remember(SeenEntity entity, int now) {
        boolean drop = ROD.equals(entity.item());
        if (!drop && !entity.type().equals("minecraft:blaze")) {
            return;
        }
        var at = new Pos((int) Math.floor(entity.hitX()), (int) Math.floor(entity.hitY()),
                (int) Math.floor(entity.hitZ()));
        lastBlaze = now;
        var area = new Region(Kind.BRICKS, at.x() >> 3, 0, at.z() >> 3);
        sightings.put(area, now + DECK_MEMORY);
        ignored.computeIfPresent(area, (key, until) -> Math.min(until, now + 3000));
        var mark = new Goal(drop ? Kind.DROP : Kind.BLAZE, at, now + (drop ? 480 : 180));
        leads.put(mark.region(), mark);
    }

    private static boolean bricks(String block) {
        return block.equals("minecraft:nether_bricks") || block.startsWith("minecraft:nether_brick_");
    }

    private int width(Pos at) {
        if (!deck.containsKey(at)) {
            return 0;
        }
        int width = 1;
        for (int i = 0; i < STEPS.length; i++) {
            if (deck.containsKey(offset(at, i, 1))) {
                width++;
            }
        }
        return width;
    }

    boolean moving(Observation player) {
        return passage != null || walkUntil != 0 || pillar != null || shaft != null || navigator.gap() != null
                || player.tick() < recoverUntil || player.inLava() || !player.onGround();
    }

    boolean close(Observation player, boolean hunt) {
        int now = player.tick();
        return moving(player) || hunt && leads.values().stream()
                .anyMatch(mark -> mark.until() > now && ignored.getOrDefault(mark.region(), 0) <= now);
    }

    boolean scouting(Observation player) {
        if (moving(player)) {
            return false;
        }
        int now = player.tick();
        return leads.values().stream().noneMatch(mark -> mark.until() > now
                && ignored.getOrDefault(mark.region(), 0) <= now
                && (mark.kind() != Kind.BRICKS || mark.at().distance(player) < 18));
    }

    Controls step(Observation player, boolean hunt) {
        int now = player.tick();
        Pos here = Pos.feet(player);

        if (player.inLava() || player.inWater()) {
            passage = null;
            walkUntil = 0;
            pillar = null;
            shaft = null;
            recoverUntil = 0;
            jumpUntil = 0;
            navigator.reset();
            float yaw = safe != null && safe.distance(player) > 0.5 ? safe.aim(player).yaw() : 90;
            if (player.horizontalCollision()) {
                yaw = side > 0 ? 0 : 180;
            }
            return Controls.look(yaw, -25).move(true, true);
        }
        if (pillar != null || shaft != null) {
            return vertical(player);
        }
        if (walkUntil != 0) {
            var action = walk(player);
            if (action != null) {
                return action;
            }
        }
        if (!player.onGround()) {
            // A stance change can briefly clear onGround without changing the position.
            if (passage != null && safe != null && Math.abs(player.y() - safe.y()) < 0.06
                    && safe.distance(player) < 1.6) {
                // Sneaking holds a climber on the vine even when their feet touch the floor.
                if (now - lastGround > 4) {
                    var hit = player.view().crosshair();
                    if (safe.matches(hit) && hit.block().startsWith("minecraft:twisting_vines")
                            && safe.distance(player) < 0.4 && player.view().targeted() == null) {
                        return player.still().mine();
                    }
                    passage = null;
                    return player.still();
                }
                return player.still().sneaking();
            }
            passage = null;
            recoverUntil = 0;
            if (hunt && goal != null && safe != null && now < jumpUntil && player.y() >= safe.y()) {
                return approach(player);
            }
            return player.still();
        }
        if (now < recoverUntil && safe != null && here.y() == safe.y()
                && safe.distance(player) > 0.22 && safe.distance(player) < 1.4) {
            return safe.aim(player).move(true, false).sneaking();
        }
        recoverUntil = 0;
        if (passage != null) {
            return cross(player);
        }
        if (navigator.gap() == null) {
            // A landing near a tile boundary can leave the last centered support on a higher level.
            boolean landed = safe != null && safe.y() != here.y() && firm(player, here) && supported(player, here);
            if (landed || here.distance(player) < 0.48 && (safe == null || surfaces.getOrDefault(here, 0) > now)) {
                safe = here;
            }
        }

        var choice = hunt ? choose(player, here) : null;
        if (goalChanged(choice)) {
            walkway.clear();
            routeAfter = now;
            best = Double.POSITIVE_INFINITY;
            progress = now;
            jumpUntil = 0;
            navigator.reset();
        }
        goal = choice;
        if (goal != null) {
            if (player.health() < 12 && now >= pauseUntil + 300 && player.food() >= 18
                    && navigator.gap() == null && firm(player, here)) {
                pauseUntil = now + 170;
                navigator.reset();
            }
            if (now < pauseUntil && player.health() < 17 && player.food() >= 18 && !player.burning()) {
                progress = now;
                return player.still().sneaking();
            }
            return pursue(player, here);
        }

        if (now >= roofCheck && now >= heightAfter && blocks(player) <= RESERVE + 1
                && pickUses > PICK_RESERVE && player.count("minecraft:gravel") > 0
                && player.health() >= 14 && now >= exposedUntil && !player.burning() && !Combat.immediateThreat(player)
                && firm(player, here) && here.distance(player) < 0.35 && !unsafe(here)) {
            if (player.pitch() > -80) {
                return player.still().pitch(-90).sneaking();
            }
            roofCheck = now + 120;
            var roof = player.view().crosshair();
            // Gravel is safe on a confirmed column, never as a horizontal extension.
            if (roof != null && roof.face().equals("down") && roof.block().equals("minecraft:netherrack")
                    && roof.x() == here.x() && roof.z() == here.z() && roof.y() >= here.y() + 3
                    && roof.y() <= here.y() + 5 && !nearHazard(Pos.of(roof))) {
                heightStart = here;
                heightUntil = now + 110;
                pillar = new Pillar();
                gravelLift = true;
                return vertical(player);
            }
        }
        if (lastProgress == null || lastProgress.distance(player) > 3.8 || lastProgress.y() != here.y()) {
            lastProgress = here;
            climbAfter = now + 480;
        }
        if (now >= climbAfter && here.y() - player.y() > 0.07) {
            var rise = adjust(player, 1, RESERVE);
            if (rise != null) {
                climbAfter = now + 300;
                return rise;
            }
        }
        if (now >= survey) {
            return survey(player);
        }
        return search(player, here);
    }

    private boolean goalChanged(Goal choice) {
        if (choice == null || goal == null) {
            return choice != goal;
        }
        return !choice.region().equals(goal.region());
    }

    private static Pos offset(Pos at, int direction, int distance) {
        int[] d = STEPS[direction];
        return at.offset(d[0] * distance, 0, d[1] * distance);
    }

    private boolean blocked(Pos pos, int now) {
        return occupied.getOrDefault(pos, 0) > now;
    }

    private boolean supported(Observation player, Pos feet) {
        int now = player.tick();
        return surfaces.getOrDefault(feet, 0) > now && !unsafe(feet)
                && !blocked(feet, now) && !blocked(feet.offset(0, 1, 0), now);
    }

    private Pos landing(Observation player, Pos column) {
        int now = player.tick();
        for (int dy = 1; dy >= -1; dy--) {
            Pos feet = column.offset(0, dy, 0);
            if (surfaces.getOrDefault(feet, 0) > now) {
                if (unsafe(feet) || blocked(feet, now) || blocked(feet.offset(0, 1, 0), now)) {
                    return null;
                }
                if (dy == 1 && blocked(Pos.feet(player).offset(0, 2, 0), now)) {
                    return null;
                }
                return feet;
            }
        }
        if (goal == null && (stuckSwaps > 0 || player.count(Mining::filler) <= RESERVE + 4)
                && player.health() >= 14 && !player.burning() && !Combat.immediateThreat(player)) {
            for (int depth = 2; depth <= 3; depth++) {
                Pos feet = column.offset(0, -depth, 0);
                if (!firm(player, feet) || !supported(player, feet) || !clearAbove(feet, depth, now)) {
                    continue;
                }
                for (int i = 0; i < STEPS.length; i++) {
                    if (supported(player, offset(feet, i, 1))) {
                        return feet;
                    }
                }
            }
        }
        return null;
    }

    boolean steppingDown(Observation player, Pos column) {
        if (next == null || walkUntil <= player.tick() || goal != null) {
            return false;
        }
        int depth = column.y() - next.y();
        return depth >= 2 && depth <= 3 && next.equals(column.offset(0, -depth, 0))
                && firm(player, next) && supported(player, next) && clearAbove(next, depth, player.tick());
    }

    private Controls search(Observation player, Pos here) {
        return search(player, here, null, SEARCH_Y);
    }

    boolean needsBoards(Observation player) {
        var here = Pos.feet(player);
        return player.count(Mining::filler) <= RESERVE + 1 && player.count(Crafting::planks) <= 16
                && GatherWood.logs(player) > 0 && here.distance(player) < 0.32
                && firm(player, here) && !unsafe(here);
    }

    private Pos cornerBank(Observation player, Pos here) {
        int now = player.tick();
        boolean isolated = true;
        for (int[] side : STEPS) {
            if (landing(player, here.offset(side[0], 0, side[1])) != null) {
                isolated = false;
                break;
            }
        }
        if (!isolated && player.count(Mining::filler) > RESERVE) {
            return null;
        }
        for (int[] side : STEPS) {
            Pos gap = here.offset(side[0], 0, side[1]);
            if (unsafe(gap) || blocked(gap, now) || blocked(gap.offset(0, 1, 0), now)
                    || blockedSteps.getOrDefault(gap, 0) > now || landing(player, gap) != null
                    || !canBridge(player, here.offset(0, -1, 0), gap.offset(0, -1, 0))) {
                continue;
            }
            Pos far = landing(player, gap.offset(side[0], 0, side[1]));
            if (freshBank(far, now)) {
                return gap;
            }
            for (int sign = -1; sign <= 1; sign += 2) {
                Pos bank = landing(player, gap.offset(sign * side[1], 0, sign * side[0]));
                if (freshBank(bank, now)) {
                    return gap;
                }
            }
        }
        return null;
    }

    private boolean freshBank(Pos at, int now) {
        return at != null && blockedSteps.getOrDefault(at, 0) <= now && recent.getOrDefault(at, 0) <= now
                && !built.containsKey(at.offset(0, -1, 0));
    }

    private Pos nearbyBank(Observation player, Pos here) {
        boolean bridge = built.containsKey(here.offset(0, -1, 0));
        Pos aheadColumn = offset(here, primaryDir, 1);
        if (!bridge && !blocked(aheadColumn, player.tick()) && !blocked(aheadColumn.offset(0, 1, 0), player.tick())) {
            bank = null;
            return null;
        }
        if (bank != null && player.tick() < bankUntil && bank.distance(player) > 1.5 && !unsafe(bank)) {
            return bank;
        }
        bank = null;
        double best = bridge ? 24 : 12;
        for (var entry : surfaces.entrySet()) {
            Pos at = entry.getKey();
            int ahead = (at.x() - here.x()) * STEPS[primaryDir][0] + (at.z() - here.z()) * STEPS[primaryDir][1];
            int dy = Math.abs(at.y() - here.y());
            if (ahead < 1 || dy > 2 || entry.getValue() <= player.tick()
                    || built.containsKey(at.offset(0, -1, 0)) || recent.containsKey(at)) {
                continue;
            }
            double score = at.distance(player) + dy * 3 - ahead * 0.35;
            if (score < best && supported(player, at)) {
                best = score;
                bank = at;
            }
        }
        bankUntil = player.tick() + 850;
        return bank;
    }

    private static int axis(Pos here, int direction) {
        return here.x() * STEPS[direction][0] + here.z() * STEPS[direction][1];
    }

    private void turn(Pos here, int direction, int now) {
        primaryDir = direction;
        detourStart = maxAxis = axis(here, direction);
        axisProgressTick = now;
        bank = null;
    }

    private void advanceSearch(Pos here, int now) {
        int direction = SPIRAL[legCount % 4];
        int along = axis(here, direction);
        int current = axis(here, primaryDir);
        if (axisProgressTick == 0) {
            legStart = along;
            turn(here, direction, now);
        } else if (primaryDir != direction && current - detourStart >= 32) {
            turn(here, direction, now);
        } else if (current >= maxAxis + 8) {
            maxAxis = current;
            axisProgressTick = now;
            if (primaryDir == direction) {
                stuckSwaps = 0;
            }
        }
        // A sidestep around an obstacle has its own axis and must not replace the whole leg.
        boolean stalled = now - axisProgressTick > (pickUses <= PICK_RESERVE ? 2800 : 1400);
        if (along - legStart >= legTarget || stalled && stuckSwaps >= 3) {
            legCount++;
            turn(here, SPIRAL[legCount % 4], now);
            legStart = maxAxis;
            legTarget = 430 * (1 + legCount / 2);
            stuckSwaps = 0;
        } else if (stalled) {
            stuckSwaps++;
            turn(here, SPIRAL[(legCount + (stuckSwaps % 2 == 1 ? 3 : 1)) % 4], now);
        }
    }

    private Controls search(Observation player, Pos here, Pos target, int targetY) {
        int now = player.tick();
        if (target == null) {
            advanceSearch(here, now);
            if (!here.equals(lastStep)) {
                reversals = here.equals(previousStep) ? reversals + 1 : 0;
                previousStep = lastStep;
                lastStep = here;
                if (reversals >= 3) {
                    detourUntil = now + 120;
                    bank = null;
                    reversals = 0;
                    if (blocks(player) > RESERVE + 4) {
                        var lift = adjust(player, 1, RESERVE);
                        if (lift != null) {
                            return lift;
                        }
                    }
                }
            }
        }
        int bestScore = Integer.MIN_VALUE;
        int direction = heading;
        Pos choice = null;
        boolean walking = false;

        Pos corner = target == null && player.count(Mining::filler) <= RESERVE + 10 ? cornerBank(player, here) : null;
        Pos toward = target != null ? target : corner != null ? corner : nearbyBank(player, here);
        int goalDx = toward != null ? toward.x() - here.x() : STEPS[primaryDir][0];
        int goalDz = toward != null ? toward.z() - here.z() : STEPS[primaryDir][1];
        double goalLen = Math.hypot(goalDx, goalDz);

        for (int i = 0; i < STEPS.length; i++) {
            Pos column = offset(here, i, 1);
            if (unsafe(column)) {
                continue;
            }
            Pos ground = landing(player, column);
            Pos candidate = ground != null ? ground : column;
            // After repeated reversals, reconsider a freshly seen way out along the same level.
            boolean detour = target == null && now < detourUntil && ground != null
                    && ground.y() == here.y() && firm(player, ground) && !ground.equals(previousStep);
            int blockedUntil = blockedSteps.getOrDefault(candidate, 0);
            if (blockedUntil > now && (!detour || blockedUntil - now > 1650)) {
                continue;
            }
            int score = column.equals(corner) ? 150 : i == heading ? 6 : 0;
            if (goalLen > 0.5) {
                double align = (STEPS[i][0] * goalDx + STEPS[i][1] * goalDz) / goalLen;
                score += (int) Math.round(align * 22);
            }
            if (ground != null) {
                score += target == null ? 22 : 16;
                if (target == null && pickUses < 650) {
                    score += 9;
                }
                if (target != null && deck.containsKey(ground.offset(0, -1, 0))) {
                    score += 12;
                }
                if (supported(player, offset(ground, i, 1))) {
                    score += 4;
                }
                if (Math.abs(ground.y() - targetY) < Math.abs(here.y() - targetY)) {
                    score += 2;
                }
            } else if (target == null && (blocked(column, now) || blocked(column.offset(0, 1, 0), now))) {
                score += pickUses <= PICK_RESERVE && i == primaryDir ? 16 : -24;
            }
            int until = recent.getOrDefault(candidate, 0);
            if (detour) {
                score += 60;
            } else if (until > now) {
                score -= 36 + (until - now) / 40;
            }
            if (score > bestScore) {
                bestScore = score;
                direction = i;
                choice = candidate;
                walking = ground != null;
            }
        }

        if (choice == null) {
            for (int i = 0; i < STEPS.length; i++) {
                Pos column = offset(here, i, 1);
                if (hazards.containsKey(column) || hazards.containsKey(column.offset(0, -1, 0))
                        || hazards.containsKey(column.offset(0, 1, 0))) {
                    continue;
                }
                Pos ground = landing(player, column);
                Pos candidate = ground != null ? ground : column;
                if (blockedSteps.getOrDefault(candidate, 0) > now) {
                    continue;
                }
                int until = recent.getOrDefault(candidate, 0);
                int score = (ground != null ? 18 : 0) - (until > now ? 28 + (until - now) / 10 : 0);
                if (score > bestScore) {
                    bestScore = score;
                    direction = i;
                    choice = candidate;
                    walking = ground != null;
                }
            }
        }
        if (choice == null) {
            if (here.equals(strandedAt)) {
                strandedCount++;
            } else {
                strandedAt = here;
                strandedCount = 1;
            }
            if (strandedCount >= 3 && goal != null) {
                ignored.put(goal.region(), now + 3600);
                goal = null;
            }
            if (strandedCount >= 2 && blocks(player) > RESERVE + 1) {
                stuckSwaps = Math.max(stuckSwaps, 1);
            }
            boolean canDropBuilt = built.containsKey(here.offset(0, -1, 0))
                    && (landingBelow(player) || strandedCount >= 3 && !nearHazard(here.offset(0, -1, 0)));
            int pref = canDropBuilt ? -1 : here.y() < targetY ? 1 : -1;
            var escape = adjust(player, pref, RESERVE, canDropBuilt);
            if (escape == null) {
                escape = adjust(player, -pref, RESERVE, canDropBuilt);
            }
            if (escape != null) {
                return escape;
            }
            // Reconsider nearby walls and landings without forgetting failed crossings elsewhere.
            for (int i = 0; i < STEPS.length; i++) {
                Pos column = offset(here, i, 1);
                Pos ground = landing(player, column);
                if (ground != null) {
                    blockedSteps.remove(ground);
                } else if (blocked(column, now) || blocked(column.offset(0, 1, 0), now)
                        || canBridge(player, here.offset(0, -1, 0), column.offset(0, -1, 0))) {
                    blockedSteps.remove(column);
                }
            }
            return survey(player);
        }
        if (!here.equals(strandedAt)) {
            strandedCount = 0;
        }
        boolean tunnel = target == null && !walking && (blocked(choice, now) || blocked(choice.offset(0, 1, 0), now));
        int deltaY = targetY - here.y();
        boolean openAirRise = deltaY > 0 && blocks(player) <= RESERVE + 22
                && !blocked(here.offset(0, 2, 0), now) && !blocked(here.offset(0, 3, 0), now);
        if (corner == null && !openAirRise && (!walking || here.y() > targetY + 12)
                && Math.abs(deltaY) > (tunnel ? 3 : 6)) {
            var action = adjust(player, deltaY, RESERVE);
            if (action != null) {
                return action;
            }
        }
        heading = direction;
        next = choice;
        recent.put(here, now + 3000);
        if (walking) {
            walkUntil = now + 26;
            return walk(player);
        }
        plantHits = 0;
        handMiningTick = 0;
        placementAttempts = 0;
        passage = new Passage();
        passage.start(player, next.x() + 0.5, next.z() + 0.5);
        return cross(player);
    }

    private Controls walk(Observation player) {
        Pos here = Pos.feet(player);
        double distance = next.distance(player);
        if (player.tick() >= walkUntil || !supported(player, next)
                || player.y() < next.y() - 1.1
                || player.onGround() && player.horizontalCollision() && next.y() <= here.y()) {
            return failed(player);
        }
        if (!player.onGround() && distance < 0.34) {
            return player.still();
        }
        boolean rise = next.y() > here.y();
        boolean drop = next.y() < here.y() - 1 && goal != null;
        var move = Controls.look(next.aim(player).yaw(), 39)
                .move(true, (rise || drop) && player.onGround());
        if (safe != null && next.y() != safe.y()) {
            if (next.y() < safe.y() && (here.x() != safe.x() || here.z() != safe.z())
                    && !(here.x() == next.x() && here.z() == next.z())) {
                return failed(player);
            }
            return move;
        }
        if (!supported(player, offset(next, heading, 1))) {
            return move.sneaking();
        }
        if (player.food() > 12
                && supported(player, offset(next, heading, 2))
                && supported(player, offset(next, heading, 3))) {
            return move.run();
        }
        return move;
    }

    private Controls failed(Observation player) {
        blockedSteps.put(next, player.tick() + 1800);
        recent.put(next, player.tick() + 650);
        passage = null;
        walkUntil = 0;
        recoverUntil = player.tick() + 24;
        if (player.tick() >= survey - 50) {
            survey = player.tick();
        }
        return player.still().sneaking();
    }

    private Controls cross(Observation player) {
        boolean gap = passage.gap() != null;
        if (gap && player.tick() < placedUntil) {
            return player.still().sneaking();
        }
        if (gap && player.onGround() && safe != null && safe.y() - player.y() > 0.07
                && safe.distance(player) < 0.6 && firm(player, safe) && player.tick() >= heightAfter) {
            // At the edge of soul sand the player's feet overlap a full block placed beside it.
            var lift = adjust(player, 1, RESERVE);
            if (lift != null) {
                passage = null;
                return lift;
            }
        }
        if (gap && goal != null && goal.level() < next.y() - 1 && player.onGround()
                && safe != null && safe.y() == next.y() && next.distance(player) < 0.9) {
            var descent = descendToDeck(player, safe);
            if (descent != null) {
                return descent;
            }
            if (player.tick() >= inspectAfter) {
                inspectAfter = player.tick() + 30;
                return next.aim(player).pitch(83).sneaking();
            }
        }
        if (!unsafe(next)) {
            if (gap && player.onGround() && player.count(Mining::filler) <= RESERVE) {
                var spare = bridgeWithSpare(player, passage.gap());
                if (spare != null) {
                    return spare;
                }
            }
            var action = passage.advance(player, gap && player.count(Mining::filler) <= RESERVE
                    ? bridgeMaterial(player, passage.gap()) : null);
            if (action != null && (gap || passage.gap() == null
                    || canBridge(player, Pos.feet(player).offset(0, -1, 0), passage.gap()))) {
                var hit = player.view().crosshair();
                boolean working = action.attack() || action.hotbar() >= 0 || action.click() != null;
                if (working && hit != null && (next.matches(hit) || next.offset(0, 1, 0).matches(hit))) {
                    boolean plant = Mining.vegetation(hit.block());
                    boolean soft = hit.block().equals("minecraft:soul_sand")
                            || hit.block().equals("minecraft:soul_soil")
                            || hit.block().equals("minecraft:gravel");
                    boolean conserve = pickUses <= PICK_RESERVE && (hit.block().equals("minecraft:netherrack")
                            || soft || Mining.wartBlock(hit.block()) || hit.block().equals("minecraft:shroomlight"));
                    if (plant || conserve) {
                        if (player.view().targeted() != null || nearHazard(Pos.of(hit))
                                || plant && ++plantHits > 8) {
                            return failed(player);
                        }
                        var hand = soft ? player.find(item -> item.endsWith("_shovel")) : null;
                        if (hand == null) {
                            hand = player.find(Mining::filler);
                        }
                        if (hand == null) {
                            hand = player.find(item -> !item.endsWith("_pickaxe") && !item.endsWith("_sword")
                                    && !item.endsWith("_shovel") && !item.endsWith("_axe") && !item.endsWith("_hoe"));
                        }
                        if (hand == null) {
                            return failed(player);
                        }
                        if (conserve && handMiningTick >= 0) {
                            handMiningTick = player.tick();
                        }
                        var equip = Mining.equip(player, hand);
                        return equip != null ? equip.sneaking() : player.still().mine().sneaking();
                    }
                }
                if (allowed(player, action)) {
                    return action;
                }
            }
        }
        if (!passage.crossed(player)) {
            // A scan can interrupt a long bare-hand break just before the passage times out.
            if (!gap && handMiningTick > 0 && player.tick() - handMiningTick <= 8
                    && player.onGround() && !unsafe(next) && Pos.feet(player).equals(safe)) {
                handMiningTick = -1;
                passage.start(player, next.x() + 0.5, next.z() + 0.5);
                return player.still().sneaking();
            }
            return failed(player);
        }
        safe = Pos.feet(player);
        passage = null;
        return player.still().sneaking();
    }

    private Controls bridgeWithSpare(Observation player, Pos floor) {
        var hit = player.view().crosshair();
        var extra = bridgeMaterial(player, floor);
        if (extra == null || hit == null || hit.y() != floor.y()
                || !floor.equals(Pos.adjacent(hit)) || !Navigator.dryGround(hit.block())) {
            return null;
        }
        var equip = Mining.equip(player, extra);
        if (equip != null) {
            return equip.sneaking();
        }
        var place = player.still().interact().sneaking();
        if (!allowed(player, place) || ++placementAttempts > 3) {
            return failed(player);
        }
        placedUntil = player.tick() + 5;
        return place;
    }

    private static boolean extraBlock(String item) {
        return Mining.wartBlock(item) || item.equals("minecraft:soul_soil") || item.equals("minecraft:shroomlight");
    }

    private static Observation.Stack spare(Observation player) {
        var extra = player.find(Fortress::extraBlock);
        return extra != null || player.count(Crafting::planks) <= KEEP_PLANKS ? extra : player.find(Crafting::planks);
    }

    private static int blocks(Observation player) {
        return player.count(item -> Mining.filler(item) || extraBlock(item))
                + Math.max(0, player.count(Crafting::planks) - KEEP_PLANKS);
    }

    private Observation.Stack bridgeMaterial(Observation player, Pos floor) {
        var spare = spare(player);
        if (spare == null && player.count(Mining::filler) == 0 && canSpendReserve(player, floor)) {
            return player.find(Crafting::planks);
        }
        return spare;
    }

    private boolean canSpendReserve(Observation player, Pos floor) {
        if (floor == null || player.tick() < exposedUntil || player.health() < 14 || player.burning()
                || Combat.immediateThreat(player) || blocks(player) == 0 && (player.count(Crafting::planks) <= 4
                || player.count("minecraft:crafting_table") == 0)) {
            return false;
        }
        Pos beyond = floor.offset(0, 1, 0);
        for (int[] side : STEPS) {
            Pos at = landing(player, beyond.offset(side[0], 0, side[1]));
            if (freshBank(at, player.tick()) && firm(player, at) && at.distance(player) > 0.95) {
                return true;
            }
        }
        return false;
    }

    private boolean canBridge(Observation player, Pos from, Pos floor) {
        int dx = floor.x() - from.x();
        int dz = floor.z() - from.z();
        int filler = blocks(player) - RESERVE;
        if (Math.abs(dx) + Math.abs(dz) != 1 || from.y() != floor.y()
                || filler <= 0 && !canSpendReserve(player, floor)) {
            return false;
        }
        Pos feet = floor.offset(0, 1, 0);
        if (unsafe(feet) || nearHazard(floor)) {
            return false;
        }
        // Keep cover on the fortress while blazes are firing. Only fill a gap with a visible far bank.
        if (player.tick() < exposedUntil && lastDeck != null && lastDeck.distance(player) < 12
                && !supported(player, feet.offset(dx, 0, dz))) {
            return false;
        }
        for (int dy = -2; dy <= 2; dy++) {
            if (hazards.containsKey(floor.offset(0, dy, 0))) {
                return false;
            }
        }
        if (landing(player, feet.offset(dz, 0, dx)) != null || landing(player, feet.offset(-dz, 0, -dx)) != null
                || landing(player, feet.offset(dx, 0, dz)) != null
                || goal != null && (goal.kind() == Kind.BRICKS || goal.kind() == Kind.SPAWNER)
                || stuckSwaps >= 1 || filler >= 20 && from.y() >= 38) {
            return true;
        }
        int budget = Math.min(8, filler);
        for (int i = 1; i <= budget; i++) {
            Pos base = floor.offset(dx * i, 0, dz * i);
            Pos step = base.offset(0, 1, 0);
            if (unsafe(step) || nearHazard(base)) {
                return false;
            }
            if (supported(player, step) || blocked(step, player.tick())) {
                return true;
            }
        }
        return false;
    }

    private Controls adjust(Observation player, int delta, int reserve) {
        return adjust(player, delta, reserve, false);
    }

    private Controls adjust(Observation player, int delta, int reserve, boolean allowBuilt) {
        Pos feet = Pos.feet(player);
        boolean blockedHere = delta > 0
                ? nearHazard(feet.offset(0, 1, 0)) || nearHazard(feet.offset(0, 2, 0))
                : unsafe(feet);
        boolean needPick = delta < 0 || blocked(feet.offset(0, 2, 0), player.tick());
        if (player.tick() < heightAfter || blockedHere
                || delta > 0 && goal == null && feet.y() - player.y() <= 0.07 && blocks(player) <= RESERVE + 10
                && !blocked(feet.offset(0, 2, 0), player.tick()) && !blocked(feet.offset(0, 3, 0), player.tick())
                || delta < 0 && (player.tick() < descendAfter || !allowBuilt && built.containsKey(feet.offset(0, -1, 0)))
                || needPick && pickUses <= PICK_RESERVE
                || blocks(player) <= Math.max(reserve, RESERVE)) {
            return null;
        }
        if (delta > 0) {
            gravelLift = false;
            pillar = new Pillar();
        } else if (delta < 0 && Mining.pick(player) != null) {
            shaft = new Shaft();
            shaft.follow(-90);
        } else {
            return null;
        }
        heightStart = feet;
        heightUntil = player.tick() + 110;
        return vertical(player);
    }

    private Controls vertical(Observation player) {
        if (!player.onGround() && (shaft != null || player.y() < heightStart.y() - 0.1)) {
            return player.still();
        }
        boolean changed = player.onGround() && Pos.feet(player).y() != heightStart.y();
        if (!changed && player.tick() < heightUntil) {
            Controls action = null;
            if (pillar != null && !nearHazard(heightStart.offset(0, 2, 0))) {
                var stack = gravelLift ? player.find("minecraft:gravel"::equals)
                        : player.count(Mining::filler) > RESERVE ? player.find(Mining::filler) : spare(player);
                if (stack != null) {
                    action = pillar.rise(player, stack);
                }
            } else if (shaft != null && Mining.pick(player) != null) {
                action = shaft.descend(player, this::exposedShaft);
                if (action == null) {
                    descendAfter = player.tick() + 240;
                }
            }
            if (action != null && allowed(player, action)) {
                return shaft != null ? action.sneaking() : action;
            }
        }
        pillar = null;
        shaft = null;
        heightAfter = player.tick() + (changed ? 5 : 120);
        navigator.reset();
        return player.still().sneaking();
    }

    private boolean exposedShaft(Pos floor) {
        if (nearHazard(floor)) {
            return true;
        }
        // A side stream above either half of the shaft can enter while we face the floor.
        for (int dx = -2; dx <= 2; dx++) {
            int width = 2 - Math.abs(dx);
            for (int dz = -width; dz <= width; dz++) {
                for (int dy = 1; dy <= 3; dy++) {
                    if (hazards.containsKey(floor.offset(dx, dy, dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean nearHazard(Pos at) {
        if (hazards.containsKey(at) || hazards.containsKey(at.offset(0, 1, 0))) {
            return true;
        }
        for (int[] direction : STEPS) {
            if (hazards.containsKey(at.offset(direction[0], 0, direction[1]))) {
                return true;
            }
        }
        return false;
    }

    private boolean unsafe(Pos feet) {
        return hazards.containsKey(feet.offset(0, -1, 0))
                || nearHazard(feet) || nearHazard(feet.offset(0, 1, 0));
    }

    private boolean allowed(Observation player, Controls action) {
        if (!action.attack() && !action.use()) {
            return true;
        }
        var hit = player.view().crosshair();
        if (hit == null || player.view().targeted() != null) {
            return false;
        }
        if (action.use()) {
            Pos at = Pos.adjacent(hit);
            var extra = spare(player);
            boolean material = player.count(Mining::filler) > RESERVE
                    || extra != null && extra.slot() == player.selectedSlot() && blocks(player) > RESERVE
                    || passage != null && at.equals(passage.gap()) && canSpendReserve(player, at)
                    || pillar != null && gravelLift && at.equals(heightStart) && hit.face().equals("up")
                    && Navigator.dryGround(hit.block()) && !Mining.falling(hit.block());
            boolean place = material
                    && !Mining.liquid(hit.block()) && !nearHazard(at)
                    && (pillar != null || passage != null || canBridge(player, Pos.of(hit), at));
            if (place) {
                pendingFloor = at;
                confirmBy = player.tick() + 12;
            }
            return place;
        }
        if (Mining.liquid(hit.block()) || Mining.vegetation(hit.block())
                || hit.block().equals("minecraft:spawner") || bricks(hit.block()) && !entrance(player, hit)
                || hit.y() < player.y() && built.containsKey(Pos.of(hit))
                || nearHazard(Pos.of(hit)) || pickUses <= PICK_RESERVE
                || Mining.pick(player) == null) {
            return false;
        }
        return true;
    }

    private boolean entrance(Observation player, BlockFace hit) {
        if (goal == null || goal.kind() != Kind.SPAWNER || player.tick() - progress < 75
                || Math.abs(goal.level() - player.y()) > 1 || hit.y() < player.y()
                || hit.y() > player.y() + 1) {
            return false;
        }
        Pos here = Pos.feet(player);
        int dx = hit.x() - here.x();
        int dz = hit.z() - here.z();
        return Math.abs(dx) + Math.abs(dz) == 1
                && deck.containsKey(here.offset(2 * dx, -1, 2 * dz))
                && (goal.at().x() - here.x()) * dx + (goal.at().z() - here.z()) * dz > 1;
    }

    private Controls survey(Observation player) {
        int i = scan++ % 24;
        if (scan % 12 == 0) {
            survey = player.tick() + 150;
        }
        float yaw = -90 + i % 12 * 30 + (i >= 12 ? 15 : 0);
        float pitch = i < 12 ? (i % 3 == 0 ? 32 : 0) : (i & 1) == 0 ? -9 : 15;
        if (player.tick() < eyesDownUntil && player.tick() >= exposedUntil) {
            pitch = 52;
        }
        return Controls.look(yaw, pitch).sneaking();
    }

    private boolean clearAbove(Pos feet, int depth, int now) {
        for (int y = 0; y <= depth + 2; y++) {
            Pos at = feet.offset(0, y, 0);
            if (blocked(at, now) || nearHazard(at)) {
                return false;
            }
        }
        return true;
    }

    private Controls descendToDeck(Observation player, Pos here) {
        if (here.distance(player) > 0.85 || blocked(here.offset(0, 2, 0), player.tick())
                || player.health() < 14 || player.burning()) {
            return null;
        }
        // Only leave a ledge for a recently seen, broad brick landing directly beside it.
        int maxDepth = player.health() >= 19 && player.food() >= 18 && !Combat.immediateThreat(player) ? 9 : 6;
        for (int depth = 2; depth <= maxDepth; depth++) {
            for (int i = 0; i < STEPS.length; i++) {
                Pos column = offset(here, i, 1);
                Pos feet = column.offset(0, -depth, 0);
                Pos floor = feet.offset(0, -1, 0);
                if (deck.getOrDefault(floor, -100) < player.tick() - 30 || width(floor) < 3
                        || column.distance(player) > 1.45
                        || !supported(player, feet) || blockedSteps.getOrDefault(feet, 0) > player.tick()) {
                    continue;
                }
                if (clearAbove(feet, depth, player.tick())) {
                    navigator.reset();
                    passage = null;
                    safe = here;
                    next = feet;
                    heading = i;
                    if (depth > 6) {
                        pauseUntil = player.tick() + 150;
                    }
                    walkUntil = player.tick() + 32;
                    return walk(player);
                }
            }
        }
        return null;
    }

    private boolean besideWindow(Observation player, Pos here) {
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:nether_brick_fence") && face.y() <= here.y()
                    && face.y() >= here.y() - 2
                    && Math.abs(face.x() - here.x()) + Math.abs(face.z() - here.z()) == 1
                    && blocked(new Pos(face.x(), here.y() + 1, face.z()), player.tick())) {
                return true;
            }
        }
        return false;
    }

    private Pos spawnerEntry(Observation player, Pos here) {
        // Prefer coming down on a flanking walkway to opening a shaft over the cage.
        Pos entry = null;
        double nearest = 7;
        for (var surface : surfaces.entrySet()) {
            Pos at = surface.getKey();
            int depth = here.y() - at.y();
            if (surface.getValue() <= player.tick() + 40 || depth < 2 || depth > 9
                    || Math.abs(at.y() - goal.level()) > 3 || at.distance(player) >= nearest
                    || blockedSteps.getOrDefault(at, 0) > player.tick()) {
                continue;
            }
            double radius = Math.hypot(at.x() - goal.at().x(), at.z() - goal.at().z());
            if (radius < 4 || radius > 10 || width(at.offset(0, -1, 0)) < 3 || !supported(player, at)) {
                continue;
            }
            if (clearAbove(at, depth, player.tick())) {
                entry = at;
                nearest = at.distance(player);
            }
        }
        return entry;
    }

    private Controls pursue(Observation player, Pos here) {
        int now = player.tick();
        double range = goal.at().distance(player);
        int dy = goal.level() - here.y();
        if (goal.kind() == Kind.BRICKS && !deck.containsKey(goal.at())) {
            dy = Math.max(0, dy);
        }
        double distance = range + 0.7 * Math.abs(dy);
        boolean camp = goal.kind() == Kind.SPAWNER && range < 3.8 && Math.abs(dy) <= 1;

        var target = player.view().targeted();
        if (target != null && target.type().equals("minecraft:blaze") && target.distance(player) < 3.3) {
            return combat.strike(player, target).move(false, false).sneaking();
        }
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:blaze") && entity.distance(player) < 3.0) {
                return combat.strike(player, entity).move(false, false).sneaking();
            }
        }

        if (distance + 0.45 < best || camp && now - lastBlaze < 100) {
            best = distance;
            progress = now;
        }
        int limit = switch (goal.kind()) {
            case DROP -> 100;
            case BLAZE -> 125;
            case SPAWNER -> camp ? 1800 : 480;
            case BRICKS -> range > 10 ? 520 : 320;
        };
        if (now - progress > limit) {
            boolean nearDeck = lastDeck != null && lastDeck.distance(player) < 3
                    && Math.abs(lastDeck.y() - here.y()) <= 1;
            int delay = switch (goal.kind()) {
                case SPAWNER -> 2400;
                case BRICKS -> nearDeck ? 4800 : 1400;
                default -> 180;
            };
            ignored.put(goal.region(), now + delay);
            if (goal.kind() == Kind.BRICKS && range > 10 && !nearDeck) {
                bricksCooldown = now + 900;
                int dx = goal.at().x() - here.x();
                int dz = goal.at().z() - here.z();
                if (axisProgressTick == 0) {
                    legStart = axis(here, SPIRAL[legCount % 4]);
                }
                turn(here, Math.abs(dx) >= Math.abs(dz) ? (dz >= 0 ? 1 : 2) : (dx >= 0 ? 0 : 3), now);
            }
            goal = null;
            navigator.reset();
            survey = now;
            return player.still().sneaking();
        }
        if (camp || goal.kind() == Kind.BLAZE && range < 1.8
                || goal.kind() == Kind.DROP && range < 0.45 && Math.abs(dy) <= 1) {
            return Controls.look(-90 + now / 3 % 8 * 45, now % 48 < 24 ? -12 : 35).sneaking();
        }
        boolean onDeck = deck.containsKey(here.offset(0, -1, 0));
        // The sill under a fenced window can look like a landing. Gain a block to survey the roof.
        if (goal.kind() == Kind.BRICKS && !onDeck && now - progress >= 25 && now >= exposedUntil
                && navigator.gap() == null && firm(player, here) && here.distance(player) < 0.46
                && !blocked(here.offset(0, 2, 0), now) && besideWindow(player, here)) {
            var rise = adjust(player, 1, RESERVE);
            if (rise != null) {
                survey = now;
                return rise;
            }
        }
        if (dy < -1 && goal.kind() != Kind.DROP) {
            var descent = descendToDeck(player, here);
            if (descent != null) {
                return descent;
            }
            if (goal.kind() == Kind.SPAWNER && dy <= -3 && range < 14 && now - progress < 260
                    && navigator.gap() == null) {
                var entry = spawnerEntry(player, here);
                if (entry != null) {
                    return approach(player, entry);
                }
            }
            if (now >= inspectAfter && range < 10 && navigator.gap() == null) {
                inspectAfter = now + 45;
                return goal.at().aim(player).pitch(78).sneaking();
            }
        }
        if ((goal.kind() == Kind.BRICKS || goal.kind() == Kind.SPAWNER)
                && range < 2.5 && (Math.abs(dy) >= 2 || dy == 1 && now - progress > 30)) {
            var action = adjust(player, dy, RESERVE);
            if (action != null) {
                return action;
            }
        }
        if (now >= survey && goal.kind() == Kind.BRICKS && navigator.gap() == null) {
            return survey(player);
        }
        if (goal.kind() == Kind.BRICKS && range > 4 && navigator.gap() == null && onDeck) {
            var step = followWalkway(player, here);
            if (step != null) {
                return step;
            }
        }
        if ((goal.kind() == Kind.BRICKS || goal.kind() == Kind.SPAWNER) && range > 5 && !onDeck) {
            return search(player, here, goal.at(), Math.clamp(here.y() + dy, 36, 90));
        }
        return approach(player);
    }

    private Controls followWalkway(Observation player, Pos here) {
        int now = player.tick();
        if (walkway.isEmpty() && now >= routeAfter) {
            routeAfter = now + 24;
            findWalkway(here, goal.at(), now);
        }
        if (walkway.isEmpty()) {
            return null;
        }
        Pos step = walkway.getFirst();
        int dx = step.x() - here.x();
        int dz = step.z() - here.z();
        if (Math.abs(dx) + Math.abs(dz) != 1 || Math.abs(step.y() - here.y()) > 1
                || blockedSteps.getOrDefault(step, 0) > now) {
            walkway.clear();
            return null;
        }
        if (surfaces.getOrDefault(step, 0) <= now && now >= inspectAfter) {
            inspectAfter = now + 12;
            return step.offset(0, -1, 0).aim(player).sneaking();
        }
        if (!step.equals(landing(player, new Pos(step.x(), here.y(), step.z())))) {
            walkway.clear();
            return null;
        }
        walkway.removeFirst();
        navigator.reset();
        heading = dx == 1 ? 0 : dz == 1 ? 1 : dz == -1 ? 2 : 3;
        next = step;
        walkUntil = now + 26;
        return walk(player);
    }

    // A distant branch can be closer via a junction behind us than by digging straight at it.
    private void findWalkway(Pos here, Pos target, int now) {
        var queue = new ArrayDeque<Pos>();
        var previous = new HashMap<Pos, Pos>();
        queue.add(here);
        previous.put(here, here);
        Pos end = here;
        double bestRange = Math.hypot(target.x() - here.x(), target.z() - here.z()) - 3;
        while (!queue.isEmpty() && previous.size() < 512) {
            Pos at = queue.removeFirst();
            double range = Math.hypot(target.x() - at.x(), target.z() - at.z());
            if (range < bestRange) {
                bestRange = range;
                end = at;
                if (range < 3) {
                    break;
                }
            }
            for (int i = 0; i < STEPS.length; i++) {
                Pos column = offset(at, i, 1);
                for (int dy = 1; dy >= -1; dy--) {
                    Pos feet = column.offset(0, dy, 0);
                    if (!deck.containsKey(feet.offset(0, -1, 0))) {
                        continue;
                    }
                    if (!previous.containsKey(feet) && !unsafe(feet) && !blocked(feet, now)
                            && !blocked(feet.offset(0, 1, 0), now) && blockedSteps.getOrDefault(feet, 0) <= now
                            && (dy <= 0 || !blocked(at.offset(0, 2, 0), now))) {
                        previous.put(feet, at);
                        queue.addLast(feet);
                    }
                    break;
                }
            }
        }
        while (!end.equals(here)) {
            walkway.addFirst(end);
            end = previous.get(end);
        }
    }

    private Controls approach(Observation player) {
        return approach(player, goal.at());
    }

    private Controls approach(Observation player, Pos at) {
        double stop = goal.kind() == Kind.BLAZE ? 1.2 : 0.35;
        boolean gap = navigator.gap() != null;
        var action = navigator.toward(player, at.x() + 0.5, at.z() + 0.5, stop);

        if (!allowed(player, action)
                || !gap && navigator.gap() != null
                && !canBridge(player, Pos.feet(player).offset(0, -1, 0), navigator.gap())) {
            navigator.reset();
            recoverUntil = player.tick() + 24;
            return player.still().sneaking();
        }
        if (action.forward() && player.onGround()) {
            double angle = Math.toRadians(action.yaw());
            Pos ahead = Pos.feet(player).offset((int) Math.round(-Math.sin(angle)), 0,
                    (int) Math.round(Math.cos(angle)));
            if (unsafe(ahead) || action.jump() && landing(player, ahead) == null) {
                return player.still().sneaking();
            }
            if (action.jump()) {
                jumpUntil = player.tick() + 12;
            }
        }
        return action;
    }

    private Goal choose(Observation player, Pos here) {
        Goal choice = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        int now = player.tick();

        for (Goal mark : leads.values()) {
            Region region = mark.region();
            if (mark.until() <= now || ignored.getOrDefault(region, 0) > now) {
                continue;
            }
            if (mark.kind() == Kind.BRICKS && now < bricksCooldown) {
                continue;
            }
            double range = mark.at().distance(player);
            int dy = mark.level() - here.y();
            if (mark.kind() == Kind.DROP && (range > 14 || Math.abs(dy) > 3 || unsafe(mark.at()))) {
                continue;
            }
            // A visible support column below a known bridge is not an entrance.
            if (mark.kind() == Kind.BRICKS && !deck.containsKey(mark.at()) && lastDeck != null
                    && lastDeck.distance(player) < 70 && mark.level() < lastDeck.y() - 1) {
                ignored.put(region, now + 2400);
                continue;
            }
            if (mark.kind() == Kind.BRICKS && (range < 1.1 && dy <= 0 && dy >= -2
                    || range < 4 && Math.abs(dy) <= 2 && deck.containsKey(here.offset(0, -1, 0)))) {
                ignored.put(region, now + (sightings.containsKey(region) ? 3000 : 60000));
                if (goal != null && goal.region().equals(region)) {
                    survey = now;
                }
                continue;
            }
            double score = switch (mark.kind()) {
                case BRICKS -> 100 + (deck.containsKey(mark.at()) ? 50 : 0)
                        + (sightings.containsKey(region) ? 16 : 0);
                case SPAWNER -> 700;
                case BLAZE -> 500;
                case DROP -> 900;
            };
            score -= range + 0.7 * Math.abs(dy);
            if (goal != null && goal.region().equals(region)) {
                score += mark.kind() == Kind.BRICKS ? 10 : 4;
            }
            if (score > bestScore) {
                bestScore = score;
                choice = mark;
            }
        }
        return choice;
    }
}
