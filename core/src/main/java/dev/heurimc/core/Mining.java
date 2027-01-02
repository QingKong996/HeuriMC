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

    static boolean falling(String block) {
        return block.equals("minecraft:gravel") || block.equals("minecraft:sand") || block.equals("minecraft:red_sand");
    }

    static boolean vegetation(String block) {
        return block.equals("minecraft:leaf_litter") || block.equals("minecraft:wildflowers")
                || block.equals("minecraft:short_grass") || block.equals("minecraft:tall_grass")
                || block.equals("minecraft:fern") || block.equals("minecraft:large_fern")
                || block.equals("minecraft:snow") || block.equals("minecraft:vine")
                || block.equals("minecraft:azalea") || block.equals("minecraft:flowering_azalea")
                || block.equals("minecraft:moss_carpet") || block.equals("minecraft:pink_petals")
                || block.equals("minecraft:dead_bush") || block.endsWith("_leaves")
                || block.equals("minecraft:poppy") || block.equals("minecraft:dandelion")
                || block.equals("minecraft:bamboo") || block.equals("minecraft:bamboo_sapling")
                || block.equals("minecraft:sugar_cane") || block.equals("minecraft:bush")
                || block.equals("minecraft:short_dry_grass") || block.equals("minecraft:tall_dry_grass")
                || block.equals("minecraft:firefly_bush") || block.equals("minecraft:brown_mushroom")
                || block.equals("minecraft:red_mushroom")
                || block.equals("minecraft:crimson_roots") || block.equals("minecraft:warped_roots")
                || block.equals("minecraft:nether_sprouts") || block.endsWith("_fungus")
                || block.startsWith("minecraft:weeping_vines") || block.startsWith("minecraft:twisting_vines");
    }

    static boolean wartBlock(String item) {
        return item.equals("minecraft:warped_wart_block") || item.equals("minecraft:nether_wart_block");
    }

    static boolean filler(String item) {
        return switch (item) {
            case "minecraft:dirt", "minecraft:andesite", "minecraft:granite", "minecraft:diorite",
                    "minecraft:netherrack", "minecraft:tuff", "minecraft:basalt", "minecraft:calcite",
                    "minecraft:polished_blackstone", "minecraft:polished_blackstone_bricks",
                    "minecraft:cracked_polished_blackstone_bricks", "minecraft:end_stone" -> true;
            default -> Crafting.cobble(item) || wartBlock(item);
        };
    }

    static Controls equip(Observation player, Stack stack) {
        return stack.slot() == player.selectedSlot() ? null : Crafting.equip(player, stack.slot());
    }

    static Stack pick(Observation player) {
        return pick(player, false);
    }

    static int pickUses(Observation player) {
        int uses = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && stack.item().endsWith("_pickaxe")) {
                uses += stack.durability();
            }
        }
        return uses;
    }

    static Stack pick(Observation player, boolean preserveIron) {
        Stack best = null;
        int rank = 0;
        for (var stack : player.inventory()) {
            int value = switch (stack.item()) {
                case "minecraft:diamond_pickaxe" -> 5;
                case "minecraft:iron_pickaxe" -> 4;
                case "minecraft:stone_pickaxe" -> 3;
                case "minecraft:wooden_pickaxe" -> 2;
                default -> 0;
            };
            if (preserveIron && (value == 4 && stack.durability() <= 24
                    || value == 5 && stack.durability() <= (player.dimension().equals("minecraft:the_nether")
                    ? 24 : player.count("minecraft:obsidian") < 10 ? 64 : 36))) {
                // Reserved picks sort below wood even when a hotbar swap reverses inventory order.
                value = 1;
            }
            if (stack.slot() >= 36 || value == 0 || value < rank) {
                continue;
            }
            if (value > rank || best == null || (value == 2 || value == 3
                    ? stack.durability() < best.durability() : stack.durability() > best.durability())) {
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
                 "minecraft:snow_block", "minecraft:red_sand", "minecraft:soul_sand", "minecraft:soul_soil" -> {
                var shovel = player.find(item -> item.endsWith("_shovel"));
                yield shovel != null ? shovel : player.find(Mining::nonWeapon);
            }
            case "minecraft:cobweb" -> {
                var sword = player.find(item -> item.endsWith("_sword"));
                yield sword != null ? sword : player.find(Mining::nonWeapon);
            }
            case "minecraft:crafting_table", "minecraft:hay_block",
                 "minecraft:melon" -> player.find(Mining::nonWeapon);
            default -> pick(player, !hit.block().endsWith("diamond_ore") && !hit.block().endsWith("gold_ore")
                    && !hit.block().endsWith("redstone_ore") && !hit.block().endsWith("emerald_ore")
                    && !hit.block().endsWith("obsidian"));
        };
        if (tool != null && tool.slot() != player.selectedSlot()) {
            return Crafting.equip(player, tool.slot());
        }
        return player.still().mine();
    }

    private static boolean nonWeapon(String item) {
        return !item.endsWith("_pickaxe") && !item.endsWith("_sword") && !item.endsWith("_shovel");
    }
}
