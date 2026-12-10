import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Water and ice transparency, at the mesh: a lake with a shore, ice on part of it, in the high detail zone (beyond the window up to the High Detail Radius) and further out.
 * Prints one line per tile (batches, vertices, a checksum of every vertex) and, with -Dcheck=true, checks what the translucent batches hold. With both settings off the output has to be
 * the same as the build before the settings existed (run it on both and compare the text).
 * Run: TransTest dir   (-Dwt=true -Dit=true switch the settings on; -Dgpu=true builds like the GPU path)
 */
public class TransTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static void setBool(String f, boolean v) throws Exception { try { Field x = mod_DistantBeta.class.getDeclaredField(f); x.setAccessible(true); x.setBoolean(null, v); } catch (NoSuchFieldException e) { if (v) throw e; } }
    static Object opt(Object o, String f) { try { Field x = o.getClass().getDeclaredField(f); x.setAccessible(true); return x.get(o); } catch (Throwable t) { return null; } }

    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBTile.gpu = Boolean.getBoolean("gpu");
        setBool("waterTransparency", Boolean.getBoolean("wt")); setBool("iceTransparency", Boolean.getBoolean("it"));
        mod_DistantBeta.highDetailRadius = 64;
        mod_DistantBeta.highDetailRender = !"false".equals(System.getProperty("hd"));          // -Dhd=false: High Detail off
        DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        short stone = (short) DBBlocks.material(1, 0), sand = (short) DBBlocks.material(12, 0), water = (short) DBBlocks.material(9, 0), ice = (short) DBBlocks.material(79, 0), grass = (short) DBBlocks.material(2, 0);
        short[] d = new short[32768];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            final int c = x * 16 + z;
            for (int y = 0; y < 128; y++) {
                short mt;
                if (x < 5) mt = y < 66 ? stone : y == 66 ? grass : (short) 0;                                   // the shore: land above the water
                else {
                    final boolean frozen = z >= 8;                                                               // half of the lake is frozen
                    mt = y < 50 ? stone : y == 50 ? sand : y < 63 ? water : y == 63 ? (frozen ? ice : water) : (short) 0;
                }
                d[c * 128 + y] = mt;
            }
        }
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
        TreeMap<String, String> lines = new TreeMap<String, String>();
        long all = 0;
        int transBatches = 0, transQuads = 0, iceQuads = 0, waterQuads = 0;
        for (Map.Entry<Long, DBTile> en : outbox.entrySet()) {
            DBTile t = en.getValue();
            if (t == DBTile.REMOVED || t.src == null) continue;
            long h = 1469598103934665603L;
            StringBuilder sb = new StringBuilder();
            byte[] tr = (byte[]) opt(t, "bTrans");
            for (int b = 0; b < t.nb; b++) {
                sb.append(' ').append(t.bType[b]).append('/').append(t.bTier[b]).append(t.bGlow[b] ? "g" : "").append(tr != null && tr[b] != 0 ? "T" + tr[b] : "").append(':').append(t.bCount[b]);
                if (tr != null && tr[b] != 0) {
                    transBatches++; transQuads += t.bCount[b] / 4;
                    if (tr[b] == 1) waterQuads += t.bCount[b] / 4; else iceQuads += t.bCount[b] / 4;
                    check((tr[b] == 1) == (t.bType[b] == DBTextures.WATER) && (tr[b] == 2) == (t.bType[b] == DBTextures.ICE), "a translucent batch is water (1) or ice (2) and its type says the same");
                    check(!t.bGlow[b], "a translucent batch is not an additive one");
                }
            }
            for (int i = 0; i < t.count * 3; i++) h = (h ^ Float.floatToIntBits(t.src[i])) * 1099511628211L;
            t.uv.position(0); for (int i = 0; i < t.count * 2; i++) h = (h ^ Float.floatToIntBits(t.uv.get(i))) * 1099511628211L;
            t.col.position(0); for (int i = 0; i < t.count * 4; i++) h = (h ^ t.col.get(i)) * 1099511628211L;
            all ^= h;
            lines.put(String.format("%4d %4d", t.tx, t.tz), String.format("count %7d  batches %2d  %016x%s", t.count, t.nb, h, sb));
        }
        if (Boolean.getBoolean("dump")) for (Map.Entry<String, String> e : lines.entrySet()) System.out.println(e.getKey() + "  " + e.getValue());
        System.out.println(String.format("tiles %d, all %016x, translucent batches %d (%d quads: water %d, ice %d)", lines.size(), all, transBatches, transQuads, waterQuads, iceQuads));
        if (Boolean.getBoolean("check")) {
            final boolean wt = Boolean.getBoolean("wt"), it = Boolean.getBoolean("it"), gpu = Boolean.getBoolean("gpu");
            check((wt || it) && gpu ? transBatches > 0 : transBatches == 0, "translucent batches only with a setting on and the GPU path (" + transBatches + ")");
            check(wt && gpu ? waterQuads > 0 : waterQuads == 0, "water quads (" + waterQuads + ")");
            check(it && gpu ? iceQuads > 0 : iceQuads == 0, "ice quads (" + iceQuads + ")");
            // where are the translucent quads: only in the high detail zone, i.e. no further beyond the window (128) than the High Detail Radius (64), a chunk centre may be 24 blocks over the radius (hysteresis) and its far edge 8 more
            for (DBTile t : outbox.values()) {
                if (t == DBTile.REMOVED || t.src == null) continue;
                byte[] tr = (byte[]) opt(t, "bTrans");
                if (tr == null) continue;
                for (int b = 0; b < t.nb; b++) {
                    if (tr[b] == 0) continue;
                    for (int v = 0; v < t.bCount[b]; v++) {
                        final int k = (t.bStart[b] + v) * 3;
                        final double x = t.src[k] + t.ox, z = t.src[k + 2] + t.oz;
                        final double beyond = Math.max(Math.max(-128 - x, x - 128), Math.max(-128 - z, z - 128));
                        if (beyond > 64 + 24 + 8 + 0.01) { check(false, "a translucent vertex " + beyond + " beyond the window, High Detail Radius is 64 (+ 24 hysteresis + half a chunk)"); return; }
                    }
                }
            }
        }
        if (Boolean.getBoolean("detail")) {
            // flat quads of water / ice / sand, by zone (inner = surely in the high detail zone: up to 56 blocks beyond the window; outer = surely outside it: 100+), type, opaque or translucent, height
            TreeMap<String, Integer> kinds = new TreeMap<String, Integer>(); TreeMap<String, String> samples = new TreeMap<String, String>();
            for (DBTile t : outbox.values()) {
                if (t == DBTile.REMOVED || t.src == null) continue;
                for (int b = 0; b < t.nb; b++) {
                    final int type = t.bType[b], tr = t.trans(b);
                    if (type != DBTextures.WATER && type != DBTextures.ICE && type != DBTextures.SAND) continue;
                    for (int v = 0; v < t.bCount[b]; v += 4) {
                        final int k = (t.bStart[b] + v) * 3;
                        final double x = t.src[k] + t.ox, z = t.src[k + 2] + t.oz;
                        final double beyond = Math.max(Math.max(-128 - x, x - 128), Math.max(-128 - z, z - 128));
                        final boolean flat = t.src[k + 1] == t.src[k + 4] && t.src[k + 1] == t.src[k + 7] && t.src[k + 1] == t.src[k + 10];
                        if (!flat || beyond < -8) continue;
                        final String zone = beyond <= 56 ? "inner" : beyond >= 100 ? "outer" : null;
                        if (zone == null) continue;
                        final String key = zone + " " + (type == DBTextures.WATER ? "water" : type == DBTextures.ICE ? "ice  " : "sand ") + (tr != 0 ? " translucent" : " opaque     ") + " y=" + String.format("%.2f", t.src[k + 1]);
                        kinds.put(key, kinds.containsKey(key) ? kinds.get(key) + 1 : 1);
                        if (zone.equals("inner") && type != DBTextures.SAND && !samples.containsKey(key)) {
                            t.col.position(0);
                            final int c0 = (t.bStart[b] + v) * 4;
                            samples.put(key, String.format("rgb %3d %3d %3d, light tag %3d", t.col.get(c0) & 255, t.col.get(c0 + 1) & 255, t.col.get(c0 + 2) & 255, t.col.get(c0 + 3) & 255));
                        }
                    }
                }
            }
            for (Map.Entry<String, Integer> e : kinds.entrySet()) System.out.println("  " + e.getKey() + ": " + e.getValue() + (samples.containsKey(e.getKey()) ? "   [" + samples.get(e.getKey()) + "]" : ""));
            DBTextures tx = mod_DistantBeta.tex;
            System.out.println("  measured: water rgb " + Integer.toHexString(tx.waterRgb) + " alpha " + tx.waterA + " P " + tx.P[DBTextures.WATER][0] + "; ice rgb " + Integer.toHexString(tx.iceRgb) + " alpha " + tx.iceA + " P " + tx.P[DBTextures.ICE][0]);
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
