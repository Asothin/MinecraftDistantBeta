import java.lang.reflect.*;
import java.util.*;

/**
 * The block light of the translucent water and ice at the GL calls (recording stand-ins of test/fakegl): it is drawn right after the colour pass of its kind (so the ice lies over the water's
 * light), with the blend factors SRC_ALPHA, ONE (the texture's opacity weighs it), in the additive shader state (glowPass: the daylight and the Nether flag), and then the normal state and the
 * normal blend again. Without such batches the calls are exactly those of the translucent pass before (TransGpuTest checks them).
 */
public class TransGlowGpuTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }
    static final int U_SKY = 31, U_OLD = 32, U_BRIGHT = 33;

    /** kinds: 1 translucent water, 2 translucent ice, 4 water light, 5 ice light, 0 opaque water. */
    static DBTile tile(int tx, int... kinds) {
        final DBTile t = new DBTile();
        t.tx = tx; t.tz = 0; t.ox = tx * 64.0; t.oz = 0; t.nb = kinds.length;
        t.bStart = new int[t.nb]; t.bCount = new int[t.nb]; t.bType = new int[t.nb]; t.bTier = new int[t.nb]; t.bGlow = new boolean[t.nb]; t.bTrans = new byte[t.nb];
        int at = 0;
        for (int b = 0; b < t.nb; b++) {
            t.bStart[b] = at; t.bCount[b] = 4; at += 4;
            final int k = kinds[b];
            t.bType[b] = (k == 2 || k == 5) ? DBTextures.ICE : DBTextures.WATER;
            t.bGlow[b] = k >= 4; t.bTrans[b] = (byte) (k == 1 || k == 4 ? 1 : k == 2 || k == 5 ? 2 : 0);
            if (k != 0) t.hasTrans = true;
        }
        t.count = at;
        return t;
    }

    public static void main(String[] a) throws Exception {
        final Method passes = mod_DistantBeta.class.getDeclaredMethod("translucentPasses", double.class, double.class, double.class, boolean.class, DBTile.Sq.class);
        passes.setAccessible(true);
        org.lwjgl.opengl.GL11.alphaLoc = TransGpuTest.U_ALPHA;
        final Object prog = TransGpuTest.program();
        TransGpuTest.set(prog.getClass(), prog, "uSky", U_SKY); TransGpuTest.set(prog.getClass(), prog, "uOld", U_OLD); TransGpuTest.set(prog.getClass(), prog, "uBright", U_BRIGHT);
        TransGpuTest.setStatic(DBGpu.class, "plain", prog); TransGpuTest.setStatic(DBGpu.class, "ringP", prog); TransGpuTest.setStatic(DBGpu.class, "cur", prog);
        org.lwjgl.opengl.GL11.watch.put("sky", U_SKY); org.lwjgl.opengl.GL11.watch.put("old", U_OLD); org.lwjgl.opengl.GL11.watch.put("bright", U_BRIGHT); org.lwjgl.opengl.GL11.watch.put("trans", TransGpuTest.U_TRANS);
        mod_DistantBeta.frustumCulling = false; mod_DistantBeta.blockLight = true;
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.waterA = 0.5f; mod_DistantBeta.tex.iceA = 0.7f;
        final DBTile.Sq sq = new DBTile.Sq();
        DBBuilt.ok = false;
        final Field pb = mod_DistantBeta.class.getDeclaredField("passBright"); pb.setAccessible(true);
        final Field pf = mod_DistantBeta.class.getDeclaredField("passFogOn"); pf.setAccessible(true);
        final Field an = mod_DistantBeta.class.getDeclaredField("activeNether"); an.setAccessible(true);

        // one tile with: translucent water, its light, translucent ice, its light
        final DBTile t = tile(1, 1, 4, 2, 5);
        TransGpuTest.mod_DistantBeta_tiles(new ArrayList<DBTile>(Arrays.asList(t)));
        pb.setFloat(null, 0.1f); pf.setBoolean(null, false);
        for (int nether = 0; nether < 2; nether++) {
            an.setBoolean(null, nether == 1);
            // ---- fast graphics
            mod_DistantBeta.fancyOverride = 0;
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(TransGpuTest.U_ALPHA, 1f);
            passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
            List<String> shown = TransGpuTest.shownCalls();
            check(shown.equals(Arrays.asList("enable 3042", "blend 770 771", "depthfunc 515", "depthmask false", "enable 2884", "frontface 2305", "cullface 1029",
                    "draw", "blend 770 1", "draw", "blend 770 771", "draw", "blend 770 1", "draw", "blend 770 771", "disable 2884", "depthmask true", "disable 3042")),
                (nether == 1 ? "Nether, " : "") + "fast graphics: water, its light (SRC_ALPHA, ONE), ice, its light, each followed by the normal blend again (" + shown + ")");
            final List<Map<String, String>> st = org.lwjgl.opengl.GL11.drawStates;
            check(st.size() == 4 && st.get(1).get("sky").equals("0.1") && st.get(3).get("sky").equals("0.1") && st.get(1).get("old").equals(nether == 1 ? "1.0" : "0.0") && st.get(3).get("old").equals(nether == 1 ? "1.0" : "0.0")
                && st.get(1).get("bright").equals("1.0") && st.get(1).get("trans").equals("1.0"),
                "the lights are drawn in the additive state (sky = the daylight level, uOld " + (nether == 1 ? "1: the Nether" : "0") + ", brightness 1) and still as translucent (" + st + ")");
            check(st.get(2).get("sky").equals("-1.0") && st.get(2).get("old").equals("0.0") && st.get(2).get("bright").equals("0.1"), "the ice after the water's light is in the normal state again (" + st.get(2) + ")");
            check(org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_SKY))[0] == -1f, "afterwards: the normal state");
            // ---- fancy graphics: the depth-only passes draw no light; the colour pass does, in the same order
            mod_DistantBeta.fancyOverride = 1;
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(TransGpuTest.U_ALPHA, 1f);
            passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
            shown = TransGpuTest.shownCalls();
            check(shown.equals(Arrays.asList("enable 3042", "blend 770 771", "depthfunc 515", "colormask false false false false", "depthmask true", "draw", "draw",
                    "colormask true true true true", "depthmask false", "draw", "blend 770 1", "draw", "blend 770 771", "draw", "blend 770 1", "draw", "blend 770 771", "depthmask true", "disable 3042")),
                (nether == 1 ? "Nether, " : "") + "fancy graphics: the depth pass has no light, the colour pass has it after the water and after the ice (" + shown + ")");
        }
        // ---- the fog: black for the lights, the sky's colour back after them
        {   an.setBoolean(null, false); pf.setBoolean(null, true);
            for (String f : new String[] {"passFr", "passFg", "passFb"}) { final Field x = mod_DistantBeta.class.getDeclaredField(f); x.setAccessible(true); x.setFloat(null, f.equals("passFr") ? 0.7f : 0.5f); }
            mod_DistantBeta.fancyOverride = 0;
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(TransGpuTest.U_ALPHA, 1f);
            passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
            final List<String> fog = new ArrayList<String>();
            for (String c : org.lwjgl.opengl.GL11.calls) if (c.startsWith("fog") || c.startsWith("draw")) fog.add(c.startsWith("draw") ? "draw" : c);
            System.out.println("   fog calls: " + fog);
            int fogs = 0; for (String c : fog) if (c.startsWith("fog")) fogs++;
            check(fogs == 4 && fog.contains("fogv 2918 0.0 0.0 0.0") && fog.contains("fogv 2918 0.7 0.5 0.5"), "the fog colour is set to black and back to the sky's around each of the two light passes (" + fog + ")");
        }
        // ---- nothing to light: exactly the old calls
        {   pf.setBoolean(null, false);
            final DBTile plain = tile(1, 1, 2);
            TransGpuTest.mod_DistantBeta_tiles(new ArrayList<DBTile>(Arrays.asList(plain)));
            mod_DistantBeta.fancyOverride = 0;
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(TransGpuTest.U_ALPHA, 1f);
            passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
            final List<String> shown = TransGpuTest.shownCalls();
            check(shown.equals(Arrays.asList("enable 3042", "blend 770 771", "depthfunc 515", "depthmask false", "enable 2884", "frontface 2305", "cullface 1029", "draw", "draw", "disable 2884", "depthmask true", "disable 3042")),
                "no translucent light batches: the calls are those of the translucent pass as before (" + shown + ")");
            mod_DistantBeta.blockLight = false;
            TransGpuTest.mod_DistantBeta_tiles(new ArrayList<DBTile>(Arrays.asList(t)));
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(TransGpuTest.U_ALPHA, 1f);
            passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
            final List<String> off = TransGpuTest.shownCalls();
            check(!off.contains("blend 770 1"), "Block Light off: the lights are not drawn (" + off + ")");
            mod_DistantBeta.blockLight = true;
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
