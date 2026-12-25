"""Enemy grabs: why each one was legal, how the adjacency arose, state of the victim, outcome."""
import collections
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
hpgap = {'C': [], 'L': []}
vhp = {'C': [], 'L': []}
examples = collections.defaultdict(list)


def pos_of(tl, rid, turn_idx):
    """Position of robot rid at the end of the global turn index turn_idx (using own turns)."""
    return None


for c in cs:
    tl = c.tl
    for ev in tl.grabs:
        S = c.side[ev['src']]
        Vs = c.side[ev['tgt']]
        if S == Vs:
            tab.add('ally grab', S)
            continue
        if ev['swap']:
            tab.add('swap (captive becomes carrier)', S)
            continue
        tu = ev['turn']
        if tu is None:
            tab.add('grab outside own turn', S)
            continue
        tab.add('grab', S)
        V = ev['tgt_snap']
        pre, post = tu.pre, tu.post
        t = ev['t']
        hpV = tl.hp_before(ev['tgt'], t)
        hpG0 = tl.hp_before(ev['src'], tu.t0)
        trig_self = any(a[0] == 'TRIG' for a in tu.acts)
        hpG = post[SHP] if trig_self else hpG0
        pre_adj = cheb(pre[SX], pre[SY], V[SX], V[SY]) <= 1
        post_adj = cheb(post[SX], post[SY], V[SX], V[SY]) <= 1
        cands = []
        if pre_adj:
            cands.append((pre[SX], pre[SY]))
        if post_adj and (post[SX], post[SY]) not in cands:
            cands.append((post[SX], post[SY]))
        if not cands:
            cands = [(post[SX], post[SY])]
        blinds = [not can_see(V[SX], V[SY], V[SDIR], x, y) for (x, y) in cands]
        hp_ok = hpV < hpG
        if all(blinds) and hp_ok:
            basis = 'blind+hp'
        elif all(blinds):
            basis = 'blind only'
        elif hp_ok and not any(blinds):
            basis = 'hp only (victim was looking at grabber)'
        elif hp_ok:
            basis = 'hp, blind unclear'
        elif any(blinds):
            basis = 'blind (one of two cells)'
        else:
            basis = 'neither?'
        tab.add('basis: ' + basis, S)
        if hp_ok:
            hpgap[S].append(hpG - hpV)
        vhp[S].append(hpV)
        # how did the adjacency arise
        if not pre_adj:
            how = 'grabber stepped in this turn'
        else:
            # where was V at the end of G's previous own turn?
            tus = tl.turns_of.get(ev['src'], [])
            i = tus.index(tu)
            prev = tus[i - 1] if i > 0 else None
            how = 'already adjacent a full round'
            if prev is None:
                how = 'grabber just spawned next to it'
            else:
                # V's last own turn after prev
                vt = [x for x in tl.turns_of.get(ev['tgt'], []) if prev.t1 < x.t0 < tu.t0]
                if vt:
                    v0 = vt[-1]
                    if v0.pre[SSTAT] != 'free':
                        how = 'victim landed/dropped next to grabber'
                    elif cheb(v0.pre[SX], v0.pre[SY], pre[SX], pre[SY]) > 1:
                        how = 'victim stepped next to grabber'
                    else:
                        how = 'already adjacent a full round'
                else:
                    # V did not act between: was it adjacent at prev end?
                    how = 'already adjacent a full round'
                    if cheb(prev.post[SX], prev.post[SY], V[SX], V[SY]) > 1:
                        how = 'other (grabber moved, victim static)'
        tab.add('how: ' + how, S)
        # victim state
        if ev['tgt_carrying'] is not None:
            tab.add('victim was carrying (rescue grab)', S)
        if V[SACD] >= 20 or V[SMCD] >= 30:
            tab.add('victim stunned/trapped (acd>=20 or mcd>=30)', S)
        dk = tl.dmg_by_kind(ev['tgt'], t)
        if hpV >= 100:
            tab.add('victim at full hp', S)
        for k2, v2 in dk.items():
            tab.add('victim prior dmg: ' + k2, S, v2)
        if dk.get('trap', 0) > 0:
            tab.add('victim had stepped on a trap before', S)
        if dk.get('thrown', 0) + dk.get('land', 0) > 0:
            tab.add('victim had been thrown before', S)
        if dk.get('bite', 0) > 0:
            tab.add('victim had been bitten before', S)
        # local numbers
        pw = tu.pre_world
        nS = nV = 0
        for rid, s in pw.items():
            if rid == ev['tgt'] or s[SSTAT] != 'free' or tl.info[rid][1] != BABY:
                continue
            if cheb(s[SX], s[SY], V[SX], V[SY]) <= 2:
                if c.side[rid] == S:
                    nS += 1
                elif c.side[rid] == Vs:
                    nV += 1
        tab.add('grabber-side rats within 2 of victim (sum)', S, nS)
        tab.add('victim-side rats within 2 of victim (sum)', S, nV)
        if nV == 0:
            tab.add('victim had no teammate within 2', S)
        if nS >= 2:
            tab.add('grabber had a teammate within 2 of victim', S)
        # outcome
        end = ev['end'][0] if ev['end'] else 'open at game end'
        tab.add('end: ' + end, S)
        if ev['end'] and ev['end'][0] == 'throw':
            tab.add('rounds carried before throw (sum)', S, ev['end'][2] - ev['rnd'])
        if len(examples[(S, basis)]) < 4:
            examples[(S, basis)].append((c.g.name, ev['rnd'], ev['src'], ev['tgt'], hpG, hpV))

