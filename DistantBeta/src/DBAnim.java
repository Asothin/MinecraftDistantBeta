import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;

/**
 * Keeps the distant water, lava, fire and nether portal in step with the game's animated textures (animateWater, animateLava, animateFire, animatePortal).
 * The LOD textures are still pictures; the game's own tile (the TextureFX with that icon, whose 16x16 pixels the game rewrites every tick) changes all the time.
 * Every few frames the mean colour of that live tile is compared with a reference (the still LOD tile; for water a slow average of the live tile itself) and the ratio becomes a
 * colour gain for the batches of that texture, so the distant lava brightens and dims with the lava next to it. In the zone around the game's render area the fragment
 * shader also samples the live tile itself (see DBGpu), so the real animation shows there. Render thread only.
 *
 * Two things follow the game's tile: the colour gain (the whole distant texture brightens and dims with it, at every distance) and the live tile itself (only within the high detail radius). A texture
 * whose animation is switched off (animateLava=false) has no live tile, but if it is one that keeps its shade (A.shade: lava) its gain is still followed: a still texture that pulses with the lava next to the player.
 *
 * Where the tile's pixels come from: normally the game's TextureFX rewrites its pixel array every tick and the game copies it into the atlas, so the array IS the live tile
 * (read for free). OptiFine does not do that for a texture pack that has custom_water_still.png, custom_lava_still.png, custom_portal.png, ... : it copies the frames of
 * that file into the atlas itself and never ticks the TextureFX, so the array stays as it was while the atlas shows something else (another shade of water, say). A pixel array that
 * has not changed for a while is therefore not trusted: the tile is read back from the atlas instead (one shared read of the whole atlas every 0.1-0.7 s, see readTile).
 */
final class DBAnim {
    static final class A {
        final int tile;                 // icon index of the tile in terrain.png
        final String name;
        final boolean alpha;            // the live tile's alpha shapes the batch too (fire: flames come and go)
        final boolean grey;             // only the live tile's brightness pattern is used: the colour of the batch is baked into its vertices (water)
        final boolean shade;            // its gain keeps following the live tile (a still texture that pulses) when its animation is switched off (lava)
        boolean animate = true;         // the animation is switched on (animateWater ...): the live tile is used within the high detail radius (off: only the gain, and only for a texture that keeps its shade)
        int tilePx;                     // pixels along one side of the live tile
        boolean ok;                     // the live tile was found: the values below are valid
        float tr = 0.5f, tg = 0.5f, tb = 0.5f;    // vertex tint = gain / 2 (the texture environment doubles it again, so a gain up to 2 fits in a colour)
        float norm = 1f;                // grey: 255 / (P x slow average luminance of the live tile): the live pattern then averages the same as the still one
        private aw fx;
        private long nextFind;
        private int frame, logs;
        private boolean smoothed;
        private int lastHash; private boolean haveHash; private long changedAt, seenAt;       // the TextureFX array: its last checksum, and when it last changed
        boolean fromAtlas, loggedAtlas, everDriven;                                                // the live tile is read back from the atlas (see the class comment)
        private long nextRead, nextFail;
        private float gr = 1f, gg = 1f, gb = 1f, base = -1f, baseU = -1f;

        A(int tile, String name, boolean alpha, boolean grey, boolean shade) { this.tile = tile; this.name = name; this.alpha = alpha; this.grey = grey; this.shade = shade; }

        void stop() { ok = false; tilePx = 0; }

        /** The texture pack changed: the game's tile (and its size) may be another one, and the reference brightness is new. */
        void reset() {
            stop();
            fx = null; nextFind = 0; frame = 0; logs = 0; smoothed = false;
            haveHash = false; changedAt = 0; seenAt = 0; nextRead = 0; nextFail = 0; fromAtlas = false; loggedAtlas = false; everDriven = false;
            gr = gg = gb = 1f; base = -1f; baseU = -1f; norm = 1f;
        }
    }

    static final A WATER = new A(DBTextures.WATER, "water", false, true, false);
    static final A LAVA = new A(DBTextures.LAVA, "lava", false, false, true);
    static final A FIRE = new A(DBTextures.FIRE, "fire", true, false, false);
    static final A PORTAL = new A(DBTextures.PORTAL, "portal", false, false, false);
    private static final A[] ALL = {WATER, LAVA, FIRE, PORTAL};
    private static java.lang.reflect.Field listF;
    private static boolean broken;

