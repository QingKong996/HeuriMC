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
            "minecraft:bucket", "minecraft:water_bucket", "minecraft:wheat", HAY,
            "minecraft:coal", "minecraft:charcoal", "minecraft:stick", "minecraft:furnace",
            "minecraft:arrow", "minecraft:spectral_arrow", "minecraft:string", "minecraft:feather");
    private final Workshop shop;
    private final Navigator navigator = new Navigator();
    private final Map<Pos, Integer> skip = new HashMap<>();
    private Pos target;
    private int until;
    private int opened = -100;
    private int nextEquip;
    private int collecting;
    private int pickupUntil = -100;
    private Pos material;
    private int mineUntil;

    Supplies(Workshop shop) {
        this.shop = shop;
    }

    Controls chest(Observation player) {
        if (player.tick() - opened >= 90 || Backpack.occupied(player) >= 34) {
            return Crafting.close(player);
        }
        for (var stack : player.menu().contents()) {
            String item = stack.item();
            int worn = slot(item);
            boolean missing = worn >= 0 && !occupied(player, worn) && player.count(i -> slot(i) == worn) == 0;
            boolean tool = item.endsWith("_sword") || item.endsWith("_pickaxe") || item.equals("minecraft:bow");
            if (USEFUL.contains(item) || Food.edible(item) || missing || tool && player.count(item) == 0) {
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

    static int arrowBatches(Observation player) {
        return Math.max(0, Math.ceilDiv(48 - player.count(DragonFight::arrow), 4));
    }

    private static boolean wanted(Observation player, String item) {
        return switch (item) {
            case "minecraft:bow" -> player.count(item) == 0;
            case "minecraft:arrow", "minecraft:spectral_arrow" -> arrowBatches(player) > 0;
            case "minecraft:string" -> player.count("minecraft:bow") == 0 && player.count(item) < 3;
            case "minecraft:feather", "minecraft:flint" -> player.count(item) < arrowBatches(player);
            case "minecraft:gravel" -> player.count(item) == 0 && player.count("minecraft:flint") < arrowBatches(player);
            case "minecraft:coal", "minecraft:charcoal" -> player.count(item) < 8;
            case "minecraft:raw_gold" -> !occupied(player, 36) && player.count(item) < 4;
            case "minecraft:raw_iron" -> player.equipped("minecraft:iron_chestplate") && player.count(item) < 13;
            case HAY, "minecraft:wheat" -> Food.ready(player) < Food.TRIP_POINTS;
            default -> Food.edible(item) && Food.ready(player) < Food.TRIP_POINTS;
        };
    }

    Controls pickup(Observation player) {
        int now = player.tick();
        if (player.inWater() || now >= collecting && now >= pickupUntil && now < pickupUntil + 100) {
            return null;
        }
        Observation.SeenEntity best = null;
        double nearest = 7;
        for (var entity : player.view().entities()) {
            String item = entity.item();
            if (item == null || Math.abs(entity.hitY() - player.y()) > 1.4
                    || entity.distance(player) >= 4.5 && !Food.edible(item)
                    || entity.distance(player) >= nearest || !wanted(player, item)
                    || Backpack.occupied(player) >= 34 && player.count(item) == 0) {
                continue;
            }
            float yaw = entity.aim(player).yaw();
            if (!Explore.unsafe(player, yaw) && (!player.dimension().equals("minecraft:the_nether")
                    || Explore.support(player, yaw))) {
                best = entity;
                nearest = entity.distance(player);
            }
        }
        if (best == null) {
            return null;
        }
        if (now >= pickupUntil) {
            pickupUntil = now + 40;
        }
        double distance = Math.hypot(best.hitX() - player.x(), best.hitZ() - player.z());
        return best.aim(player).move(distance > 0.4, Explore.jump(player));
    }

    Controls forage(Observation player) {
        int now = player.tick();
        if (now - opened < 6) {
            return player.still();
        }
        if (Backpack.occupied(player) >= 35) {
            return null;
        }
        boolean hungry = Food.ready(player) < Food.TRIP_POINTS;
        int wheat = player.count("minecraft:wheat");
        if (hungry && wheat >= 3) {
            if (shop.hasTable(player)) {
                return shop.craft(player, Crafting.Recipe.BREAD);
            }
            if (player.count(Crafting::planks) >= 4) {
                return shop.craft(player, Crafting.Recipe.TABLE);
            }
        }
        if (hungry && wheat < 3 && player.count(HAY) > 0) {
            return shop.craft(player, Crafting.Recipe.WHEAT);
        }
        if (target != null && (now >= until || target.distance(player) > 48)) {
            skip.put(target, now + 240);
            target = null;
        }
        if (target == null) {
            double best = 44;
            skip.values().removeIf(end -> end <= now);
            for (var face : player.view().blocks()) {
                boolean food = HAY.equals(face.block()) || face.block().equals("minecraft:melon");
                if (!CHEST.equals(face.block()) && !(hungry && food)) {
                    continue;
                }
                Pos pos = Pos.of(face);
                double distance = Math.hypot(pos.distance(player), pos.y() - player.y());
                if (distance < best && !skip.containsKey(pos)) {
                    best = distance;
                    target = pos;
                    until = now + 165 + (int) (distance * 14);
                }
            }
        }
        if (target == null) {
            return materials(player);
        }
        var hit = player.view().crosshair();
        if (target.matches(hit)) {
            if (CHEST.equals(hit.block())) {
                skip.put(target, now + 36000);
                target = null;
                opened = now;
                return player.still().interact();
            }
            if (HAY.equals(hit.block()) || hit.block().equals("minecraft:melon")) {
                collecting = now + 30;
                return Mining.breakBlock(player);
            }
        }
        if (target.distance(player) > 3.4) {
            return navigator.toward(player, target.x() + 0.5, target.z() + 0.5, 2.5);
        }
        var aim = target.aim(player);
        if (Mining.aligned(player, aim)) {
            skip.put(target, now + 160);
            target = null;
        }
        return aim;
    }

    private Controls materials(Observation player) {
        int ready = Food.ready(player);
        if (player.inWater() || !player.onGround() || Backpack.occupied(player) >= 34) {
            return null;
        }
        boolean fuel = player.count("minecraft:coal") < 5 && Mining.pick(player) != null
                && player.count("minecraft:diamond_pickaxe") == 0;
        var sword = ready >= 15 && wanted(player, "minecraft:string")
                ? player.find(item -> item.endsWith("_sword")) : null;
        boolean gravel = ready >= 15 && player.count("minecraft:feather") > 0 && wanted(player, "minecraft:gravel");
        boolean extras = player.y() < 34 && player.equipped("minecraft:iron_chestplate")
                && player.count("minecraft:obsidian") == 0 && player.count("minecraft:water_bucket") > 0;
        boolean iron = extras && player.count("minecraft:raw_iron") + player.count("minecraft:iron_ingot") < 13;
        boolean gold = extras && !occupied(player, 36)
                && player.count("minecraft:raw_gold") + player.count("minecraft:gold_ingot") < 4
                && player.inventory().stream().anyMatch(s -> s.durability() > 9
                && (s.item().equals("minecraft:iron_pickaxe") || s.item().equals("minecraft:diamond_pickaxe")));
        if (material != null && (player.tick() > mineUntil || material.distance(player) > 4)) {
            skip.put(material, player.tick() + 240);
            material = null;
        }
        if (sword == null && !gravel && !fuel && !iron && !gold) {
            material = null;
            return null;
        }
        var hit = player.view().crosshair();
        for (var face : player.view().blocks()) {
            String block = face.block();
            boolean web = block.equals("minecraft:cobweb") && sword != null;
            boolean metal = iron && block.endsWith("iron_ore") || gold && block.endsWith("gold_ore");
            if (!web && !metal && !(gravel && block.equals("minecraft:gravel"))
                    && !(fuel && block.endsWith("coal_ore"))) {
                continue;
            }
            Pos pos = Pos.of(face);
            if (material != null && !material.equals(pos) || skip.containsKey(pos) || pos.y() < Math.floor(player.y())
                    || Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY()) > 3.5
                    || metal && (pos.distance(player) > 2.7 || exposed(player, pos))) {
                continue;
            }
            if (material == null) {
                material = pos;
                mineUntil = player.tick() + 85;
            }
            if (pos.matches(hit) && block.equals(hit.block())) {
                collecting = player.tick() + 30;
                if (web) {
                    var equip = Mining.equip(player, sword);
                    return equip != null ? equip : player.still().mine();
                }
                return Mining.breakBlock(player);
            }
            var aim = pos.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            break;
        }
        if (material != null) {
            skip.put(material, player.tick() + 160);
            material = null;
        }
        return null;
    }

    private static boolean exposed(Observation player, Pos ore) {
        for (var face : player.view().blocks()) {
            if (Mining.liquid(face.block()) && face.y() >= ore.y()
                    && Math.abs(face.x() - ore.x()) + Math.abs(face.z() - ore.z()) <= 1) {
                return true;
            }
        }
        return false;
    }
}
