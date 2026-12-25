"""Exposure at the end of each rat's own turn: can some enemy rat legally grab it before its next turn?

For rat X (free, on the ground) after its own turn, an enemy rat E (free, hands empty, action ready on its
next turn: acd < 20) threatens X if it is adjacent or can step (mcd < 20) to a free cell P next to X, and
E.hp > X.hp ("hp") or X cannot see the cell E grabs from ("blind").
Positions of other robots are taken at the start of X's turn (they do not move during X's turn)."""
import collections, sys
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
for c in cs:
    tl = c.tl
    g = c.g
    dirt = {(x, y) for y, row in g.rows.items() for x, ch in enumerate(row) if ch == '%'}
    # grabs by victim -> sorted list of t
    gt = collections.defaultdict(list)
    for ev in tl.grabs:
        if c.side[ev['src']] != c.side[ev['tgt']] and not ev['swap']:
            gt[ev['tgt']].append(ev['t'])
    for rid, tus in tl.turns_of.items():
        if tl.info[rid][1] != BABY or c.side[rid] == 'N':
            continue
        S = c.side[rid]
        for i, tu in enumerate(tus):
            post = tu.post
            if post[SSTAT] != 'free' or tu.pre[SSTAT] != 'free':
                continue
            me = (post[SX], post[SY])
            pw = tu.pre_world
            grabbed_ids = {a[1] for a in tu.acts if a[0] == 'NAP'}
            occ = set()
            en = []
            for r2, s in pw.items():
                if r2 == rid or s[SSTAT] != 'free' or r2 in grabbed_ids:
                    continue
                typ = tl.info[r2][1]
                if typ == KING:
                    for dx in (-1, 0, 1):
                        for dy in (-1, 0, 1):
                            occ.add((s[SX] + dx, s[SY] + dy))
                elif typ == CAT:
                    for dx in (0, 1):
                        for dy in (0, 1):
                            occ.add((s[SX] + dx, s[SY] + dy))
                else:
                    occ.add((s[SX], s[SY]))
                    if c.side[r2] not in (S, 'N') and cheb(s[SX], s[SY], me[0], me[1]) <= 2 and s[SCARRYING] is None and s[SACD] < 20:
                        en.append((r2, s))
            occ.add(me)
            if not en:
                continue
            myhp = post[SHP]
            carrying = post[SCARRYING] is not None
            thr_b = thr_h = False
            adjacent = False
            for r2, s in en:
                ehp = tl.hp_before(r2, tu.t1 + 1)
                d = cheb(s[SX], s[SY], me[0], me[1])
                cells = []
                if d == 1:
                    cells.append((s[SX], s[SY]))
                    adjacent = True
                if s[SMCD] < 20:
                    for dd in range(1, 9):
                        dx, dy = DIRV[dd]
                        P = (s[SX] + dx, s[SY] + dy)
                        if cheb(P[0], P[1], me[0], me[1]) != 1 or g.wall(P[0], P[1]) or P in dirt or P in occ:
                            continue
                        cells.append(P)
                if not cells:
                    continue
                if ehp > myhp:
                    thr_h = True
                if any(not can_see(me[0], me[1], post[SDIR], P[0], P[1]) for P in cells):
                    thr_b = True
            key = 'carrier' if carrying else 'free-handed'
            tab.add('end of turn with an enemy rat in reach (%s)' % key, S)
            cat = 'grab-proof' if not (thr_b or thr_h) else ('blind+hp' if (thr_b and thr_h) else ('blind only' if thr_b else 'hp only'))
            tab.add('%s: %s' % (key, cat), S)
            # was it grabbed before its next own turn?
            t_next = tus[i + 1].t0 if i + 1 < len(tus) else tl.T
            got = any(tu.t1 < t <= t_next for t in gt.get(rid, ()))
            if got:
                tab.add('%s: %s -> grabbed before next turn' % (key, cat), S)
                tab.add('%s: grabbed before next turn' % key, S)
            if adjacent:
                tab.add('%s: adjacent to an enemy at end of turn' % key, S)

print('games', n)
for key in ('free-handed', 'carrier'):
    base = 'end of turn with an enemy rat in reach (%s)' % key
    print(tab.row(base))
    print(tab.share('%s: adjacent to an enemy at end of turn' % key, base))
    for cat in ('grab-proof', 'hp only', 'blind only', 'blind+hp'):
        print(tab.share('%s: %s' % (key, cat), base))
    for cat in ('grab-proof', 'hp only', 'blind only', 'blind+hp'):
        print(tab.share('%s: %s -> grabbed before next turn' % (key, cat), '%s: %s' % (key, cat)))
    print(tab.share('%s: grabbed before next turn' % key, base))
    print()