    /** The animation that goes with batches of this texture, or null (not animated, off, or its live tile was not found). */
    static A forType(int type) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i].tile == type) return ALL[i].ok ? ALL[i] : null;
        return null;
    }

    static void reset() { broken = false; atlasStamp = 0; for (int i = 0; i < ALL.length; i++) ALL[i].reset(); }

    static void stopAll() { for (int i = 0; i < ALL.length; i++) ALL[i].stop(); }

    /** Is the texture followed at all? When its animation is on, and (lava) when it is off too: its still texture then keeps the brightness of the live one. */
    static boolean tracked(A a, boolean animate) { return animate || a.shade; }

    static void update(Minecraft mc, boolean water, boolean lava, boolean fire, boolean portal) {
        if (broken) return;
        final DBTextures tx = mod_DistantBeta.tex;
        if (tx == null || !tx.ready) return;
        final boolean[] want = {water, lava, fire, portal};
        for (int i = 0; i < ALL.length; i++) {
            ALL[i].animate = want[i];
            if (!tracked(ALL[i], want[i])) { ALL[i].stop(); continue; }       // off: still (a texture that keeps its shade is still followed, for its gain)
            try { update(mc, ALL[i], tx); }
            catch (Throwable t) {
                broken = true; stopAll();
                DBLog.log("[DistantBeta] texture animation unavailable: " + t);
                return;
            }
        }
    }

    private static void update(Minecraft mc, A a, DBTextures tx) throws Exception {
        if (a.ok && ++a.frame % 3 != 0) return;
        if (a.fx == null) {
            final long now = System.currentTimeMillis();
            if (now < a.nextFind) return;
            a.nextFind = now + 3000;
            if (listF == null) { listF = ji.class.getDeclaredField("g"); listF.setAccessible(true); }
            final Object[] all = ((java.util.List) listF.get(mc.p)).toArray();
            for (Object o : all) {
                if (o instanceof aw) {
                    final aw t = (aw) o;
                    if (t.b == a.tile && t.a != null && t.a.length >= 64) { a.fx = t; break; }
                }
            }
            if (a.fx == null) {
                if (a.logs++ < 2) DBLog.log("[DistantBeta] " + a.name + ": the game's animated " + a.name + " tile was not found, the distant " + a.name + " stays as it is");
                return;
            }
            DBLog.log("[DistantBeta] " + a.name + ": following the game's " + a.name + " animation (" + (a.fx.a.length >> 2) + " pixel tile)");
        }
        byte[] px = a.fx.a;
        if (px == null || px.length < 64) { a.fx = null; a.stop(); return; }
        final long now = System.currentTimeMillis();
        final int hash = java.util.Arrays.hashCode(px);
        if (!a.haveHash) { a.haveHash = true; a.lastHash = hash; a.seenAt = now; }
        else if (hash != a.lastHash) { a.lastHash = hash; a.changedAt = now; }
        a.fromAtlas = !driven(now, a.changedAt);
        if (!a.fromAtlas) a.everDriven = true;
        if (a.fromAtlas) {
            // the game's array is not what the atlas shows (or the game is not ticking it): look at the atlas
            if (a.changedAt == 0 && now - a.seenAt < 700) return;          // the game's array has had no time to show that it changes
            if (now < a.nextRead && a.ok) return;
            if (now < a.nextFail) return;
            px = readTile(mc, a.tile);
            if (px == null) { a.nextFail = now + 2000; a.stop(); return; }
            a.nextRead = now + readInterval;
            if (!a.loggedAtlas && !a.everDriven) {
                a.loggedAtlas = true;
                DBLog.log("[DistantBeta] " + a.name + ": the game's " + a.name + " texture object is not being updated (a texture pack with its own " + a.name + " animation?): following the " + a.name + " tile of the atlas instead");
            }
        }
        measure(a, px, tx.P[a.tile][0], tx.avg[a.tile]);
    }

    /**
     * Turns the live tile's pixels (RGBA, tilePx x tilePx) into what the batches of this texture use: the colour gain (a.tr/tg/tb) and, for water, the brightness scale of the pattern (a.norm).
     * p0 = pattern scale of the still LOD tile (tier 0), baseRgb = average colour of the still LOD tile (the reference of the colour gain).
     */
    static void measure(A a, byte[] px, float p0, int baseRgb) {
        a.tilePx = (int) Math.round(Math.sqrt(px.length / 4.0));
        final int n = px.length >> 2;
        final float xr, xg, xb;
        if (a.grey) {
            // brightness of the live tile against its own slow average: the gain is the shimmer. The LOD water's colour (vertex colour x luminance pattern) was normalised so that its
            // pattern averages 1 / P; the live tile must average the same, so the shader multiplies by 1 / (P x average luminance of the live tile), not by 1 / its brightest pixel.
            double ws = 0, wa = 0, us = 0;
            for (int i = 0, j = 0; i < n; i++, j += 4) {
                final double lum = 0.299 * (px[j] & 255) + 0.587 * (px[j + 1] & 255) + 0.114 * (px[j + 2] & 255), al = (px[j + 3] & 255) / 255.0;
                ws += lum * al; wa += al; us += lum;
            }
            final float mean = (float) (ws / Math.max(wa, 1e-3)), mu = (float) (us / n);
            final float slow = a.fromAtlas ? 0.06f : 0.02f;       // per update: the atlas is read less often
            a.base = a.base < 0f ? mean : a.base + (mean - a.base) * slow;
            a.baseU = a.baseU < 0f ? mu : a.baseU + (mu - a.baseU) * slow;
            final float g = clamp(mean / Math.max(a.base, 1f), 0.8f, 1.25f);
            xr = xg = xb = g;
            a.norm = 255f / (Math.max(a.baseU, 1f) * Math.max(p0, 0.25f));
        } else {
            long r = 0, g = 0, b = 0;
            for (int i = 0, j = 0; i < n; i++, j += 4) { r += px[j] & 255; g += px[j + 1] & 255; b += px[j + 2] & 255; }
            final int base = baseRgb;
            final float br = Math.max(8f, (base >> 16) & 255), bg = Math.max(8f, (base >> 8) & 255), bb = Math.max(8f, base & 255);
            xr = clamp(r / (float) n / br, 0.25f, 2f); xg = clamp(g / (float) n / bg, 0.25f, 2f); xb = clamp(b / (float) n / bb, 0.25f, 2f);
        }
        if (!a.smoothed) { a.gr = xr; a.gg = xg; a.gb = xb; a.smoothed = true; }
        else { final float k = a.fromAtlas ? 0.6f : 0.3f; a.gr += (xr - a.gr) * k; a.gg += (xg - a.gg) * k; a.gb += (xb - a.gb) * k; }
        a.tr = a.gr * 0.5f; a.tg = a.gg * 0.5f; a.tb = a.gb * 0.5f;
        if (!a.ok && a.logs++ < 4) DBLog.log("[DistantBeta] " + a.name + ": live colour / reference = " + String.format("%.2f %.2f %.2f", a.gr, a.gg, a.gb));
        a.ok = true;
    }

    /** The game's pixel array counts as the live tile while it keeps changing (it changes every tick when the game ticks the texture); not changed for this long = not trusted. */
    static boolean driven(long now, long changedAt) { return changedAt > 0 && now - changedAt < 1500; }

    // ---- reading the tile back from the atlas (one read of the whole atlas serves all animated tiles of a frame)
    private static java.nio.ByteBuffer atlasBuf;
    private static int atlasW, atlasId;
    private static long atlasStamp;
    private static long readInterval = 100;        // ms between reads of the atlas: longer for bigger atlases
    private static boolean atlasLogged;
    private static final java.nio.IntBuffer ibuf = java.nio.ByteBuffer.allocateDirect(64).order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();

    /** RGBA pixels (ts x ts x 4, top row first) of tile 'tile' from an atlas of width w (a ByteBuffer of w x w RGBA pixels, top row first). */
    static byte[] extractTile(java.nio.ByteBuffer atlas, int w, int tile) {
        final int ts = w / 16;
        final byte[] out = new byte[ts * ts * 4];
        final int x0 = (tile % 16) * ts, y0 = (tile / 16) * ts;
        for (int y = 0; y < ts; y++) {
            atlas.position(((y0 + y) * w + x0) * 4);
            atlas.get(out, y * ts * 4, ts * 4);
        }
        return out;
    }

    /** The live tile as the atlas holds it (what is on screen), or null when it cannot be read (the animation then stays off). The caller's texture binding is kept. */
    private static byte[] readTile(Minecraft mc, int tile) {
        final long now = System.currentTimeMillis();
        if (atlasBuf == null || now - atlasStamp >= readInterval) {
            while (GL11.glGetError() != 0) { }
            ibuf.clear(); GL11.glGetInteger(32873, ibuf);                    // GL_TEXTURE_BINDING_2D
            final int was = ibuf.get(0);
            try {
                atlasId = mc.p.b("/terrain.png");
                GL11.glBindTexture(3553, atlasId);
                final int w = GL11.glGetTexLevelParameteri(3553, 0, 4096), h = GL11.glGetTexLevelParameteri(3553, 0, 4097);
                if (w < 16 || h != w || (w & 15) != 0) return null;
                if ((long) w * h > 2048L * 2048L) {                              // a read-back of this would stall the frame
                    if (!atlasLogged) { atlasLogged = true; DBLog.log("[DistantBeta] the terrain atlas is " + w + "x" + h + ": too big to follow the animated tiles of the texture pack, the distant water, lava, fire and portal stay as they are"); }
                    return null;
                }
                final int bytes = w * h * 4;
                if (atlasBuf == null || atlasBuf.capacity() < bytes) atlasBuf = java.nio.ByteBuffer.allocateDirect(bytes).order(java.nio.ByteOrder.nativeOrder());
                atlasBuf.clear();
                GL11.glGetTexImage(3553, 0, 6408, 5121, atlasBuf);
                if (GL11.glGetError() != 0) return null;
                atlasW = w;
                atlasStamp = now;
                readInterval = bytes <= (1 << 20) ? 100 : (bytes <= (4 << 20) ? 250 : 700);
            } finally {
                GL11.glBindTexture(3553, was);
            }
        }
        if (atlasW < 16) return null;
        return extractTile(atlasBuf, atlasW, tile);
    }

    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
