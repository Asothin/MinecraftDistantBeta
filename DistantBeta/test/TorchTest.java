import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * High Detail torches on a wall (build 107): the foot touches the wall's face 0.2 above the block's floor, the top leans 0.25 away from it (the game's own geometry), in all four
 * directions, for torches and redstone torches; a torch standing on the ground stays upright in the middle of its block. Run: TorchTest dir
 */
public class TorchTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static final int CX = 6;                                  // the chunk (6, 0): x 96..111
    /** The quads of the torch in the cell (x, y, z) of the chunk: the ones inside that cell (a little more on the wall side, the foot is half in the wall). */
    static double[] shape(List<HeightsTest.Quad> qs, int x, int y, int z, double floor) {
        double ymin = 1e9, ymax = -1e9;
        final List<double[]> vs = new ArrayList<double[]>();
        for (HeightsTest.Quad q : qs) {
            if (HeightsTest.min(q, 1) < y + floor || HeightsTest.max(q, 1) > y + 1.0) continue;
            if (HeightsTest.min(q, 0) < CX * 16 + x - 0.2 || HeightsTest.max(q, 0) > CX * 16 + x + 1.2 || HeightsTest.min(q, 2) < z - 0.2 || HeightsTest.max(q, 2) > z + 1.2) continue;
            for (double[] p : q.p) { vs.add(p); ymin = Math.min(ymin, p[1]); ymax = Math.max(ymax, p[1]); }
        }
        if (vs.isEmpty()) return null;
        double[] lo = {1e9, 1e9, -1e9, -1e9}, hi = {1e9, 1e9, -1e9, -1e9};           // x min, z min, x max, z max of the vertices at the foot and at the top
        for (double[] p : vs) {
            final double[] r = Math.abs(p[1] - ymin) < 1e-4 ? lo : Math.abs(p[1] - ymax) < 1e-4 ? hi : null;
            if (r == null) continue;
            r[0] = Math.min(r[0], p[0]); r[1] = Math.min(r[1], p[2]); r[2] = Math.max(r[2], p[0]); r[3] = Math.max(r[3], p[2]);
        }
        return new double[] {ymin, ymax, (lo[0] + lo[2]) / 2 - CX * 16, (lo[1] + lo[3]) / 2, (hi[0] + hi[2]) / 2 - CX * 16, (hi[1] + hi[3]) / 2, hi[2] - hi[0], hi[3] - hi[1], vs.size()};
    }

    static boolean is(double a, double b) { return Math.abs(a - b) < 2e-3; }

    public static void main(String[] a) throws Exception {
        final Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        HeightsTest.U = (sun.misc.Unsafe) uf.get(null);
        final File base = new File(a[0]);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(base, "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBTile.gpu = true;
        mod_DistantBeta.textures = true; mod_DistantBeta.waterTransparency = false; mod_DistantBeta.iceTransparency = false; mod_DistantBeta.exactTextures = false; mod_DistantBeta.blockRotation = false; mod_DistantBeta.flowingLiquids = false;
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.liveUpdates = true; mod_DistantBeta.cache = true; mod_DistantBeta.distantDetails = false;

        final fd world = HeightsTest.newWorld(new File(base, "nosave"), false);
        HeightsTest.mgr = new DBManager(world);
        HeightsTest.map = (Map<Long, DBChunk>) HeightsTest.get(HeightsTest.mgr, "map");
        HeightsTest.set(HeightsTest.mgr, "haveView", Boolean.TRUE); HeightsTest.set(HeightsTest.mgr, "vr", Float.valueOf(160f)); HeightsTest.set(HeightsTest.mgr, "keepTiles", Boolean.TRUE);
        HeightsTest.outbox = (Map<Long, DBTile>) HeightsTest.get(HeightsTest.mgr, "outbox");
        HeightsTest.scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); HeightsTest.scan.setAccessible(true);

        // a pillar of stone at (8, 8), y 60..61, with a torch on each of its four sides (meta 1: the wall is at -x, 2: +x, 3: -z, 4: +z), a redstone torch, and a torch standing on the ground
        final byte[] b = HeightsTest.stone60(CX, 0), m = new byte[16384];
        b[HeightsTest.ix(8, 8, 60)] = 1; b[HeightsTest.ix(8, 8, 61)] = 1;
        final int[][] torches = {{9, 8, 60, 50, 1}, {7, 8, 60, 50, 2}, {8, 9, 60, 50, 3}, {8, 7, 60, 50, 4}, {9, 8, 61, 76, 1}, {7, 8, 61, 75, 2}, {13, 13, 60, 50, 5}, {2, 2, 60, 76, 5}};
        for (int[] t : torches) { b[HeightsTest.ix(t[0], t[1], t[2])] = (byte) t[3]; HeightsTest.setMeta(m, HeightsTest.ix(t[0], t[1], t[2]), t[4]); }
        for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) if (cx != CX || cz != 0) HeightsTest.map.put(HeightsTest.key(cx, cz), HeightsTest.chunkOf(HeightsTest.stone60(cx, cz), new byte[16384], false, 15));
        HeightsTest.map.put(HeightsTest.key(CX, 0), HeightsTest.chunkOf(b, m, false, 15));
        final List<HeightsTest.Quad> qs = HeightsTest.run(0, 1f, 64);

        // wall torches: {dx, dz} = the way away from the wall
        final String[] names = {"torch, wall at -x", "torch, wall at +x", "torch, wall at -z", "torch, wall at +z", "redstone torch (lit), wall at -x", "redstone torch (out), wall at +x"};
        final int[][] away = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 0}, {-1, 0}};
        for (int k = 0; k < 6; k++) {
            final int[] t = torches[k];
            final double[] s = shape(qs, t[0], t[2], t[1], 0.19);
            check(s != null && s[8] >= 20, names[k] + ": drawn (" + (s == null ? 0 : (int) s[8]) + " vertices)");
            if (s == null) continue;
            // the wall's face: the cell's edge on the wall side
            final double wallX = t[0] + (away[k][0] > 0 ? 0 : away[k][0] < 0 ? 1 : 0.5), wallZ = t[1] + (away[k][1] > 0 ? 0 : away[k][1] < 0 ? 1 : 0.5);
            check(is(s[0], t[2] + 0.2) && is(s[1], t[2] + 0.825), names[k] + ": from 0.2 to 0.825 above the floor of its block (" + s[0] + " .. " + s[1] + ")");
            check(is(s[2], wallX) && is(s[3], wallZ), names[k] + ": the foot is at the wall's face (" + s[2] + ", " + s[3] + ", the wall at " + wallX + ", " + wallZ + ")");
            check(is(s[4], wallX + away[k][0] * 0.25) && is(s[5], wallZ + away[k][1] * 0.25), names[k] + ": the top is 0.25 away from the wall (" + s[4] + ", " + s[5] + ")");
            check(is(s[6], 0.125) && is(s[7], 0.125), names[k] + ": the post is 2 x 2 pixels (" + s[6] + " x " + s[7] + ")");
        }
        // standing on the ground: upright, in the middle, 10 pixels tall
        for (int k = 6; k < 8; k++) {
            final int[] t = torches[k];
            final double[] s = shape(qs, t[0], t[2], t[1], -0.01);
            final double[] s2 = s;
            check(s2 != null && is(s2[0], t[2]) && is(s2[1], t[2] + 0.625) && is(s2[2], t[0] + 0.5) && is(s2[3], t[1] + 0.5) && is(s2[4], t[0] + 0.5) && is(s2[5], t[1] + 0.5), "standing " + (t[3] == 50 ? "torch" : "redstone torch") + ": upright in the middle of its block, 0.625 tall" + (s2 == null ? " (not found)" : " (" + s2[2] + ", " + s2[3] + " .. " + s2[4] + ", " + s2[5] + ")"));
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILED");
    }
}
