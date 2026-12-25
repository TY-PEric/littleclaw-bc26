"""Within one own turn: did the rat act first and then step, or step first and then act?
And where did the step after the action go (hit and run)?
Order is inferred from geometry: an action needs adjacency (bite/grab), a first tile next to the
thrower (throw) or a trap cell within dist^2<=2 (trap); the mid-turn snapshot gives the throw cell.
"""
import collections
from common import *

ctxs = load_ctx()
N = len(ctxs)
T = Tab(N)
for c in ctxs:
    tl = c.tl
    acts = collections.defaultdict(list)   # turn idx -> list of (kind, order)
    def order(pre, post, ok_pre, ok_post):
        if (pre[0], pre[1]) == (post[0], post[1]):
            return 'still'
        if ok_pre and not ok_post:
            return 'act_then_move'
        if ok_post and not ok_pre:
            return 'move_then_act'
        return 'ambiguous'
    for e in tl.bites:
        tu = e['turn']
        if tu is None or tu.type != BABY or e['tgt_snap'] is None:
            continue
        tx, ty = e['tgt_snap'][SX], e['tgt_snap'][SY]
        if tl.info[e['tgt']][1] != BABY:
            continue
        o = order(tu.pre, tu.post, dist2(tu.pre[SX], tu.pre[SY], tx, ty) <= 2, dist2(tu.post[SX], tu.post[SY], tx, ty) <= 2)
        acts[tu.idx].append(('bite', o, tu))
    for e in tl.grabs:
        tu = e['turn']
        if tu is None or tu.type != BABY or c.side[e['src']] == c.side[e['tgt']]:
            continue
        tx, ty = e['tgt_snap'][SX], e['tgt_snap'][SY]
        o = order(tu.pre, tu.post, dist2(tu.pre[SX], tu.pre[SY], tx, ty) <= 2, dist2(tu.post[SX], tu.post[SY], tx, ty) <= 2)
        acts[tu.idx].append(('grab', o, tu))
    for e in tl.throws:
        tu = e['turn']
        if tu is None or tu.type != BABY or e['src_at'] is None:
            continue
        at = e['src_at']
        if (tu.pre[SX], tu.pre[SY]) == (tu.post[SX], tu.post[SY]):
            o = 'still'
        elif (at[0], at[1]) == (tu.pre[SX], tu.pre[SY]):
            o = 'act_then_move'
        elif (at[0], at[1]) == (tu.post[SX], tu.post[SY]):
            o = 'move_then_act'
        else:
            o = 'ambiguous'
        acts[tu.idx].append(('throw', o, tu))
    for e in tl.trapsets:
        tu = e['turn']
        if tu is None or tu.type != BABY or e.get('type') != 'RAT':
            continue
        o = order(tu.pre, tu.post, dist2(tu.pre[SX], tu.pre[SY], e['x'], e['y']) <= 2, dist2(tu.post[SX], tu.post[SY], e['x'], e['y']) <= 2)
        acts[tu.idx].append(('trap', o, tu))
    for idx, lst in acts.items():
        kind, o, tu = lst[0]
        s = c.side[tu.id]
        if tu.pre[SSTAT] != 'free' or tu.post[SSTAT] != 'free':
            continue
        T.add(kind + ' n', s)
        T.add(kind + ' ' + o, s)
        T.add('any n', s)
        T.add('any ' + o, s)
        # where did the step go relative to the nearest enemy rat (turn start positions)
        if o in ('act_then_move', 'move_then_act', 'ambiguous'):
            best = None
            for rid, sn in tu.pre_world.items():
                if c.side.get(rid) in (None, 'N', s) or tl.info[rid][1] != BABY or sn[SSTAT] != 'free':
                    continue
                if rid == tu.id:
                    continue
                d0 = cheb(tu.pre[SX], tu.pre[SY], sn[SX], sn[SY])
                if best is None or d0 < best[0]:
                    best = (d0, sn)
            # nearest enemy other than a grabbed target: compare distance before/after
            if best is not None and best[0] <= 4:
                d1 = cheb(tu.post[SX], tu.post[SY], best[1][SX], best[1][SY])
                tag = 'farther' if d1 > best[0] else ('closer' if d1 < best[0] else 'same')
                T.add(kind + ' ' + o + ' -> ' + tag, s)
                T.add('any ' + o + ' -> ' + tag, s)

print('per game, C | L')
for kind in ('bite', 'grab', 'throw', 'trap', 'any'):
    print('==', kind)
    print(T.row(kind + " n"))
    for o in ('still', 'act_then_move', 'move_then_act', 'ambiguous'):
        print(T.share(kind + " " + o, kind + " n"))
    for o in ('act_then_move', 'move_then_act'):
        for tag in ('farther', 'same', 'closer'):
            print(T.share(kind + " " + o + " -> " + tag, kind + " " + o))
