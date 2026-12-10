package org.lwjgl.opengl;

/** A no-op stand-in for the buffer binding drawTiles makes (TransGpuTest only). */
public class GL15 {
    public static void glBindBuffer(int target, int id) { }
}
