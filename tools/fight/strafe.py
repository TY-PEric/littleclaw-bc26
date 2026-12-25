"""Moves in contact: forward vs strafe, toward / away / sideways, and whether sight is kept."""
import collections
from common import *

cs = load_ctx()
n = len(cs)
cnt = {S: collections.Counter() for S in 'CL'}
for c in cs:
    tl = c.tl
    for tu in tl.turns:
        if tu.type != BABY:
            continue
        S = c.side[tu.id]
        if S == 'N':
            continue
        pre, post = tu.pre, tu.post
        if pre[SSTAT] != 'free' or post[SSTAT] != 'free' or pre[SCARRYING] is not None:
            continue
        me0 = (pre[SX], pre[SY]); me1 = (post[SX], post[SY])
        if me0 == me1:
            continue
        pw = tu.pre_world
        vis = []
        for r2, s in pw.items():
            if s[SSTAT] != 'free' or tl.info[r2][1] != BABY or c.side[r2] in (S, 'N'):
                continue
            d = dist2(s[SX], s[SY], me0[0], me0[1])
            if d <= 20 and can_see(me0[0], me0[1], pre[SDIR], s[SX], s[SY]):
                vis.append((d, s))
        if not vis:
            continue
        vis.sort(key=lambda e: e[0])
        s = vis[0][1]
        trig = any(a[0] == 'TRIG' for a in tu.acts)
        ch = pre[SCH]
        cost = post[SMCD] - (30 if trig else max(0, pre[SMCD] - 10))
        fwd = cost <= int(10 * (1 + 0.01 * ch)) + 1
        d0 = cheb(s[SX], s[SY], me0[0], me0[1]); d1 = cheb(s[SX], s[SY], me1[0], me1[1])
        rel = 'toward' if d1 < d0 else ('away' if d1 > d0 else 'sideways')
        cnt[S]['moves with an enemy in view'] += 1
        cnt[S]['%s' % rel] += 1
        cnt[S]['%s, %s' % (rel, 'forward step' if fwd else 'strafe')] += 1
        keep = can_see(me1[0], me1[1], post[SDIR], s[SX], s[SY])
        if keep:
            cnt[S]['%s: enemy still in view after' % rel] += 1
for S in 'CL':
    tot = cnt[S]['moves with an enemy in view']
    print(S, 'moves with an enemy rat in view: %.1f per game' % (tot / n))
    for rel in ('toward', 'sideways', 'away'):
        t = cnt[S][rel]
        print('    %-9s %5.1f%% of moves | strafed %4.0f%% | enemy still in view afterwards %4.0f%%' % (
            rel, 100 * t / tot, 100 * cnt[S][rel + ', strafe'] / max(1, t), 100 * cnt[S][rel + ': enemy still in view after'] / max(1, t)))
