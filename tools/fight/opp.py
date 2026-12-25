"""Grab opportunities at the start of each rat's own turn (engine legality), and whether they were taken.

standing: an enemy rat is adjacent and (it cannot see my cell or its hp < mine)
step-in : I can move one cell to P so that an enemy rat is adjacent to P and (it cannot see P or its hp < mine)
"""
import collections, sys
from common import *

cs = load_ctx(filt=sys.argv[1] if len(sys.argv) > 1 else None)
n = len(cs)
tab = Tab(n)
did = {'C': collections.Counter(), 'L': collections.Counter()}
didst = {'C': collections.Counter(), 'L': collections.Counter()}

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
        if pre[SSTAT] != 'free':
            continue
        tab.add('own turns (free)', S)
        if pre[SCARRYING] is not None:
            continue
        act_ready = pre[SACD] < 20
        mov_ready = pre[SMCD] < 20
        if not act_ready:
            continue
        pw = tu.pre_world
        me = (pre[SX], pre[SY])
        # enemies near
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
                if c.side[rid] != S and c.side[rid] != 'N' and cheb(s[SX], s[SY], me[0], me[1]) <= 2:
                    en.append((rid, s))
        if not en:
            continue
        tab.add('turns with an enemy rat within 2 (action ready, hands free)', S)
        myhp = tl.hp_before(tu.id, tu.t0)
        ehp = {rid: tl.hp_before(rid, tu.t0) for rid, s in en}
        st_b = st_h = sp_b = sp_h = False
        for rid, s in en:
            if cheb(s[SX], s[SY], me[0], me[1]) == 1:
                blind = not can_see(s[SX], s[SY], s[SDIR], me[0], me[1])
                if blind:
                    st_b = True
                if ehp[rid] < myhp:
                    st_h = True
        if mov_ready:
            for d in range(1, 9):
                dx, dy = DIRV[d]
                P = (me[0] + dx, me[1] + dy)
                if g.wall(P[0], P[1]) or P in dirt or P in occ:
                    continue
                for rid, s in en:
                    if cheb(s[SX], s[SY], P[0], P[1]) == 1 and cheb(s[SX], s[SY], me[0], me[1]) == 2:
                        blind = not can_see(s[SX], s[SY], s[SDIR], P[0], P[1])
                        if blind:
                            sp_b = True
                        if ehp[rid] < myhp:
                            sp_h = True
        standing = st_b or st_h
        stepin = sp_b or sp_h
        grabbed = any(a[0] == 'NAP' and a[1] in pw and c.side[a[1]] != S and pw[a[1]][SSTAT] == 'free' for a in tu.acts)
        bit = any(a[0] == 'BITE' for a in tu.acts)
        trap = any(a[0] == 'PTRAP' for a in tu.acts)
        moved = (tu.post[SX], tu.post[SY]) != me
        what = 'grab' if grabbed else 'bite' if bit else 'trap' if trap else 'move only' if moved else 'nothing'
        if standing:
            tab.add('standing grab opportunity', S)
            if st_h and not st_b:
                tab.add('standing opp: hp only', S)
            if st_b:
                tab.add('standing opp: blind', S)
            if grabbed:
                tab.add('standing opportunity taken', S)
            didst[S][what] += 1
        elif stepin:
            tab.add('step-in grab opportunity (no standing one)', S)
            if sp_h and not sp_b:
                tab.add('step-in opp: hp only', S)
                if grabbed:
                    tab.add('step-in hp-only opp taken', S)
            if sp_b:
                tab.add('step-in opp: blind cell', S)
                if grabbed:
                    tab.add('step-in blind opp taken', S)
            if grabbed:
                tab.add('step-in opportunity taken', S)
            did[S][what] += 1
        else:
            tab.add('enemy within 2 but no legal grab', S)
            if grabbed:
                tab.add('grab without opportunity (check)', S)

print('games', n)
for k in ('own turns (free)', 'turns with an enemy rat within 2 (action ready, hands free)', 'standing grab opportunity', 'standing opportunity taken',
          'step-in grab opportunity (no standing one)', 'step-in opportunity taken', 'enemy within 2 but no legal grab', 'grab without opportunity (check)'):
    print(tab.row(k))
print()
print(tab.share('standing opportunity taken', 'standing grab opportunity'))
print(tab.share('standing opp: blind', 'standing grab opportunity'))
print(tab.share('step-in opportunity taken', 'step-in grab opportunity (no standing one)'))
print(tab.share('step-in opp: hp only', 'step-in grab opportunity (no standing one)'))
print(tab.share('step-in hp-only opp taken', 'step-in opp: hp only'))
print(tab.share('step-in blind opp taken', 'step-in opp: blind cell'))
for s in ('C', 'L'):
    tot = sum(didst[s].values())
    print(s, 'with a standing opportunity the rat did:', ' '.join('%s %.0f%%' % (k, 100 * v / tot) for k, v in didst[s].most_common()))
    tot = sum(did[s].values())
    print(s, 'with a step-in opportunity the rat did :', ' '.join('%s %.0f%%' % (k, 100 * v / tot) for k, v in did[s].most_common()))
