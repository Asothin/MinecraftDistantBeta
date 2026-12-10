import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Block Rotation outside the High Detail Radius (build 91): the blocks with a front / a rotation show their faces at every distance.
 * 1:1 cells beyond the zone (maxLevel 0): the same faces as in the zone, no levers / extended pistons (shapes of the zone), chests.
 * Cells of 2 and 4 blocks (the majority block of s * s * s blocks): the plain cubes as before. rotReach: which chunks are collected (follows the detail curve).
 * Run: RotFarTest dir
 */
public class RotFarTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static class Quad { int type; double[][] p = new double[4][3]; float[][] uv = new float[4][2]; double[] c = new double[3]; }

    static List<Quad> quads(Map<Long, DBTile> outbox) {
        final List<Quad> all = new ArrayList<Quad>();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                if (t.bGlow[b] || t.trans(b) != 0 || t.bType[b] < 0) continue;
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final Quad q = new Quad();
                    q.type = t.bType[b];
                    for (int k = 0; k < 4; k++) {
                        final int vi = t.bStart[b] + v + k;
                        q.p[k][0] = t.src[vi * 3] + t.ox; q.p[k][1] = t.src[vi * 3 + 1]; q.p[k][2] = t.src[vi * 3 + 2] + t.oz;
                        q.uv[k][0] = t.uv.get(vi * 2); q.uv[k][1] = t.uv.get(vi * 2 + 1);
                        for (int a = 0; a < 3; a++) q.c[a] += q.p[k][a] / 4;
                    }
                    all.add(q);
                }
            }
        }
        return all;
    }

    /** Quads whose middle lies in the box (inclusive). */
    static List<Quad> inBox(List<Quad> qs, double x0, double x1, double y0, double y1, double z0, double z1) {
        final List<Quad> out = new ArrayList<Quad>();
        final double e = 1e-4;
        for (Quad q : qs) if (q.c[0] >= x0 - e && q.c[0] <= x1 + e && q.c[1] >= y0 - e && q.c[1] <= y1 + e && q.c[2] >= z0 - e && q.c[2] <= z1 + e) out.add(q);
        return out;
    }

    /** The face dir (0 -y, 1 +y, 2 -z, 3 +z, 4 -x, 5 +x) of the cube [x, x + s] x [y, y + s] x [z, z + s]: its quads. */
    static List<Quad> faceOf(List<Quad> qs, double x, double y, double z, int s, int dir) {
        final double ex = dir == 4 ? x : dir == 5 ? x + s : x + s / 2.0, ey = dir == 0 ? y : dir == 1 ? y + s : y + s / 2.0, ez = dir == 2 ? z : dir == 3 ? z + s : z + s / 2.0;
        final List<Quad> out = new ArrayList<Quad>();
        for (Quad q : qs) {
            if (Math.abs(q.c[0] - ex) > 1e-3 || Math.abs(q.c[1] - ey) > 1e-3 || Math.abs(q.c[2] - ez) > 1e-3) continue;
            double w = 0; for (int k = 1; k < 4; k++) for (int a = 0; a < 3; a++) w = Math.max(w, Math.abs(q.p[k][a] - q.p[0][a]));
            if (w < s - 0.01 || w > s * 1.5 + 0.01) continue;
            out.add(q);
        }
        return out;
    }

    static int tile(List<Quad> qs, double x, double y, double z, int s, int dir) {
        final List<Quad> f = faceOf(qs, x, y, z, s, dir);
        return f.size() == 1 ? f.get(0).type : f.isEmpty() ? -1 : -2;
    }

    static String tiles(List<Quad> qs, double x, double y, double z, int s) {
        final StringBuilder b = new StringBuilder();
        for (int d = 0; d < 6; d++) b.append(d == 0 ? "" : ",").append(tile(qs, x, y, z, s, d));
        return b.toString();
    }

    static byte[] B, M;
    static void put(int lx, int y, int lz, int id, int md) {
        final int i = (lx * 16 + lz) * 128 + y;
        B[i] = (byte) id;
        M[i >> 1] = (byte) ((i & 1) == 0 ? (M[i >> 1] & 0xF0) | md : (M[i >> 1] & 0x0F) | (md << 4));
    }
    static void fill(int x0, int y0, int z0, int x1, int y1, int z1, int id, int md) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) put(x, y, z, id, md);
    }

    static void ground() {
        B = new byte[32768]; M = new byte[16384];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) B[(x * 16 + z) * 128 + y] = 1; B[(x * 16 + z) * 128 + 50] = 12; }
    }

    static DBChunk chunk(boolean hd, boolean rot, boolean withEx) {
        final short[] mats = new short[32768];
        DBBlocks.cook(B, M, mats, new int[4096]);
        final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
        Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
        if (withEx) { ch.ex = DBBlocks.extras(B, M, hd, rot); ch.exOk = true; ch.exHd = hd; ch.exRot = rot; }
        return ch;
    }

    static DBManager mgr;
    static Method scan;
    static Map<Long, DBTile> outbox;
    static Map<Long, DBChunk> map;
    static final int CX = 20;                                 // x 320..335: far beyond the High Detail Radius (the game's area ends at 128, the radius 64)

    static void install(byte[] b1, byte[] m1, boolean withEx) {
        map.clear();
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            DBChunk ch;
            if (cx == CX && cz == 0) { B = b1; M = m1; ch = chunk(false, true, withEx); }
            else { ground(); ch = chunk(false, false, false); }
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ch);
        }
    }

    static boolean errs() throws Exception {
        boolean err = false;
        final Field msF = DBManager.class.getDeclaredField("meshers"); msF.setAccessible(true);
        final Object[] ms = (Object[]) msF.get(mgr);
        if (ms != null) for (Object o : ms) { final Field f = o.getClass().getDeclaredField("buildErrLogged"); f.setAccessible(true); if (f.getBoolean(o)) err = true; f.setBoolean(o, false); }
        return err;
    }

    static List<Quad> run(boolean hd, boolean rot, int maxLevel, float curve) throws Exception {
        mod_DistantBeta.highDetailRender = hd; mod_DistantBeta.blockRotation = rot;
        mod_DistantBeta.maxLevel = maxLevel; mod_DistantBeta.detailCurve = curve;
        outbox.clear();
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
        mod_DistantBeta.waterTransparency = false; mod_DistantBeta.iceTransparency = false; mod_DistantBeta.exactTextures = false;
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0;
        mgr = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        map = (Map<Long, DBChunk>) mapF.get(mgr);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(mgr, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(mgr, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(mgr, true);
        outbox = (Map<Long, DBTile>) ob.get(mgr);
        final double X0 = CX * 16;

        // ---- 1:1 cells beyond the zone (maxLevel 0: every chunk at cell size 1)
        ground(); final byte[] b1 = B, m1 = M;
        for (int k = 0; k < 4; k++) put(1 + 2 * k, 51, 1, 61, 2 + k);                       // furnaces facing 2..5
        put(9, 51, 1, 58, 0);                                                              // crafting table
        for (int k = 0; k < 4; k++) put(1 + 2 * k, 51, 4, 86, k);                          // pumpkins
        put(9, 51, 4, 44, 4);                                                              // slab 44:4
        for (int k = 0; k < 6; k++) put(1 + 2 * k, 51, 7, 33, k);                          // pistons
        put(1, 51, 10, 33, 1 | 8); put(1, 52, 10, 34, 1);                                  // an extended piston (a shape of the zone)
        put(5, 51, 10, 69, 5);                                                             // a lever (a shape of the zone)
        put(1, 51, 13, 54, 0);                                                             // a chest
        put(7, 51, 13, 54, 0); put(8, 51, 13, 54, 0);                                      // a double chest
        put(15, 51, 6, 54, 0); put(6, 51, 15, 54, 0);                                      // chests on the rim of the chunk
        install(b1, m1, true);
        List<Quad> q = run(true, true, 0, 1f);
        check(!errs(), "no tile failed to build");
        for (int k = 0; k < 4; k++) {
            final double X = X0 + 1 + 2 * k; final int fr = 2 + k;
            boolean ok = tile(q, X, 51, 1, 1, 1) == 62;
            for (int d = 2; d < 6; d++) ok &= tile(q, X, 51, 1, 1, d) == (d == fr ? 44 : 45);
            check(ok, "beyond the zone, 1:1: furnace with metadata " + fr + " has its front on face " + fr + " [" + tiles(q, X, 51, 1, 1) + "]");
        }
        check(tile(q, X0 + 9, 51, 1, 1, 2) == 60 && tile(q, X0 + 9, 51, 1, 1, 3) == 59 && tile(q, X0 + 9, 51, 1, 1, 1) == 43, "crafting table: -z 60, +z 59, top 43 [" + tiles(q, X0 + 9, 51, 1, 1) + "]");
        { final int[] want = {3, 4, 2, 5}; boolean ok = true;
          for (int k = 0; k < 4; k++) for (int d = 2; d < 6; d++) ok &= tile(q, X0 + 1 + 2 * k, 51, 4, 1, d) == (d == want[k] ? 119 : 118);
          check(ok, "pumpkins: the face on the side of their metadata"); }
        { boolean ok = true;
          for (int o = 1; o < 6; o++) for (int d = 1; d < 6; d++) ok &= tile(q, X0 + 1 + 2 * o, 51, 7, 1, d) == (d == o ? 107 : d == (o ^ 1) ? 109 : 108);
          check(ok, "pistons: front 107, back 109, sides 108"); }
        { final List<Quad> slab = inBox(q, X0 + 9, X0 + 10, 51.1, 52, 4, 5); boolean ok = !slab.isEmpty();
          for (Quad x : slab) ok &= x.type == 6;
          check(ok, "slab 44:4: tile 6 on every face (" + slab.size() + " quads)"); }
        { int lv = 0, arm = 0; for (Quad x : q) { if (x.type == 96) lv++; if (x.type == 110) arm++; }
          check(lv == 0, "the lever (a shape of the High Detail zone) is not drawn here (" + lv + ")");
          check(arm == 0, "the extended piston is the plain cube here: no inner face (tile 110) (" + arm + ")");
          check(tile(q, X0 + 1, 51, 10, 1, 3) == 107, "...with the plain tile on its sides"); }
        check(tile(q, X0 + 1, 51, 13, 1, 3) == 27 && tile(q, X0 + 1, 51, 13, 1, 2) == 26, "a single chest: front 27 on +z [" + tiles(q, X0 + 1, 51, 13, 1) + "]");
        check(tile(q, X0 + 7, 51, 13, 1, 3) == 41 && tile(q, X0 + 8, 51, 13, 1, 3) == 42, "a double chest: the halves 41 / 42 [" + tiles(q, X0 + 7, 51, 13, 1) + " | " + tiles(q, X0 + 8, 51, 13, 1) + "]");
        check(tile(q, X0 + 15, 51, 6, 1, 3) == 27 && tile(q, X0 + 15, 51, 6, 1, 5) == 26, "a chest at the rim of its chunk: no failure, front on +z");
        // the setting OFF: the plain cubes
        { final List<Quad> off = run(true, false, 0, 1f);
          boolean ok = true; for (int k = 0; k < 4; k++) for (int d = 2; d < 6; d++) ok &= tile(off, X0 + 1 + 2 * k, 51, 1, 1, d) == 45;
          check(ok && !errs(), "OFF: the furnaces are plain cubes beyond the zone");
          check(tile(off, X0 + 1, 51, 4, 1, 3) == 118 && tile(off, X0 + 1, 51, 13, 1, 3) == 26, "OFF: no pumpkin face, tile 26 on the chest"); }
        // High Detail OFF and High Detail Radius 0: the orientation does not need the zone
        mod_DistantBeta.highDetailRadius = 0;
        { final List<Quad> nz = run(false, true, 0, 1f);
          check(!errs() && tile(nz, X0 + 3, 51, 1, 1, 3) == 44 && tile(nz, X0 + 1, 51, 13, 1, 3) == 27, "High Detail Radius 0, High Detail OFF: the faces are there all the same");
          int lv = 0; for (Quad x : nz) if (x.type == 96) lv++;
          check(lv == 0, "...and still no levers"); }
        mod_DistantBeta.highDetailRadius = 64;

        // ---- chunks from a cache without the blocks of Block Rotation: drawn as they are
        install(b1, m1, false);
        { final List<Quad> old = run(true, true, 0, 1f);
          check(!errs() && tile(old, X0 + 3, 51, 1, 1, 3) == 45, "a chunk without the blocks of Block Rotation (an old cache entry): plain cubes, nothing breaks"); }

        // ---- cells of 2 and 4 blocks (maxLevel 1 / 2, curve 0: every chunk beyond the zone at that size): made of the majority block, no faces of single blocks: the plain cubes as before
        ground(); final byte[] b2 = B, m2 = M;
        fill(0, 52, 0, 3, 53, 3, 61, 3);                                                   // furnaces facing +z
        fill(8, 52, 0, 9, 53, 1, 33, 1);                                                   // pistons facing up
        fill(12, 52, 0, 13, 53, 1, 58, 0);                                                 // crafting tables
        fill(0, 52, 8, 1, 53, 9, 43, 4);                                                   // double slabs 43:4
        fill(4, 52, 8, 5, 53, 9, 86, 1);                                                   // pumpkins facing -x
        install(b2, m2, true);
        for (int ml = 1; ml <= 2; ml++) {
            q = run(true, true, ml, 0f);
            check(!errs(), ml + ": cells of " + (1 << ml) + " blocks: no tile failed to build");
            final int cs = 1 << ml;
            // the cells are plain: tile 45 (furnace sides), 107 (piston), 60 (crafting table), 5 (slab sides), 118 (pumpkin)
            check(tile(q, X0, 52, 0, cs, 2) == 45 && tile(q, X0, 52, 0, cs, 1) == 62, "cells of " + cs + ": furnaces are the plain cube [" + tiles(q, X0, 52, 0, cs) + "]");
            if (cs == 2) {
                check(tile(q, X0 + 8, 52, 0, cs, 1) == 107 && tile(q, X0 + 8, 52, 0, cs, 3) == 107, "cells of 2: pistons are the plain cube (107 on every side)");
                check(tile(q, X0 + 12, 52, 0, cs, 3) == 60 && tile(q, X0 + 12, 52, 0, cs, 2) == 60, "cells of 2: crafting tables are the plain cube (60 on every side)");
            }
        }

        // ---- how far the chunks are meshed 1:1: rotReach follows the detail curve (and never misses a chunk at cell size 1)
        { final Method reach = DBManager.class.getDeclaredMethod("rotReach", int.class, int.class, int[].class); reach.setAccessible(true);
          final int[] win = {-128, -128, 128, 128};
          mod_DistantBeta.highDetailRender = true; mod_DistantBeta.blockRotation = true; mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.radius = 500;
          boolean never = true; String why = "";
          for (int ml = 0; ml <= 4; ml++) for (float cu : new float[] {0f, 0.5f, 1f, 2f, 3f}) {
              mod_DistantBeta.maxLevel = ml; mod_DistantBeta.detailCurve = cu;
              final double hd = 64, span = Math.max(16.0, 500 - 128), rest = Math.max(16.0, span - hd);
              for (int cx = 8; cx < 60; cx++) {
                  final double e = (cx * 16 + 8) - 128;
                  if (e > 500) break;
                  final double t = Math.max(0.0, Math.min(1.0, (e - hd) / rest));
                  final double uu = cu <= 0f ? ml + 1 : Math.pow(t, cu) * (ml + 1);
                  final int level = e <= 64 ? 0 : Math.min(ml, (int) Math.floor(uu));
                  final boolean r = (Boolean) reach.invoke(mgr, cx, 0, win);
                  if ((level == 0 || uu < 1.15 && cu > 0f) && !r) { never = false; why = " (maxLevel " + ml + ", curve " + cu + ", e " + e + ")"; }
              }
          }
          check(never, "rotReach: every chunk that can be at cell size 1 is covered" + why);
          mod_DistantBeta.maxLevel = 0; mod_DistantBeta.detailCurve = 1f;
          check((Boolean) reach.invoke(mgr, 30, 0, win) && !(Boolean) reach.invoke(mgr, 100, 0, win), "maxLevel 0: the whole radius (and not beyond it)");
          mod_DistantBeta.maxLevel = 4; mod_DistantBeta.detailCurve = 1f;
          check((Boolean) reach.invoke(mgr, 12, 0, win) && !(Boolean) reach.invoke(mgr, 40, 0, win), "maxLevel 4: the near stretch only, not the far terrain with its big cells");
          mod_DistantBeta.maxLevel = 1; mod_DistantBeta.detailCurve = 0f;
          check((Boolean) reach.invoke(mgr, 12, 0, win) && !(Boolean) reach.invoke(mgr, 30, 0, win), "curve 0 (every mesh at the largest size): only the zone");
          mod_DistantBeta.blockRotation = false; mod_DistantBeta.maxLevel = 0;
          check(!(Boolean) reach.invoke(mgr, 12, 0, win), "Block Rotation OFF: nothing is collected");
          mod_DistantBeta.blockRotation = true; mod_DistantBeta.maxLevel = 1; mod_DistantBeta.detailCurve = 1f;
        }

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
