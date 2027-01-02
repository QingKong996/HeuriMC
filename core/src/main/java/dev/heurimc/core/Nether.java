package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;

final class Nether {
    static final int EYES = 14;
    private static final String EYE = "minecraft:ender_eye";
    private static final String PEARL = "minecraft:ender_pearl";
    private static final String POWDER = "minecraft:blaze_powder";
    private static final String ROD = "minecraft:blaze_rod";
    private static final String PORTAL = "minecraft:nether_portal";
    private final Workshop shop;
    private final Fortress fortress;
    private final Pearls pearls;
    private final Navigator navigator = new Navigator();
    private final LavaSeal seal = new LavaSeal();
    private final NetherReturn home = new NetherReturn();
    private Pos entry;
    private int departed;
    private boolean returning;
    private boolean hunting;
    private float exitYaw;
    private int turnAfter;
    private int clearAfter;
    private int exitSince;
    private int exitAfter;
    private Pos exitOrigin;
    private Pos footing;
    private int overhang;
    private Pos retreat;
    private int retreatSince;
    private int retreatAfter;
    private int alignUntil;
    private int dislodged;
    private int hitAt = -20;
    private int lastGround;
    private int lastJump = -100;
    private int grazed = -1;
    private int catchAfter;
    private int restockAfter;
    private int lowSince;
    private int withdrawAfter;
    private double groundX, groundZ;
    private double lastX, lastY, lastZ, driftX, driftY, driftZ;
    private float health = 20;

    Nether(Combat combat, Workshop shop) {
        this.shop = shop;
        fortress = new Fortress(combat);
        pearls = new Pearls(combat, shop);
    }

    static boolean enoughRods(Observation player) {
        return player.count(EYE) + player.count(POWDER) + 2 * player.count(ROD) >= EYES;
    }

    boolean needsSpace(Observation player) {
        if (returning || player.count(EYE) >= EYES) {
            return false;
        }
        if (enoughRods(player) && player.count(EYE) + player.count(PEARL) >= EYES) {
            return !Crafting.hasSpace(player, player.count(POWDER) > 0 ? Recipe.EYE : Recipe.BLAZE_POWDER);
        }
        for (var entity : player.view().entities()) {
            String item = entity.item();
            boolean restock = item != null && entity.distance(player) < 4
                    && (GatherWood.log(item) && player.count(Crafting::planks) < 8
                    || Crafting.cobble(item) && player.count(Crafting::cobble) < 5
                    || Mining.filler(item) && player.count(Mining::filler) < 15);
            if ((ROD.equals(item) || PEARL.equals(item) || restock) && player.inventory().stream()
                    .noneMatch(s -> s.slot() < 36 && s.item().equals(item) && s.count() < s.limit())) {
                return true;
            }
        }
        return false;
    }

