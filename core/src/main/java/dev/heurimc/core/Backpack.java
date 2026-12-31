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
            "minecraft:netherrack", "minecraft:basalt", "minecraft:calcite", "minecraft:redstone");
    private final Map<String, Integer> protectedItems = new HashMap<>();
    private int nextDrop;

    void remember(Observation player) {
        for (var stack : player.inventory()) {
            protectedItems.merge(stack.item(), stack.count(), Integer::sum);
        }
    }

    Controls tidy(Observation player) {
        if (player.inventory().size() < 32 || player.tick() < nextDrop
                || !player.onGround() || player.menu().cursor() != null) {
            return null;
        }
        Stack best = null;
        int rock = player.count(Crafting::cobble);
        int occupied = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() >= 36) {
                continue;
            }
            occupied++;
            if (player.count(stack.item()) - stack.count() < protectedItems.getOrDefault(stack.item(), 0)) {
                continue;
            }
            if (stack.item().equals("minecraft:gravel") && player.count("minecraft:flint_and_steel") == 0) {
                continue;
            }
            boolean expendable = SPOIL.contains(stack.item()) || stack.item().endsWith("_sapling")
                    || Crafting.cobble(stack.item()) && rock - stack.count() >= 192;
            if (expendable && (best == null || stack.count() > best.count())) {
                best = stack;
            }
        }
        if (occupied < 32 || best == null || occupied < 35 && best.count() < 20) {
            return null;
        }
        nextDrop = player.tick() + (occupied < 35 ? 100 : 24);
        return Controls.look(player.yaw() + 180, 0)
                .click(player.menu().inventorySlot(best.slot()), 1, Controls.Input.THROW);
    }
}
