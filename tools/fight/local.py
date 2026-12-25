"""Local 7x7 view around a rat at the start of one of its turns (for reading examples)."""
from common import *


def view(c, tu, r=3, mark=None):
    tl = c.tl
    g = c.g
    me = (tu.pre[SX], tu.pre[SY])
    cells = {}
    for rid, s in tu.pre_world.items():
        if s[SSTAT] != 'free':
            continue
        typ = tl.info[rid][1]
        if typ == KING:
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    cells[(s[SX] + dx, s[SY] + dy)] = c.side[rid] + 'K'
        elif typ == CAT:
            for dx in (0, 1):
                for dy in (0, 1):
                    cells[(s[SX] + dx, s[SY] + dy)] = 'cat'
        else:
            hp = tl.hp_before(rid, tu.t0)
            lab = ('*' if rid == tu.id else '') + c.side[rid] + ARROW[s[SDIR]] + str(hp)
            if s[SCARRYING] is not None:
                lab += '+'
            cells[(s[SX], s[SY])] = lab
    out = []
    for y in range(me[1] + r, me[1] - r - 1, -1):
        row = ''
        for x in range(me[0] - r, me[0] + r + 1):
            cc = cells.get((x, y))
            if cc is None:
                cc = '##' if g.wall(x, y) else ('%%' if g.rows[y][x] == '%' else '.')
            row += '%-8s' % cc
        out.append(row)
    return '\n'.join(out)


def what(c, tu):
    parts = []
    pre, post = tu.pre, tu.post
    if (pre[SX], pre[SY]) != (post[SX], post[SY]) and post[SSTAT] == 'free':
        parts.append('move %s' % ARROW[VDIR.get((post[SX] - pre[SX], post[SY] - pre[SY]), 0)])
    if pre[SDIR] != post[SDIR]:
        parts.append('turn %s>%s' % (ARROW[pre[SDIR]], ARROW[post[SDIR]]))
    for a in tu.acts:
        if a[0] in ('BITE', 'NAP', 'THROW', 'PTRAP', 'TRIG'):
            parts.append(a[0] + (' ' + c.side.get(a[1], '?') if a[0] in ('BITE', 'NAP', 'THROW') else ' (%d,%d)' % (a[1], a[2])))
    return ', '.join(parts) or 'nothing'
