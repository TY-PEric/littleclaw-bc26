#!/usr/bin/env python3
"""Little Claw local test arena: Battlecode 2026 games run headless with the engine jar (no gradle).

Run from this folder:
  python arena.py check                                  java / javac / cores / memory / default parallel jobs
  python arena.py build PKG [PKG ...]                    compile src/PKG into classes/   (build all = every folder in src/)
  python arena.py match A B MAP [OUTDIR]                 one game, A plays team A
  python arena.py batch OURS THEIRS NAME SET [-j N]      every game of SET (both sides, or the side the set names) -> out/NAME/results.txt
  python arena.py summary NAME OURS                      wins by map type (open / wall / dig)
  python arena.py queue [-j N]                           run queue.txt lines "OURS THEIRS NAME SET" not yet in queue_done.txt
  python arena.py draw SETNAME SIZE [--seed S] [--not X,Y] [--both]   random maps, one random side each -> sets/SETNAME.txt
  python arena.py save SETNAME MAP,MAP:B,...             hand-picked maps (the patch maps of a round), both sides unless MAP:A/MAP:B
  python arena.py sets                                   list the saved sets
  python arena.py compare NEW OURS_NEW OLD OURS_OLD [--not X,Y]   two batches on the same games: flips, and is it more than noise

SET is one of O19 H26 T17 CLOSE4 ALL (= O19+H26+T17), the name of a saved set in sets/, or a comma separated list of map names (MAP:A / MAP:B = that side only).
A results.txt line is: teamA teamB map winner(A/B/?) round reason   (same format as the cloud scripts)
Every batch also writes out/NAME/maps.txt: the set it used and its maps, so each round's map list stays on record.

Test tiers (set on 2026-12-19; one side per map from 2026-12-22; the .md guide in this folder has the details):
  patch   4-6 maps of the problem's type + the map where it showed up, both sides     save p23 MAP,MAP,...   only these pick switches
  small   24 maps by maptags.txt quotas, one random side each, 24 games              draw s23 small --not p23a,p23k
  big     all 62 maps, one random side each, 62 games: big changes and finalising a version      draw b23 big
  (both sides of all 62 maps, 124 games, is no longer a tier: the two sides of a map gave the same result in about 70%
   of maps, and a change often flips both sides of a map at once, so more maps tell more than the second side)
Draw new regular maps every round and run every version of that round on the same set: a set file names each map's side,
so all versions play exactly the same games, and compare pairs them by map and side.
small: maptags.txt gives every map a size (S/M/L), a terrain (open/wall/dig) and tags (cat, duel). Each class gets its share of
the whole 62-map pool (largest remainder), at least 2 maps; maps are drawn at random until every class has its quota.
SIZE is small, big, all, a number of maps per type, or per type counts like open:4,wall:4,dig:4 (by maptype.txt).
Sides are random, half A and half B. --both makes a set that plays both sides of every map (the pre-2026-12-22 tiers).
--not leaves maps out of the draw: saved set names, built-in set names or map names, comma separated.
compare uses a sign test on the flipped games: with F flips, gains - losses must be well past 2*sqrt(F) to count.
compare ... --not X,Y prints the verdict a second time without those maps (honest number when a set holds the patch maps).

Fast engine (2026-12-22): fasteng/ ahead of the jar (lazy cat BFS, canSenseLocation without exceptions), no re-verify,
-Xms256m, websocket off; replays are byte-identical to the official jar. ARENA_STOCK=1 python arena.py ... runs the
official jar alone (websocket still off). ARENA_JVM adds JVM flags, ARENA_XMS sets the initial heap ('' = JVM default),
ARENA_PRIO=low starts java at below-normal priority.

Parallel games: without -j the script counts free memory at the start of every batch and runs one game per
0.5 GB free when the batch has v52_ThisGuy and 1.0 GB otherwise (GB_BY_PKG; ARENA_GB=x sets one value for all),
at most 12 games at once with v52_ThisGuy and 8 otherwise (JOBS_BY_PKG, MAX_JOBS; ARENA_MAXJOBS=n: one cap for all),
after keeping 2 GB and 4 cores for the PC (each game is one JVM).
A game whose JVM could not start for lack of memory is retried with fewer
parallel games at the end of the batch, so results.txt never silently contains "?" from a failed start.
"""
import os, sys, re, glob, subprocess, concurrent.futures, platform, shutil, time, random, math

