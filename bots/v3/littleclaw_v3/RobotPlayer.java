package littleclaw_v3;

import battlecode.common.*;

/**
 * Little Claw v3: v2 plus a shared map of cheese mines (rats report mines home, the king posts them).
 * King: stays put, broadcasts its location, spawns baby rats, dodges cats.
 * Baby rats: find cheese, carry it home, avoid cats, drop cat traps near cats.
 * Never starts a backstab, but fights back hard once attacked or when enemies mass near the king.
 */
public class RobotPlayer {
    static RobotController rc;
    static final boolean DEBUG = false;
    static final Direction[] DIRS = {
        Direction.NORTH, Direction.NORTHEAST, Direction.EAST, Direction.SOUTHEAST,
        Direction.SOUTH, Direction.SOUTHWEST, Direction.WEST, Direction.NORTHWEST,
    };

    // Shared array layout (only kings write)
    static final int IDX_KING_X = 0, IDX_KING_Y = 1, IDX_KING_ROUND = 2, IDX_ALARM_ROUND = 3, IDX_CAT_X = 4, IDX_CAT_Y = 5,
            IDX_ENEMY_ROUND = 6, IDX_EN_X = 7, IDX_EN_Y = 8,
            IDX_MINE_COUNT = 9, IDX_MINES = 10, MAX_MINES = 20; // mines at 10..49 as (x+1, y+1)
    static final int MSG_MINE = 1 << 20;
    static MapLocation[] myMines = new MapLocation[8];
    static int myMineCount = 0;
    static int mineIdx = -1, mineSince = 0;
    static Team myTeam;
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
        myTeam = rc.getTeam();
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

