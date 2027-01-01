package dev.heurimc.core;

import dev.heurimc.core.Controls.Input;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class Backpack {
    private static final Set<String> JUNK = Set.of(
            "minecraft:gravel", "minecraft:sandstone", "minecraft:red_sandstone", "minecraft:dripstone_block",
            "minecraft:sulfur", "minecraft:cinnabar", "minecraft:raw_copper", "minecraft:copper_ingot",
            "minecraft:lapis_lazuli", "minecraft:redstone", "minecraft:emerald", "minecraft:amethyst_shard",
            "minecraft:amethyst_block", "minecraft:budding_amethyst", "minecraft:amethyst_cluster",
            "minecraft:leaf_litter", "minecraft:wildflowers", "minecraft:moss_block", "minecraft:moss_carpet",
            "minecraft:glow_lichen", "minecraft:pointed_dripstone", "minecraft:clay_ball", "minecraft:clay",
            "minecraft:sand", "minecraft:red_sand", "minecraft:deepslate", "minecraft:stone",
            "minecraft:smooth_basalt", "minecraft:soul_sand", "minecraft:soul_soil", "minecraft:quartz",
            "minecraft:nether_brick", "minecraft:magma_cream", "minecraft:leather", "minecraft:crying_obsidian",
            "minecraft:fire_charge", "minecraft:weeping_vines",
            "minecraft:twisting_vines", "minecraft:crimson_roots", "minecraft:warped_roots",
            "minecraft:crimson_fungus", "minecraft:warped_fungus", "minecraft:nether_sprouts",
            "minecraft:rotten_flesh", "minecraft:spider_eye", "minecraft:bone", "minecraft:bone_meal",
            "minecraft:bone_block", "minecraft:gunpowder", "minecraft:phantom_membrane", "minecraft:slime_ball",
            "minecraft:ink_sac", "minecraft:glow_ink_sac", "minecraft:snowball", "minecraft:snow",
            "minecraft:snow_block", "minecraft:ice", "minecraft:packed_ice", "minecraft:blue_ice",
            "minecraft:rabbit_hide", "minecraft:rabbit_foot",
            "minecraft:rail", "minecraft:minecart", "minecraft:cobweb", "minecraft:torch",
            "minecraft:chain", "minecraft:name_tag", "minecraft:saddle", "minecraft:paper",
            "minecraft:book", "minecraft:bowl", "minecraft:glass_bottle", "minecraft:brick",
            "minecraft:flower_pot", "minecraft:painting",
            "minecraft:azalea", "minecraft:flowering_azalea", "minecraft:big_dripleaf", "minecraft:small_dripleaf",
            "minecraft:spore_blossom", "minecraft:hanging_roots", "minecraft:mangrove_roots",
            "minecraft:muddy_mangrove_roots", "minecraft:coarse_dirt", "minecraft:rooted_dirt",
            "minecraft:podzol", "minecraft:mud", "minecraft:terracotta",
            "minecraft:sculk", "minecraft:sculk_vein", "minecraft:echo_shard",
            "minecraft:prismarine_shard", "minecraft:prismarine_crystals", "minecraft:nautilus_shell",
            "minecraft:sugar_cane", "minecraft:bamboo", "minecraft:cactus", "minecraft:vine",
            "minecraft:kelp", "minecraft:seagrass", "minecraft:lily_pad", "minecraft:dead_bush",
            "minecraft:bush", "minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern",
            "minecraft:large_fern", "minecraft:short_dry_grass", "minecraft:tall_dry_grass",
            "minecraft:firefly_bush", "minecraft:poppy", "minecraft:dandelion", "minecraft:cornflower",
            "minecraft:oxeye_daisy", "minecraft:azure_bluet", "minecraft:pink_petals", "minecraft:allium",
            "minecraft:blue_orchid", "minecraft:lily_of_the_valley", "minecraft:sunflower", "minecraft:lilac",
            "minecraft:rose_bush", "minecraft:peony", "minecraft:wither_rose", "minecraft:cactus_flower",
            "minecraft:brown_mushroom", "minecraft:red_mushroom", "minecraft:poisonous_potato");
    private static final Set<String> FILLER_SPOIL = Set.of(
            "minecraft:granite", "minecraft:diorite", "minecraft:andesite", "minecraft:tuff",
            "minecraft:dirt", "minecraft:netherrack", "minecraft:basalt", "minecraft:calcite");
    private final Map<String, Integer> protectedItems = new HashMap<>();
    private final Map<String, Integer> recentDrops = new HashMap<>();
    private int lastDrop = -100;
    private Pos discardedAt;
    private int sameSpotDrops;

    void remember(Observation player) {
        protectedItems.clear();
        recentDrops.clear();
        lastDrop = -100;
        discardedAt = null;
        sameSpotDrops = 0;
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
            return recoverCursor(player, cursor, false);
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

        return dropExpendable(player, occupied, false);
    }

    Controls makeRoom(Observation player, Workshop shop) {
        var menu = player.menu();
        if (!menu.kind().equals("inventory")) {
            return null;
        }
        var cursor = menu.cursor();
        if (cursor != null) {
            return recoverCursor(player, cursor, true);
        }

        int occupied = occupied(player);
        if (occupied < 36) {
            return null;
        }

        var merge = mergePartial(player);
        if (merge != null) {
            return merge;
        }

        var compress = compressLogs(player, shop);
        if (compress != null) {
            return compress;
        }

        return dropExpendable(player, occupied, true);
    }

    private Controls compressLogs(Observation player, Workshop shop) {
        if (shop == null || player.inWater() && player.air() < 240) {
            return null;
        }
        Stack log = Crafting.planLog(player);
        if (log == null || !unprotected(player, log, false) || !Crafting.canCompressLog(player, log)) {
            return null;
        }
        var craft = shop.craft(player, Crafting.Recipe.PLANKS);
        return craft != null && craft.click() != null ? craft : null;
    }

    private Controls dropExpendable(Observation player, int occupied, boolean urgent) {
        int cooldown = occupied >= 36 ? 4 : urgent ? 8 : occupied >= 35 ? 24 : 80;
        if (player.tick() - lastDrop < cooldown || !player.onGround() || player.inWater()) {
            return null;
        }

        recentDrops.values().removeIf(until -> until <= player.tick());
        boolean sameSpot = atDropSpot(player) && player.tick() - lastDrop < 180;
        boolean burst = occupied >= 36 && sameSpotDrops < 6;
        if (sameSpot && !burst && (!urgent && player.tick() - lastDrop < 100
                || urgent && sameSpotDrops >= 2 && player.tick() - lastDrop < 160)) {
            return null;
        }

        Stack best = expendable(player, occupied, null, urgent, false);
        if (best == null && burst) {
            best = expendable(player, occupied, null, urgent, true);
        }
        if (best == null) {
            return null;
        }

        recordDrop(player, best.item());
        return Controls.look(player.yaw() + 180, 0)
                .click(player.menu().inventorySlot(best.slot()), 1, Input.THROW);
    }

    private Controls recoverCursor(Observation player, Stack cursor, boolean urgent) {
        var stow = Crafting.stowCursor(player, -1);
        if (stow != null) {
            return stow;
        }
        int rock = player.count(Crafting::cobble);
        int blocks = player.count(Mining::filler);
        if (tier(player, cursor, true, 36, rock, blocks, urgent) > 0) {
            if (!player.onGround() || player.tick() - lastDrop < 2) {
                return null;
            }
            recordDrop(player, cursor.item());
            return Controls.look(player.yaw() + 180, 0).click(-999, 0, Input.PICKUP);
        }
        Stack swap = expendable(player, 36, cursor.item(), urgent, false);
        if (swap == null) {
            swap = expendable(player, 36, cursor.item(), urgent, true);
        }
        if (swap == null) {
            return null;
        }
        return player.still().click(player.menu().inventorySlot(swap.slot()), 0, Input.PICKUP);
    }

    private void recordDrop(Observation player, String item) {
        // A routine discard at the end of its cooldown starts a fresh pair of attempts.
        boolean sameSpot = atDropSpot(player) && player.tick() - lastDrop < 100;
        lastDrop = player.tick();
        discardedAt = Pos.feet(player);
        sameSpotDrops = sameSpot ? sameSpotDrops + 1 : 1;
        // Two loose stacks can refill the same slot on alternating 100-tick discard attempts.
        recentDrops.put(item, player.tick() + 320);
    }

    private boolean atDropSpot(Observation player) {
        return discardedAt != null && discardedAt.distance(player) < 2.5
                && Math.abs(discardedAt.y() - player.y()) < 2.0;
    }

    private static boolean nearbyGroundItem(Observation player, String item) {
        for (var entity : player.view().entities()) {
            if (!item.equals(entity.item())) {
                continue;
            }
            double horiz = Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z());
            double dy = entity.hitY() - player.y();
            if (horiz < 1.65 && dy > -0.8 && dy < 2.4) {
                return true;
            }
        }
        return false;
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

    private Stack expendable(Observation player, int occupied, String excludeItem,
                             boolean urgent, boolean ignoreRecent) {
        int rock = player.count(Crafting::cobble);
        int blocks = player.count(Mining::filler);
        boolean sameSpot = !ignoreRecent && atDropSpot(player);
        Stack best = null;
        int bestTier = Integer.MAX_VALUE;

        for (var stack : player.inventory()) {
            String item = stack.item();
            if (stack.slot() >= 36 || item.equals(excludeItem)) {
                continue;
            }
            if (!ignoreRecent && (sameSpot && recentDrops.getOrDefault(item, -1) > player.tick()
                    || nearbyGroundItem(player, item))) {
                continue;
            }
            int priority = tier(player, stack, false, occupied, rock, blocks, urgent);
            if (priority > 0 && (best == null || priority < bestTier
                    || priority == bestTier && stack.count() < best.count())) {
                best = stack;
                bestTier = priority;
            }
        }
        return best;
    }

    private boolean unprotected(Observation player, Stack stack, boolean onCursor) {
        int remaining = onCursor ? player.count(stack.item()) : player.count(stack.item()) - stack.count();
        return remaining >= protectedItems.getOrDefault(stack.item(), 0);
    }

    private int tier(Observation player, Stack stack, boolean onCursor,
                     int occupied, int rock, int blocks, boolean urgent) {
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

        if (item.equals("minecraft:rotten_flesh") && (Food.portions(player) == 0
                || remaining == 0 && player.health() <= 12 && Food.ready(player) == 0)) {
            return 0;
        }
        if (item.equals("minecraft:kelp") && remaining == 0 && player.food() < 18
                && Food.portions(player) == 0 && (player.count("minecraft:furnace") > 0
                || player.count("minecraft:crafting_table") > 0 && player.count(Crafting::cobble) >= 8)
                && Smelting.capacity(player) > 0) {
            return 0;
        }

        if (junk(item) || obsolete(player, stack)) {
            return 1;
        }

        int fillerReserve = urgent ? 16 : occupied >= 36 ? 32 : occupied >= 35 ? 64 : 128;
        int blocksAfter = onCursor || !Mining.filler(item) ? blocks : blocks - stack.count();
        if (Mining.filler(item) && blocksAfter < fillerReserve) {
            return 0;
        }

        if (FILLER_SPOIL.contains(item) || Mining.wartBlock(item)) {
            return 2;
        }

        int cobbleReserve = urgent ? 16 : occupied >= 36 ? 32 : occupied >= 35 ? 128 : 192;
        int rockAfter = onCursor || !Crafting.cobble(item) ? rock : rock - stack.count();
        if (Crafting.cobble(item) && rockAfter >= cobbleReserve) {
            return 3;
        }

        if (!urgent || Mining.filler(item)) {
            return 0;
        }

        if (item.equals("minecraft:crafting_table") || item.equals("minecraft:furnace")) {
            return remaining >= 1 ? 4 : 0;
        }

        if (item.equals("minecraft:coal") || item.equals("minecraft:charcoal")) {
            int fuel = player.count("minecraft:coal") + player.count("minecraft:charcoal");
            int fuelAfter = onCursor ? fuel : fuel - stack.count();
            return fuelAfter >= 32 ? 5 : 0;
        }

        if (Crafting.planks(item)) {
            int planksAfter = onCursor ? player.count(Crafting::planks)
                    : player.count(Crafting::planks) - stack.count();
            return planksAfter >= 16 ? 5 : 0;
        }

        if (GatherWood.log(item)) {
            int planks = player.count(Crafting::planks);
            int logsAfter = onCursor ? GatherWood.logs(player) : GatherWood.logs(player) - stack.count();
            return planks >= 8 && planks + logsAfter * 4 >= 24 ? 5 : 0;
        }

        if (item.equals("minecraft:stick")) {
            return remaining >= 8 ? 5 : 0;
        }

        return switch (item) {
            case "minecraft:lantern", "minecraft:soul_lantern", "minecraft:glowstone_dust",
                    "minecraft:glowstone", "minecraft:shroomlight" -> 4;
            default -> 0;
        };
    }

    private static boolean junk(String item) {
        return JUNK.contains(item)
                || item.endsWith("_sapling")
                || item.endsWith("_seeds")
                || item.endsWith("_wool")
                || item.endsWith("_carpet")
                || item.endsWith("_tulip")
                || item.endsWith("_rail")
                || item.endsWith("_leaves")
                || item.endsWith("_terracotta")
                || item.endsWith("_fence")
                || item.endsWith("_slab")
                || item.endsWith("_stairs")
                || item.endsWith("_trapdoor")
                || item.endsWith("_door")
                || item.endsWith("_button")
                || item.endsWith("_pressure_plate")
                || item.endsWith("_sign")
                || item.endsWith("_amethyst_bud")
                || item.endsWith("_banner")
                || item.endsWith("_dye")
                || item.endsWith("_bars")
                || item.endsWith("_coral")
                || item.endsWith("_coral_fan")
                || item.endsWith("_coral_block")
                || item.startsWith("minecraft:music_disc_")
                || item.equals("minecraft:egg");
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
