package dev.heurimc.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class StrongholdSearch {
    private static final String FRAME = "minecraft:end_portal_frame";
    private static final String PORTAL = "minecraft:end_portal";
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};

    private enum Stage { DIG, SCAN, EXPLORE }

    private Stage stage = Stage.DIG;
    private final Navigator navigator = new Navigator();
    private final Map<Pos, Boolean> frames;
    private int deadline;
    private enum Probe { DOWN, RISE, MOVE }

    private record Exit(Pos from, Pos to, boolean mine, int score) {}
    private record Path(Pos at, Exit first, int depth) {}
    private record Attempt(Pos from, Pos to, boolean mine) {}

    private final Shaft shaft = new Shaft();
    private final Map<Pos, List<Exit>> routes = new HashMap<>();
    private final Map<Attempt, Integer> blocked = new HashMap<>();
    private final Set<Pos> landmarks = new HashSet<>();
    private final Map<Pos, String> visible = new HashMap<>();
    private final Set<Pos> tops = new HashSet<>();

    private Probe probe = Probe.DOWN;
    private Pillar lift;
    private Passage passage;
    private Pos bore, contact, focus;
    private int boreDirection, boreLength = 1, boreLeft = 1;
    private int low, surveyY, crossY, sweep, shifts;
    private int passDirection, passLeft, probeUntil;

    private Pos surveyed, previous, opening;
    private int turns, wallCuts;
    private boolean inside;
    private Exit edge;
    private boolean checked, mining;

    StrongholdSearch(Map<Pos, Boolean> frames) {
        this.frames = frames;
    }

    Controls step(Observation player) {
        observe(player);
        return switch (stage) {
            case DIG -> dig(player);
            case SCAN -> scan(player);
            case EXPLORE -> explore(player);
        };
    }

    private void observe(Observation player) {
        for (var face : player.view().blocks()) {
            Pos pos = Pos.of(face);
            String block = face.block();
            if (landmark(block) && landmarks.add(pos) && stage == Stage.DIG) {
                contact = pos;
            }
            if (stage == Stage.SCAN) {
                visible.put(pos, block);
                if (face.face().equals("up")) {
                    tops.add(pos);
                }
            }
        }
    }

    private static boolean brick(String block) {
        return block != null && (block.endsWith("stone_bricks")
                || block.endsWith("stone_brick_stairs")
                || block.endsWith("stone_brick_slab"));
    }

    private static boolean barrier(String block) {
        return block != null && (block.endsWith("_door")
                || block.equals("minecraft:iron_bars")
                || block.equals("minecraft:spawner"));
    }

    private static boolean landmark(String block) {
        return brick(block) || barrier(block)
                || FRAME.equals(block) || PORTAL.equals(block);
    }

    private static boolean unsafe(String block) {
        return block != null && (Mining.liquid(block)
                || block.equals("minecraft:magma_block")
                || block.equals("minecraft:powder_snow")
                || block.equals("minecraft:fire")
                || block.equals("minecraft:soul_fire")
                || block.equals("minecraft:pointed_dripstone")
                || block.equals("minecraft:cactus"));
    }

    private static double distance(Pos a, Pos b) {
        return Math.hypot(Math.hypot(a.x() - b.x(), a.z() - b.z()),
                a.y() - b.y());
    }

    private static Pos below(Pos pos) {
        return pos.offset(0, -1, 0);
    }

    private boolean onRim(Pos feet) {
        return frames.containsKey(below(feet));
    }

    private void startBore(Observation player) {
        probe = Probe.DOWN;
        low = Pos.feet(player).y();
        surveyY = low;
        crossY = low - 12;
        sweep = shifts = passLeft = 0;
        passage = null;
        probeUntil = player.tick() + 180;
        shaft.reset();
    }

    private void nextBore(Observation player) {
        bore = bore.offset(DX[boreDirection] * 8, 0, DZ[boreDirection] * 8);

        if (--boreLeft == 0) {
            boreDirection = (boreDirection + 1) % 4;
            if (boreDirection % 2 == 0) {
                boreLength++;
            }
            boreLeft = boreLength;
        }

        probe = Probe.MOVE;
        probeUntil = player.tick() + 360;
        navigator.reset();
    }

    private Controls dig(Observation player) {
        Pos here = Pos.feet(player);

        if (bore == null) {
            bore = here;
            startBore(player);
        }

        if (player.inWater() || player.inLava()) {
            shaft.reset();
            passage = null;
            passLeft = 0;
            return Controls.look(player.yaw(), -35).move(true, true);
        }

        if (contact != null && player.onGround()) {
            focus = contact;
            contact = null;
            previous = null;
            passage = null;
            passLeft = 0;
            shaft.reset();
            return beginScan(player);
        }

        if (probe == Probe.RISE) {
            if (player.onGround() && player.y() >= bore.y() - 1) {
                nextBore(player);
                return player.still();
            }
            if (here.y() > low) {
                low = here.y();
                probeUntil = player.tick() + 200;
            }
            if (player.tick() >= probeUntil) {
                nextBore(player);
                return player.still();
            }
            return lift.climb(player);
        }

        if (probe == Probe.MOVE) {
            if (player.onGround() && bore.distance(player) < 0.9) {
                startBore(player);
                return player.still();
            }
            if (player.tick() >= probeUntil) {
                nextBore(player);
                return player.still();
            }
            return navigator.toward(player, bore.x() + 0.5, bore.z() + 0.5, 0.6);
        }

        if (player.onGround() && here.y() < low) {
            low = here.y();
            shifts = 0;
            probeUntil = player.tick() + 180;
        }

        if (passage != null) {
            var action = passage.advance(player);
            if (action != null) {
                return action;
            }

            if (!passage.crossed(player)) {
                passLeft = 0;
                passDirection = (passDirection + 1) % 4;
            }
            passage = null;
            shaft.reset();
            probeUntil = player.tick() + 180;
            return player.still();
        }

        if (!player.onGround()) {
            return player.still();
        }

        if (here.y() <= surveyY) {
            var aim = Controls.look(sweep * 90f, 8);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            if (++sweep == 4) {
                sweep = 0;
                surveyY = here.y() - 2;
            }
            return aim;
        }

        var hit = player.view().crosshair();
        boolean bottom = here.y() <= -24 || hit != null && hit.y() < here.y()
                && hit.block().equals("minecraft:bedrock");

        if (bottom || player.tick() >= probeUntil && shifts >= 3) {
            probe = Probe.RISE;
            lift = new Pillar();
            low = here.y();
            probeUntil = player.tick() + 200;
            return player.still();
        }

        if (player.tick() >= probeUntil) {
            shifts++;
            passLeft = 3;
            probeUntil = player.tick() + 180;
        } else if (here.y() <= crossY && passLeft == 0) {
            crossY = here.y() - 12;
            passDirection = (passDirection + 1) % 4;
            passLeft = 3;
        }

        if (passLeft > 0) {
            passLeft--;
            passage = new Passage();
            passage.start(player, player.x() + DX[passDirection] * 3,
                    player.z() + DZ[passDirection] * 3);
            return player.still();
        }

        return shaft.descend(player);
    }

    private Controls beginScan(Observation player) {
        stage = Stage.SCAN;
        surveyed = Pos.feet(player);
        visible.clear();
        tops.clear();
        turns = 0;
        edge = null;
        checked = mining = false;

        observe(player);
        return Controls.look(0, 12);
    }

    private Controls scan(Observation player) {
        if (player.inWater() || player.inLava()) {
            return Controls.look(player.yaw(), -35).move(true, true);
        }
        if (!player.onGround()) {
            return player.still();
        }

        Pos here = Pos.feet(player);
        if (!here.equals(surveyed)) {
            return beginScan(player);
        }

        if (turns < 8) {
            var aim = Controls.look((turns % 4) * 90f, turns < 4 ? 12 : 58);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            turns++;
            return aim;
        }

        if (tops.stream().filter(pos -> brick(visible.get(pos))
                && Math.abs(pos.y() + 1 - here.y()) <= 1
                && pos.distance(player) < 5).count() >= 2) {
            inside = true;
        }

        var exits = new ArrayList<Exit>();

        for (int i = 0; i < 4; i++) {
            addExit(exits, here, DX[i], DZ[i]);
        }

        for (var entry : visible.entrySet()) {
            Pos pos = entry.getKey();
            if (entry.getValue().equals("minecraft:spawner")
                    && distance(here, pos) < 4) {
                exits.add(new Exit(here, pos, true, 160));
            }
        }

        if (previous != null && distance(previous, here) < 1.8
                && exits.stream().noneMatch(e -> !e.mine() && e.to().equals(previous))) {
            exits.add(new Exit(here, previous, false, 0));
        }

        routes.put(here, exits);
        stage = Stage.EXPLORE;
        return explore(player);
    }

    private void addExit(List<Exit> exits, Pos from, int dx, int dz) {
        Pos foot = from.offset(dx, 0, dz);
        Pos head = foot.offset(0, 1, 0);

        String lower = visible.get(foot);
        String upper = visible.get(head);

        if (unsafe(lower) || unsafe(upper)) {
            return;
        }

        if (barrier(upper) || barrier(lower)) {
            Pos target = barrier(upper) ? head : foot;
            exits.add(new Exit(from, target, true, 85));
            return;
        }

        if (brick(upper)) {
            addBreach(exits, from, head);
            return;
        }

        if (upper != null) {
            return;
        }

        if (foot.equals(opening) && brick(lower)) {
            addBreach(exits, from, foot);
            return;
        }

        for (int dy = 1; dy >= -1; dy--) {
            Pos next = foot.offset(0, dy, 0);
            Pos floor = below(next);
            String block = visible.get(floor);
            boolean frame = frames.containsKey(floor);

            if (frame || tops.contains(floor) && block != null
                    && Navigator.dryGround(block) && !unsafe(block)) {

                if (dy == 1 && (visible.containsKey(from.offset(0, 2, 0))
                        || visible.containsKey(next.offset(0, 1, 0)))) {
                    break;
                }

                int score = frame ? 500 : brick(block) ? 16 : 2;

                if (block != null && block.endsWith("_stairs")) {
                    score += 12;
                }

                for (int step = 2; step <= 6; step++) {
                    Pos ahead = from.offset(dx * step, dy, dz * step);
                    if (tops.contains(below(ahead))) {
                        score += 3;
                    }
                    if (barrier(visible.get(ahead))
                            || barrier(visible.get(ahead.offset(0, 1, 0)))) {
                        score += 25;
                    }
                }

                exits.add(new Exit(from, next, false, score));
                return;
            }

            if (block != null) {
                break;
            }
        }

        if (brick(lower)) {
            addBreach(exits, from, foot);
        }
    }

    private void addBreach(List<Exit> exits, Pos from, Pos target) {
        if (!inside || wallCuts < 8 || target.equals(opening)) {
            int score = target.equals(opening) ? 100 : inside ? -1000 : 45;
            exits.add(new Exit(from, target, true, score));
        }
    }

    private Exit choose(Observation player) {
        Pos start = Pos.feet(player);
        var queue = new ArrayDeque<Path>();
        var reached = new HashSet<Pos>();

        queue.add(new Path(start, null, 0));
        reached.add(start);

        Exit best = null;
        double priority = Double.NEGATIVE_INFINITY;

        while (!queue.isEmpty()) {
            Path path = queue.remove();

            for (var exit : routes.getOrDefault(path.at(), List.of())) {
                var key = new Attempt(exit.from(), exit.to(), exit.mine());
                if (blocked.getOrDefault(key, 0) > player.tick()) {
                    continue;
                }

                Exit first = path.first() == null ? exit : path.first();

                if (!exit.mine() && routes.containsKey(exit.to())) {
                    if (reached.add(exit.to())) {
                        queue.add(new Path(exit.to(), first, path.depth() + 1));
                    }
                    continue;
                }

                double score = exit.score() - path.depth() * 2.0;

                if (!frames.isEmpty()) {
                    double nearest = Double.POSITIVE_INFINITY;
                    for (var frame : frames.keySet()) {
                        nearest = Math.min(nearest, distance(exit.to(), frame));
                    }
                    score -= Math.min(nearest, 20) * 4;

                } else if (!inside && focus != null) {
                    score -= Math.min(distance(exit.to(), focus), 15) * 3;
                }

                if (score > priority) {
                    priority = score;
                    best = first;
                }
            }
        }

        return best;
    }

    private Controls failed(Observation player) {
        var key = new Attempt(edge.from(), edge.to(), edge.mine());
        int delay = blocked.containsKey(key) ? 500 : 100;
        blocked.put(key, player.tick() + delay);

        edge = null;
        checked = mining = false;
        return beginScan(player);
    }

    private Controls explore(Observation player) {
        if (player.inWater() || player.inLava()) {
            edge = null;
            return Controls.look(player.yaw(), -35).move(true, true);
        }

        Pos here = Pos.feet(player);

        if (edge == null) {
            if (!player.onGround()) {
                return player.still();
            }

            if (!routes.containsKey(here)) {
                return beginScan(player);
            }

            edge = choose(player);
            if (edge == null) {
                stage = Stage.DIG;
                previous = null;
                opening = null;
                inside = false;
                wallCuts = 0;
                startBore(player);
                return player.still();
            }

            checked = mining = false;
            deadline = player.tick() + (edge.mine() ? 150 : 55);
        }

        if (player.tick() >= deadline) {
            return failed(player);
        }

        if (edge.mine()) {
            return clear(player);
        }

        Pos target = edge.to();

        if (player.onGround() && here.equals(target)
                && target.distance(player) < 0.29) {
            previous = edge.from();
            edge = null;
            checked = false;

            if (routes.containsKey(target) && !onRim(target)) {
                return player.still();
            }
            return beginScan(player);
        }

        if (player.onGround() && !here.equals(edge.from()) && !here.equals(target)) {
            return failed(player);
        }

        Pos floor = below(target);
        boolean rim = onRim(edge.from()) || onRim(target);

        if (!checked) {
            if (!player.onGround()) {
                return player.still();
            }

            int dx = target.x() - edge.from().x();
            int dz = target.z() - edge.from().z();

            var aim = Pos.aim(player, floor.x() + 0.5 + dx * 0.12,
                    floor.y() + (onRim(target) ? 0.65 : 0.94),
                    floor.z() + 0.5 + dz * 0.12);

            if (!Mining.aligned(player, aim)) {
                return aim;
            }

            var hit = player.view().crosshair();
            if (!floor.matches(hit) || unsafe(hit.block())) {
                return failed(player);
            }

            boolean partial = hit.block().endsWith("_stairs")
                    || hit.block().endsWith("_slab");

            if (!FRAME.equals(hit.block()) && (!Navigator.dryGround(hit.block())
                    || !hit.face().equals("up") && !partial)) {
                return failed(player);
            }

            checked = true;
        }

        double range = target.distance(player);
        float yaw = target.aim(player).yaw();
        boolean facing = Math.cos(Math.toRadians(yaw - player.yaw())) > 0.94;
        boolean jump = player.onGround() && target.y() - player.y() > 0.55;

        var move = Controls.look(yaw, 38)
                .move(facing && range > 0.17, facing && jump);

        return rim && !jump ? move.sneaking() : move;
    }

    private Controls clear(Observation player) {
        if (!player.onGround()) {
            return player.still();
        }

        if (!Pos.feet(player).equals(edge.from())) {
            return failed(player);
        }

        Pos target = edge.to();
        var aim = target.aim(player);

        if (!Mining.aligned(player, aim)) {
            return aim;
        }

        var hit = player.view().crosshair();

        if (!target.matches(hit)) {
            if (!mining) {
                return failed(player);
            }

            if (target.y() == edge.from().y() + 1) {
                opening = below(target);
            } else {
                opening = null;
            }

            return beginScan(player);
        }

        String block = hit.block();

        if (!brick(block) && !barrier(block)) {
            return failed(player);
        }

        Pos above = target.offset(0, 1, 0);
        for (var face : player.view().blocks()) {
            if (above.matches(face) && (unsafe(face.block())
                    || Mining.falling(face.block()))) {
                return failed(player);
            }
        }

        var action = Mining.breakBlock(player);

        if (action.attack() && !mining) {
            if (brick(block)) {
                wallCuts++;
            }
            mining = true;
        }

        return action;
    }
}
