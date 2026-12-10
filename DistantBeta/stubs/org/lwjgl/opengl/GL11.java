package org.lwjgl.opengl;
import java.nio.*;
/** Compile-time stub of the LWJGL 2 calls DistantBeta uses (the real classes come from the game). */
public class GL11 {
 public static native int glGetError();
 public static native void glCopyTexSubImage2D(int target,int level,int xo,int yo,int x,int y,int w,int h);
 public static native void glClear(int mask);
 public static native void glGetInteger(int p, IntBuffer b);
 public static native void glBegin(int m); public static native void glVertex3f(float x,float y,float z); public static native void glEnd();
 public static native void glDeleteTextures(int id);
 public static native void glPushAttrib(int m); public static native void glPopAttrib();
 public static native void glPushClientAttrib(int m); public static native void glPopClientAttrib();
 public static native void glMatrixMode(int m); public static native void glPushMatrix(); public static native void glPopMatrix();
public static native void glLoadMatrix(java.nio.FloatBuffer b);
 public static native void glLoadIdentity(); public static native void glTranslated(double x,double y,double z);
 public static native void glAlphaFunc(int f, float r);
    public static native void glEnable(int c); public static native void glDisable(int c);
 public static native boolean glIsEnabled(int c);
 public static native void glDepthMask(boolean b); public static native void glDepthFunc(int f);
public static native void glBlendFunc(int a, int b); public static native void glCullFace(int mode); public static native void glFrontFace(int mode);
 public static native void glFogi(int p,int v); public static native void glFogf(int p,float v);
 public static native void glFog(int p, FloatBuffer b); public static native void glGetFloat(int p, FloatBuffer b);
 public static native void glLightModel(int p, FloatBuffer b); public static native void glColorMaterial(int f,int m);
 public static native void glEnableClientState(int c); public static native void glDisableClientState(int c);
 public static native void glVertexPointer(int size,int stride,FloatBuffer p);
 public static native void glColorPointer(int size,boolean unsigned,int stride,ByteBuffer p);
 public static native void glTexCoordPointer(int size,int stride,FloatBuffer p);
 public static native void glVertexPointer(int size,int type,int stride,long off);
 public static native void glColorPointer(int size,int type,int stride,long off);
 public static native void glTexCoordPointer(int size,int type,int stride,long off);
 public static native void glDrawArrays(int mode,int first,int count);
 public static native void glColor4f(float r,float g,float b,float a);
 public static native int glGenTextures(); public static native void glBindTexture(int t,int id);
 public static native void glTexParameteri(int t,int p,int v);
 public static native void glTexImage2D(int target,int level,int internalformat,int width,int height,int border,int format,int type,ByteBuffer pixels);
    public static void glTexSubImage2D(int a, int b, int c, int d, int e, int f, int g, int h, java.nio.ByteBuffer p) { }
    public static void glTranslatef(float a, float b, float c) { }
    public static void glScalef(float a, float b, float c) { }
    public static void glColorMask(boolean a, boolean b, boolean c, boolean d) { }
    public static void glPolygonOffset(float a, float b) { }
 public static native void glGetTexImage(int target,int level,int format,int type,ByteBuffer pixels);
 public static native int glGetTexLevelParameteri(int target,int level,int pname);
 public static native void glTexEnvi(int target, int pname, int param);
 public static native void glTexEnvf(int target, int pname, float param);
}
