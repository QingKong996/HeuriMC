package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ArcherGuard {
    private List<SeenEntity> previous = List.of();
    private final Map<Pos, Integer> lodged = new HashMap<>();
    private int observed = -100;
    private int firstSeen;
    private int lastSeen = -100;
    private int crowdedUntil;
    private int durability;
    private int blocked = -100;
    private int arrowBlock = -100;
    private int previousBlock = -100;
    private int slopeUntil;
    private SeenEntity skeleton;
    private int skeletonSeen = -100;
    private Pos skeletonBlock;
    private int surfaceAt = -100;
    private boolean ledge;
    private int mealAt = -100;
    private int lastBite = -100;
    private String mealItem;
    private int checkFloor;
    private Pos footing;
    private int braceUntil;
    private int closeShotUntil = -100;
    private SeenEntity pillager;
    private int pillagerSeen = -200;
    private int crossbowHit = -200;
    private Pos hitAt;
    private SeenEntity tridentThreat;
    private int tridentSeen = -200;
    private int tridentHit = -200;
    private Pos tridentHitAt;
    private int tridentWallTicks;
    private int tridentTurn;
    private Controls bearing;
    private Pos position;
    private int stationarySince;
    private SeenEntity passed;
    private int passUntil;

    static boolean archer(String type) {
        return bowArcher(type) || type.equals("minecraft:pillager");
    }

    static boolean bowArcher(String type) {
        return switch (type) {
            case "minecraft:skeleton", "minecraft:stray", "minecraft:bogged",
                    "minecraft:parched" -> true;
            default -> false;
        };
    }

    static boolean projectile(String type) {
        return type.equals("minecraft:arrow") || type.equals("minecraft:trident");
    }

    boolean observe(Observation player, int struckAt, boolean guarded) {
        int now = player.tick();
        if (player.inWater() && player.air() >= 290 && player.dimension().equals("minecraft:overworld")) {
            surfaceAt = now;
        }
        if (now % 40 == 0) {
            lodged.values().removeIf(until -> until <= now);
        }
        int shooters = 0;
        double nearest = 18;
        for (var entity : player.view().entities()) {
            if (archer(entity.type()) && entity.distance(player) < 16) {
                shooters++;
                if (bowArcher(entity.type()) && player.dimension().equals("minecraft:overworld")
                        && (skeletonSeen != now || entity.distance(player) < skeleton.distance(player))) {
                    skeleton = entity;
                    skeletonSeen = now;
                }
                if (entity.type().equals("minecraft:pillager")
                        && (pillagerSeen != now || entity.distance(player) < pillager.distance(player))) {
                    pillager = entity;
                    pillagerSeen = now;
                }
            }
            if (entity.type().equals("minecraft:trident") && entity.distance(player) < 16
                    && player.dimension().equals("minecraft:overworld")) {
                tridentSeen = now;
                if (tridentThreat == null || entity.distance(player) < 4.5) {
                    tridentThreat = entity;
                }
                if (entity.distance(player) < 4.5) {
                    tridentHit = now;
                    tridentHitAt = Pos.feet(player);
                }
            }
            if (now != observed + 1 || !projectile(entity.type())) {
                continue;
            }
            double range = entity.distance(player);
            if (range >= nearest) {
                continue;
            }
            var from = approaching(player, entity, range);
            if (from != null) {
                nearest = range;
                bearing = from.aim(player);
                braceUntil = now + (entity.type().equals("minecraft:trident") ? 5 : 4)
                        + (int) Math.ceil(range / 1.5);
                if (entity.type().equals("minecraft:trident")) {
                    tridentThreat = from;
                    tridentSeen = now;
                }
            } else if (range < 3.5 && now >= closeShotUntil + 8 && player.dimension().equals("minecraft:overworld")
                    && player.equipped("minecraft:shield") && newCloseShot(player, entity)) {
                // At melee distance a second sighting can come too late to cancel a counterattack.
                closeShotUntil = now + (player.health() <= 6 ? 10 : 5);
            }
        }
        if (shooters > 0) {
            if (now - lastSeen > 16) {
                firstSeen = now;
            }
            lastSeen = now;
            if (shooters > 1) {
                crowdedUntil = now + 140;
            }
        }
        boolean shieldHit = false;
        for (var stack : player.inventory()) {
            if (stack.slot() == 40 && stack.item().equals("minecraft:shield")) {
                shieldHit = now == observed + 1 && durability > stack.durability();
                if (shieldHit && recent(player)) {
                    if (now - skeletonSeen <= 8 && (now < braceUntil || now < closeShotUntil
                            || player.view().entities().stream().anyMatch(entity ->
                            entity.type().equals("minecraft:arrow") && entity.distance(player) < 1.5
                                    && newCloseShot(player, entity)))) {
                        previousBlock = arrowBlock;
                        arrowBlock = now;
                    }
                    boolean repeated = skeletonBlock != null && now - blocked >= 40 && now - blocked <= 75
                            && skeletonBlock.distance(player) < 1.2 && skeletonBlock.y() == Pos.feet(player).y();
                    blocked = now;
                    skeletonBlock = guarded && now - skeletonSeen <= 8 && now >= crowdedUntil && now - pillagerSeen > 16
                            ? Pos.feet(player) : null;
                    ledge = skeletonBlock != null && player.dimension().equals("minecraft:overworld")
                            && player.y() < 55 && player.onGround() && !player.inWater()
                            && skeleton.hitY() < player.y() - 1 && skeleton.distance(player) > 3
                            && (repeated || position != null && position.y() == skeletonBlock.y()
                            && position.distance(player) < 1.2 && now - Math.max(firstSeen, stationarySince) >= 50);
                    footing = null;
                    checkFloor = 0;
                }
                durability = stack.durability();
                break;
            }
        }
        if ((shieldHit || now == struckAt) && player.dimension().equals("minecraft:overworld")
                && player.equipped("minecraft:shield")
                && (now - pillagerSeen <= 16 || followUp(player) != null)) {
            crossbowHit = now;
            hitAt = Pos.feet(player);
        }
        if (!shieldHit && now == struckAt && player.dimension().equals("minecraft:overworld")
                && player.equipped("minecraft:shield")
                && (player.inWater() || !player.onGround() && player.y() <= 64.5) && tridentThreat != null) {
            tridentThreat = null;
        }
        boolean tridentVisible = player.view().entities().stream().anyMatch(entity ->
                entity.type().equals("minecraft:trident") && entity.distance(player) < 16);
        if ((shieldHit || now - struckAt <= 16 && now - tridentHit > 16)
                && player.dimension().equals("minecraft:overworld")
                && (now - tridentSeen <= 20 || tridentVisible || player.view().entities().stream().anyMatch(entity ->
                (player.inWater() || player.y() <= 64.5) && entity.type().equals("minecraft:drowned")
                && entity.distance(player) > 3.2 && entity.distance(player) < 18))) {
            tridentHit = shieldHit ? now : struckAt;
            tridentHitAt = Pos.feet(player);
            for (var entity : player.view().entities()) {
                if (entity.type().equals("minecraft:drowned") && entity.distance(player) < 18
                        && (tridentVisible || entity.distance(player) > 3.2)) {
                    tridentThreat = entity;
                    tridentSeen = now;
                    break;
                }
            }
            if (tridentThreat == null) {
                for (var entity : player.view().entities()) {
                    if (entity.type().equals("minecraft:trident") && entity.distance(player) < 16) {
                        tridentThreat = entity;
                        tridentSeen = now;
                        break;
                    }
                }
            }
        }
        if (player.dimension().equals("minecraft:overworld")
                && (now - tridentHit <= 220 || now - tridentSeen <= 220)) {
            for (var entity : player.view().entities()) {
                if (entity.type().equals("minecraft:drowned") && entity.distance(player) < 18
                        && (tridentVisible || entity.distance(player) > 3.2)) {
                    tridentThreat = entity;
                    tridentSeen = now;
                    break;
                }
            }
        }
        previous = player.view().entities();
        observed = now;
        return shieldHit;
    }

    private SeenEntity approaching(Observation player, SeenEntity arrow, double range) {
        int now = player.tick();
        if (isLodged(arrow, now)) {
            return null;
        }
        SeenEntity source = null;
        for (var old : previous) {
            if (!old.type().equals(arrow.type())) {
                continue;
            }
            double travel = Math.hypot(Math.hypot(old.hitX() - arrow.hitX(), old.hitZ() - arrow.hitZ()),
                    old.hitY() - arrow.hitY());
            // A lodged arrow can stay beside the player for the entire fight.
            if (travel < 0.6) {
                if (travel < 0.25) {
                    markLodged(arrow, now);
                }
                return null;
            }
            if (isLodged(old, now)) {
                continue;
            }
            if (travel <= 3 && old.distance(player) - range > travel * 0.7
                    && !stillVisible(player, old)) {
                source = old;
            }
        }
        return source;
    }

    private void markLodged(SeenEntity arrow, int now) {
        lodged.put(new Pos((int) Math.floor(arrow.hitX() * 2), (int) Math.floor(arrow.hitY() * 2),
                (int) Math.floor(arrow.hitZ() * 2)), now + 200);
    }

    private boolean isLodged(SeenEntity arrow, int now) {
        int gx = (int) Math.floor(arrow.hitX() * 2);
        int gy = (int) Math.floor(arrow.hitY() * 2);
        int gz = (int) Math.floor(arrow.hitZ() * 2);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (lodged.getOrDefault(new Pos(gx + dx, gy + dy, gz + dz), 0) > now) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean stillVisible(Observation player, SeenEntity old) {
        for (var arrow : player.view().entities()) {
            if (arrow.type().equals(old.type()) && Math.abs(old.hitY() - arrow.hitY()) < 0.25
                    && Math.hypot(old.hitX() - arrow.hitX(), old.hitZ() - arrow.hitZ()) < 0.25) {
                return true;
            }
        }
        return false;
    }

    private boolean newCloseShot(Observation player, SeenEntity arrow) {
        for (var old : previous) {
            if (old.type().equals(arrow.type()) && Math.abs(old.hitY() - arrow.hitY()) < 0.6
                    && Math.hypot(old.hitX() - arrow.hitX(), old.hitZ() - arrow.hitZ()) < 0.6) {
                return false;
            }
        }
        for (var shooter : player.view().entities()) {
            if ((archer(shooter.type()) || arrow.type().equals("minecraft:trident")
                    && shooter.type().equals("minecraft:drowned")) && shooter.distance(player) < 4.5
                    && Math.hypot(shooter.hitX() - arrow.hitX(), shooter.hitZ() - arrow.hitZ()) < 1.6
                    && Math.abs(shooter.hitY() - arrow.hitY()) < 1.5) {
                return true;
            }
        }
        return false;
    }

    boolean recent(Observation player) {
        return player.tick() - lastSeen <= 16;
    }

    boolean recentBlock(Observation player) {
        return player.tick() - blocked <= 65;
    }

    boolean crowded(Observation player) {
        return player.tick() < crowdedUntil;
    }

    boolean tridentRecent(Observation player) {
        int now = player.tick();
        int limit = player.inWater() && player.equipped("minecraft:shield") ? 220 : 160;
        return now - tridentHit <= limit || now - tridentSeen <= limit;
    }

    Controls evadeTrident(Observation player) {
        int now = player.tick();
        if (!(player.inWater() || !player.onGround() && player.y() <= 64.5)
                || player.equipped("minecraft:shield") || player.air() < 180
                || now - tridentHit > 110 || tridentThreat == null) {
            tridentWallTicks = 0;
            return null;
        }
        if (player.horizontalCollision()) {
            if (++tridentWallTicks >= 4) {
                tridentTurn = (tridentTurn + 1) % 4;
                tridentWallTicks = 0;
            }
        } else {
            tridentWallTicks = 0;
        }
        float[] offsets = {135, -135, 180, 90};
        float yaw = tridentThreat.aim(player).yaw() + offsets[tridentTurn];
        boolean jump = player.horizontalCollision() || player.air() < 285 || player.y() < 62.2;
        return Controls.look(yaw, 15).move(true, jump).run();
    }

    boolean stalled(Observation player, SeenEntity target, int lastHit) {
        int now = player.tick();
        if (player.dimension().equals("minecraft:overworld") && player.equipped("minecraft:shield")
                && (player.health() <= 6.0 || target.distance(player) < 5.0
                && Math.abs(target.hitY() - player.y()) <= 2.5)) {
            return false;
        }
        if (position == null || position.distance(player) > 1.4 || Math.abs(position.y() - player.y()) > 1) {
            position = Pos.feet(player);
            stationarySince = now;
        }
        if (now - Math.max(stationarySince, Math.max(firstSeen, lastHit)) < 110
                || target.equals(player.view().targeted())) {
            return false;
        }
        passed = target;
        passUntil = now + 40;
        position = null;
        return true;
    }

    boolean passing(Observation player, SeenEntity entity) {
        return player.tick() < passUntil && entity.type().equals(passed.type())
                && !entity.equals(player.view().targeted()) && Math.abs(entity.hitY() - passed.hitY()) < 1
                && Math.hypot(entity.hitX() - passed.hitX(), entity.hitZ() - passed.hitZ()) < 1.25;
    }

    Controls incoming(Observation player) {
        return player.tick() < braceUntil ? bearing : null;
    }

    Controls crossfire(Observation player, SeenEntity melee) {
        int now = player.tick();
        if (skeleton == null || now - skeletonSeen > 6 || skeleton.distance(player) > 10
                || player.inWater() || player.inLava()) {
            return null;
        }
        // Changing melee targets must not lower the shield just before a second shot.
        boolean paired = now < crowdedUntil;
        if ((melee != null || paired) && (reload(now - arrowBlock) || paired && reload(now - previousBlock))) {
            return skeleton.aim(player);
        }
        if (melee == null || !player.onGround() || melee.distance(player) < 2.8
                || melee.equals(player.view().targeted()) || skeleton.equals(player.view().targeted())
                || skeleton.hitY() >= player.y() - 0.5 || skeleton.distance(player) <= 3) {
            return null;
        }
        if (now >= slopeUntil + 60 && skeletonSeen == now) {
            slopeUntil = now + 36;
        }
        return now < slopeUntil ? skeleton.aim(player) : null;
    }

    private static boolean reload(int elapsed) {
        return elapsed >= 48 && elapsed <= 66;
    }

    Controls coverBlast(Observation player, Controls blast) {
        var shot = incoming(player);
        if (shot == null && skeleton != null && player.tick() - skeletonSeen <= 10 && skeleton.distance(player) < 8) {
            shot = skeleton.aim(player);
        }
        if (shot == null) {
            return blast;
        }
        double turn = Math.IEEEremainder(shot.yaw() - blast.yaw(), 360);
        if (Math.abs(turn) > 120) {
            return blast;
        }
        float yaw = blast.yaw() + (float) Math.clamp(turn / 2, -45, 45);
        // Keep both explosions in front when two creepers close together.
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:creeper") && entity.distance(player) < 4.6
                    && Math.abs(Math.IEEEremainder(entity.aim(player).yaw() - yaw, 360)) > 70) {
                return blast;
            }
        }
        return Controls.look(yaw, blast.pitch());
    }

    boolean ledgeReload(Observation player) {
        int now = player.tick();
        boolean finishing = mealAt >= blocked && now == lastBite + 1 && now - mealAt <= 32;
        return ledge && now - blocked >= 3 && now - blocked < 48 && now >= crowdedUntil
                && now >= closeShotUntil && now - pillagerSeen > 16 && (finishing || now - skeletonSeen <= 8)
                && player.onGround() && !player.inWater() && !player.inLava() && !player.burning()
                && skeletonBlock.y() == Pos.feet(player).y() && skeletonBlock.distance(player) < 1.3
                && skeleton.hitY() < player.y() - 1 && skeleton.distance(player) > 3
                && !skeleton.equals(player.view().targeted());
    }

    boolean safeReloadMeal(Observation player) {
        int now = player.tick();
        boolean finishing = mealAt >= blocked && now == lastBite + 1 && now - mealAt <= 32;
        boolean crit = player.health() <= 4.5;
        return skeleton != null && now - blocked >= 2 && now - blocked < 42 && now >= crowdedUntil
                && now >= closeShotUntil && now - pillagerSeen > 16
                && (finishing || now - skeletonSeen <= (crit ? 60 : 12))
                && player.onGround() && !player.inWater() && !player.inLava() && !player.burning()
                && player.health() <= 8 && player.food() < 18 && Food.ready(player) > 0
                && skeleton.distance(player) > (player.health() <= 6 && now - blocked <= 10 ? 1.8 : 3.5)
                && !skeleton.equals(player.view().targeted());
    }

    Controls reloadMeal(Observation player) {
        int now = player.tick();
        if (player.health() > 8 || player.food() >= 18 || now - blocked > 42
                || !player.menu().kind().equals("inventory") || player.menu().cursor() != null) {
            return null;
        }
        // A slot switch and a full meal must fit before the shield needs to come back up.
        if (mealAt < blocked) {
            boolean crit = player.health() <= 4.5;
            if (now - blocked > (crit ? 14 : 9) || now - skeletonSeen > (crit ? 60 : 8)) {
                return null;
            }
            var food = player.find(item -> Food.edible(item) && !Food.raw(item) && !item.equals("minecraft:golden_apple"));
            if (food == null) {
                return null;
            }
            mealAt = now;
            mealItem = food.item();
            if (food.slot() != player.selectedSlot()) {
                mealAt++;
                lastBite = now;
                return Crafting.equip(player, food.slot()).sneaking();
            }
        } else if (now != lastBite + 1 || now - mealAt >= 32 || player.inventory().stream().noneMatch(stack ->
                stack.slot() == player.selectedSlot() && stack.item().equals(mealItem))) {
            return null;
        }
        lastBite = now;
        return skeleton.aim(player).interact().sneaking();
    }

    Controls backFromLedge(Observation player) {
        int now = player.tick();
        var aim = skeleton.aim(player);
        // Switching off food can consume the entire input tick before the downward look.
        if (now == lastBite + 1) {
            return aim;
        }
        if (checkFloor == 0) {
            checkFloor = now;
            return aim.pitch(78);
        }
        if (now - checkFloor > 24 || player.horizontalCollision()) {
            return null;
        }
        if (now == checkFloor + 1) {
            for (var face : player.view().blocks()) {
                if (face.y() != skeletonBlock.y() - 1 || !face.face().equals("up")
                        || !Navigator.dryGround(face.block()) || Mining.falling(face.block())) {
                    continue;
                }
                var tile = Pos.of(face);
                if (tile.distance(player) >= 0.2 && tile.distance(player) <= 0.81
                        && Math.abs(Math.IEEEremainder(tile.aim(player).yaw() + 180 - aim.yaw(), 360)) <= 45) {
                    footing = tile;
                    break;
                }
            }
        }
        if (footing == null || footing.distance(player) > 0.81) {
            return null;
        }
        if (footing.distance(player) < 0.2) {
            // Let navigation use the new footing instead of walking straight back to the lip.
            passed = skeleton;
            passUntil = Math.min(now + 20, blocked + 48);
            footing = null;
            return aim;
        }
        for (var face : player.view().blocks()) {
            if (face.x() == footing.x() && face.z() == footing.z()
                    && (face.y() == footing.y() + 1 || face.y() == footing.y() + 2)) {
                return null;
            }
        }
        float toward = footing.aim(player).yaw();
        if (Math.abs(Math.IEEEremainder(toward + 180 - aim.yaw(), 360)) > 45 || Explore.unsafe(player, toward)) {
            return null;
        }
        return Controls.look(toward + 180, aim.pitch()).retreat();
    }

    // A shooter below a ledge can fire again during the stalled-target bypass.
    Controls skeletonShot(Observation player) {
        int now = player.tick();
        int elapsed = now - blocked;
        if (skeletonBlock == null || player.health() > 8 || now < crowdedUntil || player.inLava()
                || !player.dimension().equals("minecraft:overworld") || !player.equipped("minecraft:shield")
                || skeletonBlock.distance(player) > 2.5
                || Math.abs(skeletonBlock.y() - player.y()) > 1.5 || skeleton.distance(player) > 10) {
            return null;
        }
        // A missed arrow leaves no durability signal. Cover one more reload only after a renewed sighting.
        boolean second = ledge && skeletonSeen >= blocked + 48 && elapsed >= 108 && elapsed <= 126
                && skeletonBlock.distance(player) < 1.3 && skeleton.distance(player) > 3;
        if (!second && (elapsed < 48 || elapsed > 66)) {
            return null;
        }
        if ((!player.onGround() || player.inWater())
                && (second || now - surfaceAt > 12 || player.air() < 290 || now - skeletonSeen > 40)) {
            return null;
        }
        return skeleton.aim(player);
    }

    // Vines can hide the shooter throughout a reload. A fresh impact can renew the guard, a lodged arrow cannot.
    Controls followUp(Observation player) {
        int now = player.tick();
        int tridentElapsed = now - tridentHit;
        if (tridentThreat != null && now - tridentSeen <= 220 && tridentHitAt != null) {
            boolean tridentVisible = player.view().entities().stream().anyMatch(entity ->
                    entity.type().equals("minecraft:trident") && entity.distance(player) < 16);
            boolean closeDrowned = !tridentVisible && tridentThreat.type().equals("minecraft:drowned")
                    && tridentThreat.distance(player) <= 3.2;
            boolean waterGuard = !closeDrowned && (player.inWater() || !player.onGround() && player.y() <= 64.5)
                    && player.equipped("minecraft:shield") && player.air() >= 180
                    && (tridentVisible && tridentElapsed <= 220
                    || tridentElapsed >= 0 && tridentElapsed <= 220
                    && tridentHitAt.distance(player) <= 28 && Math.abs(tridentHitAt.y() - player.y()) <= 4
                    && (tridentElapsed <= 60 || player.health() <= 6 || now - tridentSeen <= 4
                    || tridentElapsed % 42 >= 20 || tridentElapsed % 42 <= 8));
            boolean landGuard = !closeDrowned && (tridentElapsed >= 24 && tridentElapsed <= 60
                    && tridentHitAt.distance(player) <= 6 && Math.abs(tridentHitAt.y() - player.y()) <= 3
                    || !player.inWater() && player.equipped("minecraft:shield")
                    && tridentThreat.distance(player) <= 16 && Math.abs(tridentThreat.hitY() - player.y()) <= 4
                    && tridentElapsed >= 0 && tridentElapsed <= 180
                    && (player.health() <= 10 || tridentElapsed >= 20
                    && (tridentElapsed % 42 >= 20 || tridentElapsed % 42 <= 8)));
            if (waterGuard || landGuard) {
                return tridentThreat.aim(player);
            }
        }
        int elapsed = player.tick() - crossbowHit;
        if (pillager == null || elapsed < (player.health() <= 8 ? 32 : 40) || elapsed > 74
                || player.tick() - pillagerSeen > 180 || pillager.distance(player) > 12
                || hitAt == null || hitAt.distance(player) > 4 || Math.abs(hitAt.y() - player.y()) > 2 || player.inWater()) {
            return null;
        }
        return pillager.aim(player);
    }

    Controls dodge(Observation player) {
        if (incoming(player) == null || !player.onGround()) {
            return null;
        }
        float side = Math.IEEEremainder(player.yaw() - bearing.yaw(), 360) < 0 ? -90 : 90;
        for (float offset : new float[]{side, -side}) {
            float yaw = bearing.yaw() + offset;
            double angle = Math.toRadians(yaw);
            int x = (int) Math.floor(player.x() - Math.sin(angle));
            int z = (int) Math.floor(player.z() + Math.cos(angle));
            int y = Pos.feet(player).y();
            boolean floor = false;
            for (var face : player.view().blocks()) {
                if (face.x() != x || face.z() != z) {
                    continue;
                }
                if (face.y() == y || face.y() == y + 1) {
                    floor = false;
                    break;
                }
                if (face.y() == y - 1 && face.face().equals("up") && Navigator.dryGround(face.block())) {
                    floor = true;
                }
            }
            if (floor && !Explore.unsafe(player, yaw)) {
                return Controls.look(yaw, 46).run();
            }
        }
        return null;
    }

    boolean hold(Observation player, int lastHit) {
        int now = player.tick();
        if (now < closeShotUntil) {
            return true;
        }
        boolean vulnerable = now < crowdedUntil || player.health() <= 8 || now == pillagerSeen;
        int sinceBlock = now - blocked;
        if (player.dimension().equals("minecraft:overworld") && player.health() <= 4.5
                && blocked < firstSeen && now - firstSeen < 45) {
            return true;
        }
        if (sinceBlock >= (vulnerable ? 41 : 48) && sinceBlock <= 70) {
            return true;
        }
        if (now < crowdedUntil && player.health() <= 5.0 && sinceBlock < 22) {
            return true;
        }
        // Leave time to raise the shield again before the next shot, even at melee range.
        if (now - Math.max(firstSeen, lastHit) > 54) {
            return false;
        }
        return now - firstSeen < (vulnerable ? 16 : 8) && blocked < firstSeen
                || sinceBlock < (vulnerable ? 14 : 4);
    }
}
