import java.io.File;
import java.lang.reflect.*;
import java.util.Map;
public class IncTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBManager m = new DBManager(world);
        Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++)
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), (DBChunk) gen.invoke(m, cx, cz));
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0;
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 160f);
        Field pxF = DBManager.class.getDeclaredField("px"); pxF.setAccessible(true);
        Field pzF = DBManager.class.getDeclaredField("pz"); pzF.setAccessible(true);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Method collect = DBManager.class.getDeclaredMethod("collect", DBTiles.class); collect.setAccessible(true);
        DBTiles tiles = new DBTiles();
        double[] pos = {5.3, -3.1};
        int[] win = {-176, -192, 160, 160};          // 21 x 22 chunks around the player
        m.setWindow(win[0], win[1], win[2], win[3]);
        java.util.function.BiConsumer<String, Object[]> dummy = null;
        String[] names = {"initial build", "scan again, nothing changed", "player moves 3 blocks", "player moves 1 chunk (window unchanged)", "window shifts by 1 chunk", "one chunk's data replaced", "state: water look changed"};
        for (int step = 0; step < names.length; step++) {
            if (step == 2) pos[0] += 3;
            if (step == 3) pos[0] += 16;
            if (step == 4) { win[0] += 16; win[2] += 16; m.setWindow(win[0], win[1], win[2], win[3]); pos[0] += 16; }
            if (step == 5) {
                int cx = 20, cz = 5;
                DBChunk old = map.get(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)));
                map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), (DBChunk) gen.invoke(m, cx, cz));
            }
            if (step == 6) { mod_DistantBeta.tex.waterRgb ^= 0x203040; mod_DistantBeta.tex.waterA += 0.1f; }
            pxF.setDouble(m, pos[0]); pzF.setDouble(m, pos[1]);
            long t0 = System.nanoTime();
            scan.invoke(m, pos[0], 77.0, pos[1], 160f, 500f, true, true);
            long dt = System.nanoTime() - t0;
            java.util.Map<Long, DBTile> outbox = (java.util.Map<Long, DBTile>) ob.get(m);
            int n = outbox.size(), verts = 0, removed = 0;
            for (DBTile t : outbox.values()) { if (t == DBTile.REMOVED) removed++; else verts += t.count; }
            collect.invoke(m, tiles);
            System.out.println(String.format("%-42s tiles rebuilt: %3d (removed %d), vertices %7d, %5d ms | tiles total %d, vertices %d", names[step], n - removed, removed, verts, dt / 1000000, tiles.map.size(), sum(tiles)));
        }
    }
    static int sum(DBTiles t) { int s = 0; for (DBTile x : t.map.values()) s += x.count; return s; }
}
