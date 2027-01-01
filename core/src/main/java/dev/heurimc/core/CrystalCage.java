package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

import java.util.ArrayList;
import java.util.List;

final class CrystalCage {
    private static final String BARS = "minecraft:iron_bars";
    private static final String CRYSTAL = "minecraft:end_crystal";
    private enum Phase { APPROACH, CLIMB, OPEN, SHOOT, DESCEND, AIM }

    private static final class Cage {
        int lowX, lowY, lowZ;
        int highX, highY, highZ;
        int retry;
        int opened;
        int side;
        int seen = -1;
        int checked = -1;
        double crystalX = Double.NaN;
        double crystalZ = Double.NaN;

        Cage(Pos at) {
            lowX = highX = at.x();
            lowY = highY = at.y();
            lowZ = highZ = at.z();
        }

        boolean include(Pos at) {
            if (Math.max(highX, at.x()) - Math.min(lowX, at.x()) > 4
                    || Math.max(highZ, at.z()) - Math.min(lowZ, at.z()) > 4) {
                return false;
            }
            lowX = Math.min(lowX, at.x());
            lowY = Math.min(lowY, at.y());
            lowZ = Math.min(lowZ, at.z());
            highX = Math.max(highX, at.x());
            highY = Math.max(highY, at.y());
            highZ = Math.max(highZ, at.z());
            return true;
        }

        boolean mapped() {
            return highX - lowX == 4 && highZ - lowZ == 4 && highY - lowY >= 2
                    || Double.isFinite(crystalX) && (highX - lowX == 4 || highZ - lowZ == 4)
                    && highY - lowY >= 2;
        }

        boolean needsVisit(int now) {
            // A complete outline is enough to inspect a cage whose bars obscure the crystal.
            return now >= retry && mapped() && (seen > checked || checked < 0 && highY - lowY == 3);
        }

        Pos center() {
            int cx = highX - lowX == 4 ? lowX + 2 : (int) Math.floor(crystalX);
            int cz = highZ - lowZ == 4 ? lowZ + 2 : (int) Math.floor(crystalZ);
            return new Pos(cx, highY - 3, cz);
        }
    }

    private final List<Cage> cages = new ArrayList<>();
    private final Navigator navigator = new Navigator();
    private Pillar pillar;

    private Cage chosen;
    private Phase phase;
    private int dx, dz;
    private Pos center;
    private Pos base;
    private int deadline;
    private int ground;
    private int aiming;
    private int shotTicks;
    private int pillarShots;
    private boolean triedLowerOpening;
    private boolean pillarDestroyed;
    private boolean steppingOff;
    private int approachStuck;
    private Pos pickup;
    private int pickupUntil;

    void observe(BlockFace face) {
        if (BARS.equals(face.block())) {
            Pos at = Pos.of(face);
            for (var cage : cages) {
                if (cage.include(at)) {
                    return;
                }
            }
            cages.add(new Cage(at));
        }
    }

    boolean behindBars(double x, double z) {
        for (var cage : cages) {
            if (cage.opened >= 2) {
                continue;
            }
            if (cage.mapped() && Math.abs(cage.center().x() + 0.5 - x) < 2.2
                    && Math.abs(cage.center().z() + 0.5 - z) < 2.2) {
                return true;
            }
            if (!cage.mapped() && x >= cage.lowX - 1 && x <= cage.highX + 2
                    && z >= cage.lowZ - 1 && z <= cage.highZ + 2) {
                return true;
            }
        }
        return false;
    }

    void sight(Observation.SeenEntity entity, int tick) {
        for (var cage : cages) {
            boolean near = cage.mapped()
                    ? Math.hypot(entity.hitX() - cage.center().x() - 0.5,
                            entity.hitZ() - cage.center().z() - 0.5) < 2.2
                    : entity.hitX() >= cage.lowX - 2 && entity.hitX() <= cage.highX + 3
                            && entity.hitZ() >= cage.lowZ - 2 && entity.hitZ() <= cage.highZ + 3
                            && Math.abs(entity.hitY() - cage.highY) <= 5;
            if (near) {
                cage.crystalX = entity.hitX();
                cage.crystalZ = entity.hitZ();
                cage.seen = tick;
            }
        }
    }

