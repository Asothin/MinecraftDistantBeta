import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/** Looks at the distant terrain from straight above: any spot between the window and the radius that no quad covers is a gap. */
public class GapTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        final boolean gpu = a.length > 1 && a[1].equals("gpu");
        DBTile.gpu = gpu;
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.seabedRadius = 64;
        final int R = 18;                                   // chunks around the origin that exist
        double px = Double.parseDouble(a.length > 2 ? a[2] : "5.5"), pz = Double.parseDouble(a.length > 3 ? a[3] : "3.5");
        DBManager m = new DBManager(world);
        Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        for (int cx = -R; cx <= R; cx++) for (int cz = -R; cz <= R; cz++)
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), (DBChunk) gen.invoke(m, cx, cz));
        mod_DistantBeta.radius = 288; mod_DistantBeta.revealSpeed = 0;
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 32f);
        Field pxF = DBManager.class.getDeclaredField("px"); pxF.setAccessible(true);
        Field pzF = DBManager.class.getDeclaredField("pz"); pzF.setAccessible(true);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        int wx0 = ((int) Math.floor(px) >> 4) * 16 - 32, wz0 = ((int) Math.floor(pz) >> 4) * 16 - 32;       // a 5 x 5 chunk window around the player's chunk
        m.setWindow(wx0, wz0, wx0 + 80, wz0 + 80);
        pxF.setDouble(m, px); pzF.setDouble(m, pz);
        scan.invoke(m, px, 77.0, pz, 32f, 288f, true, true);
        Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
        final int N = 2 * 256 * 2;                          // 0.5 block grid over [-256, 256)
        boolean[] cov = new boolean[N * N];
        int quads = 0;
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED) continue;
            float[] s = t.src;
            for (int v = 0; v + 3 < t.count; v += 4) {
                quads++;
                float[] xs = new float[4], zs = new float[4];
                float minx = 1e9f, maxx = -1e9f, minz = 1e9f, maxz = -1e9f;
                for (int k = 0; k < 4; k++) { xs[k] = (float) (t.ox + s[(v + k) * 3]); zs[k] = (float) (t.oz + s[(v + k) * 3 + 2]); minx = Math.min(minx, xs[k]); maxx = Math.max(maxx, xs[k]); minz = Math.min(minz, zs[k]); maxz = Math.max(maxz, zs[k]); }
                if (maxx - minx < 1e-3f || maxz - minz < 1e-3f) continue;      // a wall seen edge on
                // the quads are axis aligned boxes' faces: fill the bounding box
                int i0 = (int) Math.floor((minx + 256) * 2 + 0.01), i1 = (int) Math.ceil((maxx + 256) * 2 - 0.01), j0 = (int) Math.floor((minz + 256) * 2 + 0.01), j1 = (int) Math.ceil((maxz + 256) * 2 - 0.01);
                for (int j = Math.max(0, j0); j < Math.min(N, j1); j++) for (int i = Math.max(0, i0); i < Math.min(N, i1); i++) cov[j * N + i] = true;
            }
        }
        // report gaps: inside the radius, outside the window, and only where terrain exists (chunks -R..R)
        int gaps = 0, area = 0; TreeMap<String, Integer> rows = new TreeMap<String, Integer>();
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
            double x = i / 2.0 - 256 + 0.25, z = j / 2.0 - 256 + 0.25;
            if (x >= wx0 && x < wx0 + 80 && z >= wz0 && z < wz0 + 80) continue;
            if (Math.abs(x) > R * 16 - 16 || Math.abs(z) > R * 16 - 16) continue;
            if (Math.hypot(x - px, z - pz) > 250) continue;
            area++;
            if (!cov[j * N + i]) { gaps++; String k = "x " + (int) Math.floor(x / 16) * 16 + " z " + (int) Math.floor(z / 16) * 16; rows.merge(k, 1, Integer::sum); }
        }
        System.out.println((gpu ? "GPU" : "CPU") + " player " + px + "," + pz + ": quads " + quads + ", area " + area + " px, uncovered " + gaps);
        int shown = 0; for (Map.Entry<String, Integer> e : rows.entrySet()) { if (shown++ < 25) System.out.println("  chunk " + e.getKey() + ": " + e.getValue() + " px"); }
        System.out.println("chunks with gaps: " + rows.size());
    }
}
