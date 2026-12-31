package dev.heurimc.simulation;

import carpet.fakes.ServerPlayerInterface;
import carpet.helpers.EntityPlayerActionPack;
import carpet.helpers.EntityPlayerActionPack.Action;
import carpet.helpers.EntityPlayerActionPack.ActionType;
import carpet.patches.EntityPlayerMPFake;
import dev.heurimc.core.Controls;
import dev.heurimc.core.Observation;
import dev.heurimc.game.Perception;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FogType;

final class PlayerAdapter {
    private final EntityPlayerMPFake player;
    private final EntityPlayerActionPack actions;
    private final Simulation.Settings settings;
    private final Perception perception = new Perception();
    private float fovScale = 1;
    private boolean attacking;
    private boolean using;
    private boolean jumping;

    PlayerAdapter(EntityPlayerMPFake player, Simulation.Settings settings) {
        this.player = player;
        this.settings = settings;
        this.actions = ((ServerPlayerInterface) player).getActionPack();
    }

    Observation observe(int tick) {
        return perception.observe(player, tick, verticalFov(), settings.aspectRatio());
    }

    private float verticalFov() {
        float walkingSpeed = player.getAbilities().getWalkingSpeed();
        float movementSpeed = (float) player.getAttributeValue(Attributes.MOVEMENT_SPEED);
        float target = walkingSpeed == 0 ? 1 : (1 + movementSpeed / walkingSpeed) / 2;
        if (player.isScoping()) {
            target = 0.1F;
        } else if (player.getUseItem().is(Items.BOW)) {
            float draw = Math.min(1, player.getTicksUsingItem() / 20.0F);
            target *= 1 - 0.15F * draw * draw;
        }
        fovScale = Math.clamp((fovScale + target) / 2, 0.1F, 1.5F);
        float fov = Math.min(135, settings.fov() * fovScale);
        var eye = BlockPos.containing(player.getEyePosition());
        var fluid = player.level().getFluidState(eye);
        var fog = fluid.getType().getFogType();
        if ((fog == FogType.WATER || fog == FogType.LAVA)
                && player.getEyeY() < eye.getY() + fluid.getHeightForCamera(player.level(), eye)) {
            fov *= 6.0F / 7;
        }
        return fov;
    }

    void apply(Observation state, Controls controls) {
        actions.look(controls.yaw(), controls.pitch());
        if (controls.hotbar() >= 0 && player.getInventory().getSelectedSlot() != controls.hotbar()) {
            actions.setSlot(controls.hotbar() + 1);
        }
        actions.setSprinting(controls.sprint() && state.food() > 6 && !state.horizontalCollision()
                && !player.isUsingItem() && !state.inWater() && !state.inLava());
        actions.setSneaking(controls.sneak());
        actions.setForward(controls.forward() ? 1.0F : controls.backward() ? -1.0F : 0.0F);
        if (attacking != controls.attack()) {
            attacking = controls.attack();
            var attack = state.view().targeted() != null ? Action.once() : Action.continuous();
            actions.start(ActionType.ATTACK, attacking ? attack : null);
        }
        if (using != controls.use()) {
            using = controls.use();
            actions.start(ActionType.USE, using ? Action.continuous() : null);
        }
        var click = controls.click();
        if (click != null) {
            if (click.input() == Controls.Input.CLOSE) {
                player.closeContainer();
            } else {
                var input = ContainerInput.valueOf(click.input().name());
                player.containerMenu.clicked(click.slot(), click.button(), input, player);
            }
        }
        if (jumping != controls.jump()) {
            jumping = controls.jump();
            actions.start(ActionType.JUMP, jumping ? Action.continuous() : null);
        }
    }
}
