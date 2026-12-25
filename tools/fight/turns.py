"""Turn-level reconstruction on top of lib.World, with an exact-as-possible HP ledger.

build(game) -> Timeline
  .turns            list of Turn (one per robot own-turn, global order)
  .by_round[rnd]    list of Turn
  .info[rid]        (team, type, born_round)
  .hp_before(rid,t) HP of robot just before record index t
  .grabs/.throws/.trapsets/.trigs/.bites   event lists (dicts)
Global time index t = index of the record in the whole game.

Damage ledger kinds: bite, thrown (collision of the thrown rat itself), land (10 on landing),
hitby (robot that a thrown rat crashed into; the engine records no action for it), trap (50),
scratch (cat, 20).
"""
import bisect
from lib import *


class Turn:
    __slots__ = ('rnd', 't0', 't1', 'id', 'team', 'type', 'pre', 'post', 'mid', 'acts', 'pre_world', 'bc', 'rec', 'idx')

    def moved(self):
        """(dx,dy) own displacement this turn, only meaningful if free before and after."""
        return (self.post[0] - self.pre[0], self.post[1] - self.pre[1])


# snapshot tuple layout (RState.snap)
SX, SY, SDIR, SHP, SSTAT, SCARRIER, SCARRYING, SACD, SMCD, STCD, SCH = range(11)


class Timeline:
    def __init__(self, game):
        self.g = game
        self.turns = []
        self.by_round = {}
        self.info = {}
        self.obs = {}          # rid -> ([t...], [hp...])
        self.dmg = {}          # victim rid -> list of [t, amt, kind, src, exact]
        self.death = {}        # rid -> (rnd, t, actor)
        self.grabs = []
        self.throws = []
        self.trapsets = []
        self.trigs = []
        self.bites = []
        self.spawn_ev = []
        self.turn_of = {}      # (rid, rnd) -> Turn
        self.turns_of = {}     # rid -> list of Turn (own turns in order)

    def hp_before(self, rid, t):
        ob = self.obs.get(rid)
        if not ob:
            return None
        ts, hs = ob
        i = bisect.bisect_left(ts, t) - 1
        if i < 0:
            return hs[0]
        hp = hs[i]
        t_obs = ts[i]
        for d in self.dmg.get(rid, ()):
            if t_obs < d[0] < t:
                hp -= d[1]
        return hp

    def side(self, rid):
        return self.info[rid][0]

    def dmg_by_kind(self, rid, t=None):
        out = {}
        for d in self.dmg.get(rid, ()):
            if t is not None and d[0] >= t:
                continue
            out[d[2]] = out.get(d[2], 0) + (d[1] or 0)
        return out