    boolean elevated() {
        return phase == Phase.CLIMB || phase == Phase.OPEN || phase == Phase.SHOOT || phase == Phase.DESCEND;
    }

    Pos firingAt() {
        return phase == Phase.AIM && aiming > 0 ? center : null;
    }

    Controls step(Observation player, boolean inBreath) {
        if (chosen == null && player.health() >= 11 && player.onGround() && Mining.pick(player) != null
                && player.count(DragonFight::arrow) > 0 && player.count("minecraft:bow") > 0) {
            choose(player);
            if (chosen == null) {
                var gather = quarry(player);
                if (gather != null) {
                    return gather;
                }
            }
        }
        if (chosen == null) {
            return null;
        }
        if (player.tick() > deadline || player.inWater() || elevated() && !steppingOff
                && (base.distance(player) > 1.5 || !player.onGround() && base.distance(player) > 0.95)) {
            finish(player, 180);
            return null;
        }
        if (steppingOff || inBreath && elevated() && player.onGround() && player.y() > ground + 1
                && player.count("minecraft:water_bucket") > 0) {
            return stepOff(player);
        }
        return switch (phase) {
            case APPROACH -> approach(player);
            case CLIMB -> climb(player);
            case OPEN -> open(player);
            case SHOOT -> shootFromPillar(player);
            case DESCEND -> descend(player);
            case AIM -> aim(player);
        };
    }

    private Controls quarry(Observation player) {
        int needed = 0;
        for (var cage : cages) {
            if (cage.needsVisit(player.tick()) && cage.opened < 2) {
                needed = Math.max(needed, cage.lowY - (int) Math.floor(player.y()) + 6);
            }
        }
        if (needed == 0 || player.count(Mining::filler) >= needed) {
            return null;
        }
        Pos feet = Pos.feet(player);
        for (var entity : player.view().entities()) {
            if ("minecraft:end_stone".equals(entity.item()) && entity.distance(player) < 5.0) {
                var cell = new Pos((int) Math.floor(entity.hitX()), (int) Math.floor(entity.hitY()),
                        (int) Math.floor(entity.hitZ()));
                if (cell.y() < feet.y() - 1 || cell.distance(player) < 0.13) {
                    continue;
                }
                if (!cell.equals(pickup) || player.tick() > pickupUntil + 100) {
                    pickup = cell;
                    pickupUntil = player.tick() + 34;
                }
                if (player.tick() < pickupUntil) {
                    // Walk over the block center so we don't balance on the lip above the drop.
                    return cell.aim(player).move(true, player.horizontalCollision() && player.onGround());
                }
            }
        }
        Pos best = null;
        double closest = 3.8;
        for (var face : player.view().blocks()) {
            if (!"minecraft:end_stone".equals(face.block()) || face.y() < feet.y() - 1 || face.y() > feet.y()) {
                continue;
            }
            Pos pos = Pos.of(face);
            double d = pos.distance(player);
            if (d > 1.25 && d < closest) {
                closest = d;
                best = pos;
            }
        }
        if (best == null) {
            return Controls.look(player.yaw() + 45, 45);
        }
        var aim = Pos.aim(player, best.x() + 0.5, best.y() + 0.9, best.z() + 0.5);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        return best.matches(hit) && "minecraft:end_stone".equals(hit.block())
                ? Mining.breakBlock(player) : aim;
    }

    private void choose(Observation player) {
        double nearest = 56;
        for (var cage : cages) {
            if (!cage.needsVisit(player.tick())) {
                continue;
            }
            double distance = cage.center().distance(player);
            if (distance < nearest && (cage.opened >= 2 || player.count(Mining::filler) >= cage.lowY - player.y() + 4)) {
                chosen = cage;
                nearest = distance;
            }
        }
        if (chosen == null) {
            return;
        }
        center = chosen.center();
        boolean alongX = Math.abs(center.x()) > Math.abs(center.z());
        int baseDx = alongX ? -Integer.signum(center.x()) : 0;
        int baseDz = alongX ? 0 : -Integer.signum(center.z());
        int[][] dirs = {{baseDx, baseDz}, {-baseDz, baseDx}, {baseDz, -baseDx}};
        int[] d = dirs[chosen.side % dirs.length];
        dx = d[0];
        dz = d[1];
        base = center.offset(dx * 4, 0, dz * 4);
        phase = chosen.opened >= 2 ? Phase.AIM : Phase.APPROACH;
        deadline = player.tick() + 1950;
        navigator.reset();
        aiming = 0;
        approachStuck = 0;
    }

