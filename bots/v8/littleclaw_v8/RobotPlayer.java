package littleclaw_v8;

import battlecode.common.*;

/**
 * Little Claw v4.
 *
 * What changed from v3 (see strategy.md for the hypotheses behind each part):
 *  - Navigation: every rat keeps its own wall map and walks with LRTA* (learning real-time A*):
 *    tiles it has been stuck around get more expensive, so it climbs out of maze pockets instead of
 *    circling. One learning table is kept for "home" for the rat's whole life, so later trips are fast.
 *    Dead ends (tiles with at most one open neighbour) are marked and skipped.
 *  - Exploration: the map is cut into 8x8 sectors; rats explore the nearest sector nobody has seen
 *    (their own memory plus the sectors other rats reported home), instead of random points.
 *  - Mine dispatch: the king keeps a per-mine worker count; a rat leaving home picks the mine with
 *    the best distance / free-slot score (far mines get more slots, mines near cats are skipped).
 *  - Communication: rats gossip facts (mines, cats, enemy king, enemy army, explored sectors) by
 *    squeak; facts hop rat to rat until the king hears them and posts them on the shared board.
 *  - War: modes ECON / DEFEND / ATTACK / FINISH chosen by the king. Attack waves gather at a rally
 *    point, then push; once the enemy army is gone everybody but a few gatherers goes for the king.
 *    Micro: focus the weakest enemy in reach, wounded rats fall back, outnumbered rats retreat home.
 */
public class RobotPlayer {
    // ======== strategy knobs (variants for A/B tests are made by changing these) ========
    static int OPENING = 0;              // 0 balanced, 1 fast expand (one rat per mine, more mines), 2 cat traps first
    static boolean FIRST_STRIKE = false;
    static int HUNT_SHARE = 3;
    static int STYLE = 0;                // sparring styles: 0 normal, 1 rush backstab, 2 pure economy, 3 turtle, 4 late backstab
    static boolean SQUAD = true;         // v5: hunters wait until 3 of them are near the cat before closing in
    static boolean MINE_SPREAD = true;   // v5: extra rats idling at a busy mine leave for another mine
    static boolean SAFE_TRAPS = true;
    static boolean SECOND_KING = true;   // v7: build a second rat king near home (kings are scored by count: 30% in peace, 50% at war)
    static boolean TURN_ON_HURT = true;
    static boolean NEW_FIGHT = true;     // v8: face the target, focus fire, approach from outside the enemy's 90 degree view
    static boolean RATNAP = true;        // v8: pick up weaker / unaware enemy rats and throw them into walls or other enemies
    static boolean KING_FRONT = true;    // v8: at the door the king turns to the enemy and spawns rats right next to it  // v7: hurt by something we cannot see (rats see only 90 degrees) -> turn around    // v5: cat traps only where the cat has walked / no wall in between
    static boolean SCOUTS = true;        // about 1 rat in 16 explores unseen (non dead-end) sectors for the whole game
    static boolean TRAP_PUSH = false;    // at war, rats facing enemies drop rat traps in front of them while advancing           // rats out of every 10 that hunt cats (traps on the cat's trail, bites from behind)
    static final boolean DBG = false; // start the war ourselves when clearly stronger

    static RobotController rc;
    static int W, H, round, myId;
    static Team us, them;
    static MapLocation me;
    static int seed;
    static final Direction[] DIRS = {
        Direction.NORTH, Direction.NORTHEAST, Direction.EAST, Direction.SOUTHEAST,
        Direction.SOUTH, Direction.SOUTHWEST, Direction.WEST, Direction.NORTHWEST,
    };

    // ======== shared array layout (only kings write) ========
    // exact locations are stored as value+1 per coordinate; "coarse" locations pack (x/2, y/2) into one slot
    static final int A_KX = 0, A_KY = 1, A_KBEAT = 2, A_MODE = 3,
            A_CAT0 = 4, A_CAT0R = 5, A_CAT1 = 6, A_CAT1R = 7,          // two most recent cat sightings (coarse, round)
            A_EK = 8, A_EKR = 9, A_EKELIM = 10,                         // enemy king (coarse, round), eliminated symmetry guesses
            A_RALLY = 11, A_TARGET = 12, A_WAVE = 13,                   // rally point, attack target, wave start round
            A_ALARM = 14, A_ALARMLOC = 15, A_ALARMN = 16,               // enemies near home: round, where, how many
            A_EARMY = 17, A_EARMYR = 18, A_EFRONT = 19,                 // biggest enemy group seen lately, when, where
            A_OURRATS = 20, A_NMINES = 21, A_MINES = 22, MAXM = 16,     // mines 22..37 (coarse)
            A_MINFO = 38,                                               // 38..53: workers (bits 0-3), risk (bits 4-5)
            A_SECT = 54,                                                // 54..60: explored sectors bitmap (64 bits)
            A_SITE = 61, A_K2 = 62, A_K2BEAT = 63;   // second-king site (even coords), second king loc + heartbeat
    static final int MODE_ECON = 0, MODE_DEFEND = 1, MODE_ATTACK = 2, MODE_FINISH = 3, MODE_STRIKE = 4;

    // ======== squeak message types (top 4 bits) ========
    static final int T_MINE = 1, T_ASSIGN = 2, T_CAT = 3, T_EKING = 4, T_ENEMY = 5, T_ELIM = 6, T_SECT = 7;

