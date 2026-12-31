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
    private static final int[][] STEPS = {{1, 0}, {0, 1}, {0, -1}, {-1, 0}};

    private enum Kind { BRICKS, SPAWNER, BLAZE, DROP }

    private record Region(Kind kind, int x, int y, int z) {}

    private record Goal(Kind kind, Pos at, int until) {
        Region region() {
            int y = kind == Kind.BRICKS ? at.y() : at.y() >> 3;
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
    private final Map<Pos, Integer> hazards = new HashMap<>();

    private Goal goal;
    private int rods;
    private int cleanup;
    private int survey;
    private int scan;
    private int progress;
    private double best;

    private int frontier = Integer.MIN_VALUE;
    private int tunnelTo = Integer.MIN_VALUE;
    private int stalled;
    private int attempt;
    private int side = 1;
    private Passage passage;
    private Pos next;
    private Pos safe;
    private int recoverUntil;

    private Pillar pillar;
    private Shaft shaft;
    private int heightUntil;
    private int heightAfter;
    private int jumpUntil;

    Fortress(Combat combat) {
        this.combat = combat;
    }

    void observe(Observation player) {
        int now = player.tick();
        if (player.count(ROD) != rods) {
            leads.keySet().removeIf(region -> region.kind() == Kind.DROP);
            rods = player.count(ROD);
        }
        if (now >= cleanup) {
            leads.values().removeIf(mark -> mark.until() <= now);
            ignored.values().removeIf(until -> until <= now);
            hazards.values().removeIf(until -> until <= now);
            cleanup = now + 20;
        }
        for (var face : player.view().blocks()) {
            remember(face, now);
        }
        for (var entity : player.view().entities()) {
            remember(entity, now);
        }
    }

    private void remember(BlockFace face, int now) {
        String block = face.block();
        Pos at = Pos.of(face);
        if (Mining.liquid(block) || Mining.falling(block)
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
        var mark = new Goal(cage ? Kind.SPAWNER : Kind.BRICKS, at, now + (cage ? 24000 : 6000));
        var old = leads.get(mark.region());
        if (old != null && old.until() > now) {
            mark = new Goal(old.kind(), old.at(), mark.until());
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
        var mark = new Goal(drop ? Kind.DROP : Kind.BLAZE, at, now + (drop ? 240 : 90));
        leads.put(mark.region(), mark);
    }

    private static boolean bricks(String block) {
        return block.equals("minecraft:nether_bricks") || block.startsWith("minecraft:nether_brick_");
    }

    boolean close(Observation player) {
        return passage != null || pillar != null || shaft != null
                || player.tick() < recoverUntil || player.inLava() || !player.onGround()
                || goal != null && goal.until() > player.tick()
                && goal.kind() != Kind.BRICKS && goal.at().distance(player) < 15;
    }

    Controls step(Observation player) {
        int now = player.tick();
        Pos here = Pos.feet(player);

        if (player.inLava() || player.inWater()) {
            passage = null;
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
        if (!player.onGround()) {
            passage = null;
            recoverUntil = 0;
            if (goal != null && safe != null && now < jumpUntil && player.y() >= safe.y()) {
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
        safe = here;

        var choice = choose(player, here);
        if (goalChanged(choice)) {
            best = Double.POSITIVE_INFINITY;
            progress = now;
            jumpUntil = 0;
            navigator.reset();
        }
        goal = choice;
        if (goal != null) {
            return pursue(player, here);
        }

        if (now >= survey) {
            return survey(player);
        }
        if (attempt == 0 && Math.abs(here.y() - SEARCH_Y) > 2) {
            var action = adjust(player, SEARCH_Y - here.y(), RESERVE);
            if (action != null) {
                return action;
            }
        }
        return search(player, here);
    }

    private boolean goalChanged(Goal choice) {
        if (choice == null || goal == null) {
            return choice != goal;
        }
        return !choice.region().equals(goal.region());
    }

    private Controls search(Observation player, Pos here) {
        if (here.x() > frontier) {
            frontier = here.x();
            stalled = 0;
        }
        if (player.horizontalCollision() || ++stalled > 24) {
            tunnelTo = frontier + 8;
        }

        int[] direction = STEPS[attempt];
        next = here.offset(direction[0], 0, direction[1] * side);

        if (attempt == 0 && here.x() >= tunnelTo && !unsafe(next)
                && supported(player, next.offset(0, -1, 0))) {
            var walk = Controls.look(next.aim(player).yaw(), 48).move(true, false);
            Pos ahead = next.offset(1, 0, 0);
            return !unsafe(ahead) && supported(player, ahead.offset(0, -1, 0)) ? walk : walk.sneaking();
        }

        passage = new Passage();
        passage.start(player, next.x() + 0.5, next.z() + 0.5);
        return cross(player);
    }

    private Controls cross(Observation player) {
        boolean gap = passage.gap() != null;
        if (!unsafe(next)) {
            var action = passage.advance(player);
            if (action != null && allowed(player, action)
                    && (gap || passage.gap() == null || canBridge(player, passage.gap()))) {
                return action;
            }
        }

        boolean crossed = passage.crossed(player);
        passage = null;
        if (crossed) {
            if (attempt == 2) {
                side = -side;
            }
            attempt = attempt == 3 ? 1 : 0;
            stalled = 0;
        } else {
            tunnelTo = frontier + 8;
            attempt = (attempt + 1) % STEPS.length;
            recoverUntil = player.tick() + 24;
        }
        return player.still().sneaking();
    }

    private boolean canBridge(Observation player, Pos floor) {
        int blocks = player.count(Mining::filler);
        if (blocks == 0 || attempt != 0 && blocks < 12) {
            return false;
        }
        if (blocks > RESERVE) {
            return true;
        }
        for (int i = 1; i <= blocks; i++) {
            Pos landing = floor.offset(i, 0, 0);
            if (supported(player, landing) && !unsafe(landing.offset(0, 1, 0))) {
                return true;
            }
        }
        return false;
    }

    private static boolean supported(Observation player, Pos floor) {
        for (var face : player.view().blocks()) {
            if (floor.matches(face) && face.face().equals("up") && Navigator.dryGround(face.block())) {
                return true;
            }
        }
        return false;
    }

    private Controls adjust(Observation player, int delta, int reserve) {
        if (player.tick() < heightAfter) {
            return null;
        }
        if (delta > 0 && player.count(Mining::filler) > reserve) {
            pillar = new Pillar();
        } else if (delta < 0 && Mining.pick(player) != null) {
            shaft = new Shaft();
            shaft.follow(-90);
        } else {
            return null;
        }
        heightUntil = player.tick() + 110;
        return vertical(player);
    }

    private Controls vertical(Observation player) {
        if (!player.onGround() && (shaft != null || player.y() < safe.y() - 0.1)) {
            return player.still();
        }
        boolean changed = player.onGround() && Pos.feet(player).y() != safe.y();
        if (!changed && player.tick() < heightUntil) {
            Controls action = null;
            if (pillar != null && !nearHazard(safe.offset(0, 2, 0))) {
                var stack = player.find(Mining::filler);
                if (stack != null) {
                    action = pillar.rise(player, stack);
                }
            } else if (shaft != null && Mining.pick(player) != null) {
                action = shaft.descend(player);
            }
            if (action != null && allowed(player, action)) {
                return action;
            }
        }
        pillar = null;
        shaft = null;
        heightAfter = player.tick() + (changed ? 1 : 120);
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
            return !Mining.liquid(hit.block()) && !nearHazard(Pos.adjacent(hit));
        }
        return !hit.block().equals("minecraft:spawner")
                && !nearHazard(Pos.of(hit))
                && (pillar != null || !bricks(hit.block()))
                && (Mining.vegetation(hit.block()) || Mining.pick(player) != null);
    }

    private Controls survey(Observation player) {
        int i = scan++ % 24;
        if (scan % 12 == 0) {
            survey = player.tick() + 100;
        }
        float yaw = -90 + i % 12 * 30 + (i >= 12 ? 15 : 0);
        float pitch = i < 12 ? 0 : (i & 1) == 0 ? -9 : 9;
        return Controls.look(yaw, pitch).sneaking();
    }

    private Controls pursue(Observation player, Pos here) {
        int now = player.tick();
        double range = goal.at().distance(player);
        int dy = goal.level() - here.y();
        double distance = range + 0.7 * Math.abs(dy);
        boolean camp = goal.kind() == Kind.SPAWNER && range < 6 && Math.abs(dy) <= 3;

        if (distance + 0.45 < best) {
            best = distance;
            progress = now;
        }
        if (now - progress > (camp ? 1200 : goal.kind() == Kind.BLAZE ? 125 : 320)) {
            ignored.put(goal.region(), now + (goal.kind() == Kind.BRICKS ? 1400 : 180));
            goal = null;
            navigator.reset();
            survey = now;
            return player.still().sneaking();
        }

        if (goal.kind() == Kind.BLAZE) {
            var target = player.view().targeted();
            if (target != null && target.type().equals("minecraft:blaze") && target.distance(player) < 3.3) {
                return combat.strike(player, target);
            }
            for (var entity : player.view().entities()) {
                if (entity.type().equals("minecraft:blaze") && entity.distance(player) < 3.3) {
                    return combat.strike(player, entity);
                }
            }
        }
        if (camp || goal.kind() == Kind.BLAZE && distance < 1.8
                || goal.kind() == Kind.DROP && range < 0.45 && Math.abs(dy) <= 1) {
            return Controls.look(-90 + now / 3 % 8 * 45, now % 48 < 24 ? -12 : 35).sneaking();
        }

        if (range < 2.5 && (Math.abs(dy) >= 2 || dy == 1 && now - progress > 30)) {
            var action = adjust(player, dy, goal.kind() == Kind.BRICKS ? 0 : RESERVE);
            if (action != null) {
                return action;
            }
        }
        if (now >= survey && goal.kind() == Kind.BRICKS && navigator.gap() == null) {
            return survey(player);
        }
        return approach(player);
    }

    private Controls approach(Observation player) {
        Pos at = goal.at();
        double stop = goal.kind() == Kind.BLAZE ? 1.2 : 0.35;
        var action = navigator.toward(player, at.x() + 0.5, at.z() + 0.5, stop);

        if (!allowed(player, action)) {
            return player.still().sneaking();
        }
        if (action.forward() && player.onGround()) {
            double angle = Math.toRadians(action.yaw());
            Pos ahead = Pos.feet(player).offset((int) Math.round(-Math.sin(angle)), 0,
                    (int) Math.round(Math.cos(angle)));
            if (unsafe(ahead)) {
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
            double range = mark.at().distance(player);
            int dy = mark.level() - here.y();

            if (mark.kind() == Kind.BRICKS && range < 1.1 && dy <= 0 && dy >= -2) {
                ignored.put(region, now + 1400);
                if (goal != null && goal.region().equals(region)) {
                    survey = now;
                }
                continue;
            }

            double score = mark.kind().ordinal() * 500 - range - 0.7 * Math.abs(dy);
            if (goal != null && goal.region().equals(region)) {
                score += 4;
            }
            if (score > bestScore) {
                bestScore = score;
                choice = mark;
            }
        }
        return choice;
    }
}
