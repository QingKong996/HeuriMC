package dev.heurimc.core;

import dev.heurimc.core.Observation.Stack;

final class Pillar {
    private Pos base;
    private int started;
    private int placed = -10;
    private int height;
    private int shifted;
    private int cleared = -1;
    private Pos checked;
    private int surfaceUntil;
    private int survey;
    private int settleUntil;

    Controls surface(Observation player) {
        if (player.y() < 62) {
            surfaceUntil = 0;
            return climb(player);
        }
        if (player.tick() < surfaceUntil) {
            return null;
        }
        if (player.tick() >= survey && player.onGround() && !player.inWater()) {
            var up = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, up)) {
                return up;
            }
            var feet = Pos.feet(player);
            boolean roof = false;
            for (var face : player.view().blocks()) {
                if (feet.x() == face.x() && feet.z() == face.z() && face.y() > feet.y()
                        && !face.block().endsWith("_leaves")) {
                    roof = true;
                    break;
                }
            }
            if (!roof) {
                surfaceUntil = player.tick() + 600;
                return null;
            }
            survey = player.tick() + 60;
        }
        return climb(player);
    }

    Controls climb(Observation player) {
        if (player.inWater()) {
            base = null;
            return Controls.look(player.yaw(), -82).move(false, true);
        }
        Pos feet = Pos.feet(player);
        if (player.onGround() && feet.y() != height) {
            height = feet.y();
            started = player.tick();
        }
        if (player.tick() - started > 130 && player.onGround()) {
            shifted = player.tick() + 50;
            started = player.tick();
            base = null;
        }
        if (player.tick() < shifted) {
            float yaw = (player.tick() / 180 % 4) * 90;
            if (player.horizontalCollision() && player.view().crosshair() != null) {
                return Mining.breakBlock(player).sneaking();
            }
            return Controls.look(yaw, 12).move(true, false).sneaking();
        }
        if (base == null && player.onGround()) {
            base = feet;
        }
        Stack stack = player.find(Mining::filler);
        if (stack == null) {
            base = null;
            var hit = player.view().crosshair();
            if (hit != null && hit.y() >= feet.y() && !Mining.liquid(hit.block())
                    && !hit.block().equals("minecraft:bedrock")) {
                return Mining.breakBlock(player);
            }
            return Controls.look(player.yaw() + 90, 12);
        }
        return rise(player, stack);
    }

    Controls rise(Observation player, Stack stack) {
        if (base == null || base.distance(player) > 0.85 || player.y() < base.y() - 0.1) {
            base = Pos.feet(player);
        }
        if (player.tick() - placed < 5) {
            return player.still();
        }
        if (player.onGround() && player.y() >= base.y() + 0.95) {
            base = Pos.feet(player);
        }
        if (base.distance(player) > 0.21 && player.onGround()) {
            return base.aim(player).move(true, false).sneaking();
        }
        if (player.onGround() && (!base.equals(checked) || player.tick() > cleared)) {
            var clear = mineAbove(player);
            if (clear != null) {
                return clear;
            }
            checked = base;
            cleared = player.tick() + 18;
        }
        if (stack.slot() != player.selectedSlot()) {
            return Crafting.equip(player, stack.slot());
        }
        var down = Controls.look(player.yaw(), 90);
        if (!Mining.aligned(player, down)) {
            return down;
        }
        var hit = player.view().crosshair();
        if (base.matches(hit) && Mining.vegetation(hit.block())) {
            return player.still().mine();
        }
        if (base.offset(0, -1, 0).matches(hit) && hit.face().equals("up") && !Mining.liquid(hit.block())) {
            if (player.y() >= base.y() + 1.01) {
                placed = player.tick();
                return down.interact();
            }
            return down.move(false, player.onGround());
        }
        if (player.onGround()) {
            base = null;
        }
        return down;
    }

    private Controls mineAbove(Observation player) {
        var up = Controls.look(player.yaw(), -90);
        if (!Mining.aligned(player, up)) {
            return up;
        }
        var hit = player.view().crosshair();
        if (hit != null && Mining.falling(hit.block())) {
            settleUntil = player.tick() + 16;
            return Mining.breakBlock(player);
        }
        if (player.tick() < settleUntil) {
            return up;
        }
        if (hit != null && hit.y() <= player.y() + 3 && !Mining.liquid(hit.block())) {
            return Mining.breakBlock(player);
        }
        return null;
    }
}
