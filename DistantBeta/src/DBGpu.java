import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

/**
 * GPU side of the distant terrain: a vertex shader that applies the far-plane squeeze (so tiles can sit unchanged in
 * vertex buffers) and the daylight brightness. Fog, texturing and the alpha test stay with the fixed-function
 * pipeline. Everything here runs on the render thread. When anything is unsupported the old CPU path is used.
 */
final class DBGpu {
    /** Painting in the game's render area: depth bias along the line of sight (fraction of the distance), and the range function generated from DBTextures.PAINT_CUT. */
    static final float PAINT_BIAS_F = 0.9992f;
    private static final String PAINT_BIAS = Float.toString(PAINT_BIAS_F);
    private static final String PAINT_FN = paintFn();

    /** GLSL: the distance below which the game draws the painting of a size class itself (its range less half the painting's diagonal, so that no pixel of a painting the game leaves out is missing). */
    static String paintFn() {
        final StringBuilder b = new StringBuilder("float pcut(float c) {\n");
        for (int i = 1; i < DBTextures.PAINT_CUT.length - 1; i++) b.append("  if (c < ").append(i + 0.5f).append(") return ").append(DBTextures.PAINT_CUT[i] - DBTextures.PAINT_MARGIN[i]).append(";\n");
        final int last = DBTextures.PAINT_CUT.length - 1;
        b.append("  return ").append(DBTextures.PAINT_CUT[last] - DBTextures.PAINT_MARGIN[last]).append(";\n}\n");
        return b.toString();
    }

    /** The translucent distant water and ice reach this far (blocks) into the game's render area: the two never leave a hairline crack between them. */
    static final String TRANS_OVERLAP = "0.06";

