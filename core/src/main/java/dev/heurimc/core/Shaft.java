package dev.heurimc.core;

import java.util.function.Predicate;

final class Shaft {
    private int border;
    private int row;
    private boolean alongZ;
    private boolean aligned;
    private boolean checked;
    private int floor;
    private int adjusting;
    private int missed;
    private int blocked;

    void reset() {
        aligned = false;
        checked = false;
        adjusting = 0;
        missed = 0;
    }

    void follow(int heading) {
        reset();
        alongZ = heading % 180 == 0;
    }

    Controls descend(Observation player) {
        return descend(player, floor -> false);
    }

    Controls descend(Observation player, Predicate<Pos> unsafeFloor) {
        if (player.inWater()) {
            reset();
            return Controls.look(player.yaw(), -10).move(true, true);
        }
        if (!player.onGround()) {
            return player.still();
        }
        if (!aligned) {
            border = (int) Math.round(alongZ ? player.z() : player.x());
            row = (int) Math.floor(alongZ ? player.x() : player.z());
            aligned = true;
        }
        int level = Pos.feet(player).y() - 1;
        Pos first = alongZ ? new Pos(row, level, border - 1) : new Pos(border - 1, level, row);
        Pos second = alongZ ? first.offset(0, 0, 1) : first.offset(1, 0, 0);
        // Reject the entire shaft before moving to the seam or removing either support.
        if (unsafeFloor.test(first) || unsafeFloor.test(second)) {
            reset();
            return null;
        }
        if (wetSeam(player, first, second)) {
            return reposition(player);
        }
        double centerX = alongZ ? row + 0.5 : border;
        double centerZ = alongZ ? border : row + 0.5;
        if (Math.abs(player.x() - centerX) > 0.2 || Math.abs(player.z() - centerZ) > 0.2) {
            checked = false;
            missed = 0;
            if (++adjusting > 22) {
                return reposition(player);
            }
            return Pos.aim(player, centerX, player.y() - 1, centerZ).move(true, false).sneaking();
        }
        adjusting = 0;
        if (floor != level) {
            floor = level;
            checked = false;
            missed = 0;
            blocked = 0;
        }
        Pos target = checked ? second : first;
        var aim = target.aim(player);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (hit == null && ++missed < 12) {
            return player.still();
        }
        missed = 0;
        if (hit == null || Mining.liquid(hit.block()) || hit.block().equals("minecraft:bedrock")) {
            return reposition(player);
        }
        if (!checked && target.offset(0, -1, 0).matches(hit) && hit.face().equals("up")
                && Navigator.dryGround(hit.block())) {
            checked = true;
            return player.still();
        }
        if (!target.matches(hit) || !hit.face().equals("up")) {
            return reposition(player);
        }
        if (!checked) {
            for (var face : player.view().blocks()) {
                if (second.matches(face) && face.face().equals("up") && Navigator.dryGround(face.block())) {
                    return Mining.breakBlock(player);
                }
            }
            return reposition(player);
        }
        return Mining.breakBlock(player);
    }

    private static boolean wetSeam(Observation player, Pos first, Pos second) {
        for (var face : player.view().blocks()) {
            if (!Mining.liquid(face.block()) || face.y() <= first.y() || face.y() > first.y() + 2) {
                continue;
            }
            int dx = Math.max(Math.max(first.x() - face.x(), face.x() - second.x()), 0);
            int dz = Math.max(Math.max(first.z() - face.z(), face.z() - second.z()), 0);
            // An adjacent flow above the floor will enter either cut as soon as it opens.
            if (dx + dz <= 1) {
                return true;
            }
        }
        return false;
    }

    private Controls reposition(Observation player) {
        reset();
        alongZ = !alongZ;
        blocked++;
        if (blocked % 4 >= 2) {
            double axis = alongZ ? player.z() : player.x();
            border = (int) Math.floor(axis) + (axis - Math.floor(axis) >= 0.5 ? 0 : 1);
            row = (int) Math.floor(alongZ ? player.x() : player.z());
            aligned = true;
        }
        return player.still().sneaking();
    }
}
