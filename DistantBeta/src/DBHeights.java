import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * HeightsBeta compatibility. HeightsBeta (a mod that raises the build height of the Overworld to y 255) keeps the blocks of a chunk at y 128..255 apart from the game's own chunk: in memory as
 * lm.hbU (an HBUpper: blocks, data, sky light and block light, laid out like the lower half with y - 128), on disk in saves/&lt;world&gt;/HeightsBeta/region/r.X.Z.mcr (the same region format as the game's,
 * the same chunk NBT with the tags Blocks, Data, SkyLight and BlockLight holding the upper half), and only for chunks that have something up there.
 *
 * Nothing here links to HeightsBeta: it is found by name when it is there (HB.height(world) is its own answer to "how tall is this world": 256 when it is on for the world, 128 when it is not installed,
 * turned off, in the Nether, or a server without it), so that DistantBeta behaves exactly as it always did without it.
 */
final class DBHeights {
    private DBHeights() {}

    /** Offline tests stand in for HeightsBeta here. */
    interface Hook { boolean tall(fd w); byte[][] live(lm ch); }
    static volatile Hook hook;

    // ---- is HeightsBeta on for this world
    private static Method height;
    private static boolean heightLooked;
    private static long heightTried;

    /** Is the world 256 blocks tall (HeightsBeta is installed, on, and this is the Overworld of a world, or of a server, that has it)? Never throws. */
    static boolean tall(fd w) {
        final Hook h = hook;
        if (h != null) return h.tall(w);
        if (w == null) return false;
        try {
            final Method m = heightMethod();
            if (m == null) return false;
            final Object r = m.invoke(null, w);
            return r instanceof Integer && ((Integer) r).intValue() > 128;
        } catch (Throwable t) { return false; }
    }

    private static synchronized Method heightMethod() {
        if (height != null) return height;
        final long now = System.currentTimeMillis();
        if (heightLooked && now - heightTried < 10000) return null;      // not there: looked for again now and then (the mods are all loaded at start, this is only a precaution)
        heightLooked = true; heightTried = now;
        final ClassLoader[] loaders = { DBHeights.class.getClassLoader(), Thread.currentThread().getContextClassLoader(), ClassLoader.getSystemClassLoader() };
        for (ClassLoader l : loaders) {
            try {
                final Class<?> c = Class.forName("HB", true, l);
                final Method m = c.getMethod("height", fd.class);
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getReturnType() == int.class) { height = m; DBLog.log("[DistantBeta] HeightsBeta found (" + c.getName() + ".height)"); return m; }
            } catch (Throwable t) { /* not this loader */ }
        }
        return null;
    }

    // ---- the upper half of a loaded chunk
    private static Field fU, fBlocks, fMeta, fSky, fLight;
    private static boolean uLooked, uBroken;

    /**
     * The upper half of a chunk the game holds ({blocks (32768), data (16384), sky light, block light}, the game's own arrays, not copied; light may be null), or null when HeightsBeta
     * has nothing there: no upper half, or only air in it.
     */
    static byte[][] live(lm ch) {
        final Hook h = hook;
        if (h != null) return h.live(ch);
        if (uBroken || ch == null) return null;
        try {
            if (!uLooked) { uLooked = true; fU = lm.class.getDeclaredField("hbU"); fU.setAccessible(true); }
            final Object u = fU.get(ch);
            if (u == null) return null;
            if (fBlocks == null) {
                final Class<?> c = u.getClass();
                fMeta = c.getField("meta"); fSky = c.getField("sky"); fLight = c.getField("light"); fBlocks = c.getField("blocks");
            }
            final byte[] b = (byte[]) fBlocks.get(u);
            if (b == null || b.length != 32768) return null;
            boolean any = false;
            for (int i = 0; i < b.length; i++) if (b[i] != 0) { any = true; break; }
            if (!any) return null;
            final wi m = (wi) fMeta.get(u), s = (wi) fSky.get(u), l = (wi) fLight.get(u);
            return new byte[][] { b, m == null ? null : m.a, s == null ? null : s.a, l == null ? null : l.a };
        } catch (Throwable t) {
            uBroken = true;
            DBLog.log("[DistantBeta] HeightsBeta: the upper half of a loaded chunk cannot be read, only its saved chunks are used: " + t);
            return null;
        }
    }
}
