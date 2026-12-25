"""Local numbers. (1) At each grab: grabber-side and victim-side free rats within 2 cells of the
victim. (2) At each throw: units of the victim's side standing exactly 2 tiles from the thrower on
one of the 8 lines with the first tile free (= available 42-damage targets), and whether the thrower
used one. (3) Clustering: for every free rat at the start of its own turn with an enemy rat within
r^2<=20, the number of own-side units within 1 and 2 cells.
"""
import collections
from common import *

ctxs = load_ctx()
N = len(ctxs)
T = Tab(N)
for c in ctxs:
    tl = c.tl
    g = c.g
    for e in tl.grabs:
        s = c.side[e['src']]
        if c.side[e['tgt']] == s or tl.info[e['tgt']][1] != BABY or e['turn'] is None:
            continue
        o = 'L' if s == 'C' else 'C'
        w = e['turn'].pre_world
        vx, vy = e['tgt_snap'][SX], e['tgt_snap'][SY]
        na = sum(1 for rid, sn in w.items() if c.side.get(rid) == s and tl.info[rid][1] == BABY and sn[SSTAT] == 'free' and cheb(vx, vy, sn[SX], sn[SY]) <= 2)
        nv = sum(1 for rid, sn in w.items() if c.side.get(rid) == o and tl.info[rid][1] == BABY and sn[SSTAT] == 'free' and rid != e['tgt'] and cheb(vx, vy, sn[SX], sn[SY]) <= 2)
        T.add('grabs', s)
        T.add('grab: grabber-side rats within 2 of victim (incl. grabber)', s, na)
        T.add('grab: victim-side other rats within 2 of victim', s, nv)
        T.add('grab: victim alone (no mate within 2)', s, 1 if nv == 0 else 0)
        T.add('grab: grabber side outnumbers locally', s, 1 if na > nv + 1 else 0)
        T.add('grab: grabber side outnumbered locally', s, 1 if na < nv + 1 else 0)
    for tu in tl.turns:
        if tu.type != BABY or tu.pre[SSTAT] != 'free':
            continue
        s = c.side[tu.id]
        if s == 'N':
            continue
        o = 'L' if s == 'C' else 'C'
        w = tu.pre_world
        x, y = tu.pre[SX], tu.pre[SY]
        near_enemy = False
        n1 = n2 = 0
        for rid, sn in w.items():
            if rid == tu.id or sn[SSTAT] != 'free':
                continue
            typ = tl.info[rid][1]
            sd = c.side.get(rid)
            if sd == o and typ == BABY and dist2(x, y, sn[SX], sn[SY]) <= 20:
                near_enemy = True
            if sd == s and typ in (BABY, KING):
                d = cheb(x, y, sn[SX], sn[SY])
                if typ == KING:
                    d = max(0, d - 1)
                if d <= 1:
                    n1 += 1
                if d <= 2:
                    n2 += 1
        if near_enemy:
            T.add('contact turns', s)
            T.add('own units within 1', s, n1)
            T.add('own units within 2', s, n2)
            T.add('has an own unit exactly on a line 2 away', s, 0)
print(T.row('grabs'))
for k in ('grab: grabber-side rats within 2 of victim (incl. grabber)', 'grab: victim-side other rats within 2 of victim'):
    print('%-60s C %5.2f  L %5.2f' % (k, T.get(k, 'C') / T.get('grabs', 'C'), T.get(k, 'L') / T.get('grabs', 'L')))
for k in ('grab: victim alone (no mate within 2)', 'grab: grabber side outnumbers locally', 'grab: grabber side outnumbered locally'):
    print(T.share(k, 'grabs'))
print(T.row('contact turns'))
for k in ('own units within 1', 'own units within 2'):
    print('%-60s C %5.2f  L %5.2f' % (k + ' (mean per contact turn)', T.get(k, 'C') / T.get('contact turns', 'C'), T.get(k, 'L') / T.get('contact turns', 'L')))
