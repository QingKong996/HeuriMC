package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

final class PearlSearch {
    private record Clearing(Pos ground, int seen) {}
    private record Sighting(Pos at, int seen) {}

    private final Map<Pos, Integer> visits = new HashMap<>();
    private final Map<Pos, Clearing> clearings = new HashMap<>();
    private final Map<Pos, Clearing> trails = new HashMap<>();
    private final Map<Pos, Sighting> sightings = new HashMap<>();
    private Pos destination;
    private Pos candidate;
    private Pos footing;
    private Pos area;
    private Pos previous;
    private Pos landing;
    private int narrowSince;
    private Pos patrolOrigin;
    private int patrolSince;
    private int extendUntil;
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
    private boolean blind;
    private boolean conserve;
    private int patrolRange;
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
    private boolean followSighting;
    private boolean candidateSighting;
    private int forestUntil;
    private int huntingUntil;
    private int scoutUntil;
    private int scoutAfter;
    private int huntStarted;
    private int lastYield;
    private int nextPatrol;
    private Pos emptyPatch;
    private int emptyUntil;
    private Pos lastSweep;
    private int pearls = -1;
    private int canopyUntil;
    private int crossingAfter;
    private int crossingUntil;
    private Pos crossingGoal;
    private Passage crossing;

    void notice(Observation player, Observation.BlockFace face) {
        if (!warped(face.block())) {
            return;
        }
        var at = Pos.of(face);
        double distance = at.distance(player);
        double dy = face.y() + 1 - player.y();
        if (dy < -5 && dy >= -16 && distance <= 24 && face.face().equals("up")
                && face.block().equals("minecraft:warped_nylium")) {
            if (lowerUntil == 0 || player.tick() >= lowerUntil + 300) {
                lowerY = Math.max(48, face.y() + 1);
                lowerUntil = player.tick() + 450;
            }
            return;
        }
        if (Math.abs(dy) > 6) {
            return;
        }
        if (distance <= 20) {
            forestUntil = player.tick() + 1200;
        }
        if (distance <= 40 && face.face().equals("up") && face.block().equals("minecraft:warped_nylium")) {
            clearings.put(region(at), new Clearing(at, player.tick()));
        }
    }

    private static boolean warped(String block) {
        return block.equals("minecraft:warped_nylium") || block.equals("minecraft:warped_stem")
                || block.equals("minecraft:warped_wart_block");
    }

    boolean inventory(Observation player) {
        int now = player.tick();
        int count = player.count("minecraft:ender_pearl");
        boolean gained = pearls >= 0 && count > pearls;
        if (gained) {
            lastYield = now;
            patrolSince = now;
            extendUntil = 0;
            nextPatrol = 0;
            emptyPatch = null;
            if (now < scoutAfter && inForest(player)) {
                startScout(now);
            }
        } else {
            expireHunt(player);
        }
        pearls = count;
        return gained;
    }

    private void expireHunt(Observation player) {
        int now = player.tick();
        if (huntStarted != 0 && now - Math.max(lastYield, huntStarted) >= 3000) {
            nextPatrol = now + 1200;
            emptyPatch = Pos.feet(player);
            emptyUntil = now + 9000;
            scoutUntil = 0;
            huntStarted = 0;
        }
    }

    private boolean avoidPatch(Observation player) {
        return player.tick() < nextPatrol || emptyPatch != null && player.tick() < emptyUntil
                && emptyPatch.distance(player) < 24 && Math.abs(emptyPatch.y() - player.y()) < 5
                && !nearbySighting(Pos.feet(player), player.tick());
    }

    boolean canHunt(Observation player) {
        return player.tick() >= nextPatrol && player.tick() >= retreatUntil;
    }

