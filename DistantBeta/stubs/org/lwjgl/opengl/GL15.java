package org.lwjgl.opengl;
import java.nio.*;
public class GL15 {
 public static native int glGenBuffers(); public static native void glDeleteBuffers(int id);
 public static native void glBindBuffer(int target,int id);
 public static native void glBufferData(int target, long size, int usage);
 public static native void glBufferData(int target, FloatBuffer data, int usage);
 public static native void glBufferData(int target, ByteBuffer data, int usage);
 public static native void glBufferSubData(int target, long offset, FloatBuffer data);
 public static native void glBufferSubData(int target, long offset, ByteBuffer data);
}
