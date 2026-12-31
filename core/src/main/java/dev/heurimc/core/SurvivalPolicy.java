package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

public final class SurvivalPolicy implements Policy {
    private final GatherWood wood = new GatherWood();
    private final Crafting crafting = new Crafting();
    private final Workbench bench = new Workbench();
    private int swimming;
    private float escape;
    private int escapeTicks;

    @Override
    public Controls decide(Observation player) {
        if (crafting.busy()) {
            return crafting.step(player);
        }
        if (player.menu().kind().equals("crafting_table")) {
            if (player.count("minecraft:wooden_pickaxe") == 0 && player.count("minecraft:stick") >= 2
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
        if (player.count("minecraft:wooden_pickaxe") > 0) {
            return player.still().move(false, player.inWater());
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
}
