package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Observation.Menu;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

final class Crafting {
    enum Recipe {
        PLANKS("planks", 4, "L"),
        TABLE("crafting_table", 1, "PP", "PP"),
        STICKS("stick", 4, "P", "P"),
        WOOD_PICK("wooden_pickaxe", 1, "PPP", " S ", " S "),
        STONE_PICK("stone_pickaxe", 1, "CCC", " S ", " S "),
        STONE_SWORD("stone_sword", 1, "C", "C", "S"),
        STONE_SHOVEL("stone_shovel", 1, "C", "S", "S"),
        SHIELD("shield", 1, "PIP", "PPP", " P "),
        IRON_SWORD("iron_sword", 1, "I", "I", "S"),
        IRON_CHEST("iron_chestplate", 1, "I I", "III", "III"),
        IRON_LEGS("iron_leggings", 1, "III", "I I", "I I"),
        IRON_HELMET("iron_helmet", 1, "III", "I I"),
        DIAMOND_SWORD("diamond_sword", 1, "D", "D", "S"),
        GOLD_INGOT("gold_ingot", 1, "NNN", "NNN", "NNN"),
        GOLD_BOOTS("golden_boots", 1, "G G", "G G"),
        BLAZE_POWDER("blaze_powder", 2, "R"),
        EYE("ender_eye", 1, "EB"),
        BOW("bow", 1, " ST", "S T", " ST"),
        ARROWS("arrow", 4, "F", "S", "A"),
        WHEAT("wheat", 9, "H"),
        SANDSTONE("sandstone", 1, "QQ", "QQ"),
        BREAD("bread", 1, "WWW"),
        FURNACE("furnace", 1, "CCC", "C C", "CCC"),
        BUCKET("bucket", 1, "I I", " I "),
        FLINT_STEEL("flint_and_steel", 1, "I ", " F"),
        IRON_PICK("iron_pickaxe", 1, "III", " S ", " S "),
        DIAMOND_PICK("diamond_pickaxe", 1, "DDD", " S ", " S ");

        private final String output;
        private final int yield;
        private final String[] pattern;
        private final Map<Character, Integer> requirements;

        Recipe(String output, int yield, String... pattern) {
            this.output = "minecraft:" + output;
            this.yield = yield;
            this.pattern = pattern;
            var counts = new HashMap<Character, Integer>();
            for (String row : pattern) {
                for (int i = 0; i < row.length(); i++) {
                    char ch = row.charAt(i);
                    if (ch != ' ') {
                        counts.merge(ch, 1, Integer::sum);
                    }
                }
            }
            this.requirements = Map.copyOf(counts);
        }

        private char ingredient(int slot, int width) {
            int row = (slot - 1) / width;
            int col = (slot - 1) % width;
            if (row >= pattern.length || col >= pattern[row].length()) {
                return ' ';
            }
            return pattern[row].charAt(col);
        }

        boolean result(String item) {
            return this == PLANKS ? planks(item) : output.equals(item);
        }

        boolean needsTable() {
            return pattern.length > 2 || pattern[0].length() > 2;
        }
    }

    private Recipe active;
    private Recipe failedRecipe;
    private Recipe completedRecipe;
    private String menuKind;
    private int deadline;
    private int source = -1;
    private int initialCount;
    private int outputAttempts;
    private int outputWait;
    private boolean batch;

    static boolean planks(String item) {
        return item.endsWith("_planks");
    }

    static boolean cobble(String item) {
        return item.equals("minecraft:cobblestone") || item.equals("minecraft:cobbled_deepslate")
                || item.equals("minecraft:blackstone");
    }

