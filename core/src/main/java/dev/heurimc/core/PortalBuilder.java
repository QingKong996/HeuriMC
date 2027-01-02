package dev.heurimc.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PortalBuilder {
    private static final String OBSIDIAN = "minecraft:obsidian";
    private static final String FLINT = "minecraft:flint_and_steel";
    private static final String PORTAL = "minecraft:nether_portal";
    private static final int[] DIRECTIONS = {1, 0, -1, 0, 1};
    private static final Set<String> FLOOR = Set.of(
            "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
            "minecraft:stone", "minecraft:gravel", "minecraft:sand", "minecraft:clay",
            "minecraft:sandstone", "minecraft:red_sand", "minecraft:podzol",
            "minecraft:mycelium", "minecraft:moss_block", "minecraft:snow_block",
            "minecraft:granite", "minecraft:diorite", "minecraft:andesite", "minecraft:cobblestone",
            "minecraft:deepslate", "minecraft:cobbled_deepslate", "minecraft:tuff", "minecraft:stone_bricks",
            "minecraft:red_sandstone", "minecraft:mud", "minecraft:muddy_mangrove_roots",
            "minecraft:calcite", "minecraft:ice", "minecraft:packed_ice", "minecraft:blue_ice");

    private static final Set<String> NETHER_FLOOR = Set.of("minecraft:netherrack", "minecraft:blackstone",
            "minecraft:basalt", "minecraft:nether_bricks", "minecraft:crimson_nylium",
            "minecraft:warped_nylium", "minecraft:soul_soil");

    private record Part(Pos target, Pos support, boolean obsidian) {}

    private record Site(Pos stand, int dx, int dz) {
        Pos at(int across, int height, int depth) {
            return stand.offset(dx * depth - dz * across, height, dz * depth + dx * across);
        }

        boolean supported(Set<Pos> ground) {
            for (int x = -1; x <= 2; x++) {
                if (!ground.contains(at(x, 0, 2))) {
                    return false;
                }
            }
            return ground.contains(at(0, 0, 1));
        }

        Controls aim(Observation player, Part part) {
            Pos base = part.support();
            Pos target = part.target();
            return Pos.aim(player,
                    base.x() + 0.5 + (target.x() - base.x()) * 0.5 - dx * 0.34,
                    base.y() + 0.5 + (target.y() - base.y()) * 0.5,
                    base.z() + 0.5 + (target.z() - base.z()) * 0.5 - dz * 0.34);
        }
    }

    private final Navigator navigator = new Navigator();
    private final Explore explore = new Explore(false);
    private final Pillar scaffold = new Pillar();
    private final Pillar recovery = new Pillar();
    private final Map<Pos, Integer> ground = new HashMap<>();
    private final Map<Pos, Integer> avoid = new HashMap<>();
    private final List<Pos> space = new ArrayList<>();
    private final List<Part> frame = new ArrayList<>();
    private Site site;
    private int sweep;
    private int wanderUntil;
    private int deadline;
    private int firstBlockBy;
    private int index;
    private int probe;
    private int waitUntil;
    private int enterUntil;
    private int leaveUntil;
    private int climbFrom = Integer.MIN_VALUE;
    private int climbAt;
    private int placing;
    private int placeFails;
    private int lastCount;
    private boolean placedObsidian;
    private boolean climbingBack;
    private int lightAttempts;
    private int canopyTicks;
    private int platformAfter;
    private Site platform;
    private Passage crossing;
    private int stride;
    private int platformUntil;
    private final Pillar platformLift = new Pillar();
    // Build a continuous approach, walk both ends of the sill and return to the scaffold.
    private static final int[][] WALK = {{0, 1}, {0, 2}, {-1, 2}, {0, 2}, {1, 2},
            {2, 2}, {1, 2}, {0, 2}, {0, 1}, {0, 0}};

    boolean building() {
        return site != null || platform != null;
    }

    void inNether(int tick) {
        leaveUntil = tick + 24;
        enterUntil = tick + 230;
    }

    Controls step(Observation player) {
        if (platform != null) {
            return levelPlatform(player);
        }
        if (site == null) {
            return search(player);
        }
        if (player.tick() < leaveUntil) {
            var stand = site.stand();
            return stand.aim(player).move(stand.distance(player) > 0.45, false);
        }
        if (placedObsidian && player.onGround()) {
            climbingBack = player.y() < site.stand().y() - 0.5;
        }
        if (climbingBack) {
            enterUntil = 0;
            return recovery.climb(player);
        }
        if (player.tick() < enterUntil) {
            return enter(player);
        }
        if (player.tick() < waitUntil) {
            return player.still();
        }
        Pos stand = site.stand();
        if (!placedObsidian && player.tick() > firstBlockBy
                && (placing == 0 || !frame.get(index).obsidian() || player.count(OBSIDIAN) == lastCount)) {
            return abandon(player);
        }
        if (stand.distance(player) > 0.21 || player.inWater()) {
            if (placedObsidian && player.onGround() && !player.inWater() && stand.distance(player) < 1.8
                    && player.y() <= stand.y() + 0.5) {
                var hit = player.view().crosshair();
                if (hit != null && player.view().targeted() == null
                        && (stand.matches(hit) || stand.offset(0, 1, 0).matches(hit))
                        && !OBSIDIAN.equals(hit.block()) && !Mining.liquid(hit.block())
                        && !hit.block().equals("minecraft:bedrock")) {
                    return Mining.breakBlock(player);
                }
                if (player.horizontalCollision()) {
                    Pos blocker = null;
                    for (var face : player.view().blocks()) {
                        if ((stand.matches(face) || stand.offset(0, 1, 0).matches(face))
                                && !OBSIDIAN.equals(face.block()) && !Mining.liquid(face.block())
                                && !Mining.vegetation(face.block()) && !face.block().equals("minecraft:bedrock")) {
                            blocker = Pos.of(face);
                            if (stand.matches(face)) {
                                break;
                            }
                        }
                    }
                    if (blocker != null) {
                        return blocker.aim(player).sneaking();
                    }
                }
            }
            if (stand.distance(player) < 0.9 && player.onGround() && !player.inWater()
                    && player.y() <= stand.y() + 0.5 && !player.horizontalCollision()) {
                return stand.aim(player).move(true, false).sneaking();
            }
            return navigator.toward(player, stand.x() + 0.5, stand.z() + 0.5, 0.18);
        }
        if (probe < space.size()) {
            if (player.onGround() && Math.abs(stand.y() - player.y()) > 0.05) {
                return abandon(player);
            }
            return player.onGround() ? inspect(player) : player.still();
        }
        if (index == frame.size()) {
            return finish(player);
        }
        var part = frame.get(index);
        int desired = Math.max(stand.y(), part.target().y() - 1);
        if (player.onGround()) {
            int y = (int) Math.floor(player.y());
            if (y != climbFrom) {
                climbFrom = y;
                climbAt = player.tick();
            }
        }
        if (climbFrom < desired) {
            if (climbAt > 0 && player.tick() - climbAt > 180 && !placedObsidian) {
                return abandon(player);
            }
            var stack = player.find(Mining::filler);
            return stack != null ? scaffold.rise(player, stack) : scaffold.climb(player);
        }
        if (!player.onGround()) {
            return player.still();
        }
        return place(player, part);
    }

    private Controls search(Observation player) {
        int now = player.tick();
        boolean nether = player.dimension().equals("minecraft:the_nether");
        if (platformAfter == 0) {
            platformAfter = now + 1300;
        }
        if (!nether && now >= platformAfter && player.onGround() && !player.inWater() && !player.burning()
                && player.count(Mining::filler) >= 26 && player.y() < 307
                && Math.abs(player.y() - Pos.feet(player).y()) < 0.05) {
            int direction = Math.floorMod(Math.round(player.yaw() / 90) + 1, 4);
            platform = new Site(Pos.feet(player).offset(0, 6, 0),
                    DIRECTIONS[direction], DIRECTIONS[direction + 1]);
            platformUntil = now + 2000;
            stride = 0;
            crossing = null;
            return levelPlatform(player);
        }
        if (player.inWater() || now < wanderUntil || !player.onGround()) {
            return nether ? null : explore.step(player);
        }
        Pos below = Pos.feet(player).offset(0, -1, 0);
        boolean onLeaves = false;
        for (var face : player.view().blocks()) {
            if (below.matches(face) && face.block().endsWith("_leaves")) {
                onLeaves = true;
                break;
            }
        }
        if (onLeaves) {
            if (++canopyTicks > 18) {
                var down = Controls.look(player.yaw(), 90);
                if (!Mining.aligned(player, down)) {
                    return down;
                }
                var hit = player.view().crosshair();
                if (hit != null && hit.block().endsWith("_leaves")) {
                    return down.mine();
                }
            }
        } else {
            canopyTicks = 0;
        }
        ground.values().removeIf(tick -> tick < now - 70);
        avoid.values().removeIf(until -> until <= now);
        for (var face : player.view().blocks()) {
            String block = face.block();
            boolean carpet = block.equals("minecraft:snow") || block.equals("minecraft:leaf_litter")
                    || block.equals("minecraft:moss_carpet") || block.equals("minecraft:pink_petals")
                    || block.equals("minecraft:wildflowers");
            Pos above = carpet ? Pos.of(face) : Pos.of(face).offset(0, 1, 0);
            boolean groundBlock = carpet || FLOOR.contains(block) || nether && NETHER_FLOOR.contains(block)
                    || block.endsWith("_planks") || block.endsWith("terracotta");
            if (face.face().equals("up") && groundBlock) {
                ground.put(above, now);
            } else if (!groundBlock) {
                ground.remove(above);
            }
        }
        double best = nether ? 2.8 : 6.5;
        int level = Pos.feet(player).y();
        for (Pos stand : ground.keySet()) {
            double distance = stand.distance(player);
            if (stand.y() != level || distance >= best || avoid.containsKey(stand)) {
                continue;
            }
            for (int i = 0; i < 4; i++) {
                Site candidate = new Site(stand, DIRECTIONS[i], DIRECTIONS[i + 1]);
                if (candidate.supported(ground.keySet())) {
                    site = candidate;
                    best = distance;
                    break;
                }
            }
        }
        if (site != null) {
            return begin(player);
        }
        if (++sweep >= 8) {
            sweep = 0;
            wanderUntil = now + 75;
            navigator.reset();
            if (nether && level < 120 && Math.abs(player.y() - level) < 0.05
                    && Mining.pickUses(player) >= 60 && player.count(Mining::filler) >= 16
                    && !player.burning() && !player.inLava()) {
                // Walk the sill first to check every support before committing obsidian in a tunnel.
                int direction = Math.floorMod(Math.round(player.yaw() / 90) + 1, 4);
                platform = new Site(Pos.feet(player), DIRECTIONS[direction], DIRECTIONS[direction + 1]);
                platformUntil = now + 1000;
                stride = 0;
                crossing = null;
                return levelPlatform(player);
            }
            return nether ? null : explore.step(player);
        }
        return Controls.look(player.yaw() + 55, 56);
    }

    private Controls levelPlatform(Observation player) {
        Pos stand = platform.stand();
        if (player.tick() >= platformUntil || player.inWater() || player.burning()
                || player.count(Mining::filler) < 9 || stand.distance(player) > 4.2
                || player.y() < stand.y() - 7 || player.y() > stand.y() + 1.4) {
            return abandon(player);
        }
        if (stride == 0 && crossing == null && (!player.onGround() || player.y() < stand.y() - 0.05)) {
            if (stand.distance(player) > 0.86) {
                return abandon(player);
            }
            return platformLift.rise(player, player.find(Mining::filler));
        }
        if (!player.onGround()) {
            return player.still().sneaking();
        }
        if (Math.abs(player.y() - stand.y()) > 0.05) {
            return abandon(player);
        }
        if (crossing != null) {
            var move = crossing.advance(player);
            if (move != null) {
                return move;
            }
            if (!crossing.crossed(player)) {
                return abandon(player);
            }
            stride++;
            crossing = null;
        }
        if (stride == WALK.length) {
            site = platform;
            platform = null;
            return begin(player);
        }
        Pos next = platform.at(WALK[stride][0], 0, WALK[stride][1]);
        crossing = new Passage();
        crossing.start(player, next.x() + 0.5, next.z() + 0.5, true);
        return next.aim(player).sneaking();
    }

    private Controls begin(Observation player) {
        prepare();
        deadline = player.tick() + (player.dimension().equals("minecraft:the_nether") ? 1050 : 550);
        firstBlockBy = deadline;
        sweep = 0;
        navigator.reset();
        return site.stand().aim(player);
    }

    private void prepare() {
        frame.clear();
        space.clear();
        index = 0;
        placing = 0;
        placeFails = 0;
        climbFrom = Integer.MIN_VALUE;
        climbAt = 0;
        probe = -1;
        placedObsidian = false;
        climbingBack = false;
        lightAttempts = 0;
        for (int y = 0; y <= 5; y++) {
            space.add(site.at(0, y, 0));
        }
        for (int y = 0; y <= 4; y++) {
            for (int x : new int[]{-1, 2, 0, 1}) {
                space.add(site.at(x, y, 1));
                Pos target = site.at(x, y, 2);
                space.add(target);
                boolean side = x == -1 || x == 2;
                if (!side && y != 0 && y != 4) {
                    continue;
                }
                Pos support = !side && y == 4
                        ? site.at(x == 0 ? -1 : 2, y, 2)
                        : target.offset(0, -1, 0);
                frame.add(new Part(target, support, !side || y != 0 && y != 4));
            }
        }
    }

    private Controls abandon(Observation player) {
        if (site != null) {
            avoid.put(site.stand(), player.tick() + 500);
        }
        if (platform != null || player.tick() >= platformAfter) {
            platformAfter = player.tick() + 680;
        }
        platform = null;
        crossing = null;
        site = null;
        navigator.reset();
        return player.still();
    }

    private Controls inspect(Observation player) {
        boolean nether = player.dimension().equals("minecraft:the_nether");
        for (var face : player.view().blocks()) {
            String block = face.block();
            Pos pos = Pos.of(face);
            if ((Mining.liquid(block) || block.equals("minecraft:fire") || block.equals("minecraft:soul_fire")
                    || block.equals("minecraft:cactus") || block.equals("minecraft:magma_block"))
                    && pos.distance(player) < 3.8 && Math.abs(pos.y() - player.y()) < 3) {
                return abandon(player);
            }
            if (space.contains(pos) && !Mining.vegetation(block) && !block.endsWith("_leaves")
                    && !(nether && excavatable(block))) {
                return abandon(player);
            }
            if ((site.stand().equals(pos) || site.stand().offset(0, 1, 0).equals(pos))
                    && (block.equals("minecraft:vine") || block.equals("minecraft:cobweb"))) {
                var aim = pos.aim(player);
                var hit = player.view().crosshair();
                return pos.matches(hit) ? player.still().mine() : aim;
            }
        }
        if (probe < 0) {
            var sky = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, sky)) {
                return sky;
            }
            for (var face : player.view().blocks()) {
                Pos pos = Pos.of(face);
                if (!nether && pos.y() >= site.stand().y() + 5 && pos.distance(player) < 1.6
                        && !face.block().endsWith("_leaves")) {
                    return abandon(player);
                }
            }
            probe = 0;
        }
        Pos target = space.get(probe);
        var aim = target.aim(player);
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        var hit = player.view().crosshair();
        if (nether && hit != null && excavatable(hit.block()) && Mining.pickUses(player) > 6
                && hit.y() >= site.stand().y() && hit.y() <= site.stand().y() + 5
                && (space.contains(Pos.of(hit)) || Pos.of(hit).distance(player) < 1.8)) {
            return Mining.breakBlock(player);
        }
        if (hit != null && space.contains(Pos.of(hit))) {
            return Mining.vegetation(hit.block()) || hit.block().endsWith("_leaves")
                    ? Mining.breakBlock(player) : abandon(player);
        }
        probe++;
        return probe < space.size() ? space.get(probe).aim(player) : player.still();
    }

    private static boolean excavatable(String block) {
        return NETHER_FLOOR.contains(block) || Mining.filler(block) || block.equals("minecraft:stone");
    }

    private Controls place(Observation player, Part part) {
        for (var face : player.view().blocks()) {
            if (part.target().matches(face) && (part.obsidian() ? OBSIDIAN.equals(face.block()) : Mining.filler(face.block()))) {
                if (part.obsidian()) {
                    placedObsidian = true;
                }
                index++;
                placing = 0;
                placeFails = 0;
                deadline = player.tick() + 160;
                return player.still();
            }
        }
        if (placing > 0) {
            if (player.tick() - placing < 12) {
                return part.target().aim(player);
            }
            if (part.obsidian() && player.count(OBSIDIAN) < lastCount) {
                placedObsidian = true;
                index++;
                placing = 0;
                placeFails = 0;
                return player.still();
            }
            placing = 0;
            placeFails++;
        }
        if (placeFails >= 1) {
            var hitNow = player.view().crosshair();
            for (var face : player.view().blocks()) {
                if (part.target().matches(face) && !OBSIDIAN.equals(face.block())
                        && !Mining.liquid(face.block()) && !face.block().equals("minecraft:bedrock")) {
                    if (part.target().matches(hitNow)) {
                        return Mining.vegetation(hitNow.block()) ? player.still().mine() : Mining.breakBlock(player);
                    }
                    double y = Mining.vegetation(face.block()) ? part.target().y() + 0.08 : part.target().y() + 0.5;
                    return Pos.aim(player, part.target().x() + 0.5, y, part.target().z() + 0.5);
                }
            }
            if (placeFails >= 6 && (!placedObsidian || player.count(OBSIDIAN) >= 10)) {
                for (int ox = -1; ox <= 1; ox++) {
                    for (int oz = -1; oz <= 1; oz++) {
                        avoid.put(site.stand().offset(ox, 0, oz), player.tick() + 800);
                    }
                }
                return abandon(player);
            }
        }
        var stack = part.obsidian() ? player.find(OBSIDIAN::equals) : player.find(Mining::filler);
        if (stack == null) {
            return part.target().aim(player);
        }
        var aim = site.aim(player, part);
        var hit = player.view().crosshair();
        if (hit != null && player.dimension().equals("minecraft:the_nether") && excavatable(hit.block())
                && !part.support().matches(hit) && space.contains(Pos.of(hit)) && player.view().targeted() == null
                && Mining.pickUses(player) > 3 && !Pos.feet(player).offset(0, -1, 0).matches(hit)
                && (Mining.aligned(player, aim) || Mining.aligned(player, part.target().aim(player)))) {
            // Raising the scaffold reveals corners that the initial inspection could not see.
            for (int i = 0; i < index; i++) {
                if (frame.get(i).target().matches(hit)) {
                    return part.target().aim(player);
                }
            }
            return Mining.breakBlock(player);
        }
        if (hit != null && Mining.vegetation(hit.block()) && hit.y() >= site.stand().y()
                && Pos.of(hit).distance(player) < 3.7 && player.view().targeted() == null
                && (Mining.aligned(player, aim) || Mining.aligned(player, part.target().aim(player)))) {
            return player.still().mine();
        }
        if (hit != null && !part.support().matches(hit) && !OBSIDIAN.equals(hit.block())
                && !Mining.liquid(hit.block()) && !hit.block().equals("minecraft:bedrock")
                && !Pos.feet(player).offset(0, -1, 0).matches(hit) && player.view().targeted() == null
                && hit.y() >= site.stand().y() && Pos.of(hit).distance(player) < 3.9
                && (Mining.aligned(player, aim) || Mining.aligned(player, part.target().aim(player)))
                && (GatherWood.log(hit.block()) || hit.block().endsWith("_leaves")
                || player.tick() > deadline - 50 && Mining.pickUses(player) > 3)) {
            boolean placedPart = false;
            for (int i = 0; i < index; i++) {
                if (frame.get(i).target().matches(hit)) {
                    placedPart = true;
                    break;
                }
            }
            if (!placedPart) {
                return Mining.breakBlock(player);
            }
        }
        if (!Mining.aligned(player, aim)) {
            return aim;
        }
        if (part.support().matches(hit) && part.target().equals(Pos.adjacent(hit))) {
            var equip = Mining.equip(player, stack);
            if (equip != null) {
                return equip;
            }
            waitUntil = player.tick() + 5;
            placing = player.tick();
            lastCount = player.count(OBSIDIAN);
            return player.still().interact();
        }
        if (player.tick() > deadline) {
            deadline = player.tick() + 125;
            index = Math.max(0, index - 1);
        }
        return part.target().aim(player);
    }

    private Controls finish(Observation player) {
        if (!player.onGround()) {
            return player.still();
        }
        var hit = player.view().crosshair();
        if (player.y() > site.stand().y() + 0.5) {
            var down = Controls.look(player.yaw(), 90);
            if (Mining.aligned(player, down) && Pos.feet(player).offset(0, -1, 0).matches(hit)
                    && Mining.filler(hit.block())) {
                return Mining.breakBlock(player);
            }
            return down;
        }
        Pos opening = site.at(0, 1, 2);
        for (var face : player.view().blocks()) {
            if (PORTAL.equals(face.block()) && Pos.of(face).distance(player) < 4) {
                enterUntil = player.tick() + 200;
                return enter(player);
            }
        }
        if (lightAttempts >= 3) {
            for (int y = 1; y <= 3; y++) {
                for (int x = 0; x <= 1; x++) {
                    Pos cell = site.at(x, y, 2);
                    for (var face : player.view().blocks()) {
                        if (cell.matches(face) && !OBSIDIAN.equals(face.block()) && !PORTAL.equals(face.block())) {
                            var aim = cell.aim(player);
                            if (!Mining.aligned(player, aim)) {
                                return aim;
                            }
                            return cell.matches(hit) ? Mining.breakBlock(player) : aim;
                        }
                    }
                }
            }
            lightAttempts = 0;
        }
        var lighter = player.find(FLINT::equals);
        if (lighter == null) {
            return opening.aim(player);
        }
        var equip = Mining.equip(player, lighter);
        if (equip != null) {
            return equip;
        }
        var base = opening.offset(0, -1, 0);
        if (base.matches(hit) && hit.face().equals("up") && OBSIDIAN.equals(hit.block())) {
            waitUntil = player.tick() + 8;
            lightAttempts++;
            return player.still().interact();
        }
        if (hit != null && opening.matches(hit) && hit.block().equals("minecraft:fire")) {
            lightAttempts++;
            return player.still().mine();
        }
        if (hit != null && !OBSIDIAN.equals(hit.block()) && !PORTAL.equals(hit.block())
                && !Mining.liquid(hit.block()) && !hit.block().equals("minecraft:bedrock")
                && Pos.of(hit).distance(player) < 4.5
                && (opening.matches(hit) || site.at(1, 1, 2).matches(hit)
                || hit.block().equals("minecraft:snow") || Mining.vegetation(hit.block()))) {
            return Mining.breakBlock(player);
        }
        return site.aim(player, new Part(opening, base, false));
    }

    private Controls enter(Observation player) {
        Pos opening = site.at(0, 1, 2);
        double distance = opening.distance(player);
        if (distance <= 0.28 && player.y() >= opening.y() - 0.05) {
            return player.still();
        }
        boolean jump = player.onGround() && player.y() < opening.y() - 0.1 && distance < 1.65;
        return opening.aim(player).move(distance > 0.18, jump);
    }
}
