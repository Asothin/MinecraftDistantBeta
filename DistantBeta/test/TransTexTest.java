import java.lang.reflect.*;
import java.nio.*;
import java.util.*;

/**
 * The tiles of the translucent water and ice (build 85): read from the game's terrain atlas with the colour AND the opacity of every pixel (sampleLive / takeSample), a flat stand-in before that,
 * the water scaled to the mean of the samples (matchMeans), uploaded once per change (glIdT), with the mip chain.
 */
public class TransTexTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    static int argb(int a, int r, int g, int b) { return (a << 24) | (r << 16) | (g << 8) | b; }
    /** Equal within 1 per channel (the tile was scaled to the rounded mean). */
    static boolean near(int x, int y) { for (int s = 0; s < 32; s += 8) if (Math.abs(((x >>> s) & 255) - ((y >>> s) & 255)) > 1) return false; return true; }

    static void put(ByteBuffer bb, int w, int x, int y, int r, int g, int b, int a) {
        final int o = (y * w + x) * 4;
        bb.put(o, (byte) r); bb.put(o + 1, (byte) g); bb.put(o + 2, (byte) b); bb.put(o + 3, (byte) a);
    }

    /** Fills the atlas buffer: water tile (205, at 52,48) and ice tile (67, at 12,16) of 4 x 4 pixels. */
    static void atlas(ByteBuffer bb, int w, int[] waterLo, int[] waterHi, int nLo) {
        for (int i = 0; i < bb.capacity(); i++) bb.put(i, (byte) 0);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
            final int[] c = (y * 4 + x) < nLo ? waterLo : waterHi;
            put(bb, w, 52 + x, 48 + y, c[0], c[1], c[2], c[3]);
            if (x == 1 && y == 2) put(bb, w, 12 + x, 16 + y, 255, 255, 255, 160);      // the ice's white highlight
            else put(bb, w, 12 + x, 16 + y, 119, 169, 255, 160);
        }
    }

    static List<String> calls() { return new ArrayList<String>(org.lwjgl.opengl.GL11.calls); }
    static List<String> uploads() { final List<String> r = new ArrayList<String>(); for (String c : org.lwjgl.opengl.GL11.calls) if (c.startsWith("teximage")) r.add(c); return r; }
    static int count(String prefix) { int n = 0; for (String c : org.lwjgl.opengl.GL11.calls) if (c.startsWith(prefix)) n++; return n; }

    public static void main(String[] args) throws Exception {
        final DBTextures t = new DBTextures();
        t.waterRgb = 0x2A5EFF; t.waterA = 0.5f; t.iceRgb = 0x7DADFF; t.iceA = 0.625f;

        // ---- before the atlas is read: one flat texel of the mean colour and opacity, uploaded once
        org.lwjgl.opengl.GL11.reset();
        final int idW = t.glIdT(0);
        check(count("gentex") == 1 && uploads().equals(Arrays.asList("teximage 0 1 42,94,255,128")), "flat stand-in: one texel, the mean colour and opacity (" + uploads() + ")");
        org.lwjgl.opengl.GL11.reset();
        check(t.glIdT(0) == idW && org.lwjgl.opengl.GL11.calls.isEmpty(), "asked again: nothing is uploaded again");
        t.waterRgb = 0x305FFF;
        org.lwjgl.opengl.GL11.reset();
        check(t.glIdT(0) == idW && count("gentex") == 0 && uploads().equals(Arrays.asList("teximage 0 1 48,95,255,128")), "the mean changed: the stand-in is made again, in the same texture (" + uploads() + ")");
        t.waterRgb = 0x2A5EFF;

        // ---- the first sample of the atlas: the tiles with the colour and the opacity of every pixel
        final int w = 64, ts = 4;
        final Field bf = DBTextures.class.getDeclaredField("liveBuf"); bf.setAccessible(true);
        final ByteBuffer bb = ByteBuffer.allocateDirect(w * w * 4).order(ByteOrder.nativeOrder());
        bf.set(t, bb);
        final Method take = DBTextures.class.getDeclaredMethod("takeSample", int.class); take.setAccessible(true);
        final int[] calm = {38, 63, 255, 154}, high = {64, 114, 255, 196};
        atlas(bb, w, calm, high, 8);                          // the first half of the water's pixels calm, the second half highlights
        take.invoke(t, w);
        check(t.tpx[1] != null && t.tpx[1].length == 16, "the ice tile is a 4 x 4 tile");
        boolean iceOk = true;
        for (int i = 0; i < 16; i++) iceOk &= t.tpx[1][i] == (i == 2 * 4 + 1 ? argb(160, 255, 255, 255) : argb(160, 119, 169, 255));
        check(iceOk, "the ice tile is exactly the game's: its base pixels, its white highlight, every pixel 160 / 255 opaque");
        check(near(t.tpx[0][0], argb(154, 38, 63, 255)) && near(t.tpx[0][15], argb(196, 64, 114, 255)), "the water tile keeps its per-pixel colour and opacity (calm " + Integer.toHexString(t.tpx[0][0]) + ", highlight " + Integer.toHexString(t.tpx[0][15]) + ")");
        final float meanA = (8 * 154 + 8 * 196) / 16f / 255f;
        check(Math.abs(t.waterA - meanA) < 0.002f, "the opacity of the water is the tile's mean (" + t.waterA + " / " + meanA + ")");

        // ---- uploaded with its mip chain (4, 2, 1), once
        org.lwjgl.opengl.GL11.reset();
        final int idW2 = t.glIdT(0);
        check(idW2 == idW && count("gentex") == 0, "the same texture takes the tile");
        final List<String> up = uploads();
        check(up.size() == 3 && up.get(0).matches("teximage 0 4 3[78],6[234],255,15[34]") && up.get(1).startsWith("teximage 1 2 ") && up.get(2).startsWith("teximage 2 1 "), "the tile and its mip chain are uploaded (" + up + ")");
        org.lwjgl.opengl.GL11.reset();
        t.glIdT(0);
        check(org.lwjgl.opengl.GL11.calls.isEmpty(), "and not again until a new sample");
        org.lwjgl.opengl.GL11.reset();
        final int idI = t.glIdT(1);
        check(idI != idW && count("gentex") == 1 && uploads().get(0).equals("teximage 0 4 119,169,255,160"), "the ice has a texture of its own (" + uploads() + ")");

        // ---- the second sample: the animation has moved (more highlights); the water tile is scaled to the mean of the samples, the ice stays exact
        atlas(bb, w, calm, high, 4);
        take.invoke(t, w);
        final float meanA2 = (4 * 154 + 12 * 196) / 16f / 255f;
        check(Math.abs(t.waterA - (meanA + meanA2) / 2) < 0.002f, "the opacity is the mean of the two samples (" + t.waterA + " / " + (meanA + meanA2) / 2 + ")");
        double sa = 0, sr = 0, sg = 0; for (int c : t.tpx[0]) { final double af = (c >>> 24) / 255.0; sa += af; sr += ((c >> 16) & 255) * af; sg += ((c >> 8) & 255) * af; }
        check(Math.abs(sa / 16 - t.waterA) < 0.004 && Math.abs(sr / sa - ((t.waterRgb >> 16) & 255)) < 1.5 && Math.abs(sg / sa - ((t.waterRgb >> 8) & 255)) < 1.5, "the water tile's mean (opacity " + (sa / 16) + ", colour " + (sr / sa) + " " + (sg / sa) + ") is the measured mean (" + t.waterA + ", " + Integer.toHexString(t.waterRgb) + ")");
        org.lwjgl.opengl.GL11.reset();
        t.glIdT(0);
        check(uploads().size() == 3, "a new sample: the tile is uploaded again");

        // ---- matchMeans
        final int[] p = new int[16];
        for (int i = 0; i < 16; i++) p[i] = i < 8 ? argb(150, 40, 60, 255) : argb(200, 60, 110, 255);
        final int[] q = DBTextures.matchMeans(p, 0x2F5FFF, 0.72f);         // the mean opacity 0.686 -> 0.72, the colour (51 89) -> (47 95)
        double qa = 0, qr = 0, qg = 0; for (int c : q) { final double af = (c >>> 24) / 255.0; qa += af; qr += ((c >> 16) & 255) * af; qg += ((c >> 8) & 255) * af; }
        check(Math.abs(qa / 16 - 0.72) < 0.004 && Math.abs(qr / qa - 47) < 1.5 && Math.abs(qg / qa - 95) < 1.5, "matchMeans reaches the target mean (opacity " + (qa / 16) + ", colour " + (qr / qa) + " " + (qg / qa) + ")");
        check(Arrays.equals(DBTextures.matchMeans(new int[] {0, 0}, 0x2A64FF, 0.5f), new int[] {0, 0}), "a tile with no opacity at all is left alone");
        final int[] far = DBTextures.matchMeans(p, 0x2A64FF, 0.2f);
        check(((far[0] >>> 24) & 255) >= Math.round(150 * 0.85) - 1, "a target far from the tile is limited (the opacity of a pixel only drops to 0.85 of its own: " + (far[0] >>> 24) + ")");

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
