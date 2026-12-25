package battlecode.world;

import battlecode.common.Direction;
import battlecode.common.MapLocation;

/**
 * Lazy replacement for the cat path tables GameWorld builds in its constructor.
 *
 * The stock engine runs bfsFromTarget for every tile and both chiralities when a game starts
 * (2 x W*H breadth-first searches over W*H tiles, plus two (W*H)^2 Direction tables: about 100 MB
 * on a 60x60 map). Cats only ever ask for a few targets. This class computes the column for a
 * target the first time getBfsDir asks for it, with the same queue order, the same neighbour
 * order, the same 2x2 body test and the same walls, so every answer equals the stock table entry.
 */
public final class FastBfs {
    private static final Direction[] ORDER = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST,
            Direction.NORTHEAST, Direction.SOUTHEAST, Direction.SOUTHWEST, Direction.NORTHWEST};
    private static final Direction[] BODY = {Direction.CENTER, Direction.NORTH, Direction.NORTHEAST, Direction.EAST};

    static final class Ctx {
        final GameWorld gw;
        int W, H, N;
        final int[][] dx = new int[2][8], dy = new int[2][8];
        final Direction[][] opp = new Direction[2][8];
        final boolean[][] ok = new boolean[2][];
        final Direction[][][] cols = new Direction[2][][];
        int[] q, seen;
        int stamp;
        Ctx(GameWorld gw) { this.gw = gw; }
    }

    private static Ctx last;
    private static final java.util.Map<GameWorld, Ctx> ALL =
            java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

    /** Called at the end of the GameWorld constructor (walls are final from then on). */
    public static void init(GameWorld gw) {
        LiveMap gm = gw.getGameMap();
        MapLocation o = gm.getOrigin();
        if (o.x != 0 || o.y != 0) throw new IllegalStateException("FastBfs: map origin must be (0,0)");
        Ctx c = new Ctx(gw);
        c.W = gm.getWidth(); c.H = gm.getHeight(); c.N = c.W * c.H;
        boolean[] wall = new boolean[c.N];
        for (int i = 0; i < c.N; i++) wall[i] = gw.getWall(new MapLocation(i % c.W, i / c.W));
        for (int m = 0; m < 2; m++) {
            for (int k = 0; k < 8; k++) {
                Direction d = m == 1 ? gw.flipDirBySymmetry(ORDER[k]) : ORDER[k];
                c.dx[m][k] = d.getDeltaX(); c.dy[m][k] = d.getDeltaY(); c.opp[m][k] = d.opposite();
            }
            int[] bx = new int[4], by = new int[4];
            for (int b = 0; b < 4; b++) {
                Direction d = m == 1 ? gw.flipDirBySymmetry(BODY[b]) : BODY[b];
                bx[b] = d.getDeltaX(); by[b] = d.getDeltaY();
            }
            boolean[] ok = new boolean[c.N];
            for (int i = 0; i < c.N; i++) {
                int x = i % c.W, y = i / c.W;
                boolean good = true;
                for (int b = 0; b < 4 && good; b++) {
                    int tx = x + bx[b], ty = y + by[b];
                    if (tx < 0 || ty < 0 || tx >= c.W || ty >= c.H || wall[tx + ty * c.W]) good = false;
                }
                ok[i] = good;
            }
            c.ok[m] = ok;
            c.cols[m] = new Direction[c.N][];
        }
        c.q = new int[c.N + 1];
        c.seen = new int[c.N];
        ALL.put(gw, c);
        last = c;
    }

    private static Ctx ctx(GameWorld gw) {
        Ctx c = last;
        if (c != null && c.gw == gw) return c;
        c = ALL.get(gw);
        if (c == null) { init(gw); c = last; }
        last = c;
        return c;
    }

    /** Same answer as the stock getBfsDir: bfs_map[index(from)][index(to)]. */
    public static Direction dir(GameWorld gw, MapLocation from, MapLocation to, int mode) {
        Ctx c = ctx(gw);
        int m = mode == 0 ? 0 : 1;
        int fi = gw.locationToIndex(from);
        int ti = gw.locationToIndex(to);
        if (fi < 0 || fi >= c.N) throw new ArrayIndexOutOfBoundsException("Index " + fi + " out of bounds for length " + c.N);
        Direction[][] cm = c.cols[m];
        Direction[] col = cm[ti];
        if (col == null) { col = column(c, ti, m); cm[ti] = col; }
        return col[fi];
    }

    /** Breadth-first search from target ti exactly as GameWorld.bfsFromTarget does it. */
    static Direction[] column(Ctx c, int ti, int m) {
        final int W = c.W, H = c.H;
        Direction[] col = new Direction[c.N];
        col[ti] = Direction.CENTER;
        int[] q = c.q, seen = c.seen;
        int st = ++c.stamp;
        seen[ti] = st;
        int head = 0, tail = 0;
        q[tail++] = ti;
        boolean[] ok = c.ok[m];
        int[] dx = c.dx[m], dy = c.dy[m];
        Direction[] opp = c.opp[m];
        while (head < tail) {
            int cur = q[head++];
            int cx = cur % W, cy = cur / W;
            for (int k = 0; k < 8; k++) {
                int nx = cx + dx[k], ny = cy + dy[k];
                if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
                int ni = nx + ny * W;
                if (seen[ni] == st || !ok[ni]) continue;
                col[ni] = opp[k];
                seen[ni] = st;
                q[tail++] = ni;
            }
        }
        return col;
    }
}
