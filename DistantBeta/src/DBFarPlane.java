import org.lwjgl.util.glu.GLU;

/**
 * The far plane patch replaces the game's GLU.gluPerspective(fov, aspect, near, far) calls (px = EntityRenderer) with DBFarPlane.perspective(...).
 * The game's far plane is only 2 x render distance; terrain farther than that from the camera is not drawn, which is what empties the ground under the player
 * once the player is higher than that above it. The far plane is raised here (see farPlaneDistanceModifier, farPlaneFloor, disableFarPlane).
 *
 * The rest of the mod needs the game's own far plane (2 x render distance, it sets where the game's chunks end), which can no longer be read back
 * from the projection matrix once it was changed: it is recorded here every time the projection is set up.
 */
public final class DBFarPlane {
    /** The largest far plane used. Larger values lose depth precision in the projection matrix (32 bit floats) for no gain: the world is 128 blocks high. */
    static final float LIMIT = 16384f;

    /** The sky (dome, sun, moon, stars) reaches about 550 blocks (the corners of the dome). With renderSkyAtAllDistances the far plane is at least this. */
    static final float SKY_FLOOR = 640f;

    static volatile boolean patched;
    static volatile boolean fogPatched;    // the fog colour reads went through fogDistance(kv)
    static volatile boolean skyPatched;    // the sky check was reached through renderDistance(kv)
    static volatile float vanillaFar;      // what the game asked for
    static volatile float actualFar;       // what the projection got
    private static float v0;
    private static int logs;

    /** Called by the patched game code instead of GLU.gluPerspective. */
    public static void perspective(float fov, float aspect, float near, float far) {
        patched = true;
        vanillaFar = far;
        final float f = compute(far, mod_DistantBeta.disableFarPlane, mod_DistantBeta.farPlaneDistanceModifier, mod_DistantBeta.skyFloor());
        if (f != actualFar || v0 != far) {
            if (logs < 12) { logs++; DBLog.log("[DistantBeta] far plane: the game asks for " + far + ", the projection gets " + f + " (disableFarPlane=" + mod_DistantBeta.disableFarPlane + ", modifier " + mod_DistantBeta.farPlaneDistanceModifier + ", floor " + mod_DistantBeta.farPlaneFloor + ")"); }
        }
        v0 = far;
        actualFar = f;
        GLU.gluPerspective(fov, aspect, near, f);
    }

    /**
     * Called by the patched game code instead of reading GameSettings.renderDistance in the sky check (the game only draws the sky,
     * sun, moon and stars at render distance Far and Normal, i.e. when it is below 2). With renderSkyAtAllDistances the answer is 0 (= Far), so the sky is always drawn.
     */
    public static int renderDistance(kv settings) {
        skyPatched = true;
        return mod_DistantBeta.renderSkyAtAllDistances ? 0 : settings.e;
    }

    /**
     * Called by the patched game code instead of reading GameSettings.renderDistance where the game derives the fog colour (how far it is
     * blended toward the sky colour) and the fog brightness (the darkening of the fog in the dark) from it. With skyFogEnd=far the answer is 0 (= Far),
     * so the sky and the horizon look the same at every render distance. Only with removeVanillaFog=true, like the rest of the sky blend.
     */
    public static int fogDistance(kv settings) {
        fogPatched = true;
        return mod_DistantBeta.removeVanillaFog && mod_DistantBeta.skyFogMode == mod_DistantBeta.SKY_FAR ? 0 : settings.e;
    }

    /** The far plane for the game's own far plane v. Never below v: the distant terrain is squeezed into the game's far plane. */
    static float compute(float v, boolean disable, float modifier, float floor) {
        float f = disable ? LIMIT : Math.max(v * Math.max(1f, modifier), floor);
        f = Math.min(f, LIMIT);
        return Math.max(f, v);
    }

    /** The game's own far plane: the recorded one when the patch is there, otherwise recovered from the projection matrix (m10, m14). */
    static float vanilla(float m10, float m14) {
        return patched && vanillaFar > 0f ? vanillaFar : m14 / (m10 + 1.0f);
    }
}
