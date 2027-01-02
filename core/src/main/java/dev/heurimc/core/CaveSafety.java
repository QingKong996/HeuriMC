package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class CaveSafety {
    private final Map<Pos, Integer> floor = new HashMap<>();
    private final Map<Pos, Integer> cliff = new HashMap<>();
    private final Map<Pos, Integer> mined = new HashMap<>();
    private final Map<Pos, Integer> blockedAnchors = new HashMap<>();
    private Pos bank;
    private int bankSeen;
    private Pos lastFoot;
    private Pos prevFoot;
    private int prevFootSeen;
    private Pos cut;
    private int cutAt;
    private boolean cutFalling;
    private Pos settling;
    private int settleUntil;
    private Pos evacuateFrom;
    private int evacuateUntil;
    private int evacuateStall;
    private Pos cactus;
    private int cactusUntil;
    private int lavaSeen = -1;
    private Pos anchor;
    private int outside;
    private int crouchedUntil = -100;
    private int anchorStall;
    private double anchorBest = Double.POSITIVE_INFINITY;
    private int seen = -100;
    private float lastHealth = 20;
    private int lastGround = -100;
    private int lastJump = -100;
    private int lastCombat = -100;
    private int crouchPinTicks;
    private double crouchPinX = Double.NaN;
    private double crouchPinZ = Double.NaN;
    private int dislodged;
    private boolean dislodgedAir;
    private double groundX;
    private double groundZ;
    private double groundExactY;
    private int groundY;
    private double prevX;
    private double prevZ;
    private boolean hasPrev;

    Controls guard(Observation player, Controls action) {
        int tick = player.tick();
        if (player.inWater() || player.inLava()) {
            dislodged = 0;
            dislodgedAir = false;
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            evacuateFrom = null;
            evacuateUntil = 0;
            evacuateStall = 0;
            lastHealth = player.health();
            hasPrev = false;
            return record(swimFromGap(player, action, tick), tick);
        }
        double vx = hasPrev ? player.x() - prevX : 0;
        double vz = hasPrev ? player.z() - prevZ : 0;
        prevX = player.x();
        prevZ = player.z();
        hasPrev = true;
        var feet = Pos.feet(player);
        boolean centered = Math.abs(player.x() - feet.x() - 0.5) < 0.2 && Math.abs(player.z() - feet.z() - 0.5) < 0.2;
        if (player.onGround()) {
            if (player.eyeY() - player.y() < 1.45) {
                crouchedUntil = tick + 3;
            }
            // Inventory actions can otherwise release crouch while we still have momentum at a lip.
            if (action.click() != null && !centered && player.eyeY() - player.y() < 1.45) {
                action = action.sneaking();
            }
            if (tick % 32 == 0) {
                mined.values().removeIf(until -> until < tick);
            }
            boolean lastSafe = lastFoot != null && (lastFoot.x() != feet.x() || lastFoot.z() != feet.z())
                    && Math.abs(lastFoot.x() - feet.x()) + Math.abs(lastFoot.z() - feet.z()) == 1
                    && Math.abs(lastFoot.y() - feet.y()) <= 2
                    && !minedGap(lastFoot.x(), lastFoot.y(), lastFoot.z(), tick)
                    && (evacuateFrom == null || lastFoot.x() != evacuateFrom.x() || lastFoot.z() != evacuateFrom.z())
                    && (settling == null || tick >= settleUntil
                    || lastFoot.x() != settling.x() || lastFoot.z() != settling.z());
            if (lastSafe) {
                prevFoot = lastFoot;
                prevFootSeen = tick;
            }
            lastFoot = feet;
            if (centered) {
                bank = feet;
                bankSeen = tick;
            }
            action = waitForSand(player, feet, action, tick);
            var evade = evacuateSand(player, feet, tick);
            if (evade != null) {
                observe(player, feet, tick);
                seen = tick;
                lastGround = tick;
                groundX = player.x();
                groundZ = player.z();
                groundExactY = player.y();
                groundY = feet.y();
                lastHealth = player.health();
                return record(evade, tick);
            }
        } else if (buriedInFalling(player, feet)) {
            var evade = evacuateSand(player, feet, tick);
            if (evade != null) {
                lastHealth = player.health();
                return record(evade, tick);
            }
        }
        if (player.y() > 57) {
            if (tick - seen > 25) {
                floor.clear();
                cliff.clear();
                blockedAnchors.clear();
                anchor = null;
                outside = 0;
                dislodged = 0;
                dislodgedAir = false;
                lastGround = -100;
                lastJump = -100;
                lastCombat = -100;
                crouchPinTicks = 0;
                crouchPinX = Double.NaN;
                crouchPinZ = Double.NaN;
            }
            if (combatActive(player) || tick - seen <= 25 && player.health() < lastHealth - 0.05f
                    && !player.burning() && !player.freezing()) {
                lastCombat = tick;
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
                rememberCut(player, feet, action, tick);
            }
            lastHealth = player.health();
            return record(guardSurface(player, feet, action, tick), tick);
        }
        boolean hit = tick - seen <= 25 && player.health() < lastHealth - 0.05f && !player.burning();
        boolean shoved = tick - lastGround == 1 && !player.onGround() && tick - lastJump > 2
                && player.y() > groundExactY + 0.05
                && Math.hypot(player.x() - groundX, player.z() - groundZ) > 0.10;
        if ((hit || shoved) && tick - lastGround < 5) {
            dislodged = tick + 24;
            dislodgedAir = !player.onGround();
        }
        lastHealth = player.health();
        if (!player.onGround()) {
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
            if (tick < dislodged) {
                dislodgedAir = true;
            }
            if (tick < dislodged && lastGround >= 0 && action.click() == null) {
                observe(player, new Pos(feet.x(), groundY, feet.z()), tick);
                double dist = Math.hypot(groundX - player.x(), groundZ - player.z());
                int projX = (int) Math.floor(player.x() + vx * 3.0);
                int projZ = (int) Math.floor(player.z() + vz * 3.0);
                boolean unsafeHere = !hasSafeFloor(feet.x(), groundY, feet.z(), tick);
                boolean unsafeProj = !hasSafeFloor(projX, groundY, projZ, tick);
                if (player.y() >= groundY - 0.5 && dist < 3.4
                        && (unsafeHere || unsafeProj)
                        && (dist > 0.14 || Math.hypot(vx, vz) > 0.08)) {
                    boolean shieldHold = action.use() && player.equipped("minecraft:shield");
                    boolean realDrop = player.y() < groundY - 0.05
                            || minedGap(feet.x(), groundY, feet.z(), tick)
                            || minedGap(projX, groundY, projZ, tick)
                            || hasLiquidOrCliff(player, new Pos(feet.x(), groundY, feet.z()), feet.x(), feet.z(), tick)
                            || hasLiquidOrCliff(player, new Pos(feet.x(), groundY, feet.z()), projX, projZ, tick);
                    if ((shieldHold || combatActive(player)) && !realDrop) {
                        return record(action, tick);
                    }
                    var recovery = regainFooting(player, tick);
                    if (!unsafeHere && shieldHold
                            && Math.abs(Math.IEEEremainder(recovery.yaw() - action.yaw(), 360)) < 45
                            && player.inventory().stream().anyMatch(stack -> stack.slot() == player.selectedSlot()
                            && stack.item().endsWith("_sword"))) {
                        return record(recovery.interact(), tick);
                    }
                    return record(recovery, tick);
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
            dislodgedAir = false;
        }
        boolean landing = dislodgedAir && tick < dislodged && tick - lastGround <= 12
                && groundY == feet.y() && action.click() == null;
        if (dislodged > 0 && (dislodgedAir || tick > dislodged - 20)) {
            dislodged = 0;
            dislodgedAir = false;
        }
        seen = tick;
        if (tick % 32 == 0) {
            floor.values().removeIf(until -> until < tick);
            cliff.values().removeIf(until -> until < tick);
            blockedAnchors.values().removeIf(until -> until < tick);
        }
        observe(player, feet, tick);
        // Horizontal motion can carry us just beyond the lip on the very tick we touch down.
        if (landing && !hasSafeFloor(feet.x(), feet.y(), feet.z(), tick)) {
            var tile = overlappingFloor(player, groundX, groundY, groundZ, tick);
            if (tile != null && tile.distance(player) < 1.1
                    && (player.x() - tile.x() - 0.5) * vx + (player.z() - tile.z() - 0.5) * vz > 0.01
                    && !solidAt(player, tile.x(), tile.y(), tile.z())
                    && !solidAt(player, tile.x(), tile.y() + 1, tile.z())) {
                var turn = tile.aim(player).pitch(42).move(true, false);
                boolean pastEdge = Math.abs(tile.x() + 0.5 - player.x()) >= 0.8
                        || Math.abs(tile.z() + 0.5 - player.z()) >= 0.8;
                action = pastEdge ? turn.run() : turn.sneaking();
                centered = false;
            }
        }
        lastGround = tick;
        groundX = player.x();
        groundZ = player.z();
        groundExactY = player.y();
        groundY = feet.y();
        var below = feet.offset(0, -1, 0);
        if (centered) {
            floor.put(below, tick + 24);
        }
        boolean supported = floor.getOrDefault(below, -1) >= tick;
        rememberCut(player, feet, action, tick);
        boolean moving = action.forward() || action.backward();
        boolean threat = combatActive(player);
        boolean stalled = threat && !supported && moving && !action.jump() && !player.horizontalCollision()
                && Math.hypot(vx, vz) < 0.025 && player.view().targeted() == null && !Combat.immediateThreat(player);
        if (supported) {
            outside = 0;
            anchor = feet;
            blockedAnchors.remove(feet);
            anchorStall = 0;
            anchorBest = Double.POSITIVE_INFINITY;
        } else if ((!threat || stalled) && ++outside > 16 && !action.use() && !action.attack() && action.click() == null) {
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
        if (action.click() != null || player.freezing() || action.sneak() && !(moving && action.jump())) {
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
        for (int dy = 0; dy <= 3; dy++) {
            if (floor.getOrDefault(new Pos(x, feet.y() - dy, z), -1) >= tick) {
                return record(action, tick);
            }
        }
        if (player.burning() && !player.inLava() && !lavaNearAhead(player, feet, x, z)
                && (waterBelow(player, x, feet.y(), z)
                || waterBelow(player, (int) Math.floor(player.x() + sx * 1.4), feet.y(),
                (int) Math.floor(player.z() + sz * 1.4)))) {
            return record(action, tick);
        }
        return record(action.sneaking(), tick);
    }

    private Controls regainFooting(Observation player, int tick) {
        // The last grounded position can already be hanging off a corner while sneaking.
        int x = (int) Math.floor(groundX);
        int z = (int) Math.floor(groundZ);
        if (floor.getOrDefault(new Pos(x, groundY - 1, z), -1) < tick) {
            Pos best = null;
            for (var face : player.view().blocks()) {
                if (face.y() == groundY - 1 && face.face().equals("up") && Navigator.dryGround(face.block())
                        && Math.abs(face.x() + 0.5 - groundX) < 0.81 && Math.abs(face.z() + 0.5 - groundZ) < 0.81) {
                    var tile = Pos.of(face).offset(0, 1, 0);
                    if (best == null || tile.distance(player) < best.distance(player)) {
                        best = tile;
                    }
                }
            }
            if (best == null) {
                best = overlappingFloor(player, groundX, groundY, groundZ, tick);
            }
            if (best != null) {
                return best.aim(player).pitch(42).run();
            }
        }
        return Pos.aim(player, groundX, groundY, groundZ).pitch(42).run();
    }

    private Pos overlappingFloor(Observation player, double x, int y, double z, int tick) {
        Pos best = null;
        for (var entry : floor.entrySet()) {
            var pos = entry.getKey();
            if (entry.getValue() >= tick && pos.y() == y - 1
                    && Math.abs(pos.x() + 0.5 - x) < 0.81 && Math.abs(pos.z() + 0.5 - z) < 0.81) {
                var tile = pos.offset(0, 1, 0);
                if (best == null || tile.distance(player) < best.distance(player)) {
                    best = tile;
                }
            }
        }
        return best;
    }

    private void rememberCut(Observation player, Pos feet, Controls action, int tick) {
        var hit = player.view().crosshair();
        if (!action.attack() || hit == null || player.view().targeted() != null) {
            return;
        }
        cut = Pos.of(hit);
        cutAt = tick;
        cutFalling = Mining.falling(hit.block());
        floor.remove(cut);
        if (cut.y() == feet.y() - 1 && Navigator.dryGround(hit.block())) {
            // The bottom of a newly opened shaft can be outside the view entirely.
            mined.put(cut, tick + 180);
        }
    }

    private boolean minedGap(int x, int feetY, int z, int tick) {
        return !mined.isEmpty() && mined.getOrDefault(new Pos(x, feetY - 1, z), -1) >= tick
                && !hasSafeFloor(x, feetY, z, tick);
    }

    private Controls swimFromGap(Observation player, Controls action, int tick) {
        if (!player.inWater() || player.inLava() || player.onGround() || bank == null || tick - bankSeen > 60
                || player.air() < 275 || action.click() != null || !player.menu().kind().equals("inventory")
                || player.y() > bank.y() + 0.05 || player.y() < bank.y() - 1.4 || bank.distance(player) > 2.1
                || action.attack() && player.y() >= bank.y()) {
            return action;
        }
        var feet = Pos.feet(player);
        if (!minedGap(feet.x(), bank.y(), feet.z(), tick) || mined.getOrDefault(bank.offset(0, -1, 0), -1) >= tick) {
            return action;
        }
        // Get back over the last dry tile before a current carries us out of the water column.
        return bank.aim(player).pitch(-12).move(true, true);
    }

    private Controls waitForSand(Observation player, Pos feet, Controls action, int tick) {
        if (cut != null && tick - cutAt <= 5 && cut.y() >= feet.y() && cut.y() <= feet.y() + 3) {
            boolean triggered = cutFalling && !cut.matches(player.view().crosshair());
            if (!triggered) {
                var hit = player.view().crosshair();
                if (hit != null && hit.x() == cut.x() && hit.z() == cut.z()
                        && hit.y() >= cut.y() + 1 && hit.y() <= cut.y() + 6
                        && hit.face().equals("down") && Mining.falling(hit.block())) {
                    triggered = true;
                }
            }
            if (!triggered) {
                for (var face : player.view().blocks()) {
                    if (face.x() == cut.x() && face.z() == cut.z()
                            && face.y() >= cut.y() + 1 && face.y() <= cut.y() + 6
                            && face.face().equals("down") && Mining.falling(face.block())) {
                        triggered = true;
                        break;
                    }
                }
            }
            if (triggered) {
                settling = cut;
                settleUntil = Math.max(settleUntil, tick + 24);
                if (cut.x() == feet.x() && cut.z() == feet.z()) {
                    evacuateFrom = feet;
                    evacuateUntil = Math.max(evacuateUntil, tick + 32);
                    evacuateStall = 0;
                }
            }
        }
        if (settling == null || tick >= settleUntil || !action.forward() && !action.backward()) {
            return action;
        }
        double yaw = Math.toRadians(action.yaw());
        double step = action.backward() ? -0.8 : 0.8;
        int x = (int) Math.floor(player.x() - step * Math.sin(yaw));
        int z = (int) Math.floor(player.z() + step * Math.cos(yaw));
        return x == settling.x() && z == settling.z() && (x != feet.x() || z != feet.z())
                ? action.move(false, false) : action;
    }

    private Controls evacuateSand(Observation player, Pos feet, int tick) {
        Pos buried = overlappingFalling(player, feet);
        if (buried != null) {
            // A mining tick releases forward and clears horizontalCollision, even at a blocked exit.
            if (evacuateStall >= 8 && buried.equals(evacuateFrom) && tick < evacuateUntil) {
                evacuateUntil = tick + 36;
                return null;
            }
            settling = buried;
            settleUntil = Math.max(settleUntil, tick + 28);
            evacuateFrom = buried;
            evacuateUntil = Math.max(evacuateUntil, tick + 40);
        }
        if (evacuateFrom == null || tick >= evacuateUntil
                || Math.abs(player.x() - (evacuateFrom.x() + 0.5)) >= 0.85
                || Math.abs(player.z() - (evacuateFrom.z() + 0.5)) >= 0.85) {
            evacuateStall = 0;
            return null;
        }
        Pos retreat = findSandRetreat(player, feet, tick);
        if (retreat == null && (evacuateFrom.x() != feet.x() || evacuateFrom.z() != feet.z())
                && !solidAt(player, feet.x(), feet.y(), feet.z())
                && !solidAt(player, feet.x(), feet.y() + 1, feet.z())) {
            retreat = feet;
        }
        if (retreat == null) {
            return null;
        }
        if (player.horizontalCollision()) {
            var hit = player.view().crosshair();
            int bump = hit != null && Mining.falling(hit.block())
                    && hit.y() >= feet.y() && hit.y() <= feet.y() + 1 ? 3 : 1;
            evacuateStall += bump;
            if (evacuateStall >= 8) {
                return null;
            }
        } else {
            evacuateStall = 0;
        }
        return Pos.aim(player, retreat.x() + 0.5, player.eyeY(), retreat.z() + 0.5).pitch(28).move(true, false);
    }

    private Pos findSandRetreat(Observation player, Pos feet, int tick) {
        if (prevFoot != null && tick - prevFootSeen < 600
                && Math.abs(prevFoot.x() - feet.x()) + Math.abs(prevFoot.z() - feet.z()) <= 1
                && (evacuateFrom == null || prevFoot.x() != evacuateFrom.x() || prevFoot.z() != evacuateFrom.z())
                && prevFoot.y() <= feet.y() && prevFoot.y() >= feet.y() - 2
                && (settling == null || tick >= settleUntil
                || prevFoot.x() != settling.x() || prevFoot.z() != settling.z())
                && mined.getOrDefault(prevFoot.offset(0, -1, 0), -1) < tick
                && !isCliffColumn(player, prevFoot.x(), feet.y(), prevFoot.z(), tick)
                && !solidAt(player, prevFoot.x(), prevFoot.y(), prevFoot.z())
                && !solidAt(player, prevFoot.x(), prevFoot.y() + 1, prevFoot.z())
                && !hasLiquidOrCliff(player, feet, prevFoot.x(), prevFoot.z(), tick)) {
            return prevFoot;
        }
        int[][] dirs = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        for (int[] d : dirs) {
            int nx = feet.x() + d[0];
            int nz = feet.z() + d[1];
            if (settling != null && tick < settleUntil && nx == settling.x() && nz == settling.z()) {
                continue;
            }
            if (evacuateFrom != null && nx == evacuateFrom.x() && nz == evacuateFrom.z()) {
                continue;
            }
            if (isCliffColumn(player, nx, feet.y(), nz, tick) || minedGap(nx, feet.y(), nz, tick)
                    || hasLiquidOrCliff(player, feet, nx, nz, tick)) {
                continue;
            }
            for (int dy = 0; dy >= -2; dy--) {
                if (floor.getOrDefault(new Pos(nx, feet.y() + dy - 1, nz), -1) >= tick
                        && !solidAt(player, nx, feet.y() + dy, nz)
                        && !solidAt(player, nx, feet.y() + dy + 1, nz)) {
                    return new Pos(nx, feet.y() + dy, nz);
                }
            }
        }
        return null;
    }

    private static boolean buriedInFalling(Observation player, Pos feet) {
        return overlappingFalling(player, feet) != null;
    }

    private static Pos overlappingFalling(Observation player, Pos feet) {
        int headY = (int) Math.floor(player.eyeY());
        boolean surface = player.y() > 57;
        var hit = player.view().crosshair();
        if (hit != null && Mining.falling(hit.block())
                && (hit.y() == headY || !surface && hit.y() == feet.y())
                && Math.abs(hit.x() + 0.5 - player.x()) < 0.795
                && Math.abs(hit.z() + 0.5 - player.z()) < 0.795) {
            return new Pos(hit.x(), feet.y(), hit.z());
        }
        for (var face : player.view().blocks()) {
            if (Mining.falling(face.block())
                    && (face.y() == headY || !surface && face.y() == feet.y())
                    && Math.abs(face.x() + 0.5 - player.x()) < 0.795
                    && Math.abs(face.z() + 0.5 - player.z()) < 0.795) {
                return new Pos(face.x(), feet.y(), face.z());
            }
        }
        return null;
    }

    private void observe(Observation player, Pos feet, int tick) {
        for (var face : player.view().blocks()) {
            int dx = Math.abs(feet.x() - face.x());
            int dz = Math.abs(feet.z() - face.z());
            if (dx > 4 || dz > 4) {
                continue;
            }
            Pos col = new Pos(face.x(), feet.y(), face.z());
            if (face.block().equals("minecraft:cactus") && face.y() >= feet.y() && face.y() <= feet.y() + 1
                    && col.distance(player) < 2.2 && (tick >= cactusUntil || col.distance(player) <= cactus.distance(player))) {
                cactus = col;
                cactusUntil = tick + 10;
            }
            if (face.block().equals("minecraft:water")) {
                floor.remove(Pos.of(face));
                cliff.remove(col);
                continue;
            }
            if (Mining.liquid(face.block())) {
                if (face.block().equals("minecraft:lava")) {
                    lavaSeen = tick;
                }
                floor.remove(Pos.of(face));
                continue;
            }
            boolean snow = face.block().equals("minecraft:snow") && face.face().equals("up");
            if (snow || face.face().equals("up") && Navigator.dryGround(face.block())) {
                Pos ground = snow ? Pos.of(face).offset(0, -1, 0) : Pos.of(face);
                int gy = ground.y();
                if (!mined.isEmpty()) {
                    mined.remove(ground);
                }
                if (gy <= feet.y() && gy >= feet.y() - 3) {
                    if (dx <= 2 && dz <= 2) {
                        floor.put(ground, tick + 24);
                    }
                    cliff.remove(col);
                } else if (gy <= feet.y() - 5 && !hasSafeFloor(face.x(), feet.y(), face.z(), tick)) {
                    cliff.put(col, tick + 25);
                }
            }
        }
    }

    private Controls guardSurface(Observation player, Pos feet, Controls action, int tick) {
        if (!player.onGround() || action.click() != null || player.freezing()) {
            return action;
        }
        if (tick < cactusUntil && feet.y() == cactus.y() && !action.attack()) {
            var avoid = avoidCactus(player, action, tick);
            if (avoid != null) {
                return avoid;
            }
        }
        boolean moving = action.forward() || action.backward();
        if (moving && lavaSeen == tick) {
            double yaw = Math.toRadians(action.yaw() + (action.backward() ? 180 : 0));
            double sx = -Math.sin(yaw), sz = Math.cos(yaw);
            for (var face : player.view().blocks()) {
                if (Explore.crossesLava(player, face, sx, sz)) {
                    return action.move(false, false).sneaking();
                }
            }
        }
        boolean overGap = minedGap(feet.x(), feet.y(), feet.z(), tick);
        if (!moving && !action.jump() && !action.sneak() && !mined.isEmpty()
                && !hasSafeFloor(feet.x(), feet.y(), feet.z(), tick)) {
            // A crouching miner can end up hanging from the corner beyond the hole they opened.
            var edge = overlappingFloor(player, player.x(), feet.y(), player.z(), tick);
            if (edge != null && edge.distance(player) > 0.7
                    && mined.entrySet().stream().anyMatch(entry -> entry.getValue() >= tick
                    && entry.getKey().y() == feet.y() - 1 && entry.getKey().distance(player) < 1.15)) {
                if (action.attack() || action.use() || solidAt(player, edge.x(), edge.y(), edge.z())
                        || solidAt(player, edge.x(), edge.y() + 1, edge.z())) {
                    return action.sneaking();
                }
                return edge.aim(player).pitch(67).move(true, false).sneaking();
            }
        }
        // A corner landing can slide into a shaft even after the forward key is released.
        if (tick - lastJump <= 18 && !moving && !action.attack() && !action.use() && !action.jump()
                && !hasSafeFloor(feet.x(), feet.y(), feet.z(), tick)) {
            var edge = overlappingFloor(player, player.x(), feet.y(), player.z(), tick);
            if (edge != null && edge.distance(player) > 0.62 && !minedGap(edge.x(), edge.y(), edge.z(), tick)
                    && !solidAt(player, edge.x(), edge.y(), edge.z())
                    && !solidAt(player, edge.x(), edge.y() + 1, edge.z())) {
                return edge.aim(player).pitch(65).move(true, false).sneaking();
            }
        }
        if (!moving || action.sneak() && !action.jump()) {
            boolean overhanging = !hasSafeFloor(feet.x(), feet.y(), feet.z(), tick)
                    && (overGap || tick <= crouchedUntil);
            return overhanging && !action.use() && !action.jump() ? action.sneaking() : action;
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
        if (action.forward() && action.jump() && (combatActive(player) || tick - lastCombat <= 35)
                && !cliffConeAhead(player, feet, sx, sz)
                && (lavaSeen < 0 || tick - lavaSeen > 30)
                && !minedGap(x1, feet.y(), z1, tick)) {
            int cx2 = (int) Math.floor(player.x() + sx * 1.4);
            int cz2 = (int) Math.floor(player.z() + sz * 1.4);
            if (!isCliffColumn(player, cx2, feet.y(), cz2, tick) && !minedGap(cx2, feet.y(), cz2, tick)) {
                return action;
            }
        }
        if (tick <= crouchedUntil && !waterAt(player, x1, feet.y(), z1)
                && !stepUpAhead(player, feet, sx, sz, x1, z1, tick)
                && (!hasSafeFloor(feet.x(), feet.y(), feet.z(), tick)
                || !hasSafeFloor(x1, feet.y(), z1, tick))) {
            if (action.forward() && !action.sneak() && !action.jump()) {
                if (!Double.isNaN(crouchPinX)
                        && Math.hypot(player.x() - crouchPinX, player.z() - crouchPinZ) < 0.08) {
                    crouchPinTicks++;
                } else {
                    crouchPinX = player.x();
                    crouchPinZ = player.z();
                    crouchPinTicks = 1;
                }
                if (crouchPinTicks >= 8 && !cliffConeAhead(player, feet, sx, sz)
                        && !isCliffColumn(player, x1, feet.y(), z1, tick)
                        && (lavaSeen < 0 || tick - lavaSeen > 30)
                        && !minedGap(x1, feet.y(), z1, tick)) {
                    crouchedUntil = -100;
                    crouchPinTicks = 0;
                    crouchPinX = Double.NaN;
                    crouchPinZ = Double.NaN;
                    return action;
                }
            }
            return groundSneak(action);
        }
        crouchPinTicks = 0;
        crouchPinX = Double.NaN;
        crouchPinZ = Double.NaN;
        boolean blindTurn = Math.abs(Math.IEEEremainder(action.yaw() - player.yaw(), 360)) > 55;
        if (blindTurn && !hasSafeFloor(x1, feet.y(), z1, tick)
                && (lavaSeen >= 0 && tick - lavaSeen <= 30
                || action.jump() && !stepUpAhead(player, feet, sx, sz, x1, z1, tick))) {
            return action.move(false, false).sneaking();
        }
        boolean gap = overGap || minedGap(x1, feet.y(), z1, tick);
        if (gap && !action.jump()) {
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
            if (gap && (!hasLanding(x2, feet.y(), z2, tick) || !hasLanding(x3, feet.y(), z3, tick)
                    || solidAt(player, feet.x(), feet.y() + 2, feet.z()))) {
                return groundSneak(action);
            }
            if (isCliffColumn(player, x2, feet.y(), z2, tick)
                    || isCliffColumn(player, x3, feet.y(), z3, tick)
                    || minedGap(x2, feet.y(), z2, tick) || minedGap(x3, feet.y(), z3, tick)) {
                return groundSneak(action);
            }
            boolean openLanding = !hasSafeFloor(x2, feet.y(), z2, tick)
                    || !hasSafeFloor(x3, feet.y(), z3, tick);
            // Brushing a side wall on a descending path does not require a jump.
            if (openLanding && action.forward() && player.horizontalCollision() && (x1 != feet.x() || z1 != feet.z())
                    && floor.getOrDefault(new Pos(x1, feet.y() - 2, z1), -1) >= tick
                    && !solidAt(player, x1, feet.y(), z1)) {
                return action.move(true, false);
            }
            if (openLanding && (cliffConeAhead(player, feet, sx, sz)
                    || !hasSafeFloor(x2, feet.y(), z2, tick) && !hasSafeFloor(x3, feet.y(), z3, tick))) {
                return groundSneak(action);
            }
        }
        return action;
    }

    private Controls avoidCactus(Observation player, Controls action, int tick) {
        double dx = player.x() - cactus.x() - 0.5;
        double dz = player.z() - cactus.z() - 0.5;
        double yaw = Math.toRadians(action.yaw());
        double step = action.forward() ? 0.7 : action.backward() ? -0.7 : 0;
        boolean touching = Math.abs(dx) < 0.82 && Math.abs(dz) < 0.82;
        if (!touching && (step == 0 || action.use() || Math.abs(dx - step * Math.sin(yaw)) >= 0.84
                || Math.abs(dz + step * Math.cos(yaw)) >= 0.84)) {
            return null;
        }
        // Step clear of the corner even when damage scans or eating have stopped forward movement.
        boolean alongX = touching ? Math.abs(dx) > Math.abs(dz) : Math.abs(Math.sin(yaw)) < Math.abs(Math.cos(yaw));
        double x = player.x() + (alongX ? Math.copySign(0.7, dx) : 0);
        double z = player.z() + (alongX ? 0 : Math.copySign(0.7, dz));
        var below = new Pos((int) Math.floor(x), cactus.y() - 1, (int) Math.floor(z));
        if (floor.getOrDefault(below, -1) < tick) {
            return touching ? cactus.aim(player).pitch(50).retreat().sneaking() : Pos.aim(player, x, player.y(), z).sneaking();
        }
        return Pos.aim(player, x, player.y(), z).pitch(44).move(true, false).sneaking();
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
        if (solidAt(player, tx, feet.y() + 1, tz) || solidAt(player, tx, feet.y() + 2, tz)) {
            return false;
        }
        return floor.getOrDefault(new Pos(tx, feet.y(), tz), -1) >= tick
                || solidAt(player, tx, feet.y(), tz) && !hasLiquidOrCliff(player, feet, tx, tz, tick);
    }

    private static boolean waterAt(Observation player, int x, int feetY, int z) {
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() <= feetY && face.y() >= feetY - 2
                    && face.block().equals("minecraft:water")) {
                return true;
            }
        }
        return false;
    }

    private static boolean waterBelow(Observation player, int x, int feetY, int z) {
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() <= feetY && face.y() >= feetY - 3
                    && face.block().equals("minecraft:water")) {
                return true;
            }
        }
        return false;
    }

    private static boolean lavaNearAhead(Observation player, Pos feet, int x, int z) {
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() <= feet.y() && face.y() >= feet.y() - 3
                    && face.block().equals("minecraft:lava")) {
                return true;
            }
        }
        return false;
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
                        "minecraft:witch", "minecraft:pillager", "minecraft:parched",
                        "minecraft:breeze" -> 11.0;
                case "minecraft:creeper" -> 7.0;
                case "minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk",
                        "minecraft:camel_husk", "minecraft:creaking",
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
