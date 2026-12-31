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
    private float exitYaw;
    private int turnAfter;
    private int clearAfter;

    Nether(Combat combat, Workshop shop) {
        this.shop = shop;
        fortress = new Fortress(combat);
        pearls = new Pearls(combat, shop);
    }

    void observe(Observation player) {
        if (entry == null) {
            entry = Pos.feet(player);
            exitYaw = Math.round(player.yaw() / 90) * 90;
            turnAfter = player.tick() + 17;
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
        if (returning) {
            return;
        }
        if (player.onGround() && (trail.isEmpty() || !near(player, trail.getLast(), 4))) {
            for (int i = 0; i < trail.size(); i++) {
                if (near(player, trail.get(i), 2)) {
                    trail.subList(i + 1, trail.size()).clear();
                    break;
                }
            }
            trail.add(Pos.feet(player));
        }
        fortress.observe(player);
    }

    Controls step(Observation player) {
        var protection = seal.step(player);
        var action = protection != null ? protection : progress(player);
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
        if (eyes + player.count(PEARL) >= EYES && eyes + player.count(POWDER) + 2 * player.count(ROD) >= EYES) {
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
        boolean enoughRods = eyes + player.count(POWDER) + 2 * player.count(ROD) >= EYES;
        if (!enoughRods && fortress.close(player)) {
            return fortress.step(player);
        }
        var gather = pearls.step(player, enoughRods);
        return gather != null ? gather : fortress.step(player);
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
            clearAfter = player.tick() + 15;
        } else if (player.tick() >= clearAfter) {
            return null;
        }
        if (player.tick() >= turnAfter || player.horizontalCollision()) {
            exitYaw = (exitYaw + 90) % 360;
            turnAfter = player.tick() + 33;
        }
        departed = 0;
        return Controls.look(exitYaw, 43).move(true, false).sneaking();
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
            return gate.aim(player).move(true, player.onGround() && (player.horizontalCollision() || gate.y() > player.y()));
        }
        if (stepUntil > 0 && player.tick() > stepUntil && !trail.isEmpty()) {
            trail.removeLast();
            stepUntil = 0;
        }
        while (!trail.isEmpty() && near(player, trail.getLast(), 1.6)) {
            trail.removeLast();
            stepUntil = 0;
        }
        if (stepUntil == 0) {
            stepUntil = player.tick() + 260;
            shaft.reset();
        }
        Pos next = trail.isEmpty() ? destination : trail.getLast();
        if (next.distance(player) < 2) {
            int y = Pos.feet(player).y();
            if (next.y() >= y + 2 && player.find(Mining::filler) != null) {
                return pillar.climb(player);
            }
            if (next.y() < y - 1 && Mining.pick(player) != null) {
                return shaft.descend(player);
            }
        }
        return navigator.toward(player, next.x() + 0.5, next.z() + 0.5, 0.4);
    }

    private static boolean near(Observation player, Pos mark, double range) {
        return mark.distance(player) < range && Math.abs(mark.y() - player.y()) < Math.max(1.5, range);
    }
}
