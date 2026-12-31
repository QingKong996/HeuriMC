package dev.heurimc.core;

public final class SurvivalPolicy implements Policy {
    private final Workshop shop = new Workshop();
    private final Combat combat = new Combat();
    private final Food food = new Food(combat);
    private final Backpack backpack = new Backpack();
    private final Outfit outfit = new Outfit(shop, food);
    private final WaterEscape water = new WaterEscape();

    @Override
    public Controls decide(Observation player) {
        var menu = shop.menu(player);
        if (menu != null) {
            return menu;
        }
        var escape = water.step(player);
        if (escape != null) {
            return escape;
        }
        var defense = combat.defend(player);
        if (defense != null) {
            return defense;
        }
        var eat = food.eat(player);
        if (eat != null) {
            return eat;
        }
        var discard = backpack.tidy(player);
        if (discard != null) {
            return discard;
        }
        if (player.count("minecraft:diamond_pickaxe") > 0) {
            return player.still().move(false, player.inWater());
        }
        return outfit.step(player);
    }
}
