package dev.heurimc.core;

public record Controls(float yaw, float pitch, boolean forward, boolean jump, boolean attack) {
    public static Controls look(float yaw, float pitch) {
        return new Controls(yaw, pitch, false, false, false);
    }

    public Controls move(boolean advance, boolean leap) {
        return new Controls(yaw, pitch, advance, leap, attack);
    }

    public Controls mine() {
        return new Controls(yaw, pitch, forward, jump, true);
    }
}
