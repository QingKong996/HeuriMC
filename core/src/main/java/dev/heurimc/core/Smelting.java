package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Observation.Stack;

final class Smelting {
    private int source;
    private int lastAction;
    private int lastProduct;
    private float health;

    Controls step(Observation player) {
        var menu = player.menu();
        var still = player.still();
        boolean hurt = player.health() < health;
        health = player.health();
        if (hurt) {
            return Crafting.close(player);
        }
        Stack cursor = menu.cursor();
        if (cursor != null) {
            if ((cursor.item().equals("minecraft:raw_iron") || Food.raw(cursor.item())) && menu.at(0) == null) {
                return still.click(0, 0, Input.PICKUP);
            }
            if (fuel(cursor.item()) && menu.at(1) == null && !menu.lit() && menu.at(0) != null) {
                lastAction = player.tick();
                return still.click(1, 1, Input.PICKUP);
            }
            return still.click(source, 0, Input.PICKUP);
        }
        if (menu.at(2) != null) {
            lastProduct = player.tick();
            return still.click(2, 0, Input.QUICK_MOVE);
        }
        if (player.tick() - lastAction <= 2 || player.tick() - lastProduct <= 2) {
            return still;
        }
        if (menu.at(0) == null) {
            Stack ingredient = player.find("minecraft:raw_iron"::equals);
            if (ingredient == null && (player.count("minecraft:coal") > 0 || player.count(Crafting::planks) > 8)) {
                ingredient = player.find(Food::raw);
            }
            if (ingredient == null) {
                return Crafting.close(player);
            }
            source = menu.inventorySlot(ingredient.slot());
            return still.click(source, 0, Input.PICKUP);
        }
        if (!menu.lit() && menu.at(1) == null) {
            Stack fuel = player.find("minecraft:coal"::equals);
            if (fuel == null) {
                fuel = player.find(Smelting::fuel);
            }
            if (fuel == null) {
                return Crafting.close(player);
            }
            source = menu.inventorySlot(fuel.slot());
            return still.click(source, 0, Input.PICKUP);
        }
        return still;
    }

    private static boolean fuel(String item) {
        return item.equals("minecraft:coal") || item.equals("minecraft:charcoal") || Crafting.planks(item)
                || GatherWood.log(item) || item.equals("minecraft:wooden_pickaxe");
    }
}
