"""Where do throws go? For each throw: is there an enemy (of the thrower) unit on the flight line,
does the throw point toward the thrower's own king / the victim's king, and what happens to a
thrown rat that merely lands (no collision): who is near the landing cell, is it re-grabbed, dead.
"""
import collections, math
from common import *

ctxs = load_ctx()
N = len(ctxs)
T = Tab(N)

def ang(dx1, dy1, dx2, dy2):
    n1 = math.hypot(dx1, dy1); n2 = math.hypot(dx2, dy2)
    if n1 == 0 or n2 == 0:
        return None
    v = (dx1 * dx2 + dy1 * dy2) / (n1 * n2)
    return math.degrees(math.acos(max(-1, min(1, v))))

for c in ctxs:
    tl = c.tl
    kingpos = {}
    for e in tl.throws:
        s = c.side[e['src']]
        if c.side[e['tgt']] == s or e['dir'] is None or e['src_at'] is None:
            continue
        tu = e['turn']
        if tu is None:
            continue
        o = 'L' if s == 'C' else 'C'
        T.add('throws', s)
        dx, dy = DIRV[e['dir']]
        sx, sy = e['src_at'][0], e['src_at'][1]
        w = tu.pre_world
        ok = w.get(c.first_king[s]); vk = w.get(c.first_king[o])
        imps = e['impacts']
        hit = [im for im in imps if im['kind'] == 'hit']
        cls = 'hit' if hit else 'land'
        T.add(cls, s)
        if ok is not None:
            a = ang(dx, dy, ok[SX] - sx, ok[SY] - sy)
            if a is not None:
                T.add(cls + ' n_ownking', s)
                T.add(cls + (' toward own king (<=45)' if a <= 45 else (' away from own king (>=135)' if a >= 135 else ' sideways to own king')), s)
        if vk is not None:
            a = ang(dx, dy, vk[SX] - sx, vk[SY] - sy)
            if a is not None:
                T.add(cls + ' n_vking', s)
                T.add(cls + (' toward victim king (<=45)' if a <= 45 else (' away from victim king (>=135)' if a >= 135 else ' sideways to victim king')), s)
        # nearest victim-side free rat (not the captive) at throw time: angle of the throw to it
        best = None
        for rid, sn in w.items():
            if c.side.get(rid) != o or tl.info[rid][1] != BABY or sn[SSTAT] != 'free' or rid == e['tgt']:
                continue
            d = cheb(sx, sy, sn[SX], sn[SY])
            if best is None or d < best[0]:
                best = (d, sn)
        if best is not None and best[0] <= 4:
            a = ang(dx, dy, best[1][SX] - sx, best[1][SY] - sy)
            if a is None:
                a = 0
            T.add(cls + ' n_near', s)
            T.add(cls + (' toward nearest enemy rat (<=45)' if a <= 45 else (' away from nearest enemy rat (>=135)' if a >= 135 else ' sideways to nearest enemy rat')), s)
        if cls == 'land' and imps:
            im = imps[-1]
            lx, ly = im['cell']
            # world at landing time: use the thrown rat's next own turn pre_world if any
            nt = [x for x in tl.turns_of.get(e['tgt'], []) if x.t0 >= im['t']]
            T.add('land n', s)
            T.add('land dist flown', s, cheb(sx, sy, lx, ly))
            if ok is not None and vk is not None:
                d_own0 = cheb(sx, sy, ok[SX], ok[SY]); d_own1 = cheb(lx, ly, ok[SX], ok[SY])
                d_v0 = cheb(sx, sy, vk[SX], vk[SY]); d_v1 = cheb(lx, ly, vk[SX], vk[SY])
                T.add('land closer to thrower king than thrower was', s, 1 if d_own1 < d_own0 else 0)
                T.add('land farther from victim king than thrower was', s, 1 if d_v1 > d_v0 else 0)
            if nt:
                w2 = nt[0].pre_world
                na = sum(1 for rid, sn in w2.items() if c.side.get(rid) == s and tl.info[rid][1] == BABY and sn[SSTAT] == 'free' and cheb(lx, ly, sn[SX], sn[SY]) <= 2)
                nb = sum(1 for rid, sn in w2.items() if c.side.get(rid) == o and tl.info[rid][1] == BABY and sn[SSTAT] == 'free' and rid != e['tgt'] and cheb(lx, ly, sn[SX], sn[SY]) <= 2)
                T.add('land: thrower-side rats within 2 of landing', s, na)
                T.add('land: victim-side rats within 2 of landing', s, nb)
                T.add('land n2', s)
        # fate
        for cls2 in (cls,):
            rg = [g for g in tl.grabs if g['tgt'] == e['tgt'] and g['t'] > e['t'] and g['rnd'] <= e['rnd'] + 4 and c.side[g['src']] == s]
            T.add(cls2 + ' regrabbed within 4 rounds', s, 1 if rg else 0)
            d = tl.death.get(e['tgt'])
            T.add(cls2 + ' dead within 6 rounds', s, 1 if d and d[0] <= e['rnd'] + 6 else 0)

print(T.row('throws')); print(T.share('hit', 'throws')); print(T.share('land', 'throws'))
for cls in ('hit', 'land'):
    for k in (' toward own king (<=45)', ' sideways to own king', ' away from own king (>=135)'):
        print(T.share(cls + k, cls + ' n_ownking'))
    for k in (' toward victim king (<=45)', ' sideways to victim king', ' away from victim king (>=135)'):
        print(T.share(cls + k, cls + ' n_vking'))
    for k in (' toward nearest enemy rat (<=45)', ' sideways to nearest enemy rat', ' away from nearest enemy rat (>=135)'):
        print(T.share(cls + k, cls + ' n_near'))
    print(T.share(cls + ' regrabbed within 4 rounds', cls))
    print(T.share(cls + ' dead within 6 rounds', cls))
for k in ('land dist flown', 'land closer to thrower king than thrower was', 'land farther from victim king than thrower was'):
    a = T.get(k, 'C') / max(1, T.get('land n', 'C')); b = T.get(k, 'L') / max(1, T.get('land n', 'L'))
    print('%-52s C %6.2f   L %6.2f' % (k + ' (mean)', a, b))
for k in ('land: thrower-side rats within 2 of landing', 'land: victim-side rats within 2 of landing'):
    a = T.get(k, 'C') / max(1, T.get('land n2', 'C')); b = T.get(k, 'L') / max(1, T.get('land n2', 'L'))
    print('%-52s C %6.2f   L %6.2f' % (k + ' (mean)', a, b))