    private static final String VS =
        "#version 120\n"
        + "uniform vec3 uCam;\n"          // camera relative to the tile origin
        + "uniform vec4 uWin;\n"          // x0, x1, z0, z1 of the game's own render area relative to the tile origin
        + "uniform vec4 uP;\n"            // R, c, farLim, dmax
        + "uniform float uCamIn;\n"       // 1 when the camera is inside the render area
        + "uniform float uBright;\n"
        + "uniform float uBrOn;\n"          // 1 when OptiFine's brightness setting is above 0
        + "uniform float uBrt[16];\n"         // per light level: the game's light table with that brightness / the vanilla one
        + "uniform vec3 uTint;\n"
        + "uniform float uAlpha;\n"          // the opacity of the batch about to be drawn: 1, or the water's / ice's own (the translucent pass); the vertex alpha only carries the light level
        + "uniform float uOld;\n"            // block light pass in a world with a constant sky part (the Nether): 1 = scale by 1 - uSky instead of the max rule
        + "uniform float uFogM;\n"           // what the fog coordinate measures: 0 = the real horizontal distance, 1 = the eye depth, 2 = the eye distance (how the game's own fog measures: the fog of the game's terrain and the distant terrain then meet without a step)
        + "uniform float uPaint;\n"          // 1 while the painting sheet is drawn (its texture coordinates are 2 x (size class) + the sheet position), 2 for sign boards
        + "varying float vCls;\n"
        + "varying float vDist;\n"
        + "uniform float uSky;\n"            // < 0: the normal pass. Otherwise the block light pass: the daylight brightness (the game's light table at the sky light of this time of day)
        + "varying float vRing;\n"
        + "varying float vBeyond;\n"
        + "varying float vBeyondS;\n"
        + "varying vec3 vW;\n"
        + "varying vec3 vLc;\n"
        + "float tab(float l) {\n"            // the game's light table (the vanilla one: uBrt corrects for the brightness setting)
        + "  float f = 1.0 - l / 15.0;\n"
        + "  return (1.0 - f) / (f * 3.0 + 1.0) * 0.95 + 0.05;\n"
        + "}\n"
        + "void main() {\n"
        + "  vec3 s = gl_Vertex.xyz;\n"
        + "  float bs = max(max(uWin.x - s.x, s.x - uWin.y), max(uWin.z - s.z, s.z - uWin.w));\n"      // the distance beyond the game's render area, negative inside it
        + "  vBeyondS = bs;\n"
        + "  vBeyond = max(bs, 0.0);\n"
        + "  vW = s;\n"
        + "  float bk = 1.0;\n"                  // the vertex alpha holds the light level x 16 (255 = none): correct for the brightness setting
        + "  if (uSky >= 0.0) {\n"             // block light pass: alpha = (block level - 1) x 16 + sky level; the colour holds the block light's brightness, keep what it has over the sky light
        + "    float raw = floor(gl_Color.a * 255.0 + 0.5);\n"
        + "    float bl = floor(raw / 16.0) + 1.0;\n"
        + "    float sl = raw - (bl - 1.0) * 16.0;\n"
        + "    float rb = 1.0, rs = 1.0;\n"
        + "    if (uBrOn > 0.5) { rb = uBrt[int(clamp(bl, 0.0, 15.0))]; rs = uBrt[int(clamp(sl, 0.0, 15.0))]; }\n"
        + "    if (uOld > 0.5) bk = rb * max(1.0 - uSky, 0.0);\n"
        + "    else bk = max(rb - rs * tab(sl) / tab(bl) * uSky, 0.0);\n"
        + "  } else if (uBrOn > 0.5) {\n"
        + "    float al = gl_Color.a * 255.0;\n"
        + "    if (al < 250.0) bk = uBrt[int(clamp(al / 16.0 + 0.5, 0.0, 15.0))];\n"
        + "  }\n"
        + "  vLc = gl_Color.rgb * uBright * bk;\n"
        + "  vec3 d = s - uCam;\n"
        + "  float d2 = dot(d, d);\n"
        + "  float rv = 0.0, k = 1.0;\n"
        + "  bool keep = false;\n"
        + "  if (uCamIn > 0.5) {\n"
        + "    float t = 1e30;\n"
        + "    if (d.x > 1e-6) t = (uWin.y - uCam.x) / d.x; else if (d.x < -1e-6) t = (uWin.x - uCam.x) / d.x;\n"
        + "    if (d.z > 1e-6) { float tz = (uWin.w - uCam.z) / d.z; if (tz < t) t = tz; }\n"
        + "    else if (d.z < -1e-6) { float tz = (uWin.z - uCam.z) / d.z; if (tz < t) t = tz; }\n"
        + "    if (t >= 1.0) keep = true;\n"
        + "    else {\n"
        + "      rv = t * sqrt(d2);\n"
        + "      k = (uP.w <= rv) ? 1.0 : (uP.z - rv) / (uP.w - rv);\n"
        + "      k = clamp(k, 0.01, 1.0);\n"
        + "    }\n"
        + "  } else {\n"
        + "    rv = uP.x; k = uP.y;\n"
        + "  }\n"
        + "  vRing = keep ? 1.0 : 0.0;\n"
        + "  vCls = uPaint > 1.5 ? " + DBTextures.SIGN_CLASS + ".0 : (uPaint > 0.5 ? floor(gl_MultiTexCoord0.x * 0.5) : 0.0);\n"
        + "  vDist = sqrt(d2);\n"
        + "  vec3 p = s;\n"
        + "  if (!keep && d2 > rv * rv) {\n"
        + "    float dl = sqrt(d2);\n"
        + "    p = uCam + d * ((rv + (dl - rv) * k) / dl);\n"
        + "  }\n"
        + "  if (keep && vCls > 0.5) p = uCam + d * " + PAINT_BIAS + ";\n"          // a painting on the game's own wall: a little nearer along the line of sight (the picture does not move) so that it wins the depth test

        + "  vec4 e = gl_ModelViewMatrix * vec4(p, 1.0);\n"
        + "  gl_Position = gl_ProjectionMatrix * e;\n"
        + "  if (uFogM < 0.5) gl_FogFragCoord = length(d.xz);\n"
        + "  else { vec3 ev = (gl_ModelViewMatrix * vec4(s, 1.0)).xyz; gl_FogFragCoord = uFogM < 1.5 ? -ev.z : length(ev); }\n"
        + "  gl_FrontColor = vec4(gl_Color.rgb * uBright * uTint * bk, uAlpha);\n"
        + "  gl_TexCoord[0] = gl_TextureMatrix[0] * gl_MultiTexCoord0;\n"
        + "}\n";

