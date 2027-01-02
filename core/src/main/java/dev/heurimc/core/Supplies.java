package dev.heurimc.core;

import java.util.HashMap;
import java.util.HashSet;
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
    private final Map<Pos, Integer> skipPickup = new HashMap<>();
    private final Map<Pos, Pos> failedFrom = new HashMap<>();
    private final Set<Pos> openedChests = new HashSet<>();
    private Pos target;
    private int until;
    private Pos anchorPos;
    private double bestDist = Double.POSITIVE_INFINITY;
    private int stallTicks;
    private int noProgressTicks;
    private int opened = -100;
    private int nextEquip;
    private int collecting;
    private int pickupUntil = -100;
    private Pos pickupTarget;
    private Pos pickupOrigin;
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
        if (now % 64 == 0 && !skipPickup.isEmpty()) {
            skipPickup.values().removeIf(end -> end <= now);
        }
        if (pickupTarget != null && now >= pickupUntil) {
            if (pickupOrigin != null && pickupOrigin.distance(player) < 1.2) {
                skipPickup.put(pickupTarget, now + 1200);
            }
            pickupTarget = null;
            pickupOrigin = null;
        }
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
            Pos itemPos = new Pos((int) Math.floor(entity.hitX()), (int) Math.floor(entity.hitY()),
                    (int) Math.floor(entity.hitZ()));
            if (skipPickup.getOrDefault(itemPos, 0) > now) {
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
            pickupTarget = new Pos((int) Math.floor(best.hitX()), (int) Math.floor(best.hitY()),
                    (int) Math.floor(best.hitZ()));
            pickupOrigin = Pos.feet(player);
        }
        double distance = Math.hypot(best.hitX() - player.x(), best.hitZ() - player.z());
        boolean underground = player.dimension().equals("minecraft:overworld") && player.y() < 55;
        var move = best.aim(player).move(distance > 0.4, !underground && Explore.jump(player));
        return underground ? move.sneaking() : move;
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
            abandonTarget(player, now);
        }
        if (target == null) {
            double best = 44;
            skip.values().removeIf(end -> end <= now);
            failedFrom.keySet().retainAll(skip.keySet());
            for (var face : player.view().blocks()) {
                boolean food = HAY.equals(face.block()) || face.block().equals("minecraft:melon");
                if (!CHEST.equals(face.block()) && !(hungry && food)) {
                    continue;
                }
                Pos pos = Pos.of(face);
                if (skip.containsKey(pos) && !canRetry(player, pos)) {
                    continue;
                }
                double distance = Math.hypot(pos.distance(player), pos.y() - player.y());
                if (distance < best) {
                    best = distance;
                    target = pos;
                    until = now + 165 + (int) (distance * 14);
                }
            }
            if (target != null) {
                anchorPos = Pos.feet(player);
                bestDist = best;
                stallTicks = 0;
                noProgressTicks = 0;
            }
        }
        if (target == null) {
            return materials(player);
        }
        var hit = player.view().crosshair();
        if (target.matches(hit)) {
            if (CHEST.equals(hit.block())) {
                openedChests.add(target);
                failedFrom.remove(target);
                skip.put(target, now + 36000);
                navigator.reset();
                target = null;
                anchorPos = null;
                bestDist = Double.POSITIVE_INFINITY;
                opened = now;
                return player.still().interact();
            }
            if (HAY.equals(hit.block()) || hit.block().equals("minecraft:melon")) {
                collecting = now + 30;
                return Mining.breakBlock(player);
            }
        }
        double reach = Math.hypot(target.distance(player), target.y() + 0.5 - player.eyeY());
        if (navigator.gap() != null || target.distance(player) > 3.4 || reach > 4.2) {
            if (navigator.gap() == null && target.distance(player) <= 2.55 && reach > 4.2) {
                abandonTarget(player, now);
                return materials(player);
            }
            var move = navigator.toward(player, target.x() + 0.5, target.z() + 0.5, 2.5);
            double dist3d = Math.hypot(target.distance(player), target.y() - player.y());
            boolean active = move.attack() || move.use() || navigator.gap() != null;
            if (anchorPos == null || anchorPos.distance(player) >= 0.45
                    || Math.abs(anchorPos.y() - player.y()) >= 0.8 || active) {
                anchorPos = Pos.feet(player);
                stallTicks = 0;
            } else {
                stallTicks++;
            }
            if (dist3d + 0.35 < bestDist || active) {
                bestDist = Math.min(bestDist, dist3d);
                noProgressTicks = 0;
            } else {
                noProgressTicks++;
            }
            int stallLimit = Math.abs(target.y() - player.y()) >= 3 ? 24 : 95;
            if (!active && (stallTicks >= stallLimit || noProgressTicks >= 110)) {
                abandonTarget(player, now);
                return materials(player);
            }
            return move;
        }
        var aim = target.aim(player);
        if (Mining.aligned(player, aim)) {
            abandonTarget(player, now);
        }
        return aim;
    }

    private void abandonTarget(Observation player, int now) {
        if (target != null) {
            skip.put(target, now + 1200);
            failedFrom.put(target, Pos.feet(player));
            target = null;
        }
        navigator.reset();
        anchorPos = null;
        bestDist = Double.POSITIVE_INFINITY;
        stallTicks = 0;
        noProgressTicks = 0;
    }

    private boolean canRetry(Observation player, Pos pos) {
        if (openedChests.contains(pos)) {
            return false;
        }
        Pos from = failedFrom.get(pos);
        if (from == null) {
            return false;
        }
        if (from.distance(player) < 2.0 && Math.abs(player.y() - from.y()) < 2.0) {
            return false;
        }
        double reach = Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY());
        return reach <= 4.1
                || Math.abs(pos.y() - player.y()) <= 2 && Math.abs(player.y() - from.y()) >= 2;
    }

    private Controls materials(Observation player) {
        int ready = Food.ready(player);
        if (player.inWater() || !player.onGround() || Backpack.occupied(player) >= 34) {
            return null;
        }
        var pick = Mining.pick(player);
        int uses = Mining.pickUses(player);
        boolean fuel = player.count("minecraft:coal") < 5 && pick != null && uses > 6
                && player.count("minecraft:diamond_pickaxe") == 0;
        var sword = ready >= 15 && wanted(player, "minecraft:string")
                ? player.find(item -> item.endsWith("_sword")) : null;
        boolean gravel = ready >= 15 && player.count("minecraft:feather") > 0 && wanted(player, "minecraft:gravel");
        boolean extras = player.y() < 34 && player.equipped("minecraft:iron_chestplate")
                && player.count("minecraft:obsidian") == 0 && player.count("minecraft:water_bucket") > 0;
        boolean iron = extras && pick != null && !pick.item().equals("minecraft:wooden_pickaxe") && uses > 12
                && player.count("minecraft:raw_iron") + player.count("minecraft:iron_ingot") < 13;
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
