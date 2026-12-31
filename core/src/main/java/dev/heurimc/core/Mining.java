package dev.heurimc.core;

import dev.heurimc.core.Observation.Stack;

final class Mining {
    static boolean aligned(Observation player, Controls aim) {
        return Math.abs(player.pitch() - aim.pitch()) < 0.45
                && Math.cos(Math.toRadians(player.yaw() - aim.yaw())) > 0.9999;
    }

    static boolean liquid(String block) {
        return block.equals("minecraft:water") || block.equals("minecraft:lava");
    }

    static Stack pick(Observation player) {
        return pick(player, false);
    }

    static Stack pick(Observation player, boolean preserveIron) {
        Stack best = null;
        int rank = 0;
        for (var stack : player.inventory()) {
            int value = switch (stack.item()) {
                case "minecraft:diamond_pickaxe" -> 4;
                case "minecraft:iron_pickaxe" -> 3;
                case "minecraft:stone_pickaxe" -> 2;
                case "minecraft:wooden_pickaxe" -> 1;
                default -> 0;
            };
            if (preserveIron && value == 3 && stack.durability() <= 24) {
                value = 1;
            }
            if (stack.slot() < 36 && (value > rank || value == rank && best != null
                    && stack.durability() > best.durability())) {
                best = stack;
                rank = value;
            }
        }
        return best;
    }

    static Controls breakBlock(Observation player) {
        var hit = player.view().crosshair();
        if (hit == null || liquid(hit.block()) || hit.block().equals("minecraft:bedrock")) {
            return player.still();
        }
        var tool = switch (hit.block()) {
            case "minecraft:grass_block", "minecraft:dirt", "minecraft:gravel", "minecraft:sand",
                 "minecraft:clay", "minecraft:coarse_dirt", "minecraft:podzol", "minecraft:rooted_dirt",
                 "minecraft:snow_block", "minecraft:crafting_table" ->
                    player.find(item -> !item.endsWith("_pickaxe") && !item.endsWith("_sword"));
            default -> pick(player, !hit.block().endsWith("diamond_ore") && !hit.block().endsWith("gold_ore")
                    && !hit.block().endsWith("redstone_ore") && !hit.block().endsWith("emerald_ore"));
        };
        if (tool != null && tool.slot() != player.selectedSlot()) {
            return Crafting.equip(player, tool.slot());
        }
        return player.still().mine();
    }
}
