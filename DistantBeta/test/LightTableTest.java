import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Two things about the distant block light.
 * 1. The Nether's light table: the game's Nether table (WorldProviderHell) is 0.1 + 0.9 x curve(level); the ambient level the mod draws (0.10) is the 0.1, so the glow must carry the curve alone.
 *    Before, it carried the Overworld's table (0.05 + 0.95 x curve): every low level of lava / fire / glowstone light was too bright (level 1: 0.16 instead of 0.116). Checked against the game's own
 *    table, at the colours of the mesh (Nether and Overworld side by side) and at the brightness correction of the shader.
 * 2. Water and ice are lit by block light: with Water / Ice Transparency off the opaque water and ice get an additive batch (as every other block does), with them on the translucent water and ice
 *    get theirs (the additive family of the translucent batches). Every visible face of the lake has one.
 */
public class LightTableTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }
    static void setBool(String f, boolean v) throws Exception { Field x = mod_DistantBeta.class.getDeclaredField(f); x.setAccessible(true); x.setBoolean(null, v); }

    static fd world(sun.misc.Unsafe u, boolean nether) throws Exception {
        final Object info = u.allocateInstance(ei.class);
        final Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        final fd world = (fd) u.allocateInstance(fd.class);
        final Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        if (nether) { final Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd()); }
        return world;
    }

    static final int LEVEL = 10;                     // the block light of every see-through cell of the scene

    /** One tile column of the scene: rock, a lake (half of it frozen) with a shore, light LEVEL in every see-through cell. */
    static DBChunk chunk(boolean nether) {
        final short stone = (short) DBBlocks.material(1, 0), sand = (short) DBBlocks.material(12, 0), water = (short) DBBlocks.material(9, 0), ice = (short) DBBlocks.material(79, 0), grass = (short) DBBlocks.material(2, 0);
        final short[] d = new short[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            final int c = x * 16 + z;
            for (int y = 0; y < 128; y++) {
                short mt;
                if (x < 5) mt = y < 66 ? stone : y == 66 ? grass : (short) 0;
                else mt = y < 50 ? stone : y == 50 ? sand : y < 63 ? water : y == 63 ? (z >= 8 ? ice : water) : (short) 0;
                if (x >= 8 && x <= 9 && y >= 64 && y <= 66 && (z == 2 || z == 3)) mt = water;          // a pillar of water and one of ice over the lake: their sides face the open air
                if (x >= 8 && x <= 9 && y >= 64 && y <= 66 && (z == 12 || z == 13)) mt = ice;
                d[c * 128 + y] = mt;
            }
        }
        final DBChunk ch = new DBChunk(); ch.setFromDense(d); ch.src = 1;
        Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
        final byte[] sky = new byte[16384], blk = new byte[16384];
        for (int i = 0; i < 32768; i++) {
            final boolean open = d[i] == 0 || d[i] == water || d[i] == ice;
            if (open) blk[i >> 1] |= (byte) ((i & 1) == 0 ? LEVEL : LEVEL << 4);
            sky[i >> 1] |= (byte) ((i & 1) == 0 ? 15 : 15 << 4);        // full sky light everywhere: the normal colour of a face is its plain tint
        }
        ch.setLight(sky, blk);
        return ch;
    }

    /** The tiles of the scene: quads per kind. Key: type + (glow ? "g" : "") + (trans ? "T" + trans : ""). Also the first colours of the normal and glow batch of every type, for the table check. */
    static final class Out {
        final TreeMap<String, Integer> quads = new TreeMap<String, Integer>();
        final Map<Integer, List<int[]>> normal = new HashMap<Integer, List<int[]>>(), glow = new HashMap<Integer, List<int[]>>();
    }

    static Out run(sun.misc.Unsafe u, File dir, boolean nether, boolean wt, boolean it, boolean gpu) throws Exception {
        DBTile.gpu = gpu;
        setBool("waterTransparency", wt); setBool("iceTransparency", it);
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.highDetailRender = true; mod_DistantBeta.blockLight = true;
        final DBManager m = new DBManager(world(u, nether));
        final Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        @SuppressWarnings("unchecked") final Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        final DBChunk proto = chunk(nether);
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            final DBChunk ch = new DBChunk(); ch.setFromDense(denseOf(proto)); ch.src = 1;
            Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
            copyLight(proto, ch);
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ch);
        }
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0;
        final Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        final Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 160f);
        final Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        final Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        final Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(m, true);
        m.setWindow(-128, -128, 128, 128);
        scan.invoke(m, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        @SuppressWarnings("unchecked") final Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
        final Out o = new Out();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                final String k = t.bType[b] + (t.bGlow[b] ? "g" : "") + (t.trans(b) != 0 ? "T" + t.trans(b) : "");
                Integer q = o.quads.get(k); o.quads.put(k, (q == null ? 0 : q) + t.bCount[b] / 4);
                if (t.trans(b) == 0) {
                    final Map<Integer, List<int[]>> into = t.bGlow[b] ? o.glow : o.normal;
                    List<int[]> l = into.get(Integer.valueOf(t.bType[b] * 100 + t.bTier[b]));
                    if (l == null) { l = new ArrayList<int[]>(); into.put(Integer.valueOf(t.bType[b] * 100 + t.bTier[b]), l); }
                    if (l.size() < 400) for (int v = 0; v < t.bCount[b]; v += 4) l.add(new int[] {t.col.get((t.bStart[b] + v) * 4) & 255, t.col.get((t.bStart[b] + v) * 4 + 3) & 255});
                }
            }
        }
        return o;
    }

    static short[] denseOf(DBChunk c) { final short[] d = new short[32768]; c.decode(d); return d; }
    static void copyLight(DBChunk from, DBChunk to) {
        final byte[] v = new byte[32768]; from.lightDense(v);
        final byte[] sky = new byte[16384], blk = new byte[16384];
        for (int i = 0; i < 32768; i++) { sky[i >> 1] |= (byte) ((i & 1) == 0 ? (v[i] >> 4) & 15 : ((v[i] >> 4) & 15) << 4); blk[i >> 1] |= (byte) ((i & 1) == 0 ? v[i] & 15 : (v[i] & 15) << 4); }
        to.setLight(sky, blk);
    }

    static int q(Out o, int type, boolean glow, int trans) { final Integer v = o.quads.get(type + (glow ? "g" : "") + (trans != 0 ? "T" + trans : "")); return v == null ? 0 : v; }

    public static void main(String[] a) throws Exception {
        final Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        final sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);

        // ---- 1. the Nether's light table, against the game's own
        {   final wd hell = new wd();                                                       // the game's Nether table (WorldProviderHell.generateLightBrightnessTable, e())
            final Method eh = wd.class.getDeclaredMethod("e"); eh.setAccessible(true); eh.invoke(hell);
            boolean ok = true; float worst = 0;
            for (int l = 0; l < 16; l++) {
                final float mine = mod_DistantBeta.netherAmbient + (1f - mod_DistantBeta.netherAmbient) * DBManager.curve(l);
                worst = Math.max(worst, Math.abs(mine - hell.f[l]));
            }
            ok = worst < 1e-5f;
            check(ok, "ambient level + (1 - ambient) x curve is the game's Nether light table at every level (worst " + worst + ")");
            float old = 0; for (int l = 1; l < 16; l++) old = Math.max(old, mod_DistantBeta.netherAmbient + (1f - mod_DistantBeta.netherAmbient) * DBManager.light(l) - hell.f[l]);
            check(old > 0.04f, "(control) the Overworld's table in its place was up to " + old + " too bright, where the Nether's own is only 0.1 + 0.9 x curve");
            check(Math.abs(DBManager.light(7) - (0.05f + 0.95f * DBManager.curve(7))) < 1e-6f, "the Overworld's table is 0.05 + 0.95 x the same curve");
            final xa over = xa.a(0); final Method gen = xa.class.getDeclaredMethod("e"); gen.setAccessible(true);
            final Field ff = xa.class.getDeclaredField("f"); ff.setAccessible(true);
            if (over != null) {
                gen.invoke(over); final float[] f = (float[]) ff.get(over);
                float w2 = 0; for (int l = 0; l < 16; l++) w2 = Math.max(w2, Math.abs(f[l] - DBManager.light(l)));
                check(w2 < 1e-5f, "the Overworld's table is still the game's own (worst " + w2 + ")");
            }
            for (int l = 1; l < 16; l++) { final int c = DBManager.litgNether(0xFFFFFF, 1f, l, 15) & 0xFF; check(Math.abs(c - 255f * DBManager.curve(l)) <= 1f, "Nether glow colour at level " + l + " is the curve (" + c + ")"); if (fail > 5) break; }
            check(DBManager.alphaOf(DBManager.litgNether(0xFFFFFF, 1f, 7, 12)) == DBManager.alphaOf(DBManager.litg(0xFFFFFF, 1f, 7, 12)), "the tag (block and sky level) is the same in both");
            // the shader's ratio: the colour carries the curve at brightness 0; with the brightness b the curve of OptiFine's formula
            final float[] r0 = DBGpu.brightnessRatios(0f, true);
            boolean one = true; for (int l = 0; l < 16; l++) one &= Math.abs(r0[l] - 1f) < 1e-6f;
            check(one, "Nether, brightness 0: the shader changes nothing");
            boolean rb = true;
            for (float b : new float[] {0.25f, 0.5f, 1f}) {
                final float[] r = DBGpu.brightnessRatios(b, true);
                for (int l = 1; l < 16; l++) {
                    final float f = 1f - l / 15f, want = (1f - f) / (f * 3f * (1f - b) + 1f);
                    rb &= Math.abs(r[l] * DBManager.curve(l) - want) < 1e-5f;
                }
                rb &= Math.abs(r[15] - 1f) < 1e-6f;
            }
            check(rb, "Nether, brightness above 0: colour x ratio is the curve with the brightness (full light stays 1)");
            check(Arrays.equals(DBGpu.brightnessRatios(0.4f), DBGpu.brightnessRatios(0.4f, false)), "the Overworld's ratios are unchanged");
        }

        // ---- 2. the mesh: the glow colour of the same face in the Nether and in the Overworld
        {   final Out nether = run(u, new File(a[0]), true, false, false, true), over = run(u, new File(a[0]), false, false, false, true);
            final int stone = DBTextures.STONE;
            boolean found = false; double worstN = 0, worstO = 0; int n = 0;
            for (Map.Entry<Integer, List<int[]>> e : nether.glow.entrySet()) {
                final List<int[]> g = e.getValue(), nl = nether.normal.get(e.getKey()), og = over.glow.get(e.getKey()), on = over.normal.get(e.getKey());
                if (nl == null || og == null || on == null) continue;
                for (int k = 0; k < Math.min(Math.min(g.size(), nl.size()), Math.min(og.size(), on.size())); k++) {
                    if (nl.get(k)[0] < 40) continue;                                // (a dark texture colour has too little to measure)
                    final double rn = (double) g.get(k)[0] / nl.get(k)[0], ro = (double) og.get(k)[0] / on.get(k)[0];
                    worstN = Math.max(worstN, Math.abs(rn - DBManager.curve(LEVEL)));
                    worstO = Math.max(worstO, Math.abs(ro - DBManager.light(LEVEL)));
                    n++; found = true;
                }
            }
            check(found && n > 50, "faces compared: " + n);
            check(worstN < 0.03, "Nether mesh: the glow colour of a face lit " + LEVEL + " is the curve (" + DBManager.curve(LEVEL) + ") of the face's own colour (worst deviation " + worstN + ")");
            check(worstO < 0.03, "Overworld mesh: ... the Overworld's table (" + DBManager.light(LEVEL) + ") (worst deviation " + worstO + ")");
            check(DBManager.curve(LEVEL) < DBManager.light(LEVEL) - 0.02f, "and they differ, so the two checks tell the tables apart");
        }

        // ---- 3. water and ice get block light, in every combination of the two settings (GPU path)
        final int WATER = DBTextures.WATER, ICE = DBTextures.ICE;
        for (int mode = 0; mode < 4; mode++) {
            final boolean wt = (mode & 1) != 0, it = (mode & 2) != 0;
            final Out o = run(u, new File(a[0]), mode >= 2, wt, it, true);
            final String tag = "Water Transparency " + (wt ? "ON" : "OFF") + ", Ice Transparency " + (it ? "ON" : "OFF") + (mode >= 2 ? " (Nether)" : "");
            if (!wt) {
                final int n = q(o, WATER, false, 0), g = q(o, WATER, true, 0);
                check(n > 0 && g == n, tag + ": opaque water: every face has its block light (" + g + " of " + n + ")");
            } else {
                final int n = q(o, WATER, false, 1), g = q(o, WATER, true, 1);
                check(n > 0 && g == n, tag + ": translucent water: every face has its block light (" + g + " of " + n + ")");
                check(q(o, WATER, true, 0) <= q(o, WATER, false, 0) && q(o, WATER, true, 1) > 0, tag + ": the translucent water's light is in its own family, not in the opaque additive one");
            }
            if (!it) {
                final int n = q(o, ICE, false, 0), g = q(o, ICE, true, 0);
                check(n > 0 && g == n, tag + ": opaque ice: every face has its block light (" + g + " of " + n + ")");
            } else {
                final int n = q(o, ICE, false, 2), g = q(o, ICE, true, 2);
                check(n > 0 && g == n, tag + ": translucent ice: every face has its block light (" + g + " of " + n + ")");
            }
            if (it && !wt) check(q(o, WATER, true, 0) > 0 && q(o, WATER, true, 0) == q(o, WATER, false, 0), tag + ": the opaque water under the ice has its light too (" + q(o, WATER, true, 0) + " of " + q(o, WATER, false, 0) + ")");
        }
        // CPU path: the translucent family only exists on the GPU path; the opaque water and ice are lit
        {   final Out o = run(u, new File(a[0]), false, true, true, false);
            final int n = q(o, WATER, false, 0), g = q(o, WATER, true, 0);
            check(n > 0 && g == n && q(o, ICE, true, 0) == q(o, ICE, false, 0) && q(o, WATER, false, 1) == 0, "CPU path: opaque water and ice have their light, no translucent batches (" + g + " of " + n + ")");
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }

}
