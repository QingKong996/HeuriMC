package dev.heurimc.simulation;

import dev.heurimc.core.Controls;
import dev.heurimc.core.Observation;
import dev.heurimc.core.Policy;

final class MovementProbe implements Policy {
    @Override
    public Controls decide(Observation view) {
        int phase = view.tick() % 80;
        boolean turn = phase >= 70;
        boolean jump = view.inWater() || (view.onGround() && (view.horizontalCollision() || phase == 15));
        float yaw = turn ? view.yaw() + 9.0F : view.yaw();
        return Controls.look(yaw, 35.0F).move(!turn, jump);
    }
}
