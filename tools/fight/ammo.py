"""Our captured rats as ammunition: collateral they cause by victim hp at grab, and whether they live on."""
import collections
from common import *
cs = load_ctx()
n = len(cs)
B = [(0, 14), (15, 24), (25, 42), (43, 60), (61, 100)]
rows = {S: {b: collections.Counter() for b in B} for S in 'CL'}
for c in cs:
    tl = c.tl
    for ev in tl.grabs:
        S = c.side[ev['src']]
        if S == c.side[ev['tgt']] or ev['swap'] or ev['turn'] is None:
            continue
        hp = tl.hp_before(ev['tgt'], ev['t'])
        b = [x for x in B if x[0] <= hp <= x[1]][0]
        r = rows[S][b]
        r['grabs'] += 1
        th = ev.get('throw')
        if th is None:
            r['not thrown'] += 1
            continue
        r['thrown'] += 1
        col = 0
        for imp in th['impacts']:
            if imp['kind'] == 'hit' and imp.get('hit_id') is not None and c.side[imp['hit_id']] == c.side[ev['tgt']]:
                col += imp['amt']
                r['hit a teammate'] += 1
                if c.typ(imp['hit_id']) == KING:
                    r['king dmg'] += imp['amt']
        r['collateral'] += col
        d = tl.death.get(ev['tgt'])
        if d is None or d[0] > th['rnd'] + 5:
            r['alive 5 rounds after the throw'] += 1
        if d is None or d[0] > th['rnd'] + 15:
            r['alive 15 rounds after the throw'] += 1
        # did it ever deal damage / grab again afterwards?
        later = [x for x in tl.bites if x['src'] == ev['tgt'] and x['t'] > th['t']]
        later_g = [x for x in tl.grabs if x['src'] == ev['tgt'] and x['t'] > th['t']]
        r['later bites'] += len(later)
        r['later grabs'] += len(later_g)
for S in 'CL':
    print('=== grabs BY %s (victims are %s rats)' % (S, 'our' if S == 'C' else 'champion'))
    for b in B:
        r = rows[S][b]
        g = r['grabs']
        if not g:
            continue
        print('  victim hp %3d-%3d: %5.1f grabs/game | thrown %3.0f%% | hit a teammate %3.0f%% of throws | collateral %5.1f per grab (%5.0f/game, king %4.0f/game) | alive after 5 rounds %3.0f%%, 15 rounds %3.0f%% | later bites %.2f, grabs %.2f per captive' % (
            b[0], b[1], g / n, 100 * r['thrown'] / g, 100 * r['hit a teammate'] / max(1, r['thrown']), r['collateral'] / g, r['collateral'] / n,
            r['king dmg'] / n, 100 * r['alive 5 rounds after the throw'] / g, 100 * r['alive 15 rounds after the throw'] / g,
            r['later bites'] / g, r['later grabs'] / g))
