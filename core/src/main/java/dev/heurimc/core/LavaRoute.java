package dev.heurimc.core;

import java.util.ArrayList;
import java.util.List;

final class LavaRoute {
    private final List<Pos> trail = new ArrayList<>();
    private final Navigator navigator = new Navigator();
    private Pos lake;
    private int deadline;
    private int progress;
    private int inspect;

    void observe(Observation player) {
        if (!player.onGround() || player.inWater() || player.inLava()) {
            return;
        }
        Pos here = Pos.feet(player);
        Pos nearest = null;
        double range = 5.5;
        int pool = 0;
        for (var face : player.view().blocks()) {
            if (!face.face().equals("up") || face.y() < here.y() - 2 || face.y() >= here.y()
                    || !(face.block().equals("minecraft:lava") || face.block().equals("minecraft:obsidian"))) {
                continue;
            }
            Pos tile = Pos.of(face);
            double distance = tile.distance(player);
            if (distance < 9) {
                pool++;
            }
            if (distance < range) {
                nearest = tile;
                range = distance;
            }
        }
        if (nearest != null && pool >= 4) {
            lake = nearest;
            trail.clear();
            deadline = 0;
            inspect = 0;
        }
        if (lake == null || !trail.isEmpty() && here.equals(trail.getLast())) {
            return;
        }
        int previous = trail.lastIndexOf(here);
        if (previous >= 0) {
            trail.subList(previous + 1, trail.size()).clear();
        } else if (trail.size() >= 240 || Math.abs(here.y() - lake.y()) > 10) {
            clear();
        } else {
            trail.add(here);
        }
    }

    void found(Observation player) {
        if (lake != null && lake.distance(player) < 9) {
            clear();
        }
    }

    Controls backtrack(Observation player) {
        if (lake == null) {
            return null;
        }
        int now = player.tick();
        if (deadline == 0) {
            deadline = now + 450 + 26 * trail.size();
            progress = now;
        }
        if (now >= deadline || now - progress > 240 || player.inWater() || Math.abs(player.y() - lake.y()) > 10) {
            clear();
            return null;
        }
        Pos here = Pos.feet(player);
        for (int i = trail.size() - 1; i >= 0 && i >= trail.size() - 10; --i) {
            Pos at = trail.get(i);
            if (at.y() == here.y() && at.distance(player) < 0.85) {
                trail.subList(i, trail.size()).clear();
                progress = now;
                break;
            }
        }
        if (trail.isEmpty()) {
            if (++inspect > 15) {
                clear();
                return null;
            }
            return inspect < 5 ? lake.aim(player).sneaking() : Controls.look(player.yaw() + 45, 38).sneaking();
        }
        Pos waypoint = trail.getLast();
        if (waypoint.distance(player) > 5 || Math.abs(waypoint.y() - here.y()) > 1) {
            clear();
            return null;
        }
        for (int i = trail.size() - 2; i >= 0 && i >= trail.size() - 6; --i) {
            Pos step = trail.get(i);
            if (step.y() != here.y() || step.x() != here.x() && step.z() != here.z()) {
                break;
            }
            waypoint = step;
        }
        return navigator.toward(player, waypoint.x() + 0.5, waypoint.z() + 0.5, 0.32);
    }

    private void clear() {
        lake = null;
        trail.clear();
        navigator.reset();
    }
}
