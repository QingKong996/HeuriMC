package dev.heurimc.core;

final class WaterLanding {
    private String dimension;
    private int lastTick = -2;
    private double lastX, lastY, lastZ;
    private Pos water;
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
            var look = water.aim(player);
            if (player.tick() < useAfter) {
                return !player.onGround() && !player.inWater()
                        ? look.move(water.distance(player) > 0.22, false) : look;
            }
            var bucket = player.find("minecraft:bucket"::equals);
            if (bucket != null && water.distance(player) < 3 && player.tick() < collectUntil
                    && Math.abs(water.y() - player.y()) < 3.5) {
                if (bucket.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, bucket.slot());
                }
                if (player.onGround() || player.inWater()) {
                    useAfter = player.tick() + 4;
                    return look.interact();
                }
                return look;
            }
            water = null;
        }
        if (player.inWater() || player.onGround() || fall < 0.62 || player.tick() < useAfter) {
            return null;
        }
        var bucket = player.find("minecraft:water_bucket"::equals);
        if (bucket == null) {
            return null;
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot());
        }
        double eta = Math.clamp(2.8 / fall, 1, 4);
        double x = player.x() + vx * eta;
        double z = player.z() + vz * eta;
        var down = Pos.aim(player, x, player.y() - 2.5, z);
        if (hit != null && "up".equals(hit.face()) && player.pitch() > 54
                && Navigator.dryGround(hit.block()) && player.y() - hit.y() < 4.2
                && Math.abs(hit.x() + 0.5 - x) < 0.95 && Math.abs(hit.z() + 0.5 - z) < 0.95) {
            water = Pos.adjacent(hit);
            useAfter = player.tick() + 5;
            collectUntil = player.tick() + 17;
            return player.still().interact();
        }
        return down;
    }
}