    void observe(Observation player) {
        if (entry == null) {
            entry = Pos.feet(player);
            exitYaw = Math.round(player.yaw() / 90) * 90;
            turnAfter = player.tick() + 42;
        }
        fortress.observe(player);
        seal.observeBreach(player);
        if (!returning) {
            pearls.noticeSupplies(player);
        }
        boolean needRods = !enoughRods(player);
        if (hunting && !needRods && player.count(EYE) + player.count(PEARL) < EYES) {
            // Vacate the spawner on the path we actually walked before looking for pearls.
            home.withdraw(player);
            fortress.backtrack(player, Pos.feet(player));
        }
        hunting = needRods;
        home.observe(player, fortress, returning);
        driftX = player.x() - lastX;
        driftY = player.y() - lastY;
        driftZ = player.z() - lastZ;
        lastX = player.x();
        lastY = player.y();
        lastZ = player.z();
        if (player.onGround() && !player.inLava()) {
            var feet = Pos.feet(player);
            // A knockback can register contact with the old lip after the center has already crossed it.
            if (player.tick() < dislodged && lastGround + 1 < player.tick() && footing != null
                    && feet.y() == footing.y() && !fortress.firm(player, feet)) {
                grazed = player.tick();
                for (var face : player.view().blocks()) {
                    var tile = Pos.of(face).offset(0, 1, 0);
                    if (tile.y() == feet.y() && face.face().equals("up") && fortress.firm(player, tile)
                            && tile.distance(player) < footing.distance(player)) {
                        footing = tile;
                    }
                }
            }
            lastGround = player.tick();
            groundX = player.x();
            groundZ = player.z();
            if (footing == null) {
                footing = feet;
            }
            if (fortress.firm(player, feet) || feet.distance(player) < 0.195 && grazed != player.tick()) {
                footing = feet;
                overhang = 0;
                retreat = null;
            } else {
                overhang++;
                if (overhang > 22 && retreat == null && player.tick() >= retreatAfter) {
                    retreat = ledge(player, feet);
                    retreatSince = player.tick();
                    alignUntil = 0;
                }
            }
        }
        boolean pushed = player.tick() - lastGround == 1 && !player.onGround()
                && Math.hypot(player.x() - groundX, player.z() - groundZ) > 0.28;
        boolean tossed = !player.onGround() && !player.inLava() && footing != null
                && player.tick() - lastGround <= 4 && player.tick() - lastJump > 5
                && Math.hypot(player.x() - groundX, player.z() - groundZ) > 0.35;
        if (!player.onGround() && !player.inLava() && footing != null
                && player.tick() - lastGround <= 14 && player.y() < footing.y() - 1.3
                && !fortress.landingBelow(player)) {
            dislodged = player.tick() + 12;
        }
        if (health > player.health() && player.tick() - lastGround < 5 && !player.inLava()) {
            hitAt = player.tick();
        }
        if ((hitAt == player.tick() || pushed || tossed) && player.tick() - lastGround < 5 && !player.inLava()) {
            dislodged = player.tick() + 28;
        }
        health = player.health();
    }

    private Pos ledge(Observation player, Pos feet) {
        if (footing != null && footing.y() == feet.y() && footing.distance(player) < 1.16
                && !footing.equals(feet)) {
            return footing;
        }
        for (var face : player.view().blocks()) {
            if (face.y() == feet.y() - 1 && Navigator.dryGround(face.block()) && !Mining.falling(face.block())
                    && Math.abs(face.x() + 0.5 - player.x()) <= 0.81
                    && Math.abs(face.z() + 0.5 - player.z()) <= 0.81) {
                var support = Pos.of(face).offset(0, 1, 0);
                if (!support.equals(feet)) {
                    return support;
                }
            }
        }
        return null;
    }

    Controls guard(Observation player, Controls action) {
        var guarded = protect(player, action);
        if (guarded.jump() && player.onGround()) {
            lastJump = player.tick();
        }
        var hit = player.view().crosshair();
        // Collecting materials can remove a block that the route still remembers as a floor.
        if (guarded.attack() && hit != null && player.view().targeted() == null) {
            fortress.mining(hit, player.tick());
        }
        return guarded;
    }

