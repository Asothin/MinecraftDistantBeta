import java.lang.reflect.*;

/**
 * DBGpu.anim: the colour gain that follows the game's tile (uTint) is set for an animated texture at every distance, also when its animation is off (lava: a still texture that pulses); the live
 * tile itself (uLiveOn) only when the animation is on and there is a high detail radius. Uses the recording GL stand-ins in test/fakegl.
 */
public class AnimGpuTest {
    static int fail;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok:   " + what); }
    static boolean eq(float[] v, float a, float b, float c) { return v != null && v.length == 3 && Math.abs(v[0] - a) < 1e-5f && Math.abs(v[1] - b) < 1e-5f && Math.abs(v[2] - c) < 1e-5f; }

    static final int U_TINT = 1, U_SCALE = 3, U_LIVEON = 4, U_LIVET = 5, U_LIVEM = 6, U_VK = 7;

    static Object program() throws Exception {
        final Class<?> pc = Class.forName("DBGpu$P");
        final Constructor<?> k = pc.getDeclaredConstructor();
        k.setAccessible(true);
        final Object p = k.newInstance();
        set(pc, p, "uTint", U_TINT); set(pc, p, "uVk", U_VK); set(pc, p, "uScale", U_SCALE); set(pc, p, "uLiveOn", U_LIVEON); set(pc, p, "uLiveT", U_LIVET); set(pc, p, "uLiveM", U_LIVEM);
        return p;
    }
    static void set(Class<?> c, Object o, String f, int v) throws Exception { final Field x = c.getDeclaredField(f); x.setAccessible(true); x.setInt(o, v); }
    static void setStatic(String f, Object v) throws Exception { final Field x = DBGpu.class.getDeclaredField(f); x.setAccessible(true); x.set(null, v); }
    static float one(int loc) { final float[] v = org.lwjgl.opengl.GL20.uniforms.get(Integer.valueOf(loc)); return v == null ? Float.NaN : v[0]; }

    public static void main(String[] args) throws Exception {
        final DBAnim.A lava = DBAnim.LAVA;
        lava.reset();
        lava.ok = true; lava.tilePx = 16;
        lava.tr = 1.2f * 0.5f; lava.tg = 0.9f * 0.5f; lava.tb = 0.7f * 0.5f;          // the gain that follows the live tile now
        DBGpu.atlas = 7;

        final Object ring = program(), plain = program();
        setStatic("ringP", ring); setStatic("cur", ring);

        // ---- the ring program, animation on, high detail radius 64: the gain and the live tile
        mod_DistantBeta.highDetailRadius = 64; lava.animate = true;
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 0.6f, 0.45f, 0.35f), "animation on: uTint is the gain that follows the live tile");
        check(one(U_LIVEON) == 1f && one(U_SCALE) == 2f, "animation on: the live tile is sampled (and the colour scale is 2)");

        // ---- animation off (lava keeps its shade): the same gain, a still texture, no live tile
        lava.animate = false;
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 0.6f, 0.45f, 0.35f), "animation off: the gain still follows the lava (a still texture that pulses)");
        check(one(U_LIVEON) == 0f && one(U_SCALE) == 2f, "animation off: no live tile, the colour scale still applies");

        // ---- animation on but no high detail radius: the gain, no live tile
        lava.animate = true; mod_DistantBeta.highDetailRadius = 0;
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 0.6f, 0.45f, 0.35f) && one(U_LIVEON) == 0f, "high detail radius off: the gain, no live tile");

        // ---- the plain program (no ring): the gain, no live tile uniforms
        mod_DistantBeta.highDetailRadius = 64; setStatic("cur", plain);
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 0.6f, 0.45f, 0.35f), "plain program: the gain");
        check(Float.isNaN(one(U_LIVEON)), "plain program: the live tile uniforms are not touched");

        // ---- a batch that is not animated
        setStatic("cur", ring);
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(null);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 1f, 1f, 1f) && one(U_LIVEON) == 0f && one(U_SCALE) == 1f, "not animated: tint 1, no live tile");

        // ---- a batch whose vertex colour holds half of its colour (translucent water): the gain and the live tile's brightness are doubled, the colour scale is 2
        setStatic("cur", ring);
        mod_DistantBeta.highDetailRadius = 64; lava.animate = true;
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava, true);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 1.2f, 0.9f, 0.7f) && one(U_VK) == 2f && one(U_SCALE) == 2f && one(U_LIVEON) == 1f, "half: uTint is twice the gain, the live tile is doubled (uVk 2), scale 2");
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava, false);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 0.6f, 0.45f, 0.35f) && one(U_VK) == 1f, "not half: back to the gain as it is, uVk 1");
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(null, true);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 1f, 1f, 1f) && one(U_LIVEON) == 0f, "half, not animated: tint 1, no live tile");
        setStatic("cur", plain);
        org.lwjgl.opengl.GL20.reset(); DBGpu.anim(lava, true);
        check(eq(org.lwjgl.opengl.GL20.uniforms.get(U_TINT), 1.2f, 0.9f, 0.7f) && Float.isNaN(one(U_VK)), "half, plain program: twice the gain, no live tile uniform");
        setStatic("cur", ring);

        // ---- which textures are followed at all
        check(DBAnim.tracked(DBAnim.LAVA, false) && DBAnim.tracked(DBAnim.LAVA, true), "lava is followed with its animation off too (its brightness)");
        check(!DBAnim.tracked(DBAnim.WATER, false) && !DBAnim.tracked(DBAnim.FIRE, false) && !DBAnim.tracked(DBAnim.PORTAL, false), "water, fire and portal are not followed when off");
        check(DBAnim.tracked(DBAnim.WATER, true) && DBAnim.tracked(DBAnim.FIRE, true) && DBAnim.tracked(DBAnim.PORTAL, true), "... and are when on");

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
