import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/** fullTexCell / halfTexCell / radius / detailCurve: the 0 values and ranges (file and GUI), the texture tier of each mesh size, and detailCurve=0 (every mesh at maxCell). */
public class CellTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static long key(int cx, int cz) { return ((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL); }

    static void parse(Properties p) throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod("parseDim", Properties.class, boolean.class); m.setAccessible(true); m.invoke(null, p, false); }
    static String text() throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod("settingsText", boolean.class, boolean.class); m.setAccessible(true); return (String) m.invoke(null, false, true); }
    static Properties props(String... kv) { Properties p = new Properties(); for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]); return p; }

    static DBChunk flat(short stone) {
        short[] m = new short[256 * 128];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 64; y++) m[(x * 16 + z) * 128 + y] = stone;
        DBChunk c = new DBChunk(); c.setFromDense(m); c.src = 1; c.exOk = true; return c;
    }

    static class R { SortedMap<Integer, Integer> levels = new TreeMap<Integer, Integer>(); SortedSet<Integer> tiers = new TreeSet<Integer>(); }

    /** one scan of flat terrain around (0,0) outside a game area of 8 chunks: the wanted level of every chunk, the texture tiers the meshes use */
    static R scan(fd world, short stone, int maxCell, int full, int half, float curve) throws Exception {
        DBTile.gpu = true; DBGpu.ringReady = false;
        mod_DistantBeta.radius = 224; mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.highDetailRadius = 0;
        mod_DistantBeta.maxLevel = Integer.numberOfTrailingZeros(maxCell); mod_DistantBeta.fullTexCell = full; mod_DistantBeta.halfTexCell = half; mod_DistantBeta.detailCurve = curve;
        DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        for (int cx = -16; cx <= 16; cx++) for (int cz = -16; cz <= 16; cz++) map.put(Long.valueOf(key(cx, cz)), flat(stone));
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 64f);
        Field pxF = DBManager.class.getDeclaredField("px"); pxF.setAccessible(true);
        Field pzF = DBManager.class.getDeclaredField("pz"); pzF.setAccessible(true);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Field tsF = DBManager.class.getDeclaredField("tileSt"); tsF.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        m.setWindow(-64, -64, 64, 64);
        pxF.setDouble(m, 0.0); pzF.setDouble(m, 0.0);
        scan.invoke(m, 0.0, 77.0, 0.0, 64f, 224f, true, true);
        R r = new R();
        for (Object st : ((Map<Long, Object>) tsF.get(m)).values()) {
            byte[] want = (byte[]) st.getClass().getDeclaredField("want").get(st);
            for (byte w : want) if (w >= 0) r.levels.merge(Integer.valueOf(w), 1, new java.util.function.BiFunction<Integer, Integer, Integer>() { public Integer apply(Integer x, Integer y) { return x + y; } });
        }
        for (DBTile t : ((Map<Long, DBTile>) ob.get(m)).values()) {
            if (t == DBTile.REMOVED) continue;
            for (int b = 0; b < t.nb; b++) if (!t.bGlow[b] && t.bType[b] >= 0 && t.bType[b] != DBTextures.WATER) r.tiers.add(Integer.valueOf(t.bTier[b]));
        }
        return r;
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
        mod_DistantBeta.textures = true;

        // ---- the file: 0 is allowed, other values as before
        parse(props("fullTexCell", "0", "halfTexCell", "1"));
        check(mod_DistantBeta.fullTexCell == 0 && mod_DistantBeta.halfTexCell == 1, "full 0, half 1: " + mod_DistantBeta.fullTexCell + "," + mod_DistantBeta.halfTexCell);
        parse(props("fullTexCell", "0", "halfTexCell", "0"));
        check(mod_DistantBeta.fullTexCell == 0 && mod_DistantBeta.halfTexCell == 0, "both 0");
        parse(props("fullTexCell", "2", "halfTexCell", "0"));
        check(mod_DistantBeta.fullTexCell == 2 && mod_DistantBeta.halfTexCell == 2, "full 2, half 0: the half range is empty (half is never below full)");
        parse(props("fullTexCell", "-3", "halfTexCell", "99"));
        check(mod_DistantBeta.fullTexCell == 0 && mod_DistantBeta.halfTexCell == 16, "negative = 0, 99 = 16");
        parse(props("fullTexCell", "3", "halfTexCell", "5"));
        check(mod_DistantBeta.fullTexCell == 2 && mod_DistantBeta.halfTexCell == 4, "rounded down to a power of two");
        parse(props());
        check(mod_DistantBeta.fullTexCell == 1 && mod_DistantBeta.halfTexCell == 2, "defaults 1, 2");
        parse(props("radius", "0")); check(mod_DistantBeta.radius == 0, "radius 0 = off: " + mod_DistantBeta.radius);
        parse(props("radius", "-4")); check(mod_DistantBeta.radius == 0, "radius below 0 = 0");
        parse(props("radius", "3")); check(mod_DistantBeta.radius == 48, "radius 3 chunks: " + mod_DistantBeta.radius);
        parse(props("radius", "500")); check(mod_DistantBeta.radius == 2048, "radius above 128 = 128 chunks");
        parse(props()); check(mod_DistantBeta.radius == 640, "radius default 40 chunks");
        parse(props("detailCurve", "0")); check(mod_DistantBeta.detailCurve == 0f, "curve 0");
        parse(props("detailCurve", "0.05")); check(mod_DistantBeta.detailCurve == 0.05f, "curve 0.05: " + mod_DistantBeta.detailCurve);
        parse(props("detailCurve", "3.0")); check(mod_DistantBeta.detailCurve == 3f, "curve 3.0");
        parse(props("detailCurve", "7")); check(mod_DistantBeta.detailCurve == 3f, "curve above 3 = 3");
        parse(props("detailCurve", "-2")); check(mod_DistantBeta.detailCurve == 0f, "curve below 0 = 0");
        parse(props()); check(mod_DistantBeta.detailCurve == 1f, "curve default 1.0");
        parse(props("radius", "0", "fullTexCell", "0", "halfTexCell", "0", "detailCurve", "0"));
        String t = text();
        check(t.contains("radius=0\n") && t.contains("fullTexCell=0\n") && t.contains("halfTexCell=0\n") && t.contains("detailCurve=0.0\n"), "the file text keeps the 0s");
        check(t.contains("# radius=0 (off); 1-128") && t.contains("# fullTexCell/halfTexCell=0 (off); 1; 2; 4; 8; 16") && t.contains("# detailCurve=0 (off: every mesh at maxCell); 0.05-3.0"), "the range comments");
        parse(props("radius", "7", "detailCurve", "1.05", "fullTexCell", "0", "halfTexCell", "4"));
        check(text().contains("detailCurve=1.05\n") && text().contains("radius=7\n"), "1.05 and 7 are written as they are");

        // ---- the GUI
        DBGui.Spec fs = DBGui.MESH_OFF;
        check(fs.count() == 6 && fs.text(0).equals("OFF") && fs.raw(0).equals("0") && fs.text(1).equals("1") && fs.text(5).equals("16"), "tex mesh spec: OFF, 1, 2, 4, 8, 16");
        check(fs.indexOf("0", "1") == 0 && fs.indexOf("4", "1") == 3 && fs.indexOf("x", "2") == 2, "tex mesh spec positions");
        DBGui.Spec cs = new DBGui.CurveSpec();
        check(cs.count() == 61 && cs.text(0).equals("OFF") && cs.raw(0).equals("0.0"), "curve spec starts at OFF (0.0)");
        check(cs.text(1).equals("0.05") && cs.text(2).equals("0.1") && cs.text(20).equals("1.0") && cs.text(21).equals("1.05") && cs.text(60).equals("3.0") && cs.raw(3).equals("0.15"), "curve spec steps of 0.05: " + cs.text(1) + " " + cs.text(2) + " " + cs.text(20) + " " + cs.text(21) + " " + cs.text(60));
        check(cs.indexOf("1.0", "1.0") == 20 && cs.indexOf("0.05", "1.0") == 1 && cs.indexOf("0", "1.0") == 0 && cs.indexOf("9", "1.0") == 60 && cs.indexOf("x", "1.0") == 20 && cs.indexOf("2.35", "1.0") == 47, "curve spec positions");
        for (int i = 0; i < 61; i++) check(cs.indexOf(cs.raw(i), "1.0") == i, "curve spec round trip " + i);
        DBGui.Spec rs = new DBGui.IntSpec(0, 128, "OFF");
        check(rs.text(0).equals("OFF") && rs.text(1).equals("1") && rs.count() == 129, "radius spec OFF, 1..128");

        // ---- meshes: detailCurve 0 puts every mesh at maxCell; the texture tier of each mesh size
        final short stone = (short) 1;
        R base = scan(world, stone, 8, 1, 2, 1.0f);
        check(base.levels.size() >= 3, "curve 1: several mesh sizes " + base.levels);
        R zero = scan(world, stone, 8, 1, 2, 0f);
        check(zero.levels.size() == 1 && zero.levels.containsKey(3), "curve 0, maxCell 8: every mesh is size 8 " + zero.levels);
        R zero4 = scan(world, stone, 4, 1, 2, 0f);
        check(zero4.levels.size() == 1 && zero4.levels.containsKey(2), "curve 0, maxCell 4: every mesh is size 4 " + zero4.levels);
        R zero1 = scan(world, stone, 1, 1, 2, 0f);
        check(zero1.levels.size() == 1 && zero1.levels.containsKey(0), "curve 0, maxCell 1: every mesh is size 1 " + zero1.levels);
        R small = scan(world, stone, 8, 1, 2, 0.05f);
        int smallTop = small.levels.containsKey(3) ? small.levels.get(3) : 0, smallAll = 0; for (int v : small.levels.values()) smallAll += v;
        check(smallTop * 10 >= smallAll * 9, "curve 0.05: nearly every mesh is size 8 (" + smallTop + " of " + smallAll + ")");
        R steep = scan(world, stone, 8, 1, 2, 3.0f);
        int l0a = base.levels.containsKey(0) ? base.levels.get(0) : 0, l0b = steep.levels.containsKey(0) ? steep.levels.get(0) : 0;
        check(l0b > l0a, "curve 3.0: more size 1 meshes than curve 1.0 (" + l0b + " > " + l0a + ")");

        final int[][] tiers = {   // full, half, then the tier of mesh size 1, 2, 4, 8
            {1, 2, 0, 1, 2, 2}, {0, 1, 1, 2, 2, 2}, {0, 0, 2, 2, 2, 2}, {2, 0, 0, 0, 2, 2}, {0, 2, 1, 1, 2, 2}, {1, 0, 0, 2, 2, 2}, {4, 4, 0, 0, 0, 2}, {0, 8, 1, 1, 1, 1}, {16, 16, 0, 0, 0, 0}
        };
        for (int[] c : tiers) {
            for (int size = 1; size <= 8; size <<= 1) {
                R r = scan(world, stone, size, c[0], c[1], 0f);
                final int want = c[2 + Integer.numberOfTrailingZeros(size)];
                check(r.tiers.size() == 1 && r.tiers.first() == want, "full " + c[0] + " half " + c[1] + ": mesh size " + size + " uses tier " + want + " (got " + r.tiers + ")");
            }
        }

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
        System.exit(0);
    }
}
