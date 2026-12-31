package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

final class Outfit {
    private static final String IRON = "minecraft:iron_ingot";
    private static final String STONE_PICK = "minecraft:stone_pickaxe";
    private final GatherWood wood = new GatherWood();
    private final Explore forage = new Explore();
    private final OreMiner iron = new OreMiner(16, "iron_ore", "minecraft:raw_iron");
    private final OreMiner diamond = new OreMiner(-53, "diamond_ore", "minecraft:diamond");
    private final OreMiner gravel = new OreMiner(16, "gravel", "minecraft:gravel");
    private final Flint flint = new Flint();
    private final Pillar restock = new Pillar();
    private final Workshop shop;
    private final Food food;
    private boolean underground;
    private int huntingUntil;

    Outfit(Workshop shop, Food food) {
        this.shop = shop;
        this.food = food;
    }

    Controls step(Observation player) {
        var pick = Mining.pick(player);
        boolean obsidian = player.count("minecraft:obsidian") >= 10;
        boolean diamondTool = player.count("minecraft:diamond_pickaxe") > 0;
        boolean lighter = player.count("minecraft:flint_and_steel") > 0;
        boolean bucket = player.count(item -> item.equals("minecraft:bucket") || item.equals("minecraft:water_bucket")) > 0;
        if (diamondTool && player.count(item -> item.endsWith("_shovel")) == 0
                && player.count("minecraft:stick") >= 2 && player.count(Crafting::cobble) > 0
                && shop.hasTable(player) && player.onGround() && player.inventory().size() < 34) {
            return shop.craft(player, Recipe.STONE_SHOVEL);
        }
        if (lighter && (obsidian || diamondTool && bucket)) {
            return shop.pack(player);
        }
        int ingots = player.count(IRON);
        if (!lighter && ingots > 0 && player.count("minecraft:flint") > 0) {
            return shop.craft(player, Recipe.FLINT_STEEL);
        }
        if (!underground) {
            if (pick == null) {
                return start(player);
            }
            var pack = shop.pack(player);
            if (pack != null) {
                return pack;
            }
            if (huntingUntil == 0) {
                huntingUntil = player.tick() + (player.food() < 15 ? 1550 : 1050);
            }
            if (player.y() >= 58 && !diamondTool && !bucket && player.tick() < huntingUntil && Food.portions(player) < 5) {
                var hunt = food.hunt(player);
                return hunt != null ? hunt : forage.step(player);
            }
            underground = true;
        }
        if (!shop.hasTable(player)) {
            return supply(player, Recipe.TABLE, 4);
        }
        if (player.count("minecraft:stick") < 2) {
            return supply(player, Recipe.STICKS, 2);
        }
        if (!diamondTool && player.count("minecraft:diamond") >= 3) {
            return shop.craft(player, Recipe.DIAMOND_PICK);
        }
        boolean ironTool = diamondTool || player.count("minecraft:iron_pickaxe") > 0;
        if (!obsidian && !ironTool && ingots >= 3) {
            return shop.craft(player, Recipe.IRON_PICK);
        }
        if (!obsidian && !bucket && ingots >= 3) {
            return shop.craft(player, Recipe.BUCKET);
        }
        int needed = (ironTool || obsidian ? 0 : 3) + (bucket || obsidian ? 0 : 3) + (lighter ? 0 : 1);
        boolean shield = !obsidian && !diamondTool && !player.equipped("minecraft:shield")
                && player.count("minecraft:shield") == 0 && player.count(Crafting::planks) >= 12;
        if (shield && ironTool && bucket && ingots > needed) {
            return shop.craft(player, Recipe.SHIELD);
        }
        if (shield && !ironTool) {
            needed++;
        }
        int rock = player.count(Crafting::cobble);
        if (ingots < needed && player.count("minecraft:raw_iron") + ingots >= needed
                && (shop.hasFurnace(player) || rock >= 8)) {
            return shop.smelt(player);
        }
        int stoneDurability = 0;
        for (var stack : player.inventory()) {
            if (stack.item().equals(STONE_PICK)) {
                stoneDurability = Math.max(stoneDurability, stack.durability());
            }
        }
        if (stoneDurability < 5 && (!ironTool || pick.durability() <= 28)) {
            int minimum = pick != null && pick.durability() >= 6 && player.count("minecraft:stone_sword") == 0 ? 5 : 3;
            if (rock >= minimum) {
                return shop.craft(player, Recipe.STONE_PICK);
            }
            if (pick == null) {
                return supply(player, Recipe.WOOD_PICK, 3);
            }
        }
        var pack = shop.pack(player);
        if (pack != null) {
            return pack;
        }
        if (ingots < needed) {
            return iron.step(player);
        }
        if (!obsidian && player.count("minecraft:water_bucket") == 0) {
            return null;
        }
        if (!lighter) {
            var gather = flint.step(player);
            if (gather != null) {
                return gather;
            }
            if (diamondTool || obsidian) {
                if (player.count("minecraft:gravel") > 0) {
                    return player.still().move(false, player.inWater());
                }
                return gravel.step(player);
            }
        }
        return diamond.step(player);
    }

    private Controls start(Observation player) {
        boolean needTable = !shop.hasTable(player);
        boolean needSticks = player.count("minecraft:stick") < 2;
        int planks = 27 + (needTable ? 4 : 0) + (needSticks ? 2 : 0);
        int supply = player.count(Crafting::planks);
        if (supply + GatherWood.logs(player) * 4 < planks || player.inWater() || !player.onGround()) {
            return wood.step(player);
        }
        if (supply < planks) {
            return shop.craft(player, Recipe.PLANKS);
        }
        if (needTable) {
            return shop.craft(player, Recipe.TABLE);
        }
        return shop.craft(player, needSticks ? Recipe.STICKS : Recipe.WOOD_PICK);
    }

    private Controls supply(Observation player, Recipe recipe, int planks) {
        if (player.count(Crafting::planks) < planks) {
            if (GatherWood.logs(player) > 0) {
                return shop.craft(player, Recipe.PLANKS);
            }
            var ascend = restock.surface(player);
            return ascend != null ? ascend : wood.step(player);
        }
        return shop.craft(player, recipe);
    }
}