HERE = os.path.dirname(os.path.abspath(__file__))
ENGINE = os.path.join(HERE, 'engine', 'battlecode26-java-1.2.6.jar')
CLASSES = os.path.join(HERE, 'classes')
XMX = os.environ.get('ARENA_XMX', '1200m')
# fast engine (2026-12-22): lazy cat BFS + canSenseLocation without exceptions, classes ahead of the jar;
# replays byte-identical to the jar alone
FASTENG = os.path.join(HERE, 'fasteng')
STOCK = os.environ.get('ARENA_STOCK') == '1'          # ARENA_STOCK=1: official jar alone, for spot checks
FAST = not STOCK and os.path.exists(os.path.join(FASTENG, 'battlecode', 'world', 'FastBfs.class'))
SENSE = FAST and os.path.exists(os.path.join(FASTENG, 'battlecode', 'world', 'RobotControllerImpl.class'))
XMS = os.environ.get('ARENA_XMS', '256m')              # initial heap; '' = JVM default (1/64 of RAM)
# ARENA_PRIO=low: java at below-normal priority on Windows (smoother client, but Intel hybrid CPUs may move it to E-cores)
PRIO = {'creationflags': 0x00004000} if os.name == 'nt' and os.environ.get('ARENA_PRIO') == 'low' else {}
JVM_EXTRA = os.environ.get('ARENA_JVM', '').split()      # extra JVM flags for experiments, e.g. ARENA_JVM=-XX:CICompilerCount=4

SETS = {
    'O19': 'DefaultSmall DefaultMedium DefaultLarge Hike pipes EscapeTheNight evileye 5t4rv4t10n_1337 knifefight cheesefarm ZeroDay arrows minimaze mercifullattice streetsofnewyork whereisthecheese sittingducks toomuchcheese TheHeist',
    'H26': 'Meow Nofreecheese averyfineline averystrangespace canyoudig cheesebottles cheeseguardians closeup corridorofdoomanddespair dirtfulcat dirtpassageway hatefullattice jail keepout peaceinourtime popthecork rift safelycontained starvation thunderdome tiny trapped uneruesansfin wallsofparadis whatsthecatdoin sunandmoon',
    'T17': 'groveisbeingdesecrated ultimatestarvation attack_on_cat FreeTheCheese uneasy_alliance rose where_are_you bed diamond externalsustenance clouds Stash fullofsecrets clockwisdom mincemeat AceOfSpades Excavation',
    'CLOSE4': 'knifefight tiny uneasy_alliance thunderdome',
}
SETS['ALL'] = ' '.join(SETS[k] for k in ('O19', 'H26', 'T17'))


PER_GAME_GB = 1.0   # one game JVM (-Xmx1200m) peaked around 0.75 GB of commit on the test PC (2026-12-18)
# memory per game by package (2026-12-22): v52_ThisGuy games peak at 0.26-0.42 GB (fast engine, cloud); awubot games
# 0.59-1.40 GB in the cloud and 0.8 GB at most with 8 at once on the test PC, so they stay at 1.0 GB;
# a batch uses the larger of its listed packages, PER_GAME_GB when neither is listed
GB_BY_PKG = {'v52_ThisGuy': 0.5, 'awubot': 1.0}
if os.environ.get('ARENA_GB'):                            # ARENA_GB=0.8: one value for every batch
    PER_GAME_GB = float(os.environ['ARENA_GB']); GB_BY_PKG = {}
# games at once (2026-12-22, test laptop in performance power mode, fast engine, s20 24 games): v52_ThisGuy took
# 55.0 s with 8 at once, 48.7 s with 12, 47.4 s with 16; awubot 425.7 / 433.8 / 434.1 s (its long games set the
# pace), and 8 awubot games at once finished 4% sooner than 4 at a time. In Balanced mode the power limit made
# 8 at once 11% slower than 4 at a time, so check the power mode first. A batch uses the smaller cap of its
# packages listed in JOBS_BY_PKG, MAX_JOBS when neither is listed.
JOBS_BY_PKG = {'v52_ThisGuy': 12, 'awubot': 8}
MAX_JOBS = int(os.environ.get('ARENA_MAXJOBS', '8'))       # ARENA_MAXJOBS=6: one cap for every batch
if os.environ.get('ARENA_MAXJOBS'):
    JOBS_BY_PKG = {}
RESERVE_GB = float(os.environ.get('ARENA_RESERVE', '2.0'))  # left free for the replay client and the rest of the PC
FREE_CORES = 4                                             # cores left free for the same reason


def batch_gb(*pkgs):
    listed = [GB_BY_PKG[p] for p in pkgs if p in GB_BY_PKG]
    return max(listed) if listed else PER_GAME_GB


