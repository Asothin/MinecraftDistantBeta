import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.util.Properties;

/**
 * The Distant Beta settings screens. A "Distant Beta..." button is added to the game's Video Settings (under GUI Scale) or, with OptiFine, to the end of the button list of OptiFine's
 * Other... screen. The screens are laid out like OptiFine's Video Settings (title at the top, two columns of 150 x 20 controls 21 pixels apart, Done at the bottom).
 *
 * Every control edits a draft (the text of the two settings files) only; Done & Apply on the main screen hands the draft to mod_DistantBeta.applyDraft, which writes the files and
 * makes the settings take effect. Done in a submenu goes back to the screen above and keeps the draft; Escape on the main screen throws it away.
 *
 * With Live Setting Updates ON (liveSettings) a change takes effect and is saved at once (Draft.changed): sliders that need the terrain rebuilt when the handle is let go, the others
 * at every step. The Advanced screen and Nether Populate keep the Done & Apply way; Live Setting Updates itself always takes effect at once.
 *
 * Game classes (obfuscated): da = GuiScreen, ke = GuiButton, ro = GuiTextField, sj = FontRenderer.
 */
final class DBGui {
    private DBGui() { }

    // ------------------------------------------------------------------------------------------------ the button in the game's menus

    private static Boolean optiFine;
    private static final int ENTRY_ID = 300;

    private static boolean optiFine() {
        if (optiFine == null) {
            boolean f;
            try { Class.forName("GuiDetailSettingsOF"); f = true; } catch (Throwable t) { f = false; }
            optiFine = f;
            DBLog.log("[DistantBeta] settings button: " + (f ? "OptiFine found, in its Other... screen" : "no OptiFine, in the Video Settings"));
        }
        return optiFine;
    }

    /** Called every tick while a menu is open: puts the Distant Beta... button on the menu where it belongs (the screen forgets it when it is rebuilt, e.g. the window is resized). */
    static void hook(Minecraft mc, da gui) {
        if (!mod_DistantBeta.addVideoSettingsButton) return;
        final String n = gui.getClass().getName();
        final boolean video = n.equals("nj"), other = n.equals("GuiOtherSettingsOF");
        if (!video && !other) return;
        if (other != optiFine()) return;                         // with OptiFine only its Other... screen, without it only the Video Settings
        place(gui, other);
    }

    /** Adds the button after the option buttons of a Video Settings (other = false) or OptiFine Other... (true) screen, unless it has one. */
    static void place(da gui, boolean other) {
        int options = 0;
        for (Object o : gui.e) {
            if (o instanceof Entry) return;                      // already there
            if (o instanceof ke && ((ke) o).f != 200) options++;
        }
        final int x = gui.c / 2 - 155 + (options % 2) * 160;
        final int y = other ? gui.d / 6 + 21 * (options / 2) - 10 : gui.d / 6 + 24 * (options >> 1);
        gui.e.add(new Entry(x, y, gui));
    }

    /** The main screen; parent = the screen Done & Apply and Escape go back to (null = the game). */
    static Page mainPage(da parent) { return new Page(MAIN, parent, new Draft()); }

    private static boolean keyPrev;

    /** True when the key was just pressed (down now, not down at the previous call). */
    static boolean edge(boolean down) {
        final boolean r = down && !keyPrev;
        keyPrev = down;
        return r;
    }

    /** Every tick while the settings key is on: opens the settings screens from the game (inGame) when the key goes down; Done & Apply and Escape then close them (back to the game). */
    static void keyTick(Minecraft mc, boolean inGame) {
        final boolean down = Keyboard.isCreated() && Keyboard.isKeyDown(mod_DistantBeta.openGuiKey);
        if (edge(down) && inGame && mc.r == null) mc.a(mainPage(null));
    }

    private static final class Entry extends ke {
        private final da parent;
        Entry(int x, int y, da parent) { super(ENTRY_ID, x, y, 150, 20, "Distant Beta..."); this.parent = parent; }
        public boolean c(Minecraft mc, int mx, int my) {
            if (!super.c(mc, mx, my)) return false;
            mc.a(mainPage(parent));
            return true;
        }
    }

    // ------------------------------------------------------------------------------------------------ the draft

    /** The two settings files as they are edited: DistantBeta.properties (global and overworld settings) and DistantBetaNether.properties. */
    static final class Draft {
        final Properties po, pn, po0, pn0;
        Draft() { this(mod_DistantBeta.readConfig(false), mod_DistantBeta.readConfig(true)); }
        Draft(Properties po, Properties pn) {
            this.po = po; this.pn = pn;
            po0 = (Properties) po.clone(); pn0 = (Properties) pn.clone();
        }

        /** The settings that are read while drawing; a change in any other one makes the distant terrain rebuild. */
        private static final String LIVE = ",animateWater,animateLava,animateFire,animatePortal,waterTransparency,iceTransparency,exactTextures,blockRotation,flowingLiquids,liveSettings,cloudRadius,cloudDepth,cloudHeight,alwaysRenderPaintings,alwaysRenderSigns,removeVanillaFog,removeLodFog,fogStart,renderSkyAtAllDistances,"
                + "skyFog,skyFogEnd,disableFarPlane,farPlaneDistanceModifier,farPlaneFloor,squeezeFrames,enableLogging,enableConsoleLogging,revealSpeed,";

