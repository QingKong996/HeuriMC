package dev.heurimc.game;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.View;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

public final class Vision {
    private static final double RANGE = 24;

    private static final class SubmergedRay extends ClipContext {
        SubmergedRay(Vec3 eye, Vec3 end, Player player) {
            super(eye, end, Block.OUTLINE, Fluid.ANY, player);
        }

        @Override
        public VoxelShape getFluidShape(FluidState state, BlockGetter level, BlockPos pos) {
            return state.getType().getFogType() == FogType.WATER ? Shapes.empty() : super.getFluidShape(state, level, pos);
        }
    }

    public static View capture(Player player, double verticalFov, double aspectRatio) {
        return capture(player, verticalFov, aspectRatio, false);
    }

    static View capture(Player player, double verticalFov, double aspectRatio, boolean close) {
        int columns = close ? 17 : 33;
        int rows = close ? 11 : 19;
        double halfHeight = Math.tan(Math.toRadians(verticalFov / 2));
        double halfWidth = halfHeight * aspectRatio;
        double horizontalFov = 2 * Math.toDegrees(Math.atan(halfWidth));
        var level = player.level();
        Vec3 eye = player.getEyePosition();
        var eyeBlock = BlockPos.containing(eye);
        var fluid = level.getFluidState(eyeBlock);
        boolean submerged = fluid.getType().getFogType() == FogType.WATER
                && eye.y < eyeBlock.getY() + fluid.getHeightForCamera(level, eyeBlock);
        double range = submerged ? 4 : RANGE;
        Vec3 forward = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        Vec3 right = Vec3.directionFromRotation(0, player.getYRot() + 90);
        Vec3 up = right.cross(forward);
        var blocks = new LinkedHashSet<BlockFace>();
        var entities = new LinkedHashMap<Entity, SeenEntity>();
        BlockFace crosshair = null;
        SeenEntity targeted = null;
        Predicate<Entity> visible = entity -> (entity instanceof LivingEntity || entity instanceof ItemEntity
                || entity instanceof Projectile || entity instanceof EndCrystal)
                && !entity.isSpectator() && !entity.isInvisibleTo(player);

        for (int row = -rows / 2; row <= rows / 2; row++) {
            Vec3 line = forward.add(up.scale(row * 2 * halfHeight / rows));
            for (int col = -columns / 2; col <= columns / 2; col++) {
                Vec3 direction = line.add(right.scale(col * 2 * halfWidth / columns)).normalize();
                Vec3 end = eye.add(direction.scale(range));
                var block = level.clip(submerged ? new SubmergedRay(eye, end, player)
                        : new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));

                Vec3 limit = block.getLocation();
                var hit = ProjectileUtil.getEntityHitResult(level, player, eye, limit,
                        new AABB(eye, limit), visible, 0.0F);
                if (hit != null) {
                    var entity = hit.getEntity();
                    boolean center = row == 0 && col == 0;
                    if (center || !entities.containsKey(entity)) {
                        var point = hit.getLocation();
                        String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
                        String item = entity instanceof ItemEntity drop
                                ? BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).toString() : null;
                        var seen = new SeenEntity(id, point.x, point.y, point.z, item);
                        entities.put(entity, seen);
                        if (center && eye.distanceTo(point) <= player.entityInteractionRange()) {
                            targeted = seen;
                        }
                    }
                    continue;
                }
                if (block.getType() != HitResult.Type.BLOCK) {
                    continue;
                }
                var pos = block.getBlockPos();
                var state = level.getBlockState(pos);
                if (state.getRenderShape() == RenderShape.INVISIBLE && !state.hasBlockEntity()
                        && state.getFluidState().isEmpty()) {
                    continue;
                }
                String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                var face = new BlockFace(pos.getX(), pos.getY(), pos.getZ(), id, block.getDirection().getName());
                blocks.add(face);
                if (row == 0 && col == 0 && eye.distanceTo(limit) <= player.blockInteractionRange()) {
                    crosshair = face;
                }
            }
        }
        return new View(verticalFov, horizontalFov, List.copyOf(blocks), List.copyOf(entities.values()), crosshair, targeted);
    }
}
