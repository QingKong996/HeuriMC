package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;
import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

final class Pearls {
    private static final String PEARL = "minecraft:ender_pearl";
    private static final String INGOT = "minecraft:gold_ingot";
    private static final String NUGGET = "minecraft:gold_nugget";
    private static final String ORE = "minecraft:nether_gold_ore";
    private static final String ITEM = "minecraft:item";
    private static final String PIGLIN = "minecraft:piglin";
    private static final String ENDERMAN = "minecraft:enderman";
    private static final String BOOTS = "minecraft:golden_boots";
    private static final String WARPED = "minecraft:warped_nylium";
    private static final String STICK = "minecraft:stick";
    private static final double REACH = 2.95;

    private record Mark(String kind, Pos at) {
        boolean near(Mark other) {
            if (other == null || !kind.equals(other.kind)) {
                return false;
            }
            int radius = PIGLIN.equals(kind) || ENDERMAN.equals(kind) ? 3 : 1;
            return Math.abs(at.x() - other.at.x()) <= radius
                    && Math.abs(at.z() - other.at.z()) <= radius
                    && Math.abs(at.y() - other.at.y()) <= 2;
        }
    }

    private record Contact(SeenEntity hit, int seen, int count) {
        Mark mark() {
            String kind = ITEM.equals(hit.type()) ? hit.item() : hit.type();
            return new Mark(kind, new Pos(
                    (int) Math.floor(hit.hitX()),
                    (int) Math.floor(hit.hitY()),
                    (int) Math.floor(hit.hitZ())));
        }
    }

    private static final class Roof {
        final Pos origin;
        final SeenEntity sighting;
        final int until;
        int dx;
        int dz;
        int turns;
        int part;
        int placeAfter;

        Roof(Pos origin, SeenEntity sighting, int until) {
            this.origin = origin;
            this.sighting = sighting;
            this.until = until;
        }
    }

    private final Combat combat;
    private final Workshop shop;
    private final Navigator navigator = new Navigator();
    private final Map<Mark, Contact> contacts = new HashMap<>();
    private final Map<Mark, Integer> retry = new HashMap<>();
    private final Map<Pos, Integer> hazards = new HashMap<>();

    private int now;
    private float health = 20;
    private Mark goal;
    private double best;
    private int progress;
    private int deadline;

    private Mark enemy;
    private int fightUntil;
    private int lastStrike;
    private int huntAfter;
    private int sweepUntil;

    private Mark offer;
    private int tradeTick = -1000;
    private int ingotsBeforeTrade;
    private int tradeAfter;
    private float tradeYaw;

    private BlockFace ore;
    private int mineAfter;
    private int survey;
    private boolean digging;
    private int workUntil;
    private int craftAfter;
    private int equipAfter;

    private Pos camp;
    private int campUntil;
    private Roof roof;
    private int buildAfter;
    private Pos warped;
    private int warpedUntil;
    private int scanAfter;
    private int scan;

    private int escapeUntil;
    private double escapeX;
    private double escapeZ;

    Pearls(Combat combat, Workshop shop) {
        this.combat = combat;
        this.shop = shop;
    }