        /**
         * Settings that never take effect at once, whatever liveSettings says: everything on the Advanced screen, and Nether Populate (a click regenerates the details of the Nether
         * in the next mode). They wait for Done & Apply on the main screen.
         */
        private static final String NOT_LIVE = ",enableLogging,enableConsoleLogging,gpuRender,revealSpeed,farPlaneDistanceModifier,farPlaneFloor,squeezeFrames,netherPopulate,";

        static boolean liveKey(String key) { return NOT_LIVE.indexOf("," + key + ",") < 0; }
        static boolean rebuilds(String key) { return LIVE.indexOf("," + key + ",") < 0; }

        /** Live Setting Updates is on (as the draft has it). */
        boolean live() { return flag(po, "liveSettings", false); }

        /** The defaults of the settings the controls have changed (a key the file does not have counts as its default). */
        private final java.util.Map<String, String> defs = new java.util.HashMap<String, String>();

        private String applied(Properties was, String key) { final String v = was.getProperty(key, defs.get(key)); return v == null ? null : v.trim(); }

        /**
         * A control changed the setting key of p (def = its default). With Live Setting Updates on, the change takes effect and is saved at once, and nothing else in the draft does
         * (what is not applied yet stays as it is). A setting that needs the terrain rebuilt waits until mid = false (the end of a slider's drag); an Advanced setting and
         * Nether Populate never go live. Live Setting Updates itself always takes effect at once, and with it everything the draft has until then (the screens then show what the game has).
         */
        void changed(Properties p, String key, String def, boolean mid) {
            defs.put(key, def);
            if (key.equals("liveSettings")) { flush(); return; }
            if (!live() || !liveKey(key)) return;
            final boolean restart = rebuilds(key);
            if (mid && restart) return;
            final Properties was = p == pn ? pn0 : po0;
            final String v = p.getProperty(key, def).trim(), old = was.getProperty(key);
            if (v.equals(applied(was, key))) return;
            was.setProperty(key, v);
            if (!mod_DistantBeta.applyDraft(po0, pn0, restart, true)) { if (old == null) was.remove(key); else was.setProperty(key, old); return; }
            if (!mid) DBLog.log("[DistantBeta] setting changed live: " + key + "=" + v + (restart ? " (the distant terrain is rebuilt)" : ""));
        }

        /** Applies and saves everything the draft has that the game does not (but what is never live), in one go: the rebuild of the terrain, if one is needed, happens once. */
        void flush() {
            final Properties ao = (Properties) po0.clone(), an = (Properties) pn0.clone();
            boolean restart = false, any = false;
            for (int f = 0; f < 2; f++) {
                final Properties now = f == 0 ? po : pn, was = f == 0 ? po0 : pn0, to = f == 0 ? ao : an;
                for (Object k : now.keySet()) {
                    final String key = (String) k;
                    if (!liveKey(key)) continue;
                    final String v = now.getProperty(key).trim();
                    if (v.equals(applied(was, key))) continue;
                    to.setProperty(key, v);
                    any = true;
                    if (rebuilds(key)) restart = true;
                }
            }
            if (!any) return;
            if (!mod_DistantBeta.applyDraft(ao, an, restart, true)) return;
            po0.clear(); po0.putAll(ao); pn0.clear(); pn0.putAll(an);
            DBLog.log("[DistantBeta] Live Setting Updates " + (live() ? "ON" : "OFF") + ": the settings of the screens are applied" + (restart ? " (the distant terrain is rebuilt)" : ""));
        }

        boolean needsRestart() { return differs(po, po0) || differs(pn, pn0); }

        private static boolean differs(Properties now, Properties was) {
            for (Object k : now.keySet()) {
                final String key = (String) k;
                if (LIVE.indexOf("," + key + ",") >= 0) continue;
                final String a = now.getProperty(key), b = was.getProperty(key);
                if (b == null || !a.trim().equals(b.trim())) return true;
            }
            return false;
        }

        void apply() { mod_DistantBeta.applyDraft(po, pn, needsRestart()); }
    }

    // ------------------------------------------------------------------------------------------------ what a slider moves through

    abstract static class Spec {
        abstract int count();
        abstract String text(int i);                  // shown after the label
        abstract String raw(int i);                   // written to the settings file
        abstract int indexOf(String raw, String def); // the position of a value read from the file (the default when unreadable)
        /** What the slider shows for the value the settings have now (raw) when its handle is at position i: the position's own text, unless the slider can keep a value it has no position for. */
        String shown(String raw, int i) { return text(i); }
    }

