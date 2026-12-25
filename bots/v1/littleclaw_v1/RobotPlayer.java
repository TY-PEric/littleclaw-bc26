package littleclaw_v1;

import battlecode.common.*;

/**
 * Little Claw v1: economy-first bot for Battlecode 2026.
 * King: stays put, broadcasts its location, spawns baby rats, dodges cats.
 * Baby rats: find cheese, carry it home, avoid cats, drop cat traps near cats.
 * Never attacks the enemy team (stays in cooperation).
 */
public class RobotPlayer {
    static RobotController rc;
    static final boolean DEBUG = false;
    static final Direction[] DIRS = {
        Direction.NORTH, Direction.NORTHEAST, Direction.EAST, Direction.SOUTHEAST,
        Direction.SOUTH, Direction.SOUTHWEST, Direction.WEST, Direction.NORTHWEST,
    };

    // Shared array layout (only kings write)
    static final int IDX_KING_X = 0, IDX_KING_Y = 1, IDX_KING_ROUND = 2, IDX_ALARM_ROUND = 3, IDX_CAT_X = 4, IDX_CAT_Y = 5;
    static int lastHp = -1;

    static int seed;
    static MapLocation exploreTarget = null;
    static int exploreSince = 0;
    static MapLocation knownMine = null;
    static MapLocation lastPos = null;
    static int stuckTurns = 0;
    // bug-nav state
    static boolean following = false;
    static Direction followDir = null;
    static int bestDist = Integer.MAX_VALUE;
    static MapLocation navTarget = null;

    public static void run(RobotController r) throws GameActionException {
        rc = r;
        seed = rc.getID() * 7919 + 13;
        while (true) {
            try {
                if (rc.getType().isRatKingType()) runKing();
                else runRat();
            } catch (GameActionException e) {
                // ignore and keep going
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    static int rand(int n) {
        seed = seed * 1103515245 + 12345;
        int v = (seed >>> 8) % n;
        return v < 0 ? -v : v;
    }

    // ---------------- King ----------------

    static void runKing() throws GameActionException {
        MapLocation me = rc.getLocation();
        rc.writeSharedArray(IDX_KING_X, me.x);
        rc.writeSharedArray(IDX_KING_Y, me.y);
        rc.writeSharedArray(IDX_KING_ROUND, rc.getRoundNum() % 1024);

        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null;
        int babies = 0;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
            }
        }

        // Bite an adjacent cat (kings can attack within dist^2 8)
        if (cat != null && rc.isActionReady() && rc.canAttack(cat.getLocation())) {
            rc.attack(cat.getLocation());
        }

        // Raise the alarm when a cat is close: rats come and bite it
        boolean hurt = lastHp >= 0 && rc.getHealth() < lastHp;
        lastHp = rc.getHealth();
        if (cat != null && me.distanceSquaredTo(cat.getLocation()) <= 32) {
            rc.writeSharedArray(IDX_ALARM_ROUND, (rc.getRoundNum() % 1000) + 1);
            rc.writeSharedArray(IDX_CAT_X, cat.getLocation().x);
            rc.writeSharedArray(IDX_CAT_Y, cat.getLocation().y);
        }
        // Step away from a close cat (kings move slowly, so start early)
        if (cat != null && (me.distanceSquaredTo(cat.getLocation()) <= 25 || hurt)) {
            moveAway(cat.getLocation());
        }

        // Pick up cheese we're standing on
        if (rc.isActionReady() && rc.canPickUpCheese(rc.getLocation())) rc.pickUpCheese(rc.getLocation());

        // Spawn baby rats while we can afford them and keep a reserve for upkeep
        int cost = rc.getCurrentRatCost();
        int g = rc.getGlobalCheese();
        boolean wantRat = (cost <= 20 && g > 300) || (cost <= 60 && g - cost > upkeepNeed() + 200);
        if (rc.isActionReady() && wantRat) {
            for (Direction d : DIRS) {
                MapLocation loc = me.add(d).add(d);
                if (rc.canBuildRat(loc)) { rc.buildRat(loc); break; }
                loc = me.add(d);
                if (rc.canBuildRat(loc)) { rc.buildRat(loc); break; }
            }
        }

        // Cat traps around the king during cooperation: cats must walk through them to reach us
        if (rc.isActionReady() && rc.isCooperation() && rc.getNumberCatTraps() < 10
                && (rc.getGlobalCheese() > upkeepNeed() + 100 || (cat != null && rc.getGlobalCheese() > 200))) {
            MapLocation center = new MapLocation(rc.getMapWidth() / 2, rc.getMapHeight() / 2);
            Direction toward = cat != null ? me.directionTo(cat.getLocation()) : me.directionTo(center);
            if (toward == Direction.CENTER) toward = Direction.NORTH;
            Direction[] fan = {toward, toward.rotateLeft(), toward.rotateRight(), toward.rotateLeft().rotateLeft(), toward.rotateRight().rotateRight()};
            outer:
            for (int r = 3; r <= 4; r++) {
                for (Direction d : fan) {
                    MapLocation t = me.translate(d.getDeltaX() * r, d.getDeltaY() * r);
                    if (rc.canPlaceCatTrap(t)) { rc.placeCatTrap(t); break outer; }
                }
            }
        }
        rc.setIndicatorString("cheese=" + rc.getGlobalCheese() + " cost=" + cost);
        if (DEBUG && (rc.getRoundNum() % 100 == 0 || (rc.getHealth() < 600 && rc.getRoundNum() % 5 == 0))) System.out.println("KING r=" + rc.getRoundNum() + " at=" + me + " hp=" + rc.getHealth() + " cheese=" + rc.getGlobalCheese() + " cat=" + (cat == null ? "-" : cat.getLocation().toString()));
    }

    // ---------------- Baby rat ----------------

    /** Cheese the king needs to survive until round 2000 (2 per round). */
    static int upkeepNeed() {
        return 2 * Math.max(0, 2000 - rc.getRoundNum());
    }

    static MapLocation kingLoc() throws GameActionException {
        return new MapLocation(rc.readSharedArray(IDX_KING_X), rc.readSharedArray(IDX_KING_Y));
    }

    static void runRat() throws GameActionException {
        if (rc.isBeingCarried() || rc.isBeingThrown()) return;
        MapLocation me = rc.getLocation();
        if (lastPos != null && lastPos.equals(me)) stuckTurns++; else stuckTurns = 0;
        lastPos = me;

        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
            }
        }

