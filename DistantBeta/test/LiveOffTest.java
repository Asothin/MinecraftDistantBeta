import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.zip.*;

/** Live Changes off: the world (loaded chunks and saved chunk files) is not read; the cache and the generator feed the distant terrain, including the ring inside the game's area edge. */
public class LiveOffTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static void tag(DataOutputStream o, int t, String n) throws IOException { o.writeByte(t); o.writeUTF(n); }

    /** A saved chunk (one file per chunk format): flat stone to y 59, gold on top. */
    static void saveChunk(DBStore st, int cx, int cz) throws Exception {
        File f = st.chunkFile(cx, cz); f.getParentFile().mkdirs();
        DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(f)));
        tag(o, 10, ""); tag(o, 10, "Level");
        tag(o, 3, "xPos"); o.writeInt(cx); tag(o, 3, "zPos"); o.writeInt(cz);
        byte[] b = new byte[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 59; y++) b[(x * 16 + z) * 128 + y] = 1; b[(x * 16 + z) * 128 + 59] = 41; }
        tag(o, 7, "Blocks"); o.writeInt(b.length); o.write(b);
        tag(o, 7, "Data"); o.writeInt(16384); o.write(new byte[16384]);
        tag(o, 1, "TerrainPopulated"); o.writeByte(1);
        o.writeByte(0); o.writeByte(0); o.close();
    }

    static fd world(long seed) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, seed);
        fd w = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(w, info);
        return w;
    }

    static Long key(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }

    /** Runs the worker until every chunk of the rings it is to make exists; returns the chunks. */
    static Map<Long, DBChunk> run(File worldDir, boolean live, boolean hd, boolean winCounts) throws Exception {
        mod_DistantBeta.liveUpdates = live;
        mod_DistantBeta.highDetailRender = hd;
        DBManager m = new DBManager(world(99L));
        Field stf = DBManager.class.getDeclaredField("store"); stf.setAccessible(true);
        DBStore st = new DBStore(worldDir); st.enabled = true; stf.set(m, st);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        m.setView(8, 70, 8, 128f);
        m.setWindow(-128, -128, 128, 128);                  // chunks -8..7
        int expect = 0;
        for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) {
            int r = Math.max(Math.abs(cx), Math.abs(cz));
            boolean inWin = cx >= -8 && cx <= 7 && cz >= -8 && cz <= 7;
            if (r >= 6 && (!inWin || winCounts)) expect++;
        }
        m.start();
        long end = System.currentTimeMillis() + 120000;
        while (System.currentTimeMillis() < end) {
            int have = 0;
            for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) {
                int r = Math.max(Math.abs(cx), Math.abs(cz));
                boolean inWin = cx >= -8 && cx <= 7 && cz >= -8 && cz <= 7;
                if (r >= 6 && (!inWin || winCounts) && map.containsKey(key(cx, cz))) have++;
            }
            if (have >= expect) break;
            Thread.sleep(100);
        }
        Thread.sleep(500);                                   // (a late chunk would show)
        m.stop = true;
        Field th = DBManager.class.getDeclaredField("thread"); th.setAccessible(true);
        ((Thread) th.get(m)).join(20000);
        return new HashMap<Long, DBChunk>(map);
    }

    static boolean has(Map<Long, DBChunk> m, int cx, int cz) { return m.containsKey(key(cx, cz)); }
    static int src(Map<Long, DBChunk> m, int cx, int cz) { DBChunk c = m.get(key(cx, cz)); return c == null ? -1 : c.src; }

    public static void main(String[] a) throws Exception {
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.radius = 192; mod_DistantBeta.distantDetails = false; mod_DistantBeta.cache = true; mod_DistantBeta.ringChunks = 2;
        File w = new File(a[0], "saves/W"); w.mkdirs();
        DBStore tmp = new DBStore(w);
        final int[][] saved = { {10, 0}, {0, 11}, {-9, 3}, {7, 0} };         // the first three are beyond the game's area, the last one inside its edge ring
        for (int[] c : saved) saveChunk(tmp, c[0], c[1]);

        // 1. Live Changes on (as before): the saved chunk files are read; the game's own area is fed live (not here)
        Map<Long, DBChunk> on = run(w, true, false, false);
        check(src(on, 10, 0) == 1 && src(on, 0, 11) == 1 && src(on, -9, 3) == 1, "on: saved chunks read (src " + src(on, 10, 0) + "," + src(on, 0, 11) + "," + src(on, -9, 3) + ")");
        check(!has(on, 7, 0), "on: a chunk inside the game's area is left to the live capture");
        check(src(on, 11, 5) == 0, "on: an unsaved chunk is generated");

        // 2. Live Changes off, with the cache the first run made: cached real chunks are used, the ring inside the edge is made, nothing is missing
        Map<Long, DBChunk> off = run(w, false, true, true);
        check(src(off, 10, 0) == 1 && src(off, 0, 11) == 1 && src(off, -9, 3) == 1, "off + cache: cached real chunks kept (src " + src(off, 10, 0) + "," + src(off, 0, 11) + "," + src(off, -9, 3) + ")");
        check(has(off, 7, 0) && has(off, -8, -8) && has(off, 6, 7) && has(off, 7, 7) && has(off, -8, 7), "off: the chunks along the game's edge exist (no holes)");
        check(src(off, 7, 0) == 0, "off: the saved chunk inside the edge was not read (src " + src(off, 7, 0) + ")");
        int missing = 0;
        for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) if (Math.max(Math.abs(cx), Math.abs(cz)) >= 6 && !has(off, cx, cz)) missing++;
        check(missing == 0, "off: every chunk of the rings exists (" + missing + " missing)");

        // 3. Live Changes off, no cache: saved chunk files are not read, the generator makes everything
        deleteTree(new File(w, "DistantBetaCache"));
        Map<Long, DBChunk> bare = run(w, false, true, true);
        check(src(bare, 10, 0) == 0 && src(bare, 0, 11) == 0 && src(bare, -9, 3) == 0 && src(bare, 7, 0) == 0, "off, no cache: nothing read from the world (src " + src(bare, 10, 0) + "," + src(bare, 0, 11) + "," + src(bare, -9, 3) + "," + src(bare, 7, 0) + ")");
        int miss2 = 0;
        for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) if (Math.max(Math.abs(cx), Math.abs(cz)) >= 6 && !has(bare, cx, cz)) miss2++;
        check(miss2 == 0, "off, no cache: every chunk of the rings exists (" + miss2 + " missing)");

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
        System.exit(0);
    }

    static void deleteTree(File f) { File[] k = f.listFiles(); if (k != null) for (File c : k) deleteTree(c); f.delete(); }
}
