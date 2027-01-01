package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

import java.util.ArrayList;
import java.util.List;

final class Nether {
    static final int EYES = 18;
    private static final String EYE = "minecraft:ender_eye";
    private static final String PEARL = "minecraft:ender_pearl";
    private static final String POWDER = "minecraft:blaze_powder";
    private static final String ROD = "minecraft:blaze_rod";
    private static final String PORTAL = "minecraft:nether_portal";
    private final Workshop shop;
    private final Fortress fortress;
    private final Pearls pearls;
    private final Navigator navigator = new Navigator();
    private final LavaSeal seal = new LavaSeal();
    private final Pillar pillar = new Pillar();
    private final Shaft shaft = new Shaft();
    private final List<Pos> trail = new ArrayList<>();
    private Pos entry;
    private Pos gate;
    private int departed;
    private int stepUntil;
    private boolean returning;
    private boolean climbing;
    private float exitYaw;
    private int turnAfter;
    private int clearAfter;
    private int gateStuck;
    private int gateFlankUntil;
    private int gateSide = 1;
    private int trailStuck;
    private Pos footing;
    private int overhang;
    private Pos retreat;
    private int retreatSince;
    private int retreatAfter;
    private int alignUntil;
    private int dislodged;
    private int lastGround;
    private int catchAfter;
    private double groundX, groundZ;
    private double lastX, lastZ, driftX, driftZ;
    private float health = 20;

    Nether(Combat combat, Workshop shop) {
        this.shop = shop;
        fortress = new Fortress(combat);
        pearls = new Pearls(combat, shop);
    }

    static boolean enoughRods(Observation player) {
        return player.count(EYE) + player.count(POWDER) + 2 * player.count(ROD) >= EYES;
    }

    boolean needsSpace(Observation player) {
        if (returning || player.count(EYE) >= EYES) {
            return false;
        }
        if (enoughRods(player) && player.count(EYE) + player.count(PEARL) >= EYES) {
            return !Crafting.hasSpace(player, player.count(POWDER) > 0 ? Recipe.EYE : Recipe.BLAZE_POWDER);
        }
        for (var entity : player.view().entities()) {
            String item = entity.item();
            if ((ROD.equals(item) || PEARL.equals(item)) && player.inventory().stream()
                    .noneMatch(s -> s.slot() < 36 && s.item().equals(item) && s.count() < s.limit())) {
                return true;
            }
        }
        return false;
    }

    void observe(Observation player) {
        if (entry == null) {
            entry = Pos.feet(player);
            exitYaw = Math.round(player.yaw() / 90) * 90;
            turnAfter = player.tick() + 42;
        }
        for (var face : player.view().blocks()) {
            if (!PORTAL.equals(face.block())) {
                continue;
            }
            Pos pos = Pos.of(face);
            if (gate == null || pos.distance(player) < 3 && pos.y() < gate.y()) {
                gate = pos;
            }
        }
        fortress.observe(player);
        driftX = player.x() - lastX;
        driftZ = player.z() - lastZ;
        lastX = player.x();
        lastZ = player.z();
        if (player.onGround() && !player.inLava()) {
            var feet = Pos.feet(player);
            lastGround = player.tick();
            groundX = player.x();
            groundZ = player.z();
            if (footing == null) {
                footing = feet;
            }
            if (fortress.firm(player, feet) || feet.distance(player) < 0.195) {
                footing = feet;
                overhang = 0;
                retreat = null;
            } else {
                overhang++;
                if (overhang > 22 && retreat == null && player.tick() >= retreatAfter) {
                    retreat = ledge(player, feet);
                    retreatSince = player.tick();
                    alignUntil = 0;
                }
            }
        }
        boolean pushed = player.tick() - lastGround == 1 && !player.onGround()
                && Math.hypot(player.x() - groundX, player.z() - groundZ) > 0.28;
        if ((health > player.health() || pushed) && player.tick() - lastGround < 5 && !player.inLava()) {
            dislodged = player.tick() + 28;
        }
        health = player.health();
        if (returning) {
            return;
        }
        if (player.onGround() && !player.inLava() && !player.inWater()) {
            Pos here = Pos.feet(player);
            if (here.distance(player) < 0.45 && (trail.isEmpty() || !here.equals(trail.getLast()))) {
                int previous = trail.lastIndexOf(here);
                if (previous >= 0) {
                    trail.subList(previous + 1, trail.size()).clear();
                } else {
                    trail.add(here);
                }
            }
        }
    }

