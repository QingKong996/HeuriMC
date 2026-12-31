package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;
import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

final class Pearls {
    private static final String PEARL = "minecraft:ender_pearl";
    private static final String INGOT = "minecraft:gold_ingot";
    private static final String NUGGET = "minecraft:gold_nugget";
    private static final String ORE = "minecraft:nether_gold_ore";
    private static final String ITEM = "minecraft:item";
    private static final String PIGLIN = "minecraft:piglin";
    private static final String ENDERMAN = "minecraft:enderman";
    private static final String BOOTS = "minecraft:golden_boots";

    private final Combat combat;
    private final Workshop shop;
    private final Navigator navigator = new Navigator();
    private final Map<String, Integer> retry = new HashMap<>();
    private int now;
    private float health = 20;
    private SeenEntity target;
    private int lastSeen;
    private int deadline;
    private boolean fighting;
    private int tradeTick = -200;
    private int ingotsBeforeTrade;
    private int workUntil;
    private int craftAfter;
    private BlockFace ore;
    private int oreUntil;
    private int mineAfter;
    private int survey;
    private boolean digging;
    private int escapeUntil;
    private double escapeX;
    private double escapeZ;

    Pearls(Combat combat, Workshop shop) {
        this.combat = combat;
        this.shop = shop;
    }

    Controls step(Observation player, boolean searching) {
        now = player.tick();
        if (player.count(PEARL) + player.count("minecraft:ender_eye") >= Nether.EYES) {
            return null;
        }
        var piglin = closest(player, PIGLIN);
        if (piglin != null && piglin.distance(player) < 20) {
            ore = null;
            mineAfter = now + 100;
        }
        if (player.health() < health) {
            retry.put(PIGLIN, now + 160);
            tradeTick = -200;
            if (!fighting && piglin != null && piglin.distance(player) < 6) {
                escape(player, piglin);
            }
        }
        health = player.health();
        if (now < escapeUntil) {
            return travel(player, escapeX, escapeZ, 0.8);
        }
        if (target != null && (now >= deadline || now - lastSeen > (fighting ? 36 : 22))) {
            retry.put(target.type(), now + (ITEM.equals(target.type()) ? 35 : 100));
            target = null;
            fighting = false;
        }
        if (fighting) {
            var enemy = track(ENDERMAN, closest(player, ENDERMAN));
            if (enemy != null) {
                return fight(player, enemy);
            }
            fighting = false;
        }
        if (now - tradeTick < 125) {
            if (player.count(INGOT) < ingotsBeforeTrade) {
                ingotsBeforeTrade = 0;
            }
            if (ingotsBeforeTrade == 0 || now - tradeTick < 12) {
                return Controls.look(player.yaw(), 28);
            }
            retry.put(PIGLIN, now + 80);
            tradeTick = -200;
        }
        var drop = track(ITEM, closest(player, ITEM));
        if (drop != null) {
            if (lastSeen < now && drop.distance(player) < 2.15) {
                target = null;
                return Controls.look(player.yaw(), 65);
            }
            return travel(player, drop.hitX(), drop.hitZ(), 0.3);
        }
        if (now - tradeTick < 137) {
            return Controls.look(player.yaw() + 30, 58);
        }
        var work = craft(player);
        if (work != null) {
            return guard(player, work);
        }
        boolean wearingGold = player.inventory().stream().anyMatch(stack -> stack.slot() >= 36 && stack.slot() < 40
                && stack.item().startsWith("minecraft:golden_"));
        if (wearingGold && health >= 12 && player.count(INGOT) > 0) {
            var trader = track(PIGLIN, piglin);
            if (trader != null) {
                return barter(player, trader);
            }
        }
        if (health >= 17 && player.food() >= 12 && player.find(item -> item.endsWith("_sword")) != null
                && player.inventory().stream().anyMatch(stack -> stack.slot() >= 36 && stack.slot() < 40
                && stack.item().endsWith("_chestplate"))) {
            var enemy = track(ENDERMAN, closest(player, ENDERMAN));
            if (enemy != null) {
                return fight(player, enemy);
            }
        }
        if (now >= mineAfter && player.count(NUGGET) < 54
                && player.count(INGOT) < 12 && Mining.pick(player) != null) {
            var action = mine(player);
            if (action != null) {
                return action;
            }
        }
        if (!searching) {
            return null;
        }
        if (now % 88 < 8) {
            return Controls.look(player.yaw() + 45, 16);
        }
        return guard(player, navigator.wander(player));
    }

    private SeenEntity closest(Observation player, String type) {
        var hit = player.view().targeted();
        return Stream.concat(Stream.ofNullable(hit), player.view().entities().stream())
                .filter(entity -> type.equals(entity.type()))
                .filter(entity -> !ITEM.equals(type) || PEARL.equals(entity.item())
                        || INGOT.equals(entity.item()) || NUGGET.equals(entity.item()))
                .min(Comparator.comparingDouble(entity -> entity.distance(player)
                        - (entity == hit ? 4 : 0) - (PEARL.equals(entity.item()) ? 64 : 0)))
                .orElse(null);
    }

    private SeenEntity track(String type, SeenEntity visible) {
        if (now < retry.getOrDefault(type, 0)) {
            return null;
        }
        if (target == null || !type.equals(target.type())) {
            if (visible == null) {
                return null;
            }
            deadline = now + (ITEM.equals(type) ? 100 : 180);
        }
        if (visible != null) {
            target = visible;
            lastSeen = now;
        }
        return target;
    }

