package dev.heurimc.core;

import java.util.HashMap;
import java.util.Map;

final class WaterEscape {
    private int wet;
    private int dry;
    private int blocked;
    private Pos lastSwim;
    private int lastProgress;
    private int hitWall;
    private float heading;
    private int until;
    private Pos ledge;
    private Pos digging;
    private int clearAbove;
    private int checkAbove;
    private Pos shore;
    private int shoreUntil;
    private int searchAfter;
    private int survey;
    private float swimYaw;
    private double remaining;
    private final Map<Pos, Integer> rejected = new HashMap<>();
    private int lastAir = 300;
    private double highY;
    private int riseBy;
    private int sidestepUntil;
    private float inlandYaw;
    private int inlandUntil;
    private Pos airPocket;
    private int pocketUntil;
    private int returnUntil;

    static boolean needsAir(Observation player) {
        return player.inWater() && player.air() < 275;
    }

    void leaveBank(Observation player, float yaw) {
        inlandYaw = yaw;
        inlandUntil = player.tick() + 34;
    }

    Controls step(Observation player) {
        return step(player, false);
    }

    Controls step(Observation player, boolean crossing) {
        if (player.inWater()) {
            wet++;
            dry = 0;
            inlandUntil = 0;
            if (player.air() >= 298) {
                airPocket = Pos.feet(player);
                pocketUntil = player.tick() + 170;
                returnUntil = 0;
            }
            if (needsAir(player)) {
                return breathe(player);
            }
        }
        lastAir = 300;
        riseBy = 0;
        sidestepUntil = 0;
        if (player.freezing()) {
            return Controls.look(player.yaw(), 40).move(true, true).mine();
        }
        boolean full = player.count("minecraft:water_bucket") > 0;
        if (!player.inWater() && (player.onGround() || ++dry > 15)) {
            if (player.onGround()) {
                if (!crossing && wet > 0 && full) {
                    leaveBank(player, player.yaw());
                }
                shore = Pos.feet(player);
                shoreUntil = player.tick() + 300;
                remaining = Double.POSITIVE_INFINITY;
            }
            survey = 0;
            searchAfter = 0;
            wet = 0;
            lastSwim = null;
            blocked = 0;
            ledge = null;
            digging = null;
            clearAbove = 0;
            until = 0;
            return !crossing && player.onGround() && player.tick() < inlandUntil
                    ? inland(player) : null;
        }
        if (wet == 0) {
            return null;
        }
        if (lastSwim == null || lastSwim.distance(player) > 1.15) {
            lastSwim = Pos.feet(player);
            lastProgress = player.tick();
        }
        if (player.horizontalCollision()) {
            hitWall = player.tick();
        }
        boolean pinned = player.tick() - lastProgress > 36 && player.tick() - hitWall < 25
                || wet > 50 && player.tick() - lastProgress > 48;
        blocked = player.horizontalCollision() || pinned ? blocked + 1 : 0;
        if (crossing && blocked == 0 && player.tick() >= until) {
            shore = null;
            return null;
        }
        if (!crossing && (full && wet > 8 || wet > 45) && player.tick() >= until) {
            if (blocked < 12) {
                return swimToShore(player);
            }
            rejectShore(player);
        }
        if (wet > 80 && blocked >= 20 && digging == null && player.tick() >= checkAbove) {
            clearAbove = player.tick() + 110;
            checkAbove = clearAbove + 45;
        }
        if (player.tick() < clearAbove && player.inWater()) {
            var up = Controls.look(player.yaw(), -90);
            if (!Mining.aligned(player, up)) {
                return up.move(false, true);
            }
            var ceiling = player.view().crosshair();
            if (ceiling != null && ceiling.y() - player.eyeY() < 1.3 && !Mining.liquid(ceiling.block())
                    && !nearLava(player, Pos.of(ceiling))) {
                return Mining.breakBlock(player).move(false, true);
            }
            clearAbove = 0;
            blocked = 0;
        }
        if (blocked < 12 && player.tick() >= until) {
            return null;
        }
        if (player.tick() >= until) {
            heading = until == 0 ? (float) (Math.rint(player.yaw() / 90) * 90) : (heading + 90) % 360;
            until = player.tick() + (full ? 165 : 220);
            blocked = 0;
            ledge = null;
            digging = null;
        }
        if (ledge == null) {
            var ahead = Controls.look(heading, 5);
            if (Mining.aligned(player, ahead) && player.view().crosshair() != null) {
                var hit = player.view().crosshair();
                if (!Mining.liquid(hit.block()) && Pos.of(hit).distance(player) < 2.2) {
                    int surface = Math.max((int) Math.floor(player.y()) + 1, hit.y() - 1);
                    for (var face : player.view().blocks()) {
                        if (face.block().equals("minecraft:water") && face.face().equals("up")
                                && Pos.of(face).distance(player) < 1.7) {
                            surface = face.y() + 1;
                            break;
                        }
                    }
                    ledge = new Pos(hit.x(), surface, hit.z());
                }
            }
            return ahead.move(true, !player.onGround());
        }
        if (ledge.distance(player) < 0.45 || ledge.distance(player) > 3.25) {
            ledge = null;
            digging = null;
            return Controls.look(heading, 0).move(true, true);
        }
        var hit = player.view().crosshair();
        var upper = ledge.offset(0, 1, 0);
        boolean afloat = !player.onGround() && (player.air() < 300 || player.y() < ledge.y() - 0.95);
        if (digging != null) {
            if (nearLava(player, digging)) {
                ledge = null;
                digging = null;
                heading = (heading + 90) % 360;
                return Controls.look(heading, 0).move(false, afloat);
            }
            if (digging.matches(hit) && !Mining.liquid(hit.block())) {
                return Mining.breakBlock(player).move(false, afloat);
            }
            var aim = digging.aim(player);
            if (!Mining.aligned(player, aim)) {
                return aim.move(false, afloat);
            }
            if (hit != null && !Mining.liquid(hit.block()) && hit.y() >= ledge.y()
                    && Pos.of(hit).distance(player) < 2.3 && !nearLava(player, Pos.of(hit))) {
                digging = Pos.of(hit);
                return Mining.breakBlock(player).move(false, afloat);
            }
            digging = null;
        }
        for (var face : player.view().blocks()) {
            if (upper.matches(face) && !Mining.liquid(face.block()) && !nearLava(player, upper)) {
                digging = upper;
                break;
            }
            if (ledge.matches(face) && !Mining.liquid(face.block()) && !nearLava(player, ledge)) {
                digging = ledge;
            }
        }
        if (digging != null) {
            return digging.aim(player).move(false, afloat);
        }
        return ledge.aim(player).move(true, true);
    }

