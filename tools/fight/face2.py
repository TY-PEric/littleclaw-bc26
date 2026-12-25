"""Contact phase: what decides the facing at the end of a turn."""
import collections
from common import *


def angdiff(d1, d2):
    order = [7, 6, 5, 4, 3, 2, 1, 8]
    i = order.index(d1); j = order.index(d2)
    k = abs(i - j)
    return min(k, 8 - k)


cs = load_ctx()
n = len(cs)
res = {S: collections.defaultdict(collections.Counter) for S in 'CL'}
cnt = {S: collections.Counter() for S in 'CL'}
for c in cs:
    tl = c.tl
    for rid, tus in tl.turns_of.items():
        if tl.info[rid][1] != BABY or c.side[rid] == 'N':
            continue
        S = c.side[rid]
        last_seen = {}     # enemy id -> (round, x, y)
        for tu in tus:
            pre, post = tu.pre, tu.post
            pw = tu.pre_world
            if pre[SSTAT] != 'free':
                continue
            me0 = (pre[SX], pre[SY])
            vis0 = []
            hid0 = []
            for r2, s in pw.items():
                if s[SSTAT] != 'free' or tl.info[r2][1] != BABY or c.side[r2] in (S, 'N'):
                    continue
                d = dist2(s[SX], s[SY], me0[0], me0[1])
                if d > 20:
                    continue
                if can_see(me0[0], me0[1], pre[SDIR], s[SX], s[SY]):
                    vis0.append((d, r2, s))
                    last_seen[r2] = (tu.rnd, s[SX], s[SY])
                else:
                    hid0.append((d, r2, s))
            if post[SSTAT] != 'free' or post[SCARRYING] is not None or pre[SCARRYING] is not None:
                continue
            me1 = (post[SX], post[SY])
            acted = [a[1] for a in tu.acts if a[0] in ('BITE', 'NAP') and a[1] in pw]
            if vis0:
                vis0.sort(key=lambda e: e[0])
                cnt[S]['enemy rat in view at turn start'] += 1
                s = vis0[0][2]
                dd = dir_to(me1[0], me1[1], s[SX], s[SY])
                if dd:
                    res[S]['in view: end facing vs nearest visible enemy'][angdiff(post[SDIR], dd)] += 1
                # best facing = covers the most enemies within 3 (visible ones)
                if len(vis0) >= 2:
                    s2 = vis0[1][2]
                    d2 = dir_to(me1[0], me1[1], s2[SX], s2[SY])
                    if d2:
                        res[S]['in view (2+): end facing vs 2nd nearest visible enemy'][angdiff(post[SDIR], d2)] += 1
                # afterwards: is the nearest visible enemy still in the cone?
                res[S]['in view: nearest visible enemy inside cone at end'][1 if can_see(me1[0], me1[1], post[SDIR], s[SX], s[SY]) else 0] += 1
            elif hid0:
                hid0.sort(key=lambda e: e[0])
                cnt[S]['enemy rats near but none in view at turn start'] += 1
                s = hid0[0][2]
                r2 = hid0[0][1]
                seen_before = r2 in last_seen and tu.rnd - last_seen[r2][0] <= 3
                key = 'hidden (seen in the last 3 rounds)' if seen_before else 'hidden (not seen in the last 3 rounds)'
                cnt[S][key] += 1
                res[S][key + ': nearest hidden enemy inside cone at end'][1 if can_see(me1[0], me1[1], post[SDIR], s[SX], s[SY]) else 0] += 1
                # hidden enemy distance
                dch = cheb(s[SX], s[SY], me0[0], me0[1])
                res[S][key + ': end facing inside cone, by distance'][(min(dch, 4), 1 if can_see(me1[0], me1[1], post[SDIR], s[SX], s[SY]) else 0)] += 1
for S in 'CL':
    print('=====', S)
    for k, v in cnt[S].items():
        print('  %-50s %.1f per game' % (k, v / n))
    for k, dct in res[S].items():
        tot = sum(dct.values())
        print('  %s:' % k, ' '.join('%s:%.0f%%' % (kk, 100 * vv / tot) for kk, vv in sorted(dct.items())))