    /**
     * The radius, in chunks: OFF, then 1..128 in steps of 1 or, with Extreme Distant Terrain (extreme), 2..256 in steps of 2. A value the positions do not have (an odd one with the steps
     * of 2, one above 128 without the setting) stays as it is, and is shown as it is, until the slider is moved: its handle sits at the nearest position (the end for a value past it).
     */
    static final class RadiusSpec extends Spec {
        final boolean extreme;
        RadiusSpec(boolean extreme) { this.extreme = extreme; }
        int count() { return 129; }
        private int value(int i) { return extreme ? 2 * i : i; }
        String text(int i) { return i == 0 ? "OFF" : String.valueOf(value(i)); }
        String raw(int i) { return String.valueOf(value(i)); }
        private static int parse(String t) { try { return Integer.parseInt(t.trim()); } catch (NumberFormatException e) { return Integer.MIN_VALUE; } }
        int indexOf(String raw, String def) {
            int v = parse(raw);
            if (v == Integer.MIN_VALUE) v = parse(def);
            if (v == Integer.MIN_VALUE) v = 0;
            return Math.max(0, Math.min(128, extreme ? (v + 1) / 2 : v));
        }
        String shown(String raw, int i) {
            final int v = parse(raw);
            return v < 0 || v == Integer.MIN_VALUE || v == value(i) ? text(i) : String.valueOf(v);
        }
    }

    /** The cloud radius, in chunks: AUTO, then 16..128 in steps of 2. A value the positions do not have (below 16, an odd one) stays as it is, and is shown as it is, until the slider is moved. */
    static final class CloudRadiusSpec extends Spec {
        int count() { return 58; }
        private static int value(int i) { return 14 + 2 * i; }
        String text(int i) { return i == 0 ? "AUTO" : String.valueOf(value(i)); }
        String raw(int i) { return i == 0 ? "0" : String.valueOf(value(i)); }
        private static int parse(String t) { try { return Integer.parseInt(t.trim()); } catch (NumberFormatException e) { return Integer.MIN_VALUE; } }
        int indexOf(String raw, String def) {
            int v = parse(raw);
            if (v == Integer.MIN_VALUE) v = parse(def);
            if (v <= 0) return 0;
            return Math.max(1, Math.min(57, Math.round((v - 14) / 2f)));
        }
        String shown(String raw, int i) {
            final int v = parse(raw);
            return v == Integer.MIN_VALUE || v <= 0 || v == value(i) ? text(i) : String.valueOf(v);
        }
    }

    /** min..max in steps of 1; zeroText is shown for 0. */
    static final class IntSpec extends Spec {
        final int min, max; final String zero;
        IntSpec(int min, int max, String zero) { this.min = min; this.max = max; this.zero = zero; }
        int count() { return max - min + 1; }
        String text(int i) { return min + i == 0 && zero != null ? zero : String.valueOf(min + i); }
        String raw(int i) { return String.valueOf(min + i); }
        int indexOf(String raw, String def) {
            int v;
            try { v = Integer.parseInt(raw.trim()); } catch (NumberFormatException e) { try { v = Integer.parseInt(def.trim()); } catch (NumberFormatException e2) { v = min; } }
            return Math.max(0, Math.min(max - min, v - min));
        }
    }

    /** from/10 .. 10.0 in steps of 0.1; zeroText is shown for 0.0 (from = 0). */
    static final class TenthSpec extends Spec {
        final int from; final String zero;
        TenthSpec(int from, String zero) { this.from = from; this.zero = zero; }
        int count() { return 101 - from; }
        private static String f(int k) { return (k / 10) + "." + (k % 10); }
        String text(int i) { return from + i == 0 && zero != null ? zero : f(from + i); }
        String raw(int i) { return f(from + i); }
        private static float parse(String t) { try { return Float.parseFloat(t.trim()); } catch (NumberFormatException e) { return Float.NaN; } }
        int indexOf(String raw, String def) {
            float v = parse(raw);
            if (v != v) v = parse(def);
            if (v != v) v = from / 10f;
            return Math.max(0, Math.min(100 - from, Math.round(v * 10f) - from));
        }
    }

    /** A list of values. */
    static final class ListSpec extends Spec {
        final String[] raws, texts;
        ListSpec(String[] raws, String[] texts) { this.raws = raws; this.texts = texts; }
        int count() { return raws.length; }
        String text(int i) { return texts[i]; }
        String raw(int i) { return raws[i]; }
        int indexOf(String raw, String def) {
            for (int i = 0; i < raws.length; i++) if (raws[i].equalsIgnoreCase(raw.trim())) return i;
            for (int i = 0; i < raws.length; i++) if (raws[i].equalsIgnoreCase(def.trim())) return i;
            return 0;
        }
    }

    /** meshThreads: HALF, FULL, then 1 up to the number of threads of the computer (0 in the file means half). */
    static final class ThreadSpec extends Spec {
        final int max;
        ThreadSpec(int max) { this.max = Math.max(1, max); }
        int count() { return 2 + max; }
        String text(int i) { return i == 0 ? "HALF" : i == 1 ? "FULL" : String.valueOf(i - 1); }
        String raw(int i) { return i == 0 ? "half" : i == 1 ? "full" : String.valueOf(i - 1); }
        int indexOf(String raw, String def) {
            raw = raw.trim();
            if (raw.equalsIgnoreCase("half")) return 0;
            if (raw.equalsIgnoreCase("full")) return 1;
            try { final int k = Integer.parseInt(raw); return k <= 0 ? 0 : Math.min(k, max) + 1; } catch (NumberFormatException e) { return def.equalsIgnoreCase("half") ? 0 : 1; }
        }
    }

