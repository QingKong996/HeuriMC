package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class WaterBucket {
    private final Map<Pos, Pos> sources = new HashMap<>();
    private final Map<Pos, Integer> skipped = new HashMap<>();
    private final Map<Pos, Integer> dry = new HashMap<>();
    private final Pillar pillar = new Pillar();
    private final Navigator navigator = new Navigator();
    private final Explore explore = new Explore(false, true);
    private Pos focus;
    private int timeout;
    private int used = -10;
    private Pos destination;
    private int until;
    private Pos attempt;
    private Pos stream;
    private int failures;
    private int abandonAt;
    private int nextSurvey;

    boolean justFilled(Observation player) {
        if (used < 0 || player.tick() - used > 12 || player.count("minecraft:water_bucket") == 0) {
            return false;
        }
        used = -10;
        destination = null;
        attempt = null;
        stream = null;
        failures = 0;
        navigator.reset();
        return true;
    }

    void remember(Observation player) {
        int interval = player.count("minecraft:water_bucket") == 0 ? 4 : 10;
        if (player.tick() % interval != 0 && stream == null) {
            return;
        }
        if (stream != null && (stream.distance(player) > 28 || player.tick() > abandonAt)) {
            dry.put(region(stream), player.tick() + 9000);
            stream = null;
            failures = 0;
            destination = null;
        }
        if (player.tick() % 100 == 0) {
            dry.values().removeIf(end -> end <= player.tick());
        }
        for (var face : player.view().blocks()) {
            if (!water(face)) {
                continue;
            }
            Pos source = Pos.of(face);
            if (stream != null && source.y() > stream.y() && source.distance(player) < 18
                    && !dry.containsKey(region(source)) && skipped.getOrDefault(source, 0) <= player.tick()) {
                stream = source;
            }
            if (face.face().equals("up") && skipped.getOrDefault(source, 0) <= player.tick()) {
                var old = sources.get(region(source));
                if (old == null || old.y() <= source.y() || skipped.containsKey(old)) {
                    sources.put(region(source), source);
                }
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
        if (bucket == null || player.air() < 270 || !player.onGround() && !player.inWater()) {
            focus = null;
            return null;
        }
        if (player.tick() - used < 6) {
            return player.still().move(false, player.inWater());
        }
        if (attempt != null) {
            // The visible surface can be flowing water. An unchanged bucket confirms a failed scoop.
            skipped.put(attempt, player.tick() + 3600);
            if (stream == null) {
                stream = attempt;
                abandonAt = player.tick() + 700;
            }
            failures++;
            if (failures >= 4 && attempt.y() < stream.y()) {
                dry.put(region(attempt), player.tick() + 3000);
            }
            attempt = null;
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
                if (dry.containsKey(region(source))
                        || failures >= 4 && stream != null && source.y() < stream.y()) {
                    continue;
                }
                double distance = Math.hypot(source.distance(player), source.y() + 0.7 - player.eyeY());
                if (distance > 4.35) {
                    continue;
                }
                double score = distance + (face.face().equals("up") ? 0 : 0.8)
                        - (stream == null ? 0 : Math.max(0, source.y() - player.y()) * 1.5);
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
            attempt = focus;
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

    Controls upstream(Observation player) {
        if (stream == null || player.tick() >= abandonAt || player.air() < 265 || failures < 2
                || stream.y() < player.y() - 0.5 || stream.distance(player) > 8
                || player.count("minecraft:bucket") == 0 || player.count("minecraft:water_bucket") > 0) {
            return null;
        }
        var aim = stream.aim(player);
        if (player.inWater()) {
            return aim.move(stream.distance(player) > 0.45, true);
        }
        if (stream.distance(player) < 3.7 && player.tick() >= nextSurvey) {
            nextSurvey = player.tick() + 12;
            return aim.pitch(-41);
        }
        return null;
    }

    Controls seek(Observation player) {
        var climb = upstream(player);
        if (climb != null) {
            return climb;
        }
        if (stream != null && failures >= 2 && player.tick() < abandonAt && stream.y() >= player.y() - 0.5
                && stream.distance(player) < 20 && !skipped.containsKey(stream)) {
            if (stream.distance(player) < 2) {
                return stream.aim(player).move(stream.distance(player) > 0.5, player.horizontalCollision());
            }
            return navigator.toward(player, stream.x() + 0.5, stream.z() + 0.5, 0.8);
        }
        if (!player.inWater()) {
            var ascend = pillar.surface(player);
            if (ascend != null) {
                destination = null;
                return ascend;
            }
        }
        if (destination != null && (player.tick() > until || dry.containsKey(region(destination))
                || skipped.getOrDefault(destination, 0) > player.tick())) {
            skipped.merge(destination, player.tick() + 100, Math::max);
            sources.remove(region(destination), destination);
            destination = null;
        }
        if (destination == null) {
            double nearest = 180;
            for (var source : sources.values()) {
                double dy = Math.abs(source.y() - player.y());
                double maxDy = source.y() < player.y() ? 80 : 32;
                if (dy > maxDy || dry.containsKey(region(source)) || skipped.getOrDefault(source, 0) > player.tick()) {
                    continue;
                }
                double distance = source.distance(player);
                double score = distance + dy * (source.y() < player.y() ? 1.0 : 2.5);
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
