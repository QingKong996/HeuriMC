package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

record Pos(int x, int y, int z) {
    static Pos of(BlockFace face) {
        return new Pos(face.x(), face.y(), face.z());
    }

    double distance(Observation player) {
        return Math.hypot(x + 0.5 - player.x(), z + 0.5 - player.z());
    }

    boolean matches(BlockFace face) {
        return face != null && x == face.x() && y == face.y() && z == face.z();
    }

    Controls aim(Observation player) {
        return aim(player, x + 0.5, y + 0.5, z + 0.5);
    }

    static Controls aim(Observation player, double x, double y, double z) {
        double dx = x - player.x();
        double dz = z - player.z();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(player.eyeY() - y, Math.hypot(dx, dz)));
        return Controls.look(yaw, pitch);
    }
}