        // 0. King under attack: go bite the cat
        int alarm = rc.readSharedArray(IDX_ALARM_ROUND);
        if (alarm > 0 && ((rc.getRoundNum() % 1000) + 1 - alarm + 1000) % 1000 <= 3 && rc.getHealth() > 30) {
            MapLocation catLoc = cat != null ? cat.getLocation()
                    : new MapLocation(rc.readSharedArray(IDX_CAT_X), rc.readSharedArray(IDX_CAT_Y));
            if (me.distanceSquaredTo(catLoc) <= 100) {
                if (cat != null && rc.isActionReady()) {
                    // cat is 2x2: try every tile it might occupy
                    for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
                        MapLocation t = catLoc.translate(dx, dy);
                        if (rc.isActionReady() && rc.canSenseRobotAtLocation(t)) {
                            RobotInfo ri = rc.senseRobotAtLocation(t);
                            if (ri != null && ri.getType().isCatType()) {
                                int extra = rc.getAllCheese() > upkeepNeed() + 300 ? 4 : 0;
                                if (rc.canAttack(t, extra)) rc.attack(t, extra);
                                else if (rc.canAttack(t)) rc.attack(t);
                            }
                        }
                    }
                }
                if (!me.isAdjacentTo(catLoc) || cat == null) navigateTo(catLoc);
                else if (rc.canTurn(me.directionTo(catLoc))) rc.turn(me.directionTo(catLoc));
                return;
            }
        }

        // 1. Danger: cat close -> trap its path if cheap, then run
        if (cat != null && me.distanceSquaredTo(cat.getLocation()) <= 20) {
            if (rc.isActionReady() && rc.isCooperation() && rc.getGlobalCheese() > upkeepNeed() + 200) {
                Direction d = me.directionTo(cat.getLocation());
                MapLocation t = me.add(d);
                if (rc.canPlaceCatTrap(t)) rc.placeCatTrap(t);
            }
            moveAway(cat.getLocation());
            return;
        }

        MapLocation king = kingLoc();
        int raw = rc.getRawCheese();

        // 2. Deliver cheese if close enough
        if (raw > 0 && rc.isActionReady() && rc.canTransferCheese(king, raw)) {
            rc.transferCheese(king, raw);
            raw = 0;
        }

        // 3. Look at nearby tiles: pick up adjacent cheese, remember mines, find nearest cheese
        MapInfo[] infos = rc.senseNearbyMapInfos();
        MapLocation bestCheese = null;
        int bestD = Integer.MAX_VALUE;
        for (MapInfo mi : infos) {
            if (mi.hasCheeseMine()) knownMine = mi.getMapLocation();
            if (mi.getCheeseAmount() > 0) {
                MapLocation l = mi.getMapLocation();
                int d = me.distanceSquaredTo(l);
                if (d <= 2 && rc.isActionReady() && rc.canPickUpCheese(l)) {
                    rc.pickUpCheese(l);
                    raw = rc.getRawCheese();
                    continue;
                }
                if (d < bestD) { bestD = d; bestCheese = l; }
            }
        }

        // 4. Decide where to go
        MapLocation target;
        if (raw >= 60 || (raw > 0 && bestCheese == null)) {
            target = king;
        } else if (bestCheese != null) {
            target = bestCheese;
        } else if (knownMine != null && me.distanceSquaredTo(knownMine) > 4) {
            target = knownMine;
        } else {
            if (knownMine != null && me.distanceSquaredTo(knownMine) <= 4) knownMine = null; // nothing here now; wander
            if (exploreTarget == null || me.distanceSquaredTo(exploreTarget) <= 4
                    || rc.getRoundNum() - exploreSince > 60 || stuckTurns > 4) {
                exploreTarget = new MapLocation(rand(rc.getMapWidth()), rand(rc.getMapHeight()));
                exploreSince = rc.getRoundNum();
            }
            target = exploreTarget;
        }
        navigateTo(target);
        rc.setIndicatorLine(me, target, 0, 200, 0);
    }

    // ---------------- Movement ----------------

    /** Face d (if needed) and step that way. Prefers forward moves since strafing costs more. */
    static boolean step(Direction d) throws GameActionException {
        if (d == null || d == Direction.CENTER) return false;
        if (!rc.isMovementReady()) {
            if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
            return false;
        }
        if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        if (rc.getDirection() == d && rc.canMoveForward()) { rc.moveForward(); return true; }
        if (rc.canMove(d)) { rc.move(d); return true; }
        return false;
    }

    static boolean canGo(Direction d) {
        return rc.canMove(d);
    }

    static void moveAway(MapLocation threat) throws GameActionException {
        MapLocation me = rc.getLocation();
        Direction best = null;
        int bestD = me.distanceSquaredTo(threat);
        for (Direction d : DIRS) {
            if (!canGo(d)) continue;
            int dd = me.add(d).distanceSquaredTo(threat);
            if (dd > bestD) { bestD = dd; best = d; }
        }
        if (best != null) step(best);
        else if (rc.canTurn(me.directionTo(threat))) rc.turn(me.directionTo(threat)); // at least watch it
    }

    static boolean isDirt(Direction d) throws GameActionException {
        MapLocation t = rc.getLocation().add(d);
        return rc.onTheMap(t) && rc.canSenseLocation(t) && rc.senseMapInfo(t).isDirt();
    }

    /** If the tile in direction d is dirt, face it and dig it out. Returns true if we're working on it. */
    static boolean tryDig(Direction d) throws GameActionException {
        MapLocation t = rc.getLocation().add(d);
        if (!rc.onTheMap(t) || !rc.canSenseLocation(t)) {
            if (rc.getDirection() != d && rc.canTurn(d)) { rc.turn(d); }
            return false;
        }
        MapInfo mi = rc.senseMapInfo(t);
        if (!mi.isDirt()) return false;
        if (rc.getAllCheese() < 150) return false;
        if (rc.canRemoveDirt(t)) { rc.removeDirt(t); return true; }
        if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        return true;
    }

    /** Greedy movement with simple bug-style wall following. */
    static void navigateTo(MapLocation target) throws GameActionException {
        MapLocation me = rc.getLocation();
        if (me.equals(target)) return;
        if (navTarget == null || !navTarget.equals(target)) {
            navTarget = target; following = false; bestDist = Integer.MAX_VALUE;
        }
        int dist = me.distanceSquaredTo(target);
        Direction dir = me.directionTo(target);

        if (!following) {
            if (canGo(dir)) { step(dir); return; }
            if (canGo(dir.rotateLeft()) && me.add(dir.rotateLeft()).distanceSquaredTo(target) < dist) { step(dir.rotateLeft()); return; }
            if (canGo(dir.rotateRight()) && me.add(dir.rotateRight()).distanceSquaredTo(target) < dist) { step(dir.rotateRight()); return; }
            if (!rc.isMovementReady()) { if (rc.canTurn(dir)) rc.turn(dir); return; }
            // Blocked: dig through dirt toward the target instead of walking around
            if (tryDig(dir) || tryDig(dir.rotateLeft()) || tryDig(dir.rotateRight())) return;
            following = true; bestDist = dist; followDir = dir;
        }
        // Wall-follow (keep obstacle on the right) until we're closer than when we started
        if (dist < bestDist && canGo(dir)) { following = false; step(dir); return; }
        Direction d = followDir.rotateRight().rotateRight();
        for (int i = 0; i < 8; i++) {
            if (canGo(d)) { followDir = d; step(d); return; }
            if (rc.isMovementReady() && isDirt(d) && tryDig(d)) { return; }
            d = d.rotateLeft();
        }
    }
}
