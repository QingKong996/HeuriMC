package dev.heurimc.core;

public record Controls(float yaw, float pitch, boolean forward, boolean backward, boolean jump, boolean sprint,
                       boolean sneak, boolean attack, boolean use, int hotbar, Click click) {
    public static Controls look(float yaw, float pitch) {
        return new Controls(yaw, pitch, false, false, false, false, false, false, false, -1, null);
    }

    public Controls move(boolean advance, boolean leap) {
        return new Controls(yaw, pitch, advance, false, leap, advance && sprint, sneak, attack, use, hotbar, click);
    }

    public Controls pitch(float angle) {
        return new Controls(yaw, angle, forward, backward, jump, sprint, sneak, attack, use, hotbar, click);
    }

    public Controls run() {
        return new Controls(yaw, pitch, true, false, jump, true, false, attack, use, hotbar, click);
    }

    public Controls retreat() {
        return new Controls(yaw, pitch, false, true, jump, false, sneak, attack, use, hotbar, click);
    }

    public Controls sneaking() {
        return new Controls(yaw, pitch, forward, backward, jump, false, true, attack, use, hotbar, click);
    }

    public Controls mine() {
        return new Controls(yaw, pitch, forward, backward, jump, sprint, sneak, true, false, hotbar, null);
    }

    public Controls interact() {
        return new Controls(yaw, pitch, forward, backward, jump, false, sneak, false, true, hotbar, null);
    }

    public Controls select(int slot) {
        return new Controls(yaw, pitch, forward, backward, jump, sprint, sneak, attack, use, slot, click);
    }

    public Controls click(int slot, int button, Input input) {
        return new Controls(yaw, pitch, false, false, false, false, false, false, false, -1, new Click(slot, button, input));
    }

    public enum Input { PICKUP, QUICK_MOVE, SWAP, THROW, CLOSE }

    public record Click(int slot, int button, Input input) {}
}
