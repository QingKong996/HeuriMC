package dev.heurimc.core;

import dev.heurimc.core.Observation.Stack;

final class Pillar {
    private Pos base;
    private int started;
    private int placed = -10;
    private int jumpUntil;
    private int height;
    private Passage detour;
    private int heading;
    private int cleared = -1;
    private Pos checked;
    private int surfaceUntil;
    private int survey;
    private int settleUntil;
    private final LavaSeal roof = new LavaSeal();
    private int sidesteps;
    private int bypassUntil;
    private int cavernAfter;
    private Pos centerFrom;
    private int centering;
    private Pos bank;
    private int scanBank;
    private int bankAfter;
    private Pos pitCol;
    private Pos surveyBase;
    private int pitTargetY;
    private int pitUntil;
    private Pos lastOverhead;
    private int lavaBypassY = Integer.MIN_VALUE;
    private int lavaBypassUntil;
    private int lavaBypassHeading;
    private int lavaBypassRuns;
    private int jumpFails;
    private int placeFails;
    private Pos jumpBase;
    private int clearVineUntil;

    Controls surface(Observation player) {
        if (player.y() < 62) {
            surfaceUntil = 0;
            surveyBase = null;
            pitTargetY = 0;
            pitCol = null;
            return climb(player);
        }
        if (pitTargetY > 0) {
            var feet = Pos.feet(player);
            var stack = player.find(Mining::filler);
            if (stack == null || player.inWater() || player.inLava() || player.burning()
                    || player.tick() > pitUntil || pitCol == null
                    || feet.x() != pitCol.x() || feet.z() != pitCol.z()) {
                pitTargetY = 0;
                pitCol = null;
                surfaceUntil = player.tick() + 240;
                return null;
            }
            if (player.onGround() && feet.y() >= pitTargetY) {
                pitTargetY = 0;
                pitCol = null;
                survey = 0;
            } else {
                return rise(player, stack);
            }
        }
        if (player.tick() < surfaceUntil) {
            return null;
        }
        if (detour == null && sidesteps == 0 && player.tick() >= survey && player.onGround() && !player.inWater()) {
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
                int[] walls = new int[4];
                int rim = 0;
                if (recordWalls(player, feet, walls)) {
                    rim = pitRim(feet, walls, 2);
                    if (rim == 0 && surveyBase != null && surveyBase.distance(player) < 4
                            && Math.abs(surveyBase.y() - feet.y()) <= 2 && player.tick() < surfaceUntil + 1200) {
                        rim = grassyRim(player, feet);
                    }
                }
                surveyBase = feet;
                var stack = rim > feet.y() ? player.find(Mining::filler) : null;
                if (stack != null) {
                    pitCol = feet;
                    pitTargetY = rim;
                    pitUntil = player.tick() + 240;
                    base = feet;
                    checked = null;
                    detour = null;
                    bank = null;
                    scanBank = 0;
                    sidesteps = 0;
                    return rise(player, stack);
                }
                surfaceUntil = player.tick() + 600;
                return null;
            }
            survey = player.tick() + 60;
        }
        return climb(player);
    }

    static boolean recordWalls(Observation player, Pos feet, int[] walls) {
        for (var face : player.view().blocks()) {
            int dx = face.x() - feet.x();
            int dz = face.z() - feet.z();
            int dy = face.y() - feet.y();
            if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && dy >= 0 && dy <= 6 && Mining.liquid(face.block())) {
                return false;
            }
            if (dx == 0 && dz == 0 && dy > 0 && !face.block().endsWith("_leaves")) {
                return false;
            }
            if (dy < 1 || dy > 11 || Math.abs(dx) + Math.abs(dz) != 1 || !Navigator.dryGround(face.block())) {
                continue;
            }
            int dir = dx == 1 ? 0 : dx == -1 ? 1 : dz == 1 ? 2 : 3;
            walls[dir] |= 1 << dy;
        }
        return true;
    }

    static int pitRim(Pos feet, int[] walls, int first) {
        int minTop = Integer.MAX_VALUE;
        for (int wall : walls) {
            if ((wall & (1 << first)) == 0) {
                return 0;
            }
            int top = first;
            while (top < 11 && (wall & (1 << (top + 1))) != 0) {
                top++;
            }
            minTop = Math.min(minTop, top);
        }
        return feet.y() + minTop + 1;
    }

    // A wider open pit lets the player change columns without ever reaching the grass above.
    private static int grassyRim(Observation player, Pos feet) {
        int sides = 0;
        int height = Integer.MAX_VALUE;
        for (var face : player.view().blocks()) {
            int dx = face.x() - feet.x();
            int dz = face.z() - feet.z();
            int dy = face.y() - feet.y();
            if (Math.abs(dx) > 2 || Math.abs(dz) > 2 || dy < 0 || dy > 6) {
                continue;
            }
            if (Mining.liquid(face.block()) || face.block().equals("minecraft:powder_snow")
                    || dx == 0 && dz == 0) {
                return 0;
            }
            if (dx != 0 && dz != 0 || dy < 2) {
                continue;
            }
            if (face.block().equals("minecraft:grass_block")) {
                if (Math.abs(dx) + Math.abs(dz) == 1) {
                    height = Math.min(height, dy + 1);
                }
            } else if (!face.block().equals("minecraft:dirt") && !face.block().equals("minecraft:stone")) {
                continue;
            }
            sides |= dx > 0 ? 1 : dx < 0 ? 2 : dz > 0 ? 4 : 8;
        }
        return sides == 15 && height <= 6 && player.count(Mining::filler) >= height ? feet.y() + height : 0;
    }

    Controls climb(Observation player) {
        if (player.inWater()) {
            base = null;
            detour = null;
            checked = null;
            bank = null;
            scanBank = 0;
            sidesteps = 0;
            lastOverhead = null;
            return Controls.look(player.yaw(), -82).move(false, true);
        }
        if (sidesteps > 0) {
            return bypass(player);
        }
        Pos feet = Pos.feet(player);
        if (detour == null && player.onGround() && feet.distance(player) > 0.21) {
            if (!feet.equals(centerFrom)) {
                centerFrom = feet;
                centering = 0;
            }
            if (++centering > 12) {
                var correction = footing(player, feet);
                if (correction != null) {
                    return correction;
                }
            }
        } else {
            centering = 0;
        }
        if (player.onGround() && (started == 0 || feet.y() != height)) {
            height = feet.y();
            started = player.tick();
            detour = null;
            lastOverhead = null;
            placeFails = 0;
        }
        Stack stack = player.find(Mining::filler);
        int planks = stack == null && player.dimension().equals("minecraft:overworld")
                ? player.count(Crafting::planks) : 0;
        int boards = planks - (player.count("minecraft:crafting_table") > 0 ? 4 : 8);
        Stack spare = boards > 0 ? player.find(Crafting::planks) : null;
        if (spare != null && player.y() + boards >= 62) {
            stack = spare;
        }
        int stallLimit = Mining.pick(player) == null ? 450 : 130;
        if (detour == null && player.onGround()
                && (stack == null || placeFails >= 3 || player.tick() - started > stallLimit)) {
            placeFails = 0;
            int available = player.count("minecraft:crafting_table") > 0 && Mining.pickUses(player) > 12
                    ? planks : boards;
            if (bank != null && (stack != null || feet.y() != bank.y() || feet.equals(bank)
                    || feet.x() != bank.x() && feet.z() != bank.z() || bank.distance(player) > available + 1.5)) {
                bank = null;
            }
            if (stack == null && bank == null && available > 0 && player.tick() >= bankAfter) {
                var look = findBank(player, feet, available);
                if (look != null) {
                    return look;
                }
            }
            heading = bank == null ? (heading + 90) % 360 : Math.round(bank.aim(player).yaw() / 90) * 90;
            double angle = Math.toRadians(heading);
            detour = new Passage();
            detour.start(player, player.x() - Math.sin(angle) * 3, player.z() + Math.cos(angle) * 3);
            base = null;
            checked = null;
            lastOverhead = null;
        }
        if (detour != null) {
            if (bank != null && planks > 0 && bank.distance(player) > 1.4) {
                spare = player.find(Crafting::planks);
            }
            var action = detour.advance(player, spare);
            if (action != null) {
                return action;
            }
            if (!detour.crossed(player)) {
                bank = null;
            } else if (spare != null) {
                heading -= 90;
            }
            detour = null;
            started = player.tick();
            return player.still().sneaking();
        }
        if (base == null && player.onGround()) {
            base = feet;
        }
        if (stack == null) {
            return player.still();
        }
        return rise(player, stack);
    }

    private Controls findBank(Observation player, Pos feet, int boards) {
        if (scanBank > 0) {
            int best = Math.min(12, boards + 1);
            for (var face : player.view().blocks()) {
                if (!face.face().equals("up") || face.y() < feet.y() - 3 || face.y() > feet.y()
                        || !Navigator.dryGround(face.block()) || Mining.falling(face.block())
                        || Crafting.planks(face.block()) || face.block().endsWith("_leaves")) {
                    continue;
                }
                int dx = face.x() - feet.x();
                int dz = face.z() - feet.z();
                int distance = Math.abs(dx) + Math.abs(dz);
                if ((dx == 0 || dz == 0) && distance > 0 && distance <= best) {
                    best = distance;
                    bank = new Pos(face.x(), feet.y(), face.z());
                }
            }
        }
        if (bank == null && scanBank < 4) {
            return Controls.look(90 * scanBank++, 24).sneaking();
        }
        scanBank = 0;
        bankAfter = player.tick() + 85;
        return null;
    }

    private Controls footing(Observation player, Pos feet) {
        Pos anchor = null;
        for (var face : player.view().blocks()) {
            if (face.y() + 1 != feet.y() || !Navigator.dryGround(face.block()) || Mining.falling(face.block())
                    || Math.abs(face.x() + 0.5 - player.x()) > 0.81
                    || Math.abs(face.z() + 0.5 - player.z()) > 0.81) {
                continue;
            }
            var ground = Pos.of(face).offset(0, 1, 0);
            if (ground.equals(feet)) {
                return null;
            }
            if (anchor == null || ground.distance(player) < anchor.distance(player)) {
                anchor = ground;
            }
        }
        if (anchor == null) {
            var hit = player.view().crosshair();
            if (hit != null && Mining.falling(hit.block()) && Pos.of(hit).distance(player) < 2.2) {
                return null;
            }
            return centering % 8 == 0 ? Controls.look(player.yaw(), 90).sneaking() : null;
        }
        base = anchor;
        detour = null;
        checked = null;
        started = player.tick();
        return anchor.aim(player).move(true, false).sneaking();
    }

    Controls finishJump(Observation player) {
        if (player.onGround() || player.inWater() || player.inLava() || player.burning()
                || player.tick() >= jumpUntil || base == null || base.distance(player) > 0.35
                || player.y() < base.y()) {
            jumpUntil = 0;
            return null;
        }
        var stack = player.find(Mining::filler);
        return stack == null ? null : rise(player, stack);
    }

    Controls rise(Observation player, Stack stack) {
        if (sidesteps > 0) {
            return bypass(player);
        }
        if (base == null || base.distance(player) > 0.85 || player.y() < base.y() - 0.1) {
            base = Pos.feet(player);
            jumpFails = 0;
            clearVineUntil = 0;
            centering = 0;
        }
        if (player.onGround() && !base.equals(Pos.feet(player))) {
            var blockAtBase = player.view().crosshair();
            if (blockAtBase != null && base.matches(blockAtBase) && Mining.falling(blockAtBase.block())
                    && player.view().targeted() == null) {
                return Mining.breakBlock(player);
            }
            for (var face : player.view().blocks()) {
                if (base.matches(face) && !Mining.vegetation(face.block()) && !Mining.liquid(face.block())) {
                    base = Pos.feet(player);
                    centering = 0;
                    break;
                }
            }
        }
        if (player.tick() - placed < 5) {
            return player.still();
        }
        if (player.onGround() && player.y() >= base.y() + 0.95) {
            base = Pos.feet(player);
            jumpFails = 0;
            placeFails = 0;
            clearVineUntil = 0;
        } else if (player.onGround() && placed > 0 && player.tick() - placed >= 5 && player.tick() - placed <= 20) {
            placeFails++;
            placed = -10;
        }
        if (player.onGround() && jumpUntil > 0 && player.tick() - placed >= 10) {
            if (base.equals(jumpBase)) {
                if (++jumpFails >= 2) {
                    clearVineUntil = player.tick() + 16;
                    jumpFails = 0;
                }
            } else {
                jumpFails = 0;
            }
            jumpUntil = 0;
        }
        if (base.distance(player) > 0.21 && player.onGround()) {
            if (++centering > 28) {
                base = Pos.feet(player);
                centering = 0;
            } else {
                if (player.horizontalCollision() && centering >= 16) {
                    var obs = player.view().crosshair();
                    if (obs != null && obs.y() >= base.y() - 1
                            && (obs.block().endsWith("_fence") || obs.block().equals("minecraft:iron_bars")
                            || obs.block().equals("minecraft:pointed_dripstone"))
                            && Pos.of(obs).distance(player) < 2.2) {
                        return Mining.breakBlock(player).sneaking();
                    }
                }
                return base.aim(player).move(true, false).sneaking();
            }
        } else {
            centering = 0;
        }
        if (player.onGround()) {
            var clearClimb = clearClimbable(player);
            if (clearClimb != null) {
                return clearClimb;
            }
        }
        if (player.onGround() && (!base.equals(checked) || player.tick() > cleared)) {
            var clear = mineAbove(player);
            if (clear != null) {
                return clear;
            }
            checked = base;
            cleared = player.tick() + 18;
        }
        var down = Controls.look(player.yaw(), 90);
        if (!Mining.aligned(player, down)) {
            return player.onGround() ? down.sneaking() : down;
        }
        var hit = player.view().crosshair();
        if (base.matches(hit) && (Mining.vegetation(hit.block()) || Mining.falling(hit.block()))) {
            return Mining.breakBlock(player).sneaking();
        }
        if (stack.slot() != player.selectedSlot()) {
            return player.onGround() ? Crafting.equip(player, stack.slot()).sneaking()
                    : Crafting.equip(player, stack.slot());
        }
        if (base.offset(0, -1, 0).matches(hit) && hit.face().equals("up") && !Mining.liquid(hit.block())) {
            if (player.y() >= base.y() + 1.01) {
                placed = player.tick();
                jumpFails = 0;
                jumpUntil = 0;
                return down.sneaking().interact();
            }
            if (player.onGround()) {
                jumpBase = base;
                jumpUntil = player.tick() + 14;
            }
            return down.move(false, player.onGround());
        }
        if (player.onGround() && hit != null && Mining.liquid(hit.block())) {
            Pos solid = null;
            double nearest = 3.5;
            for (var face : player.view().blocks()) {
                if (!face.face().equals("up") || !Navigator.dryGround(face.block())
                        || Math.abs(face.y() + 1 - player.y()) > 1) {
                    continue;
                }
                Pos pos = Pos.of(face);
                if (obstructedStand(player, pos)) {
                    continue;
                }
                double d = pos.distance(player);
                if (d > 0.35 && d < nearest) {
                    nearest = d;
                    solid = pos;
                }
            }
            if (solid != null) {
                base = solid.offset(0, 1, 0);
                return solid.aim(player).move(true, solid.y() + 1 > player.y()).sneaking();
            }
        }
        if (player.onGround()) {
            var recovery = footing(player, Pos.feet(player));
            if (recovery != null) {
                return recovery;
            }
            base = null;
            return down.sneaking();
        }
        return down;
    }

    private Controls mineAbove(Observation player) {
        var up = Controls.look(player.yaw(), -90);
        if (!Mining.aligned(player, up)) {
            return up.sneaking();
        }
        if (player.dimension().equals("minecraft:overworld") && roof.capShaft(player, base)) {
            int now = player.tick();
            if (now < lavaBypassUntil && Math.abs(base.y() - lavaBypassY) <= 2) {
                lavaBypassRuns++;
                heading = lavaBypassHeading;
                sidesteps = Math.min(18, 6 + lavaBypassRuns * 4);
                bypassUntil = now + sidesteps * 140;
            } else {
                for (var face : player.view().blocks()) {
                    if (face.block().equals("minecraft:lava") && face.y() <= base.y() + 3
                            && Math.abs(face.x() - base.x()) + Math.abs(face.z() - base.z()) == 1) {
                        heading = Math.round(Pos.of(face).aim(player).yaw() / 90) * 90 + 180;
                        break;
                    }
                }
                lavaBypassY = base.y();
                lavaBypassHeading = heading;
                lavaBypassRuns = 0;
                sidesteps = 6;
                bypassUntil = now + 750;
            }
            lavaBypassUntil = now + 2400;
            base = checked = null;
            return bypass(player);
        }
        var hit = player.view().crosshair();
        boolean overhead = hit != null && hit.x() == base.x() && hit.z() == base.z()
                && hit.y() > base.y() && hit.y() <= base.y() + 3;
        if (overhead && Mining.falling(hit.block())) {
            settleUntil = player.tick() + 16;
            return Mining.breakBlock(player).sneaking();
        }
        if (lastOverhead != null && hit != null && hit.x() == base.x() && hit.z() == base.z()
                && hit.y() > base.y() + 3 && hit.y() <= base.y() + 6 && Mining.falling(hit.block())) {
            settleUntil = player.tick() + 16;
            lastOverhead = null;
            return up.sneaking();
        }
        if (player.tick() < settleUntil) {
            return up.sneaking();
        }
        if (overhead && !Mining.liquid(hit.block())) {
            Pos ceiling = Pos.of(hit);
            if (lastOverhead == null && Mining.pick(player) == null
                    || lastOverhead != null && ceiling.x() == lastOverhead.x() && ceiling.z() == lastOverhead.z()
                    && ceiling.y() > lastOverhead.y()) {
                started = player.tick();
            }
            lastOverhead = ceiling;
            return Mining.breakBlock(player).sneaking();
        }
        if (!overhead && base.y() < 55 && player.tick() >= cavernAfter
                && player.dimension().equals("minecraft:overworld") && Mining.pickUses(player) >= 32
                && cavernAbove(player)) {
            // Move under a rock roof while we still have walls on all sides of the shaft.
            sidesteps = 5;
            bypassUntil = player.tick() + 560;
            cavernAfter = player.tick() + 850;
            base = checked = lastOverhead = null;
            return bypass(player);
        }
        if (lastOverhead != null) {
            started = player.tick();
            lastOverhead = null;
        }
        return null;
    }

    private boolean cavernAbove(Observation player) {
        int walls = 0;
        int wide = 0;
        int high = 0;
        int dx = 0;
        int dz = 0;
        for (var face : player.view().blocks()) {
            int x = face.x() - base.x(), z = face.z() - base.z();
            int y = face.y() - base.y();
            int radius = Math.abs(x) + Math.abs(z);
            if (radius <= 1 && y <= 4 && Mining.liquid(face.block())) {
                return false;
            }
            if (radius == 1 && y == 2 && Navigator.dryGround(face.block()) && !Mining.falling(face.block())) {
                walls |= x > 0 ? 1 : x < 0 ? 2 : z > 0 ? 4 : 8;
            }
            if (radius >= 3 && y >= 4 && face.face().equals("down") && Navigator.dryGround(face.block())) {
                wide++;
                high = Math.max(high, y);
                dx += x;
                dz += z;
            }
        }
        if (walls != 15 || wide < 6 || high < 8) {
            return false;
        }
        heading = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? 90 : 270) : (dz > 0 ? 180 : 0);
        return true;
    }

    private Controls bypass(Observation player) {
        var cap = roof.step(player);
        if (cap != null) {
            if (detour != null) {
                detour = null;
                heading = (heading + 90) % 360;
            }
            return cap;
        }
        if (player.tick() >= bypassUntil || player.inWater()) {
            sidesteps = 0;
            detour = null;
        } else if (player.onGround() && detour == null) {
            double angle = Math.toRadians(heading);
            detour = new Passage();
            detour.start(player, player.x() - Math.sin(angle) * 3, player.z() + Math.cos(angle) * 3);
        }
        if (detour != null) {
            var action = detour.advance(player);
            if (action != null) {
                roof.watch(player, action);
                return action;
            }
            if (detour.crossed(player)) {
                sidesteps--;
            } else {
                heading = (heading + 90) % 360;
                if (player.tick() < lavaBypassUntil) {
                    lavaBypassHeading = heading;
                }
            }
            detour = null;
        }
        started = player.tick();
        return player.still().sneaking();
    }

    private Controls clearClimbable(Observation player) {
        Pos upper = base.offset(0, 1, 0);
        var hit = player.view().crosshair();
        if (hit != null && player.view().targeted() == null && climbable(hit.block())
                && (base.matches(hit) || upper.matches(hit))) {
            return player.still().mine();
        }
        Observation.BlockFace target = null;
        for (var face : player.view().blocks()) {
            if ((base.matches(face) || upper.matches(face)) && climbable(face.block())) {
                boolean side = !face.face().equals("up") && !face.face().equals("down");
                if (target == null || side && (target.face().equals("up") || target.face().equals("down"))) {
                    target = face;
                }
            }
        }
        if (target != null) {
            var aim = aimClimbable(player, target);
            return Mining.aligned(player, aim) ? aim.mine() : aim;
        }
        if (player.tick() < clearVineUntil) {
            if (hit != null && player.view().targeted() == null
                    && (Mining.vegetation(hit.block()) || hit.block().endsWith("_leaves"))
                    && (base.matches(hit) || upper.matches(hit) || base.offset(0, 2, 0).matches(hit))) {
                return player.still().mine();
            }
            int phase = clearVineUntil - player.tick();
            return Controls.look((phase / 2) * 90, phase % 2 == 0 ? 18 : -15);
        }
        return null;
    }

    private static Controls aimClimbable(Observation player, Observation.BlockFace face) {
        double x = face.x() + 0.5;
        double y = face.y() + 0.8;
        double z = face.z() + 0.5;
        switch (face.face()) {
            case "south" -> z = face.z() + 0.04;
            case "north" -> z = face.z() + 0.96;
            case "east" -> x = face.x() + 0.04;
            case "west" -> x = face.x() + 0.96;
            case "down" -> y = face.y() + 0.96;
            case "up" -> y = face.y() + 0.04;
            default -> {}
        }
        return Pos.aim(player, x, y, z);
    }

    private static boolean obstructedStand(Observation player, Pos floor) {
        Pos foot = floor.offset(0, 1, 0);
        Pos head = floor.offset(0, 2, 0);
        for (var face : player.view().blocks()) {
            if ((foot.matches(face) || head.matches(face))
                    && !Mining.vegetation(face.block()) && !Mining.liquid(face.block())) {
                return true;
            }
        }
        return false;
    }

    private static boolean climbable(String block) {
        return block.equals("minecraft:vine") || block.equals("minecraft:cobweb")
                || block.equals("minecraft:scaffolding") || block.equals("minecraft:sweet_berry_bush")
                || block.equals("minecraft:powder_snow") || block.startsWith("minecraft:twisting_vines")
                || block.startsWith("minecraft:weeping_vines") || block.startsWith("minecraft:cave_vines");
    }
}
