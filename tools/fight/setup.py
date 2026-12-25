"""What set up each grab? Looks at the victim's damage ledger in the 3 rounds before the grab:
bitten by the grabber itself, bitten by a teammate of the grabber, stepped on a trap, hit by / as a
thrown rat. Also the HP gap at the grab and whether the victim was immobilised (move cooldown >= 20).
"""
import collections, bisect
from common import *

ctxs = load_ctx()
N = len(ctxs)
T = Tab(N)
for c in ctxs:
    tl = c.tl
    t1s = [tu.t1 for tu in tl.turns]
    def rnd_of(t):
        i = bisect.bisect_left(t1s, t)
        return tl.turns[min(i, len(tl.turns) - 1)].rnd
    for e in tl.grabs:
        s = c.side[e['src']]
        if c.side[e['tgt']] == s or tl.info[e['tgt']][1] != BABY:
            continue
        T.add('grabs', s)
        v = e['tgt_snap']
        ghp = tl.hp_before(e['src'], e['t'])
        vhp = tl.hp_before(e['tgt'], e['t'])
        tags = set()
        for (t, amt, kind, src, exact) in tl.dmg.get(e['tgt'], []):
            if t >= e['t']:
                continue
            r = rnd_of(t)
            if r < e['rnd'] - 3:
                continue
            if kind == 'bite':
                tags.add('bite_by_grabber' if src == e['src'] else 'bite_by_mate')
            elif kind == 'trap':
                tags.add('trap')
            elif kind in ('thrown', 'land'):
                tags.add('was_thrown')
            elif kind == 'hitby':
                tags.add('hit_by_thrown')
        if not tags:
            tags.add('none in 3 rounds')
        for tg in tags:
            T.add('setup: ' + tg, s)
        if v[SMCD] >= 20:
            T.add('victim could not move (mcd>=20)', s)
        if v[SACD] >= 10:
            T.add('victim could not act (acd>=10)', s)
        if vhp is not None and ghp is not None:
            T.add('hp n', s)
            if vhp >= ghp:
                T.add('victim hp >= grabber hp (blind only)', s)
            elif ghp - vhp <= 12:
                T.add('gap 1..12 (one bite decides)', s)
            elif ghp - vhp <= 30:
                T.add('gap 13..30', s)
            else:
                T.add('gap > 30', s)
            if ghp == 100:
                T.add('grabber at full hp', s)
print(T.row('grabs'))
for k in ('setup: bite_by_grabber', 'setup: bite_by_mate', 'setup: trap', 'setup: was_thrown', 'setup: hit_by_thrown', 'setup: none in 3 rounds',
          'victim could not move (mcd>=20)', 'victim could not act (acd>=10)'):
    print(T.share(k, 'grabs'))
for k in ('victim hp >= grabber hp (blind only)', 'gap 1..12 (one bite decides)', 'gap 13..30', 'gap > 30', 'grabber at full hp'):
    print(T.share(k, 'hp n'))
