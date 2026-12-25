"""Replay dump (ReplayDump2 format) parser and turn-by-turn world reconstruction.

Coordinates: x east, y north. Direction ordinals as written by the engine:
0 centre, 1 W, 2 SW, 3 S, 4 SE, 5 E, 6 NE, 7 N, 8 NW.
"""
import math
import os

DIRV = {0: (0, 0), 1: (-1, 0), 2: (-1, -1), 3: (0, -1), 4: (1, -1), 5: (1, 0), 6: (1, 1), 7: (0, 1), 8: (-1, 1)}
VDIR = {v: k for k, v in DIRV.items()}
ARROW = {0: '·', 1: '←', 2: '↙', 3: '↓', 4: '↘', 5: '→', 6: '↗', 7: '↑', 8: '↖'}
DNAME = {0: 'C', 1: 'W', 2: 'SW', 3: 'S', 4: 'SE', 5: 'E', 6: 'NE', 7: 'N', 8: 'NW'}

BABY, KING, CAT = 1, 2, 3


def can_see(px, py, d, tx, ty, r2=20, theta=90.0):
    """Engine MapLocation.isWithinDistanceSquared(loc, r2, dir, theta)."""
    if px == tx and py == ty:
        return True
    dx = tx - px
    dy = ty - py
    if dx * dx + dy * dy > r2:
        return False
    if d == 0:
        return True
    fx, fy = DIRV[d]
    c = (fx * dx + fy * dy) / math.sqrt((dx * dx + dy * dy) * (fx * fx + fy * fy))
    c = max(-1.0, min(1.0, c))
    half = math.degrees(abs(math.acos(c)))
    return half - 1e-3 <= theta / 2


def dist2(ax, ay, bx, by):
    return (ax - bx) ** 2 + (ay - by) ** 2


def cheb(ax, ay, bx, by):
    return max(abs(ax - bx), abs(ay - by))


def dir_to(ax, ay, bx, by):
    """Engine MapLocation.directionTo: nearest of 8 directions (ordinal)."""
    dx = bx - ax
    dy = by - ay
    if dx == 0 and dy == 0:
        return 0
    if abs(dx) >= 2.414 * abs(dy):
        return 5 if dx > 0 else 1
    if abs(dy) >= 2.414 * abs(dx):
        return 7 if dy > 0 else 3
    if dx > 0:
        return 6 if dy > 0 else 4
    return 8 if dy > 0 else 2


class Rec:
    __slots__ = ('rnd', 'seq', 'id', 'x', 'y', 'hp', 'ch', 'mcd', 'acd', 'tcd', 'dir', 'coop', 'bc', 'acts', 'kind', '_applied')

    def __init__(self, rnd, seq, f):
        self.rnd = rnd
        self.seq = seq
        self.id = int(f[2])
        self.x = int(f[3])
        self.y = int(f[4])
        self.hp = int(f[5])
        self.ch = int(f[6])
        self.mcd = int(f[7])
        self.acd = int(f[8])
        self.tcd = int(f[9])
        self.dir = int(f[10])
        self.coop = int(f[11])
        self.bc = int(f[12]) if len(f) > 12 else 0
        self.acts = []
        self.kind = 'own'
        self._applied = False


class RState:
    """Mutable state of one robot while replaying."""
    __slots__ = ('id', 'team', 'type', 'x', 'y', 'dir', 'hp', 'ch', 'mcd', 'acd', 'tcd', 'alive', 'born',
                 'status', 'carrier', 'carrying', 'last_grabber', 'died', 'last_own_rnd')

    def __init__(self, rid, team, typ, x, y, d, born):
        self.id = rid
        self.team = team
        self.type = typ
        self.x = x
        self.y = y
        self.dir = d
        self.hp = {BABY: 100, KING: 600, CAT: 4000}.get(typ, 100)
        self.ch = 0
        self.mcd = 10
        self.acd = 10
        self.tcd = 10
        self.alive = True
        self.born = born
        self.status = 'free'   # free | carried | flying
        self.carrier = None
        self.carrying = None
        self.last_grabber = None
        self.died = None
        self.last_own_rnd = None

    def snap(self):
        return (self.x, self.y, self.dir, self.hp, self.status, self.carrier, self.carrying, self.acd, self.mcd, self.tcd, self.ch)