    private Controls breathe(Observation player) {
        var up = Controls.look(player.yaw(), -90);
        boolean recovering = player.air() > 0 && player.air() > lastAir;
        lastAir = player.air();
        if (recovering) {
            riseBy = 0;
            sidestepUntil = 0;
            return up.move(false, true);
        }
        if (airPocket != null && player.tick() < pocketUntil && player.y() < airPocket.y() + 1.0
                && airPocket.distance(player) > 0.42 && airPocket.distance(player) < 12) {
            if (returnUntil == 0) {
                returnUntil = player.tick() + 18 + (int) (airPocket.distance(player) * 9);
            }
            if (player.tick() < returnUntil) {
                return airPocket.aim(player).move(true, true);
            }
        }
        if (player.tick() < sidestepUntil) {
            return Controls.look(player.yaw(), -15).move(true, true);
        }
        if (riseBy == 0 || player.y() > highY + 0.25) {
            highY = player.y();
            riseBy = player.tick() + (Mining.pick(player) == null ? 40 : 238);
        }
        var hit = player.view().crosshair();
        boolean ceiling = Mining.aligned(player, up) && hit != null && hit.face().equals("down")
                && hit.y() - player.eyeY() < 1.7 && !Mining.liquid(hit.block());
        if (player.tick() >= riseBy || ceiling && (Mining.falling(hit.block())
                || hit.block().equals("minecraft:bedrock") || nearLava(player, Pos.of(hit)))) {
            riseBy = 0;
            sidestepUntil = player.tick() + 16;
            return Controls.look(player.yaw() + 90, -15).move(true, true);
        }
        var pick = Mining.pick(player);
        if (ceiling && pick != null && Navigator.dryGround(hit.block())
                && !hit.block().equals("minecraft:dirt") && !hit.block().endsWith("_leaves")) {
            if (pick.slot() != player.selectedSlot()) {
                return Crafting.equip(player, pick.slot()).move(false, true);
            }
            return up.move(false, true).mine();
        }
        return (ceiling ? Mining.breakBlock(player) : up).move(false, true);
    }

