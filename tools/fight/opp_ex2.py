import sys, random, collections
from common import *
from local import *
random.seed(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
side = sys.argv[1]
cs = load_ctx(filt=sys.argv[3] if len(sys.argv) > 3 else 'lo01')
want = sys.argv[4] if len(sys.argv) > 4 else 'move only'
out = []
ind = collections.Counter()
for c in cs:
    tl = c.tl; g = c.g
    for tu in tl.turns:
        if tu.type != BABY or c.side[tu.id] != side:
            continue
        pre = tu.pre
        if pre[SSTAT] != 'free' or pre[SCARRYING] is not None or pre[SACD] >= 20:
            continue
        me = (pre[SX], pre[SY])
        pw = tu.pre_world
        en = [(rid, s) for rid, s in pw.items() if s[SSTAT] == 'free' and tl.info[rid][1] == BABY and c.side[rid] not in (side, 'N')
              and cheb(s[SX], s[SY], me[0], me[1]) <= 1]
        if not en:
            continue
        myhp = tl.hp_before(tu.id, tu.t0)
        opts = []
        for rid, s in en:
            blind = not can_see(s[SX], s[SY], s[SDIR], me[0], me[1])
            hp = tl.hp_before(rid, tu.t0)
            if blind or hp < myhp:
                opts.append(('blind' if blind else 'hp', hp, 'carrying' if s[SCARRYING] is not None else ''))
        if not opts:
            continue
        grabbed = any(a[0] == 'NAP' for a in tu.acts)
        bit = any(a[0] == 'BITE' for a in tu.acts)
        trap = any(a[0] == 'PTRAP' for a in tu.acts)
        moved = (tu.post[SX], tu.post[SY]) != me
        w = 'grab' if grabbed else 'bite' if bit else 'trap' if trap else 'move only' if moved else 'nothing'
        inds = [a[1] for a in tu.acts if a[0] == 'IND']
        if w == want:
            out.append((c, tu, opts, inds))
            ind[(pre[SCH] > 0, tu.bc >= 17500, pre[STCD] >= 20)] += 1
print(len(out), ind.most_common(8))
random.shuffle(out)
for c, tu, opts, inds in out[:int(sys.argv[5]) if len(sys.argv) > 5 else 8]:
    print('---- %s round %d rat %d hp %d cheese %d bc %d acd %d mcd %d tcd %d options %s %s' % (
        c.g.name[:6] + c.g.name[-8:], tu.rnd, tu.id, c.tl.hp_before(tu.id, tu.t0), tu.pre[SCH], tu.bc, tu.pre[SACD], tu.pre[SMCD], tu.pre[STCD], opts[:4], inds[:1]))
    print(view(c, tu))
    print('   did:', what(c, tu))
