package dev.heurimc.core;

import dev.heurimc.core.Observation.BlockFace;

import java.util.HashSet;
import java.util.Set;

final class SpikeRim {
    private static final int TOP = 102;
    private static final int RADIUS = 5;
    private final Set<Pos> candidates = new HashSet<>();
    private Pos center;

    void observe(BlockFace face) {
        if (center != null || face.y() != TOP || !"minecraft:obsidian".equals(face.block())) {
            return;
        }
        Pos block = Pos.of(face);
        Pos outside = Pos.adjacent(face);
        if (outside.y() != TOP) {
            return;
        }
        // Each visible side constrains the circular rim: the block is inside, its exposed neighbour outside.
        if (candidates.isEmpty()) {
            for (int x = -RADIUS; x <= RADIUS; x++) {
                for (int z = -RADIUS; z <= RADIUS; z++) {
                    candidates.add(block.offset(x, 0, z));
                }
            }
        }
        candidates.removeIf(pos -> !inside(pos, block) || inside(pos, outside));
        if (candidates.size() == 1) {
            center = candidates.iterator().next();
        }
    }

    private static boolean inside(Pos pos, Pos block) {
        int x = pos.x() - block.x();
        int z = pos.z() - block.z();
        return x * x + z * z <= RADIUS * RADIUS + 1;
    }

    Pos center() {
        return center;
    }
}
