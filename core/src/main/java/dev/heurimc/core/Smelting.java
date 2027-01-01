package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Observation.Stack;

final class Smelting {
    private String ingredient = "";
    private int keep;
    private int source;
    private int waitUntil;
    private int progressBy;
    private boolean addingFuel;
    private float health;

    void plan(Observation player, String item, int amount) {
        ingredient = item;
        keep = Math.max(0, player.count(item) - amount);
        addingFuel = false;
        health = player.health();
        progressBy = player.tick() + 320;
    }

    static int capacity(Observation player) {
        return capacity(player, 0);
    }

    static int capacity(Observation player, int construction) {
        boolean shield = player.equipped("minecraft:shield")
                || player.count("minecraft:shield") > 0;
        int reserve = construction + (shield ? player.dimension().equals("minecraft:the_nether") ? 4 : 8 : 14);
        int planks = Math.max(0, player.count(Smelting::wood) - reserve);
        return player.count(Smelting::coal) * 8 + planks * 3 / 2;
    }

    private static boolean coal(String item) {
        return item.equals("minecraft:coal") || item.equals("minecraft:charcoal");
    }

    private static boolean wood(String item) {
        return Crafting.planks(item)
                && !item.equals("minecraft:crimson_planks")
                && !item.equals("minecraft:warped_planks");
    }

    private static Stack fuel(Observation player) {
        var lava = player.find("minecraft:lava_bucket"::equals);
        if (lava != null) {
            return lava;
        }
        Stack coal = player.find(Smelting::coal);
        if (coal != null) {
            return coal;
        }
        return capacity(player) > 0 ? player.find(Smelting::wood) : null;
    }

    Controls step(Observation player) {
        var menu = player.menu();
        var still = player.still();
        var input = menu.at(0);
        var cursor = menu.cursor();

        boolean hurt = player.health() < health;
        health = player.health();
        if (hurt || player.burning() || player.inLava() || WaterEscape.needsAir(player)
                || player.tick() >= progressBy) {
            return Crafting.close(player);
        }

        if (cursor != null) {
            if (addingFuel) {
                addingFuel = false;
                if (input != null && menu.at(1) == null) {
                    waitUntil = player.tick() + 3;
                    return still.click(1, 1, Input.PICKUP);
                }
            } else if (cursor.item().equals(ingredient)) {
                int remaining = player.count(ingredient) + cursor.count() - keep;
                if (remaining > 0 && (input == null || input.item().equals(ingredient))) {
                    int button = cursor.count() <= remaining ? 0 : 1;
                    return still.click(0, button, Input.PICKUP);
                }
            }
            return still.click(source, 0, Input.PICKUP);
        }

        if (player.tick() < waitUntil) {
            return still;
        }
        if (menu.at(2) != null) {
            progressBy = player.tick() + 320;
            return take(player, 2);
        }

        if (input == null) {
            if (player.count(ingredient) <= keep
                    || !menu.lit() && menu.at(1) == null && fuel(player) == null) {
                return menu.at(1) == null ? Crafting.close(player) : take(player, 1);
            }
            Stack next = player.find(ingredient::equals);
            if (next == null) {
                return Crafting.close(player);
            }
            source = menu.inventorySlot(next.slot());
            return still.click(source, 0, Input.PICKUP);
        }

        if (menu.at(1) == null && (!menu.lit() || input.count() > 1)) {
            Stack fuel = fuel(player);
            if (fuel != null) {
                addingFuel = true;
                source = menu.inventorySlot(fuel.slot());
                return still.click(source, 0, Input.PICKUP);
            }
            if (!menu.lit()) {
                return take(player, 0);
            }
        }
        return still;
    }

    private Controls take(Observation player, int slot) {
        Stack stack = player.menu().at(slot);
        if (Backpack.occupied(player) >= 36 && player.inventory().stream()
                .noneMatch(s -> s.slot() < 36 && s.item().equals(stack.item()) && s.count() < 64)) {
            return Crafting.close(player);
        }
        waitUntil = player.tick() + 3;
        return player.still().click(slot, 0, Input.QUICK_MOVE);
    }
}
