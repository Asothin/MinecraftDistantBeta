import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.zip.*;

/**
 * The cache upgrade of Block Rotation (build 91): a chunk from a cache without the blocks of Block Rotation is used as it is when it is loaded far out, and redone in the background
 * (nearest first, a few at a time) from the saved chunk; a chunk with none of those blocks only gets its flags. Chunks that can never be meshed 1:1 are left alone.
 * Run: UpgradeTest dir
 */
public class UpgradeTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static void tag(DataOutputStream o, int t, String n) throws IOException { o.writeByte(t); o.writeUTF(n); }

    /** A saved chunk (the older one-file-per-chunk format) with sand at y = 50, and a furnace (metadata 3) at (3, 51, 3) when furnace is set. */
    static byte[][] writeSaved(DBStore st, int cx, int cz, boolean furnace) throws IOException { return writeSaved(st, cx, cz, furnace, false); }

    /** ... with flowing water (id 8, level 3) at (5, 50, 5) and still lava of level 2 (id 11) at (6, 50, 5) when flowing is set. */
    static byte[][] writeSaved(DBStore st, int cx, int cz, boolean furnace, boolean flowing) throws IOException {
        final byte[] b = new byte[32768], m = new byte[16384];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 50; y++) b[(x * 16 + z) * 128 + y] = 1; b[(x * 16 + z) * 128 + 50] = 12; }
        if (furnace) { final int i = (3 * 16 + 3) * 128 + 51; b[i] = 61; m[i >> 1] = (byte) ((m[i >> 1] & 0x0F) | (3 << 4)); }
        if (flowing) {
            int i = (5 * 16 + 5) * 128 + 50; b[i] = 8; m[i >> 1] = (byte) ((i & 1) == 0 ? (m[i >> 1] & 0xF0) | 3 : (m[i >> 1] & 0x0F) | (3 << 4));
            i = (6 * 16 + 5) * 128 + 50; b[i] = 11; m[i >> 1] = (byte) ((i & 1) == 0 ? (m[i >> 1] & 0xF0) | 2 : (m[i >> 1] & 0x0F) | (2 << 4));
        }
        final File f = st.chunkFile(cx, cz); f.getParentFile().mkdirs();
        final DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(f)));
        tag(o, 10, ""); tag(o, 10, "Level");
        tag(o, 3, "xPos"); o.writeInt(cx); tag(o, 3, "zPos"); o.writeInt(cz);
        tag(o, 7, "Blocks"); o.writeInt(b.length); o.write(b);
        tag(o, 7, "Data"); o.writeInt(m.length); o.write(m);
        tag(o, 9, "Entities"); o.writeByte(10); o.writeInt(0);
        tag(o, 1, "TerrainPopulated"); o.writeByte(1);
        o.writeByte(0); o.writeByte(0); o.close();
        return new byte[][] {b, m};
    }

    /** What an older build cached for the chunk: its columns, no extras at all. */
    static DBChunk oldCache(byte[] b, byte[] m) {
        final short[] mats = new short[32768];
        DBBlocks.cook(b, m, mats, new int[4096]);
        final DBChunk ch = new DBChunk(); ch.setFromDense(mats); ch.src = 1;
        Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
        return ch;
    }

    static Long key(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }

    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.highDetailRadius = 64; mod_DistantBeta.textures = true; mod_DistantBeta.highDetailRender = false;
        mod_DistantBeta.blockRotation = true; mod_DistantBeta.liveUpdates = true; mod_DistantBeta.distantDetails = false;
        mod_DistantBeta.radius = 500; mod_DistantBeta.maxLevel = 0; mod_DistantBeta.detailCurve = 1f;

        final File w = new File(a[0], "saves/UpgradeWorld"); w.mkdirs();
        final DBStore st = new DBStore(w);
        final DBManager m = new DBManager(world);
        final Field stF = DBManager.class.getDeclaredField("store"); stF.setAccessible(true); stF.set(m, st);
        final Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        final Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        m.setWindow(-128, -128, 128, 128);
        final Method obtain = DBManager.class.getDeclaredMethod("obtain", int.class, int.class); obtain.setAccessible(true);
        final Method upg = DBManager.class.getDeclaredMethod("upgradeEx", int[].class); upg.setAccessible(true);
        final Field lastUpg = DBManager.class.getDeclaredField("lastUpg"); lastUpg.setAccessible(true);
        final int[] win = {-128, -128, 128, 128};

        // eight chunks beyond the zone (e = 136 .. 232 blocks past the game's area; the zone and its margin end at 112), cz = 0: even ones have a furnace, the odd ones none
        final int C0 = 16, N = 8;
        final DBChunk[] loaded = new DBChunk[N];
        for (int k = 0; k < N; k++) {
            final int cx = C0 + k;
            final byte[][] bm = writeSaved(st, cx, 0, k % 2 == 0);
            st.put(cx, 0, oldCache(bm[0], bm[1]).toBytes());
        }
        st.flush();
        for (int k = 0; k < N; k++) {
            loaded[k] = (DBChunk) obtain.invoke(m, C0 + k, 0);
            map.put(key(C0 + k, 0), loaded[k]);
        }
        boolean asIs = true;
        for (int k = 0; k < N; k++) asIs &= loaded[k].src == 1 && loaded[k].ex.length == 0 && !loaded[k].exRot;
        check(asIs, "loaded far out from an old cache: used as it is (no blocks of Block Rotation yet, not read again from the world)");

        // the first call upgrades the six nearest, the next (400 ms later) the rest
        lastUpg.setLong(m, 0L);
        upg.invoke(m, (Object) win);
        boolean six = true, rest = true;
        for (int k = 0; k < N; k++) {
            final DBChunk c = map.get(key(C0 + k, 0));
            final boolean done = c.hasEx(false, true, false);
            if (k < 6) six &= done; else rest &= !done;
        }
        check(six, "upgradeEx: the six nearest chunks carry the blocks of Block Rotation");
        check(rest, "the farther two wait for the next round");
        Thread.sleep(450);
        upg.invoke(m, (Object) win);
        boolean all = true; for (int k = 0; k < N; k++) all &= map.get(key(C0 + k, 0)).hasEx(false, true, false);
        check(all, "the next round does the rest");
        for (int k = 0; k < N; k++) {
            final DBChunk c = map.get(key(C0 + k, 0));
            if (k % 2 == 0) check(c != loaded[k] && c.ex.length == 1 && ((c.ex[0] >> 19) & 255) == 61 && ((c.ex[0] >> 15) & 15) == 3 && (c.ex[0] & 15) == 3 && ((c.ex[0] >> 4) & 15) == 3 && ((c.ex[0] >> 8) & 127) == 51,
                "chunk " + (C0 + k) + " (a furnace): redone, its extras hold the furnace with its metadata");
            else check(c == loaded[k] && c.exOk && c.exRot && c.ex.length == 0, "chunk " + (C0 + k) + " (nothing to show): the same object with its flags set (its tiles are not drawn again for nothing)");
        }
        // the cache has it now too (a restart does not redo it)
        { st.flush();
          final DBStore st2 = new DBStore(w);
          final DBChunk d = DBChunk.fromBytes(st2.get(C0, 0)), e = DBChunk.fromBytes(st2.get(C0 + 1, 0));
          check(d != null && d.exOk && d.exRot && d.ex.length == 1, "the cache entry of a redone chunk carries the furnace and the flag");
          check(e != null && e.exOk && e.exRot && e.ex.length == 0, "the cache entry of a chunk that only got its flags has them too (a restart does not read it from the world again)"); }
        // nothing left to do: another round changes nothing
        { final DBChunk[] now = new DBChunk[N]; for (int k = 0; k < N; k++) now[k] = map.get(key(C0 + k, 0));
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          boolean same = true; for (int k = 0; k < N; k++) same &= map.get(key(C0 + k, 0)) == now[k];
          check(same, "a further round changes nothing"); }

        // chunks beyond what can be meshed 1:1 (maxLevel 4: the cells grow after the zone) are left alone
        mod_DistantBeta.maxLevel = 4;
        { final int far = 40;
          final byte[][] bm = writeSaved(st, far, 0, true); st.put(far, 0, oldCache(bm[0], bm[1]).toBytes()); st.flush();
          final DBChunk c = (DBChunk) obtain.invoke(m, far, 0); map.put(key(far, 0), c);
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          check(map.get(key(far, 0)) == c && !c.exRot && c.ex.length == 0, "maxLevel 4: a far chunk (big cells) is not redone"); }
        // a chunk made now (no cache) far out collects the blocks at once where it can be meshed 1:1
        mod_DistantBeta.maxLevel = 0;
        { final int cx = 30;
          writeSaved(st, cx, 0, true);
          final DBChunk c = (DBChunk) obtain.invoke(m, cx, 0);
          check(c.exOk && c.exRot && c.ex.length == 1, "a chunk read from the world far out (no cache): collected at once (" + c.ex.length + " block)"); }
        // Block Rotation off: nothing is redone, nothing collected
        mod_DistantBeta.blockRotation = false;
        { final int cx = 31;
          final byte[][] bm = writeSaved(st, cx, 0, true); st.put(cx, 0, oldCache(bm[0], bm[1]).toBytes()); st.flush();
          final DBChunk c = (DBChunk) obtain.invoke(m, cx, 0); map.put(key(cx, 0), c);
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          check(map.get(key(cx, 0)) == c && !c.exRot && c.ex.length == 0, "Block Rotation OFF: the chunk stays as it was cached"); }
        mod_DistantBeta.blockRotation = true;

        // in the zone (within 112 blocks of the game's area) a cached chunk without the blocks is redone when it is loaded
        { final int cx = 12;                                                              // e = 72
          final byte[][] bm = writeSaved(st, cx, 0, true); st.put(cx, 0, oldCache(bm[0], bm[1]).toBytes()); st.flush();
          final DBChunk c = (DBChunk) obtain.invoke(m, cx, 0);
          check(c.exOk && c.exRot && c.ex.length == 1, "in the zone: redone at once when loaded (not drawn plain first)"); }

        // ---- Flowing Liquids: the levels of the water and lava of the chunks in the high detail zone (e <= 112) are collected when they are loaded, and added to cached chunks in the background
        mod_DistantBeta.blockRotation = false; mod_DistantBeta.flowingLiquids = true;
        { final int cx = 12;                                                              // e = 72: in the zone
          final byte[][] bm = writeSaved(st, cx, 0, false, true); st.put(cx, 0, oldCache(bm[0], bm[1]).toBytes()); st.flush();
          final DBChunk c = (DBChunk) obtain.invoke(m, cx, 0);
          boolean w3 = false, l2 = false; for (int v : c.ex) { final int id = (v >> 19) & 255, md = (v >> 15) & 15; if (id == 8 && md == 3 && (v & 15) == 5 && ((v >> 4) & 15) == 5 && ((v >> 8) & 127) == 50) w3 = true; if (id == 11 && md == 2 && (v & 15) == 6) l2 = true; }
          check(c.exOk && c.exFlow && c.ex.length == 2 && w3 && l2, "in the zone: a cached chunk without the levels is redone when it is loaded (water 3, lava 2: " + c.ex.length + " entries)");
          final DBChunk back = DBChunk.fromBytes(st.get(cx, 0));
          check(back != null && back.exFlow && back.ex.length == 2, "... and the cache has it now");
        }
        { final int cx = 13;                                                              // in the zone: an old chunk that is already there (it was loaded before the setting was ON) is redone in the background
          final byte[][] bm = writeSaved(st, cx, 0, false, true); final DBChunk old = oldCache(bm[0], bm[1]); st.put(cx, 0, old.toBytes()); st.flush();
          map.put(key(cx, 0), old);
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          final DBChunk c = map.get(key(cx, 0));
          check(c != old && c.exFlow && c.ex.length == 2, "upgradeEx: a chunk of the zone that lacks the levels is redone (" + c.ex.length + " entries)");
        }
        { final int cx = 14;                                                              // nothing to show: only the flags
          final byte[][] bm = writeSaved(st, cx, 0, false, false); final DBChunk old = oldCache(bm[0], bm[1]); st.put(cx, 0, old.toBytes()); st.flush();
          map.put(key(cx, 0), old);
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          final DBChunk c = map.get(key(cx, 0));
          check(c == old && c.exOk && c.exFlow && c.ex.length == 0, "upgradeEx: a chunk of the zone with no flowing liquid keeps its data and only gets the flag");
        }
        { final int cx = 40;                                                              // far outside: no levels wanted
          final byte[][] bm = writeSaved(st, cx, 0, false, true); final DBChunk old = oldCache(bm[0], bm[1]); st.put(cx, 0, old.toBytes()); st.flush();
          map.put(key(cx, 0), old);
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          check(map.get(key(cx, 0)) == old && !old.exFlow && old.ex.length == 0, "far outside the zone: the chunk is left alone (no levels needed there)");
          final DBChunk c = (DBChunk) obtain.invoke(m, 41, 0);
          check(!c.exFlow || c.ex.length == 0, "... and a chunk made there does not collect them");
        }
        mod_DistantBeta.flowingLiquids = false;
        { final int cx = 11;                                                              // the setting is OFF: a cached chunk is used as it is
          final byte[][] bm = writeSaved(st, cx, 0, false, true); final DBChunk old = oldCache(bm[0], bm[1]); st.put(cx, 0, old.toBytes()); st.flush();
          map.put(key(cx, 0), old);
          lastUpg.setLong(m, 0L); upg.invoke(m, (Object) win);
          check(map.get(key(cx, 0)) == old && !old.exFlow, "Flowing Liquids OFF: nothing is redone");
          final DBChunk c = (DBChunk) obtain.invoke(m, 10, 0);
          check(!c.exFlow && c.ex.length == 0, "... and a chunk made now collects nothing");
        }
        mod_DistantBeta.flowingLiquids = true;

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