    static final Spec MESH = new ListSpec(new String[] {"1", "2", "4", "8", "16"}, new String[] {"1", "2", "4", "8", "16"});
    /** The largest mesh size that still uses a texture resolution; 0 = none does. */
    static final Spec MESH_OFF = new ListSpec(new String[] {"0", "1", "2", "4", "8", "16"}, new String[] {"OFF", "1", "2", "4", "8", "16"});

    /** 0.0 .. 3.0 in steps of 0.05; 0.0 is shown as OFF (the mesh curve: every mesh at the largest size). */
    static final class CurveSpec extends Spec {
        int count() { return 61; }
        private static String f(int i) { final int h = i * 5; return (h / 100) + "." + ((h % 100) / 10) + (h % 10 == 0 ? "" : "5"); }
        String text(int i) { return i == 0 ? "OFF" : f(i); }
        String raw(int i) { return f(i); }
        int indexOf(String raw, String def) {
            float v;
            try { v = Float.parseFloat(raw.trim()); } catch (NumberFormatException e) { try { v = Float.parseFloat(def.trim()); } catch (NumberFormatException e2) { v = 1f; } }
            if (v != v) v = 1f;
            return Math.max(0, Math.min(60, Math.round(v * 20f)));
        }
    }

    // ------------------------------------------------------------------------------------------------ controls

    /** A control in the two column list (they all have the size of a button). */
    abstract static class Btn extends ke {
        /** The name of the control (its label without the value): the key of its tooltip. */
        final String base;
        Btn(String text) { super(0, 0, 0, 150, 20, text); base = text; }
        abstract void click(Page page);
        void refresh(Page page) { }
        /** The text shown while the mouse is over the control (lines separated by \n; null = none). */
        String tip;
        Btn tip(String t) { tip = t; return this; }
    }

    // ------------------------------------------------------------------------------------------------ tooltips (the look of OptiFine's)

    // The numbers of OptiFine's (GuiDetailSettingsOF of the OptiFine for Beta 1.7.3): a box of 300 pixels, the text 5 pixels inside it, 11 pixels per line, the colour 0xE0000000 over the screen,
    // shown when the mouse has stayed within 5 pixels for 700 ms; the box is at the left column of the buttons, at d/6 - 5, and 105 pixels lower when the mouse is in its upper part.
    /** The size of the text of the tooltips: 1 is the game's font (8 pixel letters, OptiFine's); the box keeps its width and the lines their proportion (11 pixels per line at size 1). */
    static final float TIP_SCALE = 0.75f;
    static final int TIP_WIDTH = 300, TIP_PAD = 5, TIP_LINE = 11, TIP_DELAY = 700, TIP_MOVE = 5, TIP_COLOR = -536870912, TIP_TEXT = 14540253;

    /** The hover delay: the mouse must stay (within TIP_MOVE pixels) for TIP_DELAY ms; a move starts the time again. */
    static final class TipClock {
        int lx, ly; long since;
        /** Call every frame with the mouse; true when the tooltip is to be shown. */
        boolean update(int mx, int my, long now) {
            if (Math.abs(mx - lx) > TIP_MOVE || Math.abs(my - ly) > TIP_MOVE) { lx = mx; ly = my; since = now; return false; }
            return now >= since + TIP_DELAY;
        }
    }

    /**
     * The box {x, y, width, height} for a screen of c x d pixels, the mouse at height my and n lines of text: OptiFine's place (the top one, or 105 pixels lower when the mouse is in the upper part of it);
     * where the text is too high for that place but fits at the other, it is shown there, and where it fits at neither it starts at the top of the screen at most.
     */
    static int[] tipBox(int c, int d, int my, int n) {
        final int x = c / 2 - 150, h = Math.round(n * TIP_LINE * TIP_SCALE) + 6;
        final int top = d / 6 - 5, low = top + 105;
        final boolean mouseUp = my <= top + 98;
        final int first = mouseUp ? low : top, second = mouseUp ? top : low;
        int y;
        if (first + h <= d) y = first;
        else if (second + h <= d) y = second;
        else y = Math.max(0, d - h);
        return new int[] {x, y, TIP_WIDTH, h};
    }

    /** The colour of the word WARNING in a tooltip (the game's red of colour codes: 0xFF5555). */
    static final int TIP_RED = 0xFF5555;
    static final String TIP_WARNING = "WARNING";

    /** A line of a tip in pieces: {text, "1" if it is the red word}; the text between keeps the colour of the rest. */
    static java.util.List<String[]> tipPieces(String line) {
        final java.util.List<String[]> r = new java.util.ArrayList<String[]>();
        int from = 0;
        for (int i; (i = line.indexOf(TIP_WARNING, from)) >= 0; from = i + TIP_WARNING.length()) {
            if (i > from) r.add(new String[] {line.substring(from, i), "0"});
            r.add(new String[] {TIP_WARNING, "1"});
        }
        if (from < line.length() || r.isEmpty()) r.add(new String[] {line.substring(from), "0"});
        return r;
    }

