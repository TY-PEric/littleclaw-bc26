import battlecode.schema.*;
import com.google.flatbuffers.Table;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Summarize Battlecode 2026 replay files (.bc26) into a Markdown report.
 * Usage: java ReplaySummary <ourPackageName> <out.md> <replay1.bc26> [replay2.bc26 ...]
 */
public class ReplaySummary {
    /** Helper to read the position of a struct stored inside a union. */
    static final java.lang.reflect.Field BB_POS;
    static { try { BB_POS = Table.class.getDeclaredField("bb_pos"); BB_POS.setAccessible(true); } catch (Exception e) { throw new RuntimeException(e); } }
    /** Reads struct positions out of a Turn's action union vector (field slot 26). */
    static class G extends Table {
        int structPos(Table t, int j) throws Exception {
            __reset(BB_POS.getInt(t), BB);
            int o = __offset(26); int p = __vector(o) + j * 4; return p + bb.getInt(p);
        }
    }
    static final G GG = new G();
    static ByteBuffer BB;


    static class Game {
        String file, map, teamA, teamB;
        int idA, idB, winner, winType, rounds;
        int coopEndRound = -1, backstabber = -1;
        int[] peakRats = new int[2], maxKings = new int[2];
        int[] cheeseT = new int[2], catDmg = new int[2];
        int[] ratsAt200 = new int[2], ratsAt500 = new int[2];
        int[] kingHpLost = new int[2], kingBitten = new int[2];
        int[] lastCheese = new int[2];
        int[] firstKingDeath = {-1, -1};
        String ourTeamName;
        int ourIdx = -1;
    }

