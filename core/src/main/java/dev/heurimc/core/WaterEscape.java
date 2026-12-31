package dev.heurimc.core;

final class WaterEscape {
    private int wet;
    private int dry;
    private int blocked;
    private float heading;
    private int until;
    private Pos ledge;
    private Pos digging;
    private int clearAbove;
    private int checkAbove;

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
            clearAbove = 0;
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
        if (wet > 80 && blocked >= 20 && digging == null && player.tick() >= checkAbove) {
            clearAbove = player.tick() + 110;
            checkAbove = clearAbove + 45;
        }
        if (player.tick() < clearAbove && player.inWater()) {
            var up = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, up)) {
                return up.move(false, true);
            }
            var ceiling = player.view().crosshair();
            if (ceiling != null && ceiling.y() - player.eyeY() < 1.3 && !Mining.liquid(ceiling.block())) {
                return Mining.breakBlock(player).move(false, true);
            }
            clearAbove = 0;
            blocked = 0;
        }
        if (blocked < 12 && player.tick() >= until) {
            return null;
        }
        if (player.tick() >= until) {
            heading = until == 0 ? (float) (Math.rint(player.yaw() / 90) * 90 + 90) : (heading + 90) % 360;
            until = player.tick() + 220;
            blocked = 0;
            ledge = null;
            digging = null;
        }
        if (ledge == null) {
            var ahead = Controls.look(heading, 12);
            if (Mining.aligned(player, ahead) && player.view().crosshair() != null) {
                var hit = player.view().crosshair();
                if (!Mining.liquid(hit.block()) && Pos.of(hit).distance(player) < 2.2) {
                    int surface = Math.max((int) Math.floor(player.y()) + 1, hit.y() - 1);
                    for (var face : player.view().blocks()) {
                        if (face.block().equals("minecraft:water") && face.face().equals("up")
                                && Pos.of(face).distance(player) < 1.7) {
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
        boolean afloat = !player.onGround() && player.y() < ledge.y() - 1.1;
        if (digging != null) {
            if (digging.matches(hit) && !Mining.liquid(hit.block())) {
                return Mining.breakBlock(player).move(false, afloat);
            }
            var aim = digging.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim.move(false, afloat);
            }
            if (hit != null && !Mining.liquid(hit.block()) && hit.y() >= ledge.y()
                    && Pos.of(hit).distance(player) < 2.3) {
                digging = Pos.of(hit);
                return Mining.breakBlock(player).move(false, afloat);
            }
            digging = null;
        }
        for (var face : player.view().blocks()) {
            if (upper.matches(face) && !Mining.liquid(face.block())) {
                digging = upper;
                break;
            }
            if (ledge.matches(face) && !Mining.liquid(face.block())) {
                digging = ledge;
            }
        }
        if (digging != null) {
            return digging.aim(player).move(false, afloat);
        }
        return ledge.aim(player).move(true, true);
    }
}
