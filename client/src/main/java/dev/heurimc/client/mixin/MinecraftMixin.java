package dev.heurimc.client.mixin;

import dev.heurimc.client.Controller;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Unique
    private final Controller heurimc$controller = new Controller();

    @Inject(method = "tick", at = @At("HEAD"))
    private void heurimc$tick(CallbackInfo callback) {
        heurimc$controller.tick((Minecraft) (Object) this);
    }
}