    private Controls protect(Observation player, Controls action) {
        if (grazed >= 0 && player.tick() - grazed < 24 && player.onGround() && !player.inLava()
                && footing != null && footing.y() == Pos.feet(player).y()) {
            double distance = footing.distance(player);
            var center = footing.aim(player);
            // A shielded landing can leave only the edge of the player's feet on the rescue block.
            boolean closeMelee = player.view().entities().stream().anyMatch(entity -> entity.distance(player) < 2.6
                    && (entity.type().equals("minecraft:wither_skeleton")
                    || entity.type().equals("minecraft:piglin_brute")
                    || entity.type().equals("minecraft:enderman")));
            if (distance <= 0.24) {
                grazed = -1;
            } else if (!closeMelee && distance < 0.88 && fortress.firm(player, footing) && guarding(player, action)
                    && !action.forward() && !action.backward() && !action.jump()
                    && Math.abs(Math.IEEEremainder(action.yaw() - center.yaw(), 360)) < 25) {
                action = action.move(true, false).sneaking();
            } else if (!closeMelee && player.tick() == grazed && distance < 1.7) {
                return center.pitch(62).move(true, false).sneaking();
            }
        }
        if (footing != null && !player.inLava() && !player.onGround() && player.tick() < dislodged
                && player.y() >= footing.y() - 16 && player.tick() - lastGround <= 23) {
            var below = new Pos((int) Math.floor(player.x()), footing.y(), (int) Math.floor(player.z()));
            boolean blasted = driftY < -0.15 && player.y() < footing.y() + 0.15 && player.tick() - hitAt <= 10;
            boolean overGround = !blasted && player.y() >= footing.y() - 0.05
                    && (fortress.firm(player, below) || fortress.landingBelow(player));
            // Counter the first impulse while the player is still above the last bit of floor.
            if (overGround && player.tick() - hitAt <= 5 && driftY > 0 && !action.attack()
                    && (player.x() - groundX) * driftX + (player.z() - groundZ) * driftZ > 0.025) {
                var landing = new Pos((int) Math.floor(player.x() + 3 * driftX), footing.y(),
                        (int) Math.floor(player.z() + 3 * driftZ));
                if (!fortress.firm(player, landing) && !fortress.firm(player, landing.offset(0, -1, 0))
                        && fortress.firm(player, footing) && !fortress.minedGap(player, footing)) {
                    return footing.aim(player).pitch(52).run();
                }
            }
            if (!blasted && player.y() >= footing.y() - 0.05 && footing.distance(player) < 2.2
                    && player.equipped("minecraft:shield") && (action.use() || action.attack())
                    && player.view().entities().stream().anyMatch(e -> e.type().equals("minecraft:hoglin")
                    && e.distance(player) < 5.0)) {
                return action;
            }
            if (overGround && (footing.distance(player) <= 0.22 || player.equipped("minecraft:shield")
                    && (action.use() || action.attack() || action.hotbar() >= 0 || action.click() != null
                    || !action.forward() && !action.backward() && footing.distance(player) < 1.45))) {
                return action;
            }
            if (!overGround && player.y() >= footing.y() - 0.6 && footing.distance(player) < 1.6
                    && player.equipped("minecraft:shield") && (action.use() || action.attack())
                    && Math.abs(Math.IEEEremainder(action.yaw() - footing.aim(player).yaw(), 360)) < 68
                    && player.view().entities().stream().anyMatch(entity -> entity.type().equals("minecraft:fireball")
                    && entity.distance(player) < 7)) {
                return action.move(true, false);
            }
            if (!overGround && (footing.distance(player) > 0.54 || player.y() < footing.y() - 0.35)) {
                var rescue = catchEdge(player, action);
                if (rescue != null) {
                    return rescue;
                }
            }
            return footing.aim(player).pitch(48).run();
        }
        if (!player.onGround() || player.inLava()) {
            return action;
        }
        var here = Pos.feet(player);
        double angle = Math.toRadians(action.yaw());
        if (!action.jump() && (action.forward() || action.backward())) {
            // Sneaking stops at a ledge, but cannot stop a step into a spreading stream.
            double stride = (action.sneak() ? 0.13 : 0.32) * (action.forward() ? 1 : -1);
            double dx = -stride * Math.sin(angle);
            double dz = stride * Math.cos(angle);
            for (var face : player.view().blocks()) {
                if (face.y() != here.y() || !face.block().equals("minecraft:lava")) {
                    continue;
                }
                double x = face.x() + 0.5 - player.x();
                double z = face.z() + 0.5 - player.z();
                if (Math.abs(x - dx) < 0.805 && Math.abs(z - dz) < 0.805
                        && (Math.abs(x) >= 0.805 || Math.abs(z) >= 0.805)) {
                    fortress.backtrack(player, here);
                    return action.move(false, false).sneaking();
                }
            }
        }
        if (action.sneak() && !action.jump()) {
            return action;
        }
        if (action.jump()) {
            if (action.forward() || action.backward()) {
                double stride = action.forward() ? 1 : -1;
                var landing = new Pos((int) Math.floor(player.x() - stride * Math.sin(angle)), here.y(),
                        (int) Math.floor(player.z() + stride * Math.cos(angle)));
                if (fortress.minedGap(player, landing) || fortress.minedGap(player, here)
                        && !fortress.firm(player, landing) && !fortress.firm(player, landing.offset(0, 1, 0))) {
                    return landing.aim(player).pitch(68).sneaking();
                }
            }
            return action;
        }
        double step = action.forward() ? 0.65 : action.backward() ? -0.65 : 0;
        int x = (int) Math.floor(player.x() - step * Math.sin(angle));
        int z = (int) Math.floor(player.z() + step * Math.cos(angle));
        var next = new Pos(x, here.y(), z);
        if (fortress.firm(player, next) || step != 0 && fortress.firm(player, next.offset(0, -1, 0))
                || action.forward() && fortress.steppingDown(player, next)) {
            return action;
        }
        return action.sneaking();
    }

