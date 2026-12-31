package dev.heurimc.game;

import dev.heurimc.core.Observation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;

public final class Perception {
    public static Observation observe(Player player, int tick, double verticalFov, double aspectRatio) {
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
                player.getX(), player.getY(), player.getZ(), player.getEyeY(), player.getYRot(), player.getXRot(),
                player.onGround(), player.isInWater(), player.horizontalCollision,
                player.getHealth(), player.getFoodData().getFoodLevel(), player.getAirSupply(),
                inventory.getSelectedSlot(), items, Vision.capture(player, verticalFov, aspectRatio));
    }
}
