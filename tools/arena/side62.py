#!/usr/bin/env python3
"""side62.py: what one side per map does to the noise line (2026-12-22, v23).
Input: results.txt files of different versions against the same opponent on all 62 maps, both sides (124 games each).
For every pair of versions:
  * both sides (124 games): flips, net, sign test p; how often a flipped map flipped on both sides the same way
  * one side per map (62 games): the side of each map drawn at random (half A, half B), N times; the flips, the net and the
    net a sign test needs (p < 0.05) for that many flips
Then the same over all pairs: the median flips of a 62-game one-side test and the net it needs, next to 24 and 124.
usage: python -I side62.py OPP RESULTS.txt [RESULTS.txt ...] [--n 20000] [--seed 1]
  OPP is the opponent's package name; every file's games are read as "ours" = the other team of each line.
"""
import sys, os, math, random, itertools

def sign_p(g, l):
    n, k = g + l, min(g, l)
    if n == 0: return 1.0
    return min(1.0, 2 * sum(math.comb(n, i) for i in range(k + 1)) / 2 ** n)

def need(f):
    """smallest |net| with p < 0.05 for f flips (same parity as f), None if f flips cannot reach it"""
    for d in range(f % 2, f + 1, 2):
        if sign_p((f + d) // 2, (f - d) // 2) < 0.05: return d
    return None

def read(path, opp):
    res = {}
    for l in open(path, encoding='utf-8', errors='replace'):
        p = l.split()
        if len(p) < 5 or opp not in (p[0], p[1]): continue
        side = 'B' if p[0] == opp else 'A'
        us = p[1] if p[0] == opp else p[0]
        res[(p[2], side)] = (p[3] == side) if p[3] in 'AB' else None
    return res

def main():
    a = sys.argv[1:]; n, seed = 20000, 1
    if '--n' in a: i = a.index('--n'); n = int(a[i + 1]); a = a[:i] + a[i + 2:]
    if '--seed' in a: i = a.index('--seed'); seed = int(a[i + 1]); a = a[:i] + a[i + 2:]
    opp, files = a[0], a[1:]
    R = [(os.path.basename(os.path.dirname(f)) or f, read(f, opp)) for f in files]
    R = [(nm, r) for nm, r in R if r]
    print('%d result files against %s' % (len(R), opp))
    for nm, r in R:
        maps = set(m for m, s in r)
        print('  %-40s %3d games, %2d maps, %3d wins' % (nm[:40], len(r), len(maps), sum(1 for v in r.values() if v)))
    rng = random.Random(seed)
    allF62, allNeed62, rows = [], [], []
    print('\npair                                         both sides 124        |  one side per map, 62 games (%d draws)' % n)
    print('%-44s %5s %5s %6s %5s | %6s %6s %6s %7s %6s' % ('', 'games', 'flips', 'net', 'pair%', 'flips', '5-95%', 'need', 'p<.05%', 'netSD'))
    for (n1, r1), (n2, r2) in itertools.combinations(R, 2):
        keys = sorted(k for k in r1 if k in r2 and r1[k] is not None and r2[k] is not None)
        maps = sorted(set(m for m, s in keys if (m, 'A') in r1 and (m, 'B') in r1 and (m, 'A') in r2 and (m, 'B') in r2
                          and None not in (r1[(m, 'A')], r1[(m, 'B')], r2[(m, 'A')], r2[(m, 'B')])))
        fl = lambda k: (1 if r1[k] and not r2[k] else -1 if r2[k] and not r1[k] else 0)
        F = sum(1 for k in keys if fl(k)); net = sum(fl(k) for k in keys)
        fm = [m for m in maps if fl((m, 'A')) or fl((m, 'B'))]
        both = sum(1 for m in fm if fl((m, 'A')) and fl((m, 'A')) == fl((m, 'B')))
        f62, nets, sig = [], [], 0
        for _ in range(n):
            sides = ['A', 'B'] * (len(maps) // 2) + ([rng.choice('AB')] if len(maps) % 2 else [])
            rng.shuffle(sides)
            v = [fl((m, s)) for m, s in zip(maps, sides)]
            f = sum(1 for x in v if x); d = sum(v)
            f62.append(f); nets.append(d)
            if sign_p((f + d) // 2, (f - d) // 2) < 0.05: sig += 1
        f62.sort()
        med = f62[len(f62) // 2]; lo = f62[int(0.05 * n)]; hi = f62[int(0.95 * n)]
        mn = sum(nets) / n; sd = (sum((x - mn) ** 2 for x in nets) / n) ** 0.5
        allF62 += f62
        print('%-44s %5d %5d %+6d %4.0f%% | %6d %3d-%-3d %5s %6.0f%% %6.1f' % ((n1[:21] + ' / ' + n2[:20]), len(keys), F, net,
              100.0 * both / max(1, len(fm)), med, lo, hi, '+-%s' % need(med), 100.0 * sig / n, sd))
        rows.append((len(maps), med))
    if allF62:
        allF62.sort(); med = allF62[len(allF62) // 2]
        print('\nall pairs: median flips in a 62-game one-side test %d (%.0f%% of games), net needed %s; '
              '5-95%% of flips %d-%d -> net needed %s .. %s' % (med, 100.0 * med / 62, '+-%s' % need(med),
              allF62[int(0.05 * len(allF62))], allF62[int(0.95 * len(allF62))],
              need(allF62[int(0.05 * len(allF62))]), need(allF62[int(0.95 * len(allF62))])))
    print('pair% = flipped maps whose two sides both flipped the same way (the sign test counts them as two independent flips)')
    print('need  = smallest |gains - losses| with sign test p < 0.05 for the median number of flips')
    print('p<.05% = share of the random one-side draws where this pair\'s difference already counts as real')

main()
