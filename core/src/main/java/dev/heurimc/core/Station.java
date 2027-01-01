package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Station {
    private final String block;
    private final Map<Pos, Integer> avoid = new HashMap<>();
    private final Pillar lift = new Pillar();
    private Pos base;
    private Pos station;
    private int acquired;
    private int waitUntil;
    private int nextLook;
    private int packing;
    private int opening;
    private int wallSide;
    private int lastSeen;
    private int floorUntil;

    Station(String block) {
        this.block = block;
    }

    boolean known() {
        return station != null;
    }

    Controls pack(Observation player) {
        if (player.count(block) > 0) {
            station = null;
            base = null;
            packing = 0;
            return null;
        }
        if (Backpack.occupied(player) >= 36) {
            if (player.inWater() || ++packing > 12) {
                station = null;
                base = null;
                packing = 0;
                return null;
            }
            return player.still();
        }
        if (++packing > 180) {
            station = null;
            packing = 0;
            return null;
        }
        for (var entity : player.view().entities()) {
            if (block.equals(entity.item())) {
                return Pos.aim(player, entity.hitX(), entity.hitY(), entity.hitZ())
                        .move(Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z()) > 0.35,
                                Explore.jump(player)).sneaking();
            }
        }
        observe(player);
        if (station == null) {
            return packing < 9 ? scan(player) : null;
        }
        var hit = player.view().crosshair();
        if (station.matches(hit) && hit.block().equals(block)) {
            var action = Mining.breakBlock(player);
            if (action.attack()) {
                return action.move(station.distance(player) > 1.5, player.inWater()).sneaking();
            }
            return action;
        }
        var aim = station.aim(player);
        if (Mining.aligned(player, aim) && hit != null && hit.block().endsWith("_leaves")) {
            return player.still().mine();
        }
        return aim.move(station.distance(player) > 0.45, Explore.jump(player)).sneaking();
    }

    Controls underground(Observation player) {
        observe(player);
        if (station != null && player.tick() - lastSeen > 20 && station.distance(player) > 4) {
            station = null;
        }
        if (station != null || player.tick() < waitUntil || player.tick() < floorUntil || base != null) {
            return open(player);
        }
        var item = player.find(block::equals);
        if (item == null) {
            return scan(player);
        }
        if (++opening > 70) {
            wallSide = (wallSide + 1) % 4;
            opening = 0;
            floorUntil = player.tick() + 34;
            return Controls.look(player.yaw(), 55);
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
        if (Math.abs(player.x() - cavity.x() - 0.5) < 0.81 && Math.abs(player.z() - cavity.z() - 0.5) < 0.81) {
            wallSide = (wallSide + 1) % 4;
            return player.still();
        }
        var aim = Pos.aim(player, player.x() + dx, player.eyeY(), player.z() + dz);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (hit != null && (hit.block().equals("minecraft:furnace") || hit.block().equals("minecraft:crafting_table"))) {
            wallSide = (wallSide + 1) % 4;
            return player.still();
        }
        if (cavity.matches(hit) && !Mining.liquid(hit.block())) {
            return Mining.breakBlock(player);
        }
        if (hit != null && cavity.equals(Pos.adjacent(hit)) && !Mining.liquid(hit.block())) {
            if (item.slot() != player.selectedSlot()) {
                return Crafting.equip(player, item.slot());
            }
            acquired = player.tick();
            waitUntil = player.tick() + 5;
            station = cavity;
            return aim.interact();
        }
        wallSide = (wallSide + 1) % 4;
        return player.still();
    }

    private void observe(Observation player) {
        for (var face : player.view().blocks()) {
            if (face.block().equals(block) && Pos.of(face).distance(player) < 4.2) {
                lastSeen = player.tick();
                station = Pos.of(face);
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
        if (station != null) {
            nextLook = 0;
            var aim = station.aim(player);
            if (station.matches(cross) && cross.block().equals(block)) {
                waitUntil = player.tick() + 6;
                opening = 0;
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
                station = null;
                base = null;
                wallSide = (wallSide + 1) % 4;
            }
            return aim;
        }
        var item = player.find(block::equals);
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
            if (nextLook >= 8 && !player.inWater()) {
                return lift.rise(player, item);
            }
            return scan(player);
        }
        var aim = Pos.aim(player, base.x() + 0.5, base.y() + 1.0, base.z() + 0.5);
        if (Mining.aligned(player, aim) && cross != null && cross.x() == base.x() && cross.z() == base.z()
                && (cross.block().equals("minecraft:leaf_litter") || cross.block().equals("minecraft:snow")
                || cross.block().equals("minecraft:wildflowers") || cross.block().equals("minecraft:fern")
                || cross.block().endsWith("_grass") || cross.block().equals("minecraft:vine"))) {
            base = null;
            return player.still().mine();
        }
        if (player.tick() - acquired > 18) {
            avoid.put(base, player.tick() + 120);
            base = null;
        } else if (base.matches(cross) && cross.face().equals("up") && Mining.aligned(player, aim)) {
            station = new Pos(base.x(), base.y() + 1, base.z());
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
            if (distance > 1.02 && distance < 3.1 && score < cost && !avoid.containsKey(position)) {
                best = position;
                cost = score;
            }
        }
        return best;
    }

}
