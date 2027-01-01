package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

final class Fortress {
    private static final String ROD = "minecraft:blaze_rod";
    private static final int SEARCH_Y = 65;
    private static final int RESERVE = 4;
    private static final int PICK_RESERVE = 12;
    private static final int DECK_MEMORY = 24000;
    private static final int[][] STEPS = {{1, 0}, {0, 1}, {0, -1}, {-1, 0}};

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
    private final Map<Pos, Integer> recent = new HashMap<>();
    private final Map<Pos, Integer> blockedSteps = new HashMap<>();
    private final Map<Pos, Integer> deck = new HashMap<>();
    private final Map<Pos, Integer> built = new HashMap<>();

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
    private int maxAxis = Integer.MIN_VALUE;
    private int axisProgressTick;
    private int walkUntil;
    private int pickUses;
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
    private int jumpUntil;
    private int bricksCooldown;
    private Pos lastProgress;
    private int climbAfter;
    private int lastBlaze;
    private int inspectAfter;
    private int pauseUntil;
    private int placedUntil;
    private int placementAttempts;
    private Pos bank;
    private int bankUntil;
    private Pos lastDeck;

    Fortress(Combat combat) {
        this.combat = combat;
    }

    void observe(Observation player) {
        int now = player.tick();
        pickUses = Mining.pickUses(player);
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
            remember(entity, now);
        }
        if (player.onGround() && !player.inLava()) {
            var here = Pos.feet(player);
            if (deck.containsKey(here.offset(0, -1, 0))) {
                lastDeck = here;
            }
            if (Math.abs(here.x() + 0.5 - player.x()) < 0.2 && Math.abs(here.z() + 0.5 - player.z()) < 0.2) {
                surfaces.put(here, now + 120);
            }
        }
    }

    boolean firm(Observation player, Pos feet) {
        return surfaces.getOrDefault(feet, 0) > player.tick() + 60
                && !hazards.containsKey(feet.offset(0, -1, 0));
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
            surfaces.put(feet, now + 120);
        }
    }

    private void remember(BlockFace face, int now) {
        String block = face.block();
        Pos at = Pos.of(face);
        if (Mining.liquid(block)
                || block.equals("minecraft:nether_portal")
                || block.equals("minecraft:magma_block")
                || block.equals("minecraft:fire") || block.equals("minecraft:soul_fire")) {
            hazards.put(at, now + 40);
        } else {
            hazards.remove(at);
        }
        boolean cage = block.equals("minecraft:spawner");
        if (!cage && !bricks(block)) {
            return;
        }
        if (face.face().equals("up") && block.equals("minecraft:nether_bricks")) {
            deck.put(at, now);
        }
        boolean top = deck.containsKey(at);
        var mark = new Goal(cage ? Kind.SPAWNER : Kind.BRICKS, at, now + (cage || top ? DECK_MEMORY : 6000));
        var old = leads.get(mark.region());
        if (old != null && old.until() > now && (cage || old.at().equals(at) || !top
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

    boolean close(Observation player, boolean hunt) {
        int now = player.tick();
        return passage != null || walkUntil != 0 || pillar != null || shaft != null
                || now < recoverUntil || player.inLava()
                || hunt && (!player.onGround() || leads.values().stream()
                        .anyMatch(mark -> mark.until() > now
                                && ignored.getOrDefault(mark.region(), 0) <= now));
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
        if (navigator.gap() == null && here.distance(player) < 0.48
                && (safe == null || surfaces.getOrDefault(here, 0) > now)) {
            safe = here;
        }

        var choice = hunt ? choose(player, here) : null;
        if (goalChanged(choice)) {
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
        return null;
    }

    private Controls search(Observation player, Pos here) {
        return search(player, here, null, SEARCH_Y);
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

    private Controls search(Observation player, Pos here, Pos target, int targetY) {
        int now = player.tick();
        if (target == null) {
            int axisCoord = here.x() * STEPS[primaryDir][0] + here.z() * STEPS[primaryDir][1];
            if (axisProgressTick == 0) {
                legStart = axisCoord;
                maxAxis = axisCoord;
                axisProgressTick = now;
            } else if (axisCoord >= maxAxis + 8) {
                maxAxis = axisCoord;
                axisProgressTick = now;
                stuckSwaps = 0;
            }
            boolean legDone = axisCoord - legStart >= legTarget;
            if (legDone || now - axisProgressTick > 1400) {
                int[] spiral = {0, 1, 3, 2};
                if (legDone) {
                    legCount++;
                    primaryDir = spiral[legCount % 4];
                    legTarget = 430 * (1 + legCount / 2);
                    stuckSwaps = 0;
                } else {
                    stuckSwaps++;
                    int idx = (legCount + (stuckSwaps % 2 == 1 ? 1 : 3)) % 4;
                    primaryDir = spiral[idx];
                    if (stuckSwaps >= 4) {
                        legCount++;
                        primaryDir = spiral[legCount % 4];
                        legTarget = 430 * (1 + legCount / 2);
                        stuckSwaps = 0;
                    }
                }
                int nextAxis = here.x() * STEPS[primaryDir][0] + here.z() * STEPS[primaryDir][1];
                if (legDone || stuckSwaps == 0) {
                    legStart = nextAxis;
                }
                maxAxis = nextAxis;
                axisProgressTick = now;
            }
        }
        int bestScore = Integer.MIN_VALUE;
        int direction = heading;
        Pos choice = null;
        boolean walking = false;

        Pos toward = target != null ? target : nearbyBank(player, here);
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
            if (blockedSteps.getOrDefault(candidate, 0) > now) {
                continue;
            }
            int score = i == heading ? 6 : 0;
            if (goalLen > 0.5) {
                double align = (STEPS[i][0] * goalDx + STEPS[i][1] * goalDz) / goalLen;
                score += (int) Math.round(align * 22);
            }
            if (ground != null) {
                score += 16;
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
                score -= 10;
            }
            int until = recent.getOrDefault(candidate, 0);
            if (until > now) {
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
            int pref = here.y() < targetY ? 1 : -1;
            var escape = adjust(player, pref, RESERVE);
            if (escape == null) {
                escape = adjust(player, -pref, RESERVE);
            }
            if (escape != null) {
                return escape;
            }
            recent.clear();
            blockedSteps.clear();
            return survey(player);
        }
        boolean tunnel = target == null && !walking && (blocked(choice, now) || blocked(choice.offset(0, 1, 0), now));
        if ((!walking || here.y() > targetY + 12) && Math.abs(here.y() - targetY) > (tunnel ? 3 : 6)) {
            var action = adjust(player, targetY - here.y(), RESERVE);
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
        placementAttempts = 0;
        passage = new Passage();
        passage.start(player, next.x() + 0.5, next.z() + 0.5);
        return cross(player);
    }

    private Controls walk(Observation player) {
        Pos here = Pos.feet(player);
        double distance = next.distance(player);
        if (player.onGround() && here.equals(next) && distance < 0.34) {
            safe = here;
            walkUntil = 0;
            return null;
        }
        if (player.tick() >= walkUntil || !supported(player, next)
                || player.y() < next.y() - 1.1
                || player.onGround() && player.horizontalCollision() && next.y() <= here.y()) {
            return failed(player);
        }
        if (!player.onGround() && distance < 0.34) {
            return player.still();
        }
        boolean rise = next.y() > here.y();
        boolean drop = next.y() < here.y() - 1;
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
            var action = passage.advance(player);
            if (action != null && (gap || passage.gap() == null
                    || canBridge(player, Pos.feet(player).offset(0, -1, 0), passage.gap()))) {
                var hit = player.view().crosshair();
                boolean working = action.attack() || action.hotbar() >= 0 || action.click() != null;
                if (working && hit != null && (next.matches(hit) || next.offset(0, 1, 0).matches(hit))) {
                    boolean plant = Mining.vegetation(hit.block());
                    boolean conserve = pickUses <= PICK_RESERVE && hit.block().equals("minecraft:netherrack");
                    if (plant || conserve) {
                        if (player.view().targeted() != null || nearHazard(Pos.of(hit))
                                || plant && ++plantHits > 8) {
                            return failed(player);
                        }
                        var hand = player.find(Mining::filler);
                        if (hand == null) {
                            return failed(player);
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
            return failed(player);
        }
        safe = Pos.feet(player);
        passage = null;
        return player.still().sneaking();
    }

    private Controls bridgeWithSpare(Observation player, Pos floor) {
        var hit = player.view().crosshair();
        var extra = player.find(Fortress::extraBlock);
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
        return item.equals("minecraft:warped_wart_block") || item.equals("minecraft:nether_wart_block")
                || item.equals("minecraft:soul_soil");
    }

    private static int blocks(Observation player) {
        return player.count(item -> Mining.filler(item) || extraBlock(item));
    }

    private boolean canBridge(Observation player, Pos from, Pos floor) {
        int dx = floor.x() - from.x();
        int dz = floor.z() - from.z();
        int filler = blocks(player) - RESERVE;
        if (filler <= 0 || Math.abs(dx) + Math.abs(dz) != 1 || from.y() != floor.y()) {
            return false;
        }
        Pos feet = floor.offset(0, 1, 0);
        if (unsafe(feet) || nearHazard(floor)) {
            return false;
        }
        for (Pos danger : hazards.keySet()) {
            if (danger.x() == floor.x() && danger.z() == floor.z()
                    && danger.y() >= floor.y() - 2 && danger.y() <= floor.y() + 2) {
                return false;
            }
        }
        if (goal != null && (goal.kind() == Kind.BRICKS || goal.kind() == Kind.SPAWNER)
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
        Pos feet = Pos.feet(player);
        boolean blockedHere = delta > 0
                ? nearHazard(feet.offset(0, 1, 0)) || nearHazard(feet.offset(0, 2, 0))
                : unsafe(feet);
        if (player.tick() < heightAfter || blockedHere || delta < 0 && built.containsKey(feet.offset(0, -1, 0))
                || pickUses <= PICK_RESERVE
                || blocks(player) <= Math.max(reserve, RESERVE)) {
            return null;
        }
        if (delta > 0) {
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
                var stack = player.count(Mining::filler) > RESERVE
                        ? player.find(Mining::filler) : player.find(Fortress::extraBlock);
                if (stack != null) {
                    action = pillar.rise(player, stack);
                }
            } else if (shaft != null && Mining.pick(player) != null) {
                action = shaft.descend(player);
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
            var extra = player.find(Fortress::extraBlock);
            boolean material = player.count(Mining::filler) > RESERVE
                    || extra != null && extra.slot() == player.selectedSlot() && blocks(player) > RESERVE;
            boolean place = material
                    && !Mining.liquid(hit.block()) && !nearHazard(at)
                    && (pillar != null || passage != null || canBridge(player, Pos.of(hit), at));
            if (place) {
                built.put(at, player.tick() + DECK_MEMORY);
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
        surfaces.remove(Pos.of(hit).offset(0, 1, 0));
        occupied.remove(Pos.of(hit));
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
        return Controls.look(yaw, pitch).sneaking();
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
                boolean clear = true;
                for (int y = 0; y <= depth + 2; y++) {
                    if (blocked(feet.offset(0, y, 0), player.tick()) || nearHazard(feet.offset(0, y, 0))) {
                        clear = false;
                        break;
                    }
                }
                if (clear) {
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

    private Controls pursue(Observation player, Pos here) {
        int now = player.tick();
        double range = goal.at().distance(player);
        int dy = goal.level() - here.y();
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
            int delay = switch (goal.kind()) {
                case SPAWNER -> 2400;
                case BRICKS -> 1400;
                default -> 180;
            };
            ignored.put(goal.region(), now + delay);
            if (goal.kind() == Kind.BRICKS && range > 10) {
                bricksCooldown = now + 900;
                int dx = goal.at().x() - here.x();
                int dz = goal.at().z() - here.z();
                primaryDir = Math.abs(dx) >= Math.abs(dz)
                        ? (dz >= 0 ? 1 : 2) : (dx >= 0 ? 0 : 3);
                maxAxis = here.x() * STEPS[primaryDir][0] + here.z() * STEPS[primaryDir][1];
                axisProgressTick = now;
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
        if (dy < -1 && goal.kind() != Kind.DROP) {
            var descent = descendToDeck(player, here);
            if (descent != null) {
                return descent;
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
        if ((goal.kind() == Kind.BRICKS || goal.kind() == Kind.SPAWNER) && range > 5
                && !deck.containsKey(here.offset(0, -1, 0))) {
            return search(player, here, goal.at(), Math.clamp(goal.level(), 36, 90));
        }
        return approach(player);
    }

    private Controls approach(Observation player) {
        Pos at = goal.at();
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
                ignored.put(region, now + (sightings.containsKey(region) ? 3000 : 18000));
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