    /** Breaks the lines of a tip (separated by \n) at the width; a line that starts with spaces keeps them on the lines it continues on. */
    static java.util.List<String> wrapTip(String tip, int width, sj font) {
        final java.util.List<String> out = new java.util.ArrayList<String>();
        for (String line : tip.split("\n", -1)) {
            int ind = 0;
            while (ind < line.length() && line.charAt(ind) == ' ') ind++;
            final String pad = line.substring(0, ind);
            String cur = pad;
            boolean empty = true;
            for (String word : line.substring(ind).split(" ")) {
                if (word.length() == 0) continue;
                final String tryIt = empty ? cur + word : cur + " " + word;
                if (!empty && font.a(tryIt) > width) { out.add(cur); cur = pad + word; }
                else cur = tryIt;
                empty = false;
            }
            out.add(cur);
        }
        return out;
    }

    static boolean flag(Properties p, String key, boolean def) { return Boolean.parseBoolean(p.getProperty(key, String.valueOf(def)).trim()); }

    /** Label: ON / OFF. */
    static final class Toggle extends Btn {
        final Properties p; final String key, label; final boolean def;
        /** While another setting has this value the toggle counts as ON and is greyed out (its own value is kept, and is back when the other setting changes). */
        String forceKey; Properties forceIn; boolean forceWhen, forceDef;
        Toggle(Properties p, String key, String label, boolean def) { super(label); this.p = p; this.key = key; this.label = label; this.def = def; e = text(); }
        Toggle onWhen(Properties in, String k, boolean when, boolean d) { forceIn = in; forceKey = k; forceWhen = when; forceDef = d; e = text(); return this; }
        boolean forced() { return forceKey != null && flag(forceIn, forceKey, forceDef) == forceWhen; }
        String text() { return label + ": " + (forced() || flag(p, key, def) ? "ON" : "OFF"); }
        void click(Page page) {
            if (forced()) return;
            final String v = String.valueOf(!flag(p, key, def));
            p.setProperty(key, v);
            e = text(); page.refreshAll();
            page.draft.changed(p, key, String.valueOf(def), false);
        }
        void refresh(Page page) { if (forceKey != null) { g = !forced(); e = text(); } }
    }

    /** Label: one of a few values; a click goes to the next one. */
    static final class Cycle extends Btn {
        final Properties p; final String key, label, def; final ListSpec spec;
        Cycle(Properties p, String key, String label, ListSpec spec, String def) { super(label); this.p = p; this.key = key; this.label = label; this.spec = spec; this.def = def; e = text(); }
        int index() { return spec.indexOf(p.getProperty(key, def), def); }
        String text() { return label + ": " + spec.text(index()); }
        void click(Page page) { p.setProperty(key, spec.raw((index() + 1) % spec.count())); e = text(); page.refreshAll(); page.draft.changed(p, key, def, false); }
    }

    /** Label...: opens a submenu. */
    static final class Sub extends Btn {
        final int kind; final Properties enabledIn; final String enabledKey;
        Sub(String label, int kind, Properties enabledIn, String enabledKey) { super(label); this.kind = kind; this.enabledIn = enabledIn; this.enabledKey = enabledKey; }
        void click(Page page) { page.mc().a(new Page(kind, page, page.draft)); }
        void refresh(Page page) { g = enabledKey == null || flag(enabledIn, enabledKey, true); }
    }

    /** Label: value, a slider through the values of a Spec. */
    static final class Slider extends Btn {
        final Properties p; final String key, label, def; final Spec spec;
        int idx; boolean dragging;
        Draft draft;                                        // set by the screen (Live Setting Updates)
        /** Enabled only while this setting has this value (null = always). */
        String onlyKey, onlyValue, onlyDef; Properties onlyIn;

        Slider(Properties p, String key, String label, Spec spec, String def) {
            super(label); this.p = p; this.key = key; this.label = label; this.spec = spec; this.def = def;
            idx = spec.indexOf(p.getProperty(key, def), def);
            e = text();
        }
        String text() { return label + ": " + spec.shown(p.getProperty(key, def), idx); }
        Slider onlyWhen(Properties in, String k, String value, String d) { onlyIn = in; onlyKey = k; onlyValue = value; onlyDef = d; return this; }
        void click(Page page) { }
        void refresh(Page page) { if (onlyKey != null) g = onlyIn.getProperty(onlyKey, onlyDef).trim().equalsIgnoreCase(onlyValue); }

        void setFrom(int mx) {
            float v = (mx - (c + 4)) / (float) (a - 8);
            v = v < 0f ? 0f : (v > 1f ? 1f : v);
            idx = Math.round(v * (spec.count() - 1));
            p.setProperty(key, spec.raw(idx));
            e = text();
            if (draft != null) draft.changed(p, key, def, true);              // Live Setting Updates: a setting that needs no rebuild takes effect at every step
        }
        /** The handle is let go (or the screen is left with it held): with Live Setting Updates the setting that needs a rebuild takes effect now. */
        void release() {
            if (!dragging) return;
            dragging = false;
            if (draft != null) draft.changed(p, key, def, false);
        }
        float position() { return spec.count() <= 1 ? 0f : idx / (float) (spec.count() - 1); }

