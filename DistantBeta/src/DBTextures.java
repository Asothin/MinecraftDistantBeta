import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Properties;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;

/**
 * Texture LOD cache. Takes the block textures out of the active terrain.png (texture packs and
 * HD packs included) and keeps three resolutions of each tile used by the distant terrain:
 * tier 0 = 1:1, tier 1 = 0.5:1, tier 2 = 0.25:1. The reduced tiers are cached on disk
 * (keyed by a checksum of terrain.png) so they are only built once per texture pack.
 *
 * Water and ice are translucent in the real world. The LOD terrain is opaque, so for those two
 * types the cached tile only holds the luminance PATTERN (waves / cracks); the shade itself is
 * computed per column by the mesher, using the average colour and opacity measured from the live
 * terrain atlas (so the animated water texture is taken into account), and baked into the
 * vertex colour. That makes the opaque LOD water match the shade of the translucent real water.
 */
final class DBTextures {
    static final int TILES = 256, N = 272, TIERS = 3;          // texture types: terrain.png tile indices, then extra types (opaque copies, the painting sheet)
    /** Batch tier of the exact textures (exactTextures): the tile as it is in the game files, one texture, nearest filtering, no mip-maps. Not a resolution tier: it has no pixels of its own (see glId). */
    static final int EXACT = TIERS, BTIERS = TIERS + 1;
    static final int GRASS = 0, STONE = 1, DIRT = 2, GRASS_SIDE = 3, PLANKS = 4, BEDROCK = 17, SAND = 18, GRAVEL = 19,
        LEAVES = 53, SNOW = 66, ICE = 67, SNOW_SIDE = 68, CLAY = 72, SANDSTONE = 176, WATER = 205, LAVA = 237,
        SPRUCE = 133, BIRCH = 255;                              // BIRCH = pseudo type: oak leaf tile, birch colour
    static final String VERSION = "v8";

    /**
     * Tiles that are alpha tested in the high detail ring (plants, rails, doors ...) but that the LODs draw as part of solid blocks
     * (sugar cane and wheat as cubes, rails baked onto the block below, door boards): the LODs use an opaque copy of them, type
     * PSEUDO + index. real(type) gives the alpha tested tile back.
     */
    private static final int[] POP = {73, 95, 128, 112, 179, 163, 195, 81, 97, 82, 98, 84};
    static final int PSEUDO = 256, PAINT = PSEUDO + 12;           // PAINT: the painting sheet (art/kz.png)
    static final int SIGN = PSEUDO + 13;                          // SIGN: a copy of the planks tile for sign boards (a type of its own so that the shader can apply the game's range for signs)
    static int opq(int tile) {
        for (int i = 0; i < POP.length; i++) if (POP[i] == tile) return PSEUDO + i;
        return tile;
    }
    static int real(int type) { return type >= PSEUDO && type < PSEUDO + POP.length ? POP[type - PSEUDO] : type; }
    private static final boolean[] CUT = new boolean[N];
    static {
        for (int t : new int[] {49, 31,                                  // glass, fire
                15, 63, 79, 11, 12, 13, 28, 29, 39, 55, 56,              // saplings, cobweb, flowers, mushrooms, tall grass, fern, dead bush
                73, 80, 99, 115, 83, 96, 164, 165,                       // sugar cane, torches, ladder, lever, redstone dust
                88, 89, 90, 91, 92, 93, 94, 95,                          // wheat
                128, 112, 179, 163, 195,                                 // rails
                81, 97, 82, 98, 84})                                     // doors, trapdoor
            CUT[t] = true;
    }

    /** Tile of terrain.png that a texture type is drawn from. */
    static int tileOf(int type) { return type == BIRCH ? LEAVES : type; }

    volatile boolean ready;
    boolean uploaded;
    int tileSize = 16;
    final int[][][] px = new int[N][TIERS][];     // ARGB pixels per type/tier
    private final int[][] gl = new int[N][BTIERS];  // GL texture ids (render thread only, created on first use; the last one of a type is its exact texture)
    final int[] avg = new int[N];                 // average colour of every tile (flat rendering, floors under water)
    final float[][] P = new float[N][TIERS];      // pattern scale (water / ice tiles): vertex colour is multiplied by this
    static final float ICE_PATTERN_MAX = 2f;      // same for ice: its vertex colour holds P / 2, so P must stay <= 2
    static final float WATER_PATTERN_MAX = 1.2f;  // the water pattern's brightest pixel, relative to its average, is limited to this (see buildPattern)

    // average colour (0xRRGGBB) and opacity of the translucent tiles
    volatile int waterRgb = 0x2A5EFF;
    volatile float waterA = 0.542f;
    volatile int iceRgb = 0x7DADFF;
    volatile float iceA = 0.624f;

    // The translucent water / ice (waterTransparency / iceTransparency) are drawn from the game's own tiles as they are in its terrain atlas: the colour AND the opacity of every pixel
    // (the highlights of the water and the ice are more opaque and brighter than the rest, and an average colour with an average opacity cannot show that). Read back by sampleLive.
    final int[][] tpx = new int[2][];                 // ARGB, tileSize x tileSize: 0 = water (one still frame, with the mean colour and opacity of the samples), 1 = ice; null until the atlas has been read
    private final int[] tgl = new int[2];             // GL texture ids (render thread only)
    private final boolean[] tflat = new boolean[2];   // the texture is the flat stand-in (one texel of the measured mean), not a tile
    private final long[] tkey = new long[2];          // colour and opacity the flat stand-in was made from
    private final boolean[] tdirty = new boolean[2];  // a new tile waits to be uploaded

