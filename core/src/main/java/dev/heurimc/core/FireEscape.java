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

    Controls step(Observation player) {
        if (!player.dimension().equals(dimension)) {
            dimension = player.dimension();
            safe = previous = bank = null;
            steerUntil = 0;
        }
        if (!player.inLava() && !player.burning()) {
            bank = null;
            stuckTicks = 0;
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
                Pos feet = Pos.feet(player);
                boolean inFire = false;
                Pos escape = null;
                double best = 4.5;
                for (var face : player.view().blocks()) {
                    String b = face.block();
                    if ((b.equals("minecraft:fire") || b.equals("minecraft:soul_fire"))
                            && Math.abs(face.y() - feet.y()) <= 1
                            && Math.hypot(face.x() + 0.5 - player.x(), face.z() + 0.5 - player.z()) < 1.35) {
                        inFire = true;
                    } else if (face.face().equals("up") && Navigator.dryGround(b)
                            && !b.equals("minecraft:magma_block")
                            && Math.abs(face.y() + 1 - feet.y()) <= 1) {
                        Pos pos = Pos.of(face);
                        double d = pos.distance(player);
                        if (d > 1.2 && d < best) {
                            best = d;
                            escape = pos;
                        }
                    }
                }
                if (inFire && escape != null) {
                    return escape.aim(player).move(true, escape.y() + 1 > feet.y());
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
}
