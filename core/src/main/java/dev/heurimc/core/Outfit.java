package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

final class Outfit {
    private static final String IRON = "minecraft:iron_ingot";
    private static final String STONE_PICK = "minecraft:stone_pickaxe";
    private final GatherWood wood = new GatherWood();
    private final Explore forage = new Explore(false);
    private final OreMiner iron = new OreMiner(16, "iron_ore", "minecraft:raw_iron");
    private final OreMiner diamond = new OreMiner(-53, "diamond_ore", "minecraft:diamond");
    private final OreMiner gravel = new OreMiner(16, "gravel", "minecraft:gravel");
    private final Flint flint = new Flint();
    private final Pillar restock = new Pillar();
    private final Workshop shop;
    private final Food food;
    private OreMiner shelter;
    private int shelterUntil;
    private int earlyUntil;
    private int retryHunt;
    private int campUntil;
    private int nextCamp;
    private int feathersUntil;
    private int flintUntil;
    private boolean underground;
    private int huntingUntil;
    private int provisionsUntil;
    private int departBy;

    Outfit(Workshop shop, Food food) {
        this.shop = shop;
        this.food = food;
    }

    Controls step(Observation player) {
        var pick = Mining.pick(player);
        boolean obsidian = player.count("minecraft:obsidian") >= 10;
        boolean diamondTool = player.count("minecraft:diamond_pickaxe") > 0;
        boolean lighter = player.count("minecraft:flint_and_steel") > 0;
        if (provisionsUntil > 0 && obsidian && lighter) {
            return null;
        }
        boolean bucket = player.count(item -> item.equals("minecraft:bucket") || item.equals("minecraft:water_bucket")) > 0;
        if (diamondTool && player.count(item -> item.endsWith("_shovel")) == 0
                && player.count("minecraft:stick") >= 2 && player.count(Crafting::cobble) > 0
                && shop.hasTable(player) && player.onGround() && Backpack.occupied(player) < 34) {
            return shop.craft(player, Recipe.STONE_SHOVEL);
        }
        if (!bucket && player.count("minecraft:lava_bucket") > 0 && shop.hasFurnace(player)) {
            var input = player.find(item -> item.equals("minecraft:raw_iron") || item.equals("minecraft:cobblestone")
                    || item.equals("minecraft:cobbled_deepslate"));
            if (input != null) {
                return shop.smelt(player, input.item(), 1);
            }
        }
        int ingots = player.count(IRON);
        boolean geared = lighter && (obsidian || diamondTool && bucket);
        if (!lighter && ingots > 0 && player.count("minecraft:flint") > 0
                && (bucket || obsidian || diamondTool)) {
            return shop.craft(player, Recipe.FLINT_STEEL);
        }
        int portions = Food.portions(player);
        if (underground && pick != null && !obsidian && player.tick() >= retryHunt && portions < 4
                && (player.food() <= 12 || player.y() >= 58 && player.food() <= 15)) {
            underground = false;
            huntingUntil = player.tick() + 4800;
        }
        if (!underground && pick != null) {
            if (huntingUntil == 0) {
                huntingUntil = Math.min(7600, player.tick() + 3400);
            }
            if (player.tick() < huntingUntil && portions < Food.MINE_POINTS / 5 && !obsidian
                    && (player.food() <= 12 || !diamondTool && !bucket)) {
                var pack = shop.pack(player);
                if (pack != null) {
                    return pack;
                }
                if (player.y() < 58) {
                    var up = restock.surface(player);
                    if (up != null) {
                        return up;
                    }
                }
                var hunt = food.hunt(player);
                return hunt != null ? hunt : forage.step(player);
            }
            underground = true;
            retryHunt = player.tick() + 6000;
            if (!obsidian && !diamondTool && player.onGround() && player.y() > 58 && !player.inWater()) {
                shelter = new OreMiner(Pos.feet(player).y() - 4);
                shelterUntil = player.tick() + 600;
            }
        }
        if (geared) {
            if (!obsidian) {
                var meal = travel(player);
                if (meal != null) {
                    return meal;
                }
            }
            var gear = gear(player, ingots);
            return gear != null ? gear : shop.pack(player);
        }
        if (!underground) {
            return start(player);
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
        boolean needShield = !obsidian && !diamondTool && !has(player, "shield");
        if (needShield && ingots > 0 && player.onGround() && !player.inWater()) {
            return supply(player, Recipe.SHIELD, 6);
        }
        if (!obsidian && !ironTool && ingots >= 3) {
            return shop.craft(player, Recipe.IRON_PICK);
        }
        if (!obsidian && !bucket && ingots >= 3) {
            return shop.craft(player, Recipe.BUCKET);
        }
        int tools = (ironTool || obsidian ? 0 : 3) + (bucket || obsidian ? 0 : 3) + (lighter ? 0 : 1);
        int needed = tools;
        if (!obsidian && !diamondTool) {
            if (needShield) {
                needed++;
            }
            if (!has(player, "_chestplate")) {
                needed += 8;
            }
            if (!has(player, "iron_sword") && !has(player, "diamond_sword")) {
                needed += 2;
            }
        }
        if (ironTool && bucket && ingots >= needed) {
            var armor = gear(player, ingots - tools);
            if (armor != null) {
                return armor;
            }
        }
        int rock = player.count(Crafting::cobble);
        int stoneDurability = 0;
        for (var stack : player.inventory()) {
            if (stack.item().equals(STONE_PICK)) {
                stoneDurability = Math.max(stoneDurability, stack.durability());
            }
        }
        if (stoneDurability < 16 && (!ironTool || pick.durability() <= 36)) {
            if (rock >= 3 && (pick == null || pick.durability() < 6 || rock >= 5 || has(player, "_sword"))) {
                return shop.craft(player, Recipe.STONE_PICK);
            }
            if (pick == null) {
                return supply(player, Recipe.WOOD_PICK, 3);
            }
        }
        if (rock >= 2 && !has(player, "_sword") && player.count(STONE_PICK) > 0) {
            return shop.craft(player, Recipe.STONE_SWORD);
        }
        if (shop.hasFurnace(player) || rock >= 8) {
            int due = Math.max(0, needed - ingots);
            int budget = Smelting.capacity(player);
            if (Food.ready(player) < Food.MINE_POINTS && player.count(Food::raw) > 0) {
                if (budget == 0 && GatherWood.logs(player) > 0) {
                    return moreWood(player);
                }
                int limit = Math.max(budget - due, Food.ready(player) < 15 ? Math.min(2, budget) : 0);
                var meal = cook(player, Food.MINE_POINTS, limit);
                if (meal != null) {
                    return meal;
                }
            }
            int batch = needShield ? Math.min(4, due) : due;
            if (batch > 0 && player.count("minecraft:raw_iron") >= batch) {
                return budget < batch ? moreWood(player)
                        : shop.smelt(player, "minecraft:raw_iron", batch);
            }
        }
        var pack = shop.pack(player);
        if (pack != null) {
            return pack;
        }
        if (shelter != null && player.tick() < shelterUntil && pick != null
                && !player.inWater() && rock < (shop.hasFurnace(player) ? 4 : 12)) {
            return shelter.step(player);
        }
        shelter = null;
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

    private static boolean has(Observation player, String suffix) {
        return player.inventory().stream().anyMatch(stack -> stack.item().endsWith(suffix));
    }

    private Controls gear(Observation player, int spare) {
        if (!shop.hasTable(player) || !player.onGround() || player.inWater()) {
            return null;
        }
        if (spare > 0 && !has(player, "shield") && player.count(Crafting::planks) >= 6) {
            return shop.craft(player, Recipe.SHIELD);
        }
        if (spare >= 8 && !has(player, "_chestplate")) {
            return shop.craft(player, Recipe.IRON_CHEST);
        }
        if (!has(player, "diamond_sword") && player.count("minecraft:stick") > 0) {
            if (player.count("minecraft:diamond") >= 2 && player.count("minecraft:diamond_pickaxe") > 0) {
                return shop.craft(player, Recipe.DIAMOND_SWORD);
            }
            if (spare >= 2 && !has(player, "iron_sword")) {
                return shop.craft(player, Recipe.IRON_SWORD);
            }
        }
        if (spare >= 7 && !has(player, "_leggings")) {
            return shop.craft(player, Recipe.IRON_LEGS);
        }
        if (spare >= 5 && !has(player, "_helmet")) {
            return shop.craft(player, Recipe.IRON_HELMET);
        }
        if (player.count("minecraft:gold_ingot") >= 4 && !has(player, "_boots")) {
            return shop.craft(player, Recipe.GOLD_BOOTS);
        }
        return null;
    }

    Controls provisions(Observation player) {
        if (provisionsUntil == 0) {
            provisionsUntil = player.tick() + 6400;
            departBy = provisionsUntil + 6200;
        }
        if (player.tick() >= departBy) {
            return shop.pack(player);
        }
        int raw = player.count(Food::raw);
        boolean furnace = shop.hasFurnace(player) || player.count(Crafting::cobble) >= 8;
        boolean hungry = Food.ready(player) < 15 || player.health() < 15 || player.food() < 13;
        boolean enough = Food.portions(player) >= Food.TRIP_POINTS / 5;
        boolean ranged = player.count("minecraft:bow") > 0 || player.count("minecraft:string") >= 3;
        boolean feathers = player.count("minecraft:feather") < Supplies.arrowBatches(player);
        if (enough && feathersUntil == 0) {
            feathersUntil = player.tick() + 480;
        }
        if (player.tick() < provisionsUntil && !(hungry && raw > 0 && furnace)
                && (!enough || ranged && feathers && player.tick() < feathersUntil)) {
            var pack = shop.pack(player);
            if (pack != null) {
                return pack;
            }
            var prey = enough ? food.hunt(player, 12, true) : food.hunt(player);
            return prey != null ? prey : forage.step(player);
        }
        if (player.inWater()) {
            return forage.step(player);
        }
        if (!shop.hasTable(player)) {
            return supply(player, Recipe.TABLE, 4);
        }
        int time = Math.max(0, (departBy - player.tick() - 1000) / 200);
        if (furnace && time > 0) {
            int budget = Math.min(time, Smelting.capacity(player));
            if (raw > 0 && Food.ready(player) < Food.TRIP_POINTS && budget == 0) {
                return moreWood(player);
            }
            var meal = cook(player, Food.TRIP_POINTS, budget);
            if (meal != null) {
                return meal;
            }
            int gold = 4 - player.count("minecraft:gold_ingot");
            if (!has(player, "_boots") && gold > 0 && gold <= budget
                    && player.count("minecraft:raw_gold") >= gold) {
                return shop.smelt(player, "minecraft:raw_gold", gold);
            }
            int extra = !has(player, "_leggings") ? 7 : !has(player, "_helmet") ? 5 : 0;
            int iron = extra - player.count(IRON);
            if (iron > 0 && iron <= budget && player.count("minecraft:raw_iron") >= iron) {
                return shop.smelt(player, "minecraft:raw_iron", iron);
            }
        }
        var armor = gear(player, player.count(IRON));
        if (armor != null) {
            return armor;
        }
        boolean bow = player.count("minecraft:bow") > 0;
        boolean makeBow = !bow && player.count("minecraft:string") >= 3;
        boolean arrows = bow && player.count("minecraft:feather") > 0 && Supplies.arrowBatches(player) > 0;
        if ((arrows || makeBow) && player.count("minecraft:stick") < (makeBow ? 3 : 1)) {
            return supply(player, Recipe.STICKS, 2);
        }
        if (makeBow) {
            return shop.craft(player, Recipe.BOW);
        }
        if (arrows) {
            if (player.count("minecraft:flint") > 0) {
                return shop.craft(player, Recipe.ARROWS);
            }
            if (flintUntil == 0) {
                flintUntil = Math.min(departBy - 100, player.tick() + 900);
            }
            if (player.tick() < flintUntil) {
                var gather = flint.step(player);
                if (gather == null && player.count("minecraft:gravel") == 0) {
                    gather = gravel.step(player, true);
                }
                if (gather != null) {
                    return gather;
                }
            }
        }
        return shop.pack(player);
    }

    Controls travel(Observation player) {
        if (player.inWater() || !player.onGround()) {
            return null;
        }
        int now = player.tick();
        if (now >= nextCamp && Food.ready(player) < 15 && player.count(Food::raw) > 0
                && player.count("minecraft:furnace") > 0 && Mining.pick(player) != null
                && Smelting.capacity(player) > 0) {
            campUntil = now + 1000;
            nextCamp = now + 2400;
        }
        if (campUntil == 0) {
            return player.dimension().equals("minecraft:overworld") && player.y() >= 58 && Food.portions(player) < 4
                    ? food.hunt(player, 8, false) : null;
        }
        if (now < campUntil && shop.hasFurnace(player)) {
            int limit = Math.min(Smelting.capacity(player), (campUntil - now) / 200);
            var meal = cook(player, 30, limit);
            if (meal != null) {
                return meal;
            }
        }
        var pack = now < campUntil + 200 ? shop.pack(player) : null;
        if (pack == null) {
            campUntil = 0;
        }
        return pack;
    }

    private Controls cook(Observation player, int goal, int limit) {
        int missing = goal - Food.ready(player);
        if (limit <= 0 || missing <= 0) {
            return null;
        }
        var meat = player.find(item -> Food.raw(item) && Food.value(item) == 8);
        if (meat == null) {
            meat = player.find(Food::raw);
        }
        if (meat == null) {
            return null;
        }
        int count = Math.ceilDiv(missing, Food.value(meat.item()));
        if (player.food() <= 14 || player.health() < 18 && player.food() <= 18) {
            count = 1;
        }
        int amount = Math.min(player.count(meat.item()), Math.min(count, limit));
        return shop.smelt(player, meat.item(), amount);
    }

    private Controls start(Observation player) {
        boolean needTable = !shop.hasTable(player);
        boolean needSticks = player.count("minecraft:stick") < 2;
        int planks = (player.tick() < 7200 ? 39 : 27) + (needTable ? 4 : 0) + (needSticks ? 2 : 0);
        int supply = player.count(Crafting::planks);
        int stock = supply + GatherWood.logs(player) * 4;
        if (earlyUntil == 0 && stock >= 12 && stock < planks) {
            earlyUntil = Math.min(4200, player.tick() + 900);
        }
        var hit = player.view().crosshair();
        if (player.tick() < earlyUntil && stock < planks && Food.portions(player) < 6
                && (hit == null || !GatherWood.log(hit.block()))) {
            var prey = food.hunt(player, 9, false);
            if (prey != null) {
                return prey;
            }
        }
        if (stock < planks || player.inWater() || !player.onGround()) {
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
        return player.count(Crafting::planks) < planks ? moreWood(player) : shop.craft(player, recipe);
    }

    private Controls moreWood(Observation player) {
        if (GatherWood.logs(player) > 0) {
            return shop.craft(player, Recipe.PLANKS);
        }
        var pack = shop.pack(player);
        if (pack != null) {
            return pack;
        }
        var ascend = restock.surface(player);
        return ascend != null ? ascend : wood.step(player);
    }
}