    Controls step(Observation player, boolean searching) {
        now = player.tick();
        if (player.count(PEARL) + player.count("minecraft:ender_eye") >= Nether.EYES) {
            return null;
        }
        observe(player);
        var piglin = closest(player, PIGLIN);
        var enderman = closest(player, ENDERMAN);
        var drop = closest(player, ITEM);

        if (health > player.health()) {
            mineAfter = now + 180;
            tradeAfter = now + 180;
            offer = null;
            tradeTick = -1000;
            ore = null;
            roof = null;
            if (piglin != null && piglin.seen() == now && piglin.hit().distance(player) < 7) {
                escape(player, piglin.hit());
            }
        }
        health = player.health();

        if (now < escapeUntil) {
            return travel(player, escapeX, escapeZ, 0.8);
        }
        if (enemy != null) {
            var action = fight(player, enderman);
            if (action != null) {
                return action;
            }
        }
        if (offer != null) {
            if (player.count(INGOT) < ingotsBeforeTrade) {
                offer = null;
                sweepUntil = tradeTick + 155;
            } else if (now - tradeTick < 15) {
                return Controls.look(tradeYaw, 25);
            } else {
                ignore(offer, 180);
                offer = null;
                tradeTick = -1000;
            }
        }
        if (drop != null && (PEARL.equals(drop.hit().item()) || now - tradeTick >= 110)) {
            return collect(player, drop);
        }
        if (now - tradeTick < 110) {
            return Controls.look(tradeYaw, 28);
        }
        if (now < sweepUntil) {
            return sweep(player);
        }
        if (roof != null) {
            return build(player);
        }
        if (workUntil != 0) {
            var action = craft(player);
            if (action != null) {
                return guard(player, action);
            }
        }
        boolean armed = player.find(item -> item.endsWith("_sword")) != null;
        boolean healthy = health >= 15 && player.food() >= 12;
        if (camp != null) {
            SeenEntity nearEnder = null;
            double nearDist = 7.5;
            for (var entity : player.view().entities()) {
                if (ENDERMAN.equals(entity.type()) && entity.distance(player) < nearDist) {
                    nearDist = entity.distance(player);
                    nearEnder = entity;
                }
            }
            if (nearEnder != null) {
                campUntil = Math.max(campUntil, now + 140);
            }
            if (now >= campUntil || camp.distance(player) > 9 || Math.abs(camp.y() - player.y()) > 1.2) {
                camp = null;
            } else if (armed) {
                if (camp.distance(player) > 0.35) {
                    return travel(player, camp.x() + 0.5, camp.z() + 0.5, 0.22);
                }
                if (nearEnder != null && nearDist < 4.2) {
                    if (nearDist <= REACH && nearEnder.equals(player.view().targeted())) {
                        var action = combat.strike(player, nearEnder).move(false, false);
                        if (action.attack()) {
                            lastStrike = now;
                            campUntil = Math.max(campUntil, now + 260);
                        }
                        return action;
                    }
                    var equip = Combat.arm(player);
                    return equip != null ? equip : nearEnder.aim(player).sneaking();
                }
                if (healthy && enderman != null && now >= huntAfter) {
                    return hunt(player, enderman);
                }
                return Controls.look(player.yaw() + 40, 12).sneaking();
            }
        }
        var equip = wearGold(player);
        if (equip != null) {
            return equip;
        }
        if (piglin != null && now >= tradeAfter && wearingGold(player)
                && health >= 12 && player.count(INGOT) > 0 && Backpack.occupied(player) < 36) {
            return barter(player, piglin);
        }
        if (enderman != null && armed && healthy && now >= huntAfter) {
            boolean armored = player.inventory().stream().anyMatch(stack ->
                    stack.slot() == 38 && stack.item().endsWith("_chestplate"));
            if (searching && now >= buildAfter && player.onGround()
                    && player.count(Mining::filler) >= 15) {
                roof = new Roof(Pos.feet(player), enderman.hit(), now + 105);
                return build(player);
            }
            if (armored && health >= 17
                    && (player.equipped("minecraft:shield") || enderman.hit().distance(player) <= REACH)) {
                return hunt(player, enderman);
            }
        }
        var work = craft(player);
        if (work != null) {
            return guard(player, work);
        }
        if (!searching) {
            return null;
        }
        var mining = mine(player);
        if (mining != null) {
            return mining;
        }
        return search(player);
    }

    private void observe(Observation player) {
        retry.values().removeIf(until -> until <= now);
        hazards.values().removeIf(until -> until <= now);
        contacts.values().removeIf(contact -> {
            var hit = contact.hit();
            int lifetime = PIGLIN.equals(hit.type()) ? 500
                    : ITEM.equals(hit.type()) ? 220 : 85;
            return now - contact.seen() > lifetime
                    || ITEM.equals(hit.type()) && hit.distance(player) < 3
                    && player.count(hit.item()) > contact.count();
        });
        for (var face : player.view().blocks()) {
            remember(player, face);
        }
        if (player.view().crosshair() != null) {
            remember(player, player.view().crosshair());
        }
        for (var entity : player.view().entities()) {
            remember(player, entity);
        }
        if (player.view().targeted() != null) {
            remember(player, player.view().targeted());
        }
    }

