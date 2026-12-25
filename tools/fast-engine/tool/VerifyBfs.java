import java.io.File;
import java.lang.reflect.*;
import java.net.*;
import java.util.*;

/** For every map: stock GameWorld.bfsFromTarget tables vs FastBfs columns, every target, both chiralities. */
public class VerifyBfs {
    static Object unsafe;
    static Method allocate;
    public static void main(String[] a) throws Exception {
        String jar = a[0], patched = a[1], mapDir = a[2];
        Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        uf.setAccessible(true); unsafe = uf.get(null);
        allocate = unsafe.getClass().getMethod("allocateInstance", Class.class);
        URLClassLoader stock = new URLClassLoader(new URL[]{new File(jar).toURI().toURL()}, ClassLoader.getPlatformClassLoader());
        URLClassLoader fast = new URLClassLoader(new URL[]{new File(patched).toURI().toURL(), new File(jar).toURI().toURL()}, ClassLoader.getPlatformClassLoader());
        List<String> maps = new ArrayList<>(Arrays.asList(a).subList(3, a.length));
        int bad = 0;
        for (String m : maps) {
            long t0 = System.nanoTime();
            Object gs = world(stock, m, mapDir), gf = world(fast, m, mapDir);
            Class<?> cs = gs.getClass(), cf = gf.getClass();
            Object lm = cs.getMethod("getGameMap").invoke(gs);
            int W = (int) lm.getClass().getMethod("getWidth").invoke(lm), H = (int) lm.getClass().getMethod("getHeight").invoke(lm), N = W * H;
            Class<?> dirS = stock.loadClass("battlecode.common.Direction");
            Object arrS0 = Array.newInstance(dirS, N, N), arrS1 = Array.newInstance(dirS, N, N);
            set(cs, gs, "bfs_map_0", arrS0); set(cs, gs, "bfs_map_1", arrS1);
            Class<?> mlS = stock.loadClass("battlecode.common.MapLocation");
            Constructor<?> mkS = mlS.getConstructor(int.class, int.class);
            Method bfs = cs.getMethod("bfsFromTarget", mlS, int.class);
            for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) { Object l = mkS.newInstance(x, y); bfs.invoke(gs, l, 0); bfs.invoke(gs, l, 1); }
            long t1 = System.nanoTime();
            Class<?> fb = fast.loadClass("battlecode.world.FastBfs");
            fb.getMethod("init", cf).invoke(null, gf);
            Class<?> mlF = fast.loadClass("battlecode.common.MapLocation");
            Constructor<?> mkF = mlF.getConstructor(int.class, int.class);
            Method dir = fb.getMethod("dir", cf, mlF, mlF, int.class);
            long diff = 0, nonNull = 0;
            for (int mode = 0; mode < 2; mode++) {
                Object[] S = (Object[]) (mode == 0 ? arrS0 : arrS1);
                for (int ti = 0; ti < N; ti++) {
                    Object to = mkF.newInstance(ti % W, ti / W);
                    for (int fi = 0; fi < N; fi++) {
                        Object s = ((Object[]) S[fi])[ti];
                        Object f = dir.invoke(null, gf, mkF.newInstance(fi % W, fi / W), to, mode);
                        String sn = s == null ? null : s.toString(), fn = f == null ? null : f.toString();
                        if (!Objects.equals(sn, fn)) diff++;
                        if (s != null) nonNull++;
                    }
                }
            }
            long t2 = System.nanoTime();
            System.out.printf("%-28s %3dx%-3d stock %6.1fs  entries %,d  set %,d  diff %d  (check %.1fs)%n", m, W, H, (t1 - t0) / 1e9, 2L * N * N, nonNull, diff, (t2 - t1) / 1e9);
            if (diff != 0) bad++;
        }
        System.out.println(bad == 0 ? "ALL MAPS IDENTICAL" : ("MAPS WITH DIFFERENCES: " + bad));
    }
    static void set(Class<?> c, Object o, String f, Object v) throws Exception { Field x = c.getDeclaredField(f); x.setAccessible(true); x.set(o, v); }
    static Object world(ClassLoader cl, String m, String mapDir) throws Exception {
        Class<?> io = cl.loadClass("battlecode.world.GameMapIO");
        Object lm;
        File f = new File(mapDir, m + ".map26");
        if (f.exists()) lm = io.getMethod("loadMap", String.class, File.class, boolean.class).invoke(null, m, new File(mapDir), false);
        else lm = io.getMethod("loadMapAsResource", ClassLoader.class, String.class, String.class, boolean.class).invoke(null, cl, (String) io.getField("DEFAULT_MAP_PACKAGE").get(null), m, false);
        Class<?> gwc = cl.loadClass("battlecode.world.GameWorld");
        Object gw = allocate.invoke(unsafe, gwc);
        set(gwc, gw, "gameMap", lm);
        set(gwc, gw, "walls", lm.getClass().getMethod("getWallArray").invoke(lm));
        return gw;
    }
}