    public static void run(RobotController r) throws GameActionException {
        rc = r;
        myId = rc.getID();
        seed = myId * 7919 + 13;
        us = rc.getTeam();
        them = us.opponent();
        W = rc.getMapWidth();
        H = rc.getMapHeight();
        while (true) {
            try {
                round = rc.getRoundNum();
                me = rc.getLocation();
                if (rc.getType().isRatKingType()) runKing();
                else runRat();
            } catch (GameActionException e) {
                // keep going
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

    static int cheb(MapLocation a, MapLocation b) {
        int dx = a.x - b.x, dy = a.y - b.y;
        if (dx < 0) dx = -dx;
        if (dy < 0) dy = -dy;
        return dx > dy ? dx : dy;
    }

    static int enc(MapLocation l) { return (l.x >> 1) * 32 + (l.y >> 1) + 1; }

    static MapLocation dec(int v) {
        if (v <= 0) return null;
        v -= 1;
        int x = (v >> 5) * 2, y = (v & 31) * 2;
        if (x >= W) x = W - 1;
        if (y >= H) y = H - 1;
        return new MapLocation(x, y);
    }

    static int age(int stamp) { // stamp stored as round%1024+1
        if (stamp <= 0) return 9999;
        return ((round % 1024) + 1 - stamp + 1024) % 1024;
    }

    static int stamp() { return (round % 1024) + 1; }

    static int packXY(MapLocation l) { return (l.x << 6) | l.y; }

    static MapLocation unpackXY(int v) { return new MapLocation((v >> 6) & 63, v & 63); }

    static int sectorOf(MapLocation l) { return (l.x * 8 / W) * 8 + (l.y * 8 / H); }

    static MapLocation sectorCenter(int s) {
        int sx = s >> 3, sy = s & 7;
        return new MapLocation(Math.min(W - 1, (sx * W + W / 2) / 8), Math.min(H - 1, (sy * H + H / 2) / 8));
    }

    /** The three places the enemy king can start at, one per map symmetry (rotation, mirror x, mirror y). */
    static MapLocation symGuess(MapLocation k, int s) {
        if (s == 0) return new MapLocation(W - 1 - k.x, H - 1 - k.y);
        if (s == 1) return new MapLocation(W - 1 - k.x, k.y);
        return new MapLocation(k.x, H - 1 - k.y);
    }

    // =====================================================================================
    // KING
    // =====================================================================================
    static boolean kInit = false;
    static MapLocation kStart;
    static int[] kMineX = new int[MAXM], kMineY = new int[MAXM];
    static int kMines = 0;
    static int[][] kWorkerId = new int[MAXM][8], kWorkerRound = new int[MAXM][8];
    static long kSect = 0;
    static int kLastHp = -1, kLastSqueakRound = -1;
    static int kMode = MODE_ECON, kWaveStart = -1000;
    static MapLocation kEk = null;
    static int kEkRound = -1000, kElim = 0;
    static int kArmy = 0, kArmyRound = -1000;
    static MapLocation kFront = null;
    static MapLocation[] kCat = new MapLocation[2];
    static int[] kCatRound = {-1000, -1000};
    static int kAlarmRound = -1000;
    static int kMinesWritten = 0;
    static int[] kGHist = new int[6];
    static boolean kAusterity = false;

    static boolean kPrimary = true;
    static MapLocation kSite = null;
    static int kSiteSince = 0, kSiteBan = 0;

    static void runKing() throws GameActionException {
        if (!kInit) { kPrimary = round <= 3; kingInit(); }
        if (!kPrimary) {
            if (age(rc.readSharedArray(A_KBEAT)) > 3) { kPrimary = true; rc.writeSharedArray(A_K2BEAT, 0); }
            else { runKing2(); return; }
        }
        nKings = age(rc.readSharedArray(A_K2BEAT)) <= 5 ? 2 : 1;
        rc.writeSharedArray(A_KX, me.x + 1);
        rc.writeSharedArray(A_KY, me.y + 1);
        rc.writeSharedArray(A_KBEAT, stamp());

        kingReadSqueaks();

        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null, enemy = null;
        int enemiesNear = 0;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
                kNoteCat(ri.getLocation(), round);
            } else if (ri.getTeam() != us) {
                enemiesNear++;
                if (enemy == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(enemy.getLocation())) enemy = ri;
                if (ri.getType().isRatKingType()) { kEk = ri.getLocation(); kEkRound = round; }
            }
        }
        boolean war = !rc.isCooperation();
        if (enemy != null && war) {
            kAlarmRound = round;
            rc.writeSharedArray(A_ALARM, stamp());
            rc.writeSharedArray(A_ALARMLOC, enc(enemy.getLocation()));
            rc.writeSharedArray(A_ALARMN, Math.min(1023, enemiesNear));
            if (enemiesNear >= kArmy || round - kArmyRound > 30) { kArmy = enemiesNear; kArmyRound = round; kFront = enemy.getLocation(); }
        }

        // ---- fight at the door ----
        if (war && enemy != null && rc.isActionReady()) {
            int c = rc.getCurrentRatCost();
            if (c <= 200 && rc.getGlobalCheese() - c > 150) {
                if (KING_FRONT) kingSpawnNear(enemy); else kingSpawn(enemy.getLocation().directionTo(me));
            }
        }
        if (war && rc.isActionReady()) {
            RobotInfo best = null;
            for (RobotInfo ri : near) {
                if (ri.getType().isCatType() || ri.getTeam() == us) continue;
                if (best == null || ri.getHealth() < best.getHealth()) {
                    if (canBiteRobot(ri)) best = ri;
                }
            }
            if (best != null) biteRobot(best, rc.getGlobalCheese() > 2000 ? 16 : 0);
        }
        if (war && enemy != null && rc.isActionReady() && rc.getNumberRatTraps() < 20 && rc.getGlobalCheese() > 200) {
            Direction toward = me.directionTo(enemy.getLocation());
            Direction[] fan = {toward, toward.rotateLeft(), toward.rotateRight(), toward.rotateLeft().rotateLeft(),
                    toward.rotateRight().rotateRight(), toward.opposite().rotateLeft(), toward.opposite().rotateRight(), toward.opposite()};
            for (Direction d : fan) {
                MapLocation t = me.translate(d.getDeltaX() * 2, d.getDeltaY() * 2);
                if (rc.canPlaceRatTrap(t)) { rc.placeRatTrap(t); break; }
            }
        }

        // ---- cats ----
        if (cat != null && STYLE != 2 && rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
        boolean hurt = kLastHp >= 0 && rc.getHealth() < kLastHp;
        kLastHp = rc.getHealth();
        if (cat != null && (me.distanceSquaredTo(cat.getLocation()) <= 25 || hurt)) kingMoveAway(cat.getLocation());

        if (rc.isActionReady() && rc.canPickUpCheese(me)) rc.pickUpCheese(me);

        // ---- decide the plan ----
        kingDecideMode(war);
        // austerity: cheese running low and not coming in -> stop optional spending (traps, extra rats)
        if (round % 10 == 0) {
            int old = kGHist[(round / 10) % 6];
            kGHist[(round / 10) % 6] = rc.getGlobalCheese();
            int net = rc.getGlobalCheese() - old;
            kAusterity = round > 100 && rc.getGlobalCheese() < 900 && net < 0;
        }

        // ---- spawn ----
        int cost = rc.getCurrentRatCost();
        int g = rc.getGlobalCheese();
        int ratsEst = (cost - 10) / 10 * 4 + 2;
        boolean want;
        if (OPENING == 2 && round < 120 && rc.getNumberCatTraps() < 10 && cost > 20) want = false;
        else if (OPENING == 1 && round < 200) want = cost <= 60 && g - cost > 300;
        else want = cost <= 80 && g - cost > reserve();
        if (!want && !kAusterity && cost <= 150 && g - cost > upkeepNeed() + 1500) want = true; // spend a big surplus
        if (kAusterity && !(war && enemy != null)) want = false;
        if (war && cost <= 120 && g - cost > 500) want = true;
        if (war && enemy != null && cost <= 200 && g - cost > 150) want = true;
        if (STYLE == 3 && cost > 40 && !(war && enemy != null)) want = false;
        if (rc.isActionReady() && want) kingSpawn(null);

        // ---- cat traps during peace: cats have to walk through them to reach us; cheap cat damage ----
        if (cat != null) kRecordTrail(cat.getLocation());
        if (rc.isActionReady() && rc.isCooperation() && rc.getNumberCatTraps() < 10 && !kAusterity && STYLE != 2
                && (g > upkeepNeed() / 2 + 300 || (cat != null && g > 200) || (OPENING == 2 && round < 120))
                && !(SAFE_TRAPS && kTrailTrap())) {
            MapLocation center = new MapLocation(W / 2, H / 2);
            Direction toward = cat != null ? me.directionTo(cat.getLocation()) : me.directionTo(center);
            if (toward == Direction.CENTER) toward = Direction.NORTH;
            Direction[] fan = {toward, toward.rotateLeft(), toward.rotateRight(), toward.rotateLeft().rotateLeft(), toward.rotateRight().rotateRight()};
            outer:
            for (int r = 3; r <= 4; r++) {
                for (Direction d : fan) {
                    MapLocation t = me.translate(d.getDeltaX() * r, d.getDeltaY() * r);
                    if (rc.canPlaceCatTrap(t) && (!SAFE_TRAPS || clearLine(me, t))) { rc.placeCatTrap(t); break outer; }
                }
            }
        }

        if (SECOND_KING) kingSite(war, ratsEst);
        kingWriteBoard(ratsEst);
        rc.setIndicatorString("mode=" + kMode + " g=" + g + " rats~" + ratsEst + " army=" + kArmy + " ek=" + kEk + " mines=" + kMines);
    }

    /** Primary king: pick a 3x3 open spot near home (even coordinates, exact on the board) for a second king. */
    static void kingSite(boolean war, int ratsEst) throws GameActionException {
        boolean k2alive = nKings >= 2;
        int g = rc.getGlobalCheese();
        boolean ok = !k2alive && round >= 150 && round <= 1150 && g >= 700 && ratsEst >= 16 && !kAusterity
                && !(war && round - kAlarmRound <= 30);
        if (!ok || (kSite != null && round - kSiteSince > 120)) {
            if (kSite != null && !k2alive && round - kSiteSince > 120) kSiteBan = round + 200;
            kSite = null;
            rc.writeSharedArray(A_SITE, 0);
            return;
        }
        if (kSite == null && round >= kSiteBan && rc.isActionReady() == rc.isActionReady()) {
            MapLocation best = null;
            int bestS = Integer.MAX_VALUE;
            MapLocation goal = kMines > 0 ? new MapLocation(kMineX[0], kMineY[0]) : new MapLocation(W / 2, H / 2);
            for (int dx = -5; dx <= 5; dx++) for (int dy = -5; dy <= 5; dy++) {
                MapLocation c = me.translate(dx, dy);
                if ((c.x & 1) != 0 || (c.y & 1) != 0) continue;
                int d2 = me.distanceSquaredTo(c);
                if (d2 < 9 || d2 > 13) continue;
                if (c.x < 1 || c.y < 1 || c.x > W - 2 || c.y > H - 2) continue;
                boolean open = true;
                for (int ex = -1; ex <= 1 && open; ex++) for (int ey = -1; ey <= 1; ey++) {
                    MapLocation t = c.translate(ex, ey);
                    if (!rc.canSenseLocation(t)) { open = false; break; }
                    MapInfo mi = rc.senseMapInfo(t);
                    if (!mi.isPassable() || mi.hasCheeseMine()) { open = false; break; }
                }
                if (!open) continue;
                int s = c.distanceSquaredTo(goal);
                for (int i = 0; i < 2; i++) if (kCat[i] != null && kCat[i].distanceSquaredTo(c) <= 36) s += 500;
                if (s < bestS) { bestS = s; best = c; }
            }
            if (best != null) { kSite = best; kSiteSince = round; }
            else kSiteBan = round + 50;
        }
        rc.writeSharedArray(A_SITE, kSite == null ? 0 : enc(kSite));
    }

    /** Second king: a delivery point that keeps itself alive; the primary king runs the board. */
    static void runKing2() throws GameActionException {
        rc.writeSharedArray(A_K2, enc(me));
        rc.writeSharedArray(A_K2BEAT, stamp());
        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null, enemy = null;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) { if (cat == null) cat = ri; kRecordTrail(ri.getLocation()); }
            else if (ri.getTeam() != us && enemy == null) enemy = ri;
        }
        boolean war = !rc.isCooperation();
        if (war && enemy != null && rc.isActionReady() && canBiteRobot(enemy)) biteRobot(enemy, 0);
        if (cat != null && rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
        if (cat != null && me.distanceSquaredTo(cat.getLocation()) <= 25) kingMoveAway(cat.getLocation());
        if (rc.isActionReady() && rc.canPickUpCheese(me)) rc.pickUpCheese(me);
        int cost = rc.getCurrentRatCost();
        int g = rc.getGlobalCheese();
        nKings = 2;
        if (rc.isActionReady() && ((cost <= 60 && g - cost > reserve() * 2 + 300) || (war && enemy != null && g - cost > 300)))
            kingSpawn(enemy != null ? me.directionTo(enemy.getLocation()) : null);
        if (rc.isActionReady() && !war && rc.getNumberCatTraps() < 10 && g > upkeepNeed() / 2 + 300) kTrailTrap();
    }

    static void kingInit() throws GameActionException {
        kInit = true;
        kStart = me;
        // mines the king can see from home go on the board right away
        for (MapInfo mi : rc.senseNearbyMapInfos()) if (mi.hasCheeseMine()) kAddMine(mi.getMapLocation());
        // our own sector is explored
        kSect |= 1L << sectorOf(me);
    }

    static int nKings = 1;
    static int upkeepNeed() { return 2 * nKings * Math.max(0, 2000 - round); }

    static int reserve() { return 2 * Math.min(300, Math.max(0, 2000 - round)) + 100; }

    /** Spawn a rat facing the enemy, on a free tile next to it (behind it if we can). */
    static void kingSpawnNear(RobotInfo enemy) throws GameActionException {
        MapLocation el = enemy.getLocation();
        Direction d = me.directionTo(el);
        if (d != Direction.CENTER && rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        MapLocation best = null;
        int bestS = Integer.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
            MapLocation l = me.translate(dx, dy);
            if (!rc.canBuildRat(l)) continue;
            int s = l.distanceSquaredTo(el) * 4 + (ratSees(enemy, l) ? 3 : 0);
            if (s < bestS) { bestS = s; best = l; }
        }
        if (best != null) rc.buildRat(best); else kingSpawn(d);
    }

    static void kingSpawn(Direction pref) throws GameActionException {
        if (pref == null || pref == Direction.CENTER) pref = DIRS[rand(8)];
        Direction d = pref;
        for (int i = 0; i < 8; i++) {
            MapLocation loc = me.add(d).add(d);
            if (rc.canBuildRat(loc)) { rc.buildRat(loc); return; }
            loc = me.add(d);
            if (rc.canBuildRat(loc)) { rc.buildRat(loc); return; }
            d = (i % 2 == 0) ? pref.rotateLeft() : pref.rotateRight();
            if (i >= 2) d = DIRS[(i * 3 + rand(8)) % 8];
        }
    }

    static void kingMoveAway(MapLocation threat) throws GameActionException {
        if (!rc.isMovementReady()) return;
        Direction best = null;
        int bestD = me.distanceSquaredTo(threat);
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            int dd = me.add(d).distanceSquaredTo(threat);
            if (dd > bestD) { bestD = dd; best = d; }
        }
        if (best != null) rc.move(best);
    }

    static void kAddMine(MapLocation m) {
        for (int i = 0; i < kMines; i++) if (Math.abs(kMineX[i] - m.x) <= 1 && Math.abs(kMineY[i] - m.y) <= 1) return;
        if (kMines >= MAXM) return;
        kMineX[kMines] = m.x;
        kMineY[kMines] = m.y;
        kMines++;
    }

