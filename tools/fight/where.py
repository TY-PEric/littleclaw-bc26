"""Where and when the fighting happens: distance of events to each king, rat lifetimes, time from spawn to first contact."""
import collections, statistics
from common import *

cs = load_ctx()
n = len(cs)
tab = Tab(n)
dk = {'C': [], 'L': []}       # for grabs by side S: (dist to victim's king, dist to grabber's king)
life = {'C': [], 'L': []}
t_first = {'C': [], 'L': []}
d_first = {'C': [], 'L': []}
mapsz = []
kingdist = []
for c in cs:
    tl = c.tl
    g = c.g
    kL = c.first_king['L']; kC = c.first_king['C']
    # king positions over time: use king's own turn records
    kpos = {}
    for kid in (kL, kC):
        kpos[kid] = {tu.rnd: (tu.post[SX], tu.post[SY]) for tu in tl.turns_of.get(kid, [])}
    def kp(kid, rnd):
        d = kpos[kid]
        while rnd > 0 and rnd not in d:
            rnd -= 1
        return d.get(rnd, (tl.obs and None))
    k0L = kp(kL, 1); k0C = kp(kC, 1)
    mapsz.append((g.W, g.H))
    kingdist.append(cheb(k0L[0], k0L[1], k0C[0], k0C[1]))
    for ev in tl.grabs:
        S = c.side[ev['src']]; Vs = c.side[ev['tgt']]
        if S == Vs or ev['swap']:
            continue
        V = ev['tgt_snap']
        kv = kp(c.first_king[Vs], ev['rnd']); kg = kp(c.first_king[S], ev['rnd'])
        if kv is None or kg is None:
            continue
        dv = cheb(V[SX], V[SY], kv[0], kv[1]); dg = cheb(V[SX], V[SY], kg[0], kg[1])
        dk[S].append((dv, dg))
        tab.add('grab', S)
        if dv <= 4:
            tab.add('grab within 4 of the VICTIM\'s king', S)
        if dg <= 4:
            tab.add('grab within 4 of the GRABBER\'s king', S)
        if dv < dg:
            tab.add('grab on the victim\'s half (closer to victim king)', S)
        born = tl.info[ev['tgt']][2]
        if ev['rnd'] - born <= 3:
            tab.add('victim spawned <=3 rounds ago', S)
    # lifetimes and first contact
    first_contact = {}
    for rid, evs in tl.dmg.items():
        if evs:
            first_contact[rid] = min(e[0] for e in evs)
    for ev in tl.grabs:
        if c.side[ev['src']] != c.side[ev['tgt']]:
            first_contact[ev['tgt']] = min(first_contact.get(ev['tgt'], 1 << 30), ev['t'])
    rnd_of_t = {}
    for tu in tl.turns:
        rnd_of_t[tu.t0] = tu.rnd
        rnd_of_t[tu.t1] = tu.rnd
    # build t -> rnd lookup via bisect
    ts = sorted(rnd_of_t)
    import bisect
    def rnd_at(t):
        i = bisect.bisect_right(ts, t) - 1
        return rnd_of_t[ts[max(i, 0)]]
    for rid, (team, typ, born) in tl.info.items():
        if typ != BABY or c.side[rid] == 'N':
            continue
        S = c.side[rid]
        d = tl.death.get(rid)
        if d is not None:
            life[S].append(d[0] - born)
        fc = first_contact.get(rid)
        if fc is not None:
            r = rnd_at(fc)
            t_first[S].append(r - born)
            # distance from own king at first contact: use own position at last own turn before fc
            tus = [x for x in tl.turns_of.get(rid, []) if x.t0 <= fc]
            if tus:
                p = tus[-1].post
                ko = kp(c.first_king[S], r)
                if ko:
                    d_first[S].append(cheb(p[SX], p[SY], ko[0], ko[1]))

print('games', n, 'map sizes', collections.Counter(mapsz).most_common(6), 'initial king distance (cheb): mean %.1f min %d max %d' % (
    statistics.mean(kingdist), min(kingdist), max(kingdist)))
for k in ("grab within 4 of the VICTIM's king", "grab within 4 of the GRABBER's king", "grab on the victim's half (closer to victim king)",
          'victim spawned <=3 rounds ago'):
    print(tab.share(k, 'grab'))
def q(a, p):
    a = sorted(a)
    return a[min(len(a) - 1, int(p * len(a)))]
for s in ('C', 'L'):
    print(s, 'rat lifetime (rounds, dead rats): mean %.1f median %d p25 %d p75 %d' % (statistics.mean(life[s]), q(life[s], .5), q(life[s], .25), q(life[s], .75)),
          '| rounds from spawn to first enemy contact: mean %.1f median %d p25 %d' % (statistics.mean(t_first[s]), q(t_first[s], .5), q(t_first[s], .25)),
          '| dist to own king at first contact: mean %.1f median %d; <=3: %.0f%%' % (
              statistics.mean(d_first[s]), q(d_first[s], .5), 100 * sum(1 for x in d_first[s] if x <= 3) / len(d_first[s])))
