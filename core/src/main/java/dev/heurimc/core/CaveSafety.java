package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class CaveSafety {
    private final Map<Pos, Integer> floor = new HashMap<>();
    private Pos anchor;
    private int outside;
    private int seen = -100;

    Controls guard(Observation player, Controls action) {
        int tick = player.tick();
        if (!player.onGround() || player.inWater() || player.inLava() || player.y() > 57) {
            return action;
        }
        if (tick - seen > 25) {
            floor.clear();
            anchor = null;
            outside = 0;
        }
        seen = tick;
        if (tick % 32 == 0) {
            floor.values().removeIf(until -> until < tick);
        }
        var feet = Pos.feet(player);
        for (var face : player.view().blocks()) {
            if (Math.abs(feet.x() - face.x()) > 2 || Math.abs(feet.z() - face.z()) > 2
                    || face.y() > feet.y() || face.y() < feet.y() - 3) {
                continue;
            }
            if (face.face().equals("up") && Navigator.dryGround(face.block())) {
                floor.put(Pos.of(face), tick + 24);
            } else if (Mining.liquid(face.block())) {
                floor.remove(Pos.of(face));
            }
        }
        var below = feet.offset(0, -1, 0);
        if (Math.abs(player.x() - feet.x() - 0.5) < 0.2 && Math.abs(player.z() - feet.z() - 0.5) < 0.2) {
            floor.put(below, tick + 24);
        }
        boolean supported = floor.getOrDefault(below, -1) >= tick;
        if (action.attack() && player.view().crosshair() != null) {
            floor.remove(Pos.of(player.view().crosshair()));
        }
        boolean moving = action.forward() || action.backward();
        if (supported) {
            outside = 0;
            anchor = feet;
        } else if (++outside > 16 && !action.use() && !action.attack() && action.click() == null) {
            if (anchor != null && feet.y() == anchor.y() && !anchor.equals(feet)
                    && anchor.distance(player) < 1.16 && anchor.distance(player) > 0.45) {
                return anchor.aim(player).move(true, false).sneaking();
            }
            if (moving && outside % 8 == 0) {
                return Controls.look(player.yaw(), 90).sneaking();
            }
            if (player.pitch() > 65) {
                for (var face : player.view().blocks()) {
                    if (face.face().equals("up") && Navigator.dryGround(face.block()) && face.y() == feet.y() - 1
                            && Math.abs(face.x() + 0.5 - player.x()) < 0.81
                            && Math.abs(face.z() + 0.5 - player.z()) < 0.81) {
                        anchor = Pos.of(face).offset(0, 1, 0);
                        break;
                    }
                }
            }
        }
        if (action.sneak() || action.click() != null) {
            return action;
        }
        if (!moving) {
            var hit = player.view().crosshair();
            boolean menu = action.use() && hit != null && (hit.block().equals("minecraft:crafting_table")
                    || hit.block().equals("minecraft:furnace") || hit.block().equals("minecraft:chest"));
            return supported || action.jump() || menu ? action : action.sneaking();
        }
        double step = action.backward() ? -0.7 : 0.7;
        double yaw = Math.toRadians(action.yaw());
        int x = (int) Math.floor(player.x() - Math.sin(yaw) * step);
        int z = (int) Math.floor(player.z() + Math.cos(yaw) * step);
        for (int dy = action.jump() ? 0 : 1; dy <= 3; dy++) {
            if (floor.getOrDefault(new Pos(x, feet.y() - dy, z), -1) >= tick) {
                return action;
            }
        }
        return action.jump() && supported && player.horizontalCollision() ? action : action.sneaking();
    }
}