    boolean patrolHere(Observation player, boolean onLand) {
        int now = player.tick();
        if (shaft != null || crossingGoal != null || now < dropUntil || now < retreatUntil) {
            return true;
        }
        expireHunt(player);
        if (!inForest(player) || avoidPatch(player)) {
            return false;
        }
        if (huntStarted == 0) {
            huntStarted = now;
        }
        // Long-distance travel needs the same bridge reserves and landing checks as fortress exploration.
        if (!onLand && narrowSince > 0 && now - narrowSince >= 180
                && (now >= forestUntil || !supplied(player))) {
            nextPatrol = now + 520;
            scoutUntil = 0;
            turnAway(player);
            narrowSince = 0;
            return false;
        }
        return true;
    }

    Controls step(Observation player, Navigator navigator, boolean onLand, Predicate<Pos> walkable) {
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
            if (navigator.gap() == null) {
                destination = null;
            }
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
        conserve = Mining.pickUses(player) < 380 || Food.ready(player) < 35;
        if (onLand) {
            narrowSince = 0;
        } else if (narrowSince == 0) {
            narrowSince = now;
        }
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
                if (now < forestUntil) {
                    trails.put(region(footing), new Clearing(footing.offset(0, -1, 0), now));
                }
            }
            if (patrolOrigin == null || patrolOrigin.distance(player) >= 28) {
                patrolOrigin = footing;
                patrolSince = now;
                extendUntil = 0;
            } else if (now - patrolSince > 1800 && now >= retreatUntil && navigator.gap() == null) {
                // Walking back and forth on the same bridge can look like steady progress.
                patrolSince = now;
                extendUntil = now + 1100;
                destination = null;
                scan = 0;
                scanAfter = now;
                navigator.reset();
            }
            if (area == null || area.distance(player) > 11 || Math.abs(area.y() - footing.y()) > 3) {
                previous = area;
                area = footing;
                moved = now;
            } else if ((now - moved > (inForest(player) ? 1300 : 510)
                    || now < extendUntil && now - patrolSince > 100 && !blind && destination != null)
                    && now >= crossingAfter && now >= retreatUntil && (now >= scoutUntil || supplied(player))
                    && !(followSighting && destination != null)
                    && (now < extendUntil || !inForest(player) || onLand || landing == null || landing.distance(player) < 3)
                    && Mining.pickUses(player) > 50 && player.health() >= 16
                    && navigator.gap() == null) {
                float direction = !blind && destination != null ? destination.aim(player).yaw() : heading;
                double angle = Math.toRadians(Math.round(direction / 90) * 90);
                int length = inForest(player) || conserve ? 8 : 18;
                crossingGoal = footing.offset((int) Math.round(-length * Math.sin(angle)), 0,
                        (int) Math.round(length * Math.cos(angle)));
                crossingUntil = now + 820;
                crossingAfter = now + 1150;
                moved = now;
                scan = 0;
                destination = null;
                navigator.reset();
                return cross(player);
            } else if (!onLand && now >= retreatUntil && (now - moved > 650
                    || inForest(player) && now - narrowSince > 115 && now >= extendUntil)) {
                Pos back = !inForest(player) && previous != null && previous.distance(player) > 5
                        && Math.abs(previous.y() - player.y()) < 4 ? previous : landing;
                if (back != null && back.distance(player) > 3) {
                    destination = back;
                    followSighting = false;
                    blind = false;
                    remaining = destination.distance(player);
                    heading = back.aim(player).yaw();
                    detourUntil = now + 520;
                    retreatUntil = now + 225;
                    narrowSince = now;
                    moved = progress = now;
                    scan = 0;
                    navigator.reset();
                }
            }
        }
        updateHeading(player);
        return travel(player, navigator, walkable);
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

    boolean crossing(Observation player) {
        return bridging() || crossingGoal != null && player.tick() < crossingUntil && player.tick() - lastStep <= 80;
    }

    void retreat(Observation player, Pos refuge) {
        turnAway(player);
        // The last scan may have faced the bank already. Keep the actual retreat bearing.
        heading = refuge.aim(player).yaw();
        retreatUntil = player.tick() + 140;
        narrowSince = 0;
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
        boolean valleyDrop = inForest(player) && !hasLevelSighting(player, now)
                && now - Math.max(lastYield, moved) > 450;
        boolean lower = now < lowerUntil && player.y() > lowerY + 4 && (!inForest(player) || stranded || valleyDrop);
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

    private Controls travel(Observation player, Navigator navigator, Predicate<Pos> walkable) {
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
                sightings.values().removeIf(site -> now - site.seen() >= 600);
                clearings.values().removeIf(site -> now - site.seen() >= 9000);
                trails.values().removeIf(site -> now - site.seen() >= 14000);
                candidate = null;
                candidateSighting = false;
                bestScore = Double.NEGATIVE_INFINITY;
                patrolRange = now < scoutUntil ? supplied(player) ? 40 : 12 : 54;
            } else {
                consider(player);
            }
            if (++scan <= 10) {
                return Controls.look(player.yaw() + 36, scan % 2 == 0 ? 16 : 5).sneaking();
            }
            scan = 0;
            boolean repeated = lastSweep != null && lastSweep.distance(player) < 6
                    && Math.abs(lastSweep.y() - player.y()) < 2 && !nearbySighting(lastSweep, now);
            scanAfter = now + (repeated ? 80 : inForest(player) ? 32 : conserve ? 46 : 64);
            lastSweep = Pos.feet(player);
            patrol(player, clearings, 60);
            patrol(player, trails, 50);
            if (candidate != null && (destination == null || !forest && candidateForest
                    || candidateSighting && !followSighting
                    || blind && (now < extendUntil || conserve || now - progress > 50))) {
                destination = candidate;
                followSighting = candidateSighting;
                blind = false;
                forest = candidateForest;
                remaining = candidate.distance(player);
                progress = now;
            }
        }
        if (destination == null) {
            forest = false;
            followSighting = false;
            blind = true;
            double yaw = Math.toRadians(heading);
            int length = inForest(player) ? 9 : 32;
            destination = Pos.feet(player).offset((int) Math.round(-length * Math.sin(yaw)),
                    0, (int) Math.round(length * Math.cos(yaw)));
            remaining = destination.distance(player);
            progress = now;
        }
        visits.put(region(Pos.feet(player)), now);
        if (now >= retreatUntil && navigator.gap() == null
                && (followSighting || now < scoutUntil && !supplied(player))) {
            return approach(player, walkable);
        }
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

    // A distant clearing is a bearing. Each step still needs a witnessed floor.
    private Controls approach(Observation player, Predicate<Pos> walkable) {
        Pos here = Pos.feet(player);
        if (!player.onGround()) {
            return player.still().sneaking();
        }
        if (player.tick() - progress > 65) {
            visits.put(region(destination), player.tick());
            destination = null;
            scanAfter = player.tick();
            if (!supplied(player)) {
                nextPatrol = player.tick() + 520;
                scoutUntil = 0;
            }
            return player.still().sneaking();
        }
        int dx = destination.x() - here.x();
        int dz = destination.z() - here.z();
        Pos x = here.offset(Integer.signum(dx), 0, 0);
        Pos z = here.offset(0, 0, Integer.signum(dz));
        boolean alongX = Math.abs(dx) >= Math.abs(dz);
        Pos first = alongX ? x : z;
        Pos second = alongX ? z : x;
        Pos next = !first.equals(here) && walkable.test(first) ? first
                : !second.equals(here) && walkable.test(second) ? second : null;
        if (!walkable.test(here)) {
            return Controls.look(player.yaw(), 90).sneaking();
        }
        if (next == null || player.horizontalCollision()) {
            return destination.aim(player).pitch(56).sneaking();
        }
        var look = next.aim(player).pitch(46).sneaking();
        return Explore.unsafe(player, look.yaw()) ? look : look.move(true, false);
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

    private static boolean supplied(Observation player) {
        return player.count(item -> Mining.filler(item) && !Mining.falling(item)) >= 16;
    }

    // Stop beside a drop. A diagonal pickup never requires stepping across the corner.
    static Pos pickupStep(Pos here, Pos target, boolean diagonal, Predicate<Pos> walkable) {
        if (beside(here, target, diagonal)) {
            return here;
        }
        Pos detour = null;
        for (int i = 0; i < 4; i++) {
            Pos next = neighbor(here, i);
            if (!walkable.test(next)) {
                continue;
            }
            if (beside(next, target, diagonal)) {
                return next;
            }
            if (detour == null) {
                for (int j = 0; j < 4; j++) {
                    Pos end = neighbor(next, j);
                    if (!end.equals(here) && beside(end, target, diagonal) && walkable.test(end)) {
                        detour = next;
                        break;
                    }
                }
            }
        }
        return detour;
    }

    private static boolean beside(Pos at, Pos target, boolean diagonal) {
        int dx = Math.abs(at.x() - target.x());
        int dz = Math.abs(at.z() - target.z());
        return dx + dz <= 1 || diagonal && dx == 1 && dz == 1;
    }

    private static Pos neighbor(Pos at, int direction) {
        return switch (direction) {
            case 0 -> at.offset(1, 0, 0);
            case 1 -> at.offset(-1, 0, 0);
            case 2 -> at.offset(0, 0, 1);
            default -> at.offset(0, 0, -1);
        };
    }

    // Before the rods are ready, give a witnessed patch one visit. Only pickups extend it.
    boolean scout(Observation player) {
        int now = player.tick();
        if (now < retreatUntil) {
            return true;
        }
        if (avoidPatch(player)) {
            return false;
        }
        if (now < scoutUntil) {
            return inForest(player);
        }
        if (now < scoutAfter) {
            return false;
        }
        if (now < forestUntil && now < huntingUntil) {
            startScout(now);
            return true;
        }
        for (var patch : clearings.values()) {
            if (now - patch.seen() < 300 && patch.ground().distance(player) <= 40
                    && Math.abs(patch.ground().y() + 1 - player.y()) <= 4 && nearbySighting(patch.ground(), now)) {
                forestUntil = now + 1200;
                startScout(now);
                return true;
            }
        }
        int range = supplied(player) ? 40 : 12;
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:warped_nylium") && face.face().equals("up")
                    && Math.abs(face.y() + 1 - player.y()) <= 4 && Pos.of(face).distance(player) <= range) {
                notice(player, face);
                forestUntil = now + 1200;
                startScout(now);
                return true;
            }
        }
        return false;
    }

    private void startScout(int now) {
        if (huntStarted == 0) {
            huntStarted = now;
        }
        scoutUntil = now + 1400;
        scoutAfter = scoutUntil + 1000;
    }

    void lowerDrop(Observation player, Observation.SeenEntity pearl) {
        if (pearl.hitY() >= 36 && pearl.hitY() < player.y() - 3 && pearl.distance(player) < 20) {
            dropUntil = player.tick() + 480;
            dropY = (int) Math.floor(pearl.hitY());
        }
    }

    void sighting(Observation player, Observation.SeenEntity sighting) {
        if (sighting.hitY() < player.y() - 4) {
            if (lowerUntil == 0 || player.tick() >= lowerUntil + 450) {
                lowerY = Math.max(48, (int) Math.floor(sighting.hitY()) - 1);
                lowerUntil = player.tick() + 450;
            }
        } else if (sighting.hitY() >= player.y() - 1 && Math.abs(sighting.hitY() - player.eyeY()) < 4) {
            Pos at = new Pos((int) Math.floor(sighting.hitX()), (int) Math.floor(sighting.hitY()),
                    (int) Math.floor(sighting.hitZ()));
            var old = sightings.put(region(at), new Sighting(at, player.tick()));
            if (sighting.distance(player) <= 28 && canHunt(player)) {
                if (old == null || player.tick() - old.seen() > 300 || huntStarted == 0) {
                    huntingUntil = player.tick() + 1500;
                }
                if (huntStarted == 0) {
                    huntStarted = player.tick();
                }
            }
        }
    }

    private boolean hasLevelSighting(Observation player, int now) {
        for (var sight : sightings.values()) {
            if (now - sight.seen() < 300 && Math.abs(sight.at().y() - player.y()) <= 3) {
                return true;
            }
        }
        return false;
    }

    private boolean nearbySighting(Pos at, int now) {
        for (var sight : sightings.values()) {
            if (now - sight.seen() < 300 && Math.abs(sight.at().y() - at.y() - 2) <= 4
                    && Math.hypot(sight.at().x() - at.x(), sight.at().z() - at.z()) <= 12) {
                return true;
            }
        }
        return false;
    }

    // Alternate between open patches, giving the previous patch room to repopulate.
    private void patrol(Observation player, Map<Pos, Clearing> patches, double priority) {
        int now = player.tick();
        for (var entry : patches.entrySet()) {
            var at = entry.getValue().ground();
            double distance = at.distance(player);
            double rise = Math.abs(at.y() + 1 - player.y());
            int age = now - visits.getOrDefault(entry.getKey(), -10000);
            boolean sighted = nearbySighting(at, now);
            if (distance < 9 || distance > (sighted ? Math.max(40, patrolRange) : patrolRange)
                    || rise > 6 || age < (sighted ? 400 : now < extendUntil ? 3000 : 1700)) {
                continue;
            }
            double score = priority - Math.abs(distance - 32) * 0.65 - rise * 2 + Math.min(age, 1600) / 200.0;
            if (sighted) {
                score += 24;
            }
            if (score > bestScore) {
                bestScore = score;
                candidate = at;
                candidateForest = true;
                candidateSighting = sighted;
            }
        }
    }

    private void consider(Observation player) {
        Map<Pos, Integer> ground = new HashMap<>();
        for (var face : player.view().blocks()) {
            if (face.face().equals("up") && Math.abs(face.y() + 1 - player.y()) <= 3
                    && Navigator.dryGround(face.block()) && !Mining.falling(face.block())) {
                ground.merge(region(Pos.of(face)), 1, Integer::sum);
            }
        }
        for (var face : player.view().blocks()) {
            boolean warped = warped(face.block());
            if (warped && Math.abs(face.y() - player.y()) < 7) {
                descendAfter = player.tick() + 1400;
            }
            double rise = Math.abs(face.y() + 1 - player.y());
            if (!face.face().equals("up") || !Navigator.dryGround(face.block())
                    || Mining.falling(face.block()) || rise > (warped ? 6 : 5)) {
                continue;
            }
            Pos at = Pos.of(face);
            double distance = at.distance(player);
            if (face.block().equals("minecraft:warped_wart_block") && face.face().equals("up")
                    && rise < 0.5 && distance < 2) {
                canopyUntil = player.tick() + 160;
            }
            if (face.block().equals("minecraft:warped_nylium") && face.face().equals("up") && rise <= 6) {
                clearings.put(region(at), new Clearing(at, player.tick()));
                if (distance < 18) {
                    forestUntil = player.tick() + 1600;
                }
            }
            var visited = visits.get(region(at));
            int delay = player.tick() < extendUntil ? 3000 : 1700;
            if (distance < 10 || distance > patrolRange || inForest(player) && rise > 5
                    || visited != null && (!warped || player.tick() - visited < delay)) {
                continue;
            }
            double align = Math.cos(Math.toRadians(at.aim(player).yaw() - heading));
            if (!warped && align < (conserve ? 0.05 : 0.45)) {
                continue;
            }
            int width = Math.min(12, ground.getOrDefault(region(at), 0));
            double score = align * 9 + Math.min(distance, 34) / 4 + width * (conserve ? 0.8 : 0.4)
                    + (warped ? 25 - rise * 0.8 : -rise * 1.5);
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