    private void remember(Observation player, BlockFace face) {
        var at = Pos.of(face);
        String block = face.block();
        if (Mining.liquid(block) || Mining.falling(block)
                || block.equals("minecraft:magma_block")
                || block.equals("minecraft:fire") || block.equals("minecraft:soul_fire")) {
            hazards.put(at, now + 100);
        } else {
            hazards.remove(at);
        }
        if (WARPED.equals(block) && face.face().equals("up")
                && Math.abs(face.y() + 1 - player.y()) <= 2
                && at.distance(player) >= 7 && at.distance(player) <= 28
                && !ignored(new Mark(WARPED, at))
                && (warped == null || now >= warpedUntil
                || at.distance(player) + 3 < warped.distance(player))) {
            warped = at;
            warpedUntil = now + 300;
        }
    }

    private void remember(Observation player, SeenEntity entity) {
        String type = entity.type();
        String item = entity.item();
        if (PIGLIN.equals(type) && entity.distance(player) < 22) {
            mineAfter = now + 140;
            if (ore != null && ORE.equals(ore.block())) {
                ore = null;
            }
        }
        if (ITEM.equals(type)) {
            boolean needString = "minecraft:string".equals(item) && player.count("minecraft:bow") == 0
                    && player.count("minecraft:string") < 3;
            boolean needArrows = "minecraft:spectral_arrow".equals(item) && Supplies.arrowBatches(player) > 0;
            if (item == null || !(PEARL.equals(item) || INGOT.equals(item)
                    || NUGGET.equals(item) || needString || needArrows
                    || Crafting.cobble(item) || Crafting.accepts('L', item)
                    || Mining.filler(item) && player.count(Mining::filler) < 15)) {
                return;
            }
        } else if (!PIGLIN.equals(type) && !ENDERMAN.equals(type)) {
            return;
        }
        var contact = new Contact(entity, now, item == null ? 0 : player.count(item));
        contacts.put(contact.mark(), contact);
    }

    private Contact closest(Observation player, String type) {
        Contact choice = null;
        double lowest = Double.POSITIVE_INFINITY;
        for (var contact : contacts.values()) {
            var hit = contact.hit();
            var mark = contact.mark();
            if (!type.equals(hit.type()) || ignored(mark)) {
                continue;
            }
            double distance = hit.distance(player);
            double height = hit.hitY() - player.y();
            if (distance > (PIGLIN.equals(type) ? 25 : 21)
                    || height < -1.5 || height > (ENDERMAN.equals(type) ? 3.8 : 2.8)) {
                continue;
            }
            double score = distance + 1.5 * Math.abs(height - 1)
                    + Math.min(12, (now - contact.seen()) * 0.18);
            if (contact.seen() == now) {
                score -= 5;
            }
            if (hit.equals(player.view().targeted()) && distance <= REACH) {
                score -= 8;
            }
            if (mark.near(goal)) {
                score -= 4;
            }
            if (mark.near(enemy)) {
                score -= 9;
            }
            if (PEARL.equals(hit.item())) {
                score -= 64;
            }
            if (score < lowest) {
                lowest = score;
                choice = contact;
            }
        }
        return choice;
    }

    private boolean ignored(Mark mark) {
        return retry.keySet().stream().anyMatch(mark::near);
    }

    private void ignore(Mark mark, int duration) {
        retry.put(mark, now + duration);
        contacts.keySet().removeIf(mark::near);
        goal = null;
        navigator.reset();
    }

    private boolean pursue(Mark mark, double distance, int limit) {
        if (!mark.near(goal)) {
            best = Double.POSITIVE_INFINITY;
            progress = now;
            deadline = now + limit;
        }
        goal = mark;
        if (distance + 0.35 < best) {
            best = distance;
            progress = now;
        }
        if (now >= deadline || now - progress > 75) {
            ignore(mark, PEARL.equals(mark.kind()) ? 45 : 200);
            return false;
        }
        return true;
    }

    private boolean floor(Observation player, Pos feet) {
        Pos ground = feet.offset(0, -1, 0);
        return player.view().blocks().stream().anyMatch(face ->
                ground.matches(face) && face.face().equals("up")
                        && Navigator.dryGround(face.block())
                        && !Mining.falling(face.block())
                        && !face.block().endsWith("_slab")
                        && !face.block().endsWith("_stairs")
                        && !face.block().equals("minecraft:soul_sand"));
    }

