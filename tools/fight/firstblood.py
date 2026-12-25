"""First enemy damage each rat takes, and what the full life of a dead rat looked like."""
import collections
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
life = {'C': collections.Counter(), 'L': collections.Counter()}
for c in cs:
    tl = c.tl
    grabbed_at = collections.defaultdict(list)
    for ev in tl.grabs:
        if c.side[ev['src']] != c.side[ev['tgt']] and not ev['swap']:
            grabbed_at[ev['tgt']].append(ev)
    for rid, (team, typ, born) in tl.info.items():
        if typ != BABY:
            continue
        S = c.side[rid]
        if S == 'N':
            continue
        tab.add('rats', S)
        evs = sorted(tl.dmg.get(rid, []), key=lambda e: e[0])
        gs = grabbed_at.get(rid, [])
        first_t = evs[0][0] if evs else None
        first_g = gs[0]['t'] if gs else None
        if first_t is None and first_g is None:
            tab.add('never touched', S)
            continue
        tab.add('touched', S)
        if first_g is not None and (first_t is None or first_g < first_t):
            # grabbed at full hp: must have been a blind grab
            tab.add('first contact: grabbed at full hp (blind grab)', S)
        else:
            k = evs[0][2]
            tab.add('first contact: ' + {'bite': 'bitten', 'trap': 'stepped on a trap', 'hitby': 'hit by a thrown rat',
                                          'scratch': 'cat scratch', 'thrown': 'thrown?', 'land': 'landed?'}.get(k, k), S)
            if k == 'bite':
                tab.add('first bite amount %d' % evs[0][1], S)
        dc = c.death_cause.get(rid)
        if dc is not None:
            tab.add('died', S)
            tot = collections.Counter()
            for e in evs:
                tot[e[2]] += e[1]
            for k, v in tot.items():
                tab.add('lifetime dmg of dead rats: ' + k, S, v)
            tab.add('times grabbed (dead rats, sum)', S, len(gs))
            life[S][min(len(gs), 4)] += 1

for k in ('rats', 'touched', 'never touched', 'died'):
    print(tab.row(k))
print()
for k in sorted({k for k, s in tab.c if k.startswith('first contact')}):
    print(tab.share(k, 'touched'))
print()
for k in sorted({k for k, s in tab.c if k.startswith('first bite amount')}):
    print(tab.share(k, 'first contact: bitten'))
print()
for k in sorted({k for k, s in tab.c if k.startswith('lifetime dmg')}):
    a = tab.get(k, 'C') / max(1, tab.get('died', 'C'))
    b = tab.get(k, 'L') / max(1, tab.get('died', 'L'))
    print('%-52s C %8.1f   L %8.1f  (per dead rat)' % (k, a, b))
for s in ('C', 'L'):
    tot = sum(life[s].values())
    print(s, 'times grabbed before dying:', ' '.join('%d:%.0f%%' % (k, 100 * v / tot) for k, v in sorted(life[s].items())),
          'mean %.2f' % (tab.get('times grabbed (dead rats, sum)', s) / tab.get('died', s)))
