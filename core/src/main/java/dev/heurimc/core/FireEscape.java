package dev.heurimc.core;

final class FireEscape {
    private Pos bank;
    private Pos safe;
    private Pos previous;
    private String dimension;
    private float escapeYaw;
    private int steerUntil;
    private int stuckTicks;
    private int until;
    private int used = -10;
    private int burnTicks;
    private Pos burnPos;
    private Pos fireGoal;
    private Pos flame;
    private int punchUntil;
    private int fireGoalUntil;
    private int burnMoveCooldown;

    Controls step(Observation player) {
        if (!player.dimension().equals(dimension)) {
            dimension = player.dimension();
            safe = previous = bank = null;
            flame = null;
            steerUntil = 0;
        }
        if (!player.inLava() && player.onGround() && player.dimension().equals("minecraft:the_nether")) {
            var clear = extinguish(player);
            if (clear != null) {
                return clear;
            }
        }
        if (!player.inLava() && !player.burning()) {
            bank = null;
            stuckTicks = 0;
            burnTicks = 0;
            burnPos = null;
            fireGoal = null;
            fireGoalUntil = 0;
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
        if (bucket != null && player.dimension().equals("minecraft:overworld")) {
            if (bucket.slot() != player.selectedSlot()) {
                return Crafting.equip(player, bucket.slot()).move(false, player.inLava());
            }
            if (player.tick() - used < 5) {
                return player.still().move(false, player.inLava());
            }
            var hit = player.view().crosshair();
            if (hit != null && !Mining.liquid(hit.block()) && Pos.adjacent(hit).distance(player) < 1.6
                    && Math.abs(Pos.adjacent(hit).y() - player.y()) < 1.3) {
                used = player.tick();
                return player.still().interact().move(false, player.inLava());
            }
            if (player.onGround() && !player.inLava()) {
                return Controls.look(player.yaw(), 90);
            }
        }
        if (!player.inLava()) {
            if (player.onGround() && !player.dimension().equals("minecraft:overworld")) {
                int now = player.tick();
                Pos feet = Pos.feet(player);
                if (fireGoal != null) {
                    if (now >= fireGoalUntil || fireGoal.distance(player) < 0.55 || player.horizontalCollision()) {
                        fireGoal = null;
                        burnPos = feet;
                        burnTicks = 0;
                        burnMoveCooldown = now + 45;
                    } else {
                        boolean stepUp = fireGoal.y() + 1 > feet.y();
                        return stepUp ? fireGoal.aim(player).move(true, true)
                                : fireGoal.aim(player).move(true, false).sneaking();
                    }
                }
                if (burnPos == null || burnPos.distance(player) > 0.85) {
                    burnPos = feet;
                    burnTicks = 0;
                } else {
                    burnTicks++;
                }
                boolean inFire = false;
                java.util.HashSet<Pos> fires = new java.util.HashSet<>();
                java.util.HashSet<Pos> lavas = new java.util.HashSet<>();
                for (var face : player.view().blocks()) {
                    String b = face.block();
                    if (b.equals("minecraft:fire") || b.equals("minecraft:soul_fire")) {
                        Pos fp = Pos.of(face);
                        fires.add(fp);
                        if (Math.abs(face.y() - feet.y()) <= 1
                                && Math.hypot(face.x() + 0.5 - player.x(), face.z() + 0.5 - player.z()) < 1.25) {
                            inFire = true;
                        }
                    } else if (Mining.liquid(b)) {
                        lavas.add(Pos.of(face));
                    }
                }
                if (inFire || burnTicks >= 20 && now >= burnMoveCooldown) {
                    Pos escape = null;
                    double best = 1.65;
                    for (var face : player.view().blocks()) {
                        String b = face.block();
                        if (!face.face().equals("up") || !Navigator.dryGround(b)
                                || b.equals("minecraft:magma_block")
                                || (inFire ? Math.abs(face.y() + 1 - feet.y()) > 1 : face.y() + 1 != feet.y())) {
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
        if (bank == null || player.tick() >= until || bank.distance(player) < 0.35) {
            double best = 7;
            bank = null;
            for (var face : player.view().blocks()) {
                if (!face.face().equals("up") || Mining.liquid(face.block()) || face.block().endsWith("fire")
                        || face.block().equals("minecraft:magma_block") || face.y() > player.y() + 1.2
                        || face.y() < player.y() - 1.6) {
                    continue;
                }
                Pos pos = Pos.of(face);
                if (pos.distance(player) < best) {
                    bank = pos;
                    best = pos.distance(player);
                    until = player.tick() + 28;
                }
            }
        }
        if (bank != null) {
            if (player.horizontalCollision() && ++stuckTicks > 6) {
                bank = null;
                stuckTicks = 0;
            } else {
                return bank.aim(player).move(true, true);
            }
        }
        if (player.horizontalCollision()) {
            stuckTicks++;
        } else {
            stuckTicks = 0;
        }
        if (player.tick() >= steerUntil || stuckTicks >= 4) {
            Pos toward = safe != null && safe.distance(player) > 1.25 ? safe : previous;
            if (stuckTicks < 4 && toward != null && toward.distance(player) > 0.55 && toward.distance(player) < 10) {
                escapeYaw = toward.aim(player).yaw();
                previous = safe = null;
            } else {
                escapeYaw = (escapeYaw + 90) % 360;
            }
            stuckTicks = 0;
            steerUntil = player.tick() + 18;
        }
        return Controls.look(escapeYaw, 22).move(true, true);
    }

    private Controls extinguish(Observation player) {
        var hit = player.view().crosshair();
        if (hit != null && fire(hit.block()) && Pos.of(hit).distance(player) < 2.5) {
            flame = null;
            fireGoal = null;
            return player.still().mine().sneaking();
        }
        if (flame != null && player.tick() < punchUntil && !Mining.aligned(player, flame.aim(player))) {
            return flame.aim(player).sneaking();
        }
        Pos previousFlame = flame;
        flame = null;
        double nearest = player.burning() ? 2.25 : 1.25;
        for (var face : player.view().blocks()) {
            if (fire(face.block()) && Math.abs(face.y() - player.y()) < 1.3) {
                Pos pos = Pos.of(face);
                double distance = pos.distance(player);
                if (distance < nearest && !pos.equals(previousFlame)) {
                    flame = pos;
                    nearest = distance;
                }
            }
        }
        if (flame == null) {
            return null;
        }
        punchUntil = player.tick() + 3;
        return flame.aim(player).sneaking();
    }

    private static boolean fire(String block) {
        return block.equals("minecraft:fire") || block.equals("minecraft:soul_fire");
    }
}
