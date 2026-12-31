package dev.heurimc.core;

final class LavaSeal {
    private final Navigator detour = new Navigator();
    private Pos opening;
    private int watchUntil;
    private Pos support;
    private int sealUntil;
    private int reuse;
    private Pos waypoint;
    private int turnUntil;
    private int side = 1;
    private int avoidUntil;
    private Pos threat;

    void watch(Observation player, Controls controls) {
        var hit = player.view().crosshair();
        if (controls.attack() && hit != null && !Mining.liquid(hit.block()) && support == null) {
            opening = Pos.of(hit);
            watchUntil = player.tick() + 10;
        }
    }

    Controls step(Observation player) {
        int now = player.tick();
        if (opening != null && support == null && now < watchUntil && exposed(player)) {
            support = anchor(player, opening);
            sealUntil = now + 12;
            watchUntil = 0;
            turnAside(player, opening);
        }
        if (support == null && player.onGround() && !player.inLava() && now >= avoidUntil) {
            Pos leak = nearbyLava(player);
            if (leak != null) {
                Pos base = anchor(player, leak);
                if (base != null && player.find(Mining::filler) != null) {
                    opening = leak;
                    support = base;
                    sealUntil = now + 14;
                    turnAside(player, leak);
                } else {
                    threat = leak;
                    avoidUntil = now + 18;
                    turnAside(player, leak);
                }
            }
        }
        if (support != null) {
            var block = player.find(Mining::filler);
            if (block != null && now < sealUntil && !sealed(player, opening)) {
                if (block.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, block.slot()).sneaking();
                }
                var aim = Pos.aim(player, (support.x() + opening.x() + 1) * 0.5,
                        (support.y() + opening.y() + 1) * 0.5, (support.z() + opening.z() + 1) * 0.5);
                if (now < reuse || !Mining.aligned(player, aim)) {
                    return aim.sneaking();
                }
                var hit = player.view().crosshair();
                if (support.matches(hit) && opening.equals(Pos.adjacent(hit))
                        || opening.matches(hit) && Mining.liquid(hit.block())) {
                    reuse = now + 4;
                    return aim.interact().sneaking();
                }
            }
            support = null;
            opening = null;
        }
        if (threat != null && now < avoidUntil) {
            var away = Controls.look(threat.aim(player).yaw() + 180, 35);
            if (!Explore.unsafe(player, away.yaw())) {
                return away.move(true, false).sneaking();
            }
            threat = null;
        }
        if (waypoint != null && now < turnUntil && waypoint.distance(player) > 0.65) {
            return detour.toward(player, waypoint.x() + 0.5, waypoint.z() + 0.5, 0.5);
        }
        waypoint = null;
        return null;
    }

    private Pos nearbyLava(Observation player) {
        Pos feet = Pos.feet(player);
        Pos closest = null;
        double best = 3.2;
        for (var face : player.view().blocks()) {
            if (!face.block().equals("minecraft:lava") || face.y() <= feet.y() || face.y() > feet.y() + 2) {
                continue;
            }
            Pos pos = Pos.of(face);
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

    private void turnAside(Observation player, Pos pos) {
        Pos here = Pos.feet(player);
        int dx = Integer.compare(pos.x(), here.x());
        int dz = Integer.compare(pos.z(), here.z());
        if (dx == 0 && dz == 0) {
            dx = 1;
        }
        waypoint = here.offset(-dz * side * 6, 0, dx * side * 6);
        side = -side;
        turnUntil = player.tick() + 450;
        detour.reset();
    }
}
