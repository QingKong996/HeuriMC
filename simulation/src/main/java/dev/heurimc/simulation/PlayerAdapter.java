package dev.heurimc.simulation;

import carpet.fakes.ServerPlayerInterface;
import carpet.helpers.EntityPlayerActionPack;
import carpet.helpers.EntityPlayerActionPack.Action;
import carpet.helpers.EntityPlayerActionPack.ActionType;
import carpet.patches.EntityPlayerMPFake;
import dev.heurimc.core.Controls;
import dev.heurimc.core.Observation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FogType;

import java.util.ArrayList;

final class PlayerAdapter {
    private final EntityPlayerMPFake player;
    private final EntityPlayerActionPack actions;
    private final Simulation.Settings settings;
    private float fovScale = 1;

    PlayerAdapter(EntityPlayerMPFake player, Simulation.Settings settings) {
        this.player = player;
        this.settings = settings;
        this.actions = ((ServerPlayerInterface) player).getActionPack();
    }

    Observation observe(int tick) {
        var inventory = player.getInventory();
        var items = new ArrayList<Observation.Stack>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                items.add(new Observation.Stack(slot, item, stack.getCount()));
            }
        }
        return new Observation(tick, player.level().dimension().identifier().toString(),
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot(),
                player.onGround(), player.isInWater(), player.horizontalCollision,
                player.getHealth(), player.getFoodData().getFoodLevel(), player.getAirSupply(),
                inventory.getSelectedSlot(), items, Vision.capture(player, verticalFov(), settings.aspectRatio()));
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

    void apply(Controls controls) {
        actions.look(controls.yaw(), controls.pitch());
        actions.setForward(controls.forward() ? 1.0F : 0.0F);
        if (controls.jump()) {
            actions.start(ActionType.JUMP, Action.once());
        }
    }
}