    private Controls build(Observation player) {
        var plan = roof;
        var stack = player.find(Mining::filler);
        if (now >= plan.until || plan.origin.distance(player) > 0.8
                || stack == null || health < 14 || player.burning()) {
            roof = null;
            buildAfter = now + 180;
            return player.still();
        }
        if (plan.dx == 0) {
            for (int dx : new int[]{-1, 1}) {
                for (int dz : new int[]{-1, 1}) {
                    Pos center = plan.origin.offset(dx, 0, dz);
                    Pos post = plan.origin.offset(2 * dx, 0, 2 * dz);
                    double facing = dx * (plan.sighting.hitX() - player.x())
                            + dz * (plan.sighting.hitZ() - player.z());
                    if (facing <= 0 && floor(player, center) && floor(player, post)
                            && !unsafe(player, center) && !unsafe(player, post)) {
                        plan.dx = dx;
                        plan.dz = dz;
                        break;
                    }
                }
                if (plan.dx != 0) {
                    break;
                }
            }
            if (plan.dx == 0) {
                if (plan.turns++ >= 5) {
                    roof = null;
                    buildAfter = now + 120;
                    return player.still();
                }
                return Controls.look(player.yaw() + 90, 47);
            }
        }
        if (plan.part == 11) {
            camp = plan.origin.offset(plan.dx, 0, plan.dz);
            campUntil = now + 260;
            roof = null;
            goal = null;
            navigator.reset();
            return player.still();
        }
        int index = Math.max(0, plan.part - 2);
        int column = index % 3;
        int row = index / 3;
        Pos fill = plan.origin.offset((2 - column) * plan.dx,
                Math.min(2, plan.part), (2 - row) * plan.dz);
        Pos anchor = plan.part <= 2 ? fill.offset(0, -1, 0)
                : column == 0 ? fill.offset(0, 0, plan.dz)
                : fill.offset(plan.dx, 0, 0);
        var cross = player.view().crosshair();
        if (fill.matches(cross) && Mining.filler(cross.block())) {
            plan.part++;
            return player.still();
        }
        if (unsafe(player, fill)) {
            roof = null;
            buildAfter = now + 180;
            return player.still();
        }
        var equip = Mining.equip(player, stack);
        if (equip != null) {
            return equip;
        }
        if (plan.part != 2 && !player.onGround()) {
            return player.still();
        }
        double y = plan.part <= 2 ? fill.y() : fill.y() + 0.07;
        var aim = Pos.aim(player, (anchor.x() + fill.x() + 1) * 0.5, y,
                (anchor.z() + fill.z() + 1) * 0.5);
        if (plan.part == 2 && player.eyeY() <= fill.y() + 0.05) {
            return aim.move(false, player.onGround());
        }
        if (anchor.matches(cross) && fill.equals(Pos.adjacent(cross))
                && player.view().targeted() == null && now >= plan.placeAfter
                && !Mining.liquid(cross.block())) {
            plan.placeAfter = now + 4;
            return player.still().interact();
        }
        return aim;
    }

    private Controls hunt(Observation player, Contact contact) {
        var hit = contact.hit();
        double distance = hit.distance(player);
        if ((camp == null || distance > 5.0) && !pursue(contact.mark(), distance, 190)) {
            return sweep(player);
        }
        boolean visible = contact.seen() == now;
        boolean targeted = visible && hit.equals(player.view().targeted());
        if (targeted && distance <= REACH) {
            if (crowded(player, hit)) {
                ignore(contact.mark(), 100);
                return sweep(player);
            }
            var action = combat.strike(player, hit).move(false, false);
            if (action.attack()) {
                enemy = contact.mark();
                fightUntil = now + 300;
                lastStrike = now;
            }
            return action;
        }
        if (camp != null) {
            if (!visible) {
                return Controls.look(player.yaw() + 40, 12).sneaking();
            }
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            if (distance < 3.3) {
                return hit.aim(player);
            }
            double eye = camp.y() + 2.55;
            return Pos.aim(player, hit.hitX(), eye, hit.hitZ()).sneaking();
        }
        if (distance > 3.1) {
            return travel(player, hit.hitX(), hit.hitZ(), 1.9);
        }
        return visible ? hit.aim(player) : sweep(player);
    }

