package dev.heurimc.core;

import dev.heurimc.core.Crafting.Recipe;
import dev.heurimc.core.Observation.BlockFace;
import dev.heurimc.core.Observation.SeenEntity;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

final class Pearls {
    private static final String PEARL = "minecraft:ender_pearl";
    private static final String INGOT = "minecraft:gold_ingot";
    private static final String NUGGET = "minecraft:gold_nugget";
    private static final String ORE = "minecraft:nether_gold_ore";
    private static final String RACK = "minecraft:netherrack";
    private static final String WART = "minecraft:warped_wart_block";
    private static final String SHROOMLIGHT = "minecraft:shroomlight";
    private static final String ITEM = "minecraft:item";
    private static final String PIGLIN = "minecraft:piglin";
    private static final String ENDERMAN = "minecraft:enderman";
    private static final String BOOTS = "minecraft:golden_boots";
    private static final String STICK = "minecraft:stick";
    private static final String SHELTER = "shelter";
    private static final String SUPPLY = "supply";
    private static final double REACH = 2.95;

    private record Mark(String kind, Pos at) {
        boolean near(Mark other) {
            if (other == null || !kind.equals(other.kind)) {
                return false;
            }
            if (ORE.equals(kind) || SUPPLY.equals(kind) || RACK.equals(kind) || Mining.wartBlock(kind)) {
                return at.equals(other.at);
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

    private record Vein(BlockFace face, int seen) {}

    private static final class Roof {
        final Pos origin;
        final SeenEntity sighting;
        final int until;
        final Set<Pos> ceiling = new HashSet<>();
        final Set<Pos> inspected = new HashSet<>();
        int dx;
        int dz;
        int turns;
        int part;
        int placeAfter;
        int stalled;

        Roof(Pos origin, SeenEntity sighting, int until) {
            this.origin = origin;
            this.sighting = sighting;
            this.until = until;
        }

        int missing(Pos center) {
            int missing = 0;
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (!ceiling.contains(center.offset(x, 2, z))) {
                        missing++;
                    }
                }
            }
            return missing;
        }
    }

    private final Combat combat;
    private final Workshop shop;
    private final Navigator navigator = new Navigator();
    private final PearlSearch search = new PearlSearch();
    private final Map<Mark, Contact> contacts = new HashMap<>();
    private final Map<Mark, Integer> retry = new HashMap<>();
    private final Map<Pos, Integer> hazards = new HashMap<>();
    private final Map<Pos, Integer> blocked = new HashMap<>();
    private final Map<Pos, Integer> footholds = new HashMap<>();
    private final Map<Pos, Integer> cuts = new HashMap<>();
    private final Map<Pos, Vein> veins = new HashMap<>();
    private final Map<Pos, Vein> supplies = new HashMap<>();

    private int now = -1;
    private Pos lastDig;
    private int digStart;
    private int lastDigTick;
    private int interruptions;
    private float health = 20;
    private Mark goal;
    private double best;
    private int progress;
    private int deadline;

    private Mark enemy;
    private int fightUntil;
    private int recoverUntil;
    private int lastStrike;
    private int huntAfter;
    private int sweepUntil;
    private Pos pickupAt;
    private int pickupSince;
    private int pickupLast;
    private Contact lure;
    private int lureStart;
    private int lureSeen;
    private int shielding = -10;
    private int nearSince;
    private double estimatedEyeY;

    private Mark offer;
    private int tradeTick = -1000;
    private int ingotsBeforeTrade;
    private int tradeAfter;
    private int showAfter;
    private int approachUntil;
    private Pos approach;
    private float tradeYaw;

    private BlockFace ore;
    private int mineAfter;
    private SeenEntity lastPiglin;
    private int piglinUntil;
    private int survey;
    private boolean digging;
    private int supplyStarted;
    private int supplyCount;
    private int pickBefore;
    private Pos mined;
    private int gatherUntil;
    private int nuggetsBefore;
    private int workUntil;
    private int craftAfter;
    private int equipAfter;

    private Pos camp;
    private int campUntil;
    private final Map<Pos, Integer> shelters = new HashMap<>();
    private int returnUntil;
    private boolean checkCover;
    private Roof roof;
    private int buildAfter;
    private Pos supplySite;
    private int requiredBlocks;
    private Pos refuge;
    private int refugeUntil = -120;

    private int escapeUntil;
    private double escapeX;
    private double escapeZ;

    Pearls(Combat combat, Workshop shop) {
        this.combat = combat;
        this.shop = shop;
    }

    boolean committed(Observation player) {
        int tick = player.tick();
        return roof != null && tick < roof.until || lure != null || enemy != null
                || camp != null && tick < campUntil && tick < returnUntil
                || offer != null || tick < sweepUntil
                || goal != null && PEARL.equals(goal.kind()) && tick < deadline
                || refuge != null && tick < refugeUntil
                || search.bridging() || navigator.gap() != null || search.descending();
    }

    boolean opportunity(Observation player) {
        if (player.count(PEARL) + player.count("minecraft:ender_eye") >= Nether.EYES
                || !player.onGround() || player.inLava() || player.burning()) {
            return false;
        }
        if (player.view().targeted() != null || !player.view().entities().isEmpty()) {
            observe(player);
            var drop = closest(player, ITEM);
            if (drop != null && PEARL.equals(drop.hit().item())) {
                return true;
            }
            var piglin = closest(player, PIGLIN);
            if (piglin != null && piglin.seen() == now && piglin.hit().distance(player) <= REACH
                    && canBarter(player) && closest(player, ENDERMAN) == null) {
                return true;
            }
        }
        return readyToHunt(player) && search.scout(player);
    }

    private static boolean readyToHunt(Observation player) {
        return player.health() >= 15 && player.food() >= 12 && player.equipped("minecraft:shield")
                && player.find(item -> item.endsWith("_sword")) != null && Food.ready(player) >= 24;
    }

    Controls step(Observation player, boolean searching) {
        observe(player);
        var action = act(player, searching);
        var hit = player.view().crosshair();
        if (action != null && action.attack() && hit != null && player.view().targeted() == null
                && Navigator.dryGround(hit.block())) {
            Pos at = Pos.of(hit);
            boolean supply = ore != null && !ORE.equals(ore.block()) && at.matches(ore);
            var above = at.offset(0, 1, 0);
            footholds.remove(above);
            if (hit.y() <= Pos.feet(player).y() || supply) {
                cuts.put(above, now);
            }
            if (!at.equals(lastDig) || now - lastDigTick > 35) {
                lastDig = at;
                digStart = now;
                interruptions = 0;
            } else if (now - lastDigTick > 2) {
                interruptions++;
            }
            lastDigTick = now;
            // A stem takes about 60 ticks without an axe.
            if (interruptions >= 2 || now - digStart > (GatherWood.log(hit.block()) ? 75 : 55)) {
                if (supply) {
                    ignore(miningMark(ore), 600);
                } else {
                    blocked.put(lastDig, now + 2400);
                    search.turnAway(player);
                    navigator.reset();
                }
                ore = null;
                lastDig = null;
                return player.still().sneaking();
            }
        }
        return action;
    }

