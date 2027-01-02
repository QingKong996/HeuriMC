package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

final class Passage {
    private enum Step { CENTER, HEAD, FEET, FLOOR, EDGE, CROSS }

    private Step step;
    private Pos start;
    private Pos next;
    private int dx, dz;
    private int until;
    private int waitUntil;
    private int centerTicks;
    private int drop;
    private boolean surface;
    private boolean level;
    private Pos gap;

    Pos gap() {
        return gap;
    }

    boolean crossed(Observation player) {
        // The player's center can cross the boundary while the old ledge still supports their feet.
        return step == Step.CROSS && next.distance(player) < 0.33 && player.onGround()
                && (drop == 0 || Math.abs(player.y() - (next.y() - drop)) < 0.55);
    }

    void start(Observation player, double x, double z) {
        start(player, x, z, false);
    }

    void start(Observation player, double x, double z, boolean level) {
        this.level = level;
        start = Pos.feet(player);
        double east = x - start.x() - 0.5;
        double south = z - start.z() - 0.5;
        boolean alongX = Math.abs(east) >= Math.abs(south);
        dx = alongX ? (int) Math.signum(east) : 0;
        dz = alongX ? 0 : (int) Math.signum(south);
        next = start.offset(dx, 0, dz);
        step = Step.CENTER;
        until = player.tick() + (Mining.pick(player) == null ? 720 : 155);
        waitUntil = 0;
        centerTicks = 0;
        gap = null;
        drop = 0;
        surface = false;
    }

    Controls advance(Observation player) {
        return advance(player, null);
    }

    Controls advance(Observation player, Observation.Stack spare) {
        if (player.inWater() || player.inLava() || player.tick() > until
                || start.distance(player) > 1.6 || player.y() - start.y() > 0.55
                || start.y() - player.y() > drop + 0.55) {
            return null;
        }
        if (player.tick() < waitUntil || !player.onGround()) {
            return player.still().sneaking();
        }
        if (step == Step.CENTER) {
            if (start.distance(player) > 0.23 && (!player.horizontalCollision() || ++centerTicks <= 14)) {
                return start.aim(player).move(true, false).sneaking();
            }
            step = Step.HEAD;
        }
        if (step == Step.HEAD || step == Step.FEET) {
            var target = step == Step.HEAD ? next.offset(0, 1, 0) : next;
            var look = target.aim(player).sneaking();
            if (!Mining.aligned(player, look)) {
                return look;
            }
            var hit = player.view().crosshair();
            if (target.matches(hit)) {
                if (!removable(hit) || hazardAbove(player, target)) {
                    return null;
                }
                return Mining.breakBlock(player).sneaking();
            }
            step = step == Step.HEAD ? Step.FEET : Step.FLOOR;
            if (step == Step.FEET) {
                return next.aim(player).sneaking();
            }
            Pos floor = next.offset(0, -1, 0);
            return Pos.aim(player, floor.x() + 0.5, floor.y() + 0.96 - drop, floor.z() + 0.5).sneaking();
        }
        Pos floor = next.offset(0, -1, 0);
        if (step == Step.FLOOR) {
            var look = Pos.aim(player, floor.x() + 0.5, floor.y() + 0.96 - drop, floor.z() + 0.5).sneaking();
            if (!Mining.aligned(player, look)) {
                return look;
            }
            var hit = player.view().crosshair();
            if (floor.offset(0, -drop, 0).matches(hit)) {
                if (drop == 0 && hit.block().equals("minecraft:water") && hit.face().equals("up")
                        && player.count(Mining::filler) > 0) {
                    gap = floor;
                    step = Step.EDGE;
                    surface = true;
                    return look;
                }
                if (Mining.vegetation(hit.block()) && !Navigator.dryGround(hit.block())) {
                    return player.still().mine().sneaking();
                }
                if (!hit.face().equals("up") || !Navigator.dryGround(hit.block())) {
                    return null;
                }
                step = Step.CROSS;
            } else if (next.matches(hit) || next.offset(0, 1, 0).matches(hit)) {
                if (Mining.vegetation(hit.block())) {
                    return player.still().mine().sneaking();
                }
                return null;
            } else if (!level && drop < 2 && !player.dimension().equals("minecraft:the_nether")) {
                drop++;
                return look;
            } else {
                drop = 0;
                gap = floor;
                step = Step.EDGE;
                return look;
            }
        }
        if (step == Step.EDGE) {
            return extend(player, floor, spare);
        }
        if (crossed(player)) {
            return null;
        }
        var action = Controls.look(next.aim(player).yaw(), 44).move(drop == 0 || next.distance(player) > 0.16, false);
        return drop > 0 || gap == null && !surface && next.distance(player) > 0.42 ? action : action.sneaking();
    }

    private Controls extend(Observation player, Pos floor, Observation.Stack spare) {
        boolean nether = player.dimension().equals("minecraft:the_nether");
        var material = nether ? player.find(item -> Mining.filler(item) && !Crafting.cobble(item) && !Mining.wartBlock(item)
                && !item.equals("minecraft:netherrack") && !item.equals("minecraft:dirt")) : null;
        if (material == null && nether && player.count(Crafting::cobble) > 5) {
            material = player.find(Crafting::cobble);
        }
        if (material == null) {
            material = player.find(item -> Mining.filler(item) && !Crafting.cobble(item));
        }
        if (material == null && nether) {
            material = player.find(Crafting::cobble);
        }
        if (material == null) {
            material = player.find(Mining::filler);
        }
        if (spare != null) {
            material = spare;
        } else if (material == null) {
            return null;
        }
        double progress = (player.x() - start.x() - 0.5) * dx + (player.z() - start.z() - 0.5) * dz;
        if (progress < 0.65) {
            return next.aim(player).move(true, false).sneaking();
        }
        var support = start.offset(0, -1, 0);
        // Aim above the visible waterline so the first hit is the edge of our footing.
        var look = Pos.aim(player, support.x() + 0.5 + dx * 0.5, support.y() + (surface ? 0.96 : 0.55),
                support.z() + 0.5 + dz * 0.5).sneaking();
        if (!Mining.aligned(player, look)) {
            return look;
        }
        var hit = player.view().crosshair();
        if (floor.matches(hit) && Navigator.dryGround(hit.block())) {
            step = Step.CROSS;
            return look;
        }
        if (!support.matches(hit) || !floor.equals(Pos.adjacent(hit))) {
            return null;
        }
        if (material.slot() != player.selectedSlot()) {
            return Crafting.equip(player, material.slot()).sneaking();
        }
        waitUntil = player.tick() + 5;
        step = Step.FLOOR;
        return look.interact();
    }

    private static boolean hazardAbove(Observation player, Pos target) {
        Pos above = target.offset(0, 1, 0);
        for (var block : player.view().blocks()) {
            if (above.matches(block) && Mining.liquid(block.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean removable(BlockFace face) {
        String block = face.block();
        return Mining.vegetation(block) || block.equals("minecraft:iron_bars") || block.endsWith("_door")
                || block.endsWith("_fence") || block.equals("minecraft:pointed_dripstone")
                || Navigator.dryGround(block) && !block.equals("minecraft:bedrock") && !block.endsWith("obsidian");
    }
}
