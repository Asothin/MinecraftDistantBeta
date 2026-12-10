import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

/**
 * Distant glass keeps its outline (build 87). The glass tile's frame is one pixel wide; mip-maps and the smaller texture tiers that average it with the clear pane around it drop it below the alpha
 * test and the outline of far glass breaks up into dots. The glass chain (DBTextures.glassLevel, used for the tiers and by glId) keeps the frame one texel wide and opaque.
 * The test uploads the glass texture of each tier through the recording GL stand-in and looks at a wall of glass at screen scales of 32 down to 2 pixels per block (trilinear, wrapped, alpha test > 0.5):
 * the share of the block outline that is drawn, and of the pane. It also does it for the old chain (the plain averages), which must fail (the self test).
 * Build 108: glass is never gone. Below 4 pixels per block (and for surfaces seen edge-on, where the mip level follows the squeezed side) the smallest levels are a pale pane above the alpha test.
 * Run: GlassMipTest dir   (writes /tmp/glass_sim_new.png and /tmp/glass_sim_old.png)
 */
public class GlassMipTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    /** The levels of a texture: level -> {w, rgba bytes as ints a,r,g,b}. */
    static int[][] chainFromGl(DBTextures t, int type, int tier) {
        org.lwjgl.opengl.GL11.reset();
        t.glId(type, tier);
        final int n = org.lwjgl.opengl.GL11.texLevels.size();
        final int[][] out = new int[n][];
        for (int i = 0; i < n; i++) {
            final int w = org.lwjgl.opengl.GL11.texLevels.get(i)[1];
            final byte[] b = org.lwjgl.opengl.GL11.texBytes.get(i);
            final int[] p = new int[w * w];
            for (int j = 0; j < p.length; j++) p[j] = ((b[j * 4 + 3] & 255) << 24) | ((b[j * 4] & 255) << 16) | ((b[j * 4 + 1] & 255) << 8) | (b[j * 4 + 2] & 255);
            out[i] = p;
        }
        return out;
    }

    /** The old chain: the tier's base is the plain downscale of the full tile, every level the opacity-weighted average of the one before. */
    static int[][] oldChain(int[] full, int ts, int tier) {
        int w = Math.min(1 << tier, ts) == 1 && tier == 0 ? ts : ts / Math.min(1 << tier, ts);
        int[] cur = tier == 0 ? full : DBTextures.downscale(full, ts, Math.min(1 << tier, ts));
        final List<int[]> l = new ArrayList<int[]>();
        int cw = w;
        while (true) { l.add(cur); if (cw == 1) break; cur = DBTextures.downscaleA(cur, cw, 2); cw >>= 1; }
        return l.toArray(new int[0][]);
    }

    static int texel(int[] p, int w, int x, int y) { x = ((x % w) + w) % w; y = ((y % w) + w) % w; return p[y * w + x]; }

    /** Bilinear sample (wrapped) of a level at texture coordinates u, v in 0..1 (one tile): {a, r, g, b} as floats 0..255. */
    static float[] bilinear(int[] p, int w, double u, double v) {
        final double x = u * w - 0.5, y = v * w - 0.5;
        final int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        final double fx = x - x0, fy = y - y0;
        final float[] r = new float[4];
        for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) {
            final double wt = (i == 0 ? 1 - fx : fx) * (j == 0 ? 1 - fy : fy);
            final int c = texel(p, w, x0 + i, y0 + j);
            r[0] += wt * (c >>> 24); r[1] += wt * ((c >> 16) & 255); r[2] += wt * ((c >> 8) & 255); r[3] += wt * (c & 255);
        }
        return r;
    }

    static float[] trilinear(int[][] chain, double u, double v, double lod) {
        final int top = chain.length - 1;
        if (lod <= 0) {                                           // magnified: the game's setting is nearest (blocky like the game)
            final int w0 = (int) Math.round(Math.sqrt(chain[0].length));
            final int c = texel(chain[0], w0, (int) Math.floor(u * w0), (int) Math.floor(v * w0));
            return new float[] {c >>> 24, (c >> 16) & 255, (c >> 8) & 255, c & 255};
        }
        lod = Math.max(0, Math.min(top, lod));
        final int l0 = (int) Math.floor(lod), l1 = Math.min(top, l0 + 1);
        final double f = lod - l0;
        final float[] a = bilinear(chain[l0], (int) Math.round(Math.sqrt(chain[l0].length)), u, v), b = bilinear(chain[l1], (int) Math.round(Math.sqrt(chain[l1].length)), u, v);
        final float[] r = new float[4];
        for (int i = 0; i < 4; i++) r[i] = (float) (a[i] * (1 - f) + b[i] * f);
        return r;
    }

    /** Draws 4 x 4 blocks of glass at s pixels per block; returns {share of outline pixels drawn, share of pane pixels drawn} and paints into img at (ox, oy). */
    static double[] wall(int[][] chain, int s, BufferedImage img, int ox, int oy) {
        final int base = (int) Math.round(Math.sqrt(chain[0].length));
        final double lod = Math.log((double) base / s) / Math.log(2);
        final int n = 4 * s;
        int edge = 0, edgeOn = 0, pane = 0, paneOn = 0;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                final double u = ((x + 0.5) / s) % 1.0, v = ((y + 0.5) / s) % 1.0;
                final float[] c = trilinear(chain, u, v, lod);
                final boolean on = c[0] / 255.0 > 0.5;
                final boolean isEdge = (x % s == 0) || (y % s == 0) || (x % s == s - 1) || (y % s == s - 1);
                if (s >= 3) { if (isEdge) { edge++; if (on) edgeOn++; } else { pane++; if (on) paneOn++; } }
                if (img != null && ox + x < img.getWidth() && oy + y < img.getHeight()) img.setRGB(ox + x, oy + y, on ? (((int) c[1]) << 16) | (((int) c[2]) << 8) | (int) c[3] : 0xDDD39A);
            }
        }
        return new double[] {edge == 0 ? 1 : (double) edgeOn / edge, pane == 0 ? 0 : (double) paneOn / pane};
    }

    public static void main(String[] a) throws Exception {
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        final DBTextures t = mod_DistantBeta.tex;
        final int[] full = t.px[DBTextures.GLASS][0];
        final int ts = (int) Math.round(Math.sqrt(full.length));
        System.out.println("glass tile " + ts + "px");
        final int[] scales = {32, 24, 16, 12, 10, 8, 6, 5, 4, 3, 2};
        final BufferedImage imgNew = new BufferedImage(scales.length * 140, 3 * 140, BufferedImage.TYPE_INT_RGB), imgOld = new BufferedImage(scales.length * 140, 3 * 140, BufferedImage.TYPE_INT_RGB);
        java.util.Arrays.fill(((java.awt.image.DataBufferInt) imgNew.getRaster().getDataBuffer()).getData(), 0x888888);
        java.util.Arrays.fill(((java.awt.image.DataBufferInt) imgOld.getRaster().getDataBuffer()).getData(), 0x888888);
        double worstNewEdge = 1, worstOldEdge = 1, worstNewPane = 0;
        final int[][][] chains = new int[DBTextures.TIERS][][];
        for (int tier = 0; tier < DBTextures.TIERS; tier++) {
            final int[][] nw = chains[tier] = chainFromGl(t, DBTextures.GLASS, tier), od = oldChain(full, ts, tier);
            final int base = (int) Math.round(Math.sqrt(nw[0].length));
            check(nw.length == od.length, "tier " + tier + ": " + nw.length + " levels, base " + base + " px, like the old chain");
            for (int si = 0; si < scales.length; si++) {
                final int s = scales[si];
                if (s * 2 < base / 2 || s > base * 2) continue;                     // the scales this tier is for: from about twice its size down to a quarter
                final double[] rn = wall(nw, s, imgNew, si * 140, tier * 140), ro = wall(od, s, imgOld, si * 140, tier * 140);
                System.out.printf("tier %d (%2d px) at %2d px per block: outline drawn new %.2f old %.2f, pane drawn new %.2f old %.2f%n", tier, base, s, rn[0], ro[0], rn[1], ro[1]);
                if (s >= 4 && s <= base) { worstNewEdge = Math.min(worstNewEdge, rn[0]); worstOldEdge = Math.min(worstOldEdge, ro[0]); worstNewPane = Math.max(worstNewPane, rn[1]); }
            }
        }
        javax.imageio.ImageIO.write(imgNew, "png", new File("/tmp/glass_sim_new.png"));
        javax.imageio.ImageIO.write(imgOld, "png", new File("/tmp/glass_sim_old.png"));
        check(worstNewEdge >= 0.8, "the outline is drawn (" + String.format("%.2f", worstNewEdge) + " at the worst: the game's own tile has gaps in its frame) from the tile's own size down to 4 pixels per block");
        check(worstNewPane <= 0.35, "the pane stays clear (" + String.format("%.2f", worstNewPane) + " drawn at the most)");
        check(worstOldEdge < 0.7, "self test: the old chain loses the outline (" + String.format("%.2f", worstOldEdge) + ")");

        // far glass: a block of 2 or 1 pixels (3 is the transition: the pane is partly drawn), and a surface seen edge-on (the mip level is the squeezed side's: far down the chain) is drawn, whatever the tier
        for (int tier = 0; tier < DBTextures.TIERS; tier++) {
            final int[][] ch = chains[tier], od = oldChain(full, ts, tier);
            final int base = (int) Math.round(Math.sqrt(ch[0].length));
            for (double lod : new double[] {2.9, 3, 3.5, 4, 5, 7, 12}) {
                if (lod <= Math.log((double) base) / Math.log(2) - 1) continue;                   // only the levels below 4 texels, with the transition to them
                int on = 0, onOld = 0, n = 0;
                for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) {
                    final double u = (i + 0.5) / 16, v = (j + 0.5) / 16;
                    n++;
                    if (trilinear(ch, u, v, lod)[0] / 255.0 > 0.5) on++;
                    if (trilinear(od, u, v, lod)[0] / 255.0 > 0.5) onOld++;
                }
                final boolean deep = lod >= 3.5 + Math.log((double) base / 16) / Math.log(2);
                if (deep) check(on == n, "tier " + tier + ", mip level " + lod + ": the glass is drawn (" + on + " of " + n + " samples)");
                if (deep && tier == 0) check(onOld == 0, "self test: the old chain draws nothing there (" + onOld + " of " + n + ")");
            }
        }
        for (int s : new int[] {2, 1}) {
            final int base = (int) Math.round(Math.sqrt(chains[0][0].length));
            final double lod = Math.log((double) base / s) / Math.log(2);
            int on = 0, n = 0;
            for (int y = 0; y < 4 * s; y++) for (int x = 0; x < 4 * s; x++) { n++; if (trilinear(chains[0], ((x + 0.5) / s) % 1.0, ((y + 0.5) / s) % 1.0, lod)[0] / 255.0 > 0.5) on++; }
            check(on >= n * 0.99, "a wall of glass at " + s + " px per block is drawn: " + on + " of " + n + " pixels");
        }

        // the data: the frame is opaque all the way round at every level of 4 texels or more, the two smallest levels are faint, the full tile is untouched
        final int[][] c0 = chains[0];
        boolean same = Arrays.equals(c0[0], full);
        check(same, "tier 0 level 0 is the game's tile");
        for (int lv = 1; lv < c0.length; lv++) {
            final int w = (int) Math.round(Math.sqrt(c0[lv].length));
            boolean ring = true, pane = true;
            for (int i = 0; i < w; i++) for (int j = 0; j < w; j++) {
                final int al = c0[lv][j * w + i] >>> 24;
                final boolean onRing = i == 0 || j == 0 || i == w - 1 || j == w - 1;
                if (w >= 4) { if (onRing && al != 255) ring = false; if (!onRing && al > 127) pane = false; }
                else if (al <= 127) { ring = false; }
            }
            check(w >= 4 ? ring && pane : ring, "level " + lv + " (" + w + " px): " + (w >= 4 ? "frame opaque, pane clear" : "drawn (above the alpha test), not a hole"));
        }
        for (int tier = 1; tier < DBTextures.TIERS; tier++) {
            final int[] p = t.px[DBTextures.GLASS][tier];
            final int w = (int) Math.round(Math.sqrt(p.length));
            boolean ring = true;
            for (int i = 0; i < w && w >= 4; i++) { if ((p[i] >>> 24) != 255 || (p[(w - 1) * w + i] >>> 24) != 255 || (p[i * w] >>> 24) != 255 || (p[i * w + w - 1] >>> 24) != 255) ring = false; }
            check(ring, "tier " + tier + " (" + w + " px) keeps an opaque frame");
        }
        // other cut-out tiles are unchanged (sugar cane, a sapling, a door): the plain tiers
        for (int ty : new int[] {73, 15, 97}) {
            final int[] f = t.px[ty][0];
            final int[] want = DBTextures.downscale(f, ts, Math.min(2, ts));
            check(Arrays.equals(t.px[ty][1], want), "tile " + ty + ": tier 1 is still the plain downscale");
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        System.exit(fail == 0 ? 0 : 1);
    }
}
