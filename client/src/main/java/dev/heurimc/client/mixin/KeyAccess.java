package dev.heurimc.client.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeyMapping.class)
public interface KeyAccess {
    @Accessor("isDown")
    void heurimc$held(boolean down);

    @Accessor("clickCount")
    void heurimc$clicks(int count);
}