    private Controls approach(Observation player, SeenEntity entity) {
        if (entity.distance(player) < 2.6 || now % 6 == 0) {
            return entity.aim(player);
        }
        return travel(player, entity.hitX(), entity.hitZ(), 1.75);
    }

    private Controls barter(Observation player, SeenEntity piglin) {
        if (!piglin.equals(player.view().targeted())) {
            return approach(player, piglin);
        }
        var equip = Mining.equip(player, player.find(INGOT::equals));
        if (equip != null) {
            return equip;
        }
        tradeTick = now;
        ingotsBeforeTrade = player.count(INGOT);
        target = null;
        return player.still().interact();
    }

    private Controls fight(Observation player, SeenEntity enemy) {
        if (fighting && lastSeen != now) {
            return Controls.look(player.yaw() + 55, 12);
        }
        var sword = player.find(item -> item.endsWith("_sword"));
        boolean crowded = player.view().entities().stream().anyMatch(entity -> !ITEM.equals(entity.type())
                && !ENDERMAN.equals(entity.type())
                && Math.hypot(entity.hitX() - enemy.hitX(), entity.hitZ() - enemy.hitZ()) < 2.2);
        if (sword == null || health < 9 || crowded) {
            fighting = false;
            retry.put(ENDERMAN, now + 100);
            escape(player, enemy);
            return Controls.look(enemy.aim(player).yaw() + 180, 35);
        }
        if (!enemy.equals(player.view().targeted())) {
            return approach(player, enemy);
        }
        var action = combat.strike(player, enemy);
        if (action.attack() && !fighting) {
            fighting = true;
            deadline = now + 240;
        }
        return action;
    }

    private void escape(Observation player, SeenEntity threat) {
        double yaw = Math.toRadians(threat.aim(player).yaw());
        escapeX = player.x() + Math.sin(yaw) * 12;
        escapeZ = player.z() - Math.cos(yaw) * 12;
        escapeUntil = now + 50;
        target = null;
    }

    private Controls craft(Observation player) {
        if (now < craftAfter) {
            return null;
        }
        boolean table = shop.hasTable(player);
        boolean boots = player.count(INGOT) >= 4 && player.count(BOOTS) == 0
                && player.inventory().stream().noneMatch(stack -> stack.slot() == 36);
        if ((boots || player.count(NUGGET) >= 9) && (table || player.count(Crafting::planks) >= 4)) {
            if (workUntil == 0) {
                workUntil = now + 220;
            }
            if (now < workUntil) {
                Recipe recipe = boots ? Recipe.GOLD_BOOTS : Recipe.GOLD_INGOT;
                return shop.craft(player, table ? recipe : Recipe.TABLE);
            }
        }
        if (workUntil != 0) {
            var pack = now < workUntil + 90 ? shop.pack(player) : null;
            if (pack != null) {
                return pack;
            }
            workUntil = 0;
            craftAfter = now + 100;
        }
        return null;
    }

    private Controls mine(Observation player) {
        if (ore == null) {
            ore = Stream.concat(Stream.ofNullable(player.view().crosshair()), player.view().blocks().stream())
                    .filter(face -> ORE.equals(face.block()) && Math.abs(face.y() - player.eyeY()) < 3.5)
                    .filter(face -> Pos.of(face).distance(player) < 21 && !underfoot(player, Pos.of(face)))
                    .min(Comparator.comparingDouble(face -> Pos.of(face).distance(player))).orElse(null);
            if (ore == null) {
                return null;
            }
            oreUntil = now + 160;
            survey = 8;
            digging = false;
        }
        var pos = Pos.of(ore);
        var cross = player.view().crosshair();
        boolean centered = pos.matches(cross) && ORE.equals(cross.block());
        if (now >= oreUntil || digging && !centered || underfoot(player, pos) || unsafe(player, pos)) {
            ore = null;
            navigator.reset();
            mineAfter = now + (digging ? 6 : 80);
            return Controls.look(player.yaw(), 55);
        }
        if (!centered && pos.distance(player) > 2.7) {
            return travel(player, pos.x() + 0.5, pos.z() + 0.5, 2.1);
        }
        if (survey > 0) {
            survey--;
            return Controls.look(player.yaw() + 45, 12);
        }
        if (centered && player.view().targeted() == null) {
            digging = true;
            return Mining.breakBlock(player);
        }
        var side = Pos.adjacent(ore);
        return Pos.aim(player, (pos.x() + side.x() + 1) * 0.5,
                (pos.y() + side.y() + 1) * 0.5, (pos.z() + side.z() + 1) * 0.5);
    }

    private boolean underfoot(Observation player, Pos pos) {
        return pos.y() < player.y() && Math.abs(pos.x() + 0.5 - player.x()) < 0.82
                && Math.abs(pos.z() + 0.5 - player.z()) < 0.82;
    }

    private boolean unsafe(Observation player, Pos pos) {
        return player.view().blocks().stream().anyMatch(face ->
                Math.abs(face.x() - pos.x()) + Math.abs(face.y() - pos.y()) + Math.abs(face.z() - pos.z()) == 1
                        && (Mining.liquid(face.block()) || face.block().equals("minecraft:gravel")));
    }

    private Controls travel(Observation player, double x, double z, double stop) {
        if (Math.hypot(x - player.x(), z - player.z()) <= stop) {
            return player.still();
        }
        return guard(player, navigator.toward(player, x, z, stop));
    }

    private Controls guard(Observation player, Controls action) {
        if (player.view().targeted() != null && (action.attack() || action.use())) {
            return Controls.look(player.yaw() + 35, 48);
        }
        return action;
    }
}
