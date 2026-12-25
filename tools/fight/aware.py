"""Awareness: is the enemy we could grab inside our own 90-degree cone at the start of the turn?
Splits grab opportunities by 'target seen at turn start' and counts actions on targets that were out of view."""
import collections, sys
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
        pre, post = tu.pre, tu.post
        if pre[SSTAT] != 'free':
            continue
        tab.add('own turns', S)
        if pre[SDIR] != post[SDIR] and post[SSTAT] == 'free':
            tab.add('own turns with a turn', S)
        me = (pre[SX], pre[SY])
        moved = post[SSTAT] == 'free' and (post[SX], post[SY]) != me
        if moved:
            tab.add('own turns with a move', S)
            md = VDIR.get((post[SX] - me[0], post[SY] - me[1]))
            if md is not None:
                if post[SDIR] != md:
                    tab.add('moved and ended facing another way than the step', S)
                # forward (cost 10) or strafe (18)?
                trig = any(a[0] == 'TRIG' for a in tu.acts)
                cost = post[SMCD] - (30 if trig else max(0, pre[SMCD] - 10))
                if cost > 13:
                    tab.add('strafing moves', S)
        pw = tu.pre_world
        # enemy rats around
        adj = []
        two = []
        occ = set()
        for rid, s in pw.items():
            if s[SSTAT] != 'free':
                continue
            typ = tl.info[rid][1]
            rr = 1 if typ == KING else 0
            if typ == CAT:
                for dx in (0, 1):
                    for dy in (0, 1):
                        occ.add((s[SX] + dx, s[SY] + dy))
            else:
                for dx in range(-rr, rr + 1):
                    for dy in range(-rr, rr + 1):
                        occ.add((s[SX] + dx, s[SY] + dy))
            if typ == BABY and c.side[rid] not in (S, 'N'):
                d = cheb(s[SX], s[SY], me[0], me[1])
                if d == 1:
                    adj.append((rid, s))
                elif d == 2:
                    two.append((rid, s))
        if not adj and not two:
            continue
        for rid, s in adj:
            tab.add('adjacent enemy rats at turn start', S)
            if can_see(me[0], me[1], pre[SDIR], s[SX], s[SY]):
                tab.add('adjacent enemy inside own cone at turn start', S)
        for rid, s in two:
            tab.add('enemy rats 2 away at turn start', S)
            if can_see(me[0], me[1], pre[SDIR], s[SX], s[SY]):
                tab.add('enemy 2 away inside own cone at turn start', S)
        # actions on targets
        for a in tu.acts:
            if a[0] in ('BITE', 'NAP') and a[1] in pw and c.side.get(a[1]) not in (S, 'N') and tl.info[a[1]][1] == BABY and pw[a[1]][SSTAT] == 'free':
                s = pw[a[1]]
                seen = can_see(me[0], me[1], pre[SDIR], s[SX], s[SY])
                kind = 'grab' if a[0] == 'NAP' else 'bite'
                tab.add(kind + ' on enemy rat', S)
                if not seen:
                    tab.add(kind + ' on a rat that was OUT of own cone at turn start', S)
        if pre[SCARRYING] is not None or pre[SACD] >= 20:
            continue
        myhp = tl.hp_before(tu.id, tu.t0)
        grabbed_id = None
        for a in tu.acts:
            if a[0] == 'NAP' and a[1] in pw and c.side.get(a[1]) not in (S, 'N') and pw[a[1]][SSTAT] == 'free':
                grabbed_id = a[1]
        # standing opportunities split by seen/unseen
        seen_opp = unseen_opp = False
        for rid, s in adj:
            legal = (not can_see(s[SX], s[SY], s[SDIR], me[0], me[1])) or tl.hp_before(rid, tu.t0) < myhp
            if not legal:
                continue
            if can_see(me[0], me[1], pre[SDIR], s[SX], s[SY]):
                seen_opp = True
            else:
                unseen_opp = True
        if seen_opp:
            tab.add('standing opp, a legal target in own cone', S)
            if grabbed_id is not None:
                tab.add('standing opp (seen) taken', S)
        elif unseen_opp:
            tab.add('standing opp, legal targets all OUT of own cone', S)
            if grabbed_id is not None:
                tab.add('standing opp (unseen) taken', S)
        if seen_opp or unseen_opp or pre[SMCD] >= 20:
            continue
        seen_opp = unseen_opp = False
        for d in range(1, 9):
            dx, dy = DIRV[d]
            P = (me[0] + dx, me[1] + dy)
            if g.wall(P[0], P[1]) or P in dirt or P in occ:
                continue
            for rid, s in two:
                if cheb(s[SX], s[SY], P[0], P[1]) != 1:
                    continue
                legal = (not can_see(s[SX], s[SY], s[SDIR], P[0], P[1])) or tl.hp_before(rid, tu.t0) < myhp
                if not legal:
                    continue
                if can_see(me[0], me[1], pre[SDIR], s[SX], s[SY]):
                    seen_opp = True
                else:
                    unseen_opp = True
        if seen_opp:
            tab.add('step-in opp, a legal target in own cone', S)
            if grabbed_id is not None:
                tab.add('step-in opp (seen) taken', S)
        elif unseen_opp:
            tab.add('step-in opp, legal targets all OUT of own cone', S)
            if grabbed_id is not None:
                tab.add('step-in opp (unseen) taken', S)

print('games', n)
for k in ('own turns', 'own turns with a turn', 'own turns with a move', 'strafing moves', 'moved and ended facing another way than the step'):
    print(tab.row(k))
print(tab.share('own turns with a turn', 'own turns'))
print(tab.share('strafing moves', 'own turns with a move'))
print(tab.share('moved and ended facing another way than the step', 'own turns with a move'))
print()
print(tab.row('adjacent enemy rats at turn start'))
print(tab.share('adjacent enemy inside own cone at turn start', 'adjacent enemy rats at turn start'))
print(tab.row('enemy rats 2 away at turn start'))
print(tab.share('enemy 2 away inside own cone at turn start', 'enemy rats 2 away at turn start'))
print()
for k in ('grab', 'bite'):
    print(tab.row(k + ' on enemy rat'))
    print(tab.share(k + ' on a rat that was OUT of own cone at turn start', k + ' on enemy rat'))
print()
for k in ('standing opp, a legal target in own cone', 'standing opp (seen) taken', 'standing opp, legal targets all OUT of own cone', 'standing opp (unseen) taken',
          'step-in opp, a legal target in own cone', 'step-in opp (seen) taken', 'step-in opp, legal targets all OUT of own cone', 'step-in opp (unseen) taken'):
    print(tab.row(k))
print(tab.share('standing opp (seen) taken', 'standing opp, a legal target in own cone'))
print(tab.share('standing opp (unseen) taken', 'standing opp, legal targets all OUT of own cone'))
print(tab.share('step-in opp (seen) taken', 'step-in opp, a legal target in own cone'))
print(tab.share('step-in opp (unseen) taken', 'step-in opp, legal targets all OUT of own cone'))
