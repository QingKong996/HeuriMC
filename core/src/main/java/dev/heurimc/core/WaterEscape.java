package dev.heurimc.core;

final class WaterEscape {
    private int wet;
    private int dry;
    private int blocked;
    private float heading;
    private int until;
    private Pos ledge;
    private Pos digging;

    Controls step(Observation player) {
        if (player.freezing()) {
            return Controls.look(player.yaw(), 40).move(true, true).mine();
        }
        if (player.inWater()) {
            wet++;
            dry = 0;
        } else if (player.onGround() || ++dry > 15) {
            wet = 0;
            blocked = 0;
            ledge = null;
            digging = null;
            until = 0;
            return null;
        }
        if (player.air() < 260 && player.inWater()) {
            var above = Controls.look(player.yaw(), -90);
            var hit = player.view().crosshair();
            if (Mining.aligned(player, above) && hit != null && !Mining.liquid(hit.block())
                    && hit.y() - player.eyeY() < 1.7) {
                return Mining.breakBlock(player).move(false, true);
            }
            return above.move(false, true);
        }
        if (wet == 0) {
            return null;
        }
        if (player.horizontalCollision()) {
            blocked++;
        }
        if (blocked < 12 && player.tick() >= until) {
            return null;
        }
        if (player.tick() >= until) {
            heading = (float) (Math.rint(player.yaw() / 90) * 90 + 90);
            until = player.tick() + 220;
            blocked = 0;
            ledge = null;
            digging = null;
        }
        if (ledge == null) {
            var ahead = Controls.look(heading, 12);
            if (Mining.aligned(player, ahead) && player.view().crosshair() != null) {
                var hit = player.view().crosshair();
                if (!Mining.liquid(hit.block()) && Pos.of(hit).distance(player) < 1.6) {
                    int surface = (int) Math.round(player.y());
                    for (var face : player.view().blocks()) {
                        if (face.block().equals("minecraft:water") && face.face().equals("up")) {
                            surface = face.y() + 1;
                            break;
                        }
                    }
                    ledge = new Pos(hit.x(), surface, hit.z());
                }
            }
            return ahead.move(true, true);
        }
        if (ledge.distance(player) < 0.45 || ledge.distance(player) > 2.25) {
            ledge = null;
            digging = null;
            return Controls.look(heading, 0).move(true, true);
        }
        var hit = player.view().crosshair();
        var upper = ledge.offset(0, 1, 0);
        if (digging != null) {
            if (digging.matches(hit) && !Mining.liquid(hit.block())) {
                return Mining.breakBlock(player);
            }
            var aim = digging.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            digging = null;
        }
        for (var face : player.view().blocks()) {
            if ((upper.matches(face) || ledge.matches(face)) && !Mining.liquid(face.block())) {
                digging = Pos.of(face);
                return digging.aim(player);
            }
        }
        return ledge.aim(player).move(true, true);
    }
}
