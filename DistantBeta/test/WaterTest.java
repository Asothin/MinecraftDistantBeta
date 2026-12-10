import java.io.File;

/**
 * The distant water's colour for texture packs with bright water. The water tile of the pack's terrain.png can be a placeholder (the pack's own animation replaces it in the game) with a
 * far stronger brightness pattern than real water; vertex colour x pattern scale must not clip the water colour to grey.
 * run: WaterTest workdir [label]   (classpath: a directory with the pack's terrain.png in front of the game's)
 */
public class WaterTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    static int rgb(float r, float g, float b) { return (Math.round(r) << 16) | (Math.round(g) << 8) | Math.round(b); }

    /** What the player sees as the average colour of a distant water face: vertex colour (fit) x pattern texel average (255 / P in the texture, 1 / P as a factor). */
    static float[] shown(int composite, float p) {
        final int v = DBManager.fit(composite, p);
        return new float[] {((v >> 16) & 255) / p, ((v >> 8) & 255) / p, (v & 255) / p};
    }

    public static void main(String[] a) throws Exception {
        final String label = a.length > 1 ? a[1] : "?";
        DBTextures tx = new DBTextures();
        tx.begin(null, new File(a[0], "texcache_" + label));
        for (int i = 0; i < 400 && !tx.ready; i++) Thread.sleep(50);
        check(tx.ready, label + ": textures built");
        if (!tx.ready) { System.out.println("FAILED"); System.exit(1); }

        final int ts = (int) Math.sqrt(tx.px[DBTextures.WATER][0].length);
        System.out.println(label + ": water tile " + ts + "px, P = " + java.util.Arrays.toString(tx.P[DBTextures.WATER]) + ", ice P = " + java.util.Arrays.toString(tx.P[DBTextures.ICE]));

        // the pattern is limited, and still averages 1 / P of its brightest texel (the colour it is multiplied by stays the average colour)
        for (int k = 0; k < DBTextures.TIERS; k++) {
            check(tx.P[DBTextures.WATER][k] <= DBTextures.WATER_PATTERN_MAX + 1e-4f, label + ": water P tier " + k + " <= " + DBTextures.WATER_PATTERN_MAX + " (" + tx.P[DBTextures.WATER][k] + ")");
            check(tx.P[DBTextures.WATER][k] >= 1f - 1e-4f, label + ": water P tier " + k + " >= 1");
            final int[] p = tx.px[DBTextures.WATER][k];
            double s = 0;
            for (int c : p) s += c & 255;
            final double mean = s / p.length / 255.0;
            check(Math.abs(mean * tx.P[DBTextures.WATER][k] - 1.0) < 0.02, label + ": tier " + k + " pattern x P averages 1 (" + (mean * tx.P[DBTextures.WATER][k]) + ")");
        }

        // fit: keeps the hue and never darkens, scale clips channel by channel
        check(DBManager.fit(rgb(40, 60, 80), 1.2f) == DBManager.scale(rgb(40, 60, 80), 1.2f), "fit = scale when nothing clips");
        final int bright = rgb(105, 205, 193);
        final int fitted = DBManager.fit(bright, 1.5f), scaled = DBManager.scale(bright, 1.5f);
        final float[] fr = {((fitted >> 16) & 255), ((fitted >> 8) & 255), (fitted & 255)};
        check((int) fr[1] == 255 || (int) fr[1] == 254, "fit brings the brightest channel to white (" + fr[1] + ")");
        check(Math.abs(fr[0] / fr[1] - 105f / 205f) < 0.01 && Math.abs(fr[2] / fr[1] - 193f / 205f) < 0.01, "fit keeps the channel ratios");
        check(((scaled >> 8) & 255) == 255 && (scaled & 255) == 255, "scale clips the channels separately (the old behaviour: grey)");
        check(DBManager.fit(0, 3f) == 0, "fit of black");

        // distant water over several floors with the water colour of the two DokuCraft packs and vanilla's: the colour the player sees is the composite
        final int[][] waters = {{rgb(78, 217, 234), 564}, {rgb(65, 121, 104), 569}, {rgb(42, 94, 255), 542}};
        final String[] wn = {"DokuCraft High", "DokuCraft Dark", "vanilla"};
        final int[][] floors = {{130, 120, 80}, {200, 190, 140}, {90, 90, 90}, {60, 60, 60}, {255, 255, 255}};
        for (int w = 0; w < waters.length; w++) {
            final int wc = waters[w][0];
            final float wa = waters[w][1] / 1000f;
            float worst = 0;
            for (int[] fl : floors) {
                final float cr = ((wc >> 16) & 255) * wa + fl[0] * (1 - wa), cg = ((wc >> 8) & 255) * wa + fl[1] * (1 - wa), cb = (wc & 255) * wa + fl[2] * (1 - wa);
                final int comp = rgb(cr, cg, cb);
                for (int k = 0; k < DBTextures.TIERS; k++) {
                    final float[] sh = shown(comp, tx.P[DBTextures.WATER][k]);
                    // hue: ratios of the shown colour against the composite
                    final float scaleR = sh[0] / Math.max(1, ((comp >> 16) & 255)), scaleG = sh[1] / Math.max(1, ((comp >> 8) & 255)), scaleB = sh[2] / Math.max(1, (comp & 255));
                    final float spread = Math.max(scaleR, Math.max(scaleG, scaleB)) - Math.min(scaleR, Math.min(scaleG, scaleB));
                    worst = Math.max(worst, spread);
                    if (fl[0] < 250) check(Math.min(scaleR, Math.min(scaleG, scaleB)) > 0.88, label + ": " + wn[w] + " over floor " + java.util.Arrays.toString(fl) + " tier " + k + " keeps >= 88% of its brightness (" + scaleR + " " + scaleG + " " + scaleB + ")");
                    check(spread < 0.03, label + ": " + wn[w] + " over floor " + java.util.Arrays.toString(fl) + " tier " + k + " keeps its hue (" + scaleR + " " + scaleG + " " + scaleB + ")");
                }
            }
            System.out.println(label + ": " + wn[w] + " worst hue spread " + worst);
        }

        // ice: the vertex colour holds half of P (P <= 2), the draw doubles it. The limit of a channel is vanilla's (255 / P) up to vanilla's opacity and white from 0.86
        for (int k = 0; k < DBTextures.TIERS; k++) {
            final float p = tx.P[DBTextures.ICE][k];
            check(p >= 1f - 1e-4f && p <= DBTextures.ICE_PATTERN_MAX + 1e-4f, label + ": ice P tier " + k + " in 1.." + DBTextures.ICE_PATTERN_MAX + " (" + p + ")");
            final int[] px = tx.px[DBTextures.ICE][k];
            double s = 0;
            for (int c : px) s += c & 255;
            check(Math.abs(s / px.length / 255.0 * p - 1.0) < 0.02, label + ": ice tier " + k + " pattern x P averages 1");
        }
        {
            final int[] r1 = {DBManager.iceLimit(rgb(100, 180, 250), 1.5f, 0.624f)};
            check(r1[0] == rgb(100, 170, 170), "iceLimit at vanilla's opacity cuts at 255 / P (" + Integer.toHexString(r1[0]) + ")");
            check(DBManager.iceLimit(rgb(100, 180, 250), 1.5f, 0.5f) == rgb(100, 170, 170), "more translucent ice keeps vanilla's limit");
            check(DBManager.iceLimit(rgb(100, 180, 250), 1.5f, 0.86f) == rgb(100, 180, 250), "opaque ice is not cut");
            check(DBManager.iceLimit(rgb(100, 180, 250), 1.5f, 0.95f) == rgb(100, 180, 250), "more opaque ice is not cut");
            final int mid = DBManager.iceLimit(rgb(100, 250, 250), 1.5f, 0.74f);
            check(((mid >> 8) & 255) > 170 && ((mid >> 8) & 255) < 250, "in between the limit is in between (" + ((mid >> 8) & 255) + ")");
            check(DBManager.iceLimit(rgb(100, 180, 250), 1.01f, 0.7f) == rgb(100, 180, 250), "flat ice pattern: nothing to cut (High / Dark packs)");

            final int ic = tx.iceRgb, wc = tx.waterRgb;
            final float ia = tx.iceA, wa = tx.waterA;
            float worstBlue = 1f;
            for (int[] fl : floors) {
                float[] comp = new float[3];
                for (int c = 0; c < 3; c++) {
                    final int sh = 16 - 8 * c;
                    final float inner = ((wc >> sh) & 255) * wa * 0.4f + fl[c] * (1 - wa);
                    comp[c] = ((ic >> sh) & 255) * ia + inner * (1 - ia);
                }
                final int compRgb = rgb(comp[0], comp[1], comp[2]);
                for (int k = 0; k < DBTextures.TIERS; k++) {
                    final float p = tx.P[DBTextures.ICE][k];
                    final int v = DBManager.scale(DBManager.iceLimit(compRgb, p, ia), p * 0.5f);     // what the mesh holds
                    final float[] shown = {((v >> 16) & 255) * 2 / p, ((v >> 8) & 255) * 2 / p, (v & 255) * 2 / p};
                    final int old = DBManager.scale(compRgb, p);                                   // build 67 / 68: vertex = composite x P, each channel cut at white; shown = vertex / P
                    for (int c = 0; c < 3; c++) {
                        final int sh = 16 - 8 * c;
                        final float comp1 = (compRgb >> sh) & 255, oldShown = ((old >> sh) & 255) / p;
                        // never above the composite, and never above white after the draw's doubling
                        check(shown[c] <= comp1 + 2.5f, label + ": ice channel " + c + " shown " + shown[c] + " <= composite " + comp1);
                        check(((v >> sh) & 255) <= 255, "vertex colour holds");
                        if (Math.abs(ia - 0.624f) < 0.01f)
                            check(Math.abs(shown[c] - oldShown) <= 2.5f, label + ": vanilla-opacity ice is what it was (" + shown[c] + " vs " + oldShown + ", tier " + k + ")");
                        if (ia >= 0.86f && k == 0)
                            check(Math.abs(shown[c] - comp1) <= 2.5f + 0.01f * comp1, label + ": opaque ice shows its composite (" + shown[c] + " vs " + comp1 + ")");
                    }
                    if (k == 0) worstBlue = Math.min(worstBlue, shown[2] / Math.max(1, (compRgb & 255)));
                }
            }
            System.out.println(label + ": ice " + Integer.toHexString(ic) + " alpha " + ia + ", blue shown / composite at tier 0 >= " + worstBlue);
        }

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILED");
        System.exit(fail == 0 ? 0 : 1);
    }
}
