import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Glass faces: like the game (BlockBreakable.shouldSideBeRendered) a glass block draws no face towards another glass block, so a group of glass shows only its outer shell.
 * Every chunk holds an 8x8x8 cube of glass, a 4x4x4 cube joined to its side, a lone glass block and a glass wall two blocks thick.
 * And the draw culls back faces of glass (the game does), so every glass quad must be wound counter-clockwise seen from outside: the cell in front of it (along its normal) is not glass, the one behind it is.
 * Run: GlassFaceTest dir   (-Dhd=false: High Detail off, -Dlevel=N: the cell size of the glass, as the mesher's own level, 16 = 1:1 with the high detail flag)
 */
public class GlassFaceTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static short stone, sand, glass;
    static short at(int lx, int y, int lz) {
        if (y < 50) return stone;
        if (y == 50) return sand;
        if (lx >= 4 && lx <= 11 && lz >= 4 && lz <= 11 && y >= 52 && y <= 59) return glass;          // an 8x8x8 cube (aligned to 4, so the coarse cells are exact too)
        if (lx >= 12 && lx <= 15 && lz >= 4 && lz <= 7 && y >= 52 && y <= 55) return glass;          // a 4x4x4 cube joined to its +x side
        if ((lx <= 1 || lx >= 14) && lz >= 8 && lz <= 9 && y >= 52 && y <= 53) return glass;         // a wall over the chunk border (4 blocks long, two from each chunk)
        if (lx == 1 && lz == 13 && y == 51) return glass;                                            // a lone block
        if (lx >= 0 && lx <= 3 && lz >= 0 && lz <= 1 && y >= 52 && y <= 53) return glass;            // a thin wall (aligned to 2)
        return 0;
    }
    static boolean isGlass(double x, double y, double z) {
        final int lx = (((int) Math.floor(x)) % 16 + 16) % 16, lz = (((int) Math.floor(z)) % 16 + 16) % 16;
        return at(lx, (int) Math.floor(y), lz) == glass;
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
        mod_DistantBeta.highDetailRender = !"false".equals(System.getProperty("hd"));
        mod_DistantBeta.highDetailRadius = 64;
        stone = (short) DBBlocks.material(1, 0); sand = (short) DBBlocks.material(12, 0); glass = (short) DBBlocks.material(20, 0);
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

        final Map<Integer, Integer> innerBySize = new TreeMap<Integer, Integer>();
        int levelEdge = 0;
        int quads = 0, inner = 0, outerOk = 0, tiles = 0, coarse = 0, coarseOk = 0, wrong = 0;
        final Map<Integer, Integer> perChunk = new HashMap<Integer, Integer>();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            tiles++;
            for (int b = 0; b < t.nb; b++) {
                if (t.bType[b] != 49) continue;
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final int k = (t.bStart[b] + v) * 3;
                    final double[][] p = new double[4][3];
                    for (int q = 0; q < 4; q++) { p[q][0] = t.src[k + q * 3] + t.ox; p[q][1] = t.src[k + q * 3 + 1]; p[q][2] = t.src[k + q * 3 + 2] + t.oz; }
                    final double[] e1 = {p[1][0] - p[0][0], p[1][1] - p[0][1], p[1][2] - p[0][2]}, e2 = {p[2][0] - p[0][0], p[2][1] - p[0][1], p[2][2] - p[0][2]};
                    final double[] n = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
                    final double len = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
                    if (len < 1e-9) continue;
                    for (int q = 0; q < 3; q++) n[q] /= len;
                    if (Math.abs(len - 1.0) > 1e-4 && Math.abs(len - 4.0) > 1e-4 && Math.abs(len - 16.0) > 1e-4) { coarse++; continue; }      // 1, 2 or 4 blocks wide only (the test's glass is exact there, a bigger cell is a majority vote)
                    if (Math.abs(len - 1.0) > 1e-4) coarseOk++;
                    quads++;
                    final double cx = (p[0][0] + p[1][0] + p[2][0] + p[3][0]) / 4, cy = (p[0][1] + p[1][1] + p[2][1] + p[3][1]) / 4, cz = (p[0][2] + p[1][2] + p[2][2] + p[3][2]) / 4;
                    // the cells on both sides of the face, along the normal: in front must be open, behind must be glass (wound counter-clockwise seen from outside)
                    final boolean front = isGlass(cx + 0.5 * n[0], cy + 0.5 * n[1], cz + 0.5 * n[2]), back = isGlass(cx - 0.5 * n[0], cy - 0.5 * n[1], cz - 0.5 * n[2]);
                    final boolean any = Math.abs(n[0]) > 0.99 || Math.abs(n[1]) > 0.99 || Math.abs(n[2]) > 0.99;
                    if (!any) { wrong++; continue; }
                    final double plane = Math.abs(n[0]) > 0.99 ? cx : Math.abs(n[2]) > 0.99 ? cz : 0.5;
                    final boolean onBorder = Math.abs(plane / 16.0 - Math.rint(plane / 16.0)) < 1e-9;
                    if (front && back && onBorder && Math.abs(len - 1.0) > 1e-4) { levelEdge++; continue; }          // a bigger cell against the next chunk, which may be drawn at another level: the neighbour's border cell is what that level makes of it
                    if (front && back) { inner++; innerBySize.merge((int) Math.round(len), 1, Integer::sum); if (inner < 6) System.out.println("   inner face: area " + len + " centre " + cx + " " + cy + " " + cz + " normal " + n[0] + " " + n[1] + " " + n[2] + " chunk " + Math.floorDiv((int) Math.floor(cx), 16) + " " + Math.floorDiv((int) Math.floor(cz), 16)); }
                    else if (front || !back) { wrong++; if (wrong < 6) System.out.println("   wound the wrong way: centre " + cx + " " + cy + " " + cz + " normal " + n[0] + " " + n[1] + " " + n[2]); }
                    else outerOk++;
                }
            }
        }
        System.out.println("tiles " + tiles + ", bigger quads skipped " + coarse + ", glass quads " + quads + " (" + coarseOk + " on 2 / 4 block cells): " + inner + " between two glass blocks, " + wrong + " wound the wrong way, " + outerOk + " facing out");
        System.out.println("inner faces by area: " + innerBySize + ", (cells of a bigger size against the next chunk, where the level may change: " + levelEdge + ")");
        check(quads > 0, "glass is drawn");
        check(coarseOk > 0, "glass is also drawn on bigger cells");
        check(inner == 0, "no glass face between two glass blocks");
        check(wrong == 0, "every glass face is wound counter-clockwise seen from outside (the draw culls its back faces)");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        System.exit(fail == 0 ? 0 : 1);
    }
}