def build(game, keep_world=True):
    tl = Timeline(game)
    w = World(game)
    for rid, r in w.R.items():
        tl.info[rid] = (r.team, r.type, 0)
        tl.obs[rid] = ([-1], [r.hp])
    pending = {}
    flydir = {}        # thrown rat id -> (dir, thrower id, throw event)
    open_grab = {}     # captive id -> grab event
    last_mid = None
    t = 0
    for rec in w.iterate():
        R = w.R
        a = R.get(rec.id)
        if a is None:
            t += 1
            continue
        if rec.kind == 'throw_mid':
            pending[rec.id] = ({rid: r.snap() for rid, r in R.items() if r.alive} if keep_world else None, a.snap(), t, rec)
            last_mid = rec
        if rec.kind == 'thrown_snap' and last_mid is not None:
            flydir[rec.id] = {'dir': last_mid.dir, 'src': last_mid.id, 'ev': None, 'imp': [], 'trap': None}
        tu = None
        if rec.kind == 'own':
            tu = Turn()
            tu.rnd = rec.rnd
            tu.id = rec.id
            tu.team = a.team
            tu.type = a.type
            tu.rec = rec
            if rec.id in pending:
                tu.pre_world, tu.pre, tu.t0, tu.mid = pending.pop(rec.id)
                tu.acts = list(tu.mid.acts) + list(rec.acts)
            else:
                tu.pre_world = {rid: r.snap() for rid, r in R.items() if r.alive} if keep_world else None
                tu.pre = a.snap()
                tu.t0 = t
                tu.mid = None
                tu.acts = list(rec.acts)
            tu.t1 = t
            tu.bc = rec.bc
        # ---- events (world is in pre-record state) ----
        prev_release = None
        for ai, act in enumerate(rec.acts):
            k = act[0]
            if k == 'BITE':
                v = R.get(act[1])
                tl.dmg.setdefault(act[1], []).append([t, None, 'bite', rec.id, False])
                tl.bites.append({'t': t, 'rnd': rec.rnd, 'src': rec.id, 'tgt': act[1],
                                 'src_pre': a.snap(), 'src_post': (rec.x, rec.y, rec.dir),
                                 'tgt_snap': v.snap() if v is not None else None, 'turn': tu})
            elif k == 'DMG':
                vid = act[1]
                amt = act[2]
                fd = flydir.get(vid)
                if amt >= 18:
                    # collision of a thrown rat: obstacle is the next cell along the flight direction
                    tl.dmg.setdefault(vid, []).append([t, amt, 'thrown', fd['src'] if fd else None, True])
                    imp = {'t': t, 'rnd': rec.rnd, 'amt': amt, 'kind': 'hit', 'cell': (rec.x, rec.y), 'what': '?', 'hit_id': None}
                    if fd is not None and vid == rec.id:
                        dx, dy = DIRV[fd['dir']]
                        ox, oy = rec.x + dx, rec.y + dy
                        occ = w.occ()
                        hid = occ.get((ox, oy))
                        if hid is not None and hid != vid:
                            imp['what'] = 'robot'
                            imp['hit_id'] = hid
                            imp['hit_snap'] = R[hid].snap()
                            tl.dmg.setdefault(hid, []).append([t, amt, 'hitby', fd['src'], True])
                        elif game.wall(ox, oy):
                            imp['what'] = 'wall'
                        elif (ox, oy) in w.dirt:
                            imp['what'] = 'dirt'
                        else:
                            imp['what'] = 'flying'
                        imp['obst'] = (ox, oy)
                    if fd is not None:
                        fd['imp'].append(imp)
                else:
                    tl.dmg.setdefault(vid, []).append([t, amt, 'land', fd['src'] if fd else None, True])
                    if fd is not None:
                        fd['imp'].append({'t': t, 'rnd': rec.rnd, 'amt': amt, 'kind': 'land', 'cell': (rec.x, rec.y),
                                          'what': 'ground', 'hit_id': None})
            elif k == 'SCRATCH':
                o = w.occ()
                vid = o.get((act[1], act[2]))
                if vid is not None:
                    tl.dmg.setdefault(vid, []).append([t, 20, 'scratch', rec.id, True])
            elif k == 'TRIG':
                # victim: the robot of this record, unless the trigger directly follows the release of a
                # carried robot (drop / rescue), in which case the dropped robot took it
                victim = rec.id
                if prev_release is not None and prev_release[0] == ai - 1 and prev_release[1] != rec.id:
                    victim = prev_release[1]
                placed = None
                for key, val in w.traps.items():
                    if key[0] == act[1] and key[1] == act[2] and key[2] != act[3]:
                        placed = val
                ev = {'t': t, 'rnd': rec.rnd, 'actor': rec.id, 'victim': victim, 'x': act[1], 'y': act[2], 'team': act[3],
                      'kind': rec.kind, 'placed': placed, 'turn': tu,
                      'how': 'move' if (victim == rec.id and rec.kind == 'own' and R[rec.id].status == 'free') else 'land'}
                tl.trigs.append(ev)
                if len(act) < 5 or act[4] != 'CAT':
                    tl.dmg.setdefault(victim, []).append([t, 50, 'trap', placed[1] if placed else None, True])
                fd = flydir.get(victim)
                if fd is not None and ev['how'] == 'land':
                    fd['trap'] = ev
                    if fd['ev'] is not None:
                        fd['ev']['trap'] = ev
            elif k == 'PTRAP':
                tl.trapsets.append({'t': t, 'rnd': rec.rnd, 'src': rec.id, 'x': act[1], 'y': act[2], 'team': act[3],
                                    'type': act[4] if len(act) > 4 else 'RAT', 'turn': tu, 'src_snap': a.snap(),
                                    'src_post': (rec.x, rec.y, rec.dir)})
            elif k == 'NAP':
                v = R.get(act[1])
                if v is not None and v.status == 'free' and act[1] != rec.id:
                    ev = {'t': t, 'rnd': rec.rnd, 'src': rec.id, 'tgt': act[1], 'turn': tu,
                          'tgt_snap': v.snap(), 'src_pre': a.snap(), 'src_post': (rec.x, rec.y, rec.dir),
                          'swap': (a.status == 'carried'), 'end': None, 'tgt_carrying': v.carrying}
                    tl.grabs.append(ev)
                    open_grab[act[1]] = ev
                    # a grabbed carrier drops its own captive: that captive's grab ends as 'rescued'
                    if v.carrying is not None and v.carrying in open_grab:
                        og = open_grab.pop(v.carrying)
                        og['end'] = ('rescued', t, rec.rnd, rec.id)
                elif v is not None and v.status in ('carried', 'flying'):
                    prev_release = (ai, act[1])
                    if rec.kind == 'thrown_snap' and rec.id == act[1]:
                        # impact inside the throw turn: the THROW action (next record) closes the grab
                        continue
                    og = open_grab.pop(act[1], None)
                    if og is not None and og['end'] is None:
                        if rec.id == act[1]:
                            car = R.get(og['src'])
                            if car is not None and not car.alive:
                                og['end'] = ('carrier_dead_drop', t, rec.rnd, None)
                            else:
                                og['end'] = ('wriggle', t, rec.rnd, None)
                        elif rec.id == og['src']:
                            og['end'] = ('drop', t, rec.rnd, None)
                        else:
                            rest = rec.acts[ai + 1:]
                            if any(x[0] == 'NAP' and x[1] == og['src'] for x in rest):
                                og['end'] = ('carrier_grabbed', t, rec.rnd, rec.id)
                            elif any(x[0] == 'DIE' and x[1] == og['src'] for x in rest):
                                og['end'] = ('carrier_killed', t, rec.rnd, rec.id)
                            else:
                                og['end'] = ('released_other', t, rec.rnd, rec.id)
            elif k == 'THROW':
                ev = {'t': t, 'rnd': rec.rnd, 'src': rec.id, 'tgt': act[1], 'first': (act[2], act[3]),
                      'turn': tu, 'impacts': [], 'trap': None, 'dir': None, 'grab': None,
                      'src_at': None}
                fd = flydir.get(act[1])
                if fd is not None:
                    ev['dir'] = fd['dir']
                    ev['impacts'] = fd['imp']
                    ev['trap'] = fd['trap']
                    fd['ev'] = ev
                if tu is not None and tu.mid is not None:
                    ev['src_at'] = (tu.mid.x, tu.mid.y, tu.mid.dir)
                    # impacts that happened inside the thrown_snap record (already processed) are attached below
                og = open_grab.pop(act[1], None)
                if og is not None:
                    og['end'] = ('throw', t, rec.rnd, None)
                    og['throw'] = ev
                    ev['grab'] = og
                tl.throws.append(ev)
            elif k == 'SPAWN':
                tl.spawn_ev.append({'t': t, 'rnd': rec.rnd, 'src': rec.id, 'id': act[1], 'team': act[2],
                                    'x': act[4], 'y': act[5], 'dir': act[6] if len(act) > 6 else 0})
            elif k == 'DIE':
                tl.death.setdefault(act[1], (rec.rnd, t, rec.id))
                if not (rec.kind == 'thrown_snap' and rec.id == act[1]):
                    og = open_grab.pop(act[1], None)
                    if og is not None and og['end'] is None:
                        og['end'] = ('captive_died', t, rec.rnd, rec.id)
                # carrier died: its captive's grab ends
                d = R.get(act[1])
                if d is not None and d.carrying is not None and d.carrying in open_grab:
                    og = open_grab.pop(d.carrying)
                    if og['end'] is None:
                        og['end'] = ('carrier_died', t, rec.rnd, rec.id)
        w.apply(rec)
        ts, hs = tl.obs.setdefault(rec.id, ([-1], [100]))
        ts.append(t)
        hs.append(rec.hp)
        for act in rec.acts:
            if act[0] == 'SPAWN':
                nr = w.R[act[1]]
                tl.info[act[1]] = (nr.team, nr.type, rec.rnd)
                tl.obs[act[1]] = ([t], [nr.hp])
        if tu is not None:
            tu.post = a.snap()
            tu.idx = len(tl.turns)
            tl.turns.append(tu)
            tl.by_round.setdefault(rec.rnd, []).append(tu)
            tl.turn_of[(rec.id, rec.rnd)] = tu
            tl.turns_of.setdefault(rec.id, []).append(tu)
        t += 1
    tl.T = t
    for rnd, ids in game.died.items():
        for rid in ids:
            tl.death.setdefault(rid, (rnd, None, None))
            og = open_grab.pop(rid, None)
            if og is not None and og['end'] is None:
                og['end'] = ('captive_disint', None, rnd, None)
    tl.world = w
    _reconcile(tl)
    return tl


def _reconcile(tl):
    """Fill bite damages from HP observations: within each observation interval the unexplained
    drop is split evenly over the bites of that interval (each bite >= 10)."""
    for rid, evs in tl.dmg.items():
        ob = tl.obs.get(rid)
        if not ob:
            continue
        ts, hs = ob
        evs.sort(key=lambda e: e[0])
        j = 0
        n = len(evs)
        for i in range(1, len(ts)):
            lo, hi = ts[i - 1], ts[i]
            grp = []
            while j < n and evs[j][0] <= hi:
                if evs[j][0] > lo:
                    grp.append(evs[j])
                j += 1
            if not grp:
                continue
            drop = hs[i - 1] - hs[i]
            known = sum(e[1] for e in grp if e[1] is not None)
            bites = [e for e in grp if e[1] is None]
            if not bites:
                continue
            rem = drop - known
            base = rem // len(bites) if rem > 0 else 10
            extra = rem - base * len(bites) if rem > 0 else 0
            for bi, e in enumerate(bites):
                e[1] = base + (1 if bi < extra else 0)
                e[4] = (len(bites) == 1)
        # bites after the last observation (victim died before acting again)
        for e in evs:
            if e[1] is None:
                e[1] = 10
