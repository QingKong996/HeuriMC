package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class WaterEscape {
    private enum PinMode { NONE, DIVE, SWIM_GAP, CLEAR_CEIL }

    private static final int[][] CARDINALS = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};

    private final WaterPocket pocket = new WaterPocket();
    private int wet;
    private int dry;
    private int blocked;
    private Pos lastSwim;
    private int lastProgress;
    private int hitWall;
    private float heading;
    private int turnCount;
    private int until;
    private Pos ledge;
    private Pos digging;
    private int clearAbove;
    private int checkAbove;
    private PinMode pinMode = PinMode.NONE;
    private Pos pinStart;
    private double pinStartY;
    private float pinYaw;
    private int pinUntil;
    private int pinCooldown;
    private int pinAttempt;
    private int pinSubTicks;
    private int pinGroundTicks;
    private int pinWallTicks;
    private int waterPinTicks;
    private int waterDirMask;
    private Pos shore;
    private int shoreUntil;
    private Pos entryBank;
    private int entryBankUntil;
    private float entryYaw;
    private int searchAfter;
    private int survey;
    private float swimYaw;
    private double remaining;
    private final Map<Pos, Integer> rejected = new HashMap<>();
    private int lastSurfaceAir = 300;
    private float inlandYaw;
    private int inlandUntil;

    static boolean needsAir(Observation player) {
        return player.inWater() && player.air() < 275;
    }

    void leaveBank(Observation player, float yaw) {
        inlandYaw = yaw;
        inlandUntil = player.tick() + 34;
    }

    Controls step(Observation player) {
        return step(player, false);
    }

    Controls step(Observation player, boolean crossing) {
        if (player.inWater()) {
            if (wet == 0) {
                entryYaw = player.yaw();
            }
            wet++;
            dry = 0;
            inlandUntil = 0;
            pocket.observe(player);
            if (player.air() >= 298 && wet >= 3 && player.air() >= lastSurfaceAir) {
                pocket.rememberAir(player);
            }
            lastSurfaceAir = player.air();
            if (needsAir(player) || !crossing && pinMode == PinMode.NONE && player.air() < 290) {
                pinMode = PinMode.NONE;
                return pocket.breathe(player);
            }
            if (pocket.exiting(player)) {
                pinMode = PinMode.NONE;
                var escape = pocket.exit(player);
                if (escape != null) {
                    return escape;
                }
            }
            if (pinMode != PinMode.NONE) {
                var rescue = stepPinRecovery(player, crossing);
                if (rescue != null) {
                    return rescue;
                }
            }
            if (player.air() < 296) {
                return Controls.look(player.yaw(), -90).move(false, true);
            }
        } else {
            lastSurfaceAir = 300;
            pinMode = PinMode.NONE;
            if (!player.onGround()) {
                if (pocket.exiting(player)) {
                    var escape = pocket.exit(player);
                    if (escape != null) {
                        return escape;
                    }
                }
                if (pocket.buildingPlatform(player)) {
                    pocket.observe(player);
                }
            }
        }
        pocket.resetTransient();
        if (player.freezing()) {
            return Controls.look(player.yaw(), 40).move(true, true).mine();
        }
        boolean full = player.count("minecraft:water_bucket") > 0;
        if (!player.inWater() && (player.onGround() || ++dry > 15)) {
            boolean fromPlatform = pocket.hasPlatform();
            if (player.onGround()) {
                if (!crossing && !fromPlatform && wet >= 16 && full) {
                    leaveBank(player, player.yaw());
                }
                entryBank = Pos.feet(player);
                entryBankUntil = player.tick() + 300;
                shore = null;
                remaining = Double.POSITIVE_INFINITY;
            }
            pocket.reset();
            survey = 0;
            searchAfter = 0;
            wet = 0;
            lastSwim = null;
            blocked = 0;
            ledge = null;
            digging = null;
            clearAbove = 0;
            until = 0;
            turnCount = 0;
            pinMode = PinMode.NONE;
            pinStart = null;
            pinUntil = 0;
            pinCooldown = 0;
            pinAttempt = 0;
            pinSubTicks = 0;
            pinGroundTicks = 0;
            pinWallTicks = 0;
            waterPinTicks = 0;
            waterDirMask = 0;
            return !crossing && player.onGround() && player.tick() < inlandUntil
                    ? inland(player) : null;
        }
        if (wet == 0) {
            return null;
        }
        if (pocket.buildingPlatform(player)) {
            var platform = pocket.buildPlatform(player);
            if (platform != null) {
                return platform;
            }
        }
        if (lastSwim == null || lastSwim.distance(player) > 1.15) {
            lastSwim = Pos.feet(player);
            lastProgress = player.tick();
            waterPinTicks = 0;
            waterDirMask = 0;
            pinAttempt = 0;
        }
        if (player.horizontalCollision()) {
            hitWall = player.tick();
        }
        boolean pinned = player.tick() - lastProgress > 36 && player.tick() - hitWall < 25
                || wet > 50 && player.tick() - lastProgress > 48;
        blocked = player.horizontalCollision() || pinned ? blocked + 1 : 0;
        if (crossing && blocked == 0 && player.tick() >= until) {
            shore = null;
            return null;
        }
        if (!crossing && (full && wet > 20 || wet > 45) && player.tick() >= until) {
            if (blocked < 12) {
                return swimToShore(player);
            }
            rejectShore(player);
        }
        if (wet > 80 && blocked >= 20 && digging == null && player.tick() >= checkAbove) {
            clearAbove = player.tick() + 110;
            checkAbove = clearAbove + 45;
        }
        if (player.tick() < clearAbove && player.inWater()) {
            var up = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, up)) {
                return up.move(false, true);
            }
            var ceiling = player.view().crosshair();
            if (ceiling != null && ceiling.y() - player.eyeY() < 1.3 && !Mining.liquid(ceiling.block())
                    && !pocket.nearLava(player, Pos.of(ceiling))
                    && (Mining.pick(player) != null || !WaterPocket.hardBlock(ceiling.block()))) {
                boolean lift = !(player.onGround() && ceiling.y() - player.eyeY() <= 4.0);
                return Mining.breakBlock(player).move(false, lift);
            }
            clearAbove = 0;
            blocked = 0;
        }
        if (blocked < 12 && player.tick() >= until) {
            return null;
        }
        if (digging == null) {
            var platform = pocket.buildPlatform(player);
            if (platform != null) {
                return platform;
            }
        }
        if (player.tick() >= until) {
            heading = until == 0 ? (float) (Math.rint(player.yaw() / 90) * 90) : nextHeading();
            until = player.tick() + (full ? 165 : 220);
            blocked = 0;
            ledge = null;
            digging = null;
        }
        if (ledge == null) {
            var ahead = Controls.look(heading, 5);
            if (Mining.aligned(player, ahead) && player.view().crosshair() != null) {
                var hit = player.view().crosshair();
                if (hit.block().equals("minecraft:water")) {
                    int idx = cardinalIndex(heading);
                    if (idx >= 0) {
                        waterDirMask |= 1 << idx;
                    }
                    if (player.tick() - lastProgress > 36 && player.horizontalCollision()) {
                        waterPinTicks++;
                    }
                } else if (!Mining.liquid(hit.block()) && Pos.of(hit).distance(player) < 2.2
                        && (Mining.pick(player) != null || !WaterPocket.hardBlock(hit.block()))) {
                    int surface = Math.max((int) Math.floor(player.y()) + 1, hit.y() - 1);
                    for (var face : player.view().blocks()) {
                        if (face.block().equals("minecraft:water") && face.face().equals("up")
                                && Pos.of(face).distance(player) < 1.7) {
                            surface = face.y() + 1;
                            break;
                        }
                    }
                    ledge = new Pos(hit.x(), surface, hit.z());
                    waterPinTicks = 0;
                } else if (!Mining.liquid(hit.block()) && Pos.of(hit).distance(player) < 2.2) {
                    heading = nextHeading();
                    until = player.tick() + 45;
                }
            }
            if (ledge == null && player.inWater()
                    && (waterPinTicks >= 16 || player.tick() - lastProgress >= 65)) {
                if (player.tick() >= pinCooldown && player.air() >= 285) {
                    return startPinRecovery(player, crossing);
                }
                if (waterPinTicks >= 16) {
                    waterPinTicks = 0;
                    heading = nextHeading();
                    until = player.tick() + 45;
                }
            }
            return ahead.move(true, !player.onGround());
        }
        if (ledge.distance(player) < 0.45 || ledge.distance(player) > 3.25) {
            ledge = null;
            digging = null;
            return Controls.look(heading, 0).move(true, true);
        }
        var hit = player.view().crosshair();
        var upper = ledge.offset(0, 1, 0);
        boolean afloat = player.air() < 296
                || !player.onGround() && (digging != null
                ? player.y() < ledge.y() - 1.12 || digging.y() + 0.5 - player.eyeY() > 3.2
                : player.y() < ledge.y() - 0.95);
        if (digging != null) {
            if (pocket.nearLava(player, digging)) {
                ledge = null;
                digging = null;
                heading = (heading + 90) % 360;
                return Controls.look(heading, 0).move(false, afloat);
            }
            if (digging.matches(hit) && !Mining.liquid(hit.block())) {
                if (Mining.pick(player) == null && WaterPocket.hardBlock(hit.block())) {
                    ledge = null;
                    digging = null;
                    heading = (heading + 90) % 360;
                    return Controls.look(heading, 0).move(true, !player.onGround());
                }
                var action = Mining.breakBlock(player);
                if (action.attack() && !player.onGround()) {
                    var outside = Pos.adjacent(hit);
                    double y = Math.clamp(player.eyeY(), digging.y() + 0.24, digging.y() + 0.76);
                    var face = Pos.aim(player, (digging.x() + outside.x() + 1) * 0.5, y,
                            (digging.z() + outside.z() + 1) * 0.5);
                    return face.mine().move(false, afloat);
                }
                return action.move(false, afloat);
            }
            var aim = digging.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim.move(false, afloat);
            }
            if (hit != null && !Mining.liquid(hit.block()) && hit.y() >= ledge.y()
                    && Pos.of(hit).distance(player) < 2.3 && !pocket.nearLava(player, Pos.of(hit))
                    && (Mining.pick(player) != null || !WaterPocket.hardBlock(hit.block()))) {
                digging = Pos.of(hit);
                return Mining.breakBlock(player).move(false, afloat);
            }
            digging = null;
        }
        for (var face : player.view().blocks()) {
            if (upper.matches(face) && !Mining.liquid(face.block()) && !pocket.nearLava(player, upper)
                    && (Mining.pick(player) != null || !WaterPocket.hardBlock(face.block()))) {
                digging = upper;
                break;
            }
            if (ledge.matches(face) && !Mining.liquid(face.block()) && !pocket.nearLava(player, ledge)
                    && (Mining.pick(player) != null || !WaterPocket.hardBlock(face.block()))) {
                digging = ledge;
            }
        }
        if (digging != null) {
            return digging.aim(player).move(false, afloat);
        }
        return ledge.aim(player).move(true, true);
    }

    private Controls startPinRecovery(Observation player, boolean crossing) {
        pinMode = PinMode.DIVE;
        pinStart = Pos.feet(player);
        pinStartY = player.y();
        pinYaw = pickPinHeading(player, pinAttempt);
        pinUntil = player.tick() + 40;
        pinSubTicks = 0;
        pinGroundTicks = 0;
        pinWallTicks = 0;
        waterPinTicks = 0;
        return stepPinRecovery(player, crossing);
    }

    private Controls stepPinRecovery(Observation player, boolean crossing) {
        int now = player.tick();
        boolean escaped = pinStart == null || pinStart.distance(player) > 1.35
                || pinMode != PinMode.SWIM_GAP && player.y() > pinStartY + 0.85;
        if (escaped) {
            pinMode = PinMode.NONE;
            blocked = 0;
            until = 0;
            waterPinTicks = 0;
            pinAttempt = 0;
            ledge = null;
            digging = null;
            return null;
        }
        if (pinMode != PinMode.CLEAR_CEIL && player.air() < 278) {
            pinMode = PinMode.NONE;
            pinCooldown = now + 30;
            pinAttempt++;
            return Controls.look(player.yaw(), -90).move(false, true);
        }
        if (now >= pinUntil) {
            pinMode = PinMode.NONE;
            pinCooldown = now + 45;
            pinAttempt++;
            heading = nextHeading();
            until = 0;
            return null;
        }

        if (pinMode == PinMode.CLEAR_CEIL) {
            if (!player.onGround() || player.air() < 296) {
                pinMode = PinMode.NONE;
                pinCooldown = now + 30;
                return null;
            }
            var up = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, up)) {
                return up.move(false, false);
            }
            var ceiling = player.view().crosshair();
            if (ceiling == null || ceiling.y() - player.eyeY() >= 1.3 || Mining.liquid(ceiling.block())) {
                pinMode = PinMode.NONE;
                blocked = 0;
                until = 0;
                return null;
            }
            if (Mining.falling(ceiling.block()) || pocket.nearLava(player, Pos.of(ceiling))
                    || Mining.pick(player) == null && !clearableUnarmed(ceiling.block())
                    || ceiling.block().equals("minecraft:bedrock") || ceiling.block().endsWith("obsidian")) {
                pinMode = PinMode.NONE;
                pinCooldown = now + 120;
                pinAttempt++;
                return null;
            }
            return Mining.breakBlock(player).move(false, false);
        }

        if (pinMode == PinMode.SWIM_GAP) {
            pinSubTicks++;
            boolean swimmingPose = player.eyeY() - player.y() < 0.8;
            if (!swimmingPose && (player.horizontalCollision() || offCenter(player, pinStart)) && pinSubTicks <= 5) {
                return centerMove(player, pinStart, 10);
            }
            if (!swimmingPose) {
                return player.food() > 6
                        ? Controls.look(pinYaw, -20).run()
                        : Controls.look(pinYaw, -20).move(true, false);
            }
            if (player.y() < Math.floor(pinStartY) + 0.90) {
                return Controls.look(pinYaw, -65).run().move(true, true);
            }
            return Controls.look(pinYaw, -5).run();
        }

        // PinMode.DIVE: release jump to sink below submerged rim, inspect lower space, or engage swim pose.
        pinSubTicks++;
        if (player.onGround()) {
            pinGroundTicks++;
        } else {
            pinGroundTicks = 0;
        }
        if (pinSubTicks <= 6 && player.y() >= pinStartY - 0.35 && pinGroundTicks < 3) {
            if (player.horizontalCollision() && offCenter(player, pinStart)) {
                return centerMove(player, pinStart, 40);
            }
            return Controls.look(pinYaw, 40).move(false, false);
        }
        if (player.onGround() && player.y() >= pinStartY - 0.35) {
            if (player.air() < 300 && player.food() > 6) {
                pinMode = PinMode.SWIM_GAP;
                pinYaw = pickPinHeading(player, pinAttempt);
                pinSubTicks = 0;
                pinUntil = now + 28;
                return stepPinRecovery(player, crossing);
            }
            if (!crossing && player.air() == 300 && pinGroundTicks >= 6) {
                pinMode = PinMode.CLEAR_CEIL;
                pinUntil = now + 200;
                return Controls.look(player.yaw(), -90).move(false, false);
            }
            if (player.horizontalCollision() && offCenter(player, pinStart)) {
                return centerMove(player, pinStart, 35);
            }
            return Controls.look(pinYaw, 35).move(false, false);
        }
        if (player.horizontalCollision()) {
            if (++pinWallTicks >= 6) {
                pinYaw = nextOpenSubmergedYaw(player, pinYaw);
                pinWallTicks = 0;
            }
        } else {
            pinWallTicks = 0;
        }
        if (pinSubTicks == 7) {
            pinYaw = pickSubmergedHeading(player, pinYaw);
        }
        float pitch = player.y() > pinStartY - 0.95 ? 24 : 5;
        if (player.food() > 6 && !player.horizontalCollision() && player.air() < 300) {
            return Controls.look(pinYaw, pitch).run();
        }
        return Controls.look(pinYaw, pitch).move(true, false);
    }

    private float pickPinHeading(Observation player, int attempt) {
        if (waterDirMask != 0) {
            int count = Integer.bitCount(waterDirMask);
            int pick = attempt % count;
            int seen = 0;
            for (int i = 0; i < 4; i++) {
                if ((waterDirMask & (1 << i)) != 0) {
                    if (seen++ == pick) {
                        return i * 90;
                    }
                }
            }
        }
        return (((int) Math.rint(heading / 90) + attempt) & 3) * 90;
    }

    private float pickSubmergedHeading(Observation player, float fallback) {
        Pos feet = Pos.feet(player);
        int start = Math.max(0, cardinalIndex(fallback));
        for (int i = 0; i < 4; i++) {
            int idx = (start + i) & 3;
            int[] dir = CARDINALS[idx];
            if (!pocket.knownSolid(feet.offset(dir[0], 0, dir[1]))
                    && !pocket.knownSolid(feet.offset(dir[0], 1, dir[1]))) {
                return idx * 90;
            }
        }
        for (int i = 0; i < 4; i++) {
            int idx = (start + i) & 3;
            int[] dir = CARDINALS[idx];
            if (!pocket.knownSolid(feet.offset(dir[0], 0, dir[1]))) {
                return idx * 90;
            }
        }
        return fallback;
    }

    private float nextOpenSubmergedYaw(Observation player, float current) {
        Pos feet = Pos.feet(player);
        int start = Math.max(0, cardinalIndex(current));
        for (int i = 1; i <= 4; i++) {
            int idx = (start + i) & 3;
            int[] dir = CARDINALS[idx];
            if (!pocket.knownSolid(feet.offset(dir[0], 0, dir[1]))
                    && !pocket.knownSolid(feet.offset(dir[0], 1, dir[1]))) {
                return idx * 90;
            }
        }
        for (int i = 1; i <= 4; i++) {
            int idx = (start + i) & 3;
            int[] dir = CARDINALS[idx];
            if (!pocket.knownSolid(feet.offset(dir[0], 0, dir[1]))) {
                return idx * 90;
            }
        }
        return (current + 90) % 360;
    }

    private static boolean offCenter(Observation player, Pos cell) {
        return Math.abs(player.x() - (cell.x() + 0.5)) > 0.14
                || Math.abs(player.z() - (cell.z() + 0.5)) > 0.14;
    }

    private static Controls centerMove(Observation player, Pos cell, float pitch) {
        float yaw = Pos.aim(player, cell.x() + 0.5, player.y(), cell.z() + 0.5).yaw();
        return Controls.look(yaw, pitch).move(true, false);
    }

    private static int cardinalIndex(float yaw) {
        int norm = ((Math.round(yaw / 90.0f) % 4) + 4) % 4;
        return norm;
    }

    private static boolean clearableUnarmed(String block) {
        if (!WaterPocket.hardBlock(block)) {
            return true;
        }
        return switch (block) {
            case "minecraft:stone", "minecraft:cobblestone", "minecraft:diorite",
                 "minecraft:andesite", "minecraft:granite", "minecraft:tuff",
                 "minecraft:calcite", "minecraft:sandstone", "minecraft:red_sandstone",
                 "minecraft:terracotta" -> true;
            default -> block.endsWith("_terracotta") || block.endsWith("_planks") || block.endsWith("_log");
        };
    }

    private float nextHeading() {
        return (heading + ((turnCount++ & 4) == 0 ? 90 : 270)) % 360;
    }

    private Controls inland(Observation player) {
        var look = Controls.look(inlandYaw, 50);
        if (!Mining.aligned(player, look)) {
            return look;
        }
        var floor = player.view().crosshair();
        if (player.horizontalCollision() || floor == null || !floor.face().equals("up")
                || !Navigator.dryGround(floor.block()) || Math.abs(floor.y() + 1 - player.y()) > 0.5
                || Explore.unsafe(player, inlandYaw)) {
            inlandUntil = 0;
            return null;
        }
        return look.move(true, false).sneaking();
    }

    private void rejectShore(Observation player) {
        if (shore != null) {
            rejected.put(shore, player.tick() + 300);
            shore = null;
        }
        survey = 0;
        searchAfter = 0;
    }

    private Controls swimToShore(Observation player) {
        if (shore != null) {
            double distance = shore.distance(player);
            boolean flooded = player.view().blocks().stream()
                    .anyMatch(face -> shore.matches(face) && Mining.liquid(face.block()));
            if (player.tick() > shoreUntil || distance < 0.4 || flooded
                    || Math.abs(shore.y() - player.y()) > 2.2) {
                rejectShore(player);
                if (distance < 0.4) {
                    swimYaw = player.yaw();
                    searchAfter = player.tick() + 12;
                }
            } else if (distance + 0.35 < remaining) {
                remaining = distance;
                shoreUntil = player.tick() + 48;
            }
        }
        if (player.tick() < searchAfter) {
            return Controls.look(swimYaw, 15).move(true, true);
        }
        if (shore == null) {
            rejected.values().removeIf(end -> end <= player.tick());
            double best = Double.POSITIVE_INFINITY;
            for (var face : player.view().blocks()) {
                if (!face.face().equals("up") || !Navigator.dryGround(face.block())
                        || face.y() + 1 < player.y() - 0.2 || face.y() + 1 > player.y() + 1.7) {
                    continue;
                }
                Pos bank = Pos.of(face).offset(0, 1, 0);
                double distance = bank.distance(player);
                if (distance >= 23 || distance <= 0.5 || rejected.containsKey(bank)) {
                    continue;
                }
                boolean flooded = player.view().blocks().stream()
                        .anyMatch(other -> bank.matches(other) && Mining.liquid(other.block()));
                if (flooded) {
                    continue;
                }
                double score = distance;
                if (entryBank != null && player.tick() < entryBankUntil
                        && Math.hypot(bank.x() - entryBank.x(), bank.z() - entryBank.z()) < 2.5) {
                    score += 6.0;
                }
                double bankYaw = bank.aim(player).yaw();
                if (Math.cos(Math.toRadians(bankYaw - entryYaw)) < -0.25) {
                    score += 5.0;
                }
                if (score < best) {
                    best = score;
                    shore = bank;
                    remaining = distance;
                    shoreUntil = player.tick() + 48;
                }
            }
            if (shore == null) {
                if (survey == 0) {
                    swimYaw = player.yaw();
                }
                if (++survey >= 6) {
                    survey = 0;
                    if (entryBank != null && player.tick() < entryBankUntil
                            && !rejected.containsKey(entryBank)
                            && entryBank.distance(player) > 0.5 && entryBank.distance(player) < 12
                            && Math.abs(entryBank.y() - player.y()) <= 2.2) {
                        shore = entryBank;
                        remaining = entryBank.distance(player);
                        shoreUntil = player.tick() + 48;
                    } else {
                        searchAfter = player.tick() + 82;
                    }
                }
                if (shore == null) {
                    return Controls.look(player.yaw() + 60, 16).move(false, true);
                }
            }
        }
        survey = 0;
        return Controls.look(shore.aim(player).yaw(), 18).move(true, true);
    }
}
