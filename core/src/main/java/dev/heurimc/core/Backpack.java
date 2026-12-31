package dev.heurimc.core;

import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class Backpack {
    private static final Set<String> SPOIL = Set.of(
            "minecraft:granite", "minecraft:diorite", "minecraft:andesite", "minecraft:tuff",
            "minecraft:dirt", "minecraft:gravel", "minecraft:sandstone", "minecraft:dripstone_block",
            "minecraft:sulfur", "minecraft:cinnabar", "minecraft:raw_copper", "minecraft:leaf_litter",
            "minecraft:netherrack", "minecraft:basalt", "minecraft:calcite", "minecraft:redstone",
            "minecraft:soul_sand", "minecraft:soul_soil", "minecraft:quartz", "minecraft:nether_brick",
            "minecraft:magma_cream", "minecraft:leather", "minecraft:crying_obsidian",
            "minecraft:fire_charge", "minecraft:nether_wart_block", "minecraft:weeping_vines",
            "minecraft:crimson_roots", "minecraft:warped_roots", "minecraft:wildflowers",
            "minecraft:rotten_flesh", "minecraft:spider_eye", "minecraft:bone", "minecraft:gunpowder");
    private final Map<String, Integer> protectedItems = new HashMap<>();
    private int nextDrop;

    void remember(Observation player) {
        for (var stack : player.inventory()) {
            protectedItems.merge(stack.item(), stack.count(), Integer::sum);
        }
    }

    static int occupied(Observation player) {
        int count = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36) {
                count++;
            }
        }
        return count;
    }

    Controls tidy(Observation player) {
        if (player.tick() < nextDrop || !player.onGround()
                || player.menu().cursor() != null) {
            return null;
        }

        int occupied = occupied(player);
        if (occupied < 32) {
            return null;
        }

        int rock = player.count(Crafting::cobble);
        int blocks = player.count(Mining::filler);
        int reserve = occupied >= 35 ? 128 : 192;
        Stack best = null;

        for (var stack : player.inventory()) {
            if (stack.slot() >= 36) {
                continue;
            }

            String item = stack.item();
            int remaining = player.count(item) - stack.count();
            if (remaining < protectedItems.getOrDefault(item, 0)) {
                continue;
            }

            if (item.equals("minecraft:gravel") && remaining == 0
                    && (player.count("minecraft:flint_and_steel") == 0
                    || player.count("minecraft:flint") < Supplies.arrowBatches(player))) {
                continue;
            }

            if (Mining.filler(item) && blocks - stack.count() < (occupied >= 35 ? 64 : 128)) {
                continue;
            }

            boolean expendable = SPOIL.contains(item)
                    || item.endsWith("_sapling")
                    || item.equals("minecraft:wheat_seeds")
                    || item.equals("minecraft:egg")
                    || Crafting.cobble(item) && rock - stack.count() >= reserve
                    || obsolete(player, stack);

            if (expendable && (best == null || stack.count() < best.count())) {
                best = stack;
            }
        }

        if (best == null) {
            return null;
        }

        nextDrop = player.tick() + (occupied >= 35 ? 24 : 80);
        return Controls.look(player.yaw() + 180, 0)
                .click(player.menu().inventorySlot(best.slot()), 1, Controls.Input.THROW);
    }

    private static boolean obsolete(Observation player, Stack stack) {
        return switch (stack.item()) {
            case "minecraft:wooden_pickaxe" -> player.inventory().stream()
                    .anyMatch(s -> s.slot() < 36 && s.item().equals("minecraft:stone_pickaxe")
                            && s.durability() >= 24);
            case "minecraft:stone_sword" -> player.count("minecraft:iron_sword") > 0
                    || player.count("minecraft:diamond_sword") > 0;
            default -> false;
        };
    }
}
