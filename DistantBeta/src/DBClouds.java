import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

/**
 * Cloud range, depth-correct. The cloud patch (DBCloudPatcher) changes the game's renderer class n (RenderGlobal): the fixed cloud
 * range of the fast clouds (256 blocks) and of the fancy clouds (3 cells of 96 blocks) now ask range() / cells(), and the
 * glEnable(GL_CULL_FACE) at the end of both cloud methods calls end(), and the WorldProvider.getCloudHeight() call of both asks height() (cloudHeight).
 * Everything else of the clouds (animation, colour, the
 * graphics setting, OptiFine's options) stays whatever the game does.
 *
 * The game's far plane is only 2 * render distance, and the distant terrain (DistantBeta) lives in a squeezed depth range, so clouds
 * cannot simply be depth-tested against the depth buffer. Instead, when the clouds start:
 *   - the depth buffer (game terrain + distant terrain) is copied to a texture,
 *   - the depth buffer is cleared and the projection gets a far plane that reaches the cloud edge (the clouds sort among
 *     themselves with full precision),
 *   - a shader turns every terrain depth back into a real distance from the camera (undoing the distant terrain's squeeze) and
 *     discards cloud pixels that are farther away than the terrain at that pixel.
 * When the clouds are done, the projection and the original depth buffer are put back.
 * Anything that is unsupported leaves the game's own clouds untouched.
 */
public final class DBClouds {
    static volatile boolean patched;
    static { DBLog.log("[DistantBeta] clouds: DBClouds class loaded (the patched game classes found it)"); }
    private static final FloatBuffer buf = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final FloatBuffer mat = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final FloatBuffer rot = ByteBuffer.allocateDirect(36).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final IntBuffer ibuf = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asIntBuffer();

    private static int logs;
    private static void log(String m) { if (logs < 12) { logs++; DBLog.log("[DistantBeta] clouds: " + m); } }

    // ---------------------------------------------------------------- state from the distant terrain renderer
    private static DBTile.Sq lodSq;
    private static double lodX, lodY, lodZ;
    private static long lodNano;

    /** Called by the distant terrain renderer every frame it draws: its squeeze, needed to undo it per pixel. */
    static void setLod(DBTile.Sq sq, double camX, double camY, double camZ) {
        lodSq = sq; lodX = camX; lodY = camY; lodZ = camZ; lodNano = System.nanoTime();
    }

    // ---------------------------------------------------------------- shaders
    private static final String VS =
        "#version 120\n"
        + "varying vec3 vEye;\n"
        + "void main() {\n"
        + "  vec4 e = gl_ModelViewMatrix * gl_Vertex;\n"
        + "  vEye = e.xyz;\n"
        + "  gl_Position = gl_ProjectionMatrix * e;\n"
        + "  gl_FogFragCoord = abs(e.z);\n"
        + "  gl_FrontColor = gl_Color;\n"
        + "  gl_TexCoord[0] = gl_TextureMatrix[0] * gl_MultiTexCoord0;\n"
        + "}\n";

