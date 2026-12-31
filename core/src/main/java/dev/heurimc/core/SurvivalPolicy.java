package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

public final class SurvivalPolicy implements Policy {
    private static final String TABLE = "minecraft:crafting_table";
    private static final String FURNACE = "minecraft:furnace";
    private static final String IRON = "minecraft:iron_ingot";
    private final GatherWood wood = new GatherWood();
    private final Crafting crafting = new Crafting();
    private final Station bench = new Station(TABLE);
    private final Station furnace = new Station(FURNACE);
    private final Smelting smelting = new Smelting();
    private final Combat combat = new Combat();
    private final OreMiner iron = new OreMiner(new Shaft(), 16, "iron_ore", "minecraft:raw_iron");
    private Recipe requested;
    private boolean digging;
    private int swimming;
    private float escape;
    private int escapeTicks;

    @Override
    public Controls decide(Observation player) {
        if (crafting.busy()) {
            return crafting.step(player);
        }
        switch (player.menu().kind()) {
            case "crafting_table" -> {
                if (requested == null) {
                    if (player.count("minecraft:stone_pickaxe") > 0 && player.count("minecraft:stone_sword") == 0
                            && player.count(Crafting::cobble) >= 2) {
                        if (player.count("minecraft:stick") > 0) {
                            return crafting.start(player, Recipe.STONE_SWORD);
                        }
                        if (player.count(Crafting::planks) >= 2) {
                            return crafting.start(player, Recipe.STICKS);
                        }
                    }
                    return Crafting.close(player);
                }
                var recipe = requested;
                requested = null;
                return crafting.start(player, recipe);
            }
            case "furnace" -> {
                return smelting.iron(player);
            }
            case "inventory" -> {}
            default -> {
                return Crafting.close(player);
            }
        }
        if (player.freezing()) {
            return Controls.look(player.yaw(), 40).move(true, true).mine();
        }
        if (player.inWater()) {
            swimming = player.horizontalCollision() ? swimming + 1 : 0;
            if (swimming >= 16 || player.air() < 240 && escapeTicks == 0) {
                swimming = 0;
                escape = (player.yaw() + 115) % 360;
                escapeTicks = 36;
            }
            if (escapeTicks > 0) {
                escapeTicks--;
                return Controls.look(escape, -15).move(true, true);
            }
        } else {
            swimming = 0;
            escapeTicks = 0;
        }
        var defense = combat.defend(player);
        if (defense != null) {
            return defense;
        }
        if (player.count("minecraft:iron_pickaxe") > 0) {
            return player.still().move(false, player.inWater());
        }
        var pick = Mining.pick(player);
        if (!digging && pick == null) {
            return start(player);
        }
        if (!digging || bench.known() && requested == null && player.count(IRON) < 3 && !furnace.known()) {
            var pack = bench.pack(player);
            if (pack != null) {
                return pack;
            }
            digging = true;
        }
        if (player.count(TABLE) == 0 && !bench.known()) {
            return supply(player, Recipe.TABLE, 4);
        }
        if (player.count("minecraft:stick") < 2) {
            return supply(player, Recipe.STICKS, 2);
        }
        if (player.count(IRON) >= 3) {
            return atBench(player, Recipe.IRON_PICK);
        }
        if (player.count("minecraft:stone_pickaxe") == 0 || pick.durability() < 4) {
            int needed = pick != null && pick.durability() >= 6 && player.count("minecraft:stone_sword") == 0 ? 5 : 3;
            if (player.count(Crafting::cobble) >= needed) {
                return atBench(player, Recipe.STONE_PICK);
            }
            if (pick == null) {
                if (player.count(Crafting::planks) < 3) {
                    return planks(player);
                }
                return atBench(player, Recipe.WOOD_PICK);
            }
            return iron.step(player);
        }
        if (player.count("minecraft:raw_iron") + player.count(IRON) < 3 && !furnace.known()) {
            return iron.step(player);
        }
        if (player.count(FURNACE) == 0 && !furnace.known()) {
            if (player.count(Crafting::cobble) < 8) {
                return iron.step(player);
            }
            return atBench(player, Recipe.FURNACE);
        }
        return furnace.underground(player);
    }

    private Controls start(Observation player) {
        boolean needTable = !bench.known() && player.count(TABLE) == 0;
        boolean needSticks = player.count("minecraft:stick") < 2;
        int planks = 15 + (needTable ? 4 : 0) + (needSticks ? 2 : 0);
        int supply = player.count(Crafting::planks);
        if (supply + GatherWood.logs(player) * 4 < planks || player.inWater() || !player.onGround()) {
            return wood.step(player);
        }
        if (supply < planks) {
            return crafting.start(player, Recipe.PLANKS);
        }
        if (needTable) {
            return crafting.start(player, Recipe.TABLE);
        }
        if (needSticks) {
            return crafting.start(player, Recipe.STICKS);
        }
        return atBench(player, Recipe.WOOD_PICK);
    }

    private Controls supply(Observation player, Recipe recipe, int planks) {
        if (player.count(Crafting::planks) < planks) {
            return planks(player);
        }
        return crafting.start(player, recipe);
    }

    private Controls planks(Observation player) {
        return GatherWood.logs(player) > 0 ? crafting.start(player, Recipe.PLANKS) : wood.step(player);
    }

    private Controls atBench(Observation player, Recipe recipe) {
        requested = recipe;
        return digging ? bench.underground(player) : bench.open(player);
    }
}