    private Pos ledge(Observation player, Pos feet) {
        if (footing != null && footing.y() == feet.y() && footing.distance(player) < 1.16
                && !footing.equals(feet)) {
            return footing;
        }
        for (var face : player.view().blocks()) {
            if (face.y() == feet.y() - 1 && Navigator.dryGround(face.block()) && !Mining.falling(face.block())
                    && Math.abs(face.x() + 0.5 - player.x()) <= 0.81
                    && Math.abs(face.z() + 0.5 - player.z()) <= 0.81) {
                var support = Pos.of(face).offset(0, 1, 0);
                if (!support.equals(feet)) {
                    return support;
                }
            }
        }
        return null;
    }

    Controls guard(Observation player, Controls action) {
        if (footing != null && !player.inLava() && !player.onGround() && player.tick() < dislodged
                && player.y() >= footing.y() - 16 && player.tick() - lastGround <= 23) {
            var below = new Pos((int) Math.floor(player.x()), footing.y(), (int) Math.floor(player.z()));
            boolean overGround = player.y() >= footing.y() - 0.05 && fortress.firm(player, below);
            if (overGround && (footing.distance(player) <= 0.22 || player.equipped("minecraft:shield")
                    && (action.use() || action.attack() || action.hotbar() >= 0 || action.click() != null))) {
                return action;
            }
            if (!overGround && (footing.distance(player) > 0.54 || player.y() < footing.y() - 0.35)) {
                var rescue = catchEdge(player);
                if (rescue != null) {
                    return rescue;
                }
            }
            return footing.aim(player).pitch(48).run();
        }
        if (!player.onGround() || player.inLava() || action.sneak() || action.jump()) {
            return action;
        }
        var here = Pos.feet(player);
        double angle = Math.toRadians(action.yaw());
        double step = action.forward() ? 0.65 : action.backward() ? -0.65 : 0;
        int x = (int) Math.floor(player.x() - step * Math.sin(angle));
        int z = (int) Math.floor(player.z() + step * Math.cos(angle));
        var next = new Pos(x, here.y(), z);
        if (fortress.firm(player, next) || step != 0 && fortress.firm(player, next.offset(0, -1, 0))) {
            return action;
        }
        return action.sneaking();
    }

    private Controls catchEdge(Observation player) {
        if (player.tick() < catchAfter || player.menu().cursor() != null
                || !player.menu().kind().equals("inventory")) {
            return null;
        }
        var stack = player.find(Mining::filler);
        for (var held : player.inventory()) {
            if (held.slot() == player.selectedSlot() && Mining.filler(held.item())) {
                stack = held;
                break;
            }
        }
        if (stack == null) {
            return null;
        }
        Pos support = null;
        Pos landing = null;
        double best = 1.55;
        for (var face : player.view().blocks()) {
            double above = player.y() - (face.y() + 1);
            if (above < -0.001 || above > 2.45 || face.face().equals("up") || face.face().equals("down")
                    || !Navigator.dryGround(face.block()) || Mining.falling(face.block())) {
                continue;
            }
            var cell = Pos.adjacent(face);
            double horizontal = Math.hypot(cell.x() + 0.5 - player.x() - driftX,
                    cell.z() + 0.5 - player.z() - driftZ);
            double score = horizontal + 0.18 * above;
            if (score >= best || fortress.firm(player, cell.offset(0, 1, 0))) {
                continue;
            }
            double reach = Math.hypot(Math.hypot((face.x() + cell.x() + 1) * 0.5 - player.x(),
                    (face.z() + cell.z() + 1) * 0.5 - player.z()), player.eyeY() - face.y() - 0.64);
            if (reach < 4.42) {
                support = Pos.of(face);
                landing = cell;
                best = score;
            }
        }
        var anchor = Pos.aim(player, groundX, player.y() - 1, groundZ);
        if (support == null) {
            var steer = anchor.pitch(56).run();
            if (stack.slot() == player.selectedSlot()) {
                return steer;
            }
            return stack.slot() < 9 ? steer.select(stack.slot()) : Crafting.equip(player, stack.slot());
        }
        var aim = Pos.aim(player, (support.x() + landing.x() + 1) * 0.5, support.y() + 0.64,
                (support.z() + landing.z() + 1) * 0.5);
        if (stack.slot() != player.selectedSlot()) {
            return stack.slot() < 9 ? aim.run().select(stack.slot()) : Crafting.equip(player, stack.slot());
        }
        // A falling player can pass the next visible wall face before another observation.
        catchAfter = player.tick() + 2;
        return aim.run().interact();
    }

