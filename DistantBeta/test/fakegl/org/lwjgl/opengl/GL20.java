package org.lwjgl.opengl;

import java.util.*;

/** A recording stand-in for the uniform calls DBGpu.anim makes, for AnimGpuTest only (in front of the real stubs on the class path). */
public class GL20 {
    public static final Map<Integer, float[]> uniforms = new HashMap<Integer, float[]>();      // location -> last value
    public static void reset() { uniforms.clear(); arrays.clear(); }
    public static final Map<Integer, float[]> arrays = new HashMap<Integer, float[]>();         // location -> the last array
    public static void glUniform1(int l, java.nio.FloatBuffer v) { final float[] a = new float[v.remaining()]; v.duplicate().get(a); arrays.put(Integer.valueOf(l), a); uniforms.put(Integer.valueOf(l), new float[] {a.length > 0 ? a[0] : 0f}); }
    public static void glUniform1f(int l, float a) { uniforms.put(Integer.valueOf(l), new float[] {a}); }
    public static void glUniform3f(int l, float a, float b, float c) { uniforms.put(Integer.valueOf(l), new float[] {a, b, c}); }
    public static void glUniform4f(int l, float a, float b, float c, float d) { uniforms.put(Integer.valueOf(l), new float[] {a, b, c, d}); }
}