        // Collect mine reports squeaked by returning rats and post them on the board
        Message[] msgs = rc.readSqueaks(-1);
        int mc = rc.readSharedArray(IDX_MINE_COUNT);
        for (Message m : msgs) {
            int b = m.getBytes();
            if ((b & MSG_MINE) == 0 || mc >= MAX_MINES) continue;
            int x = (b >> 8) & 0xFF, y = b & 0xFF;
            boolean dup = false;
            for (int i = 0; i < mc; i++)
                if (rc.readSharedArray(IDX_MINES + 2 * i) == x + 1 && rc.readSharedArray(IDX_MINES + 2 * i + 1) == y + 1) { dup = true; break; }
            if (dup) continue;
            rc.writeSharedArray(IDX_MINES + 2 * mc, x + 1);
            rc.writeSharedArray(IDX_MINES + 2 * mc + 1, y + 1);
            mc++;
            rc.writeSharedArray(IDX_MINE_COUNT, mc);
        }

        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null;
        RobotInfo enemy = null;
        int enemiesNear = 0;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
            } else if (ri.getTeam() != myTeam) {
                if (me.distanceSquaredTo(ri.getLocation()) <= 50) enemiesNear++;
                if (enemy == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(enemy.getLocation())) enemy = ri;
            }
        }
        boolean war = !rc.isCooperation();
        // Call the rats home: after a backstab with enemies in sight, or when a crowd gathers next to us
        boolean threatened = enemy != null && ((war && me.distanceSquaredTo(enemy.getLocation()) <= 64) || enemiesNear >= 4);
        if (threatened) {
            rc.writeSharedArray(IDX_ENEMY_ROUND, (rc.getRoundNum() % 1000) + 1);
            rc.writeSharedArray(IDX_EN_X, enemy.getLocation().x);
            rc.writeSharedArray(IDX_EN_Y, enemy.getLocation().y);
        }
        // At war with enemies at the door: a fresh rat (100 HP + a bite every turn) beats one king bite
        if (war && threatened && rc.isActionReady()) {
            int c = rc.getCurrentRatCost();
            if (c <= 200 && rc.getGlobalCheese() - c > 150) {
                Direction away = enemy.getLocation().directionTo(me);
                Direction[] order = {away, away.rotateLeft(), away.rotateRight(), away.rotateLeft().rotateLeft(),
                        away.rotateRight().rotateRight(), away.opposite().rotateRight(), away.opposite().rotateLeft(), away.opposite()};
                for (Direction d : order) {
                    MapLocation loc = me.add(d).add(d);
                    if (rc.canBuildRat(loc)) { rc.buildRat(loc); break; }
                }
            }
        }
        // Bite the closest adjacent enemy rat (only once the truce is over)
        if (war && rc.isActionReady()) {
            for (RobotInfo ri : near) {
                if (ri.getType().isCatType() || ri.getTeam() == myTeam) continue;
                MapLocation l = ri.getLocation();
                int extra = rc.getGlobalCheese() > 1500 ? 16 : 0; // bonus damage is sqrt(cheese): new rats are a better buy
                if (extra > 0 && rc.canAttack(l, extra)) { rc.attack(l, extra); break; }
                if (rc.canAttack(l)) { rc.attack(l); break; }
            }
        }
        // Rat traps ring once threatened (in peace only when a crowd is already at the door)
        if (threatened && rc.isActionReady() && rc.getNumberRatTraps() < 16 && rc.getGlobalCheese() > 150) {
            Direction toward = me.directionTo(enemy.getLocation());
            Direction[] fan = {toward, toward.rotateLeft(), toward.rotateRight(), toward.rotateLeft().rotateLeft(),
                    toward.rotateRight().rotateRight(), toward.opposite().rotateLeft(), toward.opposite().rotateRight(), toward.opposite()};
            for (Direction d : fan) {
                MapLocation t = me.translate(d.getDeltaX() * 2, d.getDeltaY() * 2);
                if (rc.canPlaceRatTrap(t)) { rc.placeRatTrap(t); break; }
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
        boolean wantRat = (cost <= 80 && g - cost > reserve())
                || (threatened && war && cost <= 200 && g - cost > 150); // bodies at the door beat cheese in the bank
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

    /** Cheese to keep in the bank: about 300 rounds of upkeep, plus a little. */
    static int reserve() {
        return 2 * Math.min(300, Math.max(0, 2000 - rc.getRoundNum())) + 100;
    }

    static boolean recent(int idx) throws GameActionException {
        int v = rc.readSharedArray(idx);
        return v > 0 && ((rc.getRoundNum() % 1000) + 1 - v + 1000) % 1000 <= 3;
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

        // 0a. Once at war, bite any adjacent enemy (kings first)
        RobotInfo foe = null;
        MapLocation home = kingLoc();
        int foeScore = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType() || ri.getTeam() == myTeam) continue;
            // closest to our king first, then closest to us
            int sc = ri.getLocation().distanceSquaredTo(home) * 4 + me.distanceSquaredTo(ri.getLocation());
            if (sc < foeScore) { foeScore = sc; foe = ri; }
        }
        if (!rc.isCooperation() && foe != null && rc.isActionReady()) {
            for (RobotInfo ri : near) {
                if (ri.getType().isCatType() || ri.getTeam() == myTeam) continue;
                MapLocation l = ri.getLocation();
                int extra = rc.getAllCheese() > 1500 ? 4 : 0;
                if (extra > 0 && rc.canAttack(l, extra)) { rc.attack(l, extra); break; }
                if (rc.canAttack(l)) { rc.attack(l); break; }
            }
        }
        // 0b. King calls for help against enemy rats: come home and fight
        if (recent(IDX_ENEMY_ROUND) && rc.getHealth() > 20) {
            MapLocation k = kingLoc();
            MapLocation en = new MapLocation(rc.readSharedArray(IDX_EN_X), rc.readSharedArray(IDX_EN_Y));
            if (me.distanceSquaredTo(k) <= 400) {
                if (rc.getRawCheese() > 0 && rc.isActionReady() && rc.canTransferCheese(k, rc.getRawCheese()))
                    rc.transferCheese(k, rc.getRawCheese());
                MapLocation goal = (foe != null && !rc.isCooperation()) ? foe.getLocation() : en;
                if (!me.isAdjacentTo(goal)) navigateTo(goal);
                else if (rc.canTurn(me.directionTo(goal))) rc.turn(me.directionTo(goal));
                return;
            }
        }

        // 0c. King under attack by a cat: go bite the cat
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
            if (mi.hasCheeseMine()) { knownMine = mi.getMapLocation(); rememberMine(knownMine); }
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

        // 3b. Near the king: report one mine the board doesn't have yet
        if (me.distanceSquaredTo(king) <= 13 && myMineCount > 0) {
            for (int i = 0; i < myMineCount; i++) {
                if (!boardHasMine(myMines[i])) { rc.squeak(MSG_MINE | (myMines[i].x << 8) | myMines[i].y); break; }
            }
        }

        // 4. Decide where to go
        MapLocation target;
        if (raw >= 60 || (raw > 0 && bestCheese == null)) {
            target = king;
        } else if (bestCheese != null) {
            target = bestCheese;
        } else if ((target = boardMineTarget(me)) != null) {
            // go work a known mine (spread rats over mines by ID)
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

    static void rememberMine(MapLocation m) {
        for (int i = 0; i < myMineCount; i++) if (myMines[i].equals(m)) return;
        if (myMineCount < myMines.length) myMines[myMineCount++] = m;
    }

    static boolean boardHasMine(MapLocation m) throws GameActionException {
        int mc = rc.readSharedArray(IDX_MINE_COUNT);
        for (int i = 0; i < mc; i++)
            if (rc.readSharedArray(IDX_MINES + 2 * i) == m.x + 1 && rc.readSharedArray(IDX_MINES + 2 * i + 1) == m.y + 1) return true;
        return false;
    }

    /** Pick a board mine for this rat; move on to the next one after waiting there 25 rounds without cheese. */
    static MapLocation boardMineTarget(MapLocation me) throws GameActionException {
        int mc = rc.readSharedArray(IDX_MINE_COUNT);
        if (mc == 0) return null;
        // a third of the rats keep exploring so new mines keep being found
        if (rc.getID() % 3 == 0 && rc.getRoundNum() < 600) return null;
        if (mineIdx < 0) { mineIdx = rc.getID() % mc; mineSince = rc.getRoundNum(); }
        MapLocation m = new MapLocation(rc.readSharedArray(IDX_MINES + 2 * mineIdx) - 1, rc.readSharedArray(IDX_MINES + 2 * mineIdx + 1) - 1);
        if (me.distanceSquaredTo(m) > 8) mineSince = rc.getRoundNum();
        else if (rc.getRoundNum() - mineSince > 25) { mineIdx = (mineIdx + 1) % mc; mineSince = rc.getRoundNum(); }
        return m;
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
