package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

final class NetherKit {
    private static final String IRON = "minecraft:iron_ingot";
    private static final String SHIELD = "minecraft:shield";
    private static final String STICK = "minecraft:stick";

    private NetherKit() {}

    // The caller owns the workbench, including its timeout and retrieval.
    static Recipe recipe(Observation player, boolean table) {
        boolean nether = player.dimension().equals("minecraft:the_nether");
        if (!player.onGround() || player.inWater() || player.inLava() || player.burning()
                || player.health() < 14 || player.food() < 10 || !player.menu().kind().equals("inventory")
                || player.menu().cursor() != null || Backpack.occupied(player) > 34) {
            return null;
        }
        int stone = player.count(Crafting::cobble);
        int iron = player.count(IRON);
        int picks = Mining.pickUses(player);
        int swords = swordUses(player);
        int wood = player.count(Crafting::planks) + 4 * GatherWood.logs(player) - (table ? 0 : 4);
        int sticks = player.count(STICK);
        boolean spareShield = player.count(SHIELD) > 0;
        boolean shield = player.equipped(SHIELD);

        Recipe target = null;
        if (!shield && !spareShield && iron > 0 && wood >= 6) {
            target = Recipe.SHIELD;
        } else if (picks <= 96 && (stone >= 3 || iron >= (spareShield ? 3 : 4))) {
            target = stone >= 3 ? Recipe.STONE_PICK : Recipe.IRON_PICK;
        } else if (swords <= 80 && player.count("minecraft:diamond") >= 2) {
            target = Recipe.DIAMOND_SWORD;
        } else if (swords <= 80 && iron >= 2 && (spareShield || iron > 2 || swords <= 20
                || player.inventory().stream().anyMatch(s -> s.slot() == 40 && s.durability() >= 160))) {
            target = Recipe.IRON_SWORD;
        } else if (swords <= 60 && stone >= 2 && player.count("minecraft:iron_sword") == 0
                && player.count("minecraft:diamond_sword") == 0) {
            // Backpack discards a stone sword while a better sword is still in the inventory.
            target = Recipe.STONE_SWORD;
        } else if (shield && !spareShield && iron > 0 && wood >= (sticks >= 4 ? 6 : 8)) {
            target = Recipe.SHIELD;
        } else if (!nether && stone >= 5 && player.inventory().stream()
                .filter(s -> s.slot() < 36 && s.item().endsWith("_pickaxe") && s.durability() > 30).count() < 2) {
            target = Recipe.STONE_PICK;
        } else if (player.count("minecraft:bow") == 0 && player.count("minecraft:string") >= 3) {
            target = Recipe.BOW;
        } else if (Supplies.arrowBatches(player) > 0 && player.count("minecraft:flint") > 0
                && player.count("minecraft:feather") > 0 && (sticks > 3 || wood >= 4)) {
            target = Recipe.ARROWS;
        } else if (!nether && sticks < 8 && wood >= 8) {
            target = Recipe.STICKS;
        }
        if (target == null || Combat.immediateThreat(player) || nether && exposed(player)) {
            return null;
        }
        int neededSticks = switch (target) {
            case STONE_PICK, IRON_PICK -> 2;
            case BOW -> 3;
            case SHIELD, STICKS -> 0;
            default -> 1;
        };
        if (sticks < neededSticks) {
            target = Recipe.STICKS;
        }
        int boards = target == Recipe.SHIELD ? 6 : target == Recipe.STICKS ? 2 : 0;
        if (wood < boards) {
            return null;
        }
        if (nether && target.needsTable() && (!table || player.count("minecraft:crafting_table") > 0)
                && Pos.feet(player).distance(player) > 0.5) {
            return null;
        }
        if (target.needsTable() && !table) {
            target = Recipe.TABLE;
        }
        if (!Crafting.hasIngredients(player, target)) {
            return GatherWood.logs(player) > 0 ? Recipe.PLANKS : null;
        }
        return target;
    }

    private static boolean exposed(Observation player) {
        for (var entity : player.view().entities()) {
            if (entity.type().endsWith("fireball") || entity.type().equals("minecraft:blaze")
                    || entity.type().equals("minecraft:ghast") || entity.type().equals("minecraft:enderman")
                    && entity.distance(player) < 12) {
                return true;
            }
        }
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:nether_portal")
                    || (face.block().equals("minecraft:lava") || face.block().endsWith("fire"))
                    && Math.abs(face.y() - player.y()) < 3 && Pos.of(face).distance(player) < 3) {
                return true;
            }
        }
        return false;
    }

    private static int swordUses(Observation player) {
        int uses = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && stack.item().endsWith("_sword")) {
                uses += stack.durability();
            }
        }
        return uses;
    }
}
