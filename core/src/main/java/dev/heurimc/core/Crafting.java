package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Observation.Menu;

final class Crafting {
    enum Recipe {
        PLANKS("planks", "L"),
        TABLE("crafting_table", "PP", "PP"),
        STICKS("stick", "P", "P"),
        WOOD_PICK("wooden_pickaxe", "PPP", " S ", " S "),
        STONE_PICK("stone_pickaxe", "CCC", " S ", " S "),
        STONE_SWORD("stone_sword", "C", "C", "S"),
        STONE_SHOVEL("stone_shovel", "C", "S", "S"),
        SHIELD("shield", "PIP", "PPP", " P "),
        IRON_SWORD("iron_sword", "I", "I", "S"),
        IRON_CHEST("iron_chestplate", "I I", "III", "III"),
        IRON_LEGS("iron_leggings", "III", "I I", "I I"),
        IRON_HELMET("iron_helmet", "III", "I I"),
        DIAMOND_SWORD("diamond_sword", "D", "D", "S"),
        GOLD_INGOT("gold_ingot", "NNN", "NNN", "NNN"),
        GOLD_BOOTS("golden_boots", "G G", "G G"),
        BLAZE_POWDER("blaze_powder", "R"),
        EYE("ender_eye", "EB"),
        BOW("bow", " ST", "S T", " ST"),
        ARROWS("arrow", "F", "S", "A"),
        WHEAT("wheat", "H"),
        BREAD("bread", "WWW"),
        FURNACE("furnace", "CCC", "C C", "CCC"),
        BUCKET("bucket", "I I", " I "),
        FLINT_STEEL("flint_and_steel", "I ", " F"),
        IRON_PICK("iron_pickaxe", "III", " S ", " S "),
        DIAMOND_PICK("diamond_pickaxe", "DDD", " S ", " S ");

        private final String output;
        private final String[] pattern;

        Recipe(String output, String... pattern) {
            this.output = "minecraft:" + output;
            this.pattern = pattern;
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
    private String menuKind;
    private int deadline;
    private int source;
    private int initialCount;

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
            default -> false;
        };
    }

    boolean busy() {
        return active != null;
    }

    Controls start(Observation player, Recipe recipe) {
        active = recipe;
        menuKind = player.menu().kind();
        initialCount = player.count(recipe::result);
        deadline = player.tick() + 60;
        return step(player);
    }

    Controls step(Observation player) {
        Menu menu = player.menu();
        var still = player.still();
        if (!menu.kind().equals(menuKind) || player.count(active::result) > initialCount) {
            active = null;
            return still;
        }
        if (player.tick() >= deadline) {
            active = null;
            return close(player);
        }
        int width = menu.kind().equals("crafting_table") ? 3 : 2;
        var cursor = menu.cursor();
        for (int slot = 1; slot <= width * width; slot++) {
            char ingredient = active.ingredient(slot, width);
            var current = menu.at(slot);
            if (current != null) {
                if (!accepts(ingredient, current.item())) {
                    return cursor == null ? still.click(slot, 0, Input.QUICK_MOVE) : still.click(source, 0, Input.PICKUP);
                }
                continue;
            }
            if (ingredient == ' ') {
                continue;
            }
            if (cursor != null) {
                return accepts(ingredient, cursor.item())
                        ? still.click(slot, 1, Input.PICKUP)
                        : still.click(source, 0, Input.PICKUP);
            }
            var material = player.find(item -> accepts(ingredient, item));
            if (material == null) {
                active = null;
                return close(player);
            }
            source = menu.inventorySlot(material.slot());
            return still.click(source, 0, Input.PICKUP);
        }
        if (cursor != null) {
            return still.click(source, 0, Input.PICKUP);
        }
        var output = menu.at(0);
        if (output != null && active.result(output.item())) {
            return still.click(0, 0, Input.QUICK_MOVE);
        }
        return still;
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
