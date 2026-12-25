import battlecode.world.*;
import battlecode.common.*;
import java.io.*;
import java.util.*;

// Prints one line per map: name W H symmetry walls dirt mines kings cats catWaypoints, then K/C/WP detail lines.
public class MapInfo {
    public static void main(String[] a) throws Exception {
        File custom = new File(a[0]);
        for (int i = 1; i < a.length; i++) {
            String name = a[i];
            LiveMap m;
            File f = new File(custom, name + ".map26");
            if (f.exists()) m = GameMapIO.loadMap(name, custom, false);
            else m = GameMapIO.loadMapAsResource(MapInfo.class.getClassLoader(), "battlecode/world/resources/", name, false);
            int W = m.getWidth(), H = m.getHeight();
            boolean[] wall = m.getWallArray(), dirt = m.getDirtArray(), mine = m.getCheeseMineArray();
            int nw = 0, nd = 0, nm = 0;
            for (int k = 0; k < W * H; k++) { if (wall[k]) nw++; if (dirt[k]) nd++; if (mine[k]) nm++; }
            StringBuilder sb = new StringBuilder();
            sb.append("MAP ").append(name).append(' ').append(W).append(' ').append(H).append(' ').append(m.getSymmetry())
              .append(' ').append(nw).append(' ').append(nd).append(' ').append(nm).append(' ').append(m.getNumCats());
            System.out.println(sb);
            for (RobotInfo r : m.getInitialBodies())
                System.out.println("B " + name + " " + r.getTeam() + " " + r.getType() + " " + r.getLocation().x + " " + r.getLocation().y + " " + r.getID());
            StringBuilder mm = new StringBuilder("M " + name);
            for (int k = 0; k < W * H; k++) if (mine[k]) mm.append(' ').append(k % W).append(',').append(k / W);
            System.out.println(mm);
            ArrayList<Integer> ids = m.getCatWaypointIDs();
            ArrayList<int[]> wps = m.getCatWaypoints();
            for (int c = 0; c < wps.size(); c++) {
                StringBuilder w = new StringBuilder("W " + name + " " + (c < ids.size() ? ids.get(c) : -1));
                for (int v : wps.get(c)) { MapLocation l = m.indexToLocation(v); w.append(' ').append(l.x).append(',').append(l.y); }
                System.out.println(w);
            }
            StringBuilder g = new StringBuilder("G " + name + " ");
            for (int y = H - 1; y >= 0; y--) {
                for (int x = 0; x < W; x++) { int k = x + y * W; g.append(wall[k] ? '#' : dirt[k] ? '%' : mine[k] ? 'M' : '.'); }
                if (y > 0) g.append('/');
            }
            System.out.println(g);
        }
    }
}
