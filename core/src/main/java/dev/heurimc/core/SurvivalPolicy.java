package dev.heurimc.core;

public final class SurvivalPolicy implements Policy {
    private final Workshop shop = new Workshop();
    private final Combat combat = new Combat();
    private final Food food = new Food(combat);
    private final Backpack backpack = new Backpack();
    private final Supplies supplies = new Supplies(shop);
    private final Outfit outfit = new Outfit(shop, food);
    private final WaterEscape water = new WaterEscape();
    private final WaterLanding landing = new WaterLanding();
    private final FireEscape fire = new FireEscape();
    private final CaveSafety cave = new CaveSafety();
    private final WaterBucket bucket = new WaterBucket();
    private final Obsidian obsidian = new Obsidian();
    private final Pillar pillar = new Pillar();
    private final PortalBuilder portal = new PortalBuilder();
    private final Nether nether = new Nether(combat, shop);
    private final Stronghold stronghold = new Stronghold();
    private final DragonFight dragon = new DragonFight(combat);
    private boolean seekingStronghold;
    private boolean surfacing;
    private Pos breaking;
    private int breakTicks;
    private int fallingBreakUntil;
    private int overheadBreakUntil;
    private float prevOverworldHealth = 20;
    private int sonicEscapeUntil;
    private int sonicHitTick = -200;
    private float sonicAwayYaw;
    private float sonicEscapeYaw;
    private Pos sonicStart;
    private int sonicColliding;
    private int sonicTurns;

    @Override
    public Controls decide(Observation player) {
        var action = act(player);
        var guarded = switch (player.dimension()) {
            case "minecraft:the_nether" -> nether.guard(player, action);
            case "minecraft:overworld" -> stronghold.entering(player) ? action : cave.guard(player, action);
            default -> action;
        };
        var hit = player.view().crosshair();
        if (guarded.attack() && hit != null && player.view().targeted() == null) {
            breakTicks = breaking != null && breaking.matches(hit) ? breakTicks + 1 : 1;
            breaking = Pos.of(hit);
            if (Mining.falling(hit.block())) {
                fallingBreakUntil = player.tick() + 15;
            }
            if (hit.y() > Pos.feet(player).y() + 1 && player.pitch() <= -70) {
                overheadBreakUntil = player.tick() + 26;
            }
        } else {
            breaking = null;
        }
        return guarded;
    }

