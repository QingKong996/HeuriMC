package dev.heurimc.core;

final class Waterfall {
    private Pos ledge;
    private Pos channel;
    private int started;
    private int poured;
    private int nextTry;
    private int exitUntil;
    private int dx, dz;
    private boolean pool;
    private boolean collecting;
    private boolean breathing;

    boolean descending() {
        return channel != null;
    }

    void begin(Observation player, Pos gap) {
        if (gap == null || channel != null || player.tick() < nextTry || !player.onGround()) {
            return;
        }
        if (unsafeDescent(player, gap) || exposed(player)) {
            return;
        }
        Pos base = Pos.feet(player).offset(0, -1, 0);
        if (Math.abs(gap.x() - base.x()) + Math.abs(gap.z() - base.z()) != 1 || gap.y() != base.y()) {
            return;
        }
        if ((player.y() < 65 || player.count("minecraft:water_bucket") == 0)
                && player.view().blocks().stream().noneMatch(face -> face.block().equals("minecraft:water"))) {
            return;
        }
        pool = collecting = breathing = false;
        ledge = base;
        channel = gap;
        started = player.tick();
        poured = 0;
        exitUntil = 0;
        dx = gap.x() - base.x();
        dz = gap.z() - base.z();
    }

    Controls step(Observation player) {
        if (channel == null) {
            return null;
        }
        if (player.onGround() && !player.inWater() && (exposed(player)
                || poured != 0 && player.y() <= ledge.y() + 0.05 || unsafeDescent(player, channel))) {
            finish(player);
            return null;
        }
        boolean descending = collecting && player.count("minecraft:water_bucket") > 0
                && player.y() < ledge.y() - 2 && !player.onGround() && channel.distance(player) < 1.6;
        if (channel.distance(player) > 3.2 || player.tick() > started + (descending ? 1600 : 450)
                || player.air() < 80 && !descending) {
            return finish(player);
        }
        if (pool) {
            if (player.inWater() || player.onGround() && (player.y() < ledge.y() || player.tick() > started + 20)) {
                return finish(player);
            }
            return channel.aim(player).move(channel.distance(player) > 0.37, false);
        }
        if (poured == 0) {
            return pour(player);
        }
        int elapsed = player.tick() - poured;
        if (!collecting && player.count("minecraft:water_bucket") > 0 && elapsed > 6) {
            return finish(player);
        }
        int fillTime = Math.clamp((ledge.y() - 58) * 5, 32, 220);
        if (elapsed < fillTime && player.onGround()) {
            return channel.aim(player).sneaking();
        }
        if (player.onGround() && player.y() < ledge.y() - 0.6) {
            if (exitUntil == 0) {
                exitUntil = player.tick() + 32;
            }
            if (!player.inWater() || player.tick() > exitUntil) {
                return finish(player);
            }
            return Controls.look((float) Math.toDegrees(Math.atan2(-dx, dz)), 38).move(true, true);
        }
        var aim = Pos.aim(player, channel.x() + 0.5, player.y() - 2, channel.z() + 0.5);
        // Follow the receding stream down a deep shaft. A normal swimming exit can leave it in midair.
        if (descending) {
            breathing = player.air() < 115 || breathing && player.air() < 255;
            if (breathing) {
                return aim.pitch(-85).move(channel.distance(player) > 0.6, player.inWater());
            }
            return aim.move(channel.distance(player) > 0.37, false).sneaking();
        }
        if (!player.inWater()) {
            return aim.move(channel.distance(player) > (player.onGround() ? 0.1 : 0.32), false);
        }
        if (player.onGround()) {
            return aim.move(true, false);
        }
        var hit = player.view().crosshair();
        if (!collecting && player.y() < ledge.y() + 0.4 && channel.matches(hit)
                && hit.block().equals("minecraft:water")) {
            var bucket = player.find("minecraft:bucket"::equals);
            if (bucket == null || bucket.slot() != player.selectedSlot()) {
                return aim.sneaking();
            }
            collecting = true;
            return player.still().interact().sneaking();
        }
        if (player.air() < 215) {
            double x = channel.x() + 0.5 + dx * 0.58;
            double z = channel.z() + 0.5 + dz * 0.58;
            return Pos.aim(player, x, player.y() - 2, z)
                    .move(Math.hypot(x - player.x(), z - player.z()) > 0.06, false).sneaking();
        }
        return aim.move(channel.distance(player) > 0.35, false).sneaking();
    }

    private Controls pour(Observation player) {
        var bucket = player.find("minecraft:water_bucket"::equals);
        if (player.tick() - started > 70 || !player.onGround()) {
            return finish(player);
        }
        double progress = (player.x() - ledge.x() - 0.5) * dx + (player.z() - ledge.z() - 0.5) * dz;
        if (progress < 0.65) {
            return channel.aim(player).move(true, false).sneaking();
        }
        for (var face : player.view().blocks()) {
            if (face.x() == channel.x() && face.z() == channel.z() && face.y() < channel.y()
                    && face.face().equals("up") && face.block().equals("minecraft:water")) {
                pool = true;
                started = player.tick();
                return channel.aim(player).move(true, false);
            }
        }
        if (bucket == null || player.y() < 65) {
            return finish(player);
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot()).sneaking();
        }
        var aim = Pos.aim(player, ledge.x() + 0.5 + dx * 0.5, ledge.y() + 0.55,
                ledge.z() + 0.5 + dz * 0.5).sneaking();
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (!ledge.matches(hit) || !Pos.adjacent(hit).equals(channel)) {
            return finish(player);
        }
        poured = player.tick();
        return aim.interact();
    }

    private Controls finish(Observation player) {
        channel = null;
        nextTry = player.tick() + 140;
        return player.still().sneaking();
    }

    private static boolean unsafeDescent(Observation player, Pos gap) {
        for (var face : player.view().blocks()) {
            if (gap.x() != face.x() || gap.z() != face.z() || face.y() > gap.y()) {
                continue;
            }
            if (face.block().equals("minecraft:lava") || face.block().equals("minecraft:magma_block")
                    || face.face().equals("up") && face.y() >= gap.y() - 2 && Navigator.dryGround(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean exposed(Observation player) {
        return Combat.immediateThreat(player) || player.view().entities().stream().anyMatch(entity ->
                entity.distance(player) < 16 && switch (entity.type()) {
                    case "minecraft:skeleton", "minecraft:stray", "minecraft:bogged", "minecraft:parched",
                         "minecraft:pillager", "minecraft:arrow", "minecraft:trident" -> true;
                    default -> false;
                });
    }
}
