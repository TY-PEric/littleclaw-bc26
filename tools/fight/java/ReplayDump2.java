import battlecode.schema.*;
import com.google.flatbuffers.Table;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Dump a .bc26 replay into a line based log (review tool, reads replays only).
 * Usage: java ReplayDump replay.bc26 [matchIndex] > out.log
 * Lines:
 *   MAP name w h symmetry
 *   ROW y chars            (# wall, % dirt, M mine, . free)
 *   WP catId x y           (cat waypoints)
 *   BODY id team type x y
 *   T round id x y hp cheese mcd acd tcd dir coop
 *   E round actorId KIND a b c
 *   TEAM round team transferred catDmg kings cheese rats ratTraps catTraps
 *   END winner winType rounds
 */
public class ReplayDump2 {
    static final java.lang.reflect.Field BB_POS;
    static { try { BB_POS = Table.class.getDeclaredField("bb_pos"); BB_POS.setAccessible(true); } catch (Exception e) { throw new RuntimeException(e); } }
    static class G extends Table {
        int structPos(Table t, int j) throws Exception {
            __reset(BB_POS.getInt(t), BB);
            int o = __offset(26); int p = __vector(o) + j * 4; return p + bb.getInt(p);
        }
    }
    static final G GG = new G();
    static ByteBuffer BB;

    public static void main(String[] args) throws Exception {
        byte[] raw;
        try (InputStream in = new GZIPInputStream(new FileInputStream(args[0]))) { raw = in.readAllBytes(); }
        int want = args.length > 1 ? Integer.parseInt(args[1]) : 0;
        ByteBuffer bb = ByteBuffer.wrap(raw); BB = bb;
        GameWrapper gw = GameWrapper.getRootAsGameWrapper(bb);
        PrintStream o = new PrintStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16), false, "UTF-8");
        int match = -1, W = 0;
        for (int e = 0; e < gw.eventsLength(); e++) {
            EventWrapper ew = gw.events(e);
            byte t = ew.eType();
            if (t == Event.GameHeader) {
                GameHeader gh = (GameHeader) ew.e(new GameHeader());
                for (int i = 0; i < gh.teamsLength(); i++) { TeamData td = gh.teams(i); o.println("TEAMNAME " + td.teamId() + " " + td.packageName()); }
            } else if (t == Event.MatchHeader) {
                match++;
                if (match != want) continue;
                MatchHeader mh = (MatchHeader) ew.e(new MatchHeader());
                GameMap m = mh.map();
                W = m.size().x(); int H = m.size().y();
                o.println("MAP " + m.name() + " " + W + " " + H + " " + m.symmetry());
                boolean[] mine = new boolean[W * H];
                VecTable cm = m.cheeseMines();
                for (int i = 0; cm != null && i < cm.xsLength(); i++) mine[cm.ys(i) * W + cm.xs(i)] = true;
                for (int y = H - 1; y >= 0; y--) {
                    StringBuilder sb = new StringBuilder();
                    for (int x = 0; x < W; x++) { int i = y * W + x; sb.append(m.walls(i) ? '#' : m.dirt(i) ? '%' : mine[i] ? 'M' : '.'); }
                    o.println("ROW " + y + " " + sb);
                }
                for (int i = 0; i < m.catWaypointIdsLength(); i++) {
                    VecTable v = m.catWaypointVecs(i);
                    for (int k = 0; k < v.xsLength(); k++) o.println("WP " + m.catWaypointIds(i) + " " + v.xs(k) + " " + v.ys(k));
                }
                InitialBodyTable ib = m.initialBodies();
                for (int i = 0; ib != null && i < ib.spawnActionsLength(); i++) {
                    SpawnAction s = ib.spawnActions(i);
                    o.println("BODY " + s.id() + " " + s.team() + " " + s.robotType() + " " + s.x() + " " + s.y() + " " + s.dir() + " " + s.chirality());
                }
            } else if (t == Event.Round && match == want) {
                Round r = (Round) ew.e(new Round());
                int rid = r.roundId();
                for (int j = 0; j < r.turnsLength(); j++) {
                    Turn tu = r.turns(j);
                    int id = tu.robotId();
                    o.println("T " + rid + " " + id + " " + tu.x() + " " + tu.y() + " " + tu.health() + " " + tu.cheese() + " " + tu.moveCooldown() + " " + tu.actionCooldown() + " " + tu.turningCooldown() + " " + tu.dir() + " " + (tu.isCooperation() ? 1 : 0) + " " + tu.bytecodesUsed());
                    for (int a = 0; a < tu.actionsLength(); a++) {
                        byte at = tu.actionsType(a);
                        int p = GG.structPos(tu, a);
                        String s = null;
                        switch (at) {
                            case Action.SpawnAction: { SpawnAction x = new SpawnAction().__assign(p, BB); s = "SPAWN " + x.id() + " " + x.team() + " " + x.robotType() + " " + x.x() + " " + x.y() + " " + x.dir() + " " + x.chirality(); break; }
                            case Action.RatAttack: { RatAttack x = new RatAttack().__assign(p, BB); s = "BITE " + x.id(); break; }
                            case Action.RatNap: { RatNap x = new RatNap().__assign(p, BB); s = "NAP " + x.id(); break; }
                            case Action.ThrowRat: { ThrowRat x = new ThrowRat().__assign(p, BB); s = "THROW " + x.id() + " " + (x.loc() % W) + " " + (x.loc() / W); break; }
                            case Action.RatCollision: { RatCollision x = new RatCollision().__assign(p, BB); s = "COLL " + (x.loc() % W) + " " + (x.loc() / W); break; }
                            case Action.PlaceDirt: { PlaceDirt x = new PlaceDirt().__assign(p, BB); s = "PLACEDIRT " + (x.loc() % W) + " " + (x.loc() / W); break; }
                            case Action.BreakDirt: { BreakDirt x = new BreakDirt().__assign(p, BB); s = "DIG " + (x.loc() % W) + " " + (x.loc() / W); break; }
                            case Action.CheesePickup: { CheesePickup x = new CheesePickup().__assign(p, BB); s = "PICK " + (x.loc() % W) + " " + (x.loc() / W); break; }
                            case Action.CheeseSpawn: { CheeseSpawn x = new CheeseSpawn().__assign(p, BB); s = "CSPAWN " + (x.loc() % W) + " " + (x.loc() / W) + " " + x.amount(); break; }
                            case Action.CheeseTransfer: { CheeseTransfer x = new CheeseTransfer().__assign(p, BB); s = "XFER " + x.id() + " " + x.amount(); break; }
                            case Action.CatScratch: { CatScratch x = new CatScratch().__assign(p, BB); s = "SCRATCH " + (x.loc() % W) + " " + (x.loc() / W); break; }
                            case Action.CatPounce: { CatPounce x = new CatPounce().__assign(p, BB); s = "POUNCE " + (x.startLoc() % W) + " " + (x.startLoc() / W) + " " + (x.endLoc() % W) + " " + (x.endLoc() / W); break; }
                            case Action.PlaceTrap: { PlaceTrap x = new PlaceTrap().__assign(p, BB); s = "PTRAP " + (x.loc() % W) + " " + (x.loc() / W) + " " + x.team() + " " + (x.isRatTrapType() ? "RAT" : "CAT"); break; }
                            case Action.RemoveTrap: { RemoveTrap x = new RemoveTrap().__assign(p, BB); s = "RTRAP " + (x.loc() % W) + " " + (x.loc() / W) + " " + x.team(); break; }
                            case Action.TriggerTrap: { TriggerTrap x = new TriggerTrap().__assign(p, BB); s = "TRIG " + (x.loc() % W) + " " + (x.loc() / W) + " " + x.team(); break; }
                            case Action.UpgradeToRatKing: s = "KING"; break;
                            case Action.DamageAction: { DamageAction x = new DamageAction().__assign(p, BB); s = "DMG " + x.id() + " " + x.damage(); break; }
                            case Action.StunAction: { StunAction x = new StunAction().__assign(p, BB); s = "STUN " + x.id() + " " + x.cooldown(); break; }
                            case Action.DieAction: { DieAction x = new DieAction().__assign(p, BB); s = "DIE " + x.id() + " " + x.dieType(); break; }
                            case Action.CatFeed: { CatFeed x = new CatFeed().__assign(p, BB); s = "FEED " + x.id(); break; }
                            case Action.IndicatorStringAction: { IndicatorStringAction x = new IndicatorStringAction().__assign(p, BB); s = "IND " + x.value(); break; }
                            case Action.IndicatorLineAction: { IndicatorLineAction x = new IndicatorLineAction().__assign(p, BB); s = "LINE " + (x.startLoc() % W) + " " + (x.startLoc() / W) + " " + (x.endLoc() % W) + " " + (x.endLoc() / W) + " " + Integer.toHexString(x.colorHex()); break; }
                            default: break;
                        }
                        if (s != null) o.println("E " + rid + " " + id + " " + s);
                    }
                }
                for (int d = 0; d < r.diedIdsLength(); d++) o.println("E " + rid + " 0 DIED " + r.diedIds(d));
                for (int k = 0; k < r.teamIdsLength(); k++) {
                    o.println("TEAM " + rid + " " + r.teamIds(k) + " " + r.teamCheeseTransferred(k) + " " + r.teamCatDamage(k) + " " + (r.teamAliveRatKings(k) % 10) + " " + (r.teamAliveRatKings(k) / 10)
                            + " " + r.teamAliveBabyRats(k) + " " + r.teamRatTrapCount(k) + " " + r.teamCatTrapCount(k));
                }
            } else if (t == Event.MatchFooter && match == want) {
                MatchFooter mf = (MatchFooter) ew.e(new MatchFooter());
                o.println("END " + mf.winner() + " " + mf.winType() + " " + mf.totalRounds());
                break;
            }
        }
        o.flush();
    }
}
