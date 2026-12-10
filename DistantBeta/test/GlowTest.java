import java.io.File;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * Block light by day: the additive pass's vertices carry the block light level AND the sky light of their place (alpha = (b - 1) x 16 + s), and the shader keeps only what the block light
 * has over the sky light there. The shader's formula is mirrored here (it cannot run without a GL context): the numbers it must give.
 */
public class GlowTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    /** The game's light table (vanilla). */
    static float tab(float l) { float f = 1f - l / 15f; return (1f - f) / (f * 3f + 1f) * 0.95f + 0.05f; }

    /** The vertex shader: decode the alpha byte, the factor on the colour that holds table(b). */
    static float[] decode(int alphaByte) {
        final float raw = (float) Math.floor(alphaByte / 255f * 255f + 0.5f);
        final float bl = (float) Math.floor(raw / 16f) + 1f, sl = raw - (bl - 1f) * 16f;
        return new float[] {bl, sl};
    }

    /** brightness the player gets from the base pass + block light pass at a place with sky s and block b, daylight table value sky (no OptiFine brightness). */
    static float total(int b, int s, float sky) {
        final float base = tab(s) * sky;
        final float[] d = decode(DBManager.alphaOf(DBManager.litg(0xFFFFFF, 1f, b, s)));
        final float bk = Math.max(1f - tab(d[1]) / tab(d[0]) * sky, 0f);
        final float add = tab(b) * bk;                                       // the colour holds table(b)
        return base + add;
    }

    public static void main(String[] a) throws Exception {
        // ---- the tag
        for (int b = 1; b <= 15; b++) for (int s = 0; s <= 15; s++) {
            final int al = DBManager.alphaOf(DBManager.litg(0x808080, 1f, b, s));
            check(al >= 0 && al <= 255, "alpha in a byte");
            final float[] d = decode(al);
            final int s2 = (b == 1 && s == 0) ? 1 : s;
            check((int) d[0] == b && (int) d[1] == s2, "tag round trip b=" + b + " s=" + s + " -> " + d[0] + "," + d[1]);
            check((DBManager.litg(0x808080, 1f, b, s) & 0xFFFFFF) == DBManager.scale(0x808080, DBManager.light(b)), "glow colour is lit by the block light level");
        }
        check(DBManager.litg(0x808080, 1f, 0, 3) >>> 24 > 16, "level 0 is clamped to 1");
        check(DBManager.alphaOf(DBManager.litc(0x808080, 1f, 9)) == 9 * 16, "normal tags unchanged");
        check(DBManager.alphaOf(0x808080) == 255, "untagged unchanged");

        // ---- the physics: the game shows max(sky, block). day: sky = 1; night: sky = table(4) (sub 11)
        final float day = 1f, dusk = tab(9), night = tab(4);
        // outdoors in the sun: nothing is added, whatever the block light
        for (int b = 1; b <= 15; b++) check(Math.abs(total(b, 15, day) - tab(15) * day) < 1e-4f, "sunlit surface, block light " + b + " adds nothing by day (" + total(b, 15, day) + ")");
        // indoors / in a cave by day: the block light is shown like the game does (the brighter of the two)
        for (int b = 2; b <= 15; b++) {                                      // (block level 1 with sky 0 is stored with sky 1: 0.067 instead of 0.05)
            final float want = Math.max(tab(b), tab(0) * day);
            check(Math.abs(total(b, 0, day) - want) < 2e-3f, "sky 0, block " + b + " by day shows max(block, sky) = " + want + " (" + total(b, 0, day) + ")");
        }
        // shade (sky 8): torch 14 beats it, torch 5 does not
        check(Math.abs(total(14, 8, day) - tab(14)) < 1e-3f, "shade, bright torch: the torch");
        check(Math.abs(total(5, 8, day) - tab(8)) < 1e-3f, "shade, dim torch: the shade stays (" + total(5, 8, day) + " vs " + tab(8) + ")");
        // the sky light of the place counts for every time of day: max rule everywhere
        for (float sky : new float[] {day, dusk, night}) for (int b = 1; b <= 15; b++) for (int s = 0; s <= 15; s++) {
            final float want = Math.max(tab(b), tab(s) * sky), got = total(b, s, sky);
            if (b == 1 && s == 0) continue;                                  // stored as s = 1
            check(Math.abs(got - want) < 1e-3f, "max rule sky=" + sky + " b=" + b + " s=" + s + " (" + got + " vs " + want + ")");
        }
        // what changes at night against the old version (added table(b) x (1 - sky) on top of the sky light): outdoors, torch 14: the same; torch 4: less (the old one added to the sky light)
        float oldT14 = tab(15) * night + tab(14) * (1f - night), newT14 = total(14, 15, night);
        check(Math.abs(oldT14 - newT14) < 0.03f, "night, bright torch outdoors looks as before (" + oldT14 + " vs " + newT14 + ")");
        System.out.println("night, torch 4 outdoors: old " + (tab(15) * night + tab(4) * (1f - night)) + ", now " + total(4, 15, night) + " (the game: " + Math.max(tab(4), tab(15) * night) + ")");

        // ---- real tiles: estimated surface glow (columns with block light, no light data), GPU and CPU mode
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.highDetailRadius = 128;
        mod_DistantBeta.blockLight = true;
        for (boolean gpu : new boolean[] {true, false}) {
            DBTile.gpu = gpu;
            DBManager m = new DBManager(world);
            Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
            Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
            Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
            for (int cx = -14; cx <= 14; cx++) for (int cz = -14; cz <= 14; cz++) {
                DBChunk c = (DBChunk) gen.invoke(m, cx, cz);
                if (cx >= -3 && cx <= 3 && cz >= -3 && cz <= 3) for (int i = 0; i < 256; i++) c.bl[i] = 12;       // a lit area
                map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), c);
            }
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
            long glowV = 0, normalV = 0, badGlow = 0, badNormal = 0; int[] bHist = new int[17], sHist = new int[17];
            for (DBTile t : outbox.values()) {
                if (t == DBTile.REMOVED) continue;
                ByteBuffer c = t.col;
                for (int b = 0; b < t.nb; b++) for (int v = t.bStart[b]; v < t.bStart[b] + t.bCount[b]; v++) {
                    final int al = c.get(v * 4 + 3) & 0xFF;
                    if (t.bGlow[b]) {
                        glowV++;
                        if (!gpu) { if (al != 255) badGlow++; continue; }
                        final float[] d = decode(al);
                        if (d[0] < 1 || d[0] > 15 || d[1] < 0 || d[1] > 15) badGlow++; else { bHist[(int) d[0]]++; sHist[(int) d[1]]++; }
                    } else {
                        normalV++;
                        if (gpu && !(al == 255 || (al % 16 == 0 && al <= 240))) badNormal++;
                        if (!gpu && al != 255) badNormal++;
                    }
                }
            }
            System.out.println((gpu ? "GPU" : "CPU") + " mode: " + normalV + " normal vertices, " + glowV + " block light vertices; block levels " + Arrays.toString(bHist) + " sky levels " + Arrays.toString(sHist));
            check(glowV > 100, (gpu ? "GPU" : "CPU") + ": the lit area made block light vertices");
            check(badGlow == 0, (gpu ? "GPU" : "CPU") + ": every block light vertex is tagged correctly (" + badGlow + " bad)");
            check(badNormal == 0, (gpu ? "GPU" : "CPU") + ": normal vertices keep their tags (" + badNormal + " bad)");
            if (gpu) check(bHist[12] > 0 && sHist[15] + sHist[14] > 0, "GPU: the lit area's block level 12 and an open sky are in the tags");
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
