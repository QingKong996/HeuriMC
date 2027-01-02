package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

final class Outfit {
    private static final String IRON = "minecraft:iron_ingot";
    private static final String STONE_PICK = "minecraft:stone_pickaxe";
    private final GatherWood wood = new GatherWood();
    private final Explore forage = new Explore(false);
    private final OreMiner iron = new OreMiner(16, "iron_ore", "minecraft:raw_iron");
    private final OreMiner gold = new OreMiner(-16, "gold_ore", "minecraft:raw_gold");
    private final OreMiner diamond = new OreMiner(-53, "diamond_ore", "minecraft:diamond");
    private final OreMiner gravel = new OreMiner(16, "gravel", "minecraft:gravel");
    private final Flint flint = new Flint();
    private final Pillar restock = new Pillar();
    private final NightShelter night = new NightShelter();
    private final Workshop shop;
    private final Food food;
    private OreMiner shelter;
    private int shelterUntil;
    private int bankY;
    private int earlyUntil;
    private int campUntil;
    private int nextCamp;
    private int feathersUntil;
    private int flintUntil;
    private boolean underground;
    private int huntingStart;
    private int huntingUntil;
    private int provisionsUntil;
    private int crowdedTicks;
    private int departBy;
    private int woodUntil;
    private int timberUntil;
    private int armorUntil;
    private int goldUntil;
    private int bootsUntil;
    private int fuelUntil;
    private int recoveryUntil;
    private int replacePickUntil;
    private int mealUntil;
    private int retryMeal;

    Outfit(Workshop shop, Food food) {
        this.shop = shop;
        this.food = food;
    }

    boolean swimmingToTree(Observation player) {
        return wood.swimmingToTree(player);
    }

    boolean provisioning(Observation player) {
        return provisionsUntil > 0 && player.count("minecraft:obsidian") >= 10 && player.y() >= 58;
    }

    boolean preparingGear(Observation player) {
        return provisioning(player) && (departBy != 0 || player.tick() < bootsUntil
                || shop.hasFurnace(player) && player.count("minecraft:furnace") == 0
                || shop.hasTable(player) && player.count("minecraft:crafting_table") == 0);
    }

    Controls shelter(Observation player, boolean ascending) {
        boolean starter = !underground && !has(player, "shield")
                && player.count("minecraft:iron_pickaxe") == 0 && player.count("minecraft:diamond_pickaxe") == 0;
        boolean shaftWait = ascending && player.count("minecraft:obsidian") >= 10 && player.y() >= 48;
        // A shield cannot recover lost health during a long, foodless night on the surface.
        if (!night.active() && !starter && !shaftWait && (player.y() < (ascending ? 48 : 58) || Food.ready(player) >= 18
                || !player.equipped("minecraft:shield") || Food.portions(player) >= 4
                && player.health() >= 15 && shop.hasFurnace(player))) {
            return null;
        }
        // Keep the existing roof during the final climb instead of excavating another shelter at dusk.
        var action = night.step(player, shop, ascending);
        if (action != null && night.active()) {
            int now = player.tick();
            if (provisionsUntil > 0 && now < provisionsUntil + 6000) {
                provisionsUntil++;
            }
            if (!underground && huntingStart > 0 && huntingUntil > 0) {
                huntingUntil++;
                huntingStart++;
            }
            if (departBy > now) {
                departBy++;
            }
        }
        return action;
    }