    private Controls act(Observation player, boolean searching) {
        if (player.count(PEARL) + player.count("minecraft:ender_eye") >= Nether.EYES) {
            if (committed(player)) {
                lure = null;
                enemy = null;
                roof = null;
                camp = null;
                refuge = null;
                offer = null;
                goal = null;
                sweepUntil = 0;
                navigator.reset();
                search.turnAway(player);
            }
            var work = craft(player);
            return work != null ? guard(player, work) : resupply(player);
        }
        searching = searching || committed(player) || readyToHunt(player) && search.scout(player);
        var piglin = closest(player, PIGLIN);
        var enderman = closest(player, ENDERMAN);
        var drop = closest(player, ITEM);

        if (health > player.health()) {
            if (searching && search.inForest(player)) {
                recoverUntil = now + 170;
            }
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
        boolean pearl = drop != null && PEARL.equals(drop.hit().item());
        boolean crossing = search.crossing(player) || search.descending() || navigator.gap() != null;
        if (pearl && enemy == null && !crossing && offer == null && roof == null && now >= recoverUntil
                && (lure == null || now - lureSeen > 8)
                && (camp == null || safePickup(player, drop))) {
            lure = null;
            if (camp != null && !checkCover) {
                returnUntil = now + 100;
                checkCover = true;
            }
            sweepUntil = now + 12;
            return collect(player, drop);
        }
        if (pearl) {
            drop = null;
        }
        if (goal != null && PEARL.equals(goal.kind())) {
            goal = null;
        }
        if (enemy != null) {
            var action = fight(player, enderman);
            if (action != null) {
                return action;
            }
        }
        if (searching && now < recoverUntil && player.onGround() && !player.burning()
                && !search.bridging() && navigator.gap() == null && !search.descending()) {
            lure = null;
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
            var scan = Controls.look(player.yaw() + 54, 20).sneaking();
            if (enderman != null && enderman.seen() == now && enderman.hit().distance(player) < 5) {
                if (enderman.hit().equals(player.view().targeted()) && enderman.hit().distance(player) <= REACH) {
                    return hunt(player, enderman);
                }
                scan = enderman.hit().aim(player).sneaking();
            }
            if (player.equipped("minecraft:shield")) {
                shielding = now;
                return scan.interact();
            }
            return scan;
        }
        boolean armed = player.find(item -> item.endsWith("_sword")) != null;
        boolean healthy = health >= 15 && player.food() >= 12;
        if (searching && roof == null && camp == null && enemy == null && lure == null && offer == null
                && !search.descending() && !search.bridging() && navigator.gap() == null && player.onGround()) {
            var back = leaveBridge(player, enderman);
            if (back != null) {
                return back;
            }
        }
        if (searching && (search.descending() || search.crossing(player)) && offer == null
                && (enderman == null || enderman.hit().distance(player) > REACH)) {
            return explore(player);
        }
        if (lure != null) {
            if (armed && health >= 12 && !player.burning()) {
                return attract(player, freshPrey(player));
            }
            lure = null;
        }
        if (offer != null) {
            if (player.count(INGOT) < ingotsBeforeTrade) {
                offer = null;
                approachUntil = 0;
                approach = null;
                sweepUntil = tradeTick + 155;
            } else if (now - tradeTick < 15) {
                return Controls.look(tradeYaw, 25);
            } else {
                ignore(offer, 180);
                offer = null;
                tradeTick = -1000;
            }
        }
        if (drop != null && now - tradeTick >= 110 && camp == null && roof == null) {
            return collect(player, drop);
        }
        if (now - tradeTick < 110) {
            return Controls.look(tradeYaw, 28);
        }
        if (camp != null && !crossing) {
            var back = returnToCover(player);
            if (back != null) {
                return back;
            }
        }
        if (now < sweepUntil) {
            return sweep(player);
        }
        if (mined != null) {
            if (now < gatherUntil && player.count(NUGGET) == nuggetsBefore && mined.distance(player) > 0.75
                    && !unsafe(player, mined) && Math.abs(mined.y() - player.y()) <= 2) {
                return travel(player, mined.x() + 0.5, mined.z() + 0.5, 0.65);
            }
            mined = null;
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
        if (searching && search.inForest(player) && player.food() < 18 && healthy && onLand(player)
                && player.onGround() && (enderman == null || enderman.hit().distance(player) > 9)
                && Food.ready(player) >= 25) {
            var meal = player.find(item -> item.startsWith("minecraft:cooked_")
                    || item.equals("minecraft:bread") || item.equals("minecraft:golden_carrot"));
            if (meal != null) {
                var select = Mining.equip(player, meal);
                return select != null ? select : Controls.look(player.yaw(), -65).interact().sneaking();
            }
        }
        var prey = armed && !crossing && now >= huntAfter && search.canHunt(player) ? freshPrey(player) : null;
        if (camp != null && armed && !crossing) {
            if (prey != null && (healthy || prey.hit().distance(player) <= REACH)) {
                return hunt(player, prey);
            }
            return Controls.look(player.yaw() + 43, 7).sneaking();
        }
        var equip = wearGold(player);
        if (equip != null) {
            return equip;
        }
        if (piglin != null && enderman == null && canBarter(player)) {
            return barter(player, piglin);
        }
        if (prey != null && healthy && player.onGround()) {
            boolean armored = player.inventory().stream().anyMatch(stack ->
                    stack.slot() == 38 && stack.item().endsWith("_chestplate"));
            double range = prey.hit().distance(player);
            if (searching && range > REACH) {
                var cover = shelters.keySet().stream()
                        .filter(site -> site.distance(player) < 7 && Math.abs(site.y() - player.y()) < 0.6)
                        .filter(site -> !ignored(new Mark(SHELTER, site)) && !unsafe(player, site))
                        .min(Comparator.comparingDouble(site -> site.distance(player))).orElse(null);
                if (cover != null) {
                    return shelter(player, cover);
                }
            }
            boolean restocked = supplySite != null && supplySite.equals(Pos.feet(player))
                    && roofBlocks(player) >= requiredBlocks;
            if (searching && (now >= buildAfter || restocked) && range > REACH
                    && !ignored(new Mark(SHELTER, Pos.feet(player)))) {
                if (onLand(player) || roomToFight(player, prey.hit())) {
                    supplySite = null;
                    roof = new Roof(Pos.feet(player), prey.hit(), now + 105);
                    return build(player);
                }
                var site = nearbySite(player);
                if (site != null && pursue(new Mark(SHELTER, site), site.distance(player), 65)) {
                    return travel(player, site.x() + 0.5, site.z() + 0.5, 0.26);
                }
            }
            if (armored && health >= 17 && range <= (searching ? 4 : 7)
                    && onLand(player) && safeArena(player)
                    && (player.equipped("minecraft:shield") || range <= REACH)) {
                return hunt(player, prey);
            }
        }
        var work = craft(player);
        if (work != null) {
            return guard(player, work);
        }
        if (!searching) {
            return resupply(player);
        }
        var mining = mine(player);
        if (mining != null) {
            return mining;
        }
        return explore(player);
    }

    private Controls resupply(Observation player) {
        boolean low = player.count(Mining::filler) < 32 || Mining.pickUses(player) < 35
                || player.find(item -> item.endsWith("_sword")) == null;
        if (!low && (wearingGold(player) || now < mineAfter || player.count(INGOT) >= 4)) {
            ore = null;
            return null;
        }
        return mine(player);
    }

    private Controls explore(Observation player) {
        var hit = player.view().crosshair();
        if (search.descending() && hit != null && player.view().targeted() == null && player.onGround()
                && Mining.vegetation(hit.block()) && hit.y() == Pos.feet(player).y()
                && Pos.of(hit).distance(player) < 1.3 && player.pitch() > 45) {
            return player.still().mine().sneaking();
        }
        boolean land = onLand(player);
        if (navigator.gap() == null && !search.patrolHere(player, land)) {
            return null;
        }
        var route = search.step(player, navigator, land, at -> walkable(player, at));
        if (search.inForest(player) && player.onGround() && route.forward() && !route.sneak()
                && !route.attack() && !route.use() && route.hotbar() < 0 && route.click() == null) {
            var equip = Combat.arm(player);
            if (equip != null) {
                return equip;
            }
        }
        if (route.forward() && !route.use() && !route.attack() && !search.descending()) {
            // A bridge step can otherwise hold a downward gaze on an enderman below.
            for (var entity : player.view().entities()) {
                if (!ENDERMAN.equals(entity.type()) || entity.distance(player) > 26) {
                    continue;
                }
                var aim = entity.aim(player);
                if (Math.cos(Math.toRadians(aim.yaw() - route.yaw())) > 0.985
                        && Math.abs(aim.pitch() - route.pitch()) < 17) {
                    route = route.pitch(aim.pitch() < 53 ? 78 : 22);
                    break;
                }
            }
        }
        return guard(player, route, search.descending());
    }

    // Walking a bridge leaves the nearby wall behind before the next idle survey.
    void noticeSupplies(Observation player) {
        if (player.onGround() && !player.inLava()
                && (player.count(Mining::filler) < 32 || !wearingGold(player) && !Combat.immediateThreat(player))) {
            observe(player);
        }
    }

    boolean wantsGoldBoots(Observation player) {
        if (wearingGold(player) || !player.onGround() || player.inLava() || player.burning()
                || player.health() < 14 || player.food() < 12 || Combat.immediateThreat(player)
                || now < mineAfter || now < piglinUntil && lastPiglin != null && lastPiglin.distance(player) <= 22) {
            return false;
        }
        if (ore != null && ORE.equals(ore.block())) {
            return true;
        }
        return veins.values().stream().anyMatch(vein -> {
            var face = vein.face();
            var pos = Pos.of(face);
            return wanted(player, face, false) && Math.abs(face.y() + 0.5 - player.eyeY()) < 3.9
                    && !underfoot(player, pos) && !unsafe(player, pos) && !ignored(miningMark(face));
        });
    }

    private void observe(Observation player) {
        if (now == player.tick()) {
            return;
        }
        now = player.tick();
        if (search.inventory(player) && camp != null && camp.distance(player) < 7
                && Math.abs(camp.y() - player.y()) <= 1.2) {
            // A drop can go straight into inventory between observations.
            returnUntil = now + 100;
            campUntil = now + 340;
            checkCover = true;
            if (lure != null && now - lureSeen > 8) {
                lure = null;
            }
            if (goal != null && PEARL.equals(goal.kind())) {
                goal = null;
            }
        }
        shelters.values().removeIf(until -> until <= now);
        retry.values().removeIf(until -> until <= now);
        hazards.values().removeIf(until -> until <= now);
        blocked.values().removeIf(until -> until <= now);
        footholds.values().removeIf(until -> until <= now);
        cuts.values().removeIf(tick -> now - tick >= 160);
        if (player.onGround() && Pos.feet(player).distance(player) < 0.19) {
            footholds.put(Pos.feet(player), now + 100);
        }
        veins.values().removeIf(vein -> now - vein.seen() > 180);
        supplies.values().removeIf(site -> now - site.seen() > 42);
        contacts.values().removeIf(contact -> {
            var hit = contact.hit();
            int lifetime = PIGLIN.equals(hit.type()) ? 500
                    : PEARL.equals(hit.item()) ? 650 : ITEM.equals(hit.type()) ? 220
                    : roof != null || camp != null ? 150 : 85;
            return now - contact.seen() > lifetime
                    || ITEM.equals(hit.type()) && hit.distance(player) < 3
                    && player.count(hit.item()) > contact.count();
        });
        boolean low = player.count(Mining::filler) < 32;
        for (var face : player.view().blocks()) {
            remember(face);
            if (low && face.y() >= player.y() - 1 && face.y() <= player.y() + 2 && !face.face().equals("up")
                    && (RACK.equals(face.block()) || face.block().equals("minecraft:basalt")
                    || face.block().equals("minecraft:blackstone") || GatherWood.log(face.block()))
                    && Pos.of(face).distance(player) < 3.25) {
                supplies.put(Pos.of(face), new Vein(face, now));
            }
            search.notice(player, face);
        }
        if (player.view().crosshair() != null) {
            remember(player.view().crosshair());
        }
        for (var entity : player.view().entities()) {
            remember(player, entity);
        }
        if (player.view().targeted() != null) {
            remember(player, player.view().targeted());
        }
    }

    private void remember(BlockFace face) {
        var at = Pos.of(face);
        String block = face.block();
        if (face.face().equals("up") && Navigator.dryGround(block) && !Mining.falling(block)
                && !block.endsWith("_slab") && !block.endsWith("_stairs") && !block.equals("minecraft:soul_sand")) {
            var above = at.offset(0, 1, 0);
            if (now - cuts.getOrDefault(above, -100) >= 5) {
                cuts.remove(above);
                footholds.put(above, now + 100);
            }
        }
        if (ORE.equals(block)) {
            veins.put(at, new Vein(face, now));
        } else {
            veins.remove(at);
        }
        if (Mining.liquid(block) || Mining.falling(block)
                || block.equals("minecraft:magma_block")
                || block.equals("minecraft:fire") || block.equals("minecraft:soul_fire")) {
            hazards.put(at, now + 100);
        } else {
            hazards.remove(at);
        }
    }

    private void remember(Observation player, SeenEntity entity) {
        String type = entity.type();
        String item = entity.item();
        if (PIGLIN.equals(type) && entity.distance(player) < 22) {
            mineAfter = now + 140;
            lastPiglin = entity;
            piglinUntil = now + 2400;
            if (ore != null && ORE.equals(ore.block())) {
                ore = null;
            }
        }
        if (ENDERMAN.equals(type) && entity.distance(player) < 46) {
            search.sighting(player, entity);
        }
        if (ITEM.equals(type)) {
            if (PEARL.equals(item)) {
                search.lowerDrop(player, entity);
            }
            boolean needString = "minecraft:string".equals(item) && player.count("minecraft:bow") == 0
                    && player.count("minecraft:string") < 3;
            boolean needArrows = "minecraft:spectral_arrow".equals(item) && Supplies.arrowBatches(player) > 0;
            if (item == null || !(PEARL.equals(item) || INGOT.equals(item)
                    || NUGGET.equals(item) || needString || needArrows
                    || Crafting.cobble(item) && player.count(Crafting::cobble) < 6
                    || Crafting.accepts('L', item) && (player.count(Crafting::planks) < 8
                    || player.count(Mining::filler) <= 7 && entity.distance(player) < 3)
                    || Mining.filler(item) && player.count(Mining::filler) < 15
                    || SHROOMLIGHT.equals(item) && player.count(Mining::filler) <= 7 && entity.distance(player) < 3
                    || WART.equals(item) && roofBlocks(player) < 12 && entity.distance(player) < 4)) {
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
            double range = ENDERMAN.equals(type) ? 46 : PIGLIN.equals(type) ? 32 : 21;
            double minHeight = PEARL.equals(hit.item()) ? -2.8 : -1.5;
            if (distance > range || ITEM.equals(type) && (height < minHeight || height > 2.8)
                    || PIGLIN.equals(type) && Math.abs(height - 1) > 5.5) {
                continue;
            }
            if (ITEM.equals(type) && !PEARL.equals(hit.item())) {
                double reach = Math.hypot(hit.hitX() - player.x(), hit.hitZ() - player.z());
                boolean material = supplyDrop(hit.item());
                if ((search.crossing(player) || navigator.gap() != null) && (material || reach >= 0.55)) {
                    continue;
                }
                if (material && (reach > 3.25 || height < -0.1 || height > 1.6 || now - contact.seen() > 30
                        || !player.onGround() || player.inLava() || player.burning()
                        || search.descending() || Combat.immediateThreat(player)
                        || supplyStep(player, mark.at()) == null)) {
                    continue;
                }
            }
            double score = distance + Math.min(7, 1.5 * Math.abs(height - 1))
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
            if (mark.near(enemy) && contact.seen() == now) {
                score -= 9;
            }
            if (ENDERMAN.equals(type) && Math.abs(height - 1) > 5) {
                score += 22;
            } else if (PEARL.equals(hit.item())) {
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
        boolean valuable = PEARL.equals(mark.kind()) || NUGGET.equals(mark.kind())
                || INGOT.equals(mark.kind()) || PIGLIN.equals(mark.kind());
        if (now >= deadline || now - progress > (valuable ? 145 : 90)) {
            ignore(mark, PEARL.equals(mark.kind()) ? 45 : NUGGET.equals(mark.kind()) ? 1500 : 300);
            return false;
        }
        return true;
    }

    private Contact freshPrey(Observation player) {
        Contact choice = null;
        double best = Double.POSITIVE_INFINITY;
        for (var contact : contacts.values()) {
            var hit = contact.hit();
            if (!ENDERMAN.equals(hit.type()) || contact.seen() != now || ignored(contact.mark())) {
                continue;
            }
            double distance = hit.distance(player);
            if (distance <= REACH && hit.equals(player.view().targeted())) {
                return contact;
            }
            if (distance > 28 || hit.hitY() < player.y() - 1 || Math.abs(hit.hitY() - player.eyeY()) >= 3) {
                continue;
            }
            double score = distance + Math.abs(hit.hitY() - player.eyeY());
            if (lure != null && contact.mark().near(lure.mark())) {
                score -= 2;
            }
            if (score < best) {
                choice = contact;
                best = score;
            }
        }
        return choice;
    }

    private boolean safePickup(Observation player, Contact drop) {
        var hit = drop.hit();
        return now < campUntil && (!checkCover || now + 35 < returnUntil)
                && Math.abs(hit.hitY() - camp.y()) < 1.3 && now - drop.seen() <= 15
                && Math.hypot(hit.hitX() - camp.x() - 0.5, hit.hitZ() - camp.z() - 0.5) <= 3
                && PearlSearch.pickupStep(camp, drop.mark().at(), false, at -> walkable(player, at)) != null
                && !Combat.immediateThreat(player);
    }

    private Controls returnToCover(Observation player) {
        double distance = camp.distance(player);
        if (now >= campUntil || distance > 9 || Math.abs(camp.y() - player.y()) > 1.2
                || distance > 0.35 && now >= returnUntil || unsafe(player, camp)) {
            retry.put(new Mark(SHELTER, camp), now + 600);
            camp = null;
            return null;
        }
        if (distance > 0.35) {
            return travel(player, camp.x() + 0.5, camp.z() + 0.5, 0.22);
        }
        if (checkCover) {
            if (player.pitch() > -85) {
                return Controls.look(player.yaw(), -90).sneaking();
            }
            var ceiling = player.view().crosshair();
            if (!camp.offset(0, 2, 0).matches(ceiling) || !Navigator.dryGround(ceiling.block())
                    || Mining.falling(ceiling.block())) {
                shelters.remove(camp);
                camp = null;
                return sweep(player);
            }
            checkCover = false;
        }
        returnUntil = now + 100;
        return null;
    }

    private Controls shelter(Observation player, Pos center) {
        camp = center;
        shelters.put(center, now + 12000);
        returnUntil = now + 100;
        checkCover = true;
        campUntil = now + 340;
        buildAfter = now + 480;
        supplySite = null;
        roof = null;
        goal = null;
        navigator.reset();
        return player.still();
    }

    private static boolean canopy(String item) {
        return item.equals("minecraft:warped_nylium") || item.equals("minecraft:crimson_nylium")
                || WART.equals(item) || item.equals("minecraft:nether_wart_block") || SHROOMLIGHT.equals(item);
    }

    private static boolean roofMaterial(String item) {
        return canopy(item) || Mining.filler(item) && !Mining.falling(item) && !Crafting.planks(item);
    }

    private static int roofBlocks(Observation player) {
        return player.count(Pearls::roofMaterial) - Math.min(5, player.count(Crafting::cobble))
                + Math.max(0, player.count(Crafting::planks) - 12);
    }

    private Controls build(Observation player) {
        var plan = roof;
        var stack = player.find(RACK::equals);
        if (stack == null) {
            stack = player.find(Pearls::canopy);
        }
        if (stack == null && player.count(Crafting::planks) > 12) {
            stack = player.find(Crafting::planks);
        }
        if (stack == null) {
            boolean reserve = player.count(Crafting::cobble) <= 5;
            stack = player.find(item -> roofMaterial(item) && (!reserve || !Crafting.cobble(item)));
        }
        if (now >= plan.until || plan.stalled++ >= 22 || plan.origin.distance(player) > 0.8
                || health < 14 || player.burning()) {
            roof = null;
            buildAfter = now + 180;
            return player.still();
        }
        for (var face : player.view().blocks()) {
            if (face.y() == plan.origin.y() + 2 && Math.abs(face.x() - plan.origin.x()) <= 2
                    && Math.abs(face.z() - plan.origin.z()) <= 2 && Navigator.dryGround(face.block())
                    && !Mining.falling(face.block()) && !Mining.vegetation(face.block())) {
                plan.ceiling.add(Pos.of(face));
            }
        }
        if (plan.dx == 0) {
            if (plan.missing(plan.origin) == 0) {
                return shelter(player, plan.origin);
            }
            if (plan.inspected.add(plan.origin)) {
                return Controls.look(player.yaw(), -90).sneaking();
            }
            if (plan.ceiling.contains(plan.origin.offset(0, 2, 0))) {
                for (int dx : new int[]{-1, 1}) {
                    for (int dz : new int[]{-1, 1}) {
                        Pos corner = plan.origin.offset(dx, 2, dz);
                        if (!plan.ceiling.contains(corner) && plan.inspected.add(corner)) {
                            return corner.aim(player).sneaking();
                        }
                    }
                }
            }
            int stock = roofBlocks(player);
            int cheapest = Integer.MAX_VALUE;
            Pos inspect = null;
            for (int dx : new int[]{-1, 1}) {
                for (int dz : new int[]{-1, 1}) {
                    Pos center = plan.origin.offset(dx, 0, dz);
                    Pos post = plan.origin.offset(2 * dx, 0, 2 * dz);
                    double facing = dx * (plan.sighting.hitX() - player.x())
                            + dz * (plan.sighting.hitZ() - player.z());
                    if (facing <= 0 && walkable(player, center)
                            && (walkable(player, plan.origin.offset(dx, 0, 0))
                            || walkable(player, plan.origin.offset(0, 0, dz)))) {
                        // A canopy can supply the far corner even when there is no floor for a post.
                        Pos corner = post.offset(0, 2, 0);
                        if (unsafe(player, corner)) {
                            continue;
                        }
                        if (inspect == null && !plan.ceiling.contains(corner) && !plan.inspected.contains(corner)) {
                            inspect = corner;
                        }
                        int level = plan.ceiling.contains(corner) ? 3 : 2;
                        while (level < 3 && level >= -1 && !walkable(player, post.offset(0, level, 0))) {
                            level--;
                        }
                        if (level < -1) {
                            continue;
                        }
                        int needed = plan.missing(center) + Math.max(0, 2 - level);
                        if (needed < cheapest) {
                            cheapest = needed;
                            if (needed <= stock) {
                                plan.dx = dx;
                                plan.dz = dz;
                                plan.part = level;
                            }
                        }
                    }
                }
            }
            if (plan.dx == 0) {
                if (inspect != null) {
                    plan.inspected.add(inspect);
                    return inspect.aim(player).sneaking();
                }
                if (plan.turns++ >= 5) {
                    if (cheapest != Integer.MAX_VALUE) {
                        supplySite = plan.origin;
                        requiredBlocks = cheapest;
                    }
                    roof = null;
                    buildAfter = now + 120;
                    return player.still();
                }
                return Controls.look(player.yaw() + 90, plan.turns == 5 ? -60 : 47);
            }
        }
        Pos center = plan.origin.offset(plan.dx, 0, plan.dz);
        if (plan.part == 11) {
            return shelter(player, center);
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
        if (plan.ceiling.contains(fill)
                || fill.matches(cross) && Navigator.dryGround(cross.block()) && !Mining.falling(cross.block())) {
            plan.part++;
            plan.stalled = 0;
            return player.still();
        }
        if (cross != null && Mining.vegetation(cross.block()) && player.view().targeted() == null
                && (fill.matches(cross) || plan.stalled > 2 && Pos.of(cross).distance(player) < 3.5)) {
            return player.still().mine();
        }
        if (stack == null || unsafe(player, fill)) {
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
        lure = contact;
        lureStart = now;
        lureSeen = contact.seen();
        nearSince = 0;
        estimatedEyeY = Math.floor(contact.hit().hitY() - 1) + 2.55;
        return attract(player, contact);
    }

    private boolean roomToFight(Observation player, SeenEntity target) {
        if (Pos.feet(player).distance(player) > 0.52 || navigator.gap() != null || search.bridging()
                || !footholds.containsKey(Pos.feet(player))) {
            return false;
        }
        double yaw = Math.toRadians(target.aim(player).yaw());
        Pos feet = Pos.feet(player);
        for (int i = 1; i <= 2; i++) {
            Pos behind = feet.offset((int) Math.round(i * Math.sin(yaw)), 0,
                    (int) -Math.round(i * Math.cos(yaw)));
            if (unsafe(player, behind) || !footholds.containsKey(behind)
                    && !footholds.containsKey(behind.offset(0, -1, 0))
                    && !footholds.containsKey(behind.offset(0, 1, 0))) {
                return false;
            }
        }
        return true;
    }

    // A teleport can reverse the direction of knockback during a fight.
    private boolean safeArena(Observation player) {
        Pos here = Pos.feet(player);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 2) {
                    continue;
                }
                Pos ground = here.offset(dx, 0, dz);
                if (unsafe(player, ground) || !footholds.containsKey(ground)
                        && !footholds.containsKey(ground.offset(0, -1, 0))
                        && !footholds.containsKey(ground.offset(0, 1, 0))) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean onLand(Observation player) {
        return navigator.gap() == null && !search.bridging() && supported(Pos.feet(player));
    }

    private Controls leaveBridge(Observation player, Contact nearby) {
        Pos here = Pos.feet(player);
        if (refuge == null && now >= refugeUntil + 120 && nearby != null && now - nearby.seen() <= 8
                && nearby.hit().distance(player) < 4.5 && Math.abs(nearby.hit().hitY() - player.eyeY()) < 3.5
                && here.distance(player) < 0.4 && !supported(here) && walkable(player, here)) {
            // Follow an observed strip back to wider footing before another blind extension.
            double best = 0;
            float danger = nearby.hit().aim(player).yaw();
            for (int yaw = 0; yaw < 360; yaw += 90) {
                double away = -Math.cos(Math.toRadians(yaw - danger));
                if (away < 0.4) {
                    continue;
                }
                int dx = (int) -Math.round(Math.sin(Math.toRadians(yaw)));
                int dz = (int) Math.round(Math.cos(Math.toRadians(yaw)));
                for (int step = 1; step <= 5; step++) {
                    Pos tile = here.offset(dx * step, 0, dz * step);
                    if (!walkable(player, tile)) {
                        break;
                    }
                    if (supported(tile) && away / step > best) {
                        refuge = tile;
                        best = away / step;
                        break;
                    }
                }
            }
            if (refuge != null) {
                refugeUntil = now + 110;
                navigator.reset();
                search.retreat(player, refuge);
            }
        }
        if (refuge == null) {
            return null;
        }
        Pos next = here.offset(Integer.signum(refuge.x() - here.x()), 0, Integer.signum(refuge.z() - here.z()));
        if (now >= refugeUntil || refuge.y() != here.y() || refuge.distance(player) < 0.28
                || refuge.x() != here.x() && refuge.z() != here.z()
                || !walkable(player, next) || player.horizontalCollision()) {
            refuge = null;
            return null;
        }
        var equip = Combat.arm(player);
        if (equip != null) {
            return equip.sneaking();
        }
        var back = refuge.aim(player).pitch(70).sneaking();
        if (now < refugeUntil - 80 && nearby != null && now - nearby.seen() <= 8
                && nearby.hit().distance(player) < 3.5 && player.equipped("minecraft:shield")
                && player.find(item -> item.endsWith("_sword")) != null
                && Math.abs(Math.IEEEremainder(back.yaw() + 180 - nearby.hit().aim(player).yaw(), 360)) < 55) {
            shielding = now;
            return Controls.look(back.yaw() + 180, 70).retreat().sneaking().interact();
        }
        return back.move(true, false);
    }

    private Pos nearbySite(Observation player) {
        if (navigator.gap() != null || search.bridging()) {
            return null;
        }
        return footholds.keySet().stream()
                .filter(pos -> Math.abs(pos.y() - player.y()) <= 1 && pos.distance(player) < 4)
                .filter(pos -> supported(pos) && !unsafe(player, pos))
                .filter(pos -> !ignored(new Mark(SHELTER, pos)))
                .min(Comparator.comparingDouble(pos -> pos.distance(player) + Math.abs(pos.y() - player.y())))
                .orElse(null);
    }

    private boolean supported(Pos here) {
        return footholds.containsKey(here) && supportedSides(here) >= 3;
    }

    private int supportedSides(Pos here) {
        int sides = 0;
        for (int delta : new int[]{-1, 1}) {
            if (footholds.containsKey(here.offset(delta, 0, 0))) {
                sides++;
            }
            if (footholds.containsKey(here.offset(0, 0, delta))) {
                sides++;
            }
        }
        return sides;
    }

    private Controls attract(Observation player, Contact contact) {
        boolean visible = contact != null && contact.seen() == now;
        if (visible && (contact.mark().near(lure.mark()) || contact.hit().distance(player) < 6
                || contact.hit().distance(player) + 2 < lure.hit().distance(player))) {
            lureSeen = now;
            var hit = contact.hit();
            if (hit.distance(player) <= REACH && hit.equals(player.view().targeted())) {
                if (crowded(player, hit)) {
                    ignore(contact.mark(), 100);
                    lure = null;
                    return sweep(player);
                }
                if (now == shielding + 1) {
                    return player.still();
                }
                var action = combat.strike(player, hit).move(false, false);
                if (action.attack()) {
                    enemy = contact.mark();
                    fightUntil = now + 300;
                    lastStrike = now;
                    lure = null;
                }
                return action;
            }
            boolean moved = Math.hypot(hit.hitX() - lure.hit().hitX(), hit.hitZ() - lure.hit().hitZ()) > 0.65;
            if (moved || now - lureStart < 3) {
                estimatedEyeY = Math.floor(hit.hitY() - 1) + 2.55;
            }
            if (moved || now - lureStart < 5 || (now - lureStart) % 43 == 0 || hit.distance(player) < 6.5) {
                lure = contact;
            }
        }
        int elapsed = now - lureStart;
        boolean below = camp != null && lure.hit().hitY() < player.y() - 1.5;
        boolean closing = !below && lure.hit().distance(player) < 9 && now - lureSeen <= 8;
        if (elapsed >= (closing ? 195 : 132) || now - lureSeen > (lureSeen - lureStart < 5 ? 18 : 40)) {
            ignore(lure.mark(), 180);
            buildAfter = Math.max(buildAfter, now + 80);
            lure = null;
            return sweep(player);
        }
        var equip = Combat.arm(player);
        if (equip != null) {
            return equip;
        }
        if (now - lureSeen > 4) {
            return Controls.look(player.yaw() + 47, 12).sneaking();
        }
        var hit = lure.hit();
        // Visible hits are surface samples. Try adjacent eye heights, then lower
        // the gaze so a provoked enderman can approach or teleport.
        int phase = elapsed % 43;
        double eye = estimatedEyeY;
        eye += switch (elapsed / 43) {
            case 1 -> 1;
            case 2 -> -1;
            default -> 0;
        };
        if (phase >= 11) {
            eye -= 2.4;
        }
        var aim = Pos.aim(player, hit.hitX(), eye, hit.hitZ()).sneaking();
        double distance = hit.distance(player);
        if (distance >= 6.5) {
            nearSince = 0;
            return aim;
        }
        if (nearSince == 0) {
            nearSince = now;
        }
        if (distance < 3.1) {
            aim = hit.aim(player).sneaking();
        } else if (phase >= 11) {
            aim = Pos.aim(player, hit.hitX(), Math.min(hit.hitY(), estimatedEyeY - 1.3), hit.hitZ()).sneaking();
        }
        if (!below && now - nearSince >= 15 && distance > 3.05 && distance < 5 && lureSeen == now
                && player.onGround() && !player.horizontalCollision() && !Explore.unsafe(player, aim.yaw())
                && (camp == null || camp.distance(player) < 0.36)) {
            double angle = Math.toRadians(aim.yaw());
            Pos next = Pos.feet(player).offset((int) -Math.round(Math.sin(angle)), 0,
                    (int) Math.round(Math.cos(angle)));
            if (footholds.containsKey(next) && !unsafe(player, next)) {
                aim = aim.move(true, false);
            }
        }
        if (player.equipped("minecraft:shield")) {
            shielding = now;
            return aim.interact();
        }
        return aim;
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
        if (contact != null && contact.seen() == now
                && (contact.mark().near(enemy) || contact.hit().distance(player) < 4)) {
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
                }
                return action;
            }
            if (distance <= 3.3 && now - lastStrike < 45) {
                return hit.aim(player);
            }
        }
        if (now - lastStrike >= 45) {
            var old = enemy;
            enemy = null;
            ignore(old, 35);
            sweepUntil = now + 32;
            return null;
        }
        if (now - lastStrike <= 4) {
            return enemy.at().aim(player).pitch(38).sneaking();
        }
        return sweep(player);
    }

    private boolean crowded(Observation player, SeenEntity target) {
        return player.view().entities().stream().anyMatch(entity ->
                !ITEM.equals(entity.type()) && !ENDERMAN.equals(entity.type())
                        && Math.hypot(entity.hitX() - target.hitX(), entity.hitZ() - target.hitZ()) < 2.2);
    }

    private static boolean supplyDrop(String item) {
        return Mining.filler(item) || GatherWood.log(item) || SHROOMLIGHT.equals(item);
    }

    private static boolean roomFor(Observation player, String item) {
        return Backpack.occupied(player) < 36 || player.inventory().stream().anyMatch(stack ->
                stack.slot() < 36 && stack.item().equals(item) && stack.count() < stack.limit());
    }

    private Controls collect(Observation player, Contact contact) {
        var hit = contact.hit();
        double distance = Math.hypot(hit.hitX() - player.x(), hit.hitZ() - player.z());
        double height = Math.abs(hit.hitY() - player.y());
        boolean pearl = PEARL.equals(hit.item());
        if (!roomFor(player, hit.item())) {
            ignore(contact.mark(), pearl ? 25 : 120);
            return sweep(player);
        }
        boolean material = supplyDrop(hit.item());
        if (!pursue(contact.mark(), distance + height, material ? 55 : 260)) {
            return material ? null : sweep(player);
        }
        if (material) {
            var step = supplyStep(player, contact.mark().at());
            if (step == null || now - progress > 40) {
                ignore(contact.mark(), 200);
                return null;
            }
            if (!step.equals(Pos.feet(player)) || distance > 1.2) {
                var move = approachSupply(player, step, contact.mark().at());
                if (move != null) {
                    return move;
                }
                if (!step.equals(Pos.feet(player))) {
                    ignore(contact.mark(), 200);
                    return null;
                }
            }
        }
        if (material || distance < 0.55 && height < 1.3) {
            // Let the normal pickup delay elapse once, even if pursuit is interrupted or the item bobs.
            if (pickupAt == null || now - pickupLast > 30 || pickupAt.distance(player) > 1.3) {
                pickupAt = Pos.feet(player);
                pickupSince = now;
            }
            pickupLast = now;
            if (now - contact.seen() > 12 || now - pickupSince >= 20) {
                ignore(contact.mark(), pearl ? 45 : 200);
            }
            return Controls.look(player.yaw(), 68).sneaking();
        }
        if (distance < 0.55 || distance < 1.3 && height > 1.6 && !pearl) {
            ignore(contact.mark(), pearl ? 25 : 70);
            return sweep(player);
        }
        var move = travel(player, hit.hitX(), hit.hitZ(), 0.25);
        boolean fromCover = pearl && camp != null;
        if (fromCover && navigator.gap() != null) {
            ignore(contact.mark(), 120);
            return sweep(player);
        }
        if (!player.onGround() || !move.forward()) {
            return move;
        }
        boolean cut = cuts.keySet().stream().anyMatch(pos -> pos.distance(player) < 2.5
                && Math.abs(pos.y() - player.y()) <= 2);
        if (cut || fromCover) {
            double yaw = Math.toRadians(move.yaw());
            Pos next = new Pos((int) Math.floor(player.x() - Math.sin(yaw)), Pos.feet(player).y(),
                    (int) Math.floor(player.z() + Math.cos(yaw)));
            if (move.jump() || !walkable(player, next) && (fromCover || !walkable(player, next.offset(0, -1, 0)))) {
                ignore(contact.mark(), pearl ? 25 : 100);
                return sweep(player);
            }
            return move.sneaking();
        }
        return move;
    }

    private boolean walkable(Observation player, Pos feet) {
        return footholds.containsKey(feet) && !cuts.containsKey(feet) && !unsafe(player, feet);
    }

    private Controls sweep(Observation player) {
        float pitch = now / 8 % 2 == 0 ? 34 : 65;
        return Controls.look(player.yaw() + 45, pitch).sneaking();
    }

    private boolean canBarter(Observation player) {
        return now >= tradeAfter && player.health() >= 12 && player.count(INGOT) > 0
                && wearingGold(player) && Backpack.occupied(player) < 36;
    }

    private Controls barter(Observation player, Contact contact) {
        var piglin = contact.hit();
        double distance = piglin.distance(player);
        if (approachUntil == 0 || now > approachUntil + 500) {
            approachUntil = now + 600;
            approach = null;
        } else if (now >= approachUntil) {
            tradeAfter = now + 1200;
            approachUntil = 0;
            ignore(contact.mark(), 600);
            return sweep(player);
        }
        if (!pursue(contact.mark(), distance, 340)) {
            approach = null;
            return sweep(player);
        }
        var ingot = player.find(INGOT::equals);
        if (ingot == null) {
            return player.still();
        }
        if (now >= showAfter && distance <= 9 && contact.seen() == now && navigator.gap() == null
                && !player.horizontalCollision()) {
            showAfter = now + 50;
            var equip = Mining.equip(player, ingot);
            if (equip != null) {
                return equip;
            }
        }
        if (distance > REACH) {
            double across = Math.hypot(player.x() - piglin.hitX(), player.z() - piglin.hitZ());
            if (across < 1.1 && Math.abs(player.eyeY() - piglin.hitY()) > REACH) {
                ignore(contact.mark(), 200);
                return sweep(player);
            }
            if (distance > 5) {
                if (approach == null || approach.distance(player) < 1.5
                        || Math.hypot(approach.x() + 0.5 - piglin.hitX(), approach.z() + 0.5 - piglin.hitZ()) > 6) {
                    approach = contact.mark().at();
                }
                return travel(player, approach.x() + 0.5, approach.z() + 0.5, 1);
            }
            return travel(player, piglin.hitX(), piglin.hitZ(), 0.9);
        }
        if (contact.seen() != now) {
            return Controls.look(player.yaw() + 40, 15);
        }
        if (!piglin.equals(player.view().targeted())) {
            return piglin.aim(player);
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
        int swordUses = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36 && stack.item().endsWith("_sword")) {
                swordUses += stack.durability();
            }
        }
        boolean sword = swordUses > 0;

        Recipe result = null;
        if ((!sword || swordUses < 16 && Mining.pickUses(player) >= 35)
                && (stone >= 2 || player.count("minecraft:iron_ingot") >= 2)) {
            result = sticks == 0 ? Recipe.STICKS
                    : player.count("minecraft:iron_ingot") >= 2 ? Recipe.IRON_SWORD : Recipe.STONE_SWORD;
        } else if (Mining.pickUses(player) < 35 && (stone >= 3 || planks >= 3)) {
            result = sticks < 2 ? Recipe.STICKS : stone >= 3 ? Recipe.STONE_PICK : Recipe.WOOD_PICK;
        } else if (!wearingGold(player) && player.count(BOOTS) == 0 && player.count(INGOT) >= 4) {
            result = Recipe.GOLD_BOOTS;
        } else if (player.count(NUGGET) >= 9 && (workUntil != 0 || !wearingGold(player)
                || player.count(NUGGET) >= 36 && onLand(player) || closest(player, PIGLIN) != null)) {
            result = Recipe.GOLD_INGOT;
        }

        if (result == null) {
            result = NetherKit.recipe(player, table);
        }
        int missing = roofShortfall(player);
        int boardsNeeded = missing > 0 ? Math.max(12, planks) + missing : 24;
        if (result == null && onLand(player) && (missing > 0 || player.count(Mining::filler) <= 6)
                && planks < boardsNeeded && planks + 4 * GatherWood.logs(player) >= boardsNeeded) {
            return Recipe.PLANKS;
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
                workUntil = now + 420;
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

    private int roofShortfall(Observation player) {
        if (player.count(PEARL) + player.count("minecraft:ender_eye") >= Nether.EYES) {
            return 0;
        }
        if (supplySite != null && now < buildAfter && supplySite.equals(Pos.feet(player))) {
            return Math.max(0, requiredBlocks - roofBlocks(player));
        }
        return search.canHunt(player) && search.inForest(player) && freshPrey(player) != null
                ? Math.max(0, 12 - roofBlocks(player)) : 0;
    }

    private static Mark miningMark(BlockFace face) {
        return new Mark(ORE.equals(face.block()) ? ORE : SUPPLY, Pos.of(face));
    }

    private Pos supplyStep(Observation player, Pos target) {
        Pos here = Pos.feet(player);
        if (!walkable(player, here) || unsafe(player, target)) {
            return null;
        }
        // A solid side can catch an item without offering a walkable top. Never step onto it.
        boolean shelf = false;
        for (int y = here.y(); y <= Math.min(target.y(), here.y() + 1); y++) {
            Pos at = new Pos(target.x(), y, target.z());
            Pos below = at.offset(0, -1, 0);
            if (!cuts.containsKey(at) && !unsafe(player, below)
                    && (footholds.containsKey(at) || supplies.containsKey(below))) {
                shelf = true;
                break;
            }
        }
        if (!shelf && Math.abs(here.x() - target.x()) + Math.abs(here.z() - target.z()) > 1) {
            return null;
        }
        return PearlSearch.pickupStep(here, target, shelf, at -> walkable(player, at)
                && !unsafe(player, at.offset(0, 1, 0)) && !supplies.containsKey(at)
                && !supplies.containsKey(at.offset(0, 1, 0)));
    }

    private Controls approachSupply(Observation player, Pos step, Pos target) {
        Pos here = Pos.feet(player);
        var cross = player.view().crosshair();
        if (cross != null && target.matches(cross) && !underfoot(player, target)
                && target.distance(player) < 2.6 && target.y() >= here.y()) {
            return null;
        }
        if (step.equals(here)) {
            // Stay inside this tile, close enough to catch a drop drifting off the adjacent shelf.
            double x = here.x() + 0.5 + Integer.signum(target.x() - here.x()) * 0.17;
            double z = here.z() + 0.5 + Integer.signum(target.z() - here.z()) * 0.17;
            if (Math.hypot(x - player.x(), z - player.z()) <= 0.095 || player.horizontalCollision()) {
                return null;
            }
            return Pos.aim(player, x, player.y(), z).pitch(52).move(true, false).sneaking();
        }
        // Finish the first step before turning at an exposed corner.
        if (step.x() != here.x() && Math.abs(player.z() - here.z() - 0.5) > 0.25
                || step.z() != here.z() && Math.abs(player.x() - here.x() - 0.5) > 0.25) {
            step = here;
        }
        var look = step.aim(player).pitch(50).sneaking();
        if (player.horizontalCollision() || Explore.unsafe(player, look.yaw())) {
            return null;
        }
        return look.move(true, false);
    }

    private boolean wanted(Observation player, BlockFace face, boolean gather) {
        String block = face.block();
        if (ORE.equals(block)) {
            return now >= mineAfter && Mining.pickUses(player) > 12 && player.count(INGOT) < 48
                    && (!search.inForest(player) || !wearingGold(player))
                    && (Pos.of(face).distance(player) < 6 || Math.abs(face.y() - player.y()) <= 2
                    && Pos.of(face).distance(player) < 11)
                    && (now >= piglinUntil || lastPiglin.distance(player) > 22)
                    && (shop.hasTable(player) || player.count(Crafting::planks) >= 4
                    || player.find(item -> Crafting.accepts('L', item)) != null);
        }
        boolean depleted = player.count(Mining::filler) <= 6;
        if (!gather || face.y() < Pos.feet(player).y() || face.y() > player.y() + 3
                || Pos.of(face).distance(player) > 3.25) {
            return false;
        }
        // A one-block step can be the only route back across a gap.
        if (face.face().equals("up") && !depleted
                || footholds.containsKey(Pos.of(face).offset(0, 1, 0))
                || Crafting.cobble(block) && !block.equals("minecraft:blackstone")) {
            return false;
        }
        if ((block.endsWith("_nylium") || block.equals("minecraft:basalt") || Crafting.cobble(block)
                || block.endsWith("polished_blackstone_bricks"))
                && face.y() <= player.y() + 2
                && Pos.of(face).distance(player) < (depleted ? 3.15 : 2.4)
                && player.count(Mining::filler) < 24 && Mining.pickUses(player) > 20) {
            return true;
        }
        if (Mining.wartBlock(block)) {
            return player.count(Mining::filler) <= 7 || search.inForest(player) && onLand(player)
                    && roofBlocks(player) < 12 && player.count(PEARL) + player.count("minecraft:ender_eye") < Nether.EYES;
        }
        if (RACK.equals(block)) {
            return player.count(Mining::filler) < 32 && Mining.pickUses(player) > 12;
        }
        if (SHROOMLIGHT.equals(block)) {
            return player.count(Mining::filler) + player.count(SHROOMLIGHT) <= 7;
        }
        if (Crafting.accepts('L', block)) {
            if ((player.count(Mining::filler) <= 7 || roofShortfall(player) > 0)
                    && player.count(Crafting::planks) + 4 * GatherWood.logs(player) < 24) {
                return true;
            }
            return (!shop.hasTable(player) || Mining.pickUses(player) < 35
                    || player.find(item -> item.endsWith("_sword")) == null)
                    && player.count(Crafting::planks) < 8
                    && player.find(item -> Crafting.accepts('L', item)) == null;
        }
        return Crafting.cobble(block) && Mining.pick(player) != null && player.count(Crafting::cobble) < 5
                && (Mining.pickUses(player) < 35 || player.find(item -> item.endsWith("_sword")) == null);
    }

    private static double miningCost(Observation player, BlockFace face) {
        double distance = Pos.of(face).distance(player);
        if (ORE.equals(face.block())) {
            return distance + Math.abs(face.y() - player.y());
        }
        // One reachable stem supplies four boards. Favor quick rack over slow canopy cuts.
        int cost = GatherWood.log(face.block()) ? 0 : RACK.equals(face.block()) ? 2 : 4;
        var cross = player.view().crosshair();
        double aimed = cross != null && Pos.of(face).matches(cross) ? -1.5 : 0;
        return 3 + cost + distance + Math.abs(face.y() + 0.5 - player.eyeY()) * 0.5 + aimed;
    }

    private Controls mine(Observation player) {
        if (!player.onGround() || player.inLava() || player.burning() || health < 12
                || search.crossing(player) || search.descending() || navigator.gap() != null) {
            ore = null;
            return null;
        }
        Pos here = Pos.feet(player);
        boolean gather = player.food() >= 12 && (here.distance(player) < 0.4 || ore != null && !ORE.equals(ore.block()))
                && walkable(player, here)
                && !Combat.immediateThreat(player);
        if (ore != null && !wanted(player, ore, gather)) {
            ore = null;
        }
        if (ore == null) {
            var visible = Stream.concat(Stream.ofNullable(player.view().crosshair()), player.view().blocks().stream());
            var remembered = Stream.concat(veins.values().stream(), supplies.values().stream());
            ore = Stream.concat(visible, remembered.map(Vein::face))
                    .filter(face -> wanted(player, face, gather))
                    .filter(face -> Math.abs(face.y() + 0.5 - player.eyeY()) < 3.9)
                    .filter(face -> !underfoot(player, Pos.of(face)))
                    .filter(face -> !unsafe(player, Pos.of(face)))
                    .filter(face -> !ignored(miningMark(face)))
                    .filter(face -> ORE.equals(face.block()) || supplyStep(player, Pos.of(face)) != null
                            && roomFor(player, face.block().endsWith("_nylium") ? RACK : face.block()))
                    .min(Comparator.comparingDouble(face -> miningCost(player, face)))
                    .orElse(null);
            if (ore == null) {
                return null;
            }
            survey = ORE.equals(ore.block()) ? 8 : 0;
            digging = false;
            supplyStarted = now;
        }
        var cross = player.view().crosshair();
        Pos pos = Pos.of(ore);
        var mark = miningMark(ore);
        boolean centered = pos.matches(cross) && ore.block().equals(cross.block());
        double distance = Math.hypot(pos.distance(player), pos.y() + 0.5 - player.eyeY());
        if (underfoot(player, pos) || unsafe(player, pos) || ORE.equals(ore.block()) && now < mineAfter) {
            ignore(mark, 180);
            ore = null;
            return player.still();
        }
        if (SUPPLY.equals(mark.kind())) {
            return gatherSupply(player, mark, centered);
        }
        if (digging && !centered) {
            veins.remove(pos);
            mined = pos;
            gatherUntil = now + 42;
            nuggetsBefore = player.count(NUGGET);
            ore = null;
            goal = null;
            sweepUntil = now + 10;
            return pos.aim(player);
        }
        if (!pursue(mark, distance, 240)) {
            // An unreachable vein can present a new face on every turn.
            mineAfter = now + 1200;
            veins.clear();
            ore = null;
            return player.still();
        }
        if (distance > 4.3 || !centered && pos.distance(player) > 3.5) {
            return travel(player, pos.x() + 0.5, pos.z() + 0.5, 1.3);
        }
        if (survey > 0) {
            survey--;
            return Controls.look(player.yaw() + 45, 12);
        }
        if (centered && player.view().targeted() == null) {
            var action = Mining.breakBlock(player);
            if (action.attack() && !digging) {
                navigator.reset();
            }
            digging |= action.attack();
            return action;
        }
        var aim = aimFace(player, pos);
        if (Mining.aligned(player, aim) && cross != null && Mining.vegetation(cross.block())
                && player.view().targeted() == null) {
            return player.still().mine();
        }
        return now - progress > 12 ? pos.aim(player) : aim;
    }

    private Controls aimFace(Observation player, Pos pos) {
        var side = Pos.adjacent(ore);
        return Pos.aim(player, (pos.x() + side.x() + 1) * 0.5,
                (pos.y() + side.y() + 1) * 0.5, (pos.z() + side.z() + 1) * 0.5);
    }

    private Controls gatherSupply(Observation player, Mark mark, boolean centered) {
        Pos pos = mark.at();
        String item = ore.block().endsWith("_nylium") ? RACK : ore.block();
        if (digging && !centered) {
            // A change in eye height or an intervening face can hide an intact block.
            boolean gained = player.count(item) > supplyCount;
            boolean visible = player.view().blocks().stream()
                    .anyMatch(face -> pos.matches(face) && ore.block().equals(face.block()));
            if (!visible && (gained || Mining.pickUses(player) < pickBefore)) {
                supplies.remove(pos);
                ignore(mark, 50);
                ore = null;
                if (!gained) {
                    sweepUntil = now + 6;
                }
                return pos.aim(player).sneaking();
            }
        }
        Pos step = supplyStep(player, pos);
        if (step == null || digging && (!step.equals(Pos.feet(player)) || now - lastDigTick > 6)
                || !digging && now - supplyStarted > 50 || !roomFor(player, item)) {
            ignore(mark, 400);
            ore = null;
            return null;
        }
        boolean direct = centered && !underfoot(player, pos)
                && pos.distance(player) < 2.6 && pos.y() >= Pos.feet(player).y();
        if (!digging && !direct) {
            var move = approachSupply(player, step, pos);
            if (move != null) {
                return move;
            }
            if (!step.equals(Pos.feet(player))) {
                ignore(mark, 400);
                ore = null;
                return null;
            }
        }
        if (!digging && !pursue(mark, pos.distance(player), 14)) {
            ore = null;
            return null;
        }
        if (!centered || player.view().targeted() != null || player.eyeY() - player.y() > 1.45) {
            var aim = now - progress > 5 ? pos.aim(player) : aimFace(player, pos);
            return aim.sneaking();
        }
        var action = Mining.breakBlock(player);
        if (action.attack() && !digging) {
            supplyCount = player.count(item);
            pickBefore = Mining.pickUses(player);
            digging = true;
            navigator.reset();
        }
        return action.sneaking();
    }

    private static boolean underfoot(Observation player, Pos pos) {
        return pos.y() < player.y() && Math.abs(pos.x() + 0.5 - player.x()) < 0.82
                && Math.abs(pos.z() + 0.5 - player.z()) < 0.82;
    }

    private boolean unsafe(Observation player, Pos pos) {
        if (blocked.containsKey(pos)) {
            return true;
        }
        for (var site : shelters.keySet()) {
            if (site.y() + 2 == pos.y() && Math.abs(site.x() - pos.x()) <= 1
                    && Math.abs(site.z() - pos.z()) <= 1) {
                return true;
            }
        }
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

    private void escape(Observation player, SeenEntity threat) {
        double yaw = Math.toRadians(threat.aim(player).yaw());
        escapeX = player.x() + Math.sin(yaw) * 12;
        escapeZ = player.z() - Math.cos(yaw) * 12;
        escapeUntil = now + 55;
        enemy = null;
        lure = null;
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
        return guard(player, action, false);
    }

    private Controls guard(Observation player, Controls action, boolean shaft) {
        if (action == null) {
            return null;
        }
        if (action.attack() || action.use()) {
            var hit = player.view().crosshair();
            if (hit == null || player.view().targeted() != null) {
                return Controls.look(player.yaw() + 35, 48);
            }
            boolean protectedFloor = shaft
                    ? !Navigator.dryGround(hit.block()) || hit.block().equals("minecraft:cobblestone")
                    : underfoot(player, Pos.of(hit));
            if (action.attack() && (ORE.equals(hit.block())
                    || hit.block().equals("minecraft:gold_block")
                    || hit.block().equals("minecraft:gilded_blackstone")
                    || protectedFloor
                    || unsafe(player, Pos.of(hit)))) {
                return player.still().sneaking();
            }
            if (action.use() && (Mining.liquid(hit.block())
                    || unsafe(player, Pos.adjacent(hit)))) {
                return player.still().sneaking();
            }
        }
        if (action.forward() && player.onGround() && !(action.sneak() && (search.bridging() || navigator.gap() != null))
                && Explore.unsafe(player, action.yaw())) {
            return Controls.look(action.yaw(), 58).sneaking();
        }
        return action;
    }
}
