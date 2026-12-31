package dev.heurimc.simulation.mixin;

import carpet.patches.EntityPlayerMPFake;
import carpet.patches.FakeClientConnection;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "net.minecraft.server.network.config.PrepareSpawnTask$Ready")
abstract class SpawnPlayerMixin {
    @Redirect(method = "spawn", at = @At(value = "NEW", target = "net/minecraft/server/level/ServerPlayer"))
    private ServerPlayer createPlayer(MinecraftServer server, ServerLevel level, GameProfile profile,
                                      ClientInformation info, Connection connection, CommonListenerCookie cookie) {
        if (connection instanceof FakeClientConnection) {
            return EntityPlayerMPFake.respawnFake(server, level, profile, info);
        }
        return new ServerPlayer(server, level, profile, info);
    }
}
