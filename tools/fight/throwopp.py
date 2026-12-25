"""Throw opportunities. At the start of the turn in which a carrier throws (and, separately, at its
first turn with the action ready), is there a 42-damage shot: a direction whose first tile is free
and whose second tile holds a unit of the captive's side (rat or king body) or a wall?
From the standing cell, or after one step to a free neighbour cell. Did the thrower take such a shot?
Also: was that target inside the carrier's own vision cone at turn start (our code scores only what
it senses)?
"""
import collections
from common import *

ctxs = load_ctx()
N = len(ctxs)
T = Tab(N)

def occupancy(c, w, tl):
    occ = {}
    for rid, sn in w.items():
        if sn[SSTAT] != 'free':
            continue
        typ = tl.info[rid][1]
        if typ == KING:
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    occ[(sn[SX] + dx, sn[SY] + dy)] = rid
        elif typ == CAT:
            for dx in (0, 1):
                for dy in (0, 1):
                    occ[(sn[SX] + dx, sn[SY] + dy)] = rid
        else:
            occ[(sn[SX], sn[SY])] = rid
    return occ

for c in ctxs:
    tl = c.tl
    g = c.g
    for e in tl.throws:
        s = c.side[e['src']]
        if c.side[e['tgt']] == s:
            continue
        tu = e['turn']
        if tu is None:
            continue
        o = 'L' if s == 'C' else 'C'
        w = tu.pre_world
        occ = occupancy(c, w, tl)
        px, py, pdir = tu.pre[SX], tu.pre[SY], tu.pre[SDIR]
        def shots(x, y):
            out = []
            for d in range(1, 9):
                dx, dy = DIRV[d]
                x1, y1 = x + dx, y + dy
                if not (0 <= x1 < g.W and 0 <= y1 < g.H) or g.wall(x1, y1) or (x1, y1) in occ:
                    continue
                x2, y2 = x1 + dx, y1 + dy
                if not (0 <= x2 < g.W and 0 <= y2 < g.H):
                    continue
                hid = occ.get((x2, y2))
                if hid is not None and hid != tu.id and c.side.get(hid) == o and tl.info[hid][1] in (BABY, KING):
                    out.append((d, hid, (x2, y2)))
            return out
        here = shots(px, py)
        step = []
        for d in range(1, 9):
            dx, dy = DIRV[d]
            nx, ny = px + dx, py + dy
            if not (0 <= nx < g.W and 0 <= ny < g.H) or g.wall(nx, ny) or (nx, ny) in occ:
                continue
            step += shots(nx, ny)
        T.add('throws', s)
        took = any(im['kind'] == 'hit' and im['amt'] == 42 and im.get('hit_id') is not None and c.side.get(im['hit_id']) == o for im in e['impacts'][:1])
        if here:
            T.add('42-shot available from the standing cell', s)
            if took:
                T.add('... and a 42 hit on the enemy side was made', s)
            # was any such target in the carrier's own cone at turn start?
            if any(can_see(px, py, pdir, x2, y2) for (d, hid, (x2, y2)) in here):
                T.add('... target inside own cone at turn start', s)
        elif step:
            T.add('42-shot only after one step', s)
            if took:
                T.add('... (step) and a 42 hit was made', s)
        else:
            T.add('no 42-shot within one step', s)
            if took:
                T.add('... (none) but a 42 hit was made anyway', s)
print(T.row('throws'))
for k in ('42-shot available from the standing cell', '42-shot only after one step', 'no 42-shot within one step'):
    print(T.share(k, 'throws'))
print(T.share('... and a 42 hit on the enemy side was made', '42-shot available from the standing cell'))
print(T.share('... target inside own cone at turn start', '42-shot available from the standing cell'))
print(T.share('... (step) and a 42 hit was made', '42-shot only after one step'))
print(T.share('... (none) but a 42 hit was made anyway', 'no 42-shot within one step'))