    private Controls approach(Observation player) {
        double dist = base.distance(player);
        if (dist > 1.6 && Math.hypot(player.x(), player.z()) < 48 && approachStuck < 16) {
            if (player.horizontalCollision()) {
                approachStuck++;
            } else {
                approachStuck = Math.max(0, approachStuck - 1);
            }
            float yaw = Pos.aim(player, base.x() + 0.5, player.eyeY(), base.z() + 0.5).yaw();
            if (Math.hypot(player.x(), player.z()) < 40 || !Explore.unsafe(player, yaw)) {
                var move = Controls.look(yaw, 46).move(true, player.horizontalCollision() && player.onGround());
                return player.food() > 6 ? move.run() : move;
            }
            approachStuck = 16;
        }
        if (dist > 0.66 || !player.onGround()) {
            return navigator.toward(player, base.x() + 0.5, base.z() + 0.5, 0.4);
        }
        if (base.distance(player) > 0.28) {
            boolean climbStep = player.horizontalCollision();
            var move = Pos.aim(player, base.x() + 0.5, player.y(), base.z() + 0.5).move(true, climbStep);
            return climbStep ? move : move.sneaking();
        }
        ground = Pos.feet(player).y();
        phase = Phase.CLIMB;
        pillarDestroyed = false;
        triedLowerOpening = false;
        pillar = new Pillar();
        return climb(player);
    }

    private Controls climb(Observation player) {
        if (player.onGround() && player.y() >= center.y() - 1) {
            phase = Phase.OPEN;
            return open(player);
        }
        var material = player.find(Mining::filler);
        if (material == null || player.health() < 9) {
            phase = Phase.DESCEND;
            return descend(player);
        }
        return pillar.rise(player, material);
    }

    private Controls open(Observation player) {
        if (player.health() < 9) {
            phase = Phase.DESCEND;
            return descend(player);
        }
        boolean clearShot = false;
        if (chosen.opened == 1 && !triedLowerOpening && player.tick() - chosen.seen <= 3) {
            var aim = pillarAim(player, 1.45);
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            triedLowerOpening = true;
            clearShot = chosen.seen == player.tick() && player.view().crosshair() == null
                    && player.view().targeted() == null;
        }
        if (clearShot || chosen.opened >= 2) {
            shotTicks = 0;
            pillarShots = 0;
            phase = Phase.SHOOT;
            return shootFromPillar(player);
        }
        Pos bar = center.offset(2 * dx, chosen.opened, 2 * dz);
        var look = bar.aim(player).sneaking();
        if (!Mining.aligned(player, look)) {
            return look;
        }
        var hit = player.view().crosshair();
        if (bar.matches(hit) && BARS.equals(hit.block())) {
            return Mining.breakBlock(player).sneaking();
        }
        if (hit != null && Pos.of(hit).distance(player) < bar.distance(player)) {
            finish(player, 120);
            return look;
        }
        chosen.opened++;
        return look;
    }

    private Controls pillarAim(Observation player, double height) {
        return Pos.aim(player, center.x() + 0.5, center.y() + height, center.z() + 0.5).sneaking();
    }

