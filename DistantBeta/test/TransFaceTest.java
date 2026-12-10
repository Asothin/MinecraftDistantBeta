import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * The faces of translucent water and ice (waterTransparency / iceTransparency): every quad of the translucent batches must be wound counter-clockwise seen from the air (the draw culls
 * back faces, like the game: a wall of water must not show its far side through its near side). A water pillar, a pool, a lone ice block and an iced pond in every chunk.
 * Run: TransFaceTest dir   (-Dhd=false runs it with High Detail off)
 */
public class TransFaceTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static short stone, sand, water, ice;
    /** The material at local (lx, y, lz) of every chunk. */
    static short at(int lx, int y, int lz) {
        if (y < 50) return stone;
        if (y == 50) return sand;
        if (lx == 8 && lz == 8 && y >= 51 && y <= 60) return water;                       // a pillar of water
        if (lx >= 11 && lx <= 13 && lz >= 11 && lz <= 13 && y == 51) return water;        // a pool, 1 deep
        if (lx == 3 && lz == 3 && y == 51) return ice;                                     // a lone ice block on the sand
        if (lx >= 3 && lx <= 5 && lz >= 11 && lz <= 13) { if (y == 51) return water; if (y == 52) return ice; }      // an iced pond
        return 0;
    }
    static boolean liquid(double x, double y, double z) {
        final int lx = (((int) Math.floor(x)) % 16 + 16) % 16, lz = (((int) Math.floor(z)) % 16 + 16) % 16;
        final short m = at(lx, (int) Math.floor(y), lz);
        return m == water || m == ice;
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
        final boolean opaqueSelf = "opaque".equals(System.getProperty("mode"));          // self test: look at the opaque water / ice instead (their side faces are not wound consistently: the test must find that)
        mod_DistantBeta.waterTransparency = !opaqueSelf; mod_DistantBeta.iceTransparency = !opaqueSelf;
        mod_DistantBeta.highDetailRender = !"false".equals(System.getProperty("hd"));
        mod_DistantBeta.highDetailRadius = 64;
        stone = (short) DBBlocks.material(1, 0); sand = (short) DBBlocks.material(12, 0); water = (short) DBBlocks.material(9, 0); ice = (short) DBBlocks.material(79, 0);
        DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        short[] d = new short[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 128; y++) d[(x * 16 + z) * 128 + y] = at(x, y, z);
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            DBChunk ch = new DBChunk(); ch.setFromDense(d); ch.src = 1;
            Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ch);
        }
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0;
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(m, true);
        m.setWindow(-128, -128, 128, 128);
        scan.invoke(m, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);

        int quads = 0, bad = 0, up = 0, nx = 0, px = 0, nz = 0, pz = 0, vert = 0, top = 0, underIce = 0, farthest = 0;
        double maxBeyond = 0;
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                if (opaqueSelf ? (t.trans(b) != 0 || (t.bType[b] != DBTextures.WATER && t.bType[b] != DBTextures.ICE)) : t.trans(b) == 0) continue;
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final int k = (t.bStart[b] + v) * 3;
                    final double[][] p = new double[4][3];
                    for (int q = 0; q < 4; q++) { p[q][0] = t.src[k + q * 3] + t.ox; p[q][1] = t.src[k + q * 3 + 1]; p[q][2] = t.src[k + q * 3 + 2] + t.oz; }
                    final double[] e1 = {p[1][0] - p[0][0], p[1][1] - p[0][1], p[1][2] - p[0][2]}, e2 = {p[2][0] - p[0][0], p[2][1] - p[0][1], p[2][2] - p[0][2]};
                    final double[] n = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
                    final double len = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
                    if (len < 1e-9) { bad++; continue; }
                    for (int q = 0; q < 3; q++) n[q] /= len;
                    final double cx = (p[0][0] + p[1][0] + p[2][0] + p[3][0]) / 4, cy = (p[0][1] + p[1][1] + p[2][1] + p[3][1]) / 4, cz = (p[0][2] + p[1][2] + p[2][2] + p[3][2]) / 4;
                    quads++;
                    final double beyond = Math.max(Math.max(-128 - cx, cx - 128), Math.max(-128 - cz, cz - 128));
                    if (beyond > maxBeyond) maxBeyond = beyond;
                    if (Math.abs(n[1]) > 0.5) {                                     // a top or an underside (with Flowing Liquids tilted a little): faces up
                        top++;
                        if (n[1] > 0) up++; else bad++;
                        if (Math.abs(cy - Math.rint(cy)) < 1e-6 && t.bType[b] == DBTextures.WATER && t.trans(b) == 1) { final int lx = (((int) Math.floor(cx)) % 16 + 16) % 16; if (lx >= 3 && lx <= 5 && Math.abs(cy - 52.0) < 1e-6) underIce++; }
                        continue;
                    }
                    vert++;
                    // a vertical face: the cell in front of it (along the normal) is open, the one behind it is the liquid
                    final boolean frontLiq = liquid(cx + 0.1 * n[0], cy + 0.1 * n[1], cz + 0.1 * n[2]), backLiq = liquid(cx - 0.1 * n[0], cy - 0.1 * n[1], cz - 0.1 * n[2]);
                    if (frontLiq || !backLiq) { bad++; if (bad < 6) System.out.println("   wrong way: centre " + cx + " " + cy + " " + cz + " normal " + n[0] + " " + n[2]); }
                    else if (n[0] < -0.99) nx++; else if (n[0] > 0.99) px++; else if (n[2] < -0.99) nz++; else if (n[2] > 0.99) pz++;
                }
            }
        }
        // the floor under the translucent water and ice: opaque quads that look up at y = 51 (the top of the sand) inside the pool (lx 11..13, lz 11..13) and the iced pond (lx 3..5, lz 11..13)
        int floorPool = 0, floorPond = 0;
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                if (t.trans(b) != 0) continue;
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final int k = (t.bStart[b] + v) * 3;
                    double cx = 0, cy = 0, cz = 0;
                    for (int q = 0; q < 4; q++) { cx += (t.src[k + q * 3] + t.ox) / 4; cy += t.src[k + q * 3 + 1] / 4; cz += (t.src[k + q * 3 + 2] + t.oz) / 4; }
                    if (Math.abs(cy - 51.0) > 1e-4 || Math.abs(t.src[k + 1] - t.src[k + 4]) > 1e-4 || Math.abs(t.src[k + 1] - t.src[k + 7]) > 1e-4) continue;
                    final int lx = (((int) Math.floor(cx)) % 16 + 16) % 16, lz = (((int) Math.floor(cz)) % 16 + 16) % 16;
                    if (lx >= 11 && lx <= 13 && lz >= 11 && lz <= 13) floorPool++;
                    if (lx >= 3 && lx <= 5 && lz >= 11 && lz <= 13) floorPond++;
                }
            }
        }
        System.out.println("floor quads under the pool " + floorPool + ", under the iced pond " + floorPond);
        System.out.println("translucent quads " + quads + ": " + top + " horizontal, " + vert + " vertical (-x " + nx + ", +x " + px + ", -z " + nz + ", +z " + pz + "), under the ice " + underIce + ", farthest beyond the window " + maxBeyond);
        if (opaqueSelf) {
            check(bad > 0 && bad >= 12000, "self test: the opaque water / ice side faces are wound both ways, and the test finds them (" + bad + ")");
            System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
            if (fail != 0) System.exit(1);
            return;
        }
        check(quads > 0, "there are translucent quads (also with High Detail " + (mod_DistantBeta.highDetailRender ? "on" : "off") + ")");
        check(bad == 0, "every translucent quad faces the air (counter-clockwise seen from outside), " + bad + " the wrong way");
        check(nx > 0 && px > 0 && nz > 0 && pz > 0, "all four side directions exist");
        check(up == top && top > 0, "every horizontal face looks up");
        check(underIce == 0, "no water layer under the ice (the game draws none next to ice), " + underIce + " found");
        check(maxBeyond <= 64 + 24 + 8 + 0.01, "only inside the High Detail Radius (+ hysteresis)");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
