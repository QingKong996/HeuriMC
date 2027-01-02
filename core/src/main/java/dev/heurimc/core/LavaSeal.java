package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class LavaSeal {
    private final Map<Pos, Integer> breaches = new HashMap<>();
    private final Map<Pos, Integer> unsealable = new HashMap<>();
    private Pos opening;
    private int watchUntil;
    private Pos support;
    private int sealUntil;
    private int reuse;
    private int avoidUntil;
    private int recheck;
    private int spillAfter;
    private Pos threat;
    private int retreatAfter;
    private Pos lastFloor;
    private int floorUntil;
    private Pos shaftBase;
    private Pos rear;
    private Pos rearWall;
    private int lookUntil;
    private int escapeUntil;

    Pos escapeBase(Observation player) {
        return player.tick() < escapeUntil ? shaftBase : null;
    }

    void endShaftEscape() {
        shaftBase = null;
        support = null;
        lookUntil = escapeUntil = 0;
    }

    // Watch the other half of a two-column shaft as the floor drops out of view.
    Controls guardShaft(Observation player) {
        int now = player.tick();
        if (now >= escapeUntil && now >= lookUntil) {
            shaftBase = null;
            var hit = player.view().crosshair();
            if (player.onGround() && !player.inLava() && hit != null && hit.face().equals("up")
                    && hit.y() == Pos.feet(player).y() - 1 && Pos.of(hit).distance(player) < 0.82
                    && Navigator.dryGround(hit.block())) {
                lastFloor = Pos.of(hit);
                floorUntil = now + 7;
            }
            if (lastFloor == null || now >= floorUntil || !Pos.feet(player).equals(lastFloor)) {
                return null;
            }
            var below = lastFloor.offset(0, -1, 0);
            if (player.view().blocks().stream().noneMatch(face -> below.matches(face)
                    && face.face().equals("up") && Navigator.dryGround(face.block()) && !Mining.falling(face.block()))) {
                return null;
            }
            for (var face : player.view().blocks()) {
                if (face.y() != lastFloor.y() - 1 || !face.face().equals("up")
                        || !Navigator.dryGround(face.block()) || Pos.of(face).distance(player) > 0.88
                        || Math.abs(face.x() - lastFloor.x()) + Math.abs(face.z() - lastFloor.z()) != 1) {
                    continue;
                }
                Pos other = Pos.of(face).offset(0, 2, 0);
                Pos wall = anchor(player, other);
                if (wall != null && wall.y() == other.y()) {
                    shaftBase = lastFloor;
                    rear = other;
                    rearWall = wall;
                    lookUntil = now + 7;
                    lastFloor = null;
                    break;
                }
            }
        }
        if (shaftBase == null || shaftBase.distance(player) > 0.65 || player.y() < shaftBase.y() - 0.1) {
            endShaftEscape();
            return null;
        }
        if (now >= escapeUntil) {
            if (!player.inLava() && !flowBehind(player)) {
                return !player.onGround() ? rear.aim(player).pitch(12).sneaking() : null;
            }
            escapeUntil = now + 65;
            lookUntil = 0;
            opening = rear;
            support = rearWall;
            sealUntil = now + 12;
        }
        if (support == null || now >= sealUntil || sealed(player, rear)) {
            support = null;
            return null;
        }
        var block = player.find(Mining::filler);
        if (block == null) {
            return null;
        }
        // Clear the placement cell while looking back at the leak.
        if (Math.abs(player.x() - rear.x() - 0.5) < 0.81 && Math.abs(player.z() - rear.z() - 0.5) < 0.81) {
            var back = rear.aim(player).pitch(12).retreat();
            if (block.slot() < 9 && block.slot() != player.selectedSlot()) {
                back = back.select(block.slot());
            }
            return player.inLava() ? back : back.sneaking();
        }
        return place(player);
    }

    private boolean flowBehind(Observation player) {
        int dx = rear.x() - shaftBase.x();
        int dz = rear.z() - shaftBase.z();
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava") && face.y() >= rear.y() && face.y() <= rear.y() + 2
                    && (face.x() == rear.x() && face.z() == rear.z()
                    || face.x() == rear.x() + dx && face.z() == rear.z() + dz)) {
                return true;
            }
        }
        return false;
    }

    boolean reopens(Observation player, Controls action) {
        var hit = player.view().crosshair();
        return action.attack() && hit != null && player.view().targeted() == null
                && breaches.getOrDefault(Pos.of(hit), 0) > player.tick();
    }

    private void protect(Pos pos, int now) {
        breaches.values().removeIf(end -> end <= now);
        breaches.put(pos, now + 12000);
    }

    void watch(Observation player, Controls controls) {
        var hit = player.view().crosshair();
        if (controls.attack() && hit != null && !Mining.liquid(hit.block()) && support == null) {
            opening = Pos.of(hit);
            watchUntil = player.tick() + 10;
        }
    }

    boolean capShaft(Observation player, Pos feet) {
        for (var face : player.view().blocks()) {
            int dy = face.y() - feet.y();
            int side = Math.abs(face.x() - feet.x()) + Math.abs(face.z() - feet.z());
            if (!face.block().equals("minecraft:lava") || dy < 2 || dy + side > 4 || side > 1) {
                continue;
            }
            for (int y = 2; y <= Math.min(3, dy); ++y) {
                Pos gap = feet.offset(0, y, 0);
                if (sealed(player, gap)) {
                    return true;
                }
                Pos wall = anchor(player, gap);
                if (wall != null) {
                    opening = gap;
                    support = wall;
                    sealUntil = player.tick() + 14;
                    break;
                }
            }
            return true;
        }
        return false;
    }

    // A combat sweep can turn away on the only frame that reveals lava through a new opening.
    void observeBreach(Observation player) {
        int now = player.tick();
        if (opening != null && support == null && now < watchUntil && exposed(player)) {
            protect(opening, now);
            support = anchor(player, opening);
            sealUntil = now + 12;
            watchUntil = 0;
            recheck = now + 18;
        }
        if (support == null && now < recheck && now >= spillAfter && player.onGround() && !player.inLava()
                && player.dimension().equals("minecraft:the_nether")) {
            // A stream may advance to a sealable face while we are looking back from a retreat.
            var leak = nearbyLava(player);
            if (leak != null && leak.y() <= Pos.feet(player).y() + 1 && leak.distance(player) < 1.3
                    && (Math.abs(player.x() - leak.x() - 0.5) >= 0.81
                    || Math.abs(player.z() - leak.z() - 0.5) >= 0.81) && player.find(Mining::filler) != null) {
                var base = anchor(player, leak);
                if (base != null) {
                    opening = leak;
                    support = base;
                    watchUntil = avoidUntil = 0;
                    sealUntil = now + 12;
                    spillAfter = now + 45;
                }
            }
        }
    }

    Controls closeBreach(Observation player) {
        observeBreach(player);
        return place(player);
    }

    Controls step(Observation player) {
        var closing = closeBreach(player);
        if (closing != null) {
            return closing;
        }
        int now = player.tick();
        if (!unsealable.isEmpty() && now % 64 == 0) {
            unsealable.values().removeIf(until -> until <= now);
        }
        if (support == null && player.onGround() && !player.inLava() && now >= recheck) {
            Pos leak = nearbyLava(player);
            if (leak != null) {
                recheck = now + 45;
                Pos base = anchor(player, leak);
                if (base != null && player.find(Mining::filler) != null) {
                    opening = leak;
                    support = base;
                    sealUntil = now + 14;
                } else if (now >= retreatAfter || threat == null || !threat.equals(leak)) {
                    threat = leak;
                    avoidUntil = now + 18;
                    retreatAfter = now + 230;
                }
            }
        }
        var seal = place(player);
        if (seal != null) {
            return seal;
        }
        if (threat != null && now < avoidUntil) {
            var away = Controls.look(threat.aim(player).yaw() + 180, 35);
            if (!Explore.unsafe(player, away.yaw())) {
                return away.move(true, false).sneaking();
            }
            if (!player.dimension().equals("minecraft:the_nether")) {
                unsealable.put(threat, now + 360);
            }
            threat = null;
        }
        return null;
    }

    Controls place(Observation player) {
        int now = player.tick();
        if (support != null) {
            var block = player.find(Mining::filler);
            boolean closed = sealed(player, opening);
            if (closed && now < reuse && player.dimension().equals("minecraft:the_nether")) {
                protect(opening, now);
                // A plug can redirect a second stream into the dry tile we are about to enter.
                if (player.burning() && now >= spillAfter) {
                    recheck = now;
                    spillAfter = now + 45;
                }
            }
            if (block != null && now < sealUntil && !closed) {
                if (block.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, block.slot()).sneaking();
                }
                var aim = Pos.aim(player, (support.x() + opening.x() + 1) * 0.5,
                        (support.y() + opening.y() + 1) * 0.5, (support.z() + opening.z() + 1) * 0.5);
                var hit = player.view().crosshair();
                boolean nether = player.dimension().equals("minecraft:the_nether");
                boolean adjacent = support.matches(hit) && opening.equals(Pos.adjacent(hit))
                        && (!nether || player.view().targeted() == null);
                boolean linedUp = adjacent
                        || opening.matches(hit) && Mining.liquid(hit.block());
                // A horizontal spill may reach the player before a second aim adjustment.
                boolean ready = nether && adjacent || shaftBase != null && linedUp;
                if (now < reuse || !ready && !Mining.aligned(player, aim)) {
                    return aim.sneaking();
                }
                if (linedUp) {
                    reuse = now + 4;
                    return (nether && adjacent ? player.still() : aim).interact().sneaking();
                }
                if (nether && player.view().targeted() != null && player.view().targeted().item() != null) {
                    return aim.sneaking();
                }
            }
            if (block != null && !closed
                    && !player.dimension().equals("minecraft:the_nether")
                    && !breaches.containsKey(opening)) {
                unsealable.put(opening, now + 360);
                recheck = Math.max(recheck, now + 320);
            }
            support = null;
            opening = null;
        }
        return null;
    }

    private Pos nearbyLava(Observation player) {
        int now = player.tick();
        Pos feet = Pos.feet(player);
        Pos closest = null;
        double best = 2.15;
        for (var face : player.view().blocks()) {
            if (!face.block().equals("minecraft:lava") || face.y() < feet.y() || face.y() > feet.y() + 2) {
                continue;
            }
            Pos pos = Pos.of(face);
            if (unsealable.getOrDefault(pos, 0) > now) {
                continue;
            }
            double dist = pos.distance(player);
            if (dist < best && dist > 0.6) {
                best = dist;
                closest = pos;
            }
        }
        return closest;
    }

    private boolean exposed(Observation player) {
        if (opening.distance(player) >= 4.2 || sealed(player, opening)) {
            return false;
        }
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava") && face.y() >= opening.y()
                    && Math.abs(face.x() - opening.x()) + Math.abs(face.y() - opening.y())
                    + Math.abs(face.z() - opening.z()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private boolean sealed(Observation player, Pos pos) {
        for (var face : player.view().blocks()) {
            if (pos.matches(face) && !Mining.liquid(face.block())) {
                return true;
            }
        }
        return false;
    }

    private Pos anchor(Observation player, Pos pos) {
        for (var face : player.view().blocks()) {
            if (!Mining.liquid(face.block()) && pos.equals(Pos.adjacent(face))
                    && Navigator.dryGround(face.block())) {
                return Pos.of(face);
            }
        }
        return null;
    }

}
