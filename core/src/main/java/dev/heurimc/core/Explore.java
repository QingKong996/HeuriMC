package dev.heurimc.core;

final class Explore {
    private float heading;
    private double scan;
    private int nextScan;
    private int stuck;
    private int walkTicks;

    Controls step(Observation player) {
        if (walkTicks == 0) {
            heading = player.yaw();
        }
        if (walkTicks >= nextScan && scan == 0) {
            scan = 360;
        }
        if (scan > 0 && !player.inWater()) {
            double step = Math.min(72, player.view().horizontalFov() * 0.8);
            scan = Math.max(0, scan - step);
            nextScan = walkTicks + 45;
            return Controls.look((float) (heading + scan), 8);
        }
        walkTicks++;
        if (player.horizontalCollision() && !player.inWater()) {
            stuck++;
        } else {
            stuck = 0;
        }
        if (stuck > 10 || unsafe(player, heading)) {
            heading = (heading + 109) % 360;
            stuck = 0;
            return Controls.look(heading, 25).move(false, player.inWater());
        }
        return Controls.look(heading, 22).move(true, jump(player));
    }

    static boolean jump(Observation player) {
        return player.inWater() || player.onGround() && player.horizontalCollision();
    }

    static boolean unsafe(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        int x = (int) Math.floor(player.x() - 1.25 * Math.sin(angle));
        int z = (int) Math.floor(player.z() + 1.25 * Math.cos(angle));
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && (face.block().equals("minecraft:lava")
                    || face.block().equals("minecraft:powder_snow")
                    || face.face().equals("up") && face.y() + 1 < player.y() - 3
                    && !face.block().equals("minecraft:water"))) {
                return true;
            }
        }
        return false;
    }
}
