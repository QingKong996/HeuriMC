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
        int seen = -1;
        int checked = -1;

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
            return highX - lowX == 4 && highZ - lowZ == 4 && highY - lowY >= 2;
        }

        Pos center() {
            return new Pos(lowX + 2, highY - 3, lowZ + 2);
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
    private boolean pillarDestroyed;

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
            if (cage.mapped() && Math.hypot(entity.hitX() - cage.center().x() - 0.5,
                    entity.hitZ() - cage.center().z() - 0.5) < 2) {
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

    Controls step(Observation player) {
        if (chosen == null && player.health() >= 13 && player.onGround() && Mining.pick(player) != null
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
        if (player.tick() > deadline || player.inWater() || elevated() && base.distance(player) > 1.5) {
            finish(player, 180);
            return null;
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
            if (cage.mapped() && player.tick() >= cage.retry && cage.seen > cage.checked && cage.opened < 2) {
                needed = Math.max(needed, cage.lowY - (int) Math.floor(player.y()) + 4);
            }
        }
        if (needed == 0 || player.count(Mining::filler) >= needed) {
            return null;
        }
        for (var entity : player.view().entities()) {
            if ("minecraft:end_stone".equals(entity.item()) && entity.distance(player) < 5.0) {
                return entity.aim(player).move(true, false);
            }
        }
        Pos feet = Pos.feet(player);
        Pos best = null;
        double closest = 3.8;
        for (var face : player.view().blocks()) {
            if (!"minecraft:end_stone".equals(face.block()) || face.y() != feet.y() - 1) {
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
            if (!cage.mapped() || player.tick() < cage.retry || cage.seen <= cage.checked) {
                continue;
            }
            double distance = cage.center().distance(player);
            if (distance < nearest && (cage.opened >= 2 || player.count(Mining::filler) >= cage.lowY - player.y() + 2)) {
                chosen = cage;
                nearest = distance;
            }
        }
        if (chosen == null) {
            return;
        }
        center = chosen.center();
        boolean alongX = Math.abs(center.x()) > Math.abs(center.z());
        dx = alongX ? -Integer.signum(center.x()) : 0;
        dz = alongX ? 0 : -Integer.signum(center.z());
        base = center.offset(dx * 4, 0, dz * 4);
        phase = chosen.opened >= 2 ? Phase.AIM : Phase.APPROACH;
        deadline = player.tick() + 1950;
        navigator.reset();
        aiming = 0;
    }

    private Controls approach(Observation player) {
        if (base.distance(player) > 0.66 || !player.onGround()) {
            return navigator.toward(player, base.x() + 0.5, base.z() + 0.5, 0.4);
        }
        if (base.distance(player) > 0.28) {
            boolean climbStep = player.horizontalCollision();
            var move = base.aim(player).move(true, climbStep);
            return climbStep ? move : move.sneaking();
        }
        ground = Pos.feet(player).y();
        phase = Phase.CLIMB;
        pillar = new Pillar();
        return climb(player);
    }

    private Controls climb(Observation player) {
        if (player.onGround() && player.y() >= center.y() - 2) {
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
        if (chosen.opened >= 2) {
            shotTicks = 0;
            pillarShots = 0;
            pillarDestroyed = false;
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

    private Controls shootFromPillar(Observation player) {
        if (player.health() < 9 || pillarShots >= 2) {
            phase = Phase.DESCEND;
            return descend(player);
        }
        var bow = player.find("minecraft:bow"::equals);
        if (bow == null || player.count(DragonFight::arrow) == 0) {
            phase = Phase.DESCEND;
            return descend(player);
        }
        double targetY = pillarShots == 0 ? center.y() + 1.05 : center.y() + 1.55;
        var aim = Pos.aim(player, center.x() + 0.5, targetY, center.z() + 0.5).sneaking();
        if (bow.slot() != player.selectedSlot()) {
            shotTicks = 0;
            return Crafting.equip(player, bow.slot()).sneaking();
        }
        if (shotTicks == 0 && !Mining.aligned(player, aim)) {
            return aim;
        }
        if (shotTicks < 12) {
            shotTicks++;
            return aim.interact();
        }
        if (shotTicks == 12) {
            shotTicks++;
            return aim;
        }
        if (shotTicks < 22) {
            shotTicks++;
            return aim;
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
        var hit = player.view().crosshair();
        if (Mining.aligned(player, look) && Pos.feet(player).offset(0, -1, 0).matches(hit)
                && Mining.filler(hit.block())) {
            return Mining.breakBlock(player);
        }
        return look;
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
            if (phase == Phase.AIM) {
                chosen.checked = player.tick() + 18;
            }
        }
        chosen = null;
        phase = null;
    }
}
