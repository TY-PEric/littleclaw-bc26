"""Bytecode use per own turn, in and out of contact."""
import collections, statistics
from common import *
cs = load_ctx()
n = len(cs)
tab = Tab(n)
bcs = {('C', 0): [], ('C', 1): [], ('L', 0): [], ('L', 1): []}
for c in cs:
    tl = c.tl
    for tu in tl.turns:
        if tu.type != BABY:
            continue
        S = c.side[tu.id]
        if S == 'N' or tu.pre[SSTAT] != 'free':
            continue
        me = (tu.pre[SX], tu.pre[SY])
        contact = 0
        for rid, s in tu.pre_world.items():
            if s[SSTAT] == 'free' and tl.info[rid][1] == BABY and c.side[rid] not in (S, 'N') and cheb(s[SX], s[SY], me[0], me[1]) <= 2:
                contact = 1
                break
        bcs[(S, contact)].append(tu.bc)
        tab.add('turns contact=%d' % contact, S)
        if tu.bc >= 17500:
            tab.add('turns at the bytecode limit contact=%d' % contact, S)
            acted = any(a[0] in ('BITE', 'NAP', 'THROW', 'PTRAP') for a in tu.acts)
            moved = (tu.post[SX], tu.post[SY]) != me
            if not acted and not moved and contact:
                tab.add('limit turns in contact with no move and no action', S)
            if not acted and contact:
                tab.add('limit turns in contact with no action', S)
for k in ('turns contact=0', 'turns contact=1', 'turns at the bytecode limit contact=0', 'turns at the bytecode limit contact=1',
          'limit turns in contact with no action', 'limit turns in contact with no move and no action'):
    print(tab.row(k))
print(tab.share('turns at the bytecode limit contact=1', 'turns contact=1'))
print(tab.share('turns at the bytecode limit contact=0', 'turns contact=0'))
for k, v in bcs.items():
    v = sorted(v)
    print(k, 'mean %.0f median %d p90 %d p99 %d max %d' % (statistics.mean(v), v[len(v)//2], v[int(.9*len(v))], v[int(.99*len(v))], v[-1]))
