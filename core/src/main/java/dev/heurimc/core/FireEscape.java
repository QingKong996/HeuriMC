package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class FireEscape {
    private final LavaEscape lava = new LavaEscape();
    private LavaSeal leakSeal = new LavaSeal();
    private final Map<Pos, Integer> recentFire = new HashMap<>();
    private final Map<Pos, Integer> failedFlames = new HashMap<>();
    private final Map<Pos, Integer> failedPour = new HashMap<>();
    private Pos safe;
    private Pos previous;
    private String dimension;
    private int used = -10;
    private Pos lastPour;
    private int pourFails;
    private Pos pourAimAdj;
    private int pourAimTicks;
    private int pourSweep;
    private int pourInLavaTicks;
    private int pourSwitches;
    private Pos fireGoal;
    private Pos flame;
    private int punchUntil;
    private int fireGoalUntil;
    private int blazeUntil;
    private Pos burnPos;
    private int burnSince;
    private int footChecked;

    Controls step(Observation player) {
        if (!player.dimension().equals(dimension)) {
            dimension = player.dimension();
            safe = previous = null;
            flame = null;
            blazeUntil = 0;
            recentFire.clear();
            failedFlames.clear();
            failedPour.clear();
            lastPour = null;
            pourFails = 0;
            pourAimAdj = null;
            pourAimTicks = 0;
            pourSweep = 0;
            pourInLavaTicks = 0;
            pourSwitches = 0;
            burnPos = null;
            burnSince = 0;
            footChecked = 0;
            lava.reset();
            leakSeal = new LavaSeal();
        }
        if (player.dimension().equals("minecraft:overworld") && player.y() < 50
                && player.count("minecraft:water_bucket") == 0) {
            var rescue = lava.shaftEscape(player);
            if (rescue != null) {
                return rescue;
            }
        }
        if (player.dimension().equals("minecraft:overworld") && player.y() < 50
                && player.count("minecraft:diamond_pickaxe") == 0
                && !player.inLava() && !player.inWater() && player.onGround()
                && !Combat.immediateThreat(player)) {
            var sealed = leakSeal.step(player);
            if (sealed != null) {
                return sealed;
            }
        }
        if (player.dimension().equals("minecraft:the_nether")) {
            int now = player.tick();
            recentFire.values().removeIf(until -> until <= now);
            failedFlames.values().removeIf(until -> until <= now);
            for (var face : player.view().blocks()) {
                if (fire(face.block()) && Math.abs(face.y() - player.y()) <= 1.4
                        && Pos.of(face).distance(player) < 3.5) {
                    recentFire.put(Pos.of(face), now + 65);
                }
            }
            var rescue = lava.shaftEscape(player);
            if (rescue != null) {
                return rescue;
            }
            if (player.equipped("minecraft:shield")) {
                for (var entity : player.view().entities()) {
                    if (entity.type().equals("minecraft:small_fireball") && entity.distance(player) < 23
                            || entity.type().equals("minecraft:blaze") && entity.distance(player) < 22) {
                        blazeUntil = Math.max(blazeUntil, now + 14);
                        break;
                    }
                    if (entity.type().equals("minecraft:fireball") && entity.distance(player) < 64
                            || entity.type().equals("minecraft:ghast") && entity.distance(player) < 42) {
                        blazeUntil = Math.max(blazeUntil, now + 60);
                        break;
                    }
                }
            }
            if (!player.inLava() && player.onGround()) {
                var clear = extinguish(player);
                if (clear != null) {
                    return clear;
                }
            }
        }
        if (!player.inLava() && !player.burning() && !lava.active(player)) {
            lava.clearIdle(player);
            fireGoal = null;
            fireGoalUntil = 0;
            lastPour = null;
            pourFails = 0;
            pourAimAdj = null;
            pourAimTicks = 0;
            pourSweep = 0;
            pourInLavaTicks = 0;
            pourSwitches = 0;
            if (player.onGround() && !player.inWater() && (safe == null || safe.distance(player) > 2.1)) {
                previous = safe;
                safe = Pos.feet(player);
            }
            return null;
        }
        if (!player.inLava() && player.equipped("minecraft:shield")) {
            for (var entity : player.view().entities()) {
                if (entity.type().equals("minecraft:creeper") && entity.distance(player) < 5.5) {
                    return null;
                }
            }
        }
        var bucket = player.find("minecraft:water_bucket"::equals);
        boolean overworldWater = bucket != null && player.dimension().equals("minecraft:overworld");
        boolean pourTarget = false;
        if (overworldWater) {
            int now = player.tick();
            failedPour.values().removeIf(until -> until <= now);
            if (lastPour != null && now - used >= 5) {
                failedPour.put(lastPour, now + 80);
                pourFails++;
                lastPour = null;
            }
            var hit = player.view().crosshair();
            if (hit != null && !Mining.liquid(hit.block()) && Pos.adjacent(hit).distance(player) < 3.6
                    && Math.abs(Pos.adjacent(hit).y() - player.y()) < 2.2
                    && failedPour.getOrDefault(Pos.adjacent(hit), 0) <= now) {
                pourTarget = true;
                if (bucket.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, bucket.slot()).move(false, player.inLava());
                }
                if (now - used < 5) {
                    return player.still().move(false, player.inLava());
                }
                used = now;
                lastPour = Pos.adjacent(hit);
                pourInLavaTicks = 0;
                pourSwitches = 0;
                return player.still().interact().move(false, player.inLava());
            }
            if (player.onGround() && !player.inLava()) {
                if (bucket.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, bucket.slot());
                }
                if (now - used < 5) {
                    return player.still();
                }
                return Controls.look(player.yaw(), 90);
            }
            if (player.inLava() && pourFails < 2) {
                Pos prevAdj = pourAimAdj;
                var wallAim = ++pourInLavaTicks > 10 || pourSwitches >= 3 ? null : waterPourTarget(player);
                if (wallAim != null && prevAdj != null && pourAimAdj != null && !prevAdj.equals(pourAimAdj)) {
                    if (++pourSwitches >= 3) {
                        wallAim = null;
                    }
                }
                if (wallAim != null && pourAimAdj != null && Mining.aligned(player, wallAim)
                        && (hit == null || Mining.liquid(hit.block()))) {
                    if (++pourAimTicks >= (hit != null && Mining.liquid(hit.block()) ? 1 : 2)) {
                        failedPour.put(pourAimAdj, now + 100);
                        pourAimTicks = 0;
                        wallAim = waterPourTarget(player);
                    }
                } else {
                    pourAimTicks = 0;
                }
                if (wallAim != null) {
                    pourTarget = true;
                    pourSweep = 0;
                    if (bucket.slot() != player.selectedSlot()) {
                        return Crafting.equip(player, bucket.slot()).move(false, true);
                    }
                    if (now - used < 5) {
                        return player.still().move(false, true);
                    }
                    return wallAim.move(false, true);
                }
                if (++pourSweep <= 4) {
                    pourTarget = true;
                    if (bucket.slot() != player.selectedSlot()) {
                        return Crafting.equip(player, bucket.slot()).move(false, true);
                    }
                    return Controls.look(player.yaw() + 90, -18).move(false, true);
                }
                pourFails = 2;
            }
        }
        if (lava.active(player)) {
            var escape = lava.step(player, safe, previous, !overworldWater || player.inLava() && !pourTarget);
            if (escape != null) {
                return escape;
            }
        }
        if (!player.inLava()) {
            if (player.onGround() && !player.inWater() && player.burning() && bucket == null
                    && player.dimension().equals("minecraft:overworld")) {
                Pos pool = null;
                double best = 5.5;
                for (var face : player.view().blocks()) {
                    if (face.block().equals("minecraft:water") && Math.abs(face.y() - player.y()) <= 2.2) {
                        Pos p = Pos.of(face);
                        double d = p.distance(player);
                        if (d < best && !Explore.unsafe(player, p.aim(player).yaw())) {
                            best = d;
                            pool = p;
                        }
                    }
                }
                if (pool != null) {
                    return pool.aim(player).move(true, Explore.jump(player));
                }
            }
            if (player.onGround() && !player.dimension().equals("minecraft:overworld")) {
                int now = player.tick();
                Pos feet = Pos.feet(player);
                if (fireGoal != null) {
                    if (now >= fireGoalUntil || fireGoal.distance(player) < 0.55 || player.horizontalCollision()) {
                        fireGoal = null;
                    } else {
                        boolean stepUp = fireGoal.y() + 1 > feet.y();
                        return stepUp ? fireGoal.aim(player).move(true, true)
                                : fireGoal.aim(player).move(true, false).sneaking();
                    }
                }
                boolean inFire = false;
                java.util.HashSet<Pos> fires = new java.util.HashSet<>();
                java.util.HashSet<Pos> lavas = new java.util.HashSet<>();
                for (var face : player.view().blocks()) {
                    String b = face.block();
                    if (b.equals("minecraft:fire") || b.equals("minecraft:soul_fire")) {
                        Pos fp = Pos.of(face);
                        fires.add(fp);
                        if (now < blazeUntil ? touching(player, fp) || player.health() <= 8
                                && Math.abs(face.y() - feet.y()) <= 1 && fp.distance(player) < 1.05
                                : Math.abs(face.y() - feet.y()) <= 1 && fp.distance(player) < 1.25) {
                            inFire = true;
                        }
                    } else if (Mining.liquid(b)) {
                        lavas.add(Pos.of(face));
                    }
                }
                if (inFire) {
                    Pos escape = null;
                    double best = 1.65;
                    for (var face : player.view().blocks()) {
                        String b = face.block();
                        if (!face.face().equals("up") || !Navigator.dryGround(b)
                                || b.equals("minecraft:magma_block")
                                || Math.abs(face.y() + 1 - feet.y()) > 1) {
                            continue;
                        }
                        if (Math.abs(face.x() - feet.x()) > 1 || Math.abs(face.z() - feet.z()) > 1) {
                            continue;
                        }
                        Pos pos = Pos.of(face);
                        Pos above = pos.offset(0, 1, 0);
                        if (fires.contains(above) || fires.contains(pos)
                                || lavas.contains(above) || lavas.contains(pos)) {
                            continue;
                        }
                        double d = pos.distance(player);
                        if (d > 0.85 && d < best) {
                            best = d;
                            escape = pos;
                        }
                    }
                    if (escape != null) {
                        fireGoal = escape;
                        fireGoalUntil = now + 18;
                        boolean stepUp = escape.y() + 1 > feet.y();
                        return stepUp ? escape.aim(player).move(true, true)
                                : escape.aim(player).move(true, false).sneaking();
                    }
                    if (safe != null && safe.y() == feet.y() && safe.distance(player) > 0.9 && safe.distance(player) < 2.0) {
                        fireGoal = safe.offset(0, -1, 0);
                        fireGoalUntil = now + 18;
                        return safe.aim(player).move(true, false).sneaking();
                    }
                }
            }
            return null;
        }
        return null;
    }

    private Controls waterPourTarget(Observation player) {
        double bestScore = Double.POSITIVE_INFINITY;
        Controls bestAim = null;
        Pos bestAdj = null;
        int footY = (int) Math.floor(player.y());
        int now = player.tick();
        for (var face : player.view().blocks()) {
            if (Mining.liquid(face.block()) || fire(face.block())) {
                continue;
            }
            Pos adj = Pos.adjacent(face);
            if (failedPour.getOrDefault(adj, 0) > now) {
                continue;
            }
            double d = adj.distance(player);
            if (d < 3.6 && Math.abs(adj.y() - player.y()) < 2.2) {
                Pos w = Pos.of(face);
                boolean side = !face.face().equals("up") && !face.face().equals("down");
                double aimY = side && w.y() == footY && player.eyeY() > w.y() + 0.9
                        ? w.y() + 0.94 : (w.y() + adj.y() + 1) * 0.5;
                double reach = Math.hypot(Math.hypot((w.x() + adj.x() + 1) * 0.5 - player.x(),
                        (w.z() + adj.z() + 1) * 0.5 - player.z()), aimY - player.eyeY());
                if (reach > 4.35) {
                    continue;
                }
                double submergedPenalty = w.y() <= footY && face.face().equals("up") ? 3.5 : 0.0;
                double score = d + submergedPenalty + (w.y() >= footY + 1 ? 0.0 : adj.y() > footY ? 0.5 : 1.6);
                if (score < bestScore) {
                    bestScore = score;
                    bestAdj = adj;
                    bestAim = Pos.aim(player, (w.x() + adj.x() + 1) * 0.5, aimY, (w.z() + adj.z() + 1) * 0.5);
                }
            }
        }
        pourAimAdj = bestAdj;
        return bestAim;
    }

    private static Controls fireAim(Observation player, Pos pos) {
        return Pos.aim(player, pos.x() + 0.5, pos.y() + 0.06, pos.z() + 0.5);
    }

    private Controls extinguish(Observation player) {
        int now = player.tick();
        var hit = player.view().crosshair();
        boolean defending = now < blazeUntil;
        if (hit != null && fire(hit.block()) && Pos.of(hit).distance(player) < 2.5
                && (!defending || touching(player, Pos.of(hit)))) {
            Pos hitPos = Pos.of(hit);
            recentFire.remove(hitPos);
            failedFlames.remove(hitPos);
            flame = null;
            fireGoal = null;
            return player.still().mine().sneaking();
        }
        if (flame != null && now < punchUntil && (!defending || touching(player, flame))
                && !Mining.aligned(player, fireAim(player, flame))) {
            return fireAim(player, flame).sneaking();
        }
        if (flame != null) {
            failedFlames.put(flame, now + 45);
        }
        Pos previousFlame = flame;
        flame = null;
        // Knockback can put a flame seen moments ago directly under the player's feet, outside the view.
        if (player.burning()) {
            var flames = recentFire.keySet().iterator();
            while (flames.hasNext()) {
                var known = flames.next();
                if (touching(player, known) && !known.equals(previousFlame)
                        && failedFlames.getOrDefault(known, 0) <= now) {
                    flames.remove();
                    flame = known;
                    punchUntil = now + 3;
                    return fireAim(player, known).sneaking();
                }
            }
        }
        double nearest = player.burning() ? 2.25 : 1.25;
        for (var face : player.view().blocks()) {
            if (fire(face.block()) && Math.abs(face.y() - player.y()) < 1.3) {
                Pos pos = Pos.of(face);
                double distance = pos.distance(player);
                if (distance < nearest && !pos.equals(previousFlame)
                        && failedFlames.getOrDefault(pos, 0) <= now
                        && (!defending || touching(player, pos))) {
                    flame = pos;
                    nearest = distance;
                }
            }
        }
        if (flame == null) {
            if (player.burning()) {
                Pos feet = Pos.feet(player);
                if (!feet.equals(burnPos)) {
                    burnPos = feet;
                    burnSince = now;
                }
                if (player.pitch() >= 60) {
                    footChecked = now + 75;
                } else if (failedFlames.getOrDefault(feet, 0) <= now) {
                    boolean holdingFood = player.inventory().stream().anyMatch(stack ->
                            stack.slot() == player.selectedSlot() && Food.edible(stack.item()));
                    if (now - burnSince >= (holdingFood ? 95 : 85) && now >= footChecked && !incomingFireball(player)) {
                        footChecked = now + 75;
                        var check = Controls.look(player.yaw(), 78).sneaking();
                        return defending && player.equipped("minecraft:shield") && !holdingFood
                                ? check.interact() : check;
                    }
                }
            } else {
                burnPos = null;
            }
            return null;
        }
        punchUntil = now + 3;
        return fireAim(player, flame).sneaking();
    }

    private static boolean incomingFireball(Observation player) {
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:small_fireball") && entity.distance(player) < 16
                    || entity.type().equals("minecraft:fireball") && entity.distance(player) < 55) {
                return true;
            }
        }
        return false;
    }

    // Afterburn persists away from the flame. Turning to punch it interrupts shield use and cover placement.
    private static boolean touching(Observation player, Pos fire) {
        return fire.y() + 1 > player.y() && fire.y() < player.y() + 1.8
                && Math.abs(fire.x() + 0.5 - player.x()) < 0.8 && Math.abs(fire.z() + 0.5 - player.z()) < 0.8;
    }

    private static boolean fire(String block) {
        return block.equals("minecraft:fire") || block.equals("minecraft:soul_fire");
    }
}
