package dev.heurimc.core;

import java.util.List;

public record Observation(
        int tick,
        String dimension,
        double x, double y, double z, double eyeY,
        float yaw, float pitch,
        boolean onGround, boolean inWater, boolean horizontalCollision,
        float health, int food, int air,
        int selectedSlot,
        List<Stack> inventory,
        View view
) {
    public Observation {
        inventory = List.copyOf(inventory);
    }

    public record Stack(int slot, String item, int count) {}

    public record View(double verticalFov, double horizontalFov, List<BlockFace> blocks,
                       List<SeenEntity> entities, BlockFace crosshair) {
        public View {
            blocks = List.copyOf(blocks);
            entities = List.copyOf(entities);
        }
    }

    public record BlockFace(int x, int y, int z, String block, String face) {}

    public record SeenEntity(String type, double hitX, double hitY, double hitZ, String item) {}
}
