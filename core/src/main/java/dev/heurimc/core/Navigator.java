package dev.heurimc.core;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

final class Navigator {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] SWEEP = {0, -65, 65, -130, 130, 180, 0};
    private static final Set<String> DANGER = Set.of("lava", "powder_snow", "magma_block",
            "fire", "soul_fire", "campfire", "soul_campfire", "cactus", "sweet_berry_bush",
            "wither_rose", "pointed_dripstone", "nether_portal", "end_portal");
    private static final Set<String> PLANTS = Set.of("short_grass", "tall_grass", "fern",
            "large_fern", "vine", "snow", "seagrass", "tall_seagrass", "kelp", "kelp_plant",
            "leaf_litter", "crimson_roots", "warped_roots", "nether_sprouts", "warped_fungus", "crimson_fungus",
            "bamboo", "bamboo_sapling", "sugar_cane", "bush", "short_dry_grass", "tall_dry_grass",
            "wildflowers", "pink_petals", "dead_bush", "firefly_bush", "azalea", "flowering_azalea", "moss_carpet");
    private static final Set<String> SOIL = Set.of("dirt", "grass_block", "coarse_dirt",
            "rooted_dirt", "podzol", "clay", "mud", "moss_block", "snow_block", "mycelium");
    private static final Set<String> ROCK = Set.of("stone", "cobblestone", "deepslate",
            "cobbled_deepslate", "andesite", "diorite", "granite", "tuff", "calcite",
            "netherrack", "blackstone", "sandstone", "red_sandstone", "basalt", "end_stone",
            "crimson_nylium", "warped_nylium", "nether_quartz_ore", "soul_soil", "soul_sand", "cinnabar", "sulfur");
    private static final String SNOW_FLOOR = "snow_floor";
    private static final Set<String> GROUND = Set.of("water", "sand", "red_sand", "gravel",
            "ice", "packed_ice", "blue_ice", "obsidian", "bedrock", "soul_sand", "soul_soil",
            "farmland", "dirt_path", "terracotta", "glowstone", "shroomlight", "dripstone_block", "smooth_basalt");

    private record Seen(String name, int tick) {}
    private record Path(Pos at, Pos first, double cost) {}
    private record Work(Pos hit, Pos fill, int until) {}

    private final Map<Pos, Seen> terrain = new HashMap<>();
    private final Map<Pos, Integer> trail = new HashMap<>();
    private final Map<Pos, Integer> blocked = new HashMap<>();
    private String dimension;
    private Pos previous;
    private Pos next;
    private Work work;
    private Passage passage;
    private int digUntil;
    private int digAfter;
    private int now;
    private int cleanup;
    private int scan;
    private int stepUntil;
    private int progress;
    private int roamUntil;
    private int pause;
    private int retry;
    private boolean dryOnly;
    private double goalX;
    private double goalZ;
    private double best = Double.POSITIVE_INFINITY;

    Pos gap() {
        return passage == null ? null : passage.gap();
    }

    void reset() {
        terrain.clear();
        trail.clear();
        blocked.clear();
        dimension = null;
        previous = next = null;
        work = null;
        passage = null;
        digAfter = digUntil = 0;
        now = cleanup = scan = stepUntil = progress = roamUntil = pause = retry = 0;
        goalX = goalZ = 0;
        best = Double.POSITIVE_INFINITY;
    }

    Controls toward(Observation player, double x, double z, double stopDistance) {
        return toward(player, x, z, stopDistance, false);
    }

    Controls toward(Observation player, double x, double z, double stopDistance, boolean dryOnly) {
        observe(player);
        this.dryOnly = dryOnly;
        if (roamUntil != 0 || Math.hypot(x - goalX, z - goalZ) > 0.8) {
            changeGoal();
        }
        roamUntil = 0;
        goalX = x;
        goalZ = z;
        return travel(player, Math.max(0, stopDistance));
    }

    Controls wander(Observation player) {
        observe(player);
        dryOnly = false;
        if (now >= roamUntil || now - progress > 85 || range(player.x(), player.z()) < 1.5) {
            double turn = now - progress > 85 ? 115 : 27;
            if (roamUntil == 0) {
                turn = 0;
            }
            double yaw = Math.toRadians(player.yaw() + ((now / 37 & 1) == 0 ? turn : -turn));
            goalX = player.x() - Math.sin(yaw) * 32;
            goalZ = player.z() + Math.cos(yaw) * 32;
            roamUntil = now + 240;
            changeGoal();
        }
        return travel(player, 1);
    }

    private void changeGoal() {
        next = null;
        work = null;
        passage = null;
        digAfter = digUntil = 0;
        scan = 0;
        best = Double.POSITIVE_INFINITY;
        progress = now;
    }

    private void observe(Observation player) {
        if (!player.dimension().equals(dimension) || player.tick() < now || player.tick() - now > 80) {
            reset();
        }
        dimension = player.dimension();
        now = player.tick();
        if (now >= cleanup) {
            terrain.values().removeIf(s -> now - s.tick > 140);
            trail.values().removeIf(t -> t <= now);
            blocked.values().removeIf(t -> t <= now);
            cleanup = now + 20;
        }
        for (var face : player.view().blocks()) {
            remember(face);
        }
    }

    private void remember(Observation.BlockFace face) {
        String name = face.block().substring(face.block().indexOf(':') + 1);
        Pos pos = Pos.of(face);
        if (name.equals("snow")) {
            terrain.remove(pos);
            if (face.face().equals("up")) {
                Pos below = pos.offset(0, -1, 0);
                Seen existing = terrain.get(below);
                if (existing == null || existing.name.equals(SNOW_FLOOR)) {
                    terrain.put(below, new Seen(SNOW_FLOOR, now));
                }
            }
        } else if (PLANTS.contains(name)) {
            terrain.remove(pos);
        } else {
            terrain.put(pos, new Seen(name, now));
        }
    }

    private String block(Pos pos) {
        Seen seen = terrain.get(pos);
        return seen == null ? "" : seen.name;
    }

    private double range(double x, double z) {
        return Math.hypot(goalX - x, goalZ - z);
    }

    private double range(Pos pos) {
        return range(pos.x() + 0.5, pos.z() + 0.5);
    }

    private Controls travel(Observation player, double stop) {
        double distance = range(player.x(), player.z());
        boolean swim = player.inWater() || player.freezing();
        if (distance <= stop) {
            next = null;
            work = null;
            passage = null;
            return player.still().move(false, swim);
        }
        if (distance + 0.5 < best) {
            best = distance;
            progress = now;
        }
        Pos here = Pos.feet(player);
        float yaw = Pos.aim(player, goalX, player.eyeY(), goalZ).yaw();
        if (passage != null) {
            var step = passage.advance(player);
            if (step != null) {
                return step;
            }
            boolean crossed = passage.crossed(player);
            passage = null;
            next = null;
            scan = 0;
            if (!crossed) {
                digUntil = 0;
            }
            digAfter = crossed ? now : now + 70;
        }
        if (!player.onGround() && !swim) {
            if (next == null || next.distance(player) < 0.65 || !floor(block(next.offset(0, -1, 0)))) {
                return player.still();
            }
            return Controls.look(next.aim(player).yaw(), 45).move(true, false);
        }
        if (!here.equals(previous)) {
            if (previous != null) {
                trail.put(previous, now + 150);
            }
            previous = here;
            scan = 0;
        }
        if (swim) {
            work = null;
        }
        if (now < pause) {
            return player.still().move(false, swim);
        }
        if (work != null) {
            return perform(player);
        }
        if (!swim && roamUntil == 0 && distance > Math.max(1.4, stop + 0.5) && now >= digAfter
                && (now - progress > 80 || now < digUntil) && Mining.pick(player) != null) {
            if (now >= digUntil) {
                digUntil = now + 200;
            }
            passage = new Passage();
            passage.start(player, goalX, goalZ);
            return player.still().sneaking();
        }
        if (containsGoal(here)) {
            next = null;
            return Controls.look(yaw, 40).move(distance - stop > 0.23 || now % 3 == 0, swim);
        }
        if (next != null && next.distance(player) < 0.32) {
            next = null;
        }
        if (next != null && now >= stepUntil) {
            blocked.put(next, now + 75);
            next = null;
            scan = 0;
        }
        if (next != null && (next.x() != here.x() || next.z() != here.z())) {
            Pos landing = landing(here, next.x() - here.x(), next.z() - here.z());
            if (!next.equals(landing)) {
                next = null;
            }
        }
        if (next == null) {
            Pos choice = route(here);
            boolean detour = choice == null || range(choice) >= range(here)
                    || trail.getOrDefault(choice, 0) > now;
            if (detour && scan < SWEEP.length) {
                int turn = SWEEP[scan++];
                float pitch = swim && player.air() < 100 ? -35 : scan == SWEEP.length ? -22 : 48;
                return Controls.look(yaw + turn, pitch).move(false, swim);
            }
            if (detour && !swim && now >= retry) {
                boolean stuck = choice == null || now - progress > 65;
                work = obstacle(player, here, stuck);
                if (work != null) {
                    return perform(player);
                }
            }
            if (choice == null) {
                scan = 0;
                var cross = player.view().crosshair();
                if (cross != null && Mining.vegetation(cross.block()) && Pos.of(cross).distance(player) < 2) {
                    return player.still().mine();
                }
                return Controls.look(yaw, swim ? -25 : 60).move(false, swim);
            }
            next = choice;
            stepUntil = now + (swim ? 32 : 17);
        }
        float heading = containsGoal(next) ? yaw : next.aim(player).yaw();
        boolean facing = Math.cos(Math.toRadians(heading - player.yaw())) > 0.55;
        boolean rise = next.y() > here.y() || player.horizontalCollision();
        boolean advance = facing && (swim || next.y() >= here.y() || now % 2 == 0);
        float pitch = rise ? 12 : 43;
        if (swim) {
            pitch = player.air() < 100 ? -35 : 15;
        }
        return Controls.look(heading, pitch).move(advance, swim || facing && rise);
    }

    private boolean containsGoal(Pos pos) {
        return pos.x() == Math.floor(goalX) && pos.z() == Math.floor(goalZ);
    }

    private Pos route(Pos start) {
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Path::cost));
        var visited = new HashSet<Pos>();
        queue.add(new Path(start, null, 0));
        double bestScore = Double.POSITIVE_INFINITY;
        Pos choice = null;
        while (!queue.isEmpty() && visited.size() < 100) {
            Path path = queue.remove();
            if (!visited.add(path.at)) {
                continue;
            }
            double climb = roamUntil == 0 || start.y() > 96 ? 0 : (path.at.y() - start.y()) * 0.75;
            double score = range(path.at) + path.cost * 0.55 - climb;
            if (path.first != null && score < bestScore) {
                bestScore = score;
                choice = path.first;
            }
            if (path.cost > 15) {
                continue;
            }
            for (int[] side : SIDES) {
                Pos to = landing(path.at, side[0], side[1]);
                if (to == null || visited.contains(to) || blocked.getOrDefault(to, 0) > now) {
                    continue;
                }
                double cost = 1 + Math.abs(to.y() - path.at.y()) * 0.3;
                if (trail.getOrDefault(to, 0) > now) {
                    cost += 3;
                }
                Pos ground = to.offset(0, -1, 0);
                if (block(ground).equals("water")) {
                    cost += 0.65;
                }
                if (exposed(ground) || exposed(to)) {
                    cost += 5;
                }
                queue.add(new Path(to, path.first == null ? to : path.first, path.cost + cost));
            }
        }
        return choice;
    }

    private Pos landing(Pos from, int dx, int dz) {
        if (Math.abs(dx) + Math.abs(dz) != 1) {
            return null;
        }
        Pos column = from.offset(dx, 0, dz);
        if (!open(column.offset(0, 1, 0))) {
            return null;
        }
        for (int drop = 0; drop <= 3; drop++) {
            Pos ground = column.offset(0, -drop, 0);
            String name = block(ground);
            if (name.isEmpty()) {
                continue;
            }
            if (!floor(name) || dryOnly && name.equals("water")) {
                return null;
            }
            if (drop == 0 && (!open(from.offset(0, 2, 0)) || !open(column.offset(0, 2, 0)))) {
                return null;
            }
            return ground.offset(0, 1, 0);
        }
        return null;
    }

    private boolean open(Pos pos) {
        String name = block(pos);
        return name.isEmpty() || name.equals("water");
    }

    static boolean dryGround(String block) {
        return !Mining.liquid(block) && floor(block.substring(block.indexOf(':') + 1));
    }

    private static boolean floor(String name) {
        return !DANGER.contains(name) && (name.equals(SNOW_FLOOR) || SOIL.contains(name) || ROCK.contains(name)
                || GROUND.contains(name) || name.endsWith("_block") || name.endsWith("_leaves")
                || name.endsWith("_log") || name.endsWith("_wood") || name.endsWith("_planks")
                || name.endsWith("_stem") || name.endsWith("_hyphae")
                || name.endsWith("_ore") || name.endsWith("_terracotta") || name.endsWith("_bricks")
                || name.endsWith("_stairs") || name.endsWith("_slab") || name.endsWith("_wool"));
    }

    private boolean exposed(Pos pos) {
        if (DANGER.contains(block(pos))) {
            return true;
        }
        for (int[] side : SIDES) {
            if (DANGER.contains(block(pos.offset(side[0], 0, side[1])))) {
                return true;
            }
        }
        return false;
    }

    private Work obstacle(Observation player, Pos here, boolean stuck) {
        double dx = goalX - here.x() - 0.5;
        double dz = goalZ - here.z() - 0.5;
        boolean alongX = Math.abs(dx) >= Math.abs(dz);
        Pos foot = here.offset(alongX ? (int) Math.signum(dx) : 0, 0,
                alongX ? 0 : (int) Math.signum(dz));
        Pos head = foot.offset(0, 1, 0);
        Pos upper = foot.offset(0, 2, 0);
        Pos hit = foot;
        if (!open(head)) {
            hit = head;
        } else if (!open(foot) && !open(upper) && open(here.offset(0, 2, 0))) {
            hit = upper;
        }
        String name = block(hit);
        boolean leaves = name.endsWith("_leaves");
        if (leaves || stuck && (SOIL.contains(name) || ROCK.contains(name) && Mining.pick(player) != null)) {
            if (!exposed(hit) && safeAbove(hit)) {
                return new Work(hit, null, now + 90);
            }
        }
        Pos fill = foot.offset(0, -1, 0);
        if (!stuck || !block(foot).isEmpty() || !block(head).isEmpty() || exposed(fill)
                || player.find(Mining::filler) == null) {
            return null;
        }
        for (int depth = 0; depth < 3; depth++) {
            if (!block(fill.offset(0, -depth, 0)).isEmpty()) {
                return null;
            }
        }
        for (int[] side : SIDES) {
            Pos anchor = fill.offset(side[0], 0, side[1]);
            if (anchor.equals(here.offset(0, -1, 0))) {
                continue;
            }
            String base = block(anchor);
            if (floor(base) && !base.equals("water") && !base.equals(SNOW_FLOOR)) {
                return new Work(anchor, fill, now + 14);
            }
        }
        return null;
    }

    private boolean safeAbove(Pos hit) {
        String above = block(hit.offset(0, 1, 0));
        return !DANGER.contains(above) && !above.equals("water") && !above.equals("gravel")
                && !above.equals(SNOW_FLOOR)
                && !above.endsWith("sand") && !above.endsWith("_concrete_powder");
    }

    private Controls perform(Observation player) {
        Pos hit = work.hit;
        Pos fill = work.fill;
        Controls aim = fill == null ? hit.aim(player) : Pos.aim(player,
                (hit.x() + fill.x() + 1) * 0.5, hit.y() + 0.5, (hit.z() + fill.z() + 1) * 0.5);
        if (now < work.until && !exposed(fill == null ? hit : fill)) {
            if (!Mining.aligned(player, aim)) {
                return aim;
            }
            var cross = player.view().crosshair();
            if (hit.matches(cross)) {
                String name = block(hit);
                if (fill == null && safeAbove(hit)) {
                    if (name.endsWith("_leaves")) {
                        return player.still().mine();
                    }
                    if (SOIL.contains(name) || ROCK.contains(name) && Mining.pick(player) != null) {
                        return Mining.breakBlock(player);
                    }
                }
                if (fill != null && block(fill).isEmpty() && fill.equals(Pos.adjacent(cross))) {
                    var stack = player.find(Mining::filler);
                    if (stack != null) {
                        if (stack.slot() != player.selectedSlot()) {
                            return Crafting.equip(player, stack.slot());
                        }
                        work = null;
                        scan = 0;
                        pause = now + 5;
                        retry = now + 25;
                        return player.still().interact();
                    }
                }
            } else if (fill == null && terrain.containsKey(hit) && terrain.get(hit).tick < now) {
                terrain.remove(hit);
            }
        }
        work = null;
        scan = 0;
        retry = now + 12;
        return player.still();
    }
}