def batch_cap(*pkgs):
    listed = [JOBS_BY_PKG[p] for p in pkgs if p in JOBS_BY_PKG]
    return min(listed) if listed else MAX_JOBS


def mem_info():
    """(total GB, available physical GB, available commit GB or None)"""
    try:
        if platform.system() == 'Windows':
            import ctypes
            class MS(ctypes.Structure):
                _fields_ = [('dwLength', ctypes.c_ulong), ('dwMemoryLoad', ctypes.c_ulong), ('ullTotalPhys', ctypes.c_ulonglong),
                            ('ullAvailPhys', ctypes.c_ulonglong), ('ullTotalPageFile', ctypes.c_ulonglong), ('ullAvailPageFile', ctypes.c_ulonglong),
                            ('ullTotalVirtual', ctypes.c_ulonglong), ('ullAvailVirtual', ctypes.c_ulonglong), ('ullAvailExtendedVirtual', ctypes.c_ulonglong)]
            m = MS(); m.dwLength = ctypes.sizeof(MS)
            ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(m))
            g = 2 ** 30
            # ullAvailPageFile = commit limit minus what is already committed: the JVM fails to start when this runs out
            return m.ullTotalPhys / g, m.ullAvailPhys / g, m.ullAvailPageFile / g
        info = {}
        for line in open('/proc/meminfo'):
            k, v = line.split(':', 1); info[k] = int(v.split()[0]) / 2 ** 20
        return info['MemTotal'], info.get('MemAvailable', info.get('MemFree', 4.0)), None
    except Exception:
        return 8.0, 4.0, None