    static MapLocation[] kTrail = new MapLocation[24];
    static int kTrailN = 0, kTrailHead = 0;
    static void kRecordTrail(MapLocation c) {
        for (int i = 0; i < kTrailN; i++) if (kTrail[i].equals(c)) return;
        kTrail[kTrailHead] = c;
        kTrailHead = (kTrailHead + 1) % kTrail.length;
        if (kTrailN < kTrail.length) kTrailN++;
    }
    /** King: put a cat trap on a tile a cat has actually stood on (the cat's 2x2 footprint). */
    static boolean kTrailTrap() throws GameActionException {
        for (int i = 0; i < kTrailN; i++) {
            MapLocation c = kTrail[i];
            for (int dx = 0; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) {
                MapLocation t = c.translate(dx, dy);
                if (rc.canPlaceCatTrap(t)) { rc.placeCatTrap(t); return true; }
            }
        }
        return false;
    }
    /** True if every tile on the straight walk from a to b (exclusive) is passable as far as we can sense. */
    static boolean clearLine(MapLocation a, MapLocation b) throws GameActionException {
        MapLocation p = a;
        for (int k = 0; k < 8 && !p.equals(b); k++) {
            p = p.add(p.directionTo(b));
            if (p.equals(b)) break;
            if (rc.canSenseLocation(p) && !rc.senseMapInfo(p).isPassable()) return false;
        }
        return true;
    }

    static void kNoteCat(MapLocation c, int r) {
        // keep the two freshest sightings, merging ones that are close (same cat)
        for (int i = 0; i < 2; i++) {
            if (kCat[i] != null && kCat[i].distanceSquaredTo(c) <= 25) {
                if (r >= kCatRound[i]) { kCat[i] = c; kCatRound[i] = r; }
                return;
            }
        }
        int slot = kCatRound[0] <= kCatRound[1] ? 0 : 1;
        if (r >= kCatRound[slot]) { kCat[slot] = c; kCatRound[slot] = r; }
    }

    static void kingReadSqueaks() throws GameActionException {
        Message[] msgs = rc.readSqueaks(-1);
        for (Message m : msgs) {
            if (m.getRound() <= kLastSqueakRound) continue;
            int b = m.getBytes();
            int t = (b >>> 28) & 15;
            switch (t) {
                case T_MINE: kAddMine(unpackXY(b & 0xFFF)); break;
                case T_ASSIGN: {
                    int j = b & 31, id = m.getSenderID();
                    for (int i = 0; i < kMines; i++)
                        for (int k = 0; k < 8; k++) if (kWorkerId[i][k] == id) kWorkerId[i][k] = 0;
                    if (j < kMines) {
                        int slot = 0, oldest = Integer.MAX_VALUE;
                        for (int k = 0; k < 8; k++) {
                            int rr = kWorkerId[j][k] == 0 ? -100000 : kWorkerRound[j][k];
                            if (rr < oldest) { oldest = rr; slot = k; }
                        }
                        kWorkerId[j][slot] = id;
                        kWorkerRound[j][slot] = round;
                    }
                    break;
                }
                case T_CAT: {
                    int r = roundFrom8((b >> 12) & 255);
                    kNoteCat(unpackXY(b & 0xFFF), r);
                    break;
                }
                case T_EKING: {
                    int r = roundFrom8((b >> 12) & 255);
                    if (r >= kEkRound) { kEk = unpackXY(b & 0xFFF); kEkRound = r; }
                    break;
                }
                case T_ENEMY: {
                    int r = roundFrom8((b >> 18) & 255);
                    int cnt = (b >> 12) & 63;
                    MapLocation l = unpackXY(b & 0xFFF);
                    if (cnt >= kArmy || round - kArmyRound > 30) { kArmy = cnt; kArmyRound = r; kFront = l; }
                    if (l.distanceSquaredTo(me) <= 100 && round - r <= 5) {
                        kAlarmRound = r;
                        rc.writeSharedArray(A_ALARM, (r % 1024) + 1);
                        rc.writeSharedArray(A_ALARMLOC, enc(l));
                        rc.writeSharedArray(A_ALARMN, cnt);
                    }
                    break;
                }
                case T_ELIM: kElim |= b & 7; break;
                case T_SECT: {
                    kSect |= 1L << (b & 63);
                    kSect |= 1L << ((b >> 6) & 63);
                    kSect |= 1L << ((b >> 12) & 63);
                    break;
                }
                default: break;
            }
        }
        kLastSqueakRound = round - 1;
    }

    static int roundFrom8(int r8) {
        int r = round - ((round - r8) & 255);
        return r;
    }

    static void kingDecideMode(boolean war) {
        int cost = rc.getCurrentRatCost();
        int ours = (cost - 10) / 10 * 4 + 2;
        boolean ekKnown = kEk != null && round - kEkRound < 300;
        boolean alarm = round - kAlarmRound <= 10;
        int army = round - kArmyRound <= 40 ? kArmy : 0;
        int prev = kMode;
        if (war) {
            if (ekKnown && army <= 3 && !alarm) kMode = MODE_FINISH;
            else if (ekKnown && ours >= Math.max(16, army * 2 + 6) && !alarm) kMode = MODE_ATTACK;
            else if (alarm) kMode = MODE_DEFEND;
            else kMode = MODE_ECON;
        } else {
            MapLocation ekG = ekKnown ? kEk : new MapLocation(W - 1 - me.x, H - 1 - me.y);
            if (FIRST_STRIKE && ekKnown && round >= 300 && ours >= 20 && rc.getGlobalCheese() > 1200) kMode = MODE_STRIKE;
            else if (STYLE == 1 && round >= 120 && ours >= 10) { kMode = MODE_STRIKE; if (!ekKnown) kEk = ekG; }
            else if (STYLE == 4 && round >= 1000) { kMode = MODE_STRIKE; if (!ekKnown) kEk = ekG; }
            else kMode = MODE_ECON;
        }
        if ((kMode == MODE_ATTACK || kMode == MODE_STRIKE) && (prev != kMode || round - kWaveStart > 70)) kWaveStart = round;
    }

    static void kingWriteBoard(int ratsEst) throws GameActionException {
        boolean war = !rc.isCooperation();
        rc.writeSharedArray(A_MODE, kMode | (war ? 8 : 0) | (OPENING << 4) | (kAusterity ? 64 : 0));
        for (int i = 0; i < 2; i++) {
            if (kCat[i] != null) {
                rc.writeSharedArray(A_CAT0 + 2 * i, enc(kCat[i]));
                rc.writeSharedArray(A_CAT0R + 2 * i, (kCatRound[i] % 1024) + 1);
            }
        }
        if (kEk != null) {
            rc.writeSharedArray(A_EK, enc(kEk));
            rc.writeSharedArray(A_EKR, (kEkRound % 1024) + 1);
        }
        rc.writeSharedArray(A_EKELIM, kElim);
        if (kMode == MODE_ATTACK || kMode == MODE_STRIKE || kMode == MODE_FINISH) {
            MapLocation tgt = kEk;
            rc.writeSharedArray(A_TARGET, enc(tgt));
            // rally a third of the way from home to the target
            MapLocation rally = new MapLocation((2 * me.x + tgt.x) / 3, (2 * me.y + tgt.y) / 3);
            rc.writeSharedArray(A_RALLY, enc(rally));
            rc.writeSharedArray(A_WAVE, (kWaveStart % 1024) + 1);
        }
        int armyAgeOk = round - kArmyRound <= 40 ? kArmy : 0;
        rc.writeSharedArray(A_EARMY, Math.min(1023, armyAgeOk));
        rc.writeSharedArray(A_EARMYR, (kArmyRound % 1024 + 1024) % 1024 + 1);
        if (kFront != null) rc.writeSharedArray(A_EFRONT, enc(kFront));
        rc.writeSharedArray(A_OURRATS, Math.min(1023, ratsEst));

        // mines + per-mine worker counts and risk
        rc.writeSharedArray(A_NMINES, kMines);
        for (int i = 0; i < kMines; i++) {
            MapLocation m = new MapLocation(kMineX[i], kMineY[i]);
            if (i >= kMinesWritten) rc.writeSharedArray(A_MINES + i, enc(m));
            int cnt = 0;
            for (int k = 0; k < 8; k++) if (kWorkerId[i][k] != 0 && round - kWorkerRound[i][k] <= 200) cnt++;
            int risk = 0;
            for (int c = 0; c < 2; c++) if (kCat[c] != null && round - kCatRound[c] <= 40 && kCat[c].distanceSquaredTo(m) <= 49) risk = 1;
            if (war && kFront != null && round - kArmyRound <= 30 && kFront.distanceSquaredTo(m) <= 64) risk = 2;
            rc.writeSharedArray(A_MINFO + i, Math.min(15, cnt) | (risk << 4));
        }
        kMinesWritten = kMines;
        for (int i = 0; i < 7; i++) {
            int v = (int) ((kSect >>> (i * 10)) & 1023);
            rc.writeSharedArray(A_SECT + i, v);
        }
    }

    static boolean canBiteRobot(RobotInfo ri) throws GameActionException {
        MapLocation l = ri.getLocation();
        if (!ri.getType().isRatKingType() && !ri.getType().isCatType()) return rc.canAttack(l);
        for (int dx = -1; dx <= 1; dx++)
            for (int dy = -1; dy <= 1; dy++) {
                MapLocation t = l.translate(dx, dy);
                if (rc.canAttack(t) && holds(t, ri.getID())) return true;
            }
        return false;
    }

    /** True if the tile is part of robot id (big robots cover several tiles). Never bite a tile we are unsure of:
     *  biting an enemy rat by accident during peace starts the war. */
    static boolean holds(MapLocation t, int id) throws GameActionException {
        if (!rc.canSenseRobotAtLocation(t)) return false;
        RobotInfo r = rc.senseRobotAtLocation(t);
        return r != null && r.getID() == id;
    }

