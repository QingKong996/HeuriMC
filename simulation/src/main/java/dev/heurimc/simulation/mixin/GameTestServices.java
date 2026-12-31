package dev.heurimc.simulation.mixin;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.Services;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameTestServer.class)
public interface GameTestServices {
    @Accessor("NO_SERVICES")
    static Services localServices() {
        throw new AssertionError();
    }
}
