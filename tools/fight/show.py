"""Turn-by-turn fight viewer.

usage: python3 show.py DUMP r0 r1 [x0 y0 x1 y1] [--all]
Prints, per round: the board at the start of the round and each rat's own turn in execution order.
Labels: L# = Little Claw rats, C# = champion rats (by spawn order), LK/CK kings.
"""
import sys
from lib import *
from turns import *


def labels(tl):
    g = tl.g
    us = g.team_of('littleclaw')
    lab = {}
    cnt = {}
    for rid in sorted(tl.info, key=lambda r: (tl.info[r][2], tl.obs[r][0][0])):
        team, typ, born = tl.info[rid]
        if typ == CAT:
            cnt['cat'] = cnt.get('cat', 0) + 1
            lab[rid] = 'cat%d' % cnt['cat']
            continue
        side = 'L' if team == us else 'C'
        if typ == KING and born == 0:
            lab[rid] = side + 'K'
            continue
        cnt[side] = cnt.get(side, 0) + 1
        lab[rid] = '%s%d' % (side, cnt[side])
    return lab, us


def board(tl, world_snap, traps, lab, x0, y0, x1, y1, typ_of):
    g = tl.g
    cells = {}
    for rid, s in world_snap.items():
        if s[SSTAT] != 'free':
            continue
        typ = typ_of(rid)
        if typ == KING:
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    cells[(s[SX] + dx, s[SY] + dy)] = ('[' + lab[rid][0] + 'K]') if (dx or dy) else lab[rid] + ARROW[s[SDIR]]
        elif typ == CAT:
            for dx in (0, 1):
                for dy in (0, 1):
                    cells[(s[SX] + dx, s[SY] + dy)] = 'cat'
        else:
            c = lab[rid] + ARROW[s[SDIR]]
            if s[SCARRYING] is not None:
                c += '*'
            cells[(s[SX], s[SY])] = c
    out = []
    hdr = '    ' + ''.join('%-6d' % x for x in range(x0, x1 + 1))
    out.append(hdr)
    for y in range(y1, y0 - 1, -1):
        row = '%3d ' % y
        for x in range(x0, x1 + 1):
            c = cells.get((x, y))
            if c is None:
                if g.wall(x, y):
                    c = '####'
                elif (x, y) in traps.get('dirt', ()):
                    c = '%%%%'
                elif (x, y) in traps.get('C', ()):
                    c = ' x'
                elif (x, y) in traps.get('L', ()):
                    c = ' o'
                else:
                    c = ' .'
            row += '%-6s' % c
        out.append(row)
    return '\n'.join(out)


def describe(tl, tu, lab, us):
    """One line describing a baby rat's own turn."""
    pre, post = tu.pre, tu.post
    L = lab.get
    me = L(tu.id)
    s = '%-4s' % me
    hp0 = tl.hp_before(tu.id, tu.t0)
    s += ' hp%-3d' % (hp0 if hp0 is not None else pre[SHP])
    parts = []
    if pre[SSTAT] == 'carried':
        parts.append('carried by %s' % L(pre[SCARRIER], '?'))
    elif pre[SSTAT] == 'flying':
        parts.append('in the air')
    else:
        dx, dy = post[SX] - pre[SX], post[SY] - pre[SY]
        if (dx or dy) and post[SSTAT] == 'free' and max(abs(dx), abs(dy)) == 1:
            trig = any(a[0] == 'TRIG' for a in tu.acts)
            cost = post[SMCD] - (30 if trig else max(0, pre[SMCD] - 10))
            kind = 'walks' if cost <= 13 else 'strafes'
            parts.append('(%d,%d) %s %s to (%d,%d)' % (pre[SX], pre[SY], kind, ARROW[VDIR[(dx, dy)]], post[SX], post[SY]))
        else:
            parts.append('(%d,%d) stays' % (pre[SX], pre[SY]))
        if post[SDIR] != pre[SDIR]:
            parts.append('turns %s->%s' % (ARROW[pre[SDIR]], ARROW[post[SDIR]]))
        else:
            parts.append('faces %s' % ARROW[post[SDIR]])
    for a in tu.acts:
        k = a[0]
        if k == 'BITE':
            hpv = tl.hp_before(a[1], tu.t0)
            d = [e for e in tl.dmg.get(a[1], []) if e[3] == tu.id and tu.t0 <= e[0] <= tu.t1 and e[2] == 'bite']
            parts.append('bites %s (%s-%s)' % (L(a[1], '?'), hpv, d[0][1] if d else '?'))
        elif k == 'NAP':
            parts.append('NAP:%s' % L(a[1], '?'))
        elif k == 'THROW':
            parts.append('throws %s, first tile (%d,%d)' % (L(a[1], '?'), a[2], a[3]))
        elif k == 'PTRAP':
            parts.append('places %s trap (%d,%d)' % ('rat' if a[4] == 'RAT' else 'cat', a[1], a[2]))
        elif k == 'TRIG':
            parts.append('steps on a trap (%d,%d)' % (a[1], a[2]))
        elif k == 'DMG':
            parts.append('%s hit by a thrown rat, -%d' % (L(a[1], '?'), a[2]))
        elif k == 'STUN':
            parts.append('%s stunned %d' % (L(a[1], '?'), a[2]))
        elif k == 'DIE':
            parts.append('%s dies' % L(a[1], '?'))
        elif k == 'SPAWN':
            parts.append('builds %s at (%d,%d)%s' % (L(a[1], '?'), a[4], a[5], ARROW[a[6]] if len(a) > 6 else ''))
        elif k == 'XFER':
            parts.append('delivers %d' % a[2])
        elif k == 'PICK':
            parts.append('picks up')
        elif k == 'IND':
            parts.append('{' + a[1][:60] + '}')
    s += ' ' + ' '.join(parts)
    s += '  →hp%d acd%d mcd%d' % (post[SHP], post[SACD], post[SMCD])
    return s


