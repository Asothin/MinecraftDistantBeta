/** Fog Start: the slider reaches the live value, and the start handed to GL and to the shader is always short of the end. */
public class FogTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    public static void main(String[] a) throws Exception {
        // the slider -> apply -> live static
        DBGui.Draft d = new DBGui.Draft();
        DBGui.Page p = new DBGui.Page(1, null, d); p.c = 427; p.d = 240; p.b();
        DBGui.Slider fs = (DBGui.Slider) p.items.get(8);
        check(fs.e.startsWith("Fog Start: "), "item 8 is Fog Start: " + fs.e);
        float last = -1f;
        for (int off : new int[] {0, 20, 40, 75, 120, 142}) {
            fs.c(null, fs.c + 4 + off, fs.d + 5); fs.a(0, 0);
            d.apply();
            final float live = mod_DistantBeta.fogStart;
            check(live == Float.parseFloat(d.po.getProperty("fogStart")), "live fogStart follows the draft at " + off + ": " + live);
            check(off == 0 ? mod_DistantBeta.lodFogOff() : (!mod_DistantBeta.lodFogOff() && live > last), "off only at 0, rising: " + live);
            last = live;
        }
        // the start that goes to the fog
        check(Math.abs(fogStartAt(256f, 640f, 1.5f) - 384f) < 1e-3, "Far, default: 384");
        check(Math.abs(fogStartAt(256f, 640f, 0.1f) - 25.6f) < 1e-3, "Far, 0.1: 25.6");
        check(Math.abs(fogStartAt(64f, 640f, 1.5f) - 96f) < 1e-3, "Short, default: 96");
        check(fogStartAt(256f, 640f, 10f) == 639f, "start past the end: one block short of it (" + fogStartAt(256f, 640f, 10f) + ")");
        check(fogStartAt(256f, 128f, 1.5f) == 127f, "a small radius: start 127 for end 128");
        check(fogStartAt(256f, 0.5f, 1.5f) == 0f, "end below one block: start 0");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }

    static float fogStartAt(float vr, float end, float fogStart) {
        mod_DistantBeta.fogStart = fogStart;
        return mod_DistantBeta.fogStartAt(vr, end);
    }
}
