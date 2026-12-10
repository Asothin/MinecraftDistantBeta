import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * The seam of the lava at the edge of the High Detail Radius (Flowing Liquids): the lava of the zone is a ninth lower than a full block (the game's), the lava of the chunks beyond is a full block. The tops
 * of the lava next to such a chunk rise to its height along the shared edge, wherever the lava of the other side meets them, so that no black line is seen between the two. Run: LavaSeamTest dir
 */
public class LavaSeamTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static final int Y0 = 31, TOP = 47;                       // stone up to y 30, lava 31..47: the surface plane is y 48 (a multiple of 16: the cells of 2 .. 16 blocks have their tops there too)
    // a rock shore of 2 x 4 blocks on the far side of each of the four seams: no lava to meet there
    static boolean shore(int wx, int wz) {
        return wx >= 192 && wx <= 193 && wz >= 0 && wz <= 3 || wx >= -194 && wx <= -193 && wz >= 0 && wz <= 3
            || wz >= 192 && wz <= 193 && wx >= 0 && wx <= 3 || wz >= -194 && wz <= -193 && wx >= 0 && wx <= 3;
    }

    static byte[] data(int cx, int cz) {
        final byte[] b = new byte[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            final int wx = cx * 16 + x, wz = cz * 16 + z;
            for (int y = 0; y <= TOP; y++) b[(x * 16 + z) * 128 + y] = (byte) (y < Y0 || shore(wx, wz) ? 1 : 11);
        }
        return b;
    }

    static void light(DBChunk ch) {
        final byte[] sk = new byte[16384], bk = new byte[16384];
        for (int col = 0; col < 256; col++) for (int y = 0; y < 128; y++) {
            final int i = col * 128 + y, sh = (i & 1) << 2;
            sk[i >> 1] |= (byte) ((y > TOP ? 15 : 0) << sh);
        }
        ch.setLight(sk, bk);
    }

    static Long key(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }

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

    /** The top quads of the lava (horizontal extent in both directions) whose footprint covers the point (px, pz) of the surface of the lava (y 47 .. 49). */
    static List<Quad> topsAt(List<Quad> qs, double px, double pz) {
        final List<Quad> r = new ArrayList<Quad>();
        for (Quad q : qs) {
            if (q.type != DBTextures.LAVA) continue;
            if (max(q, 0) - min(q, 0) < 0.5 || max(q, 2) - min(q, 2) < 0.5) continue;
            if (min(q, 1) < TOP - 0.01 || max(q, 1) > TOP + 3.01) continue;
            if (px > min(q, 0) && px < max(q, 0) && pz > min(q, 2) && pz < max(q, 2)) r.add(q);
        }
        return r;
    }

    /** The height of the top quad q at the corner nearest to (x, z). */
    static double cornerY(Quad q, double x, double z) {
        double best = 1e9, y = 0;
        for (int k = 0; k < 4; k++) { final double d = Math.abs(q.p[k][0] - x) + Math.abs(q.p[k][2] - z); if (d < best) { best = d; y = q.p[k][1]; } }
        return best < 1e-4 ? y : Double.NaN;
    }

    static Method scan; static DBManager mgr; static Map<Long, DBTile> outbox; static Map<Long, DBChunk> map;

    static void install(byte[] cache) {
        final byte[] md = new byte[16384];
        map.clear();
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            final byte[] b = data(cx, cz);
            final short[] mats = new short[32768];
            DBBlocks.cook(b, md, mats, new int[4096]);
            final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
            Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830); light(ch);
            ch.ex = DBBlocks.extras(b, md, true, false, true); ch.exOk = true; ch.exHd = true; ch.exRot = false; ch.exFlow = true;
            map.put(key(cx, cz), ch);
        }
    }

    static List<Quad> run(boolean flow, int maxLevel) throws Exception {
        mod_DistantBeta.highDetailRender = true; mod_DistantBeta.flowingLiquids = flow; mod_DistantBeta.maxLevel = maxLevel;
        for (Object o : new ArrayList<Object>(outbox.keySet())) outbox.remove(o);
        final Field ts = DBManager.class.getDeclaredField("tileSt"); ts.setAccessible(true); ((Map<?, ?>) ts.get(mgr)).clear();
        mgr.setWindow(-128, -128, 128, 128);
        scan.invoke(mgr, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        return quads(outbox);
    }

    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBTile.gpu = true;
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.textures = true;
        mod_DistantBeta.waterTransparency = false; mod_DistantBeta.iceTransparency = false; mod_DistantBeta.exactTextures = false; mod_DistantBeta.blockRotation = false;
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.detailCurve = 1f;
        mgr = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        map = (Map<Long, DBChunk>) mapF.get(mgr);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(mgr, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(mgr, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(mgr, true);
        outbox = (Map<Long, DBTile>) ob.get(mgr);
        install(null);

        final double LOW = TOP + 8.0 / 9.0, FULL = TOP + 1.0;
        for (int ml = 0; ml <= 2; ml += 2) {
            final String tag = "(cells up to " + (1 << ml) + " blocks) ";
            final List<Quad> qs = run(true, ml);
            // ---- the four seams: the HD edge corners meet the far side's top
            // east: x = 192 (HD chunk 176..191 | far chunk 192..)  west: x = -192 (far .. -193 | HD -192..)  south: z = 192  north: z = -192
            final int[][] seams = {{192, 0, 1, 0}, {-192, 0, -1, 0}, {0, 192, 0, 1}, {0, -192, 0, -1}};     // {x, z, dx, dz}: the seam line and the direction towards the far side
            final String[] names = {"east", "west", "south", "north"};
            for (int s = 0; s < 4; s++) {
                int bad = 0, n = 0; double lo = 1e9, hi = -1e9;
                final boolean alongZ = seams[s][2] != 0;                                   // east / west: the seam is the line x = const and runs along z
                for (int t = 10; t < 15; t++) {                                            // 5 blocks along the seam, clear of the shore of the test and of the corners of the zone
                    final double along = t + 40.5;
                    final double px = alongZ ? seams[s][0] : along, pz = alongZ ? along : seams[s][1];
                    final List<Quad> hd = topsAt(qs, px - 0.5 * seams[s][2], pz - 0.5 * seams[s][3]), far = topsAt(qs, px + 0.5 * seams[s][2], pz + 0.5 * seams[s][3]);
                    if (hd.size() != 1 || far.size() != 1) { bad++; System.out.println("   " + names[s] + " " + t + ": " + hd.size() + " / " + far.size() + " top quads"); continue; }
                    for (int e = 0; e < 2; e++) {                                          // the two ends of the shared edge
                        final double x = alongZ ? seams[s][0] : Math.floor(along) + e, z = alongZ ? Math.floor(along) + e : seams[s][1];
                        final double yh = cornerY(hd.get(0), x, z), yf = cornerY(far.get(0), x, z);
                        n++;
                        if (Double.isNaN(yh) || Double.isNaN(yf) || !near(yh, yf)) { bad++; System.out.println("   " + names[s] + " " + t + " end " + e + ": zone " + yh + ", far side " + yf); }
                        lo = Math.min(lo, yh); hi = Math.max(hi, yh);
                    }
                }
                check(bad == 0 && n == 10, tag + names[s] + " seam: the lava of the zone is as high as the lava beyond along the edge (" + n + " corners, " + lo + " .. " + hi + ")");
            }
            // ---- away from the seams the game's heights
            {   final List<Quad> in = topsAt(qs, 150.5, 50.5);
                check(in.size() == 1 && near(cornerY(in.get(0), 150, 50), LOW) && near(cornerY(in.get(0), 151, 51), LOW), tag + "inside the zone the lava keeps the game's height (" + (in.size() == 1 ? cornerY(in.get(0), 150, 50) : -1) + ")");
                final List<Quad> nx = topsAt(qs, 191.5, 50.5), nx2 = topsAt(qs, 190.5, 50.5);
                check(nx.size() == 1 && near(cornerY(nx.get(0), 191, 50), LOW) && near(cornerY(nx.get(0), 191, 51), LOW) && near(cornerY(nx.get(0), 192, 50), FULL) && near(cornerY(nx.get(0), 192, 51), FULL),
                    tag + "the last block before the seam: a ramp from " + LOW + " to the full height at the edge (" + (nx.size() == 1 ? cornerY(nx.get(0), 191, 50) + " .. " + cornerY(nx.get(0), 192, 50) : "?") + ")");
                check(nx2.size() == 1 && near(cornerY(nx2.get(0), 190, 50), LOW) && near(cornerY(nx2.get(0), 191, 50), LOW), tag + "the block before it is not affected (" + (nx2.size() == 1 ? cornerY(nx2.get(0), 191, 50) : -1) + ")");
            }
            // ---- a rock shore beyond the seam: no lava to meet: the lava stays at the game's height there, and the corners it shares with lava blocks are agreed on (all four seams)
            if (ml == 0) for (int s = 0; s < 4; s++) {
                final boolean alongZ = seams[s][2] != 0;
                final double line = alongZ ? seams[s][0] : seams[s][1];
                final double[] h = new double[6];                                          // the height of the lava of the zone at the seam, at the corners 1 .. 5 along it (the shore covers 0 .. 3: the blocks 0 .. 3, the corners 0 .. 4 around them)
                final double[] h2 = new double[6];
                boolean ok = true;
                for (int al = 0; al < 6; al++) {
                    // the block of the zone at `al` along the seam: its two corners on the seam
                    final double ax = alongZ ? line - 0.5 * seams[s][2] : al + 0.5, az = alongZ ? al + 0.5 : line - 0.5 * seams[s][3];
                    final List<Quad> hd = topsAt(qs, ax, az);
                    if (hd.size() != 1) { ok = false; continue; }
                    h[al] = cornerY(hd.get(0), alongZ ? line : al, alongZ ? al : line);               // the corner at `al`
                    h2[al] = cornerY(hd.get(0), alongZ ? line : al + 1, alongZ ? al + 1 : line);       // the corner at `al + 1`
                }
                // the rock beyond covers the blocks 0 .. 3: of their corners 0 .. 4 the first (shared with the lava block -1) and the last (with the lava block 4) are full, 1 .. 3 are low; blocks 4 and 5: full
                check(ok && near(h[0], FULL) && near(h2[0], LOW) && near(h[1], LOW) && near(h2[1], LOW) && near(h[2], LOW) && near(h2[2], LOW) && near(h[3], LOW) && near(h2[3], FULL) && near(h[4], FULL) && near(h2[4], FULL) && near(h[5], FULL),
                    tag + names[s] + " shore: rock beyond keeps the game's height, the corner shared with the lava beyond is the full height for both blocks (" + h[2] + ", " + h2[3] + " / " + h[4] + ", " + h2[4] + ")");
            }
        }
        // ---- Flowing Liquids off: the lava is a full block everywhere, as before
        {   final List<Quad> qs = run(false, 0);
            final List<Quad> in = topsAt(qs, 150.5, 50.5), edge = topsAt(qs, 191.5, 50.5);
            check(in.size() == 1 && near(cornerY(in.get(0), 150, 50), FULL) && edge.size() == 1 && near(cornerY(edge.get(0), 192, 50), FULL), "Flowing Liquids off: full blocks (" + (in.size() == 1 ? cornerY(in.get(0), 150, 50) : -1) + ")");
        }
        // ---- the zone moves: a chunk that was beyond the zone is in it afterwards, the ramp goes (the tile of the zone chunk next to it is built again)
        {   run(true, 0);
            mod_DistantBeta.highDetailRadius = 80;                                    // the zone reaches x 208: the chunk 192..207 is in it now, the seam is at 208
            scan.invoke(mgr, 0.0, 70.0, 0.0, 160f, 500f, true, true);
            final List<Quad> qs = quads(outbox);
            final List<Quad> was = topsAt(qs, 191.5, 50.5), now = topsAt(qs, 207.5, 50.5);
            check(was.size() == 1 && near(cornerY(was.get(0), 192, 50), LOW) && now.size() == 1 && near(cornerY(now.get(0), 208, 50), FULL),
                "the zone grows by a chunk: the old seam has no ramp any more (" + (was.size() == 1 ? cornerY(was.get(0), 192, 50) : -1) + "), the new one has (" + (now.size() == 1 ? cornerY(now.get(0), 208, 50) : -1) + ")");
            mod_DistantBeta.highDetailRadius = 64;
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
