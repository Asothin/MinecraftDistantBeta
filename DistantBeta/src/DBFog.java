import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import org.lwjgl.opengl.GL11;

/**
 * The optional fog patch replaces every GL11.glEnable(...) call inside the world renderer classes
 * (px, n) with DBFog.enable(...). That lets the mod suppress vanilla distance fog (GL_FOG = 2912)
 * while still allowing the exponential underwater / lava fog.
 *
 * The one distance fog that is kept is the one of the sky dome: the game draws the dome with linear fog (start 0, end 0.8 x render distance)
 * so that it fades into the fog colour toward the horizon, where the terrain fades into the same colour. Without it the dome ends in a hard
 * edge against the plain fog-coloured background. It is recognised by the caller (RenderGlobal, class n, or a subclass that runs a copy of it: HeightsBeta) and by the fog start of 0 that the game sets for it.
 */
public final class DBFog {
    static volatile boolean patched;
    /** skyFogEnd=vanilla: the sky dome is fully faded into the fog colour at least this far away (= 0.8 x the Normal render distance), so the sky is not washed out at Short and Tiny. */
    static final float SKY_FOG_MIN_END = 102.4f;
    private static final FloatBuffer buf = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

    public static void enable(int cap) {
        patched = true;
        if (cap == 2912 && mod_DistantBeta.removeVanillaFog) {
            buf.clear();
            GL11.glGetFloat(2917, buf);
            if ((int) buf.get(0) != 2048) {                  // linear distance fog (not the EXP of water / lava)
                if (mod_DistantBeta.skyFogMode != mod_DistantBeta.SKY_OFF && skyPass()) {
                    buf.clear(); GL11.glGetFloat(2916, buf);
                    final float end = buf.get(0), want = skyEnd(end, mod_DistantBeta.skyFogMode, mod_DistantBeta.skyFogMul);
                    if (want != end) GL11.glFogf(2916, want);
                } else {
                    final float ce = mod_DistantBeta.coverEnd;
                    if (ce > 0f && (mod_DistantBeta.skyFogMode != mod_DistantBeta.SKY_OFF || !skyPass())) {    // (with the sky fog off the dome's own enable comes here too: that one stays unfogged)
                        // fogStart below 1: the LOD fog starts inside the game's render area, so the game's terrain is fogged with it (no step where the distant terrain begins)
                        GL11.glFogf(2915, mod_DistantBeta.coverStart);
                        GL11.glFogf(2916, ce);
                        GL11.glEnable(cap);
                        return;
                    }
                    GL11.glDisable(cap);                     // the sky pass leaves the fog on: it must be off for the terrain
                    return;
                }
            }
        }
        else if (cap != 2912 && mod_DistantBeta.coverEnd > 0f && mod_DistantBeta.removeVanillaFog) keepCover();
        GL11.glEnable(cap);
    }

    /**
     * The game sets its fog start and end again before the particles and before the translucent pass (water, ice), without switching the fog on again, so those would be fogged
     * with the game's own start and end (a quarter of the render distance to the render distance) as soon as the fog covers its terrain. Called from the other enables the game makes
     * (the one right after that fog set-up is the blend that starts the translucent pass): the LOD fog goes back in, unless it is the fog of the sky dome (start 0) or the water / lava fog.
     */
    private static void keepCover() {
        buf.clear(); GL11.glGetFloat(2917, buf);
        if ((int) buf.get(0) != 9729) return;                // exponential: under water or lava
        buf.clear(); GL11.glGetFloat(2915, buf);
        final float s = buf.get(0);
        if (s == 0f && !mod_DistantBeta.activeNether) return;     // the sky dome's fog (start 0): drawn before the terrain, it keeps its own (the Nether has no dome and always starts at 0)
        buf.clear(); GL11.glGetFloat(2916, buf);
        final float e = buf.get(0);
        if (s == mod_DistantBeta.coverStart && e == mod_DistantBeta.coverEnd) return;
        GL11.glFogf(2915, mod_DistantBeta.coverStart);
        GL11.glFogf(2916, mod_DistantBeta.coverEnd);
    }

    /** The fog end the game uses for the sky dome at the Far render distance (0.8 x 256). */
    static final float FAR_END = 204.8f;

    /** The fog end for the sky dome. far: Far's, whatever the render distance. vanilla: the game's (0.8 x render distance), at least SKY_FOG_MIN_END. multiplier: the game's x m. */
    static float skyEnd(float gameEnd, int mode, float mul) {
        if (mode == mod_DistantBeta.SKY_FAR) return FAR_END;
        if (mode == mod_DistantBeta.SKY_MUL) return gameEnd * mul;
        return Math.max(gameEnd, SKY_FOG_MIN_END);
    }

    /** True for the fog the game turns on for the sky dome: called from n (RenderGlobal) while the fog start is 0 (setupFog(-1)), in the Overworld. */
    private static boolean skyPass() {
        if (mod_DistantBeta.activeNether) return false;
        buf.clear(); GL11.glGetFloat(2915, buf);
        if (buf.get(0) != 0f) return false;
        StackTraceElement[] st = new Throwable().getStackTrace();
        for (int i = 0; i < st.length; i++) {
            String c = st[i].getClassName();
            if (c.equals("DBFog")) continue;
            return isRenderGlobal(c);
        }
        return false;
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Boolean> rgCache = new java.util.concurrent.ConcurrentHashMap<String, Boolean>();

    /**
     * The game's RenderGlobal (n), or a class that runs a copy of its methods in its place. HeightsBeta swaps the game's RenderGlobal for a subclass (HBRenderGlobal) that has a copy of every
     * method of n, so the sky dome is drawn from a class that is not called "n": recognised by the name alone, the dome's fog was taken for the terrain's and the sky fog went off (Sky Mode and
     * Sky Smoothing did nothing). A subclass of n is n.
     */
    static boolean isRenderGlobal(String name) {
        if (name.equals("n")) return true;
        Boolean b = rgCache.get(name);
        if (b == null) {
            boolean r = false;
            final ClassLoader[] ls = {n.class.getClassLoader(), DBFog.class.getClassLoader(), Thread.currentThread().getContextClassLoader()};
            for (int i = 0; i < ls.length && !r; i++) {
                try { r = n.class.isAssignableFrom(Class.forName(name, false, ls[i])); } catch (Throwable t) { }
            }
            b = Boolean.valueOf(r);
            rgCache.put(name, b);
        }
        return b.booleanValue();
    }
}
