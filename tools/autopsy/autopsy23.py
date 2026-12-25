# autopsy23.py: automatic post-mortem of a batch (Little Claw v23, 12-22). Reads ReplayDump text dumps (*.log); a folder with
# .bc26 replays is dumped first with ReplayDump (cached in dumps/ next to the replays, as mech20 does).
# Every game is cut into segments of --seg rounds (default 50). Per segment and side:
#   inc     cheese delivered in the segment (TEAM transferred)      pick   cheese pickups (PICK events)
#   rats    baby rats alive at the segment's end                     lost   baby rats that died in it
#   spawn   baby rats spawned in it                                  kings  kings alive at its end
#   kHp     king health lost in it (all causes; a king that dies loses what it had left)
#   pool    the team's cheese at its end                             cov%   share of open tiles within 3 of where the side's
#   mines   mines reached so far (a baby rat within 2)                      baby rats stood, so far (mech20's cov150/cov300)
#   idle%   baby rat turns from round 25 with no move, no action and the move cooldown under 10 (mech20's idle)
#   over%   baby rat turns that used LIMIT bytecodes or more (bk23)
#   grab, bite, throw   naps, bites and throws on the other team's units          catD  damage to cats in it
#   rtrap   rat traps placed in it
# Worst segment of a game: the biggest swing against us in value = delivered + 40 x baby rats alive + 300 x kings,
# ours minus theirs, from the segment's start to its end. Segments where one of our kings died are marked K-.
# --ref PATH: games of a reference team (--refname, default awubot) against the same opponent, e.g. awubot vs v52_ThisGuy
# on all maps. Each of our games is matched by map and side; the reference team's numbers for the same segment are put next
# to ours. A metric gets !! when the gap is 1.5x or more against us and past a floor (FLOOR), e.g. income 50, rats lost 3.
# Prints: per segment, means over games still running (ours / reference, and ours / theirs); per segment and metric the
# number of games with a 1.5x gap; the games sorted by their worst segment, with its numbers and flags.
# The whole game is analysed (the worst segment can be late); --to only limits the per-segment tables.
# --game SUBSTR prints every segment of the matching games. --deep N runs existing tools (act25, kfight21, khp23, mine24,
# idle24, found in --tools) on the worst segment of the N worst games, the ones that fit its flags.
# usage: python -I autopsy23.py OURS PATH [PATH ...] [--ref PATH ...] [--refname awubot] [--seg 50] [--to 600] [--top 20]
#        [--maps a,b] [--game SUBSTR] [--deep N] [--deep-lines 40] [--csv FILE] [-j N] [--jar ENGINE_JAR] [--tools DIR]
#   OURS: our package name (a trailing * matches a prefix). PATH: folders of .bc26 or dump .log files, or single files.
import sys, os, subprocess, collections, concurrent.futures

ACT = ('PICK', 'DIG', 'BITE', 'NAP', 'THROW', 'XFER', 'PTRAP', 'PLACEDIRT', 'TRIG', 'SPAWN', 'SQUEAK')
LIMIT = 17400
RAT_V, KING_V = 40, 300
# key, column label, +1 more is better / -1 less is better / 0 no flag, floor for a flag, format
MET = [('inc', 'inc', 1, 50, '%d'), ('pick', 'pick', 1, 5, '%d'), ('rats', 'rats', 1, 3, '%d'), ('lost', 'lost', -1, 3, '%d'),
       ('spawn', 'spawn', 0, 0, '%d'), ('kings', 'kings', 1, 1, '%d'), ('kHp', 'kHp', -1, 60, '%d'), ('pool', 'pool', 0, 0, '%d'),
       ('cov', 'cov%', 1, 5, '%d'), ('mines', 'mines', 1, 1, '%d'), ('idle', 'idle%', -1, 4, '%d'), ('over', 'over%', -1, 2, '%d'),
       ('grab', 'grab', 1, 3, '%d'), ('bite', 'bite', 1, 5, '%d'), ('throw', 'throw', 1, 3, '%d'), ('catD', 'catD', 1, 100, '%d'),
       ('rtrap', 'rtrap', 0, 0, '%d')]
MK = dict((m[0], m) for m in MET)
TABLE = ['inc', 'pick', 'rats', 'lost', 'kings', 'kHp', 'cov', 'mines', 'idle', 'over', 'grab', 'catD']

