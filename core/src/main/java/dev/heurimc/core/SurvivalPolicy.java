package dev.heurimc.core;

public final class SurvivalPolicy implements Policy {
    private final Workshop shop = new Workshop();
    private final Combat combat = new Combat();
    private final Food food = new Food(combat);
    private final Backpack backpack = new Backpack();
    private final Supplies supplies = new Supplies(shop);
    private final Outfit outfit = new Outfit(shop, food);
    private final WaterEscape water = new WaterEscape();
    private final FireEscape fire = new FireEscape();
    private final WaterBucket bucket = new WaterBucket();
    private final Obsidian obsidian = new Obsidian();
    private final Pillar pillar = new Pillar();
    private final PortalBuilder portal = new PortalBuilder();

    @Override
    public Controls decide(Observation player) {
        if (player.tick() == 0) {
            backpack.remember(player);
        }
        if (player.menu().kind().equals("chest")) {
            return supplies.chest(player);
        }
        var menu = shop.menu(player);
        if (menu != null) {
            return menu;
        }
        var extinguish = fire.step(player);
        if (extinguish != null) {
            return extinguish;
        }
        boolean overworld = player.dimension().equals("minecraft:overworld");
        if (overworld) {
            bucket.remember(player);
            var flowing = obsidian.tend(player);
            if (flowing != null && player.air() >= 260) {
                return flowing;
            }
        }
        if (!player.inWater() || player.air() >= 260) {
            var defense = combat.defend(player);
            if (defense != null) {
                return defense;
            }
        }
        var escape = water.step(player);
        if (escape != null) {
            return escape;
        }
        var eat = food.eat(player);
        if (eat != null) {
            return eat;
        }
        var discard = backpack.tidy(player);
        if (discard != null) {
            return discard;
        }
        var wear = supplies.wear(player);
        if (wear != null) {
            return wear;
        }
        if (!overworld) {
            return player.still();
        }
        if (portal.building()) {
            return portal.step(player);
        }
        var forage = supplies.forage(player);
        if (forage != null) {
            return forage;
        }
        if (player.count("minecraft:water_bucket") == 0) {
            var fill = bucket.fill(player);
            if (fill != null) {
                return fill;
            }
        }
        var equip = outfit.step(player);
        if (equip != null) {
            return equip;
        }
        if (player.count("minecraft:obsidian") < 10) {
            return player.count("minecraft:water_bucket") > 0 ? obsidian.step(player) : bucket.seek(player);
        }
        var ascend = pillar.surface(player);
        return ascend == null ? portal.step(player) : ascend;
    }
}
