import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * HeightsBeta compatibility (build 106): the blocks of a chunk at y 128..255 are an upper layer of its DBChunk, read only from HeightsBeta's own region files and from the loaded chunks, kept in
 * saves/&lt;world&gt;/HeightsBeta/DistantBetaCache, and meshed into the same grid as the lower half. Without HeightsBeta (or with Live Changes off, or in the Nether) nothing changes. Run: HeightsTest dir
 */
public class HeightsTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static Long key(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }
    static int ix(int x, int z, int y) { return (x * 16 + z) * 128 + y; }                      // y of the layer (0..127)

    static sun.misc.Unsafe U;
    static fd newWorld(File saveDir, boolean nether) throws Exception {
        return NetherOffTest.newWorld(U, saveDir, nether);
    }

    // ------------------------------------------------------------------ meshing
    static class Quad { int type; double[][] p = new double[4][3]; double[] c = new double[3]; }

    static List<Quad> quads(Map<Long, DBTile> outbox) {
        final List<Quad> all = new ArrayList<Quad>();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                if (t.bGlow[b] || t.bType[b] < 0 || t.trans(b) != 0) continue;
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final Quad q = new Quad(); q.type = t.bType[b];
                    for (int k = 0; k < 4; k++) {
                        final int vi = t.bStart[b] + v + k;
                        q.p[k][0] = t.src[vi * 3] + t.ox; q.p[k][1] = t.src[vi * 3 + 1]; q.p[k][2] = t.src[vi * 3 + 2] + t.oz;
                        for (int a = 0; a < 3; a++) q.c[a] += q.p[k][a] / 4;
                    }
                    all.add(q);
                }
            }
        }
        return all;
    }
    static double min(Quad q, int a) { double m = 1e9; for (int k = 0; k < 4; k++) m = Math.min(m, q.p[k][a]); return m; }
    static double max(Quad q, int a) { double m = -1e9; for (int k = 0; k < 4; k++) m = Math.max(m, q.p[k][a]); return m; }
    static boolean near(double a, double b) { return Math.abs(a - b) < 1e-4; }
    /** Horizontal quads (all four corners at the height y) whose centre is inside the rectangle. */
    static int flatAt(List<Quad> qs, double y, double x0, double z0, double x1, double z1) {
        int n = 0;
        for (Quad q : qs) if (near(min(q, 1), y) && near(max(q, 1), y) && q.c[0] > x0 && q.c[0] < x1 && q.c[2] > z0 && q.c[2] < z1) n++;
        return n;
    }
    static int above(List<Quad> qs, double y) { int n = 0; for (Quad q : qs) if (max(q, 1) > y + 1e-4) n++; return n; }

    static DBChunk chunkOf(byte[] b, byte[] md, boolean lit, int skyAbove) {
        final short[] mats = new short[32768];
        DBBlocks.cook(b, md, mats, new int[4096]);
        final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
        Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
        if (lit) {
            final byte[] sk = new byte[16384], bk = new byte[16384];
            for (int col = 0; col < 256; col++) for (int y = 0; y < 128; y++) { final int i = col * 128 + y; sk[i >> 1] |= (byte) ((y > ch.ht[col] ? 15 : 0) << ((i & 1) << 2)); }
            ch.setLight(sk, bk);
        }
        ch.ex = DBBlocks.extras(b, md, true, false, false); ch.exOk = true; ch.exHd = true; ch.exRot = false; ch.exFlow = false;
        return ch;
    }

    static byte[] stone60(int cx, int cz) {
        final byte[] b = new byte[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 60; y++) b[ix(x, z, y)] = 1;
        return b;
    }

    static void setMeta(byte[] m, int i, int v) { m[i >> 1] = (byte) ((i & 1) == 0 ? (m[i >> 1] & 0xF0) | v : (m[i >> 1] & 0x0F) | (v << 4)); }

    static Method scan; static DBManager mgr; static Map<Long, DBTile> outbox; static Map<Long, DBChunk> map;

    /** The chunk (6, 0) (x 96..111) of the test: a lower half that reaches y 127 at (10, 10), and an upper half (y 128..) with: a cube of stone at 4..6 x 4..6, y 200..202; a column at (10, 10) on top of the lower one, y 128..129; wooden stairs at (12, 12), y 150. */
    static byte[][] lowerSix() { final byte[] b = stone60(6, 0); for (int y = 60; y < 128; y++) b[ix(10, 10, y)] = 1; return new byte[][] {b, new byte[16384]}; }
    static byte[][] upperSix() {
        final byte[] b = new byte[32768], m = new byte[16384];
        for (int x = 4; x <= 6; x++) for (int z = 4; z <= 6; z++) for (int y = 200; y <= 202; y++) b[ix(x, z, y - 128)] = 1;
        b[ix(10, 10, 0)] = 1; b[ix(10, 10, 1)] = 1;
        b[ix(12, 12, 150 - 128)] = 53; setMeta(m, ix(12, 12, 150 - 128), 0);
        return new byte[][] {b, m};
    }
    static DBChunk upperChunk(byte[][] u, boolean lit) {
        final DBChunk c = chunkOf(u[0], u[1], lit, 15); c.upper = true; return c;
    }

    static void install(boolean withUp, boolean lit) {
        map.clear();
        for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) {
            if (cx == 6 && cz == 0) continue;
            map.put(key(cx, cz), chunkOf(stone60(cx, cz), new byte[16384], lit, 15));
        }
        final byte[][] lo = lowerSix();
        final DBChunk six = chunkOf(lo[0], lo[1], lit, 15);
        map.put(key(6, 0), withUp ? six.withUp(upperChunk(upperSix(), lit)) : six);
    }

    static List<Quad> run(int maxLevel, float curve, int hdRadius) throws Exception {
        mod_DistantBeta.highDetailRender = true; mod_DistantBeta.maxLevel = maxLevel; mod_DistantBeta.detailCurve = curve; mod_DistantBeta.highDetailRadius = hdRadius;
        for (Object o : new ArrayList<Object>(outbox.keySet())) outbox.remove(o);
        final Field ts = DBManager.class.getDeclaredField("tileSt"); ts.setAccessible(true); ((Map<?, ?>) ts.get(mgr)).clear();
        mgr.setWindow(-64, -64, 64, 64);
        scan.invoke(mgr, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        return quads(outbox);
    }

    static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        final Method m = o.getClass().getDeclaredMethod(name, types); m.setAccessible(true);
        try { return m.invoke(o, args); } catch (InvocationTargetException e) { throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e; }
    }
    static void set(Object o, String f, Object v) throws Exception { final Field x = o.getClass().getDeclaredField(f); x.setAccessible(true); x.set(o, v); }
    static Object get(Object o, String f) throws Exception { final Field x = o.getClass().getDeclaredField(f); x.setAccessible(true); return x.get(o); }

    // ------------------------------------------------------------------ the hook that stands in for HeightsBeta
    static boolean TALL = true;
    static final Map<Long, byte[][]> LIVE = new HashMap<Long, byte[][]>();     // by chunk: {blocks, data, sky, light}
    static final Map<Object, Long> LMKEY = new IdentityHashMap<Object, Long>();
    static void hook() {
        DBHeights.hook = new DBHeights.Hook() {
            public boolean tall(fd w) { return TALL; }
            public byte[][] live(lm ch) { final Long k = LMKEY.get(ch); return k == null ? null : LIVE.get(k); }
        };
    }
    static void recheck(DBManager m) throws Exception { set(m, "hbAt", Long.valueOf(0L)); }
    /** [2][zlib stream]: a chunk as the world's region files store it. */
    static byte[] zlibRaw(byte[] nbt) throws IOException {
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        final java.util.zip.DeflaterOutputStream d = new java.util.zip.DeflaterOutputStream(bo); d.write(nbt); d.close();
        final byte[] z = bo.toByteArray(), r = new byte[z.length + 1]; r[0] = 2; System.arraycopy(z, 0, r, 1, z.length); return r;
    }

    public static void main(String[] a) throws Exception {
        final Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        U = (sun.misc.Unsafe) uf.get(null);
        final File base = new File(a[0]);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(base, "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBTile.gpu = true;
        mod_DistantBeta.textures = true; mod_DistantBeta.waterTransparency = false; mod_DistantBeta.iceTransparency = false; mod_DistantBeta.exactTextures = false; mod_DistantBeta.blockRotation = false; mod_DistantBeta.flowingLiquids = false;
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.liveUpdates = true; mod_DistantBeta.cache = true; mod_DistantBeta.distantDetails = false;
        hook();

        // ================================================================== the files
        final File w = new File(base, "saves/hbw"); w.mkdirs();
        final File hbDir = new File(w, "HeightsBeta");
        final byte[][] up = upperSix();
        final byte[] sky = new byte[16384], blk = new byte[16384];
        Arrays.fill(sky, (byte) 0xFF);
        {
            final File rf = DBRegion.regionFile(hbDir, 33, -2);
            HbRegion.put(rf, 33, -2, HbRegion.nbt(33, -2, up[0], up[1], sky, blk, new byte[16384], new int[][] {{33 * 16 + 3, 150, -2 * 16 + 4, 2}}), 1700000123);
            HbRegion.put(rf, 34, -2, HbRegion.nbt(34, -2, up[0], up[1], sky, blk, null, null), 1700000999);          // a second chunk in the same file
            check(DBRegion.stampRegion(hbDir, 33, -2) == 1700000123 && DBRegion.stampRegion(hbDir, 34, -2) == 1700000999, "region file: the save times of the chunks in it");
            check(DBRegion.stampRegion(hbDir, 35, -2) == -1, "region file: a chunk that is not in it has none");
            check(DBRegion.stampRegion(hbDir, 0, 0) == -1, "no region file: none");
            final File lf = DBRegion.legacyFile(hbDir, 40, 40); lf.getParentFile().mkdirs(); new FileOutputStream(lf).close();
            check(DBRegion.stampRegion(hbDir, 40, 40) == -1 && DBRegion.stamp(hbDir, 40, 40) >= 0, "region files only: an old-format file next to them is not looked at");
            final byte[] raw = DBRegion.readRawRegion(hbDir, 33, -2);
            check(raw != null && raw[0] == 2 && DBRegion.readRawRegion(hbDir, 35, -2) == null, "the chunk is read as stored (zlib), a missing one gives null");
            final DBStore st = new DBStore(hbDir, new File(hbDir, "DistantBetaCache"));
            final byte[] b2 = new byte[32768], m2 = new byte[16384], s2 = new byte[16384], k2 = new byte[16384];
            final boolean[] lit = new boolean[1]; final ArrayList<int[]> paints = new ArrayList<int[]>();
            check(st.readSavedChunk(33, -2, b2, m2, s2, k2, lit, paints) && Arrays.equals(b2, up[0]) && Arrays.equals(m2, up[1]) && Arrays.equals(s2, sky) && lit[0], "the upper half is read like a saved chunk: blocks, data and light as written (the lower sky light tag is left alone)");
            check(paints.size() == 1 && paints.get(0)[1] == 150, "a painting up there keeps the y of the world (" + (paints.size() == 1 ? paints.get(0)[1] : -1) + ")");
        }

        // ================================================================== the mesh
        {
            final fd world = newWorld(new File(base, "nosave"), false);
            mgr = new DBManager(world);
            map = (Map<Long, DBChunk>) get(mgr, "map");
            set(mgr, "haveView", Boolean.TRUE); set(mgr, "vr", Float.valueOf(160f)); set(mgr, "keepTiles", Boolean.TRUE);
            outbox = (Map<Long, DBTile>) get(mgr, "outbox");
            scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);

            install(false, false);
            final List<Quad> none = run(0, 1f, 64);
            check(above(none, 128.01) == 0 && flatAt(none, 128, 106, 10, 107, 11) == 1, "without an upper layer: nothing above y 128, the column's top is a face at y 128 (" + above(none, 128.01) + " quads above, " + flatAt(none, 128, 106, 10, 107, 11) + " tops)");

            install(true, false);
            final List<Quad> qs = run(0, 1f, 64);
            check(flatAt(qs, 203, 100, 4, 103, 7) == 9, "the cube at y 200..202 is drawn: its top is 9 faces at y 203 (" + flatAt(qs, 203, 100, 4, 103, 7) + ")");
            check(flatAt(qs, 200, 100, 4, 103, 7) == 9, "... and its underside 9 faces at y 200 (" + flatAt(qs, 200, 100, 4, 103, 7) + ")");
            check(flatAt(qs, 128, 106, 10, 107, 11) == 0, "the lower block at y 127 and the upper one at y 128 touch: no face between them (" + flatAt(qs, 128, 106, 10, 107, 11) + ")");
            check(flatAt(qs, 130, 106, 10, 107, 11) == 1, "the top of that column is at y 130");
            int sides = 0;
            for (Quad q : qs) if (q.c[0] > 105.9 && q.c[0] < 106.1 && q.c[2] > 10 && q.c[2] < 11 && near(min(q, 0), max(q, 0)) && min(q, 1) >= 127.9) sides++;       // the -x side of the column above y 128
            check(sides == 2, "the column's side continues over y 127 into the upper layer: its faces at y 128..130 (" + sides + ")");
            // stairs: the real shape at y 150
            int steps = 0;
            for (Quad q : qs) if (q.c[0] > 108 && q.c[0] < 109 && q.c[2] > 12 && q.c[2] < 13 && min(q, 1) >= 149.9 && max(q, 1) <= 151.01 && near(min(q, 1), max(q, 1)) && !near(min(q, 1), 150) && !near(min(q, 1), 151)) steps++;
            System.out.println("   stairs: faces at a height between the block's top and bottom: " + steps);
            check(steps >= 1, "the wooden stairs at y 150 have their real shape (a step at the half height)");

            // with light (the grid's light cells of the upper layer are filled at the right height)
            install(true, true);
            final List<Quad> ql = run(0, 1f, 64);
            check(flatAt(ql, 203, 100, 4, 103, 7) == 9 && flatAt(ql, 128, 106, 10, 107, 11) == 0, "with the light of both layers: the same faces");

            // coarse cells: a plate 8 thick over the whole chunk, cells of 4 blocks
            {
                map.clear();
                for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) {
                    if (cx == 6 && cz == 0) continue;
                    map.put(key(cx, cz), chunkOf(stone60(cx, cz), new byte[16384], true, 15));
                }
                final byte[] ub = new byte[32768];
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 200; y <= 207; y++) ub[ix(x, z, y - 128)] = 1;
                map.put(key(6, 0), chunkOf(stone60(6, 0), new byte[16384], true, 15).withUp(upperChunk(new byte[][] {ub, new byte[16384]}, true)));
                for (int ml = 1; ml <= 3; ml++) {
                    mod_DistantBeta.highDetailRender = false;
                    final List<Quad> qc = run(ml, 0f, 0);                  // curve 0: every chunk at the largest cell size, no zone
                    final int s = 1 << ml, per = (16 / s) * (16 / s);
                    check(flatAt(qc, 208, 96, 0, 112, 16) == per, "cells of " + s + " blocks: the top of the plate (y 200..207) is " + per + " faces at y 208 (" + flatAt(qc, 208, 96, 0, 112, 16) + ")");
                    check(flatAt(qc, 200, 96, 0, 112, 16) == per, "cells of " + s + " blocks: its underside " + per + " faces at y 200 (" + flatAt(qc, 200, 96, 0, 112, 16) + ")");
                }
            }
            mgr.stop = true;
        }

        // ================================================================== loading, saving and the cache (single player)
        mod_DistantBeta.highDetailRender = true; mod_DistantBeta.highDetailRadius = 64;
        {
            final File w2 = new File(base, "saves/hbw2"); w2.mkdirs();
            final File hb2 = new File(w2, "HeightsBeta");
            final DBStore plain = new DBStore(w2);
            for (int[] c : new int[][] {{5, 5}, {5, 6}, {9, 9}}) UpgradeTest.writeSaved(plain, c[0], c[1], false);      // the lower halves: saved chunks of the game (stone, sand at y 50)
            HbRegion.put(DBRegion.regionFile(hb2, 5, 5), 5, 5, HbRegion.nbt(5, 5, up[0], up[1], sky, blk, null, null), 1700000500);
            final int col = 4 * 16 + 4;

            final fd world = newWorld(w2, false);
            final DBManager m = new DBManager(world);
            m.setWindow(-64, -64, 64, 64);
            final Class<?>[] ii = {int.class, int.class};
            TALL = true;
            final DBChunk c = (DBChunk) call(m, "obtain", ii, 5, 5);
            System.out.println("   up=" + (c.up != null) + " upper=" + (c.up != null && c.up.upper) + " upsrc=" + (c.up == null ? -1 : c.up.src) + " uph=" + (c.up == null ? -9 : c.up.ht[col]) + " topAt=" + c.topAt(col) + " ct=" + c.topAt(col) + " lower=" + c.ht[col] + " src=" + c.src);
            check(c.up != null && c.up.upper && c.up.src == 1 && c.up.ht[col] == 202 - 128 && c.up.topAt(col) == 202 - 128 && c.topAt(col) == 202 && c.ht[col] == 50 && c.src == 1,
                "single player: a chunk HeightsBeta has saved gets its upper layer (top at y " + (c.up == null ? -1 : c.topAt(col)) + ", lower top " + c.ht[col] + ")");
            check(c.up != null && c.up.crc == 1700000500, "the layer carries the save time of HeightsBeta's chunk (it is what the cache is checked against)");
            final DBChunk c56 = (DBChunk) call(m, "obtain", ii, 5, 6), c99 = (DBChunk) call(m, "obtain", ii, 9, 9);
            check(c56.up == null && c99.up == null && c56.src == 1, "chunks HeightsBeta has not saved: no layer, nothing looked up or generated up there");
            ((DBStore) get(m, "store")).flush(); ((DBStore) get(m, "hbStore")).flush();
            final File hbCache = new File(hb2, "DistantBetaCache");
            check(hbCache.isDirectory() && new File(hbCache, "r.0.0.dbc").isFile(), "the layers are cached in saves/<world>/HeightsBeta/DistantBetaCache");
            {   final DataInputStream in = new DataInputStream(new FileInputStream(new File(hbCache, "r.0.0.dbc"))); in.readInt(); in.readInt(); final int n = in.readInt(); in.close();
                check(n == 1, "... only the chunk that has one (" + n + " entry)"); }
            final DBChunk cached = DBChunk.fromBytes(new DBStore(hb2, hbCache).get(5, 5));
            check(cached != null && cached.ht[col] == 202 - 128 && cached.crc == 1700000500, "the cached layer reads back");
            check(Arrays.equals(c.toBytes(), DBChunk.fromBytes(new DBStore(w2).get(5, 5)).toBytes()) && !Arrays.equals(c.toBytes(), c.up.toBytes()), "the world's own cache holds the lower half only, as it always did");
            m.stop = true;

            // the cache is used while HeightsBeta's chunk has the same save time, and not when it was saved again
            final byte[][] other = {new byte[32768], new byte[16384]}; other[0][ix(1, 1, 5)] = 1;                            // only a block at y 133
            HbRegion.put(DBRegion.regionFile(hb2, 5, 5), 5, 5, HbRegion.nbt(5, 5, other[0], other[1], sky, blk, null, null), 1700000500);
            DBManager m2 = new DBManager(newWorld(w2, false)); m2.setWindow(-64, -64, 64, 64);
            DBChunk d = (DBChunk) call(m2, "obtain", ii, 5, 5);
            check(d.up != null && d.up.ht[col] == 202 - 128, "same save time: the cached layer is used (the region file is not read again)");
            m2.stop = true;
            HbRegion.put(DBRegion.regionFile(hb2, 5, 5), 5, 5, HbRegion.nbt(5, 5, other[0], other[1], sky, blk, null, null), 1700000600);
            DBManager m3 = new DBManager(newWorld(w2, false)); m3.setWindow(-64, -64, 64, 64);
            Thread.sleep(3100);                                                                                                // (the game rewrites region files now and then: their headers are looked at again every few seconds)
            d = (DBChunk) call(m3, "obtain", ii, 5, 5);
            check(d.up != null && d.up.ht[1 * 16 + 1] == 5 && d.up.ht[col] == -1 && d.up.crc == 1700000600, "a newer save time: the layer is read again from the region file (top at y " + (d.up == null ? -1 : 128 + d.up.ht[17]) + ")");
            m3.stop = true;

            // Live Changes off, HeightsBeta off, the Nether: DistantBeta acts as it always did
            new File(hbCache, "r.0.0.dbc").delete(); hbCache.delete();
            final DBChunk base0 = (DBChunk) call(new DBManager(newWorld(w2, false)), "obtain", ii, 5, 5);
            for (int variant = 0; variant < 3; variant++) {
                TALL = variant != 1; mod_DistantBeta.liveUpdates = variant != 0;
                final boolean nether = variant == 2;
                final DBManager mo = new DBManager(newWorld(w2, nether)); mo.setWindow(-64, -64, 64, 64);
                final DBChunk o = (DBChunk) call(mo, "obtain", ii, 5, 5);
                ((DBStore) get(mo, "store")).flush();
                check(o.up == null && get(mo, "hbStore") == null && !hbCache.exists(), (variant == 0 ? "Live Changes off" : variant == 1 ? "HeightsBeta off" : "the Nether") + ": no upper layer, no cache folder in HeightsBeta, nothing set up");
                if (variant != 2) check(Arrays.equals(o.toBytes(), base0.toBytes()) || variant == 0, "... the chunk is what it is without the mod");
                mo.stop = true;
            }
            TALL = true; mod_DistantBeta.liveUpdates = true;
        }

        // ================================================================== the loaded chunks (Live Changes)
        {
            final File w3 = new File(base, "saves/hbw3"); w3.mkdirs();
            final File hb3 = new File(w3, "HeightsBeta"), hbCache = new File(hb3, "DistantBetaCache");
            final fd world = newWorld(w3, false);
            // a provider with two loaded chunks: (5, 5) has blocks up there (HeightsBeta's hbU), (5, 6) has not
            final Map<Long, lm> loaded = new HashMap<Long, lm>();
            for (int cz = 5; cz <= 6; cz++) {
                final lm ch = (lm) U.allocateInstance(lm.class);
                ch.b = stone60(5, cz); ch.e = new wi(new byte[16384]); ch.f = new wi(new byte[16384]); ch.g = new wi(new byte[16384]);
                Arrays.fill(ch.f.a, (byte) 0xFF);
                loaded.put(key(5, cz), ch); LMKEY.put(ch, key(5, cz));
            }
            final Object prov = Proxy.newProxyInstance(cl.class.getClassLoader(), new Class<?>[] {cl.class}, new InvocationHandler() {
                public Object invoke(Object p, Method mt, Object[] args) {
                    if (args != null && args.length == 2 && args[0] instanceof Integer && args[1] instanceof Integer) {
                        final lm ch = loaded.get(key(((Integer) args[0]).intValue(), ((Integer) args[1]).intValue()));
                        if (mt.getReturnType() == boolean.class) return Boolean.valueOf(ch != null);
                        return ch;
                    }
                    return mt.getReturnType() == boolean.class ? (Object) Boolean.FALSE : null;
                }
            });
            { final Field pf = fd.class.getDeclaredField("v"); pf.setAccessible(true); pf.set(world, prov); }
            final byte[][] ub = {up[0].clone(), up[1].clone(), sky.clone(), blk.clone()};
            LIVE.clear(); LIVE.put(key(5, 5), ub);
            final DBManager m = new DBManager(world);
            m.setWindow(64, 64, 128, 128);                              // chunks 4..7: the game's own area
            final Map<Long, DBChunk> mp = (Map<Long, DBChunk>) get(m, "map");
            final Class<?>[] iz = {int.class};
            final Runnable pump = new Runnable() { public void run() { try { call(m, "captureLive", iz, 64); call(m, "drainLive", new Class<?>[0]); call(m, "drainLive", new Class<?>[0]); } catch (Exception e) { throw new RuntimeException(e); } } };
            pump.run();
            final DBChunk la = mp.get(key(5, 5)), lb = mp.get(key(5, 6));
            check(la != null && lb != null && la.up != null && la.up.upper && la.up.src == 1 && la.up.lit && la.up.ht[4 * 16 + 4] == 202 - 128 && lb.up == null, "live: the loaded chunk with blocks up there gets its layer, the other does not");
            check(la.up != null && la.up.ex.length > 0 && la.up.exOk, "live: the layer carries its shapes (the stairs)");
            ((DBStore) get(m, "hbStore")).flush(); ((DBStore) get(m, "store")).flush();
            check(new DBStore(hb3, hbCache).get(5, 5) != null && new DBStore(hb3, hbCache).get(5, 6) == null, "live: cached in HeightsBeta/DistantBetaCache (the chunk that has a layer only)");
            pump.run();
            check(mp.get(key(5, 5)) == la && mp.get(key(5, 6)) == lb, "live: unchanged chunks are not made again");
            ub[0][ix(8, 8, 100)] = 1;                                                                    // a block at y 228
            pump.run();
            final DBChunk a2 = mp.get(key(5, 5));
            check(a2 != la && a2.up != null && a2.up.ht[8 * 16 + 8] == 100, "live: a block placed up there makes the chunk again (top at y " + (a2.up == null ? -1 : 128 + a2.up.ht[136]) + ")");
            LIVE.remove(key(5, 5));
            pump.run();
            final DBChunk a3 = mp.get(key(5, 5));
            ((DBStore) get(m, "hbStore")).flush();
            check(a3 != a2 && a3.up == null && new DBStore(hb3, hbCache).get(5, 5) == null, "live: all blocks up there removed: the layer is gone, and out of the cache");
            LIVE.put(key(5, 5), ub);
            pump.run();
            check(mp.get(key(5, 5)).up != null, "live: ... and back again");
            TALL = false; recheck(m);
            pump.run();
            check(mp.get(key(5, 5)).up == null && mp.get(key(5, 6)).up == null, "HeightsBeta goes off while playing: the layers are taken off the chunks");
            TALL = true; recheck(m);
            m.stop = true;

            // the Nether: nothing up there is ever read, whatever the hook says
            final DBManager mn = new DBManager(newWorld(w3, true)); mn.setWindow(64, 64, 128, 128);
            { final Field pf = fd.class.getDeclaredField("v"); pf.setAccessible(true); }
            check(!mn.hbActive(), "the Nether: HeightsBeta is never active there");
            mn.stop = true;
        }

        // ================================================================== multiplayer
        {
            final List<int[]> sent = new ArrayList<int[]>();
            DBNet.sender = new DBNet.Sender() { public void send(int type, int[] ints, String[] strs) { final int[] r = new int[ints.length + 1]; r[0] = type; System.arraycopy(ints, 0, r, 1, ints.length); sent.add(r); } };
            DBNet.base = new File(base, "mpbase");
            DBNet.serverChunks = true;
            // the handshake: flag 4 of the hello reply = the server has HeightsBeta chunks to send (only the Overworld, only with chunk streaming)
            final String[] ids = {"hbid1", "hbid2", "hbid3", "hbid4"};
            final int[][] hello = {{2, 7, 40, 0, 99}, {2, 3, 40, 0, 99}, {2, 7, 40, 0, 99}, {2, 6, 40, 0, 99}};
            final int[] dims = {0, 0, -1, 0};
            final boolean[] wantUp = {true, false, false, false};
            for (int k = 0; k < 4; k++) {
                final Object wo = new Object();
                DBNet.session(wo, dims[k]);
                DBNet.handle(DBNet.T_HELLO_REPLY, hello[k], new String[] {ids[k], "lvl"});
                final DBNet.Session s = DBNet.session(wo, dims[k]);
                check(s != null && s.remote == (k == 3 ? null : s.remote) && (s.remoteUp != null) == wantUp[k], "hello " + k + ": flags " + hello[k][1] + ", dimension " + dims[k] + ": the HeightsBeta stream is " + (wantUp[k] ? "on" : "off") + (k == 1 ? " (a server without it)" : k == 2 ? " (the Nether)" : k == 3 ? " (no chunk streaming)" : ""));
            }
            // a session with both streams: packets go to the stream of their dimension
            final Object wo = new Object();
            DBNet.session(wo, 0);
            DBNet.handle(DBNet.T_HELLO_REPLY, hello[0], new String[] {"hbmp", "lvl"});
            final DBNet.Session ses = DBNet.session(wo, 0);
            check(ses.remoteUp != null && ses.remoteUp.dim == DBNet.UP && ses.remote.dim == 0, "two streams: the world's chunks (dimension 0) and HeightsBeta's (dimension 1)");
            final byte[] raw = new byte[0];
            final byte[][] nb = {up[0], up[1]};
            final byte[] z = zlibRaw(HbRegion.nbt(7, 7, nb[0], nb[1], sky, blk, null, null));
            DBNet.handle(DBNet.T_CHUNK, DBRemote.pack(z, new int[] {1, 7, 7, 1700000777}), new String[0]);
            check(ses.remoteUp.get(7, 7) instanceof DBRemote.Data && ses.remote.get(7, 7) == null, "a chunk packet of dimension 1 goes to the HeightsBeta stream only");
            DBNet.handle(DBNet.T_CHUNK, DBRemote.pack(z, new int[] {0, 8, 8, 5}), new String[0]);
            check(ses.remote.get(8, 8) instanceof DBRemote.Data && ses.remoteUp.get(8, 8) == null, "... and one of dimension 0 to the world's");
            DBNet.handle(DBNet.T_NONE, new int[] {1, 9, 9, 9, 10}, new String[0]);
            DBNet.handle(DBNet.T_SAME, new int[] {1, 11, 11}, new String[0]);
            check(ses.remoteUp.get(9, 9) == DBRemote.NONE && ses.remoteUp.get(9, 10) == DBRemote.NONE && ses.remoteUp.get(11, 11) == DBRemote.SAME && ses.remote.get(9, 9) == null, "none / same answers of dimension 1 are the HeightsBeta stream's");
            // the questions of both streams go out, each with its own dimension
            ses.remote.want(3, 3); ses.remoteUp.want(3, 3); ses.remoteUp.want(3, 4);
            sent.clear();
            DBNet.pump(ses);
            final StringBuilder sb = new StringBuilder();
            for (int[] p : sent) sb.append(p[0]).append(':').append(p[1]).append('/').append((p.length - 2) / 3).append(' ');
            check(sent.size() == 2 && sent.get(0)[0] == DBNet.T_REQUEST && sent.get(0)[1] == 0 && sent.get(1)[0] == DBNet.T_REQUEST && sent.get(1)[1] == 1 && (sent.get(1).length - 2) / 3 == 2, "two request packets: dimension 0 (1 chunk) and dimension 1 (2 chunks): " + sb);

            // the manager: the question, the answer, the cache in servercache/<id>/HeightsBetaCache
            final DBNet.Session s1 = new DBNet.Session(new File(base, "servercache/hbmp1"), "hbmp1", false, 0);
            s1.remote = new DBRemote(0, 40); s1.remoteUp = new DBRemote(DBNet.UP, 40);
            final DBManager m = new DBManager(newWorld(new File(base, "nosave2"), false), s1);
            m.setWindow(-64, -64, 64, 64); m.setView(8.0, 70.0, 8.0, 128f);
            final Class<?>[] ii = {int.class, int.class};
            final Map<Long, DBChunk> mp = (Map<Long, DBChunk>) get(m, "map");
            DBChunk c = (DBChunk) call(m, "obtain", ii, 7, 7);
            mp.put(key(7, 7), c);
            int[] qa = s1.remoteUp.drain(100), qb = s1.remote.drain(100);
            check(c.up == null && qa != null && qa.length == 3 && qa[0] == 7 && qa[1] == 7 && qa[2] == 0 && qb != null && qb.length == 3, "multiplayer: the chunk is asked for in both streams (no save time held yet), drawn without a layer meanwhile");
            s1.remoteUp.onChunk(7, 7, 1700000777, z);
            call(m, "drainRedo", new Class<?>[] {int[].class}, (Object) new int[] {-64, -64, 64, 64});
            c = mp.get(key(7, 7));
            check(c.up != null && c.up.ht[4 * 16 + 4] == 74 && c.up.src == 1 && s1.remoteUp.stampOf(7, 7) == 1700000777, "the server's answer makes the chunk again, with its layer; its save time is kept");
            ((DBStore) get(m, "hbStore")).flush(); s1.remoteUp.flushStamps();
            final File hbc = new File(base, "servercache/hbmp1/HeightsBetaCache");
            check(new File(hbc, "r.0.0.dbc").isFile() && new File(hbc, "stamps.dat").isFile() && !new File(base, "servercache/hbmp1/stamps.dat").isFile(), "cached in servercache/<world id>/HeightsBetaCache (with its own save times)");
            m.stop = true;

            // the next session: the cached layer at once, its save time goes to the server; SAME keeps it, NONE takes it away
            for (int phase = 0; phase < 2; phase++) {
                final DBNet.Session s2 = new DBNet.Session(new File(base, "servercache/hbmp1"), "hbmp1", false, 0);
                s2.remote = new DBRemote(0, 40); s2.remoteUp = new DBRemote(DBNet.UP, 40);
                final DBManager m2 = new DBManager(newWorld(new File(base, "nosave2"), false), s2);
                m2.setWindow(-64, -64, 64, 64); m2.setView(8.0, 70.0, 8.0, 128f);
                final Map<Long, DBChunk> mp2 = (Map<Long, DBChunk>) get(m2, "map");
                final DBChunk d = (DBChunk) call(m2, "obtain", ii, 7, 7);
                mp2.put(key(7, 7), d);
                final int[] q = s2.remoteUp.drain(100);
                check(d.up != null && q != null && q.length == 3 && q[2] == 1700000777, "next session: the cached layer is drawn at once and the server is asked with its save time (" + (q == null ? "no question" : String.valueOf(q[2])) + ")");
                if (phase == 0) {
                    s2.remoteUp.onSame(7, 7);
                    call(m2, "drainRedo", new Class<?>[] {int[].class}, (Object) new int[] {-64, -64, 64, 64});
                    check(mp2.get(key(7, 7)) == d && s2.remoteUp.stampOf(7, 7) == 1700000777, "SAME: the chunk stays as it is");
                } else {
                    s2.remoteUp.onNone(7, 7);
                    call(m2, "drainRedo", new Class<?>[] {int[].class}, (Object) new int[] {-64, -64, 64, 64});
                    ((DBStore) get(m2, "hbStore")).flush();
                    final DBChunk e = mp2.get(key(7, 7));
                    check(e.up == null && new DBStore(null, hbc).get(7, 7) == null && s2.remoteUp.stampOf(7, 7) == 0, "NONE: the server has nothing up there any more: the layer is gone from the chunk and the cache");
                }
                m2.stop = true;
            }
            // a server without HeightsBeta (no second stream): the cache of what the game loaded is still used
            final DBNet.Session s3 = new DBNet.Session(new File(base, "servercache/hbmp1"), "hbmp1", false, 0);
            s3.remote = new DBRemote(0, 40);
            final DBManager m3 = new DBManager(newWorld(new File(base, "nosave2"), false), s3);
            m3.setWindow(-64, -64, 64, 64); m3.setView(8.0, 70.0, 8.0, 128f);
            check(((DBChunk) call(m3, "obtain", ii, 7, 7)).up == null, "no stream and nothing cached for the chunk: no layer");
            m3.stop = true;
        }

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILED");
        if (fail != 0) System.exit(1);
    }
}
