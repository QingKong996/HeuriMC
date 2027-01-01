package dev.heurimc.simulation;

import carpet.patches.EntityPlayerMPFake;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.heurimc.core.Controls;
import dev.heurimc.core.Observation;
import dev.heurimc.core.Policy;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;

final class Episode implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(Episode.class);
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();

    private static final class TraceStream extends GZIPOutputStream {
        TraceStream(OutputStream output) throws IOException {
            super(output, 65536);
            def.setLevel(3);
        }
    }

    private final Simulation.Settings settings;
    private final Policy policy;
    private final BufferedWriter trace;
    private final List<Transition> transitions = new ArrayList<>();
    private EntityPlayerMPFake player;
    private PlayerAdapter adapter;
    private Observation current;
    private int ticks;
    private int initialPlayerTick;
    private int previousPlayerTick;
    private int initialDeaths;
    private int initialDragons;
    private int dragonKillTick;
    private boolean startedWithCredits;
    private long startNanos;
    private double horizontalDistance;
    private Summary summary;

    Episode(Simulation.Settings settings, Policy policy) throws IOException {
        this.settings = settings;
        this.policy = policy;
        if (settings.ticks() >= 20000) {
            var file = Files.newOutputStream(Path.of("trace.jsonl.gz"), StandardOpenOption.CREATE_NEW);
            var compressed = new TraceStream(file);
            trace = new BufferedWriter(new OutputStreamWriter(compressed, StandardCharsets.UTF_8));
        } else {
            trace = Files.newBufferedWriter(Path.of("trace.jsonl"), StandardOpenOption.CREATE_NEW);
        }
    }

    void start(EntityPlayerMPFake player, ServerTickRateManager clock) {
        this.player = player;
        adapter = new PlayerAdapter(player, settings);
        initialPlayerTick = player.tickCount;
        previousPlayerTick = initialPlayerTick;
        initialDeaths = player.getStats().getValue(Stats.CUSTOM, Stats.DEATHS);
        initialDragons = player.getStats().getValue(Stats.ENTITY_KILLED, EntityTypes.ENDER_DRAGON);
        startedWithCredits = player.seenCredits;
        if (settings.mode().equals("sprint")) {
            clock.requestGameToSprint(settings.ticks());
        }
        LOG.info("Starting {} for {} ticks in {} mode", policy.getClass().getSimpleName(), settings.ticks(), settings.mode());
    }

    void beforeTick() {
        if (ticks == 0) {
            startNanos = System.nanoTime();
        }
        current = adapter.observe(ticks);
        Controls controls = policy.decide(current);
        adapter.apply(current, controls);
        try {
            JSON.toJson(new Frame(current, controls), trace);
            trace.newLine();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    boolean afterTick() {
        ticks++;
        var dimension = player.level().dimension().identifier().toString();
        int advanced = player.tickCount - previousPlayerTick;
        previousPlayerTick = player.tickCount;
        boolean changed = !current.dimension().equals(dimension);
        if (advanced != 1 && !(changed && advanced == 2)) {
            throw new IllegalStateException("Unexpected player tick count " + advanced + " at tick " + ticks);
        }
        if (changed) {
            transitions.add(new Transition(ticks, current.dimension(), dimension, advanced));
        } else {
            horizontalDistance += Math.hypot(player.getX() - current.x(), player.getZ() - current.z());
        }
        boolean died = player.isDeadOrDying() || player.getStats().getValue(Stats.CUSTOM, Stats.DEATHS) > initialDeaths;
        if (dragonKillTick == 0 && current.dimension().equals("minecraft:the_end")
                && player.getStats().getValue(Stats.ENTITY_KILLED, EntityTypes.ENDER_DRAGON) > initialDragons) {
            dragonKillTick = ticks;
            LOG.info("HeuriMC defeated the dragon at tick {}", ticks);
        }
        boolean won = !died && !startedWithCredits && player.wonGame && player.seenCredits
                && dragonKillTick > 0 && current.dimension().equals("minecraft:the_end");
        if (!died && !won && !player.isAlive()) {
            throw new IllegalStateException("Lost simulated player at tick " + ticks);
        }
        if (!died && !won && ticks < settings.ticks()) {
            return false;
        }
        double seconds = (System.nanoTime() - startNanos) / 1e9;
        double tps = ticks / seconds;
        String status = died ? "died" : won ? "won" : "tick_limit";
        var version = FabricLoader.getInstance().getModContainer("heurimc_simulation").orElseThrow()
                .getMetadata().getVersion().getFriendlyString();
        summary = new Summary(version, SharedConstants.getCurrentVersion().name(), policy.getClass().getSimpleName(),
                settings, status, ticks, player.tickCount - initialPlayerTick, seconds, tps, tps / 20.0,
                horizontalDistance, List.copyOf(transitions), dragonKillTick, won, died ? null : won ? current : adapter.observe(ticks));
        return true;
    }

    void publish() throws IOException {
        if (summary == null) {
            throw new IllegalStateException("Simulation ended before recording an outcome");
        }
        int extra = transitions.stream().mapToInt(transition -> transition.playerTicks() - 1).sum();
        if (summary.playerTicks() != summary.ticks() + extra) {
            throw new IllegalStateException("Player advanced " + summary.playerTicks() + " times in " + ticks + " ticks");
        }
        trace.flush();
        var pending = Path.of("summary.json.tmp");
        Files.writeString(pending, JSON.toJson(summary), StandardOpenOption.CREATE_NEW);
        Files.move(pending, Path.of("summary.json"), StandardCopyOption.ATOMIC_MOVE);
        LOG.info("HeuriMC {}: {} ticks, {} TPS, {}x", summary.status(), ticks,
                Math.round(summary.tps()), Math.round(summary.speedup() * 100) / 100.0);
    }

    @Override
    public void close() throws IOException {
        trace.close();
    }

    private record Frame(Observation observation, Controls controls) {}

    private record Transition(int tick, String from, String to, int playerTicks) {}

    private record Summary(String version, String minecraft, String policy, Simulation.Settings settings,
                           String status, int ticks, int playerTicks, double seconds, double tps, double speedup,
                           double horizontalDistance, List<Transition> transitions, int dragonKillTick,
                           boolean credits, Observation last) {}
}
