package dev.heurimc.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.heurimc.client.mixin.KeyAccess;
import dev.heurimc.core.Controls;
import dev.heurimc.core.SurvivalPolicy;
import dev.heurimc.game.Perception;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Controller {
    private static final Logger LOG = LoggerFactory.getLogger("HeuriMC");
    private final Perception perception = new Perception();
    private SurvivalPolicy policy;
    private LocalPlayer owner;
    private InventoryScreen inventory;
    private boolean toggle;
    private int ticks;

    public void tick(Minecraft client) {
        boolean down = InputConstants.isKeyDown(InputConstants.KEY_F8);
        boolean pressed = down && !toggle;
        toggle = down;
        var player = client.player;
        if (policy != null && !pressed && client.gui.screen() instanceof LevelLoadingScreen
                && owner.connection.isAcceptingMessages()) {
            apply(client.options, Controls.look(0, 0));
            inventory = null;
            return;
        }
        if (policy != null && player != null && player != owner && player.connection == owner.connection
                && player.getUUID().equals(owner.getUUID()) && player.level().dimension() != owner.level().dimension()) {
            owner = player;
            inventory = null;
        }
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
            var observation = perception.observe(player, ticks++, fov, aspect);
            var controls = policy.decide(observation);
            player.setYRot(controls.yaw());
            player.setXRot(controls.pitch());
            if (controls.hotbar() >= 0) {
                player.getInventory().setSelectedSlot(controls.hotbar());
            }
            apply(client.options, controls);
            if (controls.click() != null) {
                click(client, controls.click());
            } else if (inventory != null && client.gui.screen() == inventory && observation.menu().contents().isEmpty()
                    && observation.menu().cursor() == null) {
                owner.closeContainer();
                inventory = null;
            }
        } catch (RuntimeException failure) {
            stop(client);
            LOG.error("Stopped after a control failure", failure);
        }
    }

    private boolean available(Minecraft client) {
        var player = client.player;
        var screen = client.gui.screen();
        boolean menu = screen == null || policy != null && (screen == inventory || screen instanceof CraftingScreen
                || screen instanceof FurnaceScreen || screen instanceof ContainerScreen);
        return player != null && player.isAlive() && player.gameMode() == GameType.SURVIVAL
                && client.level != null && client.gameMode != null && client.getCameraEntity() == player
                && client.options.getCameraType().isFirstPerson() && !client.isPaused()
                && client.isWindowActive() && menu && client.gui.overlay() == null;
    }

    private void click(Minecraft client, Controls.Click click) {
        if (click.input() == Controls.Input.CLOSE) {
            owner.closeContainer();
            inventory = null;
            return;
        }
        if (owner.containerMenu == owner.inventoryMenu && client.gui.screen() == null) {
            inventory = new InventoryScreen(owner);
            client.gui.setScreen(inventory);
        }
        var input = ContainerInput.valueOf(click.input().name());
        client.gameMode.handleContainerInput(owner.containerMenu.containerId, click.slot(), click.button(), input, owner);
    }

    private static void apply(Options options, Controls controls) {
        options.keyUp.setDown(controls.forward());
        options.keyDown.setDown(controls.backward());
        options.keyJump.setDown(controls.jump());
        press(options.keySprint, controls.sprint());
        press(options.keyShift, controls.sneak());
        press(options.keyAttack, controls.attack());
        press(options.keyUse, controls.use());
    }

    private static void press(KeyMapping key, boolean down) {
        var access = (KeyAccess) key;
        if (down != key.isDown()) {
            access.heurimc$clicks(down ? 1 : 0);
        }
        access.heurimc$held(down);
    }

    private void stop(Minecraft client) {
        apply(client.options, Controls.look(0, 0));
        if (client.player == owner) {
            if (client.gameMode != null && client.gameMode.isDestroying()) {
                client.gameMode.stopDestroyBlock();
            }
            if (client.gameMode != null && owner.isUsingItem()) {
                client.gameMode.releaseUsingItem(owner);
            }
            if (inventory != null && client.gui.screen() == inventory || client.gui.screen() instanceof CraftingScreen
                    || client.gui.screen() instanceof FurnaceScreen || client.gui.screen() instanceof ContainerScreen) {
                owner.closeContainer();
            }
            owner.sendOverlayMessage(Component.literal("HeuriMC OFF"));
        }
        LOG.info("Survival policy disabled at tick {}", ticks);
        policy = null;
        owner = null;
        inventory = null;
    }
}
