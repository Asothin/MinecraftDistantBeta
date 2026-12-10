import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Nether Populate: OFF / Vanilla / Seeded / Exact. OFF turns Distant Details off in the Nether (whatever the global setting says) and leaves the game's generation alone, like
 * Vanilla; it is the default. Checks: which modes change the real Nether's generation (the gate and the installed wrapper), what the Nether manager makes in every mode (details or not,
 * which cache folder), that the Overworld does not care, and that OFF in the Nether is what Distant Details OFF is.
 */
public class NetherOffTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    /** A Random that counts the seeds it is given. */
    static final class Rec extends Random {
        int calls;
        Rec() { super(1L); calls = 0; }
        public synchronized void setSeed(long s) { calls++; super.setSeed(s); }
    }

    static fd newWorld(sun.misc.Unsafe u, File saveDir, boolean nether) throws Exception {
        final fd world = (fd) u.allocateInstance(fd.class);
        final Object info = u.allocateInstance(ei.class);
        final Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        final Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        if (nether) { final Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd()); }
        final Object handler = Proxy.newProxyInstance(wt.class.getClassLoader(), new Class<?>[] {wt.class}, new InvocationHandler() {
            public Object invoke(Object p, Method m, Object[] args) { return m.getReturnType() == File.class ? new File(saveDir, "data/" + args[0] + ".dat") : null; }
        });
        final Field hf = fd.class.getDeclaredField("w"); hf.setAccessible(true); hf.set(world, handler);
        return world;
    }

    static int count(File d) { int n = 0; final File[] fs = d.listFiles(); if (fs != null) for (File c : fs) n += c.isDirectory() ? count(c) : 1; return n; }

    /** What a manager of the given dimension makes for chunks nobody has generated: {the chunks' bytes, whether it made the scratch world}. Cache folder returned in out[0]. */
    static Object[] run(sun.misc.Unsafe u, File base, String name, boolean nether, int mode, boolean details, int[][] cs) throws Exception {
        mod_DistantBeta.netherMode = mode; mod_DistantBeta.distantDetails = details;
        final File w = new File(base, "saves/" + name); w.mkdirs();
        final DBManager m = new DBManager(newWorld(u, w, nether));
        m.setWindow(-128, -128, 128, 128);
        final Method obtain = DBManager.class.getDeclaredMethod("obtain", int.class, int.class); obtain.setAccessible(true);
        final byte[][] out = new byte[cs.length][];
        for (int k = 0; k < cs.length; k++) { final DBChunk c = (DBChunk) obtain.invoke(m, cs[k][0], cs[k][1]); out[k] = c.toBytes(); if (c.src != 0) throw new IllegalStateException("not generated: " + c.src); }
        final Field stF = DBManager.class.getDeclaredField("store"); stF.setAccessible(true);
        ((DBStore) stF.get(m)).flush();
        final Field dwF = DBManager.class.getDeclaredField("dw"); dwF.setAccessible(true);
        return new Object[] {out, dwF.get(m) != null, new File(w, "DistantBetaCache" + (nether ? "/DIM-1" : ""))};
    }

    static boolean same(byte[][] a, byte[][] b) { for (int i = 0; i < a.length; i++) if (!Arrays.equals(a[i], b[i])) return false; return true; }
    static boolean hasDetailFolder(File cache, String mode) { return new File(cache, "details_" + mode).isDirectory() && count(new File(cache, "details_" + mode)) > 0; }

    public static void main(String[] a) throws Exception {
        final Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        final sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.textures = true; mod_DistantBeta.highDetailRender = true; mod_DistantBeta.liveUpdates = true;
        mod_DistantBeta.cache = true; mod_DistantBeta.radius = 500; mod_DistantBeta.maxLevel = 0; mod_DistantBeta.detailCurve = 1f;

        // ---- which modes change the real Nether's generation: only seeded and exact, with Distant Details on, in single player, in the Nether
        {   boolean ok = true; final String[] names = {"OFF", "Vanilla", "Seeded", "Exact"};
            for (int mode = 0; mode < 4; mode++) for (int dd = 0; dd < 2; dd++) for (int sp = 0; sp < 2; sp++) for (int ne = 0; ne < 2; ne++) {
                mod_DistantBeta.netherMode = mode; mod_DistantBeta.distantDetails = dd == 1;
                final boolean want = mode >= 2 && dd == 1 && sp == 1 && ne == 1;
                if (mod_DistantBeta.changesNetherGeneration(sp == 1, ne == 1) != want) { ok = false; System.out.println("   wrong for " + names[mode] + " details=" + (dd == 1) + " single=" + (sp == 1) + " nether=" + (ne == 1)); }
            }
            check(ok, "the real Nether's generation is only changed by Seeded and Exact (with Distant Details on, single player, in the Nether); OFF and Vanilla never"); }

        // ---- the wrapper in the game's chunk provider: with OFF or Vanilla chosen it seeds nothing (also when it was installed under Seeded / Exact earlier)
        {   final Constructor<DBNetherSeed> k = DBNetherSeed.class.getDeclaredConstructor(qn.class, fd.class, long.class); k.setAccessible(true);
            final qn g = (qn) u.allocateInstance(qn.class); final Rec rh = new Rec(), rw = new Rec();
            final Field hf = qn.class.getDeclaredField("h"); hf.setAccessible(true); hf.set(g, rh);
            final fd real = (fd) u.allocateInstance(fd.class); real.r = rw;
            final DBNetherSeed wrap = k.newInstance(g, real, 99L);
            final String[] names = {"OFF", "Vanilla", "Seeded", "Exact"}; final int[] seeds = new int[4], wseeds = new int[4];
            for (int mode = 0; mode < 4; mode++) {
                mod_DistantBeta.netherMode = mode; rh.calls = 0; rw.calls = 0;
                try { wrap.a(null, 3, 4); } catch (Throwable t) { }            // (the generator behind it is empty: after the seeding the call fails, which does not matter here)
                seeds[mode] = rh.calls; wseeds[mode] = rw.calls;
            }
            check(seeds[0] == 0 && wseeds[0] == 0 && seeds[1] == 0 && wseeds[1] == 0, "the installed wrapper leaves the random numbers alone under OFF and Vanilla (" + seeds[0] + "/" + wseeds[0] + ", " + seeds[1] + "/" + wseeds[1] + ")");
            check(seeds[2] >= 1 && wseeds[2] >= 1 && seeds[3] >= 1, "and seeds them under Seeded (" + seeds[2] + "/" + wseeds[2] + ") and Exact (" + seeds[3] + ")"); }

        // ---- what the Nether manager makes in every mode, for chunks the game has not generated (12 chunks)
        final int[][] cs = new int[12][2]; for (int i = 0; i < 12; i++) { cs[i][0] = 40 + (i % 4); cs[i][1] = 30 + i / 4; }
        final String[] mn = {"false", "vanilla", "seeded", "exact"};
        final Object[][] r = new Object[4][];
        for (int mode = 0; mode < 4; mode++) r[mode] = run(u, new File(a[0], "m" + mode), "Nether" + mode, true, mode, true, cs);
        final Object[] noDetails = run(u, new File(a[0], "nd"), "NetherPlain", true, 1, false, cs);       // Vanilla, but with Distant Details off globally: the plain generated terrain
        check(!(Boolean) r[0][1], "Nether, OFF: no scratch world was made (no populate at all)");
        check(same((byte[][]) r[0][0], (byte[][]) noDetails[0]) && !(Boolean) noDetails[1], "Nether, OFF with Distant Details on is the plain generated terrain: what Distant Details OFF makes");
        for (int mode = 1; mode < 4; mode++) check((Boolean) r[mode][1] && !same((byte[][]) r[mode][0], (byte[][]) r[0][0]), "Nether, " + mn[mode] + ": distant details are made (" + mn[mode] + " differs from OFF)");
        check(!hasDetailFolder((File) r[0][2], "false") && count(new File((File) r[0][2], "details_false")) == 0 && !new File((File) r[0][2], "details_false").exists(), "Nether, OFF: no details are cached");
        boolean own = true; for (int mode = 1; mode < 4; mode++) own &= hasDetailFolder((File) r[mode][2], mn[mode]);
        check(own, "Nether, Vanilla / Seeded / Exact: the details are cached, each in its own folder (details_vanilla, details_seeded, details_exact)");
        check(new File((File) r[0][2], "r.2.1.dbc").isFile() || count((File) r[0][2]) > 0, "Nether, OFF: the generated terrain is cached as before (" + count((File) r[0][2]) + " files)");

        // ---- the Overworld does not care about the Nether's setting
        final Object[] ov0 = run(u, new File(a[0], "o0"), "Over0", false, 0, true, cs), ov3 = run(u, new File(a[0], "o3"), "Over3", false, 3, true, cs);
        check((Boolean) ov0[1] && (Boolean) ov3[1] && same((byte[][]) ov0[0], (byte[][]) ov3[0]), "Overworld: distant details are made and the same whatever Nether Populate says");

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
