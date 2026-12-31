package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

record Pos(int x, int y, int z) {
    static Pos of(BlockFace face) {
        return new Pos(face.x(), face.y(), face.z());
    }

    static Pos feet(Observation player) {
        int floor = (int) Math.floor(player.y() + 0.001);
        if (player.onGround() && player.y() - floor >= 0.5) {
            floor++;
        }
        return new Pos((int) Math.floor(player.x()), floor,
                (int) Math.floor(player.z()));
    }

    Pos offset(int dx, int dy, int dz) {
        return new Pos(x + dx, y + dy, z + dz);
    }

    static Pos adjacent(BlockFace face) {
        var hit = of(face);
        return switch (face.face()) {
            case "up" -> hit.offset(0, 1, 0);
            case "down" -> hit.offset(0, -1, 0);
            case "east" -> hit.offset(1, 0, 0);
            case "west" -> hit.offset(-1, 0, 0);
            case "south" -> hit.offset(0, 0, 1);
            case "north" -> hit.offset(0, 0, -1);
            default -> throw new IllegalArgumentException(face.face());
        };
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
