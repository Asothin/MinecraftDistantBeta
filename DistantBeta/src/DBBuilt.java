import java.lang.reflect.Field;

/**
 * Which parts of the game's own terrain are built yet. The game draws its water and ice with its own chunk renderers (16 x 16 x 16 sections); a section it has not built yet shows nothing there. The
 * translucent distant water inside the game's render area (the ring) must fill exactly those gaps and nothing else: where the game has built a section its own water is drawn, a second layer
 * from the distant terrain would show as a darker band. (Depth cannot tell: a ray that dives through built water into a floor beyond the render area finds no game terrain at all.)
 *
 * Every frame the translucent pass reads the game's renderer list (RenderGlobal's private worldRenderers, the same way the mod reads the render area) and keeps, per chunk column, one bit per
 * section: set when that section's renderer is initialised. The shader gets 16 columns x 8 sections per tile (DBGpu.built). If the list cannot be read, ok is false and the ring leaves all of
 * its water to the game (a gap then stays without water until the game has built it).
 */
final class DBBuilt {
    static volatile boolean ok;

    private static Field listF;
    private static boolean broken, logged;
    private static byte[] grid = new byte[0];
    private static int gx0, gz0, gw, gh;
    private static int minX, minZ, maxX, maxZ;

    /** Render thread, once a frame before the translucent pass: reads the game's renderers. */
    static void update(Object renderGlobal) {
        if (broken || renderGlobal == null) { ok = false; return; }
        try {
            if (listF == null) {
                // (up the class hierarchy: HeightsBeta replaces the game's RenderGlobal with a subclass that declares no fields of its own)
                for (Class<?> c = renderGlobal.getClass(); c != null && listF == null; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (f.getType() == dk[].class) { listF = f; break; }         // worldRenderers comes first (sortedWorldRenderers is the second dk[])
                    }
                }
                if (listF == null) throw new NoSuchFieldException("no dk[] field in " + renderGlobal.getClass().getName());
                listF.setAccessible(true);
            }
            final dk[] r = (dk[]) listF.get(renderGlobal);
            if (r == null || r.length == 0) { ok = false; return; }
            begin();
            for (int i = 0; i < r.length; i++) { final dk d = r[i]; if (d != null) extent(d.c, d.e); }
            allocate();
            for (int i = 0; i < r.length; i++) { final dk d = r[i]; if (d != null && d.e()) set(d.c, d.d, d.e); }
            ok = true;
        } catch (Throwable t) {
            broken = true; ok = false;
            if (!logged) { logged = true; DBLog.log("[DistantBeta] the game's chunk renderers cannot be read, translucent water inside the game's render area stays with the game: " + t); }
        }
    }

    // ---- the grid (also the test interface: begin, extent for every section, allocate, set for the built ones)
    static void begin() { minX = Integer.MAX_VALUE; minZ = Integer.MAX_VALUE; maxX = Integer.MIN_VALUE; maxZ = Integer.MIN_VALUE; }

    /** A section whose origin is at block x, z (any of them, built or not). */
    static void extent(int x, int z) {
        final int cx = x >> 4, cz = z >> 4;
        if (cx < minX) minX = cx; if (cx > maxX) maxX = cx;
        if (cz < minZ) minZ = cz; if (cz > maxZ) maxZ = cz;
    }

    static void allocate() {
        gx0 = minX; gz0 = minZ; gw = maxX - minX + 1; gh = maxZ - minZ + 1;
        if (grid.length < gw * gh) grid = new byte[gw * gh];
        else java.util.Arrays.fill(grid, 0, gw * gh, (byte) 0);
    }

    /** The section at block x, y, z is built. */
    static void set(int x, int y, int z) {
        final int sy = y >> 4;
        if (sy < 0 || sy > 7) return;
        grid[((z >> 4) - gz0) * gw + ((x >> 4) - gx0)] |= (byte) (1 << sy);
    }

    /** Bit s = section s (blocks 16 s .. 16 s + 15) of the chunk column cx, cz is built; 0 for a column the game has no renderers for. */
    static int bits(int cx, int cz) {
        final int x = cx - gx0, z = cz - gz0;
        if (x < 0 || z < 0 || x >= gw || z >= gh) return 0;
        return grid[z * gw + x] & 255;
    }

    /** Fills v (128 values): per chunk of the tile whose origin chunk is (cx0, cz0) (4 x 4 chunks, index (cz - cz0) * 4 + (cx - cx0)), per section 0..7: 1 = built. */
    static void tileFlags(int cx0, int cz0, float[] v) {
        for (int j = 0; j < 4; j++) {
            for (int i = 0; i < 4; i++) {
                final int b = bits(cx0 + i, cz0 + j), o = (j * 4 + i) * 8;
                for (int s = 0; s < 8; s++) v[o + s] = (b >> s & 1) != 0 ? 1f : 0f;
            }
        }
    }

    static void reset() { ok = false; gw = 0; gh = 0; }
}
