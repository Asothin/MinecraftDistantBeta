import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/** The settings files: new defaults, chunk units, migration of old files, meshThreads, cloudRadius, and the log rotation. */
public class ConfigTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static Object call(Class<?> c, String name, Class<?>[] types, Object... args) throws Exception { Method m = c.getDeclaredMethod(name, types); m.setAccessible(true); return m.invoke(null, args); }
    static Object get(Class<?> c, String f) throws Exception { Field x = c.getDeclaredField(f); x.setAccessible(true); return x.get(null); }
    static Properties props(String... kv) { Properties p = new Properties(); for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]); return p; }
    static void dim(Properties p, boolean ne) throws Exception { if (!ne) call(mod_DistantBeta.class, "parseGlobal", new Class[] {Properties.class}, p); call(mod_DistantBeta.class, "parseDim", new Class[] {Properties.class, boolean.class}, p, ne); }
    static String text(boolean ne) throws Exception { return (String) call(mod_DistantBeta.class, "settingsText", new Class[] {boolean.class, boolean.class}, ne, !ne); }

    public static void main(String[] a) throws Exception {
        Class<?> M = mod_DistantBeta.class;
        // ---- fresh defaults
        dim(new Properties(), false);
        check(mod_DistantBeta.radius == 640 && mod_DistantBeta.fogStart == 1.5f && mod_DistantBeta.maxLevel == 1 && mod_DistantBeta.detailCurve == 1f, "overworld defaults radius/fog/maxCell/curve");
        check(mod_DistantBeta.removeVanillaFog && mod_DistantBeta.fullTexCell == 1 && mod_DistantBeta.halfTexCell == 2, "overworld defaults fog/textures");
        check(mod_DistantBeta.highDetailRadius == 64 && mod_DistantBeta.seabedRadius == 64, "highDetailRadius and seabedRadius 4 chunks");
        String t = text(false);
        for (String line : new String[] {"radius=40", "fogStart=1.5", "maxCell=2", "detailCurve=1.0", "removeVanillaFog=true", "fullTexCell=1", "halfTexCell=2", "highDetailRadius=4", "seabedRadius=4"})
            check(t.contains("\n" + line + "\n"), "file text has " + line);
        check(!t.contains("(as in the game)"), "fence comment");
        dim(new Properties(), true);
        check(mod_DistantBeta.radius == 512 && mod_DistantBeta.netherMode == mod_DistantBeta.NP_OFF && mod_DistantBeta.highDetailRadius == 64, "Nether defaults: radius 32 chunks, Nether Populate OFF, 4 chunks");
        String nt = text(true);
        check(nt.contains("\nradius=32\n") && nt.contains("\nnetherPopulate=false\n") && nt.contains("# netherPopulate=false; vanilla; seeded; exact\n"), "Nether file text: netherPopulate=false by default");
        // Nether Populate: false (OFF) / vanilla / seeded / exact, in that order; missing or unreadable = OFF
        { final String[] raw = {"false", "vanilla", "seeded", "exact", "SEEDED", "Exact", "banana", "", "off"};
          final int[] want = {0, 1, 2, 3, 2, 3, 0, 0, 0};
          for (int i = 0; i < raw.length; i++) { dim(props("netherPopulate", raw[i]), true); check(mod_DistantBeta.netherMode == want[i], "netherPopulate=" + raw[i] + " reads as mode " + want[i] + " (" + mod_DistantBeta.netherMode + ")"); }
          for (int i = 0; i < 4; i++) { mod_DistantBeta.netherMode = i; check(text(true).contains("\nnetherPopulate=" + mod_DistantBeta.NETHER_MODES[i] + "\n"), "mode " + i + " is written as " + mod_DistantBeta.NETHER_MODES[i]); }
          check(mod_DistantBeta.NETHER_MODES[0].equals("false") && mod_DistantBeta.NETHER_MODES[1].equals("vanilla") && mod_DistantBeta.NETHER_MODES[2].equals("seeded") && mod_DistantBeta.NETHER_MODES[3].equals("exact"), "the order: false, vanilla, seeded, exact");
          dim(new Properties(), true); }
        // a file we wrote reads back the same
        Properties rt = new Properties(); rt.load(new StringReader(t));
        dim(rt, false);
        check(mod_DistantBeta.radius == 640 && mod_DistantBeta.highDetailRadius == 64 && mod_DistantBeta.seabedRadius == 64 && mod_DistantBeta.maxLevel == 1, "round trip");
        // units: chunks in, blocks inside; limits
        dim(props("radius", "64", "highDetailRadius", "8", "seabedRadius", "0", "maxCell", "8"), false);
        check(mod_DistantBeta.radius == 1024 && mod_DistantBeta.highDetailRadius == 128 && mod_DistantBeta.seabedRadius == 0 && mod_DistantBeta.maxLevel == 3, "chunks to blocks");
        dim(props("radius", "999", "highDetailRadius", "500"), false);
        check(mod_DistantBeta.radius == 2048 && mod_DistantBeta.highDetailRadius == 2048, "limits");
        dim(props("radius", "10", "highDetailRadius", "500"), false);
        check(mod_DistantBeta.radius == 160 && mod_DistantBeta.highDetailRadius == 160, "highDetailRadius stays inside radius");

        // ---- meshThreads
        int avail = Runtime.getRuntime().availableProcessors(), half = Math.max(1, avail / 2);
        String[][] cases = {{"full", "full", "" + avail}, {"half", "half", "" + half}, {"0", "0", "" + half}, {"1", "1", "1"}, {"9999", "" + avail, "" + avail}, {"-3", "0", "" + half}, {"junk", "full", "" + avail}, {"FULL", "full", "" + avail}};
        for (String[] c : cases) {
            String txt = (String) call(M, "parseThreads", new Class[] {String.class}, c[0]);
            check(txt.equals(c[1]) && mod_DistantBeta.meshThreads == Integer.parseInt(c[2]), "meshThreads " + c[0] + " -> " + txt + " / " + mod_DistantBeta.meshThreads + " (threads " + avail + ")");
        }

        // ---- cloud radius
        Method w = DBClouds.class.getDeclaredMethod("wanted"); w.setAccessible(true);
        int[][] cc = {{40, 0, 30 * 16}, {128, 0, 96 * 16}, {16, 0, 18 * 16}, {8, 0, 18 * 16}, {41, 0, 31 * 16}, {40, 10, 160}, {40, 100, 1600}};
        for (int[] c : cc) {
            mod_DistantBeta.radius = c[0] * 16; mod_DistantBeta.cloudRadius = c[1];
            check((Integer) w.invoke(null) == c[2], "cloudRadius " + c[1] + " with radius " + c[0] + " chunks -> " + w.invoke(null) + " blocks, want " + c[2]);
        }

        // ---- log rotation
        File dir = new File(System.getProperty("java.io.tmpdir"), "logt" + System.nanoTime());
        dir.mkdirs();
        Field ready = DBLog.class.getDeclaredField("ready"); ready.setAccessible(true);
        for (int launch = 1; launch <= 3; launch++) {
            ready.setBoolean(null, false);
            DBLog.log("[DistantBeta] before init of launch " + launch);
            DBLog.init(dir, true, false);
            DBLog.log("[DistantBeta] launch " + launch);
            DBLog.init(dir, true, false);                                     // a second init in the same launch does nothing
        }
        String cur = new String(java.nio.file.Files.readAllBytes(new File(dir, "log.txt").toPath()), "UTF-8"), bak = new String(java.nio.file.Files.readAllBytes(new File(dir, "log.txt.bak").toPath()), "UTF-8");
        check(cur.contains("launch 3") && !cur.contains("launch 2") && cur.contains("before init of launch 3"), "current log is launch 3 only, with the early line");
        check(bak.contains("launch 2") && !bak.contains("launch 1") && !bak.contains("launch 3"), "backup is launch 2 only");
        check(dir.list().length == 2, "only two files");
        ready.setBoolean(null, false);
        File dir2 = new File(dir, "off"); DBLog.init(dir2, false, false); DBLog.log("x");
        check(!dir2.exists(), "enableLogging=false writes nothing");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
