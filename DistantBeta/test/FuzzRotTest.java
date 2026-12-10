import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/** Random blocks of every kind that Block Rotation / High Detail look at, everywhere (chunk edges included): no tile may fail to build. Run: FuzzRotTest dir [seed] */
public class FuzzRotTest {
    static final int[] IDS = {23, 29, 33, 34, 54, 54, 54, 58, 61, 62, 69, 86, 91, 43, 44, 63, 68, 53, 65, 66, 27, 28, 6, 31, 1, 20, 8, 9, 79, 50, 64, 71, 85, 96, 26, 55, 75, 76, 78, 51, 18, 17, 2, 3, 12, 10, 11, 9, 11, 8, 10, 0, 0};

    public static void main(String[] a) throws Exception {
        final long seed = a.length > 1 ? Long.parseLong(a[1]) : 1L;
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBTile.gpu = true;
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.textures = true;
        mod_DistantBeta.waterTransparency = true; mod_DistantBeta.iceTransparency = true; mod_DistantBeta.exactTextures = true;
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0;
        mod_DistantBeta.meshThreads = Integer.getInteger("threads", 1);
        final DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        final Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        final Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(m, true);
        final Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
        Field msF = DBManager.class.getDeclaredField("meshers"); msF.setAccessible(true);
        Field bel = null;

        int bad = 0;
        for (int round = 0; round < 8; round++) {
            final boolean hd = (round & 1) == 0, rot = (round & 2) == 0 || round >= 5, withEx = round != 4;
            final boolean flowEx = round % 3 != 2;                              // (some rounds have chunks without the levels: the liquids are then all sources)
            final Random rnd = new Random(seed * 31 + round);
            mod_DistantBeta.maxLevel = new int[] {0, 1, 2, 4, 0, 1, 2, 4}[round]; mod_DistantBeta.detailCurve = round < 4 ? 1f : 0.5f;
            map.clear(); outbox.clear();
            for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
                final byte[] b = new byte[32768], mt = new byte[16384];
                final int top = 50 + (cx == 9 ? 2 : 0);
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < top; y++) b[(x * 16 + z) * 128 + y] = 1; b[(x * 16 + z) * 128 + top] = 12; }
                final boolean stuff = cx >= 7 && cx <= 26 && cz >= -3 && cz <= 4;
                if (stuff) {
                    final int n = 200 + rnd.nextInt(500);
                    for (int k = 0; k < n; k++) {
                        final int x = rnd.nextInt(16) , z = rnd.nextInt(16), y = top + 1 + rnd.nextInt(3);
                        final int ex = rnd.nextInt(4) == 0 ? (rnd.nextBoolean() ? 0 : 15) : x;                        // lots at the chunk edges
                        final int ez = rnd.nextInt(4) == 0 ? (rnd.nextBoolean() ? 0 : 15) : z;
                        final int id = IDS[rnd.nextInt(IDS.length)], md = rnd.nextInt(16);
                        final int i = (ex * 16 + ez) * 128 + y;
                        b[i] = (byte) id; mt[i >> 1] = (byte) ((i & 1) == 0 ? (mt[i >> 1] & 0xF0) | md : (mt[i >> 1] & 0x0F) | (md << 4));
                    }
                }
                final short[] mats = new short[32768];
                DBBlocks.cook(b, mt, mats, new int[4096]);
                final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
                Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
                if (rnd.nextInt(3) != 0) {                          // lit like the game's chunks: 128 light values per column, longer than the grid column of the terrain
                    final byte[] sk = new byte[16384], bk = new byte[16384];
                    for (int col = 0; col < 256; col++) for (int y = 0; y < 128; y++) {
                        final int i = col * 128 + y, sh = (i & 1) << 2;
                        final int sky = y > top ? 15 : rnd.nextInt(16), blk = rnd.nextInt(9) == 0 ? rnd.nextInt(16) : 0;
                        sk[i >> 1] |= (byte) (sky << sh); bk[i >> 1] |= (byte) (blk << sh);
                    }
                    ch.setLight(sk, bk);
                }
                if (withEx) {
                    ch.ex = DBBlocks.extras(b, mt, hd, rot, flowEx); ch.exOk = true; ch.exHd = hd; ch.exRot = rot; ch.exFlow = flowEx;
                    if (stuff) { ch.pn = new int[60]; for (int k = 0; k < 60; k++) ch.pn[k] = rnd.nextInt(16) | (rnd.nextInt(16) << 4) | ((top + 1 + rnd.nextInt(3)) << 8) | (rnd.nextInt(4) << 15) | (rnd.nextInt(8) << 17); }
                }
                map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ch);
            }
            for (int pass = 0; pass < 8; pass++) {
                final boolean hdR = (pass & 1) == 0, rotR = (pass & 2) == 0, flowR = (pass & 4) == 0;
                mod_DistantBeta.highDetailRender = hdR; mod_DistantBeta.blockRotation = rotR; mod_DistantBeta.flowingLiquids = flowR;
                outbox.clear();
                m.setWindow(-128, -128, 128, 128);
                scan.invoke(m, 0.0, 70.0, 0.0, 160f, 500f, true, true);
                int tiles = 0, withData = 0;
                for (DBTile t : outbox.values()) { if (t == DBTile.REMOVED) continue; tiles++; if (t.src != null && t.count > 0) withData++; }
                boolean err = false;
                final Object[] ms = (Object[]) msF.get(m);
                if (ms != null) for (Object o : ms) { final Field f = o.getClass().getDeclaredField("buildErrLogged"); f.setAccessible(true); if (f.getBoolean(o)) err = true; f.setBoolean(o, false); }
                if (err || pass == 0) System.out.println("round " + round + " maxLevel " + mod_DistantBeta.maxLevel + " (chunks: hd=" + hd + " rot=" + rot + " ex=" + withEx + " flow=" + flowEx + ") run hd=" + hdR + " rot=" + rotR + " flow=" + flowR + ": tiles " + tiles + " with data " + withData + (err ? "  <-- BUILD FAILED" : ""));
                if (pass == 0 && !err && tiles < 208) { System.out.println("  <-- tiles missing: " + tiles); bad++; }
                if (err) bad++;
            }
        }
        System.out.println(bad == 0 ? "ALL OK" : bad + " FAILED RUNS");
        if (bad != 0) System.exit(1);
    }
}
