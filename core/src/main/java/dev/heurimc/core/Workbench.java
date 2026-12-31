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
    private int packing;
    private int opening;
    private int wallSide;

    boolean known() {
        return table != null;
    }

    Controls pack(Observation player) {
        if (player.count(TABLE) > 0) {
            table = null;
            base = null;
            packing = 0;
            return null;
        }
        for (var entity : player.view().entities()) {
            if (TABLE.equals(entity.item())) {
                return Pos.aim(player, entity.hitX(), entity.hitY(), entity.hitZ())
                        .move(Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z()) > 0.35,
                                Explore.jump(player));
            }
        }
        observe(player);
        if (++packing > 180) {
            table = null;
            packing = 0;
            return null;
        }
        if (table == null) {
            return packing < 9 ? scan(player) : null;
        }
        var hit = player.view().crosshair();
        if (table.matches(hit) && hit.block().equals(TABLE)) {
            return player.still().move(table.distance(player) > 1.5, player.inWater()).mine();
        }
        var aim = table.aim(player);
        if (Mining.aligned(player, aim) && hit != null && hit.block().endsWith("_leaves")) {
            return player.still().mine();
        }
        return aim.move(table.distance(player) > 0.45, Explore.jump(player));
    }

    Controls underground(Observation player) {
        observe(player);
        if (table != null || player.tick() < waitUntil) {
            return open(player);
        }
        var item = player.find(TABLE::equals);
        if (item == null) {
            return scan(player);
        }
        if (++opening > 95) {
            wallSide = (wallSide + 1) % 4;
            opening = 0;
        }
        int dx = switch (wallSide) {
            case 2 -> 1;
            case 3 -> -1;
            default -> 0;
        };
        int dz = switch (wallSide) {
            case 0 -> 1;
            case 1 -> -1;
            default -> 0;
        };
        Pos cavity = Pos.feet(player).offset(dx, 1, dz);
        var aim = Pos.aim(player, player.x() + dx, player.eyeY(), player.z() + dz);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (cavity.matches(hit) && !Mining.liquid(hit.block())) {
            return Mining.breakBlock(player);
        }
        if (hit != null && cavity.equals(Pos.adjacent(hit)) && !Mining.liquid(hit.block())) {
            if (item.slot() != player.selectedSlot()) {
                return Crafting.equip(player, item.slot());
            }
            acquired = player.tick();
            waitUntil = player.tick() + 5;
            table = cavity;
            return aim.interact();
        }
        wallSide = (wallSide + 1) % 4;
        if (wallSide == 0) {
            return open(player);
        }
        return player.still();
    }

    private void observe(Observation player) {
        for (var face : player.view().blocks()) {
            if (face.block().equals(TABLE) && Pos.of(face).distance(player) < 4.2) {
                table = Pos.of(face);
                break;
            }
        }
    }

    Controls open(Observation player) {
        if (player.tick() < waitUntil) {
            return player.still();
        }
        observe(player);
        var cross = player.view().crosshair();
        if (table != null) {
            var aim = table.aim(player);
            if (table.matches(cross) && cross.block().equals(TABLE)) {
                waitUntil = player.tick() + 6;
                return player.still().interact();
            }
            if (Mining.aligned(player, aim) && cross != null && (cross.block().endsWith("_leaves")
                    || cross.block().endsWith("_grass") || cross.block().equals("minecraft:vine"))) {
                return player.still().mine();
            }
            if (player.tick() - acquired > 30 && Mining.aligned(player, aim)) {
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
        } else if (base.matches(cross) && cross.face().equals("up") && Mining.aligned(player, aim)) {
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

}