    private byte[] atlas, paintSheet;
    private File cacheDir;
    private long lastLive;
    private int liveCount;
    private boolean liveBroken;
    private ByteBuffer liveBuf;

    DBTextures() {
        for (int t = 0; t < N; t++) for (int k = 0; k < TIERS; k++) P[t][k] = 1.0f;
    }

    /** Called on the render thread: grabs terrain.png from the active texture pack, then builds tiers in the background. */
    void begin(Minecraft mc, File cache) {
        try {
            InputStream in = null;
            try { in = mc.D.a.a("/terrain.png"); } catch (Throwable t) { in = null; }
            if (in == null) in = DBTextures.class.getResourceAsStream("/terrain.png");
            atlas = readAll(in);
            try {
                InputStream pin = null;
                try { pin = mc.D.a.a("/art/kz.png"); } catch (Throwable t) { pin = null; }
                if (pin == null) pin = DBTextures.class.getResourceAsStream("/art/kz.png");
                if (pin != null) paintSheet = readAll(pin);
            } catch (Throwable t) { paintSheet = null; }
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] could not read terrain.png, using flat colours: " + t);
            return;
        }
        cacheDir = cache;
        Thread th = new Thread("DistantBeta-textures") {
            public void run() {
                try { build(); } catch (Throwable t) {
                    DBLog.log("[DistantBeta] texture cache failed, using flat colours:");
                    DBLog.trace(t);
                }
            }
        };
        th.setDaemon(true);
        th.setPriority(Thread.MIN_PRIORITY);
        th.start();
    }

    private void build() throws IOException {
        CRC32 crc = new CRC32();
        crc.update(atlas);
        File dir = new File(cacheDir, VERSION + "_" + Long.toHexString(crc.getValue()) + "_" + atlas.length);
        if (loadFromCache(dir)) {
            makeExtra();
            computeAverages();
            DBLog.log("[DistantBeta] texture LOD cache loaded (" + dir.getParentFile().getParentFile().getName() + "/" + dir.getName() + ", " + tileSize + "px tiles)");
            ready = true;
            return;
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(atlas));
        int ts = Math.max(1, img.getWidth() / 16);
        tileSize = ts;
        for (int t = 0; t < TILES; t++) {
            int tx = (t % 16) * ts, ty = (t / 16) * ts;
            int[] full = new int[ts * ts];
            img.getRGB(tx, ty, ts, ts, full, 0, ts);
            if (t == FIRE) full = flameFrame(ts);          // terrain.png only holds a placeholder: the game draws fire from a live simulation
            if (t == WATER || t == ICE) {
                buildPattern(t, full, ts);
            } else {
                if (!cut(t)) opaque(full);
                px[t][0] = full;
                for (int k = 1; k < TIERS; k++) px[t][k] = downscale(full, ts, Math.min(1 << k, ts));
            }
        }
        saveToCache(dir);
        makeExtra();
        computeAverages();
        DBLog.log("[DistantBeta] texture LOD cache built (" + dir.getName() + ", " + ts + "px tiles)");
        ready = true;
    }

    /** One still frame of the game's flame simulation (the animated fire texture), scaled to ts*ts pixels. */
    static int[] flameFrame(int ts) {
        final java.util.Random rnd = new java.util.Random(20240611L);
        float[] a = new float[320], b = new float[320];
        for (int tick = 0; tick < 48; tick++) {
            for (int i = 0; i < 16; i++) {
                for (int j = 0; j < 20; j++) {
                    int k = 18;
                    float f = a[i + ((j + 1) % 20) * 16] * k;
                    for (int l = i - 1; l <= i + 1; l++) {
                        if (l >= 0 && l < 16) f += a[l + j * 16];
                        k++;
                    }
                    b[i + j * 16] = f / (k * 1.06f);
                    if (j >= 19) b[i + j * 16] = (float) (rnd.nextDouble() * rnd.nextDouble() * rnd.nextDouble() * 4.0 + rnd.nextDouble() * 0.1 + 0.2);
                }
            }
            float[] t = a; a = b; b = t;
        }
        final int[] small = new int[256];
        for (int i = 0; i < 256; i++) {
            float f = a[i] * 1.8f;
            if (f > 1f) f = 1f;
            if (f < 0f) f = 0f;
            final int r = (int) (f * 155 + 100), g = (int) (f * f * 255), bl = (int) (Math.pow(f, 10) * 255);
            small[i] = ((f < 0.5f ? 0 : 255) << 24) | (r << 16) | (g << 8) | bl;
        }
        final int[] out = new int[ts * ts];
        for (int y = 0; y < ts; y++) for (int x = 0; x < ts; x++) out[y * ts + x] = small[(y * 16 / ts) * 16 + x * 16 / ts];
        return out;
    }

    static final int GLASS = 49, FIRE = 31, PORTAL = 14;
    /** Tiles drawn with an alpha test (transparent pixels are kept). */
    static boolean cut(int t) { return CUT[t]; }

    /**
     * The game stops drawing a painting at (average edge of its box) x 64 blocks from the camera: 43 blocks for a 1 x 1 painting up to 171 for 4 x 4.
     * Classes 1..6 are the six distinct sizes; PAINT_CUT is that range, PAINT_MARGIN half the painting's diagonal (the cut-off is measured to its middle, the shader to a pixel of it).
     */
    static final int SIGN_CLASS = 7;                                         // signs: the game stops drawing a tile entity 64 blocks from the camera (squared distance 4096, to the middle of the block)
    static final float[] PAINT_CUT = {0f, 43.33f, 64.67f, 86.0f, 128.67f, 150.0f, 171.33f, 64.0f};
    static final float[] PAINT_MARGIN = {0f, 0.71f, 1.12f, 1.42f, 2.24f, 2.5f, 2.83f, 0.8f};

    /** Class (1..6) of a painting w16 x h16 pixels big (the art's B and C): by the range the game draws it to. */
    static int paintClass(int w16, int h16) {
        final double w = w16 / 16.0, h = h16 / 16.0;
        final double range = (w + h + 1.0 / 32.0) / 3.0 * 64.0;
        int best = 1;
        for (int c = 2; c < SIGN_CLASS; c++) if (Math.abs(PAINT_CUT[c] - range) < Math.abs(PAINT_CUT[best] - range)) best = c;
        return best;
    }

    /** Transparent pixels (glass-like, plants, fire ...) become the tile's average opaque colour: no transparency in the LODs. */
    private static void opaque(int[] p) {
        long r = 0, g = 0, b = 0; int n = 0;
        for (int c : p) {
            if ((c >>> 24) >= 128) { r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255; n++; }
        }
        int fill = n == 0 ? 0x707070 : (((int) (r / n)) << 16) | (((int) (g / n)) << 8) | (int) (b / n);
        for (int i = 0; i < p.length; i++) {
            if ((p[i] >>> 24) >= 128) p[i] |= 0xFF000000; else p[i] = 0xFF000000 | fill;
        }
    }

    static final int FAR_ALPHA = 160;                              // the opacity of the smallest glass levels: above the alpha test (0.5 = 128)

    /**
     * Glass at a smaller size (n x n texels) than the full tile: the frame is one texel wide and opaque at every size. (Averaging the one pixel wide frame with the clear pane around it, like every other
     * tile's mip-maps, leaves it at half the opacity or less: the alpha test then drops it, and distant glass has no outline, only a few dots.) The pane keeps its mean opacity (its glints fade out, it stays
     * clear). At 2 x 2 and 1 x 1 no frame is left to keep (a block is two pixels or less on the screen, or a surface is seen at such a grazing angle that the mip level follows its squeezed side): the
     * share of the tile's pixels that are not clear is about a quarter, which is below the alpha test, and the glass vanished from there on (up to build 107: beyond a certain range). These levels are
     * therefore drawn: the colour of the frame at FAR_ALPHA, which passes the test. Far glass is a pale surface, not a hole.
     */
    static int[] glassLevel(int[] full, int size, int n) {
        if (n >= size) return full;
        final int f = Math.max(1, size / n), fr = Math.max(1, size / 16);
        long fr_r = 0, fr_g = 0, fr_b = 0, fn = 0, opaque = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final int c = full[y * size + x];
                if ((c >>> 24) < 128) continue;
                opaque++;
                if (x < fr || y < fr || x >= size - fr || y >= size - fr) { fr_r += (c >> 16) & 255; fr_g += (c >> 8) & 255; fr_b += c & 255; fn++; }
            }
        }
        final int frame = fn == 0 ? 0xDDEEF2 : (int) (fr_r / fn) << 16 | (int) (fr_g / fn) << 8 | (int) (fr_b / fn);
        final int[] out = new int[n * n];
        if (n < 4) {
            final int a = (int) Math.max(FAR_ALPHA, Math.min(255, opaque * 255 / ((long) size * size)));
            java.util.Arrays.fill(out, (a << 24) | frame);
            return out;
        }
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (x == 0 || y == 0 || x == n - 1 || y == n - 1) { out[y * n + x] = 0xFF000000 | frame; continue; }
                long a = 0, r = 0, g = 0, b = 0;
                for (int dy = 0; dy < f; dy++) for (int dx = 0; dx < f; dx++) {
                    final int c = full[(y * f + dy) * size + x * f + dx];
                    final int ca = c >>> 24;
                    a += ca; r += (long) ((c >> 16) & 255) * ca; g += (long) ((c >> 8) & 255) * ca; b += (long) (c & 255) * ca;
                }
                final int cnt = f * f;
                out[y * n + x] = a > 0 ? ((int) (a / cnt) << 24) | ((int) (r / a) << 16) | ((int) (g / a) << 8) | (int) (b / a) : frame;
            }
        }
        return out;
    }

    /** Opaque copies of the tiles in POP, and the painting sheet (not cached: cheap to rebuild). */
    private void makeExtra() {
        if (px[GLASS][0] != null) {
            final int fullSize = (int) Math.round(Math.sqrt(px[GLASS][0].length));
            for (int k = 1; k < TIERS; k++) {
                if (px[GLASS][k] == null) continue;
                px[GLASS][k] = glassLevel(px[GLASS][0], fullSize, (int) Math.round(Math.sqrt(px[GLASS][k].length)));
            }
        }
        for (int i = 0; i < POP.length; i++) {
            for (int k = 0; k < TIERS; k++) {
                int[] c = px[POP[i]][k].clone();
                opaque(c);
                px[PSEUDO + i][k] = c;
            }
        }
        for (int k = 0; k < TIERS; k++) if (px[PLANKS][k] != null) px[SIGN][k] = px[PLANKS][k].clone();
        int[] sheet = null;
        int sw = 0;
        try {
            if (paintSheet != null) {
                BufferedImage im = ImageIO.read(new ByteArrayInputStream(paintSheet));
                if (im != null) {
                    sw = Math.min(im.getWidth(), im.getHeight());
                    sheet = new int[sw * sw];
                    im.getRGB(0, 0, sw, sw, sheet, 0, sw);
                    for (int i = 0; i < sheet.length; i++) sheet[i] |= 0xFF000000;
                }
            }
        } catch (Throwable t) { sheet = null; }
        if (sheet == null) { sw = 16; sheet = new int[256]; java.util.Arrays.fill(sheet, 0xFF8B6B3D); }
        paintSize = sw;
        for (int k = 0; k < TIERS; k++) px[PAINT][k] = k == 0 ? sheet : downscale(sheet, sw, Math.min(1 << k, sw));
    }
    int paintSize = 256;                          // width of the painting sheet in pixels (art/kz.png is 16 px per block)

    private void computeAverages() {
        px[BIRCH] = px[LEAVES];
        for (int t = 0; t < N; t++) {
            if (px[t][TIERS - 1] == null) continue;
            int[] p = px[t][TIERS - 1];
            long r = 0, g = 0, b = 0;
            for (int c : p) { r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255; }
            int n = Math.max(1, p.length);
            avg[t] = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
        }
        avg[WATER] = waterRgb; avg[ICE] = iceRgb;
        avg[BIRCH] = avg[LEAVES];
    }

    /** Translucent tile -> opacity + average colour + a grey luminance pattern for each tier. */
    private void buildPattern(int t, int[] raw, int ts) {
        int n = raw.length;
        double sa = 0, sr = 0, sg = 0, sb = 0, ur = 0, ug = 0, ub = 0, lumSum = 0;
        float[] lum = new float[n];
        for (int i = 0; i < n; i++) {
            int c = raw[i];
            double a = (c >>> 24) / 255.0;
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            sa += a; sr += r * a; sg += g * a; sb += b * a;
            ur += r; ug += g; ub += b;
            lum[i] = (float) (0.299 * r + 0.587 * g + 0.114 * b);
            lumSum += lum[i];
        }
        int rgb;
        if (sa > 0.001) rgb = ((int) (sr / sa) << 16) | ((int) (sg / sa) << 8) | (int) (sb / sa);
        else rgb = ((int) (ur / n) << 16) | ((int) (ug / n) << 8) | (int) (ub / n);
        float alpha = (float) (sa / n);
        if (alpha < 0.05f) alpha = 0.05f;
        if (t == WATER) { waterRgb = rgb; waterA = alpha; } else { iceRgb = rgb; iceA = alpha; }
        float mean = (float) Math.max(1.0, lumSum / n);
        float[] g = new float[n];
        for (int i = 0; i < n; i++) g[i] = lum[i] / mean;
        {
            // Water: a texture pack with its own animated water (OptiFine's custom_water_*.png) leaves a placeholder in terrain.png whose brightness pattern is much stronger than the real
            // water's (the pack of the bug report: darkest pixel 0.2, brightest 2.5 times the average). Vertex colour x P cannot exceed white, so a bright water colour would be clipped
            // to grey. The animated tile replaces the pattern near the player anyway: keep the pattern's mean (1) and only limit how far it swings. Vanilla water (1.15) is untouched.
            // Ice: its vertex colour holds half of P (the draw doubles it, see DBGpu.halved), so P can be up to 2; vanilla ice (1.51) is untouched.
            final float cap = t == WATER ? WATER_PATTERN_MAX : ICE_PATTERN_MAX;
            float top = 0f;
            for (int i = 0; i < n; i++) if (g[i] > top) top = g[i];
            if (top > cap) {
                final float c = (cap - 1f) / (top - 1f);
                for (int i = 0; i < n; i++) g[i] = 1f + (g[i] - 1f) * c;
            }
        }
        for (int k = 0; k < TIERS; k++) {
            float[] gk = k == 0 ? g : downscaleF(g, ts, Math.min(1 << k, ts));
            float max = 0.001f;
            for (int i = 0; i < gk.length; i++) if (gk[i] > max) max = gk[i];
            int[] out = new int[gk.length];
            for (int i = 0; i < gk.length; i++) {
                int v = Math.round(255.0f * gk[i] / max);
                if (v < 0) v = 0; if (v > 255) v = 255;
                out[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
            px[t][k] = out;
            P[t][k] = max;
        }
    }

    private boolean loadFromCache(File dir) {
        try {
            if (!dir.isDirectory()) return false;
            File mf = new File(dir, "meta.properties");
            if (!mf.exists()) return false;
            Properties m = new Properties();
            FileInputStream in = new FileInputStream(mf);
            try { m.load(in); } finally { in.close(); }
            int ts = Integer.parseInt(m.getProperty("tileSize"));
            for (int k = 0; k < TIERS; k++) {
                BufferedImage im = ImageIO.read(new File(dir, "tier" + k + ".png"));
                if (im == null) return false;
                int tk = Math.max(1, ts >> k);
                if (im.getWidth() != tk * 16 || im.getHeight() != tk * 16) return false;
                for (int t = 0; t < TILES; t++) {
                    int[] p = new int[tk * tk];
                    im.getRGB((t % 16) * tk, (t / 16) * tk, tk, tk, p, 0, tk);
                    px[t][k] = p;
                }
            }
            tileSize = ts;
            waterRgb = Integer.parseInt(m.getProperty("waterRgb"));
            waterA = Float.parseFloat(m.getProperty("waterA"));
            iceRgb = Integer.parseInt(m.getProperty("iceRgb"));
            iceA = Float.parseFloat(m.getProperty("iceA"));
            for (int t : new int[] {WATER, ICE})
                for (int k = 0; k < TIERS; k++) P[t][k] = Float.parseFloat(m.getProperty("P_" + t + "_" + k));
            return true;
        } catch (Throwable t) { return false; }
    }

    private void saveToCache(File dir) {
        try {
            dir.mkdirs();
            for (int k = 0; k < TIERS; k++) {
                int tk = Math.max(1, tileSize >> k);
                BufferedImage im = new BufferedImage(tk * 16, tk * 16, BufferedImage.TYPE_INT_ARGB);
                for (int t = 0; t < TILES; t++) im.setRGB((t % 16) * tk, (t / 16) * tk, tk, tk, px[t][k], 0, tk);
                ImageIO.write(im, "png", new File(dir, "tier" + k + ".png"));
            }
            Properties m = new Properties();
            m.setProperty("tileSize", String.valueOf(tileSize));
            m.setProperty("waterRgb", String.valueOf(waterRgb));
            m.setProperty("waterA", String.valueOf(waterA));
            m.setProperty("iceRgb", String.valueOf(iceRgb));
            m.setProperty("iceA", String.valueOf(iceA));
            for (int t : new int[] {WATER, ICE})
                for (int k = 0; k < TIERS; k++) m.setProperty("P_" + t + "_" + k, String.valueOf(P[t][k]));
            FileOutputStream out = new FileOutputStream(new File(dir, "meta.properties"));
            try { m.store(out, "DistantBeta texture cache"); } finally { out.close(); }
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] could not write texture cache: " + t);
        }
    }

    private static int sq(int v) { return v * v; }

    /** Box-filter downscale of a size*size tile by an integer factor. */
    static int[] downscale(int[] src, int size, int factor) {
        int os = Math.max(1, size / factor);
        int f = size / os;
        int[] out = new int[os * os];
        for (int y = 0; y < os; y++) {
            for (int x = 0; x < os; x++) {
                int a = 0, r = 0, g = 0, b = 0;
                for (int dy = 0; dy < f; dy++) for (int dx = 0; dx < f; dx++) {
                    int c = src[(y * f + dy) * size + x * f + dx];
                    a += c >>> 24; r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255;
                }
                int n = f * f;
                out[y * os + x] = ((a / n) << 24) | ((r / n) << 16) | ((g / n) << 8) | (b / n);
            }
        }
        return out;
    }

    /** Like downscale, but the colour is weighted by opacity: the (black) colour of transparent pixels must not darken the mip-maps of a cut-out tile (sugar cane, plants, glass ...). */
    static int[] downscaleA(int[] src, int size, int factor) {
        int os = Math.max(1, size / factor);
        int f = size / os;
        int[] out = new int[os * os];
        for (int y = 0; y < os; y++) {
            for (int x = 0; x < os; x++) {
                long a = 0, r = 0, g = 0, b = 0, ur = 0, ug = 0, ub = 0;
                for (int dy = 0; dy < f; dy++) for (int dx = 0; dx < f; dx++) {
                    int c = src[(y * f + dy) * size + x * f + dx];
                    int ca = c >>> 24, cr = (c >> 16) & 255, cg = (c >> 8) & 255, cb = c & 255;
                    a += ca; r += (long) cr * ca; g += (long) cg * ca; b += (long) cb * ca;
                    ur += cr; ug += cg; ub += cb;
                }
                int n = f * f;
                int or, og, ob;
                if (a > 0) { or = (int) (r / a); og = (int) (g / a); ob = (int) (b / a); }
                else { or = (int) (ur / n); og = (int) (ug / n); ob = (int) (ub / n); }
                out[y * os + x] = ((int) (a / n) << 24) | (or << 16) | (og << 8) | ob;
            }
        }
        return out;
    }

    /** Share of the see-through tile's brightness in the shrunken leaves (0 = the opaque tile's average, 1 = the see-through tile's leaf pixels). */
    static final float LEAF_MIX = 0.5f;

    /** Copy of tile src (opaque) with every colour channel scaled so that its mean is LEAF_MIX of the way from the mean of tile ref to its own. */
    private static int[] matchMean(int[] src, int[] ref) {
        double sr = 0, sg = 0, sb = 0, rr = 0, rg = 0, rb = 0;
        for (int c : src) { sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255; }
        for (int c : ref) { rr += (c >> 16) & 255; rg += (c >> 8) & 255; rb += c & 255; }
        final double fr = sr > 0 ? (rr + (sr - rr) * LEAF_MIX) / sr : 1, fg = sg > 0 ? (rg + (sg - rg) * LEAF_MIX) / sg : 1, fb = sb > 0 ? (rb + (sb - rb) * LEAF_MIX) / sb : 1;
        final int[] out = new int[src.length];
        for (int i = 0; i < src.length; i++) {
            final int c = src[i];
            final int r = Math.min(255, (int) Math.round(((c >> 16) & 255) * fr)), g = Math.min(255, (int) Math.round(((c >> 8) & 255) * fg)), b = Math.min(255, (int) Math.round((c & 255) * fb));
            out[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static double stdG(int[] p) {
        double m = 0, q = 0;
        for (int c : p) m += (c >> 8) & 255;
        m /= p.length;
        for (int c : p) { final double d = ((c >> 8) & 255) - m; q += d * d; }
        return Math.sqrt(q / p.length);
    }

    /** Copy of a (shrunken) tile with its deviation from the mean colour stretched so that its contrast equals std0: averaging flattens the speckle that the full-size tile has. */
    private static int[] restoreContrast(int[] a, double std0) {
        final double s = stdG(a);
        final double g = Math.min(4.0, std0 / Math.max(s, 1.0));
        if (g <= 1.001) return a;
        double mr = 0, mg = 0, mb = 0;
        for (int c : a) { mr += (c >> 16) & 255; mg += (c >> 8) & 255; mb += c & 255; }
        mr /= a.length; mg /= a.length; mb /= a.length;
        final int[] out = new int[a.length];
        for (int i = 0; i < a.length; i++) {
            final int c = a[i];
            final int r = clamp255(mr + (((c >> 16) & 255) - mr) * g), gg = clamp255(mg + (((c >> 8) & 255) - mg) * g), b = clamp255(mb + ((c & 255) - mb) * g);
            out[i] = (c & 0xFF000000) | (r << 16) | (gg << 8) | b;
        }
        return out;
    }

    private static int clamp255(double v) { return v < 0 ? 0 : (v > 255 ? 255 : (int) Math.round(v)); }

    /** The see-through ("fancy graphics") tile that goes with an opaque leaf tile, or -1. The game swaps the two according to the graphics setting; the LODs draw the opaque one. */
    private static int fancyOf(int type) {
        return type == LEAVES || type == BIRCH ? 52 : type == SPRUCE ? 132 : -1;
    }

    /** Does the tile have transparent pixels (leaves included)? */
    private static boolean cutout(int type, int[] p) {
        for (int i = 0; i < p.length; i++) if ((p[i] >>> 24) < 250) return true;
        return false;
    }

    static float[] downscaleF(float[] src, int size, int factor) {
        int os = Math.max(1, size / factor);
        int f = size / os;
        float[] out = new float[os * os];
        for (int y = 0; y < os; y++) {
            for (int x = 0; x < os; x++) {
                float s = 0;
                for (int dy = 0; dy < f; dy++) for (int dx = 0; dx < f; dx++) s += src[(y * f + dy) * size + x * f + dx];
                out[y * os + x] = s / (f * f);
            }
        }
        return out;
    }

    /** Render thread: textures are created on first use. */
    boolean upload() {
        if (!ready) return false;
        uploaded = true;
        return true;
    }

    /** Render thread: frees the GL textures (the texture pack changed: a new DBTextures takes over). */
    void dispose() {
        ready = false;
        for (int t = 0; t < gl.length; t++) for (int k = 0; k < gl[t].length; k++) {
            if (gl[t][k] != 0) { try { GL11.glDeleteTextures(gl[t][k]); } catch (Throwable e) { /* context gone */ } gl[t][k] = 0; }
        }
        for (int i = 0; i < 2; i++) if (tgl[i] != 0) { try { GL11.glDeleteTextures(tgl[i]); } catch (Throwable e) { /* context gone */ } tgl[i] = 0; }
    }

    /** Render thread: GL texture of a type / resolution tier (mip-mapped, repeating: one tile per block). */
    int glId(int type, int k) {
        int id = gl[type][k];
        if (id != 0) return id;
        if (k == EXACT) return glIdExact(type);
        int[] p = px[type][k];
        int w = (int) Math.round(Math.sqrt(p.length));
        id = GL11.glGenTextures();
        gl[type][k] = id;
        GL11.glBindTexture(3553, id);
        boolean pot = (w & (w - 1)) == 0;
        GL11.glTexParameteri(3553, 10242, 10497);
        GL11.glTexParameteri(3553, 10243, 10497);
        GL11.glTexParameteri(3553, 10240, 9728);              // nearest when magnified (blocky like vanilla)
        GL11.glTexParameteri(3553, 10241, pot ? 9987 : 9729); // mip-mapped when minified
        int level = 0, cw = w;
        int[] cur = p;
        final boolean alphaMips = cutout(type, p);
        // leaves: drawn opaque; when the GPU shrinks them they take the pattern of the see-through tile, scaled so that the whole tile has the same average colour as the opaque one
        int[] fancy = null;
        final int ft = fancyOf(type);
        if (ft >= 0 && px[ft][k] != null && px[ft][k].length == p.length) fancy = matchMean(px[ft][k], p);
        // contrast of the opaque tile as it looks at the vanilla 16 pixels (a texture pack's finer tile has more detail than the shrunken one should be given back)
        final double std0 = fancy != null ? stdG(w > 16 && w % 16 == 0 ? downscale(p, w, w / 16) : p) : 0;
        while (true) {
            ByteBuffer bb = ByteBuffer.allocateDirect(cw * cw * 4).order(ByteOrder.nativeOrder());
            final int[] up = (fancy != null && level > 0 && cw > 1) ? restoreContrast(cur, std0) : cur;
            for (int i = 0; i < up.length; i++) {
                int c = up[i];
                bb.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
            }
            bb.flip();
            GL11.glTexImage2D(3553, level, 6408, cw, cw, 0, 6408, 5121, bb);
            if (!pot || cw == 1) break;
            if (type == GLASS && px[GLASS][0] != null) cur = glassLevel(px[GLASS][0], (int) Math.round(Math.sqrt(px[GLASS][0].length)), cw / 2);
            else cur = (level == 0 && fancy != null) ? downscale(fancy, cw, 2) : (alphaMips ? downscaleA(cur, cw, 2) : downscale(cur, cw, 2));
            cw >>= 1;
            level++;
        }
        return id;
    }

    /** Which types are drawn from their exact texture when Exact Textures is on: every tile of the atlas and the opaque copies of the see-through ones, not the water / ice patterns, the painting sheet and the sign boards. */
    static boolean exactType(int type) {
        return type >= 0 && type < N && type != WATER && type != ICE && type != PAINT && type != SIGN;
    }

    /**
     * Render thread: the tile exactly as the game files (or the texture pack) have it: tier 0's pixels, one level, nearest filtering when magnified and minified (the game's own setting: no mip-maps, no blending
     * of neighbouring pixels, every pixel of the tile as it is). The mip-mapped textures (glId) average the tile as soon as it is drawn smaller than 16 pixels per block, which is what makes the distant
     * terrain look washed out next to the game's.
     */
    private int glIdExact(int type) {
        final int[] p = px[type][0];
        if (p == null) return glId(type, 0);
        final int w = (int) Math.round(Math.sqrt(p.length));
        final int id = GL11.glGenTextures();
        gl[type][EXACT] = id;
        GL11.glBindTexture(3553, id);
        GL11.glTexParameteri(3553, 10242, 10497);
        GL11.glTexParameteri(3553, 10243, 10497);
        GL11.glTexParameteri(3553, 10240, 9728);
        GL11.glTexParameteri(3553, 10241, 9728);
        final ByteBuffer bb = ByteBuffer.allocateDirect(w * w * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < p.length; i++) {
            final int c = p[i];
            bb.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
        }
        bb.flip();
        GL11.glTexImage2D(3553, 0, 6408, w, w, 0, 6408, 5121, bb);
        return id;
    }

    /**
     * Render thread: GL texture of the translucent water (0) or ice (1): the game's own tile with the colour and the opacity of each pixel (mip-mapped, repeating, one tile per block). The faces that use
     * it are lit with a plain white vertex colour, so colour x texture, blended with the texture's own alpha, is what the game draws. Until sampleLive has read the atlas: one flat texel of the
     * mean colour and opacity.
     */
    int glIdT(int idx) {
        int[] p = tpx[idx];
        final boolean flat = p == null;
        long key = 0;
        if (flat) {
            final int rgb = (idx == 0 ? waterRgb : iceRgb) & 0xFFFFFF;
            final int a = Math.round(Math.max(0f, Math.min(1f, idx == 0 ? waterA : iceA)) * 255f);
            key = ((long) rgb << 8) | a;
            if (tgl[idx] != 0 && tflat[idx] && tkey[idx] == key) return tgl[idx];
            p = new int[] {(a << 24) | rgb};
        } else if (tgl[idx] != 0 && !tflat[idx] && !tdirty[idx]) return tgl[idx];
        if (tgl[idx] == 0) tgl[idx] = GL11.glGenTextures();
        final int id = tgl[idx];
        GL11.glBindTexture(3553, id);
        final int w = (int) Math.round(Math.sqrt(p.length));
        final boolean pot = (w & (w - 1)) == 0;
        GL11.glTexParameteri(3553, 10242, 10497);
        GL11.glTexParameteri(3553, 10243, 10497);
        GL11.glTexParameteri(3553, 10240, 9728);               // nearest when magnified (blocky like the game)
        GL11.glTexParameteri(3553, 10241, pot ? 9987 : 9729);  // mip-mapped when minified
        int level = 0, cw = w;
        int[] cur = p;
        while (true) {
            final ByteBuffer bb = ByteBuffer.allocateDirect(cw * cw * 4).order(ByteOrder.nativeOrder());
            for (int i = 0; i < cur.length; i++) {
                final int c = cur[i];
                bb.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
            }
            bb.flip();
            GL11.glTexImage2D(3553, level, 6408, cw, cw, 0, 6408, 5121, bb);
            if (!pot || cw == 1) break;
            cur = downscale(cur, cw, 2);
            cw >>= 1;
            level++;
        }
        tflat[idx] = flat; tkey[idx] = key; tdirty[idx] = false;
        return id;
    }

    /**
     * Render thread: measure the water and ice tiles of the LIVE terrain atlas. Vanilla animates
     * the water tile (its colour and opacity differ from the static terrain.png), so the shade the
     * player actually sees only comes from the texture as it is in GL memory. Samples are averaged
     * over time so the LOD water uses the mean look of the animation.
     * The caller must save/restore the texture binding (glPushAttrib).
     */
    void sampleLive(Minecraft mc) {
        if (liveBroken || !ready || liveCount >= 12) return;       // 12 samples ~ 4 s of the animation is enough
        long now = System.currentTimeMillis();
        if (now - lastLive < 350) return;
        lastLive = now;
        try {
            int id = mc.p.b("/terrain.png");
            GL11.glBindTexture(3553, id);
            int w = GL11.glGetTexLevelParameteri(3553, 0, 4096);
            int h = GL11.glGetTexLevelParameteri(3553, 0, 4097);
            if (w < 16 || h != w) return;
            if ((long) w * h > 2048L * 2048L) {                      // huge HD atlas: a read-back would stall the frame
                liveBroken = true;
                return;
            }
            if (liveBuf == null || liveBuf.capacity() < w * h * 4)
                liveBuf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            liveBuf.clear();
            GL11.glGetTexImage(3553, 0, 6408, 5121, liveBuf);
            takeSample(w);
        } catch (Throwable t) {
            liveBroken = true;
            DBLog.log("[DistantBeta] live water sampling unavailable, using terrain.png values: " + t);
        }
    }

    /** One sample: the water and ice tiles of the atlas just read into liveBuf (w x w pixels) join the running mean, and become the translucent water's and ice's tiles. */
    private void takeSample(int w) {
        {
            int ts = w / 16;
            float[] ws = tileStats(w, ts, WATER);
            float[] is = tileStats(w, ts, ICE);
            float k = 1.0f / (liveCount + 1);                       // the mean of the samples so far (the animation's average, not its last moments)
            int wr = Math.round(((waterRgb >> 16) & 255) * (1 - k) + ws[0] * k);
            int wg = Math.round(((waterRgb >> 8) & 255) * (1 - k) + ws[1] * k);
            int wb = Math.round((waterRgb & 255) * (1 - k) + ws[2] * k);
            waterRgb = (wr << 16) | (wg << 8) | wb;
            waterA = waterA * (1 - k) + ws[3] * k;
            int ir = Math.round(((iceRgb >> 16) & 255) * (1 - k) + is[0] * k);
            int ig = Math.round(((iceRgb >> 8) & 255) * (1 - k) + is[1] * k);
            int ib = Math.round((iceRgb & 255) * (1 - k) + is[2] * k);
            iceRgb = (ir << 16) | (ig << 8) | ib;
            iceA = iceA * (1 - k) + is[3] * k;
            tpx[0] = matchMeans(tileArgb(w, ts, WATER), waterRgb, waterA);   // the translucent water and ice: this frame of the game's tiles, the water scaled to the mean of the samples
            tpx[1] = tileArgb(w, ts, ICE);
            tdirty[0] = tdirty[1] = true;
            liveCount++;
            if (liveCount == 12) {                                   // the final measurement (the mean of the samples): what the translucent water and ice are drawn from
                DBLog.log(String.format("[DistantBeta] live water: colour %d %d %d, opacity %.3f (over a dark floor it shows as about %d %d %d); ice: colour %d %d %d, opacity %.3f",
                    (waterRgb >> 16) & 255, (waterRgb >> 8) & 255, waterRgb & 255, waterA, Math.round(((waterRgb >> 16) & 255) * waterA), Math.round(((waterRgb >> 8) & 255) * waterA), Math.round((waterRgb & 255) * waterA),
                    (iceRgb >> 16) & 255, (iceRgb >> 8) & 255, iceRgb & 255, iceA));
            }
        }
    }

    /** {r, g, b, alpha 0..1} of a tile in the read-back atlas (alpha-weighted colour). */
    private float[] tileStats(int w, int ts, int tile) {
        int tx = (tile % 16) * ts, ty = (tile / 16) * ts;
        double sa = 0, sr = 0, sg = 0, sb = 0;
        for (int y = 0; y < ts; y++) {
            for (int x = 0; x < ts; x++) {
                int o = ((ty + y) * w + tx + x) * 4;
                int r = liveBuf.get(o) & 255, g = liveBuf.get(o + 1) & 255, b = liveBuf.get(o + 2) & 255, a = liveBuf.get(o + 3) & 255;
                double af = a / 255.0;
                sa += af; sr += r * af; sg += g * af; sb += b * af;
            }
        }
        if (sa < 0.001) return new float[] {(waterRgb >> 16) & 255, (waterRgb >> 8) & 255, waterRgb & 255, 0.5f};
        return new float[] {(float) (sr / sa), (float) (sg / sa), (float) (sb / sa), (float) (sa / (ts * ts))};
    }

    /** The ts x ts pixels of a tile in the read-back atlas, as ARGB. */
    private int[] tileArgb(int w, int ts, int tile) {
        final int tx = (tile % 16) * ts, ty = (tile / 16) * ts;
        final int[] out = new int[ts * ts];
        for (int y = 0; y < ts; y++) {
            for (int x = 0; x < ts; x++) {
                final int o = ((ty + y) * w + tx + x) * 4;
                out[y * ts + x] = ((liveBuf.get(o + 3) & 255) << 24) | ((liveBuf.get(o) & 255) << 16) | ((liveBuf.get(o + 1) & 255) << 8) | (liveBuf.get(o + 2) & 255);
            }
        }
        return out;
    }

    /**
     * Scales the colour and the opacity of a tile so that its mean (the colour weighted by opacity, and the opacity) is rgb / a: the blend of the tile over any floor then has the mean the samples
     * measured (colour x opacity is what the tile adds to the floor). No factor goes beyond 0.85 .. 1.18: one frame of the animation is never far from the mean.
     */
    static int[] matchMeans(int[] p, int rgb, float a) {
        double sa = 0, sr = 0, sg = 0, sb = 0;
        for (int c : p) {
            final double af = (c >>> 24) / 255.0;
            sa += af; sr += ((c >> 16) & 255) * af; sg += ((c >> 8) & 255) * af; sb += (c & 255) * af;
        }
        if (sa < 0.001) return p;
        final double ma = sa / p.length;
        final double fa = clampD(a / ma, 0.85, 1.18);
        final double fr = clampD(((rgb >> 16) & 255) / Math.max(sr / sa, 1.0), 0.85, 1.18), fg = clampD(((rgb >> 8) & 255) / Math.max(sg / sa, 1.0), 0.85, 1.18), fb = clampD((rgb & 255) / Math.max(sb / sa, 1.0), 0.85, 1.18);
        final int[] out = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            final int c = p[i];
            final int na = (int) Math.min(255, Math.round((c >>> 24) * fa));
            final int nr = (int) Math.min(255, Math.round(((c >> 16) & 255) * fr)), ng = (int) Math.min(255, Math.round(((c >> 8) & 255) * fg)), nb = (int) Math.min(255, Math.round((c & 255) * fb));
            out[i] = (na << 24) | (nr << 16) | (ng << 8) | nb;
        }
        return out;
    }

    private static double clampD(double v, double lo, double hi) { return v < lo ? lo : (v > hi ? hi : v); }

    private static byte[] readAll(InputStream in) throws IOException {
        if (in == null) throw new IOException("terrain.png not found");
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally { in.close(); }
    }
}