    /** Fragment shader of the ring: reproduces the fixed-function result (colour x texture, linear fog) and drops the fragments the game has already drawn. */
    private static final String FS =
        "#version 120\n"
        + "uniform sampler2D uTex;\n"
        + "uniform sampler2D uDepth;\n"      // copy of the depth buffer after the game's opaque pass
        + "uniform vec2 uInv;\n"             // 1 / viewport size
        + "uniform float uUseTex;\n"
        + "uniform float uFog;\n"
        + "uniform vec2 uFogSE;\n"          // fog start and end (real horizontal distance, blocks), straight from the mod, not through gl_Fog.scale
        + "uniform float uLiq;\n"
        + "uniform float uScale;\n"
        + "uniform sampler2D uLive;\n"      // the game's own terrain atlas (animated lava tile)
        + "uniform vec4 uLiveT;\n"          // u0, v0, tile size in the atlas, tile size in pixels
        + "uniform float uLiveOn;\n"
        + "uniform vec3 uLiveM;\n"          // live tile: x = 1: only its brightness pattern is used (water), y = 1: its alpha too (fire), z = scale of its brightness (1 / P / average)
        + "uniform float uHd;\n"
        + "uniform float uTrans;\n"         // 1 during the translucent water / ice pass: what lies inside the game's render area is left to the game's own water and ice (no second layer)
        + "uniform float uVk;\n"            // 2 for a batch whose vertex colour holds half of its colour (translucent water, ice): the live tile's brightness is doubled to match
        + "uniform float uBOn;\n"          // 1 when uB is valid: which sections of the tile the game has built (translucent pass, per tile)
        + "uniform float uB[128];\n"       // per chunk of the tile (4 x 4, z * 4 + x) and section (0..7): 1 = the game's chunk renderer has built it
        + "varying float vRing;\n"
        + "varying float vBeyond;\n"
        + "varying float vBeyondS;\n"
        + "varying vec3 vW;\n"
        + "varying vec3 vLc;\n"
        + "varying float vCls;\n"
        + "varying float vDist;\n"
        + PAINT_FN
        + "void main() {\n"
        + "  if (uTrans > 0.5 && vBeyondS < -" + TRANS_OVERLAP + ") {\n"          // inside the game's render area: only where the game has not built the section (its own water is drawn there)
        + "    if (uBOn < 0.5) discard;\n"
        + "    float ci = mod(floor(vW.z / 16.0 + 0.001), 4.0) * 4.0 + mod(floor(vW.x / 16.0 + 0.001), 4.0);\n"
        + "    float sy = clamp(floor((vW.y - 0.02) / 16.0), 0.0, 7.0);\n"
        + "    if (uB[int(ci * 8.0 + sy + 0.5)] > 0.5) discard;\n"
        + "  }\n"
        + "  float gd = texture2D(uDepth, gl_FragCoord.xy * uInv).r;\n"
        + "  if (vRing > 0.001) {\n"
        + "    if (vCls > 0.5) { if (vDist < pcut(vCls)) discard; }\n"          // a painting in the game's render area: only beyond the range the game draws it to
        + "    else if (gd < 0.999999) discard;\n"
        + "  }\n"
        + "  vec4 c = gl_Color;\n"
        + "  if (uUseTex > 0.5) c *= texture2D(uTex, gl_TexCoord[0].xy);\n"
        + "  c.rgb *= uScale;\n"
        + "  if (uLiveOn > 0.5) {\n"
        + "    float w = 1.0 - smoothstep(uHd * 0.75, uHd, vBeyond);\n"
        + "    if (w > 0.0) {\n"
        + "      vec2 f = fract(gl_TexCoord[0].xy);\n"
        + "      float h = 0.5 / uLiveT.w;\n"
        + "      f = clamp(f, vec2(h), vec2(1.0 - h));\n"
        + "      vec4 ls = texture2D(uLive, uLiveT.xy + f * uLiveT.z);\n"
        + "      vec3 lv = vLc * ls.rgb;\n"
        + "      if (uLiveM.x > 0.5) lv = vLc * clamp(dot(ls.rgb, vec3(0.299, 0.587, 0.114)) * uLiveM.z, 0.0, 2.0);\n"
        + "      c.rgb = mix(c.rgb, lv * uVk, w);\n"
        + "      if (uLiveM.y > 0.5) c.a = mix(c.a, ls.a, w);\n"
        + "    }\n"
        + "  }\n"
        + "  if (uFog > 0.5) {\n"
        + "    float f = clamp((uFogSE.y - gl_FogFragCoord) / max(uFogSE.y - uFogSE.x, 1.0), 0.0, 1.0);\n"
        + "    c.rgb = mix(gl_Fog.color.rgb, c.rgb, f);\n"
        + "  }\n"
        + "  gl_FragColor = c;\n"
        + "  gl_FragDepth = gl_FragCoord.z - ((vRing > 0.001 && uLiq > 0.5) ? 1e-6 : 0.0);\n"
        + "}\n";

    private static final class P {
        int prog, brSeen, uFogM, uBrOn, uPaint, uSky, uOld, uBrt, uCam, uWin, uP, uCamIn, uBright, uTex, uDepth, uInv, uUseTex, uFog, uFogSE, uLiq, uTint, uScale, uLive, uLiveT, uLiveOn, uLiveM, uHd, uAlpha, uTrans, uVk, uB, uBOn;
    }

