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

    Controls defend(Observation player) {
        if (player.health() < health) {
            scan = 6;
            ignoreUntil = 0;
        }
        health = player.health();
        if (player.tick() < ignoreUntil || player.inWater() && player.air() < 210) {
            return null;
        }
        SeenEntity threat = null;
        double nearest = 4.5;
        for (var entity : player.view().entities()) {
            if (HOSTILES.contains(entity.type()) && entity.distance(player) < nearest) {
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
        if (++fighting > 170) {
            ignoreUntil = player.tick() + 50;
            fighting = 0;
            return null;
        }
        return strike(player, threat);
    }

    Controls strike(Observation player, SeenEntity target) {
        Stack weapon = player.find(item -> item.endsWith("_sword"));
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
                lastHit = player.tick();
                return aim.move(false, player.inWater()).mine();
            }
        }
        if (target.type().equals("minecraft:creeper") && distance < 2.8 && !player.inWater()) {
            return aim.retreat().sneaking();
        }
        boolean close = distance < 2.45;
        return aim.move(!close && !Explore.unsafe(player, aim.yaw()), player.inWater() || !close && Explore.jump(player));
    }
}
