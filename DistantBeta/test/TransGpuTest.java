import java.lang.reflect.*;
import java.util.*;

/**
 * The translucent pass of the distant terrain (waterTransparency / iceTransparency) at the GL calls, with the recording stand-ins of test/fakegl: which batches each pass draws, the opacity
 * the water and the ice are drawn with, the order of the tiles (far to near), water before ice, and that nothing else is touched (the opaque and additive passes skip translucent batches).
 */
public class TransGpuTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }
    static final int U_ALPHA = 9, U_CAM = 10, U_WIN = 11, U_CAMIN = 12, U_TRANS = 13, U_SCALE = 14, U_VK = 15, U_B = 16, U_BON = 17, U_TINT = 18, U_LIVEON = 19, U_LIVET = 20, U_LIVEM = 21;

    static Object program() throws Exception {
        final Class<?> pc = Class.forName("DBGpu$P");
        final Constructor<?> k = pc.getDeclaredConstructor(); k.setAccessible(true);
        final Object p = k.newInstance();
        set(pc, p, "uAlpha", U_ALPHA); set(pc, p, "uCam", U_CAM); set(pc, p, "uWin", U_WIN); set(pc, p, "uCamIn", U_CAMIN);
        set(pc, p, "uTrans", U_TRANS); set(pc, p, "uScale", U_SCALE); set(pc, p, "uVk", U_VK); set(pc, p, "uB", U_B); set(pc, p, "uBOn", U_BON);
        set(pc, p, "uTint", U_TINT); set(pc, p, "uLiveOn", U_LIVEON); set(pc, p, "uLiveT", U_LIVET); set(pc, p, "uLiveM", U_LIVEM);
        for (String f : new String[] {"uPaint", "uLiq", "uUseTex"}) set(pc, p, f, -1);
        return p;
    }
    static void set(Class<?> c, Object o, String f, int v) throws Exception { final Field x = c.getDeclaredField(f); x.setAccessible(true); x.setInt(o, v); }
    static void setStatic(Class<?> c, String f, Object v) throws Exception { final Field x = c.getDeclaredField(f); x.setAccessible(true); x.set(null, v); }

    /** A tile at (tx, 0) with batches: kinds = 0 normal, 1 translucent water, 2 translucent ice, 3 additive; type = water for 0/1, ice for 2, sand for 3. */
    static DBTile tile(int tx, int... kinds) {
        final DBTile t = new DBTile();
        t.tx = tx; t.tz = 0; t.ox = tx * 64.0; t.oz = 0; t.nb = kinds.length;
        t.bStart = new int[t.nb]; t.bCount = new int[t.nb]; t.bType = new int[t.nb]; t.bTier = new int[t.nb]; t.bGlow = new boolean[t.nb]; t.bTrans = new byte[t.nb];
        int at = 0;
        for (int b = 0; b < t.nb; b++) {
            t.bStart[b] = at; t.bCount[b] = 4; at += 4;
            final int k = kinds[b];
            t.bType[b] = k == 2 ? DBTextures.ICE : k == 3 ? DBTextures.SAND : DBTextures.WATER;
            t.bGlow[b] = k == 3; t.bTrans[b] = (byte) (k == 1 ? 1 : k == 2 ? 2 : 0);
            if (k == 1 || k == 2) t.hasTrans = true;
        }
        t.count = at;
        return t;
    }

    /** The state-changing GL calls recorded since the last reset (texture and alpha test switches of drawTiles itself left out; every draw as "draw"). */
    static List<String> shownCalls() {
        final List<String> shown = new ArrayList<String>();
        for (String c : org.lwjgl.opengl.GL11.calls)
            if (c.startsWith("enable") || c.startsWith("disable") || c.startsWith("blend") || c.startsWith("depthmask") || c.startsWith("depthfunc") || c.startsWith("colormask") || c.startsWith("cullface") || c.startsWith("frontface") || c.startsWith("draw")) {
                if (c.equals("disable 3553") || c.equals("disable 3008")) continue;
                shown.add(c.startsWith("draw") ? "draw" : c);
            }
        return shown;
    }

    public static void main(String[] a) throws Exception {
        final Method draw = mod_DistantBeta.class.getDeclaredMethod("drawTiles", double.class, double.class, double.class, boolean.class, boolean.class, int.class, java.util.List.class, DBTile.Sq.class, boolean.class);
        draw.setAccessible(true);
        final Method transTiles = mod_DistantBeta.class.getDeclaredMethod("transTiles", double.class, double.class);
        transTiles.setAccessible(true);
        org.lwjgl.opengl.GL11.alphaLoc = U_ALPHA;
        final Object prog = program();
        setStatic(DBGpu.class, "plain", prog); setStatic(DBGpu.class, "ringP", prog); setStatic(DBGpu.class, "cur", prog);          // (the ring program: it has the translucent flag)
        org.lwjgl.opengl.GL11.watch.put("trans", U_TRANS); org.lwjgl.opengl.GL11.watch.put("scale", U_SCALE); org.lwjgl.opengl.GL11.watch.put("bon", U_BON);
        org.lwjgl.opengl.GL11.watch.put("vk", U_VK); org.lwjgl.opengl.GL11.watch.put("liveon", U_LIVEON); org.lwjgl.opengl.GL11.watch.put("tint", U_TINT);
        mod_DistantBeta.frustumCulling = false;
        mod_DistantBeta.tex = new DBTextures();
        mod_DistantBeta.tex.waterA = 0.5f; mod_DistantBeta.tex.iceA = 0.7f;

        // tile 0 (far, at x = 640): normal water, translucent water, translucent ice, additive; tile 1 (near, x = 64): normal + translucent water; tile 2 (x = 0): normal only
        final DBTile far = tile(10, 0, 1, 2, 3), near = tile(1, 0, 1), plain = tile(0, 0);
        final ArrayList<DBTile> all = new ArrayList<DBTile>(Arrays.asList(near, plain, far));          // any order
        final DBTile.Sq sq = new DBTile.Sq();

        // ---- which tiles the translucent pass takes, and in which order
        final Object tl = transTiles.invoke(null, 0.0, 0.0);
        check(tl instanceof ArrayList, "transTiles returns a list");
        mod_DistantBeta_tiles(all);
        final List<DBTile> order = (List<DBTile>) transTiles.invoke(null, 0.0, 0.0);
        check(order.size() == 2 && order.get(0) == far && order.get(1) == near, "translucent tiles come far to near, a tile without translucent batches is left out");
        mod_DistantBeta_tiles(new ArrayList<DBTile>());

        // ---- the normal pass: translucent and additive batches are not drawn
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);          // (DBGpu.begin sets it)
        draw.invoke(null, 0.0, 0.0, 0.0, false, false, 0, all, sq, true);
        List<String> draws = draws();
        check(draws.size() == 3 && allAlpha(draws, "1.0"), "normal pass: only the 3 normal batches (" + draws + "), opaque");
        // ---- the additive pass: only the additive batch
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
        draw.invoke(null, 0.0, 0.0, 0.0, false, true, 0, all, sq, true);
        draws = draws();
        check(draws.size() == 1 && draws.get(0).equals("draw 12 4 a=1.0"), "additive pass: only the additive batch, opaque (" + draws + ")");

        // ---- the translucent passes: water, then ice, with their own opacity; far tile before the near one
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
        draw.invoke(null, 0.0, 0.0, 0.0, false, false, 1, order, sq, true);
        draws = draws();
        check(draws.size() == 2 && draws.get(0).equals("draw 4 4 a=0.5") && draws.get(1).equals("draw 4 4 a=0.5"), "water pass: the translucent water of both tiles, opacity 0.5 (" + draws + ")");
        check(org.lwjgl.opengl.GL11.calls.indexOf("translate 640.0 0.0") < org.lwjgl.opengl.GL11.calls.indexOf("translate 64.0 0.0") && org.lwjgl.opengl.GL11.calls.indexOf("translate 640.0 0.0") >= 0, "water pass: the far tile first");
        check(org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_ALPHA))[0] == 1f, "water pass: the opacity is back to 1 afterwards");
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
        draw.invoke(null, 0.0, 0.0, 0.0, false, false, 2, order, sq, true);
        draws = draws();
        check(draws.size() == 1 && draws.get(0).equals("draw 8 4 a=0.7"), "ice pass: the translucent ice, opacity 0.7 (" + draws + ")");
        check(org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_ALPHA))[0] == 1f, "ice pass: the opacity is back to 1 afterwards");

        // ---- textured (the real thing): the translucent water and ice are drawn from the game's own tile (colour and opacity per pixel): opacity 1 from the shader (the texture's alpha is the opacity),
        // nothing doubled or tinted, the live water tile used as it is (colour and opacity), no live tile for ice
        {
            final Class<?> ac = DBAnim.class;
            final Field okF = DBAnim.A.class.getDeclaredField("ok"), tpF = DBAnim.A.class.getDeclaredField("tilePx");
            okF.setAccessible(true); tpF.setAccessible(true);
            okF.setBoolean(DBAnim.WATER, true); tpF.setInt(DBAnim.WATER, 16); DBAnim.WATER.animate = true;
            DBGpu.atlas = 7; mod_DistantBeta.highDetailRadius = 128;
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
            draw.invoke(null, 0.0, 0.0, 0.0, true, false, 1, order, sq, true);
            draws = draws();
            check(draws.size() == 2 && allAlpha(draws, "1.0"), "textured water pass: opacity 1 from the shader, the texture's alpha is the opacity (" + draws + ")");
            List<Map<String, String>> sts = org.lwjgl.opengl.GL11.drawStates;
            check(sts.size() == 2 && sts.get(0).get("scale").equals("1.0") && sts.get(0).get("vk").equals("1.0") && sts.get(0).get("tint").equals("1.0"), "textured water: nothing doubled, no gain (" + sts + ")");
            check(sts.get(0).get("liveon").equals("1.0") && sts.get(1).get("liveon").equals("1.0"), "textured water: the live tile is sampled (" + sts + ")");
            float[] lm = org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_LIVEM));
            check(lm != null && lm[0] == 0f && lm[1] == 1f && lm[2] == 1f, "the live water tile is used with its colour (not only its brightness) and its opacity (uLiveM " + (lm == null ? "none" : Arrays.toString(lm)) + ")");
            final Set<String> bound = new LinkedHashSet<String>(); int gens = 0; String waterBind = null;
            for (String c : org.lwjgl.opengl.GL11.calls) { if (c.startsWith("bind 3553 1")) { bound.add(c); if (waterBind == null) waterBind = c; } if (c.equals("gentex")) gens++; }
            check(bound.size() == 1 && gens == 1, "the translucent water's tile is made once, one texture for both tiles (" + bound + ", " + gens + " textures made)");
            check(org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_ALPHA))[0] == 1f && org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_LIVEON))[0] == 0f && org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_SCALE))[0] == 1f, "afterwards: opaque, no live tile, scale 1");

            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
            draw.invoke(null, 0.0, 0.0, 0.0, true, false, 2, order, sq, true);
            sts = org.lwjgl.opengl.GL11.drawStates;
            check(sts.size() == 1 && sts.get(0).get("scale").equals("1.0") && sts.get(0).get("liveon").equals("0.0") && sts.get(0).get("vk").equals("1.0"), "textured ice: nothing doubled, no live tile (" + sts + ")");
            String iceBind = null; for (String c : org.lwjgl.opengl.GL11.calls) if (c.startsWith("bind 3553 1")) iceBind = c;
            check(iceBind != null && !iceBind.equals(waterBind), "the ice has a texture of its own (" + waterBind + " / " + iceBind + ")");

            // animateWater off: no live tile for the water either (its still tile is the texture)
            DBAnim.WATER.animate = false;
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
            draw.invoke(null, 0.0, 0.0, 0.0, true, false, 1, order, sq, true);
            sts = org.lwjgl.opengl.GL11.drawStates;
            check(sts.size() == 2 && sts.get(0).get("liveon").equals("0.0"), "animateWater off: no live tile, the still tile is drawn (" + sts + ")");
            DBAnim.WATER.animate = true; okF.setBoolean(DBAnim.WATER, false); tpF.setInt(DBAnim.WATER, 0);
        }

        // ---- the whole translucent pass (translucentPasses): state, order, flags
        final Method passes = mod_DistantBeta.class.getDeclaredMethod("translucentPasses", double.class, double.class, double.class, boolean.class, DBTile.Sq.class);
        passes.setAccessible(true);
        mod_DistantBeta_tiles(all);
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f); org.lwjgl.opengl.GL20.glUniform1f(U_TRANS, 0f); org.lwjgl.opengl.GL20.glUniform1f(U_SCALE, 1f);
        // ---- fast graphics: one pass, back faces culled
        mod_DistantBeta.fancyOverride = 0;
        DBBuilt.ok = false;
        passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
        List<String> shown = shownCalls();
        check(shown.equals(Arrays.asList("enable 3042", "blend 770 771", "depthfunc 515", "depthmask false", "enable 2884", "frontface 2305", "cullface 1029", "draw", "draw", "draw", "disable 2884", "depthmask true", "disable 3042")),
            "fast graphics: blend on (SRC_ALPHA, ONE_MINUS_SRC_ALPHA), no depth writes, back faces culled (front = counter-clockwise), 3 draws (water of both tiles, ice), then all of it undone (" + shown + ")");
        List<Map<String, String>> sts = org.lwjgl.opengl.GL11.drawStates;
        check(sts.size() == 3 && sts.get(0).get("trans").equals("1.0") && sts.get(1).get("trans").equals("1.0") && sts.get(2).get("trans").equals("1.0"), "the ring program is told it is the translucent pass for every draw (" + sts + ")");
        check(sts.get(0).get("scale").equals("1.0") && sts.get(1).get("scale").equals("1.0") && sts.get(2).get("scale").equals("1.0"), "water and ice are drawn with nothing doubled (the mesh holds only the light, the colour is the tile's) (" + sts + ")");
        check(sts.get(0).get("bon").equals("0.0") && sts.get(2).get("bon").equals("0.0"), "the game's renderers cannot be read: the shader is told so (it leaves the whole render area to the game) (" + sts + ")");
        check(org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_TRANS))[0] == 0f && org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(U_ALPHA))[0] == 1f, "afterwards: not translucent, opaque again");

        // ---- fancy graphics: a depth-only pass first, then the colour pass without culling (only the nearest translucent surface is blended, like the game)
        mod_DistantBeta.fancyOverride = 1;
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f); org.lwjgl.opengl.GL20.glUniform1f(U_TRANS, 0f); org.lwjgl.opengl.GL20.glUniform1f(U_SCALE, 1f);
        passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
        shown = shownCalls();
        check(shown.equals(Arrays.asList("enable 3042", "blend 770 771", "depthfunc 515", "colormask false false false false", "depthmask true", "draw", "draw", "draw",
                "colormask true true true true", "depthmask false", "draw", "draw", "draw", "depthmask true", "disable 3042")),
            "fancy graphics: depth-only pass (colour off, depth on), then the colour pass (colour on, depth writes off), the same 3 draws each, no culling (" + shown + ")");
        sts = org.lwjgl.opengl.GL11.drawStates;
        check(sts.size() == 6 && sts.get(0).get("trans").equals("1.0") && sts.get(5).get("trans").equals("1.0") && sts.get(3).get("scale").equals("1.0"), "both passes draw through the translucent shader state (" + sts + ")");

        // ---- the game's built sections reach the shader per tile
        DBBuilt.begin(); DBBuilt.extent(0, 0); DBBuilt.extent(1007, 63); DBBuilt.allocate();
        DBBuilt.set(640, 50, 16);                      // far tile (x = 640): chunk 40, 1 -> local chunk (0, 1), section 3
        DBBuilt.ok = true;
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f); org.lwjgl.opengl.GL20.glUniform1f(U_TRANS, 0f); org.lwjgl.opengl.GL20.glUniform1f(U_SCALE, 1f);
        passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
        final float[] arr = org.lwjgl.opengl.GL20.arrays.get(Integer.valueOf(U_B));
        check(arr != null && arr.length == 128, "the tile's 16 chunks x 8 sections are given to the shader (" + (arr == null ? "none" : arr.length) + " values)");
        float sum = 0; if (arr != null) for (float f : arr) sum += f;
        check(arr != null && arr[4 * 8 + 3] == 1f && sum == 1f, "of the far tile, chunk (0, 1) section 3 is the only one built (the last tile drawn is the far one: " + sum + " set)");
        check(org.lwjgl.opengl.GL11.drawStates.get(0).get("bon").equals("1.0"), "and it is told they are valid (" + org.lwjgl.opengl.GL11.drawStates.get(0) + ")");
        DBBuilt.ok = false;
        mod_DistantBeta.fancyOverride = 0;

        // the opaque water of the normal pass is not doubled
        org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f); org.lwjgl.opengl.GL20.glUniform1f(U_SCALE, 1f);
        draw.invoke(null, 0.0, 0.0, 0.0, false, false, 0, all, sq, true);
        boolean plainOne = !org.lwjgl.opengl.GL11.drawStates.isEmpty();
        for (Map<String, String> st : org.lwjgl.opengl.GL11.drawStates) if (!st.get("scale").equals("1.0")) plainOne = false;
        check(plainOne, "the opaque water of the normal pass is drawn with scale 1 (" + org.lwjgl.opengl.GL11.drawStates + ")");
        // an empty list: nothing is touched
        mod_DistantBeta_tiles(new ArrayList<DBTile>());
        org.lwjgl.opengl.GL11.reset();
        passes.invoke(null, 0.0, 0.0, 0.0, false, sq);
        check(org.lwjgl.opengl.GL11.calls.isEmpty(), "no translucent tile: no GL state is touched");

        // ---- glass: its batches are drawn with back-face culling (the mesh winds them counter-clockwise seen from outside, like the game's), every other batch without
        {
            final DBTile g = tile(0, 0, 0, 0, 3);
            g.bType[0] = DBTextures.SAND; g.bType[1] = DBTextures.GLASS; g.bType[2] = DBTextures.SAND; g.bType[3] = DBTextures.GLASS;          // sand, glass, sand, glass (additive)
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
            draw.invoke(null, 0.0, 0.0, 0.0, false, false, 0, new ArrayList<DBTile>(Arrays.asList(g)), sq, true);
            final String cn = shownCalls().toString();
            check(cn.equals("[draw, enable 2884, frontface 2305, cullface 1029, draw, disable 2884, draw]"), "normal pass: only the glass batch is drawn with back faces culled, culling is off for the batches around it (" + cn + ")");
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
            draw.invoke(null, 0.0, 0.0, 0.0, false, true, 0, new ArrayList<DBTile>(Arrays.asList(g)), sq, true);
            final String gl = shownCalls().toString();
            check(gl.equals("[enable 2884, frontface 2305, cullface 1029, draw, disable 2884]"), "additive pass: the glass glow batch is culled too, and culling is off again afterwards (" + gl + ")");
            org.lwjgl.opengl.GL11.reset(); org.lwjgl.opengl.GL20.reset(); org.lwjgl.opengl.GL20.glUniform1f(U_ALPHA, 1f);
            draw.invoke(null, 0.0, 0.0, 0.0, false, false, 0, new ArrayList<DBTile>(Arrays.asList(near, plain)), sq, true);
            check(!org.lwjgl.opengl.GL11.calls.contains("enable 2884"), "no glass: culling is never switched on");
        }

        // ---- opacity limits (a measured 0 or NaN-like value must not make the water vanish, more than 1 is 1)
        mod_DistantBeta.tex.waterA = 0f; mod_DistantBeta.tex.iceA = 3f;
        check(mod_DistantBeta.transAlpha(1) == 0.05f && mod_DistantBeta.transAlpha(2) == 1f, "opacity limited to 0.05 .. 1");

        // ---- the CPU path never takes the pass (no shader: the opacity cannot be set)
        mod_DistantBeta.tex.waterA = 0.5f;
        DBTile.gpu = false;
        check(!DBGpuAlphaSafe(), "DBGpu.alpha without a program does nothing");

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }

    static boolean DBGpuAlphaSafe() throws Exception {
        setStatic(DBGpu.class, "cur", null);
        try { DBGpu.alpha(0.3f); return false; } catch (Throwable t) { System.out.println("threw " + t); return true; }
    }

    static void mod_DistantBeta_tiles(ArrayList<DBTile> l) throws Exception {
        // the DBTiles the renderer reads: its list is what transTiles walks
        final Field tf = mod_DistantBeta.class.getDeclaredField("tiles"); tf.setAccessible(true);
        Object ts = tf.get(null);
        if (ts == null) { ts = new DBTiles(); tf.set(null, ts); }
        final Field lf = DBTiles.class.getDeclaredField("list"); lf.setAccessible(true);
        lf.set(ts, l);
        final Field dirty = DBTiles.class.getDeclaredField("listDirty"); dirty.setAccessible(true); dirty.setBoolean(ts, false);
    }

    static List<String> draws() {
        final List<String> r = new ArrayList<String>();
        for (String c : org.lwjgl.opengl.GL11.calls) if (c.startsWith("draw ")) r.add(c);
        return r;
    }
    static boolean allAlpha(List<String> d, String v) { for (String s : d) if (!s.endsWith("a=" + v)) return false; return true; }
}
