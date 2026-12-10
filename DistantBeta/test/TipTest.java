import java.util.*;

/** The tooltip text: wrapped at the fixed width, indents kept, every word kept; and the Enable button has its tip. */
public class TipTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }
    static class Font extends sj { Font() { super(null, null, null); } public int a(String s) { return s.length() * 6; } }

    public static void main(String[] a) throws Exception {
        java.lang.reflect.Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
        final sun.misc.Unsafe u = (sun.misc.Unsafe) f.get(null);
        final sj font = (sj) u.allocateInstance(Font.class);
        final String tip = DBTips.get("Enable");
        final List<String> l = DBGui.wrapTip(tip, Math.round((DBGui.TIP_WIDTH - 2 * DBGui.TIP_PAD) / DBGui.TIP_SCALE), font);
        for (String s : l) System.out.println("   |" + s + "|");
        boolean fit = true; for (String s : l) if (s.length() * 6 * DBGui.TIP_SCALE > DBGui.TIP_WIDTH - 2 * DBGui.TIP_PAD) fit = false;
        check(fit, "no line is wider than the fixed width");
        check(l.get(0).equals("Enable distant terrain generation") && l.get(1).equals("  OFF - Turns off the mod") && l.get(2).equals("  ON - Turns on the mod"), "the first three lines are as given");
        final StringBuilder joined = new StringBuilder(); for (String s : l.subList(3, l.size())) joined.append(s.trim()).append(' ');
        check(joined.toString().trim().equals(tip.substring(tip.indexOf("The only")).trim()), "the long paragraph keeps every word in order");
        check(l.size() >= 4 && l.size() <= 9, "the height follows the text (" + l.size() + " lines)");
        final List<String> ind = DBGui.wrapTip("  - one two three four five six seven eight nine ten eleven twelve", 100, font);
        boolean keep = ind.size() > 1; for (String s : ind) if (!s.startsWith(" ")) keep = false;
        check(keep, "an indented line keeps its indent when it wraps (" + ind + ")");
        check(DBGui.wrapTip("short", 200, font).size() == 1 && DBGui.wrapTip("a\n\nb", 200, font).size() == 3, "short text is one line, empty lines stay");
        // OptiFine's numbers
        check(DBGui.TIP_WIDTH == 300 && DBGui.TIP_PAD == 5 && DBGui.TIP_LINE == 11 && DBGui.TIP_DELAY == 700 && DBGui.TIP_COLOR == 0xE0000000 && DBGui.TIP_TEXT == 14540253, "width 300, padding 5, line 11, delay 700 ms, colour E0000000, text DDDDDD");
        { final int h8 = Math.round(8 * 11 * DBGui.TIP_SCALE) + 6; final int[] top = DBGui.tipBox(427, 240, 30, 8), low = DBGui.tipBox(427, 240, 200, 8);
          check(top[0] == 427 / 2 - 150 && top[1] == 240 / 6 - 5 + 105 && top[2] == 300 && top[3] == h8, "the mouse in the upper part: the box is lower (" + Arrays.toString(top) + ")");
          check(low[1] == 240 / 6 - 5 && low[3] == h8, "the mouse low: the box is at the top (" + Arrays.toString(low) + ")");
          check(DBGui.tipBox(427, 240, 200, 3)[3] == Math.round(3 * 11 * DBGui.TIP_SCALE) + 6 && DBGui.tipBox(427, 240, 200, 1)[3] == Math.round(11 * DBGui.TIP_SCALE) + 6, "the height follows the lines: 11 x the text size each and 6 over");
          final int[] edge = DBGui.tipBox(427, 240, 40, 8); check(edge[1] + edge[3] <= 240, "the box stays on the screen"); }
        { final DBGui.TipClock k = new DBGui.TipClock();
          k.update(100, 100, 1000);
          check(!k.update(100, 100, 1500) && k.update(100, 100, 1700), "shown after 700 ms of staying still");
          final DBGui.TipClock m = new DBGui.TipClock(); m.update(100, 100, 0);
          check(m.update(104, 96, 800), "a move of up to 5 pixels does not restart the time");
          check(!m.update(110, 96, 900) && !m.update(110, 96, 1500) && m.update(110, 96, 1600), "a bigger move starts the time again");
          check(!m.update(110, 120, 1700) && !m.update(110, 120, 2300) && m.update(110, 120, 2400), "also a move in height"); }
        // every control has its tip, but the ones that wait for a decision
        final java.util.Set<String> held = new java.util.TreeSet<String>();
        final java.util.Set<String> names = new java.util.TreeSet<String>(), without = new java.util.TreeSet<String>();
        for (int kind = 0; kind <= 6; kind++) {
            final DBGui.Page p = new DBGui.Page(kind, null, new DBGui.Draft());
            final java.lang.reflect.Method bld = DBGui.Page.class.getDeclaredMethod("build"); bld.setAccessible(true); bld.invoke(p);
            for (Object o : p.items) {
                final String n = o instanceof DBGui.Btn ? ((DBGui.Btn) o).base : ((DBGui.Fld) o).label.replaceAll(":$", "");
                final String t = o instanceof DBGui.Btn ? ((DBGui.Btn) o).tip : ((DBGui.Fld) o).tip;
                names.add(n); if (t == null) without.add(n);
            }
        }
        System.out.println("   without a tip: " + without);
        check(without.equals(held), "every control has a tip");
        final java.util.Set<String> orphans = new java.util.TreeSet<String>(DBTips.names()); orphans.removeAll(names);
        check(orphans.isEmpty(), "every tip belongs to a control of a screen (" + orphans + ")");
        { boolean ind2 = true; for (String n : DBTips.names()) for (String ln : DBTips.get(n).split("\n")) if (ln.startsWith(" ") && !ln.startsWith("  ")) ind2 = false; check(ind2, "every indent is two spaces"); }
        { final DBGui.Page p = new DBGui.Page(3, null, new DBGui.Draft());
          final java.lang.reflect.Method bld = DBGui.Page.class.getDeclaredMethod("build"); bld.setAccessible(true); bld.invoke(p);
          final DBGui.Btn first = (DBGui.Btn) p.items.get(0); first.c = 100; first.d = 50;
          check(p.tipAt(120, 60) != null && p.tipAt(120, 60).startsWith("Animates distant water") && p.tipAt(99, 60) == null && p.tipAt(120, 70) == null, "the tip is found under the mouse, on the control only"); }
        { final DBGui.Page p = new DBGui.Page(6, null, new DBGui.Draft());
          final java.lang.reflect.Method bld = DBGui.Page.class.getDeclaredMethod("build"); bld.setAccessible(true); bld.invoke(p);
          for (Object o : p.items) if (o instanceof DBGui.Btn) ((DBGui.Btn) o).c = -1000; final DBGui.Fld fl = (DBGui.Fld) p.items.get(3); fl.x = 10; fl.y = 10;
          check(p.tipAt(20, 15) != null && p.tipAt(20, 15).startsWith("Sets a cap on the reveal speed") && p.tipAt(160, 15) == null, "a text field has its tip over its label and its box"); }
        { // too high for OptiFine's place: the other one; too high for both: the screen's bottom
          final int[] a1 = DBGui.tipBox(427, 240, 30, 12), a2 = DBGui.tipBox(427, 240, 200, 12), a3 = DBGui.tipBox(427, 240, 30, 30);
          check(a1[1] == 240 / 6 - 5 && a1[1] + a1[3] <= 240, "mouse in the upper part, 12 lines do not fit below: the top place (" + Arrays.toString(a1) + ")");
          check(a2[1] == 240 / 6 - 5, "mouse low: the top place (" + Arrays.toString(a2) + ")");
          check(a3[1] == 0, "30 lines fit nowhere: from the top of the screen (" + Arrays.toString(a3) + ")"); }
        { final DBGui.Spec cr = new DBGui.CloudRadiusSpec();
          check(cr.count() == 58 && cr.text(0).equals("AUTO") && cr.text(1).equals("16") && cr.text(2).equals("18") && cr.text(57).equals("128") && cr.raw(0).equals("0"), "Cloud Radius: AUTO, then 16 to 128 in steps of 2");
          check(cr.indexOf("0", "0") == 0 && cr.indexOf("16", "0") == 1 && cr.indexOf("128", "0") == 57 && cr.indexOf("200", "0") == 57 && cr.indexOf("5", "0") == 1 && cr.indexOf("junk", "0") == 0, "the handle's position for a value of the file");
          check(cr.shown("17", cr.indexOf("17", "0")).equals("17") && cr.shown("18", 2).equals("18") && cr.shown("0", 0).equals("AUTO") && cr.shown("5", 1).equals("5"), "a value without a position stays as it is until the slider moves"); }
        { final java.util.List<String[]> a1 = DBGui.tipPieces("WARNING: 'Seeded' and 'Exact'"), a2 = DBGui.tipPieces("  plain text"), a3 = DBGui.tipPieces("a WARNING b WARNING");
          check(a1.size() == 2 && a1.get(0)[0].equals("WARNING") && a1.get(0)[1].equals("1") && a1.get(1)[0].equals(": 'Seeded' and 'Exact'") && a1.get(1)[1].equals("0"), "the word WARNING is a piece of its own, in red");
          check(a2.size() == 1 && a2.get(0)[0].equals("  plain text") && a2.get(0)[1].equals("0"), "a line without it is one piece (" + a2.size() + ")");
          check(a3.size() == 4 && a3.get(1)[1].equals("1") && a3.get(3)[1].equals("1") && a3.get(0)[1].equals("0") && a3.get(2)[1].equals("0"), "every WARNING is red: " + a3.size() + " pieces");
          final StringBuilder sb = new StringBuilder(); for (String[] x : a3) sb.append(x[0]); check(sb.toString().equals("a WARNING b WARNING"), "the pieces make the line again (" + sb + ")");
          int warn = 0; for (String n : DBTips.names()) if (DBTips.get(n).contains("WARNING")) warn++; check(warn == 2, "two tooltips have a WARNING (" + warn + ")"); }
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
