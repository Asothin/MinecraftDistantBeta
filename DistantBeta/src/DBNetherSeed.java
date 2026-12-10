/**
 * The Nether generator (qn) never reseeds its random number generator before it populates a chunk: glowstone, fire, mushrooms and lava falls
 * come out of whatever state the last generated chunk left behind, so the real result depends on the order in which chunks happen to load
 * and can not be predicted. This wraps the generator in the real world: before each populate the generator's random is seeded from the chunk
 * position (like the overworld generator does), so the same chunk always gets the same details, and the distant preview (which seeds its private
 * copy the same way) shows exactly what the game will make. Only chunks the game generates from now on are affected.
 */
final class DBNetherSeed implements cl {
    private final qn g;
    private final fd w;
    private final long seed;
    private static java.lang.reflect.Field hf;
    private static fd done;

    private DBNetherSeed(qn g, fd w, long seed) { this.g = g; this.w = w; this.seed = seed; }

    /** Seeds the random of generator g for the populate step of chunk (x, z). */
    static void seed(qn g, fd w, long worldSeed, int x, int z) {
        try {
            if (hf == null) { hf = qn.class.getDeclaredField("h"); hf.setAccessible(true); }
            final java.util.Random r = (java.util.Random) hf.get(g);
            final java.util.Random t = new java.util.Random(worldSeed);
            final long a = t.nextLong() / 2 * 2 + 1, b = t.nextLong() / 2 * 2 + 1;
            final long s = ((long) x * a + (long) z * b) ^ worldSeed;
            r.setSeed(s);
            if (w != null && w.r != null) w.r.setSeed(s * 31L + 17L);       // the world's own random decides how the lava spreads
        } catch (Throwable e) { throw new RuntimeException(e); }
    }

    /**
     * Puts the generator's random into the state vanilla has when the populate of chunk (x, z) is triggered by the load of chunk (x+1, z+1), the last
     * of its four: that chunk's generation reseeds the random and its surface pass consumes some of it. Same calls, same state (no caves, no chunk object).
     */
    static void prime(qn g, fd w, long worldSeed, int x, int z) {
        try {
            if (hf == null) { hf = qn.class.getDeclaredField("h"); hf.setAccessible(true); }
            final java.util.Random r = (java.util.Random) hf.get(g);
            final int gx = x + 1, gz = z + 1;
            r.setSeed((long) gx * 341873128712L + (long) gz * 132897987541L);
            final byte[] buf = new byte[32768];
            g.a(gx, gz, buf);
            g.b(gx, gz, buf);
            if (w != null && w.r != null) w.r.setSeed((((long) x * 341873128712L + (long) z * 132897987541L) ^ worldSeed) * 31L + 17L);       // the world's own random decides how the lava spreads; it has no vanilla state to copy
        } catch (Throwable e) { throw new RuntimeException(e); }
    }

    /** Puts the wrapper into the real world's chunk provider (once per world). */
    static void install(fd world, long seed) {
        if (done == world) return;
        done = world;
        try {
            final Object prov = world.v;
            for (Class<?> c = prov.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (f.getType() != cl.class) continue;
                    f.setAccessible(true);
                    final Object o = f.get(prov);
                    if (o instanceof qn) {
                        f.set(prov, new DBNetherSeed((qn) o, world, seed));
                        DBLog.log("[DistantBeta] Nether: populate is seeded per chunk, so the distant glowstone, fire, mushrooms and lava falls match the real ones");
                        return;
                    }
                }
            }
            DBLog.log("[DistantBeta] Nether: the generator was not found; distant details will not match the real chunks exactly");
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] Nether: could not seed populate: " + t);
        }
    }

    public boolean a(int x, int z) { return g.a(x, z); }
    public lm b(int x, int z) { return g.b(x, z); }
    public lm c(int x, int z) { return g.c(x, z); }
    public void a(cl p, int x, int z) {
        final int mode = mod_DistantBeta.netherMode;                       // OFF and vanilla (also chosen after this was installed): the game's populate runs exactly as it would without the mod
        if (mode == mod_DistantBeta.NP_EXACT) prime(g, w, seed, x, z); else if (mode == mod_DistantBeta.NP_SEEDED) seed(g, w, seed, x, z);
        g.a(p, x, z);
    }
    public boolean a(boolean b, yb y) { return g.a(b, y); }
    public boolean a() { return g.a(); }
    public boolean b() { return g.b(); }
    public String c() { return g.c(); }
}
