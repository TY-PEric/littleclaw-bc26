import battlecode.world.*;
import java.io.File;
public class MapView {
    public static void main(String[] a) throws Exception {
        LiveMap m = GameMapIO.loadMap(a[0], new File(a[1]), false);
        int w = m.getWidth(), h = m.getHeight();
        boolean[] wall = m.getWallArray(), dirt = m.getDirtArray(), mine = m.getCheeseMineArray();
        int[] ch = m.getCheeseArray();
        System.out.println(a[0] + " " + w + "x" + h + " symmetry=" + m.getSymmetry());
        for (int y = h - 1; y >= 0; y--) {
            StringBuilder sb = new StringBuilder(String.format("%2d ", y));
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                char c = '.';
                if (wall[i]) c = '#'; else if (dirt[i]) c = '%'; else if (mine[i]) c = 'M'; else if (ch[i] > 0) c = 'c';
                sb.append(c);
            }
            System.out.println(sb);
        }
        System.out.println(m.getInitialBodies() == null ? "" : java.util.Arrays.toString(m.getInitialBodies()));
    }
}