print('games', n)
print(tab.row('grab'))
print(tab.row('ally grab'))
print(tab.row('swap (captive becomes carrier)'))
print(tab.row('grab outside own turn'))
print()
for k in sorted({k for k, s in tab.c if k.startswith('basis: ')}):
    print(tab.share(k, 'grab'))
print()
for k in sorted({k for k, s in tab.c if k.startswith('how: ')}):
    print(tab.share(k, 'grab'))
print()
for k in ('victim at full hp', 'victim had stepped on a trap before', 'victim had been thrown before', 'victim had been bitten before',
          'victim was carrying (rescue grab)', 'victim stunned/trapped (acd>=20 or mcd>=30)', 'victim had no teammate within 2',
          'grabber had a teammate within 2 of victim'):
    print(tab.share(k, 'grab'))
print()
for k in sorted({k for k, s in tab.c if k.startswith('victim prior dmg: ')}):
    a = tab.get(k, 'C') / max(1, tab.get('grab', 'C'))
    b = tab.get(k, 'L') / max(1, tab.get('grab', 'L'))
    print('%-52s C %8.1f   L %8.1f  (avg per grabbed victim)' % (k, a, b))
for k in ('grabber-side rats within 2 of victim (sum)', 'victim-side rats within 2 of victim (sum)'):
    a = tab.get(k, 'C') / max(1, tab.get('grab', 'C'))
    b = tab.get(k, 'L') / max(1, tab.get('grab', 'L'))
    print('%-52s C %8.2f   L %8.2f  (avg per grab)' % (k, a, b))
print()
for k in sorted({k for k, s in tab.c if k.startswith('end: ')}):
    print(tab.share(k, 'grab'))
a = tab.get('rounds carried before throw (sum)', 'C') / max(1, tab.get('end: throw', 'C'))
b = tab.get('rounds carried before throw (sum)', 'L') / max(1, tab.get('end: throw', 'L'))
print('%-52s C %8.2f   L %8.2f' % ('avg rounds carried before throw', a, b))
import statistics
for s in ('C', 'L'):
    h = sorted(vhp[s])
    gp = sorted(hpgap[s])
    print(s, 'victim hp at grab: mean %.1f median %d  p25 %d p75 %d' % (statistics.mean(h), h[len(h)//2], h[len(h)//4], h[3*len(h)//4]),
          '| hp gap (when hp basis): mean %.1f median %d; gap<=4: %.1f%%, gap<=12: %.1f%%' % (
              statistics.mean(gp), gp[len(gp)//2], 100*sum(1 for x in gp if x <= 4)/len(gp), 100*sum(1 for x in gp if x <= 12)/len(gp)))
for k, v in sorted(examples.items()):
    print(k, v[:3])
