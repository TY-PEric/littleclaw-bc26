import sys, collections
from lib import *
from turns import *
games = load_all('../d2')
tot = collections.Counter()
n = 0
for g in games:
    tl = build(g, keep_world=False)
    us = g.team_of('littleclaw'); n += 1
    side = lambda rid: 'L' if tl.info[rid][0] == us else 'C'
    for e in tl.grabs:
        if tl.info[e['src']][0] != tl.info[e['tgt']][0]:
            tot['grab_' + side(e['src'])] += 1
        else:
            tot['allygrab_' + side(e['src'])] += 1
        if e['swap']: tot['swap_' + side(e['src'])] += 1
    for e in tl.throws:
        tot['throw_' + side(e['src'])] += 1
        if tl.info[e['src']][0] == tl.info[e['tgt']][0]: tot['allythrow_' + side(e['src'])] += 1
    for e in tl.bites:
        typ = tl.info[e['tgt']][1]
        tot['bite%s_%s' % ({BABY:'rat', KING:'king', CAT:'cat'}[typ], side(e['src']))] += 1
    for e in tl.trapsets:
        tot['trap%s_%s' % (e['type'], side(e['src']))] += 1
    for e in tl.trigs:
        tot['trig_by_' + ('L' if e['team'] == us else 'C')] += 1
    for rid, (rnd, t, by) in tl.death.items():
        if tl.info[rid][1] == BABY:
            tot['dead_' + side(rid)] += 1
    for rid, inf in tl.info.items():
        if inf[1] == BABY and inf[2] > 0: tot['spawn_' + side(rid)] += 1
print('games', n)
for k in sorted(tot): print('%-18s %7.1f' % (k, tot[k] / n))
