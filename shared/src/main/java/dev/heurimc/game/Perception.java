package dev.heurimc.game;

import dev.heurimc.core.Observation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;

public final class Perception {
    private boolean close;
    private float lastYaw;

    public Observation observe(Player player, int tick, double verticalFov, double aspectRatio) {
        var inventory = player.getInventory();
        var items = new ArrayList<Observation.Stack>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                items.add(stack(slot, stack));
            }
        }
        boolean scanning = tick > 0 && Math.cos(Math.toRadians(player.getYRot() - lastYaw)) < 0.85;
        lastYaw = player.getYRot();
        var view = Vision.capture(player, verticalFov, aspectRatio, tick > 0 && close && tick % 10 != 0, scanning);
        close = view.crosshair() != null && view.blocks().size() < 28 && view.entities().isEmpty();
        return new Observation(tick, player.level().dimension().identifier().toString(),
                player.getX(), player.getY(), player.getZ(), player.getEyeY(), player.getYRot(), player.getXRot(),
                player.onGround(), player.isInWater(), player.isInLava(), player.isOnFire(),
                player.horizontalCollision, player.getTicksFrozen() > 0,
                player.getHealth(), player.getFoodData().getFoodLevel(), player.getAirSupply(),
                player.getAttackStrengthScale(0.5F) >= 0.98F, inventory.getSelectedSlot(), items, menu(player), view);
    }

    private static Observation.Menu menu(Player player) {
        var menu = player.containerMenu;
        var items = new ArrayList<Observation.Stack>();
        String kind = "other";
        boolean lit = false;
        int end = -1;
        if (menu instanceof AbstractCraftingMenu craft) {
            kind = craft instanceof CraftingMenu ? "crafting_table" : "inventory";
            end = craft.getGridWidth() * craft.getGridHeight();
        } else if (menu instanceof FurnaceMenu furnace) {
            kind = "furnace";
            lit = furnace.isLit();
            end = 2;
        } else if (menu instanceof ChestMenu chest) {
            kind = "chest";
            end = chest.getRowCount() * 9 - 1;
        }
        for (int slot = 0; slot <= end; slot++) {
            var item = menu.getSlot(slot).getItem();
            if (!item.isEmpty()) {
                items.add(stack(slot, item));
            }
        }
        var cursor = menu.getCarried();
        return new Observation.Menu(kind, items, cursor.isEmpty() ? null : stack(-1, cursor), lit);
    }

    private static Observation.Stack stack(int slot, ItemStack stack) {
        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int durability = stack.isDamageableItem() ? stack.getMaxDamage() - stack.getDamageValue() : 0;
        return new Observation.Stack(slot, item, stack.getCount(), durability, stack.getMaxStackSize());
    }
}