    private Controls leaveEdge(Observation player) {
        if (retreat == null || !player.onGround() || inside(player) || player.tick() < clearAfter) {
            return null;
        }
        var feet = Pos.feet(player);
        int age = player.tick() - retreatSince;
        if (age >= 44 || feet.y() != retreat.y() || retreat.distance(player) >= 1.16
                || retreat.distance(player) <= 0.3) {
            retreat = null;
            overhang = 0;
            retreatAfter = player.tick() + (age >= 44 ? 140 : 12);
            return null;
        }
        if (age == 0) {
            fortress.backtrack(player, retreat);
        }
        double dx = retreat.x() + 0.5 - player.x();
        double dz = retreat.z() + 0.5 - player.z();
        if (player.horizontalCollision() && age >= 2 && player.tick() >= alignUntil) {
            alignUntil = player.tick() + 7;
        }
        if (player.tick() < alignUntil && Math.min(Math.abs(dx), Math.abs(dz)) > 0.065) {
            boolean alongX = Math.abs(dx) < Math.abs(dz);
            return Pos.aim(player, player.x() + (alongX ? dx : 0), retreat.y(),
                    player.z() + (alongX ? 0 : dz)).move(true, false).sneaking();
        }
        if (age >= 14 && Math.abs(feet.x() - retreat.x()) + Math.abs(feet.z() - retreat.z()) == 1) {
            var floor = feet.offset(0, -1, 0);
            var support = retreat.offset(0, -1, 0);
            var stack = player.find(Mining::filler);
            if (stack != null && player.view().blocks().stream().anyMatch(face -> support.matches(face)
                    && Navigator.dryGround(face.block()) && floor.equals(Pos.adjacent(face)))) {
                if (stack.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, stack.slot()).sneaking();
                }
                var aim = Pos.aim(player, (feet.x() + retreat.x() + 1) * 0.5, feet.y() - 0.28,
                        (feet.z() + retreat.z() + 1) * 0.5).sneaking();
                var hit = player.view().crosshair();
                return support.matches(hit) && floor.equals(Pos.adjacent(hit)) ? aim.interact() : aim;
            }
        }
        return retreat.aim(player).move(true, false).sneaking();
    }

    Controls step(Observation player) {
        var protection = seal.step(player);
        if (protection == null) {
            protection = leaveEdge(player);
        }
        var action = protection != null ? protection : progress(player);
        if (seal.reopens(player, action)) {
            fortress.backtrack(player, Pos.feet(player));
            return Controls.look(player.yaw() + 90, 18).sneaking();
        }
        seal.watch(player, action);
        return action;
    }

    private Controls progress(Observation player) {
        if (!returning) {
            var leave = exit(player);
            if (leave != null) {
                return leave;
            }
        }
        if (departed == 0) {
            departed = player.tick();
        }
        int eyes = player.count(EYE);
        boolean enoughRods = enoughRods(player);
        if (eyes + player.count(PEARL) >= EYES && enoughRods) {
            if (eyes < EYES) {
                return shop.craft(player, player.count(POWDER) > 0 ? Recipe.EYE : Recipe.BLAZE_POWDER);
            }
            var pack = shop.pack(player);
            if (pack != null) {
                return pack;
            }
            if (player.tick() < departed + 310) {
                return gate == null ? navigator.wander(player) : gate.aim(player);
            }
            returning = true;
            return home(player);
        }
        boolean hunt = !enoughRods;
        if (fortress.close(player, hunt)) {
            return fortress.step(player, hunt);
        }
        var gather = pearls.step(player, enoughRods);
        return gather != null ? gather : fortress.step(player, hunt);
    }

    private static boolean inside(Observation player) {
        for (var face : player.view().blocks()) {
            if (PORTAL.equals(face.block()) && Math.abs(face.x() + 0.5 - player.x()) < 0.71
                    && Math.abs(face.z() + 0.5 - player.z()) < 0.71 && Math.abs(face.y() - player.eyeY()) <= 1) {
                return true;
            }
        }
        return false;
    }

    Controls exit(Observation player) {
        if (inside(player)) {
            clearAfter = player.tick() + 21;
        } else if (player.tick() >= clearAfter) {
            return null;
        }
        if (player.tick() >= turnAfter || player.horizontalCollision()
                || Explore.unsafe(player, exitYaw)) {
            exitYaw = (exitYaw + 90) % 360;
            turnAfter = player.tick() + 33;
        }
        departed = 0;
        return Controls.look(exitYaw, 43).move(!Explore.unsafe(player, exitYaw), false).sneaking();
    }

    private Controls home(Observation player) {
        Pos destination = gate != null ? gate : entry;
        if (near(player, destination, 3.4)) {
            if (gate == null) {
                return Controls.look(player.yaw() + 50, 8);
            }
            double distance = gate.distance(player);
            if (distance < 0.3) {
                return player.still();
            }
            var aim = gate.aim(player);
            if (player.tick() < gateFlankUntil) {
                float sideYaw = aim.yaw() + gateSide * 90;
                return Controls.look(sideYaw, 28).move(true, player.onGround() && player.horizontalCollision()).sneaking();
            }
            var hit = player.view().crosshair();
            boolean blockedByFrame = player.horizontalCollision()
                    || hit != null && "minecraft:obsidian".equals(hit.block()) && Pos.of(hit).distance(player) < 1.8;
            if (blockedByFrame) {
                if (++gateStuck >= 14) {
                    gateFlankUntil = player.tick() + 24;
                    gateSide = -gateSide;
                    gateStuck = 0;
                    return Controls.look(aim.yaw() + gateSide * 90, 28).move(true, false).sneaking();
                }
            } else {
                gateStuck = 0;
            }
            return aim.move(true, player.onGround() && (player.horizontalCollision() || gate.y() > player.y() + 0.4));
        }
        if (climbing && !player.onGround()) {
            return pillar.climb(player);
        }
        climbing = false;
        if (stepUntil > 0 && player.tick() > stepUntil) {
            navigator.reset();
            shaft.reset();
            stepUntil = 0;
            if (!trail.isEmpty() && ++trailStuck >= 2) {
                trail.removeLast();
                trailStuck = 0;
            }
        }
        Pos here = Pos.feet(player);
        while (!trail.isEmpty() && player.onGround()
                && here.equals(trail.getLast()) && trail.getLast().distance(player) < 0.55) {
            trail.removeLast();
            stepUntil = 0;
            trailStuck = 0;
        }
        if (stepUntil == 0) {
            stepUntil = player.tick() + 260;
            shaft.reset();
        }
        Pos next = trail.isEmpty() ? destination : trail.getLast();
        double distance = next.distance(player);
        int dy = next.y() - here.y();
        if (distance < 2) {
            if ((dy >= 2 || dy == 1 && distance < 0.5) && player.find(Mining::filler) != null) {
                climbing = true;
                return pillar.climb(player);
            }
            if ((dy <= -2 || dy == -1 && distance < 0.5) && Mining.pick(player) != null) {
                return shaft.descend(player).sneaking();
            }
        }
        return navigator.toward(player, next.x() + 0.5, next.z() + 0.5, 0.4);
    }

    private static boolean near(Observation player, Pos mark, double range) {
        return mark.distance(player) < range && Math.abs(mark.y() - player.y()) < Math.max(1.5, range);
    }
}