    static final String[] WIN = {"resign", "all kings dead", "all kings dead after backstab", "score", "rat count", "cheese", "draw", "coin flip"};

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--timeline")) { timeline(args[1], args[2], Integer.parseInt(args[3]), Integer.parseInt(args[4])); return; }
        String ours = args[0];
        String out = args[1];
        List<Game> games = new ArrayList<>();
        for (int i = 2; i < args.length; i++) games.addAll(parse(args[i], ours));
        Files.writeString(Path.of(out), report(games, ours));
        System.out.println("wrote " + out + " (" + games.size() + " games)");
    }

    static byte[] readGz(String f) throws IOException {
        try (InputStream in = new GZIPInputStream(new FileInputStream(f))) { return in.readAllBytes(); }
    }

    static List<Game> parse(String file, String ours) throws Exception {
        ByteBuffer bb = ByteBuffer.wrap(readGz(file)); BB = bb;
        GameWrapper gw = GameWrapper.getRootAsGameWrapper(bb);
        List<Game> games = new ArrayList<>();
        String[] names = new String[3];
        Game g = null;
        Map<Integer, int[]> bots = new HashMap<>(); // id -> {teamId, type}
        Map<Integer, Integer> kingHp = new HashMap<>();
        for (int e = 0; e < gw.eventsLength(); e++) {
            EventWrapper ew = gw.events(e);
            byte t = ew.eType();
            if (t == Event.GameHeader) {
                GameHeader gh = (GameHeader) ew.e(new GameHeader());
                for (int i = 0; i < gh.teamsLength(); i++) {
                    TeamData td = gh.teams(i);
                    names[td.teamId()] = td.packageName() != null && !td.packageName().isEmpty() ? td.packageName() : td.name();
                }
            } else if (t == Event.MatchHeader) {
                MatchHeader mh = (MatchHeader) ew.e(new MatchHeader());
                g = new Game();
                g.file = Path.of(file).getFileName().toString();
                g.map = mh.map().name();
                g.idA = 1; g.idB = 2;
                g.teamA = names[1]; g.teamB = names[2];
                bots.clear(); kingHp.clear();
                InitialBodyTable ib = mh.map().initialBodies();
                for (int i = 0; ib != null && i < ib.spawnActionsLength(); i++) {
                    SpawnAction s = ib.spawnActions(i);
                    bots.put(s.id(), new int[]{s.team(), s.robotType()});
                    if (s.robotType() == RobotType.RAT_KING) kingHp.put(s.id(), 600);
                }
            } else if (t == Event.Round && g != null) {
                Round r = (Round) ew.e(new Round());
                int rid = r.roundId();
                for (int k = 0; k < r.teamIdsLength(); k++) {
                    int tid = r.teamIds(k) - 1;
                    if (tid < 0 || tid > 1) continue;
                    int rats = r.teamAliveBabyRats(k);
                    g.peakRats[tid] = Math.max(g.peakRats[tid], rats);
                    g.maxKings[tid] = Math.max(g.maxKings[tid], (r.teamAliveRatKings(k) % 10));
                    g.cheeseT[tid] = r.teamCheeseTransferred(k);
                    g.catDmg[tid] = r.teamCatDamage(k);
                    g.lastCheese[tid] = r.teamAliveRatKings(k) / 10;
                    if (rid == 200) g.ratsAt200[tid] = rats;
                    if (rid == 500) g.ratsAt500[tid] = rats;
                    if ((r.teamAliveRatKings(k) % 10) == 0 && g.firstKingDeath[tid] < 0) g.firstKingDeath[tid] = rid;
                }
                for (int j = 0; j < r.turnsLength(); j++) {
                    Turn tu = r.turns(j);
                    int id = tu.robotId();
                    int[] info = bots.get(id);
                    if (g.coopEndRound < 0 && !tu.isCooperation()) g.coopEndRound = rid;
                    if (info != null && info[1] == RobotType.RAT_KING) {
                        int tid = info[0] - 1;
                        Integer prev = kingHp.get(id);
                        if (prev != null && tu.health() < prev) g.kingHpLost[tid] += prev - tu.health();
                        kingHp.put(id, tu.health());
                    }
                    for (int a = 0; a < tu.actionsLength(); a++) {
                        byte at = tu.actionsType(a);
                        if (at == Action.SpawnAction) {
                            SpawnAction s = new SpawnAction().__assign(GG.structPos(tu, a), BB);
                            bots.put(s.id(), new int[]{s.team(), s.robotType()});
                            if (s.robotType() == RobotType.RAT_KING) kingHp.put(s.id(), 600);
                        } else if (at == Action.UpgradeToRatKing && info != null) {
                            info[1] = RobotType.RAT_KING;
                            kingHp.put(id, tu.health());
                        } else if (at == Action.TriggerTrap) {
                            // a rat (team 1/2) setting off a trap = rat trap: the trap's owner started the war
                            TriggerTrap tt = new TriggerTrap().__assign(GG.structPos(tu, a), BB);
                            int team = tt.team();
                            if ((team == 1 || team == 2) && g.backstabber < 0 && (g.coopEndRound < 0 || g.coopEndRound == rid))
                                g.backstabber = (team == 1 ? 2 : 1) - 1;
                        } else if (at == Action.RatAttack && info != null) {
                            RatAttack ra = new RatAttack().__assign(GG.structPos(tu, a), BB);
                            int[] victim = bots.get(ra.id());
                            if (victim != null && victim[0] != info[0] && victim[0] >= 1 && victim[0] <= 2 && !tu.isCooperation()) {
                                if (g.backstabber < 0) g.backstabber = info[0] - 1;
                                if (victim[1] == RobotType.RAT_KING) g.kingBitten[victim[0] - 1]++;
                            }
                        }
                    }
                }
            } else if (t == Event.MatchFooter && g != null) {
                MatchFooter mf = (MatchFooter) ew.e(new MatchFooter());
                g.winner = mf.winner(); g.winType = mf.winType(); g.rounds = mf.totalRounds();
                g.ourTeamName = ours;
                g.ourIdx = ours.equals(g.teamA) ? 0 : ours.equals(g.teamB) ? 1 : -1;
                games.add(g);
                g = null;
            }
        }
        return games;
    }

    /** Print a round-by-round story of match #idx (0-based) in a replay, one line every `step` rounds plus events. */
    static void timeline(String file, String ours, int idx, int step) throws Exception {
        ByteBuffer bb = ByteBuffer.wrap(readGz(file)); BB = bb;
        GameWrapper gw = GameWrapper.getRootAsGameWrapper(bb);
        String[] names = new String[3];
        int match = -1, ourT = 0;
        Map<Integer, int[]> bots = new HashMap<>(); // id -> team,type,x,y,hp
        boolean coop = true;
        int[] bites = new int[3], kingBites = new int[3], deaths = new int[3];
        int[] ratTrapP = new int[3], catTrapP = new int[3], trapTrig = new int[3], naps = new int[3], throwsN = new int[3], dmgRat = new int[3];
        Map<String, Integer> dmgHist = new TreeMap<>();
        for (int e = 0; e < gw.eventsLength(); e++) {
            EventWrapper ew = gw.events(e);
            byte t = ew.eType();
            if (t == Event.GameHeader) {
                GameHeader gh = (GameHeader) ew.e(new GameHeader());
                for (int i = 0; i < gh.teamsLength(); i++) { TeamData td = gh.teams(i); names[td.teamId()] = td.packageName(); }
                ourT = ours.equals(names[1]) ? 1 : 2;
            } else if (t == Event.MatchHeader) {
                match++;
                if (match != idx) continue;
                MatchHeader mh = (MatchHeader) ew.e(new MatchHeader());
                System.out.println("== " + mh.map().name() + "  team1=" + names[1] + " team2=" + names[2] + "  us=" + ours + " (team " + ourT + ")  map " + mh.map().size().x() + "x" + mh.map().size().y());
                InitialBodyTable ib = mh.map().initialBodies();
                for (int i = 0; ib != null && i < ib.spawnActionsLength(); i++) {
                    SpawnAction sa = ib.spawnActions(i);
                    bots.put(sa.id(), new int[]{sa.team(), sa.robotType(), sa.x(), sa.y(), sa.robotType() == RobotType.CAT ? 4000 : 600});
                    if (sa.robotType() != RobotType.RAT) System.out.println("  start " + who(sa.team(), sa.robotType(), ourT) + " at (" + sa.x() + "," + sa.y() + ")");
                }
            } else if (t == Event.Round && match == idx) {
                Round r = (Round) ew.e(new Round());
                int rid = r.roundId();
                for (int j = 0; j < r.turnsLength(); j++) {
                    Turn tu = r.turns(j);
                    int[] info = bots.get(tu.robotId());
                    if (info != null) { info[2] = tu.x(); info[3] = tu.y(); int old = info[4]; info[4] = tu.health();
                        if (info[1] == RobotType.RAT_KING && tu.health() < old - 30)
                            System.out.println("  r" + rid + " " + who(info[0], info[1], ourT) + " hp " + old + "->" + tu.health()); }
                    if (coop && !tu.isCooperation()) {
                        coop = false;
                        System.out.println("  r" + rid + " * cooperation over, backstab phase (the summary table shows who bit first)");
                    }
                    for (int a = 0; a < tu.actionsLength(); a++) {
                        byte at = tu.actionsType(a);
                        if (at == Action.SpawnAction) {
                            SpawnAction sa = new SpawnAction().__assign(GG.structPos(tu, a), BB);
                            bots.put(sa.id(), new int[]{sa.team(), sa.robotType(), sa.x(), sa.y(), 100});
                        } else if (at == Action.UpgradeToRatKing && info != null) {
                            info[1] = RobotType.RAT_KING;
                            System.out.println("  r" + rid + " " + who(info[0], RobotType.RAT_KING, ourT) + " new rat king at (" + tu.x() + "," + tu.y() + ")");
                        } else if (at == Action.RatAttack && info != null) {
                            RatAttack ra = new RatAttack().__assign(GG.structPos(tu, a), BB);
                            int[] v = bots.get(ra.id());
                            if (v != null && v[0] != info[0] && info[0] >= 1 && info[0] <= 2 && v[0] >= 1 && v[0] <= 2 && !coop) { bites[info[0]]++; if (v[1] == RobotType.RAT_KING) kingBites[info[0]]++; }
                        } else if (at == Action.PlaceTrap && info != null) {
                            PlaceTrap pt = new PlaceTrap().__assign(GG.structPos(tu, a), BB);
                            if (pt.team() >= 1 && pt.team() <= 2) { if (pt.isRatTrapType()) ratTrapP[pt.team()]++; else catTrapP[pt.team()]++; }
                        } else if (at == Action.TriggerTrap) {
                            TriggerTrap tt = new TriggerTrap().__assign(GG.structPos(tu, a), BB);
                            if (tt.team() >= 1 && tt.team() <= 2 && !coop) trapTrig[tt.team()]++;
                        } else if (at == Action.RatNap && info != null) {
                            RatNap rn = new RatNap().__assign(GG.structPos(tu, a), BB);
                            int[] v = bots.get(rn.id());
                            if (info[0] >= 1 && info[0] <= 2) { naps[info[0]]++; if (v != null && v[0] != info[0]) dmgHist.merge("T" + info[0] + " grabs an enemy rat", 1, Integer::sum); }
                        } else if (at == Action.ThrowRat && info != null) {
                            if (info[0] >= 1 && info[0] <= 2) throwsN[info[0]]++;
                        } else if (at == Action.DamageAction && info != null) {
                            DamageAction dm = new DamageAction().__assign(GG.structPos(tu, a), BB);
                            int[] v = bots.get(dm.id());
                            if (v != null && v[0] >= 1 && v[0] <= 2 && !coop) {
                                String key = "T" + info[0] + (info[1] == RobotType.CAT ? " cat" : info[1] == RobotType.RAT_KING ? " king" : " rat") + " -> T" + v[0] + (v[1] == RobotType.RAT_KING ? " king" : " rat") + " dmg " + dm.damage();
                                dmgHist.merge(key, 1, Integer::sum);
                                if (info[0] >= 1 && info[0] <= 2 && v[0] != info[0]) dmgRat[info[0]] += dm.damage();
                            }
                        } else if (at == Action.DieAction) {
                            DieAction da = new DieAction().__assign(GG.structPos(tu, a), BB);
                            int[] v = bots.get(da.id());
                            if (v != null && v[0] >= 1 && v[0] <= 2) {
                                deaths[v[0]]++;
                                if (v[1] == RobotType.RAT_KING) System.out.println("  r" + rid + " + " + who(v[0], v[1], ourT) + " died at (" + v[2] + "," + v[3] + ")");
                            }
                        }
                    }
                }
                if (rid % step == 0) {
                    int k1 = -1, k2 = -1;
                    StringBuilder sb = new StringBuilder("  r" + rid + (coop ? " coop" : " backstab"));
                    for (int k = 0; k < r.teamIdsLength(); k++) {
                        int tid = r.teamIds(k);
                        if (tid < 1 || tid > 2) continue;
                        String tag = tid == ourT ? " | us" : " | them";
                        sb.append(tag).append(" rats ").append(r.teamAliveBabyRats(k)).append(" kings ").append((r.teamAliveRatKings(k) % 10))
                          .append(" stock ").append(r.teamAliveRatKings(k) / 10).append(" cheese delivered ").append(r.teamCheeseTransferred(k)).append(" cat damage ").append(r.teamCatDamage(k))
                          .append(" bites ").append(bites[tid]).append(" (on kings ").append(kingBites[tid]).append(") deaths ").append(deaths[tid]);
                    }
                    // enemy rats near our king, and where enemy rats are on average
                    for (int[] b : bots.values()) if (b[0] == ourT && b[1] == RobotType.RAT_KING) { k1 = b[2]; k2 = b[3]; sb.append(" | our king (" + b[2] + "," + b[3] + ") hp " + b[4]); }
                    int near = 0, n = 0; long sx = 0, sy = 0;
                    for (int[] b : bots.values()) if (b[0] != ourT && b[0] >= 1 && b[0] <= 2 && b[1] == RobotType.RAT && b[4] > 0) {
                        n++; sx += b[2]; sy += b[3];
                        if (k1 >= 0 && (b[2]-k1)*(b[2]-k1) + (b[3]-k2)*(b[3]-k2) <= 64) near++;
                    }
                    if (n > 0) sb.append(" | enemy rats' centre (" + sx / n + "," + sy / n + "), enemy rats near our king " + near);
                    System.out.println(sb);
                }
                if (r.diedIdsLength() > 0) for (int d = 0; d < r.diedIdsLength(); d++) { int[] v = bots.get(r.diedIds(d)); if (v != null) v[4] = 0; }
            } else if (t == Event.MatchFooter && match == idx) {
                MatchFooter mf = (MatchFooter) ew.e(new MatchFooter());
                for (int tid = 1; tid <= 2; tid++) System.out.println("  [actions] team " + tid + (tid == ourT ? " (us)" : " (them)") + ": rat traps " + ratTrapP[tid] + ", cat traps " + catTrapP[tid] + ", traps set off after the backstab (by team field) " + trapTrig[tid] + ", grabs " + naps[tid] + ", throws " + throwsN[tid] + ", damage to enemies after the backstab " + dmgRat[tid]);
                for (Map.Entry<String, Integer> en : dmgHist.entrySet()) System.out.println("  [damage] " + en.getKey() + " x" + en.getValue());
                System.out.println("== end: round " + mf.totalRounds() + ", " + (mf.winner() == ourT ? "we" : "they") + " won by " + WIN[mf.winType()]);
                return;
            }
        }
    }

    static String who(int team, int type, int ourT) {
        String side = team == ourT ? "our " : (team == 1 || team == 2) ? "enemy " : "";
        return side + (type == RobotType.RAT_KING ? "rat king" : type == RobotType.CAT ? "cat" : "baby rat");
    }

    static String deathCause(Game g, int tid) {
        boolean dead = g.firstKingDeath[tid] >= 0 || ((g.winType == 1 || g.winType == 2) && g.winner != tid + 1);
        if (!dead) return "";
        if (g.kingBitten[tid] * 10 >= g.kingHpLost[tid] / 2) return "bitten to death by enemy rats";
        if (g.lastCheese[tid] <= 10) return "starved";
        return "killed by cats";
    }

    static String report(List<Game> games, String ours) {
        StringBuilder sb = new StringBuilder();
        int w = 0, l = 0;
        Map<String, int[]> perMap = new TreeMap<>();
        for (Game g : games) {
            boolean win = g.ourIdx >= 0 && g.winner == g.ourIdx + 1;
            if (win) w++; else l++;
            perMap.computeIfAbsent(g.map, k -> new int[2])[win ? 0 : 1]++;
        }
        sb.append("# Game summary: ").append(ours).append("\n\n");
        sb.append("Games: ").append(games.size()).append(", won ").append(w).append(", lost ").append(l).append(".\n\n");

        // reasons we lost
        Map<String, Integer> causes = new TreeMap<>();
        for (Game g : games) {
            if (g.ourIdx < 0 || g.winner == g.ourIdx + 1) continue;
            String c = g.winType == 1 || g.winType == 2 ? deathCause(g, g.ourIdx) : WIN[g.winType];
            causes.merge(c.isEmpty() ? WIN[g.winType] : c, 1, Integer::sum);
        }
        sb.append("Why we lost: ");
        causes.forEach((k, v) -> sb.append(k).append(" ").append(v).append(" games; "));
        sb.append("\n\n");

        // picks
        sb.append("## Games worth watching\n\n");
        List<String> picks = new ArrayList<>();
        // 1. unexpected: lost a map that we won from the other side
        for (Game g : games) {
            boolean win = g.winner == g.ourIdx + 1;
            if (!win && perMap.get(g.map)[0] > 0) { picks.add(pickLine(g, "lost on a map we won from the other side: the start position or luck")); break; }
        }
        // 2. fastest loss
        games.stream().filter(g -> g.ourIdx >= 0 && g.winner != g.ourIdx + 1)
            .min(Comparator.comparingInt(g -> g.rounds))
            .ifPresent(g -> picks.add(pickLine(g, "the quickest loss")));
        // 3. close loss on points, or the loss with the biggest rat gap
        games.stream().filter(g -> g.ourIdx >= 0 && g.winner != g.ourIdx + 1)
            .max(Comparator.comparingInt(g -> g.peakRats[1 - g.ourIdx] - g.peakRats[g.ourIdx]))
            .ifPresent(g -> picks.add(pickLine(g, "the biggest gap in rat count")));
        new LinkedHashSet<>(picks).forEach(sb::append);
        sb.append("\n");

        sb.append("## Per game (us / them)\n\n");
        sb.append("| file | map | result | rounds | win type | backstab round (who bit first) | peak rats | rats at round 200 | cheese delivered | cat damage | our kings |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (Game g : games) {
            int o = Math.max(g.ourIdx, 0), e = 1 - o;
            boolean win = g.winner == o + 1;
            String stab = g.coopEndRound < 0 ? "-" : g.coopEndRound + (g.backstabber == o ? " (us)" : g.backstabber == e ? " (them)" : "");
            String kings = deathCause(g, o).isEmpty() ? "alive" : deathCause(g, o);
            sb.append("| ").append(g.file).append(" | ").append(g.map).append(" | ").append(win ? "win" : "**loss**")
              .append(" | ").append(g.rounds).append(" | ").append(WIN[g.winType])
              .append(" | ").append(stab)
              .append(" | ").append(g.peakRats[o]).append(" / ").append(g.peakRats[e])
              .append(" | ").append(g.ratsAt200[o]).append(" / ").append(g.ratsAt200[e])
              .append(" | ").append(g.cheeseT[o]).append(" / ").append(g.cheeseT[e])
              .append(" | ").append(g.catDmg[o]).append(" / ").append(g.catDmg[e])
              .append(" | ").append(kings).append(" |\n");
        }
        return sb.toString();
    }

    static String pickLine(Game g, String why) {
        int o = g.ourIdx, e = 1 - o;
        return "- **" + g.map + "** (" + g.file + ", " + g.rounds + " rounds): " + why
            + ". Peak rats " + g.peakRats[o] + " vs " + g.peakRats[e]
            + ", our kings: " + (deathCause(g, o).isEmpty() ? "alive" : deathCause(g, o)) + ".\n";
    }
}
