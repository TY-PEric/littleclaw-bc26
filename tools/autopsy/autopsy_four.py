# autopsy_four.py: four-way table per 50-round segment on the maps where a reference run exists (Little Claw v23, 12-22):
#   ours | the opponent vs us || reference team | the opponent vs the reference,  and the value swing per segment for us and
#   for the reference (swing value = delivered + 40 x baby rats + 300 x kings, own minus the opponent's).
# usage: python -I autopsy_four.py OURS OUR_DUMPS_DIR REF_DUMPS_DIR [--refname awubot] [--segs 8]
#   the dump folders hold ReplayDump .log files (autopsy23.py makes them from .bc26 replays into <folder>\dumps).
import sys, os, glob
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import autopsy23 as a


def main():
    argv = sys.argv[1:]
    refname, nseg = 'awubot', 8
    rest = []
    while argv:
        x = argv.pop(0)
        if x == '--refname': refname = argv.pop(0)
        elif x == '--segs': nseg = int(argv.pop(0))
        else: rest.append(x)
    if len(rest) < 3:
        print('usage: python -I autopsy_four.py OURS OUR_DUMPS_DIR REF_DUMPS_DIR [--refname awubot] [--segs 8]'); return
    who, od, rd = rest[0], rest[1], rest[2]
    G = a.run_all(sorted(glob.glob(os.path.join(od, '*.log'))), who, 50, 0, 4, None)
    R = a.run_all(sorted(glob.glob(os.path.join(rd, '*.log'))), refname, 50, 0, 4, None)
    RM = {(g['map'], g['side']): g for g in R}
    M = [g for g in G if (g['map'], g['side']) in RM]
    if not M:
        print('no matched games'); return
    keys = ['inc', 'pick', 'rats', 'lost', 'spawn', 'grab', 'throw', 'bite', 'kHp', 'idle', 'cov', 'mines', 'catD', 'rtrap']
    print('%d matched games: ours | opp vs us || %s | opp vs %s   (means over games still running in both)' % (len(M), refname, refname))
    print('%-9s %3s ' % ('rounds', 'n') + ' '.join('%17s' % k for k in keys))
    for s in range(nseg):
        both = [g for g in M if s < len(g['segs']) and s < len(RM[(g['map'], g['side'])]['segs'])]
        if not both: break
        cells = []
        for k in keys:
            u = sum(g['segs'][s]['us'][k] for g in both) / len(both)
            t = sum(g['segs'][s]['them'][k] for g in both) / len(both)
            cu = sum(RM[(g['map'], g['side'])]['segs'][s]['us'][k] for g in both) / len(both)
            ct = sum(RM[(g['map'], g['side'])]['segs'][s]['them'][k] for g in both) / len(both)
            cells.append('%d|%d||%d|%d' % (round(u), round(t), round(cu), round(ct)))
        print('r%-3d-%-4d %3d ' % (s * 50 + 1, (s + 1) * 50, len(both)) + ' '.join('%17s' % c for c in cells))
    print()
    for s in range(nseg):
        both = [g for g in M if s < len(g['segs']) and s < len(RM[(g['map'], g['side'])]['segs'])]
        if not both: break
        def avg(src, k):
            return sum((g if src == 0 else RM[(g['map'], g['side'])])['segs'][s][k] for g in both) / len(both)
        print('r%d-%d swing ours %+d (inc %+d rats %+d kings %+d) | %s %+d (inc %+d rats %+d kings %+d)' % (
            s * 50 + 1, (s + 1) * 50, avg(0, 'swing'), avg(0, 'sw_inc'), avg(0, 'sw_rats'), avg(0, 'sw_kings'), refname,
            avg(1, 'swing'), avg(1, 'sw_inc'), avg(1, 'sw_rats'), avg(1, 'sw_kings')))


if __name__ == '__main__':
    main()