    static boolean biteRobot(RobotInfo ri, int extra) throws GameActionException {
        MapLocation l = ri.getLocation();
        if (ri.getType().isRatKingType() || ri.getType().isCatType()) {
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++) {
                    MapLocation t = l.translate(dx, dy);
                    if (!rc.canAttack(t) || !holds(t, ri.getID())) continue;
                    if (extra > 0 && rc.canAttack(t, extra)) { rc.attack(t, extra); return true; }
                    rc.attack(t);
                    return true;
                }
            return false;
        }
        if (extra > 0 && rc.canAttack(l, extra)) { rc.attack(l, extra); return true; }
        if (rc.canAttack(l)) { rc.attack(l); return true; }
        return false;
    }

    // =====================================================================================
    // BABY RAT
    // =====================================================================================
    static final byte UNK = 0, FREE = 1, WALL = 2, DIRT = 3;
    static byte[] known;      // per tile, index (x<<6)|y
    static boolean[] dead;    // dead-end tiles
    static int[] hHome, hTgt; // LRTA* learned costs: (stamp << 16) | value
    static int stHome = 1, stTgt = 1;
    static MapLocation hHomeLoc = null, hTgtLoc = null;
    static boolean rInit = false;
    static int bornRound;
    static boolean explorer, scout;

    static MapLocation king;            // our king (exact)
    static MapLocation king2, site;     // second king (coarse), second-king build site (exact)
    static int mode;
    static boolean war, austerity;
    static MapLocation[] mines = new MapLocation[24];
    static boolean[] mineOnBoard = new boolean[24];
    static int nMines = 0;
    static int myMine = -1, myMineSince = 0, idleAtMine = 0;
    static boolean assignPending = false;
    static long mySect = 0, boardSect = 0, reportedSect = 0;
    static MapLocation exploreTgt = null;
    static int exploreSince = 0;
    // gossip facts
    static MapLocation[] catLoc = new MapLocation[2];
    static int[] catRound = {-1000, -1000};
    static MapLocation ekLoc = null;
    static int ekRound = -1000, ekBoardRound = -1000;
    static MapLocation enLoc = null;
    static int enCnt = 0, enRound = -1000;
    static int elimMask = 0, boardElim = 0;
    static int lastSqueakRead = -1;
    static int lastHp = 100;
    static int blockedWait = 0;
    static MapLocation lastPos = null;
    static int stuck = 0;
    static int holdSince = -1;
    static int tripStart = 0, tgtTripStart = 0;
    static MapLocation tripFrom = null, tgtTripFrom = null;
    static long[] pass;            // per row y: bit x set unless (x,y) is a known wall
    static long rowMask;
    static long[][] layers = new long[400][];
    static int nLayers = 0;
    static MapLocation bfsTgt = null;
    static boolean bfsStuck = false; // the BFS stopped growing without reaching us
    static MapLocation[] trail = new MapLocation[24];
    static int trailN = 0, trailHead = 0;

    static int idx(MapLocation l) { return (l.x << 6) | l.y; }

    static void ratInit() throws GameActionException {
        rInit = true;
        known = new byte[W << 6];
        dead = new boolean[W << 6];
        hHome = new int[W << 6];
        hTgt = new int[W << 6];
        pass = new long[H];
        long full = W >= 64 ? -1L : (1L << W) - 1;
        for (int y = 0; y < H; y++) pass[y] = full;
        rowMask = full;
        bornRound = round;
        explorer = (round < 30 && myId % 3 == 0) || (round < 500 && myId % 8 == 0);
        scout = SCOUTS && myId % 16 == 5 && STYLE != 3;
        if (STYLE == 3) explorer = explorer && round < 30;
    }

    static void runRat() throws GameActionException {
        if (!rInit) ratInit();
        if (rc.isBeingCarried() || rc.isBeingThrown()) return;
        if (RATNAP && rc.getCarrying() != null) { handleCarry(); return; }
        if (lastPos != null && lastPos.equals(me)) stuck++; else stuck = 0;
        lastPos = me;

        readBoard();

        // ---------- sense ----------
        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null;
        int allies = 0, foes = 0;
        RobotInfo foeKing = null;
        MapLocation foeSum = null;
        int fx = 0, fy = 0;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
                noteCat(ri.getLocation(), round);
                recordTrail(ri.getLocation());
            } else if (ri.getTeam() == us) {
                allies++;
            } else {
                if (ri.getType().isRatKingType()) {
                    foeKing = ri;
                    if (round >= ekRound) { ekLoc = ri.getLocation(); ekRound = round; }
                } else {
                    foes++;
                    fx += ri.getLocation().x;
                    fy += ri.getLocation().y;
                }
            }
        }
        if (foes > 0 && war) {
            MapLocation c = new MapLocation(fx / foes, fy / foes);
            if (round > enRound || foes > enCnt) { enLoc = c; enCnt = foes; enRound = round; }
        }
        senseTiles();
        readSqueaks();
        checkSymGuesses(foeKing);

        int hp = rc.getHealth();
        boolean hurt = hp < lastHp;
        lastHp = hp;

        // ---------- war micro ----------
        if (war && (foes > 0 || foeKing != null)) {
            if (NEW_FIGHT ? fight2(near, allies, foes) : fight(near, allies, foes)) { gossip(cat); return; }
        }
        if (mode == MODE_STRIKE && foeKing != null && me.distanceSquaredTo(foeKing.getLocation()) <= 20 && isAttacker()) {
            // first strike: enough of us around the enemy king -> start biting
            if (allies >= 5 || round - waveStart() > 40) {
                if (rc.isActionReady() && canBiteRobot(foeKing)) biteRobot(foeKing, 0);
                if (!me.isAdjacentTo(foeKing.getLocation())) navTo(foeKing.getLocation(), false);
                gossip(cat);
                return;
            }
        }

        // ---------- second king builders ----------
        if (SECOND_KING && site != null && isBuilder() && hp > 30 && !(war && foes > 0)) {
            if (rc.isActionReady() && rc.getGlobalCheese() >= 50 && me.distanceSquaredTo(site) <= 2 && rc.canBecomeRatKing()) {
                rc.becomeRatKing();
                return;
            }
            if (me.distanceSquaredTo(site) > 2) navTo(site, false);
            else if (!me.equals(site) && rc.canMove(me.directionTo(site))) step(me.directionTo(site));
            me = rc.getLocation();
            if (rc.isActionReady() && rc.getGlobalCheese() >= 50 && me.distanceSquaredTo(site) <= 2 && rc.canBecomeRatKing()) {
                rc.becomeRatKing();
                return;
            }
            gossip(cat);
            return;
        }
        if (TURN_ON_HURT && hurt && cat == null && foes == 0 && foeKing == null && rc.canTurn()) {
            rc.turn(rc.getDirection().opposite());
        }

        // ---------- cat hunters ----------
        if ((isHunter() || (round < huntIdle && STYLE != 2)) && hp > 30 && rc.getRawCheese() < 40) {
            if (hunt(cat)) { gossip(null); return; }
        }

        // ---------- cats ----------
        if (cat != null) {
            MapLocation cl = cat.getLocation();
            int dc = me.distanceSquaredTo(cl);
            boolean kingAlarm = king != null && cl.distanceSquaredTo(king) <= 36;
            if (kingAlarm && hp > 40 && dc <= 100 && STYLE != 2) {
                // a cat is clawing the king: go bite it
                if (rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
                if (!me.isAdjacentTo(cl)) navTo(cl, false);
                if (rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
                gossip(null);
                return;
            }
            if (dc <= 25) {
                tryCatTrap(cat);
                if (dc <= 18) { moveAway(cl); gossip(null); return; }
            }
        }

        // ---------- cheese in hand / around ----------
        int raw = rc.getRawCheese();
        if (king != null && raw > 0 && rc.isActionReady() && rc.canTransferCheese(king, raw)) {
            rc.transferCheese(king, raw);
            raw = 0;
            pickMine(); // re-dispatch every time we are home
        }
        if (raw > 0 && rc.isActionReady() && deliverAnyKing(near)) raw = 0;
        MapLocation bestCheese = null;
        int bestCD = Integer.MAX_VALUE;
        MapInfo[] infos = lastInfos;
        for (MapInfo mi : infos) {
            int amt = mi.getCheeseAmount();
            if (amt <= 0) continue;
            MapLocation l = mi.getMapLocation();
            int d = me.distanceSquaredTo(l);
            if (d <= 2 && rc.isActionReady() && rc.canPickUpCheese(l)) {
                rc.pickUpCheese(l);
                raw = rc.getRawCheese();
                continue;
            }
            if (catDanger(l)) continue;
            if (d < bestCD) { bestCD = d; bestCheese = l; }
        }
        if (round == bornRound || (myMine < 0 && king != null && me.distanceSquaredTo(king) <= 16)) pickMine();

        // ---------- choose where to go ----------
        MapLocation target = null;
        boolean homeNav = false;
        int cap = carryCap();
        MapLocation alarmLoc = dec(rc.readSharedArray(A_ALARMLOC));
        boolean alarm = war && age(rc.readSharedArray(A_ALARM)) <= 8 && alarmLoc != null;

        int alarmR = rc.readSharedArray(A_ALARMN) >= 3 ? 1600 : 400; // a real raid on the king calls everybody
        if (alarm && king != null && me.distanceSquaredTo(king) <= alarmR && hp > 30 && !(isAttacker() && mode == MODE_FINISH)) {
            target = alarmLoc; // home is under attack
            if (raw > 0 && king != null && me.distanceSquaredTo(king) <= 25) { target = king; homeNav = true; }
        } else if ((mode == MODE_ATTACK || mode == MODE_FINISH || mode == MODE_STRIKE) && isAttacker() && hp > 30) {
            target = attackTarget();
        } else if (war && ekUnknown() && isScout()) {
            target = scoutTarget();
        }
        if (target == null) {
            if (raw >= cap || (raw > 0 && hp <= 30)) {
                target = king; homeNav = true;
                if (king2 != null && king != null && me.distanceSquaredTo(king2) < me.distanceSquaredTo(king)) { target = king2; homeNav = false; }
            } else if (bestCheese != null) {
                target = bestCheese;
            } else if (raw > 0 && (idleAtMine > 12 || (myMine < 0 && raw >= 10))) {
                target = king; homeNav = true;
            } else if ((explorer && round - bornRound < 150 || scout) && (mySect | boardSect) != -1L) {
                target = exploreTarget();
            } else {
                if (myMine < 0 || myMine >= nMines) pickMineLocal();
                if (myMine >= 0 && myMine < nMines) {
                    MapLocation m = mines[myMine];
                    if (me.distanceSquaredTo(m) <= 8) {
                        idleAtMine++;
                        if (MINE_SPREAD && raw == 0 && idleAtMine > 8) {
                            // another rat already waits here with a lower id: this mine has enough hands
                            boolean extra = false;
                            for (RobotInfo ri : near) {
                                if (ri.getTeam() != us || ri.getType().isRatKingType() || ri.getType().isCatType()) continue;
                                if (ri.getID() < myId && ri.getLocation().distanceSquaredTo(m) <= 8) { extra = true; break; }
                            }
                            if (extra) {
                                avoidLoc = m; avoidUntil = round + 100;
                                abandonMine();
                                pickMineLocal();
                                if (myMine < 0) huntIdle = round + 60;
                                target = myMine >= 0 ? mines[myMine] : exploreTarget();
                            }
                        }
                        if (target != null) { /* leaving */ }
                        else
                        // look around for fresh cheese; a mine that stays dry gets abandoned
                        if (idleAtMine > 60 && raw == 0) { abandonMine(); target = exploreTarget(); }
                        else { scan(); gossip(cat); return; }
                    } else {
                        idleAtMine = 0;
                        target = m;
                    }
                } else {
                    target = exploreTarget();
                }
            }
        }
        if (target == null) target = king;
        if (target != null) {
            if (king != null && target.equals(king)) homeNav = true;
            navTo(target, homeNav);
            rc.setIndicatorLine(me, target, homeNav ? 255 : 0, 200, 0);
        }
        // after moving, maybe pick up cheese we just reached
        if (rc.isActionReady()) {
            for (Direction d : DIRS) {
                MapLocation l = rc.getLocation().add(d);
                if (rc.canPickUpCheese(l)) { rc.pickUpCheese(l); break; }
            }
        }
        if (king != null && rc.getRawCheese() > 0 && rc.isActionReady() && rc.canTransferCheese(king, rc.getRawCheese())) {
            rc.transferCheese(king, rc.getRawCheese());
            pickMine();
        }
        if (rc.getRawCheese() > 0 && rc.isActionReady()) deliverAnyKing(rc.senseNearbyRobots(9, us));
        gossip(cat);
        if (DBG && (round % 100 == 0)) System.out.println("RAT " + myId + " r=" + round + " at=" + rc.getLocation() + " tgt=" + target + " home=" + homeNav + " mine=" + (myMine >= 0 ? mines[myMine] : null) + " raw=" + rc.getRawCheese() + " exp=" + explorer + " stuck=" + stuck + " idle=" + idleAtMine + " nM=" + nMines);
        rc.setIndicatorString("m=" + mode + " mine=" + myMine + " raw=" + rc.getRawCheese() + " exp=" + explorer + " st=" + stuck);
    }

    static int carryCap() {
        if (king == null) return 40;
        int d = cheb(me, king);
        int c = 15 + d;
        if (c < 20) c = 20;
        if (c > 60) c = 60;
        return c;
    }

    /** No mine yet and not next to the king: choose among the mines we know, preferring close-to-home ones
     *  with few workers (worker counts from the board when the mine is on it). */
    static void pickMineLocal() throws GameActionException {
        if (king == null || nMines == 0) return;
        int best = -1, bestScore = Integer.MAX_VALUE;
        for (int i = 0; i < nMines; i++) {
            MapLocation m = mines[i];
            int cnt = 0, risk = 0;
            int bi = mineOnBoard[i] ? boardIndex(m) : -1;
            if (bi >= 0) { int info = rc.readSharedArray(A_MINFO + bi); cnt = info & 15; risk = (info >> 4) & 3; }
            if (risk >= 2) continue;
            if (MINE_SPREAD && avoidLoc != null && round < avoidUntil && avoidLoc.distanceSquaredTo(m) <= 2) continue;
            int d = cheb(king, m);
            int capSlots = 1 + d / 10;
            if (capSlots > 4) capSlots = 4;
            int score = d + cheb(me, m) / 2 + 25 * cnt / capSlots + (cnt >= capSlots ? 200 : 0) + risk * 40;
            if (score < bestScore) { bestScore = score; best = i; }
        }
        if (best >= 0) { myMine = best; myMineSince = round; idleAtMine = 0; assignPending = true; }
    }

    static boolean isAttacker() {
        int share = mode == MODE_FINISH ? 9 : (mode == MODE_ATTACK || mode == MODE_STRIKE) ? 6 : 0;
        return (myId % 10) < share;
    }

    static boolean isScout() { return (myId % 10) >= 7; }

    static boolean isBuilder() { int k = myId % 10; return k <= 2; }

    static boolean deliverAnyKing(RobotInfo[] near) throws GameActionException {
        int raw = rc.getRawCheese();
        for (RobotInfo ri : near) {
            if (ri.getTeam() != us || !ri.getType().isRatKingType()) continue;
            if (rc.canTransferCheese(ri.getLocation(), raw)) { rc.transferCheese(ri.getLocation(), raw); return true; }
        }
        return false;
    }

    static boolean isHunter() {
        int k = myId % 10;
        return STYLE != 2 && k >= 3 && k < 3 + HUNT_SHARE && (mode == MODE_ECON || !war);
    }

    static void recordTrail(MapLocation c) {
        for (int i = 0; i < trailN; i++) if (trail[i].equals(c)) return;
        trail[trailHead] = c;
        trailHead = (trailHead + 1) % trail.length;
        if (trailN < trail.length) trailN++;
    }

    /** True if location l is inside the cat's 180 degree field of view (in front of it). */
    static MapLocation avoidLoc = null;
    static int avoidUntil = 0, huntIdle = 0, huntWait = 0;

    static boolean isHunterId(int id) {
        int k = id % 10;
        return k >= 3 && k < 3 + HUNT_SHARE;
    }

    /** Pick a step around the cat: stay out of its front half within scratch/pounce range, head for 'goal'. */
    static void catMicro(RobotInfo cat, MapLocation goal) throws GameActionException {
        if (!rc.isMovementReady()) return;
        MapLocation cl = cat.getLocation();
        Direction best = null;
        int bestS = Integer.MAX_VALUE;
        for (int i = -1; i < 8; i++) {
            Direction d = i < 0 ? Direction.CENTER : DIRS[i];
            if (i >= 0 && !rc.canMove(d)) continue;
            MapLocation t = me.add(d);
            int dc = t.distanceSquaredTo(cl);
            boolean seen = catSees(cat, t);
            int s = t.distanceSquaredTo(goal) * 2;
            if (seen && dc <= 17) s += 200;
            if (seen && dc <= 13) s += 200;
            if (dc <= 1) s += 50; // don't stand on its footprint / walking line
            if (s < bestS) { bestS = s; best = d; }
        }
        if (best != null && best != Direction.CENTER) step(best);
    }

    static boolean catSees(RobotInfo cat, MapLocation l) {
        MapLocation c = cat.getLocation();
        Direction d = cat.getDirection();
        int vx = l.x - c.x, vy = l.y - c.y;
        return vx * d.getDeltaX() + vy * d.getDeltaY() >= 0;
    }

    /**
     * Cat hunting. Cats only see the half-plane in front of them and ignore rats while patrolling, and they walk
     * the same patrol loop again and again. So: stay behind the cat, bite it from behind, and leave cat traps on
     * tiles it has walked over (it will come back over them). Cat damage is half the score during peace.
     */
    static boolean hunt(RobotInfo cat) throws GameActionException {
        if (cat == null) {
            // go to the freshest cat sighting we know
            MapLocation best = null;
            int bestR = -1000;
            for (int i = 0; i < 2; i++) if (catLoc[i] != null && catRound[i] > bestR) { bestR = catRound[i]; best = catLoc[i]; }
            if (best == null || round - bestR > 60) best = new MapLocation(W / 2, H / 2);
            if (me.distanceSquaredTo(best) <= 4) return false;
            // lay traps on old trail tiles while walking
            trailTrap();
            navTo(best, false);
            return true;
        }
        MapLocation cl = cat.getLocation();
        recordTrail(cl);
        int dc = me.distanceSquaredTo(cl);
        boolean seen = catSees(cat, me);
        if (SQUAD) {
            int squad = 1;
            for (RobotInfo ri : rc.senseNearbyRobots(cl, 36, us)) {
                if (!ri.getType().isRatKingType() && isHunterId(ri.getID())) squad++;
            }
            Direction cd = cat.getDirection();
            boolean go = squad >= 3 || huntWait > 40;
            if (!go) huntWait++; else if (squad >= 3) huntWait = 0;
            MapLocation goal = go ? cl.translate(-cd.getDeltaX(), -cd.getDeltaY())
                                  : cl.translate(-cd.getDeltaX() * 4, -cd.getDeltaY() * 4);
            if (rc.isActionReady() && !seen && canBiteRobot(cat)) biteRobot(cat, catExtra());
            trailTrap();
            if (dc > 64) navTo(goal, false); else catMicro(cat, goal);
            if (rc.isActionReady() && canBiteRobot(cat) && (go || !catSees(cat, rc.getLocation()))) biteRobot(cat, catExtra());
            return true;
        }
        if (seen && dc <= 20) {
            // in front of the cat and close: get out of its sight, sideways/back
            Direction cd = cat.getDirection();
            moveAway(cl.add(cd.opposite()));
            trailTrap();
            return true;
        }
        // behind the cat: bite if adjacent, otherwise close in from behind
        if (rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, catExtra());
        trailTrap();
        Direction cd = cat.getDirection();
        MapLocation behind = cl.translate(-cd.getDeltaX() * 2, -cd.getDeltaY() * 2);
        if (!seen && dc <= 2) {
            if (rc.getDirection() != me.directionTo(cl) && rc.canTurn(me.directionTo(cl))) rc.turn(me.directionTo(cl));
        } else {
            navTo(seen ? behind : cl, false);
        }
        if (rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, catExtra());
        return true;
    }

    /** Cheese we keep untouched by optional spending (traps): enough to feed the king to the end, capped. */
    static int spendFloor() {
        return 350; // r3 kept "enough to feed the king to the end" here and lost 41/48 to r2 on cat damage
    }

    /** Extra cheese per cat bite (+ceil(sqrt) damage) only out of a large surplus. */
    static int catExtra() {
        if (austerity || !rc.isCooperation()) return 0;
        return rc.getGlobalCheese() > upkeepNeed() + 3000 ? 9 : 0;
    }

    /** Drop a cat trap on an adjacent tile the cat walked over (peace time, cheese to spare). */
    static void trailTrap() throws GameActionException {
        if (!rc.isActionReady() || !rc.isCooperation() || rc.getNumberCatTraps() >= 10 || austerity || STYLE == 2) return;
        if (rc.getGlobalCheese() < spendFloor()) return;
        MapLocation here = rc.getLocation();
        for (int i = 0; i < trailN; i++) {
            MapLocation t = trail[i];
            if (here.distanceSquaredTo(t) <= 2 && rc.canPlaceCatTrap(t)) { rc.placeCatTrap(t); return; }
            MapLocation t2 = t.translate(1, 1);
            if (here.distanceSquaredTo(t2) <= 2 && rc.canPlaceCatTrap(t2)) { rc.placeCatTrap(t2); return; }
        }
    }

    static boolean ekUnknown() { return ekLoc == null || round - ekRound > 300; }

    static int waveStart() throws GameActionException {
        int v = rc.readSharedArray(A_WAVE);
        return round - age(v);
    }

    static MapLocation attackTarget() throws GameActionException {
        MapLocation tgt = ekLoc != null ? ekLoc : dec(rc.readSharedArray(A_TARGET));
        if (tgt == null) return null;
        if (mode == MODE_FINISH) return tgt;
        // wave: first 25 rounds gather at the rally point, then everybody pushes together
        MapLocation rally = dec(rc.readSharedArray(A_RALLY));
        int since = round - waveStart();
        if (rally != null && since < 25 && me.distanceSquaredTo(tgt) > rally.distanceSquaredTo(tgt)) {
            if (me.distanceSquaredTo(rally) <= 8) { scan(); return me; }
            return rally;
        }
        return tgt;
    }

    static MapLocation scoutTarget() throws GameActionException {
        if (king == null) return null;
        for (int s = 0; s < 3; s++) {
            if (((elimMask | boardElim) & (1 << s)) != 0) continue;
            return symGuess(king, s);
        }
        return null;
    }

    static void checkSymGuesses(RobotInfo foeKing) {
        if (king == null) return;
        for (int s = 0; s < 3; s++) {
            if ((elimMask & (1 << s)) != 0) continue;
            MapLocation g = symGuess(king, s);
            if (me.distanceSquaredTo(g) <= 8 && rc.canSenseLocation(g)) {
                if (foeKing == null || foeKing.getLocation().distanceSquaredTo(g) > 25) elimMask |= 1 << s;
            }
        }
    }

    static boolean catDanger(MapLocation l) {
        for (int i = 0; i < 2; i++)
            if (catLoc[i] != null && round - catRound[i] <= 3 && catLoc[i].distanceSquaredTo(l) <= 13) return true;
        return false;
    }

    static void noteCat(MapLocation c, int r) {
        for (int i = 0; i < 2; i++) {
            if (catLoc[i] != null && catLoc[i].distanceSquaredTo(c) <= 25) {
                if (r >= catRound[i]) { catLoc[i] = c; catRound[i] = r; }
                return;
            }
        }
        int slot = catRound[0] <= catRound[1] ? 0 : 1;
        if (r >= catRound[slot]) { catLoc[slot] = c; catRound[slot] = r; }
    }

    // ---------------- board & gossip ----------------

    static void readBoard() throws GameActionException {
        int kx = rc.readSharedArray(A_KX), ky = rc.readSharedArray(A_KY);
        if (kx > 0) {
            MapLocation k = new MapLocation(kx - 1, ky - 1);
            king = k;
        }
        king2 = age(rc.readSharedArray(A_K2BEAT)) <= 5 ? dec(rc.readSharedArray(A_K2)) : null;
        site = dec(rc.readSharedArray(A_SITE));
        int mv = rc.readSharedArray(A_MODE);
        mode = mv & 7;
        austerity = (mv & 64) != 0;
        war = !rc.isCooperation();
        int nm = rc.readSharedArray(A_NMINES);
        for (int i = 0; i < nm; i++) {
            MapLocation m = dec(rc.readSharedArray(A_MINES + i));
            if (m != null) addMine(m, true);
        }
        if (round % 5 == 0 || boardSect == 0) {
            long s = 0;
            for (int i = 0; i < 7; i++) s |= ((long) rc.readSharedArray(A_SECT + i)) << (i * 10);
            boardSect = s;
        }
        int ekv = rc.readSharedArray(A_EK);
        if (ekv > 0) {
            int r = round - age(rc.readSharedArray(A_EKR));
            ekBoardRound = r;
            if (r > ekRound) { ekLoc = dec(ekv); ekRound = r; }
        }
        boardElim = rc.readSharedArray(A_EKELIM);
        for (int i = 0; i < 2; i++) {
            int v = rc.readSharedArray(A_CAT0 + 2 * i);
            if (v > 0) {
                int r = round - age(rc.readSharedArray(A_CAT0R + 2 * i));
                noteCat(dec(v), r);
            }
        }
    }

    /** Board mines are coarse (+-1 tile); our own sightings are exact. Board index matters for dispatch. */
    static void addMine(MapLocation m, boolean fromBoard) {
        for (int i = 0; i < nMines; i++) {
            if (Math.abs(mines[i].x - m.x) <= 1 && Math.abs(mines[i].y - m.y) <= 1) {
                if (fromBoard) mineOnBoard[i] = true;
                return;
            }
        }
        if (nMines >= mines.length) return;
        mines[nMines] = m;
        mineOnBoard[nMines] = fromBoard;
        nMines++;
    }

    /** Index of mine i on the board (the king's numbering), or -1. */
    static int boardIndex(MapLocation m) throws GameActionException {
        int nm = rc.readSharedArray(A_NMINES);
        for (int i = 0; i < nm; i++) {
            MapLocation b = dec(rc.readSharedArray(A_MINES + i));
            if (b != null && Math.abs(b.x - m.x) <= 1 && Math.abs(b.y - m.y) <= 1) return i;
        }
        return -1;
    }

    static MapInfo[] lastInfos = new MapInfo[0];

    static void senseTiles() throws GameActionException {
        MapInfo[] infos = rc.senseNearbyMapInfos();
        lastInfos = infos;
        for (MapInfo mi : infos) {
            MapLocation l = mi.getMapLocation();
            int i = (l.x << 6) | l.y;
            if (mi.isWall()) { if (known[i] != WALL) pass[l.y] &= ~(1L << l.x); known[i] = WALL; }
            else if (mi.isDirt()) known[i] = DIRT;
            else known[i] = FREE;
            if (mi.hasCheeseMine()) addMine(l, false);
        }
        int s = sectorOf(me);
        mySect |= 1L << s;
        // dead end check for the tile we stand on
        markDead(me);
    }

    static void markDead(MapLocation t) {
        int i0 = idx(t);
        if (dead[i0]) return;
        if (king != null && t.distanceSquaredTo(king) <= 18) return;
        for (int k = 0; k < nMines; k++) if (mines[k].distanceSquaredTo(t) <= 13) return;
        int open = 0;
        for (Direction d : DIRS) {
            MapLocation n = t.add(d);
            if (n.x < 0 || n.y < 0 || n.x >= W || n.y >= H) continue;
            int i = idx(n);
            if (known[i] == WALL || dead[i]) continue;
            open++;
            if (open > 1) return;
        }
        dead[i0] = true;
    }

    static void readSqueaks() throws GameActionException {
        Message[] msgs = rc.readSqueaks(-1);
        int n = 0;
        for (Message m : msgs) {
            if (m.getRound() <= lastSqueakRead) continue;
            if (++n > 25) break;
            int b = m.getBytes();
            int t = (b >>> 28) & 15;
            switch (t) {
                case T_MINE: addMine(unpackXY(b & 0xFFF), false); break;
                case T_CAT: noteCat(unpackXY(b & 0xFFF), roundFrom8((b >> 12) & 255)); break;
                case T_EKING: {
                    int r = roundFrom8((b >> 12) & 255);
                    if (r > ekRound) { ekLoc = unpackXY(b & 0xFFF); ekRound = r; }
                    break;
                }
                case T_ENEMY: {
                    int r = roundFrom8((b >> 18) & 255);
                    int cnt = (b >> 12) & 63;
                    if (r > enRound || (r == enRound && cnt > enCnt)) { enLoc = unpackXY(b & 0xFFF); enCnt = cnt; enRound = r; }
                    break;
                }
                case T_ELIM: elimMask |= b & 7; break;
                default: break;
            }
        }
        lastSqueakRead = round - 1;
    }

    /** One squeak per turn: the most useful fact the king (or the rats between us and the king) may not have. */
    static void gossip(RobotInfo cat) throws GameActionException {
        // squeaks pull hunting cats toward us: stay quiet with a cat around
        for (int i = 0; i < 2; i++) if (catLoc[i] != null && round - catRound[i] <= 2 && catLoc[i].distanceSquaredTo(rc.getLocation()) <= 64) return;
        MapLocation here = rc.getLocation();
        boolean nearKing = king != null && here.distanceSquaredTo(king) <= 16;
        if (nearKing && assignPending && myMine >= 0) {
            int bi = boardIndex(mines[myMine]);
            if (bi >= 0) { rc.squeak((T_ASSIGN << 28) | bi); assignPending = false; return; }
        }
        // new mines (relayed by anyone; the king adds them)
        for (int i = 0; i < nMines; i++) {
            if (!mineOnBoard[i] && (nearKing || (round + myId) % 3 == 0)) {
                rc.squeak((T_MINE << 28) | packXY(mines[i]));
                return;
            }
        }
        if (ekLoc != null && round - ekRound <= 100 && ekRound > ekBoardRound + 2 && (round + myId) % 2 == 0) {
            rc.squeak((T_EKING << 28) | ((ekRound & 255) << 12) | packXY(ekLoc));
            return;
        }
        if (war && enLoc != null && round - enRound <= 4) {
            rc.squeak((T_ENEMY << 28) | ((enRound & 255) << 18) | (Math.min(63, enCnt) << 12) | packXY(enLoc));
            return;
        }
        if ((elimMask & ~boardElim) != 0) {
            rc.squeak((T_ELIM << 28) | elimMask);
            return;
        }
        long fresh = mySect & ~boardSect & ~reportedSect;
        if (nearKing && fresh != 0) {
            int[] s = new int[3];
            int k = 0;
            for (int i = 0; i < 64 && k < 3; i++) if ((fresh >>> i & 1L) != 0) s[k++] = i;
            while (k < 3) { s[k] = s[0]; k++; }
            rc.squeak((T_SECT << 28) | s[0] | (s[1] << 6) | (s[2] << 12));
            reportedSect |= (1L << s[0]) | (1L << s[1]) | (1L << s[2]);
            return;
        }
        for (int i = 0; i < 2; i++) {
            if (catLoc[i] != null && round - catRound[i] <= 3) {
                rc.squeak((T_CAT << 28) | ((catRound[i] & 255) << 12) | packXY(catLoc[i]));
                return;
            }
        }
    }

    // ---------------- dispatch ----------------

    /** Pick the mine with the best distance / free-slot score. Called when we are next to the king. */
    static void pickMine() throws GameActionException {
        if (king == null) return;
        int nm = rc.readSharedArray(A_NMINES);
        int best = -1, bestScore = Integer.MAX_VALUE;
        for (int i = 0; i < nm; i++) {
            MapLocation m = dec(rc.readSharedArray(A_MINES + i));
            if (m == null) continue;
            int info = rc.readSharedArray(A_MINFO + i);
            int cnt = info & 15, risk = (info >> 4) & 3;
            if (risk >= 2) continue;
            int d = cheb(king, m);
            if (king2 != null) d = Math.min(d, cheb(king2, m));
            int capSlots = (OPENING == 1 && round < 300) ? 1 : 1 + d / 10;
            if (capSlots > 4) capSlots = 4;
            if (war && ekLoc != null && m.distanceSquaredTo(ekLoc) < m.distanceSquaredTo(king)) continue; // enemy side
            if (STYLE == 3 && d > 12) continue;
            if (MINE_SPREAD && avoidLoc != null && round < avoidUntil && avoidLoc.distanceSquaredTo(m) <= 2) continue;
            int score = d + 25 * cnt / capSlots + (cnt >= capSlots ? 200 : 0) + risk * 40;
            if (myMine >= 0 && myMine < nMines && mines[myMine].distanceSquaredTo(m) <= 2) score -= 3; // keep our mine on ties
            if (score < bestScore) { bestScore = score; best = i; }
        }
        if (best < 0) return;
        MapLocation m = dec(rc.readSharedArray(A_MINES + best));
        addMine(m, true);
        for (int i = 0; i < nMines; i++) if (Math.abs(mines[i].x - m.x) <= 1 && Math.abs(mines[i].y - m.y) <= 1) { myMine = i; break; }
        myMineSince = round;
        idleAtMine = 0;
        assignPending = true;
        if (bestScore >= 200 && explorer) myMine = -1; // all mines full: explorers keep looking
    }

    static void abandonMine() {
        myMine = -1;
        idleAtMine = 0;
    }

    static void scan() throws GameActionException {
        // turn in place to look for fresh cheese (vision is a 90 degree cone)
        if (rc.isTurningReady() && round % 2 == 0) {
            Direction d = rc.getDirection().rotateRight().rotateRight();
            if (rc.canTurn(d)) rc.turn(d);
        }
    }

    static MapLocation exploreTarget() {
        if (exploreTgt != null) {
            int s = sectorOf(exploreTgt);
            boolean done = ((mySect | boardSect) >>> s & 1L) != 0;
            int limit = 2 * cheb(me, exploreTgt) + 40;
            if (done || round - exploreSince > Math.max(limit, 60)) {
                mySect |= 1L << s;
                exploreTgt = null;
            }
        }
        if (exploreTgt == null) {
            long seen = mySect | boardSect;
            int best = -1, bestD = Integer.MAX_VALUE;
            for (int s = 0; s < 64; s++) {
                if ((seen >>> s & 1L) != 0) continue;
                MapLocation c = sectorCenter(s);
                int d = cheb(me, c) * 4 + ((s * 31 + myId) % 7);
                if (d < bestD) { bestD = d; best = s; }
            }
            if (best < 0) {
                // everything seen: wander to a random spot
                exploreTgt = new MapLocation(rand(W), rand(H));
            } else exploreTgt = sectorCenter(best);
            exploreSince = round;
        }
        return exploreTgt;
    }

    // ---------------- combat ----------------

    /** Returns true if this turn was spent fighting. */
    static boolean fight(RobotInfo[] near, int allies, int foes) throws GameActionException {
        int hp = rc.getHealth();
        RobotInfo target = null;
        int bestScore = Integer.MAX_VALUE;
        RobotInfo closest = null;
        int closestD = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType().isCatType()) continue;
            int d = me.distanceSquaredTo(ri.getLocation());
            boolean isKing = ri.getType().isRatKingType();
            if (d < closestD && !isKing) { closestD = d; closest = ri; }
            int sc = ri.getHealth() + d * 8;
            if (isKing) sc += (mode == MODE_FINISH || foes == 0) ? -2000 : 150;
            if (sc < bestScore) { bestScore = sc; target = ri; }
        }
        if (target == null) return false;
        boolean nearHome = king != null && me.distanceSquaredTo(king) <= 64;

        // wounded: step back if an enemy rat is next to us (and we are not cornered at home)
        if (hp <= 25 && closest != null && closestD <= 8 && !nearHome) {
            biteBest(near);
            moveAway(closest.getLocation());
            return true;
        }
        // outnumbered away from home: fall back toward the king and fight there
        if (foes >= allies + 3 && !nearHome && king != null && mode != MODE_FINISH) {
            biteBest(near);
            navTo(king, true);
            return true;
        }
        // bite first if something is already in reach
        biteBest(near);
        MapLocation tl = target.getLocation();
        if (TRAP_PUSH && rc.isActionReady() && closest != null && closestD > 2 && closestD <= 36
                && rc.getNumberRatTraps() < 25 && rc.getGlobalCheese() > 500) {
            Direction toward = me.directionTo(closest.getLocation());
            Direction[] fan = {toward, toward.rotateLeft(), toward.rotateRight()};
            for (Direction d : fan) {
                MapLocation t = me.add(d);
                if (rc.canPlaceRatTrap(t)) { rc.placeRatTrap(t); break; }
            }
        }
        if (!me.isAdjacentTo(tl) || (target.getType().isRatKingType() && me.distanceSquaredTo(tl) > 2)) {
            if (rc.isMovementReady()) navTo(tl, false);
            me = rc.getLocation();
        } else if (rc.getDirection() != me.directionTo(tl) && rc.canTurn(me.directionTo(tl))) {
            rc.turn(me.directionTo(tl));
        }
        biteBest(near);
        return true;
    }

    /** Rats see a 90 degree cone in front of them. */
    static boolean ratSees(RobotInfo e, MapLocation t) {
        MapLocation c = e.getLocation();
        Direction f = e.getDirection();
        int vx = t.x - c.x, vy = t.y - c.y;
        if (vx == 0 && vy == 0) return true;
        if (e.getType().isRatKingType()) return true;
        int fx = f.getDeltaX(), fy = f.getDeltaY();
        int dot = vx * fx + vy * fy;
        if (dot <= 0) return false;
        return 2 * dot * dot >= (vx * vx + vy * vy) * (fx * fx + fy * fy);
    }

    /** Turn to face l (turning has its own cooldown) and bite it if we can. */
    static boolean faceBite(MapLocation l) throws GameActionException {
        if (!rc.isActionReady() || !me.isAdjacentTo(l)) return false;
        Direction d = me.directionTo(l);
        if (rc.getDirection() != d && !rc.canAttack(l) && rc.canTurn(d)) rc.turn(d);
        if (rc.canAttack(l)) { rc.attack(l); return true; }
        return false;
    }

    /** One step that gets next to the target while as few enemies as possible can bite us there. */
    static void fightMove(RobotInfo target, RobotInfo[] near) throws GameActionException {
        MapLocation tl = target.getLocation();
        Direction best = Direction.CENTER;
        int bestS = Integer.MAX_VALUE;
        for (int i = -1; i < 8; i++) {
            Direction d = i < 0 ? Direction.CENTER : DIRS[i];
            if (i >= 0 && !rc.canMove(d)) continue;
            MapLocation t = me.add(d);
            int dt = t.distanceSquaredTo(tl);
            int s = dt <= 2 ? 0 : 10 + dt * 3;
            for (RobotInfo e : near) {
                if (e.getTeam() == us || e.getType().isCatType()) continue;
                MapLocation el = e.getLocation();
                if (e.getType().isRatKingType()) { if (t.distanceSquaredTo(el) <= 8) s += 15; continue; }
                if (t.distanceSquaredTo(el) <= 2 && ratSees(e, t)) s += 12;
            }
            if (i < 0) s -= 2; // staying put keeps our facing and costs nothing
            if (s < bestS) { bestS = s; best = d; }
        }
        if (best == Direction.CENTER) return;
        // forward moves are cheaper (10 vs 18); strafe only when we are about to bite
        if (rc.getDirection() == best) { if (rc.canMoveForward()) rc.moveForward(); }
        else if (me.add(best).isAdjacentTo(tl) && rc.isActionReady()) { if (rc.canMove(best)) rc.move(best); }
        else { if (rc.canTurn(best)) rc.turn(best); if (rc.getDirection() == best && rc.canMoveForward()) rc.moveForward(); else if (rc.canMove(best)) rc.move(best); }
        me = rc.getLocation();
    }

    static boolean fight2(RobotInfo[] near, int allies, int foes) throws GameActionException {
        int hp = rc.getHealth();
        RobotInfo target = null, foeKingR = null, closest = null;
        int best = Integer.MAX_VALUE, closestD = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType().isCatType()) continue;
            if (ri.getType().isRatKingType()) { foeKingR = ri; continue; }
            MapLocation l = ri.getLocation();
            int d = me.distanceSquaredTo(l);
            if (d < closestD) { closestD = d; closest = ri; }
            int sc = ri.getHealth() * 2 + d * 6;
            for (RobotInfo a : near)
                if (a.getTeam() == us && !a.getType().isRatKingType() && a.getLocation().distanceSquaredTo(l) <= 2) sc -= 15;
            if (!ratSees(ri, me)) sc -= 10;
            if (sc < best) { best = sc; target = ri; }
        }
        if (target == null || (mode == MODE_FINISH && foeKingR != null)) return fight(near, allies, foes);
        boolean nearHome = king != null && me.distanceSquaredTo(king) <= 64;
        int raw = rc.getRawCheese();
        if (raw >= 20 && !nearHome && closestD > 8) return false; // loaded: deliver first, fight later
        if (hp <= 25 && closest != null && closestD <= 8 && !nearHome) {
            faceBite(closest.getLocation());
            moveAway(closest.getLocation());
            return true;
        }
        if (foes >= allies + 3 && !nearHome && king != null) {
            if (closestD <= 2) faceBite(closest.getLocation());
            navTo(king, true);
            return true;
        }
        MapLocation tl = target.getLocation();
        // ratnap a weaker or unaware rat next to us
        if (RATNAP && rc.isActionReady() && me.isAdjacentTo(tl) && (target.getHealth() + 10 <= hp || !ratSees(target, me))
                && rc.canCarryRat(tl)) {
            rc.carryRat(tl);
            return true;
        }
        boolean bit = faceBite(tl);
        if (!bit && closest != null && closestD <= 2) bit = faceBite(closest.getLocation());
        if (rc.isMovementReady() && me.distanceSquaredTo(tl) <= 20) fightMove(target, near);
        else if (rc.isMovementReady() && !me.isAdjacentTo(tl)) navTo(tl, false);
        me = rc.getLocation();
        if (!bit) faceBite(tl);
        if (me.isAdjacentTo(tl)) { Direction d = me.directionTo(tl); if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d); }
        return true;
    }

    /** Holding a rat: throw an enemy into a wall / robot close in front, or just throw it; drop friends. */
    static void handleCarry() throws GameActionException {
        RobotInfo c = rc.getCarrying();
        if (c.getTeam() == us) {
            for (Direction d : DIRS) if (rc.canDropRat(d)) { rc.dropRat(d); return; }
            return;
        }
        if (!rc.isActionReady()) return;
        Direction bestD = null;
        int bestS = -1;
        for (Direction d : DIRS) {
            MapLocation t1 = me.add(d);
            if (!rc.onTheMap(t1)) continue;
            if (rc.canSenseLocation(t1) && (!rc.senseMapInfo(t1).isPassable() || rc.senseRobotAtLocation(t1) != null)) continue;
            int s = 0;
            MapLocation t = t1;
            for (int k = 0; k < 3; k++) {
                t = t.add(d);
                if (!rc.onTheMap(t)) { s = 4 - k; break; }
                if (!rc.canSenseLocation(t)) break;
                RobotInfo r = rc.senseRobotAtLocation(t);
                if (r != null) { s = (r.getType().isCatType() ? 9 : r.getTeam() != us ? 8 : 1) - k; break; }
                if (!rc.senseMapInfo(t).isPassable()) { s = 5 - k; break; }
            }
            if (d == rc.getDirection()) s += 1;
            if (s > bestS) { bestS = s; bestD = d; }
        }
        if (bestD == null) return;
        if (rc.getDirection() != bestD && rc.canTurn(bestD)) rc.turn(bestD);
        if (rc.getDirection() == bestD && rc.canThrowRat()) rc.throwRat();
    }

    static void biteBest(RobotInfo[] near) throws GameActionException {
        if (!rc.isActionReady()) return;
        RobotInfo best = null;
        int bestScore = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType().isCatType()) continue;
            if (!canBiteRobot(ri)) continue;
            int sc = ri.getHealth();
            if (ri.getType().isRatKingType()) sc = mode == MODE_FINISH ? -1 : sc + 200;
            if (sc < bestScore) { bestScore = sc; best = ri; }
        }
        if (best == null) return;
        int extra = 0;
        if (best.getType().isRatKingType() && rc.getGlobalCheese() > 2500) extra = 16;
        biteRobot(best, extra);
    }

    static void tryCatTrap(RobotInfo cat) throws GameActionException {
        if (!rc.isActionReady()) return;
        if (!rc.isCooperation()) return;
        if (rc.getNumberCatTraps() >= 10 || austerity || STYLE == 2) return;
        if (rc.getGlobalCheese() < spendFloor()) return;
        MapLocation cl = cat.getLocation();
        Direction cd = cat.getDirection();
        MapLocation ahead = cl.translate(cd.getDeltaX() * 2, cd.getDeltaY() * 2);
        MapLocation bestT = null;
        int bestD = Integer.MAX_VALUE;
        for (Direction d : DIRS) {
            MapLocation t = me.add(d);
            int dd = Math.min(t.distanceSquaredTo(ahead), t.distanceSquaredTo(cl) + 2);
            if (dd < bestD && rc.canPlaceCatTrap(t) && (!SAFE_TRAPS || clearLine(cl, t))) { bestD = dd; bestT = t; }
        }
        if (bestT != null && bestD <= 5) rc.placeCatTrap(bestT);
    }

    // ---------------- movement ----------------

    static void step(Direction d) throws GameActionException {
        if (d == null || d == Direction.CENTER) return;
        if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        if (rc.getDirection() == d && rc.canMoveForward()) { rc.moveForward(); me = rc.getLocation(); return; }
        if (rc.canMove(d)) { rc.move(d); me = rc.getLocation(); }
    }

    static void moveAway(MapLocation threat) throws GameActionException {
        if (!rc.isMovementReady()) return;
        Direction best = null;
        int bestD = me.distanceSquaredTo(threat);
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            int dd = me.add(d).distanceSquaredTo(threat);
            if (dd > bestD) { bestD = dd; best = d; }
        }
        if (best != null) step(best);
    }

    static void bfsStart(MapLocation t) {
        bfsTgt = t;
        nLayers = 1;
        long[] r0 = new long[H];
        r0[t.y] = 1L << t.x;
        layers[0] = r0;
        bfsStuck = false;
    }

    /** Grow the BFS from the target by whole layers (bitboards, 8-neighbour), while bytecodes last. */
    static void bfsWork() {
        MapLocation p = rc.getLocation();
        int h = H;
        long m = rowMask;
        long[] pa = pass;
        while (nLayers < 400 && Clock.getBytecodesLeft() > 4000) {
            long[] r = layers[nLayers - 1];
            if (((r[p.y] >>> p.x) & 1L) != 0) return; // reached us already
            long[] n = new long[h];
            long a = r[0];
            long sCur = (a | (a << 1) | (a >>> 1)) & m, sPrev = 0, sNext;
            boolean grew = false;
            for (int y = 0; y < h; y++) {
                if (y + 1 < h) { a = r[y + 1]; sNext = (a | (a << 1) | (a >>> 1)) & m; } else sNext = 0;
                long v = ((sPrev | sCur | sNext) & pa[y]) | r[y];
                n[y] = v;
                if (v != r[y]) grew = true;
                sPrev = sCur;
                sCur = sNext;
            }
            layers[nLayers++] = n;
            if (!grew) { bfsStuck = true; return; }
        }
    }

    /** If the BFS has reached our tile, take one step to a neighbour one layer closer. */
    static boolean bfsFollow() throws GameActionException {
        if (nLayers == 0 || bfsStuck) return false;
        MapLocation p = rc.getLocation();
        long[] last = layers[nLayers - 1];
        if (((last[p.y] >>> p.x) & 1L) == 0) return false;
        // smallest layer containing p (binary search, layers are nested)
        int lo = 0, hi = nLayers - 1;
        while (lo < hi) {
            int mid = (lo + hi) >> 1;
            if (((layers[mid][p.y] >>> p.x) & 1L) != 0) hi = mid; else lo = mid + 1;
        }
        if (lo == 0) return false;
        long[] prev = layers[lo - 1];
        if (!rc.isMovementReady()) return true;
        Direction facing = rc.getDirection();
        Direction pick = null, wallDir = null;
        for (int k = 0; k < 8; k++) {
            Direction d = DIRS[k];
            MapLocation n = p.add(d);
            if (n.x < 0 || n.y < 0 || n.x >= W || n.y >= H) continue;
            if (((prev[n.y] >>> n.x) & 1L) == 0) continue;
            byte kk = known[(n.x << 6) | n.y];
            if (kk == WALL) { wallDir = d; continue; }
            if (kk == DIRT) {
                if (rc.canRemoveDirt(n)) { rc.removeDirt(n); return true; }
                if (facing != d && rc.canTurn(d)) { rc.turn(d); if (rc.canRemoveDirt(n)) rc.removeDirt(n); return true; }
                continue;
            }
            if (rc.canMove(d)) { if (pick == null || d == facing) pick = d; }
        }
        if (pick != null) { step(pick); return true; }
        if (wallDir != null) { bfsStart(bfsTgt); return false; } // map changed under us: recompute
        return false;
    }

    static int hval(int[] t, int st, int i, MapLocation n, MapLocation tgt) {
        int base = cheb(n, tgt);
        int v = t[i];
        if ((v >>> 16) == st) {
            int l = v & 0xFFFF;
            return l > base ? l : base;
        }
        return base;
    }

    /**
     * LRTA*: move to the neighbour with the lowest (1 + learned cost-to-go); raise our own tile's cost to that
     * value. In a dead-end pocket the costs rise until leaving the pocket is cheaper, so we never circle forever.
     */
    static void navTo(MapLocation tgt, boolean home) throws GameActionException {
        if (tgt == null) return;
        me = rc.getLocation();
        if (me.equals(tgt)) return;
        int[] t;
        int st;
        if (home) {
            if (hHomeLoc == null || hHomeLoc.distanceSquaredTo(tgt) > 8) { stHome++; hHomeLoc = tgt; tripStart = round; tripFrom = me; }
            t = hHome; st = stHome;
        } else {
            if (hTgtLoc == null || !hTgtLoc.equals(tgt)) {
                // small target moves (chasing cheese, a moving enemy) keep what we learned
                if (hTgtLoc == null || hTgtLoc.distanceSquaredTo(tgt) > 8) { stTgt++; tgtTripStart = round; tgtTripFrom = me; }
                hTgtLoc = tgt;
            }
            t = hTgt; st = stTgt;
        }
        // taking far longer than the straight-line distance: we are in a big pocket. Switch to a BFS over
        // everything we have seen (computed a few layers per turn), then walk down its distance layers.
        int started = home ? tripStart : tgtTripStart;
        MapLocation from = home ? tripFrom : tgtTripFrom;
        if (from != null && round - started > 2 * cheb(from, tgt) + 20 && me.distanceSquaredTo(tgt) > 9) {
            if (bfsTgt == null || bfsTgt.distanceSquaredTo(tgt) > 8) bfsStart(tgt);
            if (bfsFollow()) return;
            bfsWork();
            if (bfsFollow()) return;
        }
        boolean digOk = rc.getAllCheese() >= 120;
        int bestF = Integer.MAX_VALUE, bestFreeF = Integer.MAX_VALUE;
        Direction bestD = null, bestFreeD = null;
        Direction facing = rc.getDirection();
        boolean ready = rc.isMovementReady();
        for (Direction d : DIRS) {
            MapLocation n = me.add(d);
            if (n.x < 0 || n.y < 0 || n.x >= W || n.y >= H) continue;
            int i = (n.x << 6) | n.y;
            byte k = known[i];
            if (k == WALL) continue;
            if (k == DIRT && !digOk) continue;
            if (dead[i] && n.distanceSquaredTo(tgt) > 8) continue;
            int f = 1 + (k == DIRT ? 3 : 0) + hval(t, st, i, n, tgt);
            if (f < bestF || (f == bestF && d == facing)) { bestF = f; bestD = d; }
            boolean free;
            if (k == DIRT) free = true;
            else free = ready && rc.canMove(d);
            if (!free && ready && k == UNK && !rc.canSenseLocation(n)) {
                // unseen tile we cannot step on: probably a wall; look at it next turn
            }
            if (free && (f < bestFreeF || (f == bestFreeF && d == facing))) { bestFreeF = f; bestFreeD = d; }
        }
        if (bestD == null) return;
        int i0 = (me.x << 6) | me.y;
        int cur = hval(t, st, i0, me, tgt);
        if (bestF > cur) t[i0] = (st << 16) | Math.min(bestF, 65535);
        if (!ready) {
            if (rc.canTurn(bestD) && facing != bestD) rc.turn(bestD);
            return;
        }
        Direction go = bestFreeD;
        if (go == null) {
            if (facing != bestD && rc.canTurn(bestD)) rc.turn(bestD);
            return;
        }
        if (go != bestD && bestFreeF > bestF + 1 && blockedWait < 2) {
            // best tile is taken by another robot: wait a moment instead of a long detour
            blockedWait++;
            if (facing != bestD && rc.canTurn(bestD)) rc.turn(bestD);
            return;
        }
        blockedWait = 0;
        MapLocation n = me.add(go);
        if (known[(n.x << 6) | n.y] == DIRT) {
            if (rc.canRemoveDirt(n)) { rc.removeDirt(n); return; }
            if (facing != go && rc.canTurn(go)) rc.turn(go);
            if (rc.canRemoveDirt(n)) rc.removeDirt(n);
            return;
        }
        step(go);
    }
}