    private static boolean guarding(Observation player, Controls action) {
        return action.use() && player.equipped("minecraft:shield")
                && player.inventory().stream().anyMatch(held -> held.slot() == player.selectedSlot()
                && (held.item().endsWith("_sword") || held.item().endsWith("_pickaxe")));
    }

    private Controls catchEdge(Observation player, Controls action) {
        if (player.menu().cursor() != null || !player.menu().kind().equals("inventory")) {
            return null;
        }
        var stack = player.find(Mining::filler);
        if (stack == null) {
            stack = player.find(Crafting::planks);
        }
        for (var held : player.inventory()) {
            if (held.slot() == player.selectedSlot() && (Mining.filler(held.item()) || Crafting.planks(held.item()))) {
                stack = held;
                break;
            }
        }
        if (stack == null) {
            return null;
        }
        Pos support = null;
        Pos landing = null;
        double best = 2.75;
        for (var face : player.view().blocks()) {
            double above = player.y() - (face.y() + 1);
            if (above < -0.001 || above > 2.45 || face.face().equals("up") || face.face().equals("down")
                    || !Navigator.dryGround(face.block()) || Mining.falling(face.block())) {
                continue;
            }
            var cell = Pos.adjacent(face);
            if (driftY < -0.1) {
                // A low wall can still be in reach of the hand after the feet can no longer land on it.
                double ticks = Math.ceil((Math.sqrt(driftY * driftY + 0.16 * above) + driftY) / 0.08);
                double span = 0.8 + 0.015 * ticks * (ticks + 1);
                if (Math.abs(cell.x() + 0.5 - player.x() - ticks * driftX) > span
                        || Math.abs(cell.z() + 0.5 - player.z() - ticks * driftZ) > span) {
                    continue;
                }
            }
            double horizontal = Math.hypot(cell.x() + 0.5 - player.x() - driftX,
                    cell.z() + 0.5 - player.z() - driftZ);
            double score = horizontal + 0.18 * above;
            if (score >= best || fortress.firm(player, cell.offset(0, 1, 0))) {
                continue;
            }
            double reach = Math.hypot(Math.hypot((face.x() + cell.x() + 1) * 0.5 - player.x(),
                    (face.z() + cell.z() + 1) * 0.5 - player.z()), player.eyeY() - face.y() - 0.64);
            if (reach < 4.42) {
                support = Pos.of(face);
                landing = cell;
                best = score;
            }
        }
        var anchor = Pos.aim(player, footing.x() + 0.5, player.y() - 1, footing.z() + 0.5);
        if (support == null) {
            if (player.tick() < catchAfter) {
                return null;
            }
            // A raised shield slows steering. First arrest an outward shove past the last foothold.
            double outward = (player.x() - footing.x() - 0.5) * driftX
                    + (player.z() - footing.z() - 0.5) * driftZ;
            if (outward > 0.07 && player.y() >= footing.y() - 0.1 && player.tick() - lastGround <= 10) {
                return anchor.pitch(56).run();
            }
            if (guarding(player, action) && player.y() >= footing.y() + 0.05
                    && footing.distance(player) < 0.72 && outward <= 0.02
                    && Math.abs(Math.IEEEremainder(action.yaw() - anchor.yaw(), 360)) < 55) {
                return action.move(true, false);
            }
            var steer = anchor.pitch(56).run();
            if (stack.slot() == player.selectedSlot()) {
                return steer;
            }
            if (stack.slot() < 9) {
                return steer.select(stack.slot());
            }
            return outward > 0.04 ? steer : Crafting.equip(player, stack.slot());
        }
        // Aim straight back at the exposed side to avoid carrying lateral speed past a narrow bridge.
        double x = support.x() == landing.x() ? Math.clamp(player.x(), support.x() + 0.1, support.x() + 0.9)
                : (support.x() + landing.x() + 1) * 0.5;
        double z = support.z() == landing.z() ? Math.clamp(player.z(), support.z() + 0.1, support.z() + 0.9)
                : (support.z() + landing.z() + 1) * 0.5;
        var aim = Pos.aim(player, x, support.y() + 0.64, z);
        boolean towardAnchor = Math.abs(Math.IEEEremainder(aim.yaw() - anchor.yaw(), 360)) <= 65;
        // Keep steering into the visible wall between clicks, even after drifting past the old footing.
        if (player.tick() < catchAfter) {
            return towardAnchor ? aim.run() : anchor.pitch(56).run();
        }
        if (stack.slot() != player.selectedSlot()) {
            var steer = towardAnchor ? aim.run() : anchor.pitch(56).run();
            return stack.slot() < 9 ? steer.select(stack.slot()) : Crafting.equip(player, stack.slot());
        }
        // A falling player can pass the next visible wall face before another observation.
        catchAfter = player.tick() + 2;
        return towardAnchor ? aim.run().interact() : aim.interact();
    }

