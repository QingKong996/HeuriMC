package dev.heurimc.core;

public record Controls(float yaw, float pitch, boolean forward, boolean backward, boolean jump,
                       boolean sneak, boolean attack, boolean use, int hotbar, Click click) {
    public static Controls look(float yaw, float pitch) {
        return new Controls(yaw, pitch, false, false, false, false, false, false, -1, null);
    }

    public Controls move(boolean advance, boolean leap) {
        return new Controls(yaw, pitch, advance, false, leap, sneak, attack, use, hotbar, click);
    }

    public Controls retreat() {
        return new Controls(yaw, pitch, false, true, jump, sneak, attack, use, hotbar, click);
    }

    public Controls sneaking() {
        return new Controls(yaw, pitch, forward, backward, jump, true, attack, use, hotbar, click);
    }

    public Controls mine() {
        return new Controls(yaw, pitch, forward, backward, jump, sneak, true, false, hotbar, null);
    }

    public Controls interact() {
        return new Controls(yaw, pitch, forward, backward, jump, sneak, false, true, hotbar, null);
    }

    public Controls select(int slot) {
        return new Controls(yaw, pitch, forward, backward, jump, sneak, attack, use, slot, click);
    }

    public Controls click(int slot, int button, Input input) {
        return new Controls(yaw, pitch, false, false, false, false, false, false, -1, new Click(slot, button, input));
    }

    public enum Input { PICKUP, QUICK_MOVE, SWAP, THROW, CLOSE }

    public record Click(int slot, int button, Input input) {}
}
