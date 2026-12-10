import java.lang.reflect.*;
import java.util.*;

/** removeVanillaFog / removeLodFog / fogStart: which fog is drawn where (the pure decisions; the GL side is checked on Mesa). */
public class FogCoverTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static void parse(Properties p) throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod("parseDim", Properties.class, boolean.class); m.setAccessible(true); m.invoke(null, p, false); }
    static void glob(Properties p) throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod("parseGlobal", Properties.class); m.setAccessible(true); m.invoke(null, p); }
    static String text() throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod("settingsText", boolean.class, boolean.class); m.setAccessible(true); return (String) m.invoke(null, false, true); }
    static Properties props(String... kv) { Properties p = new Properties(); for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]); return p; }
    static void set(boolean vanilla, boolean lod, float start) throws Exception {
        glob(props("removeVanillaFog", String.valueOf(vanilla), "removeLodFog", String.valueOf(lod)));
        parse(props("fogStart", String.valueOf(start)));
    }

    public static void main(String[] a) throws Exception {
        // ---- lodFogOff: the LOD fog's own ramp
        set(true, false, 1.5f); check(!mod_DistantBeta.lodFogOff(), "vanilla fog removed, LOD fog on: the LOD fog is drawn");
        set(true, true, 1.5f); check(mod_DistantBeta.lodFogOff(), "removeLodFog: no LOD fog");
        set(true, false, 0f); check(mod_DistantBeta.lodFogOff(), "fogStart 0: no LOD fog");
        set(false, false, 1.5f); check(mod_DistantBeta.lodFogOff(), "removeVanillaFog=false: the LOD fog's own ramp is off (removeLodFog counts as true)");
        check(!mod_DistantBeta.removeLodFog, "... and the setting itself is still false");
        set(false, true, 1.5f); check(mod_DistantBeta.lodFogOff() && mod_DistantBeta.removeLodFog, "removeVanillaFog=false, removeLodFog=true: off, setting kept");

        // ---- the settings are kept in the file whatever they count as
        set(false, false, 0.5f);
        String t = text();
        check(t.contains("removeVanillaFog=false\n") && t.contains("removeLodFog=false\n") && t.contains("fogStart=0.5\n"), "the file keeps removeVanillaFog=false, removeLodFog=false, fogStart=0.5");
        set(false, true, 0.5f);
        check(text().contains("removeVanillaFog=false\n") && text().contains("removeLodFog=true\n"), "the file keeps removeLodFog=true while removeVanillaFog=false");

        // ---- coversGameTerrain: the game's terrain gets the LOD fog when it starts inside the game's render area
        final float vr = 256f, end = 640f;
        set(true, false, 0.5f); check(mod_DistantBeta.coversGameTerrain(vr, end), "fogStart 0.5: the game's terrain is fogged too");
        set(true, false, 0.99f); check(mod_DistantBeta.coversGameTerrain(vr, end), "fogStart 0.99: too");
        set(true, false, 0.1f); check(mod_DistantBeta.coversGameTerrain(vr, end), "fogStart 0.1: too");
        set(true, false, 1.0f); check(!mod_DistantBeta.coversGameTerrain(vr, end), "fogStart 1.0: no (the fog starts where the game's terrain ends)");
        set(true, false, 1.5f); check(!mod_DistantBeta.coversGameTerrain(vr, end), "fogStart 1.5: no");
        set(true, false, 0f); check(!mod_DistantBeta.coversGameTerrain(vr, end), "fogStart 0 (off): no");
        set(true, true, 0.5f); check(!mod_DistantBeta.coversGameTerrain(vr, end), "removeLodFog: no fog at all");
        set(false, false, 0.5f); check(!mod_DistantBeta.coversGameTerrain(vr, end), "removeVanillaFog=false: the game keeps its own fog, the LOD fog does not cover it");
        set(false, true, 0.5f); check(!mod_DistantBeta.coversGameTerrain(vr, end), "removeVanillaFog=false, removeLodFog=true: no");
        set(true, false, 0.5f);
        check(!mod_DistantBeta.coversGameTerrain(vr, vr) && !mod_DistantBeta.coversGameTerrain(vr, vr + 1f) && !mod_DistantBeta.coversGameTerrain(vr, 100f), "the LOD ends within the game's render area: nothing to cover");
        check(mod_DistantBeta.coversGameTerrain(vr, vr + 2f), "the LOD ends just beyond the game's render area: covers");

        // where the fog starts for the game's terrain is the same as for the distant terrain (they have to meet)
        set(true, false, 0.5f);
        check(mod_DistantBeta.fogStartAt(vr, end) == 128f, "fogStart 0.5 x 256 = 128: " + mod_DistantBeta.fogStartAt(vr, end));
        set(true, false, 0.25f);
        check(mod_DistantBeta.fogStartAt(vr, end) == 64f, "fogStart 0.25 x 256 = 64");

        // ---- the hook state is reset for a frame in which nothing is drawn
        mod_DistantBeta.coverStart = 128f; mod_DistantBeta.coverEnd = 640f;
        Method rl = mod_DistantBeta.class.getDeclaredMethod("renderLods", float.class); rl.setAccessible(true);
        rl.invoke(null, 0f);
        check(mod_DistantBeta.coverEnd == 0f, "a frame without LODs (no game world here) clears the fog on the game's terrain: " + mod_DistantBeta.coverEnd);

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