    static boolean on;                 // shader + vertex buffers usable
    static volatile boolean ringReady; // the ring program works (fragment shader + depth copy)
    private static P plain, ringP, cur;
    private static int depthTex, texW, texH;
    private static final java.nio.IntBuffer ibuf = java.nio.ByteBuffer.allocateDirect(64).order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();

    private static int compile(int type, String src, String what) {
        int sh = GL20.glCreateShader(type);
        GL20.glShaderSource(sh, src);
        GL20.glCompileShader(sh);
        if (GL20.glGetShader(sh, GL20.GL_COMPILE_STATUS) == 0) {
            DBLog.log("[DistantBeta] " + what + " shader did not compile: " + GL20.glGetShaderInfoLog(sh, 2048));
            GL20.glDeleteShader(sh);
            return 0;
        }
        return sh;
    }

    private static P link(int vs, int fs, String what) {
        int p = GL20.glCreateProgram();
        GL20.glAttachShader(p, vs);
        if (fs != 0) GL20.glAttachShader(p, fs);
        GL20.glLinkProgram(p);
        if (GL20.glGetProgram(p, GL20.GL_LINK_STATUS) == 0) {
            DBLog.log("[DistantBeta] " + what + " shader did not link: " + GL20.glGetProgramInfoLog(p, 2048));
            GL20.glDeleteProgram(p);
            return null;
        }
        P r = new P();
        r.prog = p;
        r.uCam = GL20.glGetUniformLocation(p, "uCam");
        r.uWin = GL20.glGetUniformLocation(p, "uWin");
        r.uP = GL20.glGetUniformLocation(p, "uP");
        r.uCamIn = GL20.glGetUniformLocation(p, "uCamIn");
        r.uBright = GL20.glGetUniformLocation(p, "uBright");
        r.uTint = GL20.glGetUniformLocation(p, "uTint");
        r.uAlpha = GL20.glGetUniformLocation(p, "uAlpha");
        r.uBrOn = GL20.glGetUniformLocation(p, "uBrOn");
        r.uSky = GL20.glGetUniformLocation(p, "uSky");
        r.uPaint = GL20.glGetUniformLocation(p, "uPaint");
        r.uOld = GL20.glGetUniformLocation(p, "uOld");
        r.uFogM = GL20.glGetUniformLocation(p, "uFogM");
        r.uBrt = GL20.glGetUniformLocation(p, "uBrt[0]");
        if (r.uBrt < 0) r.uBrt = GL20.glGetUniformLocation(p, "uBrt");
        if (fs != 0) {
            r.uTex = GL20.glGetUniformLocation(p, "uTex");
            r.uDepth = GL20.glGetUniformLocation(p, "uDepth");
            r.uInv = GL20.glGetUniformLocation(p, "uInv");
            r.uUseTex = GL20.glGetUniformLocation(p, "uUseTex");
            r.uFog = GL20.glGetUniformLocation(p, "uFog");
            r.uFogSE = GL20.glGetUniformLocation(p, "uFogSE");
            r.uLiq = GL20.glGetUniformLocation(p, "uLiq");
            r.uScale = GL20.glGetUniformLocation(p, "uScale");
            r.uLive = GL20.glGetUniformLocation(p, "uLive");
            r.uLiveT = GL20.glGetUniformLocation(p, "uLiveT");
            r.uLiveOn = GL20.glGetUniformLocation(p, "uLiveOn");
            r.uLiveM = GL20.glGetUniformLocation(p, "uLiveM");
            r.uHd = GL20.glGetUniformLocation(p, "uHd");
            r.uTrans = GL20.glGetUniformLocation(p, "uTrans");
            r.uVk = GL20.glGetUniformLocation(p, "uVk");
            r.uB = GL20.glGetUniformLocation(p, "uB");
            r.uBOn = GL20.glGetUniformLocation(p, "uBOn");
        }
        return r;
    }

