package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class Explore {
    private final Map<Pos, Integer> visits = new HashMap<>();
    private final Map<Pos, Integer> coarseVisits = new HashMap<>();
    private final Map<Pos, Integer> macroVisits = new HashMap<>();
    private final byte[] terrain = new byte[13 * 13];
    private final boolean[] lavaBuffer = new boolean[13 * 13];
    private Pos surveyOrigin;
    private boolean lavaSeen;
    private final Navigator detour = new Navigator();
    private final CaveExit caveExit = new CaveExit();
    private final boolean trees;
    private final boolean seekWater;
    private int detourUntil;
    private float heading;
    private float candidate;
    private double best;
    private boolean candidateFoliage;
    private double scan;
    private int nextScan;
    private int stuck;
    private int walkTicks;
    private double lastX;
    private double lastZ;
    private double prevY = Double.NaN;
    private Pos area;
    private int searching;
    private Pos opening;
    private int cutUntil;
    private int cutDirection;
    private Pos landing;
    private int landBy;
    private int lastStepTick = -100;
    private boolean wasInWater;
    private float avoidWaterYaw;
    private int avoidWaterUntil;
    private Pos roamAnchor;
    private int roamAnchorTick;
    private int waterTurns;
    private float crossYaw;
    private int crossStartTick;
    private int crossUntil;
    private boolean crossEnteredWater;
    private Pos crossStart;
    private Pos crossProgressPos;
    private int crossProgressTick;
    private int crossCooldown;
    private int crossIndex;
    private boolean hasExpedition;
    private float expeditionYaw;
    private Pos expeditionOrigin;
    private double bestOutward;
    private double lastRiverReset;
    private int lastOutwardTick;
    private int riverBlocks;
    private int steerSign = 1;
    private int edgeTurns;
    private Pos lastMacro;
    private Pillar pitLift;
    private Pos pitFeet;
    private final int[] pitWalls = new int[4];
    private int pitStuck;
    private Pos pitArea;
    private final int[] pitAreaWalls = new int[4];
    private int pitHighMask;
    private int pitAreaTicks;
    private int pitLastTick = -100;
    private boolean pitSurveying;
    private int pitSurveyTicks;
    private Pos pitCol;
    private int pitGoalY;
    private int pitDeadline;
    private int pitCooldown;

    Explore(boolean trees) {
        this(trees, false);
    }

    Explore(boolean trees, boolean seekWater) {
        this.trees = trees;
        this.seekWater = seekWater;
    }

    boolean escapingCave() {
        return trees && caveExit.active();
    }

    boolean crossingWater(Observation player) {
        if (!trees || caveExit.active() || player.tick() >= crossUntil || player.air() < 275 || player.y() < 58) {
            return false;
        }
        if (crossProgressTick > 0 && player.tick() - crossProgressTick > 85) {
            return false;
        }
        return true;
    }

    Controls step(Observation player) {
        int now = player.tick();
        boolean falling = !Double.isNaN(prevY) && player.y() < prevY - 0.02;
        prevY = player.y();
        boolean resumedFromWater = lastStepTick >= 0 && now - lastStepTick > 10
                && wasInWater && !player.inWater() && player.onGround();
        lastStepTick = now;
        wasInWater = player.inWater();

        Pos curMacro = macroRegion(player.x(), player.z());
        if (lastMacro != null && !lastMacro.equals(curMacro)) {
            macroVisits.put(lastMacro, now + 24000);
        }
        lastMacro = curMacro;
        if (hasExpedition && !player.inWater()) {
            double outward = outwardProgress(player);
            if (outward > bestOutward + 6.0) {
                bestOutward = outward;
                lastOutwardTick = now;
                edgeTurns = 0;
            }
            if (outward > lastRiverReset + 18.0) {
                riverBlocks = 0;
                lastRiverReset = outward;
            }
            if (now >= crossUntil && !caveExit.active() && now - lastOutwardTick > 650) {
                rotateExpedition(player, now);
            }
        }
        if (trees) {
            if (roamAnchor == null || roamAnchor.distance(player) > 28) {
                roamAnchor = Pos.feet(player);
                roamAnchorTick = now;
                waterTurns = 0;
            }
            if (now < crossUntil) {
                if (player.inWater()) {
                    crossEnteredWater = true;
                }
                if (crossProgressPos == null || crossProgressPos.distance(player) > 2.5) {
                    crossProgressPos = Pos.feet(player);
                    crossProgressTick = now;
                    if (player.inWater() && now - crossStartTick < 2600) {
                        crossUntil = Math.max(crossUntil, now + 200);
                    }
                }
                boolean landedFar = crossEnteredWater && !player.inWater() && player.onGround()
                        && crossStart != null && crossStart.distance(player) > 10;
                boolean stalled = now - crossProgressTick > 85 || player.air() < 275 || player.y() < 58;
                if (landedFar || stalled) {
                    crossUntil = 0;
                    crossEnteredWater = false;
                    if (landedFar) {
                        roamAnchor = Pos.feet(player);
                        roamAnchorTick = now;
                        waterTurns = 0;
                        riverBlocks = 0;
                        heading = crossYaw;
                        resetExpedition(player, crossYaw, now);
                        nextScan = walkTicks;
                    } else {
                        crossCooldown = now + 260;
                        avoidWaterYaw = crossYaw;
                        avoidWaterUntil = now + 220;
                        heading = trees && hasExpedition ? steerAround(65) : (crossYaw + 115) % 360;
                        nextScan = walkTicks;
                    }
                } else {
                    if (player.inWater()) {
                        return Controls.look(crossYaw, 10).move(true, true);
                    }
                    if (!unsafe(player, crossYaw)) {
                        return Controls.look(crossYaw, 28).move(true, jump(player));
                    }
                    crossUntil = 0;
                    crossCooldown = now + 180;
                }
            }
            var cave = caveExit.step(player, candidateFoliage && player.y() >= 58);
            if (cave != null) {
                return cave;
            }
        }

        if (resumedFromWater && !crossingWater(player)) {
            avoidWaterYaw = heading;
            avoidWaterUntil = now + 260;
            waterTurns++;
            riverBlocks++;
            heading = (heading + 115) % 360;
            scan = 0;
            nextScan = walkTicks;
            detourUntil = 0;
        }

        var pit = pitEscape(player);
        if (pit != null) {
            return pit;
        }
        var escape = clearPath(player);
        if (escape != null) {
            return escape;
        }
        if (now < detourUntil) {
            return detour.wander(player);
        }
        if (walkTicks == 0 && nextScan == 0 && scan == 0) {
            heading = player.yaw();
            lastX = player.x();
            lastZ = player.z();
        }
        if (walkTicks >= nextScan && scan == 0 && !player.inWater()) {
            double moved = walkTicks > 0 ? Math.hypot(lastX - player.x(), lastZ - player.z()) : 10;
            if (walkTicks > 0 && moved < 2.5) {
                heading = trees && hasExpedition ? steerAround(55) : (heading + 112) % 360;
            }
            if (now < avoidWaterUntil && Math.cos(Math.toRadians(heading - avoidWaterYaw)) > 0.35) {
                heading = (avoidWaterYaw + 115) % 360;
            }
            lastX = player.x();
            lastZ = player.z();
            visits.values().removeIf(until -> until <= now);
            coarseVisits.values().removeIf(until -> until <= now);
            macroVisits.values().removeIf(until -> until <= now);
            visits.put(region(player.x(), player.z()), now + 1200);
            coarseVisits.put(coarseRegion(player.x(), player.z()), now + 6000);
            candidate = heading;
            best = -100;
            candidateFoliage = false;
            scan = 360;
        }
        shoreline(player);
        if (scan > 0) {
            consider(player);
            double step = Math.clamp(player.view().horizontalFov() * 0.8, 12, 72);
            scan = Math.max(0, scan - step);
            nextScan = walkTicks + ((trees || seekWater) && hasExpedition && stuck == 0 ? 64 : 42);
            if (scan == 0) {
                heading = candidate;
                if (!hasExpedition || trees && candidateFoliage) {
                    resetExpedition(player, heading, now);
                }
                if (trees && candidateFoliage && now >= crossCooldown && player.y() >= 58
                        && player.air() >= 275 && waterInDirection(player, heading, false)) {
                    startCrossing(player, heading, 360);
                }
            }
            return Controls.look((float) (heading + scan), 8).move(false, player.inWater());
        }
        walkTicks++;
        if (!player.onGround() && !player.inWater()
                && (unsafe(player, heading) || falling && !support(player, heading))) {
            return Controls.look(heading, 50).move(false, false).sneaking();
        }
        stuck = player.horizontalCollision() ? stuck + 1 : 0;
        if (stuck > 14 || unsafe(player, heading)) {
            float turn = trees && hasExpedition ? steerAround(55) : (heading + 109) % 360;
            if (lavaSeen && (unsafe(player, turn) || lavaInDirection(player, turn))) {
                turn = (heading - 109) % 360;
                if (unsafe(player, turn) || lavaInDirection(player, turn)) {
                    turn = (heading + 180) % 360;
                    nextScan = walkTicks;
                }
            }
            heading = turn;
            stuck = 0;
            return Controls.look(heading, 25).move(false, player.inWater());
        }
        if (!seekWater && player.onGround() && !player.inWater() && waterInDirection(player, heading, true)) {
            avoidWaterYaw = heading;
            avoidWaterUntil = now + 180;
            waterTurns++;
            riverBlocks++;
            if (trees && now >= crossCooldown && player.y() >= 58 && player.air() >= 275) {
                if (roamAnchor != null && now - roamAnchorTick > 360 && waterTurns >= 3) {
                    float dir = (avoidWaterYaw + (crossIndex++ % 2 == 0 ? 0 : 90)) % 360;
                    startCrossing(player, dir, 1100);
                    return Controls.look(crossYaw, 28).move(true, jump(player));
                }
                if (hasExpedition && riverBlocks >= 3 && now - lastOutwardTick > 240
                        && waterInDirection(player, expeditionYaw, false)) {
                    startCrossing(player, expeditionYaw, 900);
                    return Controls.look(crossYaw, 28).move(true, jump(player));
                }
            }
            heading = trees && hasExpedition ? steerAround(65) : (heading + 115) % 360;
            nextScan = walkTicks;
            return Controls.look(heading, 25);
        }
        if (player.onGround() && !player.inWater() && !support(player, heading)) {
            var bank = !trees && !player.horizontalCollision() ? bankStep(player) : null;
            if (bank != null) {
                heading = bank.yaw();
                return bank.pitch(38).move(true, false);
            }
            if (!player.horizontalCollision()) {
                var down = Controls.look(heading, 58);
                if (!Mining.aligned(player, down)) {
                    return down.sneaking();
                }
            }
            if (trees && hasExpedition && ++edgeTurns < 3) {
                heading = steerAround(55);
                nextScan = player.horizontalCollision() ? Math.max(nextScan, walkTicks + 16) : walkTicks;
                return Controls.look(heading, 32).sneaking();
            }
            edgeTurns = 0;
            detourUntil = now + 28;
            nextScan = walkTicks;
            return detour.wander(player);
        }
        return Controls.look(heading, 38).move(true, jump(player));
    }

    private void resetExpedition(Observation player, float yaw, int now) {
        hasExpedition = true;
        expeditionYaw = yaw;
        expeditionOrigin = Pos.feet(player);
        bestOutward = 0;
        lastRiverReset = 0;
        lastOutwardTick = now;
    }

    private Controls bankStep(Observation player) {
        Pos feet = Pos.feet(player);
        boolean water = false;
        Controls best = null;
        double alignment = 0.3;
        for (var face : player.view().blocks()) {
            if (Math.abs(face.x() - feet.x()) > 2 || Math.abs(face.z() - feet.z()) > 2) {
                continue;
            }
            if (face.block().equals("minecraft:water") && Math.abs(face.y() - feet.y()) <= 2) {
                water = true;
                continue;
            }
            if (Math.abs(face.x() - feet.x()) + Math.abs(face.z() - feet.z()) != 1
                    || face.y() < feet.y() - 1 || face.y() > feet.y()
                    || !face.face().equals("up") || !Navigator.dryGround(face.block())) {
                continue;
            }
            var aim = Pos.of(face).aim(player);
            double score = Math.cos(Math.toRadians(heading - aim.yaw()));
            if (score > alignment && support(player, aim.yaw()) && !unsafe(player, aim.yaw())
                    && !hasSolidAt(player, face.x(), face.y() + 1, face.z())
                    && !hasSolidAt(player, face.x(), face.y() + 2, face.z())) {
                best = aim;
                alignment = score;
            }
        }
        return water ? best : null;
    }

    private double outwardProgress(Observation player) {
        double rad = Math.toRadians(expeditionYaw);
        return (player.x() - expeditionOrigin.x()) * -Math.sin(rad)
                + (player.z() - expeditionOrigin.z()) * Math.cos(rad);
    }

    private void rotateExpedition(Observation player, int now) {
        float left = (expeditionYaw + 90) % 360;
        float right = (expeditionYaw + 270) % 360;
        boolean leftVisited = visitedAhead(player, left);
        boolean rightVisited = visitedAhead(player, right);
        float chosen;
        if (leftVisited != rightVisited) {
            chosen = leftVisited ? right : left;
        } else {
            steerSign = -steerSign;
            chosen = (expeditionYaw + (steerSign > 0 ? 90 : 270)) % 360;
        }
        resetExpedition(player, chosen, now);
        riverBlocks = 0;
        heading = chosen;
        nextScan = walkTicks;
    }

    private boolean visitedAhead(Observation player, float yaw) {
        double rad = Math.toRadians(yaw);
        double tx = player.x() - Math.sin(rad) * 36;
        double tz = player.z() + Math.cos(rad) * 36;
        return macroVisits.containsKey(macroRegion(tx, tz));
    }

    private float steerAround(float delta) {
        double aligned = Math.cos(Math.toRadians(heading - expeditionYaw));
        if (aligned > 0.7) {
            return (expeditionYaw + steerSign * delta + 360) % 360;
        }
        double side = Math.sin(Math.toRadians(heading - expeditionYaw));
        if (side * steerSign > 0) {
            steerSign = -steerSign;
            return (expeditionYaw + steerSign * delta + 360) % 360;
        }
        steerSign = -steerSign;
        nextScan = walkTicks;
        return (expeditionYaw + steerSign * (delta + 35) + 360) % 360;
    }

    private void startCrossing(Observation player, float yaw, int duration) {
        crossYaw = yaw;
        crossStartTick = player.tick();
        crossUntil = player.tick() + duration;
        crossEnteredWater = player.inWater();
        crossStart = Pos.feet(player);
        crossProgressPos = Pos.feet(player);
        crossProgressTick = player.tick();
        heading = yaw;
    }

    private Controls pitEscape(Observation player) {
        int now = player.tick();
        if (pitGoalY > 0) {
            var feet = Pos.feet(player);
            var stack = player.find(Mining::filler);
            if (stack == null) {
                stack = player.find(Mining::falling);
            }
            if (stack == null || pitLift == null || player.inWater() || player.inLava() || player.burning()
                    || now > pitDeadline || pitCol == null
                    || feet.x() != pitCol.x() || feet.z() != pitCol.z()) {
                pitGoalY = 0;
                pitCol = null;
                pitLift = null;
                pitCooldown = now + 240;
                return null;
            }
            if (player.onGround() && feet.y() >= pitGoalY) {
                pitGoalY = 0;
                pitCol = null;
                pitLift = null;
                pitCooldown = now + 120;
                pitStuck = 0;
                pitArea = null;
                pitAreaTicks = 0;
                searching = 0;
                opening = null;
                detourUntil = 0;
                nextScan = walkTicks;
                return null;
            }
            return pitLift.rise(player, stack);
        }
        if (player.inWater() || player.inLava() || player.burning() || !player.onGround()
                || !player.dimension().equals("minecraft:overworld") || player.y() < 35) {
            pitSurveying = false;
            pitStuck = 0;
            return null;
        }
        var feet = Pos.feet(player);
        if (now - pitLastTick > 20 || pitArea == null || pitArea.distance(player) > 2.6
                || Math.abs(pitArea.y() - feet.y()) > 2) {
            pitArea = feet;
            java.util.Arrays.fill(pitAreaWalls, 0);
            pitHighMask = 0;
            pitAreaTicks = 0;
            pitSurveying = false;
        }
        pitLastTick = now;
        pitAreaTicks++;
        for (var face : player.view().blocks()) {
            int dx = face.x() - pitArea.x();
            int dz = face.z() - pitArea.z();
            int dy = face.y() - pitArea.y();
            if (dy < 1 || dy > 8 || !Navigator.dryGround(face.block())) {
                continue;
            }
            if (!face.block().endsWith("_leaves") && Math.abs(dx) <= 4 && Math.abs(dz) <= 4) {
                if (dx > 0) {
                    pitHighMask |= 1;
                } else if (dx < 0) {
                    pitHighMask |= 2;
                }
                if (dz > 0) {
                    pitHighMask |= 4;
                } else if (dz < 0) {
                    pitHighMask |= 8;
                }
            }
            if (dy > 6) {
                continue;
            }
            if (dx > 0 && dx <= 2 && Math.abs(dz) <= 1) {
                pitAreaWalls[0] |= 1 << dy;
            } else if (dx < 0 && dx >= -2 && Math.abs(dz) <= 1) {
                pitAreaWalls[1] |= 1 << dy;
            }
            if (dz > 0 && dz <= 2 && Math.abs(dx) <= 1) {
                pitAreaWalls[2] |= 1 << dy;
            } else if (dz < 0 && dz >= -2 && Math.abs(dx) <= 1) {
                pitAreaWalls[3] |= 1 << dy;
            }
        }
        if (!feet.equals(pitFeet)) {
            pitFeet = feet;
            java.util.Arrays.fill(pitWalls, 0);
            pitStuck = 0;
        }
        if (now < pitCooldown) {
            return null;
        }
        int highSides = Integer.bitCount(pitHighMask);
        int goal = 0;
        boolean widePit = false;
        if (!Pillar.recordWalls(player, feet, pitWalls)) {
            if (pitAreaTicks >= 150 && feet.y() >= 52 && highSides >= 1 && !roofDirectlyAbove(player, feet)) {
                goal = feet.y() + 2;
                widePit = true;
            } else {
                pitSurveying = false;
                pitStuck = 0;
                pitCooldown = now + 120;
                return null;
            }
        } else {
            goal = Pillar.pitRim(feet, pitWalls, 1);
            if (goal <= feet.y()) {
                pitStuck = 0;
                int areaGoal = Pillar.pitRim(pitArea, pitAreaWalls, 1);
                if (areaGoal > feet.y() && areaGoal <= feet.y() + 6 && pitAreaTicks >= 80) {
                    goal = areaGoal;
                    widePit = true;
                } else if (pitAreaTicks >= 150 && feet.y() >= 52 && highSides >= 1) {
                    goal = feet.y() + 2;
                    widePit = true;
                }
            }
        }
        if (goal <= feet.y()) {
            return null;
        }
        if (!pitSurveying && !widePit && ++pitStuck < 45) {
            return null;
        }
        var stack = player.find(Mining::filler);
        if (stack == null) {
            stack = player.find(Mining::falling);
        }
        if (stack == null) {
            boolean allowHard = pitAreaTicks >= 180;
            var hit = player.view().crosshair();
            if (hit != null && (softPitWall(hit.block()) || allowHard && hardPitWall(hit.block()))
                    && hit.y() >= feet.y() && hit.y() <= feet.y() + 1
                    && Pos.of(hit).distance(player) < 2.4) {
                if (softPitWall(hit.block())) {
                    var shovel = player.find(item -> item.endsWith("_shovel"));
                    if (shovel != null && shovel.slot() != player.selectedSlot()) {
                        return Crafting.equip(player, shovel.slot());
                    }
                    return player.still().mine();
                }
                return Mining.breakBlock(player);
            }
            Observation.BlockFace fallback = null;
            for (var face : player.view().blocks()) {
                if (face.y() >= feet.y() && face.y() <= feet.y() + 1
                        && Math.abs(face.x() - feet.x()) + Math.abs(face.z() - feet.z()) == 1) {
                    if (softPitWall(face.block())) {
                        return Pos.of(face).aim(player);
                    }
                    if (allowHard && hardPitWall(face.block())
                            && (fallback == null || face.y() > fallback.y())) {
                        fallback = face;
                    }
                }
            }
            return fallback != null ? Pos.of(fallback).aim(player) : null;
        }
        var up = Controls.look(player.yaw(), -90);
        if (!Mining.aligned(player, up)) {
            if (!pitSurveying) {
                pitSurveyTicks = 0;
                pitSurveying = true;
            }
            if (++pitSurveyTicks <= 5) {
                return up;
            }
            pitSurveying = false;
            pitCooldown = now + 240;
            pitStuck = 0;
            return null;
        }
        pitSurveying = false;
        pitCol = feet;
        pitGoalY = goal;
        pitDeadline = now + 240;
        pitLift = new Pillar();
        return pitLift.rise(player, stack);
    }

    private static boolean roofDirectlyAbove(Observation player, Pos feet) {
        for (var face : player.view().blocks()) {
            if (face.x() == feet.x() && face.z() == feet.z() && face.y() > feet.y() && face.y() <= feet.y() + 6
                    && !face.block().endsWith("_leaves")) {
                return true;
            }
        }
        return false;
    }

    private static boolean softPitWall(String block) {
        return switch (block) {
            case "minecraft:sand", "minecraft:red_sand", "minecraft:dirt", "minecraft:grass_block",
                 "minecraft:coarse_dirt", "minecraft:rooted_dirt", "minecraft:gravel",
                 "minecraft:snow_block", "minecraft:mud", "minecraft:clay", "minecraft:podzol" -> true;
            default -> false;
        };
    }

    private static boolean hardPitWall(String block) {
        return Navigator.dryGround(block) && !block.equals("minecraft:bedrock") && !block.endsWith("obsidian");
    }

    private Controls clearPath(Observation player) {
        if (landing != null) {
            if (player.tick() < landBy && !player.inWater() && player.y() > landing.y() + 1.02
                    && landing.distance(player) < 2) {
                return landing.aim(player).move(landing.distance(player) > 0.46, false);
            }
            landing = null;
        }
        if (!player.onGround() || player.inWater()) {
            return null;
        }
        var feet = Pos.feet(player);
        if (area == null || area.distance(player) > 6 || Math.abs(area.y() - feet.y()) > 2) {
            area = feet;
            searching = 0;
            opening = null;
        }
        if (opening == null && ++searching >= 140) {
            searching = 90;
            for (var face : player.view().blocks()) {
                boolean snow = snowLayer(face);
                int groundY = snow ? face.y() - 1 : face.y();
                if ((snow || face.face().equals("up") && Navigator.dryGround(face.block()))
                        && groundY <= feet.y() - 2 && groundY >= feet.y() - 4
                        && Math.abs(face.x() - feet.x()) + Math.abs(face.z() - feet.z()) == 1
                        && !unsafe(player, Pos.of(face).aim(player).yaw())) {
                    landing = snow ? Pos.of(face).offset(0, -1, 0) : Pos.of(face);
                    landBy = player.tick() + 15;
                    return landing.aim(player).move(true, false);
                }
            }
            double angle = Math.toRadians(90 * (cutDirection++ % 4));
            opening = feet.offset((int) -Math.round(Math.sin(angle)), 0, (int) Math.round(Math.cos(angle)));
            cutUntil = player.tick() + 42;
        }
        if (opening == null) {
            return null;
        }
        if (player.tick() >= cutUntil || opening.distance(player) > 2.4 || opening.distance(player) < 0.45) {
            opening = null;
            return null;
        }
        var hit = player.view().crosshair();
        var look = opening.offset(0, -1, 0).aim(player);
        if (hit != null && hit.x() == opening.x() && hit.z() == opening.z()) {
            if (Mining.vegetation(hit.block()) && hit.y() >= feet.y() - 1
                    && (hit.y() >= feet.y() || Pos.of(hit).distance(player) > 0.9)) {
                return player.still().mine().sneaking();
            }
            if (hit.y() < feet.y() && hit.y() >= feet.y() - 3 && Navigator.dryGround(hit.block())
                    && hit.face().equals("up") && !player.horizontalCollision()) {
                return look.move(true, false);
            }
        }
        if (!Mining.aligned(player, look)) {
            return look.sneaking();
        }
        opening = null;
        return null;
    }

    private void consider(Observation player) {
        // A later view in the same sweep can reveal a pool beside the leading route.
        if (lavaInDirection(player, candidate)) {
            best = -100;
            candidate = heading;
            candidateFoliage = false;
        }
        Pos currentMacro = macroRegion(player.x(), player.z());
        double minDist = trees ? 2.5 : 0.65;
        double maxUp = trees ? 8.0 : 5.0;
        for (var face : player.view().blocks()) {
            var point = Pos.of(face);
            boolean foliage = face.block().endsWith("_leaves");
            if (!foliage && (!face.face().equals("up") || Mining.liquid(face.block()) || dangerBlock(face.block()))) {
                continue;
            }
            if (!trees && (foliage || !snowLayer(face) && !Navigator.dryGround(face.block()))) {
                continue;
            }
            double distance = point.distance(player);
            int groundY = snowLayer(face) ? face.y() - 1 : face.y();
            if (distance < minDist || groundY < player.y() - 3 || !foliage && groundY > player.y() + maxUp) {
                continue;
            }
            float yaw = point.aim(player).yaw();
            double score = (hasExpedition ? 3.5 : 6.0) * Math.cos(Math.toRadians(heading - yaw))
                    + Math.min(14, distance) / 5.0;
            if (hasExpedition) {
                score += (trees ? 8.5 : 6.5) * Math.cos(Math.toRadians(expeditionYaw - yaw));
                Pos targetMacro = macroRegion(face.x(), face.z());
                if (!targetMacro.equals(currentMacro) && macroVisits.containsKey(targetMacro)) {
                    score -= 14;
                }
            }
            if (visits.containsKey(region(face.x(), face.z()))) {
                score -= 10;
            }
            if (coarseVisits.containsKey(coarseRegion(face.x(), face.z()))) {
                score -= 9;
            }
            if (lavaInDirection(player, yaw)) {
                continue;
            }
            if (!foliage && waterInDirection(player, yaw, false)) {
                if (seekWater) {
                    score += 20;
                } else if (!trees) {
                    continue;
                } else {
                    score -= 18;
                }
            }
            if (seekWater && player.y() > 70 && groundY < player.y() - 0.5) {
                score += Math.min(8, (player.y() - groundY) * 2.0);
            }
            if (!foliage && player.tick() < avoidWaterUntil
                    && Math.cos(Math.toRadians(yaw - avoidWaterYaw)) > 0.35) {
                score -= 22;
            }
            if (!trees && distance < 4) {
                if (groundY > Math.floor(player.y()) || unsafe(player, yaw)) {
                    continue;
                }
                score -= 8;
            }
            if (foliage) {
                score += 24;
            } else if (trees && greenGround(face.block())) {
                score += 3;
            } else if (!trees && face.block().equals("minecraft:grass_block")) {
                score += 6;
            }
            if (score > best) {
                best = score;
                candidate = yaw;
                candidateFoliage = foliage;
            }
        }
    }

    private void shoreline(Observation player) {
        java.util.Arrays.fill(terrain, (byte) 0);
        var feet = Pos.feet(player);
        if (scan == 0 || scan == 360 || !feet.equals(surveyOrigin)) {
            if (lavaSeen) {
                java.util.Arrays.fill(lavaBuffer, false);
                lavaSeen = false;
            }
            surveyOrigin = feet;
        }
        for (var face : player.view().blocks()) {
            int dx = face.x() - feet.x(), dz = face.z() - feet.z();
            if (Math.abs(dx) > 6 || Math.abs(dz) > 6) {
                continue;
            }
            int index = (dx + 6) * 13 + dz + 6;
            if (face.block().equals("minecraft:lava")
                    && face.y() >= player.y() - 4 && face.y() <= player.y() + 2) {
                for (int x = Math.max(-6, dx - 1); x <= Math.min(6, dx + 1); x++) {
                    for (int z = Math.max(-6, dz - 1); z <= Math.min(6, dz + 1); z++) {
                        lavaBuffer[(x + 6) * 13 + z + 6] = true;
                    }
                }
                lavaSeen = true;
                continue;
            }
            int groundY = snowLayer(face) ? face.y() - 1 : face.y();
            if (groundY < player.y() - 3 || groundY > player.y() + 1) {
                continue;
            }
            if (face.block().equals("minecraft:water")) {
                terrain[index] |= 1;
            } else if (snowLayer(face) || face.face().equals("up") && Navigator.dryGround(face.block())) {
                terrain[index] |= 2;
            }
        }
    }

    private boolean lavaInDirection(Observation player, float yaw) {
        if (!lavaSeen) {
            return false;
        }
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        double fx = player.x() - Math.floor(player.x()), fz = player.z() - Math.floor(player.z());
        for (int step = 1; step <= 6; step++) {
            int x = (int) Math.floor(fx - sin * step);
            int z = (int) Math.floor(fz + cos * step);
            if (Math.abs(x) <= 6 && Math.abs(z) <= 6 && lavaBuffer[(x + 6) * 13 + z + 6]) {
                return true;
            }
        }
        return false;
    }

    private boolean waterInDirection(Observation player, float yaw, boolean immediate) {
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        double fx = player.x() - Math.floor(player.x()), fz = player.z() - Math.floor(player.z());
        int wetCells = 0;
        int previous = 6 * 13 + 6;
        for (int step = 1; step <= 6; step++) {
            int x = (int) Math.floor(fx - sin * step);
            int z = (int) Math.floor(fz + cos * step);
            int index = (x + 6) * 13 + z + 6;
            if (index == previous) {
                continue;
            }
            previous = index;
            if (terrain[index] == 1) {
                if (immediate && wetCells == 0 && step > 2) {
                    return false;
                }
                if (++wetCells == 3) {
                    return true;
                }
            } else if ((terrain[index] & 2) != 0 && (wetCells > 0 || immediate && step == 1 && terrain[index] == 2)) {
                return false;
            }
        }
        return false;
    }

    private static Pos region(double x, double z) {
        return new Pos((int) Math.floor(x / 6), 0, (int) Math.floor(z / 6));
    }

    private static Pos coarseRegion(double x, double z) {
        return new Pos((int) Math.floor(x / 16), 0, (int) Math.floor(z / 16));
    }

    private static Pos macroRegion(double x, double z) {
        return new Pos((int) Math.floor(x / 32), 0, (int) Math.floor(z / 32));
    }

    private static boolean greenGround(String block) {
        return block.equals("minecraft:grass_block") || block.equals("minecraft:podzol")
                || block.equals("minecraft:moss_block");
    }

    private static boolean dangerBlock(String block) {
        return block.equals("minecraft:cactus") || block.equals("minecraft:powder_snow")
                || block.equals("minecraft:magma_block") || block.equals("minecraft:sweet_berry_bush")
                || block.equals("minecraft:fire") || block.equals("minecraft:campfire");
    }

    static boolean jump(Observation player) {
        return player.inWater() || player.onGround() && player.horizontalCollision();
    }

    static boolean support(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        int fx = (int) Math.floor(player.x());
        int fz = (int) Math.floor(player.z());
        int x = (int) Math.floor(player.x() - Math.sin(angle));
        int z = (int) Math.floor(player.z() + Math.cos(angle));
        int footY = (int) Math.floor(player.y());
        if (player.horizontalCollision() && x != fx && z != fz) {
            boolean wallZ = hasSolidAt(player, fx, footY, z) || hasSolidAt(player, fx, footY + 1, z);
            boolean wallX = hasSolidAt(player, x, footY, fz) || hasSolidAt(player, x, footY + 1, fz);
            boolean wallDiag = hasSolidAt(player, x, footY, z) || hasSolidAt(player, x, footY + 1, z);
            if (wallZ || wallX || wallDiag) {
                boolean slideX = !wallX && hasSupportAt(player, x, fz, player.y(), true);
                boolean slideZ = !wallZ && hasSupportAt(player, fx, z, player.y(), true);
                boolean stepUp = player.onGround() && !hasSolidAt(player, fx, footY + 2, fz)
                        && (safeStep(player, x, footY, fz) && (wallZ || slideZ)
                        || safeStep(player, fx, footY, z) && (wallX || slideX))
                        && (wallDiag || hasSupportAt(player, x, z, player.y(), true));
                return slideX || slideZ || stepUp;
            }
        }
        return hasSupportAt(player, x, z, player.y(), !player.onGround());
    }

    private static boolean snowLayer(Observation.BlockFace face) {
        return face.block().equals("minecraft:snow") && face.face().equals("up");
    }

    private static boolean safeStep(Observation player, int x, int footY, int z) {
        boolean base = false;
        for (var face : player.view().blocks()) {
            if (face.x() != x || face.z() != z) {
                continue;
            }
            if (face.y() == footY && (dangerBlock(face.block()) || Mining.liquid(face.block()))) {
                return false;
            }
            if (face.y() == footY && !Mining.vegetation(face.block())) {
                base = true;
            }
            if ((face.y() == footY + 1 || face.y() == footY + 2)
                    && (!Mining.vegetation(face.block()) || dangerBlock(face.block()) || Mining.liquid(face.block()))) {
                return false;
            }
        }
        return base;
    }

    private static boolean hasSupportAt(Observation player, int x, int z, double playerY, boolean topOnly) {
        int footY = (int) Math.floor(playerY);
        for (var face : player.view().blocks()) {
            if (face.x() != x || face.z() != z) {
                continue;
            }
            if (snowLayer(face)) {
                int groundY = face.y() - 1;
                if (groundY >= playerY - 3 && groundY <= playerY) {
                    return true;
                }
                continue;
            }
            if (face.y() >= playerY - 3 && face.y() <= playerY
                    && (!Mining.vegetation(face.block()) || face.block().endsWith("_leaves") && face.face().equals("up"))
                    && !face.block().equals("minecraft:lava") && !face.block().equals("minecraft:powder_snow")) {
                if (face.face().equals("up")) {
                    return true;
                }
                if (!topOnly && face.y() == footY && !hasSolidAt(player, x, footY + 1, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasSolidAt(Observation player, int x, int y, int z) {
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.y() == y && face.z() == z
                    && !Mining.liquid(face.block()) && (!Mining.vegetation(face.block()) || face.block().endsWith("_leaves"))) {
                return true;
            }
        }
        return false;
    }

    // Intersect the entire step with a lava cell expanded by the player's half width and slide margin.
    static boolean crossesLava(Observation player, Observation.BlockFace face, double sx, double sz) {
        if (!face.block().equals("minecraft:lava") || face.y() < player.y() - 2
                || face.y() >= player.y() + 2 || player.inLava()) {
            return false;
        }
        double dx = face.x() + 0.5 - player.x();
        double dz = face.z() + 0.5 - player.z();
        return dx * sx + dz * sz > 0
                && Math.abs(dx - sx * 0.75) < 0.88 + Math.abs(sx) * 0.75
                && Math.abs(dz - sz * 0.75) < 0.88 + Math.abs(sz) * 0.75
                && Math.abs(dx * sz - dz * sx) < 0.88 * (Math.abs(sx) + Math.abs(sz));
    }

    static boolean unsafe(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        int x1 = (int) Math.floor(player.x() - 1.0 * sin);
        int z1 = (int) Math.floor(player.z() + 1.0 * cos);
        int x2 = (int) Math.floor(player.x() - 1.45 * sin);
        int z2 = (int) Math.floor(player.z() + 1.45 * cos);
        boolean surface = player.y() > 57 && player.dimension().equals("minecraft:overworld");
        for (var face : player.view().blocks()) {
            if (surface && crossesLava(player, face, -sin, cos)) {
                return true;
            }
            boolean ahead = face.x() == x1 && face.z() == z1 || face.x() == x2 && face.z() == z2;
            int landingY = face.block().equals("minecraft:snow") ? face.y() : face.y() + 1;
            if (ahead && (face.block().equals("minecraft:lava")
                    || face.block().equals("minecraft:powder_snow")
                    || face.face().equals("up") && landingY < player.y() - 3
                    && !face.block().equals("minecraft:water"))) {
                return true;
            }
        }
        return false;
    }
}
