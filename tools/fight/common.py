"""Shared helpers for the measurement scripts."""
import collections
import os
from lib import *
from turns import *


class Ctx:
    """Per-game context: timeline + side labels."""

    def __init__(self, g):
        self.g = g
        self.tl = build(g)
        self.us = g.team_of('littleclaw')
        self.them = 3 - self.us
        tl = self.tl
        self.side = {}
        for rid, (team, typ, born) in tl.info.items():
            self.side[rid] = 'L' if team == self.us else ('C' if team == self.them else 'N')
        self.first_king = {}
        for rid, (team, typ, born) in tl.info.items():
            if typ == KING and born == 0:
                self.first_king[self.side[rid]] = rid
        self.death_cause = {}
        self._deaths()

    def typ(self, rid):
        return self.tl.info[rid][1]

    def _deaths(self):
        tl = self.tl
        g = self.g
        disint = {}
        for rnd, ids in g.died.items():
            for rid in ids:
                disint[rid] = rnd
        for rid, (rnd, t, actor) in tl.death.items():
            if tl.info[rid][1] == CAT:
                continue
            if rid in disint and t is None:
                self.death_cause[rid] = ('disint', rnd, None)
                continue
            evs = [e for e in tl.dmg.get(rid, ()) if e[0] <= t]
            last = evs[-1] if evs else None
            # hp just before the lethal record
            if last is not None and last[0] == t:
                self.death_cause[rid] = (last[2], rnd, last[3])
            else:
                # no damage in the lethal record: fed to a cat while flying, or crushed by a cat
                a_typ = tl.info.get(actor, (0, 0, 0))[1]
                if a_typ == CAT:
                    self.death_cause[rid] = ('cat', rnd, actor)
                elif actor == rid:
                    self.death_cause[rid] = ('catfed', rnd, None)
                else:
                    self.death_cause[rid] = ('other', rnd, actor)


def load_ctx(dirpath='../d2', filt=None):
    """Load every dump in dirpath (the FF_DUMPS environment variable overrides the folder)."""
    dirpath = os.environ.get('FF_DUMPS', dirpath)
    return [Ctx(g) for g in load_all(dirpath, filt)]


class Tab:
    """Counter keyed by (metric, side) with per-game averaging."""

    def __init__(self, ngames):
        self.n = ngames
        self.c = collections.Counter()

    def add(self, key, side, v=1):
        self.c[(key, side)] += v

    def get(self, key, side):
        return self.c.get((key, side), 0)

    def row(self, key, fmt='%8.1f', per_game=True):
        a = self.get(key, 'C')
        b = self.get(key, 'L')
        if per_game:
            a /= self.n
            b /= self.n
        return '%-52s C %s   L %s' % (key, fmt % a, fmt % b)

    def share(self, key, base, pct=True):
        out = []
        for s in ('C', 'L'):
            d = self.get(base, s)
            out.append('%5.1f%%' % (100.0 * self.get(key, s) / d) if d else '   n/a')
        return '%-52s C %s   L %s' % (key + ' / ' + base, out[0], out[1])
