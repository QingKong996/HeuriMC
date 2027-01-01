package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class PearlSearch {
    private final Map<Pos, Integer> visits = new HashMap<>();
    private Pos destination;
    private Pos candidate;
    private Pos footing;
    private Pos area;
    private Pos previous;
    private Pos landing;
    private int moved;
    private int retreatUntil;
    private double bestScore;
    private double remaining;
    private float heading;
    private float bearing;
    private double furthest;
    private int turnAfter;
    private int detourUntil;
    private int progress;
    private int scan;
    private int scanAfter;
    private int lastStep;
    private Shaft shaft;
    private int descendAfter;
    private int descendUntil;
    private int lowerUntil;
    private int lowerY;
    private int targetY;
    private int retryShaft;
    private boolean forest;
    private boolean candidateForest;

    Controls step(Observation player, Navigator navigator, boolean onLand) {
        int now = player.tick();
        if (lastStep == 0) {
            bearing = Math.round(player.yaw() / 90) * 90;
            heading = bearing;
            furthest = projection(player);
            turnAfter = now + 2400;
            descendAfter = now + 750;
        }
        if (now - lastStep > 80) {
            progress = now;
            if (lastStep != 0) {
                turnAfter += now - lastStep;
            }
            scan = 0;
            scanAfter = now;
            shaft = null;
        }
        lastStep = now;
        var descent = descend(player, navigator, onLand);
        if (descent != null) {
            return descent;
        }
        if (player.onGround() && Pos.feet(player).distance(player) < 0.27) {
            footing = Pos.feet(player);
            if (onLand) {
                landing = footing;
            }
            if (area == null || area.distance(player) > 11 || Math.abs(area.y() - footing.y()) > 3) {
                previous = area;
                area = footing;
                moved = now;
            } else if (!onLand && now - moved > 650) {
                Pos back = previous != null && previous.distance(player) > 5
                        && Math.abs(previous.y() - player.y()) < 4 ? previous : landing;
                if (back != null && back.distance(player) > 3) {
                    destination = back;
                    remaining = destination.distance(player);
                    heading = back.aim(player).yaw();
                    detourUntil = now + 520;
                    retreatUntil = now + 300;
                    moved = progress = now;
                    scan = 0;
                    navigator.reset();
                }
            }
        }
        updateHeading(player);
        return travel(player, navigator);
    }

    private Controls descend(Observation player, Navigator navigator, boolean onLand) {
        int now = player.tick();
        boolean lower = now < lowerUntil && player.y() > lowerY + 6;
        boolean high = now >= descendAfter && !forest && player.y() > 74;
        if (shaft == null && onLand && now >= retryShaft && (lower || high) && player.onGround()
                && navigator.gap() == null && Pos.feet(player).distance(player) < 0.36
                && Mining.pickUses(player) > 100 && player.health() >= 16) {
            shaft = new Shaft();
            shaft.follow(Math.round(heading / 90) * 90);
            targetY = lower ? lowerY : 62;
            descendUntil = now + 950;
            retryShaft = now + 2300;
            progress = now;
            remaining = player.y();
            destination = null;
            navigator.reset();
        }
        if (shaft != null) {
            if (player.y() + 0.5 < remaining) {
                progress = now;
                remaining = player.y();
            }
            if (now < descendUntil && now - progress < 120 && player.y() > targetY && Mining.pickUses(player) >= 40
                    && player.health() >= 14 && !player.burning() && !player.inLava()) {
                return shaft.descend(player).sneaking();
            }
            shaft = null;
            scan = 0;
            scanAfter = now;
        }
        return null;
    }

    private void updateHeading(Observation player) {
        int now = player.tick();
        if (projection(player) > furthest + 8) {
            furthest = projection(player);
            turnAfter = now + 2400;
        } else if (now >= turnAfter) {
            bearing += 90;
            furthest = projection(player);
            turnAfter = now + 2400;
        }
        if (now >= detourUntil) {
            heading = bearing;
        }
    }

    private Controls travel(Observation player, Navigator navigator) {
        int now = player.tick();
        if (destination != null) {
            double distance = destination.distance(player);
            if (distance + 1 < remaining) {
                remaining = distance;
                progress = now;
            }
            if (distance <= 2.5 || now - progress > 220) {
                if (distance > 2.5) {
                    visits.put(region(destination), now);
                    heading += 103;
                    detourUntil = now + 300;
                }
                destination = null;
                scanAfter = now;
            }
        }
        if (now >= scanAfter && now >= retreatUntil && navigator.gap() == null && player.onGround()) {
            if (scan == 0) {
                visits.values().removeIf(tick -> now - tick >= 10500);
                candidate = null;
                bestScore = Double.NEGATIVE_INFINITY;
            } else {
                consider(player);
            }
            if (++scan <= 10) {
                return Controls.look(player.yaw() + 36, scan % 2 == 0 ? 14 : -2).sneaking();
            }
            scan = 0;
            scanAfter = now + 64;
            if (candidate != null && (destination == null || !forest && candidateForest)) {
                destination = candidate;
                forest = candidateForest;
                remaining = candidate.distance(player);
                progress = now;
            }
        }
        if (destination == null) {
            forest = false;
            double yaw = Math.toRadians(heading);
            destination = Pos.feet(player).offset((int) Math.round(-32 * Math.sin(yaw)),
                    0, (int) Math.round(32 * Math.cos(yaw)));
            remaining = destination.distance(player);
            progress = now;
        }
        visits.put(region(Pos.feet(player)), now);
        var move = navigator.toward(player, destination.x() + 0.5, destination.z() + 0.5, 1.5);
        if (player.onGround() && move.forward() && Explore.unsafe(player, move.yaw())) {
            visits.put(region(destination), now);
            heading = move.yaw() + 112;
            detourUntil = now + 320;
            destination = null;
            scanAfter = now;
            navigator.reset();
            if (footing != null && footing.distance(player) < 1.2 && footing.distance(player) > 0.28
                    && footing.y() == Pos.feet(player).y()) {
                return footing.aim(player).move(true, false).sneaking();
            }
            return Controls.look(heading, 36).sneaking();
        }
        return move;
    }

    private double projection(Observation player) {
        double yaw = Math.toRadians(bearing);
        return -player.x() * Math.sin(yaw) + player.z() * Math.cos(yaw);
    }

    boolean descending() {
        return shaft != null;
    }

    void lowerSighting(Observation player, Observation.SeenEntity sighting) {
        lowerY = Math.max(48, (int) Math.floor(sighting.hitY()) - 1);
        lowerUntil = player.tick() + 450;
    }

    private void consider(Observation player) {
        for (var face : player.view().blocks()) {
            boolean warped = face.block().equals("minecraft:warped_nylium")
                    || face.block().equals("minecraft:warped_stem")
                    || face.block().equals("minecraft:warped_wart_block");
            if (warped && Math.abs(face.y() - player.y()) < 7 && player.y() < 90) {
                descendAfter = player.tick() + 1400;
            }
            double rise = Math.abs(face.y() + 1 - player.y());
            if (!warped && (!face.face().equals("up") || !Navigator.dryGround(face.block())
                    || Mining.falling(face.block()) || rise > 5)) {
                continue;
            }
            Pos at = Pos.of(face);
            double distance = at.distance(player);
            var visited = visits.get(region(at));
            if (distance < 10 || visited != null && (!warped || player.tick() - visited < 1700)) {
                continue;
            }
            double align = Math.cos(Math.toRadians(at.aim(player).yaw() - heading));
            if (!warped && align < 0.45) {
                continue;
            }
            double score = align * 7 + Math.min(distance, 34) / 4 + (warped ? 24 - rise * 0.42 : -rise);
            if (score > bestScore) {
                candidate = at;
                candidateForest = warped;
                bestScore = score;
            }
        }
    }

    private static Pos region(Pos at) {
        return new Pos(Math.floorDiv(at.x(), 10), 0, Math.floorDiv(at.z(), 10));
    }
}
