package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class WaterBucket {
    private final Map<Pos, Pos> sources = new HashMap<>();
    private final Map<Pos, Integer> skipped = new HashMap<>();
    private final Pillar pillar = new Pillar();
    private final Navigator navigator = new Navigator();
    private final Explore explore = new Explore(false);
    private Pos lastArea;
    private int stalled;
    private int climbUntil;
    private Pos focus;
    private int timeout;
    private int used = -10;
    private Pos destination;
    private int until;

    boolean justFilled(Observation player) {
        if (used < 0 || player.tick() - used > 12 || player.count("minecraft:water_bucket") == 0) {
            return false;
        }
        used = -10;
        destination = null;
        return true;
    }

    void remember(Observation player) {
        if (player.tick() % 10 != 0) {
            return;
        }
        for (var face : player.view().blocks()) {
            if (water(face) && face.face().equals("up")) {
                Pos source = Pos.of(face);
                sources.put(region(source), source);
            }
        }
    }

    private static Pos region(Pos source) {
        return new Pos(source.x() >> 3, source.y() >> 3, source.z() >> 3);
    }

    private static boolean water(Observation.BlockFace face) {
        return face != null && face.block().equals("minecraft:water");
    }

    Controls fill(Observation player) {
        var bucket = player.find("minecraft:bucket"::equals);
        if (bucket == null || player.air() < 270) {
            focus = null;
            return null;
        }
        if (player.tick() - used < 6) {
            return player.still().move(false, player.inWater());
        }
        if (focus != null && (player.tick() > timeout || focus.distance(player) > 4.5)) {
            skipped.put(focus, player.tick() + 150);
            focus = null;
        }
        if (focus == null) {
            skipped.values().removeIf(end -> end <= player.tick());
            double best = 4.2;
            for (var face : player.view().blocks()) {
                if (!water(face)) {
                    continue;
                }
                Pos source = Pos.of(face);
                double distance = Math.hypot(source.distance(player), source.y() + 0.7 - player.eyeY());
                double score = distance + (face.face().equals("up") ? 0 : 0.8);
                if (score < best && !skipped.containsKey(source)) {
                    focus = source;
                    best = score;
                }
            }
            timeout = player.tick() + 10;
        }
        if (focus == null) {
            return null;
        }
        if (player.selectedSlot() != bucket.slot()) {
            return Crafting.equip(player, bucket.slot());
        }
        var hit = player.view().crosshair();
        if (water(hit) && focus.matches(hit)) {
            skipped.put(focus, player.tick() + 240);
            focus = null;
            used = player.tick();
            return player.still().move(false, player.inWater()).interact();
        }
        var aim = Pos.aim(player, focus.x() + 0.5, focus.y() + 0.6, focus.z() + 0.5);
        if (Mining.aligned(player, aim)) {
            skipped.put(focus, player.tick() + 100);
            focus = null;
        }
        return aim.move(false, player.inWater());
    }

    Controls seek(Observation player) {
        if (!player.inWater()) {
            if (lastArea == null || lastArea.distance(player) >= 4 || Math.abs(player.y() - lastArea.y()) >= 3) {
                lastArea = Pos.feet(player);
                stalled = 0;
            } else if (++stalled > 170 && player.onGround() && player.find(Mining::filler) != null) {
                climbUntil = player.tick() + 65;
                destination = null;
                stalled = 0;
            }
            if (player.tick() < climbUntil) {
                return pillar.climb(player);
            }
            var ascend = pillar.surface(player);
            if (ascend != null) {
                destination = null;
                return ascend;
            }
        }
        if (destination != null && (player.tick() > until
                || skipped.getOrDefault(destination, 0) > player.tick())) {
            skipped.merge(destination, player.tick() + 100, Math::max);
            sources.remove(region(destination), destination);
            destination = null;
        }
        if (destination == null) {
            double nearest = 180;
            for (var source : sources.values()) {
                double dy = Math.abs(source.y() - player.y());
                if (dy > 32 || skipped.getOrDefault(source, 0) > player.tick()) {
                    continue;
                }
                double distance = source.distance(player);
                double score = distance + dy * 2.5;
                if (score < nearest) {
                    nearest = score;
                    destination = source;
                    until = player.tick() + 120 + (int) (distance * 14);
                }
            }
        }
        if (destination != null) {
            if (destination.distance(player) < 3.5) {
                until = Math.min(until, player.tick() + 8);
                return destination.aim(player).move(false, player.inWater());
            }
            return navigator.toward(player, destination.x() + 0.5, destination.z() + 0.5, 2);
        }
        return explore.step(player);
    }
}
