package org.lwjgl.opengl;
public class GL20 {
 public static final int GL_VERTEX_SHADER = 35633, GL_FRAGMENT_SHADER = 35632, GL_COMPILE_STATUS = 35713, GL_LINK_STATUS = 35714;
 public static native int glCreateShader(int type);
 public static native void glShaderSource(int shader, CharSequence src);
 public static native void glCompileShader(int shader);
 public static native int glGetShader(int shader, int pname);
 public static native String glGetShaderInfoLog(int shader, int maxLen);
 public static native int glCreateProgram();
 public static native void glAttachShader(int program, int shader);
 public static native void glLinkProgram(int program);
 public static native int glGetProgram(int program, int pname);
 public static native String glGetProgramInfoLog(int program, int maxLen);
 public static native void glUseProgram(int program);
 public static native int glGetUniformLocation(int program, CharSequence name);
 public static native void glUniform1f(int loc, float v);
 public static native void glUniform3f(int loc, float a, float b, float c);
 public static native void glUniform4f(int loc, float a, float b, float c, float d);
 public static native void glUniform1i(int loc, int v);
 public static native void glUniform1(int loc, java.nio.FloatBuffer v);
 public static native void glUniform2f(int loc, float a, float b);
 public static native void glUniformMatrix3(int loc, boolean transpose, java.nio.FloatBuffer m);
 public static native void glDeleteShader(int shader);
 public static native void glDeleteProgram(int program);
}
