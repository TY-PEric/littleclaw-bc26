"""Reaction to being bitten: at the victim's next own turn (if free), does it end the turn with the
biter inside its cone, does it bite/grab the biter back, does it move away? Split by whether the
biter was inside the victim's cone when it bit.
"""
import collections
from common import *
ctxs = load_ctx()
N = len(ctxs)
T = Tab(N)
for c in ctxs:
    tl = c.tl
    for b in tl.bites:
        if tl.info[b['tgt']][1] != BABY or tl.info[b['src']][1] != BABY or b['tgt_snap'] is None:
            continue
        v = b['tgt']
        s = c.side[v]
        vs = b['tgt_snap']
        if vs[SSTAT] != 'free':
            continue
        bx, by = b['src_post'][0], b['src_post'][1]
        seen = can_see(vs[SX], vs[SY], vs[SDIR], bx, by)
        nxt = [tu for tu in tl.turns_of.get(v, []) if tu.t0 > b['t']]
        if not nxt:
            T.add(('seen' if seen else 'unseen') + ' bites: victim never acted again', s)
            T.add(('seen' if seen else 'unseen') + ' bites', s)
            continue
        tu = nxt[0]
        key = 'seen' if seen else 'unseen'
        T.add(key + ' bites', s)
        if tu.pre[SSTAT] != 'free':
            T.add(key + ' bites: victim grabbed before its turn', s)
            continue
        # biter position at victim's turn start
        bs = tu.pre_world.get(b['src'])
        if bs is None or bs[SSTAT] != 'free':
            T.add(key + ' bites: biter gone', s)
            continue
        T.add(key + ' n', s)
        if can_see(tu.post[SX], tu.post[SY], tu.post[SDIR], bs[SX], bs[SY]):
            T.add(key + ': biter in cone at end of victim turn', s)
        acts = [a for a in tu.acts if a[0] in ('BITE', 'NAP') and a[1] == b['src']]
        if any(a[0] == 'NAP' for a in acts):
            T.add(key + ': grabbed the biter', s)
        elif any(a[0] == 'BITE' for a in acts):
            T.add(key + ': bit the biter back', s)
        d0 = cheb(tu.pre[SX], tu.pre[SY], bs[SX], bs[SY]); d1 = cheb(tu.post[SX], tu.post[SY], bs[SX], bs[SY])
        if d1 > d0:
            T.add(key + ': moved away from the biter', s)
for key in ('seen', 'unseen'):
    print(T.row(key + ' bites'))
    for k in (' bites: victim grabbed before its turn', ' bites: biter gone', ' bites: victim never acted again'):
        print(T.share(key + k, key + ' bites'))
    for k in (': biter in cone at end of victim turn', ': grabbed the biter', ': bit the biter back', ': moved away from the biter'):
        print(T.share(key + k, key + ' n'))
