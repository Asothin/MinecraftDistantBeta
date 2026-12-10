import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/** The settings screens: slider specs, text fields, layout of every screen, the button's place, and Done & Apply into the real config path. */
public class GuiTest {
    static int fail = 0;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }
    static Object get(Class<?> c, String n, Object o) throws Exception { Field f = c.getDeclaredField(n); f.setAccessible(true); return f.get(o); }

    static List<String> labels(DBGui.Page p) { List<String> l = new ArrayList<String>(); for (Object o : p.items) l.add(o instanceof DBGui.Fld ? ((DBGui.Fld) o).label : ((ke) o).e); return l; }

    static DBGui.Page page(int kind, DBGui.Draft d, int w, int h) throws Exception {
        DBGui.Page p = new DBGui.Page(kind, null, d);
        p.c = w; p.d = h;
        p.b();
        return p;
    }

    public static void main(String[] a) throws Exception {
        // ---- slider specs
        DBGui.Spec s = new DBGui.IntSpec(0, 128, "OFF");
        check(s.count() == 129 && s.text(0).equals("OFF") && s.text(1).equals("1") && s.raw(128).equals("128") && s.indexOf("999", "4") == 128 && s.indexOf("-3", "4") == 0 && s.indexOf("x", "4") == 4, "IntSpec 0-128");
        s = new DBGui.IntSpec(8, 128, null);
        check(s.count() == 121 && s.text(0).equals("8") && s.indexOf("0", "40") == 0 && s.indexOf("junk", "40") == 32, "IntSpec 8-128");
        s = new DBGui.TenthSpec(1, null);
        check(s.count() == 100 && s.text(0).equals("0.1") && s.raw(9).equals("1.0") && s.raw(99).equals("10.0") && s.indexOf("1.0", "1.0") == 9 && s.indexOf("0", "1.0") == 0 && s.indexOf("55", "1.0") == 99 && s.indexOf("NaN", "1.0") == 9, "TenthSpec 0.1-10.0");
        s = new DBGui.TenthSpec(0, "OFF");
        check(s.count() == 101 && s.text(0).equals("OFF") && s.raw(0).equals("0.0") && s.text(15).equals("1.5") && s.indexOf("1.5", "x") == 15 && s.indexOf("0.04", "x") == 0 && s.indexOf("0.06", "x") == 1, "TenthSpec 0-10.0, 0 = OFF");
        s = DBGui.MESH;
        check(s.count() == 5 && s.raw(3).equals("8") && s.indexOf("16", "2") == 4 && s.indexOf("3", "2") == 1, "mesh sizes 1,2,4,8,16 (3 is not one: default)");
        s = new DBGui.ThreadSpec(8);
        check(s.count() == 10 && s.text(0).equals("HALF") && s.text(1).equals("FULL") && s.text(2).equals("1") && s.text(9).equals("8") && s.raw(0).equals("half") && s.raw(9).equals("8")
              && s.indexOf("FULL", "full") == 1 && s.indexOf("half", "full") == 0 && s.indexOf("0", "full") == 0 && s.indexOf("3", "full") == 4 && s.indexOf("99", "full") == 9 && s.indexOf("zz", "full") == 1, "threads: HALF, FULL, 1-8");

        // ---- text fields
        check(DBGui.Fld.show(DBGui.Fld.REVEAL, "96.0").equals("96") && DBGui.Fld.show(DBGui.Fld.REVEAL, "2.5").equals("2.5") && DBGui.Fld.show(DBGui.Fld.SQUEEZE, "4").equals("4") && DBGui.Fld.show(DBGui.Fld.REVEAL, "123456.789").length() <= 5, "text field shows 5 characters at most");
        check("96.0".equals(DBGui.Fld.sanitize(DBGui.Fld.REVEAL, " 96 ")) && "0.0".equals(DBGui.Fld.sanitize(DBGui.Fld.REVEAL, "-4")) && DBGui.Fld.sanitize(DBGui.Fld.REVEAL, "abc") == null && DBGui.Fld.sanitize(DBGui.Fld.REVEAL, "") == null && DBGui.Fld.sanitize(DBGui.Fld.REVEAL, "NaN") == null, "reveal speed: numbers from 0, text rejected");
        check("1.0".equals(DBGui.Fld.sanitize(DBGui.Fld.FAR_MODIFIER, "0.2")) && "2.5".equals(DBGui.Fld.sanitize(DBGui.Fld.FAR_MODIFIER, "2.5")) && "0.0".equals(DBGui.Fld.sanitize(DBGui.Fld.FAR_FLOOR, "-1")) && "700.0".equals(DBGui.Fld.sanitize(DBGui.Fld.FAR_FLOOR, "700")), "far plane distance at least 1, floor at least 0");
        check("4".equals(DBGui.Fld.sanitize(DBGui.Fld.SQUEEZE, "4")) && "1".equals(DBGui.Fld.sanitize(DBGui.Fld.SQUEEZE, "0")) && "120".equals(DBGui.Fld.sanitize(DBGui.Fld.SQUEEZE, "9999")) && DBGui.Fld.sanitize(DBGui.Fld.SQUEEZE, "2.5") == null, "squeeze frames 1-120, whole numbers");

        // ---- the layout of every screen (OptiFine's Video Settings: 150 x 20, columns at -155 and +5, rows 21 apart from height/6 - 10, Done at height/6 + 179)
        DBGui.Draft d = new DBGui.Draft(new Properties(), new Properties());
        String[][] want = {
            {"Enable: ON", "Enable Nether: ON", "Enable Multiplayer: ON", "High Detail: ON", "Distant Details: ON", "Live Changes: ON", "Render Lights: ON", "Cloud Height: Default", "Cloud Radius: AUTO", "Cloud Depth: Accurate",
             "Remove Vanilla Fog: ON", "Remove Distant Fog: OFF", "Overworld...", "Nether...", "Animations & Transparency...", "Optimization...", "Misc...", "Advanced..."},
            {"Radius: 40", "High Detail Radius: 4", "Seabed Radius: 4", "Max Mesh Size: 2", "Full Texture Mesh: 1", "Half Texture Mesh: 2", "Mesh Curve: 1.0", "Boundary Smoothing: 2", "Fog Start: 1.5", "Always Render Sky: ON", "Sky Mode: Far", "Sky Smoothing: 1.0"},
            {"Radius: 32", "High Detail Radius: 4", "Nether Populate: OFF", "Max Mesh Size: 2", "Full Texture Mesh: 1", "Half Texture Mesh: 2", "Mesh Curve: 1.0", "Boundary Smoothing: 2", "Fog Start: 1.5", "Always Render Sky: ON", "Sky Mode: Far", "Sky Smoothing: 1.0"},
            {"Animate Water: ON", "Animate Lava: ON", "Animate Fire: ON", "Animate Portal: ON", "Water Transparency: ON", "Ice Transparency: ON"},
            {"Textures: ON", "Cache: ON", "Frustum Culling: ON", "Cave Culling: ON", "Cache Optimization Depth: 48", "Multi Threading: FULL", "Exact Textures: ON", "Extreme Distant Terrain: OFF", "Live Setting Updates: OFF"},
            {"Disable Far Plane: ON", "Always Show Paintings: ON", "Always Show Signs: ON", "Fence Block Connections: OFF", "Block Rotation: ON", "Flowing Liquids: ON"},
            {"Enable Logging: ON", "Enable Console Logging: OFF", "GPU Render: ON", "Reveal Speed:", "Far Plane Distance:", "Far Plane Floor:", "Squeeze Frames:"}};
        String[] names = {"main", "overworld", "nether", "animations", "optimization", "misc", "advanced"};
        int w = 427, h = 240;
        for (int k = 0; k < want.length; k++) {
            DBGui.Page p = page(k, d, w, h);
            check(labels(p).equals(Arrays.asList(want[k])), names[k] + " controls: " + labels(p));
            int i = 0; boolean pos = true;
            for (Object o : p.items) {
                int x = w / 2 - 155 + (i % 2) * 160, y = h / 6 + 21 * (i / 2) - 10;
                if (o instanceof ke) { ke b = (ke) o; pos &= b.c == x && b.d == y && b.a == 150 && b.b == 20; }
                else { DBGui.Fld f = (DBGui.Fld) o; pos &= f.x == x && f.y == y; }
                i++;
            }
            check(pos, names[k] + " controls sit in two columns of 150 x 20, 21 apart");
            ke done = null; for (Object o : p.e) if (((ke) o).f == 200) done = (ke) o;
            check(done != null && done.c == w / 2 - 100 && done.d == h / 6 + 179 && done.a == 200 && done.b == 20 && done.e.equals(k == 0 ? "Done & Apply" : "Done"), names[k] + " Done button");
            if (k == 6) {
                int boxes = 0;
                for (Object o : p.items) if (o instanceof DBGui.Fld) {
                    boxes++;
                    DBGui.Fld f = (DBGui.Fld) o;
                    check(f.box != null && f.box.a().length() <= 5, "text field filled in");
                    // the box is drawn 1 pixel bigger all round (its border): that has to be the 150 x 20 of a button, 108 pixels from its left edge
                    int[] g = new int[4]; String[] fn = {"d", "e", "f", "g"};
                    for (int q = 0; q < 4; q++) { Field fl = ro.class.getDeclaredField(fn[q]); fl.setAccessible(true); g[q] = fl.getInt(f.box); }
                    check(g[0] - 1 == f.x + 108 && g[0] + g[2] + 1 == f.x + 150 && g[1] - 1 == f.y && g[1] + g[3] + 1 == f.y + 20, "text field " + f.label + " ends with its button and is as high as one: box " + g[0] + "," + g[1] + " " + g[2] + "x" + g[3] + " for a button at " + f.x + "," + f.y);
                }
                check(boxes == 4, "four text fields");
            }
        }
        { DBGui.Page p = page(0, d, w, h); int rows = (p.items.size() + 1) / 2; check(h / 6 + 21 * (rows - 1) - 10 + 20 <= h / 6 + 179, "the last row of the main screen ends above Done"); }

        // ---- enabling
        DBGui.Page main = page(0, d, w, h);
        ke nether = (ke) main.items.get(13);
        check(nether.g, "Nether... is enabled while Enable Nether is ON");
        ((DBGui.Btn) main.items.get(1)).click(main);
        check(!nether.g && ((ke) main.items.get(1)).e.equals("Enable Nether: OFF") && d.po.getProperty("enableNether").equals("false"), "Enable Nether OFF greys Nether... out and edits the draft only");
        ((DBGui.Btn) main.items.get(1)).click(main);
        check(nether.g, "and back");
        DBGui.Page ow = page(1, d, w, h);
        ke sky = (ke) ow.items.get(11);
        check(!sky.g, "Sky Smoothing is greyed out unless Sky Mode is CUSTOM");
        ((DBGui.Btn) ow.items.get(10)).click(ow);
        check(((ke) ow.items.get(10)).e.equals("Sky Mode: Custom") && sky.g && d.po.getProperty("skyFog").equals("custom"), "Sky Mode cycles far > custom and enables Sky Smoothing");
        { DBGui.Slider ss = (DBGui.Slider) sky;       // Sky Smoothing: 0.05 steps from OFF (0.0) to 3.0
          check(ss.e.equals("Sky Smoothing: 1.0"), "Sky Smoothing starts at 1.0 (" + ss.e + ")");
          ss.c(null, ss.c + 4, ss.d + 5); ss.a(0, 0);
          check(ss.e.equals("Sky Smoothing: OFF") && d.po.getProperty("skyFogEnd").equals("0.0"), "Sky Smoothing at the left end: OFF = 0.0 (" + ss.e + ")");
          ss.setFrom(ss.c + 4 + (150 - 8)); ss.a(0, 0);
          check(ss.e.equals("Sky Smoothing: 3.0") && d.po.getProperty("skyFogEnd").equals("3.0"), "Sky Smoothing at the right end: 3.0 (" + ss.e + ")");
          ss.setFrom(ss.c + 4 + (150 - 8) / 2); ss.a(0, 0);
          check(ss.e.equals("Sky Smoothing: 1.5") && d.po.getProperty("skyFogEnd").equals("1.5"), "Sky Smoothing in the middle: 1.5 (" + ss.e + ")");
          ss.setFrom(ss.c + 4 + 142 / 60); ss.a(0, 0);
          check(ss.e.equals("Sky Smoothing: 0.05") && d.po.getProperty("skyFogEnd").equals("0.05"), "Sky Smoothing first step above OFF: 0.05 (" + ss.e + ")");
          d.po.setProperty("skyFogEnd", "1.0"); ss.idx = 20; ss.e = ss.text(); }
        ((DBGui.Btn) ow.items.get(10)).click(ow);
        check(((ke) ow.items.get(10)).e.equals("Sky Mode: Vanilla") && !sky.g, "custom > vanilla");
        ((DBGui.Btn) ow.items.get(10)).click(ow);
        check(((ke) ow.items.get(10)).e.equals("Sky Mode: Far"), "vanilla > far");

        // ---- sliders move with the mouse
        DBGui.Slider rad = (DBGui.Slider) ow.items.get(0);
        rad.c(null, rad.c + 4, rad.d + 5);                       // far left of the slider's travel
        check(rad.dragging && d.po.getProperty("radius").equals("0") && rad.e.equals("Radius: OFF"), "slider at the left end: 0 shown as OFF (" + rad.e + ")");
        rad.setFrom(rad.c + 4 + (150 - 8));                      // dragged to the right end
        check(d.po.getProperty("radius").equals("128") && rad.e.equals("Radius: 128"), "dragged to the right end: 128");
        rad.setFrom(rad.c + 4 + (150 - 8) / 2);
        check(d.po.getProperty("radius").equals("64"), "middle: 64 (" + d.po.getProperty("radius") + ")");
        rad.a(0, 0);
        check(!rad.dragging && d.po.getProperty("radius").equals("64"), "released");
        DBGui.Slider hd = (DBGui.Slider) ow.items.get(1);
        hd.c(null, hd.c + 4, hd.d + 5);
        check(hd.e.equals("High Detail Radius: OFF") && d.po.getProperty("highDetailRadius").equals("0"), "0 shown as OFF");
        hd.a(0, 0);
        check(((DBGui.Slider) page(1, d, w, h).items.get(0)).e.equals("Radius: 64"), "a screen opened again shows the draft");
        // the texture meshes and the mesh curve: 0 shows as OFF, the curve moves in steps of 0.05 up to 3.0
        { DBGui.Slider ful = (DBGui.Slider) ow.items.get(4), hal = (DBGui.Slider) ow.items.get(5), cur = (DBGui.Slider) ow.items.get(6);
          check(ful.e.equals("Full Texture Mesh: 1") && hal.e.equals("Half Texture Mesh: 2") && cur.e.equals("Mesh Curve: 1.0"), "the three sliders start at 1, 2, 1.0 (" + ful.e + ", " + hal.e + ", " + cur.e + ")");
          ful.c(null, ful.c + 4, ful.d + 5); ful.a(0, 0);
          check(ful.e.equals("Full Texture Mesh: OFF") && d.po.getProperty("fullTexCell").equals("0"), "Full Texture Mesh at the left end: OFF = 0 (" + ful.e + ")");
          hal.c(null, hal.c + 4, hal.d + 5); hal.a(0, 0);
          check(hal.e.equals("Half Texture Mesh: OFF") && d.po.getProperty("halfTexCell").equals("0"), "Half Texture Mesh at the left end: OFF = 0 (" + hal.e + ")");
          hal.setFrom(hal.c + 4 + (150 - 8)); hal.a(0, 0);
          check(hal.e.equals("Half Texture Mesh: 16") && d.po.getProperty("halfTexCell").equals("16"), "Half Texture Mesh at the right end: 16 (" + hal.e + ")");
          cur.c(null, cur.c + 4, cur.d + 5); cur.a(0, 0);
          check(cur.e.equals("Mesh Curve: OFF") && d.po.getProperty("detailCurve").equals("0.0"), "Mesh Curve at the left end: OFF = 0.0 (" + cur.e + ", " + d.po.getProperty("detailCurve") + ")");
          cur.setFrom(cur.c + 4 + (150 - 8)); cur.a(0, 0);
          check(cur.e.equals("Mesh Curve: 3.0") && d.po.getProperty("detailCurve").equals("3.0"), "Mesh Curve at the right end: 3.0 (" + cur.e + ")");
          cur.setFrom(cur.c + 4 + (150 - 8) / 2); cur.a(0, 0);
          check(cur.e.equals("Mesh Curve: 1.5") && d.po.getProperty("detailCurve").equals("1.5"), "Mesh Curve in the middle: 1.5 (" + cur.e + ")");
          ful.setFrom(ful.c + 4 + 12); ful.a(0, 0); cur.setFrom(cur.c + 4 + 142 * 21 / 60); cur.a(0, 0);
          check(cur.e.equals("Mesh Curve: 1.05") || cur.e.equals("Mesh Curve: 1.0") || cur.e.equals("Mesh Curve: 1.1"), "Mesh Curve near 1.05 (" + cur.e + ")");
          // put them back for the sections below
          ful.setFrom(ful.c + 4 + 28); ful.a(0, 0); hal.setFrom(hal.c + 4 + 57); hal.a(0, 0); d.po.setProperty("fullTexCell", "1"); d.po.setProperty("halfTexCell", "2"); d.po.setProperty("detailCurve", "1.0"); }

        // ---- where the button goes
        for (boolean of : new boolean[] {false, true}) {
            da g = new da(); g.c = w; g.d = h;
            int n = of ? 4 : 8;
            for (int i = 0; i < n; i++) g.e.add(new ke(i, 0, 0, 150, 20, "o" + i));
            g.e.add(new ke(200, 0, 0, 200, 20, "Done"));
            DBGui.place(g, of);
            ke b = (ke) g.e.get(g.e.size() - 1);
            int x = of ? w / 2 - 155 : w / 2 - 155, y = of ? h / 6 + 21 * 2 - 10 : h / 6 + 24 * 4;
            check(b.e.equals("Distant Beta...") && b.c == x && b.d == y && b.a == 150 && b.b == 20 && g.e.size() == n + 2, (of ? "OptiFine: after the 4 options of Other..." : "vanilla: under GUI Scale") + " x=" + b.c + " y=" + b.d);
            DBGui.place(g, of);
            check(g.e.size() == n + 2, "it is added once");
            g.e.clear(); for (int i = 0; i < n + 1; i++) g.e.add(new ke(i == n ? 200 : i, 0, 0, 150, 20, "o"));
            DBGui.place(g, of);
            ke b2 = (ke) g.e.get(g.e.size() - 1);
            check(b2.c == w / 2 - 155 + (n % 2) * 160, "after a rebuild of the screen it is added again");
        }

        // ---- Done & Apply: files rewritten, settings take effect
        Method lc = mod_DistantBeta.class.getDeclaredMethod("loadConfig"); lc.setAccessible(true);
        lc.invoke(null);
        DBGui.Draft real = new DBGui.Draft();
        check(real.po.getProperty("radius").equals("40") && real.pn.getProperty("radius", "32").equals("32"), "the draft starts from the files");
        DBGui.Page rm = page(0, real, w, h), ro = page(1, real, w, h), rn = page(2, real, w, h), ra = page(6, real, w, h), rop = page(4, real, w, h);
        ((DBGui.Btn) rm.items.get(3)).click(rm);                                  // High Detail OFF
        ((DBGui.Btn) rm.items.get(11)).click(rm);                                 // Remove Distant Fog ON
        DBGui.Slider rr = (DBGui.Slider) ro.items.get(0); rr.c(null, rr.c + 4, rr.d + 5); rr.a(0, 0);    // radius 0 (OFF)
        DBGui.Slider nr = (DBGui.Slider) rn.items.get(0); nr.c(null, nr.c + 4 + 142, nr.d + 5); nr.a(0, 0);    // Nether radius 128
        ((DBGui.Btn) rn.items.get(2)).click(rn);                                  // Nether Populate OFF > Vanilla
        DBGui.Fld rev = (DBGui.Fld) ra.items.get(3); rev.box.a("250"); 
        DBGui.Fld sq = (DBGui.Fld) ra.items.get(6); sq.box.a("abc");
        ra.commitFields();
        DBGui.Slider thr = (DBGui.Slider) rop.items.get(5); thr.c(null, thr.c + 4, thr.d + 5); thr.a(0, 0);      // threads HALF
        ((DBGui.Btn) page(3, real, w, h).items.get(0)).click(page(3, real, w, h));
        check(Integer.parseInt(String.valueOf(get(mod_DistantBeta.class, "radius", null))) == 640 && (Boolean) get(mod_DistantBeta.class, "highDetailRender", null), "nothing has changed before Done & Apply");
        check(!real.needsRestart() == false, "the draft needs a restart (radius, high detail ...)");
        real.apply();
        check((Integer) get(mod_DistantBeta.class, "radius", null) == 0 && !(Boolean) get(mod_DistantBeta.class, "highDetailRender", null) && (Boolean) get(mod_DistantBeta.class, "removeLodFog", null), "applied: radius 0 (off), high detail off, distant fog removed (radius " + get(mod_DistantBeta.class, "radius", null) + ")");
        check((Float) get(mod_DistantBeta.class, "revealSpeed", null) == 250f && (Integer) get(mod_DistantBeta.class, "squeezeFrames", null) == 4, "text fields applied: reveal 250, bad squeeze frames stays 4");
        check(!(Boolean) get(mod_DistantBeta.class, "animateWater", null), "animate water applied");
        check("half".equals(get(mod_DistantBeta.class, "meshThreadsText", null)), "threads HALF");
        String ot = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
        String nt = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBetaNether.properties").toPath()));
        check(ot.contains("\nradius=0\n") && ot.contains("highDetailRender=false") && ot.contains("removeLodFog=true") && ot.contains("revealSpeed=250.0") && ot.contains("meshThreads=half") && ot.contains("animateWater=false"), "DistantBeta.properties written");
        check(nt.contains("radius=128") && nt.contains("netherPopulate=vanilla"), "DistantBetaNether.properties written: " + nt.split("\n")[2]);
        // the five settings that used to be per dimension are global: one control, one file
        { DBGui.Draft bd = new DBGui.Draft(); DBGui.Page op = page(4, bd, w, h);
          ((DBGui.Btn) op.items.get(2)).click(op); ((DBGui.Btn) page(5, bd, w, h).items.get(3)).click(page(5, bd, w, h));
          check(bd.po.getProperty("frustumCulling").equals("false") && bd.po.getProperty("fenceConnections").equals("true") && bd.pn.getProperty("frustumCulling") == null && bd.pn.getProperty("fenceConnections") == null, "they are edited in DistantBeta.properties only");
          bd.apply();
          check(!(Boolean) get(mod_DistantBeta.class, "frustumCulling", null) && (Boolean) get(mod_DistantBeta.class, "fenceConnections", null), "and applied");
          String nf = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBetaNether.properties").toPath()));
          check(!nf.contains("enabled=") && !nf.contains("textures=") && !nf.contains("frustumCulling") && !nf.contains("caveCulling") && !nf.contains("fenceConnections"), "the Nether file does not have them"); }
        // Always Show Paintings / Always Show Signs: on by default, on the Misc screen after Disable Far Plane, global, applied live
        { DBGui.Draft pd = new DBGui.Draft(); DBGui.Page mp = page(5, pd, w, h);
          check((Boolean) get(mod_DistantBeta.class, "alwaysRenderPaintings", null) && (Boolean) get(mod_DistantBeta.class, "alwaysRenderSigns", null), "both default to true");
          ((DBGui.Btn) mp.items.get(1)).click(mp);
          check(pd.po.getProperty("alwaysRenderPaintings").equals("false") && !"false".equals(pd.po.getProperty("alwaysRenderSigns")), "clicking Always Show Paintings writes false");
          check(!pd.needsRestart(), "they are applied live");
          mp = page(5, pd, w, h);
          check(((DBGui.Btn) mp.items.get(1)).e.equals("Always Show Paintings: OFF") && ((DBGui.Btn) mp.items.get(2)).e.equals("Always Show Signs: ON"), "labels: " + ((DBGui.Btn) mp.items.get(1)).e + ", " + ((DBGui.Btn) mp.items.get(2)).e);
          ((DBGui.Btn) mp.items.get(2)).click(mp);
          pd.apply();
          check(!(Boolean) get(mod_DistantBeta.class, "alwaysRenderPaintings", null) && !(Boolean) get(mod_DistantBeta.class, "alwaysRenderSigns", null), "applied: both off");
          String of2 = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(of2.contains("alwaysRenderPaintings=false\nalwaysRenderSigns=false\n"), "written to DistantBeta.properties");
          String nf2 = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBetaNether.properties").toPath()));
          check(!nf2.contains("alwaysRender"), "not in the Nether file");
          DBGui.Draft pd2 = new DBGui.Draft(); pd2.po.setProperty("alwaysRenderPaintings", "true"); pd2.po.setProperty("alwaysRenderSigns", "true"); pd2.apply();
          check((Boolean) get(mod_DistantBeta.class, "alwaysRenderPaintings", null) && (Boolean) get(mod_DistantBeta.class, "alwaysRenderSigns", null), "and back on"); }
        // a draft with only live settings does not rebuild
        DBGui.Draft live = new DBGui.Draft();
        check(!live.needsRestart(), "a fresh draft needs nothing");
        live.po.setProperty("fogStart", "3.0"); live.po.setProperty("animateLava", "false"); live.po.setProperty("skyFog", "custom");
        check(!live.needsRestart(), "fog, animation and sky settings are live");
        live.po.setProperty("radius", "9");
        check(live.needsRestart(), "radius needs a rebuild");
        // Cloud Height: Default, then 1-150 blocks; applied live
        { DBGui.Draft cd = new DBGui.Draft(); DBGui.Page mp = page(0, cd, w, h);
          DBGui.Slider ch = (DBGui.Slider) mp.items.get(7);
          check(ch.e.equals("Cloud Height: Default") && ch.spec.count() == 151 && ch.spec.text(1).equals("1") && ch.spec.text(150).equals("150"), "Cloud Height: Default, 1-150");
          ch.c(null, ch.c + 4 + 71, ch.d + 5); ch.a(0, 0);                         // about the middle
          int mid = Integer.parseInt(cd.po.getProperty("cloudHeight"));
          check(mid > 60 && mid < 90 && ch.e.equals("Cloud Height: " + mid), "slider sets cloudHeight (" + mid + ")");
          check(!cd.needsRestart(), "cloud height is live: the distant terrain is not rebuilt");
          cd.po.setProperty("cloudHeight", "40"); cd.apply();
          check((Integer) get(mod_DistantBeta.class, "cloudHeight", null) == 40, "applied: 40");
          String of = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(of.contains("blockLight=true\n# cloudHeight=0 (default); 1-150\ncloudHeight=40\n# cloudRadius=0 (automatic); 16-128\ncloudRadius=0\n") && of.contains("# Misc\ndisableFarPlane=true\nalwaysRenderPaintings=true\nalwaysRenderSigns=true\nfenceConnections="), "written in the order of the screens: Cloud Height after Render Lights, Disable Far Plane first on Misc: " + of.substring(of.indexOf("# Misc")));
          cd.po.setProperty("cloudHeight", "999"); cd.apply();
          check((Integer) get(mod_DistantBeta.class, "cloudHeight", null) == 150, "limited to 150");
          cd.po.setProperty("cloudHeight", "-4"); cd.apply();
          check((Integer) get(mod_DistantBeta.class, "cloudHeight", null) == 0, "limited to 0");
          cd.po.setProperty("cloudHeight", "abc"); cd.apply();
          check((Integer) get(mod_DistantBeta.class, "cloudHeight", null) == 0, "not a number: default");
          // the patched game code asks DBClouds.height(WorldProvider): the world's 108 plus the setting
          xa prov = new rh();
          cd.po.setProperty("cloudHeight", "40"); cd.apply();
          check(DBClouds.height(prov) == prov.d() + 40f, "clouds at " + DBClouds.height(prov) + " (world " + prov.d() + " + 40)");
          cd.po.setProperty("cloudHeight", "0"); cd.apply();
          check(DBClouds.height(prov) == prov.d(), "0 leaves the game's height");
          cd.po.setProperty("cloudHeight", "40"); cd.po.setProperty("enabled", "false"); cd.apply();
          check(DBClouds.height(prov) == prov.d(), "Enable OFF leaves the game's height");
          cd.po.setProperty("enabled", "true"); cd.po.setProperty("cloudHeight", "0"); cd.apply(); }
        // Enable Nether OFF at apply: the Nether is not drawn
        DBGui.Draft off = new DBGui.Draft(); off.po.setProperty("enableNether", "false"); off.apply();
        check(get(mod_DistantBeta.class, "cfgNether", null) == null, "Enable Nether OFF: no Nether settings");
        DBGui.Draft on = new DBGui.Draft(); on.po.setProperty("enableNether", "true"); on.apply();
        check(get(mod_DistantBeta.class, "cfgNether", null) != null, "Enable Nether ON again");
        // DistantBetaGui.properties
        { Properties gp = new Properties();
          Method pg = mod_DistantBeta.class.getDeclaredMethod("parseGui", Properties.class); pg.setAccessible(true);
          pg.invoke(null, gp);
          check(mod_DistantBeta.addVideoSettingsButton && !mod_DistantBeta.enableKeybind && mod_DistantBeta.openGuiKey == 25 && mod_DistantBeta.openGuiKeyText.equals("p"), "gui file defaults: addVideoSettingsButton=true, enableKeybind=false, openGuiKey=p");
          check(mod_DistantBeta.guiText().equals("addVideoSettingsButton=true\nenableKeybind=false\n# openGuiKey=a letter, a digit or the name of a key (F6, INSERT, ...)\nopenGuiKey=p\n"), "gui file text");
          gp.setProperty("addVideoSettingsButton", "false"); gp.setProperty("enableKeybind", "TRUE"); gp.setProperty("openGuiKey", "f6");
          pg.invoke(null, gp);
          check(!mod_DistantBeta.addVideoSettingsButton && mod_DistantBeta.enableKeybind && mod_DistantBeta.openGuiKey == 64 && mod_DistantBeta.openGuiKeyText.equals("F6"), "gui file: button off, keybind on, F6 (" + mod_DistantBeta.openGuiKey + " " + mod_DistantBeta.openGuiKeyText + ")");
          gp.setProperty("openGuiKey", "K"); pg.invoke(null, gp);
          check(mod_DistantBeta.openGuiKey == 37 && mod_DistantBeta.openGuiKeyText.equals("k"), "gui file: K = key 37, written as k");
          gp.setProperty("openGuiKey", "nonsense"); pg.invoke(null, gp);
          check(mod_DistantBeta.openGuiKey == 25 && mod_DistantBeta.openGuiKeyText.equals("p"), "gui file: not a key = p");
          gp.setProperty("openGuiKey", "ESCAPE"); pg.invoke(null, gp);
          check(mod_DistantBeta.openGuiKey == 25, "gui file: Escape is no key for it");
          gp.setProperty("openGuiKey", "7"); pg.invoke(null, gp);
          check(mod_DistantBeta.openGuiKey == 8 && mod_DistantBeta.openGuiKeyText.equals("7"), "gui file: a digit");
          check(DBGui.mainPage(null).parent == null && DBGui.mainPage(null).kind == DBGui.MAIN, "the main screen opened by the key goes back to the game (no screen behind it)");
          boolean[] seq = {false, true, true, false, true}; boolean[] exp = {false, true, false, false, true}; boolean ok = true;
          for (int i = 0; i < seq.length; i++) ok &= DBGui.edge(seq[i]) == exp[i];
          check(ok, "the key counts once per press, not while held");
          File gf = new File(System.getProperty("user.home"), ".minecraft/config/DistantBetaGui.properties");
          lc.invoke(null);
          check(gf.exists() && new String(java.nio.file.Files.readAllBytes(gf.toPath())).equals(mod_DistantBeta.guiText()), "DistantBetaGui.properties is written at start-up");
          // a button on the Video Settings can be turned off
          mod_DistantBeta.addVideoSettingsButton = false;
          da g = new da(); g.c = w; g.d = h; for (int i = 0; i < 8; i++) g.e.add(new ke(i, 0, 0, 150, 20, "o")); g.e.add(new ke(200, 0, 0, 200, 20, "Done"));
          int before = g.e.size();
          DBGui.hook(null, g);
          check(g.e.size() == before, "addVideoSettingsButton=false: no button (the hook does nothing)");
        }
        // Remove Distant Fog: while Remove Vanilla Fog is OFF the game's fog covers the distant terrain, so it is greyed out and counts as ON (its own value is kept)
        { DBGui.Draft fd2 = new DBGui.Draft(); fd2.po.setProperty("removeVanillaFog", "true"); fd2.po.setProperty("removeLodFog", "false");
          DBGui.Page mp = page(0, fd2, w, h);
          DBGui.Toggle van = (DBGui.Toggle) mp.items.get(10), lodf = (DBGui.Toggle) mp.items.get(11);
          check(van.e.equals("Remove Vanilla Fog: ON") && lodf.e.equals("Remove Distant Fog: OFF") && lodf.g, "Remove Vanilla Fog ON: Remove Distant Fog works as set (" + lodf.e + ")");
          van.click(mp);
          check(van.e.equals("Remove Vanilla Fog: OFF") && fd2.po.getProperty("removeVanillaFog").equals("false"), "Remove Vanilla Fog turned OFF");
          check(lodf.e.equals("Remove Distant Fog: ON") && !lodf.g, "Remove Vanilla Fog OFF: Remove Distant Fog is shown ON and greyed out (" + lodf.e + ", enabled " + lodf.g + ")");
          lodf.click(mp);
          check(fd2.po.getProperty("removeLodFog").equals("false") && lodf.e.equals("Remove Distant Fog: ON"), "a click on it does nothing, the setting stays false");
          { DBGui.Page mp2 = page(0, fd2, w, h); DBGui.Toggle l2 = (DBGui.Toggle) mp2.items.get(11);
            check(l2.e.equals("Remove Distant Fog: ON") && !l2.g, "a screen opened again shows it the same way"); }
          van.click(mp);
          check(van.e.equals("Remove Vanilla Fog: ON") && lodf.e.equals("Remove Distant Fog: OFF") && lodf.g && fd2.po.getProperty("removeLodFog").equals("false"), "Remove Vanilla Fog back ON: Remove Distant Fog is back as it was (" + lodf.e + ")");
          lodf.click(mp);
          check(lodf.e.equals("Remove Distant Fog: ON") && lodf.g && fd2.po.getProperty("removeLodFog").equals("true"), "and works again");
          van.click(mp);
          check(!lodf.g && lodf.e.equals("Remove Distant Fog: ON") && fd2.po.getProperty("removeLodFog").equals("true"), "removeLodFog=true is kept while it is greyed out");
          fd2.apply();
          check(!mod_DistantBeta.removeVanillaFog && mod_DistantBeta.removeLodFog && mod_DistantBeta.lodFogOff(), "applied: the file values are kept, the LOD fog's own ramp is off");
          DBGui.Draft fd3 = new DBGui.Draft(); fd3.po.setProperty("removeVanillaFog", "true"); fd3.po.setProperty("removeLodFog", "false"); fd3.apply();
        }

        // ---- Exact Textures: before Extreme Distant Terrain, ON by default, applied live
        { final DBGui.Draft ed = new DBGui.Draft(new Properties(), new Properties());
          DBGui.Page op = page(4, ed, w, h);
          DBGui.Toggle et = (DBGui.Toggle) op.items.get(6), ex = (DBGui.Toggle) op.items.get(7);
          check(et.e.equals("Exact Textures: ON") && ex.e.equals("Extreme Distant Terrain: OFF") && !ed.po.containsKey("exactTextures"), "Exact Textures: ON at the start, right before Extreme Distant Terrain (nothing written to the draft)");
          et.click(op);
          check(et.e.equals("Exact Textures: OFF") && ed.po.getProperty("exactTextures").equals("false") && !ed.needsRestart(), "a click turns it OFF, applied live (no restart of the terrain)");
          et.click(op);
          check(et.e.equals("Exact Textures: ON") && ed.po.getProperty("exactTextures").equals("true") && !ed.needsRestart(), "and ON again");
          final DBGui.Draft ad2 = new DBGui.Draft();
          ad2.po.setProperty("exactTextures", "false"); ad2.apply();
          check(!(Boolean) get(mod_DistantBeta.class, "exactTextures", null), "applied: OFF");
          String af = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(af.indexOf("exactTextures=false") > af.indexOf("meshThreads=") && af.indexOf("exactTextures=false") < af.indexOf("extremeDistantTerrain=") && af.indexOf("extremeDistantTerrain=") < af.indexOf("# Misc"), "written after meshThreads, right before extremeDistantTerrain");
          final DBGui.Draft rd2 = new DBGui.Draft(); rd2.po.setProperty("exactTextures", "true"); rd2.apply();
          check((Boolean) get(mod_DistantBeta.class, "exactTextures", null), "applied: ON again");
        }

        // ---- Block Rotation: last on the Misc screen (after Fence Block Connections), ON by default, applied live
        { final DBGui.Draft bd = new DBGui.Draft(new Properties(), new Properties());
          DBGui.Page mp = page(5, bd, w, h);
          check(mp.items.size() == 6 && ((DBGui.Btn) mp.items.get(3)).e.equals("Fence Block Connections: OFF"), "the Misc screen has six items, Fence Block Connections fourth");
          DBGui.Toggle bt = (DBGui.Toggle) mp.items.get(4);
          check(bt.e.equals("Block Rotation: ON") && !bd.po.containsKey("blockRotation"), "Block Rotation: ON at the start, after Fence Block Connections (nothing written to the draft)");
          bt.click(mp);
          check(bt.e.equals("Block Rotation: OFF") && bd.po.getProperty("blockRotation").equals("false") && !bd.needsRestart(), "a click turns it OFF, applied live (no restart of the terrain)");
          bt.click(mp);
          check(bt.e.equals("Block Rotation: ON") && bd.po.getProperty("blockRotation").equals("true") && !bd.needsRestart(), "and ON again");
          final DBGui.Draft ad3 = new DBGui.Draft();
          ad3.po.setProperty("blockRotation", "false"); ad3.apply();
          check(!(Boolean) get(mod_DistantBeta.class, "blockRotation", null), "applied: OFF");
          String bf = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(bf.indexOf("blockRotation=false") > bf.indexOf("fenceConnections=") && bf.indexOf("blockRotation=false") < bf.indexOf("flowingLiquids="), "written after fenceConnections, before flowingLiquids");
          final DBGui.Draft rd3 = new DBGui.Draft(); rd3.po.setProperty("blockRotation", "true"); rd3.apply();
          check((Boolean) get(mod_DistantBeta.class, "blockRotation", null), "applied: ON again");
        }

        // ---- Flowing Liquids: after Block Rotation, last on the Misc screen, ON by default, applied live
        { final DBGui.Draft fd0 = new DBGui.Draft(new Properties(), new Properties());
          DBGui.Page mp = page(5, fd0, w, h);
          check(((DBGui.Btn) mp.items.get(4)).e.equals("Block Rotation: ON"), "Block Rotation is fifth on the Misc screen");
          DBGui.Toggle ft = (DBGui.Toggle) mp.items.get(5);
          check(ft.e.equals("Flowing Liquids: ON") && !fd0.po.containsKey("flowingLiquids"), "Flowing Liquids: ON at the start, after Block Rotation (nothing written to the draft)");
          ft.click(mp);
          check(ft.e.equals("Flowing Liquids: OFF") && fd0.po.getProperty("flowingLiquids").equals("false") && !fd0.needsRestart(), "a click turns it OFF, applied live (no restart of the terrain)");
          ft.click(mp);
          check(ft.e.equals("Flowing Liquids: ON") && fd0.po.getProperty("flowingLiquids").equals("true") && !fd0.needsRestart(), "and ON again");
          final DBGui.Draft ad4 = new DBGui.Draft();
          ad4.po.setProperty("flowingLiquids", "false"); ad4.apply();
          check(!(Boolean) get(mod_DistantBeta.class, "flowingLiquids", null), "applied: OFF");
          String ff = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(ff.indexOf("flowingLiquids=false") > ff.indexOf("blockRotation=") && ff.indexOf("flowingLiquids=false") < ff.indexOf("# Advanced"), "written after blockRotation, last of the Misc section");
          final DBGui.Draft rd4 = new DBGui.Draft(); rd4.po.setProperty("flowingLiquids", "true"); rd4.apply();
          check((Boolean) get(mod_DistantBeta.class, "flowingLiquids", null), "applied: ON again");
        }

        // ---- Extreme Distant Terrain: the Radius slider goes up to 256 in steps of 2 (the other radius sliders stay at 128), and follows the setting as the draft has it, before Done & Apply
        { DBGui.RadiusSpec r1 = new DBGui.RadiusSpec(false), r2 = new DBGui.RadiusSpec(true);
          check(r1.count() == 129 && r1.text(0).equals("OFF") && r1.text(1).equals("1") && r1.raw(128).equals("128") && r1.indexOf("200", "40") == 128 && r1.indexOf("x", "40") == 40 && r1.indexOf("-3", "40") == 0, "RadiusSpec without the setting: OFF, 1-128");
          check(r2.count() == 129 && r2.text(0).equals("OFF") && r2.text(1).equals("2") && r2.raw(64).equals("128") && r2.raw(128).equals("256") && r2.indexOf("256", "40") == 128 && r2.indexOf("40", "40") == 20 && r2.indexOf("41", "40") == 21 && r2.indexOf("999", "40") == 128 && r2.indexOf("x", "40") == 20, "RadiusSpec with the setting: OFF, 2-256 in steps of 2");
          check(r2.shown("41", 21).equals("41") && r2.shown("42", 21).equals("42") && r2.shown("0", 0).equals("OFF") && r2.shown("junk", 20).equals("40") && r1.shown("200", 128).equals("200") && r1.shown("128", 128).equals("128") && r1.shown("64", 64).equals("64"), "an odd value, or one past the end, is shown as it is");
          final DBGui.Draft xd = new DBGui.Draft(new Properties(), new Properties());
          DBGui.Page op = page(4, xd, w, h);
          DBGui.Toggle ex = (DBGui.Toggle) op.items.get(7);
          check(ex.e.equals("Extreme Distant Terrain: OFF") && !xd.po.containsKey("extremeDistantTerrain"), "Extreme Distant Terrain: OFF at the start");
          ex.click(op);
          check(ex.e.equals("Extreme Distant Terrain: ON") && xd.po.getProperty("extremeDistantTerrain").equals("true"), "a click turns it ON (in the draft)");
          DBGui.Page xo = page(1, xd, w, h), xn = page(2, xd, w, h);
          DBGui.Slider xr = (DBGui.Slider) xo.items.get(0);
          check(xr.e.equals("Radius: 40") && xr.spec.count() == 129, "the Radius slider has the 2 step positions at once, before Done & Apply (40 shown as 40)");
          xr.setFrom(xr.c + 4 + (150 - 8)); xr.a(0, 0);
          check(xd.po.getProperty("radius").equals("256") && xr.e.equals("Radius: 256") && xr.position() == 1f, "right end: 256");
          xr.setFrom(xr.c + 4 + (150 - 8) / 2); xr.a(0, 0);
          check(xd.po.getProperty("radius").equals("128") && xr.e.equals("Radius: 128"), "middle: 128");
          xr.setFrom(xr.c + 4 + (150 - 8) / 128); xr.a(0, 0);
          check(xd.po.getProperty("radius").equals("2") && xr.e.equals("Radius: 2"), "one step above OFF: 2 (" + xr.e + ")");
          xr.setFrom(xr.c + 4 + 3 * (150 - 8) / 128); xr.a(0, 0);
          check(xd.po.getProperty("radius").equals("6") && xr.e.equals("Radius: 6"), "three steps: 6 (" + xr.e + ")");
          xr.setFrom(xr.c + 4); xr.a(0, 0);
          check(xd.po.getProperty("radius").equals("0") && xr.e.equals("Radius: OFF"), "left end: OFF");
          DBGui.Slider xnr = (DBGui.Slider) xn.items.get(0);
          xnr.setFrom(xnr.c + 4 + (150 - 8)); xnr.a(0, 0);
          check(xd.pn.getProperty("radius").equals("256") && xnr.e.equals("Radius: 256"), "the Nether Radius slider too");
          for (int k : new int[] {1, 2}) {                                       // High Detail Radius, Seabed Radius (Overworld) keep their 128
              DBGui.Slider o2 = (DBGui.Slider) xo.items.get(k);
              o2.setFrom(o2.c + 4 + (150 - 8)); o2.a(0, 0);
              check(o2.spec.count() == 129 && o2.e.endsWith(": 128") && xd.po.getProperty(k == 1 ? "highDetailRadius" : "seabedRadius").equals("128"), (k == 1 ? "High Detail Radius" : "Seabed Radius") + " stays at 128 (" + o2.e + ")");
          }
          // an odd radius: shown as it is, until the slider is moved, then the even value of the new position
          xd.po.setProperty("radius", "41");
          DBGui.Slider xo2 = (DBGui.Slider) page(1, xd, w, h).items.get(0);
          check(xo2.e.equals("Radius: 41") && xd.po.getProperty("radius").equals("41"), "an odd radius is shown as 41 and kept (" + xo2.e + ")");
          xo2.setFrom(xo2.c + 4 + 20 * (150 - 8) / 128); xo2.a(0, 0);
          check(xd.po.getProperty("radius").equals("40") && xo2.e.equals("Radius: 40"), "moved: 40, from the new position (" + xo2.e + ")");
          xd.po.setProperty("radius", "41"); xd.po.setProperty("highDetailRadius", "7");
          DBGui.Page again = page(1, xd, w, h);
          check(((DBGui.Slider) again.items.get(0)).e.equals("Radius: 41") && ((DBGui.Slider) again.items.get(1)).e.equals("High Detail Radius: 7"), "a screen opened again shows the odd 41 as it is; other sliders are not changed");
          // turned OFF while the radius is beyond 128: the radius stays as it is, the handle is at the right end
          xd.po.setProperty("radius", "200");
          ex.click(op);
          check(ex.e.equals("Extreme Distant Terrain: OFF") && xd.po.getProperty("extremeDistantTerrain").equals("false"), "turned OFF");
          DBGui.Slider xo3 = (DBGui.Slider) page(1, xd, w, h).items.get(0);
          check(xo3.spec.count() == 129 && xo3.e.equals("Radius: 200") && xo3.position() == 1f && xd.po.getProperty("radius").equals("200"), "OFF: radius 200 stays and is shown, the handle at its maximum point (" + xo3.e + ")");
          xo3.setFrom(xo3.c + 4 + (150 - 8) / 2); xo3.a(0, 0);
          check(xd.po.getProperty("radius").equals("64") && xo3.e.equals("Radius: 64"), "moved: from the new position (64)");
          xd.po.setProperty("radius", "200");
          xo3.setFrom(xo3.c + 4 + (150 - 8)); xo3.a(0, 0);
          check(xd.po.getProperty("radius").equals("128") && xo3.e.equals("Radius: 128"), "moved to the right end: 128");
          ex.click(op); ex.click(op);
          check(page(1, xd, w, h).items.size() == 12, "the screen has the same controls");
        }
        // Done & Apply with it: the file keeps a radius above the clamp, the clamp counts inside
        { DBGui.Draft ad = new DBGui.Draft();
          ad.po.setProperty("extremeDistantTerrain", "true"); ad.po.setProperty("radius", "200"); ad.pn.setProperty("radius", "180");
          ad.apply();
          check((Integer) get(mod_DistantBeta.class, "radius", null) == 200 * 16 && (Boolean) get(mod_DistantBeta.class, "extremeDistantTerrain", null), "applied ON: 200 chunks (" + get(mod_DistantBeta.class, "radius", null) + ")");
          String of = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(of.contains("meshThreads=") && of.indexOf("extremeDistantTerrain=true") > of.indexOf("meshThreads=") && of.indexOf("extremeDistantTerrain=true") < of.indexOf("# Misc") && of.contains("\nradius=200\n"), "written after meshThreads, radius=200");
          DBGui.Draft bd = new DBGui.Draft();
          check(((DBGui.Slider) page(1, bd, w, h).items.get(0)).e.equals("Radius: 200") && ((DBGui.Slider) page(2, bd, w, h).items.get(0)).e.equals("Radius: 180"), "the draft shows 200 and 180 (the Nether too)");
          bd.po.setProperty("extremeDistantTerrain", "false");
          check(bd.needsRestart(), "turning it OFF needs the rebuild");
          bd.apply();
          of = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          String nf = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBetaNether.properties").toPath()));
          check(!(Boolean) get(mod_DistantBeta.class, "extremeDistantTerrain", null) && (Integer) get(mod_DistantBeta.class, "radius", null) == 128 * 16, "applied OFF: the clamp is 128 chunks (" + get(mod_DistantBeta.class, "radius", null) + ")");
          check(of.contains("extremeDistantTerrain=false") && of.contains("\nradius=200\n") && nf.contains("\nradius=180\n"), "the files keep radius 200 and 180 as they were");
          DBGui.Draft cd = new DBGui.Draft();
          DBGui.Slider cs = (DBGui.Slider) page(1, cd, w, h).items.get(0);
          check(cs.e.equals("Radius: 200") && cs.position() == 1f, "and the screen shows 200 with the handle at the end");
          cd.po.setProperty("extremeDistantTerrain", "true"); cd.po.setProperty("radius", "40"); cd.pn.setProperty("radius", "32"); cd.apply();
        }
        // ---- Water Transparency / Ice Transparency: after Animate Portal on the Animations screen, ON by default, applied without a rebuild of the whole terrain (the tiles notice and rebuild themselves), written after animatePortal
        { final DBGui.Draft td = new DBGui.Draft(new Properties(), new Properties());
          DBGui.Page ap = page(3, td, w, h);
          check(ap.items.size() == 6 && ((DBGui.Btn) ap.items.get(3)).e.equals("Animate Portal: ON"), "the Animations screen has the two toggles after Animate Portal");
          DBGui.Toggle tw = (DBGui.Toggle) ap.items.get(4), ti = (DBGui.Toggle) ap.items.get(5);
          check(tw.e.equals("Water Transparency: ON") && ti.e.equals("Ice Transparency: ON") && !td.po.containsKey("waterTransparency") && !td.po.containsKey("iceTransparency"), "both ON at the start (nothing written to the draft)");
          tw.click(ap);
          check(tw.e.equals("Water Transparency: OFF") && ti.e.equals("Ice Transparency: ON") && td.po.getProperty("waterTransparency").equals("false") && !td.needsRestart(), "a click turns Water Transparency OFF, applied live (no restart of the terrain)");
          ti.click(ap);
          check(ti.e.equals("Ice Transparency: OFF") && td.po.getProperty("iceTransparency").equals("false") && !td.needsRestart(), "Ice Transparency OFF too, still live");
          ti.click(ap); tw.click(ap);
          check(tw.e.equals("Water Transparency: ON") && ti.e.equals("Ice Transparency: ON") && td.po.getProperty("waterTransparency").equals("true") && td.po.getProperty("iceTransparency").equals("true"), "and ON again");
          final DBGui.Draft ad2 = new DBGui.Draft();
          ad2.po.setProperty("waterTransparency", "false"); ad2.po.setProperty("iceTransparency", "true");
          ad2.apply();
          check(!(Boolean) get(mod_DistantBeta.class, "waterTransparency", null) && (Boolean) get(mod_DistantBeta.class, "iceTransparency", null), "applied: water OFF, ice ON");
          String af = new String(java.nio.file.Files.readAllBytes(new java.io.File(System.getProperty("user.home"), ".minecraft/config/DistantBeta.properties").toPath()));
          check(af.indexOf("animatePortal=") >= 0 && af.indexOf("waterTransparency=false") > af.indexOf("animatePortal=") && af.indexOf("iceTransparency=true") > af.indexOf("waterTransparency=false") && af.indexOf("iceTransparency=true") < af.indexOf("# Optimization"), "written after animatePortal, in the Animations section");
          final DBGui.Draft rd = new DBGui.Draft();
          DBGui.Page rp = page(3, rd, w, h);
          check(((DBGui.Btn) rp.items.get(4)).e.equals("Water Transparency: OFF") && ((DBGui.Btn) rp.items.get(5)).e.equals("Ice Transparency: ON"), "the screen shows what the file holds");
          rd.po.setProperty("waterTransparency", "true"); rd.apply();
          check((Boolean) get(mod_DistantBeta.class, "waterTransparency", null), "applied ON again");
        }
        // ---- Nether Populate: OFF / Vanilla / Seeded / Exact, OFF when the file has nothing; written as false
        {   final DBGui.Draft nd = new DBGui.Draft(); nd.pn.remove("netherPopulate");
            final DBGui.Page np = page(2, nd, w, h); final DBGui.Btn nb = (DBGui.Btn) np.items.get(2);
            final String[] npWant = {"Nether Populate: OFF", "Nether Populate: Vanilla", "Nether Populate: Seeded", "Nether Populate: Exact", "Nether Populate: OFF"};
            boolean ok = nb.e.equals(npWant[0]); final StringBuilder got = new StringBuilder(nb.e); final String[] raws = new String[5]; raws[0] = nd.pn.getProperty("netherPopulate", "(none)");
            for (int i = 1; i < 5; i++) { nb.click(np); ok &= nb.e.equals(npWant[i]); got.append(" > ").append(nb.e); raws[i] = nd.pn.getProperty("netherPopulate"); }
            check(ok, "Nether Populate cycles " + got);
            check("vanilla".equals(raws[1]) && "seeded".equals(raws[2]) && "exact".equals(raws[3]) && "false".equals(raws[4]), "and writes false, vanilla, seeded, exact: " + Arrays.toString(raws)); }
        // ---- Live Setting Updates: after Extreme Distant Terrain, OFF by default; the setting itself is always immediate; with it ON every change is applied and saved at once
        {   final String home = System.getProperty("user.home");
            final java.io.File of0 = new java.io.File(home, ".minecraft/config/DistantBeta.properties"), nf0 = new java.io.File(home, ".minecraft/config/DistantBetaNether.properties");
            final DBGui.Draft ld = new DBGui.Draft();
            final DBGui.Page op = page(4, ld, w, h);
            final DBGui.Toggle lt = (DBGui.Toggle) op.items.get(8);
            check(op.items.size() == 9 && ((DBGui.Btn) op.items.get(7)).e.startsWith("Extreme Distant Terrain: ") && lt.e.equals("Live Setting Updates: OFF") && !ld.live() && !(Boolean) get(mod_DistantBeta.class, "liveSettings", null),
                  "Live Setting Updates: OFF by default, after Extreme Distant Terrain (" + op.items.size() + ", " + ((DBGui.Btn) op.items.get(7)).e + ", " + lt.e + ", " + ld.live() + ", " + get(mod_DistantBeta.class, "liveSettings", null) + ")");
            // OFF: a change waits for Done & Apply, as it always did
            final boolean fire0 = (Boolean) get(mod_DistantBeta.class, "animateFire", null), water0 = (Boolean) get(mod_DistantBeta.class, "animateWater", null);
            final DBGui.Page an = page(3, ld, w, h);
            ((DBGui.Btn) an.items.get(2)).click(an);                                          // Animate Fire
            check((Boolean) get(mod_DistantBeta.class, "animateFire", null) == fire0 && ld.po.getProperty("animateFire").equals(String.valueOf(!fire0)), "OFF: the click only changes the draft");
            // turning it ON takes effect at once, and with it what the draft had until then
            final int r0 = mod_DistantBeta.restarts;
            lt.click(op);
            check(lt.e.equals("Live Setting Updates: ON") && ld.live() && (Boolean) get(mod_DistantBeta.class, "liveSettings", null), "a click turns it ON, in effect at once");
            String t1 = new String(java.nio.file.Files.readAllBytes(of0.toPath()));
            check(t1.indexOf("liveSettings=true") > t1.indexOf("extremeDistantTerrain=") && t1.indexOf("liveSettings=true") < t1.indexOf("# Misc"), "saved at once, after extremeDistantTerrain");
            check((Boolean) get(mod_DistantBeta.class, "animateFire", null) == !fire0 && t1.contains("animateFire=" + !fire0) && mod_DistantBeta.restarts == r0 && !ld.needsRestart(), "what the draft had is applied with it (a live setting: no rebuild)");
            // ON: a live setting (no rebuild) at once
            ((DBGui.Btn) an.items.get(0)).click(an);                                          // Animate Water
            String t2 = new String(java.nio.file.Files.readAllBytes(of0.toPath()));
            check((Boolean) get(mod_DistantBeta.class, "animateWater", null) == !water0 && t2.contains("animateWater=" + !water0) && mod_DistantBeta.restarts == r0, "ON: Animate Water takes effect and is saved at once, no rebuild");
            // ON: a setting that needs the terrain rebuilt, at once
            final boolean tex0 = (Boolean) get(mod_DistantBeta.class, "textures", null);
            final DBGui.Page opt = page(4, ld, w, h);
            ((DBGui.Btn) opt.items.get(0)).click(opt);                                        // Textures
            check((Boolean) get(mod_DistantBeta.class, "textures", null) == !tex0 && mod_DistantBeta.restarts == r0 + 1 && new String(java.nio.file.Files.readAllBytes(of0.toPath())).contains("textures=" + !tex0), "ON: Textures takes effect at once, the terrain is rebuilt once");
            ((DBGui.Btn) opt.items.get(0)).click(opt);
            check((Boolean) get(mod_DistantBeta.class, "textures", null) == tex0 && mod_DistantBeta.restarts == r0 + 2 && !ld.needsRestart(), "and back");
            // ON: a slider that needs no rebuild follows the handle at every step
            final DBGui.Page mn = page(0, ld, w, h);
            final DBGui.Slider ch = (DBGui.Slider) mn.items.get(7);                           // Cloud Height
            ch.c(null, ch.c + 4 + 71, ch.d + 5);
            final int h1 = (Integer) get(mod_DistantBeta.class, "cloudHeight", null);
            check(ch.dragging && h1 > 60 && h1 < 90 && h1 == Integer.parseInt(ld.po.getProperty("cloudHeight")), "Cloud Height: applied when the handle is pressed (" + h1 + ") before it is let go");
            ch.setFrom(ch.c + 4 + (150 - 8));
            check((Integer) get(mod_DistantBeta.class, "cloudHeight", null) == 150 && new String(java.nio.file.Files.readAllBytes(of0.toPath())).contains("cloudHeight=150"), "and at every step while it is dragged: 150, saved");
            ch.a(0, 0);
            check(mod_DistantBeta.restarts == r0 + 2, "no rebuild for a cloud slider");
            ch.c(null, ch.c + 4, ch.d + 5); ch.a(0, 0);
            check((Integer) get(mod_DistantBeta.class, "cloudHeight", null) == 0, "back to Default");
            // ON: a slider that needs a rebuild takes effect when it is let go
            final DBGui.Page lvow = page(1, ld, w, h);
            final DBGui.Slider lrad = (DBGui.Slider) lvow.items.get(0);                          // Radius
            final int rr0 = (Integer) get(mod_DistantBeta.class, "radius", null);
            lrad.c(null, lrad.c + 4 + (150 - 8), lrad.d + 5);
            check(lrad.dragging && (Integer) get(mod_DistantBeta.class, "radius", null) == rr0 && mod_DistantBeta.restarts == r0 + 2 && ld.po.getProperty("radius").equals(lrad.spec.raw(lrad.spec.count() - 1)), "Radius dragged to the end: the draft has it, the game does not yet (" + lrad.dragging + ", " + get(mod_DistantBeta.class, "radius", null) + " vs " + rr0 + ", " + mod_DistantBeta.restarts + " vs " + (r0 + 2) + ", " + ld.po.getProperty("radius") + ")");
            lrad.setFrom(lrad.c + 4 + (150 - 8) / 2);
            check((Integer) get(mod_DistantBeta.class, "radius", null) == rr0 && mod_DistantBeta.restarts == r0 + 2, "still nothing while the handle moves");
            lrad.a(0, 0);
            final int rr1 = (Integer) get(mod_DistantBeta.class, "radius", null);
            check(rr1 == Integer.parseInt(ld.po.getProperty("radius")) * 16 && rr1 != rr0 && mod_DistantBeta.restarts == r0 + 3 && new String(java.nio.file.Files.readAllBytes(of0.toPath())).contains("\nradius=" + rr1 / 16 + "\n"), "let go: applied and saved, one rebuild (radius " + rr1 / 16 + ")");
            lrad.c(null, lrad.c + 4 + Math.round(lrad.position() * 142), lrad.d + 5); lrad.a(0, 0);
            check(mod_DistantBeta.restarts == r0 + 3, "pressing it where it is changes nothing: no rebuild");
            // ON: a live slider of the Nether screen goes to the Nether file
            final DBGui.Page lvnt = page(2, ld, w, h);
            final DBGui.Slider nfog = (DBGui.Slider) lvnt.items.get(8);                         // Fog Start
            check(nfog.e.startsWith("Fog Start"), "the ninth control of the Nether screen is Fog Start");
            nfog.c(null, nfog.c + 4 + 142, nfog.d + 5); nfog.a(0, 0);
            check(new String(java.nio.file.Files.readAllBytes(nf0.toPath())).contains("fogStart=10.0") && mod_DistantBeta.restarts == r0 + 3, "Fog Start of the Nether: saved in the Nether file at once, no rebuild");
            nfog.c(null, nfog.c + 4 + (int) (142 * 0.15), nfog.d + 5); nfog.a(0, 0);
            // never live: the Advanced screen and Nether Populate wait for Done & Apply, whatever else is changed meanwhile
            final boolean log0 = (Boolean) get(mod_DistantBeta.class, "enableLogging", null);
            final int nmode0 = (Integer) get(mod_DistantBeta.class, "netherMode", null);
            final DBGui.Page ad = page(6, ld, w, h);
            ((DBGui.Btn) ad.items.get(0)).click(ad);                                          // Enable Logging
            final DBGui.Fld rv = (DBGui.Fld) ad.items.get(3); rv.box.a("111");
            ad.commitFields();
            final DBGui.Page nn = page(2, ld, w, h);
            ((DBGui.Btn) nn.items.get(2)).click(nn);                                          // Nether Populate
            ((DBGui.Btn) an.items.get(1)).click(an);                                          // Animate Lava: a live change after them
            check((Boolean) get(mod_DistantBeta.class, "enableLogging", null) == log0 && (Float) get(mod_DistantBeta.class, "revealSpeed", null) != 111f && (Integer) get(mod_DistantBeta.class, "netherMode", null) == nmode0, "Advanced settings and Nether Populate are not applied by the live changes");
            check(!new String(java.nio.file.Files.readAllBytes(of0.toPath())).contains("revealSpeed=111") && ld.needsRestart(), "nor saved; the draft still has them (Nether Populate needs the rebuild)");
            final int r1 = mod_DistantBeta.restarts;
            ld.apply();
            check((Boolean) get(mod_DistantBeta.class, "enableLogging", null) == !log0 && (Float) get(mod_DistantBeta.class, "revealSpeed", null) == 111f && (Integer) get(mod_DistantBeta.class, "netherMode", null) != nmode0 && mod_DistantBeta.restarts == r1 + 1, "Done & Apply applies them, with the rebuild");
            // OFF again: at once; after that a click waits again
            lt.click(op);
            check(lt.e.equals("Live Setting Updates: OFF") && !(Boolean) get(mod_DistantBeta.class, "liveSettings", null) && new String(java.nio.file.Files.readAllBytes(of0.toPath())).contains("liveSettings=false"), "a click turns it OFF, in effect and saved at once");
            final boolean lava1 = (Boolean) get(mod_DistantBeta.class, "animateLava", null);
            ((DBGui.Btn) an.items.get(1)).click(an);
            check((Boolean) get(mod_DistantBeta.class, "animateLava", null) == lava1, "OFF: a click waits for Done & Apply again");
            // put everything back
            final DBGui.Draft back = new DBGui.Draft();
            back.po.setProperty("animateFire", String.valueOf(fire0)); back.po.setProperty("animateWater", String.valueOf(water0)); back.po.setProperty("animateLava", "true");
            back.po.setProperty("enableLogging", String.valueOf(log0)); back.po.setProperty("revealSpeed", "96"); back.po.setProperty("radius", "40"); back.pn.setProperty("fogStart", "1.5");
            back.apply();
            check(!(Boolean) get(mod_DistantBeta.class, "liveSettings", null), "(restored)");
        }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
