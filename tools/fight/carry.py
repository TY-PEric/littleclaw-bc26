"""The carry phase: what the carrier does between grab and throw, and when captives are lost."""
import collections, statistics
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
lost_when = {S: collections.Counter() for S in 'CL'}
t1 = {S: collections.Counter() for S in 'CL'}
dis_hp = []
dis_turns = collections.Counter()
for c in cs:
    tl = c.tl
    for ev in tl.grabs:
        S = c.side[ev['src']]
        if S == c.side[ev['tgt']] or ev['swap'] or ev['turn'] is None:
            continue
        tab.add('grab', S)
        end = ev['end']
        if end is None:
            continue
        kind = end[0]
        tus = tl.turns_of.get(ev['src'], [])
        i = tus.index(ev['turn'])
        # own turns of the carrier after the grab and before the end
        if end[1] is not None:
            later = [x for x in tus[i + 1:] if x.t1 < end[1]]
        else:
            later = [x for x in tus[i + 1:] if x.rnd < end[2]]
        k = len(later)
        if kind in ('carrier_grabbed', 'carrier_killed', 'captive_disint'):
            lost_when[S][(kind, min(k, 3))] += 1
            tab.add('lost: ' + kind, S)
            if k >= 2:
                tab.add('lost after the carrier already had its T+2 turn (could have thrown)', S)
        if kind == 'captive_disint':
            dis_turns[min(k, 3)] += 1
            dis_hp.append(tl.hp_before(ev['tgt'], ev['t']))
        # the T+1 turn of the carrier (first own turn after the grab)
        if len(tus) > i + 1:
            x = tus[i + 1]
            if x.pre[SCARRYING] == ev['tgt'] and x.post[SSTAT] == 'free':
                tab.add('carrier T+1 turns', S)
                moved = (x.pre[SX], x.pre[SY]) != (x.post[SX], x.post[SY])
                turned = x.pre[SDIR] != x.post[SDIR]
                t1[S]['moved' if moved else 'stayed'] += 1
                if turned:
                    t1[S]['turned'] += 1
                # distance to nearest enemy rat before/after
                pw = x.pre_world
                ds0 = [cheb(s[SX], s[SY], x.pre[SX], x.pre[SY]) for r2, s in pw.items()
                       if s[SSTAT] == 'free' and tl.info[r2][1] == BABY and c.side[r2] not in (S, 'N')]
                ds1 = [cheb(s[SX], s[SY], x.post[SX], x.post[SY]) for r2, s in pw.items()
                       if s[SSTAT] == 'free' and tl.info[r2][1] == BABY and c.side[r2] not in (S, 'N')]
                if ds0 and moved:
                    a, b = min(ds0), min(ds1)
                    t1[S]['moved: nearest enemy ' + ('farther' if b > a else 'closer' if b < a else 'same')] += 1
                    n0 = sum(1 for d in ds0 if d <= 1); n1 = sum(1 for d in ds1 if d <= 1)
                    t1[S]['moved: adjacent enemies ' + ('fewer' if n1 < n0 else 'more' if n1 > n0 else 'same')] += 1

print('games', n)
for S in 'CL':
    g = tab.get('grab', S)
    print(S, 'grabs %.1f/game' % (g / n))
    for (kind, k), v in sorted(lost_when[S].items()):
        print('    lost: %-16s after %d own turns of the carrier: %5.1f%% of grabs (%.1f/game)' % (kind, k, 100 * v / g, v / n))
    print('    lost after the carrier already had its T+2 turn: %.1f%% of grabs' % (100 * tab.get('lost after the carrier already had its T+2 turn (could have thrown)', S) / g))
    tot = t1[S]['moved'] + t1[S]['stayed']
    print('    T+1 turn of the carrier: moved %.0f%%, turned %.0f%%' % (100 * t1[S]['moved'] / tot, 100 * t1[S]['turned'] / tot))
    mv = t1[S]['moved']
    print('      when it moved: nearest enemy ' + ', '.join('%s %.0f%%' % (k, 100 * t1[S]['moved: nearest enemy ' + k] / mv) for k in ('farther', 'same', 'closer')))
    print('      when it moved: adjacent enemies ' + ', '.join('%s %.0f%%' % (k, 100 * t1[S]['moved: adjacent enemies ' + k] / mv) for k in ('fewer', 'same', 'more')))
print('captive self-destruct (champion rats in our hands): after N own turns of our carrier:', dict(dis_turns),
      '| captive hp at grab: mean %.0f, <=50: %.0f%%, 100: %.0f%%' % (statistics.mean(dis_hp), 100 * sum(1 for h in dis_hp if h <= 50) / len(dis_hp),
                                                                 100 * sum(1 for h in dis_hp if h >= 100) / len(dis_hp)))