    private static final String FS =
        "#version 120\n"
        + "uniform sampler2D uTex;\n"          // the clouds texture (unit 0)
        + "uniform sampler2D uDepth;\n"        // copy of the depth buffer (unit 1)
        + "uniform vec2 uSize;\n"              // viewport size
        + "uniform vec4 uProj;\n"              // game projection: m0, m5, m8, m9
        + "uniform vec2 uDepthMap;\n"          // game projection: m10, m14
        + "uniform mat3 uRotT;\n"              // eye space -> world axes
        + "uniform vec4 uSq;\n"                // squeeze of the distant terrain: R, c, farLim, dmax
        + "uniform vec4 uWin;\n"               // the game's render area relative to the camera: x0, x1, z0, z1
        + "uniform vec3 uFlags;\n"             // squeeze known, camera inside the render area, fog on
        + "varying vec3 vEye;\n"
        + "void main() {\n"
        + "  vec4 col = texture2D(uTex, gl_TexCoord[0].st) * gl_Color;\n"
        + "  vec2 uv = gl_FragCoord.xy / uSize;\n"
        + "  float d = texture2D(uDepth, uv).r;\n"
        + "  if (d < 0.9999999) {\n"
        + "    float z = uDepthMap.y / (d * 2.0 - 1.0 + uDepthMap.x);\n"
        + "    vec2 n = uv * 2.0 - 1.0;\n"
        + "    vec3 e = vec3((n.x + uProj.z) * z / uProj.x, (n.y + uProj.w) * z / uProj.y, -z);\n"
        + "    float dl = length(e);\n"
        + "    if (uFlags.x > 0.5) {\n"
        + "      vec3 u = normalize(uRotT * e);\n"
        + "      float rv = uSq.x, k = uSq.y;\n"
        + "      if (uFlags.y > 0.5) {\n"
        + "        float t = 1e30;\n"
        + "        if (u.x > 1e-6) t = uWin.y / u.x; else if (u.x < -1e-6) t = uWin.x / u.x;\n"
        + "        if (u.z > 1e-6) t = min(t, uWin.w / u.z); else if (u.z < -1e-6) t = min(t, uWin.z / u.z);\n"
        + "        rv = t;\n"
        + "        k = (uSq.w <= rv) ? 1.0 : (uSq.z - rv) / (uSq.w - rv);\n"
        + "        k = clamp(k, 0.01, 1.0);\n"
        + "      }\n"
        + "      if (dl > rv) dl = rv + (dl - rv) / k;\n"      // undo the squeeze: the real distance of the terrain
        + "    }\n"
        + "    if (length(vEye) > dl + 0.5 + 0.004 * dl) discard;\n"
        + "  }\n"
        + "  if (uFlags.z > 0.5) {\n"
        + "    float f = clamp((gl_Fog.end - gl_FogFragCoord) * gl_Fog.scale, 0.0, 1.0);\n"
        + "    col.rgb = mix(gl_Fog.color.rgb, col.rgb, f);\n"
        + "  }\n"
        + "  gl_FragColor = col;\n"
        + "}\n";

    private static final String VS2 = "#version 120\nvoid main() { gl_Position = gl_Vertex; }\n";
    private static final String FS2 =
        "#version 120\n"
        + "uniform sampler2D uDepth;\nuniform vec2 uSize;\n"
        + "void main() { gl_FragDepth = texture2D(uDepth, gl_FragCoord.xy / uSize).r; gl_FragColor = vec4(0.0); }\n";

    private static boolean inited, ok;
    private static int prog, prog2;
    private static int uTex, uDepth, uSize, uProj, uDepthMap, uRotT, uSq, uWin, uFlags;
    private static int u2Depth, u2Size;
    private static int depthTex, texW, texH;