    Controls step(Observation player) {
        var landing = restock.finishJump(player);
        if (landing != null) {
            return landing;
        }
        var pick = Mining.pick(player);
        boolean obsidian = player.count("minecraft:obsidian") >= 10;
        boolean diamondTool = player.count("minecraft:diamond_pickaxe") > 0;
        boolean ironTool = diamondTool || player.count("minecraft:iron_pickaxe") > 0;
        boolean lighter = player.count("minecraft:flint_and_steel") > 0;
        boolean bucket = player.count(item -> item.equals("minecraft:bucket")
                || item.equals("minecraft:water_bucket")) > 0;
        boolean needShield = !has(player, "shield");
        boolean needChest = !has(player, "_chestplate");
        boolean needSword = !has(player, "iron_sword") && !has(player, "diamond_sword");
        boolean geared = !needShield && !needChest && !needSword
                && lighter && (obsidian || diamondTool && bucket);
        if (geared && obsidian) {
            if (pick == null && player.y() < 60 && player.onGround() && !player.inWater()
                    && shop.hasTable(player) && Backpack.occupied(player) < 35
                    && (player.count("minecraft:diamond") >= 3 || player.count(Crafting::cobble) >= 3)) {
                if (replacePickUntil == 0) {
                    replacePickUntil = player.tick() + 340;
                }
                if (player.tick() < replacePickUntil) {
                    if (player.count("minecraft:stick") >= 2) {
                        return shop.craft(player, player.count("minecraft:diamond") >= 3
                                ? Recipe.DIAMOND_PICK : Recipe.STONE_PICK);
                    }
                    if (player.count(Crafting::planks) >= 2) {
                        return shop.craft(player, Recipe.STICKS);
                    }
                }
            }
            return provisionsUntil == 0 ? shop.pack(player) : null;
        }
        if (geared && !underground && huntingStart == 0 && player.y() < 35
                && (Food.ready(player) >= 16 || player.food() >= 18)) {
            underground = true;
        }
        if (underground && Food.ready(player) == 0
                && (player.food() <= 10 || player.health() <= 6.0f && player.food() < 18)) {
            underground = false;
            huntingStart = player.tick();
            huntingUntil = player.tick() + 3400;
        }
        if (diamondTool && player.count(item -> item.endsWith("_shovel")) == 0
                && player.count("minecraft:stick") >= 2 && player.count(Crafting::cobble) > 0
                && shop.hasTable(player) && player.onGround() && Backpack.occupied(player) < 34) {
            return shop.craft(player, Recipe.STONE_SHOVEL);
        }
        if (!bucket && player.count("minecraft:lava_bucket") > 0 && shop.hasFurnace(player)
                && player.onGround() && !player.inWater() && !player.inLava()) {
            var input = player.find(item -> item.equals("minecraft:raw_iron")
                    || item.equals("minecraft:cobblestone")
                    || item.equals("minecraft:cobbled_deepslate"));
            if (input != null) {
                return shop.smelt(player, input.item(), 1);
            }
        }
        int ingots = player.count(IRON);
        if (!lighter && ingots > 0 && player.count("minecraft:flint") > 0
                && (bucket || obsidian || diamondTool)) {
            return shop.craft(player, Recipe.FLINT_STEEL);
        }
        if (geared && underground) {
            var meal = travel(player);
            if (meal != null) {
                return meal;
            }
            if (!obsidian && player.onGround() && !player.inWater() && shop.hasTable(player)
                    && Backpack.occupied(player) < 35 && player.count(Crafting::cobble) >= 3) {
                int sparePick = 0;
                int diamondDur = Integer.MAX_VALUE;
                for (var stack : player.inventory()) {
                    if (stack.slot() >= 36) {
                        continue;
                    }
                    if (stack.item().equals(STONE_PICK)) {
                        sparePick = Math.max(sparePick, stack.durability());
                    } else if (stack.item().equals("minecraft:iron_pickaxe") && stack.durability() > 24) {
                        sparePick = Math.max(sparePick, stack.durability());
                    } else if (stack.item().equals("minecraft:diamond_pickaxe")) {
                        diamondDur = Math.min(diamondDur, stack.durability());
                    }
                }
                if (sparePick < 16 && (pick == null || diamondDur <= 96)) {
                    if (player.count("minecraft:stick") >= 2) {
                        return shop.craft(player, Recipe.STONE_PICK);
                    }
                    if (player.count(Crafting::planks) >= 2) {
                        return shop.craft(player, Recipe.STICKS);
                    }
                }
            }
            if (!obsidian && player.y() < 55 && Mining.pickUses(player) < 88) {
                int woodStock = player.count(Crafting::planks) + GatherWood.logs(player) * 4;
                if (!shop.hasTable(player) && woodStock < 4
                        || player.count("minecraft:stick") < 2 && woodStock < 2) {
                    return moreWood(player);
                }
            }
            var armor = gear(player, ingots);
            return armor != null ? armor : shop.pack(player);
        }
        if (!underground && pick == null) {
            return start(player);
        }
        if (!shop.hasTable(player)) {
            return supply(player, Recipe.TABLE, 4);
        }
        int stoneDurability = 0;
        for (var stack : player.inventory()) {
            if (stack.item().equals(STONE_PICK)) {
                stoneDurability = Math.max(stoneDurability, stack.durability());
            }
        }
        // A reserve of sticks is not worth leaving a deep tunnel with a usable pick.
        int climbReserve = player.y() < 55 && player.count("minecraft:stick") < 2
                && player.count(Crafting::planks) + GatherWood.logs(player) * 4 < 2
                ? Math.max(24, 68 - (int) Math.floor(player.y())) : 0;
        boolean needPick = stoneDurability < 16 || climbReserve > 0 && Mining.pickUses(player) < climbReserve
                || !ironTool && ingots >= 3
                || !diamondTool && player.count("minecraft:diamond") >= 3;
        if (player.count("minecraft:stick") < 2 && (!underground || player.y() >= 55
                || needPick || !has(player, "_sword") || needSword && ingots >= 2
                || player.count(Crafting::planks) >= 2 || GatherWood.logs(player) > 0)) {
            return supply(player, Recipe.STICKS, 2);
        }
        if (!diamondTool && player.count("minecraft:diamond") >= 3) {
            return shop.craft(player, Recipe.DIAMOND_PICK);
        }
        if (needShield && ingots > 0 && player.onGround() && !player.inWater()) {
            return supply(player, Recipe.SHIELD, 6);
        }
        if (!obsidian && !ironTool && ingots >= 3) {
            return shop.craft(player, Recipe.IRON_PICK);
        }
        if (!obsidian && !bucket && ingots >= 3) {
            return shop.craft(player, Recipe.BUCKET);
        }
        int tools = (ironTool || obsidian ? 0 : 3)
                + (bucket || obsidian ? 0 : 3) + (lighter ? 0 : 1);
        int needed = tools + (needShield ? 1 : 0)
                + (needChest ? 8 : 0) + (needSword ? 2 : 0);
        if (ingots >= needed || needSword && ingots >= tools + 2) {
            var armor = gear(player, ingots - tools);
            if (armor != null) {
                return armor;
            }
        }
        int rock = player.count(Crafting::cobble);
        if (stoneDurability < 16 && (!ironTool || pick == null || pick.durability() <= 36)) {
            if (rock >= 3 && (pick == null || pick.durability() < 6
                    || rock >= 5 || has(player, "_sword"))) {
                return shop.craft(player, Recipe.STONE_PICK);
            }
            if (pick == null) {
                return supply(player, Recipe.WOOD_PICK, 3);
            }
        }
        if (rock >= 2 && !has(player, "_sword") && player.count(STONE_PICK) > 0) {
            return shop.craft(player, Recipe.STONE_SWORD);
        }
        if (needShield && ingots == 0 && player.count("minecraft:raw_iron") > 0
                && (shop.hasFurnace(player) || rock >= 8) && player.onGround() && !player.inWater()
                && Smelting.capacity(player) >= 1
                && player.count(Crafting::planks) + GatherWood.logs(player) * 4 >= 6) {
            return shop.smelt(player, "minecraft:raw_iron", 1);
        }
        if (!underground) {
            if (huntingStart == 0) {
                huntingStart = player.tick();
                huntingUntil = player.tick() + 5400;
            }
            int elapsed = player.tick() - huntingStart;
            int goal = player.tick() < huntingUntil ? Food.MINE_POINTS
                    : elapsed < 9000 ? 36 : elapsed < 12000 && player.tick() % 24000 < 12000 ? 18 : 0;
            if (elapsed < 16000 && player.food() <= 10
                    || elapsed < 12000 && (player.food() <= 12 || player.health() < 12 && player.food() < 18)) {
                goal = Math.max(goal, 16);
            }
            if (!has(player, "shield") && elapsed >= 6500 && player.tick() % 24000 >= 11500
                    && player.food() >= 14 && player.count(Food::raw) == 0) {
                goal = 0;
            }
            if (player.count(Food::raw) > 0 && Food.ready(player) < 40
                    && (shop.hasFurnace(player) || rock >= 8)) {
                goal = Math.max(goal, Math.min(40, Food.portions(player) * 5));
            }
            if (Food.ready(player) < goal) {
                var action = stockFood(player, goal);
                return action != null ? action : player.still();
            }
            if (needed > ingots && Smelting.capacity(player) < needed - ingots) {
                return moreWood(player);
            }
            // Coal can cover all smelting and still leave us short of boards for the first shield or spare picks.
            int woodStock = player.count(Crafting::planks) + GatherWood.logs(player) * 4;
            if (!obsidian && player.y() >= 55 && !player.inWater() && Backpack.occupied(player) < 34
                    && (Smelting.capacity(player) < needed - ingots + 16
                    || woodStock < (needShield ? 16 : 12)) && player.health() >= 15) {
                if (fuelUntil == 0) {
                    fuelUntil = player.tick() + 2400;
                }
                if (player.tick() < fuelUntil) {
                    return moreWood(player);
                }
            }
            huntingUntil = 0;
            shelter = null;
            bankY = 0;
            underground = true;
            return player.still();
        }
        if (shop.hasFurnace(player) || rock >= 8) {
            int due = Math.max(0, needed - ingots);
            int next = needShield ? 1
                    : !obsidian && (!ironTool || !bucket) ? 3
                    : needSword ? tools + 2 : needed;
            int batch = Math.min(due, player.count("minecraft:raw_iron"));
            if (needShield) {
                batch = Math.min(batch, 4);
            }
            if (batch > 0 && ingots + batch >= next) {
                return Smelting.capacity(player) < batch ? moreWood(player)
                        : shop.smelt(player, "minecraft:raw_iron", batch);
            }
        }
        if (ingots >= needed && !obsidian && !diamondTool && !needChest && !needSword && !needShield) {
            var armor = reinforce(player, ingots - tools);
            if (armor != null) {
                return armor;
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
        if (player.y() <= -8 && player.y() >= -56 && !has(player, "_boots")
                && player.count("minecraft:gold_ingot") + player.count("minecraft:raw_gold") < 4
                && pick != null && (pick.item().equals("minecraft:iron_pickaxe")
                || pick.item().equals("minecraft:diamond_pickaxe")) && pick.durability() > 12
                && (pick.item().equals("minecraft:diamond_pickaxe") || pick.durability() > 24 || stoneDurability >= 16)
                && player.health() >= 14 && Backpack.occupied(player) < 35) {
            boolean supplied = Food.ready(player) >= 8 || player.food() >= 18;
            boolean deep = diamondTool || player.y() < -44;
            if (!deep) {
                if (goldUntil == 0) {
                    goldUntil = player.tick() + (supplied ? 12500 : 7200);
                }
                if (player.tick() < goldUntil && (supplied || player.food() >= 12 && player.health() >= 15)) {
                    return gold.step(player);
                }
            } else if (player.view().blocks().stream().anyMatch(face -> face.block().endsWith("gold_ore")
                    && Pos.of(face).distance(player) < 10)) {
                var vein = gold.step(player, true);
                if (vein != null) {
                    return vein;
                }
            }
        }
        return diamond.step(player);
    }

    private Controls reinforce(Observation player, int spare) {
        int legs = has(player, "_leggings") ? 0 : 7;
        int helmet = has(player, "_helmet") ? 0 : 5;
        int needed = legs + helmet - spare;
        if (needed <= 0 || player.y() < -6 || player.y() > 45 || player.health() < 14
                || player.food() < 12 || Backpack.occupied(player) >= 35) {
            return null;
        }
        int now = player.tick();
        boolean supplied = Food.ready(player) >= 14;
        if (armorUntil == 0) {
            armorUntil = now + (supplied ? 16500 : 4500);
        }
        int available = player.count("minecraft:raw_iron");
        int budget = Math.min(available, Smelting.capacity(player));
        int piece = (legs > 0 ? legs : helmet) - spare;
        if (now < armorUntil && piece > 0 && budget >= piece && player.onGround()
                && !player.inWater() && (shop.hasFurnace(player) || player.count(Crafting::cobble) >= 8)) {
            return shop.smelt(player, "minecraft:raw_iron", budget >= needed ? needed : piece);
        }
        if (now >= armorUntil || available >= needed
                || !supplied && (player.food() < 15 || player.health() < 17
                || Smelting.capacity(player) < Math.max(1, piece) || available + spare >= 7)
                || Mining.pickUses(player) <= 38 && player.count(Crafting::planks) < 4) {
            return null;
        }
        var pack = shop.pack(player);
        return pack != null ? pack : iron.step(player);
    }

    private Controls stockFood(Observation player, int goal) {
        if (player.inWater()) {
            return forage.step(player);
        }
        int raw = player.count(Food::raw);
        boolean furnace = shop.hasFurnace(player) || player.count(Crafting::cobble) >= 8;
        if (raw > 0 && furnace && (Food.ready(player) < 20 || Food.portions(player) * 5 >= goal)) {
            int budget = Smelting.capacity(player);
            if (budget == 0) {
                return moreWood(player);
            }
            if (!player.onGround()) {
                return player.still();
            }
            if (!shop.hasFurnace(player) && !shop.hasTable(player)) {
                return supply(player, Recipe.TABLE, 4);
            }
            return cook(player, goal, budget);
        }
        var pack = shop.pack(player);
        if (pack != null) {
            return pack;
        }
        if (bankY > 0 && (furnace || player.tick() >= shelterUntil)) {
            if ((!player.onGround() || player.y() < bankY - 1) && player.tick() < shelterUntil + 600) {
                if (player.y() < 62 || !player.onGround()) {
                    return restock.climb(player);
                }
                var exit = restock.surface(player);
                if (exit != null) {
                    return exit;
                }
            }
            bankY = 0;
            shelter = null;
        }
        if (shelter == null && player.y() >= 55 && Food.portions(player) * 5 < goal
                && player.find(item -> item.endsWith("_sword")) != null) {
            var prey = food.hunt(player);
            if (prey != null) {
                return prey;
            }
        }
        if (!furnace && (raw > 0 || player.food() > 14)) {
            if (Mining.pick(player) == null) {
                return start(player);
            }
            if ((shelter == null || player.tick() >= shelterUntil + 200) && player.onGround()) {
                bankY = Pos.feet(player).y();
                // Save enough stone for a pick and furnace before spending the first drops climbing.
                shelter = new OreMiner(bankY >= 58 ? bankY - 5 : bankY);
                shelterUntil = player.tick() + 600;
            }
            if (shelter != null && player.tick() < shelterUntil) {
                var dig = shelter.step(player);
                if (dig != null) {
                    return dig;
                }
            }
        }
        var up = restock.surface(player);
        if (up != null) {
            return up;
        }
        var hunt = food.hunt(player);
        return hunt != null ? hunt : forage.step(player);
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
            if (player.count("minecraft:diamond") >= 2 && player.count("minecraft:diamond_pickaxe") > 0
                    && (!has(player, "iron_sword")
                    || player.count("minecraft:stick") >= 3 || player.count(Crafting::planks) >= 2)) {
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

    Controls craftRanged(Observation player) {
        if (player.inWater() || !player.onGround() || !shop.hasTable(player) && player.count(Crafting::planks) < 4) {
            return null;
        }
        boolean bow = player.count("minecraft:bow") > 0;
        boolean makeBow = !bow && player.count("minecraft:string") >= 3;
        int batches = Supplies.arrowBatches(player);
        boolean arrows = bow && batches > 0 && player.count("minecraft:feather") > 0 && player.count("minecraft:flint") > 0;
        if (!makeBow && !arrows) {
            return null;
        }
        if (!shop.hasTable(player)) {
            return supply(player, Recipe.TABLE, 4);
        }
        int needSticks = makeBow ? 3 : 1;
        if (player.count("minecraft:stick") < needSticks) {
            return player.count(Crafting::planks) >= 2 ? shop.craft(player, Recipe.STICKS) : null;
        }
        return shop.craft(player, makeBow ? Recipe.BOW : Recipe.ARROWS);
    }

    Controls provisions(Observation player) {
        int now = player.tick();
        if (provisionsUntil == 0) {
            provisionsUntil = now + 3000;
        }
        if (player.health() < 15 && player.onGround() && !player.burning() && !player.inWater()) {
            if (recoveryUntil == 0) {
                recoveryUntil = now + 5800;
            }
            if (now < recoveryUntil) {
                if (player.food() >= 18) {
                    return Controls.look(player.yaw() + 12, 8).sneaking();
                }
                var recovery = stockFood(player, 24);
                if (recovery != null) {
                    return recovery;
                }
            }
        } else if (player.health() >= 18) {
            recoveryUntil = 0;
        }
        if (departBy != 0 && now >= departBy) {
            return shop.pack(player);
        }
        boolean tableOut = shop.hasTable(player) && player.count("minecraft:crafting_table") == 0;
        boolean furnaceOut = shop.hasFurnace(player) && player.count("minecraft:furnace") == 0;
        int packed = Backpack.occupied(player) + (tableOut ? 1 : 0) + (furnaceOut ? 1 : 0);
        int hardFoodLimit = provisionsUntil + 2200;
        int goal = now < provisionsUntil ? 64 : now < hardFoodLimit ? 40 : 0;
        int dayTick = now % 24000;
        if (dayTick >= 11500 && dayTick < 23000) {
            goal = Math.min(goal, 24);
        }
        if (packed < 35 && !has(player, "_boots") && shop.hasTable(player)
                && player.onGround() && !player.inWater() && !player.burning()
                && player.food() >= 12 && player.health() >= 14) {
            int gold = 4 - player.count("minecraft:gold_ingot");
            boolean ready = gold <= 0 || player.count("minecraft:raw_gold") >= gold
                    && Smelting.capacity(player) >= gold
                    && (shop.hasFurnace(player) || player.count(Crafting::cobble) >= 8);
            if (ready && bootsUntil == 0) {
                bootsUntil = now + 1650;
            }
            if (ready && now < bootsUntil) {
                return gold <= 0 ? shop.craft(player, Recipe.GOLD_BOOTS)
                        : shop.smelt(player, "minecraft:raw_gold", gold);
            }
        }
        if (packed >= 35) {
            if (packed == 35 && goal > 0 && shop.hasFurnace(player) && Mining.pick(player) != null
                    && player.onGround() && !player.inWater() && !player.burning() && !player.inLava()) {
                var meal = cook(player, goal, Smelting.capacity(player));
                if (meal != null) {
                    return meal;
                }
            }
            var pack = shop.pack(player);
            if (pack != null) {
                return pack;
            }
            // Move clear of shaft debris so discarded stone stays behind and provisions fit.
            if (departBy == 0 && goal > 0 && crowdedTicks < 1500
                    && (Food.ready(player) < goal || player.count(Crafting::planks) < 16
                    || !has(player, "_boots") && player.count("minecraft:raw_gold") >= 4)) {
                crowdedTicks++;
                return forage.step(player);
            }
            return null;
        }
        if (Food.ready(player) < goal) {
            var action = stockFood(player, goal);
            return action != null ? action : player.still();
        }
        if (departBy == 0) {
            departBy = now + 2200;
            woodUntil = now + 1000;
        }
        if (player.burning() || player.inLava()) {
            return shop.pack(player);
        }
        if (player.inWater()) {
            return forage.step(player);
        }
        if (!shop.hasTable(player)) {
            return now < woodUntil || player.count(Crafting::planks) + GatherWood.logs(player) * 4 >= 4
                    ? supply(player, Recipe.TABLE, 4) : shop.pack(player);
        }
        if (player.count(Crafting::planks) < 32 && (GatherWood.logs(player) > 0
                || now < woodUntil && packed < 34)) {
            return moreWood(player);
        }
        int ironGoal = (!has(player, "_leggings") ? 7 : 0) + (!has(player, "_helmet") ? 5 : 0)
                + (player.count("minecraft:shield") == 0 ? 1 : 0) + 2;
        if (now < woodUntil && player.count(IRON) + player.count("minecraft:raw_iron") < ironGoal
                && packed < 34 && !tableOut && !furnaceOut && player.view().blocks().stream()
                .anyMatch(face -> face.block().endsWith("iron_ore") && Pos.of(face).distance(player) < 10)) {
            var vein = iron.step(player, true);
            if (vein != null) {
                return vein;
            }
        }
        int time = Math.max(0, (departBy - now - 600) / 200);
        if (time > 0 && (shop.hasFurnace(player) || player.count(Crafting::cobble) >= 8)) {
            int budget = Math.min(time, Smelting.capacity(player));
            var meal = cook(player, Food.TRIP_POINTS, budget);
            if (meal != null) {
                return meal;
            }
            int gold = 4 - player.count("minecraft:gold_ingot");
            if (!has(player, "_boots") && gold > 0 && gold <= budget
                    && player.count("minecraft:raw_gold") >= gold) {
                return shop.smelt(player, "minecraft:raw_gold", gold);
            }
            int smelt = Math.min(ironGoal - player.count(IRON), player.count("minecraft:raw_iron"));
            if (smelt > 0 && budget > 0) {
                return shop.smelt(player, "minecraft:raw_iron", Math.min(smelt, budget));
            }
        }
        var armor = gear(player, player.count(IRON));
        if (armor != null) {
            return armor;
        }
        var recipe = NetherKit.recipe(player, true);
        if (recipe != null) {
            return shop.craft(player, recipe);
        }
        var pack = shop.pack(player);
        if (pack != null || packed >= 34) {
            return pack;
        }
        return rangedSupplies(player);
    }

    Controls emergencyCook(Observation player) {
        int now = player.tick();
        if (player.health() >= 17 || player.food() >= 18 || player.food() <= 6
                || !player.onGround() || player.inWater() || player.burning() || player.inLava()
                || player.freezing() || food.eating(player) || Food.ready(player) > 0
                || now >= mealUntil && now < retryMeal || night.active()
                || player.y() >= 55 && now % 24000 >= 11300
                || Combat.immediateThreat(player) || Mining.pick(player) == null
                || Backpack.occupied(player) >= 36
                || !shop.hasFurnace(player) && (!shop.hasTable(player) || player.count(Crafting::cobble) < 8)) {
            return null;
        }
        int capacity = Smelting.capacity(player);
        if (capacity <= 0) {
            return null;
        }
        int missing = 18 - player.food();
        var meat = player.find(item -> Food.raw(item) && Food.value(item) >= missing);
        boolean kelp = meat == null && missing <= Math.min(4, capacity)
                && player.count("minecraft:kelp") >= missing && player.count(Food::raw) == 0
                && player.count("minecraft:rotten_flesh") == 0;
        if (meat == null && !kelp) {
            return null;
        }
        if (now >= mealUntil) {
            mealUntil = now + 400 + (kelp ? 200 * (missing - 1) : 0);
            retryMeal = mealUntil + 1200;
        }
        return kelp ? shop.smelt(player, "minecraft:kelp", missing) : shop.smelt(player, meat.item(), 1);
    }

    Controls travel(Observation player) {
        if (player.inWater() || !player.onGround()) {
            return null;
        }
        int now = player.tick();
        boolean nether = player.dimension().equals("minecraft:the_nether");
        if (campUntil == 0 && now >= nextCamp && Food.ready(player) < (nether ? 40 : 15)
                && player.count(Food::raw) > 0 && !player.burning() && Mining.pick(player) != null
                && (!nether || !Combat.immediateThreat(player) && player.view().blocks().stream()
                .noneMatch(face -> face.block().equals("minecraft:nether_portal")))) {
            boolean furnace = shop.hasFurnace(player);
            int cost = furnace || shop.hasTable(player) ? 0 : 4;
            if ((furnace || nether && player.count(Crafting::cobble) >= 11 && Backpack.occupied(player) <= 33)
                    && player.count(Crafting::planks) >= cost && Smelting.capacity(player, cost) > 0) {
                campUntil = now + (nether ? 2050 : 1000);
                nextCamp = campUntil + 1400;
            }
        }
        if (campUntil == 0) {
            return player.dimension().equals("minecraft:overworld") && player.y() >= 58 && Food.portions(player) < 4
                    ? food.hunt(player, 8, false) : null;
        }
        if (now < campUntil && !player.burning()) {
            int limit = Math.min(Smelting.capacity(player), (campUntil - now) / 200);
            if (nether && limit > 0 && !shop.hasFurnace(player) && !shop.hasTable(player)
                    && player.count(Crafting::planks) >= 4) {
                return shop.craft(player, Recipe.TABLE);
            }
            var meal = shop.hasFurnace(player) || nether && shop.hasTable(player) && player.count(Crafting::cobble) >= 8
                    ? cook(player, nether ? 72 : 30, limit) : null;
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

    private Controls rangedSupplies(Observation player) {
        int now = player.tick();
        int batches = Supplies.arrowBatches(player);
        int feathers = player.count("minecraft:feather");
        boolean bow = player.count("minecraft:bow") > 0;
        if (feathersUntil == 0) {
            feathersUntil = Math.min(departBy - 600, now + 1600);
        }
        if (now < feathersUntil && !bow && player.count("minecraft:string") < 3) {
            for (var face : player.view().blocks()) {
                if (face.block().equals("minecraft:cobweb") && Math.abs(face.y() - player.y()) < 2
                        && Pos.of(face).distance(player) < 10 && Pos.of(face).distance(player) > 3) {
                    var aim = Pos.of(face).aim(player);
                    if (!Explore.unsafe(player, aim.yaw())) {
                        return aim.move(true, Explore.jump(player));
                    }
                }
            }
        }
        if (now < feathersUntil && feathers < batches) {
            var prey = food.hunt(player, 16, true);
            if (prey != null || bow) {
                return prey != null ? prey : forage.step(player);
            }
        }
        if (feathers > 0 && batches > 0 && player.count("minecraft:flint") == 0) {
            if (flintUntil == 0) {
                flintUntil = Math.min(departBy - 100, now + 1200);
            }
            if (now < flintUntil) {
                var gather = flint.step(player);
                return gather == null && player.count("minecraft:gravel") == 0 ? gravel.step(player, true) : gather;
            }
        }
        return null;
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
        int reserve = player.tick() < 2100 ? 34 : player.tick() < 4100 ? 22 : 10;
        int planks = reserve + (needTable ? 4 : 0) + (needSticks ? 2 : 0);
        int supply = player.count(Crafting::planks);
        int stock = supply + GatherWood.logs(player) * 4;
        if (earlyUntil == 0 && stock >= 12 && stock < planks) {
            earlyUntil = player.tick() + 900;
        }
        var hit = player.view().crosshair();
        if ((player.tick() < earlyUntil || stock < 12 && player.tick() < 2400)
                && stock < planks && Food.portions(player) < 6
                && (hit == null || !GatherWood.log(hit.block()))) {
            var prey = food.hunt(player, stock < 12 ? 4.75 : 9, false);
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
        // A riverbank or forest floor can be below sea level.
        for (var face : player.view().blocks()) {
            if (GatherWood.log(face.block()) && Math.abs(face.y() - player.y()) < 6
                    && Pos.of(face).distance(player) < 24) {
                timberUntil = player.tick() + 380;
                break;
            }
            if (player.y() >= 53 && player.y() < 62 && face.block().equals("minecraft:grass_block")
                    && face.face().equals("up") && Math.abs(face.y() + 1 - player.y()) <= 3
                    && Pos.of(face).distance(player) < 7) {
                timberUntil = player.tick() + 180;
            }
        }
        if (player.tick() < timberUntil) {
            return wood.step(player);
        }
        var ascend = restock.surface(player);
        return ascend != null ? ascend : wood.step(player);
    }
}
