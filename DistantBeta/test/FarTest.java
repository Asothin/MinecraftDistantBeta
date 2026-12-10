import java.lang.reflect.*;
import java.util.*;

/** Far plane options: config defaults / parsing in both files, and the far plane maths. */
public class FarTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static Object call(String name, Class<?>[] types, Object... args) throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod(name, types); m.setAccessible(true); return m.invoke(null, args); }
    static void dim(Properties p, boolean ne) throws Exception { if (!ne) call("parseGlobal", new Class[] {Properties.class}, p); call("parseDim", new Class[] {Properties.class, boolean.class}, p, ne); }
    static String gtext() throws Exception { return (String) call("settingsText", new Class[] {boolean.class, boolean.class}, false, true); }
    static String text(boolean ne) throws Exception { return (String) call("dimText", new Class[] {boolean.class}, ne); }
    static Properties props(String... kv) { Properties p = new Properties(); for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]); return p; }
    static Properties parse(String s) throws Exception { Properties p = new Properties(); p.load(new java.io.StringReader(s)); return p; }

    public static void main(String[] a) throws Exception {
        for (boolean ne : new boolean[] {false, true}) {
            String f = ne ? "Nether" : "Overworld";
            dim(new Properties(), ne);
            String t = text(ne);
            check(mod_DistantBeta.renderSkyAtAllDistances && t.contains("\nrenderSkyAtAllDistances=true\n"), f + " renderSkyAtAllDistances defaults to true and is in the file");
            if (!ne) {
            check(mod_DistantBeta.disableFarPlane && mod_DistantBeta.farPlaneDistanceModifier == 1f && mod_DistantBeta.farPlaneFloor == 0f, f + " defaults: true, 1, 0");
                check(gtext().contains("\ndisableFarPlane=true\n") && gtext().contains("\nfarPlaneDistanceModifier=1.0\n") && gtext().contains("\nfarPlaneFloor=0.0\n") && !t.contains("disableFarPlane") && !t.contains("farPlane"), f + " the three options are in DistantBeta.properties only");
                dim(props("disableFarPlane", "true", "farPlaneDistanceModifier", "2.5", "farPlaneFloor", "700"), false);
                check(mod_DistantBeta.disableFarPlane && mod_DistantBeta.farPlaneDistanceModifier == 2.5f && mod_DistantBeta.farPlaneFloor == 700f, f + " values parse");
                dim(parse(gtext()), ne);                                                         // a file we wrote reads back
                check(mod_DistantBeta.disableFarPlane && mod_DistantBeta.farPlaneDistanceModifier == 2.5f && mod_DistantBeta.farPlaneFloor == 700f, f + " round trip");
            }
            dim(new Properties(), ne);
            check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_FAR && text(ne).contains("\nskyFog=far\n") && text(ne).contains("\nskyFogEnd=1.0\n"), f + " skyFog=far and skyFogEnd=1.0 are the defaults and in the file");
            dim(props("skyFog", "vanilla"), ne);
            check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_VANILLA && text(ne).contains("\nskyFog=vanilla\n"), f + " skyFog=vanilla");
            dim(props("skyFog", " FAR "), ne);
            check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_FAR, f + " skyFog is not case sensitive");
            dim(props("skyFog", "custom", "skyFogEnd", "1.5"), ne);
            check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_MUL && mod_DistantBeta.skyFogMul == 1.5f, f + " skyFog=custom uses skyFogEnd=1.5 as a multiplier");
            dim(parse(text(ne)), ne);
            check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_MUL && mod_DistantBeta.skyFogMul == 1.5f, f + " skyFog / skyFogEnd round trip");
            for (String sel : new String[] {"far", "vanilla"}) {
                dim(props("skyFog", sel, "skyFogEnd", "3"), ne);
                check(mod_DistantBeta.skyFogMode == (sel.equals("far") ? mod_DistantBeta.SKY_FAR : mod_DistantBeta.SKY_VANILLA) && text(ne).contains("\nskyFogEnd=3.0\n"), f + " skyFog=" + sel + " ignores skyFogEnd, but keeps its value in the file");
            }
            for (String off : new String[] {"0", "0.0", "-5"}) {
                dim(props("skyFog", "custom", "skyFogEnd", off), ne);
                check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_OFF && text(ne).contains("\nskyFog=custom\n") && text(ne).contains("\nskyFogEnd=0\n"), f + " custom skyFogEnd=" + off + " is off");
                dim(props("skyFog", "far", "skyFogEnd", off), ne);
                check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_FAR, f + " far with skyFogEnd=" + off + " stays far");
            }
            for (String bad : new String[] {"abc", "", "NaN", "custom2"}) {
                dim(props("skyFog", bad), ne);
                check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_FAR, f + " skyFog=" + bad + " counts as the default, far");
            }
            for (String bad : new String[] {"abc", "", "NaN"}) {
                dim(props("skyFog", "custom", "skyFogEnd", bad), ne);
                check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_MUL && mod_DistantBeta.skyFogMul == 1f, f + " custom skyFogEnd=" + bad + " counts as 1.0");
            }
            dim(props("skyFog", "custom", "skyFogEnd", "5000"), ne);
            check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_MUL && mod_DistantBeta.skyFogMul == 3f, f + " skyFogEnd=5000 -> 3");
            dim(props("renderSkyAtAllDistances", "true"), ne);
            check(mod_DistantBeta.renderSkyAtAllDistances, f + " renderSkyAtAllDistances parses");
            dim(parse(text(ne)), ne);
            check(mod_DistantBeta.renderSkyAtAllDistances, f + " renderSkyAtAllDistances round trip");
            check(mod_DistantBeta.skyFloor() == DBFarPlane.SKY_FLOOR, f + " sky raises the floor to " + DBFarPlane.SKY_FLOOR);
            mod_DistantBeta.farPlaneFloor = 900f;
            check(mod_DistantBeta.skyFloor() == 900f, f + " a larger farPlaneFloor stays");
            mod_DistantBeta.renderSkyAtAllDistances = false;
            check(mod_DistantBeta.skyFloor() == 900f, f + " sky off: floor is farPlaneFloor");
            check(DBFarPlane.compute(64f, false, 1f, DBFarPlane.SKY_FLOOR) == 640f, "Tiny (far plane 64) with the sky: 640");
            check(DBFarPlane.compute(512f, false, 1f, DBFarPlane.SKY_FLOOR) == 640f, "Normal (512) with the sky: 640");
            check(DBFarPlane.compute(1024f, false, 1f, DBFarPlane.SKY_FLOOR) == 1024f, "a far plane already beyond the sky is kept");
            dim(props("farPlaneDistanceModifier", "0.3", "farPlaneFloor", "-50"), false);
            check(mod_DistantBeta.farPlaneDistanceModifier == 1f && mod_DistantBeta.farPlaneFloor == 0f, f + " modifier below 1 counts as 1, negative floor as 0");
            dim(props("farPlaneDistanceModifier", "abc".equals("x") ? "" : "NaN"), false);
            check(mod_DistantBeta.farPlaneDistanceModifier == 1f, f + " NaN modifier -> 1");
        }
        // ---- the maths. v = the game's far plane (2 x render distance)
        final float L = DBFarPlane.LIMIT;
        check(DBFarPlane.compute(256f, false, 1f, 0f) == 256f, "defaults change nothing");
        check(DBFarPlane.compute(256f, false, 2f, 0f) == 512f, "modifier 2");
        check(DBFarPlane.compute(256f, false, 2f, 1000f) == 1000f, "floor above the modified value wins");
        check(DBFarPlane.compute(256f, false, 4f, 600f) == 1024f, "modifier above the floor wins");
        check(DBFarPlane.compute(256f, false, 1f, 100f) == 256f, "floor below the game's far plane changes nothing");
        check(DBFarPlane.compute(256f, true, 1f, 0f) == L, "disable gives the limit");
        check(DBFarPlane.compute(256f, true, 3f, 99999f) == L, "disable ignores the other two");
        check(DBFarPlane.compute(256f, false, 1000f, 0f) == L && DBFarPlane.compute(256f, false, 1f, 1e9f) == L, "capped at the limit");
        check(DBFarPlane.compute(30000f, false, 1f, 0f) == 30000f, "never below the game's own value");
        // the sky check: renderDistance(kv) is 0 with the option on, the real value otherwise
        kv gs = new kv(); gs.e = 3;
        mod_DistantBeta.renderSkyAtAllDistances = false;
        check(DBFarPlane.renderDistance(gs) == 3, "sky option off: the real render distance");
        mod_DistantBeta.renderSkyAtAllDistances = true;
        check(DBFarPlane.renderDistance(gs) == 0, "sky option on: 0 (Far), so the game's 'renderDistance < 2' is true");
        check(DBFarPlane.skyPatched, "the call is recorded");
        // the squeeze fits the distant terrain into the far plane the projection really has
        int[] win = {-32, -32, 48, 48};
        DBFarPlane.patched = false;
        DBTile.Sq s0 = DBTile.Sq.compute(8, 8, win, 32f, 640);
        check(s0.far == 64f && s0.c < 1f, "unpatched: the squeeze targets the game's far plane (64), c=" + s0.c);
        DBFarPlane.patched = true; DBFarPlane.actualFar = 64f;
        DBTile.Sq s1 = DBTile.Sq.compute(8, 8, win, 32f, 640);
        check(s1.far == 64f && s1.c == s0.c, "far plane unchanged: same squeeze");
        DBFarPlane.actualFar = DBFarPlane.LIMIT;
        DBTile.Sq s2 = DBTile.Sq.compute(8, 8, win, 32f, 640);
        check(s2.far == DBFarPlane.LIMIT && s2.c == 1f && s2.farLim > 640f + 24f && s2.fogEnd == 640f, "huge far plane: no squeeze (c=" + s2.c + "), fog end = radius");
        DBFarPlane.actualFar = 300f;
        DBTile.Sq s3 = DBTile.Sq.compute(8, 8, win, 32f, 640);
        check(s3.far == 300f && s3.c > s0.c && s3.c < 1f, "raised far plane: less squeeze (c=" + s3.c + ")");
        DBFarPlane.actualFar = 10f;
        check(DBTile.Sq.compute(8, 8, win, 32f, 640).far == 64f, "never below the game's own far plane");
        DBFarPlane.patched = false; DBFarPlane.actualFar = 0f;
        // the sky dome fog end
        final int F = mod_DistantBeta.SKY_FAR, V = mod_DistantBeta.SKY_VANILLA, M = mod_DistantBeta.SKY_MUL;
        check(DBFog.skyEnd(25.6f, F, 1f) == 204.8f && DBFog.skyEnd(204.8f, F, 1f) == 204.8f && DBFog.skyEnd(102.4f, F, 9f) == 204.8f, "far: 204.8 at every render distance");
        check(DBFog.skyEnd(25.6f, V, 1f) == 102.4f && DBFog.skyEnd(51.2f, V, 1f) == 102.4f, "vanilla at Tiny / Short: raised to 102.4");
        check(DBFog.skyEnd(102.4f, V, 1f) == 102.4f && DBFog.skyEnd(204.8f, V, 1f) == 204.8f, "vanilla at Normal / Far: the game's own value");
        check(DBFog.skyEnd(100f, M, 2f) == 200f && DBFog.skyEnd(25.6f, M, 0.5f) == 12.8f, "multiplier x the game's own value");
        // the fog colour / brightness read of the game: Far's with skyFogEnd=far (and removeVanillaFog), the real one otherwise
        mod_DistantBeta.removeVanillaFog = true; mod_DistantBeta.skyFogMode = F;
        check(DBFarPlane.fogDistance(gs) == 0, "far: the fog derives from render distance 0");
        mod_DistantBeta.skyFogMode = V;
        check(DBFarPlane.fogDistance(gs) == 3, "vanilla: the real render distance");
        mod_DistantBeta.skyFogMode = F; mod_DistantBeta.removeVanillaFog = false;
        check(DBFarPlane.fogDistance(gs) == 3, "far without removeVanillaFog: the real render distance");
        mod_DistantBeta.removeVanillaFog = true;
        // the game's own far plane: recorded value when patched, matrix otherwise
        float n = 0.05f, f = 512f, m10 = -(f + n) / (f - n), m14 = -2f * f * n / (f - n);
        check(Math.abs(DBFarPlane.vanilla(m10, -m14) - f) < 0.5f || Math.abs(DBFarPlane.vanilla(m10, m14) - f) < 0.5f, "unpatched: recovered from the matrix");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
