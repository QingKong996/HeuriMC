package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class Food {
    static final int MINE_POINTS = 70;
    static final int TRIP_POINTS = 176;
    private static final Set<String> GAME = Set.of("minecraft:cow", "minecraft:pig", "minecraft:sheep",
            "minecraft:chicken", "minecraft:mooshroom");
    private static final Set<String> RAW = Set.of("minecraft:beef", "minecraft:porkchop", "minecraft:mutton",
            "minecraft:chicken", "minecraft:rabbit", "minecraft:salmon", "minecraft:cod",
            "minecraft:potato");
    private static final Set<String> READY = Set.of("minecraft:cooked_beef", "minecraft:cooked_porkchop",
            "minecraft:cooked_mutton", "minecraft:cooked_chicken", "minecraft:cooked_rabbit",
            "minecraft:cooked_salmon", "minecraft:cooked_cod", "minecraft:bread", "minecraft:apple",
            "minecraft:baked_potato", "minecraft:golden_carrot", "minecraft:carrot", "minecraft:melon_slice",
            "minecraft:golden_apple", "minecraft:sweet_berries", "minecraft:glow_berries",
            "minecraft:beetroot", "minecraft:pumpkin_pie", "minecraft:dried_kelp");
    private final Combat combat;
    private record Sighting(SeenEntity animal, int tick) {}
    private final Map<Pos, Sighting> herds = new HashMap<>();
    private final Map<Pos, Integer> unreachable = new HashMap<>();
    private final Navigator pursuitRoute = new Navigator();
    private Pos herd;
    private int approachUntil;
    private int inspectUntil;
    private int eating;
    private int lastBite = -2;
    private int initialFood;
    private int pursuit;
    private int collectUntil;
    private int avoidUntil;
    private SeenEntity chase;
    private int chaseUntil;
    private int routeUntil;
    private int stalledSince;
    private double stalledRange;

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

    static int bestReadyValue(Observation player) {
        int best = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && READY.contains(stack.item())) {
                best = Math.max(best, value(stack.item()));
            }
        }
        return best;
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
            case "minecraft:melon_slice", "minecraft:sweet_berries", "minecraft:glow_berries",
                 "minecraft:beetroot", "minecraft:dried_kelp" -> 1;
            case "minecraft:pumpkin_pie" -> 8;
            default -> 5;
        };
    }

    static boolean edible(String item) {
        return READY.contains(item) || raw(item);
    }

    boolean eating(Observation player) {
        return player.tick() == lastBite + 1 && player.food() <= initialFood && player.tick() <= eating;
    }

    Controls eat(Observation player) {
        if (player.food() > initialFood || player.tick() > eating) {
            eating = 0;
        }
        if (player.food() >= 20 || player.inWater() && player.air() < 270
                || eating == 0 && player.health() >= 18 && player.food() >= 18) {
            return null;
        }
        Stack food = null;
        int bestValue = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && READY.contains(stack.item())
                    && !stack.item().equals("minecraft:golden_apple")) {
                int v = value(stack.item());
                if (food == null || v > bestValue) {
                    food = stack;
                    bestValue = v;
                }
            }
        }
        if (eating == 0 && player.food() > 14 && player.health() >= 18) {
            boolean cave = player.dimension().equals("minecraft:overworld") && player.y() < 55;
            boolean nether = player.dimension().equals("minecraft:the_nether");
            // Keep regeneration available before a cave or Nether fight when rations are plentiful.
            if (!cave && !nether || !player.onGround() || player.inWater() || player.burning() || player.inLava()
                    || food == null || value(food.item()) < 5 || ready(player) < (nether ? 18 : 32)
                    || Combat.immediateThreat(player)
                    || cave && player.view().crosshair() != null && player.view().crosshair().block().equals("minecraft:obsidian")) {
                return null;
            }
        }
        if (food == null) {
            food = player.find("minecraft:golden_apple"::equals);
        }
        if (food == null && (player.food() <= 12 || player.health() < 16)) {
            food = player.find(item -> raw(item) && !item.equals("minecraft:chicken"));
        }
        if (food == null && player.health() <= 12 && player.food() < 18
                && player.dimension().equals("minecraft:overworld") && player.onGround() && !player.inWater()) {
            food = player.find("minecraft:rotten_flesh"::equals);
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
        lastBite = player.tick();
        if (player.dimension().equals("minecraft:overworld") && player.onGround() && !player.inWater()) {
            return Controls.look(player.yaw() + 18, 12).sneaking().interact();
        }
        if (player.dimension().equals("minecraft:the_nether") && player.onGround() && !player.inLava()) {
            return Controls.look(player.yaw(), Math.clamp(player.pitch(), -12, 12)).sneaking().interact();
        }
        return Controls.look(player.yaw(), -65).move(false, player.inWater()).interact();
    }

    Controls hunt(Observation player) {
        return hunt(player, 24, false);
    }

    void remember(Observation player) {
        if (player.tick() % 100 == 0) {
            herds.values().removeIf(s -> player.tick() - s.tick() > 12000);
            unreachable.values().removeIf(until -> player.tick() >= until);
        }
        for (var seen : player.view().entities()) {
            if (GAME.contains(seen.type())) {
                herds.put(area(seen), new Sighting(seen, player.tick()));
            }
        }
    }

    private static Pos area(SeenEntity animal) {
        return new Pos((int) Math.floor(animal.hitX() / 6), (int) Math.floor(animal.hitY() / 6),
                (int) Math.floor(animal.hitZ() / 6));
    }

    Controls hunt(Observation player, double range, boolean chickensOnly) {
        if (player.inWater() || player.tick() < avoidUntil) {
            return null;
        }
        boolean feathers = Food.ready(player) >= 20
                && player.count("minecraft:feather") < Supplies.arrowBatches(player);
        if (chase != null && (player.tick() >= chaseUntil || chickensOnly && !chase.type().equals("minecraft:chicken"))) {
            chase = null;
            routeUntil = 0;
            stalledSince = 0;
        }
        SeenEntity prey = null;
        double best = Double.POSITIVE_INFINITY;
        for (var entity : player.view().entities()) {
            String type = entity.type();
            boolean chicken = type.equals("minecraft:chicken");
            double distance = entity.distance(player);
            if (distance >= range || chickensOnly && !chicken) {
                continue;
            }
            boolean fish = type.equals("minecraft:cod") || type.equals("minecraft:salmon");
            if (fish) {
                if (distance >= 2.8 || !entity.equals(player.view().targeted())) {
                    continue;
                }
            } else if (!GAME.contains(type) || unreachable.getOrDefault(area(entity), 0) > player.tick()) {
                continue;
            }
            if (distance >= 2.45 && Explore.unsafe(player, entity.aim(player).yaw())) {
                continue;
            }
            double score = distance * switch (type) {
                case "minecraft:cow", "minecraft:mooshroom", "minecraft:pig" -> 0.75;
                case "minecraft:chicken" -> feathers ? 0.65 : 1.15;
                default -> 1.0;
            };
            if (chase != null && type.equals(chase.type())
                    && Math.hypot(chase.hitX() - entity.hitX(), chase.hitZ() - entity.hitZ()) < 3.5) {
                score *= 0.5;
            } else if (distance >= 3 && chase != null && player.tick() < routeUntil) {
                // Switching herds on every turn restarts the navigator's survey.
                continue;
            }
            if (score < best) {
                best = score;
                prey = entity;
            }
        }
        if (prey != null) {
            herd = null;
            if (++pursuit > 290) {
                return abandon(player);
            }
            if (chase == null || !prey.type().equals(chase.type())
                    || Math.hypot(prey.hitX() - chase.hitX(), prey.hitZ() - chase.hitZ()) > 1.9) {
                chase = prey;
                stalledSince = 0;
            }
            chaseUntil = player.tick() + 40;
            double distance = prey.distance(player);
            boolean inReach = distance < 2.45 || prey.equals(player.view().targeted());
            if (!inReach && (distance > 4.5 || !dryStep(player, prey.aim(player).yaw())
                    || player.horizontalCollision() && pursuit > 8)) {
                routeUntil = player.tick() + 110;
                return follow(player);
            }
            routeUntil = 0;
            if (inReach || distance < 3) {
                collectUntil = player.tick() + 24;
                chase = prey;
            }
            return combat.strike(player, prey);
        }
        if (player.tick() < collectUntil) {
            if (chase != null && chase.distance(player) > 1.4 && dryStep(player, chase.aim(player).yaw())) {
                return chase.aim(player).pitch(36).move(true, Explore.jump(player)).sneaking();
            }
            return Controls.look(player.yaw() + 25, 35);
        }
        if (chase != null && player.tick() < routeUntil && chase.distance(player) > 2.2) {
            if (++pursuit > 290) {
                return abandon(player);
            }
            return follow(player);
        }
        pursuit = 0;
        return range >= 16 ? approachHerd(player, chickensOnly) : null;
    }

    private Controls follow(Observation player) {
        double gap = Math.abs(chase.hitY() - player.eyeY());
        double distance = chase.distance(player);
        if (gap < 2.45 || Math.hypot(chase.hitX() - player.x(), chase.hitZ() - player.z()) > 3.5) {
            stalledSince = 0;
        } else if (stalledSince == 0 || distance < stalledRange - 0.5) {
            stalledSince = player.tick();
            stalledRange = distance;
        } else if (player.tick() - stalledSince >= 32) {
            unreachable.put(area(chase), player.tick() + 1200);
            return abandon(player);
        }
        return pursuitRoute.toward(player, chase.hitX(), chase.hitZ(), 1.2, true);
    }

    private static boolean dryStep(Observation player, float yaw) {
        if (!player.onGround() || Explore.unsafe(player, yaw) || !Explore.support(player, yaw)) {
            return false;
        }
        double angle = Math.toRadians(yaw);
        int x = (int) Math.floor(player.x() - Math.sin(angle));
        int z = (int) Math.floor(player.z() + Math.cos(angle));
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() >= player.y() - 3
                    && face.y() <= player.y() + 1 && Mining.liquid(face.block())) {
                return false;
            }
        }
        return true;
    }

    private Controls approachHerd(Observation player, boolean chickensOnly) {
        int now = player.tick();
        if (herd == null) {
            double best = chickensOnly ? 45 : 135;
            for (var entry : herds.entrySet()) {
                var animal = entry.getValue().animal();
                if (chickensOnly && !animal.type().equals("minecraft:chicken")
                        || unreachable.getOrDefault(entry.getKey(), 0) > now) {
                    continue;
                }
                double distance = animal.distance(player);
                double cost = distance + (now - entry.getValue().tick()) / 310.0;
                if (cost < best) {
                    best = cost;
                    herd = entry.getKey();
                    approachUntil = now + 210 + (int) (distance * 15);
                    inspectUntil = 0;
                }
            }
        }
        if (herd == null) {
            return null;
        }
        var sighting = herds.get(herd);
        if (sighting == null || now > approachUntil || inspectUntil > 0 && now >= inspectUntil) {
            herds.remove(herd);
            herd = null;
            return null;
        }
        var animal = sighting.animal();
        if (inspectUntil > 0) {
            return Controls.look(player.yaw() + 60, 12);
        }
        if (Math.hypot(player.x() - animal.hitX(), player.z() - animal.hitZ()) < 3.5) {
            inspectUntil = now + 7;
            return animal.aim(player);
        }
        return pursuitRoute.toward(player, animal.hitX(), animal.hitZ(), 2.8, true);
    }

    private Controls abandon(Observation player) {
        pursuit = 0;
        chase = null;
        routeUntil = 0;
        pursuitRoute.reset();
        avoidUntil = player.tick() + 160;
        return null;
    }
}
