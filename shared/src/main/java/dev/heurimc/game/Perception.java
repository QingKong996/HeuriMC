package dev.heurimc.game;

import dev.heurimc.core.Observation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;

public final class Perception {
    public static Observation observe(Player player, int tick, double verticalFov, double aspectRatio) {
        var inventory = player.getInventory();
        var items = new ArrayList<Observation.Stack>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                items.add(stack(slot, stack));
            }
        }
        return new Observation(tick, player.level().dimension().identifier().toString(),
                player.getX(), player.getY(), player.getZ(), player.getEyeY(), player.getYRot(), player.getXRot(),
                player.onGround(), player.isInWater(), player.horizontalCollision, player.getTicksFrozen() > 0,
                player.getHealth(), player.getFoodData().getFoodLevel(), player.getAirSupply(),
                inventory.getSelectedSlot(), items, menu(player), Vision.capture(player, verticalFov, aspectRatio));
    }

    private static Observation.Menu menu(Player player) {
        var menu = player.containerMenu;
        var items = new ArrayList<Observation.Stack>();
        String kind = "other";
        if (menu instanceof AbstractCraftingMenu craft) {
            kind = craft instanceof CraftingMenu ? "crafting_table" : "inventory";
            int end = craft.getGridWidth() * craft.getGridHeight();
            for (int slot = 0; slot <= end; slot++) {
                var item = menu.getSlot(slot).getItem();
                if (!item.isEmpty()) {
                    items.add(stack(slot, item));
                }
            }
        }
        var cursor = menu.getCarried();
        return new Observation.Menu(kind, items, cursor.isEmpty() ? null : stack(-1, cursor));
    }

    private static Observation.Stack stack(int slot, ItemStack stack) {
        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new Observation.Stack(slot, item, stack.getCount());
    }
}
