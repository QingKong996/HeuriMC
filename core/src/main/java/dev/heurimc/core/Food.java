package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.Stack;

import java.util.Set;

final class Food {
    private static final Set<String> GAME = Set.of("minecraft:cow", "minecraft:pig", "minecraft:sheep",
            "minecraft:chicken", "minecraft:mooshroom");
    private static final Set<String> RAW = Set.of("minecraft:beef", "minecraft:porkchop", "minecraft:mutton",
            "minecraft:chicken", "minecraft:rabbit", "minecraft:salmon", "minecraft:cod");
    private static final Set<String> READY = Set.of("minecraft:cooked_beef", "minecraft:cooked_porkchop",
            "minecraft:cooked_mutton", "minecraft:cooked_chicken", "minecraft:cooked_rabbit",
            "minecraft:cooked_salmon", "minecraft:cooked_cod", "minecraft:bread", "minecraft:apple",
            "minecraft:baked_potato", "minecraft:golden_carrot", "minecraft:carrot", "minecraft:melon_slice",
            "minecraft:golden_apple");
    private final Combat combat;
    private int eating;
    private int initialFood;
    private int pursuit;
    private int collectUntil;
    private int avoidUntil;

    Food(Combat combat) {
        this.combat = combat;
    }

    static boolean raw(String item) {
        return RAW.contains(item);
    }

    static int portions(Observation player) {
        return player.count(Food::edible);
    }

    static boolean edible(String item) {
        return READY.contains(item) || raw(item);
    }

    Controls eat(Observation player) {
        if (player.food() > initialFood || player.tick() > eating) {
            eating = 0;
        }
        if (player.food() >= 20 || player.inWater() && player.air() < 270
                || eating == 0 && player.food() > (player.health() < 18 ? 17 : 14)) {
            return null;
        }
        Stack food = player.find(READY::contains);
        if (food == null && (player.food() <= 10 || player.health() < 12)) {
            food = player.find(item -> raw(item) && !item.equals("minecraft:chicken"));
        }
        if (food == null && player.food() <= 6) {
            food = player.find(item -> item.equals("minecraft:rotten_flesh") || item.equals("minecraft:chicken"));
        }
        if (food == null) {
            eating = 0;
            return null;
        }
        if (food.slot() != player.selectedSlot()) {
            return Crafting.equip(player, food.slot());
        }
        if (eating == 0) {
            initialFood = player.food();
            eating = player.tick() + 45;
        }
        return Controls.look(player.yaw(), -65).move(false, player.inWater()).interact();
    }

    Controls hunt(Observation player) {
        if (player.inWater() || player.tick() < avoidUntil) {
            return null;
        }
        SeenEntity prey = null;
        double nearest = 18;
        for (var entity : player.view().entities()) {
            if (entity.item() != null && raw(entity.item()) && entity.distance(player) < 6) {
                if (++pursuit > 120) {
                    return abandon(player);
                }
                var aim = entity.aim(player);
                if (!Explore.unsafe(player, aim.yaw())) {
                    double distance = Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z());
                    return aim.move(distance > 0.4, Explore.jump(player));
                }
            }
            if (GAME.contains(entity.type()) && entity.distance(player) < nearest) {
                prey = entity;
                nearest = prey.distance(player);
            }
        }
        if (prey != null && !Explore.unsafe(player, prey.aim(player).yaw())) {
            if (++pursuit > 175) {
                return abandon(player);
            }
            if (nearest < 3) {
                collectUntil = player.tick() + 24;
            }
            return combat.strike(player, prey);
        }
        if (player.tick() < collectUntil) {
            return Controls.look(player.yaw() + 20, 40).move(!Explore.unsafe(player, player.yaw()), false);
        }
        pursuit = 0;
        return null;
    }

    private Controls abandon(Observation player) {
        pursuit = 0;
        avoidUntil = player.tick() + 160;
        return null;
    }
}