class Game:
    def __init__(self, path):
        self.path = path
        self.name = os.path.basename(path)[:-4]
        self.teamname = {}
        self.rows = {}
        self.W = self.H = 0
        self.bodies = []
        self.rounds = {}     # rnd -> list[Rec]
        self.died = {}       # rnd -> list[id]
        self.teaminfo = {}   # (rnd, team) -> tuple
        self.end = None
        self._parse()
        self.maxround = max(self.rounds) if self.rounds else 0

    def _parse(self):
        cur = None
        seq = 0
        with open(self.path, encoding='utf-8', errors='replace') as fh:
            for line in fh:
                f = line.rstrip('\n').split(' ')
                k = f[0]
                if k == 'T':
                    rnd = int(f[1])
                    lst = self.rounds.setdefault(rnd, [])
                    cur = Rec(rnd, len(lst), f)
                    lst.append(cur)
                elif k == 'E':
                    rnd = int(f[1])
                    kind = f[3]
                    if kind == 'DIED':
                        self.died.setdefault(rnd, []).append(int(f[4]))
                    elif kind == 'IND':
                        cur.acts.append(('IND', ' '.join(f[4:])))
                    else:
                        args = []
                        for a in f[4:]:
                            try:
                                args.append(int(a))
                            except ValueError:
                                args.append(a)
                        cur.acts.append((kind,) + tuple(args))
                elif k == 'TEAM':
                    self.teaminfo[(int(f[1]), int(f[2]))] = tuple(int(v) for v in f[3:])
                elif k == 'TEAMNAME':
                    self.teamname[int(f[1])] = f[2]
                elif k == 'MAP':
                    self.mapname = f[1]
                    self.W = int(f[2])
                    self.H = int(f[3])
                    self.sym = int(f[4])
                elif k == 'ROW':
                    self.rows[int(f[1])] = f[2]
                elif k == 'BODY':
                    self.bodies.append(tuple(int(v) for v in f[1:]))
                elif k == 'END':
                    self.end = (int(f[1]), int(f[2]), int(f[3]))

    def team_of(self, name_part):
        for t, n in self.teamname.items():
            if name_part in n:
                return t
        return None

    def wall(self, x, y):
        if x < 0 or y < 0 or x >= self.W or y >= self.H:
            return True
        return self.rows[y][x] == '#'


