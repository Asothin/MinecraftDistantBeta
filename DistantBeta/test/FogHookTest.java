import java.util.*;

/** DBFog.enable: what the game's glEnable(GL_FOG) turns into (run with test/fakegl in front on the class path). */
public class FogHookTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } }

    /** the game has set up its fog (linear, start, end) and now enables it */
    static List<String> enable(float mode, float start, float end) {
        org.lwjgl.opengl.GL11.reset();
        org.lwjgl.opengl.GL11.state.put(2917, mode); org.lwjgl.opengl.GL11.state.put(2915, start); org.lwjgl.opengl.GL11.state.put(2916, end);
        DBFog.enable(2912);
        return new ArrayList<String>(org.lwjgl.opengl.GL11.calls);
    }

    /** the game has set up its fog and enables something else */
    static List<String> other(int cap, float mode, float start, float end) {
        org.lwjgl.opengl.GL11.reset();
        org.lwjgl.opengl.GL11.state.put(2917, mode); org.lwjgl.opengl.GL11.state.put(2915, start); org.lwjgl.opengl.GL11.state.put(2916, end);
        DBFog.enable(cap);
        return new ArrayList<String>(org.lwjgl.opengl.GL11.calls);
    }

    /** A copy of the game's RenderGlobal that runs the game's methods under another name (HeightsBeta's HBRenderGlobal): its methods call DBFog.enable. */
    static class RgCopy extends n {
        RgCopy() { super(null, null); }
        void sky(int cap) { DBFog.enable(cap); }
    }

    static sun.misc.Unsafe unsafe() throws Exception { final java.lang.reflect.Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); return (sun.misc.Unsafe) f.get(null); }

    /** the fog of the game's sky dome pass (or the terrain's), enabled by the copy of RenderGlobal */
    static List<String> sky(Object copy, float mode, float start, float end) {
        org.lwjgl.opengl.GL11.reset();
        org.lwjgl.opengl.GL11.state.put(2917, mode); org.lwjgl.opengl.GL11.state.put(2915, start); org.lwjgl.opengl.GL11.state.put(2916, end);
        ((RgCopy) copy).sky(2912);
        return new ArrayList<String>(org.lwjgl.opengl.GL11.calls);
    }

    public static void main(String[] a) throws Exception {
        mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_FAR;
        // removeVanillaFog=true, nothing covered: the fog is switched off for the terrain (as before)
        mod_DistantBeta.removeVanillaFog = true; mod_DistantBeta.coverStart = 0f; mod_DistantBeta.coverEnd = 0f;
        List<String> c = enable(9729f, 64f, 256f);
        check(c.equals(Arrays.asList("disable 2912")), "no cover: the game's fog is switched off: " + c);
        // fogStart below 1: the game's terrain gets the LOD fog (start, end), fog on
        mod_DistantBeta.coverStart = 128f; mod_DistantBeta.coverEnd = 640f;
        c = enable(9729f, 64f, 256f);
        check(c.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 2912")), "cover: start 128, end 640, fog on: " + c);
        c = enable(9729f, 0f, 204.8f);     // the game's Nether fog starts at 0: the same LOD fog
        check(c.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 2912")), "cover in the Nether: the same: " + c);
        // water / lava fog (exponential) is left to the game
        c = enable(2048f, 0f, 0f);
        check(c.equals(Arrays.asList("enable 2912")), "the exponential fog (water, lava) is left alone: " + c);
        // other things the game enables are untouched
        org.lwjgl.opengl.GL11.reset(); DBFog.enable(3042);
        check(org.lwjgl.opengl.GL11.calls.equals(Arrays.asList("enable 3042")), "another capability is just enabled: " + org.lwjgl.opengl.GL11.calls);
        // removeVanillaFog=false: the game's fog is the game's, whatever the cover values are
        mod_DistantBeta.removeVanillaFog = false;
        c = enable(9729f, 64f, 256f);
        check(c.equals(Arrays.asList("enable 2912")), "removeVanillaFog=false: the game's fog is enabled as it is set: " + c);
        mod_DistantBeta.removeVanillaFog = true; mod_DistantBeta.coverEnd = 0f;

        // ---- the game sets its fog start / end again before the translucent pass (water, ice) without enabling the fog: the next enable (the blend, 3042) puts the LOD fog back
        mod_DistantBeta.coverStart = 128f; mod_DistantBeta.coverEnd = 640f; mod_DistantBeta.activeNether = false;
        List<String> k = other(3042, 9729f, 64f, 256f);       // the game's own start and end: 0.25 x 256, 256
        check(k.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 3042")), "translucent pass: the game's start/end are replaced by the LOD fog: " + k);
        k = other(3042, 9729f, 128f, 640f);
        check(k.equals(Arrays.asList("enable 3042")), "already the LOD fog: nothing to set: " + k);
        k = other(3008, 9729f, 64f, 256f);
        check(k.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 3008")), "any other enable after the game's fog set-up does the same: " + k);
        k = other(3042, 9729f, 0f, 204.8f);
        check(k.equals(Arrays.asList("enable 3042")), "the sky dome's fog (start 0): left alone: " + k);
        mod_DistantBeta.activeNether = true;
        k = other(3042, 9729f, 0f, 204.8f);
        check(k.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 3042")), "in the Nether (no sky dome, the game's start is always 0) the LOD fog goes in: " + k);
        mod_DistantBeta.activeNether = false;
        k = other(3042, 2048f, 0f, 0f);
        check(k.equals(Arrays.asList("enable 3042")), "water / lava fog: left alone: " + k);
        mod_DistantBeta.coverEnd = 0f;
        k = other(3042, 9729f, 64f, 256f);
        check(k.equals(Arrays.asList("enable 3042")), "nothing covered: the game's fog is left alone: " + k);
        mod_DistantBeta.coverStart = 128f; mod_DistantBeta.coverEnd = 640f; mod_DistantBeta.removeVanillaFog = false;
        k = other(3042, 9729f, 64f, 256f);
        check(k.equals(Arrays.asList("enable 3042")), "removeVanillaFog=false: the game's fog is left alone: " + k);
        mod_DistantBeta.removeVanillaFog = true; mod_DistantBeta.coverEnd = 0f;
        // the sky dome with the sky fog off stays unfogged, but the terrain does get the LOD fog (the test's caller is not the sky renderer, so this is the terrain)
        mod_DistantBeta.coverStart = 128f; mod_DistantBeta.coverEnd = 640f; mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_OFF;
        c = enable(9729f, 64f, 256f);
        check(c.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 2912")), "sky fog off: the terrain still gets the LOD fog: " + c);
        mod_DistantBeta.coverEnd = 0f;

        // ---- the sky dome, drawn by a class that is not called "n" but is a copy of it: HeightsBeta replaces the game's RenderGlobal with a subclass (HBRenderGlobal) that has a copy of every method
        final Object copy = unsafe().allocateInstance(RgCopy.class);
        mod_DistantBeta.coverStart = 128f; mod_DistantBeta.coverEnd = 640f; mod_DistantBeta.removeVanillaFog = true; mod_DistantBeta.activeNether = false;
        check(DBFog.isRenderGlobal("n") && DBFog.isRenderGlobal(RgCopy.class.getName()) && !DBFog.isRenderGlobal("px") && !DBFog.isRenderGlobal("FogHookTest") && !DBFog.isRenderGlobal("no.such.Class"), "RenderGlobal is n and what extends it, nothing else");
        mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_FAR;
        List<String> sc = sky(copy, 9729f, 0f, 51.2f);
        check(sc.equals(Arrays.asList("fogf 2916 204.8", "enable 2912")), "sky dome from the copy, Sky Mode far: the dome's fog end is Far's (the render distance Tiny asks for 51.2): " + sc);
        mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_MUL; mod_DistantBeta.skyFogMul = 2f;
        sc = sky(copy, 9729f, 0f, 51.2f);
        check(sc.equals(Arrays.asList("fogf 2916 102.4", "enable 2912")), "sky dome from the copy, custom x 2: " + sc);
        mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_VANILLA;
        sc = sky(copy, 9729f, 0f, 51.2f);
        check(sc.equals(Arrays.asList("fogf 2916 102.4", "enable 2912")), "sky dome from the copy, vanilla: the game's end, at least 102.4: " + sc);
        mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_OFF;
        sc = sky(copy, 9729f, 0f, 51.2f);
        check(sc.equals(Arrays.asList("disable 2912")), "sky dome from the copy, sky fog off: unfogged, not given the terrain's LOD fog: " + sc);
        mod_DistantBeta.skyFogMode = mod_DistantBeta.SKY_FAR;
        sc = sky(copy, 9729f, 64f, 256f);
        check(sc.equals(Arrays.asList("fogf 2915 128.0", "fogf 2916 640.0", "enable 2912")), "the terrain from the copy (the fog starts above 0): still the LOD fog: " + sc);
        mod_DistantBeta.coverEnd = 0f;
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
