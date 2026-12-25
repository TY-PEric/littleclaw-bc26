"""Check that the HP ledger explains the observed HP changes."""
import sys, collections
from lib import *
from turns import *

games = load_all('../d2')
st = collections.Counter()
ex = []
for g in games:
    tl = build(g, keep_world=False)
    for rid, (ts, hs) in tl.obs.items():
        typ = tl.info[rid][1]
        evs = sorted(tl.dmg.get(rid, []), key=lambda e: e[0])
        j = 0
        for i in range(1, len(ts)):
            lo, hi = ts[i-1], ts[i]
            grp = [e for e in evs if lo < e[0] <= hi]
            drop = hs[i-1] - hs[i]
            known = sum(e[1] for e in grp if e[2] != 'bite')
            nb = sum(1 for e in grp if e[2] == 'bite')
            key = {1: 'rat', 2: 'king', 3: 'cat'}[typ]
            if not grp and drop == 0:
                continue
            if nb == 0:
                if drop == known:
                    st[key + ' ok(no bite)'] += 1
                else:
                    st[key + ' MISMATCH(no bite)'] += 1
                    if len(ex) < 25 and key == 'rat':
                        ex.append((g.name, rid, lo, hi, hs[i-1], hs[i], [(e[0], e[1], e[2]) for e in grp]))
            else:
                rem = drop - known
                per = rem / nb
                if 10 <= per <= 16:
                    st[key + ' ok(bites)'] += 1
                else:
                    st[key + ' ODD(bites per=%.0f)' % per] += 1
                    if len(ex) < 25 and key == 'rat':
                        ex.append((g.name, rid, lo, hi, hs[i-1], hs[i], [(e[0], e[1], e[2]) for e in grp]))
for k in sorted(st):
    print('%-36s %d' % (k, st[k]))
for e in ex:
    print(e)
