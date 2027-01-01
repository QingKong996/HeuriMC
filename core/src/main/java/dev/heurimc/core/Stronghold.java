package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Stronghold {
    private static final String EYE = "minecraft:ender_eye";
    private static final String PROJECTILE = "minecraft:eye_of_ender";
    private static final String FRAME = "minecraft:end_portal_frame";
    private static final String PORTAL = "minecraft:end_portal";

    private enum Stage { THROW, TRACK, TRAVEL, DIG }

    private record Bearing(double x, double z, double dx, double dz) {
        double along(double px, double pz) {
            return dx * (px - x) + dz * (pz - z);
        }

        double side(double px, double pz) {
            return dx * (pz - z) - dz * (px - x);
        }

        boolean consistent(double px, double pz) {
            double distance = along(px, pz);
            return distance > 0 && Math.abs(side(px, pz)) < distance * 0.017 + 0.25;
        }
    }

    private final Navigator navigator = new Navigator();
    private final Pillar lookout = new Pillar();
    private final Pillar surface = new Pillar();
    private final Waterfall waterfall = new Waterfall();
    private final List<Bearing> bearings = new ArrayList<>();
    private final Map<Pos, Boolean> frames = new HashMap<>();
    private final Map<Pos, Integer> retry = new HashMap<>();
    private final Map<Pos, Integer> rimVisits = new HashMap<>();
    private final StrongholdSearch search = new StrongholdSearch(frames);
    private Stage stage = Stage.THROW;
    private int waitUntil, roamUntil, deadline;
    private int launched, initialEyes, lastSeen;
    private int climbUntil;
    private int surveyHeight;
    private double originX, originY, originZ;
    private double eyeX, eyeY, eyeZ, flightDistance;
    private double sumX, sumZ;
    private double dropX, dropZ;
    private boolean diving, dropped;
    private double fixX, fixZ, uncertainty = Double.POSITIVE_INFINITY;
    private double goalX, goalZ, remaining;
    private double bypassX, bypassZ;
    private int bypassUntil, stalls;
    private int surfaceUntil, surfaceAfter, miningTicks;
    private Pos lastBank;
    private boolean seekBank;
    private boolean descend;
    private Pos portal, rim;
    private int rimUntil, rimTurns;
    private int entryTick = -1;

    static boolean activePortal(Observation player) {
        return player.view().blocks().stream().anyMatch(face -> PORTAL.equals(face.block())
                && Pos.of(face).distance(player) < 4.5 && Math.abs(face.y() + 1 - player.y()) < 2);
    }

    boolean entering(Observation player) {
        return entryTick == player.tick();
    }

    boolean travelling() {
        return stage == Stage.TRAVEL;
    }

    boolean crossing(Observation player) {
        return stage == Stage.THROW || stage == Stage.TRACK || stage == Stage.TRAVEL
                && (!seekBank || lastBank != null && lastBank.distance(player) > 3);
    }

    Controls descendCliff(Observation player) {
        return waterfall.step(player);
    }

    Controls step(Observation player) {
        for (var face : player.view().blocks()) {
            observe(face);
        }
        if (stage != Stage.DIG && player.onGround() && !player.inWater() && !seekBank) {
            lastBank = Pos.feet(player);
        }
        if (player.tick() < waitUntil) {
            return player.still();
        }
        boolean nearby = frames.keySet().stream().anyMatch(frame -> frame.distance(player) < 4.5
                && frame.y() <= player.y() + 0.5 && frame.y() > player.y() - 3);
        if (portal != null || nearby) {
            return activate(player);
        }
        if (!frames.isEmpty() || stage == Stage.THROW && player.y() < 50
                && player.view().blocks().stream().anyMatch(face -> face.block().endsWith("stone_bricks"))) {
            stage = Stage.DIG;
        }
        return switch (stage) {
            case THROW -> launch(player);
            case TRACK -> track(player);
            case TRAVEL -> travel(player);
            case DIG -> search.step(player, descend ? goalX : player.x(), descend ? goalZ : player.z());
        };
    }

    private void observe(BlockFace face) {
        if (FRAME.equals(face.block())) {
            Pos frame = Pos.of(face);
            if (face.eye() != null || !frames.containsKey(frame)) {
                frames.put(frame, face.eye());
            }
        } else if (portal == null && PORTAL.equals(face.block())) {
            portal = Pos.of(face);
        }
    }

    private Controls launch(Observation player) {
        if (player.count(EYE) <= 12) {
            if (Double.isFinite(uncertainty)) {
                return route(player, fixX, fixZ, true);
            }
            if (player.count(EYE) <= 10) {
                if (!bearings.isEmpty()) {
                    var last = bearings.getLast();
                    return route(player, player.x() + last.dx() * 140, player.z() + last.dz() * 140, false);
                }
                return navigator.wander(player);
            }
        }
        if (player.tick() < roamUntil) {
            return navigator.wander(player);
        }
        if (player.tick() < climbUntil && (!player.onGround() || player.y() < surveyHeight)
                && !player.inWater() && player.find(Mining::filler) != null) {
            return lookout.climb(player);
        }
        if (!player.onGround() && !player.inWater()) {
            return player.still();
        }
        var eyes = player.find(EYE::equals);
        if (eyes.slot() != player.selectedSlot()) {
            return Crafting.equip(player, eyes.slot());
        }
        float yaw = Double.isFinite(uncertainty)
                ? Pos.aim(player, fixX, player.eyeY(), fixZ).yaw() : player.yaw();
        var aim = Controls.look(yaw, -52);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        if (player.onGround() && player.tick() >= climbUntil && player.find(Mining::filler) != null) {
            for (var face : player.view().blocks()) {
                if (face.block().endsWith("_leaves") && face.y() >= player.eyeY()
                        && Pos.of(face).distance(player) < 7) {
                    surveyHeight = Math.min((int) player.y() + 6, face.y() + 2);
                    climbUntil = player.tick() + 225;
                    return lookout.climb(player);
                }
            }
        }
        if (player.view().crosshair() != null) {
            if (Mining.vegetation(player.view().crosshair().block())) {
                return aim.mine();
            }
            if (player.find(Mining::filler) != null && player.onGround()) {
                surveyHeight = Pos.feet(player).y() + 6;
                climbUntil = player.tick() + 260;
                return lookout.climb(player);
            }
            roamUntil = player.tick() + 30;
            return navigator.wander(player);
        }
        originX = eyeX = player.x();
        originY = eyeY = player.y();
        originZ = eyeZ = player.z();
        initialEyes = player.count(EYE);
        launched = player.tick();
        lastSeen = launched - 10;
        flightDistance = 0;
        sumX = sumZ = 0;
        diving = dropped = false;
        stage = Stage.TRACK;
        return aim.interact();
    }

    private Controls track(Observation player) {
        int age = player.tick() - launched;
        for (var entity : player.view().entities()) {
            double distance = Math.hypot(entity.hitX() - originX, entity.hitZ() - originZ);
            if (PROJECTILE.equals(entity.type()) && distance < 22) {
                lastSeen = player.tick();
                diving |= entity.hitY() < originY + 0.3;
                if (distance > 6) {
                    sumX += entity.hitX() - originX;
                    sumZ += entity.hitZ() - originZ;
                }
                if (distance > flightDistance) {
                    flightDistance = distance;
                    eyeX = entity.hitX();
                    eyeY = entity.hitY();
                    eyeZ = entity.hitZ();
                }
            } else if (EYE.equals(entity.item()) && distance < 22 && age > 45) {
                dropped = true;
                dropX = entity.hitX();
                dropZ = entity.hitZ();
            }
        }
        if (age > 16 && flightDistance == 0 && player.count(EYE) >= initialEyes) {
            stage = Stage.THROW;
            roamUntil = player.tick() + 20;
            return player.still();
        }
        if (age < 76 && !dropped) {
            int lost = player.tick() - lastSeen;
            if (flightDistance < 1.5 && lost > 1) {
                return Controls.look(player.yaw() + 45, age < 9 ? 48 : age < 18 ? 5 : -25);
            }
            var aim = Pos.aim(player, eyeX, eyeY, eyeZ);
            if (lost <= 1 || diving) {
                return aim;
            }
            float pitch = Math.max(-38, aim.pitch() - Math.min(25, lost * 1.5f));
            return Controls.look(aim.yaw() + (age % 3 - 1) * 1.2f, pitch);
        }
        if (age < (dropped || player.inWater() ? 265 : 180)
                && player.count(EYE) < initialEyes && (dropped || !diving && flightDistance > 2)) {
            double x = dropped ? dropX : eyeX;
            double z = dropped ? dropZ : eyeZ;
            if (Math.hypot(x - player.x(), z - player.z()) > 0.5) {
                if (player.inWater()) {
                    return Controls.look(Pos.aim(player, x, player.eyeY(), z).yaw(), 16).move(true, true);
                }
                return navigator.toward(player, x, z, 0.35);
            }
            if (age < 115 || dropped) {
                return Controls.look(player.yaw() + 40, 25);
            }
        }
        if (age < 84 && !dropped) {
            return player.still();
        }
        return locate(player);
    }

    private Controls locate(Observation player) {
        boolean spare = player.count(EYE) > 12;
        double dx = flightDistance > 0.1 ? (eyeX - originX) / flightDistance : 1;
        double dz = flightDistance > 0.1 ? (eyeZ - originZ) / flightDistance : 0;
        double length = Math.hypot(sumX, sumZ);
        if (length > 0) {
            dx = sumX / length;
            dz = sumZ / length;
        }
        if (diving) {
            if (uncertainty > 12 || Math.hypot(fixX - originX, fixZ - originZ) > 14) {
                fixX = originX + dx * 4;
                fixZ = originZ + dz * 4;
                uncertainty = 12;
            }
            if (!spare || uncertainty < 4) {
                return route(player, fixX, fixZ, true);
            }
            return route(player, originX - dz * 22, originZ + dx * 22, false);
        }
        if (flightDistance < 1.8) {
            if (Double.isFinite(uncertainty) && (!spare || uncertainty < 5)) {
                return route(player, fixX, fixZ, true);
            }
            stage = Stage.THROW;
            roamUntil = player.tick() + 35;
            return player.still();
        }
        var current = new Bearing(originX, originZ, dx, dz);
        double reversal = Double.POSITIVE_INFINITY;
        for (var previous : bearings) {
            double dot = previous.dx() * dx + previous.dz() * dz;
            double cross = previous.dx() * dz - previous.dz() * dx;
            double side = previous.side(originX, originZ);
            double gap = previous.along(originX, originZ);
            if (dot < -0.85 && gap > 0 && Math.abs(side) < 5 + gap * 0.08) {
                reversal = Math.min(reversal, gap);
            }
            if (Math.abs(cross) < 0.065) {
                continue;
            }
            double distance = -side / cross;
            double otherDistance = gap + distance * dot;
            if (distance < 0 || otherDistance < 0) {
                continue;
            }
            double error = 0.025 * (distance + otherDistance) / Math.abs(cross);
            if (error < uncertainty) {
                uncertainty = error;
                fixX = originX + dx * distance;
                fixZ = originZ + dz * distance;
            }
        }
        bearings.add(current);
        if (reversal < 26 && uncertainty > 3) {
            fixX = originX + dx * reversal * 0.5;
            fixZ = originZ + dz * reversal * 0.5;
            uncertainty = reversal * 0.5;
        }
        var corner = uniqueCorner();
        if (corner != null) {
            return route(player, corner.x(), corner.z(), true);
        }
        if (uncertainty < 2.8 || reversal < 26 || !spare && Double.isFinite(uncertainty)) {
            return route(player, fixX, fixZ, true);
        }
        if (Double.isFinite(reversal) && reversal < uncertainty * 2) {
            return route(player, originX + dx * reversal * 0.5, originZ + dz * reversal * 0.5, false);
        }
        if (Double.isFinite(uncertainty)) {
            double offset = Math.clamp(uncertainty * 1.4, 32, 200);
            return route(player, fixX - dz * offset, fixZ + dx * offset, false);
        }
        double stride = flightDistance < 6 ? 145 : 480;
        double lateral = flightDistance < 6 ? 110 : 320;
        return route(player, originX + dx * stride - dz * lateral, originZ + dz * stride + dx * lateral, false);
    }

    private Pos uniqueCorner() {
        if (bearings.size() < 3 || uncertainty > 96) {
            return null;
        }
        // Require agreement within about a degree of every observed flight.
        int radius = (int) Math.ceil(uncertainty / 16) + 1;
        int x = (int) Math.round(fixX / 16);
        int z = (int) Math.round(fixZ / 16);
        Pos match = null;
        for (int i = x - radius; i <= x + radius; i++) {
            for (int j = z - radius; j <= z + radius; j++) {
                int px = i * 16, pz = j * 16;
                if (bearings.stream().allMatch(b -> b.consistent(px, pz))) {
                    if (match != null) {
                        return null;
                    }
                    match = new Pos(px, 0, pz);
                }
            }
        }
        return match;
    }

    private Controls route(Observation player, double x, double z, boolean dig) {
        // The eyes point to the chunk corner. Probe the stairwell a few blocks in.
        goalX = dig ? entrance(x) : x;
        goalZ = dig ? entrance(z) : z;
        descend = dig;
        seekBank = false;
        bypassUntil = stalls = roamUntil = 0;
        remaining = Double.POSITIVE_INFINITY;
        stage = Stage.TRAVEL;
        navigator.reset();
        return travel(player);
    }

    private double entrance(double coordinate) {
        double corner = Math.rint(coordinate / 16) * 16;
        return (Math.abs(corner - coordinate) <= Math.min(6, uncertainty + 1) ? corner : coordinate) + 4.5;
    }

    private Controls travel(Observation player) {
        double distance = Math.hypot(goalX - player.x(), goalZ - player.z());
        if (descend && player.inWater() && distance < 4) {
            seekBank = true;
        }
        if (seekBank) {
            if (player.onGround() && !player.inWater()) {
                stage = Stage.DIG;
                return player.still();
            }
            if (lastBank != null && lastBank.distance(player) > 3) {
                return Controls.look(lastBank.aim(player).yaw(), 16).move(true, true);
            }
            return Controls.look(player.yaw(), 10).move(true, true);
        }
        double radius = descend ? 1.1 : Math.clamp(uncertainty * 0.1, 3, 25);
        if (distance < radius && (player.onGround() && !player.inWater() || !descend && player.inWater())) {
            stage = descend ? Stage.DIG : Stage.THROW;
            waitUntil = player.tick() + 4;
            navigator.reset();
            return player.still();
        }
        if (!descend && distance > 45 && !player.inWater() && player.find(Mining::filler) != null) {
            if (player.tick() >= surfaceAfter && (player.y() < 56 || miningTicks > 1000)) {
                surfaceUntil = player.tick() + 1800;
                surfaceAfter = surfaceUntil + 400;
                miningTicks = 0;
            }
            if (player.tick() < surfaceUntil) {
                var climb = surface.surface(player);
                if (climb != null) {
                    deadline = player.tick() + 340;
                    return climb;
                }
                surfaceUntil = 0;
                navigator.reset();
            }
        }
        if (distance + 1 < remaining) {
            remaining = distance;
            deadline = player.tick() + 340;
            stalls = 0;
            bypassUntil = 0;
        } else if (player.tick() >= deadline) {
            if (!descend && !bearings.isEmpty() && player.count(EYE) > 12
                    && (distance < 120 || stalls >= 2 && bearings.size() == 1)
                    && Math.abs(bearings.getLast().side(player.x(), player.z())) > (distance < 120 ? 16 : 180)) {
                stage = Stage.THROW;
                return player.still();
            }
            if (descend && player.onGround() && !player.inWater() && (distance < 4 || stalls >= 2)) {
                stage = Stage.DIG;
                return player.still();
            }
            double side = ++stalls % 2 == 0 ? -1 : 1;
            double dx = (goalX - player.x()) / Math.max(distance, 1);
            double dz = (goalZ - player.z()) / Math.max(distance, 1);
            bypassX = player.x() + dx * 5 - side * dz * 14;
            bypassZ = player.z() + dz * 5 + side * dx * 14;
            bypassUntil = player.tick() + 240;
            deadline = bypassUntil + 340;
            navigator.reset();
        }
        boolean bypass = player.tick() < bypassUntil && Math.hypot(bypassX - player.x(), bypassZ - player.z()) > 1;
        double x = bypass ? bypassX : goalX;
        double z = bypass ? bypassZ : goalZ;
        if (player.inWater()) {
            float heading = Pos.aim(player, x, player.eyeY(), z).yaw();
            return Controls.look(heading, 16).move(true, true);
        }
        var hit = player.view().crosshair();
        if (hit != null && Mining.vegetation(hit.block()) && !hit.block().endsWith("_leaves")
                && hit.y() >= player.y() && Pos.of(hit).distance(player) < 2.2) {
            return player.still().mine();
        }
        var move = navigator.toward(player, x, z, descend || bypass ? 0.65 : 1.5);
        if (move.attack() && hit != null && !Mining.vegetation(hit.block())) {
            miningTicks++;
        }
        if (navigator.gap() != null) {
            waterfall.begin(player, navigator.gap());
            if (waterfall.descending()) {
                navigator.reset();
                return player.still().sneaking();
            }
        }
        return move;
    }

    private Controls activate(Observation player) {
        if (frames.size() == 12 && frames.values().stream().allMatch(Boolean.TRUE::equals)) {
            int x = 0, z = 0;
            for (var pos : frames.keySet()) {
                x += pos.x();
                z += pos.z();
            }
            portal = new Pos(x / 12, frames.keySet().iterator().next().y(), z / 12);
        }
        if (portal != null) {
            double distance = portal.distance(player);
            if (distance > 4.5) {
                return navigator.toward(player, portal.x() + 0.5, portal.z() + 0.5, 0.3);
            }
            boolean onFrame = frames.containsKey(Pos.feet(player).offset(0, -1, 0));
            // An active portal has no supporting floor. Walk off the rim only into the witnessed opening.
            if (distance <= 3.3 && player.y() >= portal.y() + 0.65 && player.y() < portal.y() + 1.55
                    && (onFrame || distance < 2) && activePortal(player)) {
                entryTick = player.tick();
                return portal.aim(player).move(distance > 0.18, false);
            }
            return portal.aim(player).move(distance > 0.18, player.onGround()
                    && (onFrame && distance > 0.45 || distance > 1.2 && player.y() < portal.y() + 0.8));
        }
        var nearest = Comparator.comparingDouble((Pos pos) -> pos.distance(player));
        var empty = frames.keySet().stream()
                .filter(pos -> Boolean.FALSE.equals(frames.get(pos)) && retry.getOrDefault(pos, 0) <= player.tick())
                .filter(pos -> pos.distance(player) < 4.4 && Math.abs(pos.y() + 0.7 - player.eyeY()) < 4)
                .min(nearest).orElse(null);
        if (empty != null && player.onGround()) {
            var aim = Pos.aim(player, empty.x() + 0.5, empty.y() + 0.8125, empty.z() + 0.5);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            var hit = player.view().crosshair();
            if (empty.matches(hit) && FRAME.equals(hit.block()) && Boolean.FALSE.equals(hit.eye())) {
                var eyes = player.find(EYE::equals);
                if (eyes == null) {
                    return player.still();
                }
                if (eyes.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, eyes.slot());
                }
                waitUntil = player.tick() + 6;
                retry.put(empty, player.tick() + 15);
                return aim.interact();
            }
            retry.put(empty, player.tick() + 30);
        }
        if (rim == null || player.tick() >= rimUntil) {
            rim = frames.keySet().stream().min(nearest).orElseThrow();
            rimUntil = player.tick() + 120;
            rimTurns = 0;
            navigator.reset();
        }
        double distance = rim.distance(player);
        if (distance > 1.8) {
            return navigator.toward(player, rim.x() + 0.5, rim.z() + 0.5, 0.4);
        }
        if (distance > 0.45 || player.y() < rim.y() + 0.7) {
            var move = rim.aim(player).move(distance > 0.25,
                    player.onGround() && (player.y() < rim.y() + 0.7 || distance > 1.15));
            return player.y() >= rim.y() + 0.7 && distance <= 1.15 ? move.sneaking() : move;
        }
        if (rimTurns++ < 8) {
            return Controls.look(player.yaw() + 45, 36).sneaking();
        }
        rimVisits.put(rim, player.tick());
        rim = frames.keySet().stream()
                .filter(pos -> !pos.equals(rim) && Math.hypot(pos.x() - rim.x(), pos.z() - rim.z()) < 1.5)
                .min(Comparator.comparingInt((Pos pos) -> rimVisits.getOrDefault(pos, 0)).thenComparing(nearest))
                .orElse(rim);
        rimTurns = 0;
        rimUntil = player.tick() + 70;
        return player.still();
    }
}
