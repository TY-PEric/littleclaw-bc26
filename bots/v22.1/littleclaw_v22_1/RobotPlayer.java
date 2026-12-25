package littleclaw_v22_1;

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
    static int HUNT_SHARE = 2;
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
    // ======== v13 switches (mechanics review section 7; each one A/B tested on its own) ========
    static boolean CAT_WINDOW = true;    // review #4: cat traps also in the 100 rounds after the enemy backstabs us (king, trail, hunters)
    static boolean LATE_KING = true;     // review #3: second king before the end: earlier start, wider site search, retry, cheap rats to gather
    static int NAV_MEM = 2;              // review #7: 0 v8 nav, 1 draft (known-tiles path first), 2 known-tiles path only when not much longer
    static int KING_MINE = 2;            // review #12: 0 king stays home, 1 draft walk, 2 safe own-half mine, holds when enemies close in
    static int CARRY_MAX = 120;          // review #2: most cheese a rat physically carries
    static boolean BP_TRAP = true;       // review #1a: loaded rat meeting an enemy away from home drops a rat trap paid from its load
    static int WAR_SPAWN = 0;            // review #9: 0 v8 war spawning, 1 the second king comes before more rats
    static boolean TRAP_REPORT = false;  // review #1c: rats that step on a hidden trap report the mine; others keep away for a while
    static boolean KING_DEF = false;     // review #1e: at war the king rings itself with rat traps before spawning (every other action)
    static boolean MINE_TRAP = false;    // review #1b: at war, rats waiting at a mine drop a rat trap now and then (rations first)
    static int RATION = 0;               // 0 v8; 1 at war never spend the pool below ~250 rounds of king food on rats
    static boolean KING_GUARD = true;   // at war, enemies next to our king's body are the first target of our rats
    static boolean SITE_FIX = true;     // second-king site stored exactly (any parity: 4x more candidate spots); late game retries quickly
    static int OPEN_SCOUT = 3;           // review #8 / H39: no mine known yet -> 1 early rats fan out 18 tiles on the side they were born, 2 they head for the middle
    static boolean LOOK = false;         // rats that still have their turn at the end of a move look sideways (or at a mine close by): twice the cheese they spot
    // ======== v14 switches (notes on the replays_v13 losses + bytecode audit); all off (false / 0) = v13 ========
    static boolean BC_FIX = true;       // bytecodes: path search stops with room left for the rest of the turn; big per-rat arrays built lazily
    static int BC_MARGIN = 6000;         // BC_FIX: bytecodes that must remain after the last path-search layer of a turn
    static boolean KING_DIG = true;     // a king whose spawn ring is all dirt or wall digs itself a way out
    static boolean WALL_FOE = true;     // stop chasing enemies / alarms we never get closer to (vision goes through walls)
    static int WF_NEAR = 2;              // WALL_FOE: enemies / alarms within this distance^2 always count (8 = first try; 2 = only enemies we can bite)
    static int DIG_NAV = 2;              // 1 a rat sliding along a dirt face that is in its way digs straight through; 2 also dirt costs 1 step extra, not 3
    static boolean DOOR_KING = true;    // the king's mine walk never parks its body in a doorway
    static boolean CLOSE_SEEN = true;   // CLOSE_DEF only once the enemy king has really been seen within 10 tiles (a symmetry guess can be wrong)
    static boolean EXPLORE_IDLE = false; // a rat that finds every known mine crowded explores for new mines (few known) instead of idling as a cat hunter
    static int RING = 0;                 // 1 at war, enemy rats at our king: rats close to it stand on the 16 tiles around its body (enemy side first) and bite from there; 2 also before the war when the kings are close
    static boolean KBITE = false;        // at war the king bites the weakest enemy rat in reach (9 extra cheese with a full pool) before spawning
    static boolean CROWD = true;        // routine spawning pauses while 8+ of our rats stand empty-handed around the king for 30 rounds (they cannot get out / have nothing to do)
    static int CLOSE_DEF = 4;            // kings close together, bits: 1 rush the enemy king at war, 2 no ratnapping, 4 idle rats stay by our king for 80 rounds, 8 extra cheese on bites
    // ======== v15 switches (autonomous round after v14); all off (false / 0) = v14 ========
    static int KHELP = 3;                // bits: 1 the king squeaks where the enemy rat next to its body stands; our rats within 2 tiles turn to it and bite
                                         //       2 while an enemy rat stands next to the king's body, the alarm calls rats from 20 tiles (not 7)
                                         //       4 before the war on close maps the king spawns its rats on the side facing the enemy king
    static boolean HUNT_FIX = false;     // after round 100, cat hunters with no cat sighting in the last 60 rounds work mines instead of waiting mid-map
    static boolean SCOUT_FIX = false;    // at war with the enemy king unknown, 1 rat in 10 goes looking for it (was 3 in 10)
    static int LOAD_SAFE = 10;            // rats carrying at least this much cheese go home instead of attacking / scouting / running to alarms,
                                         // and any loaded rat next to the king hands its cheese over before it fights
    static boolean TRAP_LOS = true;     // a loaded rat drops its rat trap only when no wall / dirt stands between it and the enemy (vision goes through walls)
    static boolean MINE_DIG = false;     // a rat idling at its mine digs dirt tiles next to it inside the mine's cheese square (cheese falls on dirt too)
    static boolean BIG_LOAD = false;
    static int POOR_CAP = 0;             // pool under this: rats head home as soon as they carry 10 (the king is starving or close to it)
    static int CROWD_FROM = 200;           // CROWD (v14 switch) only from this round on (the opening crowd is rats waiting for a dig-out)
    static boolean KBOOST = false;       // bites on the enemy king carry extra cheese whenever the pool allows (1 / 4 / 16 by pool), not only over 2500
    static int RETREAT_HP = 25;          // H18: a rat this hurt (of 100) away from home backs off from the closest enemy after one last bite (v14: 25)
    static int DIG_EARLY = 300;            // before this round an empty-handed rat walking anywhere but home counts a dirt tile as 1 extra step (not 3)
                                         // and digs through it (pool >= 150). DIG_NAV=2 did this for every trip and jammed loaded rats in dirt.
    static int K2_FAR = 1;               // 1: the second king is built by a worked mine 10+ tiles from home on our half (the builders pick the 3x3 there)     // with a pool over 400, rats fill up to twice the usual load before walking home (cheese slows a rat only 1% per piece)
    // ======== v16 switches (notes on the replays_v15 games); all off (false / 0) = v15 ========
    static int STUCK = 2;                // bits: a rat that gets no closer to its job's target for a while drops the job for a while and works a mine
                                         //       1 scouts looking for the enemy king, 2 cat hunters (cat behind a wall / dirt), 4 attack-wave rats
    static int KING_FAR = 32;             // > 0: with no usable mine within 16 tiles, the king also walks to a safe mine on our side up to this far
    static boolean K2_INCOME = true;    // the second king (before the late game) only once the income of the last 100 rounds can feed two kings
    static int FRONT_MINE = 11;           // bits: 1 at war, with numbers to spare, mines nearer the enemy king (not in its base) or near its army are
                                         //       worked too and get 2 more slots; 2 the mine next to our king takes 2 workers, not 3
    static int NAV_FAST = 8;             // > 0: a rat heading anywhere but home that got no closer in this many turns switches to the path search
                                         // (walls known, unknown tiles open, dirt dug through) until the target moves 6+ tiles; v15 waited 2x the distance + 20
    static int SPAWN_PACE = 24;           // > 0: in peace the king stops at this many rats plus one per PACE_DIV cheese of net income in the last
                                         // 100 rounds (v15 bought ~30 rats in the first 50 rounds whether cheese came in or not; dig maps starved)
    static int PACE_DIV = 25;
    static int CHEESE_FIX = 3;           // bits: 1 cheese we walked toward for 6 turns without getting closer is ignored (with all cheese 5 tiles
                                         //       around it) for 50 rounds; 2 cheese behind a known wall on the straight line is ignored
                                         //       (rats see through walls: in a dirt-walled pocket they swung between that cheese and exploring)
    static int DIG_EXPLORE = 0;          // > 0: while no mine is known (before this round), exploring rats head for the map centre instead of
                                         // the nearest unseen sector: one fixed target, so the path search (NAV_FAST) tunnels out of a dirt pocket
    static boolean CAT_NAV = true;      // a rat walking anywhere (not hunting) steers around a cat it sees: tiles the cat can see within
                                         // sqrt(18) cost 8 steps more, tiles right next to it 3 (on arrows cats killed 52 of our rats,
                                         // most of them walking to or from a mine on the cat's loop)
    static int K2_TRIP = 0;              // > 0: delivering rats tell the king how many rounds they walked from their mine; once the
                                         // average is this long (a maze, far mines) the second king comes early (from round 80, pool 450,
                                         // 12 rats, the income rule waived) at the far mine (with K2_FAR=1)
    // ======== v17 switches (what v16 left open: dig maps, the front mine, cats at mines, maps v16 turned into losses); all off = v16 ========
    static boolean WAVE_FIX = true;     // bug since v8: in FINISH mode without an earlier attack wave the king wrote -999 to the board, the write
                                         // threw, and the rest of its turn was skipped (mine list / workers / risk, enemy army, its walk to a mine)
    static int DE_FIX = 3;               // DIG_EXPLORE, bits: 1 only explorer rats head for the centre (v16 sent every rat without a mine; on
                                         // AceOfSpades nobody saw the mines at the edges and we delivered nothing), 2 only from round DE_FROM,
                                         // 4 also when one mine is known (averystrangespace: the mine by the king is known, the rest sit behind dirt)
    static int DE_FROM = 40;
    static int HUNT_DIRT = 60;            // > 0: a cat hunter whose way to the cat needs digging stops hunting for this many rounds
                                         // (averystrangespace: hunters dug 74 tiles toward cats they never reached)
    static int DIG_GUARD = 0;            // > 0: a rat not on its way home digs only while the pool feeds one king this many rounds (+100)
    static int EXP_GUARD = 0;            // > 0: the same, but only for rats exploring (no known mine to work): tunnels toward a known mine
                                         // and the way home are still dug (averystrangespace B: explorers dug ~70 tiles after the pool fell
                                         // under 700 and the king starved at round 817)
    static int CAT_MINE = 300;             // > 0: a mine with a cat seen within 7 tiles lately scores this much worse (v16: +40), and a rat on its
                                         // way to its mine that sees a cat next to it takes another mine for 30 rounds (when it knows another)
    static int MIN_RATS = 40;             // > 0: with fewer than 4 rats the king spawns whenever the pool keeps this much after paying 10
                                         // (corridorofdoom: the last rat died and the king sat on 290 cheese until it starved)
    static int FM_BASE = 7;             // FRONT_MINE bit 8: at war, mines nearer the enemy king but more than FM_BASE tiles from it are worked
                                         // whenever no enemy army or cat was seen near them lately (no "twice their army" needed)
    static int FINISH_FIX = 1;           // FINISH = "their army is gone, nine rats in ten go bite their king". Bits: 1 start it only on a fresh
                                         // report (an army last seen over 40 rounds ago no longer counts as "no army"; mercifullattice and
                                         // corridorofdoom started FINISH on 90-round-old news with 20 enemy rats alive and lost 13 of 14-17 rats
                                         // without a bite on their king; arrows starts it on fresh news and wins with it, so a running FINISH goes on);
                                         // 2 rats in FINISH fall back when outnumbered by 3 like in any attack, and stay out of attacks 40 rounds;
                                         // 4 when our rats halve during one FINISH the king calls no FINISH for FIN_BAN rounds
    static int FIN_BAN = 150;
    // ======== v18 switches (notes on the replays_v17 games + what v17 left open); defaults = v17 ========
    static int MIN_COST = 10;            // MIN_RATS rule for more rats: while a new rat costs at most this (10: fewer than 4 rats, 20: fewer
                                         // than 8, 30: fewer than 12) the king spawns whenever the pool keeps MIN_FLOOR after paying
                                         // (v17: 4 rats at round 500 on many maps, the pool parked at 500 under the 700 peace reserve)
    static int MIN_FLOOR = 100;
    static int K2_FROM = 150;            // second king: earliest round, least pool, least rats, least income of the last 100 rounds
    static int K2_POOL = 700;            // (v17: 700 / 16 / 300; the pool sat at 500-600 for whole games and the king never came)
    static int K2_RATS = 16;
    static int K2_INC = 450;
    static boolean K2_SAVE = false;      // when everything but the pool is ready for the second king, routine spawning pauses until it is
                                         // OPEN_SCOUT = 3 (v18): the first rats fan out to five points (middle, two diagonals, two sides of our half)
    static int SECT_R = 3;               // > 0: a sector counts as explored only once a rat stood within this many tiles of its centre
                                         // (v17: one step into an 8x8 sector marked it seen; the far side of it was never looked at)
    static int KING_PICK = 13;            // > 0: a king sitting at its mine steps (within the mine's square) to cheese it sees within this
                                         // distance^2 and picks it up itself; the mine then takes KP_SLOTS workers
    static int KP_SLOTS = 1;
    static int CAT_SAFE = 2;             // bits (v17y vs a sparring bot: 27% of our dead rats were killed by cats, nearly all of them pounced on by a
                                         // cat standing at its waypoint): 1 no rat steps into a cat's next two footprints or, while the cat
                                         // stands still, within distance^2 13 of it (pounce range), and a rat already there steps out first;
                                         // 2 hunters close in only on a walking cat, and nobody rushes a cat that claws our king (it leaves
                                         // after 8 turns; 10-damage bites do not stop 4000 HP); 4 rats near a cat no longer drop their errand
    static int CATK25 = 1000;            // v22.1: > 0: rats rush a cat that claws our king once it is down to this much health
                                         // (CAT_SAFE 2 keeps them off a full 4000 cat; v22 replay 2: a 420 cat clawed the king 80 rounds)
    static int CMEM25 = 0;               // v22.1: 1 a rat leaves its mine while a cat seen in the last 3 rounds is within distance^2 13 of it
    static int SPW25 = 0;                // v22.1: 1 a rat spawned with no preferred side goes out toward the nearest mine the king knows
                                         // that is not under the king, else toward the middle of the map
    static int WAR_HUNT = 2;             // rats in 10 that hunt cats at war (HUNT_SHARE in peace); traps did 76% of our cat damage
    static int RET_M = 3;                // at war a rat falls back toward the king when foes >= allies + RET_M (v17: 3)
    static int WAR_CAP = 0;              // > 0: at war, with this many rats the king buys more only out of a pool above WC_POOL, or with an enemy within WC_NEAR (dist^2) of it
    static int WC_POOL = 1000;
    static int WC_NEAR = 20;
    static int OPEN_CAP = 0;             // > 0: in peace before round OC_UNTIL, with this many rats the king buys more only once the last 100 rounds brought OC_INC cheese
    static int OC_UNTIL = 300;
    static int OC_INC = 200;
    static int KSPAWN_FIRST = 0;         // 1: at war, an enemy in the king's sight: buy a rat next to it before biting, while a rat costs at most KSF_COST and the pool keeps KSF_FLOOR
    static int KSF_COST = 80;
    static int KSF_FLOOR = 300;
    static int SITE_HELP = 1;            // 1: once a king site has been up SH_WAIT rounds, any rat within SH_R2 (dist^2) of it helps fill the 3x3, not only builders
    static int SH_WAIT = 10;
    static int SH_R2 = 64;
    static MapLocation siteSeenLoc = null;
    static int siteSeen = 0;
    static int K3_INC = 900;               // > 0: the third king also needs this much income over the last 100 rounds, or a pool of K3_RICH
    static int K3_RICH = 3000;
    static int MELEE_TRAP = 1;           // 1: at war a rat with an enemy rat two steps away drops a rat trap (paid from the pool) on the tile between them
    static int MT_FLOOR = 300;           // ... only while the pool keeps this much after paying 20
    static int MT_GAP = 2;               // ... at most one trap per this many rounds per rat
    static int mtLast = -100;
    static int LEASH = 0;                // 1: at war a rat answers the alarm only while the alarm spot is nearer our king than theirs
    static int FIGHT_X = 2;              // bits (v17x vs awubot: 165 of 280 carries took a rat with less health than the carrier, 114 one
                                         // facing away; it threw 75-85 times a game, we 17-29): 1 carry by the engine's rule (target health
                                         // below ours, or it cannot see us; v8 asked for 10 less) and carry any adjacent enemy that allows it,
                                         // the unaware and the weakest first; 2 bite enemies holding one of our rats first (it drops when
                                         // they die); 4 never throw an enemy into one of our own rats (both lose the same health)
    static int GROUP_N = 0;              // > 0: attackers short of the target hold at the rally point until this many of our rats are in view
    static int K3 = 1;                   // 1: a third king (rounds K3_FROM..1150, pool K3_POOL, K3_RATS rats, no alarm and no enemy army near
                                         // home for 60 rounds, income as for the second): after round 1200 a team with two kings may not
                                         // crown another, and in points games the kings stood 2:2 (3:2 is 10 points of margin)
    static int K3_FROM = 500;
    static int K3_POOL = 400;
    static int K3_RATS = 20;
    static int NAV_WALL = 1;             // bits: 1 a rat that got no closer for NAV_FAST turns plans a path also to a near target when a
                                         // known wall stands on the straight line (v17 planned only for targets 7+ tiles away: on Stash
                                         // the mines and alarms sat 2-6 tiles away on the far side of a wall); 2 it plans at once
    static int KING_LOS = 3;             // bits: 1 the king counts an enemy (alarm, defence spawning, rat traps) only with no wall or dirt
                                         // on the line between them or within 2 tiles (Stash: enemies seen through the wall made it spawn
                                         // and trap the pool down to 150 and called every rat to the wall); 2 the same for enemies rats report
    static int K2M_FROM = 600;             // > 0: from this round to 1150 the second king also comes on the third king's terms
                                         // (v17 waited for a pool of 700 that rarely came; v18b's early one cost arrows and averystrangespace)
    // ======== v19 switches (all off = v18) ========
    static int ECAP = 16;                 // A1 > 0: in calm times the king stops routine spawning at this many baby rats
    static int ECAP_UNTIL = 300;         // ... until this round, then the cap rises by one rat per ECAP_RAMP rounds
    static int ECAP_RAMP = 10;
    static int ECAP_RICH = 2500;         // a pool at least this big lifts the cap
    static int ECAP_ALARM = 20;          // no cap for this many rounds after an enemy was seen near a king
    static int ECAP_ARMY = 5;            // no cap while an enemy group of this size was seen near home in the last 60 rounds
    static int ECAP_CLOSE = 15;          // no cap when the enemy king is known to sit within this many tiles of our start (face-to-face maps)
    static int HUNT_NOCENTER = 1;        // A2 1: a cat hunter with no fresh sighting works a mine / explores instead of waiting mid-map
    static int MINE_BAD = 30;             // B1 > 0: a rat walking to its mine that gets no closer for this many rounds drops it for MB_BAN rounds;
                                         // a mine its path search proves walled off is dropped for MB_GLOBAL rounds and reported to the king,
                                         // who flags it on the board (bit 64 of its info word) so nobody else is sent there
    static int MB_BAN = 300;
    static int MB_GLOBAL = 1500;
    static int EXPLORE_FULL = 0;         // B3 > 0: before this round a rat whose best mine already has its hands explores instead of joining it
    static int EXPLORE_OWN = 0;          // B3 1: explorers take the unexplored sectors on our side of the map first (closer to our first king
                                         // than to every enemy start the map symmetry still allows)
    static Direction fanDir = null;
    static MapLocation home0 = null;     // v19: where our first king stood (our side of the map)
    static int YIELD = 4;                // A3 > 0: head-on in a corridor (an ally next to us faces us, we face it, we have not moved for
                                         // this many turns): the rat carrying less (equal: the higher id) steps aside, or back
    static int FK = 10;                   // C1 > 0 (needs K2_FAR > 0): the next king goes to a far mine: a known mine FK+ tiles from every
                                         // king we have, no cat near it lately, no enemy reported within 8 tiles for FK_QUIET rounds, on our
                                         // side (FK_FRONT > 0: or nearer the enemy but FK_FRONT+ tiles from its king); best: the mines it would
                                         // become the nearest king of, our workers there, near home. Also the third king (v18 rats only built
                                         // the second one in far mode)
    static int FK_QUIET = 150;
    static int FK_FRONT = 15;
    static int FK_TIME = 150;            // a far goal nobody built at in this many rounds is given up (no new goal for as long)
    static int FK_HELP = 8;              // C2 > 0: any rat within this many tiles of the far goal helps build there (v18: only builders, 3 rats in 10)
    static int FK_PICK = 1;              // C3 1: a king that is not our first walks to its nearest mine (within 6 tiles) and picks up its cheese
    static int FK_NOSITE = 1;            // C5 1: a rat that stands within 3 tiles of the far goal and three times finds no open 3x3 there, or gets
                                         // no closer to the goal for 30 turns, ignores that goal (v19c1 mercifullattice: 88% of our rat-rounds
                                         // in rounds 200-250 walked around a goal with no room for a king)
    static int farFail = 0, farNo = 0;
    static int STK = 6;                  // A2 > 0: a rat that stayed in one 3x3 box for STK navigation turns (movement ready in half of them)
                                         // plans a path even to a near target, home trips leave the remembered route for the path search, and
                                         // after 3*STK turns an unreachable sector / opening-scout point is dropped (v19 diag: alone stalls,
                                         // 56% walking home / exploring / to a mine with stone or dirt on the straight line)
    static MapLocation stkLoc = null;
    static int stkN = 0, stkReady = 0;
    static boolean stkOn = false;
    static int FACE = 0;                 // D1 > 0 (at war): an enemy rat seen within sqrt(13) tiles in the last FACE rounds is a threat. Walking
                                         // away from it the rat sidesteps (move, not turn-and-forward) and turns toward it; a rat looking around
                                         // at its mine turns toward it (v19a4 vs awubot: 48% of its 76 grabs a game took a rat facing away)
    static MapLocation thrLoc = null;
    static int thrRound = -100;
    static int LOOKB = 0;                // D2 LOOKB > 0 (at war): a rat that steps forward without having to turn first spends its (separate) turn
                                         // looking toward the threat: an enemy rat it saw within sqrt(20) tiles in the last LOOKB rounds, else a
                                         // fresh home alarm within 6 tiles, else the enemy king within 10 tiles. Every other step it faces the
                                         // threat at no loss of speed (v19d1 vs awubot: 37 of its 78 grabs a game took a rat facing away; with an
                                         // enemy within 2 tiles our rat saw none of them 34% of the time, theirs 17%)
    static MapLocation lkLoc = null;
    static int lkRound = -100;
    static int THR = 7;                  // A2b bits (v19s1 diag on st19: 62% of the alone stalls left are a rat switching between targets):
                                         // 1 a rat that turned for home because its load reached carryCap() keeps going home until it delivers
                                         //   (carryCap grows with the distance from the king, so a detour away from it flipped the rat back to its mine);
                                         // 2 a cheese target stays chosen for 4 rounds after it leaves the view cone, and a newly seen one replaces it
                                         //   only if 2+ tiles closer (two piles seen with different facings were chased in turn);
                                         // 4 a hunter that reached a cat sighting without finding the cat does not walk back to that sighting
    static boolean homeHold = false;
    static MapLocation chLoc = null, hDone = null;
    static int chRound = -100, hDoneR = -1;
    static int FLANK = 20;                // D3 > 0 (at war, action and move ready): first grab any adjacent enemy rat we may take (behind it or
                                         // weaker than us); else step onto a tile next to one from outside its view cone (or next to a weaker one)
                                         // and grab it in the same turn, if the step scores <= FLANK (score: 30 if it can see us, +25 per extra
                                         // enemy next to that tile, +HP/10, +4 for a sidestep). v19d1 vs awubot: it grabs 37 of our rats a game
                                         // from behind, we 15; our grabs only happened when an enemy was already next to us at the turn start.
    static int TRAPC22 = 0;              // bits (v22d): 1 in a fight a rat with TC_HP health or less makes no step while an enemy rat is
                                         // within 2 tiles (it still turns, bites and grabs next to it); 2 any rat makes no step while
                                         // the closest enemy rat is exactly 2 tiles away (the tile between may hold a fresh trap)
    static int TC_HP = 50;               // bit 1: health at or below which a rat holds still near enemy rats
    static int LOOK23 = 3;               // bits (v22e, at war, turn ready, not carrying): 1 at the start of the turn face an enemy rat seen in the
                                         // last LK_AGE rounds within LK_D tiles that is out of view now, if it is closer than every enemy rat in
                                         // view, then sense again (fight2 then sees it and may grab it from behind); 2 also at equal distance
    static int LK_AGE = 3;               // rounds an enemy rat out of view is remembered
    static int LK_D = 3;                 // tiles (Chebyshev) within which a remembered enemy rat is worth a turn
    static int[] l3X = new int[12], l3Y = new int[12], l3R = new int[12], l3I = new int[12];
    static int l3N = 0;
    static int RESCUE23 = 1;             // bits (v22f, fight-review rule 3): 1 flankGrab takes an enemy rat that carries one of ours first, standing or
                                         // after a step (legal as usual); a carrier does not count as danger next to the tile
    static int RS_PRI = 40;              // bit 1: score bonus of such a carrier in the step-in choice (FLANK is the bar)
    static int POSTGRAB23 = 1;           // bits (v22f, fight-review rule 1): 1 after a grab with the move still free, step without turning to the next
                                         // tile with the fewest free-handed enemy rats next to it, then the farthest from the nearest one
    static int MARCH23 = 0;              // bits (v22f, fight-review rule 2): 1 after a forward step with the turn still free and no enemy or cat in
                                         // view, look 90 degrees left or right (the other side each time); 2 moveAway backs off without
                                         // turning (sidestep) and then faces the threat
    static int m23Side = 0;
    static int CARRY23 = 3;              // bits (v22g): 1 the carry clock starts at the grab turn (the last turn that began empty-handed) and
                                         // the MC_HOLD wait never runs from T+2 on; 2 throw only toward a direction whose front tile
                                         // rc.canDropRat finds free, else the best such direction; 4 carry turns search moves only while
                                         // C23_BC bytecodes are left (default 7000/3000 in carry21)
    static int C23_BC = 9000;            // bit 4: bytecodes left needed to start the move search (stops at half of it)
    static int c23Free = 0;
    static int SELF23 = 14;               // v22g (fight-review rule 6): a rat carried by an enemy rat with this much health or less disintegrates
                                         // (0 = off). Ours get grabbed at 15-24 hp most, and thrown they hit our own rats and king.
    static boolean sd23 = false;
    static int STAND23 = 23;              // bits (v22j, fight-review rule 4): 1 no idle step next to an enemy rat, 2 a stronger one two tiles away:
                                         // step back keeping the face, 4 grab after the fight step, 8 none stronger: hold, 16 no grab of a
                                         // rat with ST_KILL hp or less (bite it)
    static int ST_KILL = 10;             // bit 16: one plain bite kills it
    static int[] s23X = new int[8], s23Y = new int[8];
    static int s23N = 0;
    static int ST_TRAPM = 50;            // STAND23 bit 32: step back after our trap only from a rat with more than our hp + this
    static int STD23 = 0;                // v22k diagnostic: 1 = indicator "ST mask" on turns where a STAND23 part acted (st23.py)
    static int st23M = 0;
    static int KDEF23 = 0;               // bits (v22l king defence): 1 spawn next to a rat biting the king, 2 traps on the king's ring
                                         // against rats closing in, 4 MELEE_TRAP keeps KD_RES in the pool while the king is threatened
    static int KD_COST = 100;            // 1: the most a defence rat may cost
    static int KD_FOOD = 10;             // 1, 2: the pool keeps this much (5 rounds of the king's food)
    static int KD_TR = 4;                // 2, 4: an enemy rat this many tiles (Chebyshev) from the king's centre is closing in
    static int KD_RING = 4;              // 2: at most this many of our rat traps on the ring
    static int KD_RES = 60;              // 4: the pool the rats leave the king while it is threatened
    static int[] kdX = new int[16], kdY = new int[16];
    static int KFACE23 = 0;              // bit 1 (v22m): kingSpawnNear turns the king so the new rat faces the enemy it is spawned against
    static int KSAFE24 = 3;              // v22n bits: 1 the door spawn builds only on a tile with no enemy baby rat within KS_R tiles, facing the enemy;
                                         // 2 war-time routine buying with an enemy in sight does the same (no such tile: no rat)
    static int KS_R = 2;
    static int ksFail = -1;
    static int PACE24 = 3;               // v22o bits: 1 at war buy only while a rat costs at most PC_COST (or the pool keeps PC_RICH, or one step more
                                         // while an enemy rat is next to the king); 2 at war buy whenever it costs at most PC_COST and the pool keeps PC_FLOOR
    static int PC_COST = 30;
    static int PC_RICH = 1500;
    static int PC_FLOOR = 60;
    static int pcRound = -1;
    static boolean pcBit = false;
    static int PRE23 = 1;                // bits (v22i): 1 allocate the carry maps rmR/rmV/rmH (W*64 ints, one a turn) on quiet turns,
                                         // not all three (3 x 4096 bytecodes) on the first carry turn
    static int BKD23 = 0;                // diagnostic (v22h): 1 bytecode checkpoints, indicator "BK a ba b bb n" on a turn that ran past its round
    static int bkN = 0, bkR0 = 0;
    static int[] bkK = new int[48], bkRR = new int[48], bkB = new int[48];
    static int SAFE22 = 1;               // bits (v22c): 1 flankGrab may step in front of a weaker enemy rat and grab it (a target that sees
                                         // us scored +30, over FLANK: SF_FACE instead); 2 a fighting rat ends its turn on the tile and facing
                                         // where the fewest enemy rats could grab it next turn (step onto a tile next to it that it cannot
                                         // see, or stronger ones from the front), within 2 tiles of its target, instead of fightMove's
                                         // "next to the target" (not when the target is next to our king)
    static int SF_W1 = 100;              // an enemy rat next to the tile that could grab us there
    static int SF_W2 = 60;               // an enemy rat two tiles away that could step onto a tile next to us that we cannot see
    static int SF_WK = 40;               // an enemy rat two tiles away, stronger than us (it can step in front of us and grab)
    static int SF_A = 30;                // per tile beyond 2 from our target
    static int SF_B = 30;                // we can still bite the target from there this turn
    static int SF_FACE = 0;              // bit 1: what "it sees us" adds to a step-in grab score (v19: 30)
    static int SF_BC = 7000;             // bytecode left below which fightMove runs instead
    static final int[] SF_VIS = {0x83, 0x07, 0x0E, 0x1C, 0x38, 0x70, 0xE0, 0xC1};   // facing DIRS[k]: the neighbours it sees (k-1, k, k+1)
    static final int[] SF_DX = {0, 1, 1, 1, 0, -1, -1, -1}, SF_DY = {1, 1, 0, -1, -1, -1, 0, 1};
    static final int[] SF_DIDX = {5, 6, 7, 4, -1, 0, 3, 2, 1};   // index (dx+1)*3+(dy+1) -> k with DIRS[k] = (dx, dy)
    static int[] sfX = new int[5], sfY = new int[5], sfH = new int[5], sfC = new int[5], sfM = new int[5], sfJ = new int[5];
    static int GUARD_FACE = 0;           // D3 > 0: a fighting rat that still has its turn at the end faces the side with most enemy rats
                                         // close (adjacent 3, two tiles 1; also the ones it saw last turn and lost from view)
    static int[] gcX = new int[10], gcY = new int[10], gpX = new int[10], gpY = new int[10];
    static int gcN = 0, gpN = 0;
    static int GATHER = 6;               // D4 > 0: an attacker more than 6 tiles from the target first goes to the rally point and waits there
                                         // (looking around) until it has seen GATHER - 1 other rats of ours within 3 tiles of the rally in the
                                         // last 6 rounds, or hears a GO squeak from one that has; then the group pushes together. Waiting more
                                         // than GATHER_T rounds gives up: back to work for 80 rounds. (v19t1 diag, st19 vs a sparring bot: one
                                         // safelycontained wave had 43 rats taking part, 5 reaching the enemy king, at most 2 at a time, 29 dead:
                                         // the old gathering lasted 25 rounds whatever the head count, then everybody walked in one by one)
    static int GATHER_T = 60;
    static boolean GATHER_FIN = true;    // D4: FINISH orders gather too
    static int WAVE_CUT = 60;             // D4 > 0 (king): an attack / finish order is called off when our rats drop below WAVE_CUT% of the
                                         // count when it started (if that was 8+) and the enemy is not beaten: a fresh report (40 rounds) of a
                                         // group over 3 rats and we are fewer than twice it (a wave that lost half while the enemy is almost all dead goes
                                         // on); no new order for 120 rounds
    static int gaStart = -1, gaLast = -100, gaGoR = -100;
    static boolean gaGo = false;
    static int[] gaId = new int[32], gaIdR = new int[32];
    static int kWaveOurs = 0, kAtkBan = -1;
    static final int T_GO = 13;
    static int DRAFT = 15;                // D4b > 0: an attack order takes only the rats it needs: need = max(GATHER, 2 x the latest enemy group
                                         // + 2), id share = need / our rats (3..9 tenths; FINISH keeps every attacker id); a rat joins only within
                                         // DRAFT tiles of the rally and with no cheese on it, and stays in while it keeps attacking. 5 rounds after
                                         // it last attacked it drops its old mine and picks one near where it stands
    static int dbRound = -1000, dfLast = -1000;
    static int DORDER = 0;               // D4d bits: 1 the draft takes ids from 9 down (builders 0-2 last; v19g3dg: the 0-2 draft was exactly the
                                         // builder group and a far-king order pulled 13 attackers off 9 tiles from the enemy king); 2 a rat that
                                         // is in a wave skips the king-building branches
    static int DEF = 0;                  // D4d > 0: rats near the enemy king count the enemy rats within 6 tiles of it, carry the count home and
                                         // squeak it to our king (T_EDEF); the king's need = max(GATHER, 2 x army + 2, guards x DEF / 10), cap 31,
                                         // written in A_EARMY bits 5..9; the rally waits for that many; the king orders an attack / finish only if
                                         // ours x ATK_FRAC / 100 >= need (v19g3dg: waves of 6 against 8-24 guards)
    static int ATK_FRAC = 35;            // D4d: share of our rats a wave can count on (v19g3dg: rats within 15 of the rally with no cheese at the
                                         // order were 17-60% of ours, about 40% typical)
    static int GA_IDLE = 0;              // D4d > 0: a rat waiting at the rally gives up when no new rat has come for this many rounds
    static boolean GA_BFS = false;       // D4d: while waiting, plan the path to the target (BFS, dirt dug); after the go walk it from the start
                                         // (v19g3dg wallsofparadis: attackers bounced 20 rounds in a walled corner before NAV_FAST switched)
    static int kDef = 0, kDefR = -1000, kNeed = 0;
    static int edN = 0, edR = -1000, edRep = -1000;
    static int gaNewR = -100;
    static final int T_EDEF = 14;
    static int WAR_CATHOME = 0;          // D5a > 0: at war a cat hunter goes only for a cat within this many tiles of one of our kings (or 6 of its
                                         // mine); others are left to chew on the enemy (v19g3dg: at war, 2.1 of our rats died next to a cat per 100
                                         // rounds of econ mode, 0.44 during attack orders when nobody hunts; 6.5 hunters + 11.5 others per game)
    static int STAGE = 0;                // D4e > 0: a gathered attacker within STAGE_D tiles of the target counts the enemy rats within 6 of the
                                         // target (and hears HOLD squeaks) against our group (allies within 5, at least the head count at the go);
                                         // with us x 10 < guards x STAGE it holds where it is and squeaks HOLD, so the next groups pile up behind it;
                                         // past HOLD_T rounds it goes back to work (DEF reports hardly reached our king)
    static int STAGE_D = 9;
    static int HOLD_T = 25;
    static int hdStart = -1, hdLast = -100, hdG = 0, hdGR = -100, gaN = 0;
    static final int T_HOLD = 15;
    static int BITE_X = 0;               // D6 > 0: at war a bite on an enemy rat or king spends this much cheese for +ceil(sqrt) damage
                                         // (2 -> 12 a bite: a rat then dies in 9 bites, not 10). The champion bites for 12 nearly always.
    static int CAT_X = 0;                // D6 > 0: a bite on a cat spends this much cheese (cat damage counts for points)
    static int BX_FLOOR = 300;           // ... only while the team pool holds at least this much
    static int BXS22 = 0;                // bits (v22b): extra cheese on a baby rat's bite of an enemy baby rat only when it pays (pool >= BX_FLOOR,
                                         // at most +BXS_CAP damage, the least cheese that gives the damage; the most any bit asks for):
                                         // 1 it has 11..10+BXS_CAP hp: kill it now; 8 the least extra that takes one bite off the bites at 10 it
                                         // still needs (100 hp: 12, then 11 x 8: 9 bites for 10 cheese), worked out again on every bite (BXS_CAPN);
                                         // 2 it sees us: enough that after its bite back (eBite) we still have more hp, so we may grab it next
                                         // turn; 4 when 2 is out of reach: enough that it cannot grab us right after our bite
    static int BXS_CAP = 4;              // +4 at most (10 cheese)
    static int BXS_CAPN = 2;             // bit 8 while two or more bites are still needed: +2 at most (2 cheese)
    static int BXS_EB = 12;              // the enemy bite we plan for until we take one (the champion spends 2 cheese a bite: 12)
    static int eBite = -1;               // the last bite this rat took: 10..17 hp lost between two of its turns that began at most one tile apart
    static MapLocation bxsLoc = null;
    static int CAT_SEEK = 600;             // D7 > 0: from this round on, a cat hunter with no fresh (60 round) sighting walks to the latest one it
                                         // knows up to CS_AGE rounds old, or to the middle when it knows none, instead of working a mine.
                                         // (v19g3 vs a sparring bot: averystrangespace 0 vs 440 cat damage, cheesebottles 830 vs 2720, kings 2-2,
                                         // both lost on points with far more cheese delivered; nobody saw a cat after round 600)
    static int CS_AGE = 400;
    static int OS_SIDE = 1;              // F1 > 0: opening scouts 3 and 4 head for the far ends of our side (king +- 2 x the cross vector, i.e.
                                         // the two side corners on a corner start) with time 2 x distance + 20, not just king +- 1 x
                                         // (champion on averystrangespace: rats at both side-corner mines by rounds 94 / 115, 87 pickups by 400; us 152 / 356, 16)
    static int FAN = 300;                  // F1 > 0: until round FAN an explorer picks among unexplored sectors in its own direction slice (one of
                                         // the 5 compass directions facing the middle from our first king, by id) first: others count 15 tiles farther
    static int MID_FIRST = 0;            // F1c > 0: a rat born before this round explores / scouts toward the middle of the map until it has once been
                                         // MF_D tiles from our first king (then its own target as before)
    static int MF_D = 10;
    static boolean mfOut = false;
    static int CATW = 2;                 // E1 bits: 2 hunters skip the squad wait: bite a walking cat from behind / the side, back off from a
                                         // still cat and wait behind it; 8 nobody stands in front of any cat within distance^2 13 (its pounce
                                         // range on the first attack turn). Use with CAT_SAFE=7 and CW_T / CW_R.
    static int CW_T = 2;                 // rounds without a move after which a cat counts as standing still (v18: 3)
    static int CW_R = 20;                // distance^2 around a still cat nobody walks into (v18: 13, the pounce range; its vision is 17)
    static int TRAP_ALL = 0;             // E3 bits: 1 every rat (not only hunters) drops a cat trap on a cat-trail tile next to it in peace;
                                         // 2 also at war during the 100 rounds after the war began (cat traps are allowed then only for the
                                         // side that was backstabbed; the engine refuses the rest)
    static int e3War = -1;
    static int FK_HOME = 1800;              // C4 > 0: before this round no king is built next to our first one, only far ones
    static int[] kMineFoe = new int[32];     // v19 C: last round an enemy was reported within 8 tiles of board mine i
    static final int A_K3 = 18, A_K3BEAT = 19;   // v18: were A_EARMYR / A_EFRONT, written but never read
    static int kRole = 2;
    static final boolean DBG = false;
    // ======== v20 switches (notes on the v19 replays; all off = v19) ========
    static int SW_T = 30;                 // A1 > 0: a rat waiting at a king site counts our rats in the site's 3x3; when that count has not grown for
                                         // SW_T rounds and is still short of 7, it gives the site up for SW_BAN rounds (a far goal: for good)
                                         // (v19 vs v52: 2.7 frozen runs of 30+ rounds a game, minimaze 105 in one game)
    static int SW_BAN = 150;
    static int SW_LOOK = 1;              // A1 > 0: while waiting at the site, pick up cheese next to it and turn to look around
    static MapLocation swSite = null, swBanLoc = null;
    static int swBest = 0, swLast = 0, swSeen = -10, swBanUntil = -1;
    static int EXP_FIX = 1;              // A2 > 0: an explore target is the tile of its sector nearest the centre that is not known stone / dirt
                                         // (v19 aimed at the centre, often inside a wall block); reaching it (within 1) marks the sector seen;
                                         // an opening-scout point that turns out to be stone / dirt moves to the nearest open tile within 3
    static int EXP_DIRT = 0;             // A2 > 0: an exploring rat counts a dirt tile as this many extra steps (v19: 1), so it walks around a
                                         // patch when it can; it still digs straight after 8 turns of sliding along a dirt face
    static int SYMW = 3;                 // A3 bits: 1 a symmetry is ruled out when a tile we see is stone and its mirror image is not (or the other
                                         // way round); 2 once one symmetry is left (and 8+ stone tiles matched it), stone and dirt we see are copied
                                         // onto their mirror tiles if those are unknown, and older tiles are copied a column per turn
    static int[] symOk = new int[3];
    static int symCol = 0;
    static int HS_T = 20;
    static int CW = 0;                   // C1 > 0: at war the king's routine buying stops at need = max(the calm cap, min(CW_MAX, the larger of the
                                         // latest enemy group (CW_AGE rounds) and the enemies it sees, + CW_M)); with an enemy in view it buys
                                         // while our rats around it are fewer than those enemies + CW_M, stops when CW_IDLE of ours stand there
                                         // with no enemy within 3 (they cannot reach the fight), and with no enemy in view it buys no rat dearer
                                         // than CW_COST; war buying keeps the king's food (rationFloor) unless the door is short
                                         // (v19 vs awubot, open maps, rounds 1-100: we bought for 1661 and lost 22 rats, it 735 and 10)
    static int CW_M = 3;
    static int CW_AGE = 40;
    static int CW_IDLE = 5;
    static int CW_COST = 60;
    static int CW_MAX = 28;
    static int CWC = 0;                  // C2 > 0: war chest. At war, enemy king known, no alarm, no wave on and no wave ban: when our rats are short of
                                         // the attack threshold max(16, 2 x army + 6) by at most CWC_GAP, the whole gap can be paid from the pool above
                                         // the king's food (rationFloor + CWC_KEEP), its dearest rat costs at most CWC_COST and the rally point is within
                                         // CWC_DIST of the king, buy the gap at once (one burst per CWC_GAPR rounds); a bigger gap buys nothing
    static int CWC_GAP = 4;
    static int CWC_KEEP = 300;
    static int CWC_COST = 80;
    static int CWC_DIST = 20;
    static int CWC_GAPR = 150;
    static int cwcUntil = -1, cwcLast = -10000, cwcThr = 0;                // A4: turns without getting closer after which a cat hunter gives the cat up (STUCK bit 2; v19: 30, STUCK off)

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
            A_OURRATS = 20, A_NMINES = 21, A_MINES = 22, MAXM = 14,     // mines 22..35 (coarse)
            A_MINFO = 38,                                               // 38..51: workers (bits 0-3), risk (bits 4-5)
            A_KSX = 36, A_KSY = 37, A_SPARE = 52, A_KGOAL = 53,         // v13: king start (exact, +1), spare, king's target mine (coarse)
            A_SECT = 54,                                                // 54..60: explored sectors bitmap (64 bits)
            A_SITE = 61, A_K2 = 62, A_K2BEAT = 63;   // second-king site (even coords), second king loc + heartbeat
    static final int MODE_ECON = 0, MODE_DEFEND = 1, MODE_ATTACK = 2, MODE_FINISH = 3, MODE_STRIKE = 4;

    // ======== squeak message types (top 4 bits) ========
    static final int T_MINE = 1, T_ASSIGN = 2, T_CAT = 3, T_EKING = 4, T_ENEMY = 5, T_ELIM = 6, T_SECT = 7, T_TRAP = 8, T_HELP = 9, T_SITE = 10;
    static final int T_BAD = 12;          // v19 B1: "the board mine with this index is walled off"
    // ======== v20 D switches (all off = v19 / A) ========
    static int MP = 15;                   // D bits: 1 a rat near a board mine sums the cheese it sees in the mine's 9x9 spawn square and tells the king when
                                         // it is home (squeak type 0: board index, size class, round); the primary king keeps an estimate per board mine
                                         // (last report + 2.3 a round while nobody works it; never reported: 1.15 x round) and writes its class to A_MINFO
                                         // bits 7-9 (lower bounds 0 60 120 240 400 700 1100 1600); 2 choosing a mine: one whose estimate is at least MP_MIN
                                         // and covers 20 for each worker plus us, and is not on the enemy side, loses the "full" penalty and gets
                                         // min(MP_MAX, estimate / MP_DIV) off its score; 4 a rat idle at a dry mine for MP_IDLE rounds moves to such a pile
    static int MP_MIN = 100, MP_MAX = 30, MP_DIV = 12, MP_IDLE = 15, MP_VIS = 10;
    static final int[] MP_T = {0, 60, 120, 240, 400, 700, 1100, 1600};
    static int[] kPile = new int[14], kPileR = new int[14];
    static int[] obsV = new int[14], obsR = new int[14];
    static int[] mBi = new int[24];
    static int obsPend = 0, mBiRound = -1000;
    static boolean mpBest = false, myMinePile = false, mpOnly = false;
    static int LANE = 2;                 // D2 > 0: one-tile corridors (3 or fewer open tiles around us or the rat in front). We wait nose to nose
                                         // LANE+ turns with one of ours that has the right of way (it carries cheese and we do not; equal: the lower
                                         // id; or we have waited LN_TO turns), or the rat we were following turns round to face us: we back out the
                                         // way it is going, turned that way (so the rats queued behind us see it and back out first), until we can
                                         // stand aside out of the corridor, and wait there LN_WAIT turns. Wider spots keep the v19 YIELD rule.
    static int LN_WAIT = 6, LN_MAX = 30, LN_TO = 12;
    static int lnUntil = -1, lnWait = 0, lnFrontId = -1;
    static Direction lnDir = null, lnFrontDir = null;
    // ======== v20 B switches (the kings; all off = D) ========
    static int FOOD = 0;                 // B2 bits: 1 food alarm (the pool plus FD_H rounds of income minus upkeep would not feed our kings, or
                                         // under FD_LOW rounds of food are left; held FD_HOLD rounds): no attack / strike wave (below FD_LOW no
                                         // finish either), no new king, no routine rat buying (the door still), cat hunters work mines (board
                                         // bit 128); 2 with few rats (cost <= FD_COST) and no alarm for 30 rounds the king still buys miners
                                         // while FD_KEEP rounds of food stay in the pool (v19 diamond: 4 rats, pool under reserve(), none bought)
    static int FD_H = 250, FD_LOW = 100, FD_COST = 30, FD_KEEP = 30, FD_HOLD = 40;
    static boolean kFood = false, kFoodLow = false, food = false;
    static int kFoodUntil = -1;
    static int SITE_CAT = 3;             // B1 bits: 1 a builder with a cat within 18 (dist^2) of it or 13 of the site leaves the site to the cat
                                         // rules this turn; a cat by the site bans it SW_BAN rounds (v19 / A: builders stood till cats killed
                                         // them); 2 at war, 2+ enemy rats within 4 tiles of the site ban it too
    static int QS = 8;                   // B1 > 0: builders are the rats nearest the site: any rat within QS + (rounds since it saw this site or
                                         // far goal) / QS_RATE tiles of it, at most QS_MAX (v19: 3 rats in 10 by id from anywhere, others within 8)
    static int QS_RATE = 4, QS_MAX = 20;
    static int qsSince = 0;
    static MapLocation qsLoc = null;
    static int SITE2 = 0;                // B5 bits: 1 far mine pick: centre / corner mines first, piles count, the enemy half is fine SB_EK+
                                         // from their king, enemies seen there rule a mine out only when more than SB_FOE + our workers;
                                         // 2 builders: a rat at the site that can become king does so even with enemies in sight, and
                                         // enemies by the site stop the build only while they match our rats there (SB_HOLD rounds in a row
                                         // ban it SB_BAN rounds); 4 gathering: the call radius grows every SB_QRATE rounds up to SB_QMAX and
                                         // a waiting rat gives the site up only at the full radius; 8 cat paths: the king keeps a map of the
                                         // cats it hears of, rats bring home the rounds they saw a cat (and how many enemy rats) by a board
                                         // mine with its pile report, and far mines (and near sites) where cats keep coming are skipped
                                         // (kings20 12-20: new kings dead in 300 rounds mostly cat kills; cat 30+ rounds there before: 32-39%
                                         // dead, none: 0-6%; income follows the cheese lying near (300+: ~1000 a 100 rounds, <50: ~300-400))
    static int SB_FOE = 3;
    static int SB_EK = 10;
    static int SB_CC = 15;
    static int SB_DIST = 4;
    static int SB_PILE = 40;
    static int SB_FOEW = 3;
    static int SB_HOLD = 10;
    static int SB_BAN = 30;
    static int SB_QRATE = 2;
    static int SB_QMAX = 30;
    static int SB_CATN = 3;
    static int SB_CK = 8;
    static int SB_PCAP = 30;
    static int SB_KD = 5;
    static int SB_CATW = 6;
    static int[] kMineFoeN = new int[32], kMineFoeNR = new int[32];
    static int[] kCatG = new int[256], kCatGR = new int[256];
    static int sbBadN = 0, sbBadR = -10;
    static int[] kMineCatN = new int[32], kMineCatR = new int[32];
    static int[] obsCatR = new int[14], obsFoeN = new int[14], obsFoeR = new int[14];
    static int cmnLast = -100, cmnN = 0;
    static int KPTS = 0;                 // E1 > 0: extra kings before the cutoff for the points finish (see above)
    static int KP_N = 4;                 // most kings with the extras (the first king counts)
    static int KP_FROM = 1000;
    static int KP_TO = 1190;
    static int KP_POOL = 300;
    static int KP_RATS = 16;
    static boolean kPts = false;
    static MapLocation kPtsLast = null;
    static int kSiteN = 0;
    static int K45 = 0;                  // E3 > 0: kings 4 and 5 at far mines (see above)
    static int K45_FROM = 500;
    static int K45_SPARE = 600;
    static int kGoalN = 0, kK45i = 0;
    static MapLocation[] kK45 = new MapLocation[2];
    static int SQ = 0;                   // E2 bits (see above): 1 king squads for far goals, 2 the far goal's call radius stays QS
    static int SQ_N = 9;                 // ... squad size (7 become the king, 2 spare)
    static int SQ_MT = 40;               // ... the squad leaves after this many rounds of muster with whatever it has
    static int SQ_FLOOR = 100;           // ... squad rats are bought while the pool keeps this + 100 a king
    static int SQ_COST = 100;            // ... and a rat costs at most this
    static int SQ_T = 60;                // ... a walking squad's goal holds (rounds since it left) 3 rounds a tile + this
    static int SQ_BAN = 400;             // ... a goal that timed out: that mine is banned this long
    static int SQ_REPICK = 10;           // ... and the next goal comes this many rounds later
    static int SQ_ABORT = 3;             // ... this many enemy rats at the king while it musters: no squad for that goal
    static MapLocation sqGoal = null;
    static int sqStart = -1, sqN = 0, sqGo = -1, sqKey = 0, sqBits = 0;
    static boolean sqMem = false;
    static int[] kSqBan = new int[MAXM];
    static int NAVBG = 7;                // A4 bits (see above): 1 grow the path search after the turn, 2 row band, 4 keep it for a near new target
    static int NAV_BGM = 1500;           // ... bytecodes kept back at the end of the turn
    // ======== v21 switches (all off = v20f) ========
    static int SITE3 = 0;                // K1 bits: the far-goal (next king) pick. 1: rats carry the enemy rats they see by a board mine home with
                                         // their pile report in peace too (v20: only cat paths, and only with SITE2 8); the king counts sightings
                                         // per mine (10+ rounds apart, the last 200 rounds) from those, T_ENEMY and its own eyes; a mine with a
                                         // fresh group (S3_GRP+ enemy rats within 40 rounds, more than our workers there) is skipped, otherwise
                                         // each sighting costs S3_FW (up to 4); a mine closer than S3_EKD to the enemy start costs S3_EKW a tile;
                                         // gain counts only the mines on our side (v20 also counted the enemy's mirror mines, so midline mines
                                         // won); a fresh pile report gives a little (pile / S3_PILE, at most S3_PCAP); 15+ tiles from our other
                                         // kings gives S3_KD. 2: a king of ours that died (not of hunger) marks its place contested: mines within
                                         // 6 cost S3_DW for S3_DT rounds, only 5 once our rats work it again (2+) and no enemy came for S3_RES rounds
                                         // (v20 data 12-20: kings built where enemy rats came in the 100 rounds before died 31-60% vs 3%,
                                         // keepout B (19,46) built 7 times died 5 while (3,3) and (12,3) stayed empty)
    static int S3_FW = 8;
    static int S3_GRP = 3;
    static int S3_EKD = 32;
    static int S3_EKW = 1;
    static int S3_PILE = 60;
    static int S3_PCAP = 15;
    static int S3_KD = 5;
    static int S3_DT = 2000;
    static int S3_DW = 30;
    static int S3_RES = 80;
    static int[] s3FoeC = new int[MAXM], s3FoeN = new int[MAXM], s3FoeR = new int[MAXM];
    static boolean s3W2 = false, s3W3 = false;
    static MapLocation s3L2 = null, s3L3 = null;
    static MapLocation[] s3Dead = new MapLocation[4];
    static int[] s3DeadR = new int[4];
    static int s3DeadI = 0;
    static int DEF21 = 0;                // C1 bits: 1 our king is being bitten (an enemy rat next to its body): the king flags it on the board
                                         // (A_ALARMN bit 6, its health / 80 in bits 7-9); a rat with more than DF_HP health within DF_R2
                                         // (DF_R2H while the king has DF_HPB x 80 health or less) and no enemy rat within 2 tiles drops what it
                                         // is doing (mining, scouting, attacking the enemy king, hunting cats) and walks to the biter
                                         // (v20 data 12-20: in the 30 rounds before a king of ours died 36-43% of the rounds had none of our
                                         // rats within 3 tiles of it; the enemy had 4.4 of its own by its dying king)
    static int DF_HP = 20;
    static int DF_R2 = 400;
    static int DF_R2H = 900;
    static int DF_HPB = 4;
    static int MICRO21 = 1;              // C2 bits: 1 holding an enemy rat: score each throw by where it stops (8 tiles: wall / dirt / robot hit
                                         // 50-4k damage at tile k, flying into a cat kills it, falling off the map or landing only 10; own rats
                                         // and kings count against), step first when that opens a better throw, carry it up to MC_HOLD rounds to a
                                         // better spot, and use the turn the throw is not ready to walk there (v20f: tiles 2-4 only, edge = wall,
                                         // threw as soon as it could; 46% of v19's throws only did the 10 of a landing).
                                         // 2 at war, with an enemy rat to fight: one plan per turn over stay + 8 steps x the facing we end with x
                                         // bite / grab (here or after the step): each enemy rat that can stand next to us next turn on a tile we
                                         // do not see (or with more health than ours) costs MC_GW, one that can only bite MC_BW; grabbing one
                                         // takes it off that list (v20 data 12-20: 51-57% of the grabs on our rats came from behind)
    static int MC_GW = 30;
    static int MC_BW = 5;
    static int MC_GV = 45;
    static int MC_AW = 8;
    static int MC_TOK = 30;
    static int MC_HOLD = 4;
    static boolean DG21 = false;         // indicator strings for MICRO21 (M21 / M21X / C21 lines: bytecodes left, the plan)
                                         // MICRO21 bit 8: keep v20f's flankGrab (grab now / step behind one and grab) ahead of the bit-2 plan
    static int MC_UNS = 12;               // bit 1: a throw whose first tile we cannot see now costs this (item 50: ~40% of throw turns threw nothing)
    static int MC_KGW = 30;              // bit 2: MC_GW while the enemy we fight is within 2 tiles of our king
    static int MC_KAW = 2;               // bit 2: approach weight x this while the enemy we fight is within 2 tiles of our king
    static int MC_SUPP = 100;            // bit 2: MC_GW (in %) when we have at least as many rats as they have within 3 tiles
    // ======== v22 switches (all off = v21) ========
    static int KC22 = 0;                 // bits (v21 replay 1 and 6: a cat clawed our king for 90 / 55 rounds while it bit back, pool 3,000 / 9,000).
                                         // A walking cat claws whatever blocks its next step, so a king in its path is clawed until it leaves.
                                         // 1: the king steps out of the band the cat's 2-wide body sweeps along its facing (and out of its reach),
                                         // any step that beats standing, the way it started kept 16 rounds; 2: the king's action goes to spawning
                                         // and traps first, the bite on the cat last; 4: a king being clawed spawns (cost <= KC_COST, pool after
                                         // > KC_POOL) on its far side from the cat
    static int KC_STAY = 20;             // bit 1: standing still while being hurt costs this
    static int KC_KEEP = 6;              // bit 1: keep going the way we started (within 45 degrees) for 16 rounds
    static int KC_COST = 150;
    static int KC_POOL = 600;
    static int TRAP22 = 0;               // bits (v21: 31% of the traps placed by a walking cat went behind it, 112 rounds a game with all 10 out):
                                         // 1 a rat by a walking cat traps only a tile it will step over (1.5-4.5 tiles ahead of its centre along its
                                         // facing, within 1.5 of its line; 1 once 8 are out), none by a still cat, no trail traps while it sees one;
                                         // 2 trail traps (no cat in sight) only while fewer than TR_KEEP are out
    static int TR_KEEP = 7;
    static int KDIG22 = 0;               // 1 (v21: the king never dug in 300 rounds, 4.8 for the 6th): a king walking to its mine whose steps that
                                         // way are all blocked by dirt (no wall) digs the dirt (5 cheese, its action) when the pool >= KD_POOL
    static int KD_POOL = 120;
    static int THR22 = 0;                // bits, throws (MICRO21 1): 1 into our own rat is worth it when the thrown one dies and ours lives (ours
                                         // loses 3/4 dmg, all of dmg when the thrown one lives); a stunned enemy is worth TH_FOL a rat of ours next to
                                         // where it stops (up to 3); 2 near our king (thrower within 4) worth TH_KW a tile it ends up further from the
                                         // king (-3..8); 4 a landing (8 tiles flown, no hit) is worth TH_LAND instead of 10 (out for ~4 rounds; under MC_TOK so we still wait for a hit)
    static int TH_FOL = 10;
    static int TH_KW = 4;
    static int TH_LAND = 25;
    static int BITE22 = 0;               // bits (lab 12-20: by a bitten king 26% of our rats next to an enemy rat did nothing): 1 a rat answering the
                                         // king's help call first bites an enemy rat it can bite now; 2 a fighting rat that has not bitten at the end
                                         // of its fight turn bites any enemy rat it can
    static int NAV_TOL = 2;              // ... a new target within (distance to it / NAV_TOL) tiles of the old one keeps the search
    static int bgUse = -10, bgKind = 0, bfsLo = 0, bfsHi = 0;
    static int KCAT = 3;                 // B4 bits: 1 a cat near the king: step to the tile furthest off the line it walks (its facing), then
                                         // behind it, then away; 2 a cat walking at the king within 20 (dist^2): dirt on its path 2-4 steps ahead
    static int KH_R2 = 32;                // B3: a rat answers the king's help squeak (heard within 4 tiles of the king) from within this dist^2 of
                                         // the biter; beyond 8 it walks there (v15: 8, one step next to it)
    static int XF = 0;                   // D > 0: a rat for which every known mine has its hands (and none has a pile) explores sectors nobody has seen
                                         // instead, if its id is a multiple of XF; once every sector is seen it joins a mine as before
    static int[] mBadUntil = new int[24];
    static MapLocation badReport = null;
    static int[] kBadRound = new int[MAXM];
    /** v19 B1: one of our own mines near m is dropped for now. */
    static boolean badLocal(MapLocation m) {
        for (int j = 0; j < nMines; j++) if (mBadUntil[j] > round && Math.abs(mines[j].x - m.x) <= 1 && Math.abs(mines[j].y - m.y) <= 1) return true;
        return false;
    }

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
                if (BKD23 != 0) { bkN = 0; bkR0 = round; }
                if (STD23 != 0) st23M = 0;
                if (rc.getType().isRatKingType()) runKing();
                else runRat();
                bk(14);
                if (STD23 != 0 && st23M != 0) rc.setIndicatorString("ST " + st23M);
                if ((PRE23 & 1) != 0 && rmH == null && !rc.getType().isRatKingType()) pre23();
                if ((NAVBG & 1) != 0 && round - bgUse <= 1 && !rc.getType().isRatKingType()) navBg();   // A4
                bk(15);
                if (BKD23 != 0 && rc.getRoundNum() != bkR0) bkReport();
            } catch (GameActionException e) {
                // keep going
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                if (!sd23) Clock.yield();       // v22g SELF23: disintegrate() ends the robot this turn, not after one more yield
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
    static int[] kTrapRound = new int[MAXM];
    static long kSect = 0;
    static int kLastHp = -1, kLastSqueakRound = -1;
    static int kMode = MODE_ECON, kWaveStart = -1000;
    static int kFinBan = -1000, kFinOurs = 0;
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
        if (!kInit) {
            kPrimary = round <= 3; kingInit(); kRole = !kPrimary && K3 > 0 && age(rc.readSharedArray(A_K2BEAT)) <= 2 ? 3 : 2;
            if ((KPTS > 0 || K45 > 0) && !kPrimary && kRole == 3 && age(rc.readSharedArray(A_K3BEAT)) <= 2) kRole = kpAge(A_KSX) > 2 ? 4 : 5;
        }
        if (!kPrimary) {
            if (age(rc.readSharedArray(A_KBEAT)) > 3 && (kRole != 3 || age(rc.readSharedArray(A_K2BEAT)) > 3)) { kPrimary = true; rc.writeSharedArray(kRole == 3 ? A_K3BEAT : A_K2BEAT, 0); }
            else { runKing2(); return; }
        }
        if (K2_INCOME || SPAWN_PACE > 0) {   // income between our turns: deliveries (and the other king's pickups) minus other spending; upkeep added back
            int gs = rc.getGlobalCheese();
            if (kGEnd >= 0) kIncAcc += gs - kGEnd + 2 * nKings;
            if (round % 10 == 0) { kInc[(round / 10) % 10] = kIncAcc; kIncAcc = 0; }
        }
        nKings = (age(rc.readSharedArray(A_K2BEAT)) <= 5 ? 2 : 1) + (K3 > 0 && age(rc.readSharedArray(A_K3BEAT)) <= 5 ? 1 : 0) + (KPTS > 0 || K45 > 0 ? kpN() : 0);
        rc.writeSharedArray(A_KX, me.x + 1);
        rc.writeSharedArray(A_KY, me.y + 1);
        rc.writeSharedArray(A_KBEAT, stamp());
        if (rc.readSharedArray(A_KSX) == 0) { rc.writeSharedArray(A_KSX, kStart.x + 1); rc.writeSharedArray(A_KSY, kStart.y + 1); }

        kingReadSqueaks();

        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null, enemy = null;
        int enemiesNear = 0;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
                kNoteCat(ri.getLocation(), round);
            } else if (ri.getTeam() != us) {
                if (ri.getType().isRatKingType()) { kEk = ri.getLocation(); kEkRound = round; }
                if ((KING_LOS & 1) != 0 && !kReach(ri.getLocation())) continue;
                enemiesNear++;
                if (enemy == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(enemy.getLocation())) enemy = ri;
            }
        }
        boolean war = !rc.isCooperation();
        if (enemy != null && war) {
            kAlarmRound = round;
            rc.writeSharedArray(A_ALARM, stamp());
            rc.writeSharedArray(A_ALARMLOC, enc(enemy.getLocation()));
            rc.writeSharedArray(A_ALARMN, Math.min(1023, enemiesNear));
            if (enemiesNear >= kArmy || round - kArmyRound > 30) { kArmy = enemiesNear; kArmyRound = round; kFront = enemy.getLocation(); }
            if (FK > 0) kNoteFoe(enemy.getLocation(), round);
            if ((SITE2 & 1) != 0) kNoteFoeN(enemy.getLocation(), round, enemiesNear);
        }
        if ((SITE3 & 1) != 0 && enemy != null) s3FoeAt(enemy.getLocation(), round, enemiesNear);
        if ((SITE3 & 2) != 0) s3Track();
        if (KHELP != 0 && war) kingHelp(near, cat);

        // ---- fight at the door ----
        if (KING_DEF && war && enemy != null && rc.isActionReady() && !kTrappedLast && rc.getNumberRatTraps() < 25
                && rc.getGlobalCheese() > Math.max(300, rationFloor() / 2) && me.distanceSquaredTo(enemy.getLocation()) <= 25) {
            MapLocation el = enemy.getLocation();
            MapLocation bt = null;
            int bd = Integer.MAX_VALUE;
            for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
                if (Math.abs(dx) < 2 && Math.abs(dy) < 2) continue;
                MapLocation t = me.translate(dx, dy);
                int dd = t.distanceSquaredTo(el);
                if (dd < bd && rc.canPlaceRatTrap(t)) { bd = dd; bt = t; }
            }
            if (bt != null) { rc.placeRatTrap(bt); kTrappedLast = true; }
        } else kTrappedLast = false;
        if (KDEF23 != 0 && war && rc.isActionReady()) kingDef23(near);
        if (KSPAWN_FIRST > 0 && war && enemy != null && rc.isActionReady()) {
            int c = rc.getCurrentRatCost();
            if (c <= KSF_COST && rc.getGlobalCheese() - c > KSF_FLOOR) {
                if (KING_FRONT) kingSpawnNear(enemy); else kingSpawn(enemy.getLocation().directionTo(me));
            }
        }
        if (KBITE && war && rc.isActionReady()) {
            RobotInfo kb = null;
            for (RobotInfo ri : near) {
                if (ri.getType().isCatType() || ri.getTeam() == us) continue;
                if ((kb == null || ri.getHealth() < kb.getHealth()) && canBiteRobot(ri)) kb = ri;
            }
            if (kb != null) biteRobot(kb, rc.getGlobalCheese() > 2000 ? 16 : rc.getGlobalCheese() > 800 ? 9 : 0);
        }
        if (war && enemy != null && rc.isActionReady() && (CW == 0 || cwDoor(near, enemiesNear))) {
            int c = rc.getCurrentRatCost();
            if (c <= 200 && rc.getGlobalCheese() - c > (RATION == 1 ? Math.max(150, rationFloor() / 2) : 150)
                    && ((PACE24 & 1) == 0 || pcOk(c, rc.getGlobalCheese()))) {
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
        if (cat != null && STYLE != 2 && (KC22 & 2) == 0 && rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
        boolean hurt = kLastHp >= 0 && rc.getHealth() < kLastHp;
        kLastHp = rc.getHealth();
        if ((KC22 & 1) != 0 && cat != null && (me.distanceSquaredTo(cat.getLocation()) <= 34 || hurt)) kingEscapeCat(cat, hurt);
        else if (cat != null && (me.distanceSquaredTo(cat.getLocation()) <= 25 || hurt)) { if (KCAT > 0) kingDodgeCat(cat); else kingMoveAway(cat.getLocation()); }
        if ((KC22 & 4) != 0 && cat != null && hurt && rc.isActionReady()) kcSpawn(cat);

        int gPick = rc.getGlobalCheese();
        for (int kdx = -1; kdx <= 1; kdx++) for (int kdy = -1; kdy <= 1; kdy++) { MapLocation kl = me.translate(kdx, kdy); if (rc.canPickUpCheese(kl)) rc.pickUpCheese(kl); }
        if (K2_INCOME || SPAWN_PACE > 0) kIncAcc += rc.getGlobalCheese() - gPick;

        // ---- decide the plan ----
        kingDecideMode(war);
        // austerity: cheese running low and not coming in -> stop optional spending (traps, extra rats)
        if (round % 10 == 0) {
            int old = kGHist[(round / 10) % 6];
            kGHist[(round / 10) % 6] = rc.getGlobalCheese();
            int net = rc.getGlobalCheese() - old;
            kAusterity = round > 100 && rc.getGlobalCheese() < 900 && net < 0;
        }

        if (KING_DIG && rc.isActionReady()) kingDigOut();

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
        if (war && cost <= 120 && g - cost > (WAR_SPAWN == 1 && nKings < 2 && ratsEst >= 16 && round <= 1150 && !kAusterity ? 760 : 500)) want = true;
        if (war && enemy != null && cost <= 200 && g - cost > (RATION == 1 ? Math.max(150, rationFloor() / 2) : 150)) want = true;
        if (RATION == 1 && war && g - cost <= rationFloor() && !(enemy != null && g - cost > Math.max(150, rationFloor() / 2)) && ratsEst >= 6) want = false;
        if (WAR_CAP > 0 && war && want && ratsEst >= WAR_CAP && g - cost <= WC_POOL && !(enemy != null && me.distanceSquaredTo(enemy.getLocation()) <= WC_NEAR)) want = false;
        if (OPEN_CAP > 0 && !war && want && round < OC_UNTIL && ratsEst >= OPEN_CAP && k2Inc() < OC_INC && g - cost <= upkeepNeed() + 1500) want = false;
        if (STYLE == 3 && cost > 40 && !(war && enemy != null)) want = false;
        if (LATE_KING && kLate && kSite != null && ratsEst < 10 && cost <= 50 && g - cost >= 110) {
            if (rc.isActionReady()) kingSpawn(me.directionTo(kSite));
        }
        if (CROWD && round % 10 == 0 && round >= CROWD_FROM) {
            int idle = 0;
            for (RobotInfo ri : near) if (ri.getTeam() == us && ri.getType() == UnitType.BABY_RAT && ri.getRawCheeseAmount() == 0) idle++;
            kCrowd = idle >= 8 ? kCrowd + 1 : idle < 6 ? 0 : kCrowd;
        }
        if (CROWD && want && kCrowd >= 3 && !(war && enemy != null)) want = false;
        if (SPAWN_PACE > 0 && want && !war && g - cost <= upkeepNeed() + 1500) {
            int inc = 0;
            for (int v : kInc) inc += v;
            if (ratsEst >= SPAWN_PACE + Math.max(0, inc) / PACE_DIV) want = false;
        }
        if (K2_SAVE && want && nKings < 2 && round >= K2_FROM && round <= 1150 && ratsEst >= K2_RATS && g - cost < K2_POOL + 20 && !kAusterity
                && !(war && (enemy != null || round - kAlarmRound <= 30)) && k2Inc() >= K2_INC) want = false;   // v18: save up for the second king
        if (MIN_RATS > 0 && !want && cost <= MIN_COST && g - cost >= (cost <= 10 ? MIN_RATS : MIN_FLOOR)) want = true;   // v17: never sit on cheese with nobody to fetch more
        if (ECAP > 0 && want) {
            boolean threat = war && (enemy != null || round - kAlarmRound <= ECAP_ALARM || (kArmy >= ECAP_ARMY && round - kArmyRound <= 60));
            boolean close = kEk != null && kStart != null && cheb(kStart, kEk) <= ECAP_CLOSE;
            int capNow = round < ECAP_UNTIL ? ECAP : ECAP + (round - ECAP_UNTIL) / Math.max(1, ECAP_RAMP);
            if (!threat && !close && ratsEst >= capNow && g - cost < ECAP_RICH) want = false;
        }
        if (CW > 0 && war && want) want = cwWant(cost, g, ratsEst, enemy, enemiesNear, near);
        if (CWC > 0 && war && !want) want = cwChest(cost, g, ratsEst);
        if (FOOD > 0 && kFood) {
            if ((FOOD & 1) != 0 && want && !(war && enemy != null)) want = false;
            if ((FOOD & 2) != 0 && !want && cost <= FD_COST && !(war && round - kAlarmRound <= 30) && g - cost >= 2 * nKings * FD_KEEP + 10) want = true;
        }
        if ((SQ & 1) != 0 && sqGoal != null && (sqGo == -1 || (sqGo >= 0 && round <= sqGo + 1))) {   // E2: muster: newborns join the squad
            if (sqGo == -1 && sqN < SQ_N && rc.isActionReady() && cost <= SQ_COST && g - cost >= SQ_FLOOR + 100 * nKings) {
                kingSpawn(me.directionTo(sqGoal));
                if (!rc.isActionReady()) sqN++;
            }
            if (!(war && enemy != null)) want = false;
        }
        if ((PACE24 & 1) != 0 && war && want && !pcOk(cost, g)) want = false;
        if ((PACE24 & 2) != 0 && war && !want && cost <= PC_COST && g - cost > PC_FLOOR) want = true;
        if ((KSAFE24 & 2) != 0 && war && enemy != null && rc.isActionReady() && want) { ksSpawn(enemy); want = false; }
        if (rc.isActionReady() && want) kingSpawn(OPEN_SCOUT == 1 && round < 40 ? osDir()
                : ((KHELP & 4) != 0 && !war && round < 60 && kEk != null && cheb(kStart, kEk) <= 10) ? me.directionTo(kEk) : null);

        // ---- cat traps during peace: cats have to walk through them to reach us; cheap cat damage ----
        if (cat != null) kRecordTrail(cat.getLocation());
        if (rc.isActionReady() && (rc.isCooperation() || CAT_WINDOW) && rc.getNumberCatTraps() < 10 && !kAusterity && STYLE != 2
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

        if ((KC22 & 2) != 0 && cat != null && STYLE != 2 && rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
        if (SECOND_KING) kingSite(war, ratsEst);
        kSquad(war, enemiesNear);
        kingWriteBoard(ratsEst);
        if (KING_MINE == 1 && cat == null) kingGoMine(war, enemy);
        if (KING_MINE == 2 && cat == null) kingGoMine2(war, enemy, enemiesNear);
        if (!BC_FIX) rc.setIndicatorString("mode=" + kMode + " g=" + g + " rats~" + ratsEst + " army=" + kArmy + " ek=" + kEk + " mines=" + kMines);
        if (K2_INCOME || SPAWN_PACE > 0) kGEnd = rc.getGlobalCheese();
    }

    static int kGEnd = -1, kIncAcc = 0, kTrip8 = 0, kTripN = 0, ktPrevRaw = 0, ktPick = -1, ktTrip = -1;
    static int[] kInc = new int[10];
    /** v16 K2_INCOME: the income of the last 100 rounds feeds two kings (4 a round, 3 will do), or the pool alone feeds them for 600 rounds. */
    /** v20 E1: heartbeat age of king 4 (A_KSX) or 5 (A_KSY), kept in bits 6-9 as round % 15 + 1 (0 = never). */
    static int kpAge(int slot) throws GameActionException {
        int v = rc.readSharedArray(slot) >> 6;
        return v == 0 ? 99 : ((round % 15) + 1 - v + 15) % 15;
    }
    static int kpN() throws GameActionException { return (kpAge(A_KSX) <= 5 ? 1 : 0) + (kpAge(A_KSY) <= 5 ? 1 : 0); }
    /** v20 E1: the pool and two thirds of the last 100 rounds' income until round 2000 feed every king we have and one more. */
    static boolean kpAfford(int g) {
        int left = Math.max(0, 2000 - round);
        return g + k2Inc() * left / 150 >= 2 * (nKings + 1) * left + 200;
    }
    static boolean k2Afford(int g) {
        if (round < 110) return false;
        int inc = 0;
        for (int v : kInc) inc += v;
        int left = Math.min(600, Math.max(0, 2000 - round));
        return inc >= K2_INC || g >= 4 * left + 300;
    }
    static int k2Inc() { int inc = 0; for (int v : kInc) inc += v; return inc; }

    /** Primary king: pick a 3x3 open spot near home (even coordinates, exact on the board) for a second king. */
    static void kingSite(boolean war, int ratsEst) throws GameActionException {
        boolean k2alive = nKings >= 2;
        int g = rc.getGlobalCheese();
        boolean tripK2 = K2_TRIP > 0 && kTripN >= 6 && kTrip8 / 8 >= K2_TRIP;
        boolean ok = !k2alive && round >= (tripK2 ? 80 : K2_FROM) && round <= 1150 && g >= (tripK2 ? 450 : K2_POOL) && ratsEst >= (tripK2 ? 12 : K2_RATS) && !kAusterity
                && !(war && round - kAlarmRound <= (WAR_SPAWN == 1 ? 8 : 30)) && (!K2_INCOME || tripK2 || k2Afford(g));
        if (K3 > 0 || K2M_FROM > 0) {
            boolean calm = !(war && round - kAlarmRound <= 60) && !(war && kFront != null && round - kArmyRound <= 60 && kFront.distanceSquaredTo(me) <= 144);
            boolean terms = round <= 1150 && g >= K3_POOL && ratsEst >= K3_RATS && calm && k2Afford(g);   // (austerity flips on and off while the pool sits at the spawn floor)
            if (K3 > 0 && nKings == 2 && round >= K3_FROM && terms && (K3_INC == 0 || k2Inc() >= K3_INC || g >= K3_RICH)) ok = true;
            if (K2M_FROM > 0 && nKings == 1 && round >= K2M_FROM && terms) ok = true;
            if (K45 > 0 && nKings >= 3 && nKings < 5 && round >= K45_FROM && terms && k2Inc() >= 200 * (nKings + 1) + K45_SPARE) ok = true;   // E3
        }
        kLate = LATE_KING ? lateKingOk(k2alive, g) : (!k2alive && round >= 1880 && g >= 120);
        if (kLate) ok = true;
        kPts = false;
        if (KPTS > 0 && kSite != null && nKings > kSiteN) kSite = null;   // E1: a king was crowned at the site: pick the next one now (not after the timeout)
        if (KPTS > 0 && !ok && !kLate && nKings >= 2 && nKings < KP_N && round >= KP_FROM && round <= KP_TO && g >= KP_POOL && ratsEst >= KP_RATS
                && !(war && round - kAlarmRound <= 30) && kpAfford(g)) { ok = true; kPts = true; }
        if (FK > 0 && K2_FAR > 0 && kGoal != null && !kLate) {
            MapLocation k2l = age(rc.readSharedArray(A_K2BEAT)) <= 5 ? dec(rc.readSharedArray(A_K2)) : null;
            MapLocation k3l = K3 > 0 && age(rc.readSharedArray(A_K3BEAT)) <= 5 ? dec(rc.readSharedArray(A_K3)) : null;
            if (K45 > 0 && nKings < kGoalN) kGoalN = nKings;
            if ((k2l != null && cheb(k2l, kGoal) < FK) || (k3l != null && cheb(k3l, kGoal) < FK)) { kGoal = null; rc.writeSharedArray(A_KGOAL, 0); }
            else if (K45 > 0 && nKings > kGoalN && nKings >= 4) { kK45[kK45i++ & 1] = kGoal; kGoal = null; rc.writeSharedArray(A_KGOAL, 0); }   // E3: king 4/5 crowned there
            else if (!ok && g >= (sqTravK() ? 60 : 120) && round <= 1150 && round - kGoalSince <= fkTime() && !(war && round - kAlarmRound <= 30 && !sqTravK()) && nKings < (K45 > 0 ? 5 : K3 > 0 ? 3 : 2)) ok = true;
        }
        if ((FOOD & 1) != 0 && kFood && !kLate) ok = false;
        int timeout = kLate ? 45 : 120;
        if (!ok || (kSite != null && round - kSiteSince > timeout)) {
            if (kSite != null && (!k2alive || K3 > 0) && round - kSiteSince > timeout) { if (kLate || kPts) kBadSite = kSite; if (!kLate) kSiteBan = round + (kPts ? 20 : 200); }
            kSite = null;
            rc.writeSharedArray(A_SITE, 0);
            if (K2_FAR > 0 && kGoal != null) { kGoal = null; rc.writeSharedArray(A_KGOAL, 0); }
            return;
        }
        if (K2_FAR > 0 && !kLate && !kPts && kFarMode()) return;
        if (kPts && K2_FAR > 0 && kGoal != null) { kGoal = null; rc.writeSharedArray(A_KGOAL, 0); }
        if (FK_HOME > 0 && !kLate && !kPts && round < FK_HOME) { kSite = null; rc.writeSharedArray(A_SITE, 0); rc.writeSharedArray(A_SPARE, 0); return; }
        if (SITE_FIX && kLate && kSiteBan > round + 8) kSiteBan = round + 8;
        if (kSite == null && round >= kSiteBan && rc.isActionReady() == rc.isActionReady()) {
            MapLocation best = null;
            int bestS = Integer.MAX_VALUE;
            MapLocation goal = kMines > 0 ? new MapLocation(kMineX[0], kMineY[0]) : new MapLocation(W / 2, H / 2);
            MapLocation ok2 = K3 > 0 && age(rc.readSharedArray(A_K2BEAT)) <= 5 ? dec(rc.readSharedArray(A_K2)) : null;
            MapLocation ok3 = K3 > 0 && age(rc.readSharedArray(A_K3BEAT)) <= 5 ? dec(rc.readSharedArray(A_K3)) : null;
            for (int dx = -5; dx <= 5; dx++) for (int dy = -5; dy <= 5; dy++) {
                MapLocation c = me.translate(dx, dy);
                if (!SITE_FIX && ((c.x & 1) != 0 || (c.y & 1) != 0)) continue;
                int d2 = me.distanceSquaredTo(c);
                if (d2 < 9 || d2 > (kLate && LATE_KING ? 20 : 13)) continue;
                if ((kLate || kPts) && kBadSite != null && c.equals(kBadSite)) continue;
                if (kPts && kPtsLast != null && cheb(kPtsLast, c) <= 3) continue;   // E1: not on top of the last extra king
                if ((ok2 != null && cheb(ok2, c) <= 3) || (ok3 != null && cheb(ok3, c) <= 3)) continue;   // v18: not on top of another king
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
                if ((SITE2 & 8) != 0) s += 150 * kCatTraffic(c);
                if (s < bestS) { bestS = s; best = c; }
            }
            if (best != null) { kSite = best; kSiteSince = round; kSiteN = nKings; if (kPts) kPtsLast = best; }
            else kSiteBan = round + (SITE_FIX && kLate ? 8 : 50);
        }
        if (SITE_FIX) {
            rc.writeSharedArray(A_SITE, kSite == null ? 0 : kSite.x + 1);
            rc.writeSharedArray(A_SPARE, kSite == null ? 0 : kSite.y + 1);
        } else
        rc.writeSharedArray(A_SITE, kSite == null ? 0 : enc(kSite));
    }

    static boolean kLate = false;
    static MapLocation kGoal = null;
    static int kGoalSince = 0, kGoalBan = 0;
    /** v15 K2_FAR: point the builders at a mine our rats work, 10+ tiles from home and nearer us than the enemy.
     *  They find the 3x3 spot there themselves (the king cannot see that far). Returns true while far mode is in charge. */
    /** v20 B5 SITE2 1: the most enemy rats reported within 8 tiles of each board mine lately (a count FK_QUIET rounds old is replaced). */
    static void kNoteFoeN(MapLocation l, int r, int n) {
        for (int i = 0; i < kMines; i++) {
            if (Math.abs(kMineX[i] - l.x) > 8 || Math.abs(kMineY[i] - l.y) > 8) continue;
            if (r > kMineFoeNR[i] + FK_QUIET || n > kMineFoeN[i]) kMineFoeN[i] = n;
            if (r > kMineFoeNR[i]) kMineFoeNR[i] = Math.max(1, r);
        }
    }
    /** v20 B5 SITE2 8: cat sightings (10+ rounds apart) in the 4x4-tile cells around m's cell, cells seen in the last 300 rounds. */
    static int kCatTraffic(MapLocation m) {
        int cx = m.x >> 2, cy = m.y >> 2, s = 0;
        for (int a = Math.max(0, cx - 1); a <= Math.min(15, cx + 1); a++)
            for (int b = Math.max(0, cy - 1); b <= Math.min(15, cy + 1); b++) { int ci = (a << 4) | b; if (kCatGR[ci] > 0 && round - kCatGR[ci] <= 300) s += kCatG[ci]; }
        return s;
    }
    /** v20 B5 SITE2 8: a rat at home reports a cat seen by board mine j at round cr: a new pass when 20+ rounds after the last one. */
    static void kNoteMineCat(int j, int cr) {
        if (j < 0 || j >= kMineCatN.length) return;
        if (cr > kMineCatR[j] + 20) { kMineCatN[j] = cr - kMineCatR[j] > 300 ? 1 : kMineCatN[j] + 1; kMineCatR[j] = cr; }
        else if (cr > kMineCatR[j]) kMineCatR[j] = cr;
    }
    /** v20 B5 SITE2 8: cat passes reported by board mine i, if the last one was within 300 rounds. */
    static int kMineCatT(int i) { return i < kMineCatN.length && kMineCatR[i] > 0 && round - kMineCatR[i] <= 300 ? kMineCatN[i] : 0; }
    static void kNoteFoe(MapLocation l, int r) {
        for (int i = 0; i < kMines; i++) if (Math.abs(kMineX[i] - l.x) <= 8 && Math.abs(kMineY[i] - l.y) <= 8 && r > kMineFoe[i]) kMineFoe[i] = Math.max(1, r);
    }
    /** v19 C1: pick (or keep) the far mine the next king is built at; true while one is set. */
    /** v20 E2: the far goal's squad: a new goal starts a muster (sqGo -1), which ends with go (sqGo = the round it leaves),
     *  or with no squad (-2) when enemies are about. */
    static void kSquad(boolean war, int enemiesNear) throws GameActionException {
        if ((SQ & 1) == 0) return;
        if (kGoal == null || K2_FAR == 0) { sqGoal = null; sqGo = -1; return; }
        if (sqGoal == null || !sqGoal.equals(kGoal)) {
            sqGoal = kGoal; sqStart = round; sqN = 0;
            sqGo = war && round - kAlarmRound <= 30 ? -2 : -1;
            return;
        }
        if (sqGo == -1) {
            if (war && enemiesNear >= SQ_ABORT) sqGo = -2;
            else if (sqN >= SQ_N || round - sqStart >= SQ_MT) sqGo = round + 1;   // leave next round: the last newborn still sees the muster bit
        }
    }
    /** v20 E2: our squad is on its way to the far goal. */
    static boolean sqTravK() { return (SQ & 1) != 0 && sqGoal != null && sqGo >= 0 && sqN > 0 && kGoal != null && sqGoal.equals(kGoal); }
    /** v20 E2: board bits: 256 muster (until a round after it leaves, for the last newborn), 512 go. */
    static int sqBoard() {
        if ((SQ & 1) == 0 || sqGoal == null || sqGo == -2) return 0;
        int b = 0;
        if (sqGo == -1 || round <= sqGo + 1) b |= 256;
        if (sqGo >= 0 && round >= sqGo) b |= 512;
        return b;
    }
    /** v20 E2: how long a far goal holds: FK_TIME, or for a walking squad the muster plus 3 rounds a tile plus SQ_T. */
    static int fkTime() {
        if (!sqTravK()) return FK_TIME;
        return Math.max(FK_TIME, sqGo - kGoalSince + 3 * cheb(me, kGoal) + SQ_T);
    }
    /** v21 K1 SITE3 1: an enemy sighting near board mine i (10+ rounds after the last one counts as a new one; 200 quiet rounds start over). */
    static void s3Foe(int i, int r, int n) {
        if (i < 0 || i >= MAXM) return;
        if (r > s3FoeR[i] + 10) s3FoeC[i] = r - s3FoeR[i] > 200 ? 1 : s3FoeC[i] + 1;
        if (r > s3FoeR[i] + 60 || n > s3FoeN[i]) s3FoeN[i] = n;
        if (r > s3FoeR[i]) s3FoeR[i] = r;
    }
    /** v21 K1 SITE3 1: enemy rats seen at l: every board mine within 8 tiles. */
    static void s3FoeAt(MapLocation l, int r, int n) {
        for (int i = 0; i < kMines; i++) if (Math.abs(kMineX[i] - l.x) <= 8 && Math.abs(kMineY[i] - l.y) <= 8) s3Foe(i, r, n);
    }
    /** v21 K1 SITE3 1: an enemy group sits at mine i right now (more than our workers there). */
    static boolean s3Skip(int i, int cnt) {
        return s3FoeR[i] > 0 && round - s3FoeR[i] <= 40 && s3FoeN[i] >= S3_GRP && s3FoeN[i] > Math.min(cnt, 4);
    }
    /** v21 K1 SITE3: what the new pick adds to v20's far-goal score (lower is better). */
    static int s3Score(int i, MapLocation m, MapLocation ekG, int cnt, int nki) {
        int s = 0;
        int fc = s3FoeR[i] > 0 && round - s3FoeR[i] <= 200 ? s3FoeC[i] : 0;
        s += S3_FW * Math.min(fc, 4);
        int de = cheb(m, ekG);
        if (de < S3_EKD) s += S3_EKW * (S3_EKD - de);
        if (MP > 0 && i < kPile.length && kPileR[i] > 0 && round - kPileR[i] <= 200) s -= Math.min(S3_PCAP, kPile[i] / S3_PILE);
        if (nki >= 15) s -= S3_KD;
        if ((SITE3 & 2) != 0) for (int q = 0; q < 4; q++) if (s3Dead[q] != null && round - s3DeadR[q] <= S3_DT && cheb(s3Dead[q], m) <= 6) {
            boolean resec = cnt >= 2 && round - s3DeadR[q] >= 60 && (s3FoeR[i] == 0 || round - s3FoeR[i] > S3_RES);
            s += resec ? 5 : S3_DW;
            break;
        }
        return s;
    }
    /** v21 K1 SITE3 2: the primary king notices king 2 / 3 going silent with food in the pool and marks the place. */
    static void s3Track() throws GameActionException {
        boolean a2 = age(rc.readSharedArray(A_K2BEAT)) <= 5;
        if (a2) s3L2 = dec(rc.readSharedArray(A_K2));
        else if (s3W2 && s3L2 != null && rc.getGlobalCheese() >= 20) s3AddDead(s3L2);
        s3W2 = a2;
        if (K3 > 0) {
            boolean a3 = age(rc.readSharedArray(A_K3BEAT)) <= 5;
            if (a3) s3L3 = dec(rc.readSharedArray(A_K3));
            else if (s3W3 && s3L3 != null && rc.getGlobalCheese() >= 20) s3AddDead(s3L3);
            s3W3 = a3;
        }
    }
    static void s3AddDead(MapLocation l) { s3Dead[s3DeadI & 3] = l; s3DeadR[s3DeadI & 3] = round; s3DeadI++; }
    static boolean kFarMode2() throws GameActionException {
        if (kGoal != null && round - kGoalSince > fkTime()) {
            if ((SQ & 1) != 0) {   // E2: ban that mine, take the next best one soon
                for (int i = 0; i < kMines; i++) if (kMineX[i] == kGoal.x && kMineY[i] == kGoal.y) kSqBan[i] = round + SQ_BAN;
                kGoalBan = round + SQ_REPICK;
            } else kGoalBan = round + FK_TIME;
            kGoal = null; rc.writeSharedArray(A_KGOAL, 0);
        }
        if (kGoal == null && round >= kGoalBan && Clock.getBytecodesLeft() > 6000) {
            MapLocation ekG = kEk;
            if (ekG == null) { for (int s = 0; s < 3; s++) if ((kElim & (1 << s)) == 0) { ekG = symGuess(kStart, s); break; } }
            if (ekG == null) ekG = symGuess(kStart, 0);
            MapLocation k2l = age(rc.readSharedArray(A_K2BEAT)) <= 5 ? dec(rc.readSharedArray(A_K2)) : null;
            MapLocation k3l = K3 > 0 && age(rc.readSharedArray(A_K3BEAT)) <= 5 ? dec(rc.readSharedArray(A_K3)) : null;
            int[] nk = new int[kMines];
            for (int i = 0; i < kMines; i++) {
                int x = kMineX[i], y = kMineY[i];
                int d = Math.max(Math.abs(x - me.x), Math.abs(y - me.y));
                if (k2l != null) d = Math.min(d, Math.max(Math.abs(x - k2l.x), Math.abs(y - k2l.y)));
                if (k3l != null) d = Math.min(d, Math.max(Math.abs(x - k3l.x), Math.abs(y - k3l.y)));
                if (K45 > 0) for (int q = 0; q < 2; q++) if (kK45[q] != null) d = Math.min(d, Math.max(Math.abs(x - kK45[q].x), Math.abs(y - kK45[q].y)));
                nk[i] = d;
            }
            int bs = Integer.MAX_VALUE;
            MapLocation pick = null;
            int ccR = Math.max(5, Math.min(W, H) / 4);
            boolean s1 = (SITE2 & 1) != 0;
            boolean s3 = (SITE3 & 1) != 0;
            boolean[] s3es = null;
            if (s3) {
                s3es = new boolean[kMines];
                for (int j = 0; j < kMines; j++) { MapLocation mj = new MapLocation(kMineX[j], kMineY[j]); s3es[j] = mj.distanceSquaredTo(kStart) >= mj.distanceSquaredTo(ekG); }
            }
            for (int i = 0; i < kMines; i++) {
                if (nk[i] < FK) continue;
                if ((SQ & 1) != 0 && kSqBan[i] > round) continue;
                if (MINE_BAD > 0 && kBadRound[i] > 0 && round - kBadRound[i] <= MB_GLOBAL) continue;
                int cnt = 0;
                for (int k = 0; k < 8; k++) if (kWorkerId[i][k] != 0 && round - kWorkerRound[i][k] <= 200) cnt++;
                int foeN = s1 && kMineFoeNR[i] > 0 && round - kMineFoeNR[i] <= FK_QUIET ? kMineFoeN[i] : 0;
                if (s3 ? s3Skip(i, cnt) : s1 ? foeN > SB_FOE + Math.min(cnt, 4) : (kMineFoe[i] > 0 && round - kMineFoe[i] <= FK_QUIET)) continue;
                MapLocation m = new MapLocation(kMineX[i], kMineY[i]);
                boolean catThere = false;
                for (int c = 0; c < 2; c++) if (kCat[c] != null && round - kCatRound[c] <= 60 && kCat[c].distanceSquaredTo(m) <= 49) catThere = true;
                if (catThere) continue;
                int tr = (SITE2 & 8) != 0 ? kCatTraffic(m) + kMineCatT(i) : 0;
                if (tr >= SB_CATN) continue;
                boolean eside = m.distanceSquaredTo(kStart) >= m.distanceSquaredTo(ekG);
                if (s1 ? (eside && cheb(m, ekG) < SB_EK) : (eside && (FK_FRONT == 0 || cheb(m, ekG) < FK_FRONT))) continue;
                if (kFront != null && kFront.distanceSquaredTo(m) <= 100
                        && (s1 ? (round - kArmyRound <= 60 && kArmy > SB_FOE + Math.min(cnt, 4)) : round - kArmyRound <= FK_QUIET)) continue;
                int gain = 0;
                for (int j = 0; j < kMines; j++) {
                    int dm = Math.max(Math.abs(kMineX[j] - m.x), Math.abs(kMineY[j] - m.y));
                    if (dm <= 8 && nk[j] - dm >= 5 && (s3es == null || !s3es[j])) gain++;
                }
                int sc;
                if (s1) {
                    int pe = i >= kPile.length ? 0 : kPileR[i] == 0 ? 23 * round / 20 : kPile[i] + (cnt == 0 ? 23 * (round - kPileR[i]) / 10 : 0);
                    boolean centre = cheb(m, new MapLocation(W / 2, H / 2)) <= ccR;
                    boolean corner = Math.min(m.x, W - 1 - m.x) <= ccR && Math.min(m.y, H - 1 - m.y) <= ccR;
                    // kings20: the cheese lying near and the mines a king brings closer decide its income, a king 15+ from our others
                    // earns most; centre and far corners first, but only where no cat has been coming
                    sc = cheb(m, kStart) / SB_DIST - 10 * gain - 6 * Math.min(cnt, 3) + (eside ? 8 : 0) - (tr == 0 ? (centre ? SB_CC : corner ? SB_CK : 0) : 0)
                            - Math.min(SB_PCAP, pe / SB_PILE) - (nk[i] >= 15 ? SB_KD : 0) + SB_FOEW * foeN + SB_CATW * tr;
                } else sc = cheb(m, kStart) / 2 - 10 * gain - 6 * Math.min(cnt, 3) + (eside ? 20 : 0) + 4 * tr;
                if (s3) sc += s3Score(i, m, ekG, cnt, nk[i]);
                if (sc < bs) { bs = sc; pick = m; }
            }
            if (pick == null) { kGoalBan = round + 40; return false; }
            kGoal = pick;
            kGoalSince = round;
            kGoalN = nKings;
        }
        if (kGoal == null) return false;
        rc.writeSharedArray(A_KGOAL, enc(kGoal));
        kSite = null;
        rc.writeSharedArray(A_SITE, 0);
        rc.writeSharedArray(A_SPARE, 0);
        return true;
    }

    static boolean kFarMode() throws GameActionException {
        if (FK > 0) return kFarMode2();
        if (kGoal != null && round - kGoalSince > 250) { kGoal = null; kGoalBan = round + 300; rc.writeSharedArray(A_KGOAL, 0); }
        if (kGoal == null && round >= kGoalBan) {
            MapLocation ekG = kEk != null ? kEk : new MapLocation(W - 1 - kStart.x, H - 1 - kStart.y);
            int bs = Integer.MAX_VALUE;
            for (int i = 0; i < kMines; i++) {
                MapLocation m = new MapLocation(kMineX[i], kMineY[i]);
                if (cheb(m, kStart) < 10 || m.distanceSquaredTo(kStart) >= m.distanceSquaredTo(ekG)) continue;
                int cnt = 0;
                for (int k = 0; k < 8; k++) if (kWorkerId[i][k] != 0 && round - kWorkerRound[i][k] <= 200) cnt++;
                if (cnt == 0) continue;
                int sc = cheb(m, kStart) - 6 * cnt;
                for (int c = 0; c < 2; c++) if (kCat[c] != null && kCat[c].distanceSquaredTo(m) <= 49) sc += 50;
                if (sc < bs) { bs = sc; kGoal = m; }
            }
            if (kGoal == null) { kGoalBan = round + 40; return false; }
            kGoalSince = round;
        }
        if (kGoal == null) return false;
        rc.writeSharedArray(A_KGOAL, enc(kGoal));
        kSite = null;
        rc.writeSharedArray(A_SITE, 0);
        rc.writeSharedArray(A_SPARE, 0);
        return true;
    }
    static boolean kTrappedLast = false;
    /** Cheese the war-time rat buying must leave in the pool: ~250 rounds of food for our kings (RATION=1). */
    static int cwOwn = 0, cwIdle = 0, cwRound = -1;
    /** v20 C1: our baby rats the king sees, and how many of them have no enemy rat or king within 3 tiles. */
    static void cwCount(RobotInfo[] near) {
        if (cwRound == round) return;
        cwRound = round;
        int ne = 0;
        MapLocation[] el = new MapLocation[12];
        for (RobotInfo ri : near) if (ri.getTeam() != us && !ri.getType().isCatType() && ne < 12) el[ne++] = ri.getLocation();
        int own = 0, idle = 0;
        for (RobotInfo ri : near) {
            if (ri.getTeam() != us || ri.getType() != UnitType.BABY_RAT) continue;
            own++;
            MapLocation l = ri.getLocation();
            boolean eng = false;
            for (int k = 0; k < ne; k++) if (cheb(el[k], l) <= 3) { eng = true; break; }
            if (!eng) idle++;
        }
        cwOwn = own; cwIdle = idle;
    }
    /** v20 C1: buy a rat next to the enemy at the door only while our rats around the king are fewer than the enemies it sees + CW_M,
     *  or the king lost health since its last turn. */
    static boolean cwDoor(RobotInfo[] near, int enemiesNear) {
        if (kLastHp >= 0 && rc.getHealth() < kLastHp) return true;
        cwCount(near);
        return cwOwn < enemiesNear + CW_M;
    }
    /** v20 C1: routine war buying up to the need of the front (see CW). */
    static boolean cwWant(int cost, int g, int ratsEst, RobotInfo enemy, int enemiesNear, RobotInfo[] near) {
        if (enemy != null) {
            cwCount(near);
            if (cwOwn < enemiesNear + CW_M) return true;
            if (cwIdle >= CW_IDLE) return false;
        }
        if (g - cost >= ECAP_RICH) return true;
        int army = round - kArmyRound <= CW_AGE ? kArmy : 0;
        int capNow = round < ECAP_UNTIL ? ECAP : ECAP + (round - ECAP_UNTIL) / Math.max(1, ECAP_RAMP);
        int need = Math.max(capNow, Math.min(CW_MAX, Math.max(army, enemiesNear) + CW_M));
        if (ratsEst >= need) return false;
        if (enemy == null && cost > CW_COST) return false;
        return g - cost > rationFloor();
    }
    /** v20 C2: war chest (see CWC). */
    static boolean cwChest(int cost, int g, int ratsEst) {
        if (round <= cwcUntil) return ratsEst < cwcThr && cost <= CWC_COST && g - cost > rationFloor();
        if (kEk == null || round - kEkRound >= 300 || round - kAlarmRound <= 10 || round - cwcLast < CWC_GAPR || round < kAtkBan) return false;
        if (kMode == MODE_ATTACK || kMode == MODE_FINISH || kMode == MODE_STRIKE) return false;
        int army = round - kArmyRound <= 40 ? kArmy : 0;
        int thr = Math.max(16, army * 2 + 6);
        int gap = thr - ratsEst;
        if (gap <= 0 || gap > CWC_GAP) return false;
        int price = 0, last = cost;
        for (int i = 0; i < gap; i++) { last = 10 + 10 * ((ratsEst + i) / 4); price += last; }
        if (last > CWC_COST || g - price < rationFloor() + CWC_KEEP) return false;
        MapLocation rally = new MapLocation((2 * me.x + kEk.x) / 3, (2 * me.y + kEk.y) / 3);
        if (cheb(me, rally) > CWC_DIST) return false;
        cwcThr = thr; cwcUntil = round + 3 * gap + 6; cwcLast = round;
        return true;
    }
    static int rationFloor() { return 2 * nKings * Math.min(250, Math.max(0, 2000 - round)) + 50; }
    static MapLocation kBadSite = null;
    /** Late game with one king: build the second one (kings are 50% of the score at war, 30% in peace). */
    static boolean lateKingOk(boolean k2alive, int g) {
        if (k2alive || round < 1800) return false;
        int left = 2000 - round;
        return g >= 50 + 4 * left || (round >= 1880 && g >= 120);
    }

    /** Second king: a delivery point that keeps itself alive; the primary king runs the board. */
    static void runKing2() throws GameActionException {
        if (kRole >= 4) { int sl = kRole == 4 ? A_KSX : A_KSY; rc.writeSharedArray(sl, (rc.readSharedArray(sl) & 63) | (((round % 15) + 1) << 6)); }
        else {
        rc.writeSharedArray(kRole == 3 ? A_K3 : A_K2, enc(me));
        rc.writeSharedArray(kRole == 3 ? A_K3BEAT : A_K2BEAT, stamp());
        }
        RobotInfo[] near = rc.senseNearbyRobots();
        RobotInfo cat = null, enemy = null;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) { if (cat == null) cat = ri; kRecordTrail(ri.getLocation()); }
            else if (ri.getTeam() != us && enemy == null) enemy = ri;
        }
        boolean war = !rc.isCooperation();
        if (war && enemy != null && rc.isActionReady() && canBiteRobot(enemy)) biteRobot(enemy, 0);
        if (cat != null && (KC22 & 2) == 0 && rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
        boolean k2Hurt = k2LastHp >= 0 && rc.getHealth() < k2LastHp;
        k2LastHp = rc.getHealth();
        if ((KC22 & 1) != 0 && cat != null && (me.distanceSquaredTo(cat.getLocation()) <= 34 || k2Hurt)) kingEscapeCat(cat, k2Hurt);
        else if (cat != null && me.distanceSquaredTo(cat.getLocation()) <= 25) { if (KCAT > 0) kingDodgeCat(cat); else kingMoveAway(cat.getLocation()); }
        else if (FK_PICK > 0 && !(war && enemy != null)) k2Pick(war);
        if ((KC22 & 4) != 0 && cat != null && k2Hurt && rc.isActionReady()) kcSpawn(cat);
        for (int kdx = -1; kdx <= 1; kdx++) for (int kdy = -1; kdy <= 1; kdy++) { MapLocation kl = me.translate(kdx, kdy); if (rc.canPickUpCheese(kl)) rc.pickUpCheese(kl); }
        int cost = rc.getCurrentRatCost();
        int g = rc.getGlobalCheese();
        nKings = (K3 > 0 ? 1 + (age(rc.readSharedArray(A_K2BEAT)) <= 5 ? 1 : 0) + (age(rc.readSharedArray(A_K3BEAT)) <= 5 ? 1 : 0) : 2) + (KPTS > 0 || K45 > 0 ? kpN() : 0);
        if (rc.isActionReady() && ((cost <= 60 && g - cost > reserve() * 2 + 300) || (war && enemy != null && g - cost > 300)))
            kingSpawn(enemy != null ? me.directionTo(enemy.getLocation()) : null);
        if (rc.isActionReady() && (!war || CAT_WINDOW) && rc.getNumberCatTraps() < 10 && g > upkeepNeed() / 2 + 300) kTrailTrap();
        if ((KC22 & 2) != 0 && cat != null && rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
    }

    /** v19 C3: a king that is not our first walks to the nearest mine it knows (within 6 tiles) and picks up the cheese that falls there. */
    static void k2Pick(boolean war) throws GameActionException {
        MapLocation m = null;
        int bd = 7;
        for (int i = 0; i < nMines; i++) { int d = cheb(me, mines[i]); if (d < bd) { bd = d; m = mines[i]; } }
        if (m == null) return;
        if (bd > 2) {
            if (!rc.isMovementReady()) return;
            Direction best = null;
            int bs = bd * 100 + me.distanceSquaredTo(m);
            for (Direction d : DIRS) {
                if (!rc.canMove(d)) continue;
                MapLocation n = me.add(d);
                int s = cheb(n, m) * 100 + n.distanceSquaredTo(m);
                if (s < bs) { bs = s; best = d; }
            }
            if (best != null) { rc.move(best); me = rc.getLocation(); }
            return;
        }
        kingPick(war, 0, m);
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
    /** v18 KING_LOS: an enemy that can walk straight at the king (no wall or dirt on the line), or one within 2 tiles. */
    static boolean kReach(MapLocation l) throws GameActionException {
        if (me.distanceSquaredTo(l) <= 8 || Clock.getBytecodesLeft() < 9000) return true;
        return clearLine(me, l);
    }

    static void kingSpawnNear(RobotInfo enemy) throws GameActionException {
        if ((KSAFE24 & 1) != 0) { ksSpawn(enemy); return; }
        MapLocation el = enemy.getLocation();
        Direction d = me.directionTo(el);
        if (KFACE23 == 0 && d != Direction.CENTER && rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        MapLocation best = null;
        int bestS = Integer.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
            MapLocation l = me.translate(dx, dy);
            if (!rc.canBuildRat(l)) continue;
            int s = l.distanceSquaredTo(el) * 4 + (ratSees(enemy, l) ? 3 : 0);
            if (s < bestS) { bestS = s; best = l; }
        }
        if (KFACE23 != 0) {
            Direction f = best != null ? best.directionTo(el) : d;
            if (f != Direction.CENTER && rc.getDirection() != f && rc.canTurn(f)) rc.turn(f);
        }
        if (best != null) rc.buildRat(best); else kingSpawn(d);
    }

    /** v22n KSAFE24: build a rat on a tile no enemy baby rat can reach and grab before the rat's first turn (none within KS_R),
     *  the tile nearest the enemy among those, the king turned so the rat is born facing the enemy. False when there is none. */
    static boolean ksSpawn(RobotInfo enemy) throws GameActionException {
        if (ksFail == round) return false;
        RobotInfo[] en = rc.senseNearbyRobots(-1, them);
        MapLocation el = enemy.getLocation();
        MapLocation best = null;
        int bestS = Integer.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
            MapLocation l = me.translate(dx, dy);
            if (!rc.canBuildRat(l)) continue;
            boolean bad = false;
            for (RobotInfo ri : en) if (ri.getType() == UnitType.BABY_RAT && cheb(ri.getLocation(), l) <= KS_R) { bad = true; break; }
            if (bad) continue;
            int s = l.distanceSquaredTo(el);
            if (s < bestS) { bestS = s; best = l; }
        }
        if (best == null) { ksFail = round; return false; }
        Direction f = best.directionTo(el);
        if (f != Direction.CENTER && rc.getDirection() != f && rc.canTurn(f)) rc.turn(f);
        rc.buildRat(best);
        return true;
    }

    /** v22o PACE24: may the king buy a rat at price c with g in the pool at war? */
    static boolean pcOk(int c, int g) throws GameActionException {
        if (c <= PC_COST || g - c >= PC_RICH) return true;
        if (c > PC_COST + 10) return false;
        if (pcRound != round) {
            pcRound = round;
            pcBit = false;
            for (RobotInfo ri : rc.senseNearbyRobots(8, them)) if (ri.getType() == UnitType.BABY_RAT) { pcBit = true; break; }
        }
        return pcBit;
    }

    /** v15 KHELP: an enemy rat stands next to our body (it is biting us). Our rats see only 90 degrees and often stand right
     *  beside it facing away; tell them where it is (bit 1) and call rats from further away (bit 2). */
    static void kingHelp(RobotInfo[] near, RobotInfo cat) throws GameActionException {
        RobotInfo b = null;
        int bd = 99;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType().isCatType() || ri.getType().isRatKingType()) continue;
            int d = me.distanceSquaredTo(ri.getLocation());
            if (d <= 8 && (d < bd || (d == bd && ri.getHealth() < b.getHealth()))) { bd = d; b = ri; }
        }
        if (b == null) return;
        if ((DEF21 & 1) != 0) rc.writeSharedArray(A_ALARMN, Math.max(6, rc.readSharedArray(A_ALARMN) & 63) | 64 | (Math.min(7, rc.getHealth() / 80) << 7));
        if ((KHELP & 2) != 0) rc.writeSharedArray(A_ALARMN, Math.max(6, rc.readSharedArray(A_ALARMN)));
        if ((KHELP & 1) != 0 && (cat == null || me.distanceSquaredTo(cat.getLocation()) > 64))
            rc.squeak((T_HELP << 28) | ((round & 255) << 12) | packXY(b.getLocation()));
    }

    static int kOsN = 0;
    /** Opening (review #8): each new rat is born on a different side of the king, centre-facing sides first; it then walks straight out that way. */
    static Direction osDir() {
        Direction c = me.directionTo(new MapLocation(W / 2, H / 2));
        if (c == Direction.CENTER) c = Direction.NORTH;
        int ci = 0;
        for (int i = 0; i < 8; i++) if (DIRS[i] == c) ci = i;
        int[] off = {0, 1, -1, 2, -2, 3, -3, 4};
        return DIRS[(ci + off[kOsN++ % 8] + 8) % 8];
    }

    static void kingSpawn(Direction pref) throws GameActionException {
        if (pref == null || pref == Direction.CENTER) pref = SPW25 > 0 ? spwDir() : DIRS[rand(8)];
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

    /** v22.1 SPW25: the side of the nearest mine the king knows that is not under it (distance^2 over 8), else the middle. */
    static Direction spwDir() {
        MapLocation best = new MapLocation(W / 2, H / 2);
        int bd = Integer.MAX_VALUE;
        for (int i = 0; i < kMines; i++) {
            MapLocation m = new MapLocation(kMineX[i], kMineY[i]);
            int d = me.distanceSquaredTo(m);
            if (d > 8 && d < bd) { bd = d; best = m; }
        }
        Direction d = me.directionTo(best);
        return d == Direction.CENTER ? DIRS[rand(8)] : d;
    }

    /** v14 KING_DIG: no tile of the spawn ring (distance^2 <= 8 outside our body) is passable, i.e. all dirt or wall:
     *  dig the dirt tile closest to the middle of the map so the next rat has somewhere to stand (5 cheese). */
    static boolean kingDigOut() throws GameActionException {
        MapLocation c = new MapLocation(W / 2, H / 2), best = null;
        int bs = Integer.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
            if ((dx >= -1 && dx <= 1 && dy >= -1 && dy <= 1) || dx * dx + dy * dy > 8) continue;
            MapLocation l = me.translate(dx, dy);
            if (!rc.onTheMap(l)) continue;
            if (rc.sensePassability(l)) return false;   // somewhere to spawn already (maybe just occupied)
            if (!rc.canRemoveDirt(l)) continue;
            int sc = l.distanceSquaredTo(c);
            if (sc < bs) { bs = sc; best = l; }
        }
        if (best == null) return false;
        rc.removeDirt(best);
        return true;
    }

    static int kCrowd = 0;   // v14 CROWD: consecutive 10-round checks with 8+ idle rats of ours around the king
    static int kGoBan = 0, kGoFail = 0;
    /** Review draft (lczk): walk to the nearest known mine; stop within 2 tiles. */
    static void kingGoMine(boolean war, RobotInfo enemy) throws GameActionException {
        if (!rc.isMovementReady() || kMines == 0 || round < kGoBan) return;
        if (war && (enemy != null || round - kAlarmRound <= 20)) return;
        MapLocation best = null;
        int bd = 1 << 20;
        for (int i = 0; i < kMines; i++) {
            MapLocation m = new MapLocation(kMineX[i], kMineY[i]);
            int d = cheb(me, m);
            if (d < bd) { bd = d; best = m; }
        }
        if (best == null || bd <= 2 || bd > 16) return;
        for (int i = 0; i < 2; i++)
            if (kCat[i] != null && round - kCatRound[i] <= 30 && kCat[i].distanceSquaredTo(best) <= 49) return;
        Direction go = null;
        int gs = bd * 1000 + me.distanceSquaredTo(best);
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            MapLocation n = me.add(d);
            boolean catNear = false;
            for (int i = 0; i < 2; i++)
                if (kCat[i] != null && round - kCatRound[i] <= 15 && kCat[i].distanceSquaredTo(n) <= 36) catNear = true;
            if (catNear) continue;
            int s = cheb(n, best) * 1000 + n.distanceSquaredTo(best);
            if (s < gs) { gs = s; go = d; }
        }
        if (go != null) { rc.move(go); kGoFail = 0; }
        else if (++kGoFail > 40) { kGoBan = round + 150; kGoFail = 0; }
    }

    static int[] kMineBan = new int[MAXM];
    static MapLocation kGoMine = null, kPrevPos = null;
    /** v13: walk to a safe mine of our own half (not the enemy half, no cat, no enemy army there), keep going at war
     *  unless enemies are right here; side-step around walls, give a mine up after 30 turns without progress. */
    static void kingGoMine2(boolean war, RobotInfo enemy, int enemiesNear) throws GameActionException {
        if (kMines == 0) return;
        MapLocation ekG = kEk;
        if (ekG == null) { for (int s = 0; s < 3; s++) if ((kElim & (1 << s)) == 0) { ekG = symGuess(kStart, s); break; } }
        if (ekG == null) ekG = symGuess(kStart, 0);
        int best = -1, bs = Integer.MAX_VALUE;
        for (int i = 0; i < kMines; i++) {
            if (round < kMineBan[i]) continue;
            if (MINE_BAD > 0 && kBadRound[i] > 0 && round - kBadRound[i] <= MB_GLOBAL) continue;
            MapLocation m = new MapLocation(kMineX[i], kMineY[i]);
            int d = cheb(me, m);
            if (d > 16 && (KING_FAR == 0 || d > KING_FAR || !kFarSafe(m, ekG))) continue;
            boolean catThere = false;
            for (int c = 0; c < 2; c++) if (kCat[c] != null && round - kCatRound[c] <= 30 && kCat[c].distanceSquaredTo(m) <= 49) catThere = true;
            if (catThere) continue;
            int s = d * 10;
            if (m.distanceSquaredTo(ekG) < m.distanceSquaredTo(kStart)) s += 120;
            if (war && kFront != null && round - kArmyRound <= 40 && kFront.distanceSquaredTo(m) <= 64) s += 80;
            if (s < bs) { bs = s; best = i; }
        }
        if (best < 0) { kGoMine = null; return; }
        MapLocation m = new MapLocation(kMineX[best], kMineY[best]);
        kGoMine = m;
        int d = cheb(me, m);
        if (d <= 2) { kGoFail = 0; kPrevPos = null; if (KING_PICK > 0) kingPick(war, enemiesNear, m); return; }
        if ((KDIG22 & 1) != 0 && rc.isActionReady() && !kAusterity && rc.getGlobalCheese() >= KD_POOL && !(war && (enemiesNear >= 2 || enemy != null))
                && kDigToward(m)) return;
        if (!rc.isMovementReady()) return;
        if (war && (enemiesNear >= 2 || (enemy != null && me.distanceSquaredTo(enemy.getLocation()) <= 13))) return;
        Direction go = null;
        int gs = Integer.MAX_VALUE;
        for (Direction dd : DIRS) {
            if (!rc.canMove(dd)) continue;
            MapLocation n = me.add(dd);
            if (kPrevPos != null && n.equals(kPrevPos)) continue;
            if (cheb(n, m) > d) continue;
            if (DOOR_KING && kingChoke(n) && !kingChoke(me)) continue;
            boolean catNear = false;
            for (int c = 0; c < 2; c++) if (kCat[c] != null && round - kCatRound[c] <= 15 && kCat[c].distanceSquaredTo(n) <= 36) catNear = true;
            if (catNear) continue;
            int s = cheb(n, m) * 100 + n.distanceSquaredTo(m);
            if (s < gs) { gs = s; go = dd; }
        }
        if (go != null) {
            kPrevPos = me;
            rc.move(go);
            me = rc.getLocation();
            if (cheb(me, m) < d) kGoFail = 0; else kGoFail += 4;
        } else kGoFail++;
        if (kGoFail > 30) { kMineBan[best] = round + 200; kGoFail = 0; kPrevPos = null; }
    }

    /** v22 KDIG22: of the (up to 3) steps toward the mine that bring it closer, none is open but one is blocked by dirt alone (no wall, no
     *  map edge): dig that step's dirt, a tile at a time. A step blocked only by robots, or an open one, means no digging. */
    static boolean kDigToward(MapLocation m) throws GameActionException {
        Direction d0 = me.directionTo(m);
        if (d0 == Direction.CENTER) return false;
        Direction[] ds = {d0, d0.rotateLeft(), d0.rotateRight()};
        int d = cheb(me, m);
        MapLocation dig = null;
        for (Direction dd : ds) {
            MapLocation n = me.add(dd);
            if (cheb(n, m) >= d) continue;
            MapLocation dt = null;
            boolean wall = false;
            for (int ax = -1; ax <= 1 && !wall; ax++) for (int ay = -1; ay <= 1; ay++) {
                MapLocation t = n.translate(ax, ay);
                if (Math.abs(t.x - me.x) <= 1 && Math.abs(t.y - me.y) <= 1) continue;
                if (!rc.onTheMap(t) || !rc.canSenseLocation(t)) { wall = true; break; }
                MapInfo mi = rc.senseMapInfo(t);
                if (mi.isWall()) { wall = true; break; }
                if (mi.isDirt() && dt == null) dt = t;
            }
            if (wall) continue;
            if (dt == null) return false;
            if (dig == null && rc.canRemoveDirt(dt)) dig = dt;
        }
        if (dig == null) return false;
        rc.removeDirt(dig);
        return true;
    }

    /** v18 KING_PICK: the king at its mine steps to cheese it sees nearby (staying within the mine's square) and picks it up. */
    static void kingPick(boolean war, int enemiesNear, MapLocation m) throws GameActionException {
        if (!rc.isMovementReady()) return;
        if (war && (enemiesNear > 0 || round - kAlarmRound <= 20)) return;
        for (int c = 0; c < 2; c++) if (kCat[c] != null && round - kCatRound[c] <= 15 && kCat[c].distanceSquaredTo(me) <= 64) return;
        MapLocation best = null;
        int bd = 99;
        for (MapInfo mi : rc.senseNearbyMapInfos(KING_PICK)) {
            if (mi.getCheeseAmount() <= 0) continue;
            MapLocation l = mi.getMapLocation();
            int dd = cheb(me, l);
            if (dd <= 1 || cheb(l, m) > 4) continue;
            if (dd < bd) { bd = dd; best = l; }
        }
        if (best == null) return;
        Direction dir = me.directionTo(best);
        Direction[] tryD = {dir, dir.rotateLeft(), dir.rotateRight()};
        for (Direction dd : tryD) {
            if (!rc.canMove(dd)) continue;
            MapLocation n = me.add(dd);
            if (cheb(n, m) > 3) continue;
            if (DOOR_KING && kingChoke(n) && !kingChoke(me)) continue;
            rc.move(dd);
            me = rc.getLocation();
            int g0 = rc.getGlobalCheese();
            for (int kdx = -1; kdx <= 1; kdx++) for (int kdy = -1; kdy <= 1; kdy++) { MapLocation kl = me.translate(kdx, kdy); if (rc.canPickUpCheese(kl)) rc.pickUpCheese(kl); }
            kIncAcc += rc.getGlobalCheese() - g0;
            return;
        }
    }

    /** v16 KING_FAR: a far mine is fine for the king when it lies well inside our half (3x nearer our start than the enemy's
     *  by squared distance), no alarm came in the last 60 rounds and the enemy army was not seen within 12 tiles of it in 100. */
    static boolean kFarSafe(MapLocation m, MapLocation ekG) {
        if (m.distanceSquaredTo(kStart) * 3 > m.distanceSquaredTo(ekG)) return false;
        if (round - kAlarmRound <= 60) return false;
        if (kFront != null && round - kArmyRound <= 100 && kFront.distanceSquaredTo(m) <= 144) return false;
        return true;
    }

    static final int[] RING_DX = {-2, -1, 0, 1, 2, 2, 2, 2, 2, 1, 0, -1, -2, -2, -2, -2};
    static final int[] RING_DY = {-2, -2, -2, -2, -2, -1, 0, 1, 2, 2, 2, 2, 2, 1, 0, -1};
    /** v14 DOOR_KING: would a king body centred at c plug a passage? Walk the 16 tiles just outside the body; if the
     *  open ones form two or more separate arcs, the body is what joins them (a doorway). Dirt counts as open. */
    static boolean kingChoke(MapLocation c) throws GameActionException {
        boolean[] p = new boolean[16];
        int open = 0;
        for (int i = 0; i < 16; i++) {
            MapLocation l = c.translate(RING_DX[i], RING_DY[i]);
            if (!rc.onTheMap(l)) continue;
            if (rc.canSenseLocation(l) && rc.senseMapInfo(l).isWall()) continue;
            p[i] = true; open++;
        }
        if (open == 16 || open == 0) return false;
        for (int i = 0; i < 16; i += 4) if (!p[i] && p[(i + 15) % 16] && p[(i + 1) % 16]) p[i] = true;   // diagonal steps cut corners
        int arcs = 0;
        for (int i = 0; i < 16; i++) if (p[i] && !p[(i + 15) % 16]) arcs++;
        return arcs >= 2;
    }

    /** v20 B4 KCAT: get off the cat's way (bit 1) and put dirt in front of a cat walking at us (bit 2). */
    static int k2LastHp = -1, kEscUntil = -1;
    static Direction kEscDir = null;
    /** v22 KC22 1: a walking cat claws what blocks its next step; at a waypoint it claws what it sees for 8 turns. Step the king out of the
     *  band the cat's body sweeps ahead and out of its reach; any step that beats standing is taken, the first way kept for 16 rounds. */
    static void kingEscapeCat(RobotInfo cat, boolean hurt) throws GameActionException {
        MapLocation c = cat.getLocation();
        Direction cd = cat.getDirection();
        int dx = cd.getDeltaX(), dy = cd.getDeltaY();
        if ((KCAT & 2) != 0 && rc.isActionReady() && me.distanceSquaredTo(c) <= 20 && kcHit(me, c, dx, dy) > 0 && rc.getDirt() > 0) {
            MapLocation t = c.add(cd).add(cd);
            for (int k = 0; k < 3; k++) {
                if (rc.canPlaceDirt(t)) { rc.placeDirt(t); break; }
                t = t.add(cd);
            }
        }
        if (!rc.isMovementReady()) return;
        int best = kcScore(me, c, dx, dy) - (hurt ? KC_STAY : 0);
        boolean keep = kEscDir != null && round <= kEscUntil;
        Direction go = null;
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            int s = kcScore(me.add(d), c, dx, dy);
            if (keep && (d == kEscDir || d == kEscDir.rotateLeft() || d == kEscDir.rotateRight())) s += KC_KEEP;
            if (s > best) { best = s; go = d; }
        }
        if (go == null) return;
        if (!keep) kEscDir = go;
        kEscUntil = round + 16;
        rc.move(go);
        me = rc.getLocation();
    }
    /** v22 KC22: the first of the cat's next 6 straight steps (from c along (dx, dy)) whose 2x2 body would touch a king body centred at n; 0 none. */
    static int kcHit(MapLocation n, MapLocation c, int dx, int dy) {
        if (dx == 0 && dy == 0) return 0;
        for (int k = 1; k <= 6; k++) {
            int cx = c.x + k * dx, cy = c.y + k * dy;
            if (cx + 1 >= n.x - 1 && cx <= n.x + 1 && cy + 1 >= n.y - 1 && cy <= n.y + 1) return k;
        }
        return 0;
    }
    /** v22 KC22: how good a king centre n is with the cat at c facing (dx, dy): out of its path first (sideways progress counts), then out
     *  of its claws (17 from its centre), behind its facing, further away. Half tiles from the cat's centre (c + 0.5). */
    static int kcScore(MapLocation n, MapLocation c, int dx, int dy) {
        int rx2 = 2 * (n.x - c.x) - 1, ry2 = 2 * (n.y - c.y) - 1;
        int hit = kcHit(n, c, dx, dy);
        int lat2 = Math.abs(rx2 * dy - ry2 * dx), ahead2 = rx2 * dx + ry2 * dy;
        int need = (dx != 0 && dy != 0) ? 8 : 5;
        int rr = rx2 * rx2 + ry2 * ry2;
        int s = hit == 0 ? 60 : 6 * hit + 30 * Math.min(lat2, need) / need;
        if (rr > 68) s += 20;
        if (ahead2 < 0) s += 10;
        return s + Math.min(rr, 200) / 20;
    }
    /** v22 KC22 4: a king being clawed with cheese to spare makes a rat on its far side from the cat. */
    static void kcSpawn(RobotInfo cat) throws GameActionException {
        int c = rc.getCurrentRatCost();
        if (c > KC_COST || rc.getGlobalCheese() - c <= KC_POOL) return;
        kingSpawn(cat.getLocation().directionTo(me));
    }
    static void kingDodgeCat(RobotInfo cat) throws GameActionException {
        MapLocation c = cat.getLocation();
        Direction cd = cat.getDirection();
        int dx = cd.getDeltaX(), dy = cd.getDeltaY();
        if ((KCAT & 2) != 0 && rc.isActionReady() && me.distanceSquaredTo(c) <= 20 && (me.x - c.x) * dx + (me.y - c.y) * dy > 0 && rc.getDirt() > 0) {
            MapLocation t = c.add(cd).add(cd);
            for (int k = 0; k < 3; k++) {
                if (rc.canPlaceDirt(t)) { rc.placeDirt(t); break; }
                t = t.add(cd);
            }
        }
        if ((KCAT & 1) == 0) { kingMoveAway(c); return; }
        if (!rc.isMovementReady()) return;
        int best = kdScore(me, c, dx, dy);
        Direction go = null;
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            int s = kdScore(me.add(d), c, dx, dy);
            if (s > best) { best = s; go = d; }
        }
        if (go != null) { rc.move(go); me = rc.getLocation(); }
    }
    /** v20 B4: how good a king centre n is with the cat at c walking (dx, dy): off its line first (diagonal facings count ~1.4x), behind it, away. */
    static int kdScore(MapLocation n, MapLocation c, int dx, int dy) {
        int rx = n.x - c.x, ry = n.y - c.y;
        int lat = Math.abs(rx * dy - ry * dx), ahead = rx * dx + ry * dy;
        return 10 * Math.min(lat, 4) + (ahead <= 0 ? 15 : 0) + Math.min(n.distanceSquaredTo(c), 50) / 5;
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
    static MapLocation cgLoc = null, cgBanLoc = null;
    static int cgBest = 0, cgNo = 0, cgLast = -10, cgBanUntil = -1;
    /** v16 CHEESE_FIX&2: no tile we know to be a wall on the straight line from a to b. */
    static boolean lineNoWall(MapLocation a, MapLocation b) {
        MapLocation p = a;
        for (int k = 0; k < 10; k++) {
            p = p.add(p.directionTo(b));
            if (p.equals(b)) return true;
            if (known[(p.x << 6) | p.y] == WALL) return false;
        }
        return true;
    }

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
        if ((SITE2 & 8) != 0) { int ci = ((c.x >> 2) << 4) | (c.y >> 2); if (ci >= 0 && ci < 256 && r > kCatGR[ci] + 10) { kCatG[ci] = r - kCatGR[ci] > 300 ? 1 : kCatG[ci] + 1; kCatGR[ci] = r; } }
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
                case 0: {
                    if (MP > 0) {
                        int j = b & 15, bk = (b >> 4) & 7, r = roundFrom8((b >> 12) & 255);
                        if ((b & 256) == 0 && j < kMines && r >= kPileR[j]) { kPile[j] = MP_T[bk]; kPileR[j] = Math.max(1, r); }
                        if ((SITE2 & 8) != 0 && j < kMines) {
                            if ((b & 128) != 0) kNoteMineCat(j, roundFrom8((b >> 20) & 255));
                            int fn = (b >> 9) & 7;
                            if (fn > 0 && (SITE2 & 1) != 0) kNoteFoeN(new MapLocation(kMineX[j], kMineY[j]), round - 20, fn);
                        }
                        if ((SITE3 & 1) != 0 && j < kMines) { int fn3 = (b >> 9) & 7; if (fn3 > 0) s3Foe(j, round - 20, fn3); }
                    }
                    break;
                }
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
                case T_EDEF: {
                    int r = roundFrom8((b >> 12) & 255), c = b & 63;
                    if (r > kDefR + 30) { kDef = c; kDefR = r; }
                    else if (r >= kDefR - 30 && c > kDef) { kDef = c; if (r > kDefR) kDefR = r; }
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
                    if (FK > 0) kNoteFoe(l, r);
                    if ((SITE2 & 1) != 0) kNoteFoeN(l, r, cnt);
                    if ((SITE3 & 1) != 0) s3FoeAt(l, r, cnt);
                    if (cnt >= kArmy || round - kArmyRound > 30) { kArmy = cnt; kArmyRound = r; kFront = l; }
                    if (l.distanceSquaredTo(me) <= 100 && round - r <= 5 && ((KING_LOS & 2) == 0 || kReach(l))) {
                        kAlarmRound = r;
                        rc.writeSharedArray(A_ALARM, (r % 1024) + 1);
                        rc.writeSharedArray(A_ALARMLOC, enc(l));
                        rc.writeSharedArray(A_ALARMN, cnt);
                    }
                    break;
                }
                case T_ELIM: kElim |= b & 7; break;
                case T_BAD: { int j = b & 31; if (j < kMines) kBadRound[j] = Math.max(1, round); break; }
                case 11: { int tr = b & 1023; kTrip8 = kTripN == 0 ? tr * 8 : kTrip8 - kTrip8 / 8 + tr; kTripN++; break; }
                case T_TRAP: {
                    MapLocation tl = unpackXY(b & 0xFFF);
                    int r = roundFrom8((b >> 12) & 255);
                    for (int i = 0; i < kMines; i++) if (Math.abs(kMineX[i] - tl.x) <= 1 && Math.abs(kMineY[i] - tl.y) <= 1 && r > kTrapRound[i]) kTrapRound[i] = r;
                    break;
                }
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
        if (FOOD > 0) {
            int left = Math.max(0, 2000 - round), up = 2 * nKings, gf = rc.getGlobalCheese();
            int inc = round >= 110 ? k2Inc() : 100 * up;
            kFoodLow = gf < up * Math.min(left, FD_LOW);
            if (kFoodLow || gf + (inc - 100 * up) * Math.min(left, FD_H) / 100 < 0) kFoodUntil = round + FD_HOLD;
            kFood = round < kFoodUntil;
        }
        int army = round - kArmyRound <= 40 ? kArmy : 0;
        int prev = kMode;
        if (DEF > 0) {
            int dg = round - kDefR <= 300 ? kDef : 0;
            kNeed = Math.max(GATHER, Math.max(2 * army + 2, (dg * DEF + 9) / 10));
            if (kNeed > 31) kNeed = 31;
        }
        boolean canWave = DEF == 0 || ours * ATK_FRAC >= kNeed * 100;
        if (war) {
            if (ekKnown && army <= 3 && !alarm && ((FINISH_FIX & 1) == 0 || prev == MODE_FINISH || round - kArmyRound <= 40) && round >= kFinBan && canWave) kMode = MODE_FINISH;
            else if (ekKnown && ours >= Math.max(16, army * 2 + 6) && !alarm && canWave) kMode = MODE_ATTACK;
            else if (alarm) kMode = MODE_DEFEND;
            else kMode = MODE_ECON;
        } else {
            MapLocation ekG = ekKnown ? kEk : new MapLocation(W - 1 - kStart.x, H - 1 - kStart.y);
            if (FIRST_STRIKE && ekKnown && round >= 300 && ours >= 20 && rc.getGlobalCheese() > 1200) kMode = MODE_STRIKE;
            else if (STYLE == 1 && round >= 120 && ours >= 10) { kMode = MODE_STRIKE; if (!ekKnown) kEk = ekG; }
            else if (STYLE == 4 && round >= 1000) { kMode = MODE_STRIKE; if (!ekKnown) kEk = ekG; }
            else kMode = MODE_ECON;
        }
        if ((FINISH_FIX & 4) != 0 && kMode == MODE_FINISH) {
            if (prev != MODE_FINISH) kFinOurs = ours;
            else if (kFinOurs >= 8 && ours * 2 <= kFinOurs) {
                kFinBan = round + FIN_BAN;
                kMode = alarm ? MODE_DEFEND : MODE_ECON;
            }
        }
        if (WAVE_CUT > 0) {
            boolean atk = kMode == MODE_ATTACK || kMode == MODE_FINISH || kMode == MODE_STRIKE;
            boolean wasAtk = prev == MODE_ATTACK || prev == MODE_FINISH || prev == MODE_STRIKE;
            if (atk && round < kAtkBan) kMode = alarm ? MODE_DEFEND : MODE_ECON;
            else if (atk && !wasAtk) kWaveOurs = ours;
            else if (atk && kWaveOurs >= 8 && ours * 100 < kWaveOurs * WAVE_CUT && round - kArmyRound <= 40 && kArmy > 3 && ours < 2 * kArmy) { kAtkBan = round + 120; kMode = alarm ? MODE_DEFEND : MODE_ECON; }
        }
        if ((FOOD & 1) != 0 && kFood && (kMode == MODE_ATTACK || kMode == MODE_STRIKE || (kFoodLow && kMode == MODE_FINISH))) kMode = alarm ? MODE_DEFEND : MODE_ECON;
        if ((kMode == MODE_ATTACK || kMode == MODE_STRIKE) && (prev != kMode || round - kWaveStart > 70)) kWaveStart = round;
    }

    static void kingWriteBoard(int ratsEst) throws GameActionException {
        boolean war = !rc.isCooperation();
        rc.writeSharedArray(A_MODE, kMode | (war ? 8 : 0) | (OPENING << 4) | (kAusterity ? 64 : 0) | ((FOOD & 1) != 0 && kFood ? 128 : 0) | sqBoard());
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
            rc.writeSharedArray(A_WAVE, WAVE_FIX ? ((kWaveStart % 1024) + 1024) % 1024 + 1 : (kWaveStart % 1024) + 1);
        }
        int armyAgeOk = round - kArmyRound <= 40 ? kArmy : 0;
        rc.writeSharedArray(A_EARMY, DEF > 0 ? Math.min(31, armyAgeOk) | (kNeed << 5) : Math.min(1023, armyAgeOk));
        if (K3 == 0) {
        rc.writeSharedArray(A_EARMYR, (kArmyRound % 1024 + 1024) % 1024 + 1);
        if (kFront != null) rc.writeSharedArray(A_EFRONT, enc(kFront));
        }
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
            if (TRAP_REPORT && war && kTrapRound[i] > 0 && round - kTrapRound[i] <= 50) risk = 2;
            boolean bad = MINE_BAD > 0 && kBadRound[i] > 0 && round - kBadRound[i] <= MB_GLOBAL;
            int pb = 0;
            if (MP > 0) {
                int pe = kPileR[i] == 0 ? 23 * round / 20 : kPile[i] + (cnt == 0 ? 23 * (round - kPileR[i]) / 10 : 0);
                while (pb < 7 && pe >= MP_T[pb + 1]) pb++;
            }
            rc.writeSharedArray(A_MINFO + i, Math.min(15, cnt) | (risk << 4) | (bad ? 64 : 0) | (pb << 7));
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
        if (BITE_X > 0 || CAT_X > 0 || BXS22 != 0) {
            if (ri.getType().isCatType()) { if (CAT_X > 0 && rc.getGlobalCheese() >= BX_FLOOR) extra = Math.max(extra, CAT_X); }
            else extra = Math.max(extra, biteBoostOn(l));
        }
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
    static MapLocation kingStart = null; // where our first king started (symmetry guesses use this)
    static MapLocation king2, king3, site;     // second king (coarse), second-king build site (exact)
    static int mode;
    static boolean war, austerity;
    static MapLocation[] mines = new MapLocation[24];
    static boolean[] mineOnBoard = new boolean[24];
    static int nMines = 0;
    static int myMine = -1, myMineSince = 0, idleAtMine = 0;
    static boolean assignPending = false;
    static long mySect = 0, boardSect = 0, reportedSect = 0;
    static MapLocation exploreTgt = null;
    static MapLocation osTgt = null;     // OPEN_SCOUT: straight-line target 18 tiles out on the side we were born
    static boolean osSet = false;
    static int osLimit = 60;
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
    static MapLocation trapMine = null;
    static int trapRound = -1000;
    static int blockedWait = 0;
    static int dnSlide = 0;      // v14 DIG_NAV: turns this trip spent sliding along dirt that is in the way
    static MapLocation lastPos = null;
    static int stuck = 0;
    static int holdSince = -1;
    static int tripStart = 0, tgtTripStart = 0;
    static MapLocation tripFrom = null, tgtTripFrom = null;
    static long[] pass;            // per row y: bit x set unless (x,y) is a known wall
    static long rowMask;
    static long[] seenPass;        // per row y: bit x set when we have seen (x,y) and it is not a wall
    static boolean bfsKnown = false, bfsLate = false;
    static boolean NAV_EARLY = true;
    static long[][] layers = new long[400][];
    static int nLayers = 0;
    static MapLocation bfsTgt = null;
    static boolean bfsStuck = false; // the BFS stopped growing without reaching us
    static MapLocation[] trail = new MapLocation[24];
    static int trailN = 0, trailHead = 0;

    static int idx(MapLocation l) { return (l.x << 6) | l.y; }

    // v14 BC_FIX: dead ends as one bit per tile; path-search layers stop while there is room for the rest of the turn
    static long[] deadB;
    static int layerCost = 3000;
    static boolean isDead(int i) { return BC_FIX ? ((deadB[i >> 6] >>> (i & 63)) & 1L) != 0 : dead[i]; }
    static void setDead(int i) { if (BC_FIX) deadB[i >> 6] |= 1L << (i & 63); else dead[i] = true; }
    static void stepToward(MapLocation tgt) throws GameActionException {
        Direction d = me.directionTo(tgt);
        if (d == Direction.CENTER) return;
        Direction[] tr = {d, d.rotateLeft(), d.rotateRight()};
        for (Direction x : tr) if (rc.canMove(x)) { step(x); return; }
    }

    static void ratInit() throws GameActionException {
        rInit = true;
        known = new byte[W << 6];
        if (BC_FIX) { deadB = new long[W]; layerCost = 50 * H + 300; }   // v14: the LRTA* tables come on first use (4 big arrays overran turn 1)
        else { dead = new boolean[W << 6]; hHome = new int[W << 6]; hTgt = new int[W << 6]; }
        pass = new long[H];
        seenPass = new long[H];
        long full = W >= 64 ? -1L : (1L << W) - 1;
        for (int y = 0; y < H; y++) pass[y] = full;
        rowMask = full;
        bornRound = round;
        explorer = (round < 30 && myId % 3 == 0) || (round < 500 && myId % 8 == 0);
        scout = SCOUTS && myId % 16 == 5 && STYLE != 3;
        if (STYLE == 3) explorer = explorer && round < 30;
    }

    static void runRat() throws GameActionException {
        navExploring = false;
        if (!rInit) ratInit();
        if (home0 == null && king != null) home0 = king;
        if (rc.isBeingCarried() || rc.isBeingThrown()) { if (SELF23 > 0 && rc.isBeingCarried() && rc.getHealth() <= SELF23) self23(); return; }
        bk(1);
        if (RATNAP && rc.getCarrying() != null) { handleCarry(); return; }
        c23Free = round;
        bk(2);
        if (lastPos != null && lastPos.equals(me)) stuck++; else stuck = 0;
        lastPos = me;

        readBoard();
        bk(3);
        if ((SQ & 1) != 0) {   // E2: a rat born while the king musters a squad joins it; it leaves the squad when the goal changes or the squad ends
            if (bornRound == round && (sqBits & 256) != 0 && farKey > 0) { sqMem = true; sqKey = farKey; }
            else if (sqMem && (farKey != sqKey || sqBits == 0)) sqMem = false;
        }
        if (!osSet) {
            osSet = true;
            if (OPEN_SCOUT == 1 && bornRound < 40 && king != null) {
                Direction h = king.directionTo(me);
                if (h != Direction.CENTER) osTgt = new MapLocation(Math.max(2, Math.min(W - 3, king.x + h.getDeltaX() * 18)), Math.max(2, Math.min(H - 3, king.y + h.getDeltaY() * 18)));
            }
            if (OPEN_SCOUT == 3 && bornRound < 40 && king != null) {
                // v18: fan out: middle, two diagonals and the two sides of our half (v17 sent all of them to the middle)
                int dx = W / 2 - king.x, dy = H / 2 - king.y, px = -dy, py = dx, k = myId % 5, tx, ty;
                if (k == 0) { tx = king.x + dx * 3 / 4; ty = king.y + dy * 3 / 4; }
                else if (k == 1) { tx = king.x + dx / 2 + px * 3 / 4; ty = king.y + dy / 2 + py * 3 / 4; }
                else if (k == 2) { tx = king.x + dx / 2 - px * 3 / 4; ty = king.y + dy / 2 - py * 3 / 4; }
                else if (k == 3) { tx = king.x + px * (OS_SIDE > 0 ? 2 : 1); ty = king.y + py * (OS_SIDE > 0 ? 2 : 1); }
                else { tx = king.x - px * (OS_SIDE > 0 ? 2 : 1); ty = king.y - py * (OS_SIDE > 0 ? 2 : 1); }
                osTgt = new MapLocation(Math.max(2, Math.min(W - 3, tx)), Math.max(2, Math.min(H - 3, ty)));
                osLimit = OS_SIDE > 0 && k >= 3 ? 2 * cheb(king, osTgt) + 20 : cheb(king, osTgt) + 15;
            }
            if (OPEN_SCOUT == 2 && bornRound < 40 && king != null) {
                // head for the middle of the map (mines of symmetric maps sit between the kings), spread sideways by id
                int cx = W / 2, cy = H / 2, dx = cx - king.x, dy = cy - king.y;
                int side = (myId % 5) - 2;                       // -2..2
                int px = -Integer.signum(dy) * side * 3, py = Integer.signum(dx) * side * 3;
                osTgt = new MapLocation(Math.max(2, Math.min(W - 3, king.x + dx * 3 / 4 + px)), Math.max(2, Math.min(H - 3, king.y + dy * 3 / 4 + py)));
                osLimit = cheb(king, osTgt) + 15;
            }
        }

        // ---------- sense ----------
        RobotInfo[] near = rc.senseNearbyRobots();
        if (LOOK23 != 0) near = look23(near);
        bk(4);
        if (GUARD_FACE > 0 || (MICRO21 & 2) != 0 || (SAFE22 & 2) != 0) { int[] tx = gpX, ty = gpY; gpX = gcX; gpY = gcY; gpN = gcN; gcX = tx; gcY = ty; gcN = 0; }
        RobotInfo cat = null;
        int allies = 0, foes = 0;
        nAllyRats = 0;
        RobotInfo foeKing = null;
        int cfd = 9999;
        MapLocation foeSum = null;
        int fx = 0, fy = 0;
        for (RobotInfo ri : near) {
            if (ri.getType().isCatType()) {
                if (cat == null || me.distanceSquaredTo(ri.getLocation()) < me.distanceSquaredTo(cat.getLocation())) cat = ri;
                noteCat(ri.getLocation(), round);
                recordTrail(ri.getLocation());
            } else if (ri.getTeam() == us) {
                allies++;
                if (!ri.getType().isRatKingType()) nAllyRats++;
            } else {
                { int dd = me.distanceSquaredTo(ri.getLocation()) - (ri.getType().isRatKingType() ? 6 : 0); if (dd < cfd) cfd = dd; }
                if (ri.getType().isRatKingType()) {
                    foeKing = ri;
                    if (round >= ekRound) { ekLoc = ri.getLocation(); ekRound = round; }
                } else {
                    foes++;
                    if ((GUARD_FACE > 0 || (MICRO21 & 2) != 0 || (SAFE22 & 2) != 0) && gcN < 10) { gcX[gcN] = ri.getLocation().x; gcY[gcN] = ri.getLocation().y; gcN++; }
                    if (LOOKB > 0) { int ld = me.distanceSquaredTo(ri.getLocation()); if (ld <= 20 && (lkRound != round || lkLoc == null || ld < me.distanceSquaredTo(lkLoc))) { lkLoc = ri.getLocation(); lkRound = round; } }
                    if (FACE > 0) { int td = me.distanceSquaredTo(ri.getLocation()); if (td <= 13 && (thrRound != round || thrLoc == null || td < me.distanceSquaredTo(thrLoc))) { thrLoc = ri.getLocation(); thrRound = round; } }
                    fx += ri.getLocation().x;
                    fy += ri.getLocation().y;
                }
            }
        }
        if (DEF > 0 && war && ekLoc != null && cheb(me, ekLoc) <= 9 && rc.canSenseLocation(ekLoc)) {
            int gd = 0;
            for (RobotInfo ri : near) if (ri.getTeam() == them && !ri.getType().isRatKingType() && cheb(ri.getLocation(), ekLoc) <= 6) gd++;
            if (round - edR > 30 || gd >= edN) { edN = gd; edR = round; }
        }
        if (DEF > 0 && edR > edRep && round - edR <= 200 && king != null && me.distanceSquaredTo(king) <= 16 && sqDone != round) {
            if (rc.squeak((T_EDEF << 28) | ((edR & 255) << 12) | Math.min(edN, 63))) { sqDone = round; edRep = edR; }
        }
        if (foes > 0 && war) {
            MapLocation c = new MapLocation(fx / foes, fy / foes);
            if (round > enRound || foes > enCnt) { enLoc = c; enCnt = foes; enRound = round; }
        }
        if (((SITE2 & 8) != 0 || ((SITE3 & 1) != 0 && foes > 0)) && (cat != null || foes > 0)) mineSeen(cat != null ? cat.getLocation() : null, foes > 0 ? new MapLocation(fx / foes, fy / foes) : null, foes);
        bk(5);
        senseTiles();
        bk(6);
        readSqueaks();
        checkSymGuesses(foeKing);
        bk(7);
        if (cat != null) { navCat = cat; navCatRound = round; }
        if (CAT_SAFE > 0 && cat != null) {
            // v18: is the cat walking (moves every other round) or standing at its waypoint (attack phase: turns, pounces)?
            if (csId != cat.getID() || csRound < round - 3) { csId = cat.getID(); csLoc = cat.getLocation(); csMoveRound = -100; }
            else if (!csLoc.equals(cat.getLocation())) { csLoc = cat.getLocation(); csMoveRound = round; }
            else if (csDir != cat.getDirection()) csMoveRound = -100;
            csDir = cat.getDirection();
            csRound = round;
            csStill = round - csMoveRound >= CW_T;
            if ((CAT_SAFE & 1) != 0 && rc.isMovementReady() && catDangerT(cat, me)) {
                Direction bestE = null;
                int bs = Integer.MIN_VALUE;
                for (Direction d : DIRS) {
                    if (!rc.canMove(d)) continue;
                    MapLocation n = me.add(d);
                    int sc = n.distanceSquaredTo(cat.getLocation()) - (catDangerT(cat, n) ? 1000 : 0) - (catSees(cat, n) ? 5 : 0);
                    if (sc > bs) { bs = sc; bestE = d; }
                }
                if (bestE != null) { step(bestE); me = rc.getLocation(); }
            }
        }
        navCatOk = false;
        if (K2_TRIP > 0) {   // rounds from the last pickup to a delivery at the king, squeaked to the king (heard within 4 tiles)
            int rw = rc.getRawCheese();
            if (rw > ktPrevRaw) ktPick = round - 1;
            if (rw == 0 && ktPrevRaw > 0 && ktPick >= 0 && king != null && me.distanceSquaredTo(king) <= 25) { ktTrip = round - 1 - ktPick; ktPick = -1; }
            ktPrevRaw = rw;
            if (ktTrip >= 0 && (king == null || me.distanceSquaredTo(king) > 25)) ktTrip = -1;
            if (ktTrip >= 0 && sqDone != round && me.distanceSquaredTo(king) <= 16) {
                rc.squeak((11 << 28) | Math.min(1023, ktTrip));
                sqDone = round;
                ktTrip = -1;
            }
        }

        int hp = rc.getHealth();
        boolean hurt = hp < lastHp;
        if (TRAP_REPORT && war && lastHp - hp >= 50 && rc.getMovementCooldownTurns() >= 15) {
            MapLocation tm = null;
            for (int i = 0; i < nMines; i++) if (mines[i].distanceSquaredTo(me) <= 50 && (tm == null || mines[i].distanceSquaredTo(me) < tm.distanceSquaredTo(me))) tm = mines[i];
            if (tm != null) {
                trapMine = tm; trapRound = round; avoidLoc = tm; avoidUntil = round + 80;
                if (myMine >= 0 && myMine < nMines && mines[myMine].distanceSquaredTo(tm) <= 2) abandonMine();
            }
        }
        if (BXS22 != 0) {   // lastPos: where this turn began; a rat thrown since then (landing: 10) has moved more than one tile
            int dr = lastHp - hp;
            if (dr >= 10 && dr <= 17 && bxsLoc != null && lastPos != null && cheb(bxsLoc, lastPos) <= 1) eBite = dr;
            bxsLoc = lastPos;
        }
        lastHp = hp;

        rushNow = (CLOSE_DEF & 1) != 0 && war && round < 500 && closeMap();
        closeNow = CLOSE_DEF != 0 && round < 300 && (CLOSE_SEEN ? closeMap() : closeGuess());
        if (RING > 0 && king != null && (war || (RING == 2 && closeGuess() && round < 300)) && ringHold(near)) { gossip(cat); return; }
        // ---------- war micro ----------
        if (LOAD_SAFE > 0 && war && king != null && rc.getRawCheese() > 0 && rc.isActionReady() && (foes > 0 || foeKing != null)) xferKing(king, rc.getRawCheese());
        if ((SITE2 & 2) != 0 && war && (foes > 0 || foeKing != null) && rc.isActionReady() && rc.getGlobalCheese() >= 50) {
            MapLocation bs = site != null ? site : farSite;
            if (bs != null && me.distanceSquaredTo(bs) <= 2 && rc.canBecomeRatKing()) { rc.becomeRatKing(); return; }
        }
        if ((KHELP & 1) != 0 && war && helpLoc != null && round - helpRound <= 1 && hp > 15 && cfd > 2 && answerHelp()) { gossip(cat); return; }
        if ((DEF21 & 1) != 0 && war && king != null && hp > DF_HP && cfd > 8 && defCall()) { gossip(cat); return; }
        if (war && (foes > 0 || foeKing != null) && !(WALL_FOE && wallFoeSkip(cfd))) {
            bk(18);
            if (NEW_FIGHT ? fight2(near, allies, foes) : fight(near, allies, foes)) { bk(13); gossip(cat); bk(16); return; }
        }
        if (mode == MODE_STRIKE && foeKing != null && me.distanceSquaredTo(foeKing.getLocation()) <= 20 && isAttacker()) {
            // first strike: enough of us around the enemy king -> start biting
            if (allies >= 5 || round - waveStart() > 40) {
                if (rc.isActionReady() && canBiteRobot(foeKing)) biteRobot(foeKing, KBOOST ? kingBiteExtra() : 0);
                if (!me.isAdjacentTo(foeKing.getLocation())) navTo(foeKing.getLocation(), false);
                gossip(cat);
                return;
            }
        }

        // ---------- second king builders ----------
        boolean farHelp = false;
        boolean scCat = SITE_CAT > 0 && (site != null || farGoal != null) && siteCat(cat, near);
        if (K2_FAR > 0 && site == null && farGoal != null && (king2 == null || (FK > 0 && K3 > 0 && king3 == null) || K45 > 0) && hp > 30 && !(war && foes > 0 && !sbOk(near, farSite != null ? farSite : farGoal)) && !scCat
                && ((sqMem && (sqBits & 512) != 0) || (QS > 0 ? (round >= (LATE_KING ? 1800 : 1880) || cheb(me, farGoal) <= ((SQ & 2) != 0 ? QS : qsR(farGoal))) : (isBuilder() || (FK_HELP > 0 && cheb(me, farGoal) <= FK_HELP))))
                && !(FK_NOSITE > 0 && farNo == farKey) && !((DORDER & 2) != 0 && round - dfLast <= 3)) {
            if (farSite == null && cheb(me, farGoal) <= 5 && round >= farTry && Clock.getBytecodesLeft() > 12000) {
                farSite = findFarSite(farGoal);
                if (farSite == null) { farTry = round + 5; if (FK_NOSITE > 0 && cheb(me, farGoal) <= 3 && ++farFail >= 3) farNo = farKey; }
            }
            if (FK_NOSITE > 0 && farSite == null && stuckOn(3, farGoal, 30, 2)) farNo = farKey;
            if (farSite == null && !(FK_NOSITE > 0 && farNo == farKey)) { navTo(farGoal, false); gossip(cat); return; }
            if (farSite != null) { site = farSite; farHelp = true; }
            if (farSite != null && (round + myId) % 2 == 0 && me.distanceSquaredTo(farSite) <= 36) { rc.squeak((T_SITE << 28) | packXY(farSite)); sqDone = round; }
        }
        if (SW_T > 0 && site != null && swWait(site, near)) { if (farHelp) farNo = farKey; site = null; farHelp = false; }
        if (SECOND_KING && site != null && !scCat && (farHelp || (QS > 0 ? (round >= (LATE_KING ? 1800 : 1880) || cheb(me, site) <= qsR(site)) : isBuilder())
                || (SITE_HELP > 0 && round - siteSeen >= SH_WAIT && me.distanceSquaredTo(site) <= SH_R2))
                && hp > (LATE_KING && round >= 1800 ? 10 : 30) && !(war && foes > 0 && !sbOk(near, site)) && !((DORDER & 2) != 0 && round - dfLast <= 3)) {
            if (LATE_KING && rc.getRawCheese() > 0 && king != null && rc.isActionReady()) xferKing(king, rc.getRawCheese()); // hand cheese over first: merged cheese scores nothing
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
            if (SW_LOOK > 0 && me.distanceSquaredTo(site) <= 2) swLook();
            gossip(cat);
            return;
        }
        if (sqMem && (sqBits & 512) == 0 && king != null && farGoal != null && hp > 30) {   // E2: wait for the squad 3 tiles from the king, on the goal's side
            if (cat != null && me.distanceSquaredTo(cat.getLocation()) <= 18) { moveAway(cat.getLocation()); gossip(null); return; }
            Direction gd = king.directionTo(farGoal);
            MapLocation st = new MapLocation(Math.max(1, Math.min(W - 2, king.x + 3 * gd.getDeltaX())), Math.max(1, Math.min(H - 2, king.y + 3 * gd.getDeltaY())));
            if (cheb(me, st) > 1) navTo(st, false);
            gossip(cat);
            return;
        }
        if (TURN_ON_HURT && hurt && cat == null && foes == 0 && foeKing == null && rc.canTurn()) {
            rc.turn(rc.getDirection().opposite());
        }

        // ---------- cat hunters ----------
        if ((isHunter() || (round < huntIdle && STYLE != 2)) && hp > 30 && rc.getRawCheese() < 40 && !rushNow && round >= huntBan) {
            navNoDig = HUNT_DIRT > 0; digWanted = false;
            boolean hu = hunt(cat);
            navNoDig = false;
            if (HUNT_DIRT > 0 && digWanted) { huntBan = round + HUNT_DIRT; digWanted = false; }
            if (hu) { gossip(null); return; }
        }

        // ---------- cats ----------
        if (cat != null) {
            MapLocation cl = cat.getLocation();
            int dc = me.distanceSquaredTo(cl);
            boolean kingAlarm = king != null && cl.distanceSquaredTo(king) <= 36;
            if (kingAlarm && hp > 40 && dc <= 100 && STYLE != 2 && ((CAT_SAFE & 2) == 0 || (CATK25 > 0 && cat.getHealth() <= CATK25))) {
                navCatOk = true;
                // a cat is clawing the king: go bite it
                if (rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
                if (!me.isAdjacentTo(cl)) navTo(cl, false);
                if (rc.isActionReady() && canBiteRobot(cat)) biteRobot(cat, 0);
                gossip(null);
                return;
            }
            if (dc <= 25) {
                tryCatTrap(cat);
                if (dc <= 18 && (CAT_SAFE & 4) == 0) { moveAway(cl); gossip(null); return; }
            }
        }

        if (TRAP_ALL > 0 && rc.isActionReady() && trailN > 0) {
            if (rc.isCooperation()) { if ((TRAP_ALL & 1) != 0) trailTrap(); }
            else {
                if (e3War < 0) e3War = round;
                if ((TRAP_ALL & 2) != 0 && round <= e3War + 100) trailTrap();
            }
        }
        // ---------- cheese in hand / around ----------
        int raw = rc.getRawCheese();
        if (king != null && raw > 0 && rc.isActionReady() && xferKing(king, raw)) {
            raw = 0;
            pickMine(); // re-dispatch every time we are home
        }
        if (raw > 0 && rc.isActionReady() && deliverAnyKing(near)) raw = 0;
        if (raw == 0) homeHold = false;
        MapLocation bestCheese = null;
        int bestCD = Integer.MAX_VALUE;
        int capP = CARRY_MAX;
        MapInfo[] infos = lastInfos;
        if ((MP & 1) != 0) mpObserve(infos);
        for (MapInfo mi : infos) {
            int amt = mi.getCheeseAmount();
            if (amt <= 0) continue;
            MapLocation l = mi.getMapLocation();
            int d = me.distanceSquaredTo(l);
            if (d <= 2 && raw < capP && rc.canPickUpCheese(l)) {
                rc.pickUpCheese(l, capP - raw);
                raw = rc.getRawCheese();
                if (mi.getCheeseAmount() <= capP - 0 && raw < capP) continue;
                continue;
            }
            if (catDanger(l)) continue;
            if ((CHEESE_FIX & 1) != 0 && round < cgBanUntil && l.distanceSquaredTo(cgBanLoc) <= 25) continue;
            if ((CHEESE_FIX & 2) != 0 && d > 2 && !lineNoWall(me, l)) continue;
            if (d < bestCD) { bestCD = d; bestCheese = l; }
        }
        if ((THR & 2) != 0) {
            boolean held = chLoc != null && round - chRound <= 4 && raw < capP && !catDanger(chLoc)
                    && !(rc.canSenseLocation(chLoc) && rc.senseMapInfo(chLoc).getCheeseAmount() == 0)
                    && !((CHEESE_FIX & 1) != 0 && round < cgBanUntil && chLoc.distanceSquaredTo(cgBanLoc) <= 25);
            if (held && (bestCheese == null || (!bestCheese.equals(chLoc) && cheb(me, bestCheese) + 2 > cheb(me, chLoc)))) bestCheese = chLoc;
            if (bestCheese != null) { if (!bestCheese.equals(chLoc) || rc.canSenseLocation(chLoc)) chRound = round; chLoc = bestCheese; }
        }
        if (round == bornRound || (myMine < 0 && king != null && me.distanceSquaredTo(king) <= 16)) pickMine();
        if (DRAFT > 0 && dfLast > 0 && round - dfLast == 5) { abandonMine(); dbRound = round; }

        // ---------- choose where to go ----------
        MapLocation target = null;
        boolean homeNav = false;
        int cap = carryCap();
        MapLocation alarmLoc = dec(rc.readSharedArray(A_ALARMLOC));
        boolean alarm = war && age(rc.readSharedArray(A_ALARM)) <= 8 && alarmLoc != null;

        int alarmN = rc.readSharedArray(A_ALARMN);
        boolean loaded = LOAD_SAFE > 0 && raw >= LOAD_SAFE;
        int alarmR = alarmN >= 6 ? 400 : alarmN >= 3 ? 144 : 49;
        if (rushNow && hp > 30 && ekLoc != null && raw < 20) {
            target = ekLoc;   // v14 CLOSE_DEF=1: the kings are a few steps apart: everybody goes for theirs
        } else if (alarm && king != null && me.distanceSquaredTo(king) <= alarmR && hp > 30 && !(isAttacker() && mode == MODE_FINISH) && !(WALL_FOE && alarmSkip(alarmLoc))
                && !((LEASH & 1) != 0 && ekLoc != null && alarmLoc.distanceSquaredTo(ekLoc) < alarmLoc.distanceSquaredTo(king))) {
            target = alarmLoc; // home is under attack
            if (raw > 0 && king != null && (me.distanceSquaredTo(king) <= 25 || loaded)) { target = king; homeNav = true; }
        } else if ((mode == MODE_ATTACK || mode == MODE_FINISH || mode == MODE_STRIKE) && (DRAFT > 0 ? (mode == MODE_FINISH ? isAttacker() : true) && draftOk() : isAttacker()) && hp > 30 && !loaded && round >= atkBan) {
            target = attackTarget();
            if ((STUCK & 4) != 0 && target != null && target != me && stuckOn(1, target, 40, 25)) { atkBan = round + 100; target = null; }
        } else if (war && ekUnknown() && isScout() && !loaded && round >= scoutBan) {
            target = scoutTarget();
            if ((STUCK & 1) != 0 && target != null && stuckOn(0, target, 30, 25)) { scoutBan = round + 250; target = null; }
        }
        if (target == null) {
            if (raw >= cap || (raw > 0 && hp <= 30) || ((THR & 1) != 0 && homeHold && raw > 0)) {
                if ((THR & 1) != 0 && raw > 0) homeHold = true;
                target = king; homeNav = true;
                if (king2 != null && king != null && me.distanceSquaredTo(king2) < me.distanceSquaredTo(king)) { target = king2; homeNav = false; }
                if (king3 != null && king != null && me.distanceSquaredTo(king3) < me.distanceSquaredTo(target)) { target = king3; homeNav = false; }
            } else if (bestCheese != null) {
                target = bestCheese;
                if ((CHEESE_FIX & 1) != 0) {
                    int dch = cheb(me, bestCheese);
                    if (cgLoc == null || round - cgLast > 2 || cgLoc.distanceSquaredTo(bestCheese) > 8) { cgLoc = bestCheese; cgBest = dch; cgNo = 0; }
                    cgLast = round;
                    if (dch < cgBest) { cgBest = dch; cgNo = 0; }
                    else if (++cgNo >= 6) { cgBanLoc = bestCheese; cgBanUntil = round + 50; cgLoc = null; }
                }
            } else if (raw > 0 && (idleAtMine > 12 || (myMine < 0 && raw >= 10))) {
                target = king; homeNav = true;
            } else if ((CLOSE_DEF & 4) != 0 && closeNow && round < 80 && king != null) {
                target = king;   // v14 CLOSE_DEF&4: kings a few steps apart: the first rats stay home instead of walking into the enemy
            } else if ((explorer && round - bornRound < 150 || scout || round < exploreUntil) && (mySect | boardSect) != -1L) {
                target = exploreTarget();
            } else {
                if (myMine < 0 || myMine >= nMines) pickMineLocal();
                if (myMine >= 0 && myMine < nMines) {
                    MapLocation m = mines[myMine];
                    if (CAT_MINE > 0 && nMines >= 2 && ((cat != null && me.distanceSquaredTo(m) > 8 && cat.getLocation().distanceSquaredTo(m) <= 25)
                            || (CMEM25 > 0 && catDanger(m)))) {
                        int keep = myMine;
                        avoidLoc = m; avoidUntil = round + 30;
                        abandonMine(); pickMineLocal();
                        if (myMine < 0 || myMine >= nMines) myMine = keep; else m = mines[myMine];
                    }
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
                                if (myMine < 0) { if (EXPLORE_IDLE && nMines < 4 && (mySect | boardSect) != -1L) exploreUntil = round + 120; else huntIdle = round + 60; }
                                target = myMine >= 0 ? mines[myMine] : exploreTarget();
                            }
                        }
                        if ((MP & 4) != 0 && target == null && raw == 0 && idleAtMine > MP_IDLE && (round + myId) % 3 == 0) {
                            int keep = myMine, keepIdle = idleAtMine, keepSince = myMineSince, ku = avoidUntil;
                            boolean keepPend = assignPending, keepPile = myMinePile;
                            MapLocation kl = avoidLoc;
                            avoidLoc = m; avoidUntil = round + 40;
                            abandonMine(); mpOnly = (MP & 8) != 0; pickMineLocal(); mpOnly = false;
                            if (myMine >= 0 && myMine < nMines && myMinePile && myMine != keep) target = mines[myMine];
                            else { myMine = keep; idleAtMine = keepIdle; myMineSince = keepSince; assignPending = keepPend; myMinePile = keepPile; avoidLoc = kl; avoidUntil = ku; }
                        }
                        if (target != null) { /* leaving */ }
                        else
                        // look around for fresh cheese; a mine that stays dry gets abandoned
                        if (idleAtMine > 60 && raw == 0) { abandonMine(); target = exploreTarget(); }
                        else {
                            if (MINE_TRAP && war) mineTrap(m);
                            if (MINE_DIG && idleAtMine > 3 && mineDig(m)) { gossip(cat); return; }
                            scan(); gossip(cat); return;
                        }
                    } else {
                        idleAtMine = 0;
                        target = m;
                        if (MINE_BAD > 0 && stuckOn(3, m, MINE_BAD, 2)) {
                            mBadUntil[myMine] = round + MB_BAN;
                            abandonMine(); pickMineLocal();
                            target = myMine >= 0 && myMine < nMines ? mines[myMine] : exploreTarget();
                        }
                    }
                } else {
                    target = exploreTarget();
                }
            }
        }
        if (target == null) target = king;
        if (target != null) {
            if (king != null && target.equals(king)) homeNav = true;
            if (!(LANE > 0 && laneStep(near, rc.getRawCheese())) && !(YIELD > 0 && yieldStep(near, rc.getRawCheese()))) navTo(target, homeNav);
            rc.setIndicatorLine(me, target, homeNav ? 255 : 0, 200, 0);
            if (MINE_BAD > 0 && bfsStuck && !bfsKnown && bfsTgt != null && myMine >= 0 && myMine < nMines && target == mines[myMine]
                    && bfsTgt.distanceSquaredTo(target) <= 8) {
                mBadUntil[myMine] = round + MB_GLOBAL;
                badReport = target;
                abandonMine();
            }
        }
        // after moving, maybe pick up cheese we just reached
        {
            int cap2 = CARRY_MAX;
            for (Direction d : DIRS) {
                MapLocation l = rc.getLocation().add(d);
                int r2 = rc.getRawCheese();
                if (r2 >= cap2) break;
                if (rc.canPickUpCheese(l)) rc.pickUpCheese(l, cap2 - r2);
            }
        }
        if (king != null && rc.getRawCheese() > 0 && rc.isActionReady() && xferKing(king, rc.getRawCheese())) {
            pickMine();
        }
        if (rc.getRawCheese() > 0 && rc.isActionReady()) deliverAnyKing(rc.senseNearbyRobots(9, us));
        if (LOOK && foes == 0 && cat == null && rc.isTurningReady()) lookAround();
        if (!BC_FIX || Clock.getBytecodesLeft() > 1500) gossip(cat);
        if ((SYMW & 2) != 0) symFill();
        if (DBG && (round % 100 == 0)) System.out.println("RAT " + myId + " r=" + round + " at=" + rc.getLocation() + " tgt=" + target + " home=" + homeNav + " mine=" + (myMine >= 0 ? mines[myMine] : null) + " raw=" + rc.getRawCheese() + " exp=" + explorer + " stuck=" + stuck + " idle=" + idleAtMine + " nM=" + nMines);
        if (!BC_FIX) rc.setIndicatorString("m=" + mode + " mine=" + myMine + " raw=" + rc.getRawCheese() + " exp=" + explorer + " st=" + stuck);
    }

    // v14 WALL_FOE: vision goes through walls, so a rat can "see" a fight it can never reach. If the nearest enemy
    // stays out of reach and we get no closer for a while, leave it alone (enemies that come within 2 tiles always count).
    static int wfBest = 9999, wfNo = 0, wfLast = -10, wfIgnore = -1;
    static boolean wallFoeSkip(int cfd) {
        if (cfd <= WF_NEAR) { wfNo = 0; wfBest = cfd; wfLast = round; return false; }
        if (round < wfIgnore) return true;
        if (round - wfLast > 3) { wfBest = cfd; wfNo = 0; }
        wfLast = round;
        if (cfd < wfBest) { wfBest = cfd; wfNo = 0; }
        else if (++wfNo > 6) { wfIgnore = round + 25; wfNo = 0; wfBest = 9999; return true; }
        return false;
    }
    static int alBest = 9999, alNo = 0, alLast = -10, alIgnore = -1;
    static MapLocation alLoc = null;
    static boolean alarmSkip(MapLocation a) {
        if (round < alIgnore) return true;
        int d = me.distanceSquaredTo(a);
        if (d <= WF_NEAR) return false;
        if (round - alLast > 3 || alLoc == null || alLoc.distanceSquaredTo(a) > 25) { alBest = d; alNo = 0; alLoc = a; }
        alLast = round;
        if (d < alBest) { alBest = d; alNo = 0; }
        else if (++alNo > 8) { alIgnore = round + 30; alNo = 0; return true; }
        return false;
    }

    /** v14 RING: at war, with enemy rats at our king, rats within 5 tiles of it stand on the 16 tiles around its body
     *  (the side facing the enemy first) and bite whatever comes next to them: an enemy that wants the king has to get
     *  through them, and the king's body no longer pushes our rats out to the sides. */
    static boolean ringFree(MapLocation t) throws GameActionException {
        if (!rc.onTheMap(t)) return false;
        if (rc.canSenseLocation(t)) return rc.sensePassability(t) && rc.senseRobotAtLocation(t) == null;
        return known[(t.x << 6) | t.y] == FREE;
    }
    static boolean ringHold(RobotInfo[] near) throws GameActionException {
        int c = cheb(me, king);
        if (c > 5) return false;
        MapLocation th = null;
        int thd = 1 << 20;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType().isCatType() || ri.getType().isRatKingType()) continue;
            MapLocation l = ri.getLocation();
            if (cheb(l, king) > 5) continue;
            int d = l.distanceSquaredTo(king);
            if (d < thd) { thd = d; th = l; }
        }
        if (th == null) {
            if (age(rc.readSharedArray(A_ALARM)) > 2) return false;
            MapLocation a = dec(rc.readSharedArray(A_ALARMLOC));
            if (a == null || cheb(a, king) > 5) return false;
            th = a;
        }
        RobotInfo bt = null;
        int bs = 1 << 20;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType().isCatType()) continue;
            MapLocation l = ri.getLocation();
            if (!me.isAdjacentTo(l)) continue;
            int s = ri.getHealth() + (ri.getType().isRatKingType() ? 1000 : cheb(l, king) <= 2 ? 0 : 200);
            if (s < bs) { bs = s; bt = ri; }
        }
        boolean bit = !war || (bt != null && faceBite(bt.getLocation()));   // in peace: stand there, never bite first
        MapLocation best = null;
        if (c == 2) {
            // on the ring: hold; slide one tile along it only to a free ring tile nearer the enemy
            if (bt == null && rc.isMovementReady()) {
                int my = me.distanceSquaredTo(th) - 4;
                for (Direction d : DIRS) {
                    MapLocation t = me.add(d);
                    if (cheb(t, king) != 2 || !ringFree(t)) continue;
                    int s = t.distanceSquaredTo(th);
                    if (s < my) { my = s; best = t; }
                }
                if (best != null && rc.canMove(me.directionTo(best))) { step(me.directionTo(best)); me = rc.getLocation(); }
            }
        } else {
            if (!rc.isMovementReady()) return true;
            int bsc = 1 << 20;
            for (int i = 0; i < 16; i++) {
                MapLocation t = king.translate(RING_DX[i], RING_DY[i]);
                if (!ringFree(t)) continue;
                int s = t.distanceSquaredTo(th) * 3 + t.distanceSquaredTo(me);
                if (s < bsc) { bsc = s; best = t; }
            }
            if (best == null) return false;
            navTo(best, false);
            me = rc.getLocation();
        }
        if (!bit && rc.isActionReady()) {
            for (RobotInfo ri : rc.senseNearbyRobots(2, them)) { if (!ri.getType().isCatType() && faceBite(ri.getLocation())) { bit = true; break; } }
        }
        if (!bit) { Direction d = me.directionTo(th); if (d != Direction.CENTER && rc.getDirection() != d && rc.canTurn(d)) rc.turn(d); }
        int raw = rc.getRawCheese();
        if (raw > 0 && rc.isActionReady() && cheb(me, king) <= 2) xferKing(king, raw);
        return true;
    }

    /** v15 MINE_DIG: idle at our mine with a healthy pool: dig a dirt tile next to us inside the mine's cheese square,
     *  tiles holding cheese first, then the ones closest to the mine (5 cheese each). */
    static boolean mineDig(MapLocation m) throws GameActionException {
        if (!rc.isActionReady() || rc.getGlobalCheese() < 300) return false;
        MapLocation best = null;
        int bs = Integer.MAX_VALUE;
        for (Direction d : DIRS) {
            MapLocation t = me.add(d);
            if (!rc.onTheMap(t) || cheb(t, m) > 4 || known[(t.x << 6) | t.y] != DIRT) continue;
            int sc = cheb(t, m) * 10;
            if (rc.canSenseLocation(t) && rc.senseMapInfo(t).getCheeseAmount() > 0) sc -= 100;
            if (sc < bs) { bs = sc; best = t; }
        }
        if (best == null) return false;
        Direction d = me.directionTo(best);
        if (rc.getDirection() != d) { if (!rc.canTurn(d)) return false; rc.turn(d); }
        if (!rc.canRemoveDirt(best)) return false;
        rc.removeDirt(best);
        known[(best.x << 6) | best.y] = FREE;
        return true;
    }

    static MapLocation farGoal = null, farSite = null;
    static int farKey = 0, farTry = 0, sqDone = -1;
    static int siteScore(MapLocation c) { return farGoal.distanceSquaredTo(c) * 4096 + c.x * 64 + c.y; }
    /** v20 B1 QS: how far from a king site (or far goal) our rats come to build: grows with the rounds since we first saw it. */
    static int qsR(MapLocation l) {
        if (qsLoc == null || !qsLoc.equals(l)) { qsLoc = l; qsSince = round; }
        if ((SITE2 & 4) != 0) return Math.min(SB_QMAX, QS + (round - qsSince) / SB_QRATE);
        return Math.min(QS_MAX, QS + (round - qsSince) / QS_RATE);
    }
    /** v20 B5 SITE2 4: the call radius has stopped growing (always true without bit 4). */
    static boolean qsFull() { return (SITE2 & 4) == 0 || qsLoc == null || QS + (round - qsSince) / SB_QRATE >= SB_QMAX; }
    /** v20 B5 SITE2 2: our baby rats within 5 of the site outnumber the enemy ones there by 2 or more (we count ourselves). */
    static boolean sbOk(RobotInfo[] near, MapLocation sl) {
        if ((SITE2 & 2) == 0 || sl == null) return false;
        int n = 0, o = 1;
        for (RobotInfo ri : near) {
            if (!ri.getType().isBabyRatType() || cheb(ri.getLocation(), sl) > 5) continue;
            if (ri.getTeam() == them) n++; else o++;
        }
        return o >= n + 2;
    }
    /** v20 B1 SITE_CAT: true when a builder should leave the site to the cat rules this turn (a cat next to us or by the site; at war
     *  enemy rats by the site); a cat (or enemies) by the site also bans it SW_BAN rounds (swWait drops a banned site). */
    static boolean siteCat(RobotInfo cat, RobotInfo[] near) {
        MapLocation sl = site != null ? site : farSite != null ? farSite : farGoal;
        boolean bad = false;
        if ((SITE_CAT & 1) != 0 && cat != null) {
            MapLocation cl = cat.getLocation();
            if (cl.distanceSquaredTo(sl) <= 13) bad = true;
            else if (me.distanceSquaredTo(cl) <= 18) return true;
        }
        int ban = SW_BAN;
        if (!bad && (SITE_CAT & 2) != 0 && war && cheb(me, sl) <= 6) {
            int n = 0, o = 1;
            for (RobotInfo ri : near) {
                if (!ri.getType().isBabyRatType()) continue;
                if (ri.getTeam() == them) { if (cheb(ri.getLocation(), sl) <= 4) n++; }
                else if (cheb(ri.getLocation(), sl) <= 5) o++;
            }
            if ((SITE2 & 2) == 0) bad = n >= 2;
            else {
                if (n >= 2 && n >= o) { if (round - sbBadR > 1) sbBadN = 0; sbBadN++; sbBadR = round; } else sbBadN = 0;
                if (sbBadN >= SB_HOLD) { bad = true; ban = SB_BAN; sbBadN = 0; }
            }
        }
        if (bad && (site != null || farSite != null)) { swBanLoc = sl; swBanUntil = round + ban; }
        return bad;
    }
    /** v20 A1: true when this king site is given up (now or earlier). The clock only runs while we stand within 2 of the site. */
    static boolean swWait(MapLocation s, RobotInfo[] near) {
        if (swBanLoc != null && round < swBanUntil && cheb(swBanLoc, s) <= 1) return true;
        if (cheb(me, s) > 2) return false;
        int c = cheb(me, s) <= 1 ? 1 : 0;
        for (RobotInfo ri : near) if (ri.getTeam() == us && ri.getType().isBabyRatType() && cheb(ri.getLocation(), s) <= ((SITE2 & 4) != 0 ? 2 : 1)) c++;
        if (swSite == null || cheb(swSite, s) > 1 || round - swSeen > 5) { swSite = s; swBest = c; swLast = round; }
        swSeen = round;
        if (c > swBest) { swBest = c; swLast = round; }
        if (c < 7 && round - swLast >= SW_T && qsFull()) { swBanLoc = s; swBanUntil = round + SW_BAN; swSite = null; return true; }
        return false;
    }
    /** v20 A1: a rat waiting at a king site picks up cheese next to it (no cooldown) and turns to look around. */
    static void swLook() throws GameActionException {
        int raw = rc.getRawCheese();
        if (raw < CARRY_MAX) for (Direction d : DIRS) { MapLocation l = me.add(d); if (rc.canPickUpCheese(l)) { rc.pickUpCheese(l, CARRY_MAX - raw); break; } }
        scan();
    }
    /** v15 K2_FAR: a 3x3 of known open tiles (no mine) within 4 tiles of the goal mine, nearest first; ties by position so every builder picks the same one. */
    static MapLocation findFarSite(MapLocation g) {
        MapLocation best = null;
        int bs = Integer.MAX_VALUE;
        for (int dx = -4; dx <= 4; dx++) for (int dy = -4; dy <= 4; dy++) {
            int cx = g.x + dx, cy = g.y + dy;
            if (cx < 1 || cy < 1 || cx > W - 2 || cy > H - 2 || (dx * dx + dy * dy) < 4) continue;
            boolean ok = true;
            for (int ex = -1; ex <= 1 && ok; ex++) for (int ey = -1; ey <= 1; ey++) { if (known[((cx + ex) << 6) | (cy + ey)] != FREE) { ok = false; break; } }
            if (!ok) continue;
            for (int i = 0; i < nMines && ok; i++) if (Math.abs(mines[i].x - cx) <= 1 && Math.abs(mines[i].y - cy) <= 1) ok = false;
            if (!ok) continue;
            MapLocation c = new MapLocation(cx, cy);
            int sc = siteScore(c);
            if (sc < bs) { bs = sc; best = c; }
        }
        return best;
    }

    static boolean rushNow = false, closeNow = false;
    static int scoutBan = 0, atkBan = 0, huntBan = 0;
    static MapLocation[] pgT = new MapLocation[4];
    static int[] pgBest = new int[4], pgNo = new int[4], pgLast = {-10, -10, -10, -10};
    /** v16 STUCK: call once per turn while job k (0 scout, 1 attack wave, 2 cat hunt) heads for t. True once `limit` turns of
     *  that job went by without getting closer to t than before (the target may drift up to sqrt(drift) tiles and still count). */
    static boolean stuckOn(int k, MapLocation t, int limit, int drift) {
        int d = cheb(me, t);
        if (pgT[k] == null || round - pgLast[k] > 5 || pgT[k].distanceSquaredTo(t) > drift) { pgT[k] = t; pgBest[k] = d; pgNo[k] = 0; }
        pgLast[k] = round;
        if (d < pgBest[k]) { pgBest[k] = d; pgNo[k] = 0; return false; }
        if (++pgNo[k] > limit) { pgT[k] = null; return true; }
        return false;
    }
    static MapLocation helpLoc = null;
    static int helpRound = -1000;

    /** v15 KHELP bit 1: the king squeaked where an enemy rat is biting it. Within 2 tiles of that spot: get next to it, face it, bite. */
    /** v21 C1 DEF21 1: the king flagged that an enemy rat is biting it: walk to the biter unless we are too far (more room while the king is hurt). */
    static boolean defCall() throws GameActionException {
        int an = rc.readSharedArray(A_ALARMN);
        if ((an & 64) == 0 || age(rc.readSharedArray(A_ALARM)) > 2) return false;
        if (me.distanceSquaredTo(king) > ((an >> 7) <= DF_HPB ? DF_R2H : DF_R2)) return false;
        MapLocation al = dec(rc.readSharedArray(A_ALARMLOC));
        MapLocation t = al != null && cheb(al, king) <= 3 ? al : king;
        if (cheb(me, t) <= 1) return false;
        navTo(t, false);
        return true;
    }

    /** v22 BITE22: bite the weakest enemy baby rat we can bite right now (next to us, in our view); true if we bit. */
    static boolean biteAny() throws GameActionException {
        if (!rc.isActionReady()) return false;
        RobotInfo bt = null;
        for (RobotInfo ri : rc.senseNearbyRobots(2, them)) {
            if (ri.getType() != UnitType.BABY_RAT || !rc.canAttack(ri.getLocation())) continue;
            if (bt == null || ri.getHealth() < bt.getHealth()) bt = ri;
        }
        if (bt == null) return false;
        MapLocation bl = bt.getLocation();
        int bx = biteBoostOn(bl);
        if (bx > 0 && rc.canAttack(bl, bx)) rc.attack(bl, bx); else rc.attack(bl);
        return true;
    }
    static boolean answerHelp() throws GameActionException {
        MapLocation hl = helpLoc;
        if ((BITE22 & 1) != 0) biteAny();
        int dh = me.distanceSquaredTo(hl);
        if (dh > KH_R2 || dh == 0) return false;
        if (dh > 8) {
            if (rc.canSenseLocation(hl)) {
                RobotInfo e = rc.senseRobotAtLocation(hl);
                if (e == null || e.getTeam() != them || e.getType().isCatType()) return false;
            }
            navTo(hl, false);
            return true;
        }
        if (rc.canSenseLocation(hl)) {
            RobotInfo e = rc.senseRobotAtLocation(hl);
            if (e == null || e.getTeam() != them || e.getType().isCatType()) return false;   // gone (or not an enemy rat): nothing to answer
        }
        if (dh > 2) {
            if (!rc.isMovementReady()) return false;
            Direction d = me.directionTo(hl);
            Direction[] tr = {d, d.rotateLeft(), d.rotateRight()};
            boolean moved = false;
            for (Direction x : tr) if (me.add(x).isAdjacentTo(hl) && rc.canMove(x)) { step(x); moved = true; break; }
            if (!moved) return false;
            me = rc.getLocation();
        }
        Direction d = me.directionTo(hl);
        if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        if (rc.isActionReady() && rc.canSenseLocation(hl)) {
            RobotInfo t = rc.senseRobotAtLocation(hl);
            if (t != null && t.getTeam() == them && !t.getType().isCatType() && rc.canAttack(hl)) { int bx = biteBoostOn(hl); if (bx > 0 && rc.canAttack(hl, bx)) rc.attack(hl, bx); else rc.attack(hl); }
        }
        return true;
    }
    static int biteBoost() {
        if ((CLOSE_DEF & 8) != 0 && closeNow && war && rc.getGlobalCheese() > 800) return 9;
        return BITE_X > 0 && !rc.isCooperation() && rc.getGlobalCheese() >= BX_FLOOR ? BITE_X : 0;
    }
    /** v22b BXS22: the cheese for a baby rat's bite at l (an enemy baby rat there: only when it pays; else biteBoost()). */
    static int biteBoostOn(MapLocation l) throws GameActionException {
        int bx = biteBoost();
        if (BXS22 == 0 || rc.getType() != UnitType.BABY_RAT || rc.isCooperation() || rc.getGlobalCheese() < BX_FLOOR || !rc.canSenseLocation(l)) return bx;
        RobotInfo t = rc.senseRobotAtLocation(l);
        if (t == null || t.getTeam() != them || t.getType() != UnitType.BABY_RAT) return bx;
        int th = t.getHealth(), mh = rc.getHealth(), b = 0;
        if (th > 10) {
            int k = (th - 1) / 10, need = (th - 10 * k + k - 1) / k;   // k bites instead of k + 1: each needs ceil(rest / k) more
            if ((((BXS22 & 1) != 0 || (BXS22 & 8) != 0) && k == 1 && need <= BXS_CAP) || ((BXS22 & 8) != 0 && k > 1 && need <= BXS_CAPN)) b = need;
        }
        if ((BXS22 & 6) != 0 && ratSees(t, rc.getLocation())) {
            int bo = th - mh + (eBite > 0 ? eBite : BXS_EB) - 9, bd = th - mh - 10;
            if ((BXS22 & 2) != 0 && bo > 0 && bo <= BXS_CAP) b = Math.max(b, bo);
            else if ((BXS22 & 4) != 0 && (bo > BXS_CAP || (BXS22 & 2) == 0) && bd > 0 && bd <= BXS_CAP) b = Math.max(b, bd);
        }
        if (b <= 0) return bx;
        return Math.max(bx, (b - 1) * (b - 1) + 1);   // the least cheese c with ceil(sqrt(c)) == b
    }
    /** v14: the enemy king was seen within 10 tiles of where ours started. */
    static boolean closeMap() { return ekLoc != null && kingStart != null && cheb(kingStart, ekLoc) <= 10; }
    /** v14: enemy king seen within 10 tiles, or (not seen yet) a symmetry guess not ruled out lies 3..10 tiles away. */
    static boolean closeGuess() {
        if (kingStart == null) return false;
        if (ekLoc != null) return cheb(kingStart, ekLoc) <= 10;
        for (int s = 0; s < 3; s++) {
            if (((elimMask | boardElim) & (1 << s)) != 0) continue;
            int d = cheb(kingStart, symGuess(kingStart, s));
            if (d >= 3 && d <= 10) return true;
        }
        return false;
    }

    static int lookSide = 0;
    /** End of turn, turn still unused (we already faced our way): look at a known mine close by, else 90 degrees left/right in turn. */
    static void lookAround() throws GameActionException {
        MapLocation here = rc.getLocation();
        Direction f = rc.getDirection();
        Direction want = null;
        int bd = 99;
        for (int i = 0; i < nMines; i++) {
            MapLocation m = mines[i];
            if (m == null) continue;
            int d = cheb(here, m);
            if (d < 2 || d > 6) continue;
            Direction dm = here.directionTo(m);
            if (dm == f || dm == f.rotateLeft() || dm == f.rotateRight()) continue;
            if (d < bd) { bd = d; want = dm; }
        }
        if (want == null) { want = (lookSide++ & 1) == 0 ? f.rotateLeft().rotateLeft() : f.rotateRight().rotateRight(); }
        if (want != f && rc.canTurn(want)) rc.turn(want);
    }

    static int lastMineTrap = -1000;
    /** At war, waiting at a mine: drop a rat trap on a free tile next to us, on the side facing away from home. */
    static void mineTrap(MapLocation m) throws GameActionException {
        if (!rc.isActionReady() || round - lastMineTrap < 25 || rc.getNumberRatTraps() >= 25) return;
        int raw = rc.getRawCheese();
        if (raw < 20 && rc.getGlobalCheese() < 2 * 2 * Math.min(250, Math.max(0, 2000 - round)) + 250) return;
        MapLocation home = king != null ? king : me;
        MapLocation best = null;
        int bs = Integer.MIN_VALUE;
        for (Direction d : DIRS) {
            MapLocation t = me.add(d);
            if (!rc.canPlaceRatTrap(t)) continue;
            int s = t.distanceSquaredTo(home) - 2 * t.distanceSquaredTo(m);
            if (s > bs) { bs = s; best = t; }
        }
        if (best != null) { rc.placeRatTrap(best); lastMineTrap = round; }
    }

    static int carryCap() {
        if (king == null) return 40;
        int d = cheb(me, king);
        int c = 15 + d;
        if (c < 20) c = 20;
        if (c > 60) c = 60;
        if (BIG_LOAD && rc.getGlobalCheese() > 400) c = Math.min(CARRY_MAX, c * 2);
        if (POOR_CAP > 0 && rc.getGlobalCheese() < POOR_CAP) c = Math.min(c, 10);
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
            int pE = 0;
            if (bi >= 0) { int info = rc.readSharedArray(A_MINFO + bi); cnt = info & 15; risk = (info >> 4) & 3; pE = MP_T[(info >> 7) & 7]; }
            boolean strong = (FRONT_MINE & 1) != 0 && war && frontStrong();
            if (risk >= 2 && !strong) continue;
            if (MINE_SPREAD && avoidLoc != null && round < avoidUntil && avoidLoc.distanceSquaredTo(m) <= 2) continue;
            if (MINE_BAD > 0 && (mBadUntil[i] > round || (bi >= 0 && (rc.readSharedArray(A_MINFO + bi) & 64) != 0))) continue;
            int d = cheb(king, m);
            int capSlots = 1 + d / 10;
            if (capSlots > 4) capSlots = 4;
            if (KING_MINE == 2 && d <= 3) capSlots = (FRONT_MINE & 2) != 0 ? (KING_PICK > 0 ? KP_SLOTS : 2) : 3;
            if (strong && risk >= 2) capSlots += 2;
            int score = (DRAFT > 0 && round - dbRound <= 40 ? d / 2 + cheb(me, m) : d + cheb(me, m) / 2) + 25 * cnt / capSlots + (cnt >= capSlots ? 200 : 0) + risk * 40 + (risk == 1 ? CAT_MINE : 0);
            boolean pl = (MP & 2) != 0 && pE >= MP_MIN && pE >= 20 * (cnt + 1) && !mpEnemy(m);
            if (pl) score = (DRAFT > 0 && round - dbRound <= 40 ? d / 2 + cheb(me, m) : d + cheb(me, m) / 2) + 25 * cnt / Math.min(4, 1 + pE / 200) + risk * 40 + (risk == 1 ? CAT_MINE : 0) - Math.min(MP_MAX, pE / MP_DIV);
            if (mpOnly && !pl) continue;
            if (score < bestScore) { bestScore = score; best = i; mpBest = pl; }
        }
        if (EXPLORE_FULL > 0 && round < EXPLORE_FULL && bestScore >= 200) best = -1;   // v19: every known mine has its hands: go look for another
        if (XF > 0 && bestScore >= 200 && myId % XF == 0 && (mySect | boardSect) != -1L) best = -1;
        if (best >= 0) { myMine = best; myMineSince = round; idleAtMine = 0; assignPending = true; myMinePile = mpBest; }
    }

    /** v16 FRONT_MINE: we have rats to spare for a contested mine: 14+ of ours and at least twice the enemy army seen lately, plus 4. */
    static boolean frontStrong() throws GameActionException {
        int ours = rc.readSharedArray(A_OURRATS), army = rc.readSharedArray(A_EARMY);
        if (DEF > 0) army &= 31;
        return ours >= 14 && ours >= 2 * army + 4;
    }

    /** v19 D4b: may this rat join the attack order now? */
    static boolean draftOk() throws GameActionException {
        if (round - dfLast <= 3) { dfLast = round; return true; }
        if (rc.getRawCheese() > 0) return false;
        if (mode != MODE_FINISH) {
            int ours = Math.max(1, rc.readSharedArray(A_OURRATS)), ea = rc.readSharedArray(A_EARMY);
            int army = DEF > 0 ? ea & 31 : ea;
            int need = DEF > 0 && (ea >> 5) > 0 ? ea >> 5 : Math.max(GATHER, 2 * army + 2);
            int share = DEF > 0 ? (1000 * need + ours * ATK_FRAC - 1) / (ours * ATK_FRAC) : (10 * need + ours - 1) / ours;
            if (share < 3) share = 3;
            if (share > (DEF > 0 ? 10 : 9)) share = DEF > 0 ? 10 : 9;
            if (((DORDER & 1) != 0 ? 9 - myId % 10 : myId % 10) >= share) return false;
        }
        MapLocation rally = dec(rc.readSharedArray(A_RALLY));
        if (rally != null && cheb(me, rally) > DRAFT) return false;
        dfLast = round;
        return true;
    }

    static boolean isAttacker() {
        int share = mode == MODE_FINISH ? 9 : (mode == MODE_ATTACK || mode == MODE_STRIKE) ? 6 : 0;
        return (myId % 10) < share;
    }

    static boolean isScout() { return (myId % 10) >= (SCOUT_FIX ? 9 : 7); }

    static boolean isBuilder() { int k = myId % 10; return k <= 2 || round >= (LATE_KING ? 1800 : 1880); }

    /** Hand cheese to a king: any of its 9 tiles within range 9 of us (and inside our view cone) will do. */
    static boolean xferKing(MapLocation k, int amt) throws GameActionException {
        MapLocation p = rc.getLocation();
        if (amt <= 0 || p.distanceSquaredTo(k) > 32) return false;
        for (int pass = 0; pass < 2; pass++) {
            MapLocation best = null;
            int bd = 99;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
                MapLocation l = k.translate(dx, dy);
                int d = p.distanceSquaredTo(l);
                if (d <= 9 && d < bd && rc.canTransferCheese(l, amt)) { bd = d; best = l; }
            }
            if (best != null) { rc.transferCheese(best, amt); return true; }
            Direction d = p.directionTo(k);
            if (pass == 0 && d != Direction.CENTER && rc.getDirection() != d && rc.canTurn(d)) rc.turn(d); else break;
        }
        return false;
    }

    static boolean deliverAnyKing(RobotInfo[] near) throws GameActionException {
        int raw = rc.getRawCheese();
        for (RobotInfo ri : near) {
            if (ri.getTeam() != us || !ri.getType().isRatKingType()) continue;
            if (xferKing(ri.getLocation(), raw)) return true;
        }
        return false;
    }

    static boolean isHunter() {
        int k = myId % 10;
        return STYLE != 2 && k >= 3 && k < 3 + (war ? WAR_HUNT : HUNT_SHARE) && (mode == MODE_ECON || !war) && !food;
    }

    static void recordTrail(MapLocation c) {
        for (int i = 0; i < trailN; i++) if (trail[i].equals(c)) return;
        trail[trailHead] = c;
        trailHead = (trailHead + 1) % trail.length;
        if (trailN < trail.length) trailN++;
    }

    /** True if location l is inside the cat's 180 degree field of view (in front of it). */
    static MapLocation avoidLoc = null;
    static int avoidUntil = 0, huntIdle = 0, huntWait = 0, exploreUntil = 0;

    static boolean isHunterId(int id) {
        int k = id % 10;
        return k >= 3 && k < 3 + (war ? WAR_HUNT : HUNT_SHARE);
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
            if ((CAT_SAFE & 1) != 0 && catDangerT(cat, t)) s += 1000;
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
    /** v19 D5a: is this cat spot close to something of ours (a king, or my mine)? */
    static boolean catHome(MapLocation l) {
        int r = WAR_CATHOME;
        if (king != null && cheb(l, king) <= r) return true;
        if (king2 != null && cheb(l, king2) <= r) return true;
        if (king3 != null && cheb(l, king3) <= r) return true;
        return myMine >= 0 && myMine < nMines && cheb(l, mines[myMine]) <= 6;
    }

    static boolean hunt(RobotInfo cat) throws GameActionException {
        navCatOk = true;
        if (cat == null) {
            // go to the freshest cat sighting we know
            MapLocation best = null;
            int bestR = -1000;
            for (int i = 0; i < 2; i++) if (catLoc[i] != null && catRound[i] > bestR) { bestR = catRound[i]; best = catLoc[i]; }
            boolean seek = CAT_SEEK > 0 && round >= CAT_SEEK && (best == null || round - bestR <= CS_AGE);
            if (HUNT_FIX && round > 100 && (best == null || round - bestR > 60) && !seek) return false;   // v15: nothing to hunt: work a mine
            if (HUNT_NOCENTER > 0 && (best == null || round - bestR > 60) && !seek) return false;   // v19: no fresh cat: work a mine instead of waiting mid-map
            if (best == null || (round - bestR > 60 && !seek)) best = (EXPLORE_IDLE && nMines < 4 && (mySect | boardSect) != -1L) ? exploreTarget() : new MapLocation(W / 2, H / 2);
            if ((THR & 4) != 0 && best != null && best.equals(hDone) && bestR == hDoneR) return false;
            if (WAR_CATHOME > 0 && !rc.isCooperation() && best != null && !catHome(best)) return false;
            if (me.distanceSquaredTo(best) <= 4) { if ((THR & 4) != 0) { hDone = best; hDoneR = bestR; } return false; }
            if ((STUCK & 2) != 0 && stuckOn(2, best, HS_T, 100)) { huntBan = round + 150; return false; }
            // lay traps on old trail tiles while walking
            trailTrap();
            navTo(best, false);
            return true;
        }
        MapLocation cl = cat.getLocation();
        recordTrail(cl);
        int dc = me.distanceSquaredTo(cl);
        if (WAR_CATHOME > 0 && !rc.isCooperation() && !catHome(cl)) return false;
        if ((STUCK & 2) != 0 && dc > 8 && stuckOn(2, cl, HS_T, 100) && !clearLine(me, cl)) { huntBan = round + 150; return false; }
        boolean seen = catSees(cat, me);
        if ((CATW & 2) != 0) {
            // v19 E1: a walking cat only hurts what stands in its path: get next to it from behind and bite every round;
            // a still cat (at its waypoint: turning and pouncing for ~10 rounds) is left alone until it walks on
            boolean still = cat.getID() != csId || csStill;
            if (rc.isActionReady() && canBiteRobot(cat) && (!still || !seen)) biteRobot(cat, catExtra());
            trailTrap();
            Direction cd = cat.getDirection();
            MapLocation goal;
            if (still) goal = cl.translate(-cd.getDeltaX() * 4, -cd.getDeltaY() * 4);
            else {
                int gx = cd.getDeltaX() > 0 ? cl.x - 1 : cd.getDeltaX() < 0 ? cl.x + 2 : (me.x <= cl.x ? cl.x : cl.x + 1);
                int gy = cd.getDeltaY() > 0 ? cl.y - 1 : cd.getDeltaY() < 0 ? cl.y + 2 : (me.y <= cl.y ? cl.y : cl.y + 1);
                goal = new MapLocation(gx, gy);
            }
            if (dc > 64) navTo(goal, false); else catMicro(cat, goal);
            if (rc.isActionReady() && canBiteRobot(cat) && (!still || !catSees(cat, rc.getLocation()))) biteRobot(cat, catExtra());
            return true;
        }
        if (SQUAD) {
            int squad = 1;
            for (RobotInfo ri : rc.senseNearbyRobots(cl, 36, us)) {
                if (!ri.getType().isRatKingType() && isHunterId(ri.getID())) squad++;
            }
            Direction cd = cat.getDirection();
            boolean go = squad >= 3 || huntWait > 40;
            if ((CAT_SAFE & 2) != 0 && csStill) go = false;   // v18: a cat at its waypoint turns and pounces: wait until it walks on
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
        if (!rc.isActionReady() || (!rc.isCooperation() && !CAT_WINDOW) || rc.getNumberCatTraps() >= 10 || austerity || STYLE == 2) return;
        if (rc.getGlobalCheese() < spendFloor()) return;
        if ((TRAP22 & 1) != 0 && navCat != null && navCatRound == round) { aheadTrap(navCat); return; }
        if ((TRAP22 & 2) != 0 && rc.getNumberCatTraps() >= TR_KEEP) return;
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
        MapLocation rally = dec(rc.readSharedArray(A_RALLY));
        int since = round - waveStart();
        if (GATHER > 0 && rally != null && (mode != MODE_FINISH || GATHER_FIN) && cheb(me, tgt) > 6) {
            if (round - gaLast > 20) { gaGo = false; gaStart = -1; for (int i = 0; i < 32; i++) gaIdR[i] = -100; }
            gaLast = round;
            if (!gaGo && round - gaGoR <= 2) { gaGo = true; gaN = GATHER; }
            if (!gaGo) {
                if (cheb(me, rally) > 2) return rally;
                if (gaStart < 0) gaStart = round;
                for (RobotInfo a : rc.senseNearbyRobots(20, us)) {
                    if (a.getType().isRatKingType() || cheb(a.getLocation(), rally) > 3) continue;
                    int slot = a.getID() & 31;
                    if (gaId[slot] != a.getID() || round - gaIdR[slot] > 6) gaNewR = round;
                    gaId[slot] = a.getID(); gaIdR[slot] = round;
                }
                int n = 1;
                for (int i = 0; i < 32; i++) if (round - gaIdR[i] <= 6) n++;
                int quorum = GATHER;
                if (DEF > 0) { int nd = rc.readSharedArray(A_EARMY) >> 5; if (nd > quorum) quorum = Math.min(nd, 24); }
                if (n >= quorum) {
                    gaGo = true; gaN = n;
                    if (sqDone != round && rc.squeak((T_GO << 28) | packXY(rally))) sqDone = round;
                } else {
                    if (round - gaStart > GATHER_T || (GA_IDLE > 0 && round - Math.max(gaStart, gaNewR) > GA_IDLE)) { atkBan = round + 80; gaStart = -1; return null; }
                    if (GA_BFS && Clock.getBytecodesLeft() > 6000) {
                        if (bfsTgt == null || bfsKnown || bfsTgt.distanceSquaredTo(tgt) > 8) { bfsKnown = false; bfsLate = true; bfsStart(tgt); }
                        bfsWork();
                    }
                    scan();
                    return me;
                }
            }
            if (STAGE > 0 && cheb(me, tgt) <= STAGE_D && cheb(me, tgt) > 3) {
                int g = 0, al = 1;
                for (RobotInfo ri : rc.senseNearbyRobots(-1)) {
                    if (ri.getType().isCatType() || ri.getType().isRatKingType()) continue;
                    if (ri.getTeam() == us) { if (cheb(ri.getLocation(), me) <= 5) al++; }
                    else if (cheb(ri.getLocation(), tgt) <= 6) g++;
                }
                if (round - hdGR <= 3 && hdG > g) g = hdG;
                if (al * 10 < g * STAGE && gaN * 10 < g * STAGE) {
                    if (hdStart < 0 || round - hdLast > 5) hdStart = round;
                    hdLast = round;
                    if (round - hdStart > HOLD_T) { atkBan = round + 80; hdStart = -1; return null; }
                    if (sqDone != round && rc.squeak((T_HOLD << 28) | Math.min(g, 63))) sqDone = round;
                    scan();
                    return me;
                }
                hdStart = -1;
            }
            return tgt;
        }
        if (GROUP_N > 0 && rally != null && since < 100 && nAllyRats + 1 < GROUP_N && me.distanceSquaredTo(tgt) > rally.distanceSquaredTo(tgt)) {
            // v18: no trickling in one by one: wait at the rally point for company
            if (me.distanceSquaredTo(rally) <= 8) { scan(); return me; }
            return rally;
        }
        if (mode == MODE_FINISH) return tgt;
        // wave: first 25 rounds gather at the rally point, then everybody pushes together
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
            return symGuess(kingStart != null ? kingStart : king, s);
        }
        return null;
    }

    static void checkSymGuesses(RobotInfo foeKing) {
        if (king == null) return;
        for (int s = 0; s < 3; s++) {
            if ((elimMask & (1 << s)) != 0) continue;
            MapLocation g = symGuess(kingStart != null ? kingStart : king, s);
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
        if (kingStart == null && (rc.readSharedArray(A_KSX) & 63) > 0) kingStart = new MapLocation((rc.readSharedArray(A_KSX) & 63) - 1, (rc.readSharedArray(A_KSY) & 63) - 1);
        if (kx > 0) {
            MapLocation k = new MapLocation(kx - 1, ky - 1);
            king = k;
        }
        king2 = age(rc.readSharedArray(A_K2BEAT)) <= 5 ? dec(rc.readSharedArray(A_K2)) : null;
        king3 = K3 > 0 && age(rc.readSharedArray(A_K3BEAT)) <= 5 ? dec(rc.readSharedArray(A_K3)) : null;
        if (SITE_FIX) { int sx = rc.readSharedArray(A_SITE); site = sx > 0 ? new MapLocation(sx - 1, rc.readSharedArray(A_SPARE) - 1) : null; }
        else site = dec(rc.readSharedArray(A_SITE));
        if (site != null && (siteSeenLoc == null || !siteSeenLoc.equals(site))) { siteSeenLoc = site; siteSeen = round; }
        if (K2_FAR > 0) {
            int gv = rc.readSharedArray(A_KGOAL);
            if (gv != farKey) { farKey = gv; farSite = null; farFail = 0; }
            farGoal = gv > 0 ? dec(gv) : null;
        }
        int mv = rc.readSharedArray(A_MODE);
        sqBits = mv & 768;
        mode = mv & 7;
        austerity = (mv & 64) != 0;
        food = (mv & 128) != 0;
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
            else if (mi.isDirt()) { known[i] = DIRT; seenPass[l.y] |= 1L << l.x; }
            else { known[i] = FREE; seenPass[l.y] |= 1L << l.x; }
            if (mi.hasCheeseMine()) addMine(l, false);
        }
        if (SYMW > 0) symTiles(infos);
        int s = sectorOf(me);
        if (SECT_R == 0 || cheb(me, sectorCenter(s)) <= SECT_R) mySect |= 1L << s;
        // dead end check for the tile we stand on
        markDead(me);
    }

    /** v20 A3: the symmetry left when exactly one is (-1 otherwise). */
    static int symOnly() {
        int em = elimMask | boardElim;
        return em == 6 ? 0 : em == 5 ? 1 : em == 3 ? 2 : -1;
    }
    /** v20 A3: rule out symmetries with stone tiles (stone never changes); once one is left, copy what we see onto its mirror. */
    static void symTiles(MapInfo[] infos) {
        int em = elimMask | boardElim;
        if (em == 7 || Clock.getBytecodesLeft() < 5000) return;
        int so = symOnly();
        if (so >= 0 && (SYMW & 2) == 0) return;
        for (MapInfo mi : infos) {
            MapLocation l = mi.getMapLocation();
            boolean w = mi.isWall();
            for (int s = 0; s < 3; s++) {
                if ((em & (1 << s)) != 0) continue;
                int mx = s == 2 ? l.x : W - 1 - l.x, my = s == 1 ? l.y : H - 1 - l.y;
                int i2 = (mx << 6) | my;
                byte k = known[i2];
                if (k == UNK) {
                    if (s == so && symOk[s] >= 8) {
                        if (w) { known[i2] = WALL; pass[my] &= ~(1L << mx); }
                        else if (mi.isDirt()) known[i2] = DIRT;
                    }
                    continue;
                }
                if ((k == WALL) == w) { if (w) symOk[s]++; continue; }
                if ((SYMW & 1) != 0 && so < 0 && (em | (1 << s)) != 7) { elimMask |= 1 << s; em |= 1 << s; }
            }
        }
    }
    /** v20 A3: copy older stone / dirt tiles onto their mirror tiles, a column per turn while bytecodes last. */
    static void symFill() {
        int so = symOnly();
        if (so < 0 || symOk[so] < 8 || symCol >= W) return;
        while (symCol < W && Clock.getBytecodesLeft() > 2500) {
            int x = symCol++;
            int mx = so == 2 ? x : W - 1 - x;
            for (int y = 0; y < H; y++) {
                byte k = known[(x << 6) | y];
                if (k != WALL && k != DIRT) continue;
                int my = so == 1 ? y : H - 1 - y;
                int i2 = (mx << 6) | my;
                if (known[i2] != UNK) continue;
                known[i2] = k;
                if (k == WALL) pass[my] &= ~(1L << mx);
            }
        }
    }

    static void markDead(MapLocation t) {
        int i0 = idx(t);
        if (isDead(i0)) return;
        if (king != null && t.distanceSquaredTo(king) <= 18) return;
        for (int k = 0; k < nMines; k++) if (mines[k].distanceSquaredTo(t) <= 13) return;
        int open = 0;
        for (Direction d : DIRS) {
            MapLocation n = t.add(d);
            if (n.x < 0 || n.y < 0 || n.x >= W || n.y >= H) continue;
            int i = idx(n);
            if (known[i] == WALL || isDead(i)) continue;
            open++;
            if (open > 1) return;
        }
        setDead(i0);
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
                case T_HOLD: {
                    if (STAGE > 0 && m.getRound() >= round - 3) { int c = b & 63; if (c > hdG || round - hdGR > 3) { hdG = c; hdGR = round; } }
                    break;
                }
                case T_GO: {
                    if (GATHER > 0) { MapLocation rl = unpackXY(b & 0xFFF), myR = dec(rc.readSharedArray(A_RALLY)); if (myR != null && cheb(rl, myR) <= 2 && m.getRound() > gaGoR) gaGoR = m.getRound(); }
                    break;
                }
                case T_SITE: { if (K2_FAR > 0 && farGoal != null) { MapLocation c = unpackXY(b & 0xFFF); if (farSite == null || siteScore(c) < siteScore(farSite)) farSite = c; } break; }
                case T_HELP: { int r = roundFrom8((b >> 12) & 255); if (r >= helpRound) { helpLoc = unpackXY(b & 0xFFF); helpRound = r; } break; }
                case T_TRAP: {
                    int r = roundFrom8((b >> 12) & 255);
                    if (TRAP_REPORT && round - r <= 60) { avoidLoc = unpackXY(b & 0xFFF); avoidUntil = r + 80; if (myMine >= 0 && myMine < nMines && mines[myMine].distanceSquaredTo(avoidLoc) <= 2 && rc.getRawCheese() == 0) abandonMine(); }
                    break;
                }
                default: break;
            }
        }
        lastSqueakRead = round - 1;
    }

    /** One squeak per turn: the most useful fact the king (or the rats between us and the king) may not have. */
    static void gossip(RobotInfo cat) throws GameActionException {
        if (sqDone == round) return;   // v15 K2_FAR: already squeaked the site this turn (one squeak per turn)
        // squeaks pull hunting cats toward us: stay quiet with a cat around
        for (int i = 0; i < 2; i++) if (catLoc[i] != null && round - catRound[i] <= 2 && catLoc[i].distanceSquaredTo(rc.getLocation()) <= 64) return;
        MapLocation here = rc.getLocation();
        boolean nearKing = king != null && here.distanceSquaredTo(king) <= 16;
        if (MINE_BAD > 0 && badReport != null && nearKing) {
            int bi = boardIndex(badReport);
            badReport = null;
            if (bi >= 0) { rc.squeak((T_BAD << 28) | bi); return; }
        }
        if (nearKing && assignPending && myMine >= 0) {
            int bi = boardIndex(mines[myMine]);
            if (bi >= 0) { rc.squeak((T_ASSIGN << 28) | bi); assignPending = false; return; }
        }
        if ((MP & 1) != 0 && nearKing && obsPend != 0) {
            int j = Integer.numberOfTrailingZeros(obsPend);
            obsPend &= ~(1 << j);
            boolean op = (SITE2 & 8) == 0 ? round - obsR[j] <= 200 : obsR[j] > 0 && round - obsR[j] <= 200;
            boolean oc = (SITE2 & 8) != 0 && obsCatR[j] > 0 && round - obsCatR[j] <= 200;
            boolean of = ((SITE2 & 8) != 0 || (SITE3 & 1) != 0) && obsFoeR[j] > 0 && round - obsFoeR[j] <= 60 && obsFoeN[j] > 0;
            if (op || oc || of) {
                int bk = 0;
                while (bk < 7 && obsV[j] >= MP_T[bk + 1]) bk++;
                rc.squeak(((obsR[j] & 255) << 12) | (bk << 4) | j | (op ? 0 : 256) | (oc ? 128 | ((obsCatR[j] & 255) << 20) : 0) | (of ? obsFoeN[j] << 9 : 0));
                if (oc) obsCatR[j] = 0;
                if (of) obsFoeN[j] = 0;
                return;
            }
        }
        if (TRAP_REPORT && trapMine != null && round - trapRound <= 60 && (nearKing || (round + myId) % 2 == 0)) {
            rc.squeak((T_TRAP << 28) | ((trapRound & 255) << 12) | packXY(trapMine));
            if (nearKing) trapMine = null;
            return;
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
            int cnt = info & 15, risk = (info >> 4) & 3, pE = MP_T[(info >> 7) & 7];
            boolean strong = (FRONT_MINE & 1) != 0 && war && frontStrong();
            if (risk >= 2 && !strong) continue;
            int d = cheb(king, m);
            if (king2 != null) d = Math.min(d, cheb(king2, m));
            if (king3 != null) d = Math.min(d, cheb(king3, m));
            int capSlots = (OPENING == 1 && round < 300) ? 1 : 1 + d / 10;
            if (capSlots > 4) capSlots = 4;
            if (KING_MINE == 2 && d <= 3) capSlots = (FRONT_MINE & 2) != 0 ? (KING_PICK > 0 ? KP_SLOTS : 2) : 3;   // the king's own mine: a short ration line
            boolean eside = war && ekLoc != null && m.distanceSquaredTo(ekLoc) < m.distanceSquaredTo(king);
            if (eside && ((FRONT_MINE & 8) != 0 ? (cheb(m, ekLoc) <= (strong ? 7 : FM_BASE) || (risk >= 1 && !strong)) : (!strong || cheb(m, ekLoc) <= 7))) continue; // enemy side
            if (strong && (eside || risk >= 2)) capSlots += 2;          // v16 FRONT_MINE: the contested mine gets the numbers
            if (STYLE == 3 && d > 12) continue;
            if (MINE_SPREAD && avoidLoc != null && round < avoidUntil && avoidLoc.distanceSquaredTo(m) <= 2) continue;
            if (MINE_BAD > 0 && ((info & 64) != 0 || badLocal(m))) continue;
            int score = d + 25 * cnt / capSlots + (cnt >= capSlots ? 200 : 0) + risk * 40 + (risk == 1 ? CAT_MINE : 0);
            boolean pl = (MP & 2) != 0 && pE >= MP_MIN && pE >= 20 * (cnt + 1) && !mpEnemy(m);
            if (pl) score = d + 25 * cnt / Math.min(4, 1 + pE / 200) + risk * 40 + (risk == 1 ? CAT_MINE : 0) - Math.min(MP_MAX, pE / MP_DIV);
            if (myMine >= 0 && myMine < nMines && mines[myMine].distanceSquaredTo(m) <= 2) score -= 3; // keep our mine on ties
            if (score < bestScore) { bestScore = score; best = i; mpBest = pl; }
        }
        if (XF > 0 && best >= 0 && bestScore >= 200 && myId % XF == 0 && (mySect | boardSect) != -1L) { myMine = -1; return; }
        if (best < 0) return;
        myMinePile = mpBest;
        MapLocation m = dec(rc.readSharedArray(A_MINES + best));
        addMine(m, true);
        for (int i = 0; i < nMines; i++) if (Math.abs(mines[i].x - m.x) <= 1 && Math.abs(mines[i].y - m.y) <= 1) { myMine = i; break; }
        myMineSince = round;
        idleAtMine = 0;
        assignPending = true;
        if (bestScore >= 200 && (explorer || (EXPLORE_FULL > 0 && round < EXPLORE_FULL))) myMine = -1; // all mines full: explorers keep looking
    }

    static void abandonMine() {
        myMine = -1;
        idleAtMine = 0;
    }

    /** v20 D: mine m is clearly on the enemy side (3+ tiles nearer the enemy king, or a start the symmetry still allows). */
    static boolean mpEnemy(MapLocation m) {
        MapLocation h = king != null ? king : home0;
        if (h == null) return false;
        if (ekLoc != null) return cheb(m, ekLoc) + 3 <= cheb(m, h);
        if (home0 == null) return false;
        for (int s = 0; s < 3; s++) {
            if (((elimMask | boardElim) & (1 << s)) != 0) continue;
            if (cheb(m, symGuess(home0, s)) + 3 <= cheb(m, home0)) return true;
        }
        return false;
    }

    /** v20 B5 SITE2 8: a cat or enemy rats in sight within 7 of a board mine: kept per mine, told to the king with its pile report. */
    static void mineSeen(MapLocation catL, MapLocation foeC, int nf) throws GameActionException {
        if (nMines == 0 || (round - cmnLast < 5 && nf <= cmnN)) return;
        if (round - mBiRound >= 50) { for (int i = 0; i < 24; i++) mBi[i] = -1; mBiRound = round; }
        cmnLast = round;
        cmnN = nf;
        for (int i = 0; i < nMines && i < 24; i++) {
            if (!mineOnBoard[i]) continue;
            boolean c = catL != null && cheb(catL, mines[i]) <= 7, f = foeC != null && cheb(foeC, mines[i]) <= 7;
            if (!c && !f) continue;
            int j = mBi[i];
            if (j < 0) { j = boardIndex(mines[i]); if (j < 0 || j >= 14) continue; mBi[i] = j; }
            if (c) obsCatR[j] = round;
            if (f && (round - obsFoeR[j] > 60 || nf > obsFoeN[j])) { obsFoeN[j] = Math.min(7, nf); obsFoeR[j] = round; }
            obsPend |= 1 << j;
        }
    }

    /** v20 D MP&1: the cheese we see lying in the 9x9 spawn square of the nearest board mine (within 6), kept as the most seen over a few turns. */
    static void mpObserve(MapInfo[] infos) throws GameActionException {
        if (((round + myId) & 1) != 0 || nMines == 0) return;
        if (round - mBiRound >= 50) { for (int i = 0; i < 24; i++) mBi[i] = -1; mBiRound = round; }
        int bi = -1, bd = 7;
        if (myMine >= 0 && myMine < nMines && cheb(me, mines[myMine]) <= 6) bi = myMine;
        else for (int i = 0; i < nMines; i++) { int d = cheb(me, mines[i]); if (d < bd) { bd = d; bi = i; } }
        if (bi < 0 || !mineOnBoard[bi]) return;
        int j = mBi[bi];
        if (j < 0) { j = boardIndex(mines[bi]); if (j < 0 || j >= 14) return; mBi[bi] = j; }
        MapLocation c = mines[bi];
        int nv = 0, sum = 0;
        for (MapInfo mi : infos) {
            MapLocation l = mi.getMapLocation();
            if (Math.abs(l.x - c.x) > 4 || Math.abs(l.y - c.y) > 4 || mi.isWall()) continue;
            nv++;
            sum += mi.getCheeseAmount();
        }
        if (nv < MP_VIS) return;
        if (round - obsR[j] <= 4) { if (sum > obsV[j]) obsV[j] = sum; } else obsV[j] = sum;
        obsR[j] = round;
        obsPend |= 1 << j;
    }

    static void scan() throws GameActionException {
        if (FACE > 0 && war && thrLoc != null && round - thrRound <= FACE && cheb(rc.getLocation(), thrLoc) <= 3 && !rc.getLocation().equals(thrLoc)) {
            Direction t = rc.getLocation().directionTo(thrLoc);
            if (rc.getDirection() != t && rc.canTurn(t)) rc.turn(t);
            return;
        }
        // turn in place to look for fresh cheese (vision is a 90 degree cone)
        if (rc.isTurningReady() && round % 2 == 0) {
            Direction d = rc.getDirection().rotateRight().rotateRight();
            if (rc.canTurn(d)) rc.turn(d);
        }
    }

    /** v17 DE_FIX: which rats head for the map centre while (almost) no mine is known. */
    static boolean deWant() {
        if ((DE_FIX & 1) != 0 && !explorer) return false;
        if ((DE_FIX & 2) != 0 && round < DE_FROM) return false;
        return nMines <= ((DE_FIX & 4) != 0 ? 1 : 0);
    }

    /** v19 B3: c is closer to our first king than to every enemy start the symmetry still allows. */
    static boolean ownSide(MapLocation c) {
        int dh = c.distanceSquaredTo(home0);
        for (int s = 0; s < 3; s++) {
            if (((elimMask | boardElim) & (1 << s)) != 0) continue;
            if (c.distanceSquaredTo(symGuess(home0, s)) <= dh) return false;
        }
        return true;
    }

    /** v20 A2: the tile of sector s nearest its centre (then nearest us) that is not known stone / dirt / dead end; null if none. */
    static MapLocation sectorPoint(int s) {
        int sx = s >> 3, sy = s & 7;
        MapLocation c = sectorCenter(s);
        int x0 = (sx * W + 7) / 8, x1 = ((sx + 1) * W - 1) / 8, y0 = (sy * H + 7) / 8, y1 = ((sy + 1) * H - 1) / 8;
        MapLocation best = null;
        int bs = Integer.MAX_VALUE;
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) {
            int i = (x << 6) | y;
            byte k = known[i];
            if (k == WALL || k == DIRT || isDead(i)) continue;
            int sc = Math.max(Math.abs(x - c.x), Math.abs(y - c.y)) * 8 + Math.max(Math.abs(x - me.x), Math.abs(y - me.y));
            if (sc < bs) { bs = sc; best = new MapLocation(x, y); }
        }
        return best;
    }
    /** v20 A2: t itself unless it is known stone / dirt; then the nearest tile within r that is not (null if none). */
    static MapLocation openNear(MapLocation t, int r) {
        byte k0 = known[(t.x << 6) | t.y];
        if (k0 != WALL && k0 != DIRT) return t;
        MapLocation best = null;
        int bs = Integer.MAX_VALUE;
        for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) {
            int x = t.x + dx, y = t.y + dy;
            if (x < 0 || y < 0 || x >= W || y >= H) continue;
            byte k = known[(x << 6) | y];
            if (k == WALL || k == DIRT) continue;
            int sc = Math.max(Math.abs(dx), Math.abs(dy)) * 8 + Math.max(Math.abs(x - me.x), Math.abs(y - me.y));
            if (sc < bs) { bs = sc; best = new MapLocation(x, y); }
        }
        return best;
    }

    static MapLocation exploreTarget() {
        navExploring = true;
        if (MID_FIRST > 0 && !mfOut && home0 != null) {
            if (bornRound >= MID_FIRST || cheb(me, home0) >= MF_D) mfOut = true;
            else { MapLocation c = new MapLocation(W / 2, H / 2); if (cheb(me, c) > 3) return c; mfOut = true; }
        }
        if (DIG_EXPLORE > 0 && round < DIG_EXPLORE && (DE_FIX == 0 ? nMines == 0 : deWant())) {
            MapLocation c = new MapLocation(W / 2, H / 2);
            if (cheb(me, c) > 3) return c;
        }
        if (STK > 0 && stkN >= 3 * STK && osTgt != null) { osTgt = null; stkN = 0; }
        if (EXP_FIX > 0 && osTgt != null) osTgt = openNear(osTgt, 3);
        if (osTgt != null) {
            if (round - bornRound > osLimit || cheb(me, osTgt) <= 2) osTgt = null;
            else return osTgt;
        }
        if (STK > 0 && stkN >= 3 * STK && exploreTgt != null) { mySect |= 1L << sectorOf(exploreTgt); exploreTgt = null; stkN = 0; }
        if (exploreTgt != null) {
            int s = sectorOf(exploreTgt);
            if (EXP_FIX > 0) {
                byte ek = known[(exploreTgt.x << 6) | exploreTgt.y];
                if (cheb(me, exploreTgt) <= 1) mySect |= 1L << s;
                else if (ek == WALL || ek == DIRT) { MapLocation p = sectorPoint(s); if (p == null) mySect |= 1L << s; else exploreTgt = p; }
            }
            boolean done = ((mySect | boardSect) >>> s & 1L) != 0;
            int limit = 2 * cheb(me, exploreTgt) + 40;
            if (done || round - exploreSince > Math.max(limit, 60)) {
                mySect |= 1L << s;
                exploreTgt = null;
            }
        }
        if (FAN > 0 && fanDir == null && home0 != null) {
            Direction mid = home0.directionTo(new MapLocation(W / 2, H / 2));
            if (mid == Direction.CENTER) mid = Direction.NORTH;
            int f = myId % 5;
            fanDir = f == 0 ? mid : f == 1 ? mid.rotateLeft() : f == 2 ? mid.rotateRight() : f == 3 ? mid.rotateLeft().rotateLeft() : mid.rotateRight().rotateRight();
        }
        if (exploreTgt == null) {
            long seen = mySect | boardSect;
            int best = -1, bestD = Integer.MAX_VALUE;
            for (int s = 0; s < 64; s++) {
                if ((seen >>> s & 1L) != 0) continue;
                MapLocation c = sectorCenter(s);
                int d = cheb(me, c) * 4 + ((s * 31 + myId) % 7);
                if (EXPLORE_OWN > 0 && home0 != null && !ownSide(c)) d += 1000;
                if (fanDir != null && round < FAN) { Direction cd = home0.directionTo(c); if (cd != fanDir && cd != fanDir.rotateLeft() && cd != fanDir.rotateRight()) d += 60; }
                if (d < bestD) { bestD = d; best = s; }
            }
            if (best < 0) {
                // everything seen: wander to a random spot
                exploreTgt = new MapLocation(rand(W), rand(H));
            } else {
                exploreTgt = EXP_FIX > 0 ? sectorPoint(best) : sectorCenter(best);
                if (exploreTgt == null) { mySect |= 1L << best; exploreTgt = sectorCenter(best); }
            }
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
            if (isKing) sc += (mode == MODE_FINISH || foes == 0 || rushNow) ? -2000 : 150;
            if (sc < bestScore) { bestScore = sc; target = ri; }
        }
        if (target == null) return false;
        boolean nearHome = king != null && me.distanceSquaredTo(king) <= 64;

        // wounded: step back if an enemy rat is next to us (and we are not cornered at home)
        if (hp <= RETREAT_HP && closest != null && closestD <= 8 && !nearHome) {
            biteBest(near);
            moveAway(closest.getLocation());
            return true;
        }
        // outnumbered away from home: fall back toward the king and fight there
        if (foes >= allies + RET_M && !nearHome && king != null && (mode != MODE_FINISH || (FINISH_FIX & 2) != 0) && !rushNow) {
            if (mode == MODE_FINISH) atkBan = round + 40;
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
        int bx = biteBoostOn(l);
        if (bx > 0 && rc.canAttack(l, bx)) { rc.attack(l, bx); return true; }
        if (rc.canAttack(l)) { rc.attack(l); return true; }
        return false;
    }

    /** One step that gets next to the target while as few enemies as possible can bite us there. */
    static void fightMove(RobotInfo target, RobotInfo[] near) throws GameActionException {
        MapLocation tl = target.getLocation();
        Direction best = Direction.CENTER;
        int bestS = Integer.MAX_VALUE;
        boolean st1 = (STAND23 & 1) != 0 && !rc.isActionReady() && st23Ring(near) > 0;
        for (int i = -1; i < 8; i++) {
            Direction d = i < 0 ? Direction.CENTER : DIRS[i];
            if (i >= 0 && !rc.canMove(d)) continue;
            MapLocation t = me.add(d);
            if (st1 && i >= 0 && st23Adj(t)) { if (STD23 != 0) st23M |= 1; continue; }   // v22j STAND23 1: we could not bite or grab there this turn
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
            if ((FIGHT_X & 2) != 0 && ri.getCarryingRobot() != null && ri.getCarryingRobot().getTeam() == us) sc -= 40;
            if (KING_GUARD && king != null && cheb(l, king) <= 2) sc -= 60;
            if (sc < best) { best = sc; target = ri; }
        }
        bk(8);
        if (target == null || ((mode == MODE_FINISH || rushNow) && foeKingR != null)) return fight(near, allies, foes);
        boolean tcHold = false;
        if (TRAPC22 != 0 && closest != null) {
            int tcc = cheb(me, closest.getLocation());
            tcHold = ((TRAPC22 & 1) != 0 && hp <= TC_HP && tcc <= 2) || ((TRAPC22 & 2) != 0 && tcc == 2);
        }
        if ((FIGHT_X & 1) != 0 && RATNAP && !((CLOSE_DEF & 2) != 0 && closeNow) && rc.isActionReady()) {
            RobotInfo nb = null;
            int nbs = Integer.MAX_VALUE;
            for (RobotInfo ri : near) {
                if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT) continue;
                MapLocation l = ri.getLocation();
                if (!me.isAdjacentTo(l)) continue;
                boolean blind = !ratSees(ri, me);
                if (!blind && ri.getHealth() >= hp) continue;
                int s = ri.getHealth() - (blind ? 30 : 0);
                if (s < nbs && rc.canCarryRat(l)) { nbs = s; nb = ri; }
            }
            if (nb != null) { rc.carryRat(nb.getLocation()); return true; }
        }
        bk(9);
        if (!tcHold && FLANK > 0 && ((MICRO21 & 2) == 0 || (MICRO21 & 8) != 0) && RATNAP && rc.isActionReady() && flankGrab(near, hp)) return true;
        bk(10);
        boolean nearHome = king != null && me.distanceSquaredTo(king) <= 64;
        int raw = rc.getRawCheese();
        if (BP_TRAP && raw >= 20 && !nearHome && closest != null && closestD > 2 && closestD <= 25 && rc.isActionReady() && rc.getNumberRatTraps() < 25
                && (!TRAP_LOS || clearLine(me, closest.getLocation()))) {
            Direction tw = me.directionTo(closest.getLocation());
            if (rc.getDirection() != tw && rc.canTurn(tw)) rc.turn(tw);
            Direction[] fan3 = {tw, tw.rotateLeft(), tw.rotateRight()};
            for (Direction d3 : fan3) {
                MapLocation t3 = me.add(d3);
                if (rc.canPlaceRatTrap(t3)) { rc.placeRatTrap(t3); raw = rc.getRawCheese(); break; }
            }
        }
        if (MELEE_TRAP > 0 && closest != null && closestD >= 4 && closestD <= 8 && rc.isActionReady() && round - mtLast >= MT_GAP
                && rc.getNumberRatTraps() < 25 && rc.getAllCheese() >= MT_FLOOR + 20 && !((KDEF23 & 4) != 0 && kdKeep())) {
            MapLocation cl = closest.getLocation();
            Direction tw = me.directionTo(cl);
            if (rc.getDirection() != tw && rc.canTurn(tw)) rc.turn(tw);
            Direction[] c3 = {tw, tw.rotateLeft(), tw.rotateRight()};
            for (Direction d3 : c3) {
                MapLocation t3 = me.add(d3);
                if (!t3.isAdjacentTo(cl) || !rc.canPlaceRatTrap(t3)) continue;
                rc.placeRatTrap(t3);
                mtLast = round;
                if (STD23 != 0) st23M |= 128;
                if ((STAND23 & 32) != 0 && !(KING_GUARD && king != null && cheb(cl, king) <= 2)
                        && !(closest.getCarryingRobot() != null && closest.getCarryingRobot().getTeam() == us) && st23Strong(near, hp)) {
                    if (st23Retreat(cl)) { if (STD23 != 0) st23M |= 32; }
                    else if (STD23 != 0) st23M |= 1024;
                }
                return true;   // hold here: let it walk onto the trap
            }
        }
        if (raw >= 20 && !nearHome && closestD > 8) return false; // loaded: deliver first, fight later
        if (hp <= RETREAT_HP && closest != null && closestD <= 8 && !nearHome) {
            faceBite(closest.getLocation());
            moveAway(closest.getLocation());
            return true;
        }
        if (foes >= allies + RET_M && !nearHome && king != null && !rushNow) {
            if ((FINISH_FIX & 2) != 0 && mode == MODE_FINISH) atkBan = round + 40;
            if (closestD <= 2) faceBite(closest.getLocation());
            navTo(king, true);
            return true;
        }
        bk(11);
        if ((MICRO21 & 2) != 0 && micro21(target, near, hp)) return true;
        MapLocation tl = target.getLocation();
        // ratnap a weaker or unaware rat next to us
        if (STD23 != 0 && (STAND23 & 16) != 0 && RATNAP && rc.isActionReady() && me.isAdjacentTo(tl) && target.getHealth() <= ST_KILL
                && (target.getHealth() + 10 <= hp || !ratSees(target, me))) st23M |= 16;
        if (RATNAP && !((CLOSE_DEF & 2) != 0 && closeNow) && rc.isActionReady() && me.isAdjacentTo(tl) && (target.getHealth() + 10 <= hp || !ratSees(target, me))
                && !((STAND23 & 16) != 0 && target.getHealth() <= ST_KILL) && rc.canCarryRat(tl)) {
            rc.carryRat(tl);
            postGrab23(near, target.getID());
            return true;
        }
        boolean bit = faceBite(tl);
        if (!bit && closest != null && closestD <= 2) bit = faceBite(closest.getLocation());
        if ((STAND23 & 10) != 0 && !bit && !tcHold && closest != null && closestD >= 4 && closestD <= 8 && stance23(target, closest, near, hp)) return true;
        boolean sfm = false;
        if (tcHold) { }   // v22d TRAPC22: no step this turn
        else if ((SAFE22 & 2) != 0 && me.distanceSquaredTo(tl) <= 20 && (rc.isMovementReady() || rc.isTurningReady()) && Clock.getBytecodesLeft() > SF_BC
                && !(KING_GUARD && king != null && cheb(tl, king) <= 2)) { safeMove(target, near, bit); sfm = true; }
        else if (rc.isMovementReady() && me.distanceSquaredTo(tl) <= 20) fightMove(target, near);
        else if (rc.isMovementReady() && !me.isAdjacentTo(tl)) navTo(tl, false);
        me = rc.getLocation();
        bk(12);
        if ((STAND23 & 4) != 0 && !bit && rc.isActionReady() && regrab23(near, hp)) return true;
        if (!bit && (!sfm || rc.canAttack(tl))) bit = faceBite(tl);
        if ((BITE22 & 2) != 0 && !bit) bit = biteAny();
        if (GUARD_FACE > 0 && rc.isTurningReady() && guardFace(near, tl)) return true;
        if (!sfm && me.isAdjacentTo(tl)) { Direction d = me.directionTo(tl); if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d); }
        return true;
    }

    /** v22c SAFE22 2: end a fight turn on the tile (stay or one step) and facing where the fewest enemy rats can grab us next turn,
     *  within 2 tiles of the target. An enemy rat grabs a rat next to it that cannot see it or has strictly less hp, and may step first:
     *  one next to us (or two tiles away) is a threat when it is outside our view, stronger, or can step onto a free tile next to us
     *  outside our view. bit: we bit this turn already. */
    static void safeMove(RobotInfo target, RobotInfo[] near, boolean bit) throws GameActionException {
        MapLocation tl = target.getLocation();
        int hp = rc.getHealth(), ne = 0;
        for (RobotInfo e : near) {
            if (ne >= 5) break;
            if (e.getTeam() == us || e.getType() != UnitType.BABY_RAT || e.getCarryingRobot() != null) continue;
            MapLocation el = e.getLocation();
            if (cheb(me, el) > 3) continue;
            sfX[ne] = el.x; sfY[ne] = el.y; sfH[ne] = e.getHealth(); ne++;
        }
        for (int i = 0; i < gpN && ne < 5; i++) {   // seen last turn, out of view now: may still be there (hp unknown: stronger)
            MapLocation l = new MapLocation(gpX[i], gpY[i]);
            if (cheb(me, l) > 3 || rc.canSenseLocation(l)) continue;
            sfX[ne] = l.x; sfY[ne] = l.y; sfH[ne] = 1000; ne++;
        }
        int fm = 0;   // free tiles within 2 of us, bit (dx+2)*5+(dy+2); tiles out of view count as free; our own tile is free once we step
        for (int dx = -2; dx <= 2; dx++)
            for (int dy = -2; dy <= 2; dy++) {
                MapLocation q = me.translate(dx, dy);
                boolean fr;
                if (!rc.onTheMap(q)) fr = false;
                else if (!rc.canSenseLocation(q)) fr = true;
                else fr = rc.senseMapInfo(q).isPassable() && ((dx == 0 && dy == 0) || !rc.canSenseRobotAtLocation(q));
                if (fr) fm |= 1 << ((dx + 2) * 5 + dy + 2);
            }
        boolean act = !bit && rc.isActionReady(), mv = rc.isMovementReady(), tn = rc.isTurningReady();
        Direction cur = rc.getDirection();
        int curK = -1;
        for (int k = 0; k < 8; k++) if (DIRS[k] == cur) curK = k;
        int bestS = Integer.MAX_VALUE, bestD = -1, bestK = curK;
        for (int i = -1; i < 8; i++) {
            if (i >= 0 && (!mv || !rc.canMove(DIRS[i]))) continue;
            int tx = i < 0 ? 0 : SF_DX[i], ty = i < 0 ? 0 : SF_DY[i];
            MapLocation t = me.translate(tx, ty);
            int ct = cheb(t, tl);
            int base = (i < 0 ? -2 : (DIRS[i] == cur ? 0 : 2)) + SF_A * Math.max(0, ct - 2);
            for (int e = 0; e < ne; e++) {
                int ex = sfX[e] - t.x, ey = sfY[e] - t.y;
                int c = Math.max(Math.abs(ex), Math.abs(ey));
                sfC[e] = c;
                if (c > 2 || c == 0) continue;
                int m = 0;
                for (int j = 0; j < 8; j++) {
                    int qx = tx + SF_DX[j], qy = ty + SF_DY[j];
                    if (qx < -2 || qx > 2 || qy < -2 || qy > 2 || (fm & (1 << ((qx + 2) * 5 + qy + 2))) == 0) continue;
                    int rx = ex - SF_DX[j], ry = ey - SF_DY[j];
                    if (rx < -1 || rx > 1 || ry < -1 || ry > 1 || (rx == 0 && ry == 0)) continue;
                    m |= 1 << j;
                }
                sfM[e] = m;
                sfJ[e] = c == 1 ? SF_DIDX[(ex + 1) * 3 + ey + 1] : -1;
            }
            int bj = ct == 1 ? SF_DIDX[(tl.x - t.x + 1) * 3 + tl.y - t.y + 1] : -1;
            int k0 = tn ? 0 : curK, k1 = tn ? 7 : curK;
            for (int k = k0; k <= k1; k++) {
                if (k < 0) continue;
                int vis = SF_VIS[k], s = base;
                for (int e = 0; e < ne; e++) {
                    int c = sfC[e];
                    if (c > 2 || c == 0) continue;
                    boolean open = (sfM[e] & ~vis) != 0;
                    if (c == 1) s += (open || (vis & (1 << sfJ[e])) == 0 || sfH[e] > hp) ? SF_W1 : 3;
                    else if (open) s += SF_W2;
                    else if (sfH[e] > hp) s += SF_WK;
                }
                if (act && bj >= 0 && (vis & (1 << bj)) != 0) s -= SF_B;
                if (k != curK) s += 1;
                if (s < bestS) { bestS = s; bestD = i; bestK = k; }
            }
        }
        if (bestD >= 0) {
            Direction d = DIRS[bestD];
            if (cur == d && rc.canMoveForward()) rc.moveForward();
            else if (rc.canMove(d)) rc.move(d);
            me = rc.getLocation();
        }
        if (bestK >= 0 && bestK != curK && rc.canTurn(DIRS[bestK])) rc.turn(DIRS[bestK]);
    }

    // ---------------- v21 C2 MICRO21 ----------------
    static final int[] M21DX = {0, 1, 1, 1, 0, -1, -1, -1}, M21DY = {1, 1, 0, -1, -1, -1, 0, 1};
    static final int[] M21IDX = {5, 6, 7, 4, -1, 0, 3, 2, 1};   // DIRS index of (dx, dy), by (dx + 1) * 3 + dy + 1
    static final int M21NO = -1000000;
    static int[] M21REACH = null, M21CONE = null;
    static int[] m21Fr = new int[25], m21RM = new int[8], m21GX = new int[6], m21GY = new int[6], m21GM = new int[6];
    static RobotInfo[] m21E = new RobotInfo[8];
    static int[] m21AQ = new int[16], m21AV = new int[16], m21AE = new int[16];
    static boolean[] m21AG = new boolean[16];
    static int[] rmR = null, rmV = null, rmH = null;
    static int m21CarId = -1, m21CarR = 0, m21BD = -1;

    static void m21Init() {
        M21REACH = new int[25];
        for (int rx = -2; rx <= 2; rx++)
            for (int ry = -2; ry <= 2; ry++) {
                int m = 0;
                for (int k = 0; k < 8; k++) if (Math.abs(M21DX[k] - rx) <= 1 && Math.abs(M21DY[k] - ry) <= 1) m |= 1 << k;
                M21REACH[(rx + 2) * 5 + ry + 2] = m;
            }
        M21CONE = new int[8];
        for (int f = 0; f < 8; f++) M21CONE[f] = (1 << f) | (1 << ((f + 1) & 7)) | (1 << ((f + 7) & 7));
    }

    /** v21 C2 MICRO21 2: this turn's step (or none), the facing we end with and a bite / grab, scored together. false = nothing ready. */
    static boolean micro21(RobotInfo target, RobotInfo[] near, int hp) throws GameActionException {
        boolean mv = rc.isMovementReady(), act = rc.isActionReady(), trn = rc.isTurningReady();
        if (!mv && !act && !trn) return false;
        int bl0 = Clock.getBytecodesLeft();
        if (bl0 < 9000) { if (DG21) rc.setIndicatorString("M21X " + bl0); return false; }
        if (M21REACH == null) m21Init();
        int ci = rc.getDirection().ordinal();
        if (ci > 7) ci = 0;
        MapLocation tl = target.getLocation();
        boolean kd = KING_GUARD && king != null && cheb(tl, king) <= 2;
        int aw = MC_AW * (kd ? MC_KAW : 1), nAl = 0;
        int[] fr = m21Fr;
        for (int dx = -2; dx <= 2; dx++) {
            int x = me.x + dx;
            for (int dy = -2; dy <= 2; dy++) {
                int y = me.y + dy, v = 0;
                if (x >= 0 && y >= 0 && x < W && y < H) { byte kk = known[(x << 6) | y]; v = (kk == WALL || kk == DIRT) ? 0 : 1; }
                fr[(dx + 2) * 5 + dy + 2] = v;
            }
        }
        int nE = 0;
        for (RobotInfo r : near) {
            MapLocation l = r.getLocation();
            int dx = l.x - me.x, dy = l.y - me.y;
            if (r.getType() == UnitType.BABY_RAT) {
                if (dx >= -2 && dx <= 2 && dy >= -2 && dy <= 2) fr[(dx + 2) * 5 + dy + 2] = 0;
                if (r.getTeam() != us && nE < 8 && dx >= -3 && dx <= 3 && dy >= -3 && dy <= 3) m21E[nE++] = r;
                else if (r.getTeam() == us && dx >= -3 && dx <= 3 && dy >= -3 && dy <= 3) nAl++;
            } else {
                for (int ax = dx - 1; ax <= dx + 1; ax++) {
                    if (ax < -2 || ax > 2) continue;
                    for (int ay = dy - 1; ay <= dy + 1; ay++) if (ay >= -2 && ay <= 2) fr[(ax + 2) * 5 + ay + 2] = 0;
                }
            }
        }
        fr[12] = 1;   // our tile is free once we step off it
        int gw = kd ? MC_KGW : MC_GW;
        if (nAl + 1 >= nE) gw = gw * MC_SUPP / 100;
        if (nE == 0 && me.distanceSquaredTo(tl) > 20) return false;   // nothing close: the path search walks us there
        int nG = 0;   // enemy rats seen last turn within 3 tiles, out of view now: they may still be there
        for (int i = 0; i < gpN && nG < 6; i++) {
            int gx = gpX[i], gy = gpY[i];
            if (Math.abs(gx - me.x) > 3 || Math.abs(gy - me.y) > 3) continue;
            if (rc.canSenseLocation(new MapLocation(gx, gy))) continue;
            m21GX[nG] = gx; m21GY[nG] = gy; nG++;
        }
        int bb = biteBoost();
        // bites / grabs from our own tile (before a step)
        int nB = 0;
        if (act)
            for (int e = 0; e < nE && nB < 8; e++) {
                RobotInfo er = m21E[e];
                MapLocation el = er.getLocation();
                int rx = el.x - me.x, ry = el.y - me.y;
                if (rx < -1 || rx > 1 || ry < -1 || ry > 1) continue;
                int eh = er.getHealth(), kg = KING_GUARD && king != null && cheb(el, king) <= 2 ? 1 : 0;
                boolean g = RATNAP && er.getCarryingRobot() == null && (eh < hp || !ratSees(er, me));
                m21AQ[nB] = M21IDX[(rx + 1) * 3 + ry + 1]; m21AE[nB] = e; m21AG[nB] = g;
                m21AV[nB] = g ? MC_GV + kg * 20 + (100 - eh) / 5 : 10 + (100 - eh) / 10 + (eh <= 10 + bb ? 25 : 0) + kg * 10;
                nB++;
            }
        int bestS = Integer.MAX_VALUE, bK = -1, bF = ci, bA = -1;
        boolean bG = false, bBefore = false;
        for (int k = -1; k < 8; k++) {
            if (Clock.getBytecodesLeft() < 2500) break;
            int ox = 0, oy = 0;
            if (k >= 0) { if (!mv || !rc.canMove(DIRS[k])) continue; ox = M21DX[k]; oy = M21DY[k]; }
            int tx = me.x + ox, ty = me.y + oy;
            int fm = 0;
            for (int j = 0; j < 8; j++) if (fr[(ox + M21DX[j] + 2) * 5 + oy + M21DY[j] + 2] != 0) fm |= 1 << j;
            for (int e = 0; e < nE; e++) {
                RobotInfo er = m21E[e];
                MapLocation el = er.getLocation();
                int rx = el.x - tx, ry = el.y - ty, m = 0;
                if (rx >= -2 && rx <= 2 && ry >= -2 && ry <= 2 && er.getCarryingRobot() == null) {
                    m = M21REACH[(rx + 2) * 5 + ry + 2] & fm;
                    if (rx >= -1 && rx <= 1 && ry >= -1 && ry <= 1) { int q = M21IDX[(rx + 1) * 3 + ry + 1]; if (q >= 0) m |= 1 << q; }
                }
                m21RM[e] = m;
            }
            for (int g = 0; g < nG; g++) {
                int rx = m21GX[g] - tx, ry = m21GY[g] - ty, m = 0;
                if (rx >= -2 && rx <= 2 && ry >= -2 && ry <= 2) {
                    m = M21REACH[(rx + 2) * 5 + ry + 2] & fm;
                    if (rx >= -1 && rx <= 1 && ry >= -1 && ry <= 1) { int q = M21IDX[(rx + 1) * 3 + ry + 1]; if (q >= 0) m |= 1 << q; }
                }
                m21GM[g] = m;
            }
            // bites / grabs after the step
            int nA = nB;
            if (act && k >= 0) {
                MapLocation t = me.add(DIRS[k]);
                for (int e = 0; e < nE && nA < 16; e++) {
                    RobotInfo er = m21E[e];
                    MapLocation el = er.getLocation();
                    int rx = el.x - tx, ry = el.y - ty;
                    if (rx < -1 || rx > 1 || ry < -1 || ry > 1) continue;
                    int eh = er.getHealth(), kg = KING_GUARD && king != null && cheb(el, king) <= 2 ? 1 : 0;
                    boolean g = RATNAP && er.getCarryingRobot() == null && (eh < hp || !ratSees(er, t));
                    m21AQ[nA] = M21IDX[(rx + 1) * 3 + ry + 1]; m21AE[nA] = e; m21AG[nA] = g;
                    m21AV[nA] = g ? MC_GV + kg * 20 + (100 - eh) / 5 : 10 + (100 - eh) / 10 + (eh <= 10 + bb ? 25 : 0) + kg * 10;
                    nA++;
                }
            }
            int ct = Math.max(Math.abs(tl.x - tx), Math.abs(tl.y - ty));
            int base = ct <= 1 ? 0 : (ct - 1) * aw;
            for (int f = 0; f < 8; f++) {
                if (f != ci && !trn) continue;
                int cone = M21CONE[f];
                int s = base + ((k < 0 || k == ci || k == f) ? 0 : 3);
                int aV = 0, aI = -1;
                for (int a = 0; a < nA; a++) {
                    if ((cone & (1 << m21AQ[a])) == 0) continue;
                    if (m21AV[a] > aV) { aV = m21AV[a]; aI = a; }
                }
                int gE = aI >= 0 && m21AG[aI] ? m21AE[aI] : -1;
                s -= aV;
                for (int e = 0; e < nE; e++) {
                    int m = m21RM[e];
                    if (m == 0 || e == gE) continue;
                    s += ((m & ~cone & 255) != 0 || m21E[e].getHealth() > hp) ? gw : MC_BW;
                }
                for (int g = 0; g < nG; g++) {
                    int m = m21GM[g];
                    if (m != 0) s += (m & ~cone & 255) != 0 ? gw * 2 / 3 : MC_BW;
                }
                if (s < bestS) { bestS = s; bK = k; bF = f; bA = aI >= 0 ? m21AE[aI] : -1; bG = aI >= 0 && m21AG[aI]; bBefore = aI >= 0 && aI < nB && k >= 0; }
            }
        }
        if (bestS == Integer.MAX_VALUE) return false;
        Direction fD = DIRS[bF];
        RobotInfo ae = bA >= 0 ? m21E[bA] : null;
        if (DG21) rc.setIndicatorString("M21 " + bl0 + " " + Clock.getBytecodesLeft() + " k" + bK + " f" + bF + (ae == null ? " -" : (bG ? " g" : " b") + (bBefore ? "0" : "1")) + " s" + bestS + " e" + nE + " h" + nG);
        if (bBefore && ae != null) {
            if (rc.getDirection() != fD && rc.canTurn(fD)) rc.turn(fD);
            m21Act(ae, bG);
            if (bK >= 0) m21Step(bK);
            return true;
        }
        if (bK >= 0) {
            Direction md = DIRS[bK];
            if (bK != ci && bK == bF && rc.canTurn(md)) rc.turn(md);
            m21Step(bK);
        }
        if (rc.getDirection() != fD && rc.canTurn(fD)) rc.turn(fD);
        if (ae != null) m21Act(ae, bG);
        return true;
    }

    static void m21Step(int k) throws GameActionException {
        Direction md = DIRS[k];
        if (rc.getDirection() == md && rc.canMoveForward()) rc.moveForward();
        else if (rc.canMove(md)) rc.move(md);
        me = rc.getLocation();
    }

    static void m21Act(RobotInfo e, boolean grab) throws GameActionException {
        MapLocation l = e.getLocation();
        if (grab && rc.canCarryRat(l)) { rc.carryRat(l); return; }
        int bx = biteBoostOn(l);
        if (bx > 0 && rc.canAttack(l, bx)) rc.attack(l, bx);
        else if (rc.canAttack(l)) rc.attack(l);
    }

    /** v21 C2 MICRO21 1: what a throw from p toward DIRS[d] is worth (M21NO: the tile in front is taken). Looks up to tile maxK. */
    static int thr21(MapLocation p, int d, int chp, int maxK) {
        int dx = M21DX[d], dy = M21DY[d];
        int x = p.x + dx, y = p.y + dy;
        if (x < 0 || y < 0 || x >= W || y >= H) return M21NO;
        int i = (x << 6) | y;
        if (known[i] == WALL || known[i] == DIRT) return M21NO;
        if (rmR[i] == round && rmV[i] != 0) return M21NO;
        int pen = MC_UNS > 0 && !rc.canSenseLocation(new MapLocation(x, y)) ? MC_UNS : 0;
        int land = (chp <= 10 ? 50 : (THR22 & 4) != 0 ? TH_LAND : 10) - pen;
        int kc0 = (THR22 & 2) != 0 && king != null ? cheb(p, king) : 99;
        if (kc0 > 4) kc0 = 99;
        for (int k = 2; k <= maxK; k++) {
            x += dx; y += dy;
            if (x < 0 || y < 0 || x >= W || y >= H) return THR22 == 0 ? land : land + thExtra(x - dx, y - dy, kc0, false);   // off the map: it lands at the edge
            i = (x << 6) | y;
            int dmg = 50 - 4 * k, kb = (chp <= dmg ? 40 : 0) - pen;
            if (rmR[i] == round) {
                int v = rmV[i];
                if (v == 5) return 130 - pen;                                 // into a cat: dead
                if (v == 1) { int h2 = rmH[i]; return dmg + kb + Math.min(dmg, h2) + (h2 <= dmg ? 30 : 0) + (THR22 == 0 ? 0 : thExtra(x - dx, y - dy, kc0, chp > dmg)); }
                if (v == 3) return 3 * dmg + kb;                              // the enemy king takes it too
                if (v == 2) {
                    if ((THR22 & 1) == 0) return kb - dmg + (THR22 == 0 ? 0 : thExtra(x - dx, y - dy, kc0, false));
                    int h2 = rmH[i];
                    if (h2 <= dmg) return kb - dmg - 60;                      // ours would die too
                    return dmg + kb - (chp <= dmg ? dmg * 3 / 4 : dmg) + thExtra(x - dx, y - dy, kc0, chp > dmg);
                }
                if (v == 4) return -1000;
            }
            byte kk = known[i];
            if (kk == WALL || kk == DIRT) return dmg + kb + (THR22 == 0 ? 0 : thExtra(x - dx, y - dy, kc0, chp > dmg));
        }
        return THR22 == 0 ? land : land + thExtra(x, y, kc0, false);
    }

    /** v22 THR22: what more a thrown enemy stopping at (sx, sy) is worth: bit 1 (stunned, i.e. it hit something and lives) our rats next to
     *  that tile bite it while it cannot act; bit 2 (thrower within 4 of our king: kc0 < 99) the tiles it ends up further from our king. */
    static int thExtra(int sx, int sy, int kc0, boolean stun) {
        int e = 0;
        if (stun && (THR22 & 1) != 0) {
            int n = 0;
            for (int ax = sx - 1; ax <= sx + 1; ax++) {
                if (ax < 0 || ax >= W) continue;
                for (int ay = sy - 1; ay <= sy + 1; ay++) {
                    if (ay < 0 || ay >= H) continue;
                    int j = (ax << 6) | ay;
                    if (rmR[j] == round && rmV[j] == 2) n++;
                }
            }
            e += TH_FOL * Math.min(3, n);
        }
        if (kc0 < 99 && king != null) {
            int g = Math.max(Math.abs(sx - king.x), Math.abs(sy - king.y)) - kc0;
            e += TH_KW * Math.max(-3, Math.min(8, g));
        }
        return e;
    }

    static int best21(MapLocation p, int chp, int only, int maxK) {
        int bS = M21NO;
        m21BD = -1;
        for (int d = 0; d < 8; d++) {
            if (only >= 0 && d != only) continue;
            int s = thr21(p, d, chp, maxK);
            if (s > bS) { bS = s; m21BD = d; }
        }
        return bS;
    }

    static void m21Map(RobotInfo[] nr) {
        if ((PRE23 & 1) != 0) { int sz = W << 6; if (rmR == null) rmR = new int[sz]; if (rmV == null) rmV = new int[sz]; if (rmH == null) rmH = new int[sz]; }
        else if (rmR == null) { rmR = new int[4096]; rmV = new int[4096]; rmH = new int[4096]; }
        for (RobotInfo r : nr) {
            MapLocation l = r.getLocation();
            UnitType ty = r.getType();
            int v = ty.isCatType() ? 5 : ty.isRatKingType() ? (r.getTeam() == us ? 4 : 3) : (r.getTeam() == us ? 2 : 1);
            int sz = ty == UnitType.BABY_RAT ? 0 : 1, h = r.getHealth();
            for (int ax = l.x - sz; ax <= l.x + sz; ax++) {
                if (ax < 0 || ax >= W) continue;
                for (int ay = l.y - sz; ay <= l.y + sz; ay++) {
                    if (ay < 0 || ay >= H) continue;
                    int i = (ax << 6) | ay;
                    rmR[i] = round; rmV[i] = v; rmH[i] = h;
                }
            }
        }
    }

    static void m21Throw(int d) throws GameActionException {
        Direction dd = DIRS[d];
        if (rc.getDirection() != dd && rc.canTurn(dd)) rc.turn(dd);
        if (rc.canThrowRat()) rc.throwRat();
    }

    /** v22g CARRY23 bit 2: the best throw from here among the directions whose front tile is free (rc.canDropRat: no vision needed);
     *  only the current facing when the turn is spent. Sets m21BD (-1: none). */
    static int best23(int chp, boolean trn, int ci) throws GameActionException {
        int bS = M21NO;
        m21BD = -1;
        for (int d = 0; d < 8; d++) {
            if (!trn && d != ci) continue;
            if (!rc.canDropRat(DIRS[d])) continue;
            int s = thr21(me, d, chp, 8);
            if (s == M21NO) s = M21NO + 1;               // free by the engine though our map says taken: still a throw
            if (s > bS) { bS = s; m21BD = d; }
        }
        return bS;
    }

    /** v22j STAND23 bit 1: enemy rats (hands free) exactly two tiles from us, into s23X/s23Y; returns how many. */
    static int st23Ring(RobotInfo[] near) {
        s23N = 0;
        for (RobotInfo e : near) {
            if (s23N >= 8) break;
            if (e.getTeam() == us || e.getType() != UnitType.BABY_RAT || e.getCarryingRobot() != null) continue;
            MapLocation l = e.getLocation();
            if (cheb(me, l) != 2) continue;
            s23X[s23N] = l.x; s23Y[s23N] = l.y; s23N++;
        }
        return s23N;
    }

    /** v22j STAND23 bit 1: t is next to one of the rats st23Ring found. */
    static boolean st23Adj(MapLocation t) {
        for (int k = 0; k < s23N; k++) if (Math.abs(t.x - s23X[k]) <= 1 && Math.abs(t.y - s23Y[k]) <= 1) return true;
        return false;
    }

    /** v22j STAND23 bits 2 and 8 (fight-review rule 4): the nearest enemy rat is two tiles away and nothing was grabbed or bitten. A stronger
     *  one within two tiles (more hp, hands free): bit 2 steps back to three tiles from every enemy rat without turning (strafe), then
     *  faces it; none stronger: bit 8 holds and faces it. False (go on as before) at our king, for a carrier of one of ours, or when the
     *  bit for the case is off. */
    static boolean stance23(RobotInfo target, RobotInfo closest, RobotInfo[] near, int hp) throws GameActionException {
        MapLocation tl = target.getLocation(), cl = closest.getLocation();
        if (KING_GUARD && king != null && (cheb(tl, king) <= 2 || cheb(cl, king) <= 2)) { if (STD23 != 0) st23M |= 256; return false; }
        if ((target.getCarryingRobot() != null && target.getCarryingRobot().getTeam() == us)
                || (closest.getCarryingRobot() != null && closest.getCarryingRobot().getTeam() == us)) { if (STD23 != 0) st23M |= 256; return false; }
        boolean strong = false;
        int n = 0;
        for (RobotInfo e : near) {
            if (e.getTeam() == us || e.getType() != UnitType.BABY_RAT) continue;
            MapLocation l = e.getLocation();
            int c = cheb(me, l);
            if (c > 4) continue;
            if (c <= 2 && e.getCarryingRobot() == null && e.getHealth() > hp) strong = true;
            if (n < 8) { s23X[n] = l.x; s23Y[n] = l.y; n++; }
        }
        if (strong) {
            if ((STAND23 & 2) == 0) return false;
            if (rc.isMovementReady()) {
                Direction bd = null, f = rc.getDirection();
                int bs = Integer.MIN_VALUE;
                for (Direction d : DIRS) {
                    if (!rc.canMove(d)) continue;
                    MapLocation t = me.add(d);
                    boolean ok = true;
                    for (int k = 0; k < n; k++) if (Math.abs(t.x - s23X[k]) <= 2 && Math.abs(t.y - s23Y[k]) <= 2) { ok = false; break; }
                    if (!ok) continue;
                    int s = (d == f ? 2 : 0) - (king != null ? cheb(t, king) : 0);
                    if (s > bs) { bs = s; bd = d; }
                }
                if (bd != null) {
                    if (bd == f && rc.canMoveForward()) rc.moveForward(); else rc.move(bd);
                    me = rc.getLocation();
                    if (STD23 != 0) st23M |= 2;
                } else if (STD23 != 0) st23M |= 64;
            } else if (STD23 != 0) st23M |= 64;
        } else if ((STAND23 & 8) == 0) return false;
        else if (STD23 != 0) st23M |= 8;
        if (STD23 != 0) st23M |= 512;
        Direction fc = me.directionTo(cl);
        if (fc != Direction.CENTER && rc.getDirection() != fc && rc.canTurn(fc)) rc.turn(fc);
        return true;
    }

    /** v22j STAND23 bit 4: after the fight step, grab the best adjacent enemy rat the engine lets us take (a carrier of ours first). */
    static boolean regrab23(RobotInfo[] near, int hp) throws GameActionException {
        RobotInfo nb = null;
        int nbs = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT) continue;
            MapLocation l = ri.getLocation();
            if (!me.isAdjacentTo(l)) continue;
            boolean blind = !ratSees(ri, me);
            if (!blind && ri.getHealth() >= hp) continue;
            if ((STAND23 & 16) != 0 && ri.getHealth() <= ST_KILL) { if (STD23 != 0) st23M |= 16; continue; }
            int s = ri.getHealth() - (blind ? 30 : 0) - (ri.getCarryingRobot() != null && ri.getCarryingRobot().getTeam() == us ? 200 : 0);
            if (s < nbs) { nbs = s; nb = ri; }
        }
        if (nb == null) return false;
        MapLocation l = nb.getLocation();
        Direction dl = me.directionTo(l);
        if (!rc.canCarryRat(l) && rc.getDirection() != dl && rc.canTurn(dl)) rc.turn(dl);
        if (!rc.canCarryRat(l)) return false;
        rc.carryRat(l);
        if (STD23 != 0) st23M |= 4;
        postGrab23(near, nb.getID());
        return true;
    }

    /** v22k STAND23 bit 32: enemy baby rats within four tiles into s23X/s23Y; true if one within two tiles has its hands free and
     *  more than our hp + ST_TRAPM (after our trap's 50 it could still grab us from the front). */
    static boolean st23Strong(RobotInfo[] near, int hp) {
        boolean strong = false;
        int n = 0;
        for (RobotInfo e : near) {
            if (e.getTeam() == us || e.getType() != UnitType.BABY_RAT) continue;
            MapLocation l = e.getLocation();
            int c = cheb(me, l);
            if (c > 4) continue;
            if (c <= 2 && e.getCarryingRobot() == null && e.getHealth() - ST_TRAPM > hp) strong = true;
            if (n < 8) { s23X[n] = l.x; s23Y[n] = l.y; n++; }
        }
        s23N = n;
        return strong;
    }

    /** v22k STAND23 bit 32: step to a tile three tiles from every rat st23Strong stored (forward when that is the way, nearest our
     *  king first), then face cl. False if we cannot. */
    static boolean st23Retreat(MapLocation cl) throws GameActionException {
        if (!rc.isMovementReady()) return false;
        Direction bd = null, f = rc.getDirection();
        int bs = Integer.MIN_VALUE;
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            MapLocation t = me.add(d);
            boolean ok = true;
            for (int k = 0; k < s23N; k++) if (Math.abs(t.x - s23X[k]) <= 2 && Math.abs(t.y - s23Y[k]) <= 2) { ok = false; break; }
            if (!ok) continue;
            int s = (d == f ? 2 : 0) - (king != null ? cheb(t, king) : 0);
            if (s > bs) { bs = s; bd = d; }
        }
        if (bd == null) return false;
        if (bd == f && rc.canMoveForward()) rc.moveForward(); else rc.move(bd);
        me = rc.getLocation();
        Direction fc = me.directionTo(cl);
        if (fc != Direction.CENTER && rc.getDirection() != fc && rc.canTurn(fc)) rc.turn(fc);
        return true;
    }

    /** v22l KDEF23 bits 1 and 2: the king's own defence, before its other war actions. */
    static void kingDef23(RobotInfo[] near) throws GameActionException {
        RobotInfo att = null, cl = null;
        int clD = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT) continue;
            int c = cheb(me, ri.getLocation());
            if (c <= 2) { if (att == null || ri.getHealth() < att.getHealth()) att = ri; }
            else if (c <= KD_TR && c < clD) { clD = c; cl = ri; }
        }
        int g = rc.getGlobalCheese();
        if (att != null) {
            if ((KDEF23 & 1) != 0) {
                int c = rc.getCurrentRatCost();
                if (c <= KD_COST && g >= c + KD_FOOD) kingSpawnNear(att);
            }
            return;
        }
        if ((KDEF23 & 2) == 0 || cl == null || g < 20 + KD_FOOD || rc.getNumberRatTraps() >= 25) return;
        int n = 0;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
            if (Math.abs(dx) < 2 && Math.abs(dy) < 2) continue;
            MapLocation t = me.translate(dx, dy);
            if (rc.onTheMap(t) && rc.senseMapInfo(t).getTrap() == TrapType.RAT_TRAP) { kdX[n] = t.x; kdY[n] = t.y; n++; }
        }
        if (n >= KD_RING) return;
        MapLocation el = cl.getLocation(), bt = null;
        int bd = Integer.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
            if (Math.abs(dx) < 2 && Math.abs(dy) < 2) continue;
            MapLocation t = me.translate(dx, dy);
            if (!rc.canPlaceRatTrap(t)) continue;
            boolean nb = false;
            for (int k = 0; k < n; k++) if (Math.abs(t.x - kdX[k]) <= 1 && Math.abs(t.y - kdY[k]) <= 1) { nb = true; break; }
            if (nb) continue;
            int d = t.distanceSquaredTo(el);
            if (d < bd) { bd = d; bt = t; }
        }
        if (bt != null) rc.placeRatTrap(bt);
    }

    /** v22l KDEF23 bit 4: a rat about to pay a near-trap from the pool leaves KD_RES there while our king is threatened. */
    static boolean kdKeep() throws GameActionException {
        if (rc.getRawCheese() >= 20 || rc.getGlobalCheese() >= KD_RES + 20 || king == null) return false;
        if (age(rc.readSharedArray(A_ALARM)) > 1) return false;
        MapLocation al = dec(rc.readSharedArray(A_ALARMLOC));
        return al != null && cheb(al, king) <= KD_TR + 1;
    }

    /** v22i PRE23 bit 1: one carry map a turn while the bytecodes allow it (a new int[n] costs n). */
    static void pre23() {
        int sz = W << 6;
        if (Clock.getBytecodesLeft() < sz + 2500) return;
        if (rmR == null) rmR = new int[sz];
        else if (rmV == null) rmV = new int[sz];
        else rmH = new int[sz];
    }

    /** v22h BKD23: checkpoint k (round and bytecodes used so far). */
    static void bk(int k) {
        if (BKD23 == 0 || bkN >= 48) return;
        bkK[bkN] = k; bkRR[bkN] = rc.getRoundNum(); bkB[bkN] = Clock.getBytecodeNum(); bkN++;
    }

    /** v22h BKD23: this loop pass ran into a later round: say between which checkpoints. */
    static void bkReport() {
        int i = 0;
        while (i < bkN && bkRR[i] == bkR0) i++;
        rc.setIndicatorString("BK " + (i > 0 ? bkK[i - 1] + " " + bkB[i - 1] : "0 0") + " " + (i < bkN ? bkK[i] + " " + bkB[i] : "99 0") + " " + (rc.getRoundNum() - bkR0));
    }

    /** v22g SELF23: carried by an enemy rat (it stands on our tile, the only robot within distance 0): disintegrate. */
    static void self23() throws GameActionException {
        for (RobotInfo r : rc.senseNearbyRobots(0)) {
            RobotInfo c = r.getCarryingRobot();
            if (r.getTeam() != us && c != null && c.getID() == myId) { sd23 = true; rc.disintegrate(); }
        }
    }

    /** v22g: throw toward d; with CARRY23 bit 2 first make sure its front tile is free, else take the best free direction. */
    static void m23Throw(int d, int chp) throws GameActionException {
        if ((CARRY23 & 2) != 0 && (d < 0 || !rc.canDropRat(DIRS[d]))) {
            int ci = rc.getDirection().ordinal();
            if (ci > 7) ci = 0;
            best23(chp, rc.isTurningReady(), ci);
            d = m21BD;
            if (d < 0) return;
        }
        if (d >= 0) m21Throw(d);
    }

    /** v21 C2 MICRO21 1: holding an enemy rat. */
    static void carry21(RobotInfo c) throws GameActionException {
        if ((CARRY23 & 1) != 0) { m21CarId = c.getID(); m21CarR = c23Free; }
        else if (c.getID() != m21CarId) { m21CarId = c.getID(); m21CarR = round; }
        int bl0 = Clock.getBytecodesLeft();
        if (M21REACH == null) m21Init();
        int chp = c.getHealth();
        boolean act = rc.isActionReady(), mv = rc.isMovementReady(), trn = rc.isTurningReady();
        int ci = rc.getDirection().ordinal();
        if (ci > 7) ci = 0;
        m21Map(rc.senseNearbyRobots());
        int sHere = best21(me, chp, -1, 8), dHere = m21BD;
        int sNow = sHere, dNow = dHere;
        if (!trn) { sNow = thr21(me, ci, chp, 8); dNow = sNow == M21NO ? -1 : ci; }
        if ((CARRY23 & 2) != 0 && act) { sNow = best23(chp, trn, ci); dNow = m21BD; }
        if (act && dNow >= 0 && sNow >= MC_TOK) { if (DG21) rc.setIndicatorString("C21 T " + bl0 + " " + Clock.getBytecodesLeft() + " n" + sNow); m21Throw(dNow); return; }
        int sMv = M21NO, kMv = -1, dMv = -1, sNx = dHere >= 0 ? sHere : M21NO, kNx = -1, dNx = dHere;
        int c23a = (CARRY23 & 4) != 0 ? C23_BC : 7000, c23b = (CARRY23 & 4) != 0 ? C23_BC / 2 : 3000;
        if (mv && Clock.getBytecodesLeft() > c23a) {
            for (int k = 0; k < 8 && Clock.getBytecodesLeft() > c23b; k++) {
                if (!rc.canMove(DIRS[k])) continue;
                MapLocation p = me.add(DIRS[k]);
                int s = best21(p, chp, -1, 5), d = m21BD;
                if (d < 0) continue;
                s -= 3;
                if (s > sNx) { sNx = s; kNx = k; dNx = d; }
                int sn = s, dn = d;
                if (!trn && d != ci) { sn = thr21(p, ci, chp, 5); dn = sn == M21NO ? -1 : ci; sn -= 3; }
                if (dn >= 0 && sn > sMv) { sMv = sn; kMv = k; dMv = dn; }
            }
        }
        if (DG21) rc.setIndicatorString("C21 " + (act ? "A " : "W ") + bl0 + " " + Clock.getBytecodesLeft() + " n" + sNow + " m" + sMv + " x" + sNx + " k" + kNx + " r" + (round - m21CarR));
        if (act) {
            if (kMv >= 0 && sMv >= MC_TOK && sMv > sNow) { m21Step(kMv); m23Throw(dMv, chp); return; }
            if (((CARRY23 & 1) == 0 ? round - m21CarR < MC_HOLD : round - m21CarR < Math.min(MC_HOLD, 2)) && kNx >= 0 && sNx > Math.max(sNow, 10) + 8) { m21Step(kNx); if (dNx >= 0 && rc.getDirection() != DIRS[dNx] && rc.canTurn(DIRS[dNx])) rc.turn(DIRS[dNx]); return; }
            if (dNow >= 0) { m21Throw(dNow); return; }
            if (kMv >= 0) { m21Step(kMv); m23Throw(dMv, chp); return; }
            if (rc.canThrowRat()) rc.throwRat();
            return;
        }
        if (kNx >= 0) m21Step(kNx);
        if (dNx >= 0 && rc.getDirection() != DIRS[dNx] && rc.canTurn(DIRS[dNx])) rc.turn(DIRS[dNx]);
    }

    /** v19 D3: t is inside the 90 degree view cone of a rat at c facing f. */
    static boolean inCone(MapLocation c, Direction f, MapLocation t) {
        int vx = t.x - c.x, vy = t.y - c.y;
        if (vx == 0 && vy == 0) return true;
        int fx = f.getDeltaX(), fy = f.getDeltaY();
        int dot = vx * fx + vy * fy;
        if (dot <= 0) return false;
        return 2 * dot * dot >= (vx * vx + vy * vy) * (fx * fx + fy * fy);
    }

    /** v19 D3: grab an enemy rat now, or step next to one from behind it (or a weaker one) and grab it this turn. */
    static boolean flankGrab(RobotInfo[] near, int hp) throws GameActionException {
        RobotInfo nb = null;
        int nbs = Integer.MAX_VALUE;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT) continue;
            MapLocation l = ri.getLocation();
            if (!me.isAdjacentTo(l)) continue;
            boolean blind = !ratSees(ri, me);
            if (!blind && ri.getHealth() >= hp) continue;
            if ((STAND23 & 16) != 0 && ri.getHealth() <= ST_KILL) { if (STD23 != 0) st23M |= 16; continue; }
            int s = ri.getHealth() - (blind ? 30 : 0)
                    - ((RESCUE23 & 1) != 0 && ri.getCarryingRobot() != null && ri.getCarryingRobot().getTeam() == us ? 200 : 0);
            if (s < nbs) { nbs = s; nb = ri; }
        }
        if (nb != null) {
            MapLocation l = nb.getLocation();
            Direction dl = me.directionTo(l);
            if (!rc.canCarryRat(l) && rc.getDirection() != dl && rc.canTurn(dl)) rc.turn(dl);
            if (rc.canCarryRat(l)) { rc.carryRat(l); postGrab23(near, nb.getID()); return true; }
        }
        if (!rc.isMovementReady()) return false;
        Direction bd = null;
        RobotInfo be = null;
        int bs = Integer.MAX_VALUE;
        Direction f = rc.getDirection();
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            MapLocation t = me.add(d);
            int danger = 0;
            for (RobotInfo ri : near)
                if (ri.getTeam() != us && ri.getType() == UnitType.BABY_RAT && cheb(t, ri.getLocation()) <= 1
                        && !((RESCUE23 & 1) != 0 && ri.getCarryingRobot() != null)) danger++;
            for (RobotInfo ri : near) {
                boolean rs = (RESCUE23 & 1) != 0 && ri.getCarryingRobot() != null && ri.getCarryingRobot().getTeam() == us;
                if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT || (ri.getCarryingRobot() != null && !rs)) continue;
                MapLocation l = ri.getLocation();
                if (cheb(t, l) != 1) continue;
                boolean blind = !ratSees(ri, t);
                if (!blind && ri.getHealth() >= hp) continue;
                if ((STAND23 & 16) != 0 && ri.getHealth() <= ST_KILL && cheb(me, l) <= 1) { if (STD23 != 0) st23M |= 16; continue; }   // next to us already: bite it
                int s = (blind ? 0 : ((SAFE22 & 1) != 0 ? SF_FACE : 30)) + 25 * (danger - (rs ? 0 : 1)) + ri.getHealth() / 10 + (d == f ? 0 : 4)
                        - (rs ? RS_PRI : 0);
                if (s < bs) { bs = s; bd = d; be = ri; }
            }
        }
        if (be == null || bs > FLANK) return false;
        if (f == bd) rc.moveForward(); else rc.move(bd);
        me = rc.getLocation();
        MapLocation l = be.getLocation();
        Direction dl = me.directionTo(l);
        if (rc.getDirection() != dl && rc.canTurn(dl)) rc.turn(dl);
        if (STD23 != 0 && (STAND23 & 16) != 0 && be.getHealth() <= ST_KILL) st23M |= 16;
        if (!((STAND23 & 16) != 0 && be.getHealth() <= ST_KILL) && rc.canCarryRat(l)) { rc.carryRat(l); return true; }
        faceBite(l);
        return true;
    }

    /** v19 D3: end of a fight turn with the turn unused: face the side with most enemy rats close by. */
    static boolean guardFace(RobotInfo[] near, MapLocation tl) throws GameActionException {
        Direction cur = rc.getDirection(), bestF = cur;
        int bestW = -1;
        for (int k = -1; k < 8; k++) {
            Direction f = k < 0 ? cur : DIRS[k];
            if (k >= 0 && f == cur) continue;
            int w = (tl != null && cheb(me, tl) <= 1 && inCone(me, f, tl)) ? 1 : 0;
            for (RobotInfo ri : near) {
                if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT) continue;
                MapLocation l = ri.getLocation();
                int c = cheb(me, l);
                if (c <= 2 && inCone(me, f, l)) w += c <= 1 ? 3 : 1;
            }
            for (int i = 0; i < gpN; i++) {
                MapLocation l = new MapLocation(gpX[i], gpY[i]);
                int c = cheb(me, l);
                if (c > 2 || rc.canSenseLocation(l)) continue;   // still in view: counted above (or gone)
                if (inCone(me, f, l)) w += c <= 1 ? 3 : 1;
            }
            if (w > bestW) { bestW = w; bestF = f; }
        }
        if (bestF == cur || bestW <= 0) return false;
        if (rc.canTurn(bestF)) { rc.turn(bestF); return true; }
        return false;
    }

    /** Holding a rat: throw an enemy into a wall / robot close in front, or just throw it; drop friends. */
    static void handleCarry() throws GameActionException {
        RobotInfo c = rc.getCarrying();
        if (c.getTeam() == us) {
            for (Direction d : DIRS) if (rc.canDropRat(d)) { rc.dropRat(d); return; }
            return;
        }
        if ((MICRO21 & 1) != 0) { carry21(c); return; }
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
                if (r != null) { s = (r.getType().isCatType() ? 9 : r.getTeam() != us ? 8 : (FIGHT_X & 4) != 0 ? -9 : 1) - k; break; }
                if (!rc.senseMapInfo(t).isPassable()) { s = 5 - k; break; }
            }
            if (d == rc.getDirection()) s += 1;
            if (s > bestS) { bestS = s; bestD = d; }
        }
        if (bestD == null) return;
        if (rc.getDirection() != bestD && rc.canTurn(bestD)) rc.turn(bestD);
        if (rc.getDirection() == bestD && rc.canThrowRat()) rc.throwRat();
    }

    /** v15 KBOOST: extra cheese per bite on the enemy king: +1 damage for 1 cheese is the bargain, more only out of a big pool. */
    static int kingBiteExtra() {
        int g = rc.getGlobalCheese();
        return g > 1500 ? 16 : g > 600 ? 4 : g > 150 ? 1 : 0;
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
        if (KBOOST && best.getType().isRatKingType()) extra = Math.max(extra, kingBiteExtra());
        extra = Math.max(extra, biteBoost());
        biteRobot(best, extra);
    }

    /** v22 TRAP22 1: a cat trap on a tile next to us that a walking cat will step on or next to: 1.5-4.5 tiles ahead of its centre along
     *  its facing, within 1.5 tiles of its line (1 once 8 of the team's 10 are out). Not by a still cat: its next way is unknown. */
    static boolean aheadTrap(RobotInfo cat) throws GameActionException {
        if (!rc.isActionReady() || rc.getNumberCatTraps() >= 10) return false;
        if (cat.getID() != csId || csStill) return false;
        MapLocation cl = cat.getLocation();
        Direction cd = cat.getDirection();
        int dx = cd.getDeltaX(), dy = cd.getDeltaY();
        if (dx == 0 && dy == 0) return false;
        boolean dg = dx != 0 && dy != 0;
        int latMax = rc.getNumberCatTraps() >= 8 ? 2 : (dg ? 4 : 3);
        MapLocation bestT = null;
        int bs = Integer.MAX_VALUE;
        for (Direction d : DIRS) {
            MapLocation t = me.add(d);
            int ax = 2 * (t.x - cl.x) - 1, ay = 2 * (t.y - cl.y) - 1;
            int al = ax * dx + ay * dy, lat = Math.abs(ax * dy - ay * dx);
            if (dg ? (al < 5 || al > 12) : (al < 3 || al > 9)) continue;
            if (lat > latMax) continue;
            int s = lat * 4 + Math.abs(al - (dg ? 7 : 5));
            if (s < bs && rc.canPlaceCatTrap(t) && (!SAFE_TRAPS || clearLine(cl, t))) { bs = s; bestT = t; }
        }
        if (bestT == null) return false;
        rc.placeCatTrap(bestT);
        return true;
    }
    static void tryCatTrap(RobotInfo cat) throws GameActionException {
        if (!rc.isActionReady()) return;
        if (rc.getNumberCatTraps() >= 10 || austerity || STYLE == 2) return;
        if (rc.getGlobalCheese() < spendFloor()) return;
        if ((TRAP22 & 1) != 0) { aheadTrap(cat); return; }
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

    /** v19 D1: a close enemy rat seen lately that would leave our view if we turned to d. */
    static boolean threatBehind(Direction d) {
        if (FACE == 0 || !war || thrLoc == null || round - thrRound > FACE) return false;
        MapLocation m = rc.getLocation();
        if (cheb(m, thrLoc) > 3 || m.equals(thrLoc)) return false;
        Direction t = m.directionTo(thrLoc);
        return t != d && t != d.rotateLeft() && t != d.rotateRight();
    }
    static void step(Direction d) throws GameActionException {
        if (d == null || d == Direction.CENTER) return;
        if (threatBehind(d)) {
            Direction t = rc.getLocation().directionTo(thrLoc);
            if (rc.getDirection() != t && rc.canTurn(t)) rc.turn(t);
            if (rc.getDirection() == d && rc.canMoveForward()) { rc.moveForward(); me = rc.getLocation(); return; }
            if (rc.canMove(d)) { rc.move(d); me = rc.getLocation(); }
            return;
        }
        if (rc.getDirection() != d && rc.canTurn(d)) rc.turn(d);
        if (rc.getDirection() == d && rc.canMoveForward()) { rc.moveForward(); me = rc.getLocation(); lookBack(); march23(d); return; }
        if (rc.canMove(d)) { rc.move(d); me = rc.getLocation(); }
    }

    /** v22e LOOK23: face a close enemy rat seen lately that is out of view now, sense again; remember the enemy rats in view. */
    static RobotInfo[] look23(RobotInfo[] near) throws GameActionException {
        MapLocation m = rc.getLocation();
        if (war && rc.isTurningReady()) {
            int dv = 99;
            for (RobotInfo ri : near)
                if (ri.getTeam() == them && ri.getType() == UnitType.BABY_RAT) { int c = cheb(m, ri.getLocation()); if (c < dv) dv = c; }
            MapLocation t = null;
            int dm = 99;
            for (int i = 0; i < l3N; i++) {
                if (round - l3R[i] > LK_AGE) continue;
                MapLocation l = new MapLocation(l3X[i], l3Y[i]);
                if (l.equals(m) || rc.canSenseLocation(l)) continue;
                int c = cheb(m, l);
                if (c <= LK_D && c < dm) { dm = c; t = l; }
            }
            if (t != null && (dm < dv || ((LOOK23 & 2) != 0 && dm == dv))) {
                Direction d = m.directionTo(t);
                if (rc.getDirection() != d && rc.canTurn(d)) { rc.turn(d); near = rc.senseNearbyRobots(); }
            }
        }
        int n = 0;
        for (int i = 0; i < l3N; i++) {
            if (round - l3R[i] > LK_AGE) continue;
            if (rc.canSenseLocation(new MapLocation(l3X[i], l3Y[i]))) continue;   // in view now: still there means seen again below
            boolean again = false;
            for (RobotInfo ri : near) if (ri.getID() == l3I[i]) { again = true; break; }
            if (again) continue;
            l3X[n] = l3X[i]; l3Y[n] = l3Y[i]; l3R[n] = l3R[i]; l3I[n] = l3I[i]; n++;
        }
        for (RobotInfo ri : near) {
            if (n >= 12) break;
            if (ri.getTeam() != them || ri.getType() != UnitType.BABY_RAT) continue;
            MapLocation l = ri.getLocation();
            if (cheb(m, l) > 4) continue;
            l3X[n] = l.x; l3Y[n] = l.y; l3R[n] = round; l3I[n] = ri.getID(); n++;
        }
        l3N = n;
        return near;
    }

    /** v22f POSTGRAB23: right after a grab, step (no turn) to the next tile with the fewest free-handed enemy rats next to it. */
    static void postGrab23(RobotInfo[] near, int gid) throws GameActionException {
        if ((POSTGRAB23 & 1) == 0 || !rc.isMovementReady() || Clock.getBytecodesLeft() < 4000) return;
        MapLocation m = rc.getLocation();
        Direction bd = null;
        int bs = pg23Cost(near, m, gid);
        for (Direction d : DIRS) {
            if (!rc.canMove(d)) continue;
            int s = pg23Cost(near, m.add(d), gid);
            if (s < bs) { bs = s; bd = d; }
        }
        if (bd == null) return;
        if (rc.getDirection() == bd && rc.canMoveForward()) rc.moveForward(); else rc.move(bd);
        me = rc.getLocation();
    }

    static int pg23Cost(RobotInfo[] near, MapLocation t, int gid) {
        int adj = 0, nd = 99;
        for (RobotInfo ri : near) {
            if (ri.getTeam() == us || ri.getType() != UnitType.BABY_RAT || ri.getID() == gid || ri.getCarryingRobot() != null) continue;
            int c = t.distanceSquaredTo(ri.getLocation());
            if (c <= 2) adj++;
            if (c < nd) nd = c;
        }
        return 100 * adj - Math.min(nd, 9);
    }

    /** v22f MARCH23 bit 1: after a forward step with nothing hostile in view, glance 90 degrees to one side (alternating). */
    static void march23(Direction d) throws GameActionException {
        if ((MARCH23 & 1) == 0 || !rc.isTurningReady()) return;
        for (RobotInfo r : rc.senseNearbyRobots()) if (r.getTeam() == them || r.getType().isCatType()) return;
        m23Side ^= 1;
        Direction s = m23Side == 0 ? d.rotateLeft().rotateLeft() : d.rotateRight().rotateRight();
        if (rc.canTurn(s)) rc.turn(s);
    }

    /** v19 D2: after a forward step, if the turn is still free, face the likeliest threat. */
    static void lookBack() throws GameActionException {
        if (LOOKB == 0 || !war || !rc.isTurningReady()) return;
        MapLocation m = rc.getLocation(), t = null;
        if (lkLoc != null && round - lkRound <= LOOKB && cheb(m, lkLoc) <= 5) t = lkLoc;
        if (t == null) {
            MapLocation al = dec(rc.readSharedArray(A_ALARMLOC));
            if (al != null && age(rc.readSharedArray(A_ALARM)) <= 8 && cheb(m, al) <= 6) t = al;
        }
        if (t == null && ekLoc != null && round - ekRound <= 100 && cheb(m, ekLoc) <= 10) t = ekLoc;
        if (t == null || m.equals(t)) return;
        Direction f = rc.getDirection(), dt = m.directionTo(t);
        if (dt == f || dt == f.rotateLeft() || dt == f.rotateRight()) return;
        if (rc.canTurn(dt)) rc.turn(dt);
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
        if (best != null) {
            if ((MARCH23 & 2) != 0) {
                if (rc.getDirection() == best && rc.canMoveForward()) rc.moveForward(); else rc.move(best);
                me = rc.getLocation();
                Direction t = me.directionTo(threat);
                if (t != Direction.CENTER && rc.getDirection() != t && rc.canTurn(t)) rc.turn(t);
            } else step(best);
        }
    }

    static void bfsStart(MapLocation t) {
        bfsTgt = t;
        nLayers = 1;
        long[] r0 = new long[H];
        r0[t.y] = 1L << t.x;
        if (bfsKnown) {
            // the 5x5 block around the target counts as reachable (a king's cheese range reaches that far)
            for (int yy = Math.max(0, t.y - 2); yy <= Math.min(H - 1, t.y + 2); yy++) {
                long blk = 0;
                for (int xx = Math.max(0, t.x - 2); xx <= Math.min(W - 1, t.x + 2); xx++) blk |= 1L << xx;
                r0[yy] |= blk & pass[yy];
            }
        }
        layers[0] = r0;
        bfsStuck = false;
        bfsLo = Math.max(0, t.y - 2); bfsHi = Math.min(H - 1, t.y + 2);
    }

    /** v20 A4: keep growing the path search this turn used, on the bytecodes the turn left over. */
    static void navBg() {
        int save = BC_MARGIN;
        BC_MARGIN = NAV_BGM + layerCost / 2;
        try {
            MapLocation p = rc.getLocation();
            if (bgKind == 1) {
                if (bfsTgt != null && !bfsStuck && nLayers > 0 && ((layers[nLayers - 1][p.y] >>> p.x) & 1L) == 0) bfsWork();
            } else if (bgKind == 2 && nmTgt != null && nmChoice != 1) {
                if (nmChoice == 0 && !mStuck && nmDist(mL, mN, p) < 0) { int r = nmGrow(mL, mN, seenPass, p); if (r < 0) { mStuck = true; mN = -r; } else mN = r; }
                else if (!oStuck && nmDist(oL, oN, p) < 0) { int r = nmGrow(oL, oN, pass, p); if (r < 0) { oStuck = true; oN = -r; } else oN = r; }
            }
        } finally { BC_MARGIN = save; }
    }

    /** v20 A4: squared distance within which a new target keeps the path search (0 = off). */
    static int navTol(int d) { if ((NAVBG & 4) == 0) return 0; int q = d / NAV_TOL; return q * q; }

    /** Grow the BFS from the target by whole layers (bitboards, 8-neighbour), while bytecodes last. */
    static void bfsWork() {
        MapLocation p = rc.getLocation();
        int h = H;
        long m = rowMask;
        long[] pa = bfsKnown ? seenPass : pass;
        while (nLayers < 400 && Clock.getBytecodesLeft() > (BC_FIX ? BC_MARGIN + layerCost : 4000)) {
            int b0 = Clock.getBytecodesLeft();
            long[] r = layers[nLayers - 1];
            if (((r[p.y] >>> p.x) & 1L) != 0) return; // reached us already
            long[] n = new long[h];
            int y0 = 0, y1 = h - 1;
            if ((NAVBG & 2) != 0) { y0 = Math.max(0, bfsLo - 1); y1 = Math.min(h - 1, bfsHi + 1); }   // A4: rows outside stay empty
            long a = r[y0];
            long sCur = (a | (a << 1) | (a >>> 1)) & m, sPrev = 0, sNext;
            boolean grew = false;
            for (int y = y0; y <= y1; y++) {
                if (y + 1 < h) { a = r[y + 1]; sNext = (a | (a << 1) | (a >>> 1)) & m; } else sNext = 0;
                long v = ((sPrev | sCur | sNext) & pa[y]) | r[y];
                n[y] = v;
                if (v != r[y]) grew = true;
                sPrev = sCur;
                sCur = sNext;
            }
            if ((NAVBG & 2) != 0) { if (n[y0] != 0) bfsLo = y0; if (n[y1] != 0) bfsHi = y1; }
            layers[nLayers++] = n;
            if (BC_FIX) layerCost = b0 - Clock.getBytecodesLeft();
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
                if (!digOk()) continue;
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

    // ---- review #7: two searches from home, one over tiles we have seen (the way we came), one over every tile
    //      not known to be a wall (optimistic). Walk the known route when it is at most 15% (+2) longer.
    static long[][] mL = new long[400][], oL = new long[400][];
    static int mN = 0, oN = 0;
    static boolean mStuck = false, oStuck = false;
    static MapLocation nmTgt = null;
    static int nmChoice = 0;   // 0 undecided, 1 known route, 2 optimistic route

    static void nmSeed(long[][] L) {
        MapLocation t = nmTgt;
        long[] r0 = new long[H];
        for (int yy = Math.max(0, t.y - 2); yy <= Math.min(H - 1, t.y + 2); yy++) {
            long blk = 0;
            for (int xx = Math.max(0, t.x - 2); xx <= Math.min(W - 1, t.x + 2); xx++) blk |= 1L << xx;
            r0[yy] = blk & pass[yy];
        }
        r0[t.y] |= 1L << t.x;
        L[0] = r0;
    }

    /** Grow layers until p is reached, growth stops, or bytecodes run low. Returns new layer count; negative = stuck. */
    static int nmGrow(long[][] L, int n, long[] pa, MapLocation p) {
        int h = H;
        long m = rowMask;
        while (n < 400 && Clock.getBytecodesLeft() > (BC_FIX ? BC_MARGIN + layerCost : 5000)) {
            int b0 = Clock.getBytecodesLeft();
            long[] r = L[n - 1];
            if (((r[p.y] >>> p.x) & 1L) != 0) return n;
            long[] nx = new long[h];
            long a = r[0];
            long sCur = (a | (a << 1) | (a >>> 1)) & m, sPrev = 0, sNext;
            boolean grew = false;
            for (int y = 0; y < h; y++) {
                if (y + 1 < h) { a = r[y + 1]; sNext = (a | (a << 1) | (a >>> 1)) & m; } else sNext = 0;
                long v = ((sPrev | sCur | sNext) & pa[y]) | r[y];
                nx[y] = v;
                if (v != r[y]) grew = true;
                sPrev = sCur;
                sCur = sNext;
            }
            L[n++] = nx;
            if (BC_FIX) layerCost = b0 - Clock.getBytecodesLeft();
            if (!grew) return -n;
        }
        return n;
    }

    /** Distance (layers) from the seed to p, or -1 if p is not inside yet. */
    static int nmDist(long[][] L, int n, MapLocation p) {
        if (n <= 0 || ((L[n - 1][p.y] >>> p.x) & 1L) == 0) return -1;
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int mid = (lo + hi) >> 1;
            if (((L[mid][p.y] >>> p.x) & 1L) != 0) hi = mid; else lo = mid + 1;
        }
        return lo;
    }

    /** Step one layer down. Returns 1 moved/acted, 0 nothing possible this turn, -1 a wall cuts the route, -2 we are off the route. */
    static int nmFollow(long[][] L, int n, MapLocation p) throws GameActionException {
        int dd = nmDist(L, n, p);
        if (dd < 0) return -2;
        if (dd == 0) return 0;
        if (!rc.isMovementReady()) return 1;
        long[] prev = L[dd - 1];
        Direction facing = rc.getDirection();
        Direction pick = null;
        boolean wall = false;
        for (int k = 0; k < 8; k++) {
            Direction d = DIRS[k];
            MapLocation q = p.add(d);
            if (q.x < 0 || q.y < 0 || q.x >= W || q.y >= H) continue;
            if (((prev[q.y] >>> q.x) & 1L) == 0) continue;
            byte kk = known[(q.x << 6) | q.y];
            if (kk == WALL) { wall = true; continue; }
            if (kk == DIRT) {
                if (!digOk()) continue;
                if (rc.canRemoveDirt(q)) { rc.removeDirt(q); return 1; }
                if (facing != d && rc.canTurn(d)) { rc.turn(d); if (rc.canRemoveDirt(q)) rc.removeDirt(q); return 1; }
                continue;
            }
            if (rc.canMove(d)) { if (pick == null || d == facing) pick = d; }
        }
        if (pick != null) { step(pick); return 1; }
        return wall ? -1 : 0;
    }

    static boolean navMem(MapLocation tgt) throws GameActionException {
        MapLocation p = rc.getLocation();
        if (nmTgt == null || nmTgt.distanceSquaredTo(tgt) > 8) {
            nmTgt = tgt; nmChoice = 0;
            nmSeed(mL); mN = 1; mStuck = false;
            nmSeed(oL); oN = 1; oStuck = false;
        }
        if (nmChoice == 0) {
            if (!mStuck && nmDist(mL, mN, p) < 0) { int r = nmGrow(mL, mN, seenPass, p); if (r < 0) { mStuck = true; mN = -r; } else mN = r; }
            int md = mStuck ? -1 : nmDist(mL, mN, p);
            if (md >= 0 && md <= cheb(p, tgt) + 2) nmChoice = 1;            // the known way is (almost) straight
            else if (md >= 0 || mStuck) {
                if (!oStuck && nmDist(oL, oN, p) < 0) { int r = nmGrow(oL, oN, pass, p); if (r < 0) { oStuck = true; oN = -r; } else oN = r; }
                int od = oStuck ? -1 : nmDist(oL, oN, p);
                if (od >= 0) nmChoice = (md >= 0 && md * 100 <= od * 115 + 200) ? 1 : 2;
                else if (oStuck && md >= 0) nmChoice = 1;
            }
            if (nmChoice == 0) return false;   // still searching: greedy this turn
        }
        if (nmChoice == 1) {
            int r = nmFollow(mL, mN, p);
            if (r == 1) return true;
            if (r == 0) return false;
            nmChoice = 2;
        }
        // optimistic route: replan when it runs into a wall we did not know about
        if (!oStuck && nmDist(oL, oN, p) < 0) { int r = nmGrow(oL, oN, pass, p); if (r < 0) { oStuck = true; oN = -r; } else oN = r; }
        if (oStuck || nmDist(oL, oN, p) < 0) return false;
        int r = nmFollow(oL, oN, p);
        if (r == 1) return true;
        if (r == -1) { nmSeed(oL); oN = 1; oStuck = false; }
        return false;
    }

    static RobotInfo navCat = null;
    static int nAllyRats = 0;
    static int csId = -1, csRound = -10, csMoveRound = -100;
    static MapLocation csLoc = null;
    static Direction csDir = null;
    static boolean csStill = true;
    /** v18 CAT_SAFE: the cat's body, its next two steps along its facing, and (standing still) its pounce range. */
    static boolean catDangerT(RobotInfo cat, MapLocation t) {
        MapLocation c = cat.getLocation();
        int fx = Math.max(c.x, Math.min(c.x + 1, t.x)), fy = Math.max(c.y, Math.min(c.y + 1, t.y));
        int dx = t.x - fx, dy = t.y - fy, d2 = dx * dx + dy * dy;
        if (d2 == 0) return true;
        Direction d = cat.getDirection();
        for (int k = 1; k <= 2; k++) {
            int nx = c.x + d.getDeltaX() * k, ny = c.y + d.getDeltaY() * k;
            if (t.x >= nx && t.x <= nx + 1 && t.y >= ny && t.y <= ny + 1) return true;
        }
        if ((CATW & 8) != 0 && d2 <= 13 && catSees(cat, t)) return true;
        return d2 <= CW_R && (cat.getID() != csId || csStill);
    }
    static int navCatRound = -10;
    static boolean navCatOk = false;
    static boolean navNoDig = false, digWanted = false, navHomeNow = false, navExploring = false;
    /** v17: may a walking rat dig the dirt tile in its way? Not a cat hunter (HUNT_DIRT); with DIG_GUARD only with food in the pool. */
    static boolean digOk() {
        if (navNoDig) { digWanted = true; return false; }
        if (DIG_GUARD > 0 && !navHomeNow && rc.getGlobalCheese() < 2 * Math.min(DIG_GUARD, Math.max(0, 2000 - round)) + 100) return false;
        if (EXP_GUARD > 0 && navExploring && !navHomeNow && rc.getGlobalCheese() < 2 * Math.min(EXP_GUARD, Math.max(0, 2000 - round)) + 100) return false;
        return true;
    }
    static MapLocation nfTgt = null;
    static int nfBest = 0, nfNo = 0, nfLast = -10;
    static boolean nfOn = false;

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
    static boolean nwNear = false;
    /** v19 A3 YIELD: two of our rats meet head-on in a corridor and neither has moved: the one carrying less (equal: the higher id)
     *  gets out of the way: to a tile off the other one's line if there is one, else one step back. */
    static boolean yieldStep(RobotInfo[] near, int raw) throws GameActionException {
        if (stuck < YIELD || !rc.isMovementReady()) return false;
        me = rc.getLocation();
        Direction myDir = rc.getDirection();
        for (RobotInfo ri : near) {
            if (ri.getTeam() != us || ri.getType() != UnitType.BABY_RAT) continue;
            MapLocation xl = ri.getLocation();
            if (me.distanceSquaredTo(xl) > 2) continue;
            Direction xd = ri.getDirection();
            if (xd == Direction.CENTER) continue;
            Direction toMe = xl.directionTo(me), toX = me.directionTo(xl);
            if (xd != toMe && xd.rotateLeft() != toMe && xd.rotateRight() != toMe) continue;
            if (myDir != toX && myDir.rotateLeft() != toX && myDir.rotateRight() != toX) continue;
            boolean xLoaded = ri.getRawCheeseAmount() > 0, iLoaded = raw > 0;
            if (!((xLoaded && !iLoaded) || (xLoaded == iLoaded && ri.getID() < myId))) return false;   // it gives way to us
            int ex = xd.getDeltaX(), ey = xd.getDeltaY();
            Direction best = null;
            int bs = Integer.MIN_VALUE;
            for (Direction d : DIRS) {
                if (!rc.canMove(d)) continue;
                MapLocation n = me.add(d);
                if ((CAT_SAFE & 1) != 0 && navCat != null && navCatRound >= round - 1 && catDangerT(navCat, n)) continue;
                int vx = n.x - xl.x, vy = n.y - xl.y;
                int off = Math.abs(vx * ey - vy * ex), ahead = vx * ex + vy * ey;
                int sc = 10 * Math.min(off, 2) + ahead;
                if (sc > bs) { bs = sc; best = d; }
            }
            if (best == null) return false;
            rc.move(best);
            me = rc.getLocation();
            return true;
        }
        return false;
    }

    /** v20 D2 LANE: a one-tile spot: 3 or fewer of the 8 tiles around it are open as far as we know (walls and dirt shut). */
    static boolean lnNarrow(MapLocation l) {
        int n = 0;
        for (Direction d : DIRS) {
            int x = l.x + d.getDeltaX(), y = l.y + d.getDeltaY();
            if (x < 0 || y < 0 || x >= W || y >= H) continue;
            byte k = known[(x << 6) | y];
            if (k != WALL && k != DIRT) n++;
        }
        return n <= 3;
    }

    /** v20 D2 LANE: corridor files nose to nose. True when it took this turn's move (or chose to hold). */
    static boolean laneStep(RobotInfo[] near, int raw) throws GameActionException {
        me = rc.getLocation();
        if (lnUntil > round && lnDir != null) {
            if (lnWait > 0) { if (--lnWait == 0) lnUntil = -1; return true; }
            if (rc.getDirection() != lnDir && rc.canTurn(lnDir)) rc.turn(lnDir);   // the rats queued behind us see us turn
            if (!rc.isMovementReady()) return true;
            int ex = lnDir.getDeltaX(), ey = lnDir.getDeltaY();
            Direction best = null;
            int bs = Integer.MIN_VALUE;
            boolean queued = false;
            for (Direction d : DIRS) {
                int vx = d.getDeltaX(), vy = d.getDeltaY();
                int ahead = vx * ex + vy * ey, off = Math.abs(vx * ey - vy * ex);
                if (ahead < 0) continue;
                MapLocation n = me.add(d);
                if (n.x < 0 || n.y < 0 || n.x >= W || n.y >= H) continue;
                if (!rc.canMove(d)) {
                    byte k = known[(n.x << 6) | n.y];
                    if (ahead > 0 && k != WALL && k != DIRT) queued = true;   // one of ours (or a foe) in the way, not the walls
                    continue;
                }
                if ((CAT_SAFE & 1) != 0 && navCat != null && navCatRound >= round - 1 && catDangerT(navCat, n)) continue;
                int sc = (off > 0 && !lnNarrow(n) ? 20 : 0) + 2 * ahead + off;
                if (sc > bs) { bs = sc; best = d; }
            }
            if (best == null) {
                if (queued) return true;            // hold, turned, until the rat behind us has backed off
                lnUntil = -1;                       // walled in: nothing to back into; the other file gives way after LN_TO
                return false;
            }
            int bx = best.getDeltaX(), by = best.getDeltaY();
            boolean aside = Math.abs(bx * ey - by * ex) > 0 && !lnNarrow(me.add(best));
            if (rc.getDirection() != best && rc.canTurn(best)) rc.turn(best);
            if (rc.getDirection() == best && rc.canMoveForward()) rc.moveForward(); else rc.move(best);
            me = rc.getLocation();
            if (aside) lnWait = LN_WAIT;
            else lnDir = best;                      // follow the corridor round its bends
            return true;
        }
        lnUntil = -1;
        Direction myDir = rc.getDirection();
        MapLocation fl = me.add(myDir);
        RobotInfo f = null;
        for (RobotInfo ri : near) if (ri.getLocation().equals(fl)) { f = ri; break; }
        int pid = lnFrontId;
        Direction pd = lnFrontDir;
        if (f == null || f.getTeam() != us || f.getType() != UnitType.BABY_RAT) { lnFrontId = -1; lnFrontDir = null; return false; }
        Direction fd = f.getDirection();
        lnFrontId = f.getID(); lnFrontDir = fd;
        if (stuck < 1 || fd == Direction.CENTER || !(lnNarrow(me) || lnNarrow(fl))) return false;
        Direction back = myDir.opposite();
        if (fd != back && fd.rotateLeft() != back && fd.rotateRight() != back) return false;   // it is not facing us
        boolean give = pid == f.getID() && pd != null && (pd == myDir || pd.rotateLeft() == myDir || pd.rotateRight() == myDir);   // it turned round
        if (!give && stuck >= LANE) {
            boolean fLoaded = f.getRawCheeseAmount() > 0, iLoaded = raw > 0;
            give = (fLoaded && !iLoaded) || (fLoaded == iLoaded && f.getID() < myId) || stuck >= LN_TO;
        }
        if (!give) return false;
        lnDir = fd; lnUntil = round + LN_MAX; lnWait = 0;
        return laneStep(near, raw);
    }

    static void navTo(MapLocation tgt, boolean home) throws GameActionException {
        navHomeNow = home;
        nwNear = false;
        if (tgt == null) return;
        me = rc.getLocation();
        if (me.equals(tgt)) return;
        if (BC_FIX && (home ? hHome == null : hTgt == null)) {
            if (Clock.getBytecodesLeft() < (W << 6) + 6000) { stepToward(tgt); return; }
            if (home) hHome = new int[W << 6]; else hTgt = new int[W << 6];
        }
        int[] t;
        int st;
        if (home) {
            if (hHomeLoc == null || hHomeLoc.distanceSquaredTo(tgt) > 8) { stHome++; hHomeLoc = tgt; tripStart = round; tripFrom = me; dnSlide = 0; }
            t = hHome; st = stHome;
        } else {
            if (hTgtLoc == null || !hTgtLoc.equals(tgt)) {
                // small target moves (chasing cheese, a moving enemy) keep what we learned
                if (hTgtLoc == null || hTgtLoc.distanceSquaredTo(tgt) > 8) { stTgt++; tgtTripStart = round; tgtTripFrom = me; dnSlide = 0; }
                hTgtLoc = tgt;
            }
            t = hTgt; st = stTgt;
        }
        // taking far longer than the straight-line distance: we are in a big pocket. Switch to a BFS over
        // everything we have seen (computed a few layers per turn), then walk down its distance layers.
        int started = home ? tripStart : tgtTripStart;
        MapLocation from = home ? tripFrom : tgtTripFrom;
        boolean late = from != null && round - started > 2 * cheb(from, tgt) + 20;
        if (NAV_FAST > 0 && !home) {
            int dcur = cheb(me, tgt);
            if (nfTgt == null || round - nfLast > 3 || nfTgt.distanceSquaredTo(tgt) > Math.max(36, navTol(dcur))) { nfTgt = tgt; nfBest = dcur; nfNo = 0; nfOn = false; }
            nfLast = round;
            if (dcur < nfBest) { nfBest = dcur; nfNo = 0; } else if (rc.isMovementReady() && ++nfNo >= NAV_FAST) nfOn = true;
            if (nfOn && dcur > 6) late = true;   // near targets (a melee, the enemy king next door) stay with the greedy steps
            if (NAV_WALL != 0 && dcur >= 2 && (nfOn || (NAV_WALL & 2) != 0) && !lineNoWall(me, tgt)) { late = true; nwNear = true; }
        }
        if (GA_BFS && !home && gaGo && round - gaLast <= 1 && bfsTgt != null && !bfsKnown && bfsTgt.distanceSquaredTo(tgt) <= 8 && cheb(me, tgt) > 4) late = true;
        if (STK > 0) {
            if (stkLoc == null || cheb(me, stkLoc) > 1) { stkLoc = me; stkN = 0; stkReady = 0; }
            else { stkN++; if (rc.isMovementReady()) stkReady++; }
            stkOn = stkN >= STK && 2 * stkReady >= stkN;
            if (stkOn && cheb(me, tgt) >= 2) { late = true; nwNear = true; }
        }
        if (NAV_MEM == 2 && home && from != null && cheb(me, tgt) > 3 && !(STK > 0 && stkOn)) {
            bgUse = round; bgKind = 2;
            if (navMem(tgt)) return;
        }
        boolean early = NAV_MEM == 1 && home && from != null && cheb(me, tgt) > 6;   // home trips: try the known-tiles path right away
        if (NAV_MEM == 2 && home) early = false;
        if ((late || early) && (me.distanceSquaredTo(tgt) > 9 || nwNear) && !(NAV_MEM == 2 && home && !(STK > 0 && stkOn))) {
            bgUse = round; bgKind = 1;
            if (bfsTgt == null || bfsTgt.distanceSquaredTo(tgt) > Math.max(nfOn && !home && !nwNear ? 36 : 8, home ? 0 : navTol(cheb(me, tgt))) || (late && !bfsLate && !bfsKnown)) { bfsKnown = home; bfsLate = late; bfsStart(tgt); }
            if (bfsFollow()) return;
            bfsWork();
            if (bfsStuck && bfsKnown) {
                if (late) { bfsKnown = false; bfsLate = true; bfsStart(tgt); bfsWork(); }   // no known path: optimistic search, but only once greedy has clearly failed
            }
            if (bfsKnown || late) { if (bfsFollow()) return; }
        }
        boolean digOk = rc.getAllCheese() >= 120 || (NAV_MEM == 2 && rc.getRawCheese() >= 10);   // digging is paid from our load first
        boolean digCheap = DIG_EARLY > 0 && !home && round < DIG_EARLY && rc.getRawCheese() == 0 && rc.getGlobalCheese() >= 150;
        int bestF = Integer.MAX_VALUE, bestFreeF = Integer.MAX_VALUE;
        Direction bestD = null, bestFreeD = null;
        Direction facing = rc.getDirection();
        boolean ready = rc.isMovementReady();
        boolean dirtCloser = false;
        for (Direction d : DIRS) {
            MapLocation n = me.add(d);
            if (n.x < 0 || n.y < 0 || n.x >= W || n.y >= H) continue;
            int i = (n.x << 6) | n.y;
            byte k = known[i];
            if (k == WALL) continue;
            if (k == DIRT && !digOk) continue;
            if (isDead(i) && n.distanceSquaredTo(tgt) > 8) continue;
            if ((CAT_SAFE & 1) != 0 && navCat != null && navCatRound >= round - 1 && catDangerT(navCat, n)) continue;
            boolean edx = EXP_DIRT > 0 && navExploring && !home;
            int f = 1 + (k == DIRT ? (DIG_NAV > 0 && dnSlide >= (edx ? 8 : 3) ? 0 : edx ? EXP_DIRT : DIG_NAV == 2 || digCheap ? 1 : 3) : 0) + hval(t, st, i, n, tgt);
            if (CAT_NAV && !navCatOk && navCatRound >= round - 1) {
                int dcn = n.distanceSquaredTo(navCat.getLocation());
                if (dcn <= 18 && catSees(navCat, n)) f += 8; else if (dcn <= 5) f += 3;
            }
            if (DIG_NAV > 0 && k == DIRT && cheb(n, tgt) < cheb(me, tgt)) dirtCloser = true;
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
        if (DIG_NAV > 0 && dirtCloser && ready && bestFreeD != null) {
            // the dirt in front of us is closer to the target but we keep sliding sideways: count it, then dig straight
            MapLocation fn = me.add(bestFreeD);
            if (known[(fn.x << 6) | fn.y] != DIRT && cheb(fn, tgt) >= cheb(me, tgt)) dnSlide++;
        }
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
            if (!digOk()) return;
            if (rc.canRemoveDirt(n)) { rc.removeDirt(n); return; }
            if (facing != go && rc.canTurn(go)) rc.turn(go);
            if (rc.canRemoveDirt(n)) rc.removeDirt(n);
            return;
        }
        step(go);
    }
}
