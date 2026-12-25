#!/usr/bin/env python3
"""Check the fast engine against the official one on this machine: same games, byte-identical replays.
usage (from the arena folder):
  python fastcheck.py NEW OLD        compare out/NEW with out/OLD: every replay's md5, winner and round
Typical check after installing: run a batch that was already run on the official engine, under a new name, e.g.
  python arena.py batch littleclaw_v221c v52_ThisGuy fchk_s25_c s20
  python fastcheck.py fchk_s25_c s25_c
"""
import os, sys, hashlib, glob

HERE = os.path.dirname(os.path.abspath(__file__))


def md5(p):
    h = hashlib.md5()
    with open(p, 'rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()


def results(name):
    r = {}
    p = os.path.join(HERE, 'out', name, 'results.txt')
    if os.path.exists(p):
        for l in open(p, encoding='utf-8'):
            x = l.split()
            if len(x) >= 5:
                r[(x[0], x[1], x[2])] = (x[3], x[4])
    return r


def main():
    if len(sys.argv) < 3:
        print(__doc__); return
    new, old = sys.argv[1], sys.argv[2]
    rn, ro = results(new), results(old)
    same = diff = 0
    for p in sorted(glob.glob(os.path.join(HERE, 'out', new, '*.bc26'))):
        name = os.path.basename(p)
        q = os.path.join(HERE, 'out', old, name)
        if not os.path.exists(q):
            print('ONLY IN %s: %s' % (new, name)); continue
        ok = md5(p) == md5(q)
        same += ok; diff += not ok
        a, b, m = name[:-5].split('-vs-')[0], name[:-5].split('-vs-')[1].split('-on-')[0], name[:-5].split('-on-', 1)[1]
        print('%-9s %-62s new %s  old %s' % ('IDENTICAL' if ok else 'DIFFERENT', name, ' r'.join(rn.get((a, b, m), ('?', '?'))),
                                              ' r'.join(ro.get((a, b, m), ('?', '?')))))
    print('identical %d, different %d' % (same, diff))
    print('VERDICT: fast engine gives the same games as the official one' if diff == 0 and same else 'VERDICT: NOT the same, do not use the fast engine')


if __name__ == '__main__':
    main()