    private Controls fight(Observation player, Contact contact) {
        boolean armed = player.find(item -> item.endsWith("_sword")) != null;
        if (!armed || health < 10 || now >= fightUntil) {
            var old = enemy;
            enemy = null;
            huntAfter = now + 160;
            ignore(old, 180);
            if (contact != null && contact.seen() == now) {
                escape(player, contact.hit());
                return Controls.look(contact.hit().aim(player).yaw() + 180, 35);
            }
            return sweep(player);
        }
        if (contact != null && contact.seen() == now && contact.mark().near(enemy)) {
            var hit = contact.hit();
            double distance = hit.distance(player);
            if (crowded(player, hit)) {
                enemy = null;
                huntAfter = now + 120;
                escape(player, hit);
                return Controls.look(hit.aim(player).yaw() + 180, 35);
            }
            if (distance <= REACH && hit.equals(player.view().targeted())) {
                var action = combat.strike(player, hit).move(false, false);
                if (action.attack()) {
                    lastStrike = now;
                    enemy = contact.mark();
                    if (camp != null) {
                        campUntil = now + 320;
                    }
                }
                return action;
            }
            if (distance <= 3.3 && now - lastStrike < 45) {
                return hit.aim(player);
            }
        }
        var drop = closest(player, ITEM);
        if (drop != null && PEARL.equals(drop.hit().item()) || now - lastStrike >= 45) {
            var old = enemy;
            enemy = null;
            ignore(old, 35);
            sweepUntil = now + 32;
            return null;
        }
        return Controls.look(player.yaw() + 45, 17).sneaking();
    }

    private boolean crowded(Observation player, SeenEntity target) {
        return player.view().entities().stream().anyMatch(entity ->
                !ITEM.equals(entity.type()) && !ENDERMAN.equals(entity.type())
                        && Math.hypot(entity.hitX() - target.hitX(), entity.hitZ() - target.hitZ()) < 2.2);
    }

    private Controls collect(Observation player, Contact contact) {
        var hit = contact.hit();
        double distance = Math.hypot(hit.hitX() - player.x(), hit.hitZ() - player.z());
        double height = Math.abs(hit.hitY() - player.y());
        if (!pursue(contact.mark(), distance + height, 180)) {
            return sweep(player);
        }
        if (distance < 0.55 && height < 1.3) {
            if (now - contact.seen() > 12) {
                ignore(contact.mark(), 20);
            }
            return Controls.look(player.yaw() + 35, 68);
        }
        if (distance < 1.3 && height > 1.6) {
            ignore(contact.mark(), 70);
            return sweep(player);
        }
        return travel(player, hit.hitX(), hit.hitZ(), 0.25);
    }

    private Controls sweep(Observation player) {
        float pitch = now / 8 % 2 == 0 ? 34 : 65;
        return Controls.look(player.yaw() + 45, pitch).sneaking();
    }

    private Controls barter(Observation player, Contact contact) {
        var piglin = contact.hit();
        double distance = piglin.distance(player);
        if (!pursue(contact.mark(), distance, 220)) {
            return sweep(player);
        }
        if (distance > REACH) {
            return travel(player, piglin.hitX(), piglin.hitZ(), 1.8);
        }
        if (contact.seen() != now) {
            return Controls.look(player.yaw() + 40, 15);
        }
        if (!piglin.equals(player.view().targeted())) {
            return piglin.aim(player);
        }
        var ingot = player.find(INGOT::equals);
        if (ingot == null) {
            return player.still();
        }
        var equip = Mining.equip(player, ingot);
        if (equip != null) {
            return equip;
        }
        offer = contact.mark();
        tradeTick = now;
        tradeYaw = player.yaw();
        ingotsBeforeTrade = player.count(INGOT);
        goal = null;
        return player.still().interact();
    }

    private static boolean wearingGold(Observation player) {
        return player.inventory().stream().anyMatch(stack ->
                stack.slot() >= 36 && stack.slot() < 40 && stack.item().startsWith("minecraft:golden_"));
    }

    private Controls wearGold(Observation player) {
        if (wearingGold(player) || now < equipAfter
                || !player.menu().kind().equals("inventory")
                || player.menu().cursor() != null) {
            return null;
        }
        var boots = player.find(BOOTS::equals);
        if (boots == null) {
            return null;
        }
        var equip = Mining.equip(player, boots);
        if (equip != null) {
            return equip;
        }
        equipAfter = now + 40;
        return player.still().click(8, player.selectedSlot(), Controls.Input.SWAP);
    }

