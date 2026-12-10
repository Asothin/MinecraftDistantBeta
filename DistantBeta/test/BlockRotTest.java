import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Block Rotation (blockRotation, build 90): within the High Detail Radius, also with High Detail off, the blocks with a front / a state / a rotation show the faces the game shows:
 * furnace, dispenser, pumpkin and jack o'lantern (the front), crafting table (two side tiles), chest (front, double chest halves), piston (face, back, sides turned, extended: inner face, arm, pad),
 * lever (rotation, on / off), the stone slab 44:4 (tile 6 on every face). Off: the plain cubes as before.
 * Run: BlockRotTest dir
 */
public class BlockRotTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static final int CX = 9, CZ = 0, CZ2 = 1;                 // the chunks with the blocks: x 144..159, z 0..15 / 16..31 (beyond the render area [-128, 128]: in the zone)
    static final int X0 = CX * 16;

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

    /** The quads of block (X, Y, Z)'s face dir (0 -y, 1 +y, 2 -z, 3 +z, 4 -x, 5 +x) that span the whole face. */
    static List<Quad> face(List<Quad> qs, int X, int Y, int Z, int dir) {
        final List<Quad> out = new ArrayList<Quad>();
        final double ex = dir == 4 ? X : dir == 5 ? X + 1 : X + .5, ey = dir == 0 ? Y : dir == 1 ? Y + 1 : Y + .5, ez = dir == 2 ? Z : dir == 3 ? Z + 1 : Z + .5;
        for (Quad q : qs) {
            if (Math.abs(q.c[0] - ex) > 1e-3 || Math.abs(q.c[1] - ey) > 1e-3 || Math.abs(q.c[2] - ez) > 1e-3) continue;
            double w = 0; for (int k = 1; k < 4; k++) for (int a = 0; a < 3; a++) w = Math.max(w, Math.abs(q.p[k][a] - q.p[0][a]));
            if (w < 0.99 || w > 1.5) continue;
            out.add(q);
        }
        return out;
    }

    static int tile(List<Quad> qs, int X, int Y, int Z, int dir) {
        final List<Quad> f = face(qs, X, Y, Z, dir);
        return f.size() == 1 ? f.get(0).type : f.isEmpty() ? -1 : -2;
    }

    static boolean inBox(Quad q, double x0, double x1, double y0, double y1, double z0, double z1) {
        final double e = 1e-4;
        return q.c[0] >= x0 - e && q.c[0] <= x1 + e && q.c[1] >= y0 - e && q.c[1] <= y1 + e && q.c[2] >= z0 - e && q.c[2] <= z1 + e;
    }

    /** The six faces of a block as tiles. */
    static String tiles(List<Quad> qs, int X, int Y, int Z) {
        final StringBuilder b = new StringBuilder();
        for (int d = 0; d < 6; d++) b.append(d == 0 ? "" : ",").append(tile(qs, X, Y, Z, d));
        return b.toString();
    }

    static byte[] B; static byte[] M;
    static void put(int lx, int y, int lz, int id, int md) {
        final int i = (lx * 16 + lz) * 128 + y;
        B[i] = (byte) id;
        M[i >> 1] = (byte) ((i & 1) == 0 ? (M[i >> 1] & 0xF0) | md : (M[i >> 1] & 0x0F) | (md << 4));
    }

    static DBChunk chunk(boolean hd, boolean rot, boolean withEx) {
        final short[] mats = new short[32768];
        DBBlocks.cook(B, M, mats, new int[4096]);
        final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
        Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
        if (withEx) { ch.ex = DBBlocks.extras(B, M, hd, rot); ch.exOk = true; ch.exHd = hd; ch.exRot = rot; }
        return ch;
    }

    static void ground() {
        B = new byte[32768]; M = new byte[16384];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) B[(x * 16 + z) * 128 + y] = 1; B[(x * 16 + z) * 128 + 50] = 12; }
    }

    static Method scan;
    static DBManager mgr;
    static Map<Long, DBTile> outbox;
    static Map<Long, DBChunk> map;

    static void install(boolean hd, boolean rot, boolean exHd, boolean exRot, boolean withEx, byte[] b1, byte[] m1, byte[] b2, byte[] m2) {
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            DBChunk ch;
            if (cx == CX && cz == CZ) { B = b1; M = m1; ch = chunk(exHd, exRot, withEx); }
            else if (cx == CX && cz == CZ2) { B = b2; M = m2; ch = chunk(exHd, exRot, withEx); }
            else { ground(); ch = chunk(false, false, false); }
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ch);
        }
    }

    /** Did a tile fail to build since the last call? (the mesher logs the first failure; the flag is reset here) */
    static boolean errs() throws Exception {
        boolean err = false;
        final Field msF = DBManager.class.getDeclaredField("meshers"); msF.setAccessible(true);
        final Object[] ms = (Object[]) msF.get(mgr);
        if (ms != null) for (Object o : ms) { final Field f = o.getClass().getDeclaredField("buildErrLogged"); f.setAccessible(true); if (f.getBoolean(o)) err = true; f.setBoolean(o, false); }
        return err;
    }

    static List<Quad> run(boolean hd, boolean rot) throws Exception {
        mod_DistantBeta.highDetailRender = hd; mod_DistantBeta.blockRotation = rot;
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
        mod_DistantBeta.highDetailRadius = 64;
        mod_DistantBeta.waterTransparency = false; mod_DistantBeta.iceTransparency = false; mod_DistantBeta.exactTextures = false;
        mod_DistantBeta.textures = true;

        // ---- the blocks. Chunk 1 (z 0..15), y = 51 on the sand (y = 50)
        ground(); final byte[] b1 = B, m1 = M;
        // row A: furnaces facing 2, 3, 4, 5 (lx 1, 3, 5, 7), a lit one facing 3 (9), a dispenser facing 5 (11), a crafting table (13)
        for (int k = 0; k < 4; k++) put(1 + 2 * k, 51, 1, 61, 2 + k);
        put(9, 51, 1, 62, 3); put(11, 51, 1, 23, 5); put(13, 51, 1, 58, 0);
        // row B: pumpkins with metadata 0..3 (lx 1..7), a jack o'lantern facing -z (9), slab 44:4 (11), slab 44:0 (13), double slab 43:5 (15)
        for (int k = 0; k < 4; k++) put(1 + 2 * k, 51, 4, 86, k);
        put(9, 51, 4, 91, 2); put(11, 51, 4, 44, 4); put(13, 51, 4, 44, 0); put(15, 51, 4, 43, 5);
        // row C: pistons facing 0..5 (lx 1..11), a sticky one facing up (13)
        for (int k = 0; k < 6; k++) put(1 + 2 * k, 51, 7, 33, k);
        put(13, 51, 7, 29, 1);
        // row D: extended pistons: facing up (base lx 1, y 51; arm y 52), sticky facing +x (base lx 5, arm lx 6), facing -z (base lz 10, arm lz 9)
        put(1, 51, 10, 33, 1 | 8); put(1, 52, 10, 34, 1);
        put(5, 51, 10, 29, 5 | 8); put(6, 51, 10, 34, 5 | 8);
        put(9, 51, 11, 33, 2 | 8); put(9, 51, 10, 34, 2);
        // row E: chests. single (lx 1); against a wall at -x (stone at lx 3, chest lx 4); a double chest along x (lx 7, 8); a double chest along z (lx 11, lz 13 / 14); one with a wall at +z (lx 13, stone lz 15)
        put(1, 51, 13, 54, 0);
        put(3, 51, 13, 1, 0); put(4, 51, 13, 54, 0);
        put(7, 51, 13, 54, 0); put(8, 51, 13, 54, 0);
        put(11, 51, 13, 54, 0); put(11, 51, 14, 54, 0);
        put(13, 51, 14, 54, 0); put(13, 51, 15, 1, 0);
        // chests on the rim of the chunk: a single one at x = 15 (lx 15, lz 6) and one half of a double chest across the chunk border (lx 6, lz 15 | the next chunk's lz 0)
        put(15, 51, 6, 54, 0); put(6, 51, 15, 54, 0);
        // a sapling for the High Detail shapes
        put(15, 51, 8, 6, 0);
        // chunk 2 (z 16..31): levers. floor: metadata 5, 13, 6, 14 (lx 1, 3, 5, 7); wall: stone + lever
        ground(); final byte[] b2 = B, m2 = M;
        put(6, 51, 0, 54, 0);
        put(1, 51, 1, 69, 5); put(3, 51, 1, 69, 13); put(5, 51, 1, 69, 6); put(7, 51, 1, 69, 14);
        put(9, 51, 4, 1, 0); put(10, 51, 4, 69, 1); put(11, 51, 4, 69, 9);          // wall at -x (stone lx 9): lever lx 10 off, lever lx 11? (not attached: drawn all the same)
        put(13, 51, 4, 1, 0); put(12, 51, 4, 69, 2);                               // wall at +x
        put(2, 51, 8, 1, 0); put(2, 51, 9, 69, 3);                                 // wall at -z
        put(5, 51, 12, 1, 0); put(5, 51, 11, 69, 4);                               // wall at +z
        put(8, 51, 9, 1, 0); put(8, 51, 10, 69, 11);                               // wall at -z, on
        put(11, 51, 12, 1, 0); put(11, 51, 11, 69, 12);                            // wall at +z, on

        mgr = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        map = (Map<Long, DBChunk>) mapF.get(mgr);
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0;
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(mgr, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(mgr, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(mgr, true);
        outbox = (Map<Long, DBTile>) ob.get(mgr);

        // ---- the materials the blocks get (pure tables)
        { int[] f = DBBlocks.mFace[DBBlocks.rotMat(61, 3)];
          check(f != null && (f[1] & 0xFFFF) == 62 && (f[0] & 0xFFFF) == 62 && (f[3] & 0xFFFF) == 44 && (f[2] & 0xFFFF) == 45 && (f[4] & 0xFFFF) == 45 && (f[5] & 0xFFFF) == 45, "furnace facing 3 (+z): front tile 44, sides 45, top and bottom 62");
          f = DBBlocks.mFace[DBBlocks.rotMat(62, 5)];
          check((f[5] & 0xFFFF) == 61 && (f[3] & 0xFFFF) == 45, "lit furnace facing 5 (+x): front tile 61");
          f = DBBlocks.mFace[DBBlocks.rotMat(23, 2)];
          check((f[2] & 0xFFFF) == 46 && (f[3] & 0xFFFF) == 45 && (f[1] & 0xFFFF) == 62, "dispenser facing 2 (-z): front tile 46");
          f = DBBlocks.mFace[DBBlocks.rotMat(61, 0)];
          check((f[2] & 0xFFFF) == 45 && (f[3] & 0xFFFF) == 45 && (f[4] & 0xFFFF) == 45 && (f[5] & 0xFFFF) == 45, "a furnace with metadata 0 has no front");
          final int[] want = {3, 4, 2, 5};                                                  // pumpkin metadata 0..3 -> the face of the front
          boolean ok = true;
          for (int md = 0; md < 4; md++) { f = DBBlocks.mFace[DBBlocks.rotMat(86, md)]; for (int d = 2; d < 6; d++) ok &= (f[d] & 0xFFFF) == (d == want[md] ? 119 : 118); ok &= (f[1] & 0xFFFF) == 102 && (f[0] & 0xFFFF) == 102; }
          check(ok, "pumpkin: the front (119) is +z, -x, -z, +x for metadata 0, 1, 2, 3; the other sides 118, top and bottom 102");
          f = DBBlocks.mFace[DBBlocks.rotMat(91, 1)];
          check((f[4] & 0xFFFF) == 120 && (f[5] & 0xFFFF) == 118, "jack o'lantern: the lit face is tile 120");
          f = DBBlocks.mFace[DBBlocks.rotMat(58, 0)];
          check((f[1] & 0xFFFF) == 43 && (f[0] & 0xFFFF) == 4 && (f[2] & 0xFFFF) == 60 && (f[4] & 0xFFFF) == 60 && (f[3] & 0xFFFF) == 59 && (f[5] & 0xFFFF) == 59, "crafting table: top 43, bottom 4, the -z and -x faces 60, the +z and +x faces 59");
          ok = true;
          for (int o = 0; o < 6; o++) {
              f = DBBlocks.mFace[DBBlocks.rotMat(33, o)];
              for (int d = 0; d < 6; d++) ok &= (f[d] & 0xFFFF) == (d == o ? 107 : d == (o ^ 1) ? 109 : 108);
              for (int d = 0; d < 6; d++) if (d != o && d != (o ^ 1)) ok &= (f[d] >> 16) == o;
              f = DBBlocks.mFace[DBBlocks.rotMat(29, o)];
              ok &= (f[o] & 0xFFFF) == 106;
          }
          check(ok, "piston: tile 107 (sticky 106) in front, 109 behind, 108 on the four sides with their top towards the front");
          check(DBBlocks.rotMat(33, 6) == 0 && DBBlocks.rotMat(33, 7) == 0, "piston with a metadata over 5: the plain cube");
          final int ext = DBBlocks.rotMat(33, 9);
          check((DBBlocks.mFlag[ext] & DBBlocks.F_SHAPE) != 0 && DBBlocks.shId(DBBlocks.mFlag[ext]) == 33 && DBBlocks.shMeta(DBBlocks.mFlag[ext]) == 9, "an extended piston is a shape of its own");
          final int s4 = DBBlocks.rotMat(44, 4), s0 = DBBlocks.material(44, 0), s4p = DBBlocks.material(44, 4);
          check(DBBlocks.mTop[s4] == 6 && DBBlocks.mSide[s4] == 6 && DBBlocks.mBot[s4] == 6 && (DBBlocks.mFlag[s4] & DBBlocks.F_HALF) != 0, "slab 44:4: tile 6 on every face, still half a block");
          check(DBBlocks.mSide[s0] == 5 && DBBlocks.mSide[s4p] == 5, "the plain cook is as before: tile 5 on the sides (slab 44:0 and 44:4)");
          check(!DBBlocks.rotId(44, 3) && DBBlocks.rotId(44, 4) && DBBlocks.rotId(43, 15) && DBBlocks.rotId(54, 0) && DBBlocks.rotId(69, 0) && !DBBlocks.rotId(1, 0), "which blocks are collected");
        }

        // ---- extras: collected for what is wanted
        { final int[] hdOnly = DBBlocks.extras(b1, m1, true, false), rotOnly = DBBlocks.extras(b1, m1, false, true), both = DBBlocks.extras(b1, m1, true, true);
          check(hdOnly.length == 1 && rotOnly.length > 20 && both.length == rotOnly.length + 1, "extras: High Detail only: the sapling (" + hdOnly.length + "), Block Rotation only: the blocks (" + rotOnly.length + "), both: " + both.length);
          check(DBBlocks.extras(b1, m1).length == 1, "extras(blocks, meta) is High Detail as before");
          final DBChunk c1 = chunk(true, false, true), c2 = chunk(false, true, true), c3 = chunk(true, true, true), c0 = chunk(false, false, false);
          check(c1.hasEx(true, false, false) && !c1.hasEx(true, true, false) && !c1.hasEx(false, true, false) && c1.hasEx(false, false, false), "a chunk with the High Detail shapes only has what High Detail wants");
          check(c2.hasEx(false, true, false) && !c2.hasEx(true, true, false) && !c2.hasEx(true, false, false), "a chunk with the Block Rotation blocks only has what Block Rotation wants");
          check(c3.hasEx(true, true, false) && c3.hasEx(true, false, false) && c3.hasEx(false, true, false), "a chunk with both has both");
          check(c0.hasEx(false, false, false) && !c0.hasEx(true, false, false) && !c0.hasEx(false, true, false), "a chunk without extras has nothing");
          for (DBChunk c : new DBChunk[] {c1, c2, c3}) {
              final DBChunk d = DBChunk.fromBytes(c.toBytes());
              check(d != null && d.exOk && d.exHd == c.exHd && d.exRot == c.exRot && Arrays.equals(d.ex, c.ex), "the cache keeps what ex holds (High Detail " + c.exHd + ", Block Rotation " + c.exRot + ")");
          }
        }

        // ---- the mesh. Block Rotation ON (High Detail ON, then OFF)
        install(true, true, true, true, true, b1, m1, b2, m2);
        List<Quad> on = run(true, true);
        final int Y = 51;
        System.out.println("furnace -x:" + tiles(on, X0 + 1, Y, 1));
        for (int k = 0; k < 4; k++) {
            final int fr = 2 + k, X = X0 + 1 + 2 * k;
            boolean ok = tile(on, X, Y, 1, 1) == 62 && tile(on, X, Y, 1, 2) == (fr == 2 ? 44 : 45) && tile(on, X, Y, 1, 3) == (fr == 3 ? 44 : 45) && tile(on, X, Y, 1, 4) == (fr == 4 ? 44 : 45) && tile(on, X, Y, 1, 5) == (fr == 5 ? 44 : 45);
            check(ok, "furnace with metadata " + fr + ": its front (tile 44) on face " + fr + " only [" + tiles(on, X, Y, 1) + "]");
        }
        { // the tile is not mirrored: as seen from outside u grows to the right (-x seen from -z, +x from +z, +z from -x, -z from +x) and v from the top down
          final int[][] right = {{0, 0}, {0, 0}, {-1, 0}, {1, 0}, {0, 1}, {0, -1}};          // per face: the right-hand direction as (dx, dz)
          boolean ok = true;
          for (int d = 2; d < 6; d++) {
              final List<Quad> f = face(on, X0 + 3, Y, 1, d);
              if (f.size() != 1) { ok = false; continue; }
              final Quad q = f.get(0);
              for (int k = 0; k < 4; k++) {
                  final double along = (q.p[k][0] - (X0 + 3.5)) * right[d][0] + (q.p[k][2] - 1.5) * right[d][1];
                  final double vv = q.p[k][1] > Y + .5 ? 0 : 1;
                  if (Math.abs(q.uv[k][0] - (along > 0 ? 1 : 0)) > 1e-4 || Math.abs(q.uv[k][1] - vv) > 1e-4) { ok = false; System.out.println("  furnace face " + d + " vertex " + k + ": uv " + q.uv[k][0] + "," + q.uv[k][1]); }
              }
          }
          check(ok, "furnace faces: u grows to the right as seen from outside, v from the top down (not mirrored)"); }
        check(tile(on, X0 + 9, Y, 1, 3) == 61 && tile(on, X0 + 9, Y, 1, 2) == 45, "lit furnace facing +z: tile 61");
        check(tile(on, X0 + 11, Y, 1, 5) == 46 && tile(on, X0 + 11, Y, 1, 3) == 45 && tile(on, X0 + 11, Y, 1, 1) == 62, "dispenser facing +x: tile 46");
        check(tile(on, X0 + 13, Y, 1, 1) == 43 && tile(on, X0 + 13, Y, 1, 2) == 60 && tile(on, X0 + 13, Y, 1, 4) == 60 && tile(on, X0 + 13, Y, 1, 3) == 59 && tile(on, X0 + 13, Y, 1, 5) == 59, "crafting table: -z / -x faces 60, +z / +x faces 59 [" + tiles(on, X0 + 13, Y, 1) + "]");
        { final int[] want = {3, 4, 2, 5};
          for (int k = 0; k < 4; k++) {
              final int X = X0 + 1 + 2 * k; boolean ok = true;
              for (int d = 2; d < 6; d++) ok &= tile(on, X, Y, 4, d) == (d == want[k] ? 119 : 118);
              check(ok && tile(on, X, Y, 4, 1) == 102, "pumpkin with metadata " + k + ": the face on side " + want[k] + " [" + tiles(on, X, Y, 4) + "]");
          } }
        check(tile(on, X0 + 9, Y, 4, 2) == 120 && tile(on, X0 + 9, Y, 4, 3) == 118, "jack o'lantern with metadata 2: tile 120 on -z");
        { // slabs: 44:4 is tile 6 all round and half a block; 44:0 keeps tile 5 on the sides; 43:5 is a whole block of tile 6
          final List<Quad> s4 = new ArrayList<Quad>(), s0 = new ArrayList<Quad>(), d5 = new ArrayList<Quad>();
          for (Quad q : on) {
              if (inBox(q, X0 + 11, X0 + 12, 51.1, 52, 4, 5)) s4.add(q);
              if (inBox(q, X0 + 13, X0 + 14, 51.1, 52, 4, 5)) s0.add(q);
              if (inBox(q, X0 + 15, X0 + 16, 51.1, 52, 4, 5)) d5.add(q);
          }
          boolean all6 = !s4.isEmpty(), top = true; double hi = 0;
          for (Quad q : s4) { all6 &= q.type == 6; hi = Math.max(hi, q.p[0][1]); }
          boolean side5 = false; for (Quad q : s0) side5 |= q.type == 5;
          check(s4.size() == 5, "slab 44:4: five faces (the bottom is on the sand): " + s4.size());
          boolean d6 = !d5.isEmpty(); double dh = 0; for (Quad q : d5) { d6 &= q.type == 6; dh = Math.max(dh, q.p[0][1]); }
          check(all6 && Math.abs(hi - 51.5) < 1e-3, "slab 44:4: tile 6 on every face (" + s4.size() + " quads), half a block high");
          check(side5, "slab 44:0: tile 5 on the sides, as before");
          check(d6 && Math.abs(dh - 52.0) < 1e-3, "double slab 43:5: tile 6 on every face, a whole block");
        }

        // ---- pistons: retracted
        { boolean ok = true;
          for (int o = 0; o < 6; o++) {
              final int X = X0 + 1 + 2 * o;
              for (int d = 1; d < 6; d++) {                                                  // (the face on the ground, -y, is not drawn)
                  final int want = d == o ? 107 : d == (o ^ 1) ? 109 : 108;
                  final int got = o == 0 && d == 0 ? -1 : tile(on, X, Y, 7, d);
                  if (got != want) { ok = false; System.out.println("  piston " + o + " face " + d + ": " + got + " (expected " + want + ")"); }
              }
          }
          check(ok, "pistons facing 0..5: the pad tile in front, tile 109 behind, tile 108 on the sides");
          check(tile(on, X0 + 13, Y, 7, 1) == 106 && tile(on, X0 + 13, Y, 7, 2) == 108, "sticky piston facing up: tile 106 on top, 108 on the sides");
          // the tile's top points to the front: v is 0 at the vertices on the front side
          ok = true;
          for (int o = 0; o < 6; o++) {
              final int X = X0 + 1 + 2 * o;
              for (int d = 1; d < 6; d++) {
                  if (d == o || d == (o ^ 1)) continue;
                  final List<Quad> f = face(on, X, Y, 7, d);
                  if (f.size() != 1) { ok = false; continue; }
                  final Quad q = f.get(0);
                  final int ax = o < 2 ? 1 : o < 4 ? 2 : 0;                                     // the axis of the front: y, z, x
                  final double mid = new double[] {Y + .5, 7.5, X + .5}[o < 2 ? 0 : o < 4 ? 1 : 2];
                  for (int k = 0; k < 4; k++) {
                      final double pos = q.p[k][ax == 1 ? 1 : ax == 2 ? 2 : 0];
                      final boolean front = (o & 1) == 1 ? pos > mid : pos < mid;               // o = 1, 3, 5 point to the + side, 0, 2, 4 to the - side
                      final float v = q.uv[k][1];
                      if (Math.abs(v - (front ? 0f : 1f)) > 1e-4) { ok = false; System.out.println("  piston " + o + " face " + d + " vertex " + k + ": v " + v + " front " + front); }
                  }
              }
          }
          check(ok, "the piston sides are turned so that the top of the tile (v = 0, the wooden rim) is towards the front, for all six directions"); }

        // ---- pistons: extended
        { // base facing up at (1, 51, 10): a body 0.75 high, the inner face (110) at y = 51.75, tile 108 sides cropped to the lower part; the arm cell (1, 52, 10): the pad on top (4/16) and the arm
          final double bx = X0 + 1;
          double top110 = Double.NaN; boolean sides = true, any108 = false; double lowestV = 1;
          int n110 = 0, n109 = 0, n107 = 0, n108pad = 0, nArm = 0;
          for (Quad q : on) {
              if (q.c[0] < bx - 0.2 || q.c[0] > bx + 1.2 || q.c[2] < 10 - 0.2 || q.c[2] > 11.2) continue;
              if (q.c[1] < 51 - 0.3 || q.c[1] > 53.1) continue;
              if (q.type == 110) { n110++; top110 = q.c[1]; }
              if (q.type == 109) n109++;
              if (q.type == 107 || q.type == 106) n107++;
              if (q.type == 108) {
                  double w = 0; for (int k = 1; k < 4; k++) for (int a2 = 0; a2 < 3; a2++) w = Math.max(w, Math.abs(q.p[k][a2] - q.p[0][a2]));
                  if (w > 0.9 && q.c[1] < 51.9 && q.c[1] > 51) { any108 = true; for (int k = 0; k < 4; k++) lowestV = Math.min(lowestV, q.uv[k][1]); }
                  if (w > 0.9 && q.c[1] > 52) n108pad++;
                  if (w < 0.4 || Math.abs(q.uv[0][1] - q.uv[2][1]) <= 0.26 && w > 0.9 && q.c[1] > 51 && q.c[1] < 52.8 && Math.abs(q.p[0][0] - q.p[2][0]) < 0.3 && Math.abs(q.p[0][2] - q.p[2][2]) < 0.3) nArm++;
              }
          }
          check(n110 == 1 && Math.abs(top110 - 51.75) < 1e-3, "extended piston facing up: the inner face (tile 110) is one quad at 12/16 of the block (" + top110 + ")");
          check(any108 && lowestV >= 0.25 - 1e-4, "its sides are tile 108 cropped to the lower 12/16 (v from " + lowestV + ")");
          double back = Double.NaN; for (Quad q : on) if (q.type == 109 && inBox(q, X0 + 9, X0 + 10, 51, 52, 11.5, 12.5)) back = q.c[2];
          check(Math.abs(back - 12.0) < 1e-3, "an extended piston facing -z: its back (tile 109) is on the cell's +z side (" + back + ")");
          check(n107 >= 2, "the pad of the arm cell: the front and the back are tile 107 (" + n107 + " quads)");
          check(nArm >= 4, "the arm: four long quads of the wooden rim (" + nArm + ")");
          // the arm reaches into the base's cell and ends at the pad
          double amin = 1e9, amax = -1e9;
          for (Quad q : on) {
              if (q.type != 108) continue;
              boolean thin = true; for (int k = 0; k < 4; k++) { thin &= Math.abs(q.p[k][0] - (bx + .5)) <= .13 && Math.abs(q.p[k][2] - 10.5) <= .13; }
              if (!thin) continue;
              for (int k = 0; k < 4; k++) { amin = Math.min(amin, q.p[k][1]); amax = Math.max(amax, q.p[k][1]); }
          }
          check(Math.abs(amin - 51.75) < 1e-3 && Math.abs(amax - 52.75) < 1e-3, "the arm: from the base's inner face (51.75) to the pad (52.75), 16 pixels (" + amin + " .. " + amax + ")");
          // the pad: 4/16 thick at the top of the cell (y 52.75 .. 53)
          double padTop = -1, padBot = 1e9;
          for (Quad q : on) { if ((q.type == 107 || q.type == 106) && q.c[0] > bx && q.c[0] < bx + 1 && q.c[2] > 10 && q.c[2] < 11 && q.c[1] > 52) { padTop = Math.max(padTop, q.c[1]); padBot = Math.min(padBot, q.c[1]); } }
          check(Math.abs(padTop - 53.0) < 1e-3 && Math.abs(padBot - 52.75) < 1e-3, "the pad's front is on the cell's top (53), its back 4/16 below (" + padBot + " .. " + padTop + ")");
          // sticky pad (bit 8 in the arm's metadata): tile 106
          boolean s106 = false; for (Quad q : on) if (q.type == 106 && inBox(q, X0 + 6, X0 + 7, 51, 52, 10, 11)) s106 = true;
          check(s106, "the pad of a sticky piston has tile 106");
          // horizontal: base facing -z at (9, 51, 11) with the arm at lz 10: the inner face at z = 11.25, the pad at z 10 .. 10.25
          double inner = Double.NaN; for (Quad q : on) if (q.type == 110 && q.c[0] > X0 + 9 && q.c[0] < X0 + 10 && q.c[1] > 51 && q.c[1] < 52) inner = q.c[2];
          check(Math.abs(inner - 11.25) < 1e-3, "a piston facing -z: the inner face is 4/16 inside the cell (z " + inner + ")");
          double padFront = Double.NaN; for (Quad q : on) if (q.type == 107 && q.c[0] > X0 + 9 && q.c[0] < X0 + 10 && q.c[1] > 51 && q.c[1] < 52 && q.c[2] <= 10.3 && q.c[2] >= 9.9) padFront = Math.min(Double.isNaN(padFront) ? 1e9 : padFront, q.c[2]);
          check(Math.abs(padFront - 10.0) < 1e-3, "and its pad's front is on the cell's -z side (" + padFront + ")");
        }

        // ---- chests
        { check(tile(on, X0 + 1, Y, 13, 3) == 27 && tile(on, X0 + 1, Y, 13, 2) == 26 && tile(on, X0 + 1, Y, 13, 4) == 26 && tile(on, X0 + 1, Y, 13, 5) == 26 && tile(on, X0 + 1, Y, 13, 1) == 25 && tile(on, X0 + 1, Y, 13, 0) == -1,
              "a single chest with nothing around it: the front (27) on +z, tile 26 on the other sides, 25 on top [" + tiles(on, X0 + 1, Y, 13) + "]");
          check(tile(on, X0 + 4, Y, 13, 5) == 27 && tile(on, X0 + 4, Y, 13, 3) == 26 && tile(on, X0 + 4, Y, 13, 1) == 25, "a chest with a wall at -x: its front looks +x [" + tiles(on, X0 + 4, Y, 13) + "]");
          // double along x: chests at lx 7 (west half) and 8: the long sides are -z and +z; no wall: the front on +z. As seen from +z the west half is the left one (41), the east half the right (42)
          check(tile(on, X0 + 7, Y, 13, 3) == 41 && tile(on, X0 + 8, Y, 13, 3) == 42, "a double chest along x, front on +z: the left half 41, the right half 42 as seen from the front [" + tiles(on, X0 + 7, Y, 13) + " | " + tiles(on, X0 + 8, Y, 13) + "]");
          check(tile(on, X0 + 7, Y, 13, 2) == 58 && tile(on, X0 + 8, Y, 13, 2) == 57, "its back (-z) is 58 / 57: seen from -z the east half is on the left");
          check(tile(on, X0 + 7, Y, 13, 4) == 26 && tile(on, X0 + 8, Y, 13, 5) == 26 && tile(on, X0 + 7, Y, 13, 1) == 25, "the ends are tile 26, the top 25");
          // double along z: chests at lz 13 and 14 (lx 11): the long sides are -x and +x; the front on +x
          check(tile(on, X0 + 11, Y, 13, 5) == 42 + 0 && tile(on, X0 + 11, Y, 14, 5) == 41, "a double chest along z, front on +x: as seen from +x the north (-z) half is on the right (42), the south half on the left (41) [" + tiles(on, X0 + 11, Y, 13) + " | " + tiles(on, X0 + 11, Y, 14) + "]");
          check(tile(on, X0 + 11, Y, 13, 4) == 57 && tile(on, X0 + 11, Y, 14, 4) == 58, "its back (-x): 57 / 58");
          check(tile(on, X0 + 11, Y, 13, 2) == 26 && tile(on, X0 + 11, Y, 14, 3) == 26, "its ends: tile 26");
          // a chest against a wall at +z: front on -z... (the game: a solid block at +z, none at -z: front 2)
          check(tile(on, X0 + 13, Y, 14, 2) == 27, "a chest with a wall at +z: the front looks -z [" + tiles(on, X0 + 13, Y, 14) + "]");
        }

        { // chests on the rim of the chunk (their grid cells are in the ring of the neighbouring chunk's grid): nothing may fail
          check(!errs(), "no tile failed to build with chests on the rim of the chunks");
          check(tile(on, X0 + 15, Y, 6, 3) == 27 && tile(on, X0 + 15, Y, 6, 5) == 26 && tile(on, X0 + 15, Y, 6, 1) == 25, "a single chest at the east rim of its chunk: front on +z [" + tiles(on, X0 + 15, Y, 6) + "]");
          check(tile(on, X0 + 6, Y, 15, 5) == 42 && tile(on, X0 + 6, Y, 16, 5) == 41 && tile(on, X0 + 6, Y, 15, 4) == 57 && tile(on, X0 + 6, Y, 16, 4) == 58,
              "a double chest across the border of two chunks: the halves 42 / 41 on +x, 57 / 58 on -x [" + tiles(on, X0 + 6, Y, 15) + " | " + tiles(on, X0 + 6, Y, 16) + "]");
        }

        // ---- levers (chunk 2, z 16..31)
        { final int Z0 = 16;
          // floor: metadata 5 (long in z), on / off; 6 (long in x)
          final double[][] fl = {{1, 5, 0}, {3, 13, 1}, {5, 6, 0}, {7, 14, 1}};
          for (double[] l : fl) {
              final int lx = (int) l[0], md = (int) l[1]; final boolean isOn = (md & 8) != 0;
              double mnx = 1e9, mxx = -1e9, mnz = 1e9, mxz = -1e9, mny = 1e9, mxy = -1e9;
              double bmnx = 1e9, bmxx = -1e9, bmnz = 1e9, bmxz = -1e9;
              for (Quad q : on) {
                  if (q.c[0] < X0 + lx - 0.1 || q.c[0] > X0 + lx + 1.1 || q.c[2] < Z0 + 1 - 0.1 || q.c[2] > Z0 + 2.1 || q.c[1] < 51 || q.c[1] > 52.2) continue;
                  for (int k = 0; k < 4; k++) {
                      if (q.type == 96) { mnx = Math.min(mnx, q.p[k][0]); mxx = Math.max(mxx, q.p[k][0]); mnz = Math.min(mnz, q.p[k][2]); mxz = Math.max(mxz, q.p[k][2]); mny = Math.min(mny, q.p[k][1]); mxy = Math.max(mxy, q.p[k][1]); }
                      if (q.type == 16) { bmnx = Math.min(bmnx, q.p[k][0]); bmxx = Math.max(bmxx, q.p[k][0]); bmnz = Math.min(bmnz, q.p[k][2]); bmxz = Math.max(bmxz, q.p[k][2]); }
                  }
              }
              final double cx = X0 + lx + .5, cz = Z0 + 1.5;
              final boolean longZ = (md & 7) == 5;
              check(Math.abs((bmxx - bmnx) - (longZ ? 0.375 : 0.5)) < 1e-3 && Math.abs((bmxz - bmnz) - (longZ ? 0.5 : 0.375)) < 1e-3, "floor lever " + md + ": the base is " + (longZ ? "6 pixels in x and 8 in z" : "8 pixels in x and 6 in z") + " (" + (bmxx - bmnx) + " x " + (bmxz - bmnz) + ")");
              if (longZ) check((isOn ? mnz < cz - 0.35 : mxz > cz + 0.35) && Math.abs((isOn ? mxz : mnz) - cz) < 0.2 && Math.abs(mxx - mnx) < 0.14, "floor lever " + md + ": the handle leans to " + (isOn ? "-z" : "+z") + " (z " + mnz + " .. " + mxz + ")");
              else check((isOn ? mnx < cx - 0.35 : mxx > cx + 0.35) && Math.abs((isOn ? mxx : mnx) - cx) < 0.2 && Math.abs(mxz - mnz) < 0.14, "floor lever " + md + ": the handle leans to " + (isOn ? "-x" : "+x") + " (x " + mnx + " .. " + mxx + ")");
              check(mxy > 51.5 && mxy < 51.65, "floor lever " + md + ": the handle's top is at " + mxy);
          }
          // wall levers: off = the handle points up, on = down; towards the free side
          final int[][] wl = {{12, 4, 2, 0}, {2, 9, 3, 0}, {5, 11, 4, 0}, {10, 4, 1, 0}, {8, 10, 11 & 7 | 8, 1}, {11, 11, 12 & 7 | 8, 1}};
          final int[][] wall = {{10, 4, 1, 0}, {12, 4, 2, 0}, {2, 9, 3, 0}, {5, 11, 4, 0}, {8, 10, 11, 0}, {11, 11, 12, 0}};
          for (int[] l : wall) {
              final int lx = l[0], lz = l[1], md = l[2]; final boolean isOn = (md & 8) != 0; final int d = md & 7;
              double mny = 1e9, mxy = -1e9, tipX = 0, tipZ = 0, cnt = 0;
              double bxMin = 1e9, bxMax = -1e9, bzMin = 1e9, bzMax = -1e9;
              for (Quad q : on) {
                  if (q.type != 96 || q.c[0] < X0 + lx - 0.2 || q.c[0] > X0 + lx + 1.2 || q.c[2] < Z0 + lz - 0.2 || q.c[2] > Z0 + lz + 1.2 || q.c[1] < 51 || q.c[1] > 52.2) continue;
                  for (int k = 0; k < 4; k++) { mny = Math.min(mny, q.p[k][1]); mxy = Math.max(mxy, q.p[k][1]); bxMin = Math.min(bxMin, q.p[k][0]); bxMax = Math.max(bxMax, q.p[k][0]); bzMin = Math.min(bzMin, q.p[k][2]); bzMax = Math.max(bzMax, q.p[k][2]); }
              }
              final double cy = 51.5;
              check(isOn ? (mny < 51.12 && mxy < 51.62) : (mxy > 51.88 && mny > 51.38), "wall lever " + md + ": the handle points " + (isOn ? "down" : "up") + " (y " + mny + " .. " + mxy + ")");
              final double cx = X0 + lx + .5, cz = Z0 + lz + .5;
              final boolean toward = d == 1 ? bxMax > cx + 0.05 && bxMin < cx - 0.3 : d == 2 ? bxMin < cx - 0.05 && bxMax > cx + 0.3 : d == 3 ? bzMax > cz + 0.05 && bzMin < cz - 0.3 : bzMin < cz - 0.05 && bzMax > cz + 0.3;
              check(toward, "wall lever " + md + ": it leans away from its wall (x " + bxMin + " .. " + bxMax + ", z " + bzMin + " .. " + bzMax + ")");
          }
        }

        // ---- Block Rotation OFF: the plain cubes, no levers without High Detail
        { final List<Quad> off = run(true, false);
          boolean ok = true;
          for (int k = 0; k < 4; k++) for (int d = 2; d < 6; d++) ok &= tile(off, X0 + 1 + 2 * k, Y, 1, d) == 45 && tile(off, X0 + 1 + 2 * k, Y, 1, 1) == 62;
          check(ok, "OFF: a furnace is a cube of tile 45 on every side");
          ok = true; for (int o = 0; o < 6; o++) for (int d = 0; d < 6; d++) ok &= tile(off, X0 + 1 + 2 * o, Y, 7, d) == 107 || d == 0 && tile(off, X0 + 1 + 2 * o, Y, 7, d) == -1;
          check(ok, "OFF: a piston has the same tile (107) on every side");
          check(tile(off, X0 + 13, Y, 1, 3) == 60 && tile(off, X0 + 13, Y, 1, 5) == 60, "OFF: the crafting table has tile 60 on all four sides");
          check(tile(off, X0 + 1, Y, 4, 3) == 118 && tile(off, X0 + 1, Y, 4, 2) == 118, "OFF: the pumpkin has no face");
          check(tile(off, X0 + 1, Y, 13, 3) == 26 && tile(off, X0 + 7, Y, 13, 3) == 26, "OFF: a chest has tile 26 on all sides, doubles included");
          boolean slab5 = false; for (Quad q : off) if (inBox(q, X0 + 11, X0 + 12, 51.1, 52, 4, 5) && q.type == 5) slab5 = true;
          check(slab5, "OFF: the slab 44:4 has tile 5 on its sides as before");
          int arm = 0; for (Quad q : off) if (q.type == 110 || q.type == 108) arm++;
          check(arm == 0, "OFF: no inner piston face, no arm (" + arm + ")");
          // levers with High Detail ON and Block Rotation OFF: the old drawing (still there); with High Detail OFF too: none
          int lv = 0; for (Quad q : off) if (q.type == 96) lv++;
          check(lv > 0, "OFF, High Detail ON: the levers are the High Detail ones (" + lv + " handle quads)");
          final List<Quad> offOff = run(false, false);
          lv = 0; for (Quad q : offOff) if (q.type == 96) lv++;
          check(lv == 0, "both OFF: no levers (" + lv + ")");
          check(tile(offOff, X0 + 1, Y, 1, 3) == 45, "both OFF: the plain furnace");
        }

        // ---- High Detail OFF, Block Rotation ON (the chunks as the game would collect them: Block Rotation blocks only)
        install(false, true, false, true, true, b1, m1, b2, m2);
        { final List<Quad> q2 = run(false, true);
          check(tile(q2, X0 + 1, Y, 1, 2) == 44 && tile(q2, X0 + 3, Y, 1, 3) == 44, "High Detail OFF: the furnaces have their fronts");
          int lv = 0, sap = 0; for (Quad q : q2) { if (q.type == 96) lv++; if (q.type == 15) sap++; }
          check(lv > 0, "High Detail OFF: the levers are there (" + lv + " handle quads)");
          check(sap == 0, "High Detail OFF: the sapling (a High Detail shape) is not (" + sap + ")");
          check(tile(q2, X0 + 7, Y, 13, 3) == 41, "High Detail OFF: the double chest");
          final List<Quad> q3 = run(true, true);                                           // the chunks have no High Detail shapes: nothing of them
          sap = 0; for (Quad q : q3) if (q.type == 15) sap++;
          check(tile(q3, X0 + 1, Y, 1, 2) == 44 && sap == 0, "High Detail ON with chunks that only carry Block Rotation blocks: the rotated blocks, no sapling (" + sap + ")");
        }
        // chunks without exRot (a cache from before): the plain cubes, nothing breaks
        install(true, false, true, false, true, b1, m1, b2, m2);
        { final List<Quad> q4 = run(true, true);
          check(tile(q4, X0 + 1, Y, 1, 2) == 45 && tile(q4, X0 + 1, Y, 7, 3) == 107, "chunks without Block Rotation blocks (an older cache): plain cubes");
          int lv = 0; for (Quad q : q4) if (q.type == 96) lv++;
          check(lv > 0, "...and the High Detail levers are still the High Detail ones (" + lv + ")");
        }
        // chunks without any ex: nothing
        install(true, true, true, true, false, b1, m1, b2, m2);
        { final List<Quad> q5 = run(true, true);
          check(tile(q5, X0 + 1, Y, 1, 2) == 45, "chunks without extras: plain cubes");
        }
        // High Detail Radius 0: no zone, but the terrain meshed 1:1 still has its faces (only the shapes of the zone are gone: levers, the arm of an extended piston)
        install(true, true, true, true, true, b1, m1, b2, m2);
        mod_DistantBeta.highDetailRadius = 0;
        { final List<Quad> q6 = run(true, true);
          check(!errs() && tile(q6, X0 + 1, Y, 1, 2) == 44 && tile(q6, X0 + 7, Y, 13, 3) == 41, "High Detail Radius 0: the faces are there all the same");
          int lv = 0, arm = 0; for (Quad q : q6) { if (q.type == 96) lv++; if (q.type == 110) arm++; }
          check(lv == 0 && arm == 0, "...but no levers and no arm of an extended piston (no zone): " + lv + " / " + arm);
        }
        mod_DistantBeta.highDetailRadius = 64;

        // a tile whose build threw is a hole: it is built again when the render state changes (here: Block Rotation turned off), not only when its chunks change
        install(true, true, true, true, true, b1, m1, b2, m2);
        { final DBChunk victim = map.get(Long.valueOf(((long) CX << 32) ^ ((long) CZ & 0xFFFFFFFFL)));
          final int[] exSave = victim.ex;
          victim.ex = null;                                                                // (a NullPointerException in the tile build)
          run(true, true);
          check(errs(), "a chunk with broken data makes its tile fail (the test's way to get a hole)");
          victim.ex = exSave;
          final List<Quad> same = run(true, true);
          check(!errs() && face(same, X0 + 1, Y, 1, 3).isEmpty(), "unchanged state: the failed tile is not tried again on every scan");
          final List<Quad> again = run(true, false);
          check(!errs() && tile(again, X0 + 1, Y, 1, 3) == 45, "the render state changed (Block Rotation off): the tile is built again, the hole is gone");
        }

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