        protected int a(boolean hover) { return 0; }
        protected void b(Minecraft mc, int mx, int my) {
            if (!h) return;
            if (dragging) setFrom(mx);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            final int kx = c + (int) (position() * (a - 8));
            b(kx, d, 0, 66, 4, 20);
            b(kx + 4, d, 196, 66, 4, 20);
        }
        public boolean c(Minecraft mc, int mx, int my) {
            if (!super.c(mc, mx, my)) return false;
            setFrom(mx);
            dragging = true;
            return true;
        }
        public void a(int mx, int my) { release(); }
    }

    /** A text input in the two column list: the label on the left, a field for 5 characters on the right. */
    static final class Fld {
        static final int REVEAL = 0, FAR_MODIFIER = 1, FAR_FLOOR = 2, SQUEEZE = 3;
        final Properties p; final String key, label, def; final int kind;
        int x, y; ro box;
        String tip;
        Fld(Properties p, String key, String label, int kind, String def) { this.p = p; this.key = key; this.label = label; this.kind = kind; this.def = def; }

        /** What the file value looks like in the field (5 characters at most). */
        static String show(int kind, String raw) {
            String s;
            try {
                if (kind == SQUEEZE) s = String.valueOf(Integer.parseInt(raw.trim()));
                else { final float v = Float.parseFloat(raw.trim()); s = v == (long) v && Math.abs(v) < 1e6f ? String.valueOf((long) v) : String.valueOf(v); }
            } catch (NumberFormatException e) { s = raw.trim(); }
            return s.length() > 5 ? s.substring(0, 5) : s;
        }

        /** The value to write for what was typed, or null when it is not a number (the old value stays). Numbers are limited to the range the setting has. */
        static String sanitize(int kind, String typed) {
            typed = typed.trim();
            try {
                if (kind == SQUEEZE) return String.valueOf(Math.max(1, Math.min(120, Integer.parseInt(typed))));
                float v = Float.parseFloat(typed);
                if (v != v || Float.isInfinite(v)) return null;
                final float min = kind == FAR_MODIFIER ? 1f : 0f;
                return String.valueOf(Math.max(min, Math.min(99999f, v)));
            } catch (NumberFormatException e) { return null; }
        }

        void create(Page page) {
            // the box is drawn with a 1 pixel border all round: 42 x 20 pixels in all, from 108 to the end of the 150 pixels of a button, as high as a button (so the rows keep their gap)
            box = new ro(page, page.fontRenderer(), x + 109, y + 1, 40, 18, show(kind, p.getProperty(key, def)));
            box.a(5);
        }
        void commit() {
            if (box == null) return;
            final String v = sanitize(kind, box.a());
            if (v != null) p.setProperty(key, v);
        }
    }

    // ------------------------------------------------------------------------------------------------ the screens

    static final int MAIN = 0, OVERWORLD = 1, NETHER = 2, ANIMATIONS = 3, OPTIMIZATION = 4, MISC = 5, ADVANCED = 6;
    private static final String[] TITLES = {"Distant Beta", "Distant Beta: Overworld", "Distant Beta: Nether", "Distant Beta: Animations", "Distant Beta: Optimization", "Distant Beta: Misc", "Distant Beta: Advanced"};

    static final class Page extends da {
        final da parent; final Draft draft; final int kind;
        final java.util.List<Object> items = new java.util.ArrayList<Object>();     // Btn and Fld, in the order of the two columns

        Page(int kind, da parent, Draft draft) { this.kind = kind; this.parent = parent; this.draft = draft; }
        Minecraft mc() { return b; }
        sj fontRenderer() { return g; }

