"""Enemy throws: how long the carry lasted, how the thrower set the geometry, what the throw hit."""
import collections, statistics
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
TILE = {42: 2, 38: 3, 34: 4, 30: 5, 26: 6, 22: 7, 18: 8, 46: 1}
dist_carry = {'C': collections.Counter(), 'L': collections.Counter()}
disp = {'C': [], 'L': []}
dmgv = {'C': [], 'L': []}
dmgo = {'C': [], 'L': []}
for c in cs:
    tl = c.tl
    for ev in tl.throws:
        S = c.side[ev['src']]
        Vs = c.side[ev['tgt']]
        if S == Vs:
            tab.add('ally throw', S)
            continue
        tab.add('throw', S)
        tu = ev['turn']
        gr = ev['grab']
        if gr is not None:
            k = ev['rnd'] - gr['rnd']
            dist_carry[S][min(k, 6)] += 1
            gp = gr['src_post']
            at = ev['src_at'] or (tu.post[SX], tu.post[SY], tu.post[SDIR])
            disp[S].append(cheb(gp[0], gp[1], at[0], at[1]))
            if cheb(gp[0], gp[1], at[0], at[1]) == 0:
                tab.add('thrown from the grab cell (carrier did not relocate)', S)
            if gp[2] != at[2]:
                tab.add('throw direction differs from facing at grab', S)
        if tu is not None and ev['src_at'] is not None:
            at = ev['src_at']
            if (tu.pre[SX], tu.pre[SY]) != (at[0], at[1]):
                tab.add('moved in the throw turn before throwing', S)
            if tu.pre[SDIR] != at[2]:
                tab.add('turned in the throw turn before throwing', S)
            if (tu.post[SX], tu.post[SY]) != (at[0], at[1]):
                tab.add('moved after throwing (same turn)', S)
        imps = ev['impacts']
        first = imps[0] if imps else None
        dv = sum(i['amt'] for i in imps)
        if ev['trap'] is not None:
            dv += 50
            tab.add('thrown rat landed in a trap zone', S)
        do = 0
        if first is None:
            # cat feed or still flying at game end
            dc = c.death_cause.get(ev['tgt'])
            if dc and dc[0] == 'catfed':
                tab.add('first impact: fed to a cat (dies)', S)
            else:
                tab.add('first impact: none recorded', S)
        elif first['kind'] == 'land':
            tab.add('first impact: lands on the ground (10)', S)
        else:
            tile = TILE.get(first['amt'], 0)
            tab.add('hit: any obstacle', S)
            tab.add('hit at tile %d (%d dmg)' % (tile, first['amt']), S)
            if tile == 2:
                tab.add('hit at tile 2 (max 42)', S)
            w_ = first['what']
            if w_ == 'robot':
                hid = first['hit_id']
                hs = c.side[hid]
                ht = c.typ(hid)
                who = ('victim\'s teammate' if hs == Vs else ("thrower's own teammate" if hs == S else 'neutral'))
                tname = {BABY: 'rat', KING: 'KING', CAT: 'cat'}[ht]
                tab.add('hit: %s %s' % (who, tname), S)
                if hs == Vs:
                    do = first['amt']
                    tab.add('collateral dmg to victim side (sum)', S, do)
                    if ht == KING:
                        tab.add('dmg to enemy king by thrown rats (sum)', S, do)
                elif hs == S:
                    tab.add('self-inflicted collateral (sum)', S, first['amt'])
            else:
                tab.add('hit: ' + w_, S)
        dmgv[S].append(dv)
        tab.add('dmg to thrown rat (sum)', S, dv)
        # fate of the thrown rat
        dth = tl.death.get(ev['tgt'])
        if dth is not None and dth[0] <= ev['rnd'] + 1 and c.death_cause[ev['tgt']][0] in ('thrown', 'land', 'trap', 'catfed'):
            tab.add('thrown rat died from the throw', S)
        elif dth is not None and dth[0] <= ev['rnd'] + 3:
            tab.add('thrown rat died within 3 rounds (other cause)', S)
        # re-grab
        rg = [g2 for g2 in tl.grabs if g2['tgt'] == ev['tgt'] and g2['t'] > ev['t'] and g2['rnd'] <= ev['rnd'] + 3 and c.side[g2['src']] == S]
        if rg:
            tab.add('thrown rat re-grabbed within 3 rounds', S)

print('games', n)
for k in ('throw', 'ally throw'):
    print(tab.row(k))
print()
for s in ('C', 'L'):
    tot = sum(dist_carry[s].values())
    print(s, 'rounds between grab and throw:', ' '.join('%d:%.1f%%' % (k, 100 * v / tot) for k, v in sorted(dist_carry[s].items())),
          '| carrier displacement grab->throw cell: mean %.2f, 0:%.0f%% 1:%.0f%% 2+:%.0f%%' % (
              statistics.mean(disp[s]), 100 * sum(1 for x in disp[s] if x == 0) / len(disp[s]),
              100 * sum(1 for x in disp[s] if x == 1) / len(disp[s]), 100 * sum(1 for x in disp[s] if x >= 2) / len(disp[s])))
print()
for k in ('thrown from the grab cell (carrier did not relocate)', 'throw direction differs from facing at grab',
          'moved in the throw turn before throwing', 'turned in the throw turn before throwing', 'moved after throwing (same turn)'):
    print(tab.share(k, 'throw'))
print()
for k in sorted({k for k, s in tab.c if k.startswith('first impact') or k.startswith('hit')}):
    print(tab.share(k, 'throw'))
print()
for k in ('thrown rat landed in a trap zone', 'thrown rat died from the throw', 'thrown rat died within 3 rounds (other cause)',
          'thrown rat re-grabbed within 3 rounds'):
    print(tab.share(k, 'throw'))
print()
for k in ('dmg to thrown rat (sum)', 'collateral dmg to victim side (sum)', 'dmg to enemy king by thrown rats (sum)', 'self-inflicted collateral (sum)'):
    print(tab.row(k))
for s in ('C', 'L'):
    print(s, 'avg dmg to thrown rat per throw %.1f ; collateral per throw %.1f' % (
        tab.get('dmg to thrown rat (sum)', s) / tab.get('throw', s), tab.get('collateral dmg to victim side (sum)', s) / tab.get('throw', s)))
