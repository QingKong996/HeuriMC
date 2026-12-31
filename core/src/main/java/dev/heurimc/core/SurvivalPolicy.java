package dev.heurimc.core;

public final class SurvivalPolicy implements Policy {
    private final GatherWood wood = new GatherWood();
    private int swimming;
    private float escape;
    private int escapeTicks;

    @Override
    public Controls decide(Observation player) {
        if (player.inWater()) {
            swimming = player.horizontalCollision() ? swimming + 1 : 0;
            if (swimming >= 16 || player.air() < 240 && escapeTicks == 0) {
                swimming = 0;
                escape = (player.yaw() + 115) % 360;
                escapeTicks = 36;
            }
            if (escapeTicks > 0) {
                escapeTicks--;
                return Controls.look(escape, -15).move(true, true);
            }
        } else {
            swimming = 0;
            escapeTicks = 0;
        }
        return wood.step(player);
    }
}
