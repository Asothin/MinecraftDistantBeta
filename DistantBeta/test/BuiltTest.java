/**
 * DBBuilt: the grid of built chunk sections the translucent pass hands to the shader (which sections of the game's own terrain exist yet), and its tile flags.
 */
public class BuiltTest {

    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }

    /** HeightsBeta's replacement of the game's RenderGlobal: a subclass with no fields of its own. */
    static class RgCopy extends n { RgCopy() { super(null, null); } }

    public static void main(String[] a) throws Exception {
        // update() with the game's RenderGlobal replaced by a subclass of it (HeightsBeta): the renderer list is still found, in the superclass
        {
            final java.lang.reflect.Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
            final sun.misc.Unsafe U = (sun.misc.Unsafe) uf.get(null);
            final Object rg = U.allocateInstance(RgCopy.class);
            java.lang.reflect.Field list = null;
            for (java.lang.reflect.Field f : n.class.getDeclaredFields()) if (f.getType() == dk[].class) { list = f; break; }
            list.setAccessible(true);
            final dk[] r = new dk[4];
            for (int i = 0; i < r.length; i++) { r[i] = (dk) U.allocateInstance(dk.class); r[i].c = 16 * i; r[i].d = 0; r[i].e = 32; }
            list.set(rg, r);
            DBBuilt.ok = false;
            DBBuilt.update(rg);
            check(DBBuilt.ok, "update() with a subclass of the game's RenderGlobal (HeightsBeta): its renderers are read");
        }
        // the game's renderers: chunk columns x -3..2, z 5..8 (block origins), sections at y 0, 16, ..., 112
        DBBuilt.begin();
        for (int cx = -3; cx <= 2; cx++) for (int cz = 5; cz <= 8; cz++) DBBuilt.extent(cx * 16, cz * 16);
        DBBuilt.allocate();
        DBBuilt.set(-48, 48, 80);                      // chunk (-3, 5), section 3
        DBBuilt.set(-48, 0, 80);                       // section 0 of the same column
        DBBuilt.set(0, 112, 128);                      // chunk (0, 8), section 7
        DBBuilt.set(16, 128, 96);                      // above the world: ignored
        check(DBBuilt.bits(-3, 5) == (1 << 3 | 1), "a column holds a bit per built section (" + DBBuilt.bits(-3, 5) + ")");
        check(DBBuilt.bits(0, 8) == 128, "section 7 is bit 7");
        check(DBBuilt.bits(1, 6) == 0 && DBBuilt.bits(2, 7) == 0, "an unbuilt column is 0");
        check(DBBuilt.bits(-4, 5) == 0 && DBBuilt.bits(3, 5) == 0 && DBBuilt.bits(0, 4) == 0 && DBBuilt.bits(0, 9) == 0, "outside what the game has renderers for: 0");
        check(DBBuilt.bits(1, 7) == 0, "a column the game never built: 0");

        // the flags of a tile (4 x 4 chunks), origin chunk (-4, 4): chunk (-3, 5) is index (5 - 4) * 4 + (-3 + 4) = 5
        final float[] v = new float[128];
        DBBuilt.tileFlags(-4, 4, v);
        int ones = 0; for (float f : v) if (f == 1f) ones++;
        check(v[5 * 8 + 3] == 1f && v[5 * 8] == 1f && v[5 * 8 + 1] == 0f && ones == 2 + 0, "tile flags: chunk (-3, 5) sections 0 and 3 only (" + ones + " set)");
        DBBuilt.tileFlags(0, 8, v);
        ones = 0; for (float f : v) if (f == 1f) ones++;
        check(v[0 * 8 + 7] == 1f && ones == 1, "tile flags: chunk (0, 8) is the first of its tile, section 7 (" + ones + " set)");

        // a second frame: the grid is cleared and reused (a section the game dropped is gone, a bigger area grows it)
        DBBuilt.begin();
        for (int cx = 0; cx < 40; cx++) for (int cz = 0; cz < 40; cz++) DBBuilt.extent(cx * 16, cz * 16);
        DBBuilt.allocate();
        check(DBBuilt.bits(-3, 5) == 0 && DBBuilt.bits(0, 8) == 0, "a new frame starts empty");
        DBBuilt.set(39 * 16, 64, 39 * 16);
        check(DBBuilt.bits(39, 39) == 16, "the grid follows the new bounds");
        // a smaller area afterwards must not see stale bits of the bigger one
        DBBuilt.begin(); DBBuilt.extent(0, 0); DBBuilt.extent(16, 16); DBBuilt.allocate();
        check(DBBuilt.bits(0, 0) == 0 && DBBuilt.bits(1, 1) == 0 && DBBuilt.bits(39, 39) == 0, "a smaller area afterwards is clean");

        // update() with something that is not the game's render list: not readable, nothing is built, ok = false (no crash)
        DBBuilt.ok = true;
        DBBuilt.update(new Object());
        check(!DBBuilt.ok, "update() with an object that has no renderer list: not ok");
        DBBuilt.ok = true;
        DBBuilt.update(null);
        check(!DBBuilt.ok, "update(null): not ok");

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