    private Controls act(Observation player) {
        if (player.tick() == 0) {
            backpack.remember(player);
            seekingStronghold = player.dimension().equals("minecraft:overworld")
                    && (player.count("minecraft:ender_eye") >= 12 || Stronghold.activePortal(player));
        }
        boolean inNether = player.dimension().equals("minecraft:the_nether");
        if (inNether) {
            nether.observe(player);
            portal.inNether(player.tick());
        }
        boolean lavaDanger = !inNether && nearbyOverworldLava(player);
        if (!player.menu().kind().equals("inventory") && (combat.interruptMenu(player) || lavaDanger)) {
            return Crafting.close(player);
        }
        if (player.menu().kind().equals("chest")) {
            return supplies.chest(player);
        }
        var menu = player.menu().kind().equals("inventory") && player.menu().cursor() == null
                && (combat.interruptMenu(player) || lavaDanger) ? null : shop.menu(player);
        if (menu != null) {
            return menu;
        }
        var extinguish = fire.step(player);
        if (extinguish != null) {
            return extinguish;
        }
        if (!inNether) {
            var rescue = landing.step(player);
            if (rescue != null) {
                return rescue;
            }
        }
        if (seekingStronghold && player.dimension().equals("minecraft:overworld")) {
            var cliff = stronghold.descendCliff(player);
            if (cliff != null) {
                return cliff;
            }
        }
        if (WaterEscape.needsAir(player) && (player.air() < 120
                || !player.equipped("minecraft:shield") || !combat.imminentHit(player))) {
            return water.step(player, false);
        }
        boolean overworld = player.dimension().equals("minecraft:overworld");
        var obstruction = player.view().crosshair();
        if (obstruction != null && !Mining.liquid(obstruction.block())
                && !obstruction.block().equals("minecraft:bedrock")
                && !obstruction.block().equals("minecraft:nether_portal")
                && !obstruction.block().equals("minecraft:end_portal")
                && obstruction.x() == (int) Math.floor(player.x())
                && obstruction.y() == (int) Math.floor(player.eyeY())
                && obstruction.z() == (int) Math.floor(player.z())) {
            if (Mining.vegetation(obstruction.block())) {
                return player.still().mine();
            }
            if (Mining.falling(obstruction.block()) || Navigator.dryGround(obstruction.block())) {
                return Mining.breakBlock(player);
            }
        }
        if (overworld) {
            if (player.freezing() && !Combat.immediateThreat(player)) {
                var thaw = water.step(player, false);
                if (thaw != null) {
                    prevOverworldHealth = player.health();
                    return thaw;
                }
            }
            if (player.y() < 0 && !player.inLava() && !player.burning() && !player.inWater()
                    && prevOverworldHealth - player.health() >= 8.0f && !Combat.immediateThreat(player)) {
                boolean alreadyEscaping = player.tick() < sonicEscapeUntil;
                sonicEscapeUntil = player.tick() + 200;
                sonicHitTick = player.tick();
                if (!alreadyEscaping) {
                    sonicStart = Pos.feet(player);
                    sonicAwayYaw = Math.round((player.yaw() + 180) / 90.0f) * 90.0f;
                    sonicEscapeYaw = sonicAwayYaw;
                    sonicColliding = 0;
                    sonicTurns = 0;
                }
            }
            prevOverworldHealth = player.health();
            bucket.remember(player);
            food.remember(player);
            if (!seekingStronghold && !portal.building()) {
                obsidian.remember(player);
            }
            if (player.tick() < sonicEscapeUntil && player.y() < 0 && !player.inLava() && !player.inWater()
                    && !Combat.immediateThreat(player)) {
                if (sonicStart != null && sonicStart.distance(player) >= 48) {
                    sonicEscapeUntil = 0;
                } else {
                    int sinceBoom = player.tick() - sonicHitTick;
                    if (sinceBoom >= 4 && sinceBoom <= 56 && player.health() <= 13.0f
                            && player.food() < 20 && Food.ready(player) > 0) {
                        var meal = player.find(item -> Food.edible(item) && !Food.raw(item));
                        if (meal != null) {
                            return meal.slot() != player.selectedSlot()
                                    ? Crafting.equip(player, meal.slot())
                                    : player.still().interact();
                        }
                    }
                    if (player.horizontalCollision()) {
                        if (++sonicColliding >= 4) {
                            sonicTurns++;
                            if (sonicTurns == 1) {
                                sonicEscapeYaw = sonicAwayYaw + 90;
                                sonicColliding = 0;
                            } else if (sonicTurns == 2) {
                                sonicEscapeYaw = sonicAwayYaw - 90;
                                sonicColliding = 0;
                            } else if (Mining.pick(player) != null) {
                                sonicEscapeYaw = sonicAwayYaw;
                                sonicColliding = 0;
                            } else {
                                sonicEscapeYaw = sonicTurns % 2 == 1 ? sonicAwayYaw + 90 : sonicAwayYaw - 90;
                                sonicColliding = 0;
                            }
                        }
                    } else {
                        sonicColliding = 0;
                    }
                    if (sonicTurns >= 3 && sonicStart != null && sonicStart.distance(player) < 22
                            && Mining.pick(player) != null) {
                        var hit = player.view().crosshair();
                        var feet = Pos.feet(player);
                        if (hit != null && !Mining.liquid(hit.block()) && !hit.block().equals("minecraft:bedrock")
                                && hit.y() >= feet.y() && hit.y() <= feet.y() + 1
                                && Pos.of(hit).distance(player) < 3.5) {
                            return Mining.breakBlock(player);
                        }
                        var aimWall = Controls.look(sonicEscapeYaw, 15);
                        if (!Mining.aligned(player, aimWall)) {
                            return aimWall;
                        }
                    }
                    if (Explore.unsafe(player, sonicEscapeYaw)) {
                        sonicTurns++;
                        sonicEscapeYaw = sonicTurns % 2 == 1 ? sonicAwayYaw + 90 : sonicAwayYaw - 90;
                        return Controls.look(sonicEscapeYaw, 15).sneaking();
                    }
                    return Controls.look(sonicEscapeYaw, 15).move(true, Explore.jump(player)).run();
                }
            }
        }
        if (player.dimension().equals("minecraft:the_end")) {
            return dragon.step(player, food);
        }
        if (inNether && player.onGround()
                && (player.food() < 18 || player.food() < 20 && (player.health() <= 10 || player.burning())
                && Food.bestReadyValue(player) >= 5
                && player.view().entities().stream().noneMatch(e -> e.type().equals("minecraft:blaze")))
                && player.health() <= 15 && !combat.imminentHit(player)) {
            var meal = food.eat(player);
            if (meal != null) {
                return meal.sneaking();
            }
        }
        // Unarmed stone and deepslate breaks need about 150 and 300 uninterrupted ticks.
        boolean finishBreak = breaking != null && breaking.matches(obstruction)
                && (breakTicks < 88 || overworld && breakTicks < 360 && player.onGround()
                && !player.inWater() && !player.burning() && Mining.pick(player) == null);
        boolean deferScan = finishBreak || overworld && (obsidian.digging(player)
                || player.tick() < fallingBreakUntil
                || player.health() <= 6 && player.tick() < overheadBreakUntil);
        var defense = combat.defend(player, deferScan);
        if (inNether && (defense == null || combat.scanning(player))) {
            var seal = nether.sealBreach(player);
            if (seal != null) {
                return seal;
            }
        }
        boolean warden = overworld && player.y() < 55 && OreMiner.nearbyWarden(player) != null;
        if (defense != null && !(warden && combat.scanning(player))) {
            // A cave scan is shorter than a meal. Keep using the selected food while looking around.
            if (overworld && combat.scanning(player) && food.eating(player)) {
                var meal = food.eat(player);
                if (meal != null && meal.use()) {
                    return defense.interact();
                }
            }
            return defense;
        }
        var camp = lavaDanger ? null : shop.checkCamp(player);
        if (camp != null) {
            return camp;
        }
        if (overworld) {
            var flowing = obsidian.tend(player);
            if (flowing != null) {
                return flowing;
            }
            if (player.inWater() && player.count("minecraft:bucket") > 0
                    && player.count("minecraft:water_bucket") == 0) {
                var fill = bucket.fill(player);
                if (fill != null) {
                    return fill;
                }
                var climb = bucket.upstream(player);
                if (climb != null) {
                    return climb;
                }
            }
            if (bucket.justFilled(player) && player.onGround() && !player.inWater()) {
                water.leaveBank(player, player.yaw() + 180);
            }
            if ((player.inWater() || food.eating(player) && !player.onGround()) && player.air() >= 285
                    && !player.inLava()
                    && (player.health() <= 10 && player.food() < 18 || food.eating(player))
                    && !combat.imminentHit(player)) {
                var meal = food.eat(player);
                if (meal != null) {
                    return meal;
                }
            }
        }
        var escape = water.step(player, overworld && (seekingStronghold
                ? stronghold.crossing(player) : outfit.swimmingToTree(player)));
        if (escape != null) {
            return escape;
        }
        if (overworld && !seekingStronghold && !portal.building() && !obsidian.digging(player)) {
            var cook = outfit.emergencyCook(player);
            if (cook != null) {
                return cook;
            }
        }
        var eat = (player.inLava() || inNether && combat.imminentHit(player)
                || overworld && !food.eating(player) && combat.overworldArcherDanger(player))
                ? null : food.eat(player);
        if (eat != null) {
            return eat;
        }
        var discard = overworld && (obsidian.digging(player) || finishBreak && Mining.pick(player) == null)
                ? null : backpack.tidy(player);
        if (discard != null) {
            return discard;
        }
        var wear = supplies.wear(player);
        if (wear != null) {
            return wear;
        }
        if (inNether || overworld && !portal.building()) {
            var pickup = supplies.pickup(player);
            if (pickup != null) {
                return pickup;
            }
        }
        if (inNether) {
            if (Backpack.occupied(player) == 36 && nether.needsSpace(player)) {
                var room = backpack.makeRoom(player, shop);
                if (room != null) {
                    return room;
                }
            }
            var meal = outfit.travel(player);
            return meal != null ? meal : nether.step(player);
        }
        if (!overworld) {
            return player.still();
        }
        if (seekingStronghold || player.count("minecraft:ender_eye") >= Nether.EYES) {
            seekingStronghold = true;
            var leave = nether.exit(player);
            var pick = Mining.pick(player);
            if (leave == null && (pick == null || pick.durability() <= 16
                    && player.count(item -> item.endsWith("_pickaxe")) == 1
                    && player.count(Crafting::cobble) >= 3 && player.count("minecraft:stick") >= 2
                    && shop.hasTable(player) && player.onGround() && !player.inWater())) {
                leave = pick == null ? outfit.step(player) : shop.craft(player, Crafting.Recipe.STONE_PICK);
            }
            if (leave == null && stronghold.travelling()) {
                leave = outfit.craftRanged(player);
            }
            if (leave == null && stronghold.travelling()) {
                leave = outfit.travel(player);
            }
            var action = leave != null ? leave : stronghold.step(player);
            return player.inWater() && action.click() == null ? action.move(action.forward(), true) : action;
        }
        if (portal.building()) {
            return portal.step(player);
        }
        var hide = obsidian.digging(player) ? null : outfit.shelter(player, surfacing);
        if (hide != null) {
            return hide;
        }
        var forage = warden || obsidian.digging(player) || outfit.preparingGear(player) ? null : supplies.forage(player);
        if (forage != null) {
            return forage;
        }
        if (!player.inWater() && player.count("minecraft:water_bucket") == 0) {
            var fill = bucket.fill(player);
            if (fill != null) {
                return fill;
            }
        }
        var equip = outfit.step(player);
        if (equip != null) {
            return equip;
        }
        if (player.count("minecraft:obsidian") < 10) {
            if (obsidian.needsSpace(player) && player.count("minecraft:water_bucket") > 0) {
                var room = backpack.makeRoom(player, shop);
                return room != null ? room : player.still().sneaking();
            }
            return player.count("minecraft:water_bucket") > 0 ? obsidian.step(player) : bucket.seek(player);
        }
        // A jump can cross the provisioning threshold before there is room for the next block.
        if (surfacing || !outfit.provisioning(player)) {
            var ascend = pillar.surface(player);
            surfacing = ascend != null;
            if (surfacing) {
                return ascend;
            }
        }
        var prepare = outfit.provisions(player);
        return prepare != null ? prepare : portal.step(player);
    }

    private static boolean nearbyOverworldLava(Observation player) {
        if (!player.dimension().equals("minecraft:overworld") || player.y() >= 55) {
            return false;
        }
        Pos feet = Pos.feet(player);
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava") && face.y() >= feet.y() && face.y() <= feet.y() + 2
                    && Pos.of(face).distance(player) < 3.4) {
                return true;
            }
        }
        return false;
    }
}
