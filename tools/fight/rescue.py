"""Rescue opportunities: an enemy carrier holding one of our rats that we could legally grab this turn."""
import collections
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
for c in cs:
    tl = c.tl
    g = c.g
    dirt = {(x, y) for y, row in g.rows.items() for x, ch in enumerate(row) if ch == '%'}
    for tu in tl.turns:
        if tu.type != BABY:
            continue
        S = c.side[tu.id]
        if S == 'N':
            continue
        pre = tu.pre
        if pre[SSTAT] != 'free' or pre[SCARRYING] is not None or pre[SACD] >= 20:
            continue
        me = (pre[SX], pre[SY])
        pw = tu.pre_world
        car = []
        occ = set()
        for rid, s in pw.items():
            if s[SSTAT] != 'free':
                continue
            typ = tl.info[rid][1]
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
                if c.side[rid] not in (S, 'N') and s[SCARRYING] is not None and c.side.get(s[SCARRYING]) == S \
                        and cheb(s[SX], s[SY], me[0], me[1]) <= 2:
                    car.append((rid, s))
        if not car:
            continue
        tab.add('turns with an enemy carrier (holding our rat) within 2', S)
        myhp = tl.hp_before(tu.id, tu.t0)
        st = sp = False
        seen = False
        for rid, s in car:
            ehp = tl.hp_before(rid, tu.t0)
            d = cheb(s[SX], s[SY], me[0], me[1])
            if d == 1 and ((not can_see(s[SX], s[SY], s[SDIR], me[0], me[1])) or ehp < myhp):
                st = True
                seen = seen or can_see(me[0], me[1], pre[SDIR], s[SX], s[SY])
            elif d == 2 and pre[SMCD] < 20:
                for dd in range(1, 9):
                    dx, dy = DIRV[dd]
                    P = (me[0] + dx, me[1] + dy)
                    if g.wall(P[0], P[1]) or P in dirt or P in occ or cheb(s[SX], s[SY], P[0], P[1]) != 1:
                        continue
                    if (not can_see(s[SX], s[SY], s[SDIR], P[0], P[1])) or ehp < myhp:
                        sp = True
                        seen = seen or can_see(me[0], me[1], pre[SDIR], s[SX], s[SY])
        if not (st or sp):
            tab.add('... but no legal grab on the carrier', S)
            continue
        tab.add('rescue opportunity', S)
        tab.add('rescue opportunity: standing' if st else 'rescue opportunity: step-in', S)
        if seen:
            tab.add('rescue opportunity with the carrier in own cone', S)
        ids = {rid for rid, s in car}
        took = any(a[0] == 'NAP' and a[1] in ids for a in tu.acts)
        if took:
            tab.add('rescue done', S)
            tab.add('rescue done: standing' if st else 'rescue done: step-in', S)
            if seen:
                tab.add('rescue done (carrier was in own cone)', S)
        else:
            other = any(a[0] == 'NAP' for a in tu.acts)
            bit = any(a[0] == 'BITE' and a[1] in ids for a in tu.acts)
            tab.add('no rescue: ' + ('grabbed someone else' if other else 'bit the carrier' if bit else 'neither'), S)

print('games', n)
for k in ('turns with an enemy carrier (holding our rat) within 2', '... but no legal grab on the carrier', 'rescue opportunity',
          'rescue opportunity: standing', 'rescue opportunity: step-in', 'rescue opportunity with the carrier in own cone', 'rescue done',
          'rescue done: standing', 'rescue done: step-in'):
    print(tab.row(k))
print(tab.share('rescue done', 'rescue opportunity'))
print(tab.share('rescue done: standing', 'rescue opportunity: standing'))
print(tab.share('rescue done: step-in', 'rescue opportunity: step-in'))
print(tab.share('rescue opportunity with the carrier in own cone', 'rescue opportunity'))
print(tab.share('rescue done (carrier was in own cone)', 'rescue opportunity with the carrier in own cone'))
for k in sorted({k for k, s in tab.c if k.startswith('no rescue')}):
    print(tab.share(k, 'rescue opportunity'))
