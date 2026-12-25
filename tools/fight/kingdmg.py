"""Damage ledger of both first kings, per game and totalled.
usage: python3 kingdmg.py [DUMP_SUBSTRING]
"""
import sys, collections, bisect
from common import *

filt = sys.argv[1] if len(sys.argv) > 1 else None
tot = {'C': collections.Counter(), 'L': collections.Counter()}
n = 0
for c in load_ctx('../d2', filt):
    n += 1
    tl = c.tl
    t1s = [tu.t1 for tu in tl.turns]
    def rnd_of(t):
        i = bisect.bisect_left(t1s, t)
        return tl.turns[min(i, len(tl.turns) - 1)].rnd
    for side in 'CL':
        k = c.first_king[side]
        per = collections.Counter(); rounds = collections.defaultdict(list)
        for (t, amt, kind, src, exact) in tl.dmg.get(k, []):
            thrower = None
            if kind == 'hitby':
                # who threw the rat that crashed into the king
                for e in tl.throws:
                    if e['tgt'] == src and e['t'] <= t:
                        thrower = e
                if thrower is not None:
                    kind = 'hitby_' + ('enemyThrow' if c.side[thrower['src']] != side else 'ownThrow')
            per[kind] += amt
            tot[side][kind] += amt
            rounds[rnd_of(t)].append((kind[:6], amt))
        if filt:
            print(c.g.name, side, 'king death', tl.death.get(k), dict(per))
            for r in sorted(rounds):
                print('   r%d' % r, rounds[r])
print('games', n)
for side in 'CL':
    print(side, 'king damage per game:', {k: round(v / n, 1) for k, v in tot[side].items()})
