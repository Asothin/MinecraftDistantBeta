import java.io.File;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;

/** OptiFine brightness: the correction table, the light level carried in the vertex alpha (GPU mode) and its absence in CPU mode. */
public class BrightTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    public static void main(String[] a) throws Exception {
        // ---- the table: ratio table(b) / table(0), against OptiFine's own formula (px.updateWorldLightLevels)
        float[] r0 = DBGpu.brightnessRatios(0f);
        for (int i = 0; i < 16; i++) check(Math.abs(r0[i] - 1f) < 1e-6f, "brightness 0 changes nothing, level " + i);
        for (float b : new float[] {0.25f, 0.5f, 1f}) {
            float[] r = DBGpu.brightnessRatios(b);
            for (int i = 0; i < 16; i++) {
                float f1 = 1f - i / 15f, f4 = 3f * (1f - b), f3 = 0.05f;
                float of = (1f - f1) / (f1 * f4 + 1f) * (1f - f3) + f3;                 // what OptiFine puts into the world's light table
                check(Math.abs(r[i] * DBManager.light(i) - of) < 1e-5f, "table b=" + b + " level " + i);
            }
            check(Math.abs(r[15] - 1f) < 1e-6f && Math.abs(r[0] - 1f) < 1e-6f, "full light and no light are not changed, b=" + b);
            for (int i = 1; i < 15; i++) check(r[i] > 1f, "middle levels get brighter, b=" + b + " level " + i);
        }
        float[] lo = DBGpu.brightnessRatios(0.3f), hi = DBGpu.brightnessRatios(0.8f);
        for (int i = 1; i < 15; i++) check(hi[i] > lo[i], "more brightness is brighter, level " + i);

        // ---- the encoding
        for (int l = 0; l < 16; l++) {
            int c = DBManager.litc(0x80A040, 0.6f, l);
            check((c & 0xFFFFFF) == DBManager.scale(0x80A040, 0.6f * DBManager.light(l)), "colour unchanged by the tag, level " + l);
            int al = DBManager.alphaOf(c);
            check(al == l * 16 && al < 250, "alpha of level " + l + " = " + al);
            int back = (int) Math.max(0, Math.min(15, (al / 255f * 255f) / 16f + 0.5f));        // what the vertex shader does with the normalised byte
            check(back == l, "shader recovers level " + l);
        }
        check(DBManager.alphaOf(DBManager.scale(0x808080, 0.5f)) == 255, "untagged colours keep alpha 255");
        check(DBManager.litc(0x808080, 1f, 99) >>> 24 == 16 && DBManager.litc(0x808080, 1f, -4) >>> 24 == 1, "levels are clamped");

        // ---- real tiles
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.highDetailRadius = 128;
        for (boolean gpu : new boolean[] {true, false}) {
            DBTile.gpu = gpu;
            DBManager m = new DBManager(world);
            Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
            Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
            Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
            for (int cx = -14; cx <= 14; cx++) for (int cz = -14; cz <= 14; cz++)
                map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), (DBChunk) gen.invoke(m, cx, cz));
            mod_DistantBeta.radius = 224; mod_DistantBeta.revealSpeed = 0;
            Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
            Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 64f);
            Field pxF = DBManager.class.getDeclaredField("px"); pxF.setAccessible(true);
            Field pzF = DBManager.class.getDeclaredField("pz"); pzF.setAccessible(true);
            Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
            Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
            m.setWindow(-48, -48, 48, 48);
            pxF.setDouble(m, 0.5); pzF.setDouble(m, 0.5);
            scan.invoke(m, 0.5, 77.0, 0.5, 64f, 224f, true, true);
            Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
            long total = 0, none = 0; int[] hist = new int[17];
            for (DBTile t : outbox.values()) {
                if (t == DBTile.REMOVED) continue;
                ByteBuffer c = t.col;
                for (int v = 0; v < t.count; v++) {
                    int al = c.get(v * 4 + 3) & 0xFF;
                    total++;
                    if (al == 255) none++; else { check(al % 16 == 0 && al <= 240, "alpha is a level * 16: " + al); hist[al / 16]++; }
                }
            }
            System.out.println((gpu ? "GPU" : "CPU") + " mode: " + total + " vertices, " + none + " without a level; levels used: " + Arrays.toString(hist));
            check(total > 1000, "tiles were built");
            if (gpu) check(none < total / 20 && hist[15] > 0, "GPU mode: nearly every vertex carries its light level");
            else check(none == total, "CPU mode: alpha stays 255");
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
