"""Per-round event summary of one game, to pick fight windows.
usage: python3 gameline.py DUMP_SUBSTRING
"""
import sys, collections
from common import *

ctxs = load_ctx('../d2', sys.argv[1])
for c in ctxs:
    tl = c.tl
    print(c.g.name if hasattr(c.g, 'name') else '', 'us =', c.us)
    ev = collections.defaultdict(lambda: collections.Counter())
    for e in tl.grabs:
        ev[e['rnd']]['g' + c.side[e['src']]] += 1
    for e in tl.throws:
        ev[e['rnd']]['t' + c.side[e['src']]] += 1
    for e in tl.bites:
        ev[e['rnd']]['b' + c.side[e['src']]] += 1
    for e in tl.trapsets:
        ev[e['rnd']]['p' + c.side[e['src']]] += 1
    for e in tl.trigs:
        ev[e['rnd']]['x' + c.side.get(e['victim'], '?')] += 1
    for rid, (cause, rnd, src) in c.death_cause.items():
        if c.typ(rid) == BABY:
            ev[rnd]['d' + c.side[rid]] += 1
        elif c.typ(rid) == KING:
            ev[rnd]['K' + c.side[rid]] += 1
    keys = ['gC', 'gL', 'tC', 'tL', 'bC', 'bL', 'pC', 'pL', 'xC', 'xL', 'dC', 'dL', 'KC', 'KL']
    print('rnd  ' + ' '.join('%3s' % k for k in keys))
    for r in sorted(ev):
        print('%4d ' % r + ' '.join('%3s' % (ev[r][k] or '.') for k in keys))
