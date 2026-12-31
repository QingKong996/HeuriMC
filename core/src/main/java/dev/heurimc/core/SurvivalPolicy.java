package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

public final class SurvivalPolicy implements Policy {
    private final GatherWood wood = new GatherWood();
    private final Crafting crafting = new Crafting();
    private final Workbench bench = new Workbench();
    private final Shaft shaft = new Shaft();
    private boolean digging;
    private int swimming;
    private float escape;
    private int escapeTicks;

    @Override
    public Controls decide(Observation player) {
        if (crafting.busy()) {
            return crafting.step(player);
        }
        if (player.menu().kind().equals("crafting_table")) {
            if (player.count("minecraft:stone_pickaxe") > 0) {
                return Crafting.close(player);
            }
            if (player.count(Crafting::cobble) >= 3 && player.count("minecraft:stick") >= 2) {
                return crafting.start(player, Recipe.STONE_PICK);
            }
            if (Mining.pick(player) == null && player.count("minecraft:stick") >= 2
                    && player.count(Crafting::planks) >= 3) {
                return crafting.start(player, Recipe.WOOD_PICK);
            }
            return Crafting.close(player);
        }
        if (!player.menu().kind().equals("inventory")) {
            return Crafting.close(player);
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
        if (player.count("minecraft:stone_pickaxe") > 0) {
            return player.still().move(false, player.inWater());
        }
        if (Mining.pick(player) != null) {
            return stone(player);
        }
        boolean needTable = !bench.known() && player.count(Workbench.TABLE) == 0;
        boolean needSticks = player.count("minecraft:stick") < 2;
        int planks = 3 + (needTable ? 4 : 0) + (needSticks ? 2 : 0);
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
        return bench.open(player);
    }

    private Controls stone(Observation player) {
        if (!digging) {
            var pack = bench.pack(player);
            if (pack != null) {
                return pack;
            }
        }
        boolean needTable = !bench.known() && player.count(Workbench.TABLE) == 0;
        boolean needSticks = player.count("minecraft:stick") < 2;
        if (needTable || needSticks) {
            int planks = (needTable ? 4 : 0) + (needSticks ? 2 : 0);
            if (player.count(Crafting::planks) < planks) {
                return GatherWood.logs(player) > 0 ? crafting.start(player, Recipe.PLANKS) : wood.step(player);
            }
            return crafting.start(player, needTable ? Recipe.TABLE : Recipe.STICKS);
        }
        digging = true;
        if (player.count(Crafting::cobble) < 3) {
            return shaft.descend(player);
        }
        return bench.underground(player);
    }
}
