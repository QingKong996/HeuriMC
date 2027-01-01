package dev.heurimc.core;

import dev.heurimc.core.Observation.SeenEntity;

import java.util.List;

final class ArcherGuard {
    private List<SeenEntity> previous = List.of();
    private int observed = -100;
    private int firstSeen;
    private int lastSeen = -100;
    private int crowdedUntil;
    private int durability;
    private int blocked = -100;
    private int braceUntil;
    private Controls bearing;
    private Pos position;
    private int stationarySince;
    private SeenEntity passed;
    private int passUntil;

    static boolean archer(String type) {
        return switch (type) {
            case "minecraft:skeleton", "minecraft:stray", "minecraft:bogged",
                    "minecraft:parched", "minecraft:pillager" -> true;
            default -> false;
        };
    }

    void observe(Observation player) {
        int now = player.tick();
        int shooters = 0;
        double nearest = 18;
        for (var entity : player.view().entities()) {
            if (archer(entity.type()) && entity.distance(player) < 16) {
                shooters++;
            }
            if (now != observed + 1 || !entity.type().equals("minecraft:arrow")) {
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
                braceUntil = now + 4 + (int) Math.ceil(range / 1.5);
            }
        }
        if (shooters > 0) {
            if (now - lastSeen > 16) {
                firstSeen = now;
            }
            lastSeen = now;
            if (shooters > 1) {
                crowdedUntil = now + 55;
            }
        }
        for (var stack : player.inventory()) {
            if (stack.slot() == 40 && stack.item().equals("minecraft:shield")) {
                if (now == observed + 1 && durability > stack.durability() && recent(player)) {
                    blocked = now;
                }
                durability = stack.durability();
                break;
            }
        }
        previous = player.view().entities();
        observed = now;
    }

    private SeenEntity approaching(Observation player, SeenEntity arrow, double range) {
        SeenEntity source = null;
        for (var old : previous) {
            if (!old.type().equals("minecraft:arrow")) {
                continue;
            }
            double travel = Math.hypot(Math.hypot(old.hitX() - arrow.hitX(), old.hitZ() - arrow.hitZ()),
                    old.hitY() - arrow.hitY());
            // A lodged arrow can stay beside the player for the entire fight.
            if (travel < 0.6) {
                return null;
            }
            if (travel <= 3 && old.distance(player) - range > travel * 0.7) {
                source = old;
            }
        }
        return source;
    }

    boolean recent(Observation player) {
        return player.tick() - lastSeen <= 16;
    }

    boolean stalled(Observation player, SeenEntity target, int lastHit) {
        int now = player.tick();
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

    boolean hold(Observation player, int lastHit) {
        int now = player.tick();
        boolean vulnerable = now < crowdedUntil || player.health() <= 8;
        int sinceBlock = now - blocked;
        // Leave time to raise the shield again before the next shot, even at melee range.
        if (now - Math.max(firstSeen, lastHit) > 54) {
            return false;
        }
        return now - firstSeen < (vulnerable ? 16 : 8) && blocked < firstSeen
                || sinceBlock < (vulnerable ? 14 : 4)
                || sinceBlock >= (vulnerable ? 41 : 48) && sinceBlock <= 70;
    }
}
