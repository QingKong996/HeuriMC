package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class LavaSeal {
    private final Map<Pos, Integer> breaches = new HashMap<>();
    private Pos opening;
    private int watchUntil;
    private Pos support;
    private int sealUntil;
    private int reuse;
    private int avoidUntil;
    private int recheck;
    private Pos threat;
    private int retreatAfter;

    boolean reopens(Observation player, Controls action) {
        var hit = player.view().crosshair();
        return action.attack() && hit != null && player.view().targeted() == null
                && breaches.getOrDefault(Pos.of(hit), 0) > player.tick();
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

    Controls closeBreach(Observation player) {
        int now = player.tick();
        if (opening != null && support == null && now < watchUntil && exposed(player)) {
            breaches.values().removeIf(end -> end <= now);
            breaches.put(opening, now + 12000);
            support = anchor(player, opening);
            sealUntil = now + 12;
            watchUntil = 0;
            recheck = now + 18;
        }
        return place(player);
    }

    Controls step(Observation player) {
        var closing = closeBreach(player);
        if (closing != null) {
            return closing;
        }
        int now = player.tick();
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
            threat = null;
        }
        return null;
    }

    private Controls place(Observation player) {
        int now = player.tick();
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
        return null;
    }

    private Pos nearbyLava(Observation player) {
        Pos feet = Pos.feet(player);
        Pos closest = null;
        double best = 2.15;
        for (var face : player.view().blocks()) {
            if (!face.block().equals("minecraft:lava") || face.y() < feet.y() || face.y() > feet.y() + 2) {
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

}