    /** Tries to set the GPU path up. Must be called on the render thread with the GL context current. */
    static boolean init() {
        try {
            if (!GLContext.getCapabilities().OpenGL20 || !GLContext.getCapabilities().OpenGL15) {
                DBLog.log("[DistantBeta] OpenGL 2.0 not available: squeezing on the CPU");
                return false;
            }
            while (GL11.glGetError() != 0) { }
            int vs = compile(GL20.GL_VERTEX_SHADER, VS, "vertex");
            if (vs == 0) { DBLog.log("[DistantBeta] squeezing on the CPU"); return false; }
            P a = link(vs, 0, "squeeze");
            if (a == null || GL11.glGetError() != 0) { GL20.glDeleteShader(vs); DBLog.log("[DistantBeta] squeezing on the CPU"); return false; }
            plain = a;
            if (mod_DistantBeta.ringChunks > 0) {
                try {
                    int fs = compile(GL20.GL_FRAGMENT_SHADER, FS, "ring fragment");
                    P b = fs == 0 ? null : link(vs, fs, "ring");
                    if (fs != 0) GL20.glDeleteShader(fs);
                    if (b != null && GL11.glGetError() == 0) { ringP = b; ringReady = true; }
                    else DBLog.log("[DistantBeta] ring unavailable (no depth masked ring)");
                } catch (Throwable t) { DBLog.log("[DistantBeta] ring unavailable: " + t); }
                while (GL11.glGetError() != 0) { }
            }
            GL20.glDeleteShader(vs);
            on = true;
            DBLog.log("[DistantBeta] GPU squeeze enabled (vertex shader + vertex buffers)" + (ringReady ? ", ring on (" + mod_DistantBeta.ringChunks + " chunks)" : ""));
            return true;
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] GPU squeeze unavailable, squeezing on the CPU: " + t);
            return false;
        }
    }

    /** Copies the depth buffer (the game's opaque world) to a texture on unit 1. False = the ring cannot be used (and is switched off). */
    static boolean copyDepth() {
        try {
            ibuf.clear(); GL11.glGetInteger(2978, ibuf);
            int vw = ibuf.get(2), vh = ibuf.get(3);
            if (vw < 2 || vh < 2) return false;
            while (GL11.glGetError() != 0) { }
            GL13.glActiveTexture(33985);
            if (depthTex == 0 || vw != texW || vh != texH) {
                if (depthTex == 0) depthTex = GL11.glGenTextures();
                GL11.glBindTexture(3553, depthTex);
                GL11.glTexParameteri(3553, 10241, 9728); GL11.glTexParameteri(3553, 10240, 9728);
                GL11.glTexParameteri(3553, 10242, 33071); GL11.glTexParameteri(3553, 10243, 33071);
                GL11.glTexParameteri(3553, 34892, 0);
                GL11.glTexImage2D(3553, 0, 33190, vw, vh, 0, 6402, 5125, (java.nio.ByteBuffer) null);
                texW = vw; texH = vh;
            } else GL11.glBindTexture(3553, depthTex);
            GL11.glCopyTexSubImage2D(3553, 0, 0, 0, 0, 0, vw, vh);
            GL13.glActiveTexture(33984);
            if (GL11.glGetError() != 0) throw new RuntimeException("GL error while copying the depth buffer");
            return true;
        } catch (Throwable t) {
            ringReady = false;
            try { GL13.glActiveTexture(33984); } catch (Throwable u) { }
            DBLog.log("[DistantBeta] ring switched off: " + t);
            return false;
        }
    }

    // ---- OptiFine's brightness setting. The game's light table is (1-f)/(f*3*(1-b)+1)*0.95+0.05 per level (f = 1 - level/15); vanilla is b = 0.
    // The colours of the tiles were made with b = 0 and carry their light level in the vertex alpha; the vertex shader multiplies by table(b)/table(0).
    private static float brightness;
    private static int brVersion = 1;
    private static final float[] ratio = new float[16];
    private static final java.nio.FloatBuffer brBuf = java.nio.ByteBuffer.allocateDirect(64).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
    static { java.util.Arrays.fill(ratio, 1f); }

    /** table(b) / table(0) for the 16 light levels. */
    static float[] brightnessRatios(float b) { return brightnessRatios(b, false); }

    /**
     * The same in the Nether, where the colours of the block light carry the curve alone (DBManager.curve: the floor of the Nether's table is the ambient level, which the normal pass draws):
     * curve with the brightness / curve without it.
     */
    static float[] brightnessRatios(float b, boolean nether) {
        final float[] r = new float[16];
        for (int i = 0; i < 16; i++) {
            final float f = 1.0f - i / 15.0f;
            if (nether) {
                final float c0 = (1.0f - f) / (f * 3.0f + 1.0f);
                final float cb = (1.0f - f) / (f * 3.0f * (1.0f - b) + 1.0f);
                r[i] = c0 > 0f ? cb / c0 : 1f;
                continue;
            }
            final float t0 = (1.0f - f) / (f * 3.0f + 1.0f) * 0.95f + 0.05f;
            final float tb = (1.0f - f) / (f * 3.0f * (1.0f - b) + 1.0f) * 0.95f + 0.05f;
            r[i] = tb / t0;
        }
        return r;
    }

    private static boolean netherTable;

    /** Render thread, every frame: b = OptiFine's brightness (0 = vanilla or the default setting), nether = the Nether is drawn (its light table has no floor of 0.05, see brightnessRatios). */
    static void setBrightness(float b, boolean nether) {
        if (b == brightness && nether == netherTable) return;
        brightness = b; netherTable = nether;
        System.arraycopy(brightnessRatios(b, nether), 0, ratio, 0, 16);
        brVersion++;
    }

    static void setBrightness(float b) { setBrightness(b, false); }

    static void off() { on = false; ringReady = false; DBTile.gpu = false; }

    /** fogMetric: what the fog coordinate measures (0 the real horizontal distance, 1 the eye depth, 2 the eye distance), see uFogM. */
    static void begin(DBTile.Sq sq, float bright, boolean ring, boolean fog, float fogStart, float fogEnd, int fogMetric) {
        cur = ring && ringP != null ? ringP : plain;
        GL20.glUseProgram(cur.prog);
        if (cur == plain) GL11.glFogi(FOG_COORD_SRC, FOG_COORD);       // the plain program has no fragment shader: the fixed-function fog must read the vertex shader's gl_FogFragCoord (real horizontal distance), not the fragment depth
        GL20.glUniform4f(cur.uP, sq.R, sq.c, sq.farLim, sq.dmax);
        GL20.glUniform1f(cur.uBright, bright);
        GL20.glUniform1f(cur.uSky, -1f);
        GL20.glUniform1f(cur.uOld, 0f);
        if (cur.uFogM >= 0) GL20.glUniform1f(cur.uFogM, fogMetric);
        if (cur.uPaint >= 0) GL20.glUniform1f(cur.uPaint, 0f);
        GL20.glUniform3f(cur.uTint, 1f, 1f, 1f);
        if (cur.uAlpha >= 0) GL20.glUniform1f(cur.uAlpha, 1f);
        final boolean br = brightness > 0.0005f && cur.uBrt >= 0;
        GL20.glUniform1f(cur.uBrOn, br ? 1f : 0f);
        if (br && cur.brSeen != brVersion) {
            brBuf.clear(); brBuf.put(ratio); brBuf.flip();
            GL20.glUniform1(cur.uBrt, brBuf);
            cur.brSeen = brVersion;
        }
        envAnim = false;
        if (cur == ringP) {
            GL20.glUniform1f(cur.uScale, 1f);
            GL20.glUniform1i(cur.uLive, 2);
            GL20.glUniform1f(cur.uLiveOn, 0f);
            GL20.glUniform3f(cur.uLiveM, 0f, 0f, 1f);
            GL20.glUniform1f(cur.uHd, Math.max(1f, mod_DistantBeta.highDetailRadius));
            GL20.glUniform1f(cur.uTrans, 0f);
            GL20.glUniform1f(cur.uVk, 1f);
            if (cur.uBOn >= 0) GL20.glUniform1f(cur.uBOn, 0f);
            GL20.glUniform1i(cur.uTex, 0);
            GL20.glUniform1i(cur.uDepth, 1);
            GL20.glUniform2f(cur.uInv, 1.0f / texW, 1.0f / texH);
            GL20.glUniform1f(cur.uFog, fog ? 1f : 0f);
            if (cur.uFogSE >= 0) GL20.glUniform2f(cur.uFogSE, fogStart, fogEnd);
            GL20.glUniform1f(cur.uUseTex, 0f);
            GL20.glUniform1f(cur.uLiq, 0f);
        }
    }

    /** Ring program only: the batch about to be drawn is textured (the fixed-function texture unit is not used by a fragment shader). */
    static void useTex(boolean on) { if (cur == ringP && ringP != null) GL20.glUniform1f(cur.uUseTex, on ? 1f : 0f); }

    /** The opacity of the batches that follow (1 = opaque): the translucent water / ice pass sets the measured one. */
    static void alpha(float a) { if (cur != null && cur.uAlpha >= 0) GL20.glUniform1f(cur.uAlpha, a); }

    /** The translucent water / ice pass starts (on) or ends: in the ring program what lies inside the game's render area is not drawn (the game draws its own water and ice there, a second layer would show as a bright band). */
    static void translucent(boolean on) { if (cur == ringP && ringP != null) GL20.glUniform1f(cur.uTrans, on ? 1f : 0f); }

    private static final java.nio.FloatBuffer builtBuf = java.nio.ByteBuffer.allocateDirect(128 * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
    private static final float[] builtV = new float[128];

    /**
     * Translucent pass, before each tile is drawn (ring program only): which of its sections the game's chunk renderers have built (DBBuilt). The distant water inside the game's render area is
     * only drawn where they have not (the game draws its own there); without that information (DBBuilt.ok false) none of it is.
     */
    static void built(DBTile t) {
        if (cur != ringP || ringP == null || cur.uBOn < 0 || cur.uB < 0) return;
        if (!DBBuilt.ok) { GL20.glUniform1f(cur.uBOn, 0f); return; }
        DBBuilt.tileFlags((int) t.ox >> 4, (int) t.oz >> 4, builtV);
        builtBuf.clear(); builtBuf.put(builtV); builtBuf.flip();
        GL20.glUniform1(cur.uB, builtBuf);
        GL20.glUniform1f(cur.uBOn, 1f);
    }

    /** Ring program only: the batch about to be drawn is water or ice. */
    static void liquid(boolean on) { if (cur == ringP && ringP != null) GL20.glUniform1f(cur.uLiq, on ? 1f : 0f); }

    /** The batch about to be drawn is the painting sheet (mode 1: its texture coordinates carry the size class of each painting, see DBManager.paintFace) or sign boards (mode 2) or neither (0). */
    static void paint(int mode) { if (cur != null && cur.uPaint >= 0) GL20.glUniform1f(cur.uPaint, mode); }

    private static boolean envAnim;
    static int atlas;                  // GL id of the game's terrain atlas (set every frame by the mod)

    /**
     * The batch about to be drawn belongs to an animated texture (a, see DBAnim) or not (null): it gets the colour gain that follows the game's animation, at every distance (also a still
     * texture, lava with animateLava=false). The live tile itself is sampled only if the animation is on, within the high detail radius. The gain can be up to 2, more than a colour holds,
     * so the vertex tint is half of it and the texture stage (fixed function) or the ring shader doubles it.
     */
    static void anim(DBAnim.A a) { anim(a, false); }

    /**
     * As anim(a), for a batch whose vertex colour holds only half of its colour (half: the translucent water, drawn with halved() as well): the gain is doubled and the live tile's brightness
     * too, so that the animated texture is as bright as a vertex colour that holds all of it.
     */
    static void anim(DBAnim.A a, boolean half) {
        if (cur == null) return;
        final float k = half ? 2f : 1f;
        if (a != null && a.ok) {
            GL20.glUniform3f(cur.uTint, a.tr * k, a.tg * k, a.tb * k);
            if (cur == ringP) {
                GL20.glUniform1f(cur.uScale, 2f);
                if (cur.uVk >= 0) GL20.glUniform1f(cur.uVk, k);
                if (a.animate && atlas > 0 && mod_DistantBeta.highDetailRadius > 0 && a.tilePx > 0) {     // the game's live tile in the zone around the game's render area
                    GL13.glActiveTexture(33986);
                    GL11.glBindTexture(3553, atlas);
                    GL13.glActiveTexture(33984);
                    final int t = a.tile;
                    GL20.glUniform4f(cur.uLiveT, (t & 15) / 16f, (t >> 4) / 16f, 1f / 16f, a.tilePx);
                    GL20.glUniform3f(cur.uLiveM, a.grey ? 1f : 0f, a.alpha ? 1f : 0f, a.norm);
                    GL20.glUniform1f(cur.uLiveOn, 1f);
                } else GL20.glUniform1f(cur.uLiveOn, 0f);
            }
            else if (!envAnim) { scaleStage(true); envAnim = true; }
        } else {
            GL20.glUniform3f(cur.uTint, 1f, 1f, 1f);
            if (cur == ringP) { GL20.glUniform1f(cur.uScale, 1f); GL20.glUniform1f(cur.uLiveOn, 0f); }
            else if (envAnim) { scaleStage(false); envAnim = false; }
        }
    }

    /**
     * The batch about to be drawn is translucent water or ice (the game's own tile with the colour and opacity of every pixel, DBTextures.glIdT; the vertex colour is only the light): nothing is
     * doubled or tinted. The live water tile (a, null for ice or when the animation is off) is used as it is, its colour and its opacity, within the high detail radius.
     */
    static void animTrans(DBAnim.A a) {
        if (cur == null) return;
        GL20.glUniform3f(cur.uTint, 1f, 1f, 1f);
        if (cur == ringP) {
            GL20.glUniform1f(cur.uScale, 1f);
            if (cur.uVk >= 0) GL20.glUniform1f(cur.uVk, 1f);
            if (a != null && a.ok && a.animate && atlas > 0 && mod_DistantBeta.highDetailRadius > 0 && a.tilePx > 0) {
                GL13.glActiveTexture(33986);
                GL11.glBindTexture(3553, atlas);
                GL13.glActiveTexture(33984);
                final int t = a.tile;
                GL20.glUniform4f(cur.uLiveT, (t & 15) / 16f, (t >> 4) / 16f, 1f / 16f, a.tilePx);
                GL20.glUniform3f(cur.uLiveM, 0f, 1f, 1f);                     // the live tile's colour (not only its brightness) and its opacity
                GL20.glUniform1f(cur.uLiveOn, 1f);
            } else GL20.glUniform1f(cur.uLiveOn, 0f);
        } else if (envAnim) { scaleStage(false); envAnim = false; }
    }

    /** Fixed-function texture stage: texture x vertex colour x 2 (GL_COMBINE with RGB scale 2) or back to plain MODULATE. */
    static void scaleStage(boolean on) {
        if (on) {
            GL11.glTexEnvi(8960, 8704, 34160);        // GL_COMBINE: texture x colour, RGB scale 2
            GL11.glTexEnvi(8960, 34161, 8448);        // combine RGB = MODULATE
            GL11.glTexEnvi(8960, 34176, 5890);        // source 0 = texture
            GL11.glTexEnvi(8960, 34192, 768);
            GL11.glTexEnvi(8960, 34177, 34167);       // source 1 = the vertex colour
            GL11.glTexEnvi(8960, 34193, 768);
            GL11.glTexEnvf(8960, 34163, 2.0f);        // RGB scale
        } else {
            GL11.glTexEnvf(8960, 34163, 1.0f);
            GL11.glTexEnvi(8960, 8704, 8448);         // back to MODULATE
        }
    }

    /**
     * Call right after anim(null) for a batch of textured ice: the mesh holds half of the ice's colour (the brightness pattern's scale of up to 2 does not fit a vertex colour that is already
     * bright) and this puts the other half back, after the texture: the ring shader's uScale, or the texture stage.
     */
    static void halved() {
        if (cur == null) return;
        if (cur == ringP) GL20.glUniform1f(cur.uScale, 2f);
        else if (!envAnim) { scaleStage(true); envAnim = true; }
    }

    static void setBright(float bright) { GL20.glUniform1f(cur.uBright, bright); }

    /**
     * The block light pass follows: the vertex shader keeps, per vertex, what the block light has over the sky light there (sky = the daylight brightness of this time of day). In the Nether
     * (old = true) the sky part is a constant for every place: the block light is simply faded by 1 - sky like before.
     */
    static void glowPass(float sky, boolean old) { GL20.glUniform1f(cur.uBright, 1f); GL20.glUniform1f(cur.uSky, sky); GL20.glUniform1f(cur.uOld, old ? 1f : 0f); }

    /** The normal pass again (after a glowPass in the middle of a frame: the block light of the translucent water and ice is added between the translucent passes). */
    static void normalPass(float bright) { GL20.glUniform1f(cur.uBright, bright); GL20.glUniform1f(cur.uSky, -1f); GL20.glUniform1f(cur.uOld, 0f); }

    static void end() {
        GL20.glUseProgram(0); GL15.glBindBuffer(34962, 0);
        GL11.glFogi(FOG_COORD_SRC, FOG_DEPTH);                          // the game's setting again (fragment depth)
    }
    private static final int FOG_COORD_SRC = 33872, FOG_COORD = 33873, FOG_DEPTH = 33874;

    /** Per tile: camera and render area relative to the tile origin. */
    static void tile(DBTile t, DBTile.Sq sq, double camX, double camY, double camZ) {
        final float cx = (float) (camX - t.ox), cz = (float) (camZ - t.oz);
        final float x0 = (float) (sq.wx0 - t.ox), x1 = (float) (sq.wx1 - t.ox), z0 = (float) (sq.wz0 - t.oz), z1 = (float) (sq.wz1 - t.oz);
        GL20.glUniform3f(cur.uCam, cx, (float) camY, cz);
        GL20.glUniform4f(cur.uWin, x0, x1, z0, z1);
        GL20.glUniform1f(cur.uCamIn, (cx > x0 && cx < x1 && cz > z0 && cz < z1) ? 1f : 0f);
    }
}
