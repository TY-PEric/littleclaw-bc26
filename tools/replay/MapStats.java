import battlecode.world.*;
import battlecode.common.*;
import java.io.File;
import java.util.*;
public class MapStats {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        String[] names = dir.list();
        Arrays.sort(names);
        System.out.println("map,w,h,sym,mines,cats,kingA,kingB,kingDist,nearMineA(steps/dirt),2ndMineA,ownSideMines,dirtTiles,wallPct,kingMobile9");
        for (String f : names) {
            if (!f.endsWith(".map26")) continue;
            String n = f.substring(0, f.length() - 6);
            LiveMap m = GameMapIO.loadMap(n, dir, false);
            int w = m.getWidth(), h = m.getHeight();
            boolean[] wall = m.getWallArray(), dirt = m.getDirtArray(), mine = m.getCheeseMineArray();
            int nm = 0, nd = 0, nw = 0; List<int[]> mines = new ArrayList<>();
            for (int i = 0; i < w * h; i++) { if (mine[i]) { nm++; mines.add(new int[]{i % w, i / w}); } if (dirt[i]) nd++; if (wall[i]) nw++; }
            int cats = 0; MapLocation ka = null, kb = null;
            for (RobotInfo ri : m.getInitialBodies()) {
                if (ri.getType() == UnitType.CAT) cats++;
                else if (ri.getType() == UnitType.RAT_KING) { if (ri.getTeam() == Team.A) ka = ri.getLocation(); else kb = ri.getLocation(); }
            }
            // BFS from king A center over non-wall tiles; cost = steps, track dirt count along shortest (steps) path with dirt cost 0 extra, then also with dirt as wall
            int[] dA = bfs(w, h, wall, null, ka), dAnd = bfs(w, h, wall, dirt, ka), dB = bfs(w, h, wall, null, kb);
            List<int[]> ms = new ArrayList<>();
            int own = 0;
            for (int[] mm : mines) { int i = mm[1] * w + mm[0]; ms.add(new int[]{dA[i], dAnd[i], dB[i]}); if (dA[i] < dB[i]) own++; }
            ms.sort((x, y) -> x[0] - y[0]);
            String near = ms.size() > 0 ? ms.get(0)[0] + "/" + (ms.get(0)[1] >= 9999 ? "needsDig" : ("noDig" + ms.get(0)[1])) : "-";
            String second = ms.size() > 1 ? ms.get(1)[0] + "/" + (ms.get(1)[1] >= 9999 ? "needsDig" : ("noDig" + ms.get(1)[1])) : "-";
            // king mobility: count 3x3-clear centers reachable from king A center (ignoring dirt as blocked)
            int mob = kingMob(w, h, wall, dirt, ka);
            System.out.println(n + "," + w + "," + h + "," + m.getSymmetry() + "," + nm + "," + cats + "," + ka + "," + kb + "," + dA[kb.y * w + kb.x] + "," + near + "," + second + "," + own + "," + nd + "," + (100 * nw / (w * h)) + "," + mob);
        }
    }
    static int[] bfs(int w, int h, boolean[] wall, boolean[] dirt, MapLocation s) {
        int[] d = new int[w * h]; Arrays.fill(d, 9999);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        d[s.y * w + s.x] = 0; q.add(s.y * w + s.x);
        while (!q.isEmpty()) {
            int c = q.poll(); int cx = c % w, cy = c / w;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
                int nx = cx + dx, ny = cy + dy; if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int ni = ny * w + nx; if (wall[ni] || (dirt != null && dirt[ni]) || d[ni] != 9999) continue;
                d[ni] = d[c] + 1; q.add(ni);
            }
        }
        return d;
    }
    static int kingMob(int w, int h, boolean[] wall, boolean[] dirt, MapLocation s) {
        boolean[] ok = new boolean[w * h];
        for (int x = 1; x < w - 1; x++) for (int y = 1; y < h - 1; y++) {
            boolean o = true;
            for (int dx = -1; dx <= 1 && o; dx++) for (int dy = -1; dy <= 1; dy++) { int i = (y + dy) * w + x + dx; if (wall[i] || dirt[i]) { o = false; break; } }
            ok[y * w + x] = o;
        }
        boolean[] seen = new boolean[w * h]; ArrayDeque<Integer> q = new ArrayDeque<>();
        int si = s.y * w + s.x; seen[si] = true; q.add(si); int cnt = 0;
        while (!q.isEmpty()) {
            int c = q.poll(); cnt++; int cx = c % w, cy = c / w;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
                int nx = cx + dx, ny = cy + dy; if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int ni = ny * w + nx; if (!ok[ni] || seen[ni]) continue; seen[ni] = true; q.add(ni);
            }
        }
        return cnt;
    }
}
