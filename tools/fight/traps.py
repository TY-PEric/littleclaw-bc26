"""Rat traps: where they are placed relative to placer and enemies, how fast they fire, what follows."""
import collections, statistics
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
dist_pl = {'C': collections.Counter(), 'L': collections.Counter()}
dist_tr = {'C': collections.Counter(), 'L': collections.Counter()}
delay = {'C': [], 'L': []}
for c in cs:
    tl = c.tl
    g = c.g
    trig_by_trap = {}
    for ev in tl.trigs:
        if ev['placed'] is not None:
            trig_by_trap[(ev['x'], ev['y'], ev['placed'][0])] = ev
    grabs_by_tgt = collections.defaultdict(list)
    for ev in tl.grabs:
        grabs_by_tgt[ev['tgt']].append(ev)
    for ev in tl.trapsets:
        if ev['type'] != 'RAT':
            continue
        S = c.side[ev['src']]
        tab.add('rat traps placed', S)
        tu = ev['turn']
        if tu is None:
            continue
        pw = tu.pre_world
        px, py = ev['src_post'][0], ev['src_post'][1]
        tx, ty = ev['x'], ev['y']
        # nearest enemy rat to the placer / to the trap
        best_p = best_t = None
        nz = 0
        for rid, s in pw.items():
            if s[SSTAT] != 'free' or tl.info[rid][1] != BABY or c.side[rid] in (S, 'N'):
                continue
            dp = cheb(s[SX], s[SY], px, py)
            dt = cheb(s[SX], s[SY], tx, ty)
            if best_p is None or dp < best_p[0]:
                best_p = (dp, rid, s)
            if best_t is None or dt < best_t[0]:
                best_t = (dt, rid, s)
            if dt <= 1:
                nz += 1
        dp = best_p[0] if best_p else 99
        dt = best_t[0] if best_t else 99
        dist_pl[S][min(dp, 6)] += 1
        dist_tr[S][min(dt, 6)] += 1
        if dp <= 2:
            tab.add('placed with an enemy rat within 2 of the placer', S)
        if nz > 0:
            tab.add('an enemy rat already stood inside the 3x3 trap zone', S)
        if dp == 2 and dt == 1:
            tab.add('enemy 2 away, trap on a cell between (adjacent to both)', S)
        if dp == 1:
            tab.add('placed while adjacent to an enemy rat', S)
        # in the direction the placer faces?
        fd = ev['src_post'][2]
        if fd and DIRV[fd] == (tx - px, ty - py):
            tab.add('trap on the cell straight ahead', S)
        # did the placer move this turn too?
        if (tu.pre[SX], tu.pre[SY]) != (tu.post[SX], tu.post[SY]):
            tab.add('placer also moved that turn', S)
        # king distance
        ek = c.first_king['C' if S == 'L' else 'L']
        ks = pw.get(ek)
        if ks is not None and cheb(tx, ty, ks[SX], ks[SY]) <= 3:
            tab.add('trap within 3 of the enemy king centre', S)
        ok = c.first_king[S]
        ks = pw.get(ok)
        if ks is not None and cheb(tx, ty, ks[SX], ks[SY]) <= 4:
            tab.add('trap within 4 of own king centre', S)
        tr = trig_by_trap.get((tx, ty, ev['rnd']))
        if tr is None:
            tab.add('never triggered', S)
            continue
        tab.add('triggered', S)
        delay[S].append(tr['rnd'] - ev['rnd'])
        if tr['rnd'] - ev['rnd'] <= 1:
            tab.add('triggered within 1 round', S)
        if tr['how'] == 'land':
            tab.add('triggered by a thrown/dropped rat landing', S)
        v = tr['victim']
        if best_t is not None and v == best_t[1]:
            tab.add('triggered by the rat that was nearest to the trap', S)
        # follow-up on the victim
        gs = [x for x in grabs_by_tgt.get(v, []) if x['t'] > tr['t'] and x['rnd'] <= tr['rnd'] + 2 and c.side[x['src']] == S]
        if gs:
            tab.add('victim grabbed within 2 rounds of the trigger', S)
            if gs[0]['src'] == ev['src']:
                tab.add('... by the placer itself', S)
        d = tl.death.get(v)
        if d is not None and d[0] <= tr['rnd'] + 5:
            tab.add('victim dead within 5 rounds of the trigger', S)
        if d is not None and c.death_cause.get(v, ('',))[0] == 'trap' and d[0] == tr['rnd']:
            tab.add('victim killed by the trap itself', S)

print('games', n)
print(tab.row('rat traps placed'))
for k in ('placed with an enemy rat within 2 of the placer', 'placed while adjacent to an enemy rat', 'enemy 2 away, trap on a cell between (adjacent to both)',
          'an enemy rat already stood inside the 3x3 trap zone', 'trap on the cell straight ahead', 'placer also moved that turn',
          'trap within 3 of the enemy king centre', 'trap within 4 of own king centre', 'triggered', 'never triggered'):
    print(tab.share(k, 'rat traps placed'))
for k in ('triggered within 1 round', 'triggered by a thrown/dropped rat landing', 'triggered by the rat that was nearest to the trap',
          'victim grabbed within 2 rounds of the trigger', '... by the placer itself', 'victim dead within 5 rounds of the trigger', 'victim killed by the trap itself'):
    print(tab.share(k, 'triggered'))
for s in ('C', 'L'):
    tot = sum(dist_pl[s].values())
    print(s, 'placer to nearest enemy rat (cheb):', ' '.join('%d:%.0f%%' % (k, 100 * v / tot) for k, v in sorted(dist_pl[s].items())))
    print(s, 'trap cell to nearest enemy rat    :', ' '.join('%d:%.0f%%' % (k, 100 * v / tot) for k, v in sorted(dist_tr[s].items())))
    if delay[s]:
        d = sorted(delay[s])
        print(s, 'rounds until triggered: mean %.1f median %d; same round %.0f%%, next round %.0f%%, <=3 %.0f%%' % (
            statistics.mean(d), d[len(d) // 2], 100 * sum(1 for x in d if x == 0) / len(d), 100 * sum(1 for x in d if x == 1) / len(d),
            100 * sum(1 for x in d if x <= 3) / len(d)))
