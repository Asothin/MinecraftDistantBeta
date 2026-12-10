import java.lang.reflect.*;
import java.util.*;

/** The two settings files: exact text and order of the defaults, and the value ranges. */
public class PropsTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static Object call(String name, Class<?>[] types, Object... args) throws Exception { Method m = mod_DistantBeta.class.getDeclaredMethod(name, types); m.setAccessible(true); return m.invoke(null, args); }
    static void dim(Properties p, boolean ne) throws Exception { if (!ne) call("parseGlobal", new Class[] {Properties.class}, p); call("parseDim", new Class[] {Properties.class, boolean.class}, p, ne); }
    static Properties props(String... kv) { Properties p = new Properties(); for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]); return p; }
    static Field f(String n) throws Exception { Field x = mod_DistantBeta.class.getDeclaredField(n); x.setAccessible(true); return x; }

    static final String OVERWORLD =
        "# Main\nenabled=true\nenableNether=true\nserverChunks=true\nhighDetailRender=true\ndistantDetails=true\nliveUpdates=true\nblockLight=true\n"
        + "# cloudHeight=0 (default); 1-150\ncloudHeight=0\n# cloudRadius=0 (automatic); 16-128\ncloudRadius=0\n# cloudDepth=simple; accurate\ncloudDepth=accurate\nremoveVanillaFog=true\nremoveLodFog=false\n"
        + "\n# Overworld\n# radius=0 (off); 1-128; 1-256 with extremeDistantTerrain\nradius=40\n# highDetailRadius=0 (off); 1-128\nhighDetailRadius=4\n# seabedRadius=0 (off); 1-128\nseabedRadius=4\n"
        + "# maxCell=1; 2; 4; 8; 16\nmaxCell=2\n# fullTexCell/halfTexCell=0 (off); 1; 2; 4; 8; 16\nfullTexCell=1\nhalfTexCell=2\n# detailCurve=0 (off: every mesh at maxCell); 0.05-3.0\ndetailCurve=1.0\n# ringChunks=0 (off); 1-8\nringChunks=2\n"
        + "# fogStart=0 (off); 0.1-10.0\nfogStart=1.5\nrenderSkyAtAllDistances=true\n# skyFog=vanilla/far/custom\nskyFog=far\n# skyFogEnd=0 (off); 0.05-3.0\nskyFogEnd=1.0\n"
        + "\n# Animations\nanimateWater=true\nanimateLava=true\nanimateFire=true\nanimatePortal=true\nwaterTransparency=true\niceTransparency=true\n"
        + "\n# Optimization\ntextures=true\ncache=true\nfrustumCulling=true\ncaveCulling=true\n# cacheHiddenDepth=0 (off); 1-48\ncacheHiddenDepth=48\n# meshThreads=0; half; full; 1-(max number of threads)\nmeshThreads=full\nexactTextures=true\nextremeDistantTerrain=false\nliveSettings=false\n"
        + "\n# Misc\ndisableFarPlane=true\nalwaysRenderPaintings=true\nalwaysRenderSigns=true\nfenceConnections=false\nblockRotation=true\nflowingLiquids=true\n"
        + "\n# Advanced\nenableLogging=true\nenableConsoleLogging=false\ngpuRender=true\nrevealSpeed=96.0\nfarPlaneDistanceModifier=1.0\nfarPlaneFloor=0.0\nsqueezeFrames=4\n";
    static final String NETHER =
        "# Nether\n# radius=0 (off); 1-128; 1-256 with extremeDistantTerrain\nradius=32\n# highDetailRadius=0 (off); 1-128\nhighDetailRadius=4\n# netherPopulate=false; vanilla; seeded; exact\nnetherPopulate=false\n"
        + "# maxCell=1; 2; 4; 8; 16\nmaxCell=2\n# fullTexCell/halfTexCell=0 (off); 1; 2; 4; 8; 16\nfullTexCell=1\nhalfTexCell=2\n# detailCurve=0 (off: every mesh at maxCell); 0.05-3.0\ndetailCurve=1.0\n# ringChunks=0 (off); 1-8\nringChunks=2\n"
        + "# fogStart=0 (off); 0.1-10.0\nfogStart=1.5\nrenderSkyAtAllDistances=true\n# skyFog=vanilla/far/custom\nskyFog=far\n# skyFogEnd=0 (off); 0.05-3.0\nskyFogEnd=1.0\n";

    static String firstDiff(String a, String b) {
        String[] x = a.split("\n", -1), y = b.split("\n", -1);
        for (int i = 0; i < Math.max(x.length, y.length); i++) if (i >= x.length || i >= y.length || !x[i].equals(y[i])) return "line " + (i + 1) + ": got '" + (i < x.length ? x[i] : "<end>") + "', want '" + (i < y.length ? y[i] : "<end>") + "'";
        return "";
    }

    public static void main(String[] a) throws Exception {
        // ---- the text of the files at the defaults
        dim(new Properties(), false);
        f("meshThreadsText").set(null, call("parseThreads", new Class[] {String.class}, "full"));
        String o = (String) call("settingsText", new Class[] {boolean.class, boolean.class}, false, true);
        check(o.equals(OVERWORLD), "DistantBeta.properties text: " + firstDiff(o, OVERWORLD));
        check(!o.contains("# enable") && !o.contains("minecraft.jar") && !o.contains("DistantBeta settings"), "no other comments");
        dim(new Properties(), true);
        String n = (String) call("settingsText", new Class[] {boolean.class, boolean.class}, true, false);
        check(n.equals(NETHER), "Nether file text: " + firstDiff(n, NETHER));
        for (String k : new String[] {"enabled", "textures", "fenceConnections", "frustumCulling", "caveCulling"}) check(!n.contains(k + "=") && o.contains(k + "="), k + " is a global setting: only in DistantBeta.properties");
        // global settings are not touched by what the Nether file says
        dim(props("enabled", "false", "textures", "false", "frustumCulling", "false", "caveCulling", "false", "fenceConnections", "true"), false);
        check(!mod_DistantBeta.enabled && !mod_DistantBeta.textures && !mod_DistantBeta.frustumCulling && !mod_DistantBeta.caveCulling && mod_DistantBeta.fenceConnections, "enabled, textures, frustumCulling, caveCulling, fenceConnections read from DistantBeta.properties");
        dim(props("enabled", "true", "textures", "true", "frustumCulling", "true", "caveCulling", "true", "fenceConnections", "false"), true);
        check(!mod_DistantBeta.enabled && !mod_DistantBeta.textures && !mod_DistantBeta.frustumCulling && !mod_DistantBeta.caveCulling && mod_DistantBeta.fenceConnections, "the Nether file has no say in them");
        dim(new Properties(), false);
        // the order of the settings in the file is the order of the screens (DBGui)
        { String[] order = {"# Main", "enabled", "enableNether", "serverChunks", "highDetailRender", "distantDetails", "liveUpdates", "blockLight", "cloudHeight", "cloudRadius", "cloudDepth", "removeVanillaFog", "removeLodFog",
              "# Overworld", "radius", "highDetailRadius", "seabedRadius", "maxCell", "fullTexCell", "halfTexCell", "detailCurve", "ringChunks", "fogStart", "renderSkyAtAllDistances", "skyFog", "skyFogEnd",
              "# Animations", "animateWater", "animateLava", "animateFire", "animatePortal", "waterTransparency", "iceTransparency", "# Optimization", "textures", "cache", "frustumCulling", "caveCulling", "cacheHiddenDepth", "meshThreads", "exactTextures", "extremeDistantTerrain", "liveSettings", "# Misc", "disableFarPlane", "alwaysRenderPaintings", "alwaysRenderSigns", "fenceConnections", "blockRotation", "flowingLiquids",
              "# Advanced", "enableLogging", "enableConsoleLogging", "gpuRender", "revealSpeed", "farPlaneDistanceModifier", "farPlaneFloor", "squeezeFrames"};
          int at = 0; boolean ok = true;
          for (String line : o.split("\n")) { if (line.startsWith("# ") && !line.startsWith("# Main") && !order[Math.min(at, order.length - 1)].startsWith("#") && line.contains("=")) continue; if (line.isEmpty()) continue;
              String key = line.startsWith("# ") && line.indexOf('=') < 0 ? line : (line.startsWith("#") ? null : line.substring(0, line.indexOf('=')));
              if (key == null) continue;
              ok &= at < order.length && order[at].equals(key); at++; }
          check(ok && at == order.length, "DistantBeta.properties lists the settings in the order of the screens, a section comment for each screen (" + at + " of " + order.length + ")"); }
        // the files read back the same
        for (boolean ne : new boolean[] {false, true}) {
            Properties rt = new Properties(); rt.load(new java.io.StringReader(ne ? NETHER : OVERWORLD));
            dim(rt, ne);
            String again = (String) call("settingsText", new Class[] {boolean.class, boolean.class}, ne, !ne);
            check(again.equals(ne ? NETHER : OVERWORLD), (ne ? "Nether" : "Overworld") + " round trip: " + firstDiff(again, ne ? NETHER : OVERWORLD));
        }

        // ---- ranges (the file has chunks for the radii)
        dim(props("radius", "999", "highDetailRadius", "999", "seabedRadius", "999", "ringChunks", "99", "fogStart", "99", "detailCurve", "99", "maxCell", "99", "fullTexCell", "99", "halfTexCell", "99"), false);
        check(mod_DistantBeta.radius == 128 * 16 && mod_DistantBeta.highDetailRadius == 128 * 16 && mod_DistantBeta.seabedRadius == 128 * 16, "radius, highDetailRadius, seabedRadius top out at 128 chunks");
        check(mod_DistantBeta.ringChunks == 8 && mod_DistantBeta.fogStart == 10f && mod_DistantBeta.detailCurve == 3f, "ringChunks 8, fogStart 10, detailCurve 3 at most");
        check(mod_DistantBeta.maxLevel == 4 && mod_DistantBeta.fullTexCell == 16 && mod_DistantBeta.halfTexCell == 16, "cell sizes top out at 16");
        dim(props("radius", "1", "highDetailRadius", "-3", "seabedRadius", "-4", "ringChunks", "-1", "fogStart", "-2", "detailCurve", "-2", "maxCell", "0", "fullTexCell", "0", "halfTexCell", "0"), false);
        check(mod_DistantBeta.radius == 1 * 16 && mod_DistantBeta.highDetailRadius == 0 && mod_DistantBeta.seabedRadius == 0, "radius 1 chunk stays, highDetailRadius 0 (off), seabedRadius 0 (off)");
        check(mod_DistantBeta.ringChunks == 0 && mod_DistantBeta.fogStart == 0f && mod_DistantBeta.detailCurve == 0f && mod_DistantBeta.lodFogOff(), "ringChunks 0 (off), fogStart 0 (off, no LOD fog), detailCurve 0 (off) at least");
        dim(props("fogStart", "0.03"), false);
        check(mod_DistantBeta.fogStart == 0.1f && !mod_DistantBeta.lodFogOff(), "fogStart between 0 and 0.1 counts as 0.1");
        dim(props("radius", "40", "highDetailRadius", "0"), false);
        check(mod_DistantBeta.highDetailRadius == 0, "highDetailRadius=0 is accepted (off)");
        dim(props("radius", "128", "highDetailRadius", "128"), false);
        check(mod_DistantBeta.highDetailRadius == 128 * 16, "highDetailRadius up to 128");
        // extremeDistantTerrain: radius up to 256 chunks (the other radii stay at 128); without it the clamp is 128 but what the file has (up to 256) is kept and written back
        dim(new Properties(), false);
        check(!mod_DistantBeta.extremeDistantTerrain, "extremeDistantTerrain is off by default");
        dim(props("radius", "200"), false);
        check(mod_DistantBeta.radius == 128 * 16 && (Integer) f("radiusFile").get(null) == 200, "off: radius 200 is clamped to 128 chunks inside, the file value 200 is kept");
        check(((String) call("settingsText", new Class[] {boolean.class, boolean.class}, false, true)).contains("\nradius=200\n"), "off: radius=200 is written back as it is");
        dim(props("radius", "999"), false);
        check(mod_DistantBeta.radius == 128 * 16 && (Integer) f("radiusFile").get(null) == 256 && ((String) call("settingsText", new Class[] {boolean.class, boolean.class}, false, true)).contains("\nradius=256\n"), "off: radius 999 is clamped to 128 inside and 256 in the file");
        dim(props("extremeDistantTerrain", "true", "radius", "200"), false);
        check(mod_DistantBeta.extremeDistantTerrain && mod_DistantBeta.radius == 200 * 16 && ((String) call("settingsText", new Class[] {boolean.class, boolean.class}, false, true)).contains("\nextremeDistantTerrain=true\n"), "on: radius 200 counts (200 chunks), written with extremeDistantTerrain=true");
        dim(props("extremeDistantTerrain", "true", "radius", "999", "highDetailRadius", "999", "seabedRadius", "999"), false);
        check(mod_DistantBeta.radius == 256 * 16 && mod_DistantBeta.highDetailRadius == 128 * 16 && mod_DistantBeta.seabedRadius == 128 * 16, "on: radius tops out at 256 chunks, highDetailRadius and seabedRadius still at 128");
        dim(props("extremeDistantTerrain", "true", "radius", "41"), false);
        check(mod_DistantBeta.radius == 41 * 16, "on: an odd radius is kept as it is");
        dim(props("extremeDistantTerrain", "true", "radius", "1"), false);
        check(mod_DistantBeta.radius == 16, "on: radius 1 chunk is still allowed");
        dim(props("extremeDistantTerrain", "true"), false);
        dim(props("radius", "200"), true);
        check(mod_DistantBeta.radius == 200 * 16 && (Integer) f("radiusFile").get(null) == 200, "the Nether radius follows the same global setting (on: 200)");
        dim(props("extremeDistantTerrain", "false"), false);
        dim(props("radius", "200"), true);
        check(mod_DistantBeta.radius == 128 * 16 && ((String) call("settingsText", new Class[] {boolean.class, boolean.class}, true, false)).contains("\nradius=200\n"), "the Nether radius (off): clamped to 128, 200 kept in the Nether file");
        dim(new Properties(), false);
        dim(props("seabedRadius", "9"), true);
        check(mod_DistantBeta.seabedRadius == 0, "the Nether has no seabedRadius");
        dim(props("removeLodFog", "true", "fogStart", "1.5"), false);
        check(mod_DistantBeta.removeLodFog && mod_DistantBeta.lodFogOff(), "removeLodFog switches the LOD fog off whatever fogStart says");
        dim(props("maxCell", "0", "fullTexCell", "0", "halfTexCell", "0"), false);
        check(mod_DistantBeta.maxLevel == 0 && mod_DistantBeta.fullTexCell == 0 && mod_DistantBeta.halfTexCell == 0, "maxCell at least 1; fullTexCell and halfTexCell 0 = off");
        dim(props("maxCell", "3", "fullTexCell", "5", "halfTexCell", "12"), false);
        check(mod_DistantBeta.maxLevel == 1 && mod_DistantBeta.fullTexCell == 4 && mod_DistantBeta.halfTexCell == 8, "cell sizes round down to 1, 2, 4, 8, 16");
        dim(props("fullTexCell", "8", "halfTexCell", "2"), false);
        check(mod_DistantBeta.halfTexCell == 8, "halfTexCell is at least fullTexCell");
        dim(props("radius", "10", "highDetailRadius", "100"), false);
        check(mod_DistantBeta.highDetailRadius == mod_DistantBeta.radius, "highDetailRadius stays inside radius");
        dim(props("fogStart", "NaN", "detailCurve", "NaN"), false);
        check(mod_DistantBeta.fogStart == 1.5f && mod_DistantBeta.detailCurve == 1f, "NaN gives the defaults");
        check(!OVERWORLD.contains("ambientLight") && !NETHER.contains("ambientLight"), "ambientLight is not a setting any more");
        // the global settings are read from DistantBeta.properties only
        dim(props("removeVanillaFog", "false", "blockLight", "false", "cache", "false", "squeezeFrames", "9", "highDetailRender", "false"), false);
        dim(props("removeVanillaFog", "true", "blockLight", "true", "cache", "true", "squeezeFrames", "2", "highDetailRender", "true"), true);
        check(!mod_DistantBeta.removeVanillaFog && !mod_DistantBeta.blockLight && !mod_DistantBeta.cache && mod_DistantBeta.squeezeFrames == 9 && !mod_DistantBeta.highDetailRender, "the Nether file does not change the global settings");
        dim(new Properties(), false);
        // skyFog / skyFogEnd
        String[][] skyEnd = {{"0", "0"}, {"-3", "0"}, {"0.0", "0"}, {"0.01", "0.05"}, {"0.05", "0.05"}, {"0.1", "0.1"}, {"1.05", "1.05"}, {"2", "2.0"}, {"3", "3.0"}, {"3.5", "3.0"}, {"10", "3.0"}, {"500", "3.0"}, {"abc", "1.0"}, {"NaN", "1.0"}, {"", "1.0"}};
        for (String[] c : skyEnd) { dim(props("skyFog", "custom", "skyFogEnd", c[0]), false); check(mod_DistantBeta.skyFogEndText().equals(c[1]), "skyFogEnd=" + c[0] + " -> " + mod_DistantBeta.skyFogEndText() + ", want " + c[1]); }
        String[][] skySel = {{"far", "far"}, {"vanilla", "vanilla"}, {"custom", "custom"}, {"VANILLA", "vanilla"}, {" Custom ", "custom"}, {"abc", "far"}, {"", "far"}, {"1.5", "far"}};
        for (String[] c : skySel) { dim(props("skyFog", c[0]), false); check(mod_DistantBeta.skyFogText().equals(c[1]), "skyFog=" + c[0] + " -> " + mod_DistantBeta.skyFogText() + ", want " + c[1]); }
        dim(props("skyFog", "custom", "skyFogEnd", "0"), false);
        check(mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_OFF, "custom skyFogEnd=0 is off");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