# Vision (engine 1.2.6 UnitType): baby rat r2 20 in a 90 degree cone around its facing direction, king r2 25 all round;
# walls do not block it. A unit is seen when any of its tiles is (a king covers the 3x3 around its location).
# Dump direction codes: 1 W, 2 SW, 3 S, 4 SE, 5 E, 6 NE, 7 N, 8 NW (0 centre).
DIRV = {1: (-1, 0), 2: (-1, -1), 3: (0, -1), 4: (1, -1), 5: (1, 0), 6: (1, 1), 7: (0, 1), 8: (-1, 1)}


def _cone(r2, d, angle):
    import math
    out = []
    lim = int(r2 ** 0.5) + 1
    for ox in range(-lim, lim + 1):
        for oy in range(-lim, lim + 1):
            q = ox * ox + oy * oy
            if q > r2: continue
            if q == 0 or d not in DIRV or angle >= 360: out.append((ox, oy)); continue
            fx, fy = DIRV[d]
            c = (fx * ox + fy * oy) / math.sqrt(q * (fx * fx + fy * fy))
            if math.degrees(abs(math.acos(max(-1.0, min(1.0, c))))) - 0.001 <= angle / 2.0: out.append((ox, oy))
    return out


RAT_OFF = dict((d, _cone(20, d, 90)) for d in range(9))
RAT_OFF[0] = _cone(20, 0, 360)
KING_OFF = _cone(25, 0, 360)
RAT_SET = dict((d, set(v)) for d, v in RAT_OFF.items())
KING_SET = set(KING_OFF)
MS = [('half', 'enemy half'), ('seeK', 'saw a king'), ('s100', 'seen%@100'), ('s200', 'seen%@200'), ('s300', 'seen%@300'),
      ('r50', 'seen50%'), ('r75', 'seen75%'), ('r90', 'seen90%')]


def cheb(a, b):
    return max(abs(a[0] - b[0]), abs(a[1] - b[1]))


def load(path):
    g = dict(names={}, rows={}, team={}, typ={}, init={}, T=collections.defaultdict(dict), ev=collections.defaultdict(list),
             TS={}, end=None, W=0, H=0, map='?')
    with open(path, encoding='utf-8', errors='replace') as fh:
        for line in fh:
            p = line.split()
            if not p: continue
            k = p[0]
            if k == 'T':
                if len(p) >= 13:  # x y hp cheese mcd bytecodes dir
                    g['T'][int(p[1])][int(p[2])] = (int(p[3]), int(p[4]), int(p[5]), int(p[6]), int(p[7]), int(p[12]), int(p[10]))
            elif k == 'E':
                if len(p) < 4 or p[3] in ('IND', 'LINE'): continue
                r, a, kind = int(p[1]), int(p[2]), p[3]
                if kind == 'SPAWN' and len(p) >= 7:
                    g['team'][int(p[4])] = int(p[5]); g['typ'][int(p[4])] = int(p[6])
                g['ev'][r].append((a, kind, p[4:]))
            elif k == 'TEAM':
                if len(p) >= 10:  # transferred catDmg kings pool rats ratTraps catTraps
                    g['TS'][(int(p[1]), int(p[2]))] = tuple(int(x) for x in p[3:10])
            elif k == 'BODY':
                i = int(p[1]); g['team'][i] = int(p[2]); g['typ'][i] = int(p[3]); g['init'][i] = (int(p[4]), int(p[5]))
            elif k == 'ROW': g['rows'][int(p[1])] = p[2] if len(p) > 2 else ''
            elif k == 'TEAMNAME': g['names'][int(p[1])] = p[2]
            elif k == 'MAP': g['map'] = p[1]; g['W'] = int(p[2]); g['H'] = int(p[3])
            elif k == 'END' and len(p) >= 4: g['end'] = (int(p[1]), int(p[2]), int(p[3]))
    return g


def team_of(names, who):
    got = [t for t, n in names.items() if n == who or (who.endswith('*') and n.startswith(who[:-1]))]
    return got[0] if len(got) == 1 else None


