package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.Stack;

import java.util.Set;

final class Food {
    static final int MINE_POINTS = 70;
    static final int TRIP_POINTS = 120;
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
        return points(player, true) / 5;
    }

    static int ready(Observation player) {
        return points(player, false);
    }

    private static int points(Observation player, boolean includeRaw) {
        int total = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() >= 36) {
                continue;
            }
            String item = stack.item();
            if (READY.contains(item) || includeRaw && raw(item)) {
                total += stack.count() * value(item);
            }
        }
        return total;
    }

    static int value(String item) {
        return switch (item) {
            case "minecraft:beef", "minecraft:porkchop",
                 "minecraft:cooked_beef", "minecraft:cooked_porkchop" -> 8;
            case "minecraft:mutton", "minecraft:chicken", "minecraft:salmon",
                 "minecraft:cooked_mutton", "minecraft:cooked_chicken",
                 "minecraft:cooked_salmon", "minecraft:golden_carrot" -> 6;
            case "minecraft:apple", "minecraft:golden_apple" -> 4;
            case "minecraft:carrot" -> 3;
            case "minecraft:melon_slice" -> 2;
            default -> 5;
        };
    }

    static boolean edible(String item) {
        return READY.contains(item) || raw(item);
    }

    Controls eat(Observation player) {
        if (player.food() > initialFood || player.tick() > eating) {
            eating = 0;
        }
        if (player.food() >= 20 || player.inWater() && player.air() < 270
                || eating == 0 && player.food() > (player.health() < 18 ? 19 : 14)) {
            return null;
        }
        Stack food = player.find(item -> READY.contains(item) && !item.equals("minecraft:golden_apple"));
        if (food == null) {
            food = player.find("minecraft:golden_apple"::equals);
        }
        if (food == null && (player.food() <= 12 || player.health() < 16)) {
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
        return hunt(player, 18, false);
    }

    Controls hunt(Observation player, double range, boolean chickensOnly) {
        if (player.inWater() || player.tick() < avoidUntil) {
            return null;
        }
        SeenEntity prey = null;
        double nearest = range;
        for (var entity : player.view().entities()) {
            if (GAME.contains(entity.type()) && entity.distance(player) < nearest
                    && (!chickensOnly || entity.type().equals("minecraft:chicken"))
                    && !Explore.unsafe(player, entity.aim(player).yaw())) {
                prey = entity;
                nearest = prey.distance(player);
            }
        }
        if (prey != null) {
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