    private static int compile(String vs, String fs) {
        int v = GL20.glCreateShader(GL20.GL_VERTEX_SHADER); GL20.glShaderSource(v, vs); GL20.glCompileShader(v);
        if (GL20.glGetShader(v, GL20.GL_COMPILE_STATUS) == 0) { DBLog.log("[DistantBeta] clouds: vertex shader: " + GL20.glGetShaderInfoLog(v, 2048)); return 0; }
        int f = GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER); GL20.glShaderSource(f, fs); GL20.glCompileShader(f);
        if (GL20.glGetShader(f, GL20.GL_COMPILE_STATUS) == 0) { DBLog.log("[DistantBeta] clouds: fragment shader: " + GL20.glGetShaderInfoLog(f, 2048)); return 0; }
        int p = GL20.glCreateProgram(); GL20.glAttachShader(p, v); GL20.glAttachShader(p, f); GL20.glLinkProgram(p);
        if (GL20.glGetProgram(p, GL20.GL_LINK_STATUS) == 0) { DBLog.log("[DistantBeta] clouds: link: " + GL20.glGetProgramInfoLog(p, 2048)); return 0; }
        GL20.glDeleteShader(v); GL20.glDeleteShader(f);
        return p;
    }

    private static boolean init() {
        if (inited) return ok;
        inited = true;
        try {
            if (!GLContext.getCapabilities().OpenGL20) { DBLog.log("[DistantBeta] clouds: OpenGL 2.0 not available, the game's clouds stay as they are"); return false; }
            while (GL11.glGetError() != 0) { }
            prog = compile(VS, FS); prog2 = compile(VS2, FS2);
            if (prog == 0 || prog2 == 0) return false;
            uTex = GL20.glGetUniformLocation(prog, "uTex"); uDepth = GL20.glGetUniformLocation(prog, "uDepth"); uSize = GL20.glGetUniformLocation(prog, "uSize");
            uProj = GL20.glGetUniformLocation(prog, "uProj"); uDepthMap = GL20.glGetUniformLocation(prog, "uDepthMap"); uRotT = GL20.glGetUniformLocation(prog, "uRotT");
            uSq = GL20.glGetUniformLocation(prog, "uSq"); uWin = GL20.glGetUniformLocation(prog, "uWin"); uFlags = GL20.glGetUniformLocation(prog, "uFlags");
            u2Depth = GL20.glGetUniformLocation(prog2, "uDepth"); u2Size = GL20.glGetUniformLocation(prog2, "uSize");
            if (GL11.glGetError() != 0) { DBLog.log("[DistantBeta] clouds: GL error while setting up the shaders"); return false; }
            ok = true;
            DBLog.log("[DistantBeta] clouds: depth-correct cloud shader ready");
        } catch (Throwable t) { DBLog.log("[DistantBeta] clouds: shader setup failed: " + t); ok = false; }
        return ok;
    }

    private static void off(String why) {
        ok = false; inited = true;
        DBLog.log("[DistantBeta] clouds: " + why + ", the game's own clouds are used from now on");
    }

    // ---------------------------------------------------------------- the hooks
    private static boolean active, fogSaved, fogWas, projPushed, clamped;
    private static float fogS, fogE;

    /** Kept for classes patched by an earlier build: simply draws the clouds. */
    public static void draw(n rg, float f) { rg.b(f); }

    private static int wanted() {
        int c = mod_DistantBeta.cloudRadius;                       // chunks; 0 = 3/4 of radius (rounded up), at least 18
        if (c <= 0) c = Math.max(18, (3 * (mod_DistantBeta.radius / 16) + 3) / 4);
        return c * 16;
    }

    static volatile boolean heightPatched;     // the game's cloud code asks height() (the cloud height patch is in the game classes)
    static volatile int drawn;                 // how often the patched cloud code started to draw clouds

    /**
     * Called by the patched game code instead of WorldProvider.getCloudHeight() (both cloud methods): the world's cloud height (108) plus the cloudHeight setting.
     * OptiFine's own cloud height setting is added by the game code after this call, so the two add up.
     */
    public static float height(xa provider) {
        heightPatched = true;
        final float h = provider.d();
        return mod_DistantBeta.enabled ? h + mod_DistantBeta.cloudHeight : h;
    }

    /** Fast clouds: blocks from the camera to the edge of the cloud field (the game's constant is 256). */
    public static int range() {
        patched = true; drawn++;
        int r = 256;
        try {
            if (mod_DistantBeta.enabled) { int w = Math.max(256, wanted()); if (begin(w)) r = w; }
        } catch (Throwable t) { abort("clouds: " + t); r = 256; }
        return r;
    }

    /** Fancy clouds: number of 8x8-texel cells (96 blocks) on each side of the camera (the game's constant is 3). */
    public static int cells() {
        patched = true; drawn++;
        int c = 3;
        try {
            if (mod_DistantBeta.enabled) { int w = Math.max(288, wanted()); int n = (w + 95) / 96; if (begin(n * 96)) c = n; }
        } catch (Throwable t) { abort("clouds: " + t); c = 3; }
        return c;
    }

    private static void abort(String why) {
        try { restore(); } catch (Throwable t) { }
        off(why);
    }

    private static boolean begin(int r) {
        if (active) restore();                               // the end hook never ran: put things back first
        if (!mod_DistantBeta.cloudDepthAccurate) return beginSimple(r);
        if (!init()) return false;
        while (GL11.glGetError() != 0) { }
        // fog: only the linear distance fog (not the water / lava fog)
        buf.clear(); GL11.glGetFloat(2917, buf);
        if ((int) buf.get(0) != 9729) return false;
        // the game's projection (only its depth mapping is replaced) and modelview
        buf.clear(); GL11.glGetFloat(2983, buf);
        float[] pr = new float[16]; for (int i = 0; i < 16; i++) pr[i] = buf.get(i);
        float far = DBFarPlane.vanilla(pr[10], pr[14]);
        if (!(far > 8.0f) || far > 5000f) return false;
        buf.clear(); GL11.glGetFloat(2982, buf);
        rot.clear();
        for (int c = 0; c < 3; c++) for (int rw = 0; rw < 3; rw++) rot.put(c * 3 + rw, buf.get(rw * 4 + c));   // transpose of the modelview rotation
        rot.position(0);
        // viewport and the depth copy
        ibuf.clear(); GL11.glGetInteger(2978, ibuf);
        int vw = ibuf.get(2), vh = ibuf.get(3);
        if (vw < 2 || vh < 2) return false;
        GL13.glActiveTexture(33985);
        if (depthTex == 0 || vw != texW || vh != texH) {
            if (depthTex == 0) depthTex = GL11.glGenTextures();
            GL11.glBindTexture(3553, depthTex);
            GL11.glTexParameteri(3553, 10241, 9728); GL11.glTexParameteri(3553, 10240, 9728);
            GL11.glTexParameteri(3553, 10242, 33071); GL11.glTexParameteri(3553, 10243, 33071);
            GL11.glTexParameteri(3553, 34892, 0);
            GL11.glTexImage2D(3553, 0, 33190, vw, vh, 0, 6402, 5125, (ByteBuffer) null);
            texW = vw; texH = vh;
        } else GL11.glBindTexture(3553, depthTex);
        GL11.glCopyTexSubImage2D(3553, 0, 0, 0, 0, 0, vw, vh);
        GL13.glActiveTexture(33984);
        if (GL11.glGetError() != 0) { off("GL error while copying the depth buffer"); return false; }

        // own projection: same field of view, far plane out to the cloud edge, and a near plane that keeps the depth precision
        float n1 = 1.0f;
        float f1 = Math.max(far, r * 1.4143f + 100f);
        mat.clear();
        for (int i = 0; i < 16; i++) mat.put(pr[i]);
        mat.put(10, (f1 + n1) / (n1 - f1));
        mat.put(14, 2f * f1 * n1 / (n1 - f1));
        mat.position(0);
        GL11.glMatrixMode(5889); GL11.glPushMatrix(); GL11.glLoadMatrix(mat); GL11.glMatrixMode(5888);
        projPushed = true;
        GL11.glDepthMask(true);
        GL11.glClear(256);

        // fog: fade the clouds out at the cloud edge, like the distant terrain
        float vr = far * 0.5f;
        fogWas = GL11.glIsEnabled(2912);
        buf.clear(); GL11.glGetFloat(2915, buf); fogS = buf.get(0);
        buf.clear(); GL11.glGetFloat(2916, buf); fogE = buf.get(0);
        fogSaved = true;
        boolean fogOn = fogWas;
        if (!mod_DistantBeta.removeVanillaFog) { /* the game keeps its fog: it stays as the game set it */ }
        else if (mod_DistantBeta.lodFogOff()) { GL11.glDisable(2912); fogOn = false; }
        else if (r > Math.min(fogE, vr)) { GL11.glFogf(2915, mod_DistantBeta.fogStartAt(vr, r)); GL11.glFogf(2916, r); }

        // the squeeze of the distant terrain, so its depths can be turned back into real distances
        DBTile.Sq sq = lodSq;
        boolean haveSq = sq != null && System.nanoTime() - lodNano < 300000000L;
        GL20.glUseProgram(prog);
        GL20.glUniform1i(uTex, 0); GL20.glUniform1i(uDepth, 1);
        GL20.glUniform2f(uSize, vw, vh);
        GL20.glUniform4f(uProj, pr[0], pr[5], pr[8], pr[9]);
        GL20.glUniform2f(uDepthMap, pr[10], pr[14]);
        GL20.glUniformMatrix3(uRotT, false, rot);
        if (haveSq) {
            GL20.glUniform4f(uSq, sq.R, sq.c, sq.farLim, sq.dmax);
            GL20.glUniform4f(uWin, (float) (sq.wx0 - lodX), (float) (sq.wx1 - lodX), (float) (sq.wz0 - lodZ), (float) (sq.wz1 - lodZ));
            boolean camIn = lodX > sq.wx0 && lodX < sq.wx1 && lodZ > sq.wz0 && lodZ < sq.wz1;
            GL20.glUniform3f(uFlags, 1f, camIn ? 1f : 0f, fogOn ? 1f : 0f);
        } else {
            GL20.glUniform4f(uSq, 0f, 1f, 0f, 0f); GL20.glUniform4f(uWin, 0f, 0f, 0f, 0f);
            GL20.glUniform3f(uFlags, 0f, 0f, fogOn ? 1f : 0f);
        }
        active = true;
        if (GL11.glGetError() != 0) { abort("GL error while starting the clouds"); return false; }
        log("range " + r + " blocks, far plane " + far + " -> " + f1 + ", viewport " + vw + "x" + vh + ", distant terrain squeeze " + (haveSq ? "known" : "not drawn"));
        return true;
    }

    /** Lightweight mode: no shader. Above the cloud layer: own projection (clouds in front of the terrain). Below: the game's projection with depth clamp. */
    private static boolean beginSimple(int r) {
        while (GL11.glGetError() != 0) { }
        buf.clear(); GL11.glGetFloat(2917, buf);
        if ((int) buf.get(0) != 9729) return false;
        buf.clear(); GL11.glGetFloat(2983, buf);
        float[] pr = new float[16]; for (int i = 0; i < 16; i++) pr[i] = buf.get(i);
        float far = DBFarPlane.vanilla(pr[10], pr[14]);
        if (!(far > 8.0f) || far > 5000f) return false;
        boolean above = false;
        try { above = ModLoader.getMinecraftInstance().i.aN > cloudHeight() + 0.5; } catch (Throwable t) { }
        if (above) {
            float n1 = 0.5f;
            float f1 = Math.max(far, r * 1.4143f + 100f);
            mat.clear();
            for (int i = 0; i < 16; i++) mat.put(pr[i]);
            mat.put(10, (f1 + n1) / (n1 - f1));
            mat.put(14, 2f * f1 * n1 / (n1 - f1));
            mat.position(0);
            GL11.glMatrixMode(5889); GL11.glPushMatrix(); GL11.glLoadMatrix(mat); GL11.glMatrixMode(5888);
            projPushed = true;
        } else {
            GL11.glEnable(34383);
            clamped = GL11.glGetError() == 0;
        }
        float vr = far * 0.5f;
        fogWas = GL11.glIsEnabled(2912);
        buf.clear(); GL11.glGetFloat(2915, buf); fogS = buf.get(0);
        buf.clear(); GL11.glGetFloat(2916, buf); fogE = buf.get(0);
        fogSaved = true;
        if (!mod_DistantBeta.removeVanillaFog) { /* the game keeps its fog: it stays as the game set it */ }
        else if (mod_DistantBeta.lodFogOff()) GL11.glDisable(2912);
        else if (r > Math.min(fogE, vr)) { GL11.glFogf(2915, mod_DistantBeta.fogStartAt(vr, r)); GL11.glFogf(2916, r); }
        active = true;
        log("range " + r + " blocks (simple depth mode, " + (above ? "above" : "below") + " the clouds), far plane " + far);
        return true;
    }

    private static java.lang.reflect.Field ofHeight;
    private static boolean ofChecked;

    /** Height of the cloud layer: the world's cloud height (108) plus the cloudHeight setting plus OptiFine's cloud height setting (25 blocks per unit) when present. */
    private static double cloudHeight() {
        double h = 108.0;
        try {
            net.minecraft.client.Minecraft mc = ModLoader.getMinecraftInstance();
            h = mc.f.t.d() + (mod_DistantBeta.enabled ? mod_DistantBeta.cloudHeight : 0);
            if (!ofChecked) {
                ofChecked = true;
                try { ofHeight = mc.z.getClass().getField("ofCloudsHeight"); } catch (Throwable t) { ofHeight = null; }
            }
            if (ofHeight != null) h += ofHeight.getFloat(mc.z) * 25.0;
        } catch (Throwable t) { }
        return h;
    }

    /** Puts the game's projection, fog and depth buffer back. */
    private static void restore() {
        if (projPushed) { GL11.glMatrixMode(5889); GL11.glPopMatrix(); GL11.glMatrixMode(5888); projPushed = false; }
        if (fogSaved) {
            GL11.glFogf(2915, fogS); GL11.glFogf(2916, fogE);
            if (fogWas) GL11.glEnable(2912); else GL11.glDisable(2912);
            fogSaved = false;
        }
        if (clamped) { GL11.glDisable(34383); clamped = false; }
        if (active && !mod_DistantBeta.cloudDepthAccurate) active = false;
        if (active) {
            active = false;
            // the depth buffer holds the clouds now: write the saved terrain depth back
            GL11.glPushAttrib(0xFFFFF);
            GL20.glUseProgram(prog2);
            GL20.glUniform1i(u2Depth, 1); GL20.glUniform2f(u2Size, texW, texH);
            GL13.glActiveTexture(33985); GL11.glBindTexture(3553, depthTex); GL13.glActiveTexture(33984);
            GL11.glDisable(3042); GL11.glDisable(3008); GL11.glDisable(2912); GL11.glDisable(2884); GL11.glDisable(2896);
            GL11.glEnable(2929); GL11.glDepthFunc(519); GL11.glDepthMask(true);
            GL11.glColorMask(false, false, false, false);
            GL11.glBegin(7);
            GL11.glVertex3f(-1f, -1f, 0f); GL11.glVertex3f(1f, -1f, 0f); GL11.glVertex3f(1f, 1f, 0f); GL11.glVertex3f(-1f, 1f, 0f);
            GL11.glEnd();
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
            if (GL11.glGetError() != 0) off("GL error while restoring the depth buffer");
        }
        GL20.glUseProgram(0);
    }

    /** Replaces the glEnable(GL_CULL_FACE) at the end of both cloud methods. */
    public static void end(int cap) {
        try { restore(); } catch (Throwable t) { off("clouds end: " + t); }
        GL11.glEnable(cap);
    }

    /** Vertices pass through unchanged (the hooks stay so that jar mods built earlier keep working). */
    public static void v(nw t, double x, double y, double z, double u, double w) { t.a(x, y, z, u, w); }
    public static void vf(nw t, double x, double y, double z, double u, double w) { t.a(x, y, z, u, w); }
}
