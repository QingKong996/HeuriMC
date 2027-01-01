package dev.heurimc.simulation;

import carpet.patches.EntityPlayerMPFake;
import com.google.gson.Gson;
import dev.heurimc.core.Observation.View;
import dev.heurimc.game.Perception;
import dev.heurimc.game.Vision;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class VisionTest implements ModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger(VisionTest.class);
    private static final double WIDE = 16.0 / 9;
    private final List<String> passed = new ArrayList<>();
    private EntityPlayerMPFake player;
    private BlockPos origin;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            player = (EntityPlayerMPFake) server.getPlayerList().getPlayers().getFirst();
            origin = new BlockPos(player.getBlockX(), player.level().getMaxY() - 16, player.getBlockZ());
            put(0, -2, 0, Blocks.STONE);
            player.snapTo(origin.getX() + 0.5, origin.getY() - 1, origin.getZ() + 0.5, 0, 0);
            projection();
            occlusion();
            endTargets();
            camera();
            player.setSprinting(false);
            put(0, -2, 1, Blocks.STONE);
            put(0, -2, 2, Blocks.STONE);
            wall(Blocks.STONE);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_SWORD));
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            if (server.getTickCount() == 12) {
                strike();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() == 16) {
                check("Attack input hits a visible mob", player.getMainHandItem().getDamageValue() > 0);
                publish();
            }
            if (server.getTickCount() == 40) {
                player.hurtServer(player.level(), player.damageSources().fellOutOfWorld(), 1000);
            }
        });
    }

    private void strike() {
        var cow = EntityTypes.COW.create(player.level(), EntitySpawnReason.COMMAND);
        cow.setNoAi(true);
        cow.snapTo(origin.getX() + 0.5, origin.getY() - 1, origin.getZ() + 2.5, 0, 0);
        player.level().addFreshEntity(cow);
        player.snapTo(origin.getX() + 0.5, origin.getY() - 1, origin.getZ() + 0.5, 0, 24);
        var adapter = new PlayerAdapter(player, new Simulation.Settings(1, "sprint", 70, 1920, 1080));
        var state = adapter.observe(12);
        check("Visible mob can be targeted", state.view().targeted() != null
                && state.view().targeted().type().equals("minecraft:cow"));
        adapter.apply(state, state.still().mine());
    }

    private void projection() {
        put(0, 0, 6, Blocks.GOLD_BLOCK);
        put(0, 0, -3, Blocks.EMERALD_BLOCK);
        put(6, 0, 6, Blocks.DIAMOND_BLOCK);
        put(0, 6, 6, Blocks.IRON_BLOCK);
        var front = Vision.capture(player, 70, WIDE);
        check("Front target visible", sees(front, 0, 0, 6));
        check("Rear target hidden", !sees(front, 0, 0, -3));
        check("Distant target outside reach", front.crosshair() == null);
        check("Horizontal FOV at 16:9", Math.abs(front.horizontalFov() - 102.44786) < 0.001);
        check("Wide frame includes side target", sees(front, 6, 0, 6));
        check("Square frame excludes side target", !sees(Vision.capture(player, 70, 1), 6, 0, 6));
        check("Narrow FOV excludes side target", !sees(Vision.capture(player, 30, WIDE), 6, 0, 6));
        check("Upper target outside 70 degrees", !sees(front, 0, 6, 6));
        check("Upper target within 110 degrees", sees(Vision.capture(player, 110, WIDE), 0, 6, 6));
        player.setXRot(-45);
        check("Pitch reveals upper target", sees(Vision.capture(player, 30, WIDE), 0, 6, 6));
        player.setXRot(0);
        player.setYRot(180);
        var rear = Vision.capture(player, 70, WIDE);
        check("Turning reveals rear target", sees(rear, 0, 0, -3) && !sees(rear, 0, 0, 6));
        check("Crosshair reports reachable face", rear.crosshair() != null
                && rear.crosshair().block().equals("minecraft:emerald_block")
                && rear.crosshair().face().equals("south"));
        player.setYRot(0);
    }

    private void occlusion() {
        var stand = new ArmorStand(player.level(), player.getX(), player.getY(), player.getZ() + 5);
        if (!player.level().addFreshEntity(stand)) {
            throw new IllegalStateException("Could not create test target");
        }
        var visible = Vision.capture(player, 70, WIDE);
        check("Unobstructed entity visible", seesStand(visible));
        check("Distant entity outside attack reach", visible.targeted() == null);
        wall(Blocks.STONE);
        var blocked = Vision.capture(player, 70, WIDE);
        check("Wall hides block", !sees(blocked, 0, 0, 6));
        check("Wall hides entity", !seesStand(blocked));
        check("Wall prevents targeting", blocked.targeted() == null);
        check("Wall is first hit", blocked.crosshair() != null
                && blocked.crosshair().block().equals("minecraft:stone")
                && blocked.crosshair().face().equals("north"));
        wall(Blocks.AIR);
        check("Removing wall reveals entity", seesStand(Vision.capture(player, 70, WIDE)));
        stand.snapTo(player.getX(), player.getY(), player.getZ() + 2, 0, 0);
        var close = Vision.capture(player, 70, WIDE);
        check("Reachable entity on crosshair", close.targeted() != null
                && close.targeted().type().equals("minecraft:armor_stand") && close.crosshair() == null);
        stand.setInvisible(true);
        var clear = Vision.capture(player, 70, WIDE);
        check("Invisible entity hidden", !seesStand(clear));
        check("Removing wall reveals block", sees(clear, 0, 0, 6));
        stand.discard();
        put(0, 0, 6, Blocks.AIR);
        put(0, 0, 25, Blocks.GOLD_BLOCK);
        check("Normal view is limited to 24 blocks", !sees(Vision.capture(player, 70, WIDE), 0, 0, 25));
        var survey = new Perception();
        player.setYRot(90);
        survey.observe(player, 0, 70, WIDE);
        player.setYRot(0);
        var horizon = survey.observe(player, 1, 70, WIDE).view();
        check("Surface sweep can spot a distant target", sees(horizon, 0, 0, 25));
        check("Surface sweep preserves interaction reach", horizon.crosshair() == null);
        wall(Blocks.STONE);
        player.setYRot(90);
        survey.observe(player, 2, 70, WIDE);
        player.setYRot(0);
        check("Wall blocks the distant target during a sweep", !sees(survey.observe(player, 3, 70, WIDE).view(), 0, 0, 25));
        wall(Blocks.AIR);
        put(0, 0, 25, Blocks.AIR);
        put(0, 0, 49, Blocks.GOLD_BLOCK);
        player.setYRot(90);
        survey.observe(player, 4, 70, WIDE);
        player.setYRot(0);
        check("Surface sweep is limited to 48 blocks", !sees(survey.observe(player, 5, 70, WIDE).view(), 0, 0, 49));
        put(0, 0, 49, Blocks.AIR);
    }

    private void endTargets() {
        var framePos = origin.offset(0, -1, 2);
        var emptyFrame = Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, false);
        var filledFrame = Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, true);
        player.level().setBlock(framePos, emptyFrame, Block.UPDATE_NONE);
        player.setXRot(32);
        var topEmpty = Vision.capture(player, 70, WIDE);
        check("Portal frame top reports empty eye", topEmpty.blocks().stream().anyMatch(face ->
                face.x() == framePos.getX() && face.y() == framePos.getY() && face.z() == framePos.getZ()
                        && face.face().equals("up") && Boolean.FALSE.equals(face.eye())));
        player.level().setBlock(framePos, filledFrame, Block.UPDATE_NONE);
        var topFilled = Vision.capture(player, 70, WIDE);
        check("Portal frame top reports filled eye", topFilled.blocks().stream().anyMatch(face ->
                face.x() == framePos.getX() && face.y() == framePos.getY() && face.z() == framePos.getZ()
                        && face.face().equals("up") && Boolean.TRUE.equals(face.eye())));
        var sidePos = origin.offset(0, 0, 2);
        player.level().setBlock(framePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
        player.level().setBlock(sidePos, filledFrame, Block.UPDATE_NONE);
        player.setXRot(0);
        var sideFilled = Vision.capture(player, 70, WIDE);
        check("Portal frame side hides eye state", sideFilled.blocks().stream().anyMatch(face ->
                face.x() == sidePos.getX() && face.y() == sidePos.getY() && face.z() == sidePos.getZ()
                        && !face.face().equals("up") && face.eye() == null));
        player.level().setBlock(sidePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_EYE));
        var eye = new EyeOfEnder(player.level(), player.getX(), player.getEyeY(), player.getZ() + 6);
        if (!player.level().addFreshEntity(eye)) {
            throw new IllegalStateException("Could not create eye of ender");
        }
        check("Unobstructed thrown eye visible", seesEntity(Vision.capture(player, 70, WIDE), "minecraft:eye_of_ender"));
        wall(Blocks.STONE);
        check("Wall occludes thrown eye", !seesEntity(Vision.capture(player, 70, WIDE), "minecraft:eye_of_ender"));
        wall(Blocks.AIR);
        eye.discard();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        var crystal = new EndCrystal(player.level(), player.getX(), player.getY(), player.getZ() + 6);
        if (!player.level().addFreshEntity(crystal)) {
            throw new IllegalStateException("Could not create end crystal");
        }
        check("Unobstructed end crystal visible", seesEntity(Vision.capture(player, 70, WIDE), "minecraft:end_crystal"));
        wall(Blocks.STONE);
        check("Wall occludes end crystal", !seesEntity(Vision.capture(player, 70, WIDE), "minecraft:end_crystal"));
        wall(Blocks.AIR);
        crystal.discard();

        var dragon = EntityTypes.ENDER_DRAGON.create(player.level(), EntitySpawnReason.COMMAND);
        dragon.setNoAi(true);
        dragon.snapTo(player.getX(), player.getY() - 1, player.getZ() + 8, 180, 0);
        if (!player.level().addFreshEntity(dragon)) {
            throw new IllegalStateException("Could not create ender dragon");
        }
        dragon.head.snapTo(player.getX(), player.getEyeY(), player.getZ() + 6, 0, 0);
        var dragonView = Vision.capture(player, 70, WIDE);
        check("Unobstructed dragon part visible", seesEntity(dragonView, "minecraft:ender_dragon"));
        check("Visible dragon head identified", dragonView.entities().stream()
                .anyMatch(entity -> "head".equals(entity.part()) && "minecraft:ender_dragon".equals(entity.type())));
        wall(Blocks.STONE);
        var obscured = Vision.capture(player, 70, WIDE);
        check("Wall occludes dragon part", !seesEntity(obscured, "minecraft:ender_dragon"));
        check("Wall hides dragon head", obscured.entities().stream().noneMatch(entity -> entity.part() != null));
        wall(Blocks.AIR);
        dragon.discard();
    }

    private void camera() {
        var adapter = new PlayerAdapter(player, new Simulation.Settings(1, "sprint", 70, 1920, 1080));
        check("Base camera FOV", Math.abs(adapter.observe(0).view().verticalFov() - 70) < 0.001);
        put(0, 0, 0, Blocks.WATER);
        check("Submerged camera FOV", Math.abs(adapter.observe(1).view().verticalFov() - 60) < 0.001);
        put(0, 0, 1, Blocks.WATER);
        put(0, 0, 2, Blocks.STONE);
        put(0, 0, 3, Blocks.IRON_ORE);
        var underwater = Vision.capture(player, 60, WIDE);
        check("Submerged camera sees nearby wall", sees(underwater, 0, 0, 2));
        check("Underwater wall occludes ore", !sees(underwater, 0, 0, 3));
        put(0, 0, 2, Blocks.LAVA);
        check("Lava occludes underwater targets", !sees(Vision.capture(player, 60, WIDE), 0, 0, 3));
        put(0, 0, 0, Blocks.AIR);
        check("Water surface blocks dry camera", !sees(Vision.capture(player, 70, WIDE), 0, 0, 3));
        put(0, 0, 1, Blocks.AIR);
        put(0, 0, 2, Blocks.AIR);
        put(0, 0, 3, Blocks.AIR);
        player.setSprinting(true);
        double sprint = adapter.observe(2).view().verticalFov();
        check("Sprint smoothly widens FOV", sprint > 70 && adapter.observe(3).view().verticalFov() > sprint);
    }

    private void wall(Block material) {
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                put(x, y, 3, material);
            }
        }
    }

    private void put(int x, int y, int z, Block block) {
        player.level().setBlock(origin.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_NONE);
    }

    private boolean sees(View view, int x, int y, int z) {
        var pos = origin.offset(x, y, z);
        return view.blocks().stream().anyMatch(face ->
                face.x() == pos.getX() && face.y() == pos.getY() && face.z() == pos.getZ());
    }

    private static boolean seesStand(View view) {
        return seesEntity(view, "minecraft:armor_stand");
    }

    private static boolean seesEntity(View view, String type) {
        return view.entities().stream().anyMatch(entity -> entity.type().equals(type));
    }

    private void check(String name, boolean condition) {
        if (!condition) {
            throw new AssertionError(name);
        }
        passed.add(name);
    }

    private void publish() {
        var version = FabricLoader.getInstance().getModContainer("heurimc_simulation").orElseThrow()
                .getMetadata().getVersion().getFriendlyString();
        var report = Map.of("version", version, "minecraft", SharedConstants.getCurrentVersion().name(),
                "checks", passed);
        try {
            Files.writeString(Path.of("vision.json"), new Gson().toJson(report), StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        LOG.info("Passed {} vision checks", passed.size());
    }
}