def analyze(path, who, SEG, TO):
    try:
        g = load(path)
    except Exception as e:
        return dict(err='%s: %s' % (os.path.basename(path), e))
    if not g['end'] or not g['T']: return None
    us = team_of(g['names'], who)
    if us is None: return None
    th = 3 - us
    end = g['end'][2]
    last = min(end, TO) if TO else end
    nseg = (last + SEG - 1) // SEG
    team, typ, T, TS = g['team'], g['typ'], g['T'], g['TS']
    kingfrom, acted = {}, set()
    for r, evs in g['ev'].items():
        for (a, kind, q) in evs:
            if kind == 'KING' and (a not in kingfrom or r < kingfrom[a]): kingfrom[a] = r
            if kind in ACT: acted.add((r, a))

    def kind_of(i, r):
        t = typ.get(i)
        return 2 if (t == 1 and i in kingfrom and r >= kingfrom[i]) else t

    W, H = g['W'], g['H']
    walls, mines = set(), []
    for y, row in g['rows'].items():
        for x, ch in enumerate(row):
            if ch == '#': walls.add((x, y))
            elif ch == 'M': mines.append((x, y))
    open_tiles = max(1, W * H - len(walls))
    near = collections.defaultdict(list)
    for mi, (mx, my) in enumerate(mines):
        for dx in range(-2, 3):
            for dy in range(-2, 3): near[(mx + dx, my + dy)].append(mi)

    def ts(r, t, k):
        rr = min(r, end)
        while rr > 0 and (rr, t) not in TS: rr -= 1
        return TS[(rr, t)][k] if rr > 0 else 0

    k0 = {t: sum(1 for i in g['init'] if typ.get(i) == 2 and team.get(i) == t) for t in (us, th)}
    sides = (us, th)
    C = {t: [collections.Counter() for _ in range(nseg)] for t in sides}
    visited = {t: set() for t in sides}
    cov = {t: set() for t in sides}
    reached = {t: set() for t in sides}
    lastk = {}
    died = set()
    kdeath = {t: [0] * nseg for t in sides}
    ks = {}
    for i in sorted(g['init']):
        if typ.get(i) == 2 and team.get(i) in sides and team[i] not in ks: ks[team[i]] = g['init'][i]
    seen = {t: set() for t in sides}
    vkey = {t: set() for t in sides}
    ms = {t: dict((m[0], None) for m in MS) for t in sides}
    for r in range(1, last + 1):
        s = (r - 1) // SEG
        for (a, kind, q) in g['ev'].get(r, ()):
            ta = team.get(a)
            if kind in ('DIE', 'DIED'):
                if not q: continue
                v = int(q[0]); tv = team.get(v)
                if v in died or tv not in sides: continue
                died.add(v)
                kv = kind_of(v, r)
                if kv == 1: C[tv][s]['lost'] += 1
                elif kv == 2:
                    kdeath[tv][s] += 1
                    C[tv][s]['kHp'] += lastk.pop(v, 0)
                continue
            if ta not in sides: continue
            if kind == 'PICK': C[ta][s]['pick'] += 1
            elif kind == 'SPAWN':
                if len(q) >= 3 and q[2] == '1' and int(q[1]) in sides: C[int(q[1])][s]['spawn'] += 1
            elif kind in ('BITE', 'NAP', 'THROW'):
                if not q: continue
                v = int(q[0])
                if kind == 'THROW' or (team.get(v) in sides and team.get(v) != ta and kind_of(v, r) in (1, 2)):
                    C[ta][s][{'BITE': 'bite', 'NAP': 'grab', 'THROW': 'throw'}[kind]] += 1
            elif kind == 'PTRAP':
                if len(q) >= 4 and q[3] == 'RAT':
                    tt = int(q[2]) if q[2] in ('1', '2') else ta
                    if tt in sides: C[tt][s]['rtrap'] += 1
        cur = T.get(r)
        if not cur: continue
        prev = T.get(r - 1, {})
        kpos = {us: [], th: []}
        for i, st in cur.items():
            if team.get(i) in sides and kind_of(i, r) == 2: kpos[team[i]].append((st[0], st[1]))
        for i, st in cur.items():
            t = team.get(i)
            if t not in sides: continue
            k = kind_of(i, r)
            if k not in (1, 2): continue
            m = ms[t]
            x0, y0 = st[0], st[1]
            if m['r90'] is None or r <= 300:
                key = (x0, y0, st[6] if k == 1 else 9)
                if key not in vkey[t]:
                    vkey[t].add(key)
                    sn = seen[t]
                    for ox, oy in (RAT_OFF.get(st[6], RAT_OFF[0]) if k == 1 else KING_OFF):
                        x, y = x0 + ox, y0 + oy
                        if 0 <= x < W and 0 <= y < H and (x, y) not in walls: sn.add((x, y))
            if k == 1 and m['half'] is None and t in ks and (3 - t) in ks:
                ko, ke = ks[t], ks[3 - t]
                if (x0 - ke[0]) ** 2 + (y0 - ke[1]) ** 2 < (x0 - ko[0]) ** 2 + (y0 - ko[1]) ** 2: m['half'] = r
            if m['seeK'] is None:
                vs = RAT_SET.get(st[6], RAT_SET[0]) if k == 1 else KING_SET
                for (kx, ky) in kpos[3 - t]:
                    if abs(kx - x0) > 6 or abs(ky - y0) > 6: continue
                    if any((kx + a - x0, ky + b - y0) in vs for a in (-1, 0, 1) for b in (-1, 0, 1)):
                        m['seeK'] = r; break
        for t in sides:
            m = ms[t]
            pct = 100.0 * len(seen[t]) / open_tiles
            for th_, key in ((50, 'r50'), (75, 'r75'), (90, 'r90')):
                if m[key] is None and pct >= th_: m[key] = r
            if r in (100, 200, 300): m['s%d' % r] = pct
        for i, st in cur.items():
            t = team.get(i)
            if t not in sides: continue
            k = kind_of(i, r)
            if k == 2:
                if i in lastk and lastk[i] > st[2]: C[t][s]['kHp'] += lastk[i] - st[2]
                if i not in died: lastk[i] = st[2]
                continue
            if k != 1: continue
            p = (st[0], st[1])
            c = C[t][s]
            c['turns'] += 1
            if st[5] >= LIMIT: c['over_n'] += 1
            if p not in visited[t]:
                visited[t].add(p)
                for dx in range(-3, 4):
                    for dy in range(-3, 4):
                        x, y = p[0] + dx, p[1] + dy
                        if 0 <= x < W and 0 <= y < H and (x, y) not in walls: cov[t].add((x, y))
                for mi in near.get(p, ()): reached[t].add(mi)
            if r >= 25 and i in prev:
                c['irr'] += 1
                pq = prev[i]
                if (pq[0], pq[1]) == p and st[4] < 10 and (r, i) not in acted: c['idle_n'] += 1
        if r % SEG == 0 or r == last:
            for t in sides:
                c = C[t][s]
                c['rats'] = ts(r, t, 4); c['kings'] = ts(r, t, 2); c['pool'] = ts(r, t, 3)
                c['xfer'] = ts(r, t, 0); c['catd_c'] = ts(r, t, 1)
                c['cov'] = 100.0 * len(cov[t]) / open_tiles; c['mines'] = len(reached[t])
    segs = []
    for s in range(nseg):
        row = {}
        for t, nm in ((us, 'us'), (th, 'them')):
            c = C[t][s]
            px = C[t][s - 1]['xfer'] if s else 0
            pc = C[t][s - 1]['catd_c'] if s else 0
            d = dict(inc=c['xfer'] - px, pick=c['pick'], rats=c['rats'], lost=c['lost'], spawn=c['spawn'], kings=c['kings'],
                     kHp=c['kHp'], pool=c['pool'], cov=c['cov'], mines=c['mines'],
                     idle=100.0 * c['idle_n'] / c['irr'] if c['irr'] else 0.0,
                     over=100.0 * c['over_n'] / c['turns'] if c['turns'] else 0.0,
                     grab=c['grab'], bite=c['bite'], throw=c['throw'], catD=c['catd_c'] - pc, rtrap=c['rtrap'],
                     kdeath=kdeath[t][s])
            row[nm] = d

        def val(t, s2):
            if s2 < 0: return k0[t] * KING_V
            c = C[t][s2]
            return c['xfer'] + RAT_V * c['rats'] + KING_V * c['kings']
        row['swing'] = (val(us, s) - val(th, s)) - (val(us, s - 1) - val(th, s - 1))
        row['sw_inc'] = row['us']['inc'] - row['them']['inc']
        pr = (C[us][s - 1]['rats'] if s else 0, C[th][s - 1]['rats'] if s else 0)
        pk = (C[us][s - 1]['kings'] if s else k0[us], C[th][s - 1]['kings'] if s else k0[th])
        row['sw_rats'] = RAT_V * ((C[us][s]['rats'] - pr[0]) - (C[th][s]['rats'] - pr[1]))
        row['sw_kings'] = KING_V * ((C[us][s]['kings'] - pk[0]) - (C[th][s]['kings'] - pk[1]))
        segs.append(row)
    dv = []
    for s2 in range(nseg):
        cu, ct = C[us][s2], C[th][s2]
        dv.append((cu['xfer'] + RAT_V * cu['rats'] + KING_V * cu['kings']) - (ct['xfer'] + RAT_V * ct['rats'] + KING_V * ct['kings']))
    behind = None
    if dv and dv[-1] < 0:
        behind = 0
        for s2 in range(len(dv)):
            if dv[s2] >= 0: behind = s2 + 1
    for t in sides:   # a game that ended before round 100 / 200 / 300 keeps what it had seen
        for rr in (100, 200, 300):
            if ms[t]['s%d' % rr] is None and end < rr: ms[t]['s%d' % rr] = 100.0 * len(seen[t]) / open_tiles
    return dict(path=path, map=g['map'], side='A' if us == 1 else 'B', res='W' if g['end'][0] == us else 'L', end=end,
                opp=g['names'].get(th, '?'), segs=segs, ms=dict(us=ms[us], them=ms[th]), behind=behind, dv=dv)


