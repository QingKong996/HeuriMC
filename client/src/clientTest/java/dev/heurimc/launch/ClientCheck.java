package dev.heurimc.launch;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.knot.Knot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

public final class ClientCheck {
    private static final Logger LOG = LoggerFactory.getLogger(ClientCheck.class);

    public static void main(String[] args) throws ReflectiveOperationException {
        var classes = new Knot(EnvType.CLIENT).init(new String[0]);
        var loader = FabricLoader.getInstance();
        var mod = loader.getModContainer("heurimc").orElseThrow();
        if (loader.getEnvironmentType() != EnvType.CLIENT || loader.isModLoaded("carpet")
                || loader.isModLoaded("heurimc_simulation")) {
            throw new AssertionError("Expected a standalone Fabric client environment");
        }
        var controller = classes.loadClass("dev.heurimc.client.Controller");
        var policy = classes.loadClass("dev.heurimc.core.SurvivalPolicy");
        if (!controller.getProtectionDomain().getCodeSource().getLocation()
                .equals(policy.getProtectionDomain().getCodeSource().getLocation())) {
            throw new AssertionError("The client jar must include the policy");
        }
        var client = classes.loadClass("net.minecraft.client.Minecraft");
        if (Arrays.stream(client.getDeclaredFields()).noneMatch(field -> field.getType() == controller)) {
            throw new AssertionError("Missing controller in the transformed Minecraft client");
        }
        var key = classes.loadClass("net.minecraft.client.KeyMapping");
        if (!classes.loadClass("dev.heurimc.client.mixin.KeyAccess").isAssignableFrom(key)) {
            throw new AssertionError("Key access mixin did not apply");
        }
        controller.getMethod("tick", client);
        policy.getConstructor().newInstance();
        LOG.info("Client checks passed for HeuriMC {}", mod.getMetadata().getVersion().getFriendlyString());
    }
}
