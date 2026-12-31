package dev.heurimc.game;

import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.View;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

public final class Vision {
    private static final int COLUMNS = 33;
    private static final int ROWS = 19;
    private static final double RANGE = 24;

    public static View capture(Player player, double verticalFov, double aspectRatio) {
        double halfHeight = Math.tan(Math.toRadians(verticalFov / 2));
        double halfWidth = halfHeight * aspectRatio;
        double horizontalFov = 2 * Math.toDegrees(Math.atan(halfWidth));
        var level = player.level();
        Vec3 eye = player.getEyePosition();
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

        for (int row = -ROWS / 2; row <= ROWS / 2; row++) {
            Vec3 line = forward.add(up.scale(row * 2 * halfHeight / ROWS));
            for (int col = -COLUMNS / 2; col <= COLUMNS / 2; col++) {
                Vec3 direction = line.add(right.scale(col * 2 * halfWidth / COLUMNS)).normalize();
                Vec3 end = eye.add(direction.scale(RANGE));
                var block = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                        ClipContext.Fluid.ANY, player));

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
