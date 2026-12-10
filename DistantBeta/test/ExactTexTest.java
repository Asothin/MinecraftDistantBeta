import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Exact Textures (exactTextures, build 88): within the High Detail Radius the tiles are drawn from the exact texture (batch tier DBTextures.EXACT: the tile as it is in the game files, nearest filtering, no mip-maps),
 * also with High Detail off; beyond it, and with the setting off, nothing changes. Water and ice patterns, the painting sheet and the sign boards are never exact.
 * Run: ExactTexTest dir
 */
public class ExactTexTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static short stone, sand, water, glass;
    static short at(int lx, int y, int lz) {
        if (y < 50) return stone;
        if (y == 50) return sand;
        if (lx >= 3 && lx <= 5 && lz >= 3 && lz <= 5 && y >= 51 && y <= 53) return glass;
        if (lx >= 10 && lx <= 13 && lz >= 10 && lz <= 13 && y == 51) return water;
        return 0;
    }

    /** What a run produced: per (type, tier) the number of quads, the quads that are exact beyond / within the zone, and a checksum of every quad's position per type (the tier ignored). */
    static class Run {
        final Map<String, Integer> quads = new TreeMap<String, Integer>();
        final Map<Integer, Long> sum = new TreeMap<Integer, Long>();
        final Map<Integer, Integer> count = new TreeMap<Integer, Integer>();
        double exactFarthest = -1e9, plainNearest = 1e9;           // beyond the render area's edge: the farthest exact quad, the nearest non-exact full-tier quad of an exact type
        int exact, nonExactFull, exactWrongType;
    }

    static Run run(boolean hd, boolean exact, DBManager m, Map<Long, DBTile> outbox, Method scan) throws Exception {
        mod_DistantBeta.highDetailRender = hd; mod_DistantBeta.exactTextures = exact;
        m.setWindow(-128, -128, 128, 128);
        scan.invoke(m, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        final Run r = new Run();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int b = 0; b < t.nb; b++) {
                if (t.bGlow[b] || t.trans(b) != 0 || t.bType[b] < 0) continue;
                final int type = t.bType[b], tier = t.bTier[b];
                r.quads.merge(type + "/" + tier, t.bCount[b] / 4, Integer::sum);
                for (int v = 0; v < t.bCount[b]; v += 4) {
                    final int k = (t.bStart[b] + v) * 3;
                    double cx = 0, cy = 0, cz = 0;
                    for (int q = 0; q < 4; q++) { cx += (t.src[k + q * 3] + t.ox) / 4; cy += t.src[k + q * 3 + 1] / 4; cz += (t.src[k + q * 3 + 2] + t.oz) / 4; }
                    final long h = Double.doubleToLongBits(cx) * 31 + Double.doubleToLongBits(cy) * 17 + Double.doubleToLongBits(cz);
                    r.sum.merge(type, h, Long::sum); r.count.merge(type, 1, Integer::sum);
                    final double beyond = Math.max(Math.max(-128 - cx, cx - 128), Math.max(-128 - cz, cz - 128));
                    if (tier == DBTextures.EXACT) {
                        r.exact++;
                        if (!DBTextures.exactType(type)) r.exactWrongType++;
                        if (beyond > r.exactFarthest) r.exactFarthest = beyond;
                    } else if (tier == 0 && DBTextures.exactType(type)) {
                        r.nonExactFull++;
                        if (beyond < r.plainNearest) r.plainNearest = beyond;
                    }
                }
            }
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
        DBTile.gpu = true;
        mod_DistantBeta.highDetailRadius = 64;
        mod_DistantBeta.waterTransparency = false; mod_DistantBeta.iceTransparency = false;
        stone = (short) DBBlocks.material(1, 0); sand = (short) DBBlocks.material(12, 0); water = (short) DBBlocks.material(9, 0); glass = (short) DBBlocks.material(20, 0);
        final DBManager m = new DBManager(world);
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
        final Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);

        final Run off = run(true, false, m, outbox, scan);
        System.out.println("High Detail ON, Exact Textures OFF: " + off.quads);
        check(off.exact == 0 && off.nonExactFull > 0, "OFF: no exact batch at all, the full tier is what the zone has");
        final Run on = run(true, true, m, outbox, scan);
        System.out.println("High Detail ON, Exact Textures ON:  " + on.quads);
        check(on.exact > 0, "ON: the zone is drawn from exact batches (" + on.exact + " quads)");
        check(on.exactWrongType == 0, "ON: never for the water / ice patterns, the painting sheet or the sign boards");
        check(on.exactFarthest <= 64 + 24 + 8, "ON: only within the High Detail Radius (the farthest exact quad is " + on.exactFarthest + " blocks beyond the render area, the radius is 64)");
        check(on.nonExactFull > 0 && on.plainNearest >= 64 - 8, "ON: beyond the radius the mip-mapped tiers as before (the nearest is " + on.plainNearest + ")");
        check(on.sum.equals(off.sum) && on.count.equals(off.count), "ON: the same geometry as OFF, only the batch tier differs (" + on.count + " quads per type)");
        check(!on.quads.containsKey(DBTextures.WATER + "/" + DBTextures.EXACT) && on.quads.containsKey(DBTextures.WATER + "/0"), "ON: the water keeps its own pattern tile");
        check(on.quads.containsKey(DBTextures.GLASS + "/" + DBTextures.EXACT) && on.quads.containsKey(DBTextures.SAND + "/" + DBTextures.EXACT), "ON: sand and glass have exact batches");
        final Run back = run(true, false, m, outbox, scan);
        check(back.quads.equals(off.quads) && back.sum.equals(off.sum), "turned OFF again: exactly what it was (" + back.exact + " exact quads)");

        final Run hdOff = run(false, false, m, outbox, scan);
        System.out.println("High Detail OFF, Exact Textures OFF: " + hdOff.quads);
        final Run hdOffOn = run(false, true, m, outbox, scan);
        System.out.println("High Detail OFF, Exact Textures ON:  " + hdOffOn.quads);
        check(hdOff.exact == 0, "High Detail OFF, setting OFF: no exact batch");
        check(hdOffOn.exact > 0 && hdOffOn.exactWrongType == 0, "High Detail OFF, setting ON: the radius is exact all the same (" + hdOffOn.exact + " quads)");
        check(hdOffOn.exactFarthest <= 64 + 24 + 8 && hdOffOn.plainNearest >= 64 - 8, "High Detail OFF: still only within the radius (" + hdOffOn.exactFarthest + " / " + hdOffOn.plainNearest + ")");

        mod_DistantBeta.highDetailRadius = 0;
        final Run noRad = run(true, true, m, outbox, scan);
        check(noRad.exact == 0, "High Detail Radius 0: no zone, nothing is exact");

        // ---- the texture: the tile as it is, one level, nearest filtering
        final DBTextures t = mod_DistantBeta.tex;
        org.lwjgl.opengl.GL11.reset();
        final int idE = t.glId(DBTextures.STONE, DBTextures.EXACT);
        final List<String> calls = new ArrayList<String>(org.lwjgl.opengl.GL11.calls);
        int uploads = 0; for (String c : calls) if (c.startsWith("teximage")) uploads++;
        check(uploads == 1 && calls.contains("teximage 0 16 " + argbOf(t.px[DBTextures.STONE][0][0])), "the exact texture is one level (" + uploads + "), the tile's own pixels (first " + calls.stream().filter(c -> c.startsWith("teximage")).findFirst().orElse("-") + ")");
        check(calls.contains("texparam 10240 9728") && calls.contains("texparam 10241 9728") && !calls.contains("texparam 10241 9987"), "nearest when magnified and when minified, no mip-maps");
        final byte[] b0 = org.lwjgl.opengl.GL11.texBytes.get(0);
        boolean same = b0.length == t.px[DBTextures.STONE][0].length * 4;
        for (int i = 0; same && i < t.px[DBTextures.STONE][0].length; i++) { final int c = t.px[DBTextures.STONE][0][i]; same = (b0[i * 4] & 255) == ((c >> 16) & 255) && (b0[i * 4 + 1] & 255) == ((c >> 8) & 255) && (b0[i * 4 + 2] & 255) == (c & 255) && (b0[i * 4 + 3] & 255) == (c >>> 24); }
        check(same, "every pixel is the tile's");
        check(t.glId(DBTextures.STONE, DBTextures.EXACT) == idE, "uploaded once");
        org.lwjgl.opengl.GL11.reset();
        final int idT0 = t.glId(DBTextures.STONE, 0);
        check(idT0 != idE && org.lwjgl.opengl.GL11.texLevels.size() == 5, "the full tier still has its mip chain (" + org.lwjgl.opengl.GL11.texLevels.size() + " levels)");
        // glass: the exact tile too, alpha test unchanged
        org.lwjgl.opengl.GL11.reset();
        t.glId(DBTextures.GLASS, DBTextures.EXACT);
        check(org.lwjgl.opengl.GL11.texLevels.size() == 1 && org.lwjgl.opengl.GL11.texBytes.get(0).length == t.px[DBTextures.GLASS][0].length * 4, "glass: the game's tile, one level");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        System.exit(fail == 0 ? 0 : 1);
    }

    static String argbOf(int c) { return ((c >> 16) & 255) + "," + ((c >> 8) & 255) + "," + (c & 255) + "," + (c >>> 24); }
}
