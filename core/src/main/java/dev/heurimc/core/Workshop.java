package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Crafting.Recipe;

import java.util.EnumMap;
import java.util.Map;

final class Workshop {
    private static final String TABLE = "minecraft:crafting_table";
    private static final String FURNACE = "minecraft:furnace";
    private final Station bench = new Station(TABLE);
    private final Station furnace = new Station(FURNACE);
    private final Crafting crafting = new Crafting();
    private final Smelting smelting = new Smelting();
    private final Map<Recipe, Failure> failures = new EnumMap<>(Recipe.class);
    private Recipe requested;
    private boolean searched;
    private int cleanupStall;
    private int watchAfter;
    private int survey;
    private int resumeUntil;
    private Pos camp;

    private record Failure(int until, int attempts, int occupied, boolean hadCursor) {}

    Controls menu(Observation player) {
        if (crafting.busy()) {
            var action = crafting.step(player);
            trackOutcome(player);
            if (action != null) {
                return action;
            }
        }
        return switch (player.menu().kind()) {
            case "crafting_table" -> useBench(player);
            case "furnace" -> tendFurnace(player);
            case "inventory" -> cleanupInventory(player);
            default -> Crafting.close(player);
        };
    }

    private Controls tendFurnace(Observation player) {
        resumeUntil = 0;
        var action = smelting.step(player);
        if (player.tick() >= watchAfter && player.menu().lit() && player.menu().cursor() == null
                && player.menu().at(0) != null && action.click() == null) {
            camp = Pos.feet(player);
            survey = 4;
            resumeUntil = player.tick() + 110;
            watchAfter = player.tick() + 32;
            return Crafting.close(player);
        }
        return action;
    }

    Controls checkCamp(Observation player) {
        var placement = bench.finishJump(player);
        if (placement == null) {
            placement = furnace.finishJump(player);
        }
        if (placement != null) {
            return placement;
        }
        if (resumeUntil <= player.tick() || !furnace.known() || camp.distance(player) > 3
                || Math.abs(camp.y() - player.y()) > 1.2 || player.inWater() || player.burning()) {
            resumeUntil = 0;
            return null;
        }
        if (survey > 0) {
            survey--;
            return Controls.look(player.yaw() + 90, 10);
        }
        return furnace.open(player);
    }

    private Controls cleanupInventory(Observation player) {
        var menu = player.menu();
        if (menu.cursor() != null) {
            var stow = Crafting.stowCursor(player, -1);
            if (stow != null) {
                cleanupStall = 0;
                return stow;
            }
            return null;
        }
        for (int slot = 1; slot <= 4; slot++) {
            var stuck = menu.at(slot);
            if (stuck == null) {
                continue;
            }
            if (Crafting.canStore(player, stuck)) {
                cleanupStall = 0;
                return player.still().click(slot, 0, Input.QUICK_MOVE);
            }
            if (++cleanupStall > 8) {
                cleanupStall = 0;
                return Crafting.close(player);
            }
            return null;
        }
        cleanupStall = 0;
        return null;
    }

    private Controls useBench(Observation player) {
        if (player.menu().cursor() != null) {
            var stow = Crafting.stowCursor(player, -1);
            return stow != null ? stow : Crafting.close(player);
        }
        if (requested != null) {
            var recipe = requested;
            requested = null;
            if (readyToCraft(player, recipe)) {
                return startCraft(player, recipe);
            }
            return Crafting.close(player);
        }
        if (player.count("minecraft:stone_pickaxe") > 0 && player.count(item -> item.endsWith("_sword")) == 0
                && player.count(Crafting::cobble) >= 2) {
            if (player.count("minecraft:stick") > 0) {
                if (readyToCraft(player, Recipe.STONE_SWORD)) {
                    return startCraft(player, Recipe.STONE_SWORD);
                }
            } else if (player.count(Crafting::planks) >= 2 && readyToCraft(player, Recipe.STICKS)) {
                return startCraft(player, Recipe.STICKS);
            }
        }
        if (player.count("minecraft:stone_pickaxe") > 0 && player.count(item -> item.endsWith("_shovel")) == 0
                && player.count(Crafting::cobble) >= (hasFurnace(player) ? 1 : 9)
                && player.count(Crafting::planks) >= 10) {
            var recipe = player.count("minecraft:stick") >= 2 ? Recipe.STONE_SHOVEL : Recipe.STICKS;
            if (readyToCraft(player, recipe)) {
                return startCraft(player, recipe);
            }
        }
        return Crafting.close(player);
    }

    private Controls startCraft(Observation player, Recipe recipe) {
        var action = crafting.start(player, recipe);
        trackOutcome(player);
        if (action != null) {
            return action;
        }
        return player.menu().kind().equals("crafting_table") ? Crafting.close(player) : player.still();
    }

    private boolean readyToCraft(Observation player, Recipe recipe) {
        // Placing the only carried workbench frees its slot for the result.
        boolean freesSlot = recipe.needsTable() && player.menu().kind().equals("inventory")
                && !bench.known() && player.count(TABLE) == 1;
        if (!Crafting.hasIngredients(player, recipe) || !freesSlot && !Crafting.hasSpace(player, recipe)) {
            return false;
        }
        var failure = failures.get(recipe);
        if (failure == null) {
            return true;
        }
        int occupied = Backpack.occupied(player);
        boolean hasCursor = player.menu().cursor() != null;
        if (occupied < failure.occupied() || failure.hadCursor() && !hasCursor) {
            failures.remove(recipe);
            return true;
        }
        return player.tick() >= failure.until();
    }

    private void trackOutcome(Observation player) {
        var completed = crafting.consumeCompleted();
        if (completed != null) {
            failures.remove(completed);
        }
        var failed = crafting.consumeFailure();
        if (failed == null) {
            return;
        }
        var prev = failures.get(failed);
        int attempts = prev != null && player.tick() - prev.until() < 240 ? prev.attempts() + 1 : 1;
        int backoff = Math.min(160, 20 << Math.min(attempts - 1, 3));
        failures.put(failed, new Failure(player.tick() + backoff, attempts,
                Backpack.occupied(player), player.menu().cursor() != null));
    }

    boolean hasTable(Observation player) {
        return bench.known() || player.count(TABLE) > 0;
    }

    boolean hasFurnace(Observation player) {
        return furnace.known() || player.count(FURNACE) > 0;
    }

    Controls craft(Observation player, Recipe recipe) {
        if (!readyToCraft(player, recipe)) {
            requested = null;
            return player.still();
        }
        if (!recipe.needsTable()) {
            return startCraft(player, recipe);
        }
        requested = recipe;
        return Mining.pick(player) == null ? bench.open(player) : bench.underground(player);
    }

    Controls smelt(Observation player, String item, int amount) {
        if (!hasFurnace(player)) {
            return craft(player, Recipe.FURNACE);
        }
        smelting.plan(player, item, amount);
        watchAfter = player.tick() + 25;
        return furnace.underground(player);
    }

    Controls pack(Observation player) {
        if (bench.underfoot(player) && furnace.known()) {
            var action = bench.pack(player);
            if (action != null) {
                return action;
            }
        }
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
