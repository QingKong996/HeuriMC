package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

final class Workshop {
    private static final String TABLE = "minecraft:crafting_table";
    private static final String FURNACE = "minecraft:furnace";
    private final Station bench = new Station(TABLE);
    private final Station furnace = new Station(FURNACE);
    private final Crafting crafting = new Crafting();
    private final Smelting smelting = new Smelting();
    private Recipe requested;
    private boolean searched;

    Controls menu(Observation player) {
        if (crafting.busy()) {
            return crafting.step(player);
        }
        return switch (player.menu().kind()) {
            case "crafting_table" -> useBench(player);
            case "furnace" -> smelting.step(player);
            case "inventory" -> null;
            default -> Crafting.close(player);
        };
    }

    private Controls useBench(Observation player) {
        if (requested != null) {
            var recipe = requested;
            requested = null;
            return crafting.start(player, recipe);
        }
        if (player.count("minecraft:stone_pickaxe") > 0 && player.count(item -> item.endsWith("_sword")) == 0
                && player.count(Crafting::cobble) >= 2) {
            if (player.count("minecraft:stick") > 0) {
                return crafting.start(player, Recipe.STONE_SWORD);
            }
            if (player.count(Crafting::planks) >= 2) {
                return crafting.start(player, Recipe.STICKS);
            }
        }
        if (player.count("minecraft:stone_pickaxe") > 0 && player.count(item -> item.endsWith("_shovel")) == 0
                && player.count(Crafting::cobble) > 0
                && player.count(Crafting::planks) >= 10) {
            return crafting.start(player, player.count("minecraft:stick") >= 2 ? Recipe.STONE_SHOVEL : Recipe.STICKS);
        }
        return Crafting.close(player);
    }

    boolean hasTable(Observation player) {
        return bench.known() || player.count(TABLE) > 0;
    }

    boolean hasFurnace(Observation player) {
        return furnace.known() || player.count(FURNACE) > 0;
    }

    Controls craft(Observation player, Recipe recipe) {
        if (!recipe.needsTable()) {
            return crafting.start(player, recipe);
        }
        requested = recipe;
        return recipe == Recipe.WOOD_PICK && Mining.pick(player) == null ? bench.open(player) : bench.underground(player);
    }

    Controls smelt(Observation player, String item, int amount) {
        if (!hasFurnace(player)) {
            return craft(player, Recipe.FURNACE);
        }
        smelting.plan(player, item, amount);
        return furnace.underground(player);
    }

    Controls pack(Observation player) {
        if (furnace.known()) {
            var action = furnace.pack(player);
            if (action != null) {
                return action;
            }
        }
        if (!searched || bench.known()) {
            var action = bench.pack(player);
            if (action != null) {
                return action;
            }
            searched = true;
        }
        return null;
    }
}
