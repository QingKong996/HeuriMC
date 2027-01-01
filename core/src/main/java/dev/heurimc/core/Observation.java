package dev.heurimc.core;

import java.util.List;
import java.util.function.Predicate;

public record Observation(
        int tick,
        String dimension,
        double x, double y, double z, double eyeY,
        float yaw, float pitch,
        boolean onGround, boolean inWater, boolean inLava, boolean burning,
        boolean horizontalCollision, boolean freezing,
        float health, int food, int air, boolean attackReady,
        int selectedSlot,
        List<Stack> inventory,
        Menu menu,
        View view
) {
    public Observation {
        inventory = List.copyOf(inventory);
    }

    public int count(Predicate<String> matches) {
        int count = 0;
        for (var stack : inventory) {
            if (stack.slot() < 36 && matches.test(stack.item())) {
                count += stack.count();
            }
        }
        return count;
    }

    public int count(String item) {
        return count(item::equals);
    }

    public Stack find(Predicate<String> matches) {
        for (var stack : inventory) {
            if (stack.slot() < 36 && matches.test(stack.item())) {
                return stack;
            }
        }
        return null;
    }

    public boolean equipped(String item) {
        for (var stack : inventory) {
            if (stack.slot() >= 36 && item.equals(stack.item())) {
                return true;
            }
        }
        return false;
    }

    public Controls still() {
        return Controls.look(yaw, pitch);
    }

    public record Stack(int slot, String item, int count, int durability, int limit) {}

    public record Menu(String kind, List<Stack> contents, Stack cursor, boolean lit) {
        public Menu {
            contents = List.copyOf(contents);
        }

        public Stack at(int slot) {
            for (var stack : contents) {
                if (stack.slot() == slot) {
                    return stack;
                }
            }
            return null;
        }

        public int inventorySlot(int slot) {
            int first = switch (kind) {
                case "inventory" -> 9;
                case "crafting_table" -> 10;
                case "furnace" -> 3;
                default -> throw new IllegalStateException("Unsupported menu: " + kind);
            };
            return first + (slot < 9 ? slot + 27 : slot - 9);
        }
    }

    public record View(double verticalFov, double horizontalFov, List<BlockFace> blocks,
                       List<SeenEntity> entities, BlockFace crosshair, SeenEntity targeted) {
        public View {
            blocks = List.copyOf(blocks);
            entities = List.copyOf(entities);
        }
    }

    public record BlockFace(int x, int y, int z, String block, String face, Boolean eye) {}

    public record SeenEntity(String type, double hitX, double hitY, double hitZ, String item, String part) {
        public double distance(Observation player) {
            return Math.hypot(Math.hypot(hitX - player.x(), hitZ - player.z()), hitY - player.eyeY());
        }

        public Controls aim(Observation player) {
            return Pos.aim(player, hitX, hitY, hitZ);
        }
    }
}
