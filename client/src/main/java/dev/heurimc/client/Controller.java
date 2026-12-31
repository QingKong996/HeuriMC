package dev.heurimc.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.heurimc.core.Controls;
import dev.heurimc.core.SurvivalPolicy;
import dev.heurimc.game.Perception;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Controller {
    private static final Logger LOG = LoggerFactory.getLogger("HeuriMC");
    private SurvivalPolicy policy;
    private LocalPlayer owner;
    private boolean toggle;
    private int ticks;

    public void tick(Minecraft client) {
        boolean down = InputConstants.isKeyDown(InputConstants.KEY_F8);
        boolean pressed = down && !toggle;
        toggle = down;
        var player = client.player;
        if (policy != null && (pressed || player != owner || !available(client))) {
            stop(client);
            return;
        }
        if (policy == null) {
            if (!pressed || !available(client)) {
                return;
            }
            owner = player;
            policy = new SurvivalPolicy();
            ticks = 0;
            player.sendOverlayMessage(Component.literal("HeuriMC ON  ·  F8"));
            LOG.info("Survival policy enabled");
        }
        try {
            var window = client.getWindow();
            double aspect = (double) window.getWidth() / window.getHeight();
            float fov = client.gameRenderer.mainCamera().getFov();
            if (!Double.isFinite(aspect) || aspect <= 0 || !(fov > 0 && fov < 180)) {
                stop(client);
                return;
            }
            var observation = Perception.observe(player, ticks++, fov, aspect);
            var controls = policy.decide(observation);
            player.setYRot(controls.yaw());
            player.setXRot(controls.pitch());
            apply(client.options, controls);
        } catch (RuntimeException failure) {
            stop(client);
            LOG.error("Stopped after a control failure", failure);
        }
    }

    private static boolean available(Minecraft client) {
        var player = client.player;
        return player != null && player.isAlive() && player.gameMode() == GameType.SURVIVAL
                && client.level != null && client.gameMode != null && client.getCameraEntity() == player
                && client.options.getCameraType().isFirstPerson() && !client.isPaused()
                && client.isWindowActive() && client.gui.screen() == null && client.gui.overlay() == null;
    }

    private static void apply(Options options, Controls controls) {
        options.keyUp.setDown(controls.forward());
        options.keyJump.setDown(controls.jump());
        if (controls.attack() && !options.keyAttack.isDown()) {
            KeyMapping.click(InputConstants.getKey(options.keyAttack.saveString()));
        }
        options.keyAttack.setDown(controls.attack());
    }

    private void stop(Minecraft client) {
        apply(client.options, Controls.look(0, 0));
        if (client.player == owner) {
            owner.sendOverlayMessage(Component.literal("HeuriMC OFF"));
        }
        LOG.info("Survival policy disabled at tick {}", ticks);
        policy = null;
        owner = null;
    }
}
