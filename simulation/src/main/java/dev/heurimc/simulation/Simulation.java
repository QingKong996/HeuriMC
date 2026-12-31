package dev.heurimc.simulation;

import dev.heurimc.core.SurvivalPolicy;
import net.fabricmc.loader.impl.game.minecraft.Hooks;
import net.minecraft.SharedConstants;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.Util;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import net.minecraft.world.level.storage.PrimaryLevelData;

import java.nio.file.Path;

public final class Simulation implements Runnable {
    @Override
    public void run() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Hooks.startServer(null, null);
        Bootstrap.validate();

        var settings = new Settings(Integer.getInteger("heurimc.ticks"), System.getProperty("heurimc.mode"),
                Integer.getInteger("heurimc.fov"), Integer.getInteger("heurimc.width"), Integer.getInteger("heurimc.height"));
        try (var storage = LevelStorageSource.createDefault(Path.of(".")).validateAndCreateAccess("world");
             var episode = new Episode(settings, Boolean.getBoolean("heurimc.probe")
                     ? new MovementProbe() : new SurvivalPolicy())) {
            var packs = ServerPacksSource.createPackRepository(storage);
            WorldStem world = loadWorld(storage, packs);
            var server = MinecraftServer.spin(thread -> new SimulationServer(thread, storage, packs, world, episode));
            server.getRunningThread().join();
            episode.publish();
        } catch (Exception e) {
            throw new IllegalStateException("Simulation failed", e);
        } finally {
            Util.shutdownExecutors();
        }
    }

    record Settings(int ticks, String mode, int fov, int width, int height) {
        double aspectRatio() {
            return (double) width / height;
        }
    }

    private static WorldStem loadWorld(LevelStorageAccess storage, PackRepository packs) throws Exception {
        var saved = storage.hasWorldData() ? storage.getUnfixedDataTagWithFallback() : null;
        var packConfig = saved == null
                ? new WorldLoader.PackConfig(packs, WorldDataConfiguration.DEFAULT, false, true)
                : LevelStorageSource.getPackConfig(saved, packs, false);
        var init = new WorldLoader.InitConfig(packConfig, Commands.CommandSelection.INTEGRATED,
                LevelBasedPermissionSet.GAMEMASTER);
        WorldLoader.WorldDataSupplier<LevelDataAndDimensions.WorldDataAndGenSettings> source = context -> {
            var dimensions = context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM);
            LevelDataAndDimensions level;
            if (saved == null) {
                var settings = new LevelSettings("HeuriMC", GameType.SURVIVAL,
                        new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
                        false, context.dataConfiguration());
                var generation = new WorldGenSettings(WorldOptions.defaultWithRandomSeed(),
                        WorldPresets.createNormalWorldDimensions(context.datapackWorldRegistries()));
                var complete = generation.dimensions().bake(dimensions);
                var data = new PrimaryLevelData(settings, complete.specialWorldProperty(), complete.lifecycle());
                level = LevelDataAndDimensions.create(data, generation, complete);
            } else {
                level = LevelStorageSource.getLevelDataAndDimensions(storage, saved, context.dataConfiguration(),
                        dimensions, context.datapackWorldRegistries());
            }
            return new WorldLoader.DataLoadOutput<>(level.worldDataAndGenSettings(),
                    level.dimensions().dimensionsRegistryAccess());
        };
        return Util.blockUntilDone(executor -> WorldLoader.load(init, source, WorldStem::new,
                Util.backgroundExecutor(), executor)).get();
    }
}
