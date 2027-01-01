package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class PearlSearch {
    private record Clearing(Pos ground, int seen) {}

    private final Map<Pos, Integer> visits = new HashMap<>();
    private final Map<Pos, Clearing> clearings = new HashMap<>();
    private final Map<Pos, Integer> sightings = new HashMap<>();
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
    private int dropUntil;
    private int dropY;
    private int targetY;
    private int retryShaft;
    private boolean forest;
    private boolean candidateForest;
    private int forestUntil;
    private int huntingUntil;
    private int canopyUntil;
    private int crossingAfter;
    private int crossingUntil;
    private Pos crossingGoal;
    private Passage crossing;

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
            crossing = null;
            crossingGoal = null;
            if (lastStep == 0 || now - lastStep > 450) {
                moved = now;
            }
        }
        lastStep = now;
        if (crossingGoal != null) {
            return cross(player);
        }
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
            } else if (now - moved > (inForest(player) ? 1300 : 510) && now >= crossingAfter && now >= retreatUntil
                    && Mining.pickUses(player) > 50 && player.health() >= 16
                    && navigator.gap() == null) {
                float direction = forest && destination != null ? destination.aim(player).yaw() : heading;
                double angle = Math.toRadians(Math.round(direction / 90) * 90);
                int length = inForest(player) ? 8 : 18;
                crossingGoal = footing.offset((int) Math.round(-length * Math.sin(angle)), 0,
                        (int) Math.round(length * Math.cos(angle)));
                crossingUntil = now + 820;
                crossingAfter = now + 1150;
                moved = now;
                scan = 0;
                destination = null;
                navigator.reset();
                return cross(player);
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

    private Controls cross(Observation player) {
        int now = player.tick();
        if (now < crossingUntil && player.health() >= 14 && !player.inLava() && !player.burning()
                && Mining.pickUses(player) > 35) {
            if (crossing != null) {
                var action = crossing.advance(player);
                if (action != null) {
                    return action.sneaking();
                }
                if (!crossing.crossed(player)) {
                    crossingGoal = null;
                }
            }
            if (crossingGoal != null && crossingGoal.distance(player) > 0.6 && player.onGround()) {
                crossing = new Passage();
                crossing.start(player, crossingGoal.x() + 0.5, crossingGoal.z() + 0.5);
                return player.still().sneaking();
            }
        }
        crossing = null;
        crossingGoal = null;
        scanAfter = now;
        return player.still().sneaking();
    }

    boolean bridging() {
        return crossing != null && crossing.gap() != null;
    }

    void turnAway(Observation player) {
        shaft = null;
        crossing = null;
        crossingGoal = null;
        crossingAfter = player.tick() + 400;
        destination = null;
        heading = player.yaw() + 160;
        detourUntil = player.tick() + 450;
        scan = 0;
        scanAfter = player.tick() + 50;
    }

    private Controls descend(Observation player, Navigator navigator, boolean onLand) {
        int now = player.tick();
        boolean stranded = now < canopyUntil && now - moved > 1200;
        boolean lower = now < lowerUntil && player.y() > lowerY + 4 && (!inForest(player) || stranded);
        boolean dropped = now < dropUntil && player.y() > dropY + 3;
        boolean high = now >= descendAfter && !forest && player.y() > 74 && !inForest(player);
        if (shaft == null && onLand && now >= retryShaft && (dropped || lower || high) && player.onGround()
                && navigator.gap() == null && Pos.feet(player).distance(player) < 0.36
                && Mining.pickUses(player) > 100 && player.health() >= 16) {
            shaft = new Shaft();
            shaft.follow(Math.round(heading / 90) * 90);
            targetY = dropped ? dropY : lower ? Math.max(lowerY, Pos.feet(player).y() - 12) : 62;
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
                sightings.values().removeIf(tick -> now - tick >= 9000);
                clearings.values().removeIf(site -> now - site.seen() >= 9000);
                candidate = null;
                bestScore = Double.NEGATIVE_INFINITY;
            } else {
                consider(player);
            }
            if (++scan <= 10) {
                return Controls.look(player.yaw() + 36, scan % 2 == 0 ? 14 : -2).sneaking();
            }
            scan = 0;
            scanAfter = now + (inForest(player) ? 32 : 64);
            patrol(player);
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
        if (player.onGround() && move.forward() && !(move.sneak() && navigator.gap() != null)
                && Explore.unsafe(player, move.yaw())) {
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

    boolean inForest(Observation player) {
        return player.tick() < forestUntil || player.tick() < huntingUntil;
    }

    void lowerDrop(Observation player, Observation.SeenEntity pearl) {
        if (pearl.hitY() >= 36 && pearl.hitY() < player.y() - 3 && pearl.distance(player) < 20) {
            dropUntil = player.tick() + 480;
            dropY = (int) Math.floor(pearl.hitY());
        }
    }

    void sighting(Observation player, Observation.SeenEntity sighting) {
        if (sighting.hitY() < player.y() - 4) {
            lowerY = Math.max(48, (int) Math.floor(sighting.hitY()) - 1);
            lowerUntil = player.tick() + 450;
        } else if (Math.abs(sighting.hitY() - player.eyeY()) < 4) {
            Pos at = new Pos((int) Math.floor(sighting.hitX()), (int) Math.floor(sighting.hitY()),
                    (int) Math.floor(sighting.hitZ()));
            sightings.put(region(at), player.tick());
            huntingUntil = player.tick() + 1500;
        }
    }

    // Alternate between open patches, giving the previous patch room to repopulate.
    private void patrol(Observation player) {
        int now = player.tick();
        for (var entry : clearings.entrySet()) {
            var at = entry.getValue().ground();
            double distance = at.distance(player);
            double rise = Math.abs(at.y() + 1 - player.y());
            int age = now - visits.getOrDefault(entry.getKey(), -10000);
            if (distance < 9 || distance > 54 || rise > 4 || age < 260) {
                continue;
            }
            double score = 48 - Math.abs(distance - 32) * 0.65 - rise * 2 + Math.min(age, 1600) / 200.0;
            if (sightings.containsKey(entry.getKey())) {
                score += 12;
            }
            if (score > bestScore) {
                bestScore = score;
                candidate = at;
                candidateForest = true;
            }
        }
    }

    private void consider(Observation player) {
        for (var face : player.view().blocks()) {
            boolean warped = face.block().equals("minecraft:warped_nylium")
                    || face.block().equals("minecraft:warped_stem")
                    || face.block().equals("minecraft:warped_wart_block");
            if (warped && Math.abs(face.y() - player.y()) < 7) {
                descendAfter = player.tick() + 1400;
            }
            double rise = Math.abs(face.y() + 1 - player.y());
            if (!warped && (!face.face().equals("up") || !Navigator.dryGround(face.block())
                    || Mining.falling(face.block()) || rise > 5)) {
                continue;
            }
            Pos at = Pos.of(face);
            double distance = at.distance(player);
            if (face.block().equals("minecraft:warped_wart_block") && face.face().equals("up")
                    && rise < 0.5 && distance < 2) {
                canopyUntil = player.tick() + 160;
            }
            if (face.block().equals("minecraft:warped_nylium") && face.face().equals("up") && rise <= 5) {
                clearings.put(region(at), new Clearing(at, player.tick()));
                if (distance < 18) {
                    forestUntil = player.tick() + 1600;
                }
            }
            var visited = visits.get(region(at));
            if (distance < 10 || visited != null && (!warped || player.tick() - visited < 1700)) {
                continue;
            }
            double align = Math.cos(Math.toRadians(at.aim(player).yaw() - heading));
            if (!warped && align < 0.45) {
                continue;
            }
            double score = align * 7 + Math.min(distance, 34) / 4 + (warped ? 20 - rise * 0.8 : -rise);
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
