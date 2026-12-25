import sys, random
from common import *
from local import *
random.seed(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
side = sys.argv[1]
cs = load_ctx(filt=sys.argv[3] if len(sys.argv) > 3 else 'lo01')
out = []
for c in cs:
    tl = c.tl; g = c.g
    dirt = {(x, y) for y, row in g.rows.items() for x, ch in enumerate(row) if ch == '%'}
    for tu in tl.turns:
        if tu.type != BABY or c.side[tu.id] != side:
            continue
        pre = tu.pre
        if pre[SSTAT] != 'free' or pre[SCARRYING] is not None or pre[SACD] >= 20 or pre[SMCD] >= 20:
            continue
        me = (pre[SX], pre[SY])
        pw = tu.pre_world
        en = [(rid, s) for rid, s in pw.items() if s[SSTAT] == 'free' and tl.info[rid][1] == BABY and c.side[rid] not in (side, 'N')
              and cheb(s[SX], s[SY], me[0], me[1]) <= 2]
        if not en:
            continue
        occ = set()
        for rid, s in pw.items():
            if s[SSTAT] != 'free':
                continue
            typ = tl.info[rid][1]
            rr = 1 if typ == KING else 0
            for dx in range(-rr, rr + 1):
                for dy in range(-rr, rr + 1):
                    occ.add((s[SX] + dx, s[SY] + dy))
        myhp = tl.hp_before(tu.id, tu.t0)
        standing = any(cheb(s[SX], s[SY], me[0], me[1]) == 1 and (not can_see(s[SX], s[SY], s[SDIR], me[0], me[1]) or tl.hp_before(rid, tu.t0) < myhp) for rid, s in en)
        if standing:
            continue
        opts = []
        for d in range(1, 9):
            dx, dy = DIRV[d]
            P = (me[0] + dx, me[1] + dy)
            if g.wall(P[0], P[1]) or P in dirt or P in occ:
                continue
            for rid, s in en:
                if cheb(s[SX], s[SY], P[0], P[1]) == 1 and cheb(s[SX], s[SY], me[0], me[1]) == 2:
                    blind = not can_see(s[SX], s[SY], s[SDIR], P[0], P[1])
                    hp = tl.hp_before(rid, tu.t0) < myhp
                    if blind or hp:
                        opts.append((ARROW[d], 'blind' if blind else 'hp', tl.hp_before(rid, tu.t0)))
        if not opts:
            continue
        grabbed = any(a[0] == 'NAP' for a in tu.acts)
        out.append((c, tu, opts, grabbed))
want = sys.argv[4] if len(sys.argv) > 4 else 'miss'
sel = [o for o in out if (not o[3]) == (want == 'miss')]
random.shuffle(sel)
for c, tu, opts, grabbed in sel[:int(sys.argv[5]) if len(sys.argv) > 5 else 8]:
    print('---- %s round %d rat %d hp %d  bc %d  options %s' % (c.g.name[-8:], tu.rnd, tu.id, c.tl.hp_before(tu.id, tu.t0), tu.bc, opts[:4]))
    print(view(c, tu))
    print('   did:', what(c, tu))
