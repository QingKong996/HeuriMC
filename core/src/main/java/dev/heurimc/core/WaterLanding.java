package dev.heurimc.core;

final class WaterLanding {
    private String dimension;
    private int lastTick = -2;
    private double lastX, lastY, lastZ;
    private Pos water;
    private int placedAt = -10;
    private int useAfter;
    private int collectUntil;

    Controls step(Observation player) {
        boolean consecutive = player.tick() == lastTick + 1 && player.dimension().equals(dimension);
        double fall = consecutive ? lastY - player.y() : 0;
        double vx = consecutive ? player.x() - lastX : 0;
        double vz = consecutive ? player.z() - lastZ : 0;
        lastTick = player.tick();
        lastX = player.x();
        lastY = player.y();
        lastZ = player.z();
        dimension = player.dimension();
        if (!consecutive) {
            water = null;
        }
        var hit = player.view().crosshair();
        if (water != null) {
            if (player.tick() >= placedAt + 2 && player.count("minecraft:water_bucket") > 0) {
                water = null;
                useAfter = 0;
            } else {
                var look = water.aim(player);
                if (player.tick() < useAfter) {
                    return !player.onGround() && !player.inWater()
                            ? look.move(water.distance(player) > 0.22, false) : look;
                }
                var bucket = player.find("minecraft:bucket"::equals);
                if (bucket != null && water.distance(player) < 7.0 && player.tick() < collectUntil
                        && Math.abs(water.y() - player.y()) < 3.5) {
                    if (player.onGround() || player.inWater()) {
                        if (water.distance(player) >= 2.7) {
                            return look.move(true, player.inWater() || player.horizontalCollision());
                        }
                        if (bucket.slot() != player.selectedSlot()) {
                            return Crafting.equip(player, bucket.slot());
                        }
                        useAfter = player.tick() + 4;
                        return look.interact();
                    }
                    return look;
                }
                water = null;
            }
        }
        if (player.inWater() || player.onGround() || fall < 0.55 || player.tick() < useAfter) {
            return null;
        }
        var bucket = player.find("minecraft:water_bucket"::equals);
        if (bucket == null) {
            if (player.dimension().equals("minecraft:overworld")) {
                Pos stream = null;
                double best = 4.5;
                for (var face : player.view().blocks()) {
                    if (face.block().equals("minecraft:water") && face.y() <= player.y() + 1
                            && face.y() >= player.y() - 10 && Pos.of(face).distance(player) < best) {
                        stream = Pos.of(face);
                        best = stream.distance(player);
                    }
                }
                if (stream != null && best > 0.35) {
                    return stream.aim(player).pitch(55).move(true, false);
                }
            }
            return null;
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot());
        }
        double eta = Math.clamp(2.8 / fall, 1, 4);
        double x = player.x() + vx * eta;
        double z = player.z() + vz * eta;
        var down = Pos.aim(player, x, player.y() - 2.5, z);
        var ground = (hit != null && "up".equals(hit.face()) && Navigator.dryGround(hit.block())
                && overlaps(hit, x, z)) ? hit : null;
        if (player.pitch() > 52) {
            double bestDist = ground == null ? Double.POSITIVE_INFINITY
                    : Math.hypot(ground.x() + 0.5 - x, ground.z() + 0.5 - z);
            for (var face : player.view().blocks()) {
                if ("up".equals(face.face()) && Navigator.dryGround(face.block())
                        && player.y() > face.y() && overlaps(face, x, z)) {
                    double eyeDist = Math.hypot(Math.hypot(face.x() + 0.5 - player.x(), face.z() + 0.5 - player.z()),
                            face.y() + 1.0 - player.eyeY());
                    double d = Math.hypot(face.x() + 0.5 - x, face.z() + 0.5 - z);
                    // A higher overlapping ledge intercepts the player's feet before any deeper floor.
                    if (eyeDist <= 4.48 && (ground == null || face.y() > ground.y()
                            || face.y() == ground.y() && d < bestDist)) {
                        bestDist = d;
                        ground = face;
                    }
                }
            }
        }
        if (ground != null && "up".equals(ground.face()) && player.pitch() > 52
                && Navigator.dryGround(ground.block()) && overlaps(ground, x, z)) {
            double eyeDist = Math.hypot(Math.hypot(ground.x() + 0.5 - player.x(), ground.z() + 0.5 - player.z()),
                    ground.y() + 1.0 - player.eyeY());
            double tol = player.y() - (ground.y() + 1.0) > 2.2 ? 0.72 : 0.76;
            if (eyeDist <= 4.48 && Math.abs(ground.x() + 0.5 - x) < tol && Math.abs(ground.z() + 0.5 - z) < tol) {
                water = Pos.adjacent(ground);
                placedAt = player.tick();
                useAfter = player.tick() + 5;
                collectUntil = player.tick() + 60;
                double hitX = Math.clamp(x, ground.x() + 0.12, ground.x() + 0.88);
                double hitZ = Math.clamp(z, ground.z() + 0.12, ground.z() + 0.88);
                return Pos.aim(player, hitX, ground.y() + 1, hitZ).interact();
            }
        }
        if (fall > 0.75 && ground == null && player.dimension().equals("minecraft:overworld")) {
            if (hit != null && hit.block().equals("minecraft:lava")) {
                Observation.BlockFace shore = null;
                double bestShore = 4.3;
                for (var face : player.view().blocks()) {
                    if (!Navigator.dryGround(face.block()) || face.y() > player.y()) {
                        continue;
                    }
                    double eyeDist = Math.hypot(Math.hypot(face.x() + 0.5 - player.x(), face.z() + 0.5 - player.z()),
                            face.y() + 1.0 - player.eyeY());
                    if (eyeDist < bestShore && Math.hypot(face.x() + 0.5 - x, face.z() + 0.5 - z) < 3.6) {
                        bestShore = eyeDist;
                        shore = face;
                    }
                }
                if (shore != null) {
                    water = Pos.adjacent(shore);
                    placedAt = player.tick();
                    useAfter = player.tick() + 5;
                    collectUntil = player.tick() + 60;
                    return Pos.aim(player, shore.x() + 0.5, shore.y() + 1.0, shore.z() + 0.5).interact();
                }
            }
            if (fall < 1.15) {
                Pos stream = null;
                double best = 2.35;
                for (var face : player.view().blocks()) {
                    if (face.block().equals("minecraft:water") && face.y() < player.y() - 0.5
                            && face.y() >= player.y() - 6 && Pos.of(face).distance(player) < best) {
                        stream = Pos.of(face);
                        best = stream.distance(player);
                    }
                }
                if (stream != null && best > 0.3) {
                    return stream.aim(player).pitch(76).move(true, false);
                }
            }
        }
        if (player.dimension().equals("minecraft:the_end") && Math.hypot(player.x(), player.z()) > 36) {
            float centerYaw = Pos.aim(player, 0.5, player.eyeY(), 0.5).yaw();
            boolean nearGround = false;
            if (ground != null) {
                nearGround = true;
            } else {
                for (var face : player.view().blocks()) {
                    if ("up".equals(face.face()) && Navigator.dryGround(face.block())
                            && face.y() < player.y() && player.y() - face.y() < 9
                            && Math.hypot(face.x() + 0.5 - x, face.z() + 0.5 - z) < 2.0) {
                        nearGround = true;
                        break;
                    }
                }
            }
            if (!nearGround) {
                return Controls.look(centerYaw, 80).move(true, false);
            }
            return Controls.look(centerYaw, down.pitch()).move(Math.hypot(player.x(), player.z()) > 42, false);
        }
        return down;
    }

    private static boolean overlaps(Observation.BlockFace face, double x, double z) {
        return Math.abs(face.x() + 0.5 - x) < 0.79 && Math.abs(face.z() + 0.5 - z) < 0.79;
    }
}
