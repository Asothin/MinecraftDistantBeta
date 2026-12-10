import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Nether: the light of generated chunks crosses the chunk borders (DBLight, DBManager.bleed). Built from the generator's own Nether chunks: after the chunks are in the map, neighbouring
 * see-through cells on the two sides of every border differ by at most 1 level (that is what light that crosses borders looks like), whatever order the chunks arrived in; before, the
 * light stopped dead at the seams. Plus the rules of the spreading itself on small chunks made by hand, and that the cache still gets the light the chunk was made with.
 */
public class NetherLightTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static final int AIR = 0;
    static int NR, LAVA, GLOW, ROCK;

    static int ix(int x, int z, int y) { return (x * 16 + z) * 128 + y; }

    /** A chunk of the given materials with block light blk (index (x*16+z)*128+y); src 0 = generated. */
    static DBChunk make(short[] mats, int[] blk, int src) {
        final DBChunk c = new DBChunk();
        c.setFromDense(mats);
        final byte[] sky = new byte[16384], b = new byte[16384];
        for (int i = 0; i < 32768; i++) if (blk[i] > 0) b[i >> 1] |= (byte) ((i & 1) == 0 ? blk[i] : blk[i] << 4);
        c.setLight(sky, b);
        c.src = (byte) src;
        return c;
    }
    static short[] air() { return new short[32768]; }
    static int[] dark() { return new int[32768]; }
    static int light(DBChunk c, int x, int z, int y) {
        final byte[] v = new byte[32768]; c.lightDense(v); return v[ix(x, z, y)] & 15;
    }

    /** Reference: the light inside one chunk from the seeds (cell index -> level) through the see-through cells, by plain repeated relaxation. */
    static int[] reference(short[] mats, int[] start) {
        final int[] v = start.clone();
        boolean ch = true;
        while (ch) {
            ch = false;
            for (int i = 0; i < 32768; i++) {
                if (v[i] <= 1) continue;
                for (int d = 0; d < 6; d++) {
                    final int j = DBManager.nbr(i, d);
                    if (j < 0 || !DBManager.lightTrans(mats[j]) || v[j] >= v[i] - 1) continue;
                    v[j] = v[i] - 1; ch = true;
                }
            }
        }
        return v;
    }

    public static void main(String[] a) throws Exception {
        final Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        final sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        NR = DBBlocks.material(87, 0); LAVA = DBBlocks.material(11, 0); GLOW = DBBlocks.material(89, 0); ROCK = DBBlocks.material(1, 0);

        // ---- the rules, on chunks made by hand. A is the chunk in the middle, E the one to its east (x + 1): A's x = 15 cells touch E's x = 0 cells.
        {   final DLB t = new DLB();
            // a lava cell on E's border whose cached light is 0 (that is what a generated chunk holds in its lava cells): it counts as 15
            final short[] em = air(); em[ix(0, 5, 64)] = (short) LAVA;
            final DBChunk E = make(em, dark(), 0), A = make(air(), dark(), 0);
            final DBChunk r = t.l.spread(A, null, E, null, null);
            check(r != null, "a lava cell across the border lights the chunk next to it");
            final int[] seed = dark(); seed[ix(15, 5, 64)] = 14;
            final int[] ref = reference(air(), seed);
            final byte[] got = new byte[32768]; r.lightDense(got);
            boolean same = true; int bad = -1; for (int i = 0; i < 32768; i++) if ((got[i] & 15) != ref[i]) { same = false; bad = i; break; }
            check(same, "the light is 14 against the lava and 1 less per block through the open cells, exactly what a flood from there gives" + (same ? "" : " (cell " + bad + ": " + (got[bad] & 15) + " vs " + ref[bad] + ")"));
            check(light(r, 15, 5, 64) == 14 && light(r, 14, 5, 64) == 13 && light(r, 15, 5, 70) == 8 && light(r, 5, 5, 64) == 4 && light(r, 0, 5, 64) == 0, "spot values: 14, 13, 8, 4 and 0 at the far side");
            check(r.base == A && r != A && r.src == 0 && r.lit, "the copy remembers the chunk the cache holds, and is a different object (the tiles made from the old one are made again)");
            check(Arrays.equals(r.toBytes(), A.toBytes()), "the cache entry of the copy is the one of the original: the light that spread in is not stored");
            check(t.l.spread(r, null, E, null, null) == null, "doing it again changes nothing");
            check(t.l.spread(A, null, null, null, null) == null && t.l.spread(A, null, make(air(), dark(), 0), null, null) == null, "no neighbour, or neighbours without light: nothing changes");
            final DBChunk low = t.l.spread(r, null, make(air(), dark(), 0), null, null);        // the neighbour made again, now with no lava
            check(low != null && low.base == A && light(low, 15, 5, 64) == 0 && light(low, 10, 5, 64) == 0, "when the neighbour is made again with less light, the light that came from it goes (it is made from the original light again, not added to)");
        }
        {   final DLB t = new DLB();
            // light from the neighbour's own cells: 12 in a cell of the border
            final int[] eb = dark(); eb[ix(0, 7, 50)] = 12;
            final DBChunk E = make(air(), eb, 0), A = make(air(), dark(), 0);
            final DBChunk r = t.l.spread(A, null, E, null, null);
            check(r != null && light(r, 15, 7, 50) == 11 && light(r, 15, 7, 51) == 10 && light(r, 15, 8, 49) == 9, "the light of the neighbour's cell minus 1 enters (12 -> 11, 10, 9)");
            // a wall of rock on A's border: nothing gets through it
            final short[] wall = air(); for (int y = 0; y < 128; y++) for (int z = 0; z < 16; z++) wall[ix(15, z, y)] = (short) NR;
            check(t.l.spread(make(wall, dark(), 0), null, E, null, null) == null, "a solid wall on the border lets no light in");
            // a hole in the wall: the light comes through it and goes round
            final short[] hole = wall.clone(); hole[ix(15, 7, 50)] = AIR;
            final DBChunk rh = t.l.spread(make(hole, dark(), 0), null, E, null, null);
            final int[] seed = dark(); seed[ix(15, 7, 50)] = 11;
            final int[] ref = reference(hole, seed);
            final byte[] got = new byte[32768]; rh.lightDense(got);
            boolean same = true; for (int i = 0; i < 32768; i++) if ((got[i] & 15) != ref[i]) { same = false; break; }
            check(same && light(rh, 14, 7, 50) == 10, "through a one cell hole in the wall the light goes round the corner, exactly as the flood says");
            // the light already there is kept when it is more
            final int[] own = dark(); own[ix(15, 7, 50)] = 14;
            check(t.l.spread(make(air(), own, 0), null, E, null, null) == null, "light that is already brighter stays");
            // a real chunk next to it: its light is the game's, used as it is; a lava cell of a real chunk that is dark is not counted
            final short[] em = air(); em[ix(0, 9, 20)] = (short) LAVA;
            final DBChunk real = make(em, eb, 1);
            final DBChunk rr = t.l.spread(A, null, real, null, null);
            check(rr != null && light(rr, 15, 7, 50) == 11 && light(rr, 15, 9, 20) == 0, "a real chunk gives its own light (and a dark lava cell of it nothing)");
            // a real chunk in the middle is never changed
            check(t.l.spread(make(air(), dark(), 1), null, E, null, null) == null, "a real chunk is left alone");
        }
        {   final DLB t = new DLB();
            // all four sides: W, E, N, S each with a lava cell on its border facing A
            final short[] wm = air(), em = air(), nm = air(), sm = air();
            wm[ix(15, 3, 30)] = (short) LAVA; em[ix(0, 12, 40)] = (short) LAVA; nm[ix(4, 15, 50)] = (short) LAVA; sm[ix(9, 0, 60)] = (short) LAVA;
            final DBChunk A = make(air(), dark(), 0);
            final DBChunk r = t.l.spread(A, make(wm, dark(), 0), make(em, dark(), 0), make(nm, dark(), 0), make(sm, dark(), 0));
            check(r != null && light(r, 0, 3, 30) == 14 && light(r, 15, 12, 40) == 14 && light(r, 4, 0, 50) == 14 && light(r, 9, 15, 60) == 14, "west, east, north and south are all taken: 14 against each lava cell");
        }
        {   // glowstone and fire count as sources too
            final DLB t = new DLB();
            final short[] em = air(); em[ix(0, 2, 10)] = (short) GLOW; em[ix(0, 4, 10)] = (short) DBBlocks.material(51, 0);
            final DBChunk r = t.l.spread(make(air(), dark(), 0), null, make(em, dark(), 0), null, null);
            check(r != null && light(r, 15, 2, 10) == 14 && light(r, 15, 4, 10) == 14, "glowstone and fire across the border light it as well");
        }

        // ---- the generator's own Nether chunks: 14 x 14 chunks, put in the map the way the worker does (a chunk, then its light into the neighbours)
        final int N = 14;
        final Object info = u.allocateInstance(ei.class);
        final Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        final fd world = (fd) u.allocateInstance(fd.class);
        final Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        final Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd());
        final DBManager m = new DBManager(world);
        final Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
        final Method bleed = DBManager.class.getDeclaredMethod("bleed", int.class, int.class); bleed.setAccessible(true);
        final Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        @SuppressWarnings("unchecked") final Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        final DBChunk[][] raw = new DBChunk[N][N];
        for (int cx = 0; cx < N; cx++) for (int cz = 0; cz < N; cz++) raw[cx][cz] = (DBChunk) gen.invoke(m, cx + 30, cz + 20);
        final int[][] orders = new int[2][];
        for (int o = 0; o < 2; o++) {
            final List<Integer> ord = new ArrayList<Integer>(); for (int i = 0; i < N * N; i++) ord.add(i);
            if (o == 1) Collections.shuffle(ord, new Random(5));
            orders[o] = new int[N * N]; for (int i = 0; i < N * N; i++) orders[o][i] = ord.get(i);
        }
        final byte[][][] fin = new byte[2][N * N][];
        long[] ms = new long[2];
        for (int o = 0; o < 2; o++) {
            map.clear();
            final long t0 = System.nanoTime();
            for (int k = 0; k < N * N; k++) {
                final int cx = orders[o][k] / N, cz = orders[o][k] % N;
                map.put(Long.valueOf(((long) (cx + 30) << 32) ^ ((long) (cz + 20) & 0xFFFFFFFFL)), raw[cx][cz]);
                bleed.invoke(m, cx + 30, cz + 20);
            }
            ms[o] = (System.nanoTime() - t0) / 1000000;
            for (int cx = 0; cx < N; cx++) for (int cz = 0; cz < N; cz++) {
                final DBChunk c = map.get(Long.valueOf(((long) (cx + 30) << 32) ^ ((long) (cz + 20) & 0xFFFFFFFFL)));
                fin[o][cx * N + cz] = new byte[32768]; c.lightDense(fin[o][cx * N + cz]);
            }
        }
        System.out.println("   " + N * N + " chunks, " + ms[0] + " ms in order, " + ms[1] + " ms shuffled (spreading included)");
        boolean orderFree = true; for (int i = 0; i < N * N && orderFree; i++) orderFree = Arrays.equals(fin[0][i], fin[1][i]);
        check(orderFree, "the result does not depend on the order the chunks arrived in");

        // seams: see-through cells on two sides of every border inside the area differ by at most 1 (before: far more)
        final short[] ma = new short[32768], mb = new short[32768];
        for (int pass = 0; pass < 2; pass++) {
            long pairs = 0, viol = 0, lit = 0;
            for (int cx = 0; cx < N; cx++) for (int cz = 0; cz < N; cz++) {
                final DBChunk ca = pass == 0 ? raw[cx][cz] : map.get(Long.valueOf(((long) (cx + 30) << 32) ^ ((long) (cz + 20) & 0xFFFFFFFFL)));
                final byte[] la = new byte[32768]; ca.lightDense(la); ca.decode(ma);
                for (int dir = 0; dir < 2; dir++) {
                    final int nx = cx + (dir == 0 ? 1 : 0), nz = cz + (dir == 1 ? 1 : 0);
                    if (nx >= N || nz >= N) continue;
                    final DBChunk cb = pass == 0 ? raw[nx][nz] : map.get(Long.valueOf(((long) (nx + 30) << 32) ^ ((long) (nz + 20) & 0xFFFFFFFFL)));
                    final byte[] lb = new byte[32768]; cb.lightDense(lb); cb.decode(mb);
                    for (int t = 0; t < 16; t++) for (int y = 0; y < 128; y++) {
                        final int i = dir == 0 ? ix(15, t, y) : ix(t, 15, y), j = dir == 0 ? ix(0, t, y) : ix(t, 0, y);
                        if (!DBManager.lightTrans(ma[i]) || !DBManager.lightTrans(mb[j])) continue;
                        pairs++;
                        final int d = Math.abs((la[i] & 15) - (lb[j] & 15));
                        if ((la[i] & 15) > 0 || (lb[j] & 15) > 0) lit++;
                        if (d > 1) viol++;
                    }
                }
            }
            System.out.println("   " + (pass == 0 ? "light made inside each chunk: " : "after the light crossed the borders: ") + viol + " of " + pairs + " pairs of open cells across seams differ by more than 1 level (" + lit + " pairs with light)");
            if (pass == 0) check(viol > 0, "(control) the light made inside each chunk does break at the seams of this terrain");
            else check(viol == 0, "after the light crossed the borders no open cells across a seam differ by more than 1 level");
        }
        boolean cacheSame = true;
        for (int cx = 0; cx < N && cacheSame; cx++) for (int cz = 0; cz < N && cacheSame; cz++) {
            final DBChunk c = map.get(Long.valueOf(((long) (cx + 30) << 32) ^ ((long) (cz + 20) & 0xFFFFFFFFL)));
            cacheSame = Arrays.equals(c.toBytes(), raw[cx][cz].toBytes());
        }
        check(cacheSame, "every chunk writes to the cache exactly what it did before (the spread light is never stored)");
        boolean skyOk = true;
        for (int i = 0; i < N * N && skyOk; i++) for (int k = 0; k < 32768; k++) if (((fin[0][i][k] >> 4) & 15) != 0) { skyOk = false; break; }
        check(skyOk, "the sky part of the light is untouched");

        // ---- a chunk that is replaced (made again) gets the light of its neighbours again
        {   final Long k = Long.valueOf(((long) 35 << 32) ^ ((long) 25 & 0xFFFFFFFFL));
            final DBChunk before = map.get(k);
            final byte[] b0 = new byte[32768]; before.lightDense(b0);
            map.put(k, raw[5][5]); bleed.invoke(m, 35, 25);
            final byte[] b1 = new byte[32768]; map.get(k).lightDense(b1);
            check(Arrays.equals(b0, b1), "a chunk made again (as a redo or an upgrade does) gets the same light back");
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }

    static final class DLB { final DBLight l = new DBLight(); }
}
