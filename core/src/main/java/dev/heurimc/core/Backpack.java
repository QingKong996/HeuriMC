package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class Backpack {
    private static final Set<String> JUNK = Set.of(
            "minecraft:gravel", "minecraft:sandstone", "minecraft:dripstone_block",
            "minecraft:sulfur", "minecraft:cinnabar", "minecraft:raw_copper", "minecraft:copper_ingot",
            "minecraft:lapis_lazuli", "minecraft:redstone", "minecraft:emerald", "minecraft:amethyst_shard",
            "minecraft:leaf_litter", "minecraft:wildflowers", "minecraft:moss_block", "minecraft:moss_carpet",
            "minecraft:glow_lichen", "minecraft:pointed_dripstone", "minecraft:clay_ball",
            "minecraft:sand", "minecraft:red_sand", "minecraft:deepslate", "minecraft:stone",
            "minecraft:smooth_basalt", "minecraft:soul_sand", "minecraft:soul_soil", "minecraft:quartz",
            "minecraft:nether_brick", "minecraft:magma_cream", "minecraft:leather", "minecraft:crying_obsidian",
            "minecraft:fire_charge", "minecraft:nether_wart_block", "minecraft:weeping_vines",
            "minecraft:twisting_vines", "minecraft:crimson_roots", "minecraft:warped_roots",
            "minecraft:crimson_fungus", "minecraft:warped_fungus", "minecraft:nether_sprouts",
            "minecraft:rotten_flesh", "minecraft:spider_eye", "minecraft:bone", "minecraft:bone_meal",
            "minecraft:gunpowder", "minecraft:phantom_membrane", "minecraft:slime_ball",
            "minecraft:ink_sac", "minecraft:glow_ink_sac", "minecraft:snowball",
            "minecraft:rabbit_hide", "minecraft:rabbit_foot",
            "minecraft:sugar_cane", "minecraft:bamboo", "minecraft:cactus", "minecraft:vine",
            "minecraft:kelp", "minecraft:seagrass", "minecraft:lily_pad", "minecraft:dead_bush",
            "minecraft:bush", "minecraft:poppy", "minecraft:dandelion", "minecraft:cornflower",
            "minecraft:oxeye_daisy", "minecraft:azure_bluet", "minecraft:pink_petals",
            "minecraft:brown_mushroom", "minecraft:red_mushroom");
    private static final Set<String> FILLER_SPOIL = Set.of(
            "minecraft:granite", "minecraft:diorite", "minecraft:andesite", "minecraft:tuff",
            "minecraft:dirt", "minecraft:netherrack", "minecraft:basalt", "minecraft:calcite");
    private final Map<String, Integer> protectedItems = new HashMap<>();
    private int lastDrop = -100;
    private Pos discardedAt;
    private String discardedItem;

    void remember(Observation player) {
        for (var stack : player.inventory()) {
            protectedItems.merge(stack.item(), stack.count(), Integer::sum);
        }
        var cursor = player.menu().cursor();
        if (cursor != null) {
            protectedItems.merge(cursor.item(), cursor.count(), Integer::sum);
        }
    }

    static int occupied(Observation player) {
        int count = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36) {
                count++;
            }
        }
        return count;
    }

    Controls tidy(Observation player) {
        var menu = player.menu();
        if (!menu.kind().equals("inventory")) {
            return null;
        }
        var cursor = menu.cursor();
        if (cursor != null) {
            return recoverCursor(player, cursor);
        }

        int occupied = occupied(player);
        if (occupied < 32) {
            return null;
        }

        if (occupied >= 36 || occupied >= 35 && player.onGround()) {
            var merge = mergePartial(player);
            if (merge != null) {
                return merge;
            }
        }

        int cooldown = occupied >= 36 ? 4 : occupied >= 35 ? 24 : 80;
        if (player.tick() - lastDrop < cooldown || !player.onGround()) {
            return null;
        }

        boolean nearby = discardedAt != null && discardedAt.distance(player) < 1.6
                && Math.abs(discardedAt.y() - player.y()) < 1.6;
        if (nearby && player.tick() - lastDrop < 100) {
            return null;
        }
        Stack best = expendable(player, occupied, nearby && player.tick() - lastDrop < 180 ? discardedItem : null);
        if (best == null) {
            return null;
        }

        lastDrop = player.tick();
        discardedAt = Pos.feet(player);
        discardedItem = best.item();
        return Controls.look(player.yaw() + 180, 0)
                .click(menu.inventorySlot(best.slot()), 1, Input.THROW);
    }

    private Controls recoverCursor(Observation player, Stack cursor) {
        var stow = Crafting.stowCursor(player, -1);
        if (stow != null) {
            return stow;
        }
        int rock = player.count(Crafting::cobble);
        int blocks = player.count(Mining::filler);
        if (tier(player, cursor, true, 36, rock, blocks) > 0) {
            if (!player.onGround() || player.tick() - lastDrop < 2) {
                return null;
            }
            lastDrop = player.tick();
            return Controls.look(player.yaw() + 180, 0).click(-999, 0, Input.PICKUP);
        }
        Stack swap = expendable(player, 36, cursor.item());
        if (swap == null) {
            return null;
        }
        return player.still().click(player.menu().inventorySlot(swap.slot()), 0, Input.PICKUP);
    }

    private static Controls mergePartial(Observation player) {
        var inv = player.inventory();
        Stack smallest = null;
        for (int i = 0; i < inv.size(); i++) {
            var a = inv.get(i);
            if (a.slot() >= 36) {
                continue;
            }
            int limit = a.limit();
            if (limit <= 1 || a.count() >= limit) {
                continue;
            }
            for (int j = i + 1; j < inv.size(); j++) {
                var b = inv.get(j);
                if (b.slot() >= 36 || !a.item().equals(b.item()) || a.count() + b.count() > limit) {
                    continue;
                }
                var pick = a.count() <= b.count() ? a : b;
                if (smallest == null || pick.count() < smallest.count()) {
                    smallest = pick;
                }
            }
        }
        if (smallest == null) {
            return null;
        }
        return player.still().click(player.menu().inventorySlot(smallest.slot()), 0, Input.PICKUP);
    }

    private Stack expendable(Observation player, int occupied, String excludeItem) {
        int rock = player.count(Crafting::cobble);
        int blocks = player.count(Mining::filler);
        Stack best = null;
        int bestTier = Integer.MAX_VALUE;

        for (var stack : player.inventory()) {
            if (stack.slot() >= 36 || stack.item().equals(excludeItem)) {
                continue;
            }
            int priority = tier(player, stack, false, occupied, rock, blocks);
            if (priority > 0 && (best == null || priority < bestTier
                    || priority == bestTier && stack.count() < best.count())) {
                best = stack;
                bestTier = priority;
            }
        }
        return best;
    }

    private int tier(Observation player, Stack stack, boolean onCursor, int occupied, int rock, int blocks) {
        String item = stack.item();
        int remaining = onCursor ? player.count(item) : player.count(item) - stack.count();
        if (remaining < protectedItems.getOrDefault(item, 0)) {
            return 0;
        }

        if (item.equals("minecraft:gravel") && remaining == 0
                && (player.count("minecraft:flint_and_steel") == 0
                || player.count("minecraft:flint") < Supplies.arrowBatches(player))) {
            return 0;
        }

        if (item.equals("minecraft:rotten_flesh") && Food.portions(player) == 0) {
            return 0;
        }

        if (JUNK.contains(item)
                || item.endsWith("_sapling")
                || item.endsWith("_seeds")
                || item.endsWith("_wool")
                || item.endsWith("_carpet")
                || item.endsWith("_tulip")
                || item.equals("minecraft:egg")
                || obsolete(player, stack)) {
            return 1;
        }

        int fillerReserve = occupied >= 36 ? 32 : occupied >= 35 ? 64 : 128;
        int blocksAfter = onCursor || !Mining.filler(item) ? blocks : blocks - stack.count();
        if (Mining.filler(item) && blocksAfter < fillerReserve) {
            return 0;
        }

        if (FILLER_SPOIL.contains(item)) {
            return 2;
        }

        int cobbleReserve = occupied >= 36 ? 32 : occupied >= 35 ? 128 : 192;
        int rockAfter = onCursor || !Crafting.cobble(item) ? rock : rock - stack.count();
        if (Crafting.cobble(item) && rockAfter >= cobbleReserve) {
            return 3;
        }

        return 0;
    }

    private static boolean obsolete(Observation player, Stack stack) {
        return switch (stack.item()) {
            case "minecraft:wooden_pickaxe" -> player.inventory().stream()
                    .anyMatch(s -> s.slot() < 36
                            && (s.item().equals("minecraft:stone_pickaxe")
                            || s.item().equals("minecraft:iron_pickaxe")
                            || s.item().equals("minecraft:diamond_pickaxe"))
                            && s.durability() >= 24);
            case "minecraft:wooden_sword", "minecraft:stone_sword" -> player.count("minecraft:iron_sword") > 0
                    || player.count("minecraft:diamond_sword") > 0;
            default -> false;
        };
    }
}
