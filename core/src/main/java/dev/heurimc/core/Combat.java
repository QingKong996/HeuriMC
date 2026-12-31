package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.Stack;

import java.util.Set;

final class Combat {
    private static final Set<String> HOSTILES = Set.of(
            "minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk", "minecraft:creeper",
            "minecraft:skeleton", "minecraft:spider", "minecraft:cave_spider", "minecraft:drowned",
            "minecraft:witch", "minecraft:stray", "minecraft:bogged", "minecraft:slime",
            "minecraft:silverfish", "minecraft:endermite", "minecraft:phantom", "minecraft:pillager",
            "minecraft:wither_skeleton", "minecraft:magma_cube", "minecraft:hoglin", "minecraft:piglin_brute",
            "minecraft:blaze");
    private float health = 20;
    private int scan;
    private int lastHit = -100;
    private int fighting;
    private int ignoreUntil;
    private int escapeUntil;
    private float escapeYaw;
    private int guarding = -10;
    private int alert;

    Controls defend(Observation player) {
        if (player.health() < health) {
            scan = 6;
            alert = player.tick() + 80;
            ignoreUntil = 0;
        }
        health = player.health();
        var block = player.view().crosshair();
        if (block != null && Mining.falling(block.block())
                && block.y() == (int) Math.floor(player.eyeY())
                && Math.abs(block.x() + 0.5 - player.x()) < 0.81
                && Math.abs(block.z() + 0.5 - player.z()) < 0.81) {
            scan = 0;
            return Mining.breakBlock(player);
        }
        if (player.tick() < escapeUntil && !player.inWater()) {
            if (player.horizontalCollision()) {
                escapeYaw = (escapeYaw + 70) % 360;
            }
            if (Explore.unsafe(player, escapeYaw)) {
                escapeYaw = (escapeYaw - 90) % 360;
            }
            return Controls.look(escapeYaw, 22).move(true, Explore.jump(player));
        }
        if (player.tick() < ignoreUntil || player.inWater() && player.air() < 210) {
            return null;
        }
        SeenEntity threat = null;
        double nearest = 14;
        for (var entity : player.view().entities()) {
            boolean ranged = switch (entity.type()) {
                case "minecraft:skeleton", "minecraft:stray", "minecraft:blaze", "minecraft:pillager",
                        "minecraft:bogged", "minecraft:witch" -> true;
                default -> false;
            };
            if (entity.distance(player) > 4.5 && (!ranged || player.tick() >= alert)) {
                continue;
            }
            boolean retaliate = player.tick() < alert && (entity.type().equals("minecraft:polar_bear")
                    || entity.type().equals("minecraft:piglin") || entity.type().equals("minecraft:enderman"));
            if ((HOSTILES.contains(entity.type()) || retaliate) && entity.distance(player) < nearest) {
                threat = entity;
                nearest = entity.distance(player);
            }
        }
        if (threat == null) {
            fighting = 0;
            if (scan > 0) {
                scan--;
                return Controls.look(player.yaw() + 65, 10).move(false, player.inWater());
            }
            return null;
        }
        scan = 3;
        if (threat.type().equals("minecraft:creeper") && !player.inWater() && nearest < 5.5) {
            if (player.equipped("minecraft:shield") && nearest < 3.6) {
                var weapon = player.find(item -> item.endsWith("_sword") || item.endsWith("_pickaxe"));
                if (weapon != null && player.selectedSlot() != weapon.slot()) {
                    return Crafting.equip(player, weapon.slot());
                }
                return threat.aim(player).interact().sneaking();
            }
            escapeUntil = player.tick() + 37;
            escapeYaw = 180 + threat.aim(player).yaw();
            return Controls.look(escapeYaw, 38);
        }
        if (++fighting > 170) {
            ignoreUntil = player.tick() + 50;
            fighting = 0;
            return null;
        }
        return strike(player, threat);
    }

    Controls strike(Observation player, SeenEntity target) {
        Stack weapon = player.find("minecraft:diamond_sword"::equals);
        if (weapon == null) {
            weapon = player.find("minecraft:iron_sword"::equals);
        }
        if (weapon == null) {
            weapon = player.find(item -> item.endsWith("_sword"));
        }
        if (weapon == null) {
            weapon = player.find(item -> item.endsWith("_axe"));
        }
        if (weapon == null) {
            weapon = Mining.pick(player);
        }
        if (weapon != null && weapon.slot() != player.selectedSlot()) {
            return Crafting.equip(player, weapon.slot());
        }
        double distance = target.distance(player);
        var aim = target.aim(player);
        var centered = player.view().targeted();
        if (target.equals(centered)) {
            aim = player.still();
            if (player.attackReady() && player.tick() - lastHit >= 10) {
                if (player.tick() == guarding + 1) {
                    return aim;
                }
                lastHit = player.tick();
                return aim.move(false, player.inWater()).mine();
            }
        }
        if (distance < 3.25 && player.equipped("minecraft:shield") && !player.attackReady()
                && (HOSTILES.contains(target.type()) || target.type().equals("minecraft:enderman"))) {
            guarding = player.tick();
            return aim.interact();
        }
        boolean close = distance < 2.45;
        return aim.move(!close && !Explore.unsafe(player, aim.yaw()), player.inWater() || !close && Explore.jump(player));
    }
}
