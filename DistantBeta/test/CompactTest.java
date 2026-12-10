import java.io.*;
import java.util.*;

/**
 * The compact cache entry: round trip, pruning (checked against an independent brute force definition of "hidden"), old entries still
 * readable, and the size against the old format on a synthetic chunk with caves, ore pockets, gravel and dirt pockets, water and lava.
 * Args: [dir with a details folder of real generated chunks, optional]
 */
public class CompactTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    static byte[] terrain(Random r, int cx, int cz) {
        byte[] b = new byte[32768];
        double[] h = new double[256];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            double wx = cx * 16 + x, wz = cz * 16 + z;
            h[x * 16 + z] = 68 + 10 * Math.sin(wx / 23.0) + 8 * Math.cos(wz / 17.0) + 4 * Math.sin((wx + wz) / 7.0);
        }
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int top = (int) h[x * 16 + z], col = (x * 16 + z) * 128;
            for (int y = 0; y <= top; y++) b[col + y] = (byte) (y == top ? (top < 64 ? 12 : 2) : y > top - 4 ? 3 : 1);
            for (int y = top + 1; y <= 63; y++) b[col + y] = 9;
            for (int y = 0; y < 1 + r.nextInt(4); y++) b[col + y] = 7;
        }
        int[] ores = {16, 15, 14, 56, 73, 21, 13, 3, 13};
        for (int v = 0; v < 90; v++) {                                // ore / gravel / dirt pockets
            int id = ores[r.nextInt(ores.length)], px = r.nextInt(16), pz = r.nextInt(16), py = 5 + r.nextInt(60), n = 3 + r.nextInt(id == 13 || id == 3 ? 40 : 8);
            for (int k = 0; k < n; k++) {
                int x = Math.max(0, Math.min(15, px + r.nextInt(3) - 1)), z = Math.max(0, Math.min(15, pz + r.nextInt(3) - 1)), y = Math.max(1, Math.min(120, py + r.nextInt(3) - 1));
                if (b[(x * 16 + z) * 128 + y] == 1) b[(x * 16 + z) * 128 + y] = (byte) id;
            }
        }
        for (int v = 0; v < 4; v++) {                                 // caves: worms of air, lava below y 11
            double px = r.nextInt(16), py = 15 + r.nextInt(40), pz = r.nextInt(16), dx = r.nextGaussian(), dz = r.nextGaussian();
            for (int k = 0; k < 40; k++) {
                px += dx * 0.7; pz += dz * 0.7; py += r.nextGaussian() * 0.8; dx += r.nextGaussian() * 0.3; dz += r.nextGaussian() * 0.3;
                for (int x = (int) px - 2; x <= (int) px + 2; x++) for (int z = (int) pz - 2; z <= (int) pz + 2; z++) for (int y = (int) py - 2; y <= (int) py + 2; y++) {
                    if (x < 0 || x > 15 || z < 0 || z > 15 || y < 1 || y > 100) continue;
                    if ((x - px) * (x - px) + (z - pz) * (z - pz) + (y - py) * (y - py) > 6) continue;
                    int i = (x * 16 + z) * 128 + y;
                    if (b[i] != 7 && b[i] != 9 && b[i] != 12) b[i] = (byte) (y < 11 ? 11 : 0);
                }
            }
        }
        return b;
    }

    static DBChunk make(Random r, int cx, int cz, boolean lit, boolean ex) {
        byte[] blocks = terrain(r, cx, cz);
        short[] mc = new short[32768];
        DBBlocks.cook(blocks, null, mc, new int[512]);
        DBChunk c = new DBChunk();
        c.src = 1; c.crc = r.nextInt();
        c.setFromDense(mc);
        for (int i = 0; i < 256; i++) { c.gt[i] = r.nextInt(0xFFFFFF); c.lf[i] = r.nextInt(0xFFFFFF); c.wt[i] = r.nextInt(4) == 0 ? r.nextInt(0xFFFFFF) : 0; }
        c.bl[5] = 7;
        if (lit) { byte[] sk = new byte[16384], bk = new byte[16384]; for (int i = 0; i < 16384; i++) { sk[i] = (byte) (i % 60 < 30 ? 0xFF : 0x11); bk[i] = (byte) (r.nextInt(50) == 0 ? 0x34 : 0); } c.setLight(sk, bk); }
        if (ex) { c.exOk = true; c.ex = new int[] {3 | 5 << 4 | 60 << 8 | 2 << 15 | 53 << 19, 1 | 1 << 4 | 20 << 8 | 50 << 19}; c.pn = new int[] {7 | 7 << 4 | 70 << 8 | 1 << 15}; }
        return c;
    }

    /** Independent definition: a cell may differ after the round trip only if it is opaque, deeper than PRUNE_DEPTH below the column top, inside the chunk edge and walled in on all 6 sides. */
    static boolean hidden(short[] d, DBChunk c, int x, int z, int y, boolean[] exCell) {
        if (x < 1 || x > 14 || z < 1 || z > 14) return false;
        if (y > c.ht[x * 16 + z] - DBChunk.PRUNE_DEPTH || y >= DBChunk.PRUNE_Y) return false;
        int[][] nb = {{x, z, y}, {x + 1, z, y}, {x - 1, z, y}, {x, z + 1, y}, {x, z - 1, y}, {x, z, y + 1}, {x, z, y - 1}};
        for (int[] n : nb) {
            if (n[2] < 0) continue;                                   // the floor of the world counts as solid
            int m = d[(n[0] * 16 + n[1]) * 128 + n[2]];
            if (exCell[(n[0] * 16 + n[1]) * 128 + n[2]]) return false;
            if (m == 0) return false;
            int f = DBBlocks.mFlag[m];
            if ((f & (DBBlocks.F_LIQ | DBBlocks.F_THIN | DBBlocks.F_HALF | DBBlocks.F_SSOL | DBBlocks.F_REPL)) != 0) return false;
            if (DBTextures.cut(DBBlocks.mTop[m])) return false;
        }
        return true;
    }

    /** Number of cells that differ between c and its round trip d although they are not hidden. */
    static int visibleChanges(DBChunk c, DBChunk d) {
        short[] m0 = new short[32768], m1 = new short[32768];
        c.decode(m0); d.decode(m1);
        boolean[] exCell = new boolean[32768];
        if (c.exOk) for (int e : c.ex) exCell[((e & 15) * 16 + ((e >> 4) & 15)) * 128 + ((e >> 8) & 127)] = true;
        int bad = 0;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 128; y++) {
            int i = (x * 16 + z) * 128 + y;
            if (m0[i] != m1[i] && !hidden(m0, c, x, z, y, exCell)) bad++;
        }
        return bad;
    }

    public static void main(String[] a) throws Exception {
        Random r = new Random(7);
        long oldSum = 0, newSum = 0, derivedOnly = 0, n = 0, diffCells = 0, hiddenCells = 0, runsBefore = 0, runsAfter = 0;
        for (int t = 0; t < 40; t++) {
            DBChunk c = make(r, t, -t, t % 2 == 0, t % 3 == 0);
            byte[] ob = OldFormat.write(c), nb = c.toBytes();
            // old entries read exactly as before
            DBChunk o = DBChunk.fromBytes(ob);
            check(o != null && !o.derive, "old entry reads");
            check(Arrays.equals(o.gt, c.gt) && Arrays.equals(o.lf, c.lf) && Arrays.equals(o.wt, c.wt) && Arrays.equals(o.ht, c.ht) && Arrays.equals(o.rs, c.rs), "old entry fields");
            check(DBChunk.compact(nb) && !DBChunk.compact(ob), "format marker");
            DBChunk d = DBChunk.fromBytes(nb);
            check(d != null && d.derive, "compact entry reads");
            check(d.src == c.src && d.crc == c.crc, "src/crc");
            check(Arrays.equals(d.ht, c.ht), "heights rebuilt from the runs");
            check(Arrays.equals(d.bl, c.bl), "block light above the surface");
            check(d.lit == c.lit && (!c.lit || (Arrays.equals(d.ls, c.ls) && Arrays.equals(Arrays.copyOf(d.lv, c.ls[256]), Arrays.copyOf(c.lv, c.ls[256])) && Arrays.equals(Arrays.copyOf(d.ll, c.ls[256]), Arrays.copyOf(c.ll, c.ls[256])))), "light runs");
            check(d.exOk == c.exOk && Arrays.equals(d.ex, c.ex) && Arrays.equals(d.pn, c.pn), "shapes and paintings");
            short[] m0 = new short[32768], m1 = new short[32768];
            c.decode(m0); d.decode(m1);
            boolean[] exCell = new boolean[32768];
            if (c.exOk) for (int e : c.ex) exCell[((e & 15) * 16 + ((e >> 4) & 15)) * 128 + ((e >> 8) & 127)] = true;
            int diff = 0, hid = 0, bad = 0;
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 128; y++) {
                int i = (x * 16 + z) * 128 + y;
                boolean h = hidden(m0, c, x, z, y, exCell);
                if (h) hid++;
                if (m0[i] != m1[i]) { diff++; if (!h) bad++; }
            }
            check(bad == 0, "chunk " + t + ": " + bad + " visible cells changed");
            diffCells += diff; hiddenCells += hid;
            runsBefore += c.rs[256]; runsAfter += d.rs[256];
            oldSum += ob.length; newSum += nb.length; n++;
        }
        System.out.printf("synthetic chunks (caves, ore, gravel/dirt pockets, lit and not): %d B -> %d B per chunk (%.1f%% smaller); runs %d -> %d per chunk; cells simplified %d of %d hidden per chunk%n",
            oldSum / n, newSum / n, 100.0 * (oldSum - newSum) / oldSum, runsBefore / n, runsAfter / n, diffCells / n, hiddenCells / n);

        // chunks that came from the real terrain generator (no ore or caves there), when a cache is given
        if (a.length > 0) {
            File[] fs = new File(a[0], "details").listFiles();
            long o2 = 0, n2 = 0, cnt = 0, ob = 0;
            for (File f : fs) {
                DataInputStream in = new DataInputStream(new FileInputStream(f)); in.readInt(); byte[] b = new byte[(int) f.length() - 4]; in.readFully(b); in.close();
                DBChunk c = DBChunk.fromBytes(b);
                byte[] nb = c.toBytes();
                o2 += b.length; n2 += nb.length; cnt++;
                DBChunk d = DBChunk.fromBytes(nb);
                check(d != null && Arrays.equals(d.ht, c.ht) && d.exOk == c.exOk && Arrays.equals(d.ex, c.ex) && Arrays.equals(d.pn, c.pn) && d.lit == c.lit, "generated chunk " + f.getName() + " fields");
                check(visibleChanges(c, d) == 0, "generated chunk " + f.getName() + ": visible cells changed");
            }
            System.out.printf("generated chunks of the test cache: %d B -> %d B per chunk (%.1f%% smaller)%n", o2 / cnt, n2 / cnt, 100.0 * (o2 - n2) / o2);
        }

        // ---- the packed details store
        File root = new File(System.getProperty("java.io.tmpdir"), "ctest" + System.nanoTime());
        File dd = new File(root, "details");
        dd.mkdirs();
        DBChunk sample = make(r, 0, 0, false, false);
        byte[] oldBlob = OldFormat.write(sample), newBlob = sample.toBytes();
        for (int cx = 0; cx < 20; cx++) for (int cz = 0; cz < 20; cz++) {                  // old layout: one file per chunk, spanning 4 regions
            DataOutputStream o = new DataOutputStream(new FileOutputStream(new File(dd, "d." + cx + "." + cz + ".dbd")));
            o.writeInt(0x44424431); o.write(oldBlob); o.close();
        }
        DBStore st = new DBStore(null, root);
        check(Arrays.equals(st.getDetail(3, 4), oldBlob), "old per-chunk file read through the region");
        check(!new File(dd, "d.3.4.dbd").exists() && !new File(dd, "d.15.15.dbd").exists() && new File(dd, "d.16.16.dbd").exists(), "only the region that was read is converted, its files are deleted");
        check(new File(dd, "r.0.0.dbd").isFile(), "region file written at once");
        check(Arrays.equals(st.getDetail(16, 16), oldBlob) && !new File(dd, "d.16.16.dbd").exists(), "second region");
        st.putDetail(5, 5, newBlob);
        st.dropDetail(6, 6);
        st.dropDetail(1000, 1000);
        check(!new File(dd, "r.62.62.dbd").exists(), "dropping from a region that does not exist reads nothing");
        for (int rg = 2; rg < 30; rg++) { st.putDetail(rg * 16, 0, newBlob); st.getDetail(rg * 16 + 1, 1); }    // more regions than are kept in memory
        st.flush();
        DBStore st2 = new DBStore(null, root);
        check(Arrays.equals(st2.getDetail(5, 5), newBlob), "put and flushed");
        check(st2.getDetail(6, 6) == null && st2.getDetail(4, 4) != null, "dropped one, kept the rest");
        check(Arrays.equals(st2.getDetail(29 * 16, 0), newBlob) && Arrays.equals(st2.getDetail(2 * 16, 0), newBlob), "evicted regions were written");
        int left = 0; for (String s : dd.list()) if (s.startsWith("d.")) left++;
        for (int cx = 16; cx < 20; cx++) for (int cz = 16; cz < 20; cz++) st2.dropDetail(cx, cz);
        System.out.println("old files left after reading 2 of 4 regions: " + left + ", region files: " + new File(dd.getPath()).list().length);
        for (int cx = 0; cx < 16; cx++) for (int cz = 0; cz < 16; cz++) st2.dropDetail(cx, cz);
        st2.flush();
        check(!new File(dd, "r.0.0.dbd").exists() || st2.getDetail(5, 5) != null, "region file removed when it empties");
        check(DBChunk.fromBytes(newBlob) != null && DBChunk.fromBytes(oldBlob) != null, "blobs still read");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