def flags(u, r):
    out = []
    for (k, lab, better, floor, fmt) in MET:
        if not better or r is None or k not in u or k not in r: continue
        a, b = u[k], r[k]
        if better > 0 and b >= 1.5 * a and b - a >= floor: out.append(k)
        if better < 0 and a >= 1.5 * b and a - b >= floor: out.append(k)
    return out


def dump_one(args):
    rep, outdir, jar, tools = args
    out = os.path.join(outdir, os.path.splitext(os.path.basename(rep))[0] + '.log')
    if os.path.exists(out) and os.path.getsize(out) > 0: return out
    tmp = out + '.tmp'
    with open(tmp, 'wb') as fh:
        rc = subprocess.run(['java', '-cp', jar + os.pathsep + tools, 'ReplayDump', rep], stdout=fh, stderr=subprocess.DEVNULL).returncode
    if rc == 0 and os.path.getsize(tmp) > 0:
        os.replace(tmp, out); return out
    return None


def collect(paths, jar, tools, jobs):
    reps, logs = [], []
    for p in paths:
        if os.path.isdir(p):
            fs = sorted(os.listdir(p))
            stems = set(os.path.splitext(f)[0] for f in fs if f.endswith('.bc26'))
            for f in fs:
                if f.endswith('.bc26'): reps.append(os.path.join(p, f))
                elif f.endswith('.log') and os.path.splitext(f)[0] not in stems: logs.append(os.path.join(p, f))
        elif p.endswith('.bc26'): reps.append(p)
        elif os.path.exists(p): logs.append(p)
    if reps:
        byd = collections.defaultdict(list)
        for r in reps: byd[os.path.dirname(r)].append(r)
        work = []
        for d, rs in byd.items():
            od = os.path.join(d, 'dumps'); os.makedirs(od, exist_ok=True)
            work += [(r, od, jar, tools) for r in rs]
        with concurrent.futures.ThreadPoolExecutor(jobs) as ex:
            got = list(ex.map(dump_one, work))
        bad = [w[0] for w, o in zip(work, got) if not o]
        if bad: print('# could not dump %d replays, e.g. %s' % (len(bad), bad[0]))
        have = set(logs)
        logs += [o for o in got if o and o not in have]
    return logs


