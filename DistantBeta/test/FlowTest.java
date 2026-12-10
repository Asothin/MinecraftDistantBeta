import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Flowing Liquids (flowingLiquids, build 92): within the High Detail Radius (also with High Detail off) water and lava get the heights the game gives them from their stored levels:
 * every corner of the top is made of the four blocks around it (RenderBlocks.getFluidHeight), the sides run from the floor of the block to those corners, the lava has them too and is
 * not opaque for what stands against it. Off (and outside the radius): the flat surfaces as before. Run: FlowTest dir
 */
public class FlowTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static final int CX = 9, CZ = 0;                        // the chunks with the liquids: (9, 0), (10, 0), (9, 1), (10, 1): x 144..175, z 0..31 (beyond the render area [-128, 128]: in the zone)
    static final byte[][] B = new byte[4][], M = new byte[4][];      // chunk 0 = (9,0), 1 = (10,0), 2 = (9,1), 3 = (10,1)

    static void ground(int k) {
        B[k] = new byte[32768]; M[k] = new byte[16384];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) B[k][(x * 16 + z) * 128 + y] = 1; B[k][(x * 16 + z) * 128 + 50] = 12; }
    }

    /** Sets world block (wx, y, wz) (x 144..175, z 0..31). */
    static void put(int wx, int y, int wz, int id, int md) {
        final int k = (wx >= 160 ? 1 : 0) + (wz >= 16 ? 2 : 0), lx = wx & 15, lz = wz & 15, i = (lx * 16 + lz) * 128 + y;
        B[k][i] = (byte) id;
        M[k][i >> 1] = (byte) ((i & 1) == 0 ? (M[k][i >> 1] & 0xF0) | md : (M[k][i >> 1] & 0x0F) | (md << 4));
    }

    static int idAt(int wx, int y, int wz) {
        if (wx < 144 || wx > 175 || wz < 0 || wz > 31) return y < 50 ? 1 : y == 50 ? 12 : 0;
        final int k = (wx >= 160 ? 1 : 0) + (wz >= 16 ? 2 : 0);
        return y < 0 || y > 127 ? 0 : B[k][(((wx & 15) * 16) + (wz & 15)) * 128 + y] & 255;
    }
    static int mdAt(int wx, int y, int wz) {
        if (wx < 144 || wx > 175 || wz < 0 || wz > 31 || y < 0 || y > 127) return 0;
        final int k = (wx >= 160 ? 1 : 0) + (wz >= 16 ? 2 : 0), i = (((wx & 15) * 16) + (wz & 15)) * 128 + y;
        final int b = M[k][i >> 1];
        return (i & 1) == 0 ? b & 15 : (b >> 4) & 15;
    }

    // ---- the game's own rules, written down from the block code (RenderBlocks.getFluidHeight, Material.isSolid), independent of the mesher
    static int kindOf(int id) { return id == 8 || id == 9 ? 1 : id == 10 || id == 11 ? 2 : 0; }
    static boolean solidId(int id) {
        switch (id) {
            case 0: case 8: case 9: case 10: case 11: case 6: case 31: case 32: case 37: case 38: case 39: case 40: case 50: case 51: case 55: case 59: case 65: case 66: case 27: case 28: case 69: case 75: case 76: case 77: case 83: case 93: case 94: case 78: return false;
            default: return true;
        }
    }
    static double refCorner(int cx, int y, int cz, int kind) {              // the corner at the smaller x / z of block (cx, cz)
        double f = 0; int l = 0;
        for (int i = 0; i < 4; i++) {
            final int bx = cx - (i & 1), bz = cz - ((i >> 1) & 1);
            if (kindOf(idAt(bx, y + 1, bz)) == kind) return 1.0;
            final int id = idAt(bx, y, bz);
            if (kindOf(id) != kind) { if (!solidId(id)) { f += 1; l++; } }
            else {
                final int lv = mdAt(bx, y, bz);
                final double p = ((lv >= 8 ? 0 : lv) + 1) / 9.0;
                if (lv >= 8 || lv == 0) { f += p * 10; l += 10; }
                f += p; l++;
            }
        }
        return 1.0 - f / l;
    }

    static class Quad { int type; double[][] p = new double[4][3]; float[][] uv = new float[4][2]; double[] c = new double[3]; boolean glow; int trans; }

    static List<Quad> quads(Map<Long, DBTile> outbox, boolean opaqueOnly) {
        final List<Quad> all = new ArrayList<Quad>();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                if (t.bGlow[b] || t.bType[b] < 0) continue;
                if (opaqueOnly && t.trans(b) != 0) continue;
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final Quad q = new Quad();
                    q.type = t.bType[b]; q.trans = t.trans(b);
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

    /** The top quad (not at a whole height) of the 1 x 1 footprint of block (X, Z) with the given tile type, or null. Heights by corner: [x1z1, x1z2, x2z2, x2z1]. */
    static double[] topOf(List<Quad> qs, int X, int Z, int type, int Y) {
        double[] found = null; int n = 0;
        for (Quad q : qs) {
            if (q.type != type) continue;
            boolean flatXZ = true;
            double mnx = 1e9, mxx = -1e9, mnz = 1e9, mxz = -1e9, mny = 1e9, mxy = -1e9;
            for (int k = 0; k < 4; k++) { mnx = Math.min(mnx, q.p[k][0]); mxx = Math.max(mxx, q.p[k][0]); mnz = Math.min(mnz, q.p[k][2]); mxz = Math.max(mxz, q.p[k][2]); mny = Math.min(mny, q.p[k][1]); mxy = Math.max(mxy, q.p[k][1]); }
            if (Math.abs(mnx - X) > 1e-4 || Math.abs(mxx - X - 1) > 1e-4 || Math.abs(mnz - Z) > 1e-4 || Math.abs(mxz - Z - 1) > 1e-4) continue;
            if (mny < Y - 1e-4 || mxy > Y + 1 + 1e-4) continue;
            if (mxy <= Y + 1e-4) continue;                                  // flat at the floor of the block: its underside
            final double[] h = new double[4];
            for (int k = 0; k < 4; k++) {
                final int ix = Math.abs(q.p[k][0] - X) < 1e-4 ? 0 : 1, iz = Math.abs(q.p[k][2] - Z) < 1e-4 ? 0 : 1;
                h[ix == 0 ? (iz == 0 ? 0 : 1) : (iz == 0 ? 3 : 2)] = q.p[k][1] - Y;
            }
            found = h; n++;
        }
        return n == 1 ? found : null;
    }

    /** The game's light, as a saved chunk has it (the chunks of the game are lit; the run-length columns of 128 blocks are longer than the grid column of low terrain). */
    static void light(DBChunk ch) {
        final byte[] sk = new byte[16384], bk = new byte[16384];
        for (int col = 0; col < 256; col++) for (int y = 0; y < 128; y++) {
            final int i = col * 128 + y, sh = (i & 1) << 2;
            final int sky = y > 50 ? 15 : y > 47 ? 4 : 0, blk = (col * 7 + y) % 23 == 0 ? 9 : 0;
            sk[i >> 1] |= (byte) (sky << sh); bk[i >> 1] |= (byte) (blk << sh);
        }
        ch.setLight(sk, bk);
    }

    static DBChunk chunk(int k, boolean hd, boolean rot, boolean flow, boolean withEx) {
        final short[] mats = new short[32768];
        DBBlocks.cook(B[k], M[k], mats, new int[4096]);
        final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
        Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830); light(ch);
        if (withEx) { ch.ex = DBBlocks.extras(B[k], M[k], hd, rot, flow); ch.exOk = true; ch.exHd = hd; ch.exRot = rot; ch.exFlow = flow; }
        return ch;
    }

    static Method scan; static DBManager mgr; static Map<Long, DBTile> outbox; static Map<Long, DBChunk> map;
    static Long key(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }

    static void install(boolean hdEx, boolean rotEx, boolean flowEx, boolean withEx) {
        final byte[] g = new byte[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) g[(x * 16 + z) * 128 + y] = 1; g[(x * 16 + z) * 128 + 50] = 12; }
        final short[] gm = new short[32768];
        DBBlocks.cook(g, new byte[16384], gm, new int[4096]);
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            DBChunk ch;
            final int k = cx == CX && cz == CZ ? 0 : cx == CX + 1 && cz == CZ ? 1 : cx == CX && cz == CZ + 1 ? 2 : cx == CX + 1 && cz == CZ + 1 ? 3 : -1;
            if (k >= 0) ch = chunk(k, hdEx, rotEx, flowEx, withEx);
            else { ch = new DBChunk(); ch.setFromDense(gm); ch.src = 1; Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830); light(ch); }
            map.put(key(cx, cz), ch);
        }
    }

    static boolean errs() throws Exception {
        boolean err = false;
        final Field msF = DBManager.class.getDeclaredField("meshers"); msF.setAccessible(true);
        final Object[] ms = (Object[]) msF.get(mgr);
        if (ms != null) for (Object o : ms) { final Field f = o.getClass().getDeclaredField("buildErrLogged"); f.setAccessible(true); if (f.getBoolean(o)) err = true; f.setBoolean(o, false); }
        return err;
    }

    static List<Quad> run(boolean hd, boolean flow, boolean opaqueOnly) throws Exception {
        mod_DistantBeta.highDetailRender = hd; mod_DistantBeta.flowingLiquids = flow;
        mgr.setWindow(-128, -128, 128, 128);
        scan.invoke(mgr, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        return quads(outbox, opaqueOnly);
    }

    /** Is there a quad of the tile type whose 1 x 1 footprint is block (X, Z), flat at height y? */
    static boolean flatAt(List<Quad> qs, int X, int Z, int type, double y) {
        for (Quad q : qs) {
            if (q.type != type || !near(q.c[0], X + .5) || !near(q.c[2], Z + .5) || !near(q.c[1], y)) continue;
            boolean flat = true; for (int k = 1; k < 4; k++) flat &= near(q.p[k][1], q.p[0][1]);
            if (flat) return true;
        }
        return false;
    }

    static boolean near(double a, double b) { return Math.abs(a - b) < 1e-4; }
    static boolean near(double[] h, double a, double b, double c, double d) { return h != null && near(h[0], a) && near(h[1], b) && near(h[2], c) && near(h[3], d); }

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
        mod_DistantBeta.blockRotation = false;
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.maxLevel = 0; mod_DistantBeta.detailCurve = 1f;
        mgr = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        map = (Map<Long, DBChunk>) mapF.get(mgr);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(mgr, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(mgr, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(mgr, true);
        outbox = (Map<Long, DBTile>) ob.get(mgr);
        final int W = DBTextures.WATER, L = DBTextures.LAVA, Y = 50;

        // ---- tables
        { check(DBBlocks.flowId(8, 1) && DBBlocks.flowId(9, 7) && DBBlocks.flowId(10, 8) && DBBlocks.flowId(11, 15) && !DBBlocks.flowId(9, 0) && !DBBlocks.flowId(11, 0) && !DBBlocks.flowId(7, 3) && !DBBlocks.flowId(12, 3), "which blocks are collected: water and lava with a level other than 0");
          final int w3 = DBBlocks.flowMat(false, 3), l9 = DBBlocks.flowMat(true, 9), pw = DBBlocks.material(9, 0), pl = DBBlocks.material(11, 0);
          check(DBBlocks.liquidKind(w3) == 1 && DBBlocks.liquidLevel(w3) == 3 && DBBlocks.liquidKind(l9) == 2 && DBBlocks.liquidLevel(l9) == 9 && DBBlocks.liquidKind(pw) == 1 && DBBlocks.liquidLevel(pw) == 0 && DBBlocks.liquidKind(pl) == 2 && DBBlocks.liquidLevel(pl) == 0, "the materials: kind and level of the flow materials and of the plain ones (a source)");
          check(DBBlocks.liquidKind(DBBlocks.material(79, 0)) == 0 && DBBlocks.liquidKind(DBBlocks.material(1, 0)) == 0 && DBBlocks.liquidKind(0) == 0, "ice, stone and air are no liquids");
          check(DBBlocks.flowMat(false, 3) == w3 && DBBlocks.flowMat(true, 9) == l9 && w3 != DBBlocks.flowMat(false, 4) && w3 != DBBlocks.flowMat(true, 3), "one material per kind and level");
          check((DBBlocks.mFlag[w3] & DBBlocks.F_LIQ) != 0 && (DBBlocks.mFlag[l9] & DBBlocks.F_LIQ) == 0 && DBBlocks.mTop[w3] == W && DBBlocks.mTop[l9] == L, "water stays a liquid of the mesher, lava a plain tile: the looks are those of the plain materials");
          final byte[] b = new byte[32768], m = new byte[16384];
          final int[][] set = {{100, 9, 0}, {200, 8, 3}, {300, 11, 5}, {400, 10, 0}, {500, 1, 7}};
          for (int[] t : set) { b[t[0]] = (byte) t[1]; m[t[0] >> 1] = (byte) ((t[0] & 1) == 0 ? (m[t[0] >> 1] & 0xF0) | t[2] : (m[t[0] >> 1] & 0x0F) | (t[2] << 4)); }
          final int[] none = DBBlocks.extras(b, m, true, true, false), some = DBBlocks.extras(b, m, false, false, true);
          check(none.length == 0 && some.length == 2 && ((some[0] >> 19) & 255) == 8 && ((some[0] >> 15) & 15) == 3 && ((some[1] >> 19) & 255) == 11 && ((some[1] >> 15) & 15) == 5, "extras: nothing without the flag (" + none.length + "), with it the water of level 3 and the lava of level 5, not the sources (" + some.length + ")");
        }

        // ---- the cache entry keeps the flag
        { ground(0);
          put(150, 50, 5, 8, 3);
          final DBChunk c = chunk(0, false, false, true, true);
          final DBChunk r = DBChunk.fromBytes(c.toBytes());
          check(r != null && r.exOk && r.exFlow && !r.exRot && r.exHd == false && r.ex.length == 1 && ((r.ex[0] >> 19) & 255) == 8 && ((r.ex[0] >> 15) & 15) == 3, "a cache entry keeps the flag and the level of the water");
          final DBChunk c2 = chunk(0, true, true, false, true), r2 = DBChunk.fromBytes(c2.toBytes());
          check(r2 != null && !r2.exFlow && r2.hasEx(true, true, false) && !r2.hasEx(false, false, true), "an entry without the flag lacks the levels");
          check(c.hasEx(false, false, true) && !c.hasEx(true, false, true) && !c.hasEx(false, true, true) && c.hasEx(false, false, false), "hasEx: what a chunk with only the levels has");
        }

        // ---- a pool of source water: the top is where it was (8/9 of a block), no sloping
        { for (int k = 0; k < 4; k++) ground(k);
          for (int x = 150; x <= 152; x++) for (int z = 4; z <= 6; z++) put(x, Y, z, 9, 0);
          install(false, false, true, true);
          final List<Quad> on = run(true, true, true);
          boolean ok = true;
          for (int x = 150; x <= 152; x++) for (int z = 4; z <= 6; z++) { final double[] h = topOf(on, x, z, W, Y); ok &= near(h, 8 / 9.0, 8 / 9.0, 8 / 9.0, 8 / 9.0); }
          check(ok, "a pool of sources: every top at 8/9 of a block (the game's 0.8889), as flat as before");
          check(!errs(), "no tile failed");
          final List<Quad> off = run(true, false, true);
          check(near(topOf(off, 151, 5, W, Y), 0.89, 0.89, 0.89, 0.89), "Flowing Liquids off: the flat 0.89 as before");
        }

        // ---- a channel along +x: source, then levels 1 .. 6: every corner is made of the blocks around it
        { for (int k = 0; k < 4; k++) ground(k);
          final int z = 8;
          for (int i = 0; i <= 6; i++) put(148 + i, Y, z, i == 0 ? 9 : 8, i);
          install(false, false, true, true);
          for (int hd = 0; hd < 2; hd++) {
              final List<Quad> on = run(hd == 0, true, true);
              boolean ok = true; final StringBuilder msg = new StringBuilder();
              for (int i = 0; i <= 6; i++) {
                  final int X = 148 + i;
                  final double[] h = topOf(on, X, z, W, Y);
                  final double c00 = refCorner(X, Y, z, 1), c01 = refCorner(X, Y, z + 1, 1), c11 = refCorner(X + 1, Y, z + 1, 1), c10 = refCorner(X + 1, Y, z, 1);
                  if (!near(h, c00, c01, c11, c10)) { ok = false; msg.append(" level ").append(i).append(" got ").append(h == null ? "none" : Arrays.toString(h)).append(" want [").append(c00).append(", ").append(c01).append(", ").append(c11).append(", ").append(c10).append("]"); }
              }
              check(ok, "a channel of levels 0-6 (High Detail " + (hd == 0 ? "on" : "off") + "): every corner the game's height of the four blocks around it" + msg);
              final double[] h0 = topOf(on, 148, z, W, Y), h3 = topOf(on, 151, z, W, Y);
              check(near(h0[0], h0[1]) && h0[0] > h0[3] && near(h0[2], h0[3]) && h3[0] > h3[3], "the surface slopes down along the flow (" + String.format("%.3f", h0[0]) + " -> " + String.format("%.3f", h0[3]) + ", then " + String.format("%.3f", h3[0]) + " -> " + String.format("%.3f", h3[3]) + ")");
              // the side faces: the +z side of the block at level 3 runs from the floor of the block to the two corner heights
              boolean sideOk = false;
              for (Quad q : on) {
                  if (q.type != W) continue;
                  boolean allZ = true; for (int k = 0; k < 4; k++) allZ &= near(q.p[k][2], z + 1);
                  if (!allZ) continue;
                  double mnx = 1e9, mxx = -1e9, mny = 1e9, mxy = -1e9; for (int k = 0; k < 4; k++) { mnx = Math.min(mnx, q.p[k][0]); mxx = Math.max(mxx, q.p[k][0]); mny = Math.min(mny, q.p[k][1]); mxy = Math.max(mxy, q.p[k][1]); }
                  if (!near(mnx, 151) || !near(mxx, 152) || !near(mny, Y)) continue;
                  // ... shown only if nothing stands there: the sand at z + 1 is solid, so this face must not exist
                  sideOk = true;
              }
              check(!sideOk, "no side face against the solid sand next to the channel");
          }
          check(!errs(), "no tile failed");
          final List<Quad> off = run(true, false, true);
          boolean ok = true; for (int i = 0; i <= 6; i++) ok &= near(topOf(off, 148 + i, z, W, Y), 0.89, 0.89, 0.89, 0.89);
          check(ok, "the same channel with Flowing Liquids off: all tops flat at 0.89");
        }

        // ---- a fall: a source over a column of falling water: its sides are full blocks high; water over open air has an underside
        { for (int k = 0; k < 4; k++) ground(k);
          put(153, 58, 12, 9, 0); for (int y = 51; y <= 57; y++) put(153, y, 12, 8, 8);
          // a pit open to the sky (x 151..153, z 20..22, y 45..50) with a source block of water over it in the middle
          for (int x = 151; x <= 153; x++) for (int z = 20; z <= 22; z++) for (int y = 45; y <= 50; y++) put(x, y, z, 0, 0);
          put(152, 50, 21, 9, 0);
          install(false, false, true, true);
          final List<Quad> on = run(true, true, true);
          final double[] top = topOf(on, 153, 12, W, 58);
          check(top != null && top[0] > 0.6 && top[0] < 0.9, "the source at the top of the fall has a top (" + Arrays.toString(top) + ")");
          double fullH = -1;
          for (Quad q : on) {
              if (q.type != W) continue;
              boolean allX = true; for (int k = 0; k < 4; k++) allX &= near(q.p[k][0], 154);
              if (allX && q.c[2] > 12 && q.c[2] < 13 && q.c[1] > 54 && q.c[1] < 55) { double mny = 1e9, mxy = -1e9; for (int k = 0; k < 4; k++) { mny = Math.min(mny, q.p[k][1]); mxy = Math.max(mxy, q.p[k][1]); } fullH = mxy - mny; }
          }
          check(near(fullH, 1.0), "a falling block with water above it: its side is a full block high (" + fullH + ")");
          int under = 0; double sideTop = -1;
          for (Quad q : on) {
              if (q.type != W) continue;
              boolean flat = true; for (int k = 1; k < 4; k++) flat &= near(q.p[k][1], q.p[0][1]);
              if (flat && near(q.p[0][1], 50) && near(q.c[0], 152.5) && near(q.c[2], 21.5)) under++;
              boolean allX = true; for (int k = 0; k < 4; k++) allX &= near(q.p[k][0], 153);
              if (allX && near(q.c[2], 21.5) && q.c[1] > 50 && q.c[1] < 51) { double mxy = -1e9; for (int k = 0; k < 4; k++) mxy = Math.max(mxy, q.p[k][1]); sideTop = Math.max(sideTop, mxy); }
          }
          check(under == 1, "water over open air: its underside is drawn (" + under + ")");
          check(sideTop > 50.3 && sideTop < 50.95, "... and its side towards the air below the surface (top at " + sideTop + ")");
          check(!errs(), "no tile failed");
        }

        // ---- lava: sources sit at 8/9 too; what stands against it shows its face above the lava; no face between two lava blocks; off: the plain cubes
        { for (int k = 0; k < 4; k++) ground(k);
          for (int x = 150; x <= 151; x++) for (int z = 4; z <= 5; z++) put(x, Y, z, 11, 0);
          put(152, Y, 4, 10, 4);                                                                // a flowing lava block next to the pool (level 4)
          install(false, false, true, true);
          final List<Quad> on = run(true, true, true);
          final double[] t = topOf(on, 150, 4, L, Y);
          check(t != null && t[0] < 1.0 && t[0] > 0.8, "lava at the corner of a pool: its top lies below the block's top (" + (t == null ? "none" : String.format("%.3f", t[0])) + ")");
          check(near(topOf(on, 150, 5, L, Y), refCorner(150, Y, 5, 2), refCorner(150, Y, 6, 2), refCorner(151, Y, 6, 2), refCorner(151, Y, 5, 2)), "lava heights are the game's heights of the blocks around each corner");
          // the sand at x = 149 beside the lava: its +x face is drawn (the lava does not hide it)
          boolean sandFace = false, lavaToLava = false, lavaSide = false;
          for (Quad q : on) {
              if (near(q.c[0], 150) && q.c[2] > 4 && q.c[2] < 5 && q.c[1] > 50 && q.c[1] < 51) {
                  boolean allX = true; for (int k = 0; k < 4; k++) allX &= near(q.p[k][0], 150);
                  if (allX && q.type == 18) sandFace = true;
              }
              boolean allX = true; for (int k = 0; k < 4; k++) allX &= near(q.p[k][0], 151);
              if (allX && q.type == L && q.c[2] > 4 && q.c[2] < 6) lavaToLava = true;
          }
          // the sand block at (149, 50, 4): its +x face
          for (Quad q : on) { boolean allX = true; for (int k = 0; k < 4; k++) allX &= near(q.p[k][0], 150); if (allX && q.type == 18 && q.c[2] > 4 && q.c[2] < 5 && q.c[1] > 50.8 && q.c[1] < 51) sandFace = true; }
          check(sandFace, "the sand next to the lava shows its side above the lava (the lava is not opaque)");
          check(!lavaToLava, "no face between the two lava blocks next to each other");
          final List<Quad> off = run(true, false, true);
          check(flatAt(off, 150, 5, L, Y + 1.0), "Flowing Liquids off: the lava is the plain cube again (top at 1.0)");
          boolean sandOff = false;
          for (Quad q : off) { boolean allX = true; for (int k = 0; k < 4; k++) allX &= near(q.p[k][0], 150); if (allX && q.type == 18 && q.c[2] > 4 && q.c[2] < 5 && q.c[1] > 50 && q.c[1] < 51) sandOff = true; }
          check(!sandOff, "... and the sand beside it hides its face as before");
          check(!errs(), "no tile failed");
        }

        // ---- the corner where four chunks meet: every one of them gives the same height to the corner point
        { for (int k = 0; k < 4; k++) ground(k);
          put(159, Y, 15, 8, 2); put(160, Y, 15, 9, 0); put(159, Y, 16, 8, 4); put(160, Y, 16, 8, 1);
          install(false, false, true, true);
          final List<Quad> on = run(true, true, true);
          final double want = refCorner(160, Y, 16, 1);
          final double[] h1 = topOf(on, 159, 15, W, Y), h2 = topOf(on, 160, 15, W, Y), h3 = topOf(on, 159, 16, W, Y), h4 = topOf(on, 160, 16, W, Y);
          // the corner point (160, 16) is the corner x2z2 of block (159, 15), x1z2 of (160, 15), x2z1 of (159, 16), x1z1 of (160, 16)
          check(h1 != null && h2 != null && h3 != null && h4 != null && near(h1[2], want) && near(h2[1], want) && near(h3[3], want) && near(h4[0], want), "the four chunks agree about the corner point where they meet (" + (h1 == null ? "?" : String.format("%.4f %.4f %.4f %.4f", h1[2], h2[1], h3[3], h4[0])) + " want " + String.format("%.4f", want) + ")");
          boolean ok = true;
          for (int i = 0; i < 4; i++) {
              final int X = 159 + (i & 1), Z = 15 + (i >> 1);
              final double[] h = topOf(on, X, Z, W, Y);
              ok &= near(h, refCorner(X, Y, Z, 1), refCorner(X, Y, Z + 1, 1), refCorner(X + 1, Y, Z + 1, 1), refCorner(X + 1, Y, Z, 1));
          }
          check(ok, "and each of the four blocks has the game's heights on all its corners");
          // without the chunks on the diagonals the heights would differ: the same world with the levels only in the first chunk
          check(!errs(), "no tile failed");
        }

        // ---- the radius: outside the high detail zone the surfaces stay flat
        { for (int k = 0; k < 4; k++) ground(k);
          for (int i = 0; i <= 3; i++) put(148 + i, Y, 8, i == 0 ? 9 : 8, i);
          // the same channel in a chunk far out (cx 30, z 0): 1:1 cells (maxLevel 0) but not in the zone
          install(false, false, true, true);
          final byte[] g = new byte[32768], mm = new byte[16384];
          for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) g[(x * 16 + z) * 128 + y] = 1; g[(x * 16 + z) * 128 + 50] = 12; }
          for (int i = 0; i <= 3; i++) { final int ix = ((4 + i) * 16 + 8) * 128 + Y; g[ix] = (byte) (i == 0 ? 9 : 8); mm[ix >> 1] = (byte) ((ix & 1) == 0 ? (mm[ix >> 1] & 0xF0) | i : (mm[ix >> 1] & 0x0F) | (i << 4)); }
          final short[] mats = new short[32768]; DBBlocks.cook(g, mm, mats, new int[4096]);
          final DBChunk far = new DBChunk(); far.setFromDense(mats); far.src = 1; Arrays.fill(far.gt, 0x5DAA3C); Arrays.fill(far.lf, 0x48B518); Arrays.fill(far.wt, 0x101830); light(far);
          far.ex = DBBlocks.extras(g, mm, false, false, true); far.exOk = true; far.exFlow = true; far.exHd = false;
          map.put(key(30, 0), far);
          final List<Quad> on = run(true, true, true);
          check(near(topOf(on, 480 + 4 + 1, 8, W, Y), 0.89, 0.89, 0.89, 0.89), "far outside the radius: flat as before even with the levels stored");
          check(topOf(on, 148 + 1, 8, W, Y) != null && !near(topOf(on, 149, 8, W, Y), 0.89, 0.89, 0.89, 0.89), "inside the radius the same channel slopes");
          check(!errs(), "no tile failed");
        }

        // ---- the translucent water (Water Transparency on): the same geometry, in the translucent batches
        { for (int k = 0; k < 4; k++) ground(k);
          for (int i = 0; i <= 5; i++) put(148 + i, Y, 8, i == 0 ? 9 : 8, i);
          put(150, 51, 8, 0, 0);
          install(false, false, true, true);
          mod_DistantBeta.waterTransparency = true;
          final List<Quad> tr = run(true, true, false);
          int nt = 0; boolean sloped = false;
          for (Quad q : tr) if (q.type == W && q.trans != 0) { nt++; double mn = 1e9, mx = -1e9; for (int k = 0; k < 4; k++) { mn = Math.min(mn, q.p[k][1]); mx = Math.max(mx, q.p[k][1]); } double xe = 0, ze = 0; for (int k = 1; k < 4; k++) { xe = Math.max(xe, Math.abs(q.p[k][0] - q.p[0][0])); ze = Math.max(ze, Math.abs(q.p[k][2] - q.p[0][2])); } if (mx - mn > 0.01 && xe > 0.5 && ze > 0.5 && q.c[1] > Y && q.c[1] < Y + 1 && q.c[0] > 148 && q.c[0] < 154 && Math.abs(q.c[2] - 8.5) < 0.1) sloped = true; }
          check(nt > 0 && sloped, "Water Transparency on: the sloping tops are in the translucent batches (" + nt + " translucent water quads)");
          check(!errs(), "no tile failed");
          mod_DistantBeta.waterTransparency = false;
        }

        // ---- random liquids (water and lava of every level, solid blocks, plants, air) over the four chunks, edges and the corner where they meet favoured: every visible top has the game's heights on all four corners
        { final long seed = a.length > 1 ? Long.parseLong(a[1]) : 1L;
          int checkedTotal = 0, wrong = 0, missing = 0;
          final int[] pool = {0, 0, 1, 12, 8, 9, 10, 11, 8, 9, 10, 11, 8, 9, 79, 50, 31, 44, 85, 6};
          for (int round = 0; round < 8; round++) {
              final Random rnd = new Random(seed * 131 + round);
              for (int k = 0; k < 4; k++) ground(k);
              final int n = 500 + rnd.nextInt(900);
              for (int q = 0; q < n; q++) {
                  int x = 144 + rnd.nextInt(32), z = rnd.nextInt(32);
                  final int r = rnd.nextInt(6);
                  if (r == 0) x = rnd.nextBoolean() ? 159 : 160;
                  if (r == 1) z = rnd.nextBoolean() ? 15 : 16;
                  if (r == 2) { x = rnd.nextBoolean() ? 159 : 160; z = rnd.nextBoolean() ? 15 : 16; }
                  final int y = 49 + rnd.nextInt(5);
                  final int id = pool[rnd.nextInt(pool.length)];
                  put(x, y, z, id, kindOf(id) != 0 ? rnd.nextInt(16) : 0);
              }
              install(false, false, true, true);
              for (int pass = 0; pass < 2; pass++) {
                  final List<Quad> on = run(pass == 0, true, true);
                  check(!errs(), "round " + round + ": no tile failed (High Detail " + (pass == 0 ? "on" : "off") + ")");
                  int checked = 0;
                  for (int x = 144; x < 176; x++) for (int z = 0; z < 32; z++) for (int y = 49; y <= 54; y++) {
                      final int id = idAt(x, y, z), kind = kindOf(id);
                      if (kind == 0) continue;
                      boolean open = true;
                      for (int yy = y + 1; yy < 128; yy++) if (idAt(x, yy, z) != 0) { open = false; break; }      // nothing above: the top is surely seen
                      if (!open) continue;
                      final double[] h = topOf(on, x, z, kind == 1 ? W : L, y);
                      checked++;
                      if (h == null) { missing++; if (missing < 5) { final StringBuilder dbg = new StringBuilder(); for (int dy = 1; dy >= -1; dy--) { for (int dz = -1; dz <= 1; dz++) { for (int dx = -1; dx <= 1; dx++) dbg.append(idAt(x + dx, y + dy, z + dz)).append(':').append(mdAt(x + dx, y + dy, z + dz)).append(' '); dbg.append('|'); } dbg.append('/'); } System.out.println("   no top for " + (kind == 1 ? "water" : "lava") + " " + x + " " + y + " " + z + " level " + mdAt(x, y, z) + " round " + round + " pass " + pass + " around (y+1 / y / y-1, z rows): " + dbg); } continue; }
                      if (!near(h, refCorner(x, y, z, kind), refCorner(x, y, z + 1, kind), refCorner(x + 1, y, z + 1, kind), refCorner(x + 1, y, z, kind))) {
                          wrong++;
                          if (wrong < 5) System.out.println("   " + (kind == 1 ? "water" : "lava") + " " + x + " " + y + " " + z + " level " + mdAt(x, y, z) + ": got " + Arrays.toString(h) + " want [" + refCorner(x, y, z, kind) + ", " + refCorner(x, y, z + 1, kind) + ", " + refCorner(x + 1, y, z + 1, kind) + ", " + refCorner(x + 1, y, z, kind) + "]");
                      }
                  }
                  checkedTotal += checked;
              }
          }
          check(wrong == 0 && missing == 0 && checkedTotal > 1000, "random liquids: every visible top has the game's heights on all four corners (" + checkedTotal + " tops checked, " + wrong + " wrong, " + missing + " missing)");
        }

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
