package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class Supplies {
    private static final String HAY = "minecraft:hay_block";
    private static final String CHEST = "minecraft:chest";
    private static final Set<String> USEFUL = Set.of("minecraft:iron_ingot", "minecraft:diamond",
            "minecraft:obsidian", "minecraft:gold_ingot", "minecraft:gold_nugget", "minecraft:golden_apple",
            "minecraft:flint", "minecraft:flint_and_steel", "minecraft:ender_pearl", "minecraft:ender_eye",
            "minecraft:bucket", "minecraft:water_bucket", "minecraft:shield", "minecraft:wheat",
            "minecraft:bow", "minecraft:arrow", "minecraft:string", "minecraft:feather");
    private final Workshop shop;
    private final Navigator navigator = new Navigator();
    private final Map<Pos, Integer> skip = new HashMap<>();
    private Pos target;
    private int until;
    private int opened = -100;
    private int nextEquip;
    private int collecting;

    Supplies(Workshop shop) {
        this.shop = shop;
    }

    Controls chest(Observation player) {
        if (player.tick() - opened >= 90 || player.inventory().size() >= 34) {
            return Crafting.close(player);
        }
        for (var stack : player.menu().contents()) {
            String item = stack.item();
            if (USEFUL.contains(item) || Food.edible(item) || slot(item) >= 0
                    || item.endsWith("_sword") || item.endsWith("_pickaxe")) {
                return player.still().click(stack.slot(), 0, Controls.Input.QUICK_MOVE);
            }
        }
        return Crafting.close(player);
    }

    Controls wear(Observation player) {
        if (player.tick() < nextEquip) {
            return null;
        }
        for (var stack : player.inventory()) {
            int slot = slot(stack.item());
            if (stack.slot() >= 36 || slot < 0 || occupied(player, slot)) {
                continue;
            }
            nextEquip = player.tick() + 8;
            return player.still().click(player.menu().inventorySlot(stack.slot()), 0, Controls.Input.QUICK_MOVE);
        }
        return null;
    }

    private static boolean occupied(Observation player, int slot) {
        for (var stack : player.inventory()) {
            if (stack.slot() == slot) {
                return true;
            }
        }
        return false;
    }

    private static int slot(String item) {
        if (item.endsWith("_boots")) {
            return 36;
        }
        if (item.endsWith("_leggings")) {
            return 37;
        }
        if (item.endsWith("_chestplate")) {
            return 38;
        }
        if (item.endsWith("_helmet")) {
            return 39;
        }
        return item.equals("minecraft:shield") ? 40 : -1;
    }

    Controls forage(Observation player) {
        if (player.tick() - opened < 6) {
            return player.still();
        }
        if (player.count(HAY) > 0) {
            return shop.craft(player, Crafting.Recipe.WHEAT);
        }
        if (player.count("minecraft:wheat") >= 3 && shop.hasTable(player)) {
            return shop.craft(player, Crafting.Recipe.BREAD);
        }
        if (player.tick() < collecting) {
            for (var entity : player.view().entities()) {
                if (HAY.equals(entity.item()) && entity.distance(player) < 4) {
                    return entity.aim(player).move(true, Explore.jump(player)).sneaking();
                }
            }
        }
        if (target != null && (player.tick() >= until || target.distance(player) > 14)) {
            skip.put(target, player.tick() + 240);
            target = null;
        }
        if (target == null) {
            double best = 11;
            boolean hungry = Food.portions(player) < 18;
            skip.values().removeIf(end -> end <= player.tick());
            for (var face : player.view().blocks()) {
                if (!CHEST.equals(face.block()) && !(hungry && HAY.equals(face.block()))) {
                    continue;
                }
                Pos pos = Pos.of(face);
                double distance = Math.hypot(pos.distance(player), pos.y() - player.y());
                if (distance < best && !skip.containsKey(pos)) {
                    best = distance;
                    target = pos;
                    until = player.tick() + 230;
                }
            }
        }
        if (target == null) {
            return null;
        }
        var hit = player.view().crosshair();
        if (target.matches(hit)) {
            if (CHEST.equals(hit.block())) {
                skip.put(target, player.tick() + 36000);
                target = null;
                opened = player.tick();
                return player.still().interact();
            }
            if (HAY.equals(hit.block())) {
                collecting = player.tick() + 30;
                return player.still().mine();
            }
        }
        if (target.distance(player) > 3.4) {
            return navigator.toward(player, target.x() + 0.5, target.z() + 0.5, 2.5);
        }
        var aim = target.aim(player);
        if (Mining.aligned(player, aim)) {
            skip.put(target, player.tick() + 160);
            target = null;
        }
        return aim;
    }
}