def run_all(logs, who, SEG, TO, jobs, maps):
    res = []
    with concurrent.futures.ProcessPoolExecutor(jobs) as ex:
        for g in ex.map(analyze, logs, [who] * len(logs), [SEG] * len(logs), [TO] * len(logs)):
            if not g: continue
            if 'err' in g: print('# ' + g['err']); continue
            if maps and g['map'] not in maps: continue
            res.append(g)
    return res


def fmtv(k, v):
    if v is None: return '-'
    return MK[k][4] % round(v) if isinstance(v, float) else MK[k][4] % v


def main():
    argv = sys.argv[1:]
    here = os.path.dirname(os.path.abspath(__file__))
    jar = os.path.join(here, '..', 'engine', 'battlecode26-java-1.2.6.jar'); tools = here
    jobs = max(1, min(6, (os.cpu_count() or 2) - 1))
    SEG, TO, TOP, DEEP, DLINES = 50, 600, 20, 0, 40
    refname, refs, maps, game, csvf, rest = 'awubot', [], None, None, None, []
    while argv:
        a = argv.pop(0)
        if a == '--jar': jar = argv.pop(0)
        elif a == '--tools': tools = argv.pop(0)
        elif a == '-j': jobs = int(argv.pop(0))
        elif a == '--seg': SEG = int(argv.pop(0))
        elif a == '--to': TO = int(argv.pop(0))
        elif a == '--top': TOP = int(argv.pop(0))
        elif a == '--deep': DEEP = int(argv.pop(0))
        elif a == '--deep-lines': DLINES = int(argv.pop(0))
        elif a == '--ref': refs.append(argv.pop(0))
        elif a == '--refname': refname = argv.pop(0)
        elif a == '--maps': maps = set(argv.pop(0).split(','))
        elif a == '--game': game = argv.pop(0)
        elif a == '--csv': csvf = argv.pop(0)
        else: rest.append(a)
    if len(rest) < 2:
        print('usage: python -I autopsy23.py OURS PATH [PATH ...] [--ref PATH] [--refname awubot] [--seg 50] [--to 600] '
              '[--top 20] [--maps a,b] [--game SUBSTR] [--deep N] [--csv FILE] [-j N]'); return
    who, paths = rest[0], rest[1:]
    G = run_all(collect(paths, jar, tools, jobs), who, SEG, 0, jobs, maps)
    R = {}
    if refs:
        for g in run_all(collect(refs, jar, tools, jobs), refname, SEG, 0, jobs, maps):
            R[(g['map'], g['side'])] = g
    if not G:
        print('no games of %s found' % who); return
    G.sort(key=lambda g: (g['map'].lower(), g['side']))
    for g in G:
        rg = R.get((g['map'], g['side']))
        g['ref'] = rg
        g['flags'] = [flags(sg['us'], rg['segs'][s]['us'] if rg and s < len(rg['segs']) else None) for s, sg in enumerate(g['segs'])]
    nref = sum(1 for g in G if g['ref'])
    odd = sum(1 for g in G if g['ref'] and g['ref']['opp'] != g['opp'])
    wins = sum(1 for g in G if g['res'] == 'W')
    print('autopsy23: %s, %d games (%d wins), segments of %d rounds up to round %d; reference %s matched in %d games'
          % (who, len(G), wins, SEG, TO, refname if refs else '-', nref))
    if odd: print('# note: in %d matched games the reference played a different opponent than we did' % odd)
    print('swing value = delivered + %d x baby rats + %d x kings, ours minus theirs; !! = 1.5x gap against us vs the reference'
          % (RAT_V, KING_V))
    nseg = min(max(len(g['segs']) for g in G), (TO + SEG - 1) // SEG if TO else 10 ** 6)

    def seg_name(s):
        return 'r%d-%d' % (s * SEG + 1, (s + 1) * SEG)

    # ---- per segment means: ours / reference (games where both still run), then ours / theirs
    if nref:
        print('\n== per segment, ours / %s (same map and side, games where both still run)' % refname)
        print('%-10s %3s ' % ('rounds', 'n') + ' '.join('%11s' % MK[k][1] for k in TABLE))
        for s in range(nseg):
            both = [g for g in G if s < len(g['segs']) and g['ref'] and s < len(g['ref']['segs'])]
            if not both: continue
            cells = []
            for k in TABLE:
                a = sum(g['segs'][s]['us'][k] for g in both) / len(both)
                b = sum(g['ref']['segs'][s]['us'][k] for g in both) / len(both)
                mark = '!' if k in flags({k: a}, {k: b}) else ' '
                cells.append('%5s/%-5s' % (fmtv(k, a), fmtv(k, b)) + mark)
            print('%-10s %3d ' % (seg_name(s), len(both)) + ''.join('%12s' % c for c in cells))
        print('\n== per segment, games with a 1.5x gap against us (of games where both run)')
        print('%-10s %3s ' % ('rounds', 'n') + ' '.join('%6s' % MK[k][1] for k in TABLE))
        for s in range(nseg):
            both = [g for g in G if s < len(g['segs']) and g['ref'] and s < len(g['ref']['segs'])]
            if not both: continue
            print('%-10s %3d ' % (seg_name(s), len(both)) + ' '.join('%6d' % sum(1 for g in both if k in g['flags'][s]) for k in TABLE))
    print('\n== per segment, ours / theirs (all our games still running)')
    print('%-10s %3s ' % ('rounds', 'n') + ' '.join('%11s' % MK[k][1] for k in TABLE) + '  swing')
    for s in range(nseg):
        run = [g for g in G if s < len(g['segs'])]
        if not run: continue
        cells = []
        for k in TABLE:
            a = sum(g['segs'][s]['us'][k] for g in run) / len(run)
            b = sum(g['segs'][s]['them'][k] for g in run) / len(run)
            cells.append('%5s/%-5s' % (fmtv(k, a), fmtv(k, b)))
        sw = sum(g['segs'][s]['swing'] for g in run) / len(run)
        print('%-10s %3d ' % (seg_name(s), len(run)) + ''.join('%12s' % c for c in cells) + '  %+6d' % sw)

    # ---- games by their worst segment
    for g in G:
        g['worst'] = min(range(len(g['segs'])), key=lambda s: g['segs'][s]['swing'])
    order = sorted(G, key=lambda g: g['segs'][g['worst']]['swing'])
    print('\n== games by their worst segment (top %d)' % TOP)
    print('%-26s %s %s %5s %-10s %7s %6s %6s %6s %s' % ('map', 'side', 'res', 'end', 'worst', 'swing', 'dInc', 'dRats', 'dKing', 'flags (ours/ref)'))
    for g in order[:TOP]:
        s = g['worst']; sg = g['segs'][s]
        rg = g['ref']; rs = rg['segs'][s]['us'] if rg and s < len(rg['segs']) else None
        fl = ' '.join('%s %s/%s' % (MK[k][1], fmtv(k, sg['us'][k]), fmtv(k, rs[k])) for k in g['flags'][s])
        kd = ' K-' if sg['us']['kdeath'] else ''
        print('%-26s %-4s %-3s %5d %-10s %+7d %+6d %+6d %+6d%s %s' % (g['map'][:26], g['side'], g['res'], g['end'], seg_name(s), sg['swing'],
              sg['sw_inc'], sg['sw_rats'], sg['sw_kings'], kd, fl))
    kd_games = [(g, s) for g in G for s in range(len(g['segs'])) if g['segs'][s]['us']['kdeath']]
    if kd_games:
        print('\n== segments where a king of ours died: %d in %d games; first one per game by round band:' % (
            len(kd_games), len(set(id(g) for g, s in kd_games))))
        first = {}
        for g, s in kd_games:
            if id(g) not in first: first[id(g)] = s
        band = collections.Counter(min(s, nseg - 1) for s in first.values())
        print('  ' + '  '.join('%s:%d' % (seg_name(s) if s < nseg - 1 else 'r%d+' % (s * SEG + 1), band[s]) for s in sorted(band)))

    # ---- milestones: enemy half, first enemy king seen, share of the map seen
    def med(vals):
        v = sorted(x for x in vals if x is not None)
        if not v: return '-'
        m = v[len(v) // 2] if len(v) % 2 else (v[len(v) // 2 - 1] + v[len(v) // 2]) / 2.0
        return '%d' % round(m)

    def ms_row(label, games, side, src):
        cells = []
        for k, lab in MS:
            vals = [(gg if src == 'self' else gg['ref'])['ms'][side][k] for gg in games]
            never = sum(1 for v in vals if v is None)
            cells.append('%s%s' % (med(vals), ('(%d no)' % never) if never and not k.startswith('s') else ''))
        print('%-24s %3d ' % (label, len(games)) + ' '.join('%11s' % c for c in cells))

    print('\n== milestones (median round, or median % of open tiles seen; "no" = games where it never happened)')
    print('%-24s %3s ' % ('', 'n') + ' '.join('%11s' % lab for k, lab in MS))
    ms_row('ours, all games', G, 'us', 'self')
    ms_row('theirs, all games', G, 'them', 'self')
    mg = [gg for gg in G if gg['ref']]
    if mg:
        ms_row('ours, matched', mg, 'us', 'self')
        ms_row('theirs, matched', mg, 'them', 'self')
        ms_row(refname + ', matched', mg, 'us', 'ref')
        ms_row(refname + ' opp, matched', mg, 'them', 'ref')

    # ---- lost games: from which segment on we stayed behind in value
    lost = [gg for gg in G if gg['res'] == 'L' and gg['behind'] is not None]
    if lost:
        B = 100
        band = collections.Counter(min(gg['behind'] * SEG // B, 10) for gg in lost)
        print('\n== lost games (%d with a value deficit at the end): behind for good from (value = delivered + %d x rats + %d x kings)'
              % (len(lost), RAT_V, KING_V))
        print('  ' + '  '.join('%s:%d' % (('r%d-%d' % (b * B + 1, (b + 1) * B)) if b < 10 else 'r%d+' % (b * B + 1), band[b]) for b in sorted(band)))
        early = [gg for gg in lost if gg['behind'] * SEG < 300]
        print('  behind for good before r300: %d of %d lost games; maps: %s' % (len(early), len(lost),
              ', '.join('%s %s' % (gg['map'], gg['side']) for gg in sorted(early, key=lambda x: x['behind'])[:40])))

    # ---- one game in full
    if game:
        for g in G:
            if game.lower() not in os.path.basename(g['path']).lower() and game.lower() != g['map'].lower(): continue
            print('\n== %s side %s %s end %d vs %s (ours | theirs | %s)' % (g['map'], g['side'], g['res'], g['end'], g['opp'], refname))
            print('%-10s ' % 'rounds' + ' '.join('%15s' % MK[k][1] for k in TABLE) + '  swing')
            for s, sg in enumerate(g['segs']):
                rs = g['ref']['segs'][s]['us'] if g['ref'] and s < len(g['ref']['segs']) else None
                cells = []
                for k in TABLE:
                    cells.append('%s|%s|%s%s' % (fmtv(k, sg['us'][k]), fmtv(k, sg['them'][k]), fmtv(k, rs[k]) if rs else '-',
                                                 '!' if k in g['flags'][s] else ''))
                print('%-10s ' % seg_name(s) + ' '.join('%15s' % c for c in cells) + '  %+d%s' % (sg['swing'], ' K-' if sg['us']['kdeath'] else ''))

    # ---- csv
    if csvf:
        with open(csvf, 'w', encoding='utf-8') as fh:
            keys = [m[0] for m in MET]
            fh.write(','.join(['map', 'side', 'res', 'end', 'seg', 'swing'] + ['us_' + k for k in keys] + ['them_' + k for k in keys]
                              + ['ref_' + k for k in keys] + ['flags']) + '\n')
            for g in G:
                for s, sg in enumerate(g['segs']):
                    rs = g['ref']['segs'][s]['us'] if g['ref'] and s < len(g['ref']['segs']) else None
                    fh.write(','.join([g['map'], g['side'], g['res'], str(g['end']), str(s * SEG + 1), str(sg['swing'])]
                                      + ['%.1f' % sg['us'][k] for k in keys] + ['%.1f' % sg['them'][k] for k in keys]
                                      + [('%.1f' % rs[k]) if rs else '' for k in keys] + [' '.join(g['flags'][s])]) + '\n')
        print('\n# wrote ' + csvf)

    # ---- deep: run the existing tools on the worst segment of the N worst games
    for g in order[:DEEP]:
        s = g['worst']; a, b = s * SEG + 1, min((s + 1) * SEG, g['end'])
        fl = set(g['flags'][s]); sg = g['segs'][s]['us']
        runs = [('act25.py', ['--from', str(a), '--to', str(b)])]
        if fl & {'lost', 'grab', 'bite', 'throw'} or g['segs'][s]['sw_rats'] < 0: runs.append(('kfight21.py', []))
        if 'kHp' in fl or sg['kdeath'] or g['segs'][s]['sw_kings'] < 0: runs.append(('khp23.py', []))
        if fl & {'inc', 'pick', 'mines', 'cov'} or g['segs'][s]['sw_inc'] < 0: runs.append(('mine24.py', ['--to', str(b)]))
        if 'idle' in fl: runs.append(('idle24.py', ['--from', str(a), '--to', str(b)]))
        print('\n######## deep: %s side %s %s, worst %s' % (g['map'], g['side'], g['res'], seg_name(s)))
        for tool, extra in runs:
            tp = os.path.join(tools, tool)
            if not os.path.exists(tp):
                print('## %s not found in %s' % (tool, tools)); continue
            try:
                out = subprocess.run([sys.executable, '-I', tp, who, g['path']] + extra, capture_output=True, text=True,
                                     encoding='utf-8', errors='replace', timeout=600).stdout
            except Exception as e:
                out = 'failed: %s' % e
            lines = out.rstrip().split('\n')
            print('## %s %s' % (tool, ' '.join(extra)))
            print('\n'.join(lines[:DLINES]) + ('\n## ... %d more lines' % (len(lines) - DLINES) if len(lines) > DLINES else ''))


if __name__ == '__main__':
    main()
