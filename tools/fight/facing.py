"""Where rats face at the end of their own turn."""
import collections, math
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
ang_move = {'C': collections.Counter(), 'L': collections.Counter()}
ang_enemy = {'C': collections.Counter(), 'L': collections.Counter()}
ang_ek = {'C': collections.Counter(), 'L': collections.Counter()}
seq = {'C': collections.Counter(), 'L': collections.Counter()}


def angdiff(d1, d2):
    """Difference in 45-degree steps between two direction ordinals (1..8)."""
    order = [7, 6, 5, 4, 3, 2, 1, 8]   # N NE E SE S SW W NW clockwise
    i = order.index(d1)
    j = order.index(d2)
    k = abs(i - j)
    return min(k, 8 - k)


for c in cs:
    tl = c.tl
    kL = c.first_king['L']; kC = c.first_king['C']
    for tu in tl.turns:
        if tu.type != BABY:
            continue
        S = c.side[tu.id]
        if S == 'N':
            continue
        pre, post = tu.pre, tu.post
        if pre[SSTAT] != 'free' or post[SSTAT] != 'free' or post[SDIR] == 0:
            continue
        me = (post[SX], post[SY])
        pw = tu.pre_world
        # nearest enemy rat (positions at the start of this turn, except those this rat grabbed)
        best = None
        cnt3 = 0
        for rid, s in pw.items():
            if s[SSTAT] != 'free' or tl.info[rid][1] != BABY or c.side[rid] in (S, 'N'):
                continue
            d = dist2(s[SX], s[SY], me[0], me[1])
            if cheb(s[SX], s[SY], me[0], me[1]) <= 3:
                cnt3 += 1
            if best is None or d < best[0]:
                best = (d, s)
        moved = (post[SX], post[SY]) != (pre[SX], pre[SY])
        carrying = post[SCARRYING] is not None
        if best is not None and best[0] <= 20:
            tab.add('turn ends with an enemy rat within r2<=20', S)
            s = best[1]
            if can_see(me[0], me[1], post[SDIR], s[SX], s[SY]):
                tab.add('nearest enemy rat inside own cone at end of turn', S)
            dd = dir_to(me[0], me[1], s[SX], s[SY])
            if dd:
                ang_enemy[S][angdiff(post[SDIR], dd)] += 1
            if cheb(s[SX], s[SY], me[0], me[1]) <= 2:
                tab.add('turn ends with an enemy rat within 2', S)
                if can_see(me[0], me[1], post[SDIR], s[SX], s[SY]):
                    tab.add('nearest enemy (within 2) inside own cone at end of turn', S)
            # how many of the enemy rats within 3 are in the cone
            inc = tot = 0
            for rid, s2 in pw.items():
                if s2[SSTAT] != 'free' or tl.info[rid][1] != BABY or c.side[rid] in (S, 'N'):
                    continue
                if cheb(s2[SX], s2[SY], me[0], me[1]) <= 3:
                    tot += 1
                    if can_see(me[0], me[1], post[SDIR], s2[SX], s2[SY]):
                        inc += 1
            tab.add('enemy rats within 3 at end of turn (sum)', S, tot)
            tab.add('enemy rats within 3 inside own cone (sum)', S, inc)
        else:
            tab.add('turn ends with no enemy rat within r2<=20', S)
            if moved:
                md = VDIR.get((post[SX] - pre[SX], post[SY] - pre[SY]))
                if md:
                    ang_move[S][angdiff(post[SDIR], md)] += 1
            ek = c.first_king['C' if S == 'L' else 'L']
            ks = pw.get(ek)
            if ks is not None:
                dd = dir_to(me[0], me[1], ks[SX], ks[SY])
                if dd:
                    ang_ek[S][angdiff(post[SDIR], dd)] += 1

print('games', n)
for k in ('turn ends with an enemy rat within r2<=20', 'turn ends with no enemy rat within r2<=20', 'turn ends with an enemy rat within 2'):
    print(tab.row(k))
print(tab.share('nearest enemy rat inside own cone at end of turn', 'turn ends with an enemy rat within r2<=20'))
print(tab.share('nearest enemy (within 2) inside own cone at end of turn', 'turn ends with an enemy rat within 2'))
print(tab.share('enemy rats within 3 inside own cone (sum)', 'enemy rats within 3 at end of turn (sum)'))
for nm, dct in (('facing vs direction to the nearest enemy rat (r2<=20), steps of 45 deg', ang_enemy),
                ('no enemy near, moved: facing vs step direction', ang_move),
                ('no enemy near: facing vs direction to the enemy king', ang_ek)):
    print(nm)
    for s in ('C', 'L'):
        tot = sum(dct[s].values())
        print('   ', s, ' '.join('%d:%.0f%%' % (k, 100 * v / tot) for k, v in sorted(dct[s].items())))
