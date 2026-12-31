package dev.heurimc.core;

public final class SurvivalPolicy implements Policy {
    private final GatherWood wood = new GatherWood();

    @Override
    public Controls decide(Observation player) {
        return wood.step(player);
    }
}
