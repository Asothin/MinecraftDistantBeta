import java.io.*; import java.util.*;
/** How much does simplifying hidden blocks change the coarse (LOD) cells? Majority material of each s*s*s cell before and after the cache round trip. */
public class LodDiff {
    static short[] major(short[] d, int s) {
        int n = 16 / s, ny = 128 / s; short[] out = new short[n * n * ny];
        HashMap<Short,Integer> h = new HashMap<Short,Integer>();
        for (int gx = 0; gx < n; gx++) for (int gz = 0; gz < n; gz++) for (int gy = 0; gy < ny; gy++) {
            h.clear(); int sol = 0;
            for (int x = gx*s; x < gx*s+s; x++) for (int z = gz*s; z < gz*s+s; z++) for (int y = gy*s; y < gy*s+s; y++) {
                short m = d[(x*16+z)*128+y];
                if (m == 0 || (DBBlocks.mFlag[m] & DBBlocks.F_THIN) != 0) continue;
                sol++; Integer c = h.get(m); h.put(m, c == null ? 1 : c + 1);
            }
            short best = 0;
            if (sol * 2 >= s * s * s) { int bc = -1; for (Map.Entry<Short,Integer> e : h.entrySet()) if (e.getValue() > bc || (e.getValue() == bc && e.getKey() < best)) { bc = e.getValue(); best = e.getKey(); } }
            out[(gx*n+gz)*ny+gy] = best;
        }
        return out;
    }
    public static void main(String[] a) throws Exception {
        TreeMap<String,Integer> pairs = new TreeMap<String,Integer>();
        long[] cells = new long[5], chg = new long[5], expo = new long[5], chgExpo = new long[5];
        List<DBChunk> list = new ArrayList<DBChunk>();
        if (a.length > 0) for (File f : new File(a[0], "details").listFiles()) {
            DataInputStream in = new DataInputStream(new FileInputStream(f)); in.readInt(); byte[] b = new byte[(int) f.length() - 4]; in.readFully(b); in.close(); list.add(DBChunk.fromBytes(b)); }
        Random r = new Random(5); for (int t = 0; t < 40; t++) list.add(CompactTest.make(r, t, -t, false, false));
        int stone = -1;
        for (DBChunk c : list) {
            DBChunk d = DBChunk.fromBytes(c.toBytes());
            short[] m0 = new short[32768], m1 = new short[32768]; c.decode(m0); d.decode(m1);
            for (int k = 1; k <= 4; k++) {
                int s = 1 << k; short[] x0 = major(m0, s), x1 = major(m1, s);
                int n = 16 / s, ny = 128 / s;
                for (int gx = 0; gx < n; gx++) for (int gz = 0; gz < n; gz++) for (int gy = 0; gy < ny; gy++) {
                    int i = (gx * n + gz) * ny + gy;
                    if (x0[i] == 0 && x1[i] == 0) continue;
                    cells[k]++; boolean ch = x0[i] != x1[i]; if (ch) chg[k]++;
                    // exposed: an empty neighbour cell (only inside the chunk; the chunk edge counts as closed)
                    boolean open = false;
                    int[][] nb = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
                    for (int[] q : nb) {
                        int x = gx + q[0], z = gz + q[1], y = gy + q[2];
                        if (x < 0 || x >= n || z < 0 || z >= n) continue; if (y >= ny) { open = true; break; }
                        if (y < 0) continue;
                        if (x0[(x * n + z) * ny + y] == 0) { open = true; break; }
                    }
                    if (open) { expo[k]++; if (ch) { chgExpo[k]++; if (k == 2) { String key = DBBlocks.mTop[x0[i]] + "/" + DBBlocks.mSide[x0[i]] + " -> " + DBBlocks.mTop[x1[i]] + "/" + DBBlocks.mSide[x1[i]]; Integer q = pairs.get(key); pairs.put(key, q == null ? 1 : q + 1); } } }
                }
            }
        }
        for (int k = 1; k <= 4; k++) System.out.printf("cell size %2d: %d non-empty cells, majority changed in %d (%.2f%%); of the %d cells next to open air inside the chunk: %d changed (%.2f%%)%n", 1 << k, cells[k], chg[k], 100.0 * chg[k] / cells[k], expo[k], chgExpo[k], 100.0 * chgExpo[k] / Math.max(1, expo[k]));
        for (Map.Entry<String,Integer> e : pairs.entrySet()) System.out.println("  s=4 exposed change " + e.getKey() + ": " + e.getValue());
    }
}
