"""Situation -> action table for both sides (rat's own turn, hands free, action ready)."""
import collections, sys
from common import *

cs = load_ctx()
n = len(cs)
sit = {'C': collections.Counter(), 'L': collections.Counter()}
act = {'C': collections.defaultdict(collections.Counter), 'L': collections.defaultdict(collections.Counter)}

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
        pre, post = tu.pre, tu.post
        if pre[SSTAT] != 'free' or pre[SCARRYING] is not None or pre[SACD] >= 20:
            continue
        me = (pre[SX], pre[SY])
        pw = tu.pre_world
        en = []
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
                if c.side[rid] not in (S, 'N'):
                    d = cheb(s[SX], s[SY], me[0], me[1])
                    if d <= 4:
                        en.append((d, rid, s))
        if not en:
            continue
        en.sort(key=lambda e: (e[0], dist2(e[2][SX], e[2][SY], me[0], me[1])))
        dmin = en[0][0]
        myhp = tl.hp_before(tu.id, tu.t0)
        ehp = {rid: tl.hp_before(rid, tu.t0) for d, rid, s in en if d <= 2}
        standing = stepin = False
        for d, rid, s in en:
            if d == 1 and ((not can_see(s[SX], s[SY], s[SDIR], me[0], me[1])) or ehp[rid] < myhp):
                standing = True
        if not standing and pre[SMCD] < 20:
            for dd in range(1, 9):
                dx, dy = DIRV[dd]
                P = (me[0] + dx, me[1] + dy)
                if g.wall(P[0], P[1]) or P in dirt or P in occ:
                    continue
                for d, rid, s in en:
                    if d == 2 and cheb(s[SX], s[SY], P[0], P[1]) == 1 and ((not can_see(s[SX], s[SY], s[SDIR], P[0], P[1])) or ehp[rid] < myhp):
                        stepin = True
        near = [(d, rid, s) for d, rid, s in en if d == dmin]
        if standing:
            k = '1 adjacent, grab legal'
        elif stepin:
            k = '2 two away, step-in grab legal'
        elif dmin == 1:
            mx = max(ehp[rid] for d, rid, s in near)
            k = '3 adjacent, no grab: same hp' if mx == myhp else '4 adjacent, no grab: enemy stronger'
        elif dmin == 2:
            mx = max(ehp[rid] for d, rid, s in near)
            k = '5 two away, no grab: I am stronger or equal' if mx <= myhp else '6 two away, no grab: enemy stronger'
        else:
            k = '7 three or four away'
        sit[S][k] += 1
        grabbed = any(a[0] == 'NAP' and a[1] in pw and c.side.get(a[1]) not in (S, 'N') for a in tu.acts)
        bit = any(a[0] == 'BITE' and tl.info.get(a[1], (0, 0, 0))[1] == BABY for a in tu.acts)
        bitk = any(a[0] == 'BITE' and tl.info.get(a[1], (0, 0, 0))[1] == KING for a in tu.acts)
        trap = any(a[0] == 'PTRAP' for a in tu.acts)
        if post[SSTAT] != 'free':
            mv = 'x'
        else:
            # distance to nearest enemy after the move (enemy positions unchanged)
            d2 = min(cheb(s[SX], s[SY], post[SX], post[SY]) for d, rid, s in en)
            if (post[SX], post[SY]) == me:
                mv = 'stay'
            elif d2 < dmin:
                mv = 'closer'
            elif d2 > dmin:
                mv = 'away'
            else:
                mv = 'sidestep'
        a1 = 'grab' if grabbed else 'bite' if bit else 'bite king' if bitk else 'trap' if trap else 'no action'
        act[S][k][a1] += 1
        act[S][k]['mv:' + mv] += 1
        if a1 == 'bite':
            act[S][k]['bite+' + mv] += 1
        if a1 == 'no action':
            act[S][k]['idle+' + mv] += 1
        if a1 == 'trap':
            act[S][k]['trap+' + mv] += 1

keys = sorted(set(sit['C']) | set(sit['L']))
for k in keys:
    print('== %s : per game C %.1f  L %.1f' % (k, sit['C'][k] / n, sit['L'][k] / n))
    for S in ('C', 'L'):
        tot = sit[S][k]
        if not tot:
            continue
        a = act[S][k]
        main = ' '.join('%s %.0f%%' % (x, 100 * a[x] / tot) for x in ('grab', 'bite', 'bite king', 'trap', 'no action'))
        mv = ' '.join('%s %.0f%%' % (x[3:], 100 * a[x] / tot) for x in ('mv:closer', 'mv:stay', 'mv:sidestep', 'mv:away'))
        ex = ' '.join('%s %.0f%%' % (x, 100 * a[x] / tot) for x in ('bite+stay', 'bite+closer', 'bite+away', 'bite+sidestep', 'idle+closer', 'idle+stay', 'idle+away', 'idle+sidestep', 'trap+stay', 'trap+closer', 'trap+away') if a[x])
        print('   %s  %s | move: %s' % (S, main, mv))
        print('        ' + ex)