class World:
    """Replays a Game record by record. Call step() per record via iterate()."""

    def __init__(self, game):
        self.g = game
        self.R = {}
        self.dirt = set()
        self.traps = {}      # (x,y,team) -> (round placed, placer id)
        for y, row in game.rows.items():
            for x, c in enumerate(row):
                if c == '%':
                    self.dirt.add((x, y))
        for b in game.bodies:
            rid, team, typ, x, y = b[:5]
            d = b[5] if len(b) > 5 else 0
            self.R[rid] = RState(rid, team, typ, x, y, d, 0)

    def passable(self, x, y):
        return not self.g.wall(x, y) and (x, y) not in self.dirt

    def occ(self):
        """Map cell -> robot id for robots on the ground (not carried, not flying)."""
        o = {}
        for r in self.R.values():
            if not r.alive or r.status != 'free':
                continue
            if r.type == KING:
                for dx in (-1, 0, 1):
                    for dy in (-1, 0, 1):
                        o[(r.x + dx, r.y + dy)] = r.id
            elif r.type == CAT:
                for dx in (0, 1):
                    for dy in (0, 1):
                        o[(r.x + dx, r.y + dy)] = r.id
            else:
                o[(r.x, r.y)] = r.id
        return o

    def classify(self, recs):
        """Mark record kinds within one round: own | throw_mid | thrown_snap | carried_snap."""
        n = len(recs)
        for i, rec in enumerate(recs):
            rec.kind = 'own'
        i = 0
        while i < n:
            rec = recs[i]
            if i + 2 < n and recs[i + 2].id == rec.id and any(a[0] == 'THROW' and a[1] == recs[i + 1].id for a in recs[i + 2].acts):
                rec.kind = 'throw_mid'
                recs[i + 1].kind = 'thrown_snap'
                i += 2
                continue
            i += 1
        # carried snapshots are resolved during replay (needs carrying state)

    def iterate(self):
        """Yield (rec, pre) where pre is dict id -> snapshot tuple before this record is applied.
        After the yield the record is applied to the world. Consumers that need the post state
        can read self.R after advancing, or use events returned by apply()."""
        g = self.g
        for rnd in sorted(g.rounds):
            recs = g.rounds[rnd]
            self.classify(recs)
            for i, rec in enumerate(recs):
                a = self.R.get(rec.id)
                # carried snapshot: previous record's robot carries this one and positions coincide
                if rec.kind == 'own' and i > 0 and a is not None and a.status == 'carried' and a.carrier == recs[i - 1].id \
                        and recs[i - 1].kind in ('own',) and not rec.acts and (rec.x, rec.y) == (recs[i - 1].x, recs[i - 1].y):
                    rec.kind = 'carried_snap'
                yield rec
                if not getattr(rec, '_applied', False):
                    self.apply(rec)
            for rid in g.died.get(rnd, []):
                r = self.R.get(rid)
                if r is not None and r.alive:
                    r.alive = False
                    r.died = rnd
                    self._release(r)

    def _release(self, r):
        """Robot r died/vanished: fix carry links."""
        if r.carrying is not None:
            c = self.R.get(r.carrying)
            if c is not None and c.carrier == r.id:
                c.carrier = None
                if c.status == 'carried':
                    c.status = 'free'
            r.carrying = None
        if r.carrier is not None:
            c = self.R.get(r.carrier)
            if c is not None and c.carrying == r.id:
                c.carrying = None
            r.carrier = None

    def apply(self, rec):
        R = self.R
        rec._applied = True
        a = R.get(rec.id)
        if a is None:
            return
        for act in rec.acts:
            k = act[0]
            if k == 'SPAWN':
                nid, team, typ, x, y = act[1:6]
                d = act[6] if len(act) > 6 else a.dir
                R[nid] = RState(nid, team, typ, x, y, d, rec.rnd)
            elif k == 'NAP':
                t = R.get(act[1])
                if t is None:
                    continue
                if t.status == 'free':
                    # grabbed by the actor (or swap: grabber becomes carried by its victim)
                    if act[1] == rec.id:
                        # self NAP while free: swapGrabber's first NAP (expand) is emitted for the
                        # carried robot, which is not free; so this is unexpected -> ignore
                        continue
                    t.status = 'carried'
                    t.carrier = rec.id
                    t.last_grabber = rec.id
                    a.carrying = t.id
                    if t.carrying is not None:
                        c = R.get(t.carrying)
                        if c is not None:
                            c.status = 'free'
                            c.carrier = None
                        t.carrying = None
                else:
                    # released: dropped / wriggled free / landed / hit / swap-expand
                    old = t.carrier
                    t.status = 'free'
                    t.carrier = None
                    if old is not None:
                        c = R.get(old)
                        if c is not None and c.carrying == t.id:
                            c.carrying = None
            elif k == 'THROW':
                t = R.get(act[1])
                if t is not None:
                    # thrown_snap record was already applied (position), mark flying unless it already landed
                    pass
                a.carrying = None
            elif k == 'DIG':
                self.dirt.discard((act[1], act[2]))
            elif k == 'PLACEDIRT':
                self.dirt.add((act[1], act[2]))
            elif k == 'PTRAP':
                self.traps[(act[1], act[2], act[3])] = (rec.rnd, rec.id, act[4] if len(act) > 4 else 'RAT')
            elif k in ('TRIG', 'RTRAP'):
                for key in list(self.traps):
                    if key[0] == act[1] and key[1] == act[2]:
                        # TRIG carries the triggering team; trap belongs to the other team
                        if k == 'RTRAP' and key[2] != act[3]:
                            continue
                        if k == 'TRIG' and key[2] == act[3]:
                            continue
                        del self.traps[key]
            elif k == 'KING':
                a.type = KING
            elif k == 'DIE':
                t = R.get(act[1])
                if t is not None and t.alive:
                    t.alive = False
                    t.died = rec.rnd
                    self._release(t)
        # state from the T line
        a.x, a.y, a.dir, a.hp, a.ch = rec.x, rec.y, rec.dir, rec.hp, rec.ch
        a.mcd, a.acd, a.tcd = rec.mcd, rec.acd, rec.tcd
        if rec.kind == 'thrown_snap':
            # flying unless a landing NAP for it is in this record
            landed = any(x[0] == 'NAP' and x[1] == rec.id for x in rec.acts)
            a.status = 'free' if landed else 'flying'
            if a.carrier is not None:
                c = R.get(a.carrier)
                if c is not None and c.carrying == a.id:
                    c.carrying = None
                a.carrier = None
        if rec.kind == 'own':
            a.last_own_rnd = rec.rnd
        if rec.hp <= 0 and a.alive and a.type != CAT:
            a.alive = False
            a.died = rec.rnd
            self._release(a)


def load_all(dirpath, filt=None):
    out = []
    for fn in sorted(os.listdir(dirpath)):
        if not fn.endswith('.log'):
            continue
        if filt and filt not in fn:
            continue
        out.append(Game(os.path.join(dirpath, fn)))
    return out