def default_jobs(gb=None, cap=None):
    cpu = os.cpu_count() or 2
    total, avail, commit = mem_info()
    free = min(avail, commit) if commit is not None else avail
    by_mem = int((free - RESERVE_GB) // (gb or PER_GAME_GB))
    return max(1, min(cpu - FREE_CORES, by_mem, cap or MAX_JOBS))


def java_files(pkg):
    out = []
    for root, _, files in os.walk(os.path.join(HERE, 'src', pkg)):
        out += [os.path.join(root, f) for f in files if f.endswith('.java')]
    return out


def build(pkgs):
    if pkgs == ['all']:
        pkgs = sorted(d for d in os.listdir(os.path.join(HERE, 'src')) if os.path.isdir(os.path.join(HERE, 'src', d)))
    os.makedirs(CLASSES, exist_ok=True)
    ok = True
    for p in pkgs:
        files = java_files(p)
        if not files:
            print('no sources for', p); ok = False; continue
        argfile = os.path.join(HERE, 'out', '_javac_%s.txt' % p)
        os.makedirs(os.path.dirname(argfile), exist_ok=True)
        with open(argfile, 'w', encoding='utf-8') as f:
            f.write('\n'.join('"%s"' % x.replace('\\', '/') for x in files))
        r = subprocess.run(['javac', '-J-Xmx3g', '-encoding', 'UTF-8', '-nowarn', '-cp', ENGINE, '-d', CLASSES, '@' + argfile],
                           capture_output=True, text=True)
        errs = [l for l in (r.stdout + r.stderr).splitlines() if 'error' in l.lower()]
        print('%-20s %s' % (p, 'ok' if r.returncode == 0 else 'FAILED'))
        if r.returncode != 0:
            ok = False; print('\n'.join(errs[:20]))
    return ok


def match(a, b, m, outdir):
    os.makedirs(outdir, exist_ok=True)
    base = os.path.join(outdir, '%s-vs-%s-on-%s' % (a, b, m))
    cmd = ['java', '-Xmx' + XMX, '-XX:+UseSerialGC'] + (
          ['-XX:+UnlockDiagnosticVMOptions', '-XX:-BytecodeVerificationRemote'] + (['-Xms' + XMS] if XMS else [])
          if FAST else []) + JVM_EXTRA + [
           '--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED', '--add-opens=java.base/jdk.internal.math=ALL-UNNAMED',
           '--add-opens=java.base/jdk.internal.util=ALL-UNNAMED', '--add-opens=java.base/jdk.internal.access=ALL-UNNAMED',
           '--add-opens=java.base/sun.security.action=ALL-UNNAMED',
           '-Dbc.server.wait-for-client=false', '-Dbc.server.mode=headless', '-Dbc.server.map-path=maps',
           '-Dbc.server.websocket=false',
           '-Dbc.server.robot-player-to-system-out=false', '-Dbc.server.debug=false', '-Dbc.engine.debug-methods=false',
           '-Dbc.engine.enable-profiler=false', '-Dbc.engine.show-indicators=false',
           '-Dbc.game.team-a=' + a, '-Dbc.game.team-b=' + b, '-Dbc.game.team-a.language=java', '-Dbc.game.team-b.language=java',
           '-Dbc.game.team-a.url=classes', '-Dbc.game.team-b.url=classes',
           '-Dbc.game.team-a.package=' + a, '-Dbc.game.team-b.package=' + b,
           '-Dbc.game.maps=' + m, '-Dbc.server.validate-maps=false', '-Dbc.server.alternate-order=false',
           '-Dbc.server.save-file=' + base + '.bc26',
           '-cp', (FASTENG + os.pathsep + ENGINE) if FAST else ENGINE, 'battlecode.server.Main', '-c=-']
    with open(base + '.log', 'w', encoding='utf-8', errors='replace') as log:
        subprocess.run(cmd, cwd=HERE, stdout=log, stderr=subprocess.STDOUT, **PRIO)
    lines = open(base + '.log', encoding='utf-8', errors='replace').read().splitlines()
    w, rnd, why = '?', '?', ''
    for i, l in enumerate(lines):
        mm = re.search(r'\((A|B)\) wins \(round (\d+)\)', l)
        if mm:
            w, rnd = mm.group(1), mm.group(2)
            for l2 in lines[i + 1:i + 4]:
                if 'reason' in l2.lower():
                    why = re.sub(r'.*[Rr]eason: ?', '', l2).strip(); break
            break
    return '%s %s %s %s %s %s' % (a, b, m, w, rnd, why)


SETDIR = os.path.join(HERE, 'sets')
TYPES = ('open', 'wall', 'dig')
TAGFILE = os.path.join(HERE, 'maptags.txt')
SMALL_N, FLOOR = 24, 2     # small draw: 24 maps, every class of maptags.txt at least 2 of them


def set_file(name):
    return os.path.join(SETDIR, name + '.txt')


def entries_of(s):
    """(map, side) pairs of a set: side 'A' or 'B' when only that side is played, None for both sides.
    A saved set line is "map type [side [tags]]"; a map list may write MAP:A or MAP:B."""
    if s in SETS:
        return [(m, None) for m in SETS[s].split()]
    if re.fullmatch(r'[A-Za-z0-9_\-]+', s) and os.path.exists(set_file(s)):
        out = []
        for l in open(set_file(s), encoding='utf-8'):
            p = l.split()
            if not p or l.startswith('#'): continue
            out.append((p[0], p[2] if len(p) > 2 and p[2] in ('A', 'B') else None))
        return out
    out = []
    for x in s.split(','):
        m, _, sd = x.partition(':')
        if m: out.append((m, sd if sd in ('A', 'B') else None))
    return out


def maps_of(s):
    return [m for m, _ in entries_of(s)]


def n_games(ents):
    return sum(1 if sd else 2 for _, sd in ents)


def map_types():
    mt = {}
    for l in open(os.path.join(HERE, 'maptype.txt'), encoding='utf-8'):
        p = l.split()
        if len(p) == 2: mt[p[0]] = p[1]
    return mt


def map_tags():
    """maptags.txt lines "map size terrain [tags]" -> {map: {'size:S', 'terrain:open', 'cat', ...}}"""
    tags = {}
    for l in open(TAGFILE, encoding='utf-8'):
        p = l.split('#')[0].split()
        if len(p) >= 3: tags[p[0]] = set(['size:' + p[1], 'terrain:' + p[2]] + p[3:])
    return tags


def tag_quotas(tags, n):
    """maps per class in a draw of n: the class's share of the whole pool (largest remainder within size and within
    terrain, rounding for the tags), lifted to FLOOR; returns (quota, pool count) per class"""
    total = len(tags); count = {}
    for cs in tags.values():
        for c in cs: count[c] = count.get(c, 0) + 1
    q = {}
    for g in sorted(set(c.split(':')[0] for c in count if ':' in c)):
        cl = sorted(c for c in count if c.startswith(g + ':'))
        exact = dict((c, n * count[c] / total) for c in cl)
        got = dict((c, int(exact[c])) for c in cl)
        for c in sorted(cl, key=lambda c: exact[c] - got[c], reverse=True)[:n - sum(got.values())]:
            got[c] += 1
        while True:     # a class under the floor takes a map from the class furthest over its share
            low = [c for c in cl if got[c] < min(FLOOR, count[c])]
            if not low: break
            give = max((c for c in cl if got[c] > FLOOR), key=lambda c: got[c] - exact[c])
            got[low[0]] += 1; got[give] -= 1
        q.update(got)
    for c in count:
        if ':' not in c:
            q[c] = min(count[c], max(FLOOR, int(n * count[c] / total + 0.5)))
    return q, count


def check_set_name(name):
    if name in SETS or not re.fullmatch(r'[A-Za-z0-9_\-]+', name):
        raise SystemExit('a set name is letters, digits, _ or -, and not one of ' + ' '.join(SETS))
    if os.path.exists(set_file(name)):
        raise SystemExit('sets/%s.txt already exists. Every version of a round must run on the same maps, '
                         'so a new draw needs a new name (or delete the old file first).' % name)


def write_set(name, header, ents, mt, tags=None):
    os.makedirs(SETDIR, exist_ok=True)
    with open(set_file(name), 'w', encoding='utf-8') as f:
        for h in header: f.write('# ' + h + '\n')
        for m, sd in ents:
            extra = ''
            if tags and m in tags:
                extra = ' ' + ' '.join(sorted(c.split(':')[1] if c.startswith('size:') else c for c in tags[m] if not c.startswith('terrain:')))
            f.write('%s %s%s%s\n' % (m, mt.get(m, '?'), ' ' + sd if sd else (' AB' if extra else ''), extra))
    one = all(sd for _, sd in ents)
    print('sets/%s.txt: %d maps = %d games (%s)' % (name, len(ents), n_games(ents), 'one side each' if one else 'both sides' if not any(sd for _, sd in ents) else 'mixed'))
    for t in TYPES + ('?',):
        ms = ['%s%s' % (m, ':' + sd if sd else '') for m, sd in ents if mt.get(m, '?') == t]
        if ms: print('  %-5s %s' % (t, ' '.join(ms)))
    print('use it as the SET of batch / queue:  python arena.py batch OURS THEIRS NAME %s' % name)


def sides_for(maps, rng):
    """half A and half B (one extra at random when odd), in random order"""
    s = ['A', 'B'] * (len(maps) // 2) + ([rng.choice('AB')] if len(maps) % 2 else [])
    rng.shuffle(s)
    return list(zip(maps, s))


def draw(name, size, seed=None, leave_out='', both=False):
    check_set_name(name)
    mt = map_types()
    out = set()
    for x in [x for x in leave_out.split(',') if x]:
        ms = maps_of(x)
        if len(ms) == 1 and ms[0] == x and x not in mt:
            print('WARNING: --not %s is neither a set nor a known map' % x)
        out.update(ms)
    if seed is None:
        seed = int(time.time() * 1000) % 1000000
    rng = random.Random(seed)
    cmd = 'draw %s %s --seed %d' % (name, size, seed) + (' --not %s' % leave_out if leave_out else '') + (' --both' if both else '')
    head = [time.strftime('%Y-%m-%d %H:%M') + '   ' + cmd]
    tags = None
    if size == 'small':
        tags = map_tags()
        missing = sorted(set(mt) - set(tags))
        if missing: raise SystemExit('maptags.txt has no line for: ' + ' '.join(missing))
        q, count = tag_quotas(tags, SMALL_N)
        pool = sorted(m for m in tags if m not in out)
        for c in q:
            have = sum(1 for m in pool if c in tags[m])
            if have < q[c]: raise SystemExit('only %d %s maps left after --not, the quota is %d' % (have, c, q[c]))
        for tries in range(1, 5000001):
            pick = rng.sample(pool, SMALL_N)
            cnt = {}
            for m in pick:
                for c in tags[m]: cnt[c] = cnt.get(c, 0) + 1
            if all(cnt.get(c, 0) == q[c] for c in q): break
        else:
            raise SystemExit('no draw met the quotas in 5,000,000 tries: loosen --not')
        picked = sorted(pick, key=lambda m: (TYPES.index(mt[m]) if mt.get(m) in TYPES else 9, m.lower()))
        nm = lambda c: c.split(':')[1] if ':' in c else c
        head.append('quotas (pool share of %d maps -> maps of %d, at least %d): ' % (len(tags), SMALL_N, FLOOR)
                    + ', '.join('%s %d (%.1f)' % (nm(c), q[c], SMALL_N * count[c] / len(tags)) for c in sorted(q)))
        head.append('%d maps left after --not; draw %d of the uniform random draws met every quota' % (len(pool), tries))
    else:
        if size in ('big', 'all'):
            want = {t: 10 ** 6 for t in TYPES}
        elif size.isdigit():
            want = {t: int(size) for t in TYPES}
        else:
            want = {}
            for part in size.split(','):
                t, _, n = part.partition(':')
                if t not in TYPES or not n.isdigit():
                    raise SystemExit('SIZE is small, big, all, a number, or counts like open:4,wall:4,dig:4')
                want[t] = int(n)
        picked, counts = [], []
        for t in TYPES:
            if not want.get(t): continue
            pool = sorted(m for m, tt in mt.items() if tt == t and m not in out)
            k = min(want[t], len(pool))
            if k < want[t] and want[t] < 10 ** 6:
                print('WARNING: only %d %s maps left after --not, taking all of them' % (len(pool), t))
            picked += sorted(rng.sample(pool, k))
            counts.append('%s %d of %d' % (t, k, len(pool)))
        head.append(', '.join(counts) + ' (maps left after --not)')
    ents = [(m, None) for m in picked] if both else sides_for(picked, rng)
    write_set(name, head, ents, mt, tags)


def save(name, maps):
    check_set_name(name)
    mt = map_types()
    ents = entries_of(maps if ',' in maps or ':' in maps else maps + ',')
    for m, _ in ents:
        if m not in mt: raise SystemExit('%s is not in maptype.txt: typo? (every map we have is listed there)' % m)
    write_set(name, [time.strftime('%Y-%m-%d %H:%M') + '   save (hand-picked)'], ents, mt)


def list_sets():
    fs = sorted(glob.glob(os.path.join(SETDIR, '*.txt')))
    if not fs: print('no saved sets yet (draw / save make them)')
    for f in fs:
        lines = open(f, encoding='utf-8').read().splitlines()
        head = [l[2:] for l in lines if l.startswith('#')]
        n = sum(1 for l in lines if l.strip() and not l.startswith('#'))
        print('%-16s %2d maps   %s' % (os.path.basename(f)[:-4], n, head[0] if head else ''))


VM_FAIL = ('Error occurred during initialization of VM', 'Could not reserve enough space', 'insufficient memory',
           'Native memory allocation', 'OutOfMemoryError')


def did_not_run(line, outdir):
    """True when the game has no winner because its JVM failed to start or ran out of memory."""
    p = line.split()
    if len(p) < 4 or p[3] != '?':
        return False
    log = os.path.join(outdir, '%s-vs-%s-on-%s.log' % (p[0], p[1], p[2]))
    try:
        txt = open(log, encoding='utf-8', errors='replace').read()
    except OSError:
        return True
    return any(s in txt for s in VM_FAIL)


def batch(ours, theirs, name, s, jobs=None):
    if not jobs:
        gb = batch_gb(ours, theirs)
        cap = batch_cap(ours, theirs)
        jobs = default_jobs(gb, cap)
        print('%s: %d parallel games (%.1f GB per game and at most %d at once for %s vs %s, keeping %.1f GB and %d cores for the PC)'
              % (name, jobs, gb, cap, ours, theirs, RESERVE_GB, FREE_CORES), flush=True)
    outdir = os.path.join(HERE, 'out', name)
    os.makedirs(outdir, exist_ok=True)
    res = os.path.join(outdir, 'results.txt')
    ents = entries_of(s)
    ms = [m for m, _ in ents]
    mt = map_types()
    with open(os.path.join(outdir, 'maps.txt'), 'w', encoding='utf-8') as f:
        kind = 'built-in set' if s in SETS else ('saved set sets/%s.txt' % s if s != ','.join(ms) and os.path.exists(set_file(s)) else 'map list')
        f.write('# %s   %s vs %s   SET %s (%s), %d maps, %d games\n' % (time.strftime('%Y-%m-%d %H:%M'), ours, theirs, s, kind, len(ms), n_games(ents)))
        if kind.startswith('saved'):
            for l in open(set_file(s), encoding='utf-8'):
                if l.startswith('#'): f.write('# set: ' + l[1:].strip() + '\n')
        for m, sd in ents: f.write('%s %s%s\n' % (m, mt.get(m, '?'), ' ' + sd if sd else ''))
    todo = []
    for m, sd in ents:
        if sd != 'B': todo.append((ours, theirs, m))     # side A: ours is team A
        if sd != 'A': todo.append((theirs, ours, m))
    t0 = time.time(); n = len(todo); j = jobs; tries = 0
    with open(res, 'w', encoding='utf-8') as f:
        while todo:
            retry = []
            with concurrent.futures.ThreadPoolExecutor(j) as ex:
                futs = {ex.submit(match, a, b, m, outdir): (a, b, m) for a, b, m in todo}
                for fu in concurrent.futures.as_completed(futs):
                    line = fu.result()
                    if did_not_run(line, outdir) and tries < 3:
                        retry.append(futs[fu]); continue
                    f.write(line + '\n'); f.flush(); print(line, flush=True)
            if retry:
                tries += 1; j = max(1, j // 2)
                print('%d games could not start a JVM (not enough free memory); retrying them with %d parallel games' % (len(retry), j), flush=True)
            todo = retry
        f.write('done\n')
    print('%s: %d games in %.1f min with %d jobs' % (name, n, (time.time() - t0) / 60, jobs))
    summary(name, ours)


def summary(name, ours):
    mt = map_types()
    W, N = {}, {}; bad = 0
    for l in open(os.path.join(HERE, 'out', name, 'results.txt'), encoding='utf-8'):
        p = l.split()
        if len(p) < 5: continue
        side = 'A' if p[0] == ours else 'B'
        t = mt.get(p[2], '?'); N[t] = N.get(t, 0) + 1; W[t] = W.get(t, 0) + (p[3] == side); bad += p[3] == '?'
    print('  '.join('%s %d/%d' % (t, W.get(t, 0), N[t]) for t in ('open', 'wall', 'dig', '?') if t in N)
          + '   total %d/%d' % (sum(W.values()), sum(N.values())))
    if bad:
        print('WARNING: %d games have no winner (?): look at their .log files before trusting this total' % bad)


def read_results(name, ours):
    res = {}
    for l in open(os.path.join(HERE, 'out', name, 'results.txt'), encoding='utf-8'):
        p = l.split()
        if len(p) < 5: continue
        if ours not in (p[0], p[1]):
            raise SystemExit('%s is not one of the teams in out/%s/results.txt (line: %s)' % (ours, name, l.strip()))
        side = 'A' if p[0] == ours else 'B'
        res[(p[2], side)] = (p[3], p[4], 'pts' if 'points' in l else 'kill')
    return res


def sign_p(gains, losses):
    """two-sided sign test: chance of a split at least this uneven if every flip were a coin toss"""
    n, k = gains + losses, min(gains, losses)
    if n == 0: return 1.0
    return min(1.0, 2 * sum(math.comb(n, i) for i in range(k + 1)) / 2 ** n)


def compare(new, ours_new, old, ours_old, leave_out=''):
    mt = map_types()
    N, O = read_results(new, ours_new), read_results(old, ours_old)
    only = sorted(set(N) ^ set(O))
    if only:
        print('WARNING: %d games are in only one batch (not the same maps), left out: %s%s' % (
            len(only), ' '.join('%s:%s' % k for k in only[:10]), ' ...' if len(only) > 10 else ''))
    keys = sorted(k for k in N if k in O)
    bad = [k for k in keys if '?' in (N[k][0], O[k][0])]
    if bad:
        print('WARNING: %d games have no winner (?), left out: %s' % (len(bad), ' '.join('%s:%s' % k for k in bad)))
    keys = [k for k in keys if k not in bad]
    verdict(new, old, N, O, keys, mt)
    out = set()
    for x in [x for x in leave_out.split(',') if x]: out.update(maps_of(x))
    if out:
        ks = [k for k in keys if k[0] not in out]
        print('\n== without %s (%d games left)' % (leave_out, len(ks)))
        verdict(new, old, N, O, ks, mt)


def verdict(new, old, N, O, keys, mt):
    won = lambda R, k: R[k][0] == k[1]
    gains = [k for k in keys if won(N, k) and not won(O, k)]
    losses = [k for k in keys if won(O, k) and not won(N, k)]
    same = sum(1 for k in keys if N[k][:2] == O[k][:2])
    for t in TYPES + ('?',):
        ks = [k for k in keys if mt.get(k[0], '?') == t]
        if ks:
            print('  %-5s %s %d/%d   %s %d/%d' % (t, new, sum(won(N, k) for k in ks), len(ks), old, sum(won(O, k) for k in ks), len(ks)))
    print('total  %s %d/%d   %s %d/%d   (same winner and round in %d of %d games)' % (
        new, sum(won(N, k) for k in keys), len(keys), old, sum(won(O, k) for k in keys), len(keys), same, len(keys)))
    for tag, ks in (('GAIN', gains), ('LOSS', losses)):
        for k in ks:
            print('  %s %-26s %s  %s: r%s %s   %s: r%s %s' % (tag, k[0], k[1], new, N[k][1], N[k][2], old, O[k][1], O[k][2]))
    g, l = len(gains), len(losses); f = g + l
    p = sign_p(g, l)
    need = next((d for d in range(f % 2, f + 1, 2) if sign_p((f + d) // 2, (f - d) // 2) < 0.05), None)
    print('flips %d: +%d -%d, net %+d, sign test p = %.2f' % (f, g, l, g - l, p))
    if f == 0:
        print('verdict: no game changed winner')
    elif p < 0.05:
        print('verdict: REAL. net %+d is more than noise' % (g - l))
    elif p < 0.2:
        print('verdict: UNCLEAR. With %d flips the net has to reach %s. Draw a fresh set and run both versions on it '
              '(the same maps again give the same games).' % (f, '+-%d' % need if need is not None else 'more than the flips allow'))
    else:
        print('verdict: NOISE. With %d flips the net has to reach %s to count.' % (f, '+-%d' % need if need is not None else 'more than the flips allow'))


def queue(jobs=None):
    qf, df = os.path.join(HERE, 'queue.txt'), os.path.join(HERE, 'queue_done.txt')
    while True:
        done = set(l.strip() for l in open(df, encoding='utf-8')) if os.path.exists(df) else set()
        todo = [l.strip() for l in open(qf, encoding='utf-8') if l.strip() and not l.startswith('#') and l.strip() not in done] if os.path.exists(qf) else []
        if not todo:
            print('queue empty'); return
        line = todo[0]; p = line.split()
        print('== ' + line, flush=True)
        batch(p[0], p[1], p[2], p[3], jobs)
        with open(df, 'a', encoding='utf-8') as f: f.write(line + '\n')


def main():
    a = sys.argv[1:]
    if not a: print(__doc__); return
    jobs = None                      # None = count free memory at the start of each batch
    if '-j' in a:
        i = a.index('-j'); jobs = int(a[i + 1]); a = a[:i] + a[i + 2:]
    seed, leave_out = None, ''
    if '--seed' in a:
        i = a.index('--seed'); seed = int(a[i + 1]); a = a[:i] + a[i + 2:]
    if '--not' in a:
        i = a.index('--not'); leave_out = a[i + 1]; a = a[:i] + a[i + 2:]
    both = '--both' in a
    a = [x for x in a if x != '--both']
    if not a: print(__doc__); return
    c = a[0]
    if c == 'check':
        for exe in ('java', 'javac'):
            path = shutil.which(exe)
            v = subprocess.run([exe, '-version'], capture_output=True, text=True) if path else None
            lines = [l for l in (v.stdout + v.stderr).splitlines() if l.strip() and not l.startswith('Picked up')] if v else []
            print(exe, path, lines[0] if lines else 'NOT FOUND')
        total, avail, commit = mem_info()
        print('cores', os.cpu_count(), 'memory %.1f GB total, %.1f GB free' % (total, avail)
              + (', %.1f GB commit left' % commit if commit is not None else ''),
              '-> default jobs now', ', '.join('%d for %s (%.1f GB per game, at most %d)'
              % (default_jobs(batch_gb(p), batch_cap(p)), p, batch_gb(p), batch_cap(p))
              for p in sorted(set(GB_BY_PKG) | set(JOBS_BY_PKG)) + ['other opponents']),
              '(keeping %.1f GB and %d cores for the PC, recounted at each batch)' % (RESERVE_GB, FREE_CORES))
        print('engine', ENGINE, 'found' if os.path.exists(ENGINE) else 'MISSING')
        print('fast engine', ('ON (fasteng/ ahead of the jar%s, no re-verify%s, websocket off)'
              % (', sense patch' if SENSE else ', NO sense patch', ', -Xms' + XMS if XMS else '')) if FAST else
              ('OFF (ARENA_STOCK=1, websocket off)' if STOCK else 'OFF (fasteng/ missing, websocket off)'),
              '| priority', 'below normal' if PRIO else 'normal', '| extra JVM flags', ' '.join(JVM_EXTRA) or 'none')
        print('custom maps', len(glob.glob(os.path.join(HERE, 'maps', '*.map26'))))
    elif c == 'build': sys.exit(0 if build(a[1:]) else 1)
    elif c == 'match': print(match(a[1], a[2], a[3], a[4] if len(a) > 4 else os.path.join(HERE, 'out', 'single')))
    elif c == 'batch': batch(a[1], a[2], a[3], a[4], jobs)
    elif c == 'summary': summary(a[1], a[2])
    elif c == 'queue': queue(jobs)
    elif c == 'draw': draw(a[1], a[2], seed, leave_out, both)
    elif c == 'save': save(a[1], a[2])
    elif c == 'sets': list_sets()
    elif c == 'compare': compare(a[1], a[2], a[3], a[4], leave_out)
    else: print(__doc__)


if __name__ == '__main__':
    main()
