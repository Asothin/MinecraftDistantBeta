import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.zip.*;

/**
 * The mod does not change the world's own files: a world folder is filled with everything a world has (level.dat, players, data, a region file and old one-file chunks for the
 * Overworld and for DIM-1, and folders in DIM-1 that are named like the cache's), the mod reads and caches chunks from it in both dimensions (saved chunks, the populate of
 * chunks the game has not generated, the cache upgrade, the flush), and a fingerprint of every file and folder of the world (name, size, date, CRC), DistantBetaCache left out, must
 * be the same afterwards. Everything the mod writes must be inside DistantBetaCache.
 */
public class WorldSafetyTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }
    static void tag(DataOutputStream o, int t, String n) throws IOException { o.writeByte(t); o.writeUTF(n); }

    static final long OLD = 1000000000000L;

    /** A chunk's NBT: stone up to y 49, sand at 50, a furnace at (3, 51, 3). */
    static byte[] nbt(int cx, int cz) throws IOException {
        final byte[] b = new byte[32768], m = new byte[16384];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) b[(x * 16 + z) * 128 + y] = 1; b[(x * 16 + z) * 128 + 50] = 12; }
        final int i = (3 * 16 + 3) * 128 + 51; b[i] = 61; m[i >> 1] = (byte) ((m[i >> 1] & 0x0F) | (3 << 4));
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        final DataOutputStream o = new DataOutputStream(bo);
        tag(o, 10, ""); tag(o, 10, "Level");
        tag(o, 3, "xPos"); o.writeInt(cx); tag(o, 3, "zPos"); o.writeInt(cz);
        tag(o, 7, "Blocks"); o.writeInt(b.length); o.write(b);
        tag(o, 7, "Data"); o.writeInt(m.length); o.write(m);
        tag(o, 9, "Entities"); o.writeByte(10); o.writeInt(0);
        tag(o, 1, "TerrainPopulated"); o.writeByte(1);
        o.writeByte(0); o.writeByte(0); o.close();
        return bo.toByteArray();
    }

    static void legacy(File dimDir, int cx, int cz) throws IOException {
        final File f = DBRegion.legacyFile(dimDir, cx, cz); f.getParentFile().mkdirs();
        final DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(f)));
        o.write(nbt(cx, cz)); o.close();
    }

    static void region(File dimDir, int cx, int cz) throws IOException {
        final File f = DBRegion.regionFile(dimDir, cx, cz); f.getParentFile().mkdirs();
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        final DeflaterOutputStream d = new DeflaterOutputStream(bo); d.write(nbt(cx, cz)); d.close();
        final byte[] comp = bo.toByteArray();
        final int len = comp.length + 1, sectors = (len + 4 + 4095) / 4096;
        final byte[] file = new byte[8192 + sectors * 4096];
        final int idx = (cx & 31) + (cz & 31) * 32, off = (2 << 8) | sectors;
        for (int k = 0; k < 4; k++) { file[idx * 4 + k] = (byte) (off >>> (24 - 8 * k)); file[4096 + idx * 4 + k] = (byte) (1234567 >>> (24 - 8 * k)); }
        for (int k = 0; k < 4; k++) file[8192 + k] = (byte) (len >>> (24 - 8 * k));
        file[8196] = 2;
        System.arraycopy(comp, 0, file, 8197, comp.length);
        final FileOutputStream o = new FileOutputStream(f); o.write(file); o.close();
    }

    static void junk(File f, int n, int seed) throws IOException {
        f.getParentFile().mkdirs();
        final byte[] b = new byte[n]; new Random(seed).nextBytes(b);
        final FileOutputStream o = new FileOutputStream(f); o.write(b); o.close();
    }

    static void setOld(File f, File skip) {
        if (f.equals(skip)) return;
        final File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) setOld(c, skip);
        f.setLastModified(OLD);
    }

    /** Every file and folder below root except the skipped one: name, size, date, CRC. */
    static TreeMap<String, String> print(File root, File skip) throws IOException {
        final TreeMap<String, String> m = new TreeMap<String, String>();
        walk(root, root, skip, m);
        return m;
    }
    static void walk(File root, File f, File skip, TreeMap<String, String> m) throws IOException {
        if (f.equals(skip)) return;
        final String rel = root.toURI().relativize(f.toURI()).getPath();
        if (f.isDirectory()) {
            m.put(rel, "dir " + f.lastModified());
            final File[] fs = f.listFiles();
            if (fs != null) for (File c : fs) walk(root, c, skip, m);
        } else {
            final CRC32 crc = new CRC32();
            final byte[] all = java.nio.file.Files.readAllBytes(f.toPath());
            crc.update(all, 0, all.length);
            m.put(rel, "file " + f.length() + " " + f.lastModified() + " " + Long.toHexString(crc.getValue()));
        }
    }

    static int count(File d) { int n = 0; final File[] fs = d.listFiles(); if (fs != null) for (File c : fs) n += c.isDirectory() ? count(c) : 1; return n; }

    public static void main(String[] a) throws Exception {
        final Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        final sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.textures = true; mod_DistantBeta.highDetailRender = true;
        mod_DistantBeta.blockRotation = true; mod_DistantBeta.flowingLiquids = true; mod_DistantBeta.liveUpdates = true; mod_DistantBeta.distantDetails = true;
        mod_DistantBeta.cache = true; mod_DistantBeta.radius = 500; mod_DistantBeta.maxLevel = 0; mod_DistantBeta.detailCurve = 1f; mod_DistantBeta.netherMode = mod_DistantBeta.NP_EXACT;

        // ---- a world folder with everything a world has
        final File saves = new File(a[0], "saves"), w = new File(saves, "SafetyWorld"), cache = new File(w, "DistantBetaCache"), nether = new File(w, "DIM-1");
        junk(new File(w, "level.dat"), 700, 1); junk(new File(w, "session.lock"), 8, 2); junk(new File(w, "level.dat_old"), 650, 3);
        junk(new File(w, "data/idcounts.dat"), 40, 4); junk(new File(w, "data/map_0.dat"), 300, 5); junk(new File(w, "players/Player.dat"), 500, 6);
        region(w, 3, 3); region(w, 33, 4); legacy(w, 40, 0); legacy(w, 41, 0);
        region(nether, 3, 3); legacy(nether, 20, 0);
        // folders of the real Nether that are named like the cache's: they are not the mod's to touch
        junk(new File(nether, "details/decoy.dbd"), 100, 7); junk(new File(nether, "details2/decoy.dbd"), 100, 8); junk(new File(nether, "details_exact/decoy.dbd"), 100, 9);
        // what the cache of an older build has in the Nether: the mod removes it (inside the cache only)
        junk(new File(cache, "DIM-1/details/old.dbd"), 100, 10); junk(new File(cache, "DIM-1/details2/old.dbd"), 100, 11);
        setOld(w, cache);
        final TreeMap<String, String> before = print(w, cache);
        check(before.size() > 20, "the world folder has " + before.size() + " files and folders to watch");

        // ---- a fingerprint that can tell: the same print after a change must differ
        { junk(new File(w, "players/Extra.dat"), 10, 12); check(!print(w, cache).equals(before), "(control) a new file in the world is seen"); new File(w, "players/Extra.dat").delete(); setOld(w, cache);
          check(print(w, cache).equals(before), "(control) and the print is the same again when it is gone"); }

        for (int pass = 0; pass < 2; pass++) {
            final boolean ne = pass == 1;
            final fd world = (fd) u.allocateInstance(fd.class);
            final Object info = u.allocateInstance(ei.class);
            final Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
            final Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
            if (ne) { final Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd()); }
            // the game's save handler: the mod asks it for a file to find the folder of the world (a(String) only makes a File)
            final Object handler = Proxy.newProxyInstance(wt.class.getClassLoader(), new Class<?>[] {wt.class}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] args) { return m.getReturnType() == File.class ? new File(w, "data/" + args[0] + ".dat") : null; }
            });
            final Field hf = fd.class.getDeclaredField("w"); hf.setAccessible(true); hf.set(world, handler);

            final DBManager m = new DBManager(world);
            final Field stF = DBManager.class.getDeclaredField("store"); stF.setAccessible(true);
            final DBStore st = (DBStore) stF.get(m);
            check(st != null && st.enabled && st.dir.equals(ne ? new File(cache, "DIM-1") : cache) && (ne ? st.worldDir.equals(nether) : st.worldDir.equals(w)), (ne ? "Nether" : "Overworld") + ": the manager's cache is " + st.dir.getPath().replace(a[0], "") + ", the world's own folder is read only");
            final Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
            m.setWindow(-128, -128, 128, 128);
            final Method obtain = DBManager.class.getDeclaredMethod("obtain", int.class, int.class); obtain.setAccessible(true);
            final Method upg = DBManager.class.getDeclaredMethod("upgradeEx", int[].class); upg.setAccessible(true);
            final Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);

            // saved chunks (region file / one file per chunk), chunks the game has not generated (populate in the scratch world, then the generator), twice (the second time from the cache)
            final int[][] cs = ne ? new int[][] {{3, 3}, {20, 0}, {60, 60}, {61, 60}, {-70, 5}} : new int[][] {{3, 3}, {33, 4}, {40, 0}, {41, 0}, {60, 60}, {-70, 5}};
            final DBChunk[] got = new DBChunk[cs.length];
            for (int round = 0; round < 2; round++) for (int k = 0; k < cs.length; k++) { got[k] = (DBChunk) obtain.invoke(m, cs[k][0], cs[k][1]); map.put(Long.valueOf(((long) cs[k][0] << 32) ^ ((long) cs[k][1] & 0xFFFFFFFFL)), got[k]); }
            boolean saved = true;
            for (int k = 0; k < cs.length; k++) { final boolean has = (cs[k][1] == 0 && (cs[k][0] == 40 || cs[k][0] == 41 || cs[k][0] == 20)) || (cs[k][0] == 3 && cs[k][1] == 3) || (cs[k][0] == 33 && cs[k][1] == 4); saved &= got[k] != null && (got[k].src == 1) == has; }
            check(saved, (ne ? "Nether" : "Overworld") + ": the saved chunks were read (real data), the others made by the generator");
            upg.invoke(m, (Object) new int[] {-128, -128, 128, 128});
            st.flush();
            check(count(cache) > 0 && (ne ? new File(cache, "DIM-1").isDirectory() : new File(cache, "r.0.0.dbc").isFile()), (ne ? "Nether" : "Overworld") + ": the cache has its files now (" + count(cache) + " in DistantBetaCache)");
        }
        check(!new File(cache, "DIM-1/details/old.dbd").exists() && !new File(cache, "DIM-1/details2/old.dbd").exists(), "the old details folders of the Nether's cache are removed, inside the cache");
        final TreeMap<String, String> after = print(w, cache);
        final boolean same = after.equals(before);
        if (!same) { for (String k : after.keySet()) if (!after.get(k).equals(before.get(k))) System.out.println("   changed or new: " + k + " = " + after.get(k) + " (was " + before.get(k) + ")"); for (String k : before.keySet()) if (!after.containsKey(k)) System.out.println("   gone: " + k); }
        check(same, "nothing in the world folder changed: " + after.size() + " files and folders, same names, sizes, dates and contents (DistantBetaCache left out)");
        check(new File(w, "DIM-1/details/decoy.dbd").isFile() && new File(w, "DIM-1/details2/decoy.dbd").isFile(), "the real Nether's folders named like the cache's are still there");
        // the config of the mod is not in the world either
        check(!new File(w, "config").exists() && !new File(w, "DistantBeta.properties").exists(), "no settings or logs in the world folder");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