    static boolean accepts(char ingredient, String item) {
        return switch (ingredient) {
            case 'L' -> GatherWood.log(item);
            case 'P' -> planks(item);
            case 'S' -> item.equals("minecraft:stick");
            case 'C' -> cobble(item);
            case 'I' -> item.equals("minecraft:iron_ingot");
            case 'F' -> item.equals("minecraft:flint");
            case 'D' -> item.equals("minecraft:diamond");
            case 'N' -> item.equals("minecraft:gold_nugget");
            case 'G' -> item.equals("minecraft:gold_ingot");
            case 'R' -> item.equals("minecraft:blaze_rod");
            case 'E' -> item.equals("minecraft:ender_pearl");
            case 'B' -> item.equals("minecraft:blaze_powder");
            case 'A' -> item.equals("minecraft:feather");
            case 'T' -> item.equals("minecraft:string");
            case 'W' -> item.equals("minecraft:wheat");
            case 'H' -> item.equals("minecraft:hay_block");
            case 'Q' -> item.equals("minecraft:sand");
            default -> false;
        };
    }

    static boolean canStore(Observation player, Stack stack) {
        if (Backpack.occupied(player) < 36) {
            return true;
        }
        int limit = stack.limit();
        if (limit <= 1) {
            return false;
        }
        for (var existing : player.inventory()) {
            if (existing.slot() < 36 && existing.item().equals(stack.item())
                    && existing.count() + stack.count() <= limit) {
                return true;
            }
        }
        return false;
    }

