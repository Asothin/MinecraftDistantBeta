import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/** The live tile of the animated textures: when the game's pixel array is trusted, how a tile is cut from the atlas, and the colour numbers made of it (also for a pack whose water is not the game's). */
public class AnimTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    /** One frame (ts x ts RGBA) of a made-up water animation: colour about (65,121,104), alpha about 0.57, brightness ripples that move from frame to frame and differ in mean. */
    static byte[] frame(int ts, int f) {
        byte[] b = new byte[ts * ts * 4];
        Random r = new Random(1000 + f);
        double phase = f * 0.37, level = 1.0 + 0.12 * Math.sin(f * 0.21);
        for (int y = 0; y < ts; y++) for (int x = 0; x < ts; x++) {
            double ripple = 1.0 + 0.35 * Math.sin(x * 0.7 + phase) * Math.cos(y * 0.5 - phase) + 0.1 * (r.nextDouble() - 0.5);
            int o = (y * ts + x) * 4;
            b[o] = (byte) Math.max(0, Math.min(255, 65 * level * ripple));
            b[o + 1] = (byte) Math.max(0, Math.min(255, 121 * level * ripple));
            b[o + 2] = (byte) Math.max(0, Math.min(255, 104 * level * ripple));
            b[o + 3] = (byte) Math.max(0, Math.min(255, 145 + 25 * Math.sin(x * 0.3 + phase)));
        }
        return b;
    }

    static double meanLum(byte[] px) {
        double s = 0; int n = px.length / 4;
        for (int i = 0; i < n; i++) s += 0.299 * (px[i * 4] & 255) + 0.587 * (px[i * 4 + 1] & 255) + 0.114 * (px[i * 4 + 2] & 255);
        return s / n;
    }

    static byte[] tile(int n, int r, int g, int b) {
        final byte[] t = new byte[n * n * 4];
        for (int i = 0; i < n * n; i++) { t[i * 4] = (byte) r; t[i * 4 + 1] = (byte) g; t[i * 4 + 2] = (byte) b; t[i * 4 + 3] = (byte) 255; }
        return t;
    }

    public static void main(String[] a) throws Exception {
        // ---- when the game's own pixel array is trusted
        check(!DBAnim.driven(10000, 0), "an array that never changed is not trusted");
        check(DBAnim.driven(10000, 9500) && DBAnim.driven(10000, 8600), "an array that changed a moment ago is trusted");
        check(!DBAnim.driven(10000, 8400), "an array that has not changed for 1.5 s is not trusted (OptiFine's custom_*.png textures, a paused game)");

        // ---- a tile cut from the atlas
        final int w = 64, ts = 4;                                  // 16 x 16 tiles of 4 x 4 pixels
        ByteBuffer atlas = ByteBuffer.allocateDirect(w * w * 4).order(ByteOrder.nativeOrder());
        for (int y = 0; y < w; y++) for (int x = 0; x < w; x++) { atlas.put((byte) x).put((byte) y).put((byte) 7).put((byte) 255); }
        atlas.clear();
        byte[] t = DBAnim.extractTile(atlas, w, 21);              // column 5, row 1: x 20..23, y 4..7
        boolean ok = t.length == ts * ts * 4;
        for (int y = 0; y < ts && ok; y++) for (int x = 0; x < ts; x++) { int o = (y * ts + x) * 4; ok &= (t[o] & 255) == 20 + x && (t[o + 1] & 255) == 4 + y && t[o + 2] == 7; }
        check(ok, "tile 21 of the atlas: its own pixels, top row first");
        byte[] last = DBAnim.extractTile(atlas, w, 255);
        check((last[0] & 255) == 60 && (last[1] & 255) == 60, "the last tile (255) too");

        // ---- the colour numbers, water (the game's array was never ticked: all zero = what the old code used for such a pack)
        final float p0 = 1.04f;                                     // pattern scale of the pack's still water tile
        DBAnim.A water = DBAnim.WATER;
        water.reset();
        water.fromAtlas = false;
        for (int i = 0; i < 100; i++) DBAnim.measure(water, new byte[32 * 32 * 4], p0, 0x65786A);
        check(Math.abs((water.tr * 2f) - 0.8f) < 0.01f && water.norm > 200f, "(old behaviour) the stale zero tile gave gain 0.8 and pattern scale " + water.norm + ": darker static water, a pattern that clips to 2.0");

        // ---- the same water read from the atlas: the pattern averages 1 (the LOD water keeps the colour measured from the atlas)
        water.reset();
        water.fromAtlas = true;
        double sumMul = 0, sumG = 0; int cnt = 0;
        for (int i = 0; i < 400; i++) {
            byte[] f = frame(32, i % 51);
            DBAnim.measure(water, f, p0, 0x65786A);
            if (i >= 300) {                                          // after the slow averages have settled
                // what the shader does per pixel: lum / 255 * norm * P  (P = p0: the vertex colour carries the pattern scale of tier 0); its mean over the tile is the colour factor
                sumMul += meanLum(f) / 255.0 * water.norm * p0;
                sumG += (water.tr * 2f); cnt++;
            }
        }
        double mul = sumMul / cnt;
        check(mul > 0.93 && mul < 1.07, "live pattern averages 1.0 of the baked colour (" + String.format("%.3f", mul) + ")");
        check(water.tilePx == 32 && water.ok, "tile size 32, animation on");
        check(sumG / cnt > 0.95 && sumG / cnt < 1.05, "static zone gain averages 1 (" + String.format("%.3f", sumG / cnt) + ")");
        check((water.tr * 2f) >= 0.8f && (water.tr * 2f) <= 1.25f, "gain stays in its range");

        // ---- lava / portal style (colour gain against the still tile's average): a tile that is twice as bright as the still one doubles the gain
        DBAnim.A lava = DBAnim.LAVA;
        lava.reset();
        byte[] bright = new byte[16 * 16 * 4];
        for (int i = 0; i < 256; i++) { bright[i * 4] = (byte) 200; bright[i * 4 + 1] = (byte) 100; bright[i * 4 + 2] = 40; bright[i * 4 + 3] = (byte) 255; }
        DBAnim.measure(lava, bright, 1f, 0x643214);              // still tile average (100, 50, 20)
        check(Math.abs((lava.tr * 2f) - 2f) < 0.01f && Math.abs((lava.tg * 2f) - 2f) < 0.01f && Math.abs((lava.tb * 2f) - 2f) < 0.01f && lava.ok, "lava gain 2 for a tile twice as bright as the still one");

        // ---- lava with its animation off still follows the brightness of the live tile (a still texture that pulses): the gain tracks the moment, up to the smoothing
        lava.reset();
        for (int i = 0; i < 30; i++) DBAnim.measure(lava, tile(16, 100, 50, 20), 1f, 0x643214);       // gain 1
        check(Math.abs(lava.tr * 2f - 1f) < 0.01f, "dim lava: gain 1 (" + String.format("%.3f", lava.tr * 2f) + ")");
        for (int i = 0; i < 30; i++) DBAnim.measure(lava, tile(16, 200, 100, 40), 1f, 0x643214);      // the lava next to the player gets brighter: gain 2
        check(Math.abs(lava.tr * 2f - 2f) < 0.01f && Math.abs(lava.tg * 2f - 2f) < 0.01f && Math.abs(lava.tb * 2f - 2f) < 0.01f, "bright lava: the gain follows (" + String.format("%.3f", lava.tr * 2f) + ")");
        check(DBAnim.LAVA.animate && DBAnim.WATER.animate, "animation defaults to on");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