    private Controls leaveEdge(Observation player) {
        if (retreat == null || !player.onGround() || inside(player) || player.tick() < clearAfter) {
            return null;
        }
        var feet = Pos.feet(player);
        int age = player.tick() - retreatSince;
        if (age >= 44 || feet.y() != retreat.y() || retreat.distance(player) >= 1.16
                || retreat.distance(player) <= 0.3) {
            retreat = null;
            overhang = 0;
            retreatAfter = player.tick() + (age >= 44 ? 140 : 12);
            return null;
        }
        if (age == 0) {
            fortress.backtrack(player, retreat);
        }
        double dx = retreat.x() + 0.5 - player.x();
        double dz = retreat.z() + 0.5 - player.z();
        if (player.horizontalCollision() && age >= 2 && player.tick() >= alignUntil) {
            alignUntil = player.tick() + 7;
        }
        if (player.tick() < alignUntil && Math.min(Math.abs(dx), Math.abs(dz)) > 0.065) {
            boolean alongX = Math.abs(dx) < Math.abs(dz);
            return Pos.aim(player, player.x() + (alongX ? dx : 0), retreat.y(),
                    player.z() + (alongX ? 0 : dz)).move(true, false).sneaking();
        }
        if (age >= 14 && Math.abs(feet.x() - retreat.x()) + Math.abs(feet.z() - retreat.z()) == 1) {
            var floor = feet.offset(0, -1, 0);
            var support = retreat.offset(0, -1, 0);
            var stack = player.find(Mining::filler);
            if (stack != null && player.view().blocks().stream().anyMatch(face -> support.matches(face)
                    && Navigator.dryGround(face.block()) && floor.equals(Pos.adjacent(face)))) {
                if (stack.slot() != player.selectedSlot()) {
                    return Crafting.equip(player, stack.slot()).sneaking();
                }
                var aim = Pos.aim(player, (feet.x() + retreat.x() + 1) * 0.5, feet.y() - 0.28,
                        (feet.z() + retreat.z() + 1) * 0.5).sneaking();
                var hit = player.view().crosshair();
                return support.matches(hit) && floor.equals(Pos.adjacent(hit)) ? aim.interact() : aim;
            }
        }
        return retreat.aim(player).move(true, false).sneaking();
    }

    Controls sealBreach(Observation player) {
        return seal.place(player);
    }

    Controls step(Observation player) {
        var protection = seal.step(player);
        if (protection == null) {
            protection = leaveEdge(player);
        }
        var action = protection != null ? protection : progress(player);
        if (seal.reopens(player, action)) {
            fortress.backtrack(player, Pos.feet(player));
            return Controls.look(player.yaw() + 90, 18).sneaking();
        }
        seal.watch(player, action);
        return action;
    }

