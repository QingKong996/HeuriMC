package dev.heurimc.core;

final class FireEscape {
    private Pos bank;
    private int until;
    private int used = -10;

    Controls step(Observation player) {
        if (!player.inLava() && !player.burning()) {
            bank = null;
            return null;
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
            return bank.aim(player).move(true, true);
        }
        return Controls.look(player.yaw() + 60, 27).move(true, true);
    }
}
