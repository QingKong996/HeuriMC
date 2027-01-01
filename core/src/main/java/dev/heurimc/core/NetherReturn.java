package dev.heurimc.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class NetherReturn {
    private final List<Pos> trail = new ArrayList<>();
    private final Map<Pos, Integer> index = new HashMap<>();
    private final Navigator navigator = new Navigator();
    private Pos gate;
    private boolean visible;
    private Pos goal;
    private int deadline;
    private int progress;
    private double best;
    private int failures;
    private boolean detour;
    private Passage crossing;
    private Pillar pillar;
    private Shaft shaft;
    private PortalBuilder alternate;
    private int retraced;
    private int buildBy;
    private int buildAfter;
    private Pos withdrawFrom;
    private int withdrawUntil;

    Pos gate() {
        return gate;
    }

    void withdraw(Observation player) {
        if (trail.size() > 3 && withdrawFrom == null) {
            withdrawFrom = Pos.feet(player);
            withdrawUntil = player.tick() + 950;
            clearRoute();
        }
    }

    private void clearRoute() {
        goal = null;
        crossing = null;
        pillar = null;
        shaft = null;
        retraced = failures = 0;
        navigator.reset();
    }

    boolean withdrawing() {
        return withdrawFrom != null;
    }

    void observe(Observation player, Fortress fortress, boolean returning) {
        visible = false;
        if (withdrawing() && (returning || player.inLava() || trail.size() < 2 || player.tick() >= withdrawUntil
                || player.onGround() && (withdrawFrom.distance(player) >= 23 || gate != null && gate.distance(player) < 7))) {
            withdrawFrom = null;
            clearRoute();
        }
        if (player.inLava() && returning) {
            clearRoute();
        }
        for (var face : player.view().blocks()) {
            if (!face.block().equals("minecraft:nether_portal")) {
                continue;
            }
            var seen = Pos.of(face);
            if (gate == null || alternate != null && seen.distance(player) < 4 && gate.distance(player) > 6) {
                // A replay may first encounter an actual portal well after spawning.
                trim(0);
                gate = seen;
                goal = null;
            }
            if (Math.abs(seen.x() - gate.x()) + Math.abs(seen.z() - gate.z()) > 2
                    || Math.abs(seen.y() - gate.y()) > 3) {
                continue;
            }
            visible = true;
            if (player.onGround() && seen.distance(player) < 0.35
                    && Math.abs(seen.y() - player.eyeY()) <= 1) {
                gate = Pos.feet(player);
            } else if (seen.y() < gate.y() || seen.y() == gate.y() && seen.distance(player) < gate.distance(player)) {
                gate = seen;
            }
        }
        if (returning || withdrawing() || !player.onGround() || player.inLava() || player.inWater() || player.burning()) {
            return;
        }
        var here = Pos.feet(player);
        if (here.distance(player) >= 0.48 || !fortress.firm(player, here)) {
            return;
        }
        var previous = index.get(here);
        if (previous == null) {
            index.put(here, trail.size());
            trail.add(here);
        } else {
            trim(previous + 1);
        }
    }

    private void trim(int size) {
        while (trail.size() > size) {
            index.remove(trail.removeLast());
        }
    }

    Controls step(Observation player, Fortress fortress) {
        int now = player.tick();
        var here = Pos.feet(player);
        if (retraced == 0) {
            retraced = now;
        }
        if (visible && gate.distance(player) < 0.3 && Math.abs(player.y() - gate.y()) < 1.5) {
            return player.still();
        }
        if (player.onGround() && !player.inLava() && !player.burning() && here.distance(player) < 0.46
                && fortress.firm(player, here)
                && (crossing == null || crossing.gap() == null || crossing.crossed(player))) {
            var reached = index.get(here);
            if (reached != null) {
                // Only the actual landing can commit a shortcut, including after a fall.
                trim(reached);
                retraced = now;
                failures = 0;
                goal = null;
            } else if (detour && here.equals(goal)) {
                failures++;
                goal = null;
            }
        }
        if (!withdrawing() && (alternate != null || !visible && (gate == null || now - retraced > 1800
                || gate.distance(player) > 240))) {
            var build = alternative(player, fortress, here);
            if (build != null) {
                return build;
            }
        }
        if (withdrawing() && trail.size() < 2) {
            return player.still().sneaking();
        }
        if (gate == null && trail.isEmpty()) {
            // A replay's first safe landing is not evidence of a return portal.
            return Controls.look(player.yaw() + 45, 5).sneaking();
        }
        if (goal == null) {
            goal = choose(player, fortress, here);
            deadline = now + 185;
            progress = now;
            best = Double.POSITIVE_INFINITY;
            crossing = null;
            pillar = null;
            shaft = null;
        }
        double distance = goal.distance(player);
        int dy = goal.y() - here.y();
        double remaining = Math.hypot(distance, dy);
        if (player.onGround() && remaining + 0.35 < best) {
            best = remaining;
            progress = now;
        }
        if (now >= deadline || now - progress > 105 || remaining > best + 3) {
            return retry(player, dy > 2 && remaining > best + 3);
        }
        var action = advance(player, fortress, here, distance, dy);
        if (action == null || action.attack() && unsafeBreak(player)) {
            return retry(player, false);
        }
        return action;
    }

    private Controls alternative(Observation player, Fortress fortress, Pos here) {
        int now = player.tick();
        if (alternate == null) {
            if (now < buildAfter || player.count("minecraft:obsidian") < 10
                    || player.count("minecraft:flint_and_steel") == 0 || player.count(Mining::filler) < 11
                    || Mining.pickUses(player) < 8 || !player.onGround() || !fortress.firm(player, here)
                    || player.burning() || player.inLava() || player.health() < 14 || Combat.immediateThreat(player)
                    || crossing != null || pillar != null || shaft != null || navigator.gap() != null) {
                return null;
            }
            alternate = new PortalBuilder();
            buildBy = now + 2800;
            goal = null;
            navigator.reset();
        }
        if (now < buildBy) {
            var action = alternate.step(player);
            if (action != null) {
                return action;
            }
        }
        alternate = null;
        buildAfter = now + 420;
        return null;
    }

    private Controls retry(Observation player, boolean fell) {
        goal = null;
        crossing = null;
        pillar = null;
        failures = fell ? 0 : failures + 1;
        navigator.reset();
        return Controls.look(player.yaw() + 65, 42).sneaking();
    }

    private Pos choose(Observation player, Fortress fortress, Pos here) {
        detour = false;
        var next = trail.isEmpty() ? gate : trail.getLast();
        if (failures % 3 == 2) {
            // Change the approach to a frame, a sealed breach or a blocked vertical column.
            int direction = Math.round(next.aim(player).yaw() / 90) * 90;
            int side = failures % 2 == 0 ? 90 : -90;
            for (int turn : new int[]{side, -side, 180}) {
                double angle = Math.toRadians(direction + turn);
                var at = here.offset((int) Math.round(-Math.sin(angle)), 0, (int) Math.round(Math.cos(angle)));
                if (fortress.firm(player, at)) {
                    detour = true;
                    return at;
                }
            }
        }
        if (trail.isEmpty() || failures % 3 == 1) {
            return next;
        }
        if (visible && gate.distance(player) < 4 && Math.abs(gate.y() - player.y()) <= 1.5) {
            return gate;
        }
        // After a drop, look for a nearby lower leg before spending blocks to climb.
        int lookAhead = Math.abs(next.y() - player.y()) > 2 ? 48 : 16;
        for (int i = Math.max(0, trail.size() - lookAhead); i < trail.size() - 1; i++) {
            var mark = trail.get(i);
            if (Math.abs(mark.y() - player.y()) > 1) {
                continue;
            }
            // If the last landing is inaccessible, try another walked point just beyond it.
            if (mark.distance(player) <= 5 && fortress.firm(player, mark)
                    || failures >= 3 && i >= trail.size() - 5 && mark.distance(player) <= 3) {
                return mark;
            }
        }
        return next;
    }

    private Controls advance(Observation player, Fortress fortress, Pos here, double distance, int dy) {
        if (!player.onGround() && (pillar != null || shaft != null)) {
            var stack = player.find(Mining::filler);
            return pillar != null && stack != null ? pillar.rise(player, stack) : player.still();
        }
        if (crossing != null) {
            var action = crossing.advance(player);
            if (action != null || !crossing.crossed(player)) {
                return action;
            }
            crossing = null;
            progress = player.tick();
            navigator.reset();
        }
        if (!detour && visible && Math.abs(gate.y() - here.y()) <= 1
                && Math.abs(gate.x() - here.x()) + Math.abs(gate.z() - here.z()) <= 1) {
            var aim = gate.aim(player).pitch(20);
            if (gate.y() < here.y() && fortress.firm(player, gate)) {
                return aim.move(true, false);
            }
            return aim.move(true, player.onGround() && gate.y() > here.y() && gate.distance(player) < 1.5).sneaking();
        }
        int stalled = player.tick() - progress;
        if (goal.equals(gate) && !visible && Math.abs(dy) <= 1) {
            if (distance < 0.45) {
                return Controls.look(player.yaw() + 45, 5).sneaking();
            }
            if (distance < 1.8 && stalled < 3) {
                return gate.aim(player).pitch(10).sneaking();
            }
        }
        boolean vertical = here.x() == goal.x() && here.z() == goal.z() || Math.abs(dy) >= 2 && distance < 2.2;
        if (player.onGround() && !player.burning() && !player.inLava()) {
            boolean firm = fortress.firm(player, here);
            var stack = player.find(Mining::filler);
            if (dy > 0 && (firm && vertical || pillar != null) && stack != null) {
                if (pillar == null) {
                    navigator.reset();
                    pillar = new Pillar();
                }
                return pillar.rise(player, stack);
            }
            pillar = null;
            if (dy < 0 && (firm && vertical || shaft != null) && Mining.pickUses(player) > 8) {
                if (shaft == null) {
                    navigator.reset();
                    shaft = new Shaft();
                    shaft.follow(Math.round(goal.aim(player).yaw() / 90) * 90);
                }
                return shaft.descend(player).sneaking();
            }
            shaft = null;
            boolean repair = failures % 3 == 1 && dy == 0 && distance < 3 && stalled >= 8;
            if ((stalled >= 36 || repair) && navigator.gap() == null) {
                if (detour || !trail.isEmpty() && !goal.equals(trail.getLast()) && failures == 0) {
                    return null;
                }
                if (!firm || here.distance(player) >= 0.56 || goal.x() == here.x() && goal.z() == here.z()) {
                    return null;
                }
                crossing = new Passage();
                crossing.start(player, goal.x() + 0.5, goal.z() + 0.5, true);
                return crossing.advance(player);
            }
        }
        var walk = navigator.toward(player, goal.x() + 0.5, goal.z() + 0.5, 0.18);
        if (walk.jump() && walk.forward() && player.onGround()) {
            double angle = Math.toRadians(walk.yaw());
            var ahead = new Pos((int) Math.floor(player.x() - Math.sin(angle)), here.y(),
                    (int) Math.floor(player.z() + Math.cos(angle)));
            if (!fortress.firm(player, ahead) && !fortress.firm(player, ahead.offset(0, 1, 0))) {
                return walk.move(false, false).pitch(45).sneaking();
            }
        }
        return walk;
    }

    private boolean unsafeBreak(Observation player) {
        var hit = player.view().crosshair();
        if (hit == null || player.view().targeted() != null) {
            return true;
        }
        String block = hit.block();
        if (Mining.vegetation(block)) {
            return false;
        }
        if (Mining.pickUses(player) <= 8 || !Navigator.dryGround(block) || Mining.falling(block)
                || block.endsWith("obsidian") || block.contains("gold") || block.equals("minecraft:bedrock")) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (Math.abs(face.x() - hit.x()) + Math.abs(face.y() - hit.y()) + Math.abs(face.z() - hit.z()) == 1
                    && (Mining.liquid(face.block()) || face.y() > hit.y() && Mining.falling(face.block()))) {
                return true;
            }
        }
        return false;
    }
}
