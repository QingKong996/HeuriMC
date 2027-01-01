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
    private final Map<Pos, Integer> boreAttempts = new HashMap<>();
    private final Set<Pos> landmarks = new HashSet<>();
    private final Set<Pos> cleared = new HashSet<>();
    private final Map<Pos, String> visible = new HashMap<>();
    private final Set<Pos> tops = new HashSet<>();

    private Probe probe = Probe.DOWN;
    private Pillar lift;
    private Passage passage;
    private Pos passageFrom, nearbyFloor;
    private int floorSeen;
    private Pos bore, contact, focus;
    private int boreDirection, boreLength = 1, boreLeft = 1;
    private int low, surveyY, sweep, shifts;
    private int passDirection, passLeft, probeUntil;
    private int approachUntil;
    private Pos landing, support;

    private Pos surveyed, previous, opening;
    private int turns, wallCuts;
    private boolean inside;
    private Exit edge;
    private boolean checked, mining;

    StrongholdSearch(Map<Pos, Boolean> frames) {
        this.frames = frames;
    }

    Controls step(Observation player, double x, double z) {
        if (bore == null) {
            bore = new Pos((int) Math.floor(x), Pos.feet(player).y(), (int) Math.floor(z));
            startBore(player);
        }
        observe(player);
        return switch (stage) {
            case DIG -> dig(player);
            case SCAN -> scan(player);
            case EXPLORE -> explore(player);
        };
    }

    private void observe(Observation player) {
        Pos here = Pos.feet(player);
        for (var face : player.view().blocks()) {
            Pos pos = Pos.of(face);
            String block = face.block();
            if (landmark(block) && landmarks.add(pos) && stage == Stage.DIG
                    && (contact == null || distance(pos, here) < distance(contact, here))) {
                contact = pos;
                approachUntil = player.tick() + 600;
                probe = Probe.DOWN;
            }
            if (stage == Stage.DIG && player.onGround() && face.face().equals("up")
                    && pos.y() == here.y() - 1 && pos.distance(player) < 1
                    && (support == null || support.y() != pos.y() || pos.distance(player) < support.distance(player))
                    && Navigator.dryGround(block) && !unsafe(block)) {
                support = pos;
            }
            if (passage != null && face.face().equals("up") && masonry(block)
                    && Math.abs(pos.y() + 1 - here.y()) <= 1 && pos.distance(player) < 2.5) {
                nearbyFloor = pos;
                floorSeen = player.tick();
            }
            if (stage == Stage.SCAN) {
                cleared.remove(pos);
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

    private static boolean masonry(String block) {
        return brick(block) || "minecraft:smooth_stone_slab".equals(block);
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
        landing = support = null;
        sweep = shifts = passLeft = 0;
        passage = null;
        probeUntil = player.tick() + 180;
        shaft.reset();
    }

    private void nextBore(Observation player) {
        bore = bore.offset(DX[boreDirection] * 8, 0, DZ[boreDirection] * 8);
        boreAttempts.clear();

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

    private Controls approach(Observation player, Pos here) {
        if (landing != null) {
            if (!player.onGround()) {
                return landing.aim(player).move(landing.distance(player) > 0.35, false);
            }
            if (player.y() > landing.y() + 1.1 && player.tick() < deadline) {
                return landing.aim(player).move(true, player.tick() >= deadline - 12);
            }
            landing = null;
            contact = null;
            previous = null;
            return beginScan(player);
        }

        if (player.tick() < approachUntil) {
            if (contact.y() > here.y() + 1) {
                if (lift == null) {
                    lift = new Pillar();
                }
                return lift.climb(player);
            }
            if (contact.y() < here.y()) {
                landing = roomBelow(player, here);
                if (landing != null) {
                    deadline = player.tick() + 25;
                    return landing.aim(player);
                }
                if (contact.distance(player) < 1.4 && player.tick() < probeUntil) {
                    return descend(player);
                }
            }
            if (contact.distance(player) > 1.5 && contact.distance(player) < 12) {
                return startPassage(player, contact.x() + 0.5, contact.z() + 0.5);
            }
        }
        focus = contact;
        contact = previous = null;
        passLeft = 0;
        shaft.reset();
        return beginScan(player);
    }

    private Controls dig(Observation player) {
        Pos here = Pos.feet(player);
        if (player.inWater() || player.inLava()) {
            shaft.reset();
            passage = null;
            passLeft = 0;
            return Controls.look(player.yaw(), -35).move(true, true);
        }
        if (landing != null || contact != null && player.onGround() && passage == null) {
            return approach(player, here);
        }

        if (probe == Probe.RISE) {
            if (player.onGround() && player.y() >= Math.min(bore.y() - 1, 38)) {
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
            if (player.onGround() && (bore.distance(player) < 0.9 || player.tick() >= probeUntil)) {
                startBore(player);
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

            boolean crossed = passage.crossed(player);
            if (!crossed) {
                passLeft = 0;
                passDirection = (passDirection + 1) % 4;
                shifts++;
                approachUntil = 0;
            }
            passage = null;
            shaft.reset();
            probeUntil = player.tick() + 180;
            // A familiar floor can lead to a new entrance even if every visible brick was recorded earlier.
            if (crossed && frames.isEmpty() && nearbyFloor != null
                    && player.tick() - floorSeen <= 12 && nearbyFloor.distance(player) < 2.5
                    && Math.abs(nearbyFloor.y() + 1 - here.y()) <= 1
                    && (!routes.containsKey(here) || choose(player) != null)) {
                previous = routes.containsKey(passageFrom) ? passageFrom : null;
                focus = nearbyFloor;
                contact = null;
                passLeft = 0;
                return beginScan(player);
            }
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
        boolean bottom = here.y() <= -54 || hit != null && hit.y() < here.y()
                && hit.block().equals("minecraft:bedrock");

        if (bottom || player.tick() >= probeUntil && shifts >= 3) {
            if (here.y() >= 38) {
                // A blocked shaft above the search depth says nothing about the eye fix.
                passDirection = (passDirection + 1) % 4;
                shifts = 0;
                passLeft = 3;
                probeUntil = player.tick() + 180;
                return player.still();
            }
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
        } else if (here.y() < 34 && bore.distance(player) > 1.3 && passLeft == 0 && shifts == 0
                && player.tick() >= boreAttempts.getOrDefault(here, 0)) {
            var move = startPassage(player, bore.x() + 0.5, bore.z() + 0.5);
            if (passage != null) {
                // Returning to this footing is not progress toward the same bore.
                boreAttempts.put(here, player.tick() + 600);
            }
            return move;
        }

        if (passLeft > 0) {
            return startPassage(player, player.x() + DX[passDirection] * 3,
                    player.z() + DZ[passDirection] * 3);
        }

        return descend(player);
    }

    private Controls startPassage(Observation player, double x, double z) {
        // A shaft can leave the player straddling a solid block and a hole.
        var down = Controls.look(player.yaw(), 90).sneaking();
        if (!Mining.aligned(player, down)) {
            return down;
        }
        Pos floor = below(Pos.feet(player));
        var hit = player.view().crosshair();
        if (!floor.matches(hit) || !hit.face().equals("up") || !Navigator.dryGround(hit.block())) {
            if (hit != null && hit.y() == floor.y() + 1 && Mining.falling(hit.block())) {
                return Mining.breakBlock(player).sneaking();
            }
            if (support != null && support.y() == floor.y() && support.distance(player) < 1
                    && !support.equals(floor)) {
                return support.aim(player).move(true, false).sneaking();
            }
            if (hit != null && Mining.vegetation(hit.block())) {
                return down.mine();
            }
            passLeft = 0;
            shifts++;
            approachUntil = 0;
            shaft.reset();
            return down;
        }
        if (passLeft > 0) {
            passLeft--;
        }
        passageFrom = Pos.feet(player);
        nearbyFloor = null;
        passage = new Passage();
        passage.start(player, x, z);
        return down;
    }

    private Controls descend(Observation player) {
        // Keep the same eye height while aiming and mining at the edge.
        var action = shaft.descend(player).sneaking();
        if (action.attack() && support != null && support.matches(player.view().crosshair())) {
            support = null;
        }
        if (action.forward() && support != null && support.y() == Pos.feet(player).y() - 1) {
            double yaw = Math.toRadians(action.yaw());
            double x = player.x() - 0.1 * Math.sin(yaw);
            double z = player.z() + 0.1 * Math.cos(yaw);
            if (Math.abs(x - support.x() - 0.5) > 0.66 || Math.abs(z - support.z() - 0.5) > 0.66) {
                shaft.reset();
                return support.aim(player).move(true, false).sneaking();
            }
        }
        return action;
    }

    private Pos roomBelow(Observation player, Pos here) {
        for (var face : player.view().blocks()) {
            Pos pos = Pos.of(face);
            if (face.face().equals("up") && masonry(face.block())
                    && pos.y() <= here.y() - 2 && pos.y() >= here.y() - (player.health() > 10 ? 6 : 4)
                    && pos.distance(player) < 1.15) {
                return pos;
            }
        }
        return null;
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

        while (turns < 8) {
            var aim = Controls.look((turns % 4) * 90f, turns < 4 ? 12 : 58);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            turns++;
        }

        if (tops.stream().filter(pos -> masonry(visible.get(pos))
                && Math.abs(pos.y() + 1 - here.y()) <= 1
                && pos.distance(player) < 5).count() >= 2) {
            inside = true;
        }

        var exits = new ArrayList<Exit>();

        for (int i = 0; i < 4; i++) {
            addExit(exits, here, player.y(), DX[i], DZ[i]);
        }

        for (var entry : visible.entrySet()) {
            Pos pos = entry.getKey();
            if (entry.getValue().equals("minecraft:spawner")
                    && distance(here, pos) < 4) {
                exits.add(new Exit(here, pos, true, 160));
            }
        }

        // A rescan at the edge of a tile may miss the next floor. Walking still requires a fresh floor hit.
        if (frames.isEmpty()) {
            for (var old : routes.getOrDefault(here, List.of())) {
                Pos to = old.to();
                if (old.mine() || !routes.containsKey(to) && !landmarks.contains(below(to))
                        || visible.containsKey(to) || visible.containsKey(to.offset(0, 1, 0))
                        || unsafe(visible.get(below(to)))) {
                    continue;
                }
                if (exits.stream().noneMatch(e -> e.to().x() == to.x() && e.to().z() == to.z())) {
                    exits.add(old);
                }
            }
        }
        addReturn(exits, here);
        routes.put(here, exits);
        stage = Stage.EXPLORE;
        return explore(player);
    }

    private void addReturn(List<Exit> exits, Pos here) {
        if (previous != null && !previous.equals(here) && distance(previous, here) < 1.8
                && exits.stream().noneMatch(e -> !e.mine() && e.to().equals(previous))) {
            exits.add(new Exit(here, previous, false, 0));
        }
    }

    private void addExit(List<Exit> exits, Pos from, double standingY, int dx, int dz) {
        Pos foot = from.offset(dx, 0, dz);
        Pos head = foot.offset(0, 1, 0);

        String lower = visible.get(foot);
        String upper = visible.get(head);

        if (unsafe(lower) || unsafe(upper)) {
            return;
        }

        if (barrier(upper) || barrier(lower)) {
            Pos target = barrier(upper) ? head : foot;
            int score = 85;
            if ("minecraft:iron_bars".equals(visible.get(target))) {
                Pos left = foot.offset(-dz, 0, dx);
                Pos right = foot.offset(dz, 0, -dx);
                score = open(left) || open(right) ? -60 : 40;
            }
            exits.add(new Exit(from, target, true, score));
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

        for (int dy = 1; dy >= -2; dy--) {
            Pos next = foot.offset(0, dy, 0);
            Pos floor = below(next);
            String block = visible.get(floor);
            boolean frame = frames.containsKey(floor);

            if (frame || tops.contains(floor) && block != null
                    && Navigator.dryGround(block) && !unsafe(block)) {

                boolean partial = block != null && (block.endsWith("_stairs") || block.endsWith("_slab"));
                if (dy == 1 && (next.y() - standingY > 1.25 && !partial && !frame
                        || visible.containsKey(from.offset(0, 2, 0))
                        || visible.containsKey(next.offset(0, 1, 0)))) {
                    break;
                }

                int score = frame ? 500 : masonry(block) ? 16 : 2;

                if (partial) {
                    score += 12;
                }

                for (int step = 2; step <= 6; step++) {
                    Pos ahead = from.offset(dx * step, dy, dz * step);
                    if (tops.contains(below(ahead)) && !routes.containsKey(ahead)) {
                        score += masonry(visible.get(below(ahead))) ? 6 : 1;
                    }
                    if (barrier(visible.get(ahead)) || barrier(visible.get(ahead.offset(0, 1, 0)))) {
                        score += 25;
                        break;
                    }
                    if (visible.containsKey(ahead.offset(0, 1, 0))) {
                        break;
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

    private boolean open(Pos feet) {
        return tops.contains(below(feet)) && masonry(visible.get(below(feet)))
                && !visible.containsKey(feet) && !visible.containsKey(feet.offset(0, 1, 0));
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
                if (exit.mine() && cleared.contains(exit.to())) {
                    continue;
                }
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
                    score -= Math.min(nearest, 20) * 15;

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
        int delay = blocked.containsKey(key) ? 4000 : 200;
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
                addReturn(routes.get(target), target);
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

            String block = visible.get(floor);
            double height = block != null && block.endsWith("_slab") ? 0.47 : onRim(target) ? 0.65 : 0.94;
            var aim = Pos.aim(player, floor.x() + 0.5 + dx * 0.12,
                    floor.y() + height, floor.z() + 0.5 + dz * 0.12);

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

            cleared.add(target);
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
