package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Station {
    private final String block;
    private final Map<Pos, Integer> avoid = new HashMap<>();
    private final Map<Pos, Integer> failCount = new HashMap<>();
    private final Pillar lift = new Pillar();
    private Pos base;
    private Pos cover;
    private int coverUntil;
    private Pos station;
    private int acquired;
    private int waitUntil;
    private int nextLook;
    private int packing;
    private int opening;
    private int emptyWalls;
    private Pos wallOrigin;
    private int wallSide;
    private int lastSeen;
    private int floorUntil;
    private int alignedMisses;
    private int invalidSupports;
    private int liftTicks;
    private int jumpUntil;
    private Pos landing;
    private Pos supportOrigin;
    private int placedCount = -1;

    Station(String block) {
        this.block = block;
    }

    boolean known() {
        return station != null;
    }

    boolean underfoot(Observation player) {
        return station != null && station.equals(Pos.feet(player).offset(0, -1, 0));
    }

    Controls pack(Observation player) {
        if (player.count(block) > 0) {
            station = null;
            base = null;
            cover = null;
            packing = 0;
            alignedMisses = 0;
            invalidSupports = 0;
            liftTicks = 0;
            emptyWalls = 0;
            placedCount = -1;
            return null;
        }
        if (Backpack.occupied(player) >= 36) {
            if (player.inWater() || ++packing > 12) {
                station = null;
                base = null;
                cover = null;
                packing = 0;
                liftTicks = 0;
                placedCount = -1;
                return null;
            }
            return player.still();
        }
        if (++packing > 180) {
            station = null;
            cover = null;
            packing = 0;
            liftTicks = 0;
            placedCount = -1;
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
        if (Mining.aligned(player, aim) && hit != null && Mining.vegetation(hit.block())) {
            return player.still().mine();
        }
        return aim.move(station.distance(player) > 0.45, Explore.jump(player)).sneaking();
    }

    Controls underground(Observation player) {
        observe(player);
        if (station != null && player.tick() - lastSeen > 20 && station.distance(player) > 4) {
            station = null;
        }
        if (station != null || player.tick() < waitUntil || player.tick() < floorUntil
                || base != null || cover != null) {
            return open(player);
        }
        var item = player.find(block::equals);
        if (item == null) {
            return scan(player);
        }
        var feet = Pos.feet(player);
        if (wallOrigin == null || !wallOrigin.equals(feet)) {
            wallOrigin = feet;
            emptyWalls = 0;
        }
        if (emptyWalls >= 4 || ++opening > 70) {
            wallSide = (wallSide + 1) % 4;
            opening = 0;
            emptyWalls = 0;
            floorUntil = player.tick() + 65;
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
        Pos cavity = feet.offset(dx, 1, dz);
        if (avoid.getOrDefault(cavity, 0) > player.tick()
                || Math.abs(player.x() - cavity.x() - 0.5) < 0.81
                && Math.abs(player.z() - cavity.z() - 0.5) < 0.81) {
            wallSide = (wallSide + 1) % 4;
            emptyWalls++;
            return player.still();
        }
        var aim = Pos.aim(player, player.x() + dx, player.eyeY(), player.z() + dz);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (hit != null && (hit.block().equals("minecraft:furnace") || hit.block().equals("minecraft:crafting_table"))) {
            wallSide = (wallSide + 1) % 4;
            emptyWalls++;
            return player.still();
        }
        if (cavity.matches(hit) && !Mining.liquid(hit.block())) {
            emptyWalls = 0;
            return Mining.breakBlock(player);
        }
        if (hit != null && cavity.equals(Pos.adjacent(hit)) && !Mining.liquid(hit.block())
                && !Mining.vegetation(hit.block()) && !partialSurface(hit.block())) {
            if (item.slot() != player.selectedSlot()) {
                return Crafting.equip(player, item.slot());
            }
            acquired = player.tick();
            waitUntil = player.tick() + 5;
            placedCount = player.count(block);
            emptyWalls = 0;
            station = cavity;
            return aim.interact();
        }
        wallSide = (wallSide + 1) % 4;
        emptyWalls++;
        return player.still();
    }

    private void observe(Observation player) {
        for (var face : player.view().blocks()) {
            if (!face.block().equals(block)) {
                continue;
            }
            var visible = Pos.of(face);
            if (Math.hypot(visible.distance(player), face.y() + 0.5 - player.eyeY()) < 4.6
                    && avoid.getOrDefault(visible, 0) <= player.tick()) {
                if (!visible.equals(station)) {
                    acquired = player.tick();
                }
                lastSeen = player.tick();
                station = visible;
                placedCount = -1;
                invalidSupports = 0;
                liftTicks = 0;
                break;
            }
        }
    }

    Controls open(Observation player) {
        if (player.tick() < waitUntil) {
            return player.still();
        }
        observe(player);
        if (station != null && placedCount < 0 && player.tick() - lastSeen > 20 && station.distance(player) > 4.2) {
            station = null;
        }
        var cross = player.view().crosshair();
        if (station != null) {
            nextLook = 0;
            liftTicks = 0;
            if (placedCount > 0) {
                if (player.count(block) < placedCount) {
                    placedCount = -1;
                    invalidSupports = 0;
                } else if (!seenStationAt(player, station)) {
                    reject(player, base != null ? base : station);
                    if (base == null) {
                        emptyWalls++;
                    }
                    station = null;
                    base = null;
                    placedCount = -1;
                    invalidSupports++;
                    wallSide = (wallSide + 1) % 4;
                    return player.still();
                }
            }
            var aim = station.aim(player);
            if (station.matches(cross) && cross.block().equals(block)) {
                waitUntil = player.tick() + 6;
                opening = 0;
                emptyWalls = 0;
                placedCount = -1;
                invalidSupports = 0;
                liftTicks = 0;
                return player.still().interact();
            }
            if (Mining.aligned(player, aim) && cross != null && Mining.vegetation(cross.block())
                    && (player.tick() - acquired <= 24 || lastSeen == player.tick())
                    && !Pos.feet(player).offset(0, -1, 0).matches(cross)) {
                return player.still().mine();
            }
            if (player.tick() - acquired > 30 && Mining.aligned(player, aim)) {
                reject(player, station);
                if (base != null && !base.equals(station)) {
                    reject(player, base);
                }
                if (base == null) {
                    emptyWalls++;
                }
                station = null;
                base = null;
                placedCount = -1;
                invalidSupports++;
                wallSide = (wallSide + 1) % 4;
            }
            return aim;
        }
        var item = player.find(block::equals);
        if (item == null) {
            cover = null;
            return scan(player);
        }
        var feet = Pos.feet(player);
        if (supportOrigin == null || supportOrigin.distance(player) > 2.2 || Math.abs(supportOrigin.y() - feet.y()) > 1) {
            supportOrigin = feet;
            invalidSupports = 0;
            liftTicks = 0;
        }
        if (cover != null) {
            if (player.tick() < coverUntil && cover.distance(player) < 3.2) {
                var aimCover = Pos.aim(player, cover.x() + 0.5, cover.y() + 0.06, cover.z() + 0.5);
                if (cover.matches(cross) && groundCover(cross.block())) {
                    return player.still().mine();
                }
                if (Mining.aligned(player, aimCover) && cross != null && Mining.vegetation(cross.block())
                        && !cover.offset(0, -1, 0).matches(cross)) {
                    return player.still().mine();
                }
                if (!Mining.aligned(player, aimCover)) {
                    return aimCover;
                }
            }
            boolean cleared = cross != null && cover.offset(0, -1, 0).matches(cross) && validSupport(cross.block());
            if (!cleared) {
                reject(player, cover);
                invalidSupports++;
            }
            cover = null;
        }
        if (invalidSupports >= 6 && !player.inWater()) {
            base = null;
            if (++liftTicks <= 32) {
                return rise(player, item);
            }
            liftTicks = 0;
            invalidSupports = 0;
            return scan(player);
        }
        if (base == null) {
            base = support(player);
            acquired = player.tick();
            alignedMisses = 0;
        }
        if (base == null) {
            Pos covered = findGroundCover(player);
            if (covered != null) {
                cover = covered;
                coverUntil = player.tick() + 24;
                return Pos.aim(player, cover.x() + 0.5, cover.y() + 0.06, cover.z() + 0.5);
            }
            if (nextLook >= 8 && !player.inWater()) {
                if (++liftTicks <= 32) {
                    return rise(player, item);
                }
                liftTicks = 0;
                invalidSupports = 0;
                nextLook = 0;
                return Controls.look((player.yaw() + 90) % 360, 28).move(true, Explore.jump(player));
            }
            return scan(player);
        }
        var aim = Pos.aim(player, base.x() + 0.5, base.y() + 1.0, base.z() + 0.5);
        if (Mining.aligned(player, aim) && cross != null && Mining.vegetation(cross.block())
                && player.tick() - acquired <= 24) {
            return player.still().mine();
        }
        if (base.matches(cross) && cross.face().equals("up") && Mining.aligned(player, aim)) {
            if (!validSupport(cross.block())) {
                reject(player, base);
                base = null;
                invalidSupports++;
                return player.still();
            }
            if (player.selectedSlot() != item.slot()) {
                return Crafting.equip(player, item.slot());
            }
            station = new Pos(base.x(), base.y() + 1, base.z());
            acquired = player.tick();
            waitUntil = player.tick() + 5;
            placedCount = player.count(block);
            alignedMisses = 0;
            return player.still().interact();
        }
        boolean miss = Mining.aligned(player, aim) && ++alignedMisses >= 4;
        if (miss || player.tick() - acquired > 18) {
            reject(player, base);
            base = null;
            alignedMisses = 0;
            if (++invalidSupports >= 4 && invalidSupports < 6) {
                return scan(player);
            }
        }
        return aim;
    }

    private Controls rise(Observation player, Observation.Stack item) {
        var action = lift.rise(player, item);
        if (action.jump() && player.onGround() && action.pitch() > 85) {
            landing = Pos.feet(player);
            jumpUntil = player.tick() + 10;
        }
        return action;
    }

    Controls finishJump(Observation player) {
        if (landing == null) {
            return null;
        }
        var item = player.find(block::equals);
        if (player.onGround() || player.inWater() || player.tick() > jumpUntil
                || landing.distance(player) > 0.4 || item == null) {
            landing = null;
            return null;
        }
        var action = lift.rise(player, item);
        if (action.use()) {
            station = landing;
            acquired = player.tick();
            waitUntil = acquired + 5;
            placedCount = player.count(block);
            landing = null;
        }
        return action;
    }

    private void reject(Observation player, Pos pos) {
        int count = failCount.merge(pos, 1, Integer::sum);
        int duration = count >= 2 ? 600 : 240;
        avoid.put(pos, player.tick() + duration);
    }

    private boolean seenStationAt(Observation player, Pos pos) {
        var cross = player.view().crosshair();
        if (pos.matches(cross) && cross.block().equals(block)) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (pos.matches(face) && face.block().equals(block)) {
                return true;
            }
        }
        return false;
    }

    private Controls scan(Observation player) {
        nextLook++;
        return Controls.look((player.yaw() + 64) % 360, 55).move(nextLook % 10 == 0, player.inWater());
    }

    private Pos support(Observation player) {
        Pos best = null;
        double cost = Double.POSITIVE_INFINITY;
        avoid.values().removeIf(tick -> tick <= player.tick());
        if (failCount.size() > 64) {
            failCount.keySet().retainAll(avoid.keySet());
        }
        for (var face : player.view().blocks()) {
            if (!face.face().equals("up") || Math.abs(face.y() + 1 - player.y()) > 1.1
                    || !validSupport(face.block())) {
                continue;
            }
            var position = Pos.of(face);
            double distance = position.distance(player);
            if (distance <= 1.02 || distance >= 3.1 || avoid.containsKey(position)) {
                continue;
            }
            int aboveState = spaceAbove(player, position);
            if (aboveState == 2) {
                continue;
            }
            double score = Math.abs(distance - 1.65) + Math.abs(face.y() + 1 - player.y())
                    + (aboveState == 1 ? 2.5 : 0.0);
            if (score < cost) {
                best = position;
                cost = score;
            }
        }
        return best;
    }

    private Pos findGroundCover(Observation player) {
        Pos best = null;
        double cost = Double.POSITIVE_INFINITY;
        for (var face : player.view().blocks()) {
            if (!face.face().equals("up") || !groundCover(face.block())
                    || Math.abs(face.y() - player.y()) > 1.1) {
                continue;
            }
            var position = Pos.of(face);
            double distance = position.distance(player);
            if (distance <= 1.02 || distance >= 3.1 || avoid.containsKey(position)) {
                continue;
            }
            double score = Math.abs(distance - 1.65) + Math.abs(face.y() - player.y());
            if (score < cost) {
                best = position;
                cost = score;
            }
        }
        return best;
    }

    private static int spaceAbove(Observation player, Pos base) {
        Pos above = base.offset(0, 1, 0);
        int state = 0;
        for (var face : player.view().blocks()) {
            if (!above.matches(face)) {
                continue;
            }
            if (Mining.liquid(face.block()) || face.block().endsWith("_leaves") || !Mining.vegetation(face.block())) {
                return 2;
            }
            state = 1;
        }
        return state;
    }

    static boolean validSupport(String block) {
        return Navigator.dryGround(block) && !Mining.vegetation(block) && !partialSurface(block);
    }

    private static boolean groundCover(String block) {
        return block.equals("minecraft:leaf_litter") || block.equals("minecraft:snow")
                || block.equals("minecraft:wildflowers") || block.equals("minecraft:pink_petals")
                || block.equals("minecraft:moss_carpet") || block.equals("minecraft:short_grass")
                || block.equals("minecraft:fern");
    }

    private static boolean partialSurface(String block) {
        return block.equals("minecraft:farmland") || block.equals("minecraft:dirt_path")
                || block.equals("minecraft:lily_pad") || block.equals("minecraft:snow")
                || block.equals("minecraft:leaf_litter") || block.equals("minecraft:moss_carpet")
                || block.equals("minecraft:pink_petals") || block.equals("minecraft:wildflowers")
                || block.equals("minecraft:crafting_table") || block.equals("minecraft:furnace")
                || block.equals("minecraft:chest") || block.equals("minecraft:trapped_chest")
                || block.equals("minecraft:note_block") || block.equals("minecraft:barrel")
                || block.equals("minecraft:cobweb") || block.equals("minecraft:torch")
                || block.equals("minecraft:wall_torch")
                || block.endsWith("_slab") || block.endsWith("_stairs") || block.endsWith("_carpet")
                || block.endsWith("_trapdoor") || block.endsWith("_pressure_plate")
                || block.endsWith("_fence") || block.endsWith("_wall") || block.endsWith("_gate")
                || block.endsWith("_bed") || block.endsWith("_door") || block.endsWith("_pane")
                || block.endsWith("_bars") || block.endsWith("_button") || block.endsWith("_sign")
                || block.endsWith("_rail");
    }

}