    private Recipe recipe(Observation player) {
        int sticks = player.count(STICK);
        int stone = player.count(Crafting::cobble);
        int planks = player.count(Crafting::planks);
        boolean table = shop.hasTable(player);
        boolean sword = player.find(item -> item.endsWith("_sword")) != null;

        Recipe result = null;
        if (!sword && (stone >= 2 || player.count("minecraft:iron_ingot") >= 2)) {
            result = sticks == 0 ? Recipe.STICKS
                    : player.count("minecraft:iron_ingot") >= 2 ? Recipe.IRON_SWORD : Recipe.STONE_SWORD;
        } else if (Mining.pickUses(player) < 35 && (stone >= 3 || planks >= 3)) {
            result = sticks < 2 ? Recipe.STICKS : stone >= 3 ? Recipe.STONE_PICK : Recipe.WOOD_PICK;
        } else if (!wearingGold(player) && player.count(BOOTS) == 0 && player.count(INGOT) >= 4) {
            result = Recipe.GOLD_BOOTS;
        } else if (player.count(NUGGET) >= 9) {
            result = Recipe.GOLD_INGOT;
        }

        if (result == null) {
            if ((!table || !sword || Mining.pickUses(player) < 35)
                    && planks < 4 && player.find(item -> Crafting.accepts('L', item)) != null) {
                return Recipe.PLANKS;
            }
            return null;
        }
        int boards = result == Recipe.STICKS ? 2 : result == Recipe.WOOD_PICK ? 3 : 0;
        if (result.needsTable() && !table) {
            boards += 4;
        }
        if (planks < boards) {
            return player.find(item -> Crafting.accepts('L', item)) != null ? Recipe.PLANKS : null;
        }
        return result.needsTable() && !table ? Recipe.TABLE : result;
    }

    private Controls craft(Observation player) {
        if (now < craftAfter) {
            return null;
        }
        var recipe = recipe(player);
        if (recipe != null) {
            if (workUntil == 0) {
                workUntil = now + 300;
            }
            if (now < workUntil) {
                return shop.craft(player, recipe);
            }
        }
        if (workUntil != 0) {
            if (now < workUntil + 100) {
                var action = shop.pack(player);
                if (action != null) {
                    return action;
                }
            }
            workUntil = 0;
            craftAfter = now + 80;
        }
        return null;
    }

    private boolean wanted(Observation player, BlockFace face) {
        String block = face.block();
        boolean pick = Mining.pick(player) != null;
        boolean sword = player.find(item -> item.endsWith("_sword")) != null;
        if (ORE.equals(block)) {
            return pick && now >= mineAfter && player.count(INGOT) < 16
                    && (shop.hasTable(player) || player.count(Crafting::planks) >= 4
                    || player.find(item -> Crafting.accepts('L', item)) != null);
        }
        if (Crafting.accepts('L', block)) {
            return (!shop.hasTable(player) || Mining.pickUses(player) < 35 || !sword)
                    && player.count(Crafting::planks) < 8
                    && player.find(item -> Crafting.accepts('L', item)) == null;
        }
        if (Crafting.cobble(block)) {
            return pick && player.count(Crafting::cobble) < 5 && (!sword || Mining.pickUses(player) < 35);
        }
        return pick && block.equals("minecraft:netherrack")
                && player.count(Mining::filler) < 15 && closest(player, ENDERMAN) != null;
    }

