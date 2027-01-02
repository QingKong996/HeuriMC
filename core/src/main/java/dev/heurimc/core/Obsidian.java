package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Obsidian {
    private static final String OBSIDIAN = "minecraft:obsidian";
    private static final String WATER = "minecraft:water_bucket";
    private static final String LAVA = "minecraft:lava";
    private static final String PICK = "minecraft:diamond_pickaxe";
    private final OreMiner tunnel = new OreMiner(-54);
    private final Navigator shore = new Navigator();
    private final LavaRoute route = new LavaRoute();
    private final ObsidianApproach approach = new ObsidianApproach();
    private final LavaSeal seal = new LavaSeal();
    private final Pillar rise = new Pillar();
    private int riseUntil;
    private int riseCooldown;
    private int sculkSeen = -1000;
    private int deepSince = -1;
    private final Map<Pos, Integer> cooled = new HashMap<>();
    private final Map<Pos, Integer> missed = new HashMap<>();
    private final Map<Pos, Integer> skipped = new HashMap<>();
    private Pos lake;
    private Pos source;
    private Pos target;
    private int attempts;
    private int poured;
    private int draining;
    private int deadline;
    private int approachUntil;
    private int approachDeadline;
    private int approachHardDeadline;
    private int approachProgressTick;
    private double approachBestDist = Double.POSITIVE_INFINITY;
    private int coolCooldownUntil;
    private Pos coolFailSpot;
    private int coolFails;
    private int depositCooldownUntil;
    private Pos failedSpot;
    private int failedDeposits;
    private Pos deposit;
    private int picked;
    private int pickupUntil;
    private int scan;
    private boolean mining;
    private int toolBefore;
    private int waterAfter;
    private int stopDigging;
    private int lowAimUntil;
    private int resumeUntil;
    private int reserveUntil;
    private Pos reserveSite;
    private Pos sealAbortTarget;
    private int sealAborts;
    private double approachX = Double.NaN;
    private double approachZ = Double.NaN;
    private int approachStall;

    void remember(Observation player) {
        if (player.y() < 30 && player.count(PICK) == 0 && player.count(OBSIDIAN) < 10) {
            route.observe(player);
        }
    }

    boolean digging(Observation player) {
        return target != null && (mining || source != null) && player.tick() <= deadline
                && !needsSpace(player);
    }

    boolean needsSpace(Observation player) {
        if (player.count(OBSIDIAN) > 0 || Backpack.occupied(player) < 36) {
            return false;
        }
        // Keep tunnelling away from discarded rock until a deposit is actually in reach.
        return target != null || player.tick() < pickupUntil || player.view().blocks().stream().anyMatch(face ->
                face.block().equals(OBSIDIAN) && Math.hypot(Pos.of(face).distance(player),
                face.y() + 0.5 - player.eyeY()) < 4.15 && !supporting(player, Pos.of(face)));
    }

    Controls tend(Observation player) {
        if (!player.inLava()) {
            var plug = seal.closeBreach(player);
            if (plug != null) {
                source = null;
                draining = 0;
                target = null;
                mining = false;
                stopDigging = 0;
                return plug;
            }
            if (lavaAtFace(player)) {
                var emergency = seal.step(player);
                if (emergency != null) {
                    if (target != null) {
                        if (target.equals(sealAbortTarget)) {
                            if (++sealAborts >= 2) {
                                skipped.put(target, player.tick() + 900);
                                sealAborts = 0;
                                sealAbortTarget = null;
                            }
                        } else {
                            sealAbortTarget = target;
                            sealAborts = 1;
                        }
                    }
                    source = null;
                    draining = 0;
                    target = null;
                    mining = false;
                    stopDigging = 0;
                    return emergency;
                }
            }
        }
        if (source == null) {
            if (player.tick() >= draining) {
                return resume(player);
            }
            var drop = player.inWater() ? null : collect(player);
            return drop != null ? drop : player.still().sneaking();
        }
        int age = player.tick() - poured;
        if (age < 2 && target != null) {
            return targetSurface(player).sneaking();
        }
        if (target != null && age >= 2 && player.count(WATER) == 0) {
            var dig = mineInCurrent(player, age);
            if (dig != null) {
                return dig;
            }
        }
        if (player.count(WATER) > 0 && age > 4 || age > (target != null ? 310 : 110)) {
            var look = target != null ? target : lake;
            if (target != null) {
                if (age < 10) {
                    waterAfter = player.tick() + 350;
                }
                target = null;
                mining = false;
                stopDigging = 0;
            }
            source = null;
            lowAimUntil = 0;
            draining = player.tick() + (age < 10 ? 0 : 45);
            scan = 5;
            return look.aim(player).sneaking();
        }
        boolean low = lowCeiling(player);
        double height = low ? 0.12 : age < 24 || age % 20 < 10 ? 0.6 : 0.12;
        var aim = Pos.aim(player, source.x() + 0.5, source.y() + height, source.z() + 0.5);
        var bucket = player.find("minecraft:bucket"::equals);
        if (age < 14 || bucket == null) {
            return aim.sneaking();
        }
        if (bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot()).sneaking();
        }
        var hit = player.view().crosshair();
        if (hit != null && hit.y() > source.y() && !Mining.liquid(hit.block())
                && Pos.of(hit).distance(player) < source.distance(player)) {
            lowAimUntil = player.tick() + 40;
            return source.distance(player) < 3.3 && !Explore.unsafe(player, aim.yaw() + 180)
                    ? aim.retreat().sneaking() : aim.sneaking();
        }
        if (source.matches(hit) && hit.block().equals("minecraft:water") && age % 5 == 4) {
            return player.still().interact().sneaking();
        }
        if (age % 5 == 4 && source.distance(player) < 4
                && (player.inWater() || hit != null && hit.block().equals("minecraft:water"))) {
            return aim.interact().sneaking();
        }
        if (low && source.distance(player) < 2.7) {
            return aim.sneaking();
        }
        boolean closer = source.distance(player) > 1.6 && !Explore.unsafe(player, aim.yaw());
        return closer ? aim.move(true, player.inWater() && !low) : aim.sneaking();
    }

    private Controls mineInCurrent(Observation player, int age) {
        if (stopDigging == 0) {
            var pick = player.find(PICK::equals);
            var hit = player.view().crosshair();
            if (player.count(OBSIDIAN) > picked || pick != null && pick.durability() < toolBefore) {
                stopDigging = age + 14;
                pickupUntil = player.tick() + 105;
                resumeUntil = player.tick() + 400;
            } else if (pick == null || needsSpace(player) || source.distance(player) > 3.2 || supporting(player, target)
                    || Math.abs(player.y() - source.y()) > 0.5 || age > 225
                    || hit != null && !target.matches(hit) && !hit.block().equals("minecraft:water")) {
                waterAfter = player.tick() + 350;
                stopDigging = age;
            } else if (pick.slot() != player.selectedSlot()) {
                return Crafting.equip(player, pick.slot()).sneaking();
            } else {
                var dig = holdPosition(player, targetSurface(player)).mine();
                if (target.y() >= Pos.feet(player).y()) {
                    seal.watch(player, dig);
                }
                return dig;
            }
        }
        return age < stopDigging ? holdPosition(player, source.aim(player)) : null;
    }

    private Controls holdPosition(Observation player, Controls aim) {
        // The current flows away from the block. Walk into it without stepping onto the target.
        if (lowCeiling(player) && source.distance(player) < 2.7) {
            return aim.sneaking();
        }
        if (player.inWater() && player.onGround() && !Explore.unsafe(player, aim.yaw())) {
            return aim.move(source.distance(player) > 1.5, false);
        }
        return aim.sneaking();
    }

    private boolean lowCeiling(Observation player) {
        if (overhangAhead(player, source)) {
            lowAimUntil = player.tick() + 40;
        }
        return player.tick() < lowAimUntil;
    }

    private static boolean overhangAhead(Observation player, Pos source) {
        double dx = source.x() + 0.5 - player.x();
        double dz = source.z() + 0.5 - player.z();
        double len = Math.hypot(dx, dz);
        if (len < 0.8) {
            return false;
        }
        for (var face : player.view().blocks()) {
            if (face.y() != source.y() + 1 || Mining.liquid(face.block()) || Mining.vegetation(face.block())) {
                continue;
            }
            double rx = face.x() + 0.5 - player.x();
            double rz = face.z() + 0.5 - player.z();
            double along = (rx * dx + rz * dz) / len;
            double cross = Math.abs(rx * dz - rz * dx) / len;
            if (along > 0.3 && along < len - 0.3 && cross <= 0.75) {
                return true;
            }
        }
        return false;
    }

    private Controls reserve(Observation player, int count) {
        int now = player.tick();
        if (reserveSite == null && count >= 10 && pickupUntil > 0 && now < pickupUntil + 80) {
            reserveSite = Pos.feet(player);
            reserveUntil = now + 4800;
        }
        var pick = player.find(PICK::equals);
        if (reserveSite == null || now >= reserveUntil) {
            return null;
        }
        if (count >= 20 || pick == null || pick.durability() < 360 || reserveSite.distance(player) > 6
                || Math.abs(player.y() - reserveSite.y()) > 2.5
                || player.count(WATER) == 0 || player.inWater() || player.burning() || !player.onGround()
                || player.health() < 18 || player.food() < 16 || Combat.immediateThreat(player)
                || player.view().blocks().stream().anyMatch(face -> face.block().equals(LAVA)
                && face.y() >= player.y() - 1 && face.y() <= player.y() + 2 && Pos.of(face).distance(player) < 1.65)) {
            reserveUntil = now;
            target = null;
            mining = false;
            return null;
        }
        // Only use the current deposit. Finding the first ten blocks must always suffice to depart.
        var action = step(player, true);
        if (action == null) {
            reserveUntil = now;
        }
        return action;
    }

    private Controls resume(Observation player) {
        int count = player.count(OBSIDIAN);
        if (count >= 10) {
            resumeUntil = 0;
            return reserve(player, count);
        }
        // A bucket refill can interrupt mining while the current is still moving us.
        if (player.tick() >= resumeUntil && !player.inWater()) {
            return null;
        }
        if (count == 0) {
            resumeUntil = 0;
            return null;
        }
        if (player.inWater() && player.count(WATER) == 0 && player.count("minecraft:bucket") > 0) {
            resumeUntil = player.tick() + 400;
        }
        if (player.inWater() || !player.onGround() || player.food() < 14 || player.health() < 12
                || player.count(WATER) == 0 || player.count(PICK) == 0) {
            return null;
        }
        return step(player, true);
    }

    Controls step(Observation player) {
        return step(player, false);
    }

    private Controls step(Observation player, boolean local) {
        if (target != null) {
            return extract(player);
        }
        var drop = collect(player);
        if (drop != null) {
            return drop;
        }
        if (!local) {
            var finish = rise.finishJump(player);
            if (finish != null) {
                return finish;
            }
        }
        approach.observe(player);
        if (!local && deposit != null && approach.active() && !player.onGround()) {
            var stepAct = approach.step(player);
            if (stepAct != null) {
                return stepAct;
            }
        }
        int now = player.tick();
        if (now % 100 == 0) {
            skipped.values().removeIf(end -> end < now);
            cooled.values().removeIf(end -> end < now);
            missed.values().removeIf(end -> end < now);
        }
        Pos feet = Pos.feet(player);
        if (failedSpot != null && (feet.y() != failedSpot.y() || failedSpot.distance(player) > 8.0)) {
            failedSpot = null;
            failedDeposits = 0;
            depositCooldownUntil = 0;
            approach.resetSession();
        }
        if (coolFailSpot != null && (feet.y() != coolFailSpot.y() || coolFailSpot.distance(player) > 8.0)) {
            coolFailSpot = null;
            coolFails = 0;
            coolCooldownUntil = 0;
        }
        // A freshly opened hole can expose lava between us and the next block.
        if (player.onGround() && now < pickupUntil + 10 && pickupUntil > 0) {
            var pour = cool(player, 2.4);
            if (pour != null) {
                return pour;
            }
        }
        double nearest = local ? 4.15 : 13;
        Pos bestDeposit = null;
        double bestDepositDist = nearest;
        for (var face : player.view().blocks()) {
            if (!face.block().equals(OBSIDIAN)) {
                continue;
            }
            Pos pos = Pos.of(face);
            if (supporting(player, pos)) {
                continue;
            }
            double distance = Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY());
            if (skipped.getOrDefault(pos, -1) >= now) {
                continue;
            }
            if (distance < 4.15 && distance < nearest) {
                nearest = distance;
                target = pos;
            } else if (!local && deposit == null && now >= depositCooldownUntil
                    && pos.y() >= player.y() - 3.5 && pos.y() <= player.y() + 1.5
                    && distance < bestDepositDist) {
                bestDepositDist = distance;
                bestDeposit = pos;
            }
        }
        if (target != null) {
            if (!local && player.onGround() && player.count(WATER) > 0
                    && target.distance(player) > 2.4 && lavaNearForeground(player, target)) {
                var pour = cool(player, 2.8);
                if (pour != null) {
                    target = null;
                    deposit = null;
                    approach.resetSession();
                    route.found(player);
                    return pour;
                }
            }
            deposit = null;
            approach.resetSession();
            failedDeposits = 0;
            failedSpot = null;
            route.found(player);
            approachUntil = now + 34;
            approachX = player.x();
            approachZ = player.z();
            approachStall = 0;
            deadline = now + 319;
            picked = player.count(OBSIDIAN);
            mining = false;
            return target.aim(player);
        }
        if (!local && deposit == null && bestDeposit != null) {
            deposit = bestDeposit;
            approachDeadline = now + 210;
            approachHardDeadline = now + 260;
            approachProgressTick = now;
            approachBestDist = bestDepositDist;
            approach.resetSession();
        }
        if (!local && deposit != null) {
            if (approach.active()) {
                var stepAct = approach.step(player);
                if (stepAct != null) {
                    return stepAct;
                }
                if (approach.madeProgress() && now < approachHardDeadline) {
                    shore.reset();
                    approachProgressTick = now;
                    double d = Math.hypot(deposit.distance(player), deposit.y() + 0.5 - player.eyeY());
                    approachBestDist = Math.min(approachBestDist, d);
                    approachDeadline = Math.min(approachHardDeadline, Math.max(approachDeadline, now + 90));
                } else {
                    failDeposit(player, deposit);
                    return Controls.look(--scan < 0 ? 0 : scan * 72, 41);
                }
            }
            double dist3d = Math.hypot(deposit.distance(player), deposit.y() + 0.5 - player.eyeY());
            if (dist3d + 0.35 < approachBestDist) {
                approachBestDist = dist3d;
                approachProgressTick = now;
            }
            boolean stalled = now - approachProgressTick >= 40 || deposit.distance(player) <= 2.8;
            if (stalled && now < approachDeadline) {
                if (approach.begin(player, deposit, approachBestDist)) {
                    shore.reset();
                    var stepAct = approach.step(player);
                    if (stepAct != null) {
                        return stepAct;
                    }
                } else {
                    failDeposit(player, deposit);
                    return Controls.look(player.yaw() + 72, 41);
                }
            }
            if (now < approachDeadline && now < approachHardDeadline && deposit.distance(player) > 2.8) {
                return shore.toward(player, deposit.x() + 0.5, deposit.z() + 0.5, 2.5);
            }
            failDeposit(player, deposit);
        }
        if (scan > 0) {
            return Controls.look(--scan * 72, 41);
        }
        if (local) {
            return null;
        }
        if (player.onGround() && player.count(WATER) > 0 && now >= coolCooldownUntil) {
            var pour = cool(player, 7);
            if (pour != null) {
                route.found(player);
                return pour;
            }
        }
        var backtrack = route.backtrack(player);
        if (backtrack != null) {
            return backtrack;
        }
        boolean sculk = player.view().blocks().stream().anyMatch(f -> f.block().startsWith("minecraft:sculk"));
        if (sculk) {
            sculkSeen = now;
            riseUntil = 0;
        }
        boolean sameLevelLava = player.y() <= -54.5 && player.view().blocks().stream().anyMatch(f ->
                f.block().equals(LAVA) && f.face().equals("up")
                && f.y() == (int) Math.floor(player.y()) && Pos.of(f).distance(player) < 9);
        if (player.y() <= -54.5) {
            if (deepSince < 0) {
                deepSince = now;
            }
        } else if (player.onGround()) {
            deepSince = -1;
            riseUntil = 0;
        }
        boolean rising = riseUntil > 0 && now < riseUntil;
        if ((rising || player.y() <= -54.5 && (sameLevelLava || deepSince >= 0 && now - deepSince >= 160))
                && now - sculkSeen > 600
                && !player.inWater() && !player.inLava() && !lavaAtFace(player)
                && player.find(Mining::filler) != null && now >= riseCooldown) {
            if (riseUntil == 0) {
                riseUntil = now + 200;
            }
            if (now < riseUntil) {
                return rise.rise(player, player.find(Mining::filler));
            }
            riseUntil = 0;
            riseCooldown = now + 300;
        }
        return tunnel.step(player);
    }

    private void failDeposit(Observation player, Pos failed) {
        int now = player.tick();
        skipped.put(failed, now + 1800);
        Pos feet = Pos.feet(player);
        if (failedSpot == null || feet.y() != failedSpot.y() || failedSpot.distance(player) > 8.0) {
            failedSpot = feet;
            failedDeposits = 1;
        } else {
            failedDeposits++;
        }
        if (failedDeposits >= 2) {
            for (var face : player.view().blocks()) {
                if (face.block().equals(OBSIDIAN)) {
                    Pos p = Pos.of(face);
                    if (Math.hypot(p.x() - failed.x(), p.z() - failed.z()) <= 6.0
                            && Math.abs(p.y() - failed.y()) <= 2) {
                        skipped.put(p, now + 1800);
                    }
                }
            }
            depositCooldownUntil = now + 1800;
            if (failedDeposits >= 3) {
                coolCooldownUntil = Math.max(coolCooldownUntil, now + 1800);
            }
        }
        deposit = null;
        shore.reset();
        approach.resetSession();
        scan = 5;
    }

    private boolean lavaNearForeground(Observation player, Pos obs) {
        double dx = obs.x() + 0.5 - player.x();
        double dz = obs.z() + 0.5 - player.z();
        double len = Math.hypot(dx, dz);
        for (var face : player.view().blocks()) {
            if (!face.block().equals(LAVA) || !face.face().equals("up")
                    || face.y() >= player.y() || face.y() < player.y() - 2.1) {
                continue;
            }
            Pos p = Pos.of(face);
            if (p.distance(player) <= 2.8 && cooled.getOrDefault(p, -1) < player.tick()) {
                if (Math.hypot(p.x() - obs.x(), p.z() - obs.z()) <= 2.2) {
                    return true;
                }
                if (len > 0.1) {
                    double dot = ((p.x() + 0.5 - player.x()) * dx + (p.z() + 0.5 - player.z()) * dz) / len;
                    if (dot > 0.3) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private Controls cool(Observation player, double radius) {
        int now = player.tick();
        if (lake == null || attempts++ > 65 || lake.distance(player) > radius) {
            if (lake != null) {
                cooled.put(lake, now + 1200);
                Pos feet = Pos.feet(player);
                if (coolFailSpot == null || feet.y() != coolFailSpot.y() || coolFailSpot.distance(player) > 4.5) {
                    coolFailSpot = feet;
                    coolFails = 1;
                } else if (++coolFails >= 3) {
                    for (var face : player.view().blocks()) {
                        if (face.block().equals(LAVA) && Pos.of(face).distance(player) <= 9.0) {
                            cooled.put(Pos.of(face), now + 1200);
                        }
                    }
                    coolCooldownUntil = now + 1500;
                    if (failedSpot != null && feet.y() == failedSpot.y() && failedSpot.distance(player) <= 8.0) {
                        depositCooldownUntil = Math.max(depositCooldownUntil, now + 1500);
                    }
                    coolFails = 0;
                    lake = null;
                    attempts = 0;
                    shore.reset();
                    return null;
                }
            }
            lake = null;
            attempts = 0;
            double best = radius;
            for (var face : player.view().blocks()) {
                if (!face.block().equals(LAVA) || !face.face().equals("up")
                        || face.y() >= player.y() || face.y() < player.y() - 2.1) {
                    continue;
                }
                Pos pos = Pos.of(face);
                if (pos.distance(player) < best && cooled.getOrDefault(pos, -1) < now) {
                    best = pos.distance(player);
                    lake = pos;
                }
            }
        }
        if (lake == null) {
            return null;
        }
        if (lake.distance(player) > 3.2 && attempts < 48) {
            return shore.toward(player, lake.x() + 0.5, lake.z() + 0.5, 2.8);
        }
        Pos best = null;
        double nearest = 3.7;
        for (var face : player.view().blocks()) {
            if (!face.face().equals("up") || face.y() < lake.y() || face.y() > lake.y() + 1
                    || Mining.liquid(face.block()) || Mining.vegetation(face.block())) {
                continue;
            }
            Pos position = Pos.of(face);
            double distance = Math.hypot(face.x() - lake.x(), face.z() - lake.z());
            double score = distance + 0.25 * position.distance(player);
            if (score < nearest && position.distance(player) < 3.5 && missed.getOrDefault(position, -1) < player.tick()) {
                nearest = score;
                best = position;
            }
        }
        if (best == null) {
            return Pos.aim(player, (player.x() + lake.x() + 0.5) / 2, lake.y(), (player.z() + lake.z() + 0.5) / 2);
        }
        var equip = Mining.equip(player, player.find(WATER::equals));
        if (equip != null) {
            return equip;
        }
        var aim = Pos.aim(player, best.x() + 0.5, best.y() + 1, best.z() + 0.5);
        var hit = player.view().crosshair();
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        if (!best.matches(hit) || !hit.face().equals("up")) {
            missed.put(best, player.tick() + 135);
            return lake.aim(player);
        }
        source = best.offset(0, 1, 0);
        poured = player.tick();
        coolFails = 0;
        coolFailSpot = null;
        cooled.put(lake, player.tick() + 450);
        attempts = 70;
        return player.still().interact();
    }

    private static boolean supporting(Observation player, Pos pos) {
        return pos.y() < player.y() && Math.abs(pos.x() + 0.5 - player.x()) < 0.82
                && Math.abs(pos.z() + 0.5 - player.z()) < 0.82;
    }

    private Controls collect(Observation player) {
        int limit = player.tick() < reserveUntil ? 20 : 10;
        if (player.tick() >= pickupUntil || player.count(OBSIDIAN) >= limit || !player.onGround()) {
            return null;
        }
        Observation.SeenEntity nearest = null;
        double distance = 4.5;
        for (var entity : player.view().entities()) {
            if (!OBSIDIAN.equals(entity.item()) || Math.abs(entity.hitY() - player.y()) > 1.4) {
                continue;
            }
            double range = Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z());
            if (range < distance && !Explore.unsafe(player, entity.aim(player).yaw())) {
                nearest = entity;
                distance = range;
            }
        }
        return nearest == null ? null : nearest.aim(player).move(distance > 0.45, false).sneaking();
    }

    private Controls targetSurface(Observation player) {
        return Pos.aim(player, target.x() + 0.5, target.y() + 0.95, target.z() + 0.5);
    }

    private Controls soak(Observation player) {
        var water = player.find(WATER::equals);
        var pick = player.find(PICK::equals);
        var down = targetSurface(player).sneaking();
        if (!Mining.aligned(player, down)) {
            return down;
        }
        var hit = player.view().crosshair();
        if (water == null || pick == null || !target.matches(hit) || !hit.face().equals("up")
                || !hit.block().equals(OBSIDIAN)) {
            waterAfter = player.tick() + 55;
            return down;
        }
        if (water.slot() != player.selectedSlot()) {
            return Crafting.equip(player, water.slot()).sneaking();
        }
        source = target.offset(0, 1, 0);
        poured = player.tick();
        toolBefore = pick.durability();
        stopDigging = 0;
        return down.interact();
    }

    private Controls extract(Observation player) {
        if (player.count(OBSIDIAN) > picked || player.tick() > deadline || supporting(player, target)) {
            skipped.put(target, player.tick() + 250);
            target = null;
            scan = 5;
            return player.still();
        }
        var hit = player.view().crosshair();
        var aim = targetSurface(player);
        Pos feet = Pos.feet(player);
        if (!mining && player.tick() >= waterAfter && player.onGround() && player.tick() <= approachUntil
                && target.y() == feet.y() - 1 && target.distance(player) <= 2.4) {
            return soak(player);
        }
        if (target.matches(hit) && hit.block().equals(OBSIDIAN)) {
            if (!mining && player.tick() < approachUntil && player.onGround() && target.distance(player) > 1.2
                    && (target.y() == feet.y() - 1 || target.y() == feet.y()) && !Explore.unsafe(player, aim.yaw())) {
                if (!Double.isNaN(approachX) && Math.hypot(player.x() - approachX, player.z() - approachZ) < 0.05) {
                    if (++approachStall >= 8) {
                        approachUntil = player.tick();
                    }
                } else {
                    approachX = player.x();
                    approachZ = player.z();
                    approachStall = 0;
                }
                if (player.tick() < approachUntil) {
                    return aim.move(true, false).sneaking();
                }
            }
            mining = true;
            pickupUntil = player.tick() + 45;
            var dig = Mining.breakBlock(player).sneaking();
            if (target.y() >= feet.y()) {
                seal.watch(player, dig);
            }
            return dig;
        }
        if (mining) {
            var drop = collect(player);
            if (drop != null) {
                return drop;
            }
        }
        if (!Mining.aligned(player, aim)) {
            return aim.sneaking();
        }
        // Clearing a cooled wall for optional return-portal blocks can reopen a lava spill.
        if (!mining && picked < 10 && hit != null && hit.y() >= feet.y() && Navigator.dryGround(hit.block())
                && !hit.block().equals("minecraft:bedrock") && !hit.block().equals(OBSIDIAN)
                && !supporting(player, Pos.of(hit)) && !Explore.unsafe(player, player.yaw())
                && approach.safeToMine(player, Pos.of(hit))) {
            return Mining.breakBlock(player).sneaking();
        }
        if (mining && player.tick() < pickupUntil) {
            return aim.move(target.distance(player) > 0.52 && !Explore.unsafe(player, aim.yaw()), false).sneaking();
        }
        skipped.put(target, player.tick() + 160);
        target = null;
        return player.still();
    }

    private static boolean lavaAtFace(Observation player) {
        Pos feet = Pos.feet(player);
        for (var face : player.view().blocks()) {
            if (face.block().equals(LAVA) && face.y() >= feet.y() && face.y() <= feet.y() + 2
                    && Pos.of(face).distance(player) < 2.2) {
                return true;
            }
        }
        return false;
    }
}