    private Controls progress(Observation player) {
        if (!returning) {
            var leave = exit(player);
            if (leave != null) {
                return leave;
            }
        }
        if (departed == 0) {
            departed = player.tick();
        }
        int eyes = player.count(EYE);
        boolean enoughRods = enoughRods(player);
        if (eyes + player.count(PEARL) >= EYES && enoughRods) {
            if (eyes < EYES) {
                return shop.craft(player, player.count(POWDER) > 0 ? Recipe.EYE : Recipe.BLAZE_POWDER);
            }
            var pack = shop.pack(player);
            if (pack != null) {
                return pack;
            }
            if (player.tick() < departed + 310) {
                var gate = home.gate();
                return gate == null ? navigator.wander(player) : gate.aim(player);
            }
            returning = true;
            return home.step(player, fortress);
        }
        if (home.withdrawing()) {
            return home.step(player, fortress);
        }
        if (player.count(Mining::filler) > 3 || player.count(Crafting::planks) > 8 || GatherWood.logs(player) > 0) {
            lowSince = 0;
        } else if (lowSince == 0) {
            lowSince = player.tick();
        }
        boolean hunt = !enoughRods;
        if (player.tick() >= restockAfter && !pearls.committed(player) && !fortress.moving(player)
                && fortress.needsBoards(player) && !player.burning() && !Combat.immediateThreat(player)
                && Crafting.canCraft(player, Recipe.PLANKS)) {
            restockAfter = player.tick() + 24;
            return shop.craft(player, Recipe.PLANKS).sneaking();
        }
        boolean needGoldBoots = player.inventory().stream().noneMatch(stack ->
                stack.slot() >= 36 && stack.slot() < 40 && stack.item().startsWith("minecraft:golden_"))
                && (player.count("minecraft:golden_boots") > 0
                || player.count("minecraft:gold_ingot") >= 4
                || player.count("minecraft:gold_nugget") >= 36
                || !fortress.moving(player) && pearls.wantsGoldBoots(player));
        if (!pearls.committed(player) && !needGoldBoots && fortress.close(player, hunt)
                && !(hunt && fortress.scouting(player) && pearls.opportunity(player))) {
            return fortress.step(player, hunt);
        }
        var gather = pearls.step(player, enoughRods);
        if (gather != null) {
            return gather;
        }
        // If no way off a depleted crossing is visible, retrace known steps to a new supply site.
        if (lowSince > 0 && player.tick() - lowSince > 350 && player.tick() >= withdrawAfter
                && !pearls.committed(player) && fortress.scouting(player) && !player.burning()
                && fortress.firm(player, Pos.feet(player)) && !Combat.immediateThreat(player)) {
            withdrawAfter = player.tick() + 1500;
            home.withdraw(player);
            if (home.withdrawing()) {
                fortress.backtrack(player, Pos.feet(player));
                return home.step(player, fortress);
            }
        }
        return fortress.step(player, hunt);
    }

    private static boolean inside(Observation player) {
        for (var face : player.view().blocks()) {
            if (PORTAL.equals(face.block()) && Math.abs(face.x() + 0.5 - player.x()) < 0.71
                    && Math.abs(face.z() + 0.5 - player.z()) < 0.71 && Math.abs(face.y() - player.eyeY()) <= 1) {
                return true;
            }
        }
        return false;
    }

    Controls exit(Observation player) {
        int now = player.tick();
        if (now < exitAfter) {
            return null;
        }
        if (inside(player)) {
            if (exitSince == 0 || exitOrigin != null && exitOrigin.distance(player) > 3.0) {
                exitSince = now;
                exitOrigin = Pos.feet(player);
            }
            if (now - exitSince > 140) {
                exitAfter = now + 400;
                clearAfter = 0;
                exitSince = 0;
                exitOrigin = null;
                return null;
            }
            clearAfter = now + 21;
        } else if (now >= clearAfter) {
            if (exitOrigin != null && exitOrigin.distance(player) > 3.0 || now >= clearAfter + 120) {
                exitSince = 0;
                exitOrigin = null;
            }
            return null;
        }
        if (now >= turnAfter || player.horizontalCollision()
                || Explore.unsafe(player, exitYaw)) {
            exitYaw = (exitYaw + 90) % 360;
            turnAfter = now + 33;
        }
        departed = 0;
        return Controls.look(exitYaw, 43).move(!Explore.unsafe(player, exitYaw), false).sneaking();
    }
}