        /** The controls of this screen in order: row by row, left then right. */
        private void build() {
            final Properties o = draft.po, n = draft.pn;
            final ListSpec cloud = new ListSpec(new String[] {"simple", "accurate"}, new String[] {"Simple", "Accurate"});
            final ListSpec sky = new ListSpec(new String[] {"vanilla", "far", "custom"}, new String[] {"Vanilla", "Far", "Custom"});
            final ListSpec populate = new ListSpec(new String[] {"false", "vanilla", "seeded", "exact"}, new String[] {"OFF", "Vanilla", "Seeded", "Exact"});
            final Spec chunksOff = new IntSpec(0, 128, "OFF"), tenthsOff = new TenthSpec(0, "OFF");
            switch (kind) {
                case MAIN:
                    items.add(new Toggle(o, "enabled", "Enable", true));
                    items.add(new Toggle(o, "enableNether", "Enable Nether", true));
                    items.add(new Toggle(o, "serverChunks", "Enable Multiplayer", true));
                    items.add(new Toggle(o, "highDetailRender", "High Detail", true));
                    items.add(new Toggle(o, "distantDetails", "Distant Details", true));
                    items.add(new Toggle(o, "liveUpdates", "Live Changes", true));
                    items.add(new Toggle(o, "blockLight", "Render Lights", true));
                    items.add(new Slider(o, "cloudHeight", "Cloud Height", new IntSpec(0, 150, "Default"), "0"));
                    items.add(new Slider(o, "cloudRadius", "Cloud Radius", new CloudRadiusSpec(), "0"));
                    items.add(new Cycle(o, "cloudDepth", "Cloud Depth", cloud, "accurate"));
                    items.add(new Toggle(o, "removeVanillaFog", "Remove Vanilla Fog", true));
                    items.add(new Toggle(o, "removeLodFog", "Remove Distant Fog", false).onWhen(o, "removeVanillaFog", false, true));
                    items.add(new Sub("Overworld...", OVERWORLD, null, null));
                    items.add(new Sub("Nether...", NETHER, o, "enableNether"));
                    items.add(new Sub("Animations & Transparency...", ANIMATIONS, null, null));
                    items.add(new Sub("Optimization...", OPTIMIZATION, null, null));
                    items.add(new Sub("Misc...", MISC, null, null));
                    items.add(new Sub("Advanced...", ADVANCED, null, null));
                    break;
                case OVERWORLD:
                case NETHER: {
                    final boolean ne = kind == NETHER;
                    final Properties p = ne ? n : o;
                    items.add(new Slider(p, "radius", "Radius", new RadiusSpec(flag(o, "extremeDistantTerrain", false)), ne ? "32" : "40"));      // follows Extreme Distant Terrain as the draft has it, before Done & Apply
                    items.add(new Slider(p, "highDetailRadius", "High Detail Radius", chunksOff, "4"));
                    if (ne) items.add(new Cycle(n, "netherPopulate", "Nether Populate", populate, "false"));
                    else items.add(new Slider(o, "seabedRadius", "Seabed Radius", chunksOff, "4"));
                    items.add(new Slider(p, "maxCell", "Max Mesh Size", MESH, "2"));
                    items.add(new Slider(p, "fullTexCell", "Full Texture Mesh", MESH_OFF, "1"));
                    items.add(new Slider(p, "halfTexCell", "Half Texture Mesh", MESH_OFF, "2"));
                    items.add(new Slider(p, "detailCurve", "Mesh Curve", new CurveSpec(), "1.0"));
                    items.add(new Slider(p, "ringChunks", "Boundary Smoothing", new IntSpec(0, 8, "OFF"), "2"));
                    items.add(new Slider(p, "fogStart", "Fog Start", tenthsOff, "1.5"));
                    items.add(new Toggle(p, "renderSkyAtAllDistances", "Always Render Sky", true));
                    items.add(new Cycle(p, "skyFog", "Sky Mode", sky, "far"));
                    items.add(new Slider(p, "skyFogEnd", "Sky Smoothing", new CurveSpec(), "1.0").onlyWhen(p, "skyFog", "custom", "far"));
                    break;
                }
                case ANIMATIONS:
                    items.add(new Toggle(o, "animateWater", "Animate Water", true));
                    items.add(new Toggle(o, "animateLava", "Animate Lava", true));
                    items.add(new Toggle(o, "animateFire", "Animate Fire", true));
                    items.add(new Toggle(o, "animatePortal", "Animate Portal", true));
                    items.add(new Toggle(o, "waterTransparency", "Water Transparency", true));
                    items.add(new Toggle(o, "iceTransparency", "Ice Transparency", true));
                    break;
                case OPTIMIZATION:
                    items.add(new Toggle(o, "textures", "Textures", true));
                    items.add(new Toggle(o, "cache", "Cache", true));
                    items.add(new Toggle(o, "frustumCulling", "Frustum Culling", true));
                    items.add(new Toggle(o, "caveCulling", "Cave Culling", true));
                    items.add(new Slider(o, "cacheHiddenDepth", "Cache Optimization Depth", new IntSpec(0, 48, "OFF"), "48"));
                    items.add(new Slider(o, "meshThreads", "Multi Threading", new ThreadSpec(Runtime.getRuntime().availableProcessors()), "full"));
                    items.add(new Toggle(o, "exactTextures", "Exact Textures", true));
                    items.add(new Toggle(o, "extremeDistantTerrain", "Extreme Distant Terrain", false));
                    items.add(new Toggle(o, "liveSettings", "Live Setting Updates", false));
                    break;
                case MISC:
                    items.add(new Toggle(o, "disableFarPlane", "Disable Far Plane", true));
                    items.add(new Toggle(o, "alwaysRenderPaintings", "Always Show Paintings", true));
                    items.add(new Toggle(o, "alwaysRenderSigns", "Always Show Signs", true));
                    items.add(new Toggle(o, "fenceConnections", "Fence Block Connections", false));
                    items.add(new Toggle(o, "blockRotation", "Block Rotation", true));
                    items.add(new Toggle(o, "flowingLiquids", "Flowing Liquids", true));
                    break;
                case ADVANCED:
                    items.add(new Toggle(o, "enableLogging", "Enable Logging", true));
                    items.add(new Toggle(o, "enableConsoleLogging", "Enable Console Logging", false));
                    items.add(new Toggle(o, "gpuRender", "GPU Render", true));
                    items.add(new Fld(o, "revealSpeed", "Reveal Speed:", Fld.REVEAL, "96"));
                    items.add(new Fld(o, "farPlaneDistanceModifier", "Far Plane Distance:", Fld.FAR_MODIFIER, "1"));
                    items.add(new Fld(o, "farPlaneFloor", "Far Plane Floor:", Fld.FAR_FLOOR, "0"));
                    items.add(new Fld(o, "squeezeFrames", "Squeeze Frames:", Fld.SQUEEZE, "4"));
                    break;
                default:
            }
            for (Object it : items) {
                if (it instanceof Btn) ((Btn) it).tip = DBTips.get(((Btn) it).base);
                else { final Fld f = (Fld) it; f.tip = DBTips.get(f.label.endsWith(":") ? f.label.substring(0, f.label.length() - 1) : f.label); }
            }
        }

