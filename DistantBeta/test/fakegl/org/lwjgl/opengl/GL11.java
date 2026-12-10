package org.lwjgl.opengl;

import java.nio.FloatBuffer;
import java.util.*;

/** A recording stand-in for the GL calls DBFog makes, for FogHookTest only (put in front of the real stubs on the class path). */
public class GL11 {
    public static final Map<Integer, Float> state = new HashMap<Integer, Float>();     // glGetFloat of a parameter
    public static final List<String> calls = new ArrayList<String>();
    public static void reset() { state.clear(); calls.clear(); drawStates.clear(); texLevels.clear(); texBytes.clear(); }
    public static void glGetFloat(int p, FloatBuffer b) { final Float v = state.get(Integer.valueOf(p)); b.put(0, v == null ? 0f : v.floatValue()); }
    public static void glFogf(int p, float v) { calls.add("fogf " + p + " " + v); state.put(Integer.valueOf(p), Float.valueOf(v)); }
    public static void glEnable(int c) { calls.add("enable " + c); }
    public static void glDisable(int c) { calls.add("disable " + c); }
    public static void glBindTexture(int t, int id) { calls.add("bind " + t + " " + id); }
    public static void glTexEnvi(int t, int p, int v) { calls.add("texenvi " + p + " " + v); }
    public static void glTexEnvf(int t, int p, float v) { calls.add("texenvf " + p + " " + v); }
    // drawTiles (TransGpuTest)
    public static int alphaLoc = -1;                    // the uniform location of uAlpha: every draw records the value it holds
    public static void glPushMatrix() { }
    public static void glPopMatrix() { }
    public static void glTranslatef(float a, float b, float c) { }
    public static void glScalef(float a, float b, float c) { }
    public static void glTranslated(double x, double y, double z) { calls.add("translate " + x + " " + z); }
    public static void glVertexPointer(int n, int type, int stride, long off) { }
    public static void glColorPointer(int n, int type, int stride, long off) { }
    public static void glTexCoordPointer(int n, int type, int stride, long off) { }
    public static void glAlphaFunc(int f, float r) { }
    public static final Map<String, Integer> watch = new LinkedHashMap<String, Integer>();     // uniform name -> location: every draw records their values
    public static final List<Map<String, String>> drawStates = new ArrayList<Map<String, String>>();
    public static void glCullFace(int mode) { calls.add("cullface " + mode); }
    public static void glFrontFace(int mode) { calls.add("frontface " + mode); }
    public static void glBlendFunc(int a, int b) { calls.add("blend " + a + " " + b); }
    public static void glFog(int p, java.nio.FloatBuffer b) { calls.add("fogv " + p + " " + b.get(0) + " " + b.get(1) + " " + b.get(2)); }
    public static void glDepthMask(boolean on) { calls.add("depthmask " + on); }
    public static void glDepthFunc(int f) { calls.add("depthfunc " + f); }
    // textures (TransTexTest): ids start at 100; every upload is recorded as "teximage <level> <size> r,g,b,a" (the first pixel)
    public static int nextTex = 100;
    public static int glGenTextures() { calls.add("gentex"); return nextTex++; }
    public static void glDeleteTextures(int id) { calls.add("deltex " + id); }
    public static void glTexParameteri(int t, int p, int v) { calls.add("texparam " + p + " " + v); }
    /** Every uploaded level since the last reset: {level, width} and its RGBA bytes. */
    public static final java.util.List<int[]> texLevels = new java.util.ArrayList<int[]>();
    public static final java.util.List<byte[]> texBytes = new java.util.ArrayList<byte[]>();
    public static void glTexImage2D(int target, int level, int internal, int w, int h, int border, int fmt, int type, java.nio.ByteBuffer pix) {
        if (pix != null) { final byte[] b = new byte[pix.remaining()]; pix.duplicate().get(b); texLevels.add(new int[] {level, w}); texBytes.add(b); }
        calls.add("teximage " + level + " " + w + " " + (pix == null ? "-" : ((pix.get(0) & 255) + "," + (pix.get(1) & 255) + "," + (pix.get(2) & 255) + "," + (pix.get(3) & 255))));
    }
    public static void glColorMask(boolean r, boolean g, boolean b, boolean a) { calls.add("colormask " + r + " " + g + " " + b + " " + a); }
    public static void glDrawArrays(int mode, int first, int count) {
        final float[] a = alphaLoc >= 0 ? GL20.uniforms.get(Integer.valueOf(alphaLoc)) : null;
        calls.add("draw " + first + " " + count + " a=" + (a == null ? "?" : String.valueOf(a[0])));
        final Map<String, String> st = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Integer> e : watch.entrySet()) { final float[] v = GL20.uniforms.get(e.getValue()); st.put(e.getKey(), v == null ? "?" : String.valueOf(v[0])); }
        drawStates.add(st);
    }
}