    private Controls shootFromPillar(Observation player) {
        if (player.health() < 9 || pillarShots >= 3) {
            phase = Phase.DESCEND;
            return descend(player);
        }
        var bow = player.find("minecraft:bow"::equals);
        if (bow == null || player.count(DragonFight::arrow) == 0) {
            phase = Phase.DESCEND;
            return descend(player);
        }
        double height = switch (pillarShots) {
            case 0 -> chosen.opened == 1 ? 1.45 : 1.35;
            case 1 -> 1.7;
            default -> 1.0;
        };
        var aim = pillarAim(player, height);
        if (shotTicks <= 18) {
            if (bow.slot() != player.selectedSlot()) {
                shotTicks = 0;
                return Crafting.equip(player, bow.slot()).sneaking();
            }
            if (shotTicks == 0 && !Mining.aligned(player, aim)) {
                return aim;
            }
            if (shotTicks == 0 && player.tick() - chosen.seen > 3) {
                chosen.checked = player.tick();
                phase = Phase.DESCEND;
                return descend(player);
            }
            if (shotTicks < 18) {
                shotTicks++;
                return aim.interact();
            }
            shotTicks++;
            chosen.checked = player.tick() + 6;
            return aim;
        }
        if (shotTicks < 30) {
            shotTicks++;
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip.sneaking();
            }
            return player.equipped("minecraft:shield") ? aim.interact() : aim;
        }
        boolean stillThere = false;
        for (var entity : player.view().entities()) {
            if (CRYSTAL.equals(entity.type())
                    && Math.hypot(entity.hitX() - center.x() - 0.5, entity.hitZ() - center.z() - 0.5) < 2.2) {
                stillThere = true;
                break;
            }
        }
        if (!stillThere) {
            pillarDestroyed = true;
            chosen.checked = player.tick() + 40;
            phase = Phase.DESCEND;
            return descend(player);
        }
        if (chosen.opened == 1) {
            phase = Phase.OPEN;
            return open(player);
        }
        pillarShots++;
        shotTicks = 0;
        return aim;
    }

    private Controls descend(Observation player) {
        if (!player.onGround()) {
            return player.still();
        }
        if (player.y() <= ground + 0.1) {
            if (pillarDestroyed) {
                chosen.checked = player.tick() + 40;
                finish(player, 180);
                return null;
            }
            phase = Phase.AIM;
            navigator.reset();
            return aim(player);
        }
        var look = Controls.look(player.yaw(), 90);
        if (pillarDestroyed && player.y() > ground + 7
                && player.y() <= ground + 15 && player.count("minecraft:water_bucket") > 0
                && player.count(Mining::filler) >= 28) {
            for (var face : player.view().blocks()) {
                if ("up".equals(face.face()) && "minecraft:end_stone".equals(face.block())
                        && player.y() - face.y() <= player.health() - 2 && face.y() <= ground
                        && face.x() == base.x() + dx * 3 && face.z() == base.z() + dz * 3) {
                    return stepOff(player);
                }
            }
        }
        var hit = player.view().crosshair();
        if (Mining.aligned(player, look) && Pos.feet(player).offset(0, -1, 0).matches(hit)
                && Mining.filler(hit.block())) {
            return Mining.breakBlock(player);
        }
        return look;
    }

    private Controls stepOff(Observation player) {
        steppingOff = true;
        if (!player.onGround() || base.distance(player) > 1.5) {
            finish(player, 180);
            return Controls.look(player.yaw(), 85);
        }
        var bucket = player.find("minecraft:water_bucket"::equals);
        if (bucket != null && bucket.slot() != player.selectedSlot()) {
            return Crafting.equip(player, bucket.slot());
        }
        return Pos.aim(player, player.x() + dx, player.y() - 3, player.z() + dz).move(true, false);
    }

    private Controls aim(Observation player) {
        Pos line = center.offset(22 * dx, 0, 22 * dz);
        if (line.distance(player) > 0.45 || !player.onGround()) {
            return navigator.toward(player, line.x() + 0.5, line.z() + 0.5, 0.36);
        }
        if (aiming++ > 23) {
            finish(player, 1200);
            return null;
        }
        for (var entity : player.view().entities()) {
            if (CRYSTAL.equals(entity.type())
                    && Math.hypot(entity.hitX() - center.x() - 0.5, entity.hitZ() - center.z() - 0.5) < 2) {
                return null;
            }
        }
        return center.offset(0, 1, 0).aim(player);
    }

    void finish(Observation player, int delay) {
        if (chosen != null) {
            chosen.retry = player.tick() + delay;
            if (phase == Phase.CLIMB || phase == Phase.OPEN || phase == Phase.SHOOT) {
                chosen.side++;
                chosen.opened = 0;
            }
            if (phase == Phase.AIM) {
                chosen.checked = player.tick() + 18;
            }
        }
        chosen = null;
        steppingOff = false;
        phase = null;
    }
}