def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    path = args[0]
    r0, r1 = int(args[1]), int(args[2])
    g = Game(path)
    tl = build(g)
    lab, us = labels(tl)
    win = None
    if len(args) >= 7:
        win = tuple(int(v) for v in args[3:7])
    else:
        win = (0, 0, g.W - 1, g.H - 1)
    show_all = '--all' in sys.argv
    typ_now = {}

    # trap bookkeeping: replay trap sets / triggers by time
    trap_ev = []
    for e in tl.trapsets:
        trap_ev.append((e['t'], 'set', e['x'], e['y'], e['team']))
    for e in tl.trigs:
        trap_ev.append((e['t'], 'trig', e['x'], e['y'], e['team']))
    trap_ev.sort()
    print('# %s  us=team%d (%s)  them=%s' % (g.name, us, g.teamname[us], g.teamname[3 - us]))
    for rnd in range(r0, r1 + 1):
        tus = tl.by_round.get(rnd)
        if not tus:
            continue
        first = tus[0]
        traps = {'C': set(), 'L': set()}
        live = {}
        for (t, kind, x, y, team) in trap_ev:
            if t >= first.t0:
                break
            if kind == 'set':
                live[(x, y, team)] = 1
            else:
                for key in list(live):
                    if key[0] == x and key[1] == y and key[2] != team:
                        del live[key]
        for (x, y, team) in live:
            traps['L' if team == us else 'C'].add((x, y))
        kings = {rid for rid in first.pre_world if tl.info[rid][1] == KING}
        # robots that became king later keep BABY in info; detect via KING action is skipped for brevity
        ti = g.teaminfo
        la = ti.get((rnd - 1, us))
        lb = ti.get((rnd - 1, 3 - us))
        print('\n===== round %d  (end of last round, us: rats %s pool %s | champion: rats %s pool %s) =====' % (
            rnd, la[4] if la else '?', la[3] if la else '?', lb[4] if lb else '?', lb[3] if lb else '?'))
        print(board(tl, first.pre_world, traps, lab, win[0], win[1], win[2], win[3], lambda rid: tl.info[rid][1]))
        for tu in tus:
            if tu.type == CAT:
                continue
            x, y = tu.pre[SX], tu.pre[SY]
            px, py = tu.post[SX], tu.post[SY]
            inwin = (win[0] - 1 <= x <= win[2] + 1 and win[1] - 1 <= y <= win[3] + 1) or \
                    (win[0] - 1 <= px <= win[2] + 1 and win[1] - 1 <= py <= win[3] + 1)
            if not inwin and not show_all:
                continue
            if tu.type == KING or tl.info[tu.id][1] == KING:
                acts = [a for a in tu.acts if a[0] in ('SPAWN', 'BITE', 'DIE', 'NAP')]
                if not acts and not show_all:
                    continue
            print('  ' + describe(tl, tu, lab, us))


if __name__ == '__main__':
    main()
