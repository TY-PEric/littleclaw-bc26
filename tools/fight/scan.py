"""How the champion uses its turn each round: order of turn and move, and where it looks."""
import collections
from common import *


def angdiff(d1, d2):
    order = [7, 6, 5, 4, 3, 2, 1, 8]
    i = order.index(d1); j = order.index(d2)
    k = abs(i - j)
    return min(k, 8 - k)


def signed(d1, d2):
    """d2 relative to d1 in 45-degree steps, clockwise positive (-3..4)."""
    order = [7, 6, 5, 4, 3, 2, 1, 8]
    k = (order.index(d2) - order.index(d1)) % 8
    return k if k <= 4 else k - 8


cs = load_ctx()
n = len(cs)
pat = {'C': collections.Counter(), 'L': collections.Counter()}
look = {'C': collections.Counter(), 'L': collections.Counter()}
look_near = {'C': collections.Counter(), 'L': collections.Counter()}
alt = {'C': collections.Counter(), 'L': collections.Counter()}
nearest_any = {'C': collections.Counter(), 'L': collections.Counter()}
for c in cs:
    tl = c.tl
    for rid, tus in tl.turns_of.items():
        if tl.info[rid][1] != BABY or c.side[rid] == 'N':
            continue
        S = c.side[rid]
        prev_side = None
        for tu in tus:
            pre, post = tu.pre, tu.post
            if pre[SSTAT] != 'free' or post[SSTAT] != 'free' or pre[SCARRYING] is not None or post[SCARRYING] is not None:
                prev_side = None
                continue
            me0 = (pre[SX], pre[SY]); me1 = (post[SX], post[SY])
            pw = tu.pre_world
            # nearest enemy rat at any distance
            best = None
            for r2, s in pw.items():
                if s[SSTAT] != 'free' or tl.info[r2][1] != BABY or c.side[r2] in (S, 'N'):
                    continue
                d = dist2(s[SX], s[SY], me1[0], me1[1])
                if best is None or d < best[0]:
                    best = (d, s)
            if best is not None and best[0] <= 20:
                prev_side = None
                continue      # only travel turns here
            moved = me0 != me1
            turned = pre[SDIR] != post[SDIR]
            if not moved:
                pat[S]['no move, ' + ('turn' if turned else 'no turn')] += 1
                continue
            md = VDIR.get((me1[0] - me0[0], me1[1] - me0[1]))
            if md is None:
                continue
            trig = any(a[0] == 'TRIG' for a in tu.acts)
            ch = pre[SCH]
            cost = post[SMCD] - (30 if trig else max(0, pre[SMCD] - 10))
            fwd = cost <= int(10 * (1 + 0.01 * ch)) + 1
            if post[SDIR] == md:
                if pre[SDIR] == md:
                    k = 'forward, keeps facing forward'
                else:
                    k = 'turns to the step direction, then forward' if fwd else 'strafe, then turns to the step direction'
            else:
                if pre[SDIR] == md:
                    k = 'forward, then looks elsewhere' if fwd else 'strafe?, then looks elsewhere'
                elif pre[SDIR] == post[SDIR]:
                    k = 'strafe, facing kept elsewhere'
                else:
                    k = 'other (strafe + turn)'
            pat[S][k] += 1
            if post[SDIR] != md:
                sd = signed(md, post[SDIR])
                look[S][sd] += 1
                # alternate sides?
                side = 1 if sd > 0 else (-1 if sd < 0 else 0)
                if prev_side is not None and side != 0 and prev_side != 0:
                    alt[S]['same side as last look' if side == prev_side else 'other side'] += 1
                if side != 0:
                    prev_side = side
                # is it toward the nearest enemy (any distance)?
                if best is not None:
                    dd = dir_to(me1[0], me1[1], best[1][SX], best[1][SY])
                    if dd:
                        nearest_any[S][angdiff(post[SDIR], dd)] += 1
                ek = c.first_king['C' if S == 'L' else 'L']
                ks = pw.get(ek)
                if ks is not None:
                    dd = dir_to(me1[0], me1[1], ks[SX], ks[SY])
                    if dd:
                        look_near[S][angdiff(post[SDIR], dd)] += 1
for S in ('C', 'L'):
    tot = sum(pat[S].values())
    print(S, 'travel turns (no enemy rat within r2<=20): %.0f per game' % (tot / n))
    for k, v in pat[S].most_common():
        print('     %-48s %5.1f%%' % (k, 100 * v / tot))
    tot = sum(look[S].values())
    if tot:
        print('   looks elsewhere after the step: offset from step direction (45-degree steps, + = clockwise):',
              ' '.join('%+d:%.0f%%' % (k, 100 * v / tot) for k, v in sorted(look[S].items())))
        t2 = sum(alt[S].values())
        print('   consecutive looks:', ' '.join('%s %.0f%%' % (k, 100 * v / t2) for k, v in alt[S].items()) if t2 else '-')
        t3 = sum(nearest_any[S].values())
        print('   that look vs direction to the nearest enemy rat anywhere:', ' '.join('%d:%.0f%%' % (k, 100 * v / t3) for k, v in sorted(nearest_any[S].items())))
        t4 = sum(look_near[S].values())
        print('   that look vs direction to the enemy king:', ' '.join('%d:%.0f%%' % (k, 100 * v / t4) for k, v in sorted(look_near[S].items())))