    private static boolean nearLava(Observation player, Pos target) {
        for (var face : player.view().blocks()) {
            if (face.block().equals("minecraft:lava")
                    && Math.abs(face.x() - target.x()) + Math.abs(face.y() - target.y())
                    + Math.abs(face.z() - target.z()) <= 2) {
                return true;
            }
        }
        return false;
    }

    private Controls inland(Observation player) {
        var look = Controls.look(inlandYaw, 50);
        if (!Mining.aligned(player, look)) {
            return look;
        }
        var floor = player.view().crosshair();
        if (player.horizontalCollision() || floor == null || !floor.face().equals("up")
                || !Navigator.dryGround(floor.block()) || Math.abs(floor.y() + 1 - player.y()) > 0.5
                || Explore.unsafe(player, inlandYaw)) {
            inlandUntil = 0;
            return null;
        }
        return look.move(true, false).sneaking();
    }

    private void rejectShore(Observation player) {
        if (shore != null) {
            rejected.put(shore, player.tick() + 300);
            shore = null;
        }
        survey = 0;
        searchAfter = 0;
    }

    private Controls swimToShore(Observation player) {
        if (shore != null) {
            double distance = shore.distance(player);
            boolean flooded = player.view().blocks().stream()
                    .anyMatch(face -> shore.matches(face) && Mining.liquid(face.block()));
            if (player.tick() > shoreUntil || distance < 0.4 || flooded
                    || Math.abs(shore.y() - player.y()) > 2.2) {
                rejectShore(player);
                if (distance < 0.4) {
                    swimYaw = player.yaw();
                    searchAfter = player.tick() + 12;
                }
            } else if (distance + 0.35 < remaining) {
                remaining = distance;
                shoreUntil = player.tick() + 48;
            }
        }
        if (player.tick() < searchAfter) {
            return Controls.look(swimYaw, 15).move(true, true);
        }
        if (shore == null) {
            rejected.values().removeIf(end -> end <= player.tick());
            double best = 23;
            for (var face : player.view().blocks()) {
                if (!face.face().equals("up") || !Navigator.dryGround(face.block())
                        || face.y() + 1 < player.y() - 0.2 || face.y() + 1 > player.y() + 1.7) {
                    continue;
                }
                Pos bank = Pos.of(face).offset(0, 1, 0);
                double distance = bank.distance(player);
                if (distance < best && distance > 0.5 && !rejected.containsKey(bank)) {
                    best = distance;
                    shore = bank;
                    remaining = distance;
                    shoreUntil = player.tick() + 48;
                }
            }
            if (shore == null) {
                if (survey == 0) {
                    swimYaw = player.yaw();
                }
                if (++survey >= 6) {
                    survey = 0;
                    searchAfter = player.tick() + 82;
                }
                return Controls.look(player.yaw() + 60, 16).move(false, true);
            }
        }
        survey = 0;
        return Controls.look(shore.aim(player).yaw(), 18).move(true, true);
    }
}