    static boolean hasIngredients(Observation player, Recipe recipe) {
        for (var entry : recipe.requirements.entrySet()) {
            char ingredient = entry.getKey();
            if (player.count(item -> accepts(ingredient, item)) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    static boolean hasSpace(Observation player, Recipe recipe) {
        if (Backpack.occupied(player) < 36) {
            return true;
        }
        String outputItem = outputItem(player, recipe);
        if (outputItem != null) {
            for (var existing : player.inventory()) {
                if (existing.slot() < 36 && existing.item().equals(outputItem)
                        && existing.count() + recipe.yield <= existing.limit()) {
                    return true;
                }
            }
        }
        if (recipe == Recipe.PLANKS && canConvertInPlace(player, planLog(player))) {
            return true;
        }
        for (var entry : recipe.requirements.entrySet()) {
            char ingredient = entry.getKey();
            var stack = material(player, recipe, ingredient);
            if (stack != null && stack.count() <= entry.getValue()) {
                return true;
            }
        }
        return false;
    }

    static boolean canCraft(Observation player, Recipe recipe) {
        return hasIngredients(player, recipe) && hasSpace(player, recipe);
    }

    static Controls stowCursor(Observation player, int preferredMenuSlot) {
        var menu = player.menu();
        var cursor = menu.cursor();
        if (cursor == null) {
            return null;
        }
        int limit = cursor.limit();
        if (preferredMenuSlot >= 0) {
            int invIndex = inventoryIndex(menu.kind(), preferredMenuSlot);
            if (invIndex >= 0) {
                Stack at = inventoryAt(player, invIndex);
                if (at == null || limit > 1 && at.item().equals(cursor.item())
                        && at.count() + cursor.count() <= limit) {
                    return player.still().click(preferredMenuSlot, 0, Input.PICKUP);
                }
            }
        }
        int merge = mergeSlot(player, cursor, true);
        if (merge >= 0) {
            return player.still().click(menu.inventorySlot(merge), 0, Input.PICKUP);
        }
        int empty = emptySlot(player);
        if (empty >= 0) {
            return player.still().click(menu.inventorySlot(empty), 0, Input.PICKUP);
        }
        int partial = mergeSlot(player, cursor, false);
        if (partial >= 0) {
            return player.still().click(menu.inventorySlot(partial), 0, Input.PICKUP);
        }
        return null;
    }

    boolean busy() {
        return active != null;
    }

    Recipe consumeFailure() {
        var result = failedRecipe;
        failedRecipe = null;
        return result;
    }

    Recipe consumeCompleted() {
        var result = completedRecipe;
        completedRecipe = null;
        return result;
    }

    Controls start(Observation player, Recipe recipe) {
        active = recipe;
        failedRecipe = null;
        completedRecipe = null;
        menuKind = player.menu().kind();
        initialCount = player.count(recipe::result);
        deadline = player.tick() + 60;
        source = -1;
        outputAttempts = 0;
        outputWait = 0;
        Stack planned = recipe == Recipe.PLANKS ? planLog(player) : null;
        batch = recipe == Recipe.PLANKS && Backpack.occupied(player) >= 36
                && (canCompressLog(player, planned) || canConvertInPlace(player, planned));
        return step(player);
    }

    Controls step(Observation player) {
        Menu menu = player.menu();
        var still = player.still();
        int width = menu.kind().equals("crafting_table") ? 3 : 2;
        if (!menu.kind().equals(menuKind)) {
            if (player.count(active::result) > initialCount) {
                completedRecipe = active;
            } else {
                failedRecipe = active;
            }
            active = null;
            batch = false;
            return null;
        }
        if (player.count(active::result) > initialCount) {
            completedRecipe = active;
            active = null;
            batch = false;
            if (menu.cursor() != null) {
                var stow = stowCursor(player, source);
                if (stow != null) {
                    return stow;
                }
                return menu.kind().equals("crafting_table") ? close(player) : null;
            }
            if (hasGridItems(menu, width)) {
                return menu.kind().equals("crafting_table") ? close(player) : null;
            }
            return still;
        }
        if (player.tick() >= deadline) {
            return fail(player, menu);
        }
        var cursor = menu.cursor();
        for (int slot = 1; slot <= width * width; slot++) {
            char ingredient = active.ingredient(slot, width);
            var current = menu.at(slot);
            if (current != null) {
                if (!accepts(ingredient, current.item())) {
                    if (cursor != null) {
                        var stow = stowCursor(player, source);
                        return stow != null ? stow : fail(player, menu);
                    }
                    if (canStore(player, current)) {
                        return still.click(slot, 0, Input.QUICK_MOVE);
                    }
                    return fail(player, menu);
                }
                continue;
            }
            if (ingredient == ' ') {
                continue;
            }
            outputAttempts = 0;
            outputWait = 0;
            if (cursor != null) {
                if (accepts(ingredient, cursor.item())) {
                    boolean fullStack = batch && active == Recipe.PLANKS
                            && (canCompressLog(player, cursor)
                            || Backpack.occupied(player) < 36 && canConvertInPlace(player, cursor));
                    if (batch && active == Recipe.PLANKS && !fullStack
                            && Backpack.occupied(player) >= 36
                            && planksCapacity(player, planksFor(cursor.item())) == 0) {
                        return fail(player, menu);
                    }
                    int button = fullStack ? 0 : 1;
                    return still.click(slot, button, Input.PICKUP);
                }
                var stow = stowCursor(player, source);
                return stow != null ? stow : fail(player, menu);
            }
            var material = material(player, active, ingredient);
            if (material == null) {
                return fail(player, menu);
            }
            source = menu.inventorySlot(material.slot());
            return still.click(source, 0, Input.PICKUP);
        }
        if (cursor != null) {
            var stow = stowCursor(player, source);
            return stow != null ? stow : fail(player, menu);
        }
        var output = menu.at(0);
        if (output != null && active.result(output.item())) {
            if (!canStore(player, output) || outputAttempts >= 3) {
                return fail(player, menu);
            }
            outputAttempts++;
            return still.click(0, 0, Input.QUICK_MOVE);
        }
        if (++outputWait > 6) {
            return fail(player, menu);
        }
        return still;
    }

    private Controls fail(Observation player, Menu menu) {
        failedRecipe = active;
        active = null;
        batch = false;
        return menu.kind().equals("crafting_table") ? close(player) : null;
    }

    private static boolean hasGridItems(Menu menu, int width) {
        for (int slot = 1; slot <= width * width; slot++) {
            if (menu.at(slot) != null) {
                return true;
            }
        }
        return false;
    }

    static String planksFor(String log) {
        if (log == null) {
            return null;
        }
        String item = log.startsWith("minecraft:stripped_")
                ? "minecraft:" + log.substring("minecraft:stripped_".length()) : log;
        if (item.endsWith("_log")) {
            return item.substring(0, item.length() - 4) + "_planks";
        }
        return switch (item) {
            case "minecraft:crimson_stem" -> "minecraft:crimson_planks";
            case "minecraft:warped_stem" -> "minecraft:warped_planks";
            default -> item;
        };
    }

    static int planksCapacity(Observation player, String planksItem) {
        int crafts = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && stack.item().equals(planksItem)) {
                crafts += Math.max(0, stack.limit() - stack.count()) / 4;
            }
        }
        return crafts;
    }

    static boolean canCompressLog(Observation player, Stack log) {
        return log != null && GatherWood.log(log.item())
                && planksCapacity(player, planksFor(log.item())) >= log.count();
    }

    static boolean canConvertInPlace(Observation player, Stack log) {
        return log != null && GatherWood.log(log.item())
                && log.count() <= 16
                && planksCapacity(player, planksFor(log.item())) == 0;
    }

    static Stack planLog(Observation player) {
        if (Backpack.occupied(player) >= 36) {
            Stack compress = null;
            Stack fits = null;
            for (var stack : player.inventory()) {
                if (stack.slot() >= 36 || !GatherWood.log(stack.item())) {
                    continue;
                }
                int cap = planksCapacity(player, planksFor(stack.item()));
                if (cap >= stack.count() && (compress == null || stack.count() < compress.count())) {
                    compress = stack;
                }
                if (cap >= 1 && (fits == null || stack.count() < fits.count())) {
                    fits = stack;
                }
            }
            if (compress != null) {
                return compress;
            }
            if (fits != null) {
                return fits;
            }
        }
        return smallest(player, GatherWood::log);
    }

    private static Stack material(Observation player, Recipe recipe, char ingredient) {
        if (recipe == Recipe.PLANKS && ingredient == 'L') {
            return planLog(player);
        }
        return smallest(player, item -> accepts(ingredient, item));
    }

    private static String outputItem(Observation player, Recipe recipe) {
        if (recipe != Recipe.PLANKS) {
            return recipe.output;
        }
        var log = planLog(player);
        return log == null ? null : planksFor(log.item());
    }

    private static Stack smallest(Observation player, Predicate<String> matches) {
        Stack best = null;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && matches.test(stack.item())
                    && (best == null || stack.count() < best.count())) {
                best = stack;
            }
        }
        return best;
    }

    private static Stack inventoryAt(Observation player, int slot) {
        for (var stack : player.inventory()) {
            if (stack.slot() == slot) {
                return stack;
            }
        }
        return null;
    }

    private static int emptySlot(Observation player) {
        boolean[] used = new boolean[36];
        for (var stack : player.inventory()) {
            if (stack.slot() < 36) {
                used[stack.slot()] = true;
            }
        }
        for (int i = 0; i < 36; i++) {
            if (!used[i]) {
                return i;
            }
        }
        return -1;
    }

    private static int mergeSlot(Observation player, Stack cursor, boolean fullFitOnly) {
        int limit = cursor.limit();
        if (limit <= 1) {
            return -1;
        }
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && stack.item().equals(cursor.item())) {
                boolean fits = fullFitOnly
                        ? stack.count() + cursor.count() <= limit
                        : stack.count() < limit;
                if (fits) {
                    return stack.slot();
                }
            }
        }
        return -1;
    }

    private static int inventoryIndex(String kind, int menuSlot) {
        int first = switch (kind) {
            case "inventory" -> 9;
            case "crafting_table" -> 10;
            case "furnace" -> 3;
            default -> -1;
        };
        if (first < 0) {
            return -1;
        }
        int offset = menuSlot - first;
        if (offset < 0 || offset >= 36) {
            return -1;
        }
        return offset >= 27 ? offset - 27 : offset + 9;
    }

    static Controls close(Observation player) {
        return player.still().click(0, 0, Input.CLOSE);
    }

    static Controls equip(Observation player, int slot) {
        if (slot < 9) {
            return player.still().select(slot);
        }
        return player.still().click(player.menu().inventorySlot(slot), player.selectedSlot(), Input.SWAP);
    }
}