    private Controls mine(Observation player) {
        if (!player.onGround() || player.inLava() || player.burning() || health < 12) {
            ore = null;
            return null;
        }
        if (ore != null && !wanted(player, ore)) {
            ore = null;
        }
        if (ore == null) {
            ore = Stream.concat(Stream.ofNullable(player.view().crosshair()), player.view().blocks().stream())
                    .filter(face -> wanted(player, face))
                    .filter(face -> Math.abs(face.y() + 0.5 - player.eyeY()) < 3)
                    .filter(face -> Pos.of(face).distance(player) < 16)
                    .filter(face -> !underfoot(player, Pos.of(face)))
                    .filter(face -> !unsafe(player, Pos.of(face)))
                    .filter(face -> !ignored(new Mark(face.block(), Pos.of(face))))
                    .min(Comparator.comparingDouble(face -> Pos.of(face).distance(player)
                            + Math.abs(face.y() - player.y()) + (ORE.equals(face.block()) ? 0 : 3)))
                    .orElse(null);
            if (ore == null) {
                return null;
            }
            survey = ORE.equals(ore.block()) ? 8 : 0;
            digging = false;
        }
        Pos pos = Pos.of(ore);
        var mark = new Mark(ore.block(), pos);
        var cross = player.view().crosshair();
        boolean centered = pos.matches(cross) && ore.block().equals(cross.block());
        double distance = Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY());
        if (underfoot(player, pos) || unsafe(player, pos) || ORE.equals(ore.block()) && now < mineAfter) {
            ignore(mark, 180);
            ore = null;
            return player.still();
        }
        if (digging && !centered) {
            ore = null;
            goal = null;
            sweepUntil = now + 22;
            return sweep(player);
        }
        if (!pursue(mark, distance, 240)) {
            ore = null;
            return player.still();
        }
        if (distance > 4.1 || !centered && pos.distance(player) > 2.8) {
            return travel(player, pos.x() + 0.5, pos.z() + 0.5, 2);
        }
        if (survey > 0) {
            survey--;
            return Controls.look(player.yaw() + 45, 12);
        }
        if (centered && player.view().targeted() == null) {
            var action = Mining.breakBlock(player);
            digging |= action.attack();
            return action;
        }
        var side = Pos.adjacent(ore);
        return Pos.aim(player, (pos.x() + side.x() + 1) * 0.5,
                (pos.y() + side.y() + 1) * 0.5, (pos.z() + side.z() + 1) * 0.5);
    }

    private static boolean underfoot(Observation player, Pos pos) {
        return pos.y() < player.y() && Math.abs(pos.x() + 0.5 - player.x()) < 0.82
                && Math.abs(pos.z() + 0.5 - player.z()) < 0.82;
    }

    private boolean unsafe(Observation player, Pos pos) {
        for (var hazard : hazards.keySet()) {
            int distance = Math.abs(hazard.x() - pos.x())
                    + Math.abs(hazard.y() - pos.y())
                    + Math.abs(hazard.z() - pos.z());
            if (distance <= 1) {
                return true;
            }
        }
        return false;
    }

    private Controls search(Observation player) {
        if (now >= scanAfter && navigator.gap() == null) {
            int i = scan++;
            float pitch = i < 8 ? 7 : 32;
            if (scan == 16) {
                scan = 0;
                scanAfter = now + 80;
            }
            return Controls.look(player.yaw() + 45, pitch).sneaking();
        }
        if (warped != null && now < warpedUntil) {
            var mark = new Mark(WARPED, warped);
            double distance = warped.distance(player);
            if (distance < 2.5) {
                ignore(mark, 700);
                warped = null;
                scanAfter = now;
                return player.still();
            }
            if (pursue(mark, distance, 300)) {
                return travel(player, warped.x() + 0.5, warped.z() + 0.5, 1.5);
            }
            warped = null;
        }
        return guard(player, navigator.wander(player));
    }

    private void escape(Observation player, SeenEntity threat) {
        double yaw = Math.toRadians(threat.aim(player).yaw());
        escapeX = player.x() + Math.sin(yaw) * 12;
        escapeZ = player.z() - Math.cos(yaw) * 12;
        escapeUntil = now + 55;
        enemy = null;
        camp = null;
        roof = null;
        offer = null;
        ore = null;
        goal = null;
        tradeTick = -1000;
        navigator.reset();
    }

    private Controls travel(Observation player, double x, double z, double stop) {
        if (Math.hypot(x - player.x(), z - player.z()) <= stop) {
            return player.still();
        }
        return guard(player, navigator.toward(player, x, z, stop));
    }

    private Controls guard(Observation player, Controls action) {
        if (action == null) {
            return null;
        }
        if (action.attack() || action.use()) {
            var hit = player.view().crosshair();
            if (hit == null || player.view().targeted() != null) {
                return Controls.look(player.yaw() + 35, 48);
            }
            if (action.attack() && (ORE.equals(hit.block())
                    || hit.block().equals("minecraft:gold_block")
                    || hit.block().equals("minecraft:gilded_blackstone")
                    || underfoot(player, Pos.of(hit))
                    || unsafe(player, Pos.of(hit)))) {
                return player.still().sneaking();
            }
            if (action.use() && (Mining.liquid(hit.block())
                    || unsafe(player, Pos.adjacent(hit)))) {
                return player.still().sneaking();
            }
        }
        if (action.forward() && player.onGround() && Explore.unsafe(player, action.yaw())) {
            return Controls.look(action.yaw(), 58).sneaking();
        }
        return action;
    }
}
