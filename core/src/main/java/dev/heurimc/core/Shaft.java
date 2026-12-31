package dev.heurimc.core;

final class Shaft {
    private int border;
    private int row;
    private int floor;
    private boolean aligned;
    private boolean checked;
    private int adjusting;
    private int relocate;
    private float bearing;

    Controls descend(Observation player) {
        if (relocate > 0) {
            relocate--;
            return Controls.look(bearing, 40).move(true, Explore.jump(player));
        }
        if (player.inWater()) {
            return Controls.look(player.yaw(), -10).move(true, true);
        }
        if (!player.onGround()) {
            return player.still();
        }
        if (!aligned) {
            border = (int) Math.round(player.x());
            row = (int) Math.floor(player.z());
            aligned = true;
            checked = false;
        }
        if (Math.abs(player.x() - border) > 0.21 || Math.abs(player.z() - row - 0.5) > 0.25) {
            if (++adjusting > 18) {
                return relocate(player);
            }
            return Pos.aim(player, border, player.y() - 1, row + 0.5).move(true, false);
        }
        adjusting = 0;
        int level = Pos.feet(player).y() - 1;
        if (floor != level) {
            floor = level;
            checked = false;
        }
        int column = checked ? border : border - 1;
        var aim = Pos.aim(player, column + 0.5, floor + 1, row + 0.5);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (hit == null || Mining.liquid(hit.block()) || hit.block().equals("minecraft:bedrock")) {
            return relocate(player);
        }
        if (hit.y() == floor - 1 && !checked && hit.face().equals("up")) {
            checked = true;
            return player.still();
        }
        if (hit.y() < floor || hit.x() != column || hit.z() != row) {
            return relocate(player);
        }
        return Mining.breakBlock(player);
    }

    private Controls relocate(Observation player) {
        aligned = false;
        bearing = (player.yaw() + 120) % 360;
        relocate = 8;
        return Controls.look(bearing, 40);
    }
}
