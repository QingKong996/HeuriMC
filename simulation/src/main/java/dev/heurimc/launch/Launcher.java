package dev.heurimc.launch;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.knot.Knot;

public final class Launcher {
    public static void main(String[] args) {
        new Knot(EnvType.SERVER).init(new String[0]);
        var runners = FabricLoader.getInstance().getEntrypoints("heurimc:simulation", Runnable.class);
        if (runners.size() != 1) {
            throw new IllegalStateException("Expected exactly one simulation entrypoint");
        }
        runners.getFirst().run();
    }
}