        public void b() {                                               // initGui (also when the window changes size)
            commitFields();
            items.clear();
            e.clear();
            build();
            int id = 1;
            for (int i = 0; i < items.size(); i++) {
                final int x = c / 2 - 155 + (i % 2) * 160, y = d / 6 + 21 * (i / 2) - 10;
                final Object it = items.get(i);
                if (it instanceof Btn) {
                    final Btn bt = (Btn) it;
                    if (bt instanceof Slider) ((Slider) bt).draft = draft;
                    bt.c = x; bt.d = y; bt.f = id++;
                    e.add(bt);
                } else {
                    final Fld f = (Fld) it;
                    f.x = x; f.y = y;
                    f.create(this);
                }
            }
            e.add(new ke(200, c / 2 - 100, d / 6 + 179, 200, 20, kind == MAIN ? "Done & Apply" : "Done"));
            refreshAll();
        }

        void refreshAll() { for (Object it : items) if (it instanceof Btn) ((Btn) it).refresh(this); }

        void commitFields() { for (Object it : items) if (it instanceof Fld) ((Fld) it).commit(); }

        /** A slider still held when the screen is left counts as let go. */
        private void releaseSliders() { for (Object it : items) if (it instanceof Slider) ((Slider) it).release(); }

        protected void a(ke button) {                                   // actionPerformed
            if (button.f == 200) {
                releaseSliders();
                commitFields();
                if (kind == MAIN) draft.apply();
                b.a(parent);
            } else if (button instanceof Btn) {
                ((Btn) button).click(this);
            }
        }

        protected void a(char ch, int key) {                            // keyTyped
            if (key == 1) {                                             // Escape: back (the main screen leaves without applying)
                releaseSliders();
                commitFields();
                b.a(parent);
                return;
            }
            for (Object it : items) if (it instanceof Fld && ((Fld) it).box != null) ((Fld) it).box.a(ch, key);
        }

        protected void a(int mx, int my, int button) {                  // mouseClicked
            super.a(mx, my, button);
            for (Object it : items) if (it instanceof Fld && ((Fld) it).box != null) ((Fld) it).box.a(mx, my, button);
        }

        public void a() {                                               // updateScreen
            for (Object it : items) if (it instanceof Fld && ((Fld) it).box != null) ((Fld) it).box.b();
        }

        public void a(int mx, int my, float partial) {                  // drawScreen
            i();
            a(g, TITLES[kind], c / 2, 20, 16777215);
            super.a(mx, my, partial);
            for (Object it : items) {
                if (it instanceof Fld) {
                    final Fld f = (Fld) it;
                    b(g, f.label, f.x, f.y + 6, 14737632);
                    if (f.box != null) f.box.c();
                }
            }
            final boolean ready = tipClock.update(mx, my, System.currentTimeMillis());
            final String tip = tipAt(mx, my);
            if (tip != null && ready) drawTip(tip, my);
        }

        /** The tooltip of the control under the mouse (a button, a slider or a field with its label), or null. */
        String tipAt(int mx, int my) {
            for (Object it : items) {
                if (it instanceof Btn) {
                    final Btn bt = (Btn) it;
                    if (mx >= bt.c && my >= bt.d && mx < bt.c + bt.a && my < bt.d + bt.b) return bt.tip;
                } else {
                    final Fld f = (Fld) it;
                    if (mx >= f.x && my >= f.y && mx < f.x + 150 && my < f.y + 20) return f.tip;
                }
            }
            return null;
        }

        private final TipClock tipClock = new TipClock();

        /** The tooltip, in the place and the look of OptiFine's: a box of the fixed width, as high as the text needs. */
        private void drawTip(String tip, int my) {
            final java.util.List<String> lines = wrapTip(tip, Math.round((TIP_WIDTH - 2 * TIP_PAD) / TIP_SCALE), g);
            final int[] r = tipBox(c, d, my, lines.size());
            a(r[0], r[1], r[0] + r[2], r[1] + r[3], TIP_COLOR, TIP_COLOR);
            GL11.glPushMatrix();
            GL11.glTranslatef(r[0] + TIP_PAD, r[1] + TIP_PAD, 0f);
            GL11.glScalef(TIP_SCALE, TIP_SCALE, 1f);
            for (int i = 0; i < lines.size(); i++) {
                int px = 0;
                for (String[] pc : tipPieces(lines.get(i))) {
                    g.a(pc[0], px, i * TIP_LINE, pc[1].equals("1") ? TIP_RED : TIP_TEXT);
                    px += g.a(pc[0]);
                }
            }
            GL11.glPopMatrix();
        }
    }
}
