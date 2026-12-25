"""Damage dealt to kings by thrown rats, by who threw and whose rat was the projectile.
usage: python3 kingthrow.py [DUMP_SUBSTRING]
"""
import sys, collections
from common import *

filt = sys.argv[1] if len(sys.argv) > 1 else None
tot = collections.Counter(); n = 0; games = collections.Counter()
for c in load_ctx('../d2', filt):
    n += 1
    tl = c.tl
    per = collections.Counter()
    for e in tl.throws:
        for im in e['impacts']:
            if im['kind'] != 'hit' or im.get('hit_id') is None:
                continue
            hid = im['hit_id']
            if hid not in tl.info or tl.info[hid][1] != KING:
                continue
            key = (c.side[e['src']] + ' throws ' + c.side[e['tgt']] + ' rat into ' + c.side[hid] + ' king')
            per[key] += im['amt']
            tot[key] += im['amt']
            tot[key + ' (count)'] += 1
    if filt:
        print(c.g.name, dict(per))
    # king bite damage
    for b in tl.bites:
        if tl.info[b['tgt']][1] == KING:
            tot[c.side[b['src']] + ' bites ' + c.side[b['tgt']] + ' king'] += b.get('amt', 0) or 0
print('games', n)
for k in sorted(tot):
    print('%-45s %8.1f /game' % (k, tot[k] / n))
