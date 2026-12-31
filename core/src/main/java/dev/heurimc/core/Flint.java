package dev.heurimc.core;

final class Flint {
    private static final String GRAVEL = "minecraft:gravel";
    private final Pillar pillar = new Pillar();
    private Pos placed;
    private int started;
    private int collectUntil;
    private int nextTry;

    Controls step(Observation player) {
        if (player.count("minecraft:flint") > 0 || player.count("minecraft:flint_and_steel") > 0
                || player.tick() < nextTry || player.inWater()) {
            placed = null;
            return null;
        }
        var gravel = player.find(GRAVEL::equals);
        if (placed == null) {
            if (gravel == null || !player.onGround()) {
                return null;
            }
            placed = Pos.feet(player);
            started = player.tick();
        }
        if (player.tick() - started > 125 || placed.distance(player) > 0.85 || player.y() < placed.y() - 0.3) {
            placed = null;
            nextTry = player.tick() + 80;
            return null;
        }
        var hit = player.view().crosshair();
        if (placed.matches(hit) && GRAVEL.equals(hit.block())) {
            if (!player.onGround()) {
                return player.still();
            }
            collectUntil = player.tick() + 24;
            return Mining.breakBlock(player);
        }
        if (player.tick() < collectUntil) {
            if (player.onGround() && player.y() < placed.y() + 0.2 && gravel != null) {
                started = player.tick();
            }
            return Controls.look(player.yaw(), 90);
        }
        if (gravel == null || player.y() >= placed.y() + 0.95 && player.onGround()) {
            return Controls.look(player.yaw(), 90);
        }
        return pillar.rise(player, gravel);
    }
}
