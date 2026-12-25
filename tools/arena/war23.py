#!/usr/bin/env python3
"""war23.py: did a game leave cooperation, when, and who bit first (2026-12-22, v23).
Reads ReplayDump text dumps (*.log). A war event = a BITE or NAP of one team's rat or king on the other team's unit.
usage: python -I war23.py OURS DIR [DIR ...] [--maps a,b]
Prints per game: map, our side, result, end round and type, first war event (round, who), our and their bites on
the other team in the whole game."""
import sys, os, glob

def scan(path, ours):
    team, name = {}, {}
    first, who, bites = None, None, {1: 0, 2: 0}
    mp, end = None, None
    for l in open(path, encoding='utf-8', errors='replace'):
        p = l.split()
        if not p: continue
        if p[0] == 'TEAMNAME': name[int(p[1])] = p[2]
        elif p[0] == 'MAP': mp = p[1]
        elif p[0] == 'BODY': team[int(p[1])] = int(p[2])
        elif p[0] == 'E' and len(p) >= 5:
            if p[3] == 'SPAWN': team[int(p[4])] = int(p[5])
            elif p[3] in ('BITE', 'NAP'):
                a, t = team.get(int(p[2]), 0), team.get(int(p[4]), 0)
                if a and t and a != t:
                    bites[a] += 1
                    if first is None: first, who = int(p[1]), a
        elif p[0] == 'END': end = (int(p[1]), int(p[2]), int(p[3]))
    us = 1 if name.get(1, '').startswith(ours) else 2 if name.get(2, '').startswith(ours) else 0
    return mp, us, first, who, bites, end

def main():
    a = sys.argv[1:]; maps = None
    if '--maps' in a: i = a.index('--maps'); maps = set(a[i + 1].split(',')); a = a[:i] + a[i + 2:]
    ours, dirs = a[0], a[1:]
    print('%-26s %-4s %-3s %5s %4s %8s %-5s %7s %7s' % ('map', 'side', 'res', 'end', 'type', 'war_from', 'by', 'ourbite', 'theirs'))
    for d in dirs:
        for f in sorted(glob.glob(os.path.join(d, '*.log'))):
            if ours not in os.path.basename(f): continue
            mp, us, first, who, bites, end = scan(f, ours)
            if not us or (maps and mp not in maps): continue
            res = '?' if not end else ('W' if end[0] == us else 'L')
            print('%-26s %-4s %-3s %5s %4s %8s %-5s %7d %7d' % (mp, 'A' if us == 1 else 'B', res, end[2] if end else '?', end[1] if end else '?',
                  first if first else 'never', ('us' if who == us else 'them') if who else '-', bites[us], bites[3 - us]))

main()
