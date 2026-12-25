"""Damage ledger totals per game: what hurt each side's baby rats and first king, by kind."""
import collections
from common import *
ctxs = load_ctx()
N = len(ctxs)
rat = {'C': collections.Counter(), 'L': collections.Counter()}
king = {'C': collections.Counter(), 'L': collections.Counter()}
for c in ctxs:
    tl = c.tl
    for rid, evs in tl.dmg.items():
        s = c.side.get(rid)
        if s not in ('C', 'L'):
            continue
        tgt = king if tl.info[rid][1] == KING else rat
        for (t, amt, kind, src, exact) in evs:
            tgt[s][kind] += amt or 0
print('damage TAKEN by baby rats, per game')
for s in 'LC':
    tot = sum(rat[s].values())
    print('  %s total %7.0f | ' % (s, tot / N) + ' '.join('%s %.0f (%.0f%%)' % (k, v / N, 100 * v / tot) for k, v in rat[s].most_common()))
print('damage TAKEN by kings, per game')
for s in 'LC':
    tot = sum(king[s].values())
    print('  %s total %7.0f | ' % (s, tot / N) + ' '.join('%s %.0f (%.0f%%)' % (k, v / N, 100 * v / tot) for k, v in king[s].most_common()))
