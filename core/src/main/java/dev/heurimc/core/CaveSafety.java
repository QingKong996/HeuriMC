package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class CaveSafety {
    private final Map<Pos, Integer> floor = new HashMap<>();
    private final Map<Pos, Integer> cliff = new HashMap<>();
    private final Map<Pos, Integer> blockedAnchors = new HashMap<>();
    private Pos anchor;
    private int outside;
    private int anchorStall;
    private double anchorBest = Double.POSITIVE_INFINITY;
    private int seen = -100;
    private float lastHealth = 20;
    private int lastGround = -100;
    private int lastJump = -100;
    private int dislodged;
    private double groundX;
    private double groundZ;
    private int groundY;
    private double prevX;
    private double prevZ;
    private boolean hasPrev;

    Controls guard(Observation player, Controls action) {
        int tick = player.tick();
        if (player.inWater() || player.inLava()) {
            dislodged = 0;
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            lastHealth = player.health();
            hasPrev = false;
            return record(action, tick);
        }
        double vx = hasPrev ? player.x() - prevX : 0;
        double vz = hasPrev ? player.z() - prevZ : 0;
        prevX = player.x();
        prevZ = player.z();
        hasPrev = true;
        var feet = Pos.feet(player);
        if (player.y() > 57) {
            if (tick - seen > 25) {
                floor.clear();
                cliff.clear();
                blockedAnchors.clear();
                anchor = null;
                outside = 0;
                dislodged = 0;
                lastGround = -100;
                lastJump = -100;
            }
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            seen = tick;
            if (tick % 32 == 0) {
                floor.values().removeIf(until -> until < tick);
                cliff.values().removeIf(until -> until < tick);
                blockedAnchors.values().removeIf(until -> until < tick);
            }
            if (player.onGround()) {
                observe(player, feet, tick);
                if (action.attack() && player.view().crosshair() != null) {
                    floor.remove(Pos.of(player.view().crosshair()));
                }
            }
            lastHealth = player.health();
            return record(guardSurface(player, feet, action, tick), tick);
        }
        boolean hit = tick - seen <= 25 && player.health() < lastHealth - 0.05f && !player.burning();
        boolean shoved = tick - lastGround == 1 && !player.onGround() && tick - lastJump > 2
                && player.y() > groundY + 0.05
                && Math.hypot(player.x() - groundX, player.z() - groundZ) > 0.28;
        if ((hit || shoved) && tick - lastGround < 5) {
            dislodged = tick + 24;
        }
        lastHealth = player.health();
        if (!player.onGround()) {
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            if (tick < dislodged && lastGround >= 0 && action.click() == null) {
                double dist = Math.hypot(groundX - player.x(), groundZ - player.z());
                int projX = (int) Math.floor(player.x() + vx * 3.0);
                int projZ = (int) Math.floor(player.z() + vz * 3.0);
                boolean unsafeHere = !hasSafeFloor(feet.x(), groundY, feet.z(), tick);
                boolean unsafeProj = !hasSafeFloor(projX, groundY, projZ, tick);
                if (player.y() >= groundY - 0.5 && dist < 3.4
                        && (unsafeHere || unsafeProj)
                        && (dist > 0.14 || Math.hypot(vx, vz) > 0.08)) {
                    return record(Pos.aim(player, groundX, groundY, groundZ).pitch(42).run(), tick);
                }
            }
            return record(action, tick);
        }
        if (tick - seen > 25) {
            floor.clear();
            cliff.clear();
            blockedAnchors.clear();
            anchor = null;
            outside = 0;
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            dislodged = 0;
        }
        seen = tick;
        if (tick % 32 == 0) {
            floor.values().removeIf(until -> until < tick);
            cliff.values().removeIf(until -> until < tick);
            blockedAnchors.values().removeIf(until -> until < tick);
        }
        observe(player, feet, tick);
        lastGround = tick;
        groundX = player.x();
        groundZ = player.z();
        groundY = feet.y();
        var below = feet.offset(0, -1, 0);
        if (Math.abs(player.x() - feet.x() - 0.5) < 0.2 && Math.abs(player.z() - feet.z() - 0.5) < 0.2) {
            floor.put(below, tick + 24);
        }
        boolean supported = floor.getOrDefault(below, -1) >= tick;
        if (action.attack() && player.view().crosshair() != null) {
            floor.remove(Pos.of(player.view().crosshair()));
        }
        boolean moving = action.forward() || action.backward();
        boolean threat = combatActive(player);
        if (supported) {
            outside = 0;
            anchor = feet;
            blockedAnchors.remove(feet);
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
        } else if (!threat && ++outside > 16 && !action.use() && !action.attack() && action.click() == null) {
            if (anchor != null && feet.y() == anchor.y() && !anchor.equals(feet)
                    && blockedAnchors.getOrDefault(anchor, -1) < tick
                    && !solidAt(player, anchor.x(), anchor.y(), anchor.z())
                    && !solidAt(player, anchor.x(), anchor.y() + 1, anchor.z())) {
                double dist = anchor.distance(player);
                if (dist < 1.16 && dist > 0.45) {
                    if (dist + 0.03 < anchorBest) {
                        anchorBest = dist;
                        anchorStall = 0;
                    } else if (++anchorStall >= 12) {
                        blockedAnchors.put(anchor, tick + 120);
                        anchor = null;
                        anchorStall = 0;
                        anchorBest = Double.POSITIVE_INFINITY;
                        return record(Controls.look(player.yaw(), 90).sneaking(), tick);
                    }
                    return record(anchor.aim(player).move(true, false).sneaking(), tick);
                }
            }
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            boolean foundAnchor = false;
            if (player.pitch() > 65) {
                Pos bestAnchor = null;
                double bestOffset = Double.POSITIVE_INFINITY;
                for (var face : player.view().blocks()) {
                    if (face.face().equals("up") && Navigator.dryGround(face.block()) && face.y() == feet.y() - 1
                            && Math.abs(face.x() + 0.5 - player.x()) < 0.81
                            && Math.abs(face.z() + 0.5 - player.z()) < 0.81) {
                        var cand = Pos.of(face).offset(0, 1, 0);
                        if (cand.equals(feet) || blockedAnchors.getOrDefault(cand, -1) >= tick
                                || solidAt(player, cand.x(), cand.y(), cand.z())
                                || solidAt(player, cand.x(), cand.y() + 1, cand.z())) {
                            continue;
                        }
                        double offset = Math.max(Math.abs(face.x() + 0.5 - player.x()),
                                Math.abs(face.z() + 0.5 - player.z()));
                        if (offset < bestOffset) {
                            bestOffset = offset;
                            bestAnchor = cand;
                        }
                    }
                }
                if (bestAnchor != null) {
                    anchor = bestAnchor;
                    foundAnchor = true;
                }
            }
            if (!foundAnchor && moving && outside % 8 == 0) {
                return record(Controls.look(player.yaw(), 90).sneaking(), tick);
            }
        } else {
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
        }
        if (action.click() != null || action.sneak() && !(moving && action.jump())) {
            return record(action, tick);
        }
        if (!moving) {
            var hitFace = player.view().crosshair();
            boolean menu = action.use() && hitFace != null && (hitFace.block().equals("minecraft:crafting_table")
                    || hitFace.block().equals("minecraft:furnace") || hitFace.block().equals("minecraft:chest"));
            return record(supported || action.jump() || menu ? action : action.sneaking(), tick);
        }
        double dir = action.backward() ? -1.0 : 1.0;
        double yaw = Math.toRadians(action.yaw());
        double sx = -Math.sin(yaw) * dir;
        double sz = Math.cos(yaw) * dir;
        int x = (int) Math.floor(player.x() + sx * 0.7);
        int z = (int) Math.floor(player.z() + sz * 0.7);
        if (action.jump()) {
            if (safeJump(player, feet, sx, sz, x, z, tick)) {
                return record(action, tick);
            }
            return record(groundSneak(action), tick);
        }
        for (int dy = 1; dy <= 3; dy++) {
            if (floor.getOrDefault(new Pos(x, feet.y() - dy, z), -1) >= tick) {
                return record(action, tick);
            }
        }
        return record(action.sneaking(), tick);
    }

    private void observe(Observation player, Pos feet, int tick) {
        for (var face : player.view().blocks()) {
            int dx = Math.abs(feet.x() - face.x());
            int dz = Math.abs(feet.z() - face.z());
            if (dx > 4 || dz > 4) {
                continue;
            }
            Pos col = new Pos(face.x(), feet.y(), face.z());
            if (face.block().equals("minecraft:water")) {
                floor.remove(Pos.of(face));
                cliff.remove(col);
                continue;
            }
            if (Mining.liquid(face.block())) {
                floor.remove(Pos.of(face));
                continue;
            }
            if (face.face().equals("up") && Navigator.dryGround(face.block())) {
                if (face.y() <= feet.y() && face.y() >= feet.y() - 3) {
                    if (dx <= 2 && dz <= 2) {
                        floor.put(Pos.of(face), tick + 24);
                    }
                    cliff.remove(col);
                } else if (face.y() <= feet.y() - 5 && !hasSafeFloor(face.x(), feet.y(), face.z(), tick)) {
                    cliff.put(col, tick + 25);
                }
            }
        }
    }

    private Controls guardSurface(Observation player, Pos feet, Controls action, int tick) {
        if (!player.onGround() || action.click() != null) {
            return action;
        }
        boolean moving = action.forward() || action.backward();
        if (!moving || action.sneak() && !action.jump()) {
            return action;
        }
        double dir = action.backward() ? -1.0 : 1.0;
        double yaw = Math.toRadians(action.yaw());
        double sx = -Math.sin(yaw) * dir;
        double sz = Math.cos(yaw) * dir;
        int x1 = (int) Math.floor(player.x() + sx * 0.75);
        int z1 = (int) Math.floor(player.z() + sz * 0.75);
        if (isCliffColumn(player, x1, feet.y(), z1, tick)) {
            return groundSneak(action);
        }
        if (action.jump()) {
            if (stepUpAhead(player, feet, sx, sz, x1, z1, tick)) {
                return action;
            }
            int x2 = (int) Math.floor(player.x() + sx * 1.4);
            int z2 = (int) Math.floor(player.z() + sz * 1.4);
            int x3 = (int) Math.floor(player.x() + sx * 2.0);
            int z3 = (int) Math.floor(player.z() + sz * 2.0);
            if (isCliffColumn(player, x2, feet.y(), z2, tick)
                    || isCliffColumn(player, x3, feet.y(), z3, tick)) {
                return groundSneak(action);
            }
            boolean openLanding = !hasSafeFloor(x2, feet.y(), z2, tick)
                    || !hasSafeFloor(x3, feet.y(), z3, tick);
            if (openLanding && cliffConeAhead(player, feet, sx, sz)) {
                return groundSneak(action);
            }
        }
        return action;
    }

    private static boolean cliffConeAhead(Observation player, Pos feet, double sx, double sz) {
        boolean deepSeen = false;
        for (var face : player.view().blocks()) {
            double dx = face.x() + 0.5 - player.x();
            double dz = face.z() + 0.5 - player.z();
            double along = dx * sx + dz * sz;
            double lateral = Math.abs(dx * sz - dz * sx);
            if (along < 0.5 || along > 5.2 || lateral > 1.25) {
                continue;
            }
            if (face.block().equals("minecraft:water")) {
                return false;
            }
            if (along >= 1.0 && face.face().equals("up") && Navigator.dryGround(face.block())
                    && face.y() <= feet.y() - 5) {
                deepSeen = true;
            }
        }
        return deepSeen;
    }

    private boolean isCliffColumn(Observation player, int x, int feetY, int z, int tick) {
        if (hasSafeFloor(x, feetY, z, tick)) {
            return false;
        }
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z) {
                if (face.block().equals("minecraft:water")) {
                    return false;
                }
                if (face.face().equals("up") && Navigator.dryGround(face.block())
                        && face.y() <= feetY && face.y() >= feetY - 3) {
                    return false;
                }
            }
        }
        return cliff.getOrDefault(new Pos(x, feetY, z), -1) >= tick;
    }

    private boolean safeJump(Observation player, Pos feet, double sx, double sz, int x, int z, int tick) {
        if (stepUpAhead(player, feet, sx, sz, x, z, tick)) {
            return true;
        }
        if (hasLiquidOrCliff(player, feet, x, z, tick)) {
            return false;
        }
        int x2 = (int) Math.floor(player.x() + sx * 1.5);
        int z2 = (int) Math.floor(player.z() + sz * 1.5);
        int x3 = (int) Math.floor(player.x() + sx * 2.1);
        int z3 = (int) Math.floor(player.z() + sz * 2.1);
        return hasLanding(x, feet.y(), z, tick)
                && hasLanding(x2, feet.y(), z2, tick)
                && hasLanding(x3, feet.y(), z3, tick)
                && !hasLiquidOrCliff(player, feet, x2, z2, tick)
                && !hasLiquidOrCliff(player, feet, x3, z3, tick);
    }

    private boolean stepUpAhead(Observation player, Pos feet, double sx, double sz, int x, int z, int tick) {
        if (solidAt(player, feet.x(), feet.y() + 2, feet.z())) {
            return false;
        }
        int tx = x;
        int tz = z;
        if (tx == feet.x() && tz == feet.z()) {
            tx = (int) Math.floor(player.x() + sx * 1.0);
            tz = (int) Math.floor(player.z() + sz * 1.0);
        }
        if (tx == feet.x() && tz == feet.z()) {
            return false;
        }
        return floor.getOrDefault(new Pos(tx, feet.y(), tz), -1) >= tick
                && !solidAt(player, tx, feet.y() + 1, tz)
                && !solidAt(player, tx, feet.y() + 2, tz);
    }

    private boolean hasLanding(int x, int feetY, int z, int tick) {
        for (int dy = 0; dy <= 2; dy++) {
            if (floor.getOrDefault(new Pos(x, feetY - dy, z), -1) >= tick) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSafeFloor(int x, int feetY, int z, int tick) {
        for (int dy = 0; dy <= 3; dy++) {
            if (floor.getOrDefault(new Pos(x, feetY - dy, z), -1) >= tick) {
                return true;
            }
        }
        return false;
    }

    private boolean hasLiquidOrCliff(Observation player, Pos feet, int x, int z, int tick) {
        if (cliff.getOrDefault(new Pos(x, feet.y(), z), -1) >= tick) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() <= feet.y() && face.y() >= feet.y() - 3
                    && Mining.liquid(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean solidAt(Observation player, int x, int y, int z) {
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.y() == y && face.z() == z
                    && !Mining.liquid(face.block()) && !Mining.vegetation(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean combatActive(Observation player) {
        if (Combat.immediateThreat(player)) {
            return true;
        }
        for (var entity : player.view().entities()) {
            if (entity.item() != null) {
                continue;
            }
            double range = switch (entity.type()) {
                case "minecraft:skeleton", "minecraft:stray", "minecraft:bogged",
                        "minecraft:witch", "minecraft:pillager", "minecraft:parched" -> 11.0;
                case "minecraft:creeper" -> 7.0;
                case "minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk",
                        "minecraft:spider", "minecraft:cave_spider", "minecraft:drowned",
                        "minecraft:slime", "minecraft:silverfish", "minecraft:frostbite" -> 5.5;
                default -> 0;
            };
            if (range > 0 && entity.distance(player) < range) {
                return true;
            }
        }
        return false;
    }

    private static Controls groundSneak(Controls action) {
        return new Controls(action.yaw(), action.pitch(), action.forward(), action.backward(),
                false, false, true, action.attack(), action.use(), action.hotbar(), action.click());
    }

    private Controls record(Controls action, int tick) {
        if (action.jump()) {
            lastJump = tick;
        }
        return action;
    }
}
