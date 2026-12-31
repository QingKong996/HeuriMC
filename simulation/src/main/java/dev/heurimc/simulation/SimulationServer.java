package dev.heurimc.simulation;

import carpet.patches.EntityPlayerMPFake;
import carpet.patches.FakeClientConnection;
import dev.heurimc.simulation.mixin.GameTestServices;
import net.minecraft.SystemReport;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.progress.LoggingLevelLoadListener;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.config.PrepareSpawnTask;
import net.minecraft.server.notifications.EmptyNotificationService;
import net.minecraft.server.notifications.NotificationManager;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;

import java.net.Proxy;
import java.util.Optional;
import java.util.function.BooleanSupplier;

final class SimulationServer extends MinecraftServer {
    private final LocalSampleLogger samples = new LocalSampleLogger(4);
    private final Episode episode;

    SimulationServer(Thread thread, LevelStorageAccess storage, PackRepository packs, WorldStem world,
                     Episode episode) {
        super(thread, storage, packs, world, Optional.empty(), Proxy.NO_PROXY, DataFixers.getDataFixer(),
                GameTestServices.localServices(), LoggingLevelLoadListener.forDedicatedServer(), false,
                new NotificationManager(), DEFAULT_MIN_REKEY_TIME_MS);
        this.episode = episode;
    }

    @Override
    protected boolean initServer() {
        var players = new PlayerList(this, registries(), playerDataStorage, new EmptyNotificationService()) {};
        players.setViewDistance(5);
        players.setSimulationDistance(5);
        setPlayerList(players);
        loadLevel();

        var profile = UUIDUtil.createOfflineProfile("HeuriMC");
        var spawn = new PrepareSpawnTask(this, new NameAndId(profile));
        spawn.start(packet -> {});
        managedBlock(spawn::tick);
        var player = spawn.spawnPlayer(new FakeClientConnection(PacketFlow.SERVERBOUND),
                CommonListenerCookie.createInitial(profile, false));
        spawn.close();
        if (!(player instanceof EntityPlayerMPFake bot) || player.gameMode() != GameType.SURVIVAL) {
            throw new IllegalStateException("A survival Carpet player is required");
        }
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        episode.start(bot, tickRateManager());
        return true;
    }

    @Override
    protected void tickServer(BooleanSupplier hasTimeLeft) {
        episode.beforeTick();
        super.tickServer(hasTimeLeft);
        if (episode.afterTick()) {
            halt(false);
        }
    }

    @Override
    public int getMaxPlayers() {
        return 1;
    }

    @Override
    public boolean isSingleplayerOwner(NameAndId player) {
        return false;
    }

    @Override
    public boolean isDedicatedServer() {
        return false;
    }

    @Override
    public boolean isPublished() {
        return false;
    }

    @Override
    public boolean useNativeTransport() {
        return false;
    }

    @Override
    public LevelBasedPermissionSet operatorUserPermissions() {
        return LevelBasedPermissionSet.forLevel(PermissionLevel.ALL);
    }

    @Override
    public PermissionSet getFunctionCompilationPermissions() {
        return LevelBasedPermissionSet.GAMEMASTER;
    }

    @Override
    public boolean shouldRconBroadcast() {
        return false;
    }

    @Override
    public boolean shouldInformAdmins() {
        return false;
    }

    @Override
    public int getRateLimitPacketsPerSecond() {
        return 0;
    }

    @Override
    public int getCommandSpamThresholdSeconds() {
        return 0;
    }

    @Override
    public int getChatSpamThresholdSeconds() {
        return 0;
    }

    @Override
    public SystemReport fillServerSystemReport(SystemReport report) {
        return report;
    }

    @Override
    protected SampleLogger getTickTimeLogger() {
        return samples;
    }

    @Override
    public boolean isTickTimeLoggingEnabled() {
        return false;
    }
}
