import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * What the distant terrain keeps in memory at a radius (in chunks): the heap of a chunk's block data (all chunks inside the radius stay in memory), and the vertices of the meshes
 * (24 bytes each: they live in the video card's memory once uploaded; until then, and in the CPU path, in the computer's memory). A pool of generated chunks stands in for the world.
 * Run: MemTest dir radiusChunks [poolSide [maxLevel]]
 */
public class MemTest {
    static long used() throws Exception { for (int i = 0; i < 6; i++) { System.gc(); Thread.sleep(60); } Runtime r = Runtime.getRuntime(); return r.totalMemory() - r.freeMemory(); }
    static long key(int cx, int cz) { return ((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL); }

    public static void main(String[] a) throws Exception {
        final int R = Integer.parseInt(a[1]), P = a.length > 2 ? Integer.parseInt(a[2]) : 40;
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

        // ---- the heap of one chunk's data
        long t0 = System.nanoTime();
        long b0 = used();
        DBChunk[] pool = new DBChunk[P * P];
        for (int i = 0; i < P; i++) for (int j = 0; j < P; j++) pool[i * P + j] = (DBChunk) gen.invoke(m, i - P / 2, j - P / 2);
        long b1 = used();
        long runs = 0, ex = 0;
        for (DBChunk c : pool) { runs += c.rm.length; ex += c.ex.length + c.pn.length; }
        System.out.println(String.format("generated %d chunks in %d ms: %d bytes of heap per chunk (%.1f runs, %.1f shape ints per chunk)", pool.length, (System.nanoTime() - t0) / 1000000, (b1 - b0) / pool.length, runs / (double) pool.length, ex / (double) pool.length));

        // ---- the mesh at this radius (the pool repeated over the whole square the manager keeps: radius + 2 chunks each way)
        final int rmax = R + 2;
        for (int cx = -rmax; cx <= rmax; cx++) for (int cz = -rmax; cz <= rmax; cz++) map.put(Long.valueOf(key(cx, cz)), pool[Math.floorMod(cx + P / 2, P) * P + Math.floorMod(cz + P / 2, P)]);
        mod_DistantBeta.radius = R * 16; mod_DistantBeta.revealSpeed = 0;
        if (a.length > 3) mod_DistantBeta.maxLevel = Integer.parseInt(a[3]);       // log2 of Max Mesh Size (1 = 2 blocks, the default)
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 160f);
        Field pxF = DBManager.class.getDeclaredField("px"); pxF.setAccessible(true);
        Field pzF = DBManager.class.getDeclaredField("pz"); pzF.setAccessible(true);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        m.setWindow(-176, -192, 160, 160);
        pxF.setDouble(m, 5.3); pzF.setDouble(m, -3.1);
        t0 = System.nanoTime();
        scan.invoke(m, 5.3, 77.0, -3.1, 160f, (float) (R * 16 + 4000), true, true);
        long dt = System.nanoTime() - t0;
        Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
        long verts = 0; int tiles = 0, big = 0; int maxV = 0;
        for (DBTile t : outbox.values()) { if (t == DBTile.REMOVED) continue; tiles++; verts += t.count; maxV = Math.max(maxV, t.count); }
        System.out.println(String.format("radius %d chunks: %d chunks kept (%d x %d), %d tiles, %,d vertices (%.1f MB at 24 bytes each), biggest tile %d vertices, scan %d ms",
            R, (2 * rmax + 1) * (2 * rmax + 1), 2 * rmax + 1, 2 * rmax + 1, tiles, verts, verts * 24 / 1048576.0, maxV, dt / 1000000));
    }
}
