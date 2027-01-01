package dev.heurimc.game;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.View;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

public final class Vision {
    private static final double RANGE = 24;

    private static final class VisibleHits {
        private final List<Vec3> points = new ArrayList<>();
        private double sumX, sumY, sumZ;
        private Vec3 target;

        void add(Vec3 point, boolean targeted) {
            if (targeted) {
                target = point;
            }
            points.add(point);
            sumX += point.x;
            sumY += point.y;
            sumZ += point.z;
        }

        Vec3 representative() {
            if (target != null) {
                return target;
            }
            if (points.size() == 1) {
                return points.getFirst();
            }
            // A centroid can lie behind cover. Return an actual first hit closest to it.
            int n = points.size();
            Vec3 middle = new Vec3(sumX / n, sumY / n, sumZ / n);
            Vec3 best = points.getFirst();
            double distance = best.distanceToSqr(middle);
            for (var point : points) {
                double d = point.distanceToSqr(middle);
                if (d < distance) {
                    best = point;
                    distance = d;
                }
            }
            return best;
        }
    }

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
        return capture(player, verticalFov, aspectRatio, false, false);
    }

    static View capture(Player player, double verticalFov, double aspectRatio, boolean close, boolean scanning) {
        boolean inEnd = player.level().dimension() == Level.END;
        boolean trackEye = player.getMainHandItem().is(Items.ENDER_EYE) && player.getXRot() < 12;
        boolean surface = scanning && player.level().dimension() == Level.OVERWORLD
                && player.getY() >= 56 && Math.abs(player.getXRot()) < 20;
        boolean detailed = trackEye || inEnd && player.getXRot() < 0 || surface;
        int columns = detailed ? 57 : close ? 17 : 33;
        int rows = detailed ? 33 : close ? 11 : 19;
        double halfHeight = Math.tan(Math.toRadians(verticalFov / 2));
        double halfWidth = halfHeight * aspectRatio;
        double horizontalFov = 2 * Math.toDegrees(Math.atan(halfWidth));
        var level = player.level();
        Vec3 eye = player.getEyePosition();
        var eyeBlock = BlockPos.containing(eye);
        var fluid = level.getFluidState(eyeBlock);
        boolean submerged = fluid.getType().getFogType() == FogType.WATER
                && eye.y < eyeBlock.getY() + fluid.getHeightForCamera(level, eyeBlock);
        boolean survey = surface || level.dimension() == Level.NETHER && !close && Math.abs(player.getXRot()) < 20;
        double range = submerged ? 4 : inEnd ? 64 : survey ? 48 : RANGE;
        Vec3 forward = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        Vec3 right = Vec3.directionFromRotation(0, player.getYRot() + 90);
        Vec3 up = right.cross(forward);
        var blocks = new LinkedHashSet<BlockFace>();
        var samples = new LinkedHashMap<Entity, VisibleHits>();
        BlockFace crosshair = null;
        SeenEntity targeted = null;
        Predicate<Entity> visible = entity -> (entity instanceof LivingEntity && !(entity instanceof EnderDragon)
                || entity instanceof ItemEntity || entity instanceof EyeOfEnder || entity instanceof Projectile
                || entity instanceof EndCrystal || entity instanceof EnderDragonPart || entity instanceof AreaEffectCloud)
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
                    var point = hit.getLocation();
                    boolean center = row == 0 && col == 0 && eye.distanceTo(point) <= player.entityInteractionRange();
                    samples.computeIfAbsent(hit.getEntity(), ignored -> new VisibleHits()).add(point, center);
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
                Boolean eyeInFrame = state.getBlock() instanceof EndPortalFrameBlock && block.getDirection() == Direction.UP
                        ? state.getValue(EndPortalFrameBlock.HAS_EYE) : null;
                var face = new BlockFace(pos.getX(), pos.getY(), pos.getZ(), id, block.getDirection().getName(), eyeInFrame);
                blocks.add(face);
                if (row == 0 && col == 0 && eye.distanceTo(limit) <= player.blockInteractionRange()) {
                    crosshair = face;
                }
            }
        }
        var entities = new ArrayList<SeenEntity>(samples.size());
        for (var entry : samples.entrySet()) {
            var entity = entry.getKey();
            var hits = entry.getValue();
            var point = hits.representative();
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
            String item = entity instanceof ItemEntity drop
                    ? BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).toString() : null;
            String part = entity instanceof EnderDragonPart dragonPart ? dragonPart.name : null;
            var seen = new SeenEntity(id, point.x, point.y, point.z, item, part);
            entities.add(seen);
            if (hits.target != null) {
                targeted = seen;
            }
        }
        return new View(verticalFov, horizontalFov, List.copyOf(blocks), entities, crosshair, targeted);
    }
}
