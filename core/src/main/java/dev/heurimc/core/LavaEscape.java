package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class LavaEscape {
    private record SeenFace(Pos wall, Pos place, String block, String face, int until) {}

    private final Map<Pos, Integer> dryBanks = new HashMap<>();
    private final Map<Pos, Integer> waterPools = new HashMap<>();
    private final Map<Pos, Integer> magmaBanks = new HashMap<>();
    private final Map<Pos, SeenFace> wallFaces = new HashMap<>();
    private final Map<Pos, Integer> solidBlocks = new HashMap<>();
    private final Map<Pos, Integer> lavaCells = new HashMap<>();
    private final Map<Pos, Integer> failedPlaces = new HashMap<>();
    private final Map<Pos, Integer> rejectedBanks = new HashMap<>();
    private final Map<Pos, Integer> nearbySteps = new HashMap<>();
    private Pos inflow;
    private int inflowSeen;
    private int spillUntil;
    private Pos lavaOrigin;
    private int retreatDirIndex;
    private int retreatStuck;

    private Pos bank;
    private boolean bankIsMagma;
    private int bankUntil;
    private Pos pendingWall;
    private Pos pendingPlace;
    private int placeWait;
    private int placeTries;
    private int placeDeadline;
    private int totalPlaceFails;
    private int placeCooldownUntil;
    private int lastLavaTick = -100;
    private int lavaSurfaceY = Integer.MIN_VALUE;
    private Pos plungeSurface;
    private int plungeSeen;
    private double lastY = Double.NaN;
    private int lastStepTick = -100;
    private double riseRate;
    private float escapeYaw;
    private int steerUntil;
    private int stuckTicks;
    private int magmaHoldUntil;
    private int eatUntil;
    private int eatFoodBefore;
    private float eatHpBefore;
    private LavaSeal shaft = new LavaSeal();
    private Pillar lift;
    private int liftAfter;

    void reset() {
        shaft = new LavaSeal();
        lift = null;
        liftAfter = 0;
        dryBanks.clear();
        waterPools.clear();
        magmaBanks.clear();
        wallFaces.clear();
        solidBlocks.clear();
        lavaCells.clear();
        failedPlaces.clear();
        rejectedBanks.clear();
        nearbySteps.clear();
        inflow = null;
        spillUntil = 0;
        lavaOrigin = null;
        retreatDirIndex = 0;
        retreatStuck = 0;
        bank = null;
        bankIsMagma = false;
        pendingWall = pendingPlace = null;
        totalPlaceFails = 0;
        placeCooldownUntil = 0;
        lastLavaTick = -100;
        lavaSurfaceY = Integer.MIN_VALUE;
        plungeSurface = null;
        lastY = Double.NaN;
        lastStepTick = -100;
        riseRate = 0;
        steerUntil = 0;
        stuckTicks = 0;
        magmaHoldUntil = 0;
        eatUntil = 0;
    }

    Controls shaftEscape(Observation player) {
        var seal = shaft.guardShaft(player);
        if (player.inLava()) {
            if (player.tick() < spillUntil && player.y() < inflow.y() - 2) {
                spillUntil = 0;
            }
            if (player.onGround() && player.tick() >= spillUntil && seal == null && shaft.escapeBase(player) == null
                    && inflow != null && player.tick() - inflowSeen <= 3
                    && inflow.y() == Pos.feet(player).y() + 1 && inflow.distance(player) < 2) {
                spillUntil = player.tick() + 100;
                nearbySteps.forEach((step, until) -> {
                    double distance = step.distance(player);
                    if (until > player.tick() && distance > 0.8 && distance < 2.5) {
                        dryBanks.put(step, player.tick() + 20);
                    }
                });
                nearbySteps.clear();
            }
            // A fast fall can put even the first in-lava eye position below the surface just seen.
            if (plungeSurface != null && player.tick() - plungeSeen <= 3 && plungeSurface.distance(player) < 1.3
                    && player.eyeY() < plungeSurface.y() + 1) {
                lavaSurfaceY = Math.max(lavaSurfaceY, plungeSurface.y());
            }
            plungeSurface = null;
            lastLavaTick = player.tick();
            lavaOrigin = Pos.feet(player);
            retreatDirIndex = 0;
            retreatStuck = 0;
        } else if (player.onGround()) {
            plungeSurface = null;
            spillUntil = 0;
            rememberApproach(player);
        } else {
            var hit = player.view().crosshair();
            if (hit != null && hit.block().equals("minecraft:lava") && hit.face().equals("up")
                    && player.y() >= hit.y() + 1 && player.y() < hit.y() + 4 && Pos.of(hit).distance(player) < 1.3) {
                plungeSurface = Pos.of(hit);
                plungeSeen = player.tick();
            }
        }
        if (seal != null) {
            return seal;
        }
        var base = shaft.escapeBase(player);
        if (base == null) {
            lift = null;
            return null;
        }
        var block = player.find(Mining::filler);
        if (block == null || player.onGround() && player.y() >= base.y() + 1.95) {
            shaft.endShaftEscape();
            lift = null;
            return null;
        }
        if (player.inLava()) {
            lift = null;
            // Stay over the witnessed floor while rising through the flow.
            if (base.distance(player) > 0.2) {
                return base.aim(player).pitch(75).move(true, true);
            }
            var down = Controls.look(player.yaw(), 90).move(false, true);
            if (block.slot() != player.selectedSlot()) {
                return Crafting.equip(player, block.slot()).move(false, true);
            }
            var hit = player.view().crosshair();
            if (player.y() >= base.y() + 1.01 && player.y() < base.y() + 1.9
                    && player.tick() >= liftAfter && Mining.aligned(player, down) && hit != null
                    && (base.offset(0, -1, 0).matches(hit) && hit.face().equals("up")
                    || hit.block().equals("minecraft:lava") && hit.x() == base.x() && hit.z() == base.z())) {
                liftAfter = player.tick() + 4;
                return down.interact();
            }
            return down;
        }
        if (lift == null) {
            if (!player.onGround()) {
                return player.still();
            }
            lift = new Pillar();
        }
        var action = lift.rise(player, block);
        if (action.attack()) {
            // Leave a low roof intact to avoid opening a second leak.
            shaft.endShaftEscape();
            lift = null;
            return null;
        }
        return action;
    }

    // The first view inside a sideways spill can contain only the lava around the eyes.
    private void rememberApproach(Observation player) {
        int now = player.tick();
        int y = Pos.feet(player).y();
        if (now % 16 == 0) {
            nearbySteps.values().removeIf(until -> until <= now);
        }
        double nearest = 2;
        for (var face : player.view().blocks()) {
            if (face.y() < y - 1 || face.y() > y + 1 || Math.abs(face.x() + 0.5 - player.x()) >= 2.5
                    || Math.abs(face.z() + 0.5 - player.z()) >= 2.5) {
                continue;
            }
            if (face.block().equals("minecraft:lava")) {
                Pos source = Pos.of(face);
                nearbySteps.remove(source);
                nearbySteps.remove(source.offset(0, -1, 0));
                nearbySteps.remove(source.offset(0, -2, 0));
                if (face.y() == y + 1 && source.distance(player) < nearest) {
                    inflow = source;
                    inflowSeen = now;
                    nearest = source.distance(player);
                }
            } else if (face.y() <= y && face.face().equals("up") && safeNonMagma(face.block())) {
                nearbySteps.put(Pos.of(face), now + 20);
            }
        }
    }

    void clearIdle(Observation player) {
        bank = null;
        bankIsMagma = false;
        pendingWall = pendingPlace = null;
        stuckTicks = 0;
        eatUntil = 0;
        lastY = Double.NaN;
        riseRate = 0;
        if (player.onGround() && !player.inWater() && player.tick() - lastLavaTick > 25) {
            lavaSurfaceY = Integer.MIN_VALUE;
            totalPlaceFails = 0;
            dryBanks.clear();
            waterPools.clear();
            magmaBanks.clear();
            wallFaces.clear();
            solidBlocks.clear();
            lavaCells.clear();
            rejectedBanks.clear();
            lavaOrigin = null;
            retreatDirIndex = 0;
            retreatStuck = 0;
        }
    }

    private boolean needsOverworldRetreat(Observation player) {
        int now = player.tick();
        if (!player.dimension().equals("minecraft:overworld") || player.inLava() || player.inWater()
                || !player.onGround() || now - lastLavaTick > 100 || lavaOrigin == null
                || Combat.immediateThreat(player)) {
            return false;
        }
        Pos feet = Pos.feet(player);
        return Math.abs(lavaOrigin.y() - feet.y()) <= 1 && lavaOrigin.distance(player) < 5.0;
    }

    boolean active(Observation player) {
        int now = player.tick();
        if (player.inLava()) {
            lastLavaTick = now;
            lavaOrigin = Pos.feet(player);
            retreatDirIndex = 0;
            retreatStuck = 0;
            return true;
        }
        if (player.inWater()) {
            return false;
        }
        if (needsOverworldRetreat(player)) {
            return true;
        }
        if (!player.onGround() && now - lastLavaTick <= 14) {
            return true;
        }
        if (player.onGround() && onMagma(player) && (player.burning() || now - lastLavaTick <= 100)) {
            return true;
        }
        return player.onGround() && player.burning() && !imminentThreat(player)
                && (now < eatUntil || player.health() <= 12.0f && player.find("minecraft:golden_apple"::equals) != null
                || afterburnMeal(player));
    }

    // A poured bucket may have solidified the descent channel. Regenerate before resuming it.
    private static boolean afterburnMeal(Observation player) {
        return player.dimension().equals("minecraft:overworld") && player.health() <= 14.5f && player.food() < 20
                && player.count("minecraft:water_bucket") == 0 && !Combat.immediateThreat(player);
    }

    Controls step(Observation player, Pos safe, Pos previous, boolean allowItems) {
        int now = player.tick();
        riseRate = (!Double.isNaN(lastY) && now - lastStepTick == 1)
                ? Math.max(0.0, Math.min(0.14, player.y() - lastY)) : 0.0;
        lastY = player.y();
        lastStepTick = now;
        observe(player);
        if (bank != null && !bankIsMagma && (!clearHeadroom(bank, now) || lavaCells.getOrDefault(bank, 0) > now
                || now < spillUntil && player.inLava() && bank.y() + 1 <= player.y() && bank.distance(player) < 0.2)) {
            dryBanks.remove(bank);
            bank = null;
            stuckTicks = 0;
        }
        // A low ceiling or a higher lava layer may only appear while aiming at the wall.
        if (pendingPlace != null && !clearHeadroom(pendingPlace, now)) {
            pendingWall = pendingPlace = null;
            placeTries = 0;
        }
        if (player.inLava()) {
            lastLavaTick = now;
            lavaOrigin = Pos.feet(player);
            retreatDirIndex = 0;
            retreatStuck = 0;
            if (lavaSurfaceY == Integer.MIN_VALUE || player.y() >= lavaSurfaceY + 1.25) {
                lavaSurfaceY = (int) Math.floor(player.y());
            }
        }

        // Grounded outside lava: handle magma recovery, overworld tunnel retreat, or emergency eating.
        if (!player.inLava() && player.onGround()) {
            bank = null;
            bankIsMagma = false;
            if (onMagma(player)) {
                return recoverFromMagma(player, allowItems);
            }
            pendingWall = pendingPlace = null;
            if (needsOverworldRetreat(player)) {
                var retreat = overworldRetreat(player);
                if (retreat != null) {
                    return retreat;
                }
                lavaOrigin = null;
            }
            if (allowItems && player.burning() && !imminentThreat(player)) {
                var meal = emergencyEat(player, true, !afterburnMeal(player));
                if (meal != null) {
                    return meal;
                }
            }
            return null;
        }

        // In lava or airborne jump-apex right after lava
        boolean inLava = player.inLava();
        boolean climbing = now < spillUntil && (!inLava || riseRate >= 0.005);
        boolean avoidPlacement = climbing || now < spillUntil && lavaSurfaceY > player.y() + 0.1;
        if (pendingPlace != null) {
            if (isConfirmedSolid(player, pendingPlace)) {
                dryBanks.put(pendingPlace, now + 80);
                bank = pendingPlace;
                bankIsMagma = false;
                bankUntil = now + 45;
                pendingWall = pendingPlace = null;
                placeTries = 0;
                totalPlaceFails = 0;
            } else if (avoidPlacement || coversStep(pendingPlace, now) || !allowItems || now > placeDeadline
                    || placeTries >= 2 || pendingPlace.distance(player) > 4.2 || overlapsPlayer(player, pendingPlace)) {
                failedPlaces.put(pendingPlace, now + 60);
                if (placeTries >= 2 || now > placeDeadline) {
                    if (++totalPlaceFails >= 2) {
                        placeCooldownUntil = now + 80;
                    }
                }
                pendingWall = pendingPlace = null;
                placeTries = 0;
            } else if (inLava || holdingBlock(player)) {
                var placeAct = drivePlace(player, inLava);
                if (placeAct != null) {
                    return placeAct;
                }
            }
        }

        // Stay on course as the jump crests above the bank's normal swimming range.
        if (!inLava && bankIsMagma && bank != null && now < bankUntil && bank.distance(player) < 1.4
                && magmaBanks.getOrDefault(bank, 0) > now && clearHeadroom(bank, now)) {
            return climbToward(player, bank, false, true);
        }
        // A crouched landing on adjacent magma beats aiming through a wall for a distant bank.
        Pos waterPool = inLava && player.dimension().equals("minecraft:overworld")
                ? bestWater(player, 6.0) : null;
        Pos dry = waterPool != null ? waterPool : bestBank(player, dryBanks, 7.0);
        Pos magma = bestBank(player, magmaBanks, 7.0);
        boolean beside = magma != null && magma.y() == lavaSurfaceY && magma.distance(player) < 1.4
                && (dry == null || dry.distance(player) > 1.5)
                && player.dimension().equals("minecraft:the_nether");
        if (beside && (bank == null || now >= bankUntil || !bankIsMagma && bank.distance(player) > 1.5)) {
            bank = magma;
            bankIsMagma = true;
            bankUntil = now + 35;
            stuckTicks = 0;
        } else if (!beside && dry != null
                && (bank == null || bankIsMagma || dry.distance(player) + 0.5 < bank.distance(player))) {
            bank = dry;
            bankIsMagma = false;
            bankUntil = now + 30;
        }

        // If committed to a non-magma dry bank, swim & climb onto it (never interrupt mid-air apex!)
        if (bank != null && !bankIsMagma && now < bankUntil) {
            if (inLava && player.horizontalCollision() && !climbing && ++stuckTicks > 8) {
                dryBanks.remove(bank);
                waterPools.remove(bank);
                rejectedBanks.put(bank, now + 80);
                bank = null;
                stuckTicks = 0;
            } else {
                if (climbing) {
                    bankUntil = Math.max(bankUntil, now + 6);
                }
                if (!player.horizontalCollision() || climbing) {
                    stuckTicks = 0;
                }
                return climbToward(player, bank, inLava, false);
            }
        }

        // 2. While in lava, try placing a wall-supported dry foothold right next to us when allowed
        if (inLava && allowItems && !beside && !avoidPlacement && now >= placeCooldownUntil && pickBlock(player) != null) {
            SeenFace candidate = bestWallFoothold(player);
            if (candidate != null) {
                pendingWall = candidate.wall();
                pendingPlace = candidate.place();
                placeTries = 0;
                placeWait = 0;
                placeDeadline = now + 12;
                var placeAct = drivePlace(player, true);
                if (placeAct != null) {
                    return placeAct;
                }
            }
        }

        // 3. Emergency fallback: climb onto a nearby magma_block bank (0 dmg once sneaking on it!)
        if (magma != null && (bank == null || now >= bankUntil || magma.distance(player) + 0.5 < bank.distance(player))) {
            bank = magma;
            bankIsMagma = true;
            bankUntil = now + 32;
        }
        if (bank != null && now < bankUntil) {
            if (inLava && player.horizontalCollision() && (!beside || riseRate < 0.005) && ++stuckTicks > 10) {
                if (bankIsMagma) {
                    magmaBanks.remove(bank);
                } else {
                    dryBanks.remove(bank);
                }
                rejectedBanks.put(bank, now + 80);
                bank = null;
                stuckTicks = 0;
            } else {
                if (!player.horizontalCollision()) {
                    stuckTicks = 0;
                }
                return climbToward(player, bank, inLava, bankIsMagma);
            }
        }

        // 4. Deep open lava (no bank or wall foothold visible): eat emergency food while rising if needed
        if (allowItems && (inLava || now < eatUntil)) {
            var eat = emergencyEat(player, false, false);
            if (eat != null) {
                return eat;
            }
        }

        if (player.horizontalCollision()) {
            stuckTicks++;
        } else {
            stuckTicks = 0;
        }
        if (now >= steerUntil || stuckTicks >= 5) {
            Pos toward = safe != null && safe.distance(player) > 1.25 ? safe : previous;
            if (stuckTicks < 5 && toward != null && toward.distance(player) > 0.55 && toward.distance(player) < 10) {
                escapeYaw = toward.aim(player).yaw();
            } else {
                escapeYaw = (escapeYaw + 90) % 360;
            }
            stuckTicks = 0;
            steerUntil = now + 18;
        }
        return Controls.look(escapeYaw, 22).move(true, inLava);
    }

    private Controls overworldRetreat(Observation player) {
        float baseAway = Math.round((lavaOrigin.aim(player).yaw() + 180) / 90.0f) * 90.0f;
        float[] offsets = {0, 90, -90};
        while (retreatDirIndex < offsets.length) {
            float yaw = baseAway + offsets[retreatDirIndex];
            boolean aligned = Math.abs(Math.IEEEremainder(player.yaw() - yaw, 360)) <= 35;
            if (!aligned) {
                retreatStuck = 0;
                return Controls.look(yaw, 28).sneaking();
            }
            boolean blockedByLava = false;
            for (var face : player.view().blocks()) {
                if (face.block().equals("minecraft:lava") && Math.abs(face.y() - player.y()) <= 1.5
                        && Pos.of(face).distance(player) < 2.6
                        && Math.cos(Math.toRadians(Pos.of(face).aim(player).yaw() - yaw)) > 0.45) {
                    blockedByLava = true;
                    break;
                }
            }
            if (blockedByLava || Explore.unsafe(player, yaw)) {
                retreatDirIndex++;
                retreatStuck = 0;
                continue;
            }
            if (player.horizontalCollision()) {
                if (++retreatStuck >= 4) {
                    retreatDirIndex++;
                    retreatStuck = 0;
                    continue;
                }
            } else {
                retreatStuck = 0;
            }
            boolean supported = Explore.support(player, yaw);
            var move = Controls.look(yaw, 28).move(true, supported && Explore.jump(player));
            return supported ? move : move.sneaking();
        }
        return null;
    }

    private Controls climbToward(Observation player, Pos target, boolean inLava, boolean magma) {
        double tx = target.x() + 0.5;
        double tz = target.z() + 0.5;
        double ty = target.y() + 1.0;
        float yaw = Pos.aim(player, tx, ty, tz).yaw();
        var move = Controls.look(yaw, 24).move(true, inLava);
        if (magma && !inLava && Math.abs(player.x() - tx) < 0.90 && Math.abs(player.z() - tz) < 0.90) {
            return move.sneaking();
        }
        return move;
    }

    private Controls drivePlace(Observation player, boolean inLava) {
        int now = player.tick();
        if (now < placeWait) {
            return Controls.look(player.yaw(), player.pitch()).move(false, inLava);
        }
        Stack mat = pickBlock(player);
        if (mat == null) {
            pendingWall = pendingPlace = null;
            return null;
        }
        if (mat.slot() != player.selectedSlot()) {
            return mat.slot() < 9
                    ? Controls.look(player.yaw(), player.pitch()).move(false, inLava).select(mat.slot())
                    : Crafting.equip(player, mat.slot()).move(false, inLava);
        }
        double aimX = (pendingWall.x() + pendingPlace.x() + 1) * 0.5;
        double aimZ = (pendingWall.z() + pendingPlace.z() + 1) * 0.5;
        double predRise = !inLava ? 0.0 : (player.onGround() ? 0.03 : riseRate);
        double aimY = player.eyeY() > pendingWall.y() + 0.9
                ? Math.max(pendingWall.y() + 0.55, pendingWall.y() + 0.94 - predRise)
                : pendingWall.y() + 0.55;
        var aim = Pos.aim(player, aimX, aimY, aimZ);
        var hit = player.view().crosshair();
        if (hit != null && pendingPlace.matches(hit) && safeNonMagma(hit.block())) {
            dryBanks.put(pendingPlace, now + 80);
            bank = pendingPlace;
            bankIsMagma = false;
            bankUntil = now + 45;
            pendingWall = pendingPlace = null;
            return climbToward(player, bank, inLava, false);
        }
        if (hit != null && pendingWall.matches(hit) && pendingPlace.equals(Pos.adjacent(hit))) {
            placeWait = now + 2;
            placeTries++;
            return aim.interact().move(false, inLava);
        }
        // While rising, the desired pitch changes every tick even against the same obstruction.
        boolean occluded = inLava && hit != null && !pendingWall.matches(hit) && Navigator.dryGround(hit.block())
                && Math.abs(player.pitch() - aim.pitch()) < 3
                && Math.cos(Math.toRadians(player.yaw() - aim.yaw())) > 0.999;
        if (!occluded && !Mining.aligned(player, aim)) {
            return aim.move(false, inLava);
        }
        placeTries++;
        return aim.move(false, inLava);
    }

    private Controls recoverFromMagma(Observation player, boolean allowItems) {
        int now = player.tick();
        Pos feet = Pos.feet(player);
        if (magmaHoldUntil == 0) {
            magmaHoldUntil = now + 90;
        }
        if (pendingPlace != null) {
            if (isConfirmedSolid(player, pendingPlace)) {
                dryBanks.put(pendingPlace, now + 80);
                pendingWall = pendingPlace = null;
                placeTries = 0;
            } else if (!allowItems || now > placeDeadline || placeTries >= 3
                    || pendingPlace.distance(player) > 2.2 || overlapsPlayer(player, pendingPlace)) {
                failedPlaces.put(pendingPlace, now + 60);
                pendingWall = pendingPlace = null;
                placeTries = 0;
            } else {
                var act = drivePlace(player, false);
                if (act != null) {
                    return act.sneaking();
                }
            }
        }

        // Step onto an adjacent safe non-magma dry block if visible
        Pos below = feet.offset(0, -1, 0);
        Pos stepOff = null;
        double best = 1.75;
        for (var entry : dryBanks.entrySet()) {
            if (entry.getValue() <= now) {
                continue;
            }
            Pos p = entry.getKey();
            if (p.equals(below) || Math.abs(p.y() + 1 - feet.y()) > 1 || !clearHeadroom(p, now)) {
                continue;
            }
            double d = p.distance(player);
            if (d < best) {
                best = d;
                stepOff = p;
            }
        }
        if (stepOff != null) {
            boolean stepUp = stepOff.y() + 1 > feet.y();
            var aim = stepOff.aim(player);
            return stepUp ? aim.move(true, true) : aim.move(true, false).sneaking();
        }

        // Otherwise place a safe non-magma block beside us if we have blocks and a clickable wall
        if (allowItems && pickBlock(player) != null) {
            SeenFace beside = bestWallFoothold(player);
            if (beside != null && beside.place().y() == feet.y() - 1 && beside.place().distance(player) < 1.75) {
                pendingWall = beside.wall();
                pendingPlace = beside.place();
                placeTries = 0;
                placeWait = 0;
                placeDeadline = now + 14;
                var act = drivePlace(player, false);
                if (act != null) {
                    return act.sneaking();
                }
            }
        }

        // While safely sneaking on magma, yield if a close mob/fireball threatens so Combat can shield
        if (imminentThreat(player)) {
            return null;
        }
        if (allowItems) {
            var eat = emergencyEat(player, true, false);
            if (eat != null) {
                return eat;
            }
        }

        if (now >= magmaHoldUntil && !player.burning()) {
            magmaHoldUntil = 0;
            return null;
        }
        return player.still().sneaking();
    }

    private Controls emergencyEat(Observation player, boolean sneak, boolean gappleOnly) {
        int now = player.tick();
        if (now < eatUntil && (player.food() > eatFoodBefore || player.health() > eatHpBefore + 2.5f)) {
            eatUntil = 0;
        }
        Stack food = player.find("minecraft:golden_apple"::equals);
        boolean canGapple = food != null && player.health() <= 14.0f;
        if (!canGapple) {
            if (gappleOnly || player.food() >= 20 || player.health() > 14.5f) {
                eatUntil = 0;
                return null;
            }
            food = bestReadyFood(player);
            if (food == null) {
                eatUntil = 0;
                return null;
            }
        }
        if (food.slot() != player.selectedSlot()) {
            eatFoodBefore = player.food();
            eatHpBefore = player.health();
            eatUntil = now + 45;
            if (food.slot() < 9) {
                var act = player.still().move(false, player.inLava()).select(food.slot());
                return sneak ? act.sneaking() : act;
            }
            var equip = Crafting.equip(player, food.slot());
            return sneak ? equip.sneaking() : equip.move(false, player.inLava());
        }
        if (eatUntil <= now) {
            eatFoodBefore = player.food();
            eatHpBefore = player.health();
            eatUntil = now + 42;
        }
        var act = player.still().interact().move(false, player.inLava());
        return sneak ? act.sneaking() : act;
    }

    private static Stack bestReadyFood(Observation player) {
        Stack best = null;
        int bestVal = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() >= 36) {
                continue;
            }
            String item = stack.item();
            if (Food.edible(item) && !Food.raw(item) && !item.equals("minecraft:golden_apple")) {
                int val = Food.value(item);
                if (best == null || val > bestVal || val == bestVal && stack.slot() < 9 && best.slot() >= 9) {
                    best = stack;
                    bestVal = val;
                }
            }
        }
        return best;
    }

    private void observe(Observation player) {
        int now = player.tick();
        if (now % 16 == 0) {
            dryBanks.values().removeIf(u -> u <= now);
            waterPools.values().removeIf(u -> u <= now);
            magmaBanks.values().removeIf(u -> u <= now);
            wallFaces.values().removeIf(f -> f.until() <= now);
            failedPlaces.values().removeIf(u -> u <= now);
            rejectedBanks.values().removeIf(u -> u <= now);
            solidBlocks.values().removeIf(u -> u <= now);
            lavaCells.values().removeIf(u -> u <= now);
        }
        for (BlockFace face : player.view().blocks()) {
            Pos pos = Pos.of(face);
            String block = face.block();
            if (block.equals("minecraft:lava")) {
                lavaCells.put(pos, now + 80);
                if (player.inLava() && face.face().equals("up") && pos.distance(player) < 1.3
                        && Math.abs(pos.y() - player.y()) <= 1.0) {
                    lavaSurfaceY = Math.max(lavaSurfaceY, pos.y());
                }
                dryBanks.remove(pos);
                if (now < spillUntil) {
                    dryBanks.remove(pos.offset(0, -1, 0));
                    dryBanks.remove(pos.offset(0, -2, 0));
                }
                magmaBanks.remove(pos);
                waterPools.remove(pos);
                solidBlocks.remove(pos);
                continue;
            }
            if (block.equals("minecraft:water") && player.dimension().equals("minecraft:overworld")
                    && pos.distance(player) <= 6.5 && Math.abs(pos.y() - player.y()) <= 2.5) {
                waterPools.put(pos, now + 70);
                lavaCells.remove(pos);
                continue;
            }
            if (!Mining.liquid(block) && (!Mining.vegetation(block) || block.endsWith("_leaves"))) {
                solidBlocks.put(pos, now + 60);
                lavaCells.remove(pos);
            }
            if (pos.distance(player) > 7.5 || Math.abs(pos.y() - player.y()) > 4.0) {
                continue;
            }
            if (face.face().equals("up")) {
                if (rejectedBanks.getOrDefault(pos, 0) > now) {
                    continue;
                }
                if (safeNonMagma(block)) {
                    dryBanks.put(pos, now + 70);
                } else if (block.equals("minecraft:magma_block")) {
                    magmaBanks.put(pos, now + 70);
                }
            } else if (!face.face().equals("down") && (safeNonMagma(block) || block.equals("minecraft:magma_block"))) {
                Pos adj = Pos.adjacent(face);
                if (adj.distance(player) <= 4.0) {
                    SeenFace prev = wallFaces.get(adj);
                    SeenFace next = new SeenFace(pos, adj, block, face.face(), now + 50);
                    if (prev == null || prev.until() <= now
                            || aimReach(player, next) < aimReach(player, prev)) {
                        wallFaces.put(adj, next);
                    }
                }
            }
        }
    }

    private static double aimReach(Observation player, SeenFace sf) {
        double aimX = (sf.wall().x() + sf.place().x() + 1) * 0.5;
        double aimZ = (sf.wall().z() + sf.place().z() + 1) * 0.5;
        double aimY = player.eyeY() > sf.wall().y() + 0.9 ? sf.wall().y() + 0.94 : sf.wall().y() + 0.55;
        return Math.hypot(Math.hypot(aimX - player.x(), aimZ - player.z()), aimY - player.eyeY());
    }

    private Pos bestWater(Observation player, double maxDist) {
        int now = player.tick();
        Pos best = null;
        double bestDist = maxDist;
        for (var entry : waterPools.entrySet()) {
            if (entry.getValue() <= now) {
                continue;
            }
            Pos p = entry.getKey();
            if (p.y() > player.y() + 1.1 || p.y() < player.y() - 2.1
                    || lavaCells.getOrDefault(p, 0) > now) {
                continue;
            }
            double d = p.distance(player);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private Pos bestBank(Observation player, Map<Pos, Integer> map, double maxDist) {
        int now = player.tick();
        int maxY = lavaSurfaceY != Integer.MIN_VALUE ? lavaSurfaceY : (int) Math.floor(player.y() + 0.15);
        Pos best = null;
        double bestDist = maxDist;
        for (var entry : map.entrySet()) {
            if (entry.getValue() <= now) {
                continue;
            }
            Pos p = entry.getKey();
            if (p.y() > maxY || p.y() < player.y() - 1.8 || !clearHeadroom(p, now)) {
                continue;
            }
            double d = p.distance(player);
            if (now < spillUntil && map == dryBanks) {
                if (p.y() > player.y() + 0.1 || d >= maxDist) {
                    continue;
                }
                d += 1.5 * Math.cos(Math.toRadians(p.aim(player).yaw() - inflow.aim(player).yaw()));
            }
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private boolean coversStep(Pos place, int now) {
        return now < spillUntil && (dryBanks.getOrDefault(place.offset(0, -1, 0), 0) > now
                || dryBanks.getOrDefault(place.offset(0, -2, 0), 0) > now);
    }

    private SeenFace bestWallFoothold(Observation player) {
        int now = player.tick();
        int targetY = lavaSurfaceY != Integer.MIN_VALUE ? lavaSurfaceY : (int) Math.floor(player.y());
        SeenFace best = null;
        double bestDist = 3.2;
        for (var sf : wallFaces.values()) {
            if (sf.until() <= now) {
                continue;
            }
            Pos place = sf.place();
            if (place.y() != targetY || failedPlaces.getOrDefault(place, 0) > now || coversStep(place, now)) {
                continue;
            }
            if (solidBlocks.getOrDefault(place, 0) > now || overlapsPlayer(player, place) || !clearHeadroom(place, now)) {
                continue;
            }
            if (aimReach(player, sf) > 4.25) {
                continue;
            }
            double d = place.distance(player);
            if (d < bestDist) {
                bestDist = d;
                best = sf;
            }
        }
        return best;
    }

    private boolean isConfirmedSolid(Observation player, Pos pos) {
        var hit = player.view().crosshair();
        if (hit != null && pos.matches(hit) && safeNonMagma(hit.block())) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (pos.matches(face) && safeNonMagma(face.block())) {
                return true;
            }
        }
        return false;
    }

    private boolean clearHeadroom(Pos floor, int now) {
        Pos a = floor.offset(0, 1, 0);
        Pos b = floor.offset(0, 2, 0);
        return solidBlocks.getOrDefault(a, 0) <= now
                && solidBlocks.getOrDefault(b, 0) <= now
                && lavaCells.getOrDefault(a, 0) <= now
                && lavaCells.getOrDefault(b, 0) <= now;
    }

    private static boolean overlapsPlayer(Observation player, Pos pos) {
        return pos.x() + 1.0 > player.x() - 0.305 && pos.x() < player.x() + 0.305
                && pos.z() + 1.0 > player.z() - 0.305 && pos.z() < player.z() + 0.305
                && pos.y() + 1.0 > player.y() && pos.y() < player.y() + 1.82;
    }

    private boolean onMagma(Observation player) {
        Pos below = Pos.feet(player).offset(0, -1, 0);
        if (magmaBanks.getOrDefault(below, 0) > player.tick()) {
            return true;
        }
        for (var face : player.view().blocks()) {
            if (below.matches(face) && face.block().equals("minecraft:magma_block")) {
                return true;
            }
        }
        return false;
    }

    private static boolean imminentThreat(Observation player) {
        for (var entity : player.view().entities()) {
            if (entity.item() != null) {
                continue;
            }
            String type = entity.type();
            if (type.equals("minecraft:creeper") && entity.distance(player) < 5.5
                    || type.equals("minecraft:small_fireball") && entity.distance(player) < 7.0
                    || type.equals("minecraft:fireball") && entity.distance(player) < 10.0
                    || (type.equals("minecraft:magma_cube") || type.equals("minecraft:blaze")
                    || type.equals("minecraft:wither_skeleton") || type.equals("minecraft:hoglin")
                    || type.equals("minecraft:piglin_brute")) && entity.distance(player) < 3.6) {
                return true;
            }
        }
        return false;
    }

    private static boolean holdingBlock(Observation player) {
        for (var stack : player.inventory()) {
            if (stack.slot() == player.selectedSlot()) {
                return Mining.filler(stack.item()) || Crafting.planks(stack.item());
            }
        }
        return false;
    }

    private static Stack pickBlock(Observation player) {
        Stack hotbar = null;
        Stack inv = null;
        Stack planks = null;
        for (var stack : player.inventory()) {
            if (stack.slot() >= 36) {
                continue;
            }
            String item = stack.item();
            if (Mining.filler(item)) {
                if (stack.slot() < 9 && hotbar == null) {
                    hotbar = stack;
                } else if (inv == null) {
                    inv = stack;
                }
            } else if (Crafting.planks(item) && planks == null) {
                planks = stack;
            }
        }
        if (hotbar != null) {
            return hotbar;
        }
        return inv != null ? inv : planks;
    }

    private static boolean safeNonMagma(String block) {
        return Navigator.dryGround(block)
                && !block.equals("minecraft:magma_block")
                && !block.endsWith("_leaves");
    }
}
