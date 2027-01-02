package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;
import dev.heurimc.core.Observation.Stack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Combat {
    private static final Set<String> HOSTILES = Set.of(
            "minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk", "minecraft:creeper",
            "minecraft:skeleton", "minecraft:spider", "minecraft:cave_spider", "minecraft:drowned",
            "minecraft:witch", "minecraft:stray", "minecraft:bogged", "minecraft:slime",
            "minecraft:silverfish", "minecraft:endermite", "minecraft:phantom", "minecraft:pillager",
            "minecraft:wither_skeleton", "minecraft:magma_cube", "minecraft:hoglin", "minecraft:piglin_brute",
            "minecraft:blaze", "minecraft:parched", "minecraft:frostbite",
            "minecraft:camel_husk", "minecraft:breeze", "minecraft:creaking",
            "minecraft:sulfur_cube", "minecraft:guardian");
    private static final int VOLLEY_GUARD = 13;
    private static final int[] ESCAPE_TURNS = {72, -72, 45, -45, 0};
    private float health = 20;
    private int scan;
    private int checkBehind;
    private int rearTurn = -1;
    private int caveWatch;
    private int turns;
    private float facing;
    private float sweepPitch;
    private Pos checked;
    private int lastHit = -100;
    private int fighting;
    private int ignoreUntil;
    private int bypassUntil;
    private SeenEntity bypassed;
    private double bypassDistance;
    private SeenEntity closeMelee;
    private int guardMeleeUntil;
    private int meleeUntil;
    private int escapeUntil;
    private float escapeYaw;
    private float away;
    private boolean fleeingArcher;
    private boolean fleeingWitch;
    private int witchRushUntil;
    private int cornerFightUntil;
    private int rearTurnUntil;
    private float rearTurnYaw;
    private boolean fleeingBrute;
    private int bruteFleeAfter;
    private boolean canopyEscape;
    private Pos escapeOrigin;
    private int escapeProgressTick;
    private int escapeStallTurns;
    private int blazeBlocks;
    private int lastBlazeBlock = -200;
    private int piglinBlocks;
    private int lastPiglinBlock = -200;
    private int shieldDisabledUntil;
    private int piercedUntil;
    private SeenEntity closeBear;
    private int bearSeen = -100;
    private int bearUntil = -100;
    private int watchSpiderUntil = -100;
    private int colliding;
    private int escapeTurns;
    private int guarding = -10;
    private int alert;
    private SeenEntity lastCreeper;
    private int protectUntil;
    private int creeperStall;
    private int creeperRetreatUntil;
    private int mixedGuardUntil = -60;
    private SeenEntity overhead;
    private int overheadSeen = -160;
    private Pos retreatFloor;
    private int floorSeen;
    private int downhillUntil = -80;
    private int equipShieldAfter;
    private SeenEntity ghast;
    private int ghastSeen = -100;
    private SeenEntity projectile;
    private int deflectedAt = -100;
    private int ballSeen = -100;
    private double ballRange;
    private int lookBackAt;
    private Controls skyBearing;
    private Controls bridgeRear;
    private int bridgeUntil;
    private int watchUntil = -100;
    private int checkSky;
    private int guardUntil;
    private int drawUntil;
    private int shootAfter;
    private final ArcherGuard archers = new ArcherGuard();
    private int archerSeen = -100;
    private int blockArrowUntil;
    private int pairedUntil;
    private List<SeenEntity> bowView = List.of();
    private SeenEntity lastRanged;
    private int lastRangedSeen = -100;
    private int drawStart = -100;
    private int releaseAfter;
    private String drawingAt;
    private int deflectUntil;
    private Controls fireGuard;
    private Pos firingFrom;
    private int firingSince;
    private int struckAt = -100;
    private float lastHitDamage;
    private int lastHostileSeen = -200;
    private int lastBlocked = -100;
    private int crowdedMeleeUntil;
    private int wallPin;
    private int volleyStart = -200;
    private boolean sustainedVolley;
    private Pos volleyFrom;
    private Controls volleyBearing;
    private SeenEntity flankBlaze;
    private int flankSeen = -100;
    private SeenEntity seenBlaze;
    private int seenBlazeTick = -100;
    private List<SeenEntity> prevSmallBalls = List.of();
    private int prevSmallBallTick = -100;
    private int shelterUntil;
    private int withdrawUntil = -100;
    private int repositionUntil;
    private final NetherCover cover = new NetherCover();
    private final Map<SeenEntity, Integer> bystanders = new HashMap<>();
    private int blazeJump;
    private float blazeYaw;
    private Pos advanceFrom;
    private int advanceSince;
    private int lastAdvance = -100;
    private int checkFooting;

    static boolean immediateThreat(Observation player) {
        for (var entity : player.view().entities()) {
            if (HOSTILES.contains(entity.type()) && entity.distance(player) < switch (entity.type()) {
                case "minecraft:creeper" -> 6;
                case "minecraft:spider" -> 3;
                case "minecraft:pillager" -> player.equipped("minecraft:shield") ? 12 : 8;
                default -> ranged(entity.type()) ? 8 : 4;
            }) {
                return true;
            }
        }
        return false;
    }

    boolean imminentHit(Observation player) {
        if (immediateDanger(player) || cover.building(player)) {
            return true;
        }
        boolean nether = player.dimension().equals("minecraft:the_nether");
        boolean blazeLull = nether && player.food() < 18 && Food.ready(player) > 0
                && (deflectUntil > 0 && player.tick() >= deflectUntil && player.tick() - volleyStart < 120
                && player.health() <= 13
                || player.health() <= 8 && player.tick() - struckAt > 25);
        if (cover.guardPiglin(player) != null || archers.incoming(player) != null
                || archers.followUp(player) != null
                || !nether && player.inWater() && archers.tridentRecent(player)
                || !blazeLull && closeBlaze(player) && !cover.sheltered(player)) {
            return true;
        }
        for (var entity : player.view().entities()) {
            if (!nether && entity.type().equals("minecraft:trident") && entity.distance(player) < 16) {
                return true;
            }
            if (entity.distance(player) < 5.5 && (entity.type().equals("minecraft:blaze")
                    && !blazeLull && (!cover.sheltered(player) || entity.distance(player) < 4.5
                    && !(player.food() < 18 && player.health() <= 13 && Food.ready(player) > 0))
                    || entity.type().equals("minecraft:hoglin") && player.tick() < alert
                    || cover.approachingPiglin(player, entity))) {
                return true;
            }
        }
        return false;
    }

    boolean overworldArcherDanger(Observation player) {
        return player.dimension().equals("minecraft:overworld") && player.equipped("minecraft:shield")
                && (archers.recent(player) || archers.incoming(player) != null
                || archers.followUp(player) != null || player.inWater() && archers.tridentRecent(player)
                || archers.skeletonShot(player) != null || immediateThreat(player));
    }

    boolean interruptMenu(Observation player) {
        return player.burning() || player.inLava() || player.health() < health || immediateThreat(player)
                || player.tick() < rearTurnUntil
                || archers.incoming(player) != null || archers.followUp(player) != null
                || archers.skeletonShot(player) != null;
    }

    private boolean closeBlaze(Observation player) {
        return lastRanged != null && lastRanged.type().equals("minecraft:blaze")
                && player.tick() - lastRangedSeen <= 14 && lastRanged.distance(player) < 5.5;
    }

    private static boolean wearingGold(Observation player) {
        return player.inventory().stream().anyMatch(stack ->
                stack.slot() >= 36 && stack.slot() < 40 && stack.item().startsWith("minecraft:golden_"));
    }

    private boolean immediateDanger(Observation player) {
        if (expectVolley(player) || player.tick() < escapeUntil
                || player.tick() < guardUntil || player.tick() < watchUntil
                || player.tick() < deflectUntil || player.tick() < guardMeleeUntil
                || player.tick() < meleeUntil
                || player.dimension().equals("minecraft:the_nether")
                && player.tick() - struckAt < 45 && player.health() <= 10 && !cover.sheltered(player)
                || player.health() < health && (!player.burning()
                || player.dimension().equals("minecraft:the_nether") && !player.inLava()
                && health - player.health() > 1.2f
                && player.view().entities().stream().anyMatch(e -> e.type().equals("minecraft:blaze")))) {
            return true;
        }
        for (var entity : player.view().entities()) {
            if (entity.type().endsWith("fireball") || !ranged(entity.type())
                    && HOSTILES.contains(entity.type()) && entity.distance(player) < 4.5
                    || player.tick() < alert && (entity.type().equals("minecraft:enderman")
                    && entity.distance(player) < 5.8
                    || entity.type().equals("minecraft:zombified_piglin") && entity.distance(player) < 5.5
                    || entity.type().equals("minecraft:wolf") && entity.distance(player) < 7.0)
                    || entity.type().equals("minecraft:piglin") && entity.distance(player) < 6.0 && !wearingGold(player)
                    || entity.distance(player) < 3 && (HOSTILES.contains(entity.type())
                    || entity.type().equals("minecraft:enderman") || entity.type().equals("minecraft:piglin"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean coversEyes(Observation player, Observation.BlockFace block) {
        // The eye slice is 80% of the 0.6-block player width. Mere contact with a wall is outside it.
        return block != null && block.y() == (int) Math.floor(player.eyeY())
                && Math.abs(block.x() + 0.5 - player.x()) < 0.74
                && Math.abs(block.z() + 0.5 - player.z()) < 0.74
                && Mining.falling(block.block());
    }

    Controls defend(Observation player, boolean deferScan) {
        var action = defendInner(player, deferScan);
        if (action != null && player.inWater() && action.click() == null) {
            boolean jump = action.jump() || action.use() || player.air() < 290 || player.y() < 62.2;
            if (action.sneak() || jump != action.jump()) {
                return new Controls(action.yaw(), action.pitch(), action.forward(), action.backward(),
                        jump, action.sprint(), false, action.attack(), action.use(), action.hotbar(), null);
            }
        }
        return action;
    }

    private Controls defendInner(Observation player, boolean deferScan) {
        if (player.health() < health) {
            float damage = health - player.health();
            boolean freezeTick = player.freezing() && damage <= 2.2f && !immediateThreat(player);
            if (!player.burning() && !freezeTick) {
                struckAt = player.tick();
                lastHitDamage = damage;
                scan = 6;
                boolean rangedNetherHit = player.dimension().equals("minecraft:the_nether")
                        && player.view().entities().stream().anyMatch(e -> (e.type().equals("minecraft:arrow")
                        || e.type().endsWith("fireball")) && e.distance(player) < 8)
                        && player.view().entities().stream().noneMatch(e -> e.distance(player) < 3.2
                        && !ranged(e.type()) && (HOSTILES.contains(e.type())
                        || e.type().equals("minecraft:piglin") || e.type().equals("minecraft:enderman")));
                if (!rangedNetherHit) {
                    meleeUntil = player.tick() + 26;
                }
            } else if (player.dimension().equals("minecraft:the_nether") && !player.inLava()
                    && health - player.health() > 1.2f) {
                SeenEntity shooter = null;
                for (var e : player.view().entities()) {
                    if (e.type().equals("minecraft:blaze")
                            && (shooter == null || e.distance(player) < shooter.distance(player))) {
                        shooter = e;
                    }
                }
                if (shooter == null && seenBlaze != null && player.tick() - seenBlazeTick <= 20) {
                    shooter = seenBlaze;
                }
                if (shooter != null) {
                    struckAt = player.tick();
                    fireGuard = volleyBearing = shooter.aim(player);
                    deflectUntil = Math.max(deflectUntil, player.tick() + 28);
                }
            }
            if (!freezeTick) {
                alert = player.tick() + 80;
                ignoreUntil = 0;
                bypassUntil = 0;
            }
        }
        health = player.health();
        var block = player.view().crosshair();
        if (coversEyes(player, block)) {
            scan = 0;
            turns = 0;
            return Mining.breakBlock(player);
        }
        if (block != null && Mining.falling(block.block())
                && player.onGround() && Pos.feet(player).matches(block)) {
            scan = 0;
            turns = 0;
            if (player.tick() < alert && player.pitch() > 60) {
                return Controls.look(player.yaw(), -90);
            }
            return Mining.breakBlock(player);
        }
        if (player.tick() < alert) {
            for (var face : player.view().blocks()) {
                if (coversEyes(player, face)) {
                    return Pos.of(face).aim(player).pitch(0);
                }
            }
        }
        boolean shield = player.equipped("minecraft:shield");
        if (shield && player.y() >= 50 && player.dimension().equals("minecraft:overworld")
                && (!player.view().entities().isEmpty() || player.tick() - bearSeen <= 10)
                && (!player.inWater() || player.air() >= 290)) {
            var guard = guardBear(player);
            if (guard != null) {
                return guard;
            }
        }
        if (player.tick() < escapeUntil) {
            if (fleeingBrute) {
                if (!player.dimension().equals("minecraft:the_nether") || player.inLava()) {
                    escapeUntil = 0;
                    fleeingBrute = false;
                } else if (!player.onGround()) {
                    return Controls.look(escapeYaw, 32).move(true, false).run();
                } else {
                    colliding = player.horizontalCollision() ? colliding + 1 : 0;
                    if (shield && player.tick() >= shieldDisabledUntil && colliding >= 2
                            && player.view().entities().stream().noneMatch(e ->
                                    e.type().equals("minecraft:piglin_brute") && e.distance(player) < 4.5)
                            && player.view().entities().stream().anyMatch(e ->
                                    e.type().equals("minecraft:piglin") && e.distance(player) < 2.6)) {
                        escapeUntil = 0;
                        fleeingBrute = false;
                        bruteFleeAfter = player.tick() + 60;
                        colliding = 0;
                    } else if (Math.abs(Math.IEEEremainder(player.yaw() - escapeYaw, 360)) > 28) {
                        return Controls.look(escapeYaw, 38).sneaking();
                    } else {
                        boolean support = Explore.support(player, escapeYaw);
                        if (colliding >= 4 || !support || Explore.unsafe(player, escapeYaw)) {
                            if (escapeTurns >= 6) {
                                escapeUntil = 0;
                                fleeingBrute = false;
                                bruteFleeAfter = player.tick() + 45;
                            } else {
                                int[] turns = {72, -72, 115, -115, 35, -35};
                                escapeYaw = away + turns[escapeTurns++ % turns.length];
                                colliding = 0;
                                return Controls.look(escapeYaw, 38).sneaking();
                            }
                        } else {
                            boolean jump = !ceilingAbove(player) && Explore.jump(player);
                            return Controls.look(escapeYaw, 32).move(true, jump).run();
                        }
                    }
                }
            } else if (player.inWater()) {
                if ((!shield || fleeingWitch) && player.air() >= 210
                        && (fleeingWitch || fleeingArcher || player.health() <= 12
                        || player.find(item -> item.endsWith("_sword")) == null)) {
                    colliding = player.horizontalCollision() ? colliding + 1 : 0;
                    if (escapeOrigin == null || escapeOrigin.distance(player) > 0.8) {
                        escapeOrigin = Pos.feet(player);
                        escapeProgressTick = player.tick();
                    }
                    if (colliding >= 3 || player.tick() - escapeProgressTick >= 10) {
                        int[] turns = {90, -90, 135, -135, 180};
                        escapeYaw = away + turns[escapeTurns++ % turns.length];
                        escapeProgressTick = player.tick();
                        colliding = 0;
                    }
                    return Controls.look(escapeYaw, 10).move(true, true);
                }
            } else {
                colliding = player.horizontalCollision() ? colliding + 1 : 0;
                boolean unshielded = player.dimension().equals("minecraft:overworld") && !shield;
                if (unshielded && fleeingArcher && player.onGround()
                        && player.find(item -> item.endsWith("_sword")) != null
                        && player.view().entities().stream().anyMatch(e ->
                                ArcherGuard.archer(e.type()) && e.distance(player) < 2.2)) {
                    escapeUntil = 0;
                    fleeingArcher = false;
                } else if (fleeingWitch && player.onGround()
                        && player.find(item -> item.endsWith("_sword")) != null
                        && (colliding >= 4 || escapeTurns >= 2
                        || escapeOrigin != null && escapeOrigin.distance(player) < 1.2
                        && player.tick() - escapeProgressTick >= 14)) {
                    escapeUntil = 0;
                    fleeingWitch = false;
                    witchRushUntil = player.tick() + 120;
                    rearTurnYaw = away + 180;
                    rearTurnUntil = player.tick() + 5;
                    colliding = 0;
                } else if (unshielded && !fleeingArcher && player.onGround()
                        && player.find(item -> item.endsWith("_sword")) != null
                        && escapeStallTurns >= 2 && player.tick() - struckAt <= 35
                        && player.view().entities().stream().noneMatch(e ->
                                e.type().equals("minecraft:creeper") && e.distance(player) < 6)) {
                    escapeUntil = 0;
                    cornerFightUntil = player.tick() + 55;
                    rearTurnYaw = away + 180;
                    rearTurnUntil = player.tick() + 4;
                    escapeStallTurns = 0;
                    colliding = 0;
                } else if (unshielded && !fleeingArcher && !fleeingWitch && player.onGround()
                        && player.find(item -> item.endsWith("_sword")) != null
                        && escapeOrigin != null && escapeOrigin.distance(player) < 0.7
                        && (escapeStallTurns >= 1 || player.tick() - escapeProgressTick >= 7)) {
                    SeenEntity trappedCreeper = null;
                    for (var e : player.view().entities()) {
                        if (e.type().equals("minecraft:creeper") && e.distance(player) < 2.6
                                && (trappedCreeper == null || e.distance(player) < trappedCreeper.distance(player))) {
                            trappedCreeper = e;
                        }
                    }
                    if (trappedCreeper != null) {
                        escapeUntil = 0;
                        escapeStallTurns = 0;
                        colliding = 0;
                        return strike(player, trappedCreeper);
                    }
                } else {
                if (unshielded) {
                    if (escapeOrigin == null || escapeOrigin.distance(player) > 0.8) {
                        escapeOrigin = Pos.feet(player);
                        escapeProgressTick = player.tick();
                    } else if (player.tick() - escapeProgressTick >= (player.horizontalCollision() ? 5 : 9)
                            && player.onGround()) {
                        var hitFace = player.view().crosshair();
                        if (escapeStallTurns >= 2 && hitFace != null && hitFace.block().endsWith("_leaves")
                                && Pos.of(hitFace).distance(player) < 2.5 && player.view().targeted() == null) {
                            return player.still().mine();
                        }
                        int[] wide = fleeingArcher ? new int[]{90, -90, 135, -135, 180, 45, -45}
                                : new int[]{115, -115, 150, -150, 90, -90};
                        escapeYaw = away + wide[escapeStallTurns++ % wide.length];
                        escapeProgressTick = player.tick();
                        colliding = 0;
                    }
                    if (!steerEscape(player)) {
                        return Controls.look(away, 50).sneaking();
                    }
                } else if (colliding >= 6 || Explore.unsafe(player, escapeYaw)) {
                    escapeYaw = away + switch (escapeTurns++ % 5) {
                        case 0 -> 72;
                        case 1 -> -72;
                        case 2 -> fleeingArcher ? 45 : 127;
                        case 3 -> fleeingArcher ? -45 : -127;
                        default -> 0;
                    };
                    colliding = 0;
                }
                boolean support = Explore.support(player, escapeYaw);
                boolean stepUp = player.horizontalCollision() && !escapeWall(player, escapeYaw)
                        && !Explore.unsafe(player, escapeYaw);
                if (player.onGround() && !support && !stepUp
                        && (fleeingArcher || unshielded && cautiousEscape(player)
                        || player.y() > 74 && Explore.unsafe(player, escapeYaw))) {
                    return Controls.look(escapeYaw, 55).move(true, false).sneaking();
                }
                boolean jump = !ceilingAbove(player) && Explore.jump(player);
                var escape = Controls.look(escapeYaw, 32).move(true, jump);
                return support ? escape.run() : escape;
                }
            }
        }
        if (player.inWater() && player.air() < 210) {
            return null;
        }
        boolean nether = player.dimension().equals("minecraft:the_nether");
        boolean guardArchers = player.dimension().equals("minecraft:overworld") && shield;
        boolean trackArrows = guardArchers || nether && shield;
        boolean cave = player.y() < 55 && player.dimension().equals("minecraft:overworld");
        boolean evadeArrows = !shield && player.dimension().equals("minecraft:overworld")
                && (cave || player.y() > 58 && player.health() <= 8) && !player.inWater();
        boolean trackWater = !shield && player.dimension().equals("minecraft:overworld")
                && (player.inWater() || !player.onGround() && player.y() >= 60 && player.y() <= 65);
        boolean shieldHit = (trackArrows || evadeArrows || trackWater)
                && archers.observe(player, struckAt, player.tick() == guarding + 1);
        if (shieldHit) {
            lastBlocked = player.tick();
            if (!nether && player.inWater()) {
                meleeUntil = Math.max(meleeUntil, player.tick() + 26);
                scan = Math.max(scan, 4);
            }
        }
        if (!nether && shield && !shieldHit && player.tick() == struckAt && player.tick() == guarding + 1
                && lastHitDamage >= 2.0f && player.view().entities().stream().anyMatch(e ->
                        e.type().equals("minecraft:pillager") && e.distance(player) < 12)) {
            piercedUntil = player.tick() + 140;
        }
        wallPin = player.horizontalCollision() ? wallPin + 1 : 0;
        if (guardArchers && player.health() <= 6 && player.y() > 57 && player.onGround() && !player.inWater()
                && player.tick() >= downhillUntil && player.tick() % 3 == 0) {
            rememberRetreat(player);
        }
        if (nether) {
            cover.observe(player, struckAt, shieldHit);
            for (var entity : player.view().entities()) {
                if (entity.type().equals("minecraft:blaze")
                        && (seenBlazeTick != player.tick() || entity.distance(player) < seenBlaze.distance(player))) {
                    seenBlaze = entity;
                    seenBlazeTick = player.tick();
                }
            }
            if (player.tick() % 20 == 0) {
                bystanders.values().removeIf(until -> until <= player.tick());
            }
        }
        boolean leavingBlazes = nether && Nether.enoughRods(player);
        if (leavingBlazes && lastRanged != null && lastRanged.type().equals("minecraft:blaze")) {
            lastRanged = null;
        }
        SeenEntity threat = null;
        SeenEntity creeper = null;
        boolean nearbyCreeper = false;
        SeenEntity bear = null;
        SeenEntity nearbyWitch = null;
        SeenEntity splashPotion = null;
        SeenEntity nearbyArcher = null;
        SeenEntity piglin = nether ? cover.guardPiglin(player) : null;
        SeenEntity melee = null;
        SeenEntity approaching = null;
        SeenEntity spider = null;
        boolean smallFireball = false;
        double closestFireball = Double.POSITIVE_INFINITY;
        int nearbyBlazes = 0;
        int distantBlazes = 0;
        float firstBlazeYaw = Float.NaN;
        boolean blazeCrossfire = false;
        int nearbyBrutes = 0;
        int skeletons = 0;
        int arrows = nether ? player.count("minecraft:arrow") : 0;
        boolean underFire = player.tick() < alert || fireGuard != null && player.tick() - deflectUntil < 180;
        int blazeRange = arrows == 0 || player.find("minecraft:bow"::equals) == null ? 13
                : underFire ? 40 : arrows > 20 ? 33 : 25;
        double nearest = blazeRange + 1;
        for (var entity : player.view().entities()) {
            if (nether && (neutral(entity.type()) || entity.type().equals("minecraft:enderman"))) {
                bystanders.put(entity, player.tick() + 8);
            }
            if (nether && entity.type().equals("minecraft:small_fireball") && entity.distance(player) < 23) {
                smallFireball = true;
                closestFireball = Math.min(closestFireball, entity.distance(player));
            }
            if (nether && entity.type().equals("minecraft:piglin_brute") && entity.distance(player) < 7) {
                nearbyBrutes++;
            }
            if (nether && entity.type().equals("minecraft:skeleton") && entity.distance(player) <= 13) {
                skeletons++;
            }
            if (nether && entity.type().equals("minecraft:zombified_piglin") && player.tick() < alert
                    && entity.distance(player) < 4.5
                    && (piglin == null || entity.distance(player) < piglin.distance(player))) {
                piglin = entity;
            }
            if (leavingBlazes && entity.type().equals("minecraft:blaze")
                    && entity.distance(player) > (player.health() <= 10 || player.burning() ? 7.5 : 4.5)) {
                continue;
            }
            if (nether && entity.type().equals("minecraft:blaze")) {
                if (entity.distance(player) < 8) {
                    nearbyBlazes++;
                }
                if (entity.distance(player) < 18) {
                    distantBlazes++;
                    float byaw = entity.aim(player).yaw();
                    if (Float.isNaN(firstBlazeYaw)) {
                        firstBlazeYaw = byaw;
                    } else if (Math.abs(Math.IEEEremainder(byaw - firstBlazeYaw, 360)) > 32) {
                        blazeCrossfire = true;
                    }
                }
            }
            if ((HOSTILES.contains(entity.type()) || entity.type().equals("minecraft:arrow")
                    || entity.type().equals("minecraft:trident")) && entity.distance(player) < 18) {
                lastHostileSeen = player.tick();
            }
            if (!nether && entity.type().equals("minecraft:witch") && entity.distance(player) < 9.0
                    && (nearbyWitch == null || entity.distance(player) < nearbyWitch.distance(player))) {
                nearbyWitch = entity;
            }
            if (!nether && entity.type().equals("minecraft:splash_potion") && entity.distance(player) < 6.0
                    && (splashPotion == null || entity.distance(player) < splashPotion.distance(player))) {
                splashPotion = entity;
            }
            if (!nether && ArcherGuard.archer(entity.type()) && entity.distance(player) < 9.0
                    && (nearbyArcher == null || entity.distance(player) < nearbyArcher.distance(player))) {
                nearbyArcher = entity;
            }
            if (entity.type().equals("minecraft:polar_bear") && entity.distance(player) < 10
                    && (bear == null || entity.distance(player) < bear.distance(player))) {
                bear = entity;
            }
            if (guardArchers && player.y() < 55 && player.tick() - overheadSeen >= 160
                    && entity.type().equals("minecraft:creeper") && entity.hitY() > player.eyeY() + 5
                    && entity.distance(player) > 6 && entity.distance(player) <= 9
                    && Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z()) <= 2.2) {
                overhead = entity;
                overheadSeen = player.tick();
            }
            // A creeper on a high shelf or far below a ledge cannot reach us or ignite from this height.
            if (entity.type().equals("minecraft:creeper") && !entity.equals(player.view().targeted())) {
                if (entity.hitY() < player.y() - 2.2 && entity.distance(player) > 4.0) {
                    continue;
                }
                if (creeperRetreatUntil > 0 && player.tick() >= creeperRetreatUntil
                        && player.tick() < creeperRetreatUntil + 62
                        && (player.tick() >= meleeUntil
                        && (entity.distance(player) > 3.4 && entity.hitY() > player.eyeY() + 2
                        || cave && entity.distance(player) > 3.4 && entity.hitY() > player.eyeY() + 0.9
                        || cave && entity.distance(player) > 4.6 && entity.hitY() > player.eyeY() + 0.6)
                        || entity.distance(player) > 3.2 && entity.hitY() < player.y() - 1.0)) {
                    continue;
                }
            }
            if (entity.type().equals("minecraft:creeper") && entity.distance(player) < 6) {
                nearbyCreeper = true;
                if (entity.distance(player) < 4.6
                        && (creeper == null || entity.distance(player) < creeper.distance(player))) {
                    creeper = entity;
                }
            }
            if (entity.type().equals("minecraft:spider")
                    && player.dimension().equals("minecraft:overworld")
                    && player.tick() >= alert && entity.distance(player) > 3) {
                if (!shield && !deferScan && player.health() <= 6 && player.y() < 55 && player.onGround()
                        && !player.inWater() && entity.distance(player) < 6
                        && (spider == null || entity.distance(player) < spider.distance(player))) {
                    spider = entity;
                }
                continue;
            }
            // Walking toward a silverfish directly below a shaft only alternates between the two lips.
            if (cave && entity.type().equals("minecraft:silverfish") && entity.hitY() < player.y() - 1.5
                    && entity.distance(player) > 3 && !entity.equals(player.view().targeted())
                    && Math.hypot(entity.hitX() - player.x(), entity.hitZ() - player.z()) < 1) {
                continue;
            }
            boolean ranged = ranged(entity.type());
            if (cave && guardArchers && entity.type().equals("minecraft:zombie")
                    && entity.distance(player) < 7 && (approaching == null
                    || entity.distance(player) < approaching.distance(player))) {
                approaching = entity;
            }
            if (trackArrows && ranged && player.tick() - struckAt > 8 && archers.passing(player, entity)) {
                continue;
            }
            if (nether && ranged && player.tick() < repositionUntil && entity.distance(player) > 3) {
                continue;
            }
            if (nether && entity.type().equals("minecraft:skeleton") && entity.distance(player) > 3
                    && entity.hitY() < player.y() - 1.5 && entity.aim(player).pitch() > 40) {
                continue;
            }
            if ((nether || cave) && player.tick() < bypassUntil && entity.type().equals(bypassed.type())
                    && entity.distance(player) > Math.max(nether ? 3 : 2.6, bypassDistance - 0.7)
                    && Math.abs(entity.hitY() - bypassed.hitY()) < 0.72
                    && Math.hypot(entity.hitX() - bypassed.hitX(), entity.hitZ() - bypassed.hitZ()) < 1.15) {
                continue;
            }
            boolean witch = entity.type().equals("minecraft:witch");
            double radius = switch (entity.type()) {
                case "minecraft:creeper" -> 6;
                case "minecraft:blaze" -> blazeRange;
                case "minecraft:wither_skeleton" -> 5.8;
                case "minecraft:hoglin" -> player.tick() < alert ? 5.5 : 4.5;
                case "minecraft:piglin_brute" -> 10;
                case "minecraft:magma_cube" -> 5.4;
                case "minecraft:enderman" -> 5.8;
                case "minecraft:pillager" -> guardArchers ? 12 : 4.5;
                case "minecraft:skeleton", "minecraft:stray", "minecraft:bogged", "minecraft:parched" ->
                        guardArchers && player.health() <= 8 ? 13 : 9;
                default -> 4.5;
            };
            if (!witch && entity.distance(player) > radius
                    && (!ranged || player.tick() >= alert || entity.distance(player) >= 14)) {
                continue;
            }
            boolean retaliate = player.tick() < alert && (entity.type().equals("minecraft:polar_bear")
                    || entity.type().equals("minecraft:enderman")
                    || entity.type().equals("minecraft:wolf")
                    || !nether && neutral(entity.type()));
            if (!HOSTILES.contains(entity.type()) && !retaliate) {
                continue;
            }
            if ((nether || guardArchers) && !ranged && entity.distance(player) < 4.5
                    && (melee == null || entity.distance(player) < melee.distance(player))) {
                melee = entity;
            }
            if (entity.distance(player) < nearest) {
                threat = entity;
                nearest = entity.distance(player);
            }
        }
        if (skeletons >= 2) {
            pairedUntil = player.tick() + 12;
        }
        if (!shield && (threat != null || piglin != null || smallFireball || player.tick() < meleeUntil)
                && player.tick() >= equipShieldAfter && player.menu().kind().equals("inventory")
                && player.menu().cursor() == null && player.inventory().stream().noneMatch(stack -> stack.slot() == 40)) {
            var spare = player.find("minecraft:shield"::equals);
            if (spare != null) {
                equipShieldAfter = player.tick() + 8;
                return player.still().click(player.menu().inventorySlot(spare.slot()), 0, Controls.Input.QUICK_MOVE);
            }
        }
        if (bear != null && (threat == null || threat == bear)) {
            if (!player.inWater()
                    && (!player.equipped("minecraft:shield") || bear.distance(player) > 3.6 && player.tick() >= alert)) {
                return flee(player, bear, 40);
            }
            if (player.inWater() && player.air() >= 210 && bear.distance(player) < 8
                    && (!player.equipped("minecraft:shield")
                    && (player.find(item -> item.endsWith("_sword")) == null || player.health() <= 12)
                    || bear.distance(player) >= 3.6 && (player.health() <= 10 || player.tick() < alert))) {
                return flee(player, bear, 32);
            }
        }
        if (guardArchers && nearbyCreeper && archers.recent(player) && player.tick() >= mixedGuardUntil + 40) {
            mixedGuardUntil = player.tick() + 16;
        }
        boolean mixed = guardArchers && nearbyCreeper && player.tick() < mixedGuardUntil;
        if (creeper != null && (!player.inWater() || shield)) {
            if (player.tick() >= protectUntil) {
                creeperStall = 0;
            }
            threat = creeper;
            nearest = creeper.distance(player);
            lastCreeper = creeper;
            protectUntil = player.tick() + 18;
        } else if (player.tick() < protectUntil && lastCreeper != null && (!player.inWater() || shield)
                && player.equipped("minecraft:shield") && lastCreeper.distance(player) < 5.5) {
            var aim = lastCreeper.aim(player);
            if (cave && !player.inWater() && lastCreeper.hitY() > player.eyeY() + 0.5
                    && lastCreeper.distance(player) < 4.5 && player.tick() >= protectUntil - 13
                    && aim.pitch() > -55) {
                aim = Controls.look(aim.yaw() + 180, 10);
            } else if (guardArchers) {
                aim = archers.coverBlast(player, aim);
            }
            var equip = guardArchers ? prepareShield(player, aim) : arm(player);
            if (cave && equip == null) {
                guarding = player.tick();
            }
            if (player.inWater()) {
                return equip != null ? equip.move(false, true)
                        : aim.move(false, player.air() < 280).retreat().interact();
            }
            return equip != null ? equip : aim.interact().sneaking();
        }
        var centered = player.view().targeted();
        if (threat != null && centered != null && centered.type().equals(threat.type())
                && centered.distance(player) <= 3
                && !threat.type().equals("minecraft:creeper")) {
            threat = centered;
            nearest = centered.distance(player);
        }
        if (trackWater) {
            var dodgeTrident = archers.evadeTrident(player);
            if (dodgeTrident != null) {
                return dodgeTrident;
            }
        }
        if (evadeArrows && nearest > 4.5 && creeper == null && !(cave && nearbyCreeper) && !deferScan) {
            var dodge = archers.dodge(player);
            if (dodge != null) {
                return dodge;
            }
        }
        if (nether && shield && melee != null && melee.type().equals("minecraft:wither_skeleton")
                && melee.distance(player) <= 3) {
            // Knocking a skeleton back out of reach does not put it back across a ledge.
            bypassUntil = 0;
            closeMelee = melee;
            guardMeleeUntil = player.tick() + 16;
            if (threat != null && threat.type().equals("minecraft:blaze")) {
                threat = melee;
                nearest = melee.distance(player);
            }
        }
        if (nether && shield && melee == null && player.tick() < guardMeleeUntil
                && closeMelee.type().equals("minecraft:wither_skeleton") && closeMelee.distance(player) < 4.5) {
            melee = closeMelee;
        }
        var incoming = trackArrows && creeper == null ? archers.incoming(player) : null;
        if (guardArchers && incoming == null && creeper == null && (threat == null || melee != null)) {
            incoming = archers.followUp(player);
        }
        if (guardArchers && incoming == null && !nearbyCreeper && !deferScan) {
            incoming = archers.crossfire(player, cave ? (melee != null ? melee : approaching) : null);
        }
        if (guardArchers && incoming == null && (threat == null || ArcherGuard.bowArcher(threat.type()))) {
            incoming = archers.skeletonShot(player);
            if (incoming == null && threat == null && spider == null) {
                incoming = checkOverhead(player);
            }
            if (incoming == null && !deferScan && drawingAt == null && !nearbyCreeper && melee == null
                    && player.tick() - lastHit > 45 && !immediateDanger(player)
                    && player.view().entities().stream().noneMatch(entity -> HOSTILES.contains(entity.type())
                    && !ArcherGuard.bowArcher(entity.type()) && entity.distance(player) < 8)) {
                boolean ledgeWindow = cave && archers.ledgeReload(player);
                if (ledgeWindow || archers.safeReloadMeal(player)) {
                    var meal = archers.reloadMeal(player);
                    if (meal != null) {
                        return meal;
                    }
                    if (ledgeWindow) {
                        incoming = archers.backFromLedge(player);
                    }
                }
            }
        }
        if (incoming != null) {
            drawingAt = null;
            var equip = guardArchers ? prepareShield(player, incoming) : arm(player);
            if (equip != null) {
                return equip;
            }
            guarding = player.tick();
            var guard = splitGuard(player, incoming, melee);
            if (guardArchers && player.inWater() && melee == null && !nearbyCreeper) {
                return archers.tridentRecent(player)
                        ? guard.move(false, true).retreat().interact()
                        : guard.move(false, true).interact();
            }
            if (guardArchers && !player.inWater() && melee == null && !nearbyCreeper
                    && archers.tridentRecent(player) && player.onGround()
                    && !Explore.unsafe(player, guard.yaw() + 180)
                    && Explore.support(player, guard.yaw() + 180)) {
                return guard.retreat().interact().sneaking();
            }
            return nether ? cover.shield(player, guard) : guard.interact().sneaking();
        }
        // At sword range the first shot can hit the shield between observations.
        if (nether && shieldHit && !smallFireball && melee == null && piglin == null
                && threat != null && threat.type().equals("minecraft:blaze") && nearest < 5.5
                && player.tick() - volleyStart > 40 && player.tick() >= deflectUntil) {
            volleyStart = player.tick();
            volleyFrom = Pos.feet(player);
            sustainedVolley = false;
            fireGuard = volleyBearing = threat.aim(player);
            deflectUntil = player.tick() + 18;
        }
        // After a confirmed block, leave enough of the lull for a full meal. A new projectile still preempts it.
        if (nether && shieldHit && !smallFireball && deflectUntil == player.tick() + VOLLEY_GUARD - 1
                && nearbyBlazes >= 2 && nearest >= 5.5 && player.burning() && player.food() < 18
                && player.health() <= 15 && Food.ready(player) > 0) {
            deflectUntil = player.tick() + 8;
        }
        if (nether && shieldHit && (smallFireball || threat != null && threat.type().equals("minecraft:blaze")
                || lastRanged != null && lastRanged.type().equals("minecraft:blaze")
                && player.tick() - lastRangedSeen <= 14)) {
            if (player.tick() - lastBlazeBlock > 160 || lastHit > lastBlazeBlock) {
                blazeBlocks = 1;
            } else {
                blazeBlocks++;
            }
            lastBlazeBlock = player.tick();
        }
        int shieldDur = shield ? shieldDurability(player) : 0;
        boolean hoveringBlaze = threat != null && threat.type().equals("minecraft:blaze")
                && nearest > 3.2 && threat.aim(player).pitch() < -25 && firingFrom != null
                && player.tick() - firingSince > 45 && player.count("minecraft:bow") == 0;
        boolean shieldDrain = nether && shield && threat != null && threat.type().equals("minecraft:blaze")
                && nearest > 3.05 && (nearbyBlazes >= 2 && blazeBlocks >= 4 && player.tick() - lastHit > 60
                || distantBlazes >= 3 && blazeBlocks >= 2 && player.tick() - lastHit > 40
                || blazeCrossfire && (player.burning() || player.health() <= 16 || blazeBlocks >= 2)
                || distantBlazes >= 2 && (player.health() <= 11 || player.burning() && player.health() <= 16)
                || hoveringBlaze
                || shieldDur > 0 && shieldDur <= 80 && player.count("minecraft:shield") == 0);
        boolean unshieldedBlaze = nether && !shield && threat != null
                && threat.type().equals("minecraft:blaze") && nearest > 3.5
                && player.count(Mining::filler) >= 10;
        boolean freshLull = deflectUntil > 0 && player.tick() >= deflectUntil && player.tick() - deflectUntil < 45;
        boolean closeLethal = shield && player.health() <= 8 && nearest < 8.5
                && (!freshLull || nearest < 4.5 || player.health() <= 5.5) && !cover.building(player);
        if (nether && (shieldDrain || unshieldedBlaze || cover.building(player)) && !closeLethal
                && (unshieldedBlaze || closestFireball > 6.5 && !expectVolley(player) && player.tick() >= deflectUntil)
                && player.onGround() && !player.inLava() && !deferScan
                && threat != null && threat.type().equals("minecraft:blaze") && nearest > 3.05) {
            var screen = cover.screen(player, threat, true, true, true);
            if (screen != null) {
                if (drawingAt != null) {
                    drawingAt = null;
                    return lowerBow(player);
                }
                return screen;
            }
            if ((shieldDrain || unshieldedBlaze) && !smallFireball) {
                var back = cover.backstep(player, threat.aim(player));
                if (back != null) {
                    guarding = player.tick();
                    return shield ? back.interact().sneaking() : back.sneaking();
                }
            }
        }
        if (nether && threat != null && threat.type().equals("minecraft:piglin_brute") && nearest < 3.5
                && (shieldHit || struckAt == player.tick())) {
            shieldDisabledUntil = player.tick() + 100;
        }
        if (nether && (nearest > 3.1 || threat != null && threat.type().equals("minecraft:blaze")
                || shield && (smallFireball || player.tick() < deflectUntil))) {
            var response = fireball(player, melee != null ? melee : threat != null ? threat : piglin, deferScan);
            if (response != null) {
                drawingAt = null;
                return response;
            }
        }
        if (nether && (shieldHit || struckAt == player.tick()) && piglin != null && piglin.distance(player) < 9.0) {
            int weight = struckAt == player.tick() ? 2 : 1;
            if (player.tick() - lastPiglinBlock > 100) {
                piglinBlocks = weight;
            } else {
                piglinBlocks += weight;
            }
            lastPiglinBlock = player.tick();
        }
        // Keep an active piglin guard when a brute first comes into view beyond sword reach.
        if (piglin != null && (threat == null
                || ranged(threat.type()) && nearest > 3.2 && piglin.distance(player) < nearest
                || shield && threat.type().equals("minecraft:piglin_brute") && nearest > 3
                && piglin.distance(player) < 3 && player.view().entities().contains(piglin))) {
            if (drawingAt != null) {
                drawingAt = null;
                return lowerBow(player);
            }
            float piglinAway = 180 + piglin.aim(player).yaw();
            boolean canFleePiglin = !player.horizontalCollision()
                    && Explore.support(player, piglinAway) && !Explore.unsafe(player, piglinAway);
            boolean piglinDrain = shield && !player.inLava() && canFleePiglin && piglin.distance(player) >= 3.2
                    && (!wearingGold(player) && piglin.distance(player) < 9.0
                    && player.tick() - lastPiglinBlock <= 8
                    && (piglinBlocks >= 4 && player.tick() - lastPiglinBlock < 80
                    || shieldDur > 0 && shieldDur <= 80 && player.count("minecraft:shield") == 0));
            if (!shield || piglinDrain) {
                if (!player.inLava() && player.tick() >= bruteFleeAfter
                        && (piglinDrain || (player.tick() < alert || piglin.distance(player) < 4.5) && canFleePiglin)) {
                    piglinBlocks = 0;
                    fleeingBrute = true;
                    fleeingArcher = false;
                    escapeUntil = player.tick() + 50;
                    away = piglinAway;
                    escapeYaw = away;
                    colliding = 0;
                    escapeTurns = 0;
                    scan = 0;
                    return Controls.look(escapeYaw, 38).sneaking();
                }
                return cover.backstep(player, piglin.aim(player));
            }
            if (!wearingGold(player) && piglin.type().equals("minecraft:piglin") && piglin.distance(player) < 2.8
                    && (player.tick() - struckAt < 80 || piglinBlocks >= 2 || piglin.distance(player) < 2.0)) {
                return strike(player, piglin);
            }
            guarding = player.tick();
            var equip = arm(player);
            return equip != null ? equip : cover.shield(player, piglin.aim(player));
        }
        if (nether && drawingAt != null && (threat == null || !drawingAt.equals(threat.type()))) {
            // The ballistic correction can briefly move a partially visible blaze out of sight.
            // Reacquire at the original angle, but never release on a remembered target.
            if (threat == null && drawingAt.equals("minecraft:blaze") && lastRanged != null
                    && player.tick() - lastRangedSeen <= 2 && player.tick() - drawStart <= 23
                    && player.onGround() && !immediateDanger(player) && !cover.building(player)
                    && !obstructed(player, lastRanged, lastRanged.distance(player) + 2)) {
                return lastRanged.aim(player).interact().sneaking();
            }
            drawingAt = null;
            return lowerBow(player);
        }
        if (nether && shield && player.tick() < guardMeleeUntil && melee != null
                && melee.type().equals("minecraft:wither_skeleton")
                && threat != null && threat.type().equals("minecraft:blaze")) {
            var equip = arm(player);
            guarding = player.tick();
            return equip != null ? equip : splitGuard(player, threat.aim(player), melee).interact().sneaking();
        }
        // Low hunger prevents regeneration. Make room for a meal instead of jumping into the pack.
        if (nearbyBlazes >= 2 && shield && (player.health() <= 13 || player.burning() && player.health() < 16)
                && player.food() < 18
                && player.tick() >= withdrawUntil + 60 && Food.ready(player) > 0) {
            withdrawUntil = player.tick() + 95;
        }
        if (nether && nearest > 3.2 && !deferScan && !immediateDanger(player)) {
            boolean sheltered = cover.sheltered(player);
            // A single column can hide the first shooter while a second group still has a clear angle.
            if (sheltered && nearest >= 4.0 && threat != null && threat.type().equals("minecraft:blaze")
                    && (player.health() <= 14 || player.burning() || player.food() < 18)
                    && cover.reinforce(player, threat)) {
                sheltered = false;
            }
            if (sheltered) {
                if ((nearest >= 5.5 || nearest >= 4.5 && threat != null && threat.type().equals("minecraft:blaze"))
                        && player.food() < 20 && Food.ready(player) > 0) {
                    return null;
                }
                if (nearest >= 5.5) {
                    var equip = arm(player);
                    if (equip != null) {
                        return equip;
                    }
                    var look = threat == null ? cover.watchOpening(player) : threat.aim(player);
                    if (shield) {
                        guarding = player.tick();
                        return look.interact().sneaking();
                    }
                    return look.sneaking();
                }
            }
            boolean urgent = !closeLethal && threat != null && threat.type().equals("minecraft:blaze") && nearest >= 3.6
                    && (player.burning() && player.health() <= 11
                    && (player.food() < 20 && Food.ready(player) > 0 || nearest >= 6.5 && threat.aim(player).pitch() < -35)
                    || player.health() <= 9 && (player.burning() || player.food() < 18));
            boolean lull = !shield || urgent || !closeLethal && shieldDrain
                    || deflectUntil > 0 && player.tick() - deflectUntil < 70;
            var screen = closeLethal ? null : cover.screen(player, threat, lull,
                    player.tick() < withdrawUntil && player.food() < 18 || shieldDrain, shieldDrain || urgent);
            if (screen != null) {
                if (drawingAt != null) {
                    drawingAt = null;
                    return lowerBow(player);
                }
                return screen;
            }
        }
        if (nether && shield && player.tick() < withdrawUntil && player.food() < 18
                && threat != null && threat.type().equals("minecraft:blaze") && nearest > 3) {
            lastRanged = threat;
            lastRangedSeen = player.tick();
            drawingAt = null;
            var equip = arm(player);
            if (equip != null) {
                return equip;
            }
            guarding = player.tick();
            return cover.shield(player, threat.aim(player));
        }
        if (player.tick() < ignoreUntil && nearest > 4.5) {
            return null;
        }
        if (nearest <= 3 || threat == null || !ranged(threat.type())) {
            drawingAt = null;
        }
        if (!nether && player.inWater() && splashPotion != null && player.health() <= 10 && player.air() >= 220) {
            return flee(player, splashPotion, 40);
        }
        if (!nether && !player.inWater() && creeper == null && !nearbyCreeper
                && player.tick() >= witchRushUntil) {
            if (nearbyWitch != null && (player.health() <= 10
                    || nearbyWitch.distance(player) >= 3.5 && player.health() <= 14)) {
                return flee(player, nearbyWitch, 90);
            }
            if (splashPotion != null && player.health() <= 12) {
                return flee(player, splashPotion, 60);
            }
            if (!shield && player.health() <= 6 && nearbyArcher != null
                    && (nearbyArcher.distance(player) >= 2.4 || player.find(item -> item.endsWith("_sword")) == null)) {
                return flee(player, nearbyArcher, 90);
            }
        }
        boolean waterSurface = player.inWater() && player.y() >= 58
                || !player.onGround() && player.y() >= 60.5 && player.y() <= 64.5;
        if (!nether && !shieldHit && player.tick() - struckAt <= 2 && !player.burning() && !player.inLava()
                && creeper == null && !nearbyCreeper
                && (threat != null && nearest > 3.2 && !ranged(threat.type()) && player.onGround() && !player.inWater()
                || shield && threat == null && waterSurface && lastHitDamage >= 2.5f
                || shield && !player.inWater() && player.onGround()
                && player.tick() == struckAt && player.tick() == guarding + 1
                && threat != null && !threat.type().equals("minecraft:pillager")
                && (lastHitDamage >= 1.5f && ranged(threat.type())
                || lastHitDamage >= 2.0f && !ranged(threat.type()) && nearest >= 1.2
                && player.view().entities().stream().noneMatch(e ->
                        (ranged(e.type()) || e.type().equals("minecraft:creeper")
                        || e.type().equals("minecraft:arrow")) && e.distance(player) < 16)))) {
            rearTurnYaw = player.yaw() + 180;
            rearTurnUntil = player.tick() + 5;
        }
        if (!nether && player.tick() < rearTurnUntil && creeper == null && !nearbyCreeper
                && (threat == null || nearest > 3.2 || ranged(threat.type())
                || shield && !player.inWater() && player.onGround() && nearest >= 1.2)
                && (player.onGround() && !player.inWater() || shield && waterSurface)) {
            var look = Controls.look(rearTurnYaw, 10).move(false, player.inWater());
            if (shield) {
                var equip = prepareShield(player, look);
                if (equip != null) {
                    return equip;
                }
                guarding = player.tick();
                return waterSurface ? look.interact() : look.interact().sneaking();
            }
            return look.sneaking();
        }
        if (threat == null) {
            if (!shield && !cave && !nether && !deferScan && player.onGround() && !player.inWater()
                    && player.tick() - escapeUntil > 120 && player.view().entities().size() >= 2) {
                SeenEntity distantCreeper = null;
                boolean escort = false;
                for (var entity : player.view().entities()) {
                    if (Math.abs(entity.hitY() - player.eyeY()) > 3) {
                        continue;
                    }
                    if (entity.type().equals("minecraft:creeper") && entity.distance(player) < 10) {
                        distantCreeper = entity;
                    } else if (HOSTILES.contains(entity.type()) && entity.distance(player) < 7) {
                        escort = true;
                    }
                }
                if (escort && distantCreeper != null) {
                    return flee(player, distantCreeper, 32).sneaking();
                }
            }
            if (spider != null) {
                if (player.tick() >= watchSpiderUntil + 70) {
                    watchSpiderUntil = player.tick() + 23;
                }
                if (player.tick() < watchSpiderUntil) {
                    var equip = arm(player);
                    return equip != null ? equip : spider.aim(player);
                }
            }
            if (nether && player.tick() < guardMeleeUntil && shield) {
                var equip = arm(player);
                if (equip != null) {
                    return equip;
                }
                guarding = player.tick();
                return closeMelee.aim(player).pitch(5).interact().sneaking();
            }
            boolean archer = guardArchers && lastRanged != null && ArcherGuard.archer(lastRanged.type());
            if (nether && shield && closeBlaze(player)) {
                guarding = player.tick();
                var equip = arm(player);
                return equip != null ? equip : cover.shield(player, lastRanged.aim(player));
            }
            int rangedWindow = nether ? 8 : archer ? (archers.crowded(player) && player.health() <= 6 ? 18 : 8) : 45;
            if (lastRanged != null && player.tick() - lastRangedSeen <= rangedWindow
                    && (archer ? !deferScan : player.tick() - lastHit > 12 && lastRanged.distance(player) > 2.8)
                    && player.onGround() && !player.inWater()
                    && player.equipped("minecraft:shield")
                    && !lastRanged.type().equals("minecraft:witch")) {
                var aim = lastRanged.aim(player);
                var equip = cave && archer ? prepareShield(player, aim) : arm(player);
                if (equip != null) {
                    return equip;
                }
                if (archer) {
                    guarding = player.tick();
                    return aim.interact().sneaking();
                }
                var hit = player.view().crosshair();
                if (hit != null && Mining.vegetation(hit.block()) && Pos.of(hit).distance(player) < 3.2) {
                    return aim.mine();
                }
                boolean advance = !nether && lastRanged.distance(player) > 2.2 && !Explore.unsafe(player, aim.yaw());
                return approachRanged(player, aim, advance, lastRanged);
            }
            fighting = 0;
            // A four-tick rear scan also releases the use key just before a meal finishes.
            if (nether && deflectUntil > 0 && player.tick() - deflectUntil < 120
                    && player.health() < 18 && player.food() < 20 && !imminentHit(player)
                    && player.inventory().stream().anyMatch(stack -> stack.slot() == player.selectedSlot()
                    && Food.edible(stack.item()) && !Food.raw(stack.item()))) {
                return null;
            }
            if (nether && shield && player.onGround() && player.burning() && player.health() < 12
                    && !player.inLava() && !immediateDanger(player) && volleyBearing != null
                    && player.tick() >= deflectUntil && player.tick() < deflectUntil + 40
                    && volleyFrom != null && volleyFrom.distance(player) < 6
                    && (player.food() == 20 || Food.ready(player) == 0)) {
                var equip = arm(player);
                if (equip != null) {
                    return equip;
                }
                guarding = player.tick();
                return cover.shield(player, volleyBearing);
            }
            if (nether && shield && !deferScan && !player.burning() && !player.inLava()) {
                var brace = cover.crossingGuard(player);
                if (brace != null) {
                    var equip = prepareShield(player, brace);
                    if (equip != null) {
                        return equip;
                    }
                    guarding = player.tick();
                    return brace.interact().sneaking();
                }
            }
            if (scan > 0) {
                scan--;
                var look = Controls.look(player.yaw() + 65, 10).move(false, player.inWater());
                boolean suffocateLike = !nether && lastHitDamage <= 1.15f
                        && player.tick() - lastHostileSeen > 40
                        && !archers.recent(player) && !archers.tridentRecent(player);
                // Releasing the shield for even one scan tick restarts its blocking delay.
                if (!suffocateLike && (cave || player.inWater()) && shield
                        && (archers.recent(player) || archers.tridentRecent(player)
                        || player.tick() == guarding + 1 || player.inWater() && player.tick() < meleeUntil)) {
                    var equip = prepareShield(player, look);
                    if (equip != null) {
                        return equip;
                    }
                    guarding = player.tick();
                    return player.inWater() ? look.interact() : look.interact().sneaking();
                }
                if (!suffocateLike && (guardArchers && archers.recent(player)
                        || nether && shield && (player.tick() < meleeUntil || player.tick() == guarding + 1))
                        && holdingSword(player)) {
                    guarding = player.tick();
                    return look.interact();
                }
                return look;
            }
            if (cave && shield && player.onGround() && !player.inWater() && !player.burning()
                    && !player.inLava() && player.health() <= 4.5
                    && (player.tick() - struckAt < 90
                    && lastHitDamage > 1.15f && lastHitDamage < 8.0f
                    && (player.tick() - lastHostileSeen <= 40 || archers.recent(player)
                    || player.food() >= 18 && player.tick() - lastHostileSeen <= 80)
                    || archers.recentBlock(player))) {
                var look = lastRanged != null && player.tick() - lastRangedSeen <= 45
                        && ArcherGuard.archer(lastRanged.type())
                        ? lastRanged.aim(player)
                        : Controls.look(player.yaw() + 65, 10);
                var equip = prepareShield(player, look);
                if (equip != null) {
                    return equip;
                }
                guarding = player.tick();
                return look.interact().sneaking();
            }
            return deferScan ? null : checkRear(player);
        }
        if (ranged(threat.type())) {
            if (nether && nearest > 3) {
                if (firingFrom == null || firingFrom.distance(player) > 1.3
                        || Math.abs(firingFrom.y() - player.y()) > 1.2 || player.tick() - lastRangedSeen > 65) {
                    firingFrom = Pos.feet(player);
                    firingSince = player.tick();
                } else if (player.tick() - firingSince > 110) {
                    repositionUntil = player.tick() + 45;
                    firingFrom = null;
                    lastRanged = null;
                    boolean drawing = drawingAt != null;
                    drawingAt = null;
                    return drawing ? lowerBow(player) : null;
                }
            }
            lastRanged = threat;
            lastRangedSeen = player.tick();
        } else {
            lastRanged = null;
        }
        turns = 0;
        scan = 3;
        boolean armed = player.find(item -> item.endsWith("_sword")) != null;
        if (threat.type().equals("minecraft:creeper") && (!player.inWater() || player.equipped("minecraft:shield"))) {
            if (player.equipped("minecraft:shield")) {
                var aim = threat.aim(player);
                if (guardArchers) {
                    aim = archers.coverBlast(player, aim);
                }
                var equip = guardArchers ? prepareShield(player, aim) : arm(player);
                if (equip != null) {
                    return player.inWater() ? equip.move(false, true) : equip;
                }
                if (cave || player.inWater()) {
                    guarding = player.tick();
                }
                if (player.inWater()) {
                    return aim.move(false, player.air() < 280).retreat().interact();
                }
                if (guardArchers && player.health() <= 6 && player.y() > 57 && player.onGround()) {
                    if (player.tick() >= downhillUntil + 80 && threat.hitY() < player.y() - 0.5 && aim.pitch() > 35) {
                        downhillUntil = player.tick() + 44;
                    }
                    if (player.tick() < downhillUntil) {
                        return backFromSlope(player, aim);
                    }
                }
                // On an upper or lower ledge the creeper may never move or start its fuse at this distance.
                boolean standoff = cave && !mixed && nearest >= 2.9
                        && !threat.equals(player.view().targeted()) && aim.pitch() < -12;
                boolean belowLedge = nearest > 3.0 && threat.hitY() < player.y() - 1.0 && aim.pitch() > 42
                        && !threat.equals(player.view().targeted());
                if (player.tick() >= creeperRetreatUntil && player.onGround()
                        && (standoff || belowLedge || nearest > 3.2 && aim.pitch() < -30 && player.horizontalCollision())) {
                    if (++creeperStall >= (standoff ? 36 : 18)) {
                        creeperRetreatUntil = player.tick() + 52;
                        creeperStall = 0;
                    }
                } else {
                    creeperStall = 0;
                }
                if ((nearest < 2.9 || player.tick() < creeperRetreatUntil) && !Explore.unsafe(player, aim.yaw() + 180)) {
                    return aim.retreat().interact().sneaking();
                }
                boolean closer = nearest > 3.2 && !mixed && !archers.recent(player) && !belowLedge
                        && !Explore.unsafe(player, aim.yaw())
                        && !(nearest > 4.4 && waterStepAhead(player, aim.yaw()));
                return aim.move(closer, false).interact().sneaking();
            }
            return flee(player, threat, 48);
        }
        if (nether && !shield && ranged(threat.type()) && nearest > 3) {
            if (player.onGround() && player.tick() >= deflectUntil && !expectVolley(player)) {
                var shot = returnFire(player, threat, nearest);
                if (shot != null) {
                    return shot;
                }
            }
            if (drawingAt != null) {
                drawingAt = null;
                return lowerBow(player);
            }
            return cover.backstep(player, threat.aim(player));
        }
        if (nether && threat.type().equals("minecraft:piglin_brute") && player.onGround() && !player.inLava()
                && player.tick() >= bruteFleeAfter) {
            boolean evadeBrute = nearest > 2.4 || nearbyBrutes >= 2 || player.tick() < shieldDisabledUntil
                    || player.health() < 14;
            if (evadeBrute) {
                fleeingBrute = true;
                fleeingArcher = false;
                escapeUntil = player.tick() + 50;
                away = 180 + threat.aim(player).yaw();
                escapeYaw = away;
                colliding = 0;
                escapeTurns = 0;
                scan = 0;
                return Controls.look(escapeYaw, 38).sneaking();
            }
        }
        boolean waterFlee = player.inWater() && !player.equipped("minecraft:shield") && player.air() >= 210
                && (!armed || player.health() < 8 || ArcherGuard.archer(threat.type()) && nearest > 4.0);
        boolean caveArcherFlee = !player.inWater() && !player.equipped("minecraft:shield")
                && ArcherGuard.archer(threat.type())
                && (player.health() < 8 && nearest > 3.5 || player.health() <= 12 && nearest > 5.5
                || threat.hitY() < player.y() - 0.8 && threat.aim(player).pitch() > 50 && nearest > 2.2);
        boolean fleeWitch = threat.type().equals("minecraft:witch") && player.tick() >= witchRushUntil
                && (nearest >= 3.5 || !player.equipped("minecraft:shield") || !armed || player.health() < 6);
        int closeMelees = 0;
        if (!player.equipped("minecraft:shield") && !player.inWater()) {
            for (var entity : player.view().entities()) {
                if (HOSTILES.contains(entity.type()) && !ranged(entity.type())
                        && !neutral(entity.type()) && entity.distance(player) < 4.5) {
                    closeMelees++;
                }
            }
        }
        boolean fleeSwarm = !player.equipped("minecraft:shield") && !player.inWater()
                && player.tick() >= cornerFightUntil
                && (closeMelees >= 3 || closeMelees >= 2 && player.health() <= 10);
        boolean wolfStand = threat.type().equals("minecraft:wolf") && armed && nearest < 5.0;
        if (waterFlee || caveArcherFlee || fleeSwarm || !player.inWater() && !wolfStand && (fleeWitch
                || !player.equipped("minecraft:shield")
                && (!armed || player.tick() >= cornerFightUntil && player.health() < 8 && player.y() > 58))) {
            return flee(player, threat, 90);
        }
        fighting++;
        if ((guardArchers || nether && shield && nearest <= 3) && ArcherGuard.archer(threat.type())
                && archers.stalled(player, threat, lastHit)) {
            fighting = 0;
            scan = 0;
            lastRanged = null;
            boolean drawing = drawingAt != null;
            drawingAt = null;
            return drawing ? lowerBow(player) : null;
        }
        if (fighting > 170 && nearest > 5.0) {
            ignoreUntil = player.tick() + 50;
            fighting = 0;
            if (nether && drawingAt != null) {
                drawingAt = null;
                return lowerBow(player);
            }
            return null;
        }
        if (!ranged(threat.type()) && (nether && nearest > 3 && fighting > 40
                || cave && nearest > 2.8 && threat.hitY() > player.eyeY() + 0.8 && fighting > 30
                || cave && nearest > 2.8 && fighting > 45 && player.tick() - lastHit > 45
                && player.tick() - struckAt > 45 && player.tick() - lastBlocked > 45
                && (threat.hitY() < player.y() - 1.0 || threat.hitY() > player.eyeY() + 0.8
                || player.horizontalCollision()))) {
            // A hostile across or above a ledge can stay in view indefinitely without entering melee range.
            bypassUntil = player.tick() + 180;
            bypassed = threat;
            bypassDistance = nearest;
            fighting = 0;
            guardMeleeUntil = 0;
            return null;
        }
        if (nether && threat.type().equals("minecraft:magma_cube")) {
            closeMelee = threat;
            guardMeleeUntil = player.tick() + 20;
            if (nearest <= 3) {
                bypassUntil = 0;
            }
        }
        if (nearest > 3 && player.equipped("minecraft:shield")
                && ranged(threat.type()) && !threat.type().equals("minecraft:witch")) {
            if (nether && player.onGround()) {
                // A skeleton can have its first shot ready before we see it from the walkway.
                if (threat.type().equals("minecraft:skeleton")) {
                    if (player.tick() - archerSeen > 60) {
                        blockArrowUntil = player.tick() + 18;
                    }
                    archerSeen = player.tick();
                    boolean paired = player.tick() < pairedUntil;
                    var aim = threat.aim(player);
                    var step = paired ? cover.regainFooting(player, aim) : null;
                    if (paired && threat.type().equals(drawingAt) && launchedArrow(player)) {
                        blockArrowUntil = player.tick() + 12;
                    }
                    if (player.tick() < blockArrowUntil || paired && (step != null || !cover.supported(player))) {
                        drawingAt = null;
                        var equip = paired ? prepareShield(player, aim) : arm(player);
                        if (equip != null) {
                            return equip;
                        }
                        guarding = player.tick();
                        if (step != null) {
                            return step;
                        }
                        if (paired && player.tick() >= checkFooting && !cover.supported(player)) {
                            checkFooting = player.tick() + 20;
                            return aim.pitch(67).interact().sneaking();
                        }
                        return aim.interact().sneaking();
                    }
                }
                if ((player.tick() >= shelterUntil + 60 || player.health() <= 8 || player.burning() && player.health() <= 11)
                        && (player.health() < 11
                        || nearbyBlazes >= 2 && player.health() < 15 && player.food() >= 18)) {
                    shelterUntil = player.tick() + 100;
                }
                if (player.tick() < shelterUntil && player.health() < 16 && player.food() >= 18) {
                    drawingAt = null;
                    var equip = arm(player);
                    return equip != null ? equip : cover.shield(player, threat.aim(player));
                }
                // Hold sword range during the swing cooldown instead of following knockback into the pack.
                if (nearbyBlazes >= 3 && nearest < 4.5 && threat.type().equals("minecraft:blaze")
                        && player.tick() - lastHit < 10 && !player.attackReady() && holdingSword(player)) {
                    guarding = player.tick();
                    return threat.aim(player).interact().sneaking();
                }
                if (player.tick() == releaseAfter - 8 && nearest > 10) {
                    return Controls.look(player.yaw() + 180, 8).interact().sneaking();
                }
            }
            boolean piercedPillager = !nether && threat.type().equals("minecraft:pillager")
                    && player.tick() < piercedUntil;
            if (piercedPillager && player.health() <= 6 && (nearest > 5.5 || !armed)) {
                return flee(player, threat, 75);
            }
            boolean guard = guardArchers && ArcherGuard.archer(threat.type())
                    && !piercedPillager && (mixed || archers.hold(player, lastHit));
            if (guard) {
                drawingAt = null;
            }
            boolean allowBow = nether || !ArcherGuard.archer(threat.type())
                    || player.health() >= 16 && !archers.crowded(player) && nearest >= 12;
            if (!guard && allowBow && nearest > (nether ? 3.05 : 3.25) && player.onGround() && !player.inWater()) {
                var shot = returnFire(player, threat, nearest);
                if (shot != null) {
                    return shot;
                }
            }
            var aim = threat.aim(player);
            var equip = cave && guardArchers && (guard || player.tick() == guarding + 1)
                    ? prepareShield(player, aim) : arm(player);
            if (equip != null) {
                return equip;
            }
            boolean crowdedLow = !piercedPillager && guardArchers && ArcherGuard.archer(threat.type())
                    && (archers.crowded(player) && player.health() <= 6
                    || player.health() <= 4 && (player.food() >= 18 || Food.ready(player) > 0));
            boolean advance = (!mixed && !crowdedLow || piercedPillager && armed)
                    && !Explore.unsafe(player, aim.yaw());
            if (guardArchers) {
                guarding = player.tick();
            }
            if (crowdedLow && cave && !player.inWater() && player.onGround()
                    && !player.horizontalCollision()
                    && !Explore.unsafe(player, aim.yaw() + 180)) {
                return aim.retreat().interact().sneaking();
            }
            return piercedPillager && armed
                    ? aim.move(advance, advance && player.horizontalCollision()).run()
                    : approachRanged(player, aim, advance, threat);
        }
        return strike(player, threat);
    }

    private static Controls prepareShield(Observation player, Controls aim) {
        if (player.menu().cursor() != null || !player.menu().kind().equals("inventory")) {
            return aim.sneaking();
        }
        // A pick already leaves the offhand free. Swapping it out would restart the shield delay.
        long occupied = 0;
        for (var stack : player.inventory()) {
            if (stack.slot() < 36) {
                occupied |= 1L << stack.slot();
            }
            if (stack.slot() == player.selectedSlot() && (stack.item().endsWith("_sword")
                    || stack.item().endsWith("_pickaxe") || stack.item().endsWith("_axe"))) {
                return null;
            }
        }
        if ((occupied & (1L << player.selectedSlot())) == 0) {
            return null;
        }
        var equip = arm(player);
        if (equip != null) {
            return equip.hotbar() >= 0 ? aim.select(equip.hotbar()).sneaking() : equip.sneaking();
        }
        int empty = Long.numberOfTrailingZeros(~occupied);
        if (empty < 9) {
            return aim.select(empty).sneaking();
        }
        return empty < 36 ? Crafting.equip(player, empty).sneaking() : aim.sneaking();
    }

    private Controls checkOverhead(Observation player) {
        if (overhead == null || !player.onGround() || player.inWater() || player.inLava()) {
            return null;
        }
        int age = player.tick() - overheadSeen;
        // Check the opening, then the tunnel below it. A stationary shelf must not keep restarting a break.
        if (age > 32 || Math.hypot(overhead.hitX() - player.x(), overhead.hitZ() - player.z()) > 3) {
            overhead = null;
            return null;
        }
        return age <= 8 || age >= 24 ? overhead.aim(player).pitch(age % 24 < 4 ? -65 : 5) : null;
    }

    private void rememberRetreat(Observation player) {
        int y = Pos.feet(player).y() - 1;
        double best = 2.6;
        for (var face : player.view().blocks()) {
            if (face.y() != y || !face.face().equals("up") || !Navigator.dryGround(face.block())) {
                continue;
            }
            var floor = Pos.of(face);
            double distance = floor.distance(player);
            if (distance >= 1.2 && distance < best) {
                retreatFloor = floor;
                floorSeen = player.tick();
                best = distance;
            }
        }
    }

    private Controls backFromSlope(Observation player, Controls aim) {
        // Back toward a recently seen level tile while keeping the blast inside the shield arc.
        if (retreatFloor != null && player.tick() - floorSeen <= 50 && retreatFloor.y() == Pos.feet(player).y() - 1
                && retreatFloor.distance(player) <= 3 && retreatFloor.distance(player) > 0.45) {
            float toward = retreatFloor.aim(player).yaw();
            float face = toward + 180;
            if (Math.abs(Math.IEEEremainder(face - aim.yaw(), 360)) <= 50 && !Explore.unsafe(player, toward)) {
                return Controls.look(face, aim.pitch()).retreat().interact().sneaking();
            }
        }
        return (Explore.unsafe(player, aim.yaw() + 180) ? aim : aim.retreat()).interact().sneaking();
    }

    private Controls guardBear(Observation player) {
        int now = player.tick();
        SeenEntity nearest = null;
        int bears = 0;
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:polar_bear") && entity.distance(player) < 7) {
                bears++;
                if (nearest == null || entity.distance(player) < nearest.distance(player)) {
                    nearest = entity;
                }
            }
        }
        double guardRange = player.inWater() || player.health() <= 10 || bears > 1 ? 3.6 : 2.6;
        if (nearest != null && nearest.distance(player) < guardRange) {
            escapeUntil = now;
            if (now < alert) {
                return null;
            }
            if (now >= bearUntil + 40 || now - bearSeen > 20
                    || player.inWater() || player.health() <= 10 || nearest.distance(player) < 2.2) {
                bearUntil = Math.max(bearUntil, now + 34);
            }
            closeBear = nearest;
            bearSeen = now;
        }
        // A neutral bear may just be passing. Cover the approach without starting a fight.
        if (closeBear == null || now >= bearUntil || now - bearSeen > 10 || now < alert
                || closeBear.distance(player) > 4 || immediateThreat(player)) {
            return null;
        }
        var aim = closeBear.aim(player);
        var equip = prepareShield(player, aim);
        if (equip != null) {
            return player.inWater() ? equip.move(false, true) : equip;
        }
        guarding = now;
        if (player.inWater()) {
            return aim.move(false, true).retreat().interact();
        }
        if (player.onGround() && Explore.support(player, aim.yaw() + 180)
                && !Explore.unsafe(player, aim.yaw() + 180)) {
            aim = aim.retreat();
        }
        return aim.interact().sneaking();
    }

    private Controls flee(Observation player, SeenEntity threat, int ticks) {
        fleeingBrute = false;
        fleeingWitch = threat.type().equals("minecraft:witch");
        fleeingArcher = player.health() <= 8 && ArcherGuard.archer(threat.type())
                && player.dimension().equals("minecraft:overworld");
        escapeUntil = player.tick() + (fleeingArcher ? 90 : ticks);
        away = 180 + threat.aim(player).yaw();
        escapeYaw = away;
        colliding = 0;
        escapeTurns = 0;
        escapeStallTurns = 0;
        escapeOrigin = Pos.feet(player);
        escapeProgressTick = player.tick();
        canopyEscape = false;
        if (player.inWater()) {
            return Controls.look(escapeYaw, 10).move(true, true);
        }
        if (player.dimension().equals("minecraft:overworld") && !player.equipped("minecraft:shield")) {
            if (!steerEscape(player)) {
                return Controls.look(away, 50).sneaking();
            }
            if (player.onGround() && !Explore.support(player, escapeYaw) && cautiousEscape(player)) {
                return Controls.look(escapeYaw, 55).move(true, false).sneaking();
            }
        }
        var escape = Controls.look(escapeYaw, 38).move(true, false);
        if (fleeingArcher) {
            return player.y() > 57 && Explore.support(player, escapeYaw) && !cautiousEscape(player)
                    ? escape.run() : escape.sneaking();
        }
        return escape;
    }

    private boolean cautiousEscape(Observation player) {
        if (player.y() < 55 || canopyEscape) {
            return true;
        }
        // The first view often faces away from the escape route. Require evidence of a drop.
        boolean foliage = false;
        boolean drop = false;
        for (var face : player.view().blocks()) {
            double dist = Pos.of(face).distance(player);
            if (dist > 18) {
                continue;
            }
            if (dist <= 5) {
                foliage |= Math.abs(face.y() - player.y()) <= 2
                        && (face.block().equals("minecraft:vine") || face.block().endsWith("_leaves"));
            }
            drop |= face.y() <= player.y() - 5 && face.face().equals("up") && Navigator.dryGround(face.block())
                    && Math.hypot(face.x() + 0.5 - player.x(), face.z() + 0.5 - player.z()) <= 6.5;
            if (foliage && drop) {
                canopyEscape = true;
                return true;
            }
        }
        return false;
    }

    private static boolean waterStepAhead(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        int x = (int) Math.floor(player.x() - Math.sin(angle) * 0.9);
        int z = (int) Math.floor(player.z() + Math.cos(angle) * 0.9);
        int y = (int) Math.floor(player.y());
        for (var face : player.view().blocks()) {
            if (face.x() == x && face.z() == z && face.y() >= y - 1 && face.y() <= y + 1
                    && face.block().equals("minecraft:water")) {
                return true;
            }
        }
        return false;
    }

    // A visible step can still have a low ceiling, even when its top counts as support.
    private static boolean escapeWall(Observation player, float yaw) {
        double angle = Math.toRadians(yaw);
        int y = (int) Math.floor(player.y());
        for (double dist : new double[]{0.65, 1.0}) {
            int x = (int) Math.floor(player.x() - Math.sin(angle) * dist);
            int z = (int) Math.floor(player.z() + Math.cos(angle) * dist);
            if (escapeWallAt(player, x, y, z)) {
                return true;
            }
        }
        var hit = player.view().crosshair();
        if (player.horizontalCollision() && hit != null
                && Math.abs(Math.IEEEremainder(player.yaw() - yaw, 360)) < 35
                && Pos.of(hit).distance(player) < 1.5
                && !Mining.liquid(hit.block())
                && (!Mining.vegetation(hit.block()) || hit.block().endsWith("_leaves"))) {
            if (hit.y() == y + 1) {
                return true;
            }
            if (hit.y() == y && escapeWallAt(player, hit.x(), y, hit.z())) {
                return true;
            }
        }
        return false;
    }

    private static boolean escapeWallAt(Observation player, int x, int y, int z) {
        boolean step = false;
        boolean ceiling = false;
        for (var face : player.view().blocks()) {
            if (face.x() != x || face.z() != z || Mining.liquid(face.block())
                    || Mining.vegetation(face.block()) && !face.block().endsWith("_leaves")) {
                continue;
            }
            if (face.y() == y + 1) {
                return true;
            }
            step |= face.y() == y;
            ceiling |= face.y() == y + 2;
        }
        return step && ceiling;
    }

    // A collision turn can put a second creeper directly ahead during the timed retreat.
    private boolean steerEscape(Observation player) {
        var danger = closingOn(player, escapeYaw);
        boolean wall = player.onGround() && escapeWall(player, escapeYaw);
        boolean unshielded = player.dimension().equals("minecraft:overworld")
                && !player.equipped("minecraft:shield");
        int hitLimit = unshielded ? 3 : 6;
        if (danger == null && !wall && !Explore.unsafe(player, escapeYaw)
                && (colliding < hitLimit || !player.onGround() && Explore.support(player, escapeYaw)
                && !escapeWall(player, escapeYaw))) {
            return true;
        }
        if (danger != null) {
            away = danger.aim(player).yaw() + 180;
        }
        int[] turns = unshielded
                ? new int[]{72, -72, 45, -45, 0, 115, -115, 150, -150}
                : ESCAPE_TURNS;
        int start = danger != null ? ESCAPE_TURNS.length - 1 : escapeTurns++ % turns.length;
        float fallback = Float.NaN;
        for (int i = 0; i < turns.length; i++) {
            float yaw = away + turns[(start + i) % turns.length];
            if ((colliding >= hitLimit || wall) && (Math.abs(Math.IEEEremainder(yaw - escapeYaw, 360)) < 25
                    || escapeWall(player, yaw))
                    || closingOn(player, yaw) != null || Explore.unsafe(player, yaw)) {
                continue;
            }
            if (Explore.support(player, yaw)) {
                fallback = yaw;
                break;
            }
            if (Float.isNaN(fallback)) {
                fallback = yaw;
            }
        }
        if (Float.isNaN(fallback)) {
            return false;
        }
        colliding = 0;
        escapeYaw = fallback;
        return true;
    }

    private static SeenEntity closingOn(Observation player, float yaw) {
        SeenEntity nearest = null;
        for (var entity : player.view().entities()) {
            if (HOSTILES.contains(entity.type())
                    && entity.distance(player) < (entity.type().equals("minecraft:creeper") ? 6 : 4)
                    && Math.abs(Math.IEEEremainder(entity.aim(player).yaw() - yaw, 360)) < 90
                    && (nearest == null || entity.distance(player) < nearest.distance(player))) {
                nearest = entity;
            }
        }
        return nearest;
    }

    private Controls approachRanged(Observation player, Controls aim, boolean advance, SeenEntity target) {
        if (player.dimension().equals("minecraft:the_nether")) {
            if (target.type().equals("minecraft:blaze") && (advance || target.distance(player) <= 5)) {
                if (advanceFrom == null || advanceFrom.distance(player) > 1
                        || Math.abs(advanceFrom.y() - player.y()) > 1.5 || player.tick() - lastAdvance > 40
                        || lastHit > advanceSince) {
                    advanceFrom = Pos.feet(player);
                    advanceSince = player.tick();
                    checkFooting = player.tick() + 16;
                }
                lastAdvance = player.tick();
                // Let fortress navigation try a different line when a shielded approach makes no progress.
                boolean stuckBlaze = player.tick() - advanceSince >= 40
                        && (!immediateDanger(player) || blazeBlocks >= 3 && player.tick() - lastHit > 60);
                if (player.onGround() && target.distance(player) <= 5 && stuckBlaze) {
                    var stepBack = cover.backstep(player, aim);
                    if (stepBack != null && blazeBlocks >= 3) {
                        guarding = player.tick();
                        return stepBack.interact().sneaking();
                    }
                    bypassed = target;
                    bypassDistance = target.distance(player);
                    bypassUntil = player.tick() + 28;
                    scan = 0;
                    fighting = 0;
                    advanceFrom = null;
                    lastRanged = null;
                    firingFrom = null;
                    return null;
                }
                if (player.onGround() && player.tick() >= checkFooting) {
                    checkFooting = player.tick() + 25;
                    return aim.pitch(67).interact().sneaking();
                }
                if (player.onGround() && (player.horizontalCollision() || player.tick() - advanceSince >= 16)) {
                    var step = cover.regainFooting(player, aim);
                    if (step != null) {
                        return step;
                    }
                }
                if (!advance || player.health() <= 8 || player.burning() && player.health() <= 11) {
                    return cover.shield(player, aim);
                }
                if (aim.pitch() <= -36 && target.distance(player) < 5.5 && !target.equals(player.view().targeted())) {
                    var back = cover.backstep(player, aim);
                    if (back != null) {
                        guarding = player.tick();
                        return back.interact().sneaking();
                    }
                }
                if (player.tick() < blazeJump && !player.onGround()) {
                    return Controls.look(blazeYaw, aim.pitch()).move(true, false).interact().sneaking();
                }
                if (player.onGround() && (player.horizontalCollision()
                        || aim.pitch() < -15 && target.distance(player) < 3.9) && aim.pitch() < 4
                        && aim.pitch() > -62 && target.distance(player) < 6 && player.tick() >= blazeJump) {
                    if (!cover.canJump(player, aim.yaw())) {
                        return aim.move(true, false).interact().sneaking();
                    }
                    blazeJump = player.tick() + 16;
                    blazeYaw = aim.yaw();
                    return aim.move(true, true).interact().sneaking();
                }
                if (aim.pitch() > -42 && target.distance(player) > 3) {
                    boolean wideBridge = Explore.support(player, aim.yaw() + 90)
                            && Explore.support(player, aim.yaw() - 90);
                    if (deflectUntil > 0 && player.tick() >= deflectUntil && player.tick() < deflectUntil + 54
                            && target.distance(player) > 3.65 && player.onGround()
                            && wideBridge && Explore.support(player, aim.yaw())) {
                        return aim.move(true, false);
                    }
                    return aim.move(true, false).interact().sneaking();
                }
            }
            return aim.move(advance && aim.pitch() > -42, false).interact().sneaking();
        }
        return aim.move(advance, advance && player.horizontalCollision()).interact();
    }

    private static boolean ranged(String type) {
        return switch (type) {
            case "minecraft:skeleton", "minecraft:stray", "minecraft:blaze", "minecraft:pillager",
                    "minecraft:bogged", "minecraft:witch", "minecraft:parched" -> true;
            default -> false;
        };
    }

    private static boolean holdingSword(Observation player) {
        return player.inventory().stream().anyMatch(stack -> stack.slot() == player.selectedSlot()
                && stack.item().endsWith("_sword"));
    }

    boolean scanning(Observation player) {
        return rearTurn == player.tick();
    }

    private Controls checkRear(Observation player) {
        boolean underground = player.dimension().equals("minecraft:overworld") && player.y() < 55;
        if (!player.onGround() || player.inWater()
                || underground && (immediateDanger(player) || archers.recent(player))) {
            turns = 0;
            return null;
        }
        boolean nether = player.dimension().equals("minecraft:the_nether");
        boolean wounded = player.dimension().equals("minecraft:overworld") && player.health() <= 8
                && player.equipped("minecraft:shield");
        if (turns == 0) {
            boolean emerged = wounded && !underground && Math.abs(player.pitch()) < 60
                    && checked != null && Math.abs(checked.y() - player.y()) >= 3;
            boolean idle = checked != null && checked.distance(player) < 2.8 && !emerged;
            if (underground && player.tick() >= caveWatch && (player.tick() % 6 == 0 || player.pitch() <= -80)) {
                for (var face : player.view().blocks()) {
                    if (face.y() < player.y() - 4 || face.y() >= player.y() + 5) {
                        caveWatch = player.tick() + 130;
                        break;
                    }
                }
            }
            boolean cave = underground && player.tick() < caveWatch;
            // Walking a fortress deck with eyes on the floor can hide an entire volley from the side.
            var hit = player.view().crosshair();
            boolean deck = nether && player.pitch() > 20 && hit != null && hit.block().equals("minecraft:nether_bricks");
            if (player.tick() < checkBehind - (deck ? 24 : 0) || !nether && !underground && idle && player.tick() >= alert
                    || underground && !cave && player.tick() >= alert && (idle || player.view().blocks().size() < 26)) {
                return null;
            }
            checked = Pos.feet(player);
            checkBehind = player.tick() + (nether ? 48 : cave ? 24
                    : !underground && player.tick() >= alert && player.tick() % 24000 < 11500 ? 80 : 36);
            facing = player.yaw();
            sweepPitch = deck ? 6 : (nether && (checkBehind / 48 & 1) == 1 ? -16 : 18);
            if (nether && !deck && !immediateDanger(player)) {
                boolean hasEnderman = bystanders.entrySet().stream().anyMatch(entry ->
                        entry.getValue() > player.tick() && entry.getKey().type().equals("minecraft:enderman"));
                boolean warped = !hasEnderman && player.view().blocks().stream().anyMatch(face ->
                        face.block().equals("minecraft:warped_nylium") || face.block().equals("minecraft:warped_roots"));
                if (hasEnderman || warped) {
                    sweepPitch = player.pitch() > 55 && player.tick() >= alert ? 50 : 36;
                }
            }
            turns = 4;
            if (emerged && player.find(item -> item.endsWith("_sword")) != null) {
                var equip = arm(player);
                if (equip != null) {
                    return equip;
                }
            }
        }
        int turn = --turns * 90;
        rearTurn = player.tick();
        var look = Controls.look(facing + turn, sweepPitch).sneaking();
        if (underground && player.equipped("minecraft:shield")) {
            boolean holdingFood = player.inventory().stream().anyMatch(stack ->
                    stack.slot() == player.selectedSlot()
                    && (Food.edible(stack.item()) || stack.item().equals("minecraft:rotten_flesh")));
            if (holdingFood) {
                return look;
            }
            var equip = prepareShield(player, look);
            if (equip != null) {
                return equip;
            }
            guarding = player.tick();
            return look.interact();
        }
        if ((wounded || nether && player.tick() == guarding + 1 && player.equipped("minecraft:shield"))
                && holdingSword(player)) {
            guarding = player.tick();
            return look.interact();
        }
        return look;
    }

    private boolean launchedArrow(Observation player) {
        // Waiting for a second sighting can leave only four ticks to block after switching off the bow.
        for (var arrow : player.view().entities()) {
            if (!arrow.type().equals("minecraft:arrow") || bowView.stream().anyMatch(old ->
                    old.type().equals("minecraft:arrow") && Math.abs(old.hitY() - arrow.hitY()) < 0.6
                            && Math.hypot(old.hitX() - arrow.hitX(), old.hitZ() - arrow.hitZ()) < 0.6)) {
                continue;
            }
            for (var shooter : player.view().entities()) {
                if (shooter.type().equals("minecraft:skeleton") && shooter.distance(player) <= 13
                        && Math.abs(shooter.hitY() - arrow.hitY()) < 1.6
                        && Math.hypot(shooter.hitX() - arrow.hitX(), shooter.hitZ() - arrow.hitZ()) < 1.5) {
                    return true;
                }
            }
        }
        return false;
    }

    private Controls returnFire(Observation player, SeenEntity threat, double distance) {
        int now = player.tick();
        var bow = player.find("minecraft:bow"::equals);
        if (player.dimension().equals("minecraft:the_nether") && obstructed(player, threat, distance + 2)) {
            if (drawingAt != null) {
                drawingAt = null;
                return lowerBow(player);
            }
            return null;
        }
        if (bow == null || now < releaseAfter || player.count("minecraft:arrow") == 0
                || threat.type().equals("minecraft:blaze") && distance < 4.5 && threat.hitY() < player.eyeY() + 1
                && threat.aim(player).pitch() < 20 && !player.horizontalCollision() && bow.slot() != player.selectedSlot()
                || !threat.type().equals("minecraft:blaze") && distance < 5.5) {
            drawingAt = null;
            return null;
        }
        if (bow.slot() != player.selectedSlot()) {
            drawingAt = null;
            return Crafting.equip(player, bow.slot()).sneaking();
        }
        var aim = Pos.aim(player, threat.hitX(), threat.hitY() + distance * distance / 335,
                threat.hitZ()).sneaking();
        if (!threat.type().equals(drawingAt) || now > drawStart + 28) {
            drawStart = now;
            drawingAt = threat.type();
        }
        if (now - drawStart < 21) {
            if (threat.type().equals("minecraft:skeleton") && player.dimension().equals("minecraft:the_nether")) {
                bowView = player.view().entities();
            }
            return aim.interact();
        }
        drawingAt = null;
        releaseAfter = now + 10;
        return aim;
    }

    private boolean expectVolley(Observation player) {
        int elapsed = player.tick() - volleyStart;
        return elapsed >= (sustainedVolley ? 154 : 162) && elapsed <= 190
                && volleyFrom != null && volleyFrom.distance(player) < 8
                && Math.abs(volleyFrom.y() - player.y()) < 3 && player.dimension().equals("minecraft:the_nether");
    }

    private static Controls lowerBow(Observation player) {
        var equip = arm(player);
        return (equip != null ? equip : player.still()).pitch(85).sneaking();
    }

    private static Controls splitGuard(Observation player, Controls guard, SeenEntity threat) {
        if (threat == null || threat.distance(player) >= 4.5 || ranged(threat.type())) {
            return guard;
        }
        // Keep the melee attacker in sight while covering a shot from the side.
        var melee = threat.aim(player);
        double turn = Math.IEEEremainder(guard.yaw() - melee.yaw(), 360);
        return Controls.look(melee.yaw() + (float) Math.clamp(turn / 2, -40, 40), melee.pitch());
    }

    private Controls volleyGuard(Observation player, SeenEntity threat) {
        int now = player.tick();
        var guard = now < deflectUntil ? fireGuard : volleyBearing;
        if (threat != null && !ranged(threat.type())) {
            return splitGuard(player, guard, threat);
        }
        // Knockback can expose a second firing line while the first burst is still in flight.
        if (threat != null && threat.type().equals("minecraft:blaze") && threat.distance(player) < 7) {
            double turn = Math.abs(Math.IEEEremainder(threat.aim(player).yaw() - guard.yaw(), 360));
            if (turn > 35 && turn < 150) {
                flankBlaze = threat;
                flankSeen = now;
            }
        }
        if (flankBlaze != null && flankSeen >= volleyStart && now - flankSeen <= 16 && flankBlaze.distance(player) < 8) {
            double turn = Math.IEEEremainder(flankBlaze.aim(player).yaw() - guard.yaw(), 360);
            if (Math.abs(turn) < 150) {
                return Controls.look(guard.yaw() + (float) (turn / 2), guard.pitch());
            }
        }
        return guard;
    }

    private Controls fireball(Observation player, SeenEntity threat, boolean deferScan) {
        int now = player.tick();
        boolean watchGhast = threat == null;
        boolean visible = false;
        SeenEntity incoming = null;
        SeenEntity closestBall = null;
        int balls = 0;
        var smallBalls = new java.util.ArrayList<SeenEntity>();
        for (var entity : player.view().entities()) {
            if (entity.type().equals("minecraft:small_fireball") && entity.distance(player) < 23) {
                smallBalls.add(entity);
                if (!recedingSmallBall(player, entity, now)
                        && (incoming == null || entity.distance(player) < incoming.distance(player))) {
                    incoming = entity;
                }
            }
            if (entity.type().equals("minecraft:ghast") && entity.distance(player) < 63) {
                ghast = entity;
                ghastSeen = now;
                visible = true;
                double distance = entity.distance(player);
                if (now >= watchUntil + (distance < 30 ? 16 : 55)) {
                    // A shot can still cross the bridge after the shooter disappears behind a wall.
                    watchUntil = now + Math.max(75, 38 + (int) Math.ceil(distance * 1.25));
                }
            }
            if (entity.type().equals("minecraft:fireball") && entity.distance(player) < 64) {
                balls++;
                if (closestBall == null || entity.distance(player) < closestBall.distance(player)) {
                    closestBall = entity;
                }
            }
        }
        prevSmallBalls = smallBalls;
        prevSmallBallTick = now;
        if (closestBall != null) {
            double range = closestBall.distance(player);
            // After a deflection the outgoing fireball may still be visible alongside the next incoming shot.
            if (now - deflectedAt > 24 || balls > 1 || now - ballSeen <= 2 && range < ballRange - 0.2) {
                if (now >= guardUntil || range >= 6) {
                    skyBearing = closestBall.aim(player);
                }
                projectile = closestBall;
                guardUntil = now + 12;
                lookBackAt = now + 42;
            }
            ballRange = range;
            ballSeen = now;
        }
        if (incoming != null) {
            if (now - volleyStart > 40) {
                if (!expectVolley(player) || incoming.distance(player) > 6) {
                    volleyBearing = incoming.aim(player);
                }
                // A second group can start before the first one finishes. Allow time to raise the shield.
                sustainedVolley = now < deflectUntil;
                volleyStart = now;
                volleyFrom = Pos.feet(player);
                fireGuard = volleyBearing;
            }
            // A missed fireball can reappear beyond four blocks behind us. Keep the approach bearing.
            var aim = incoming.aim(player);
            if (incoming.distance(player) > 4
                    && Math.abs(Math.IEEEremainder(aim.yaw() - volleyBearing.yaw(), 360)) < 35) {
                fireGuard = aim;
            }
            deflectUntil = now + VOLLEY_GUARD;
        }
        // Stay on an incoming ghast fireball through its last few ticks, even if a blaze is due to fire.
        boolean intercept = now < guardUntil && projectile != null && now - ballSeen <= 4 && ballRange < 9
                && (incoming == null || incoming.distance(player) > 6);
        if (!intercept && (now < deflectUntil || expectVolley(player)) && player.equipped("minecraft:shield")) {
            drawUntil = 0;
            var guard = volleyGuard(player, threat);
            var equip = arm(player);
            if (equip != null) {
                return equip.hotbar() >= 0 ? guard.select(equip.hotbar()).sneaking() : equip.sneaking();
            }
            guarding = now;
            return player.health() < 12 ? cover.shield(player, guard) : guard.interact().sneaking();
        }
        if (now < guardUntil && projectile != null) {
            drawUntil = 0;
            var aim = projectile.aim(player);
            var hit = player.view().targeted();
            boolean blocked = obstructed(player, projectile, 32);
            if (now - deflectedAt >= 2 && !blocked && hit != null && hit.type().equals("minecraft:fireball")) {
                deflectedAt = now;
                guardUntil = 0;
                return player.still().mine().sneaking();
            }
            return faceGhast(player, aim);
        }
        if (now - deflectedAt <= 14 && ghast != null && now - ghastSeen < 100) {
            return ghast.aim(player).sneaking();
        }
        if (watchGhast && !visible && !deferScan && drawUntil == 0 && player.onGround()
                && skyBearing != null && now >= lookBackAt && now - lookBackAt < 640) {
            if (now - lookBackAt < 260 && now >= checkSky) {
                checkSky = now + 9;
                var look = ghast != null && now - ghastSeen < 60 ? ghast.aim(player) : skyBearing;
                return look.sneaking();
            }
            // Once the original bearing is stale, check behind when extending an exposed span.
            var hit = player.view().crosshair();
            var feet = Pos.feet(player);
            if (player.pitch() > 65 && hit != null && hit.y() == feet.y() - 1 && Mining.filler(hit.block())
                    && Pos.adjacent(hit).equals(feet.offset(0, -1, 0))) {
                bridgeRear = Controls.look(player.yaw(), 8);
                bridgeUntil = now + 45;
            } else if (now >= checkSky && now < bridgeUntil) {
                checkSky = now + 10;
                return bridgeRear.sneaking();
            }
        }
        // Releasing the use key during a rear check would fire in the new direction.
        if (drawUntil > 0 && (!watchGhast || now - ghastSeen > 6 || player.burning())) {
            drawUntil = 0;
            return lowerBow(player);
        }
        if (ghast == null || !watchGhast) {
            drawUntil = 0;
            return null;
        }
        var aim = ghast.aim(player);
        var bow = player.find("minecraft:bow"::equals);
        int arrows = player.count("minecraft:arrow");
        boolean close = ghast.distance(player) < 30;
        boolean blocked = obstructed(player, ghast, ghast.distance(player) + 2);
        if (drawUntil > 0 && blocked) {
            drawUntil = 0;
            return lowerBow(player);
        }
        if (!blocked && (visible || drawUntil > 0 && now - ghastSeen <= 6)
                && bow != null && !player.burning() && (close || player.health() >= 10)
                && (arrows > 20 || arrows > 0 && (close || now < alert)) && now >= shootAfter) {
            if (bow.slot() != player.selectedSlot()) {
                drawUntil = 0;
                return Crafting.equip(player, bow.slot());
            }
            if (drawUntil == 0) {
                drawUntil = now + 21;
            }
            if (now < drawUntil) {
                return aim.interact();
            }
            drawUntil = 0;
            shootAfter = now + 18;
            return Pos.aim(player, ghast.hitX(), ghast.hitY() + 0.55 + Math.pow(ghast.distance(player), 2) / 327,
                    ghast.hitZ());
        }
        drawUntil = 0;
        if (now < watchUntil && player.onGround() && !player.burning()) {
            return faceGhast(player, aim);
        }
        return null;
    }

    private boolean recedingSmallBall(Observation player, SeenEntity ball, int now) {
        if (now != prevSmallBallTick + 1) {
            return false;
        }
        double range = ball.distance(player);
        for (var old : prevSmallBalls) {
            double travel = Math.hypot(Math.hypot(old.hitX() - ball.hitX(), old.hitZ() - ball.hitZ()),
                    old.hitY() - ball.hitY());
            if (travel < 2.6 && range > old.distance(player) + 0.15) {
                return true;
            }
        }
        return false;
    }

    private Controls faceGhast(Observation player, Controls aim) {
        if (!player.equipped("minecraft:shield")) {
            return aim.sneaking();
        }
        var equip = arm(player);
        if (equip != null) {
            return equip.hotbar() >= 0 ? aim.select(equip.hotbar()).sneaking() : equip.sneaking();
        }
        guarding = player.tick();
        return aim.interact().sneaking();
    }

    private static boolean neutral(String type) {
        return type.equals("minecraft:piglin") || type.equals("minecraft:zombified_piglin");
    }

    private boolean obstructed(Observation player, SeenEntity target, double range) {
        double dx = target.hitX() - player.x();
        double dz = target.hitZ() - player.z();
        double length = Math.max(0.01, Math.hypot(dx, dz));
        for (var sighting : bystanders.entrySet()) {
            if (player.tick() >= sighting.getValue()) {
                continue;
            }
            var mob = sighting.getKey();
            double x = mob.hitX() - player.x();
            double z = mob.hitZ() - player.z();
            if (Math.hypot(x, z) < 1.4) {
                return true;
            }
            double along = (x * dx + z * dz) / length;
            if (along > 0 && along < range && Math.abs(x * dz - z * dx) < 1.6 * length
                    && Math.abs(mob.hitY() - player.eyeY() - (target.hitY() - player.eyeY()) * along / length) < 2) {
                return true;
            }
        }
        return false;
    }

    static Controls arm(Observation player) {
        Stack weapon = player.find("minecraft:diamond_sword"::equals);
        if (weapon == null) {
            weapon = player.find("minecraft:iron_sword"::equals);
        }
        if (weapon == null) {
            weapon = player.find(item -> item.endsWith("_sword"));
        }
        if (weapon == null) {
            weapon = player.find(item -> item.endsWith("_axe"));
        }
        if (weapon == null) {
            weapon = Mining.pick(player);
        }
        return weapon == null ? null : Mining.equip(player, weapon);
    }

    Controls strike(Observation player, SeenEntity target) {
        if (target.type().equals("minecraft:spider") && player.health() <= 6 && !player.equipped("minecraft:shield")
                && player.dimension().equals("minecraft:overworld") && player.y() < 55) {
            // Switching to the sword resets attack readiness. Knock back a spider already in reach first.
            if (target.equals(player.view().targeted()) && player.attackReady() && player.tick() - lastHit >= 10
                    && player.inventory().stream().anyMatch(stack -> stack.slot() == player.selectedSlot()
                    && stack.durability() > 12 && (stack.item().endsWith("_pickaxe") || stack.item().endsWith("_axe")))) {
                lastHit = player.tick();
                fighting = 0;
                return player.still().mine();
            }
            if (holdingSword(player) && !player.attackReady() && player.onGround() && !player.inWater()) {
                return target.aim(player);
            }
        }
        if (player.dimension().equals("minecraft:the_nether") && neutral(target.type())) {
            boolean fightPiglin = target.type().equals("minecraft:piglin") && !wearingGold(player)
                    && (player.tick() - struckAt < 80 || piglinBlocks >= 2 || target.distance(player) < 2.2);
            if (!fightPiglin) {
                var equip = arm(player);
                return equip != null ? equip : cover.shield(player, target.aim(player));
            }
        }
        boolean counter = switch (target.type()) {
            case "minecraft:enderman", "minecraft:polar_bear" -> true;
            default -> false;
        };
        if (counter && target.distance(player) <= 4.5) {
            meleeUntil = player.tick() + 26;
        }
        // A sword sweep can anger a neutral mob standing beside the intended target.
        Stack tool = null;
        boolean wolfNearby = !player.dimension().equals("minecraft:the_nether")
                && !HOSTILES.contains(target.type()) && !target.type().equals("minecraft:wolf")
                && player.view().entities().stream().anyMatch(e -> e.type().equals("minecraft:wolf")
                && Math.hypot(e.hitX() - target.hitX(), e.hitZ() - target.hitZ()) < 3.2);
        if (player.onGround() && (wolfNearby || player.dimension().equals("minecraft:the_nether")
                && !target.type().equals("minecraft:piglin_brute") && crowded(player, target))) {
            tool = player.find(item -> item.endsWith("_axe"));
            if (tool == null) {
                tool = Mining.pick(player, true);
            }
            if (tool == null || tool.durability() <= 12) {
                if (wolfNearby) {
                    tool = null;
                } else {
                    var equip = arm(player);
                    return equip != null ? equip : cover.shield(player, target.aim(player));
                }
            }
        }
        var equip = tool == null ? arm(player) : Mining.equip(player, tool);
        if (equip != null) {
            return equip;
        }
        double distance = target.distance(player);
        var aim = target.aim(player);
        var centered = player.view().targeted();
        if (target.type().equals("minecraft:wither_skeleton")) {
            var brace = cover.guardWither(player, target, lastHit);
            if (brace != null) {
                guarding = player.tick();
                return brace;
            }
        }
        if (target.type().equals("minecraft:hoglin") && player.equipped("minecraft:shield")
                && player.attackReady() && cover.braceHoglin(player, distance)) {
            guarding = player.tick();
            return aim.interact().sneaking();
        }
        boolean archer = ArcherGuard.archer(target.type()) && player.equipped("minecraft:shield");
        boolean hittable = target.equals(centered)
                || centered != null && (centered.type().equals(target.type())
                || HOSTILES.contains(centered.type()) && !neutral(centered.type())
                && !centered.type().equals("minecraft:creeper")
                && !centered.type().equals("minecraft:enderman")
                && !centered.type().equals("minecraft:warden"));
        boolean owShield = player.dimension().equals("minecraft:overworld") && player.equipped("minecraft:shield");
        boolean criticalRegen = owShield && player.health() <= 4.5 && player.food() >= 18;
        boolean criticalRegenArcher = archer && player.dimension().equals("minecraft:overworld")
                && player.health() <= 3.5 && (player.food() >= 18 || archers.crowded(player) && distance > 2.2);
        boolean holdForArcher = owShield && !archer && player.health() <= 7.0
                && archers.recent(player) && archers.hold(player, lastHit);
        if (hittable) {
            aim = player.still();
            if (criticalRegen || holdForArcher) {
                guarding = player.tick();
                if (!player.inWater() && player.onGround() && !ranged(target.type()) && distance < 2.2
                        && !player.horizontalCollision() && !Explore.unsafe(player, aim.yaw() + 180)) {
                    return aim.retreat().interact().sneaking();
                }
                return player.inWater() ? aim.move(false, true).interact() : aim.interact().sneaking();
            }
            if (player.attackReady() && player.tick() - lastHit >= 10
                    && !(archer && archers.hold(player, lastHit)) && !criticalRegenArcher) {
                if (owShield && !player.inWater() && player.onGround() && player.health() <= 6
                        && !ranged(target.type()) && distance < 2.6) {
                    int nearMob = 0;
                    for (var e : player.view().entities()) {
                        if (HOSTILES.contains(e.type()) && !ranged(e.type()) && e.distance(player) < 3.8) {
                            nearMob++;
                        }
                    }
                    if (nearMob >= 2) {
                        crowdedMeleeUntil = player.tick() + 14;
                    }
                    boolean bypassedShield = player.tick() - struckAt <= 35 && distance < 1.8
                            && (struckAt > lastBlocked || wallPin >= 6);
                    if (!bypassedShield && (nearMob >= 2 || player.tick() < crowdedMeleeUntil)) {
                        if (distance < 2.2 && wallPin < 16
                                && !Explore.unsafe(player, aim.yaw() + 180)) {
                            guarding = player.tick();
                            return aim.retreat().interact().sneaking();
                        }
                        if (player.health() <= 5.0 && (player.tick() - lastBlocked < 1 || player.tick() - lastBlocked > 6)
                                && (player.tick() - lastBlocked < 36 || player.tick() - struckAt < 60
                                || player.health() <= 3.5)) {
                            guarding = player.tick();
                            return aim.interact().sneaking();
                        }
                    }
                }
                if (player.tick() == guarding + 1) {
                    return aim;
                }
                lastHit = player.tick();
                fighting = 0;
                return aim.move(false, player.inWater()).mine();
            }
        }
        if (archer) {
            guarding = player.tick();
            if (player.dimension().equals("minecraft:the_nether")) {
                return aim.interact().sneaking();
            }
            boolean holdLow = archers.crowded(player) && player.health() <= 6
                    || player.health() <= 4 && (player.food() >= 18 || Food.ready(player) > 0);
            boolean step = centered == null && distance > 2.5 && !holdLow && !Explore.unsafe(player, aim.yaw());
            return aim.move(step, player.inWater()).interact();
        }
        if (player.tick() < withdrawUntil && player.food() < 18 && target.type().equals("minecraft:blaze")
                && player.equipped("minecraft:shield")) {
            guarding = player.tick();
            return cover.shield(player, aim);
        }
        boolean shieldReady = !target.type().equals("minecraft:piglin_brute")
                || player.tick() >= shieldDisabledUntil;
        if (player.equipped("minecraft:shield") && shieldReady && (counter || target.type().equals("minecraft:magma_cube")
                || target.type().equals("minecraft:wither_skeleton")
                || target.type().equals("minecraft:piglin") && (!hittable || !player.attackReady())
                || target.type().equals("minecraft:blaze") && distance <= 3.25 && player.tick() < meleeUntil
                || distance < 3.25 && !player.attackReady() && HOSTILES.contains(target.type()))) {
            guarding = player.tick();
            boolean back = !player.dimension().equals("minecraft:the_nether") && !player.inWater()
                    && player.onGround() && !ranged(target.type()) && distance < 2.2
                    && !Explore.unsafe(player, aim.yaw() + 180);
            if (player.inWater() && player.air() < 285) {
                return aim.move(false, true).interact();
            }
            return back ? aim.retreat().interact().sneaking() : aim.interact();
        }
        if (player.dimension().equals("minecraft:the_nether")) {
            if (target.type().equals("minecraft:enderman")) {
                return aim;
            }
            boolean step = distance >= 2.45 && player.pitch() >= 10
                    && !Explore.unsafe(player, aim.yaw()) && Explore.support(player, aim.yaw());
            return aim.move(step, false).sneaking();
        }
        boolean phantomAir = target.type().equals("minecraft:phantom")
                && (target.hitY() > player.eyeY() + 0.8 || !Explore.support(player, aim.yaw()));
        boolean close = distance < 2.45 || phantomAir;
        if (!player.equipped("minecraft:shield") && !player.inWater() && !player.attackReady()
                && distance < 2.8 && HOSTILES.contains(target.type()) && !ranged(target.type())
                && player.onGround()
                && (player.y() > 57 || Explore.support(player, aim.yaw() + 180))
                && !Explore.unsafe(player, aim.yaw() + 180)) {
            return aim.retreat();
        }
        boolean blindEdge = !close && player.onGround() && !player.inWater() && player.y() > 57
                && aim.pitch() < 12 && !Explore.support(player, aim.yaw()) && !player.horizontalCollision();
        var move = aim.move(!close && !Explore.unsafe(player, aim.yaw()),
                player.inWater() || !close && !blindEdge && Explore.jump(player));
        if (blindEdge) {
            move = move.sneaking();
        }
        if (!player.inWater() && player.equipped("minecraft:shield") && player.health() <= 6
                && distance < 3.8 && HOSTILES.contains(target.type())) {
            guarding = player.tick();
            return move.interact();
        }
        return move;
    }

    private static int shieldDurability(Observation player) {
        for (var stack : player.inventory()) {
            if (stack.slot() == 40 && stack.item().equals("minecraft:shield")) {
                return stack.durability();
            }
        }
        return 0;
    }

    private static boolean ceilingAbove(Observation player) {
        Pos ceil = Pos.feet(player).offset(0, 2, 0);
        for (var face : player.view().blocks()) {
            if (ceil.matches(face) && !Mining.liquid(face.block()) && !Mining.vegetation(face.block())) {
                return true;
            }
        }
        return false;
    }

    private boolean crowded(Observation player, SeenEntity target) {
        for (var sighting : bystanders.entrySet()) {
            var mob = sighting.getKey();
            if (player.tick() < sighting.getValue() && neutral(mob.type()) && Math.abs(mob.hitY() - target.hitY()) < 2
                    && Math.hypot(mob.hitX() - target.hitX(), mob.hitZ() - target.hitZ()) < 1.8) {
                return true;
            }
        }
        return false;
    }
}
