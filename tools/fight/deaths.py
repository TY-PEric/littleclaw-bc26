import collections
from common import *
cs = load_ctx()
n = len(cs)
tab = Tab(n)
for c in cs:
    for rid, (cause, rnd, src) in c.death_cause.items():
        if c.typ(rid) == KING and c.tl.info[rid][2] == 0:
            tab.add('kingdeath_' + cause, c.side[rid])
            continue
        tab.add('death_' + cause, c.side[rid])
        tab.add('death_all', c.side[rid])
keys = sorted({k for k, s in tab.c})
for k in keys:
    print(tab.row(k))
