import java.util.*;

/**
 * A private world that exists only to run the game's own populate step (trees, cacti, sugar cane, pumpkins, flowers,
 * ores, lakes, dungeons, snow ...) on terrain the game has not generated yet. Every chunk it holds is a copy of the
 * generator's terrain; nothing in it touches the real world. Storage goes through the world's chunk provider (fd.v),
 * and every method that would start block updates, lighting or notifications is a no-op.
 */
final class DBWorld extends fd {
    private DBWorld() { super((wt) null, (String) null, 0L); }          // never run: instances come from Unsafe

    private Prov prov;
    private cl pgen;
    private boolean hell;
    private long wseed;
    private final long[] dummy = new long[0];

    /** Terrain copies, so neighbouring requests do not regenerate the same chunks. */
    private static final class Prov implements cl {
        final HashMap<Long, lm> cur = new HashMap<Long, lm>();
        final LinkedHashMap<Long, byte[]> pristine = new LinkedHashMap<Long, byte[]>(1024, 0.75f, true) {
            protected boolean removeEldestEntry(Map.Entry<Long, byte[]> e) { return size() > 900; }
        };
        DBWorld w; cl gen;
        static Long k(int x, int z) { return Long.valueOf(((long) x << 32) ^ ((long) z & 0xFFFFFFFFL)); }
        boolean building;                                  // while a chunk is being made its neighbours "do not exist" (no recursion)
        public boolean a(int x, int z) { return !building; }
        public lm b(int x, int z) {
            Long key = k(x, z);
            lm c = cur.get(key);
            if (c != null) return c;
            byte[] src = pristine.get(key);
            building = true;
            try {
                if (src == null) { src = gen.b(x, z).b.clone(); pristine.put(key, src); }
                c = new lm(w, src.clone(), x, z);
                c.c();
            } finally { building = false; }
            cur.put(key, c);
            return c;
        }
        public lm c(int x, int z) { return b(x, z); }
        public void a(cl p, int x, int z) { }
        public boolean a(boolean b, yb y) { return true; }
        public boolean a() { return false; }
        public boolean b() { return false; }
        public String c() { return "DistantBetaScratch"; }
    }

    static DBWorld create(fd real, long seed, boolean nether) throws Exception {
        Class<?> uc = Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field uf = uc.getDeclaredField("theUnsafe");
        uf.setAccessible(true);
        Object unsafe = uf.get(null);
        DBWorld w = (DBWorld) uc.getMethod("allocateInstance", Class.class).invoke(unsafe, DBWorld.class);
        java.lang.reflect.Field fx = fd.class.getDeclaredField("x"); fx.setAccessible(true); fx.set(w, fx.get(real));
        java.lang.reflect.Field ft = fd.class.getDeclaredField("t"); ft.setAccessible(true);
        xa pv = nether ? (xa) new wd() : (xa) new rh(); ft.set(w, pv); pv.a(w);
        w.hell = nether; w.wseed = seed;
        if (w.r == null) w.r = new java.util.Random();
        // The lava's flow looks for entities in its way, and water meeting lava plays a sound to the world's listeners (fd.u):
        // empty lists instead of null ones, in both dimensions (a lake next to lava in the overworld crashed on the sound).
        for (java.lang.reflect.Field f : fd.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != java.util.List.class) continue;
            f.setAccessible(true);
            if (f.get(w) == null) f.set(w, new java.util.ArrayList());
        }
        w.B = true;                                   // "remote" world: blocks do not run their onAdded hooks
        Prov p = new Prov(); p.w = w; w.prov = p; w.v = p;
        w.pgen = nether ? (cl) new qn(w, seed) : (cl) new yf(w, seed); p.gen = w.pgen;
        return w;
    }

    // ---- no block updates / lighting / notifications in the scratch world
    public void a(eb t, int x0, int y0, int z0, int x1, int y1, int z1) { }
    public void h(int x, int y, int z, int id) { }
    public boolean b(int x, int y, int z, int id, int meta) { return a(x, y, z, id, meta); }
    public void b(int a0, int a1, int a2, int a3, int a4, int a5) { }
    /** Scheduled block updates do nothing, except in the Nether where the lava falls are made by running the lava's update at once (the game does the same while populating). */
    public void c(int x, int y, int z, int id, int delay) {
        if (!hell || !this.a || depth > 150) return;
        depth++;
        try { super.c(x, y, z, id, delay); } finally { depth--; }
    }
    private int depth;

    /** Changing a block's data: nothing to tell anybody, but in the Nether the flowing lava needs it to carry on (its level is the data). */
    public void d(int x, int y, int z, int meta) { if (hell) e(x, y, z, meta); }
    public void i(int a0, int a1, int a2, int a3) { }
    public void j(int a0, int a1, int a2) { }
    public void k(int a0, int a1, int a2) { }
    public void d(int a0, int a1, int a2, int a3, int a4) { }
    public void e(int a0, int a1, int a2, int a3, int a4) { }
    public boolean f(int x, int y, int z, int id) { return c(x, y, z, id); }

    public void b(int x, int y, int z, ow t) { }

    public void p(int x, int y, int z) { c(x >> 4, z >> 4).e(x & 15, y, z & 15); }

    /** Entities (items dropped when a block with contents is replaced, ...) are never created in the scratch world. */
    public boolean a(sn e) { return false; }
    public boolean b(sn e) { return false; }

    /** Tile entities (dungeon chests / spawners) live in their chunk only: no world tick lists. */
    public void a(int x, int y, int z, ow t) {
        if (t == null) return;
        t.d = this; t.e = x; t.f = y; t.g = z;
        c(x >> 4, z >> 4).a(x & 15, y, z & 15, t);
    }

    /**
     * The game's populated version of chunk (cx, cz): the four populate steps that reach it (those of chunks
     * (cx-1..cx, cz-1..cz)) run on a copy of the terrain. Returns false if anything failed.
     */
    boolean details(int cx, int cz, byte[] blocks, byte[] meta) {
        try {
            prov.cur.clear();
            if (hell) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) prov.b(cx + dx, cz + dz);   // generating a chunk reseeds the Nether generator's random: have them all before the populates start, as the real game does
            for (int dx = -1; dx <= 0; dx++) for (int dz = -1; dz <= 0; dz++) {
                if (hell) {
                    if (mod_DistantBeta.netherMode == mod_DistantBeta.NP_SEEDED) DBNetherSeed.seed((qn) pgen, this, wseed, cx + dx, cz + dz);      // the same seed the real game gets (see DBNetherSeed)
                    else {                                   // as the game does it when the chunk diagonally ahead loads last: generating it leaves the generator's random in a state the populate then uses
                        DBNetherSeed.prime((qn) pgen, this, wseed, cx + dx, cz + dz);
                    }
                }
                pgen.a(prov, cx + dx, cz + dz);
            }
            lm c = prov.b(cx, cz);
            System.arraycopy(c.b, 0, blocks, 0, 32768);
            Arrays.fill(meta, (byte) 0);
            System.arraycopy(c.e.a, 0, meta, 0, Math.min(meta.length, c.e.a.length));
            prov.cur.clear();
            return true;
        } catch (Throwable t) {
            prov.cur.clear();
            if (failures++ < 6) { DBLog.log("[DistantBeta] populate failed at " + cx + "," + cz + ": " + t); DBLog.trace(t); }
            return false;
        }
    }
    int failures;
}
