package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Workbench {
    static final String TABLE = "minecraft:crafting_table";
    private final Map<Pos, Integer> avoid = new HashMap<>();
    private Pos base;
    private Pos table;
    private int acquired;
    private int waitUntil;
    private int nextLook;

    boolean known() {
        return table != null;
    }

    Controls open(Observation player) {
        if (player.tick() < waitUntil) {
            return player.still();
        }
        for (var face : player.view().blocks()) {
            if (face.block().equals(TABLE) && Pos.of(face).distance(player) < 4.2) {
                table = Pos.of(face);
                break;
            }
        }
        var cross = player.view().crosshair();
        if (table != null) {
            var aim = table.aim(player);
            if (table.matches(cross) && cross.block().equals(TABLE)) {
                waitUntil = player.tick() + 6;
                return player.still().interact();
            }
            if (onTarget(player, aim) && cross != null && (cross.block().endsWith("_leaves")
                    || cross.block().endsWith("_grass") || cross.block().equals("minecraft:vine"))) {
                return player.still().mine();
            }
            if (player.tick() - acquired > 30 && onTarget(player, aim)) {
                if (base != null) {
                    avoid.put(base, player.tick() + 120);
                }
                table = null;
                base = null;
            }
            return aim;
        }
        var item = player.find(TABLE::equals);
        if (item == null) {
            return scan(player);
        }
        if (player.selectedSlot() != item.slot()) {
            return Crafting.equip(player, item.slot());
        }
        if (base == null) {
            base = support(player);
            acquired = player.tick();
        }
        if (base == null) {
            return scan(player);
        }
        var aim = Pos.aim(player, base.x() + 0.5, base.y() + 1.0, base.z() + 0.5);
        if (player.tick() - acquired > 18) {
            avoid.put(base, player.tick() + 120);
            base = null;
        } else if (base.matches(cross) && cross.face().equals("up") && onTarget(player, aim)) {
            table = new Pos(base.x(), base.y() + 1, base.z());
            waitUntil = player.tick() + 5;
            return player.still().interact();
        }
        return aim;
    }

    private Controls scan(Observation player) {
        nextLook++;
        return Controls.look((player.yaw() + 64) % 360, 55).move(nextLook % 10 == 0, player.inWater());
    }

    private Pos support(Observation player) {
        Pos best = null;
        double cost = Double.POSITIVE_INFINITY;
        avoid.values().removeIf(tick -> tick <= player.tick());
        for (var face : player.view().blocks()) {
            if (!face.face().equals("up") || Math.abs(face.y() + 1 - player.y()) > 1.1
                    || face.block().endsWith("water") || face.block().endsWith("lava")
                    || face.block().equals("minecraft:short_grass") || face.block().equals("minecraft:tall_grass")) {
                continue;
            }
            var position = Pos.of(face);
            double distance = position.distance(player);
            double score = Math.abs(distance - 1.65) + Math.abs(face.y() + 1 - player.y());
            if (distance > 1.18 && distance < 3.1 && score < cost && !avoid.containsKey(position)) {
                best = position;
                cost = score;
            }
        }
        return best;
    }

    private static boolean onTarget(Observation player, Controls aim) {
        return Math.abs(player.pitch() - aim.pitch()) < 0.5
                && Math.cos(Math.toRadians(player.yaw() - aim.yaw())) > 0.9999;
    }
}
