import java.io.File;
import java.lang.reflect.*;
import java.util.*;
public class NetherTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd());
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBManager m = new DBManager(world);
        System.out.println("nether manager: " + m.nether);
        Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        int lit = 0, litSrc = 0, blk = 0, lavaCols = 0, n = 0; int[] hist = new int[16];
        for (int cx = -20; cx <= 20; cx++) for (int cz = -20; cz <= 20; cz++) {
            DBChunk c = (DBChunk) gen.invoke(m, cx, cz);
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), c);
            n++; if (c.lit) lit++;
            if (c.lit) for (int i = 0; i < c.lv.length; i++) { int v = c.lv[i] & 255; hist[v & 15] += c.ll[i] & 255; if ((v >> 4) != 0) litSrc++; }
        }
        System.out.println("chunks " + n + ", with light data " + lit + ", sky-light runs nonzero " + litSrc);
        long tot = 0; for (int v : hist) tot += v; StringBuilder sb = new StringBuilder("block light histogram (share of cells): ");
        for (int l = 0; l < 16; l++) sb.append(l).append(':').append(String.format("%.1f%% ", 100.0 * hist[l] / tot));
        System.out.println(sb);
        DBChunk c0 = map.get(Long.valueOf(((long) 0 << 32) ^ 0L));
        int minHt = 127, maxHt = 0; for (int i = 0; i < 256; i++) { minHt = Math.min(minHt, c0.ht[i]); maxHt = Math.max(maxHt, c0.ht[i]); }
        System.out.println("chunk 0,0: top y range " + minHt + ".." + maxHt);
        mod_DistantBeta.radius = Integer.getInteger("r", 300); mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.highDetailRadius = Integer.getInteger("hd", 64); mod_DistantBeta.maxLevel = Integer.getInteger("ml", 3);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 96f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        m.setWindow(-96, -96, 96, 96);
        for (int cull = 1; cull < 2; cull++) {
            mod_DistantBeta.caveCulling = cull == 1;
            Field ts = DBManager.class.getDeclaredField("tileSt"); ts.setAccessible(true); ((Map) ts.get(m)).clear(); ((Map) ob.get(m)).clear();
            long t0 = System.nanoTime();
            scan.invoke(m, 0.0, 70.0, 0.0, 96f, (float) mod_DistantBeta.radius, true, true);
            Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
            int verts = 0, tiles = 0, glow = 0; double lum = 0; int lumN = 0;
            for (DBTile t : outbox.values()) { if (t == DBTile.REMOVED) continue; tiles++; verts += t.count; for (int b = 0; b < t.nb; b++) if (t.bGlow[b]) glow += t.bCount[b]; }
            System.out.println("caveCulling=" + (cull == 1) + ": tiles " + tiles + ", vertices " + verts + " (glow batches " + glow + "), " + (System.nanoTime() - t0) / 1000000 + " ms");
        }
    }
}
