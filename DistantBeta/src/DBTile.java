import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayDeque;
import java.util.HashMap;

/**
 * The distant terrain of one tile (a TILE x TILE block square = 4 x 4 chunks), built by the worker thread and drawn
 * by the render thread. Vertices are in world space relative to the tile origin (ox, oz), grouped into batches that
 * share one texture (type + resolution tier). The far-plane squeeze is applied per tile: the worker squeezes a new
 * tile for the player's position when it builds it, and the render thread refreshes the tiles in slices.
 */
final class DBTile {
    static final int SHIFT = 6, SIZE = 1 << SHIFT;           // 64 x 64 blocks
    static volatile boolean gpu;                               // GPU squeeze: tiles keep raw positions and live in vertex buffers
    static final DBTile REMOVED = new DBTile();               // marker handed to the render thread: the tile is gone

    /** Squeeze parameters (see DBMesh): everything beyond the game's own chunks is compressed into the far plane. */
    static final class Sq {
        float wx0, wz0, wx1, wz1;        // absolute block rectangle drawn by the game
        float R, c;                       // used when the camera is outside that rectangle
        float farLim, dmax, fogEnd;
        float far;

        static Sq compute(double mx, double mz, int[] win, float vr, int radius) {
            Sq p = new Sq();
            double cdx = Math.max(Math.abs(win[0] - mx), Math.abs(win[2] - mx));
            double cdz = Math.max(Math.abs(win[1] - mz), Math.abs(win[3] - mz));
            p.R = (float) Math.sqrt(cdx * cdx + cdz * cdz) + 16f;
            // the far plane the projection really has: the far plane patch may have raised it (disableFarPlane, farPlaneDistanceModifier, farPlaneFloor).
            // Squeezing into the game's own, smaller far plane would crush the depth of the distant terrain (the higher the camera, the more) and make its surfaces fight for the depth buffer.
            p.far = Math.max(2.0f * vr, DBFarPlane.patched ? DBFarPlane.actualFar : 0f);
            p.dmax = radius + 24f;
            float raw = p.dmax <= p.R ? 1f : (0.97f * p.far - p.R) / (p.dmax - p.R);
            p.c = Math.max(0.01f, Math.min(1.0f, raw));
            p.farLim = 0.97f * p.far;
            p.wx0 = win[0]; p.wz0 = win[1]; p.wx1 = win[2]; p.wz1 = win[3];
            double winHalf = Math.max(Math.max(mx - win[0], win[2] - mx), Math.max(mz - win[1], win[3] - mz));
            float axisR = (float) winHalf;                                  // fog end in squeezed units, measured along an axis
            float axisC = p.dmax <= axisR ? 1f : Math.max(0.01f, Math.min(1f, (p.farLim - axisR) / (p.dmax - axisR)));
            p.fogEnd = radius <= axisR ? radius : axisR + (radius - axisR) * axisC;
            return p;
        }
    }

    // ---- reusable buffers (several MB per rebuild would otherwise be garbage the JVM has to collect)
    static final class Bufs {
        int cap; float[] src; FloatBuffer pos, uv; ByteBuffer col;
    }
    private static final HashMap<Integer, ArrayDeque<Bufs>> pool = new HashMap<Integer, ArrayDeque<Bufs>>();
    private static int pooled;

    static Bufs acquire(int n) {
        final int cap = (n + 4095) & ~4095;
        synchronized (pool) {
            ArrayDeque<Bufs> q = pool.get(Integer.valueOf(cap));
            if (q != null && !q.isEmpty()) {
                Bufs b = q.pop(); pooled--;
                b.pos.clear(); b.uv.clear(); b.col.clear();
                return b;
            }
        }
        Bufs b = new Bufs();
        b.cap = cap;
        b.src = new float[cap * 3];
        b.pos = ByteBuffer.allocateDirect(cap * 12).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.uv = ByteBuffer.allocateDirect(cap * 8).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.col = ByteBuffer.allocateDirect(cap * 4).order(ByteOrder.nativeOrder());
        return b;
    }

    private static void give(Bufs b) {
        synchronized (pool) {
            if (pooled >= 96) return;                                   // enough spares: let the rest be collected
            Integer k = Integer.valueOf(b.cap);
            ArrayDeque<Bufs> q = pool.get(k);
            if (q == null) { q = new ArrayDeque<Bufs>(); pool.put(k, q); }
            q.push(b); pooled++;
        }
    }

    // ---- data
    /** The translucent kind of batch b: 0 none, 1 water, 2 ice. */
    int trans(int b) { return bTrans == null ? 0 : bTrans[b]; }

    long key;
    int tx, tz;
    double ox, oz;
    int count, nb;
    float bx0 = 0, bx1 = SIZE, by0 = 0, by1 = 128, bz0 = 0, bz1 = SIZE;      // bounding box of the vertices, relative to (ox, 0, oz): used to cull tiles outside the view
    int[] bId, bStart, bCount, bType, bTier;      // bId = index of the batch in the mesher (for merging)
    boolean[] bGlow;
    byte[] bTrans;                                // 0 = a normal or additive batch, 1 = translucent water, 2 = translucent ice (drawn after the opaque batches, water before ice); null = none
    int vbo;                                      // vertex buffer holding positions, uvs and colours (GPU mode)
    boolean liquid;                               // contains water or ice (their colour depends on the measured look)
    boolean hasTrans;                             // has translucent batches (bTrans)
    double sortD;                                 // render thread: squared distance to the camera (the translucent tiles are drawn far to near)
    Bufs bufs;
    float[] src;
    FloatBuffer pos, uv;
    ByteBuffer col;
    // render-thread squeeze state is only the buffers themselves

    /** GPU mode: raw (unsqueezed) positions, ready for upload. */
    void fillRaw() {
        pos.clear();
        pos.put(src, 0, count * 3);
        pos.position(0);
    }

    /** Render thread: moves the vertex data into a vertex buffer and gives the CPU copies back. */
    void upload() {
        vbo = org.lwjgl.opengl.GL15.glGenBuffers();
        org.lwjgl.opengl.GL15.glBindBuffer(34962, vbo);
        org.lwjgl.opengl.GL15.glBufferData(34962, (long) count * 24, 35044);
        pos.position(0); pos.limit(count * 3);
        org.lwjgl.opengl.GL15.glBufferSubData(34962, 0L, pos);
        org.lwjgl.opengl.GL15.glBufferSubData(34962, (long) count * 12, uv);
        org.lwjgl.opengl.GL15.glBufferSubData(34962, (long) count * 20, col);
        org.lwjgl.opengl.GL15.glBindBuffer(34962, 0);
        if (bufs != null) { Bufs b = bufs; bufs = null; src = null; pos = null; uv = null; col = null; give(b); }
    }

    void release() {
        if (vbo != 0) { org.lwjgl.opengl.GL15.glDeleteBuffers(vbo); vbo = 0; }
        if (bufs != null) { Bufs b = bufs; bufs = null; src = null; pos = null; uv = null; col = null; give(b); }
    }

    private final float[] scratch = new float[3 * 4096];

    /** Squeezes every vertex for the camera (absolute position) into pos. */
    void squeeze(Sq p, double camX, double camY, double camZ) {
        final float cx = (float) (camX - ox), cy = (float) camY, cz = (float) (camZ - oz);
        final float x0 = (float) (p.wx0 - ox), x1 = (float) (p.wx1 - ox), z0 = (float) (p.wz0 - oz), z1 = (float) (p.wz1 - oz);
        final boolean camIn = cx > x0 && cx < x1 && cz > z0 && cz < z1;
        final float[] s = src, o = scratch;
        final float r = p.R, k0 = p.c, fl = p.farLim, dm = p.dmax;
        for (int blk = 0; blk < count; blk += 4096) {
            final int end = Math.min(count, blk + 4096);
            for (int i = blk * 3, n = end * 3, j = 0; i < n; i += 3, j += 3) {
                float dx = s[i] - cx, dy = s[i + 1] - cy, dz = s[i + 2] - cz;
                float d2 = dx * dx + dy * dy + dz * dz;
                float rv, k;
                if (camIn) {
                    float t = 1e30f;
                    if (dx > 1e-6f) t = (x1 - cx) / dx; else if (dx < -1e-6f) t = (x0 - cx) / dx;
                    if (dz > 1e-6f) { float tz = (z1 - cz) / dz; if (tz < t) t = tz; }
                    else if (dz < -1e-6f) { float tz = (z0 - cz) / dz; if (tz < t) t = tz; }
                    if (t >= 1.0f) { o[j] = s[i]; o[j + 1] = s[i + 1]; o[j + 2] = s[i + 2]; continue; }
                    rv = t * (float) Math.sqrt(d2);
                    k = dm <= rv ? 1.0f : (fl - rv) / (dm - rv);
                    if (k > 1.0f) k = 1.0f; else if (k < 0.01f) k = 0.01f;
                } else {
                    rv = r; k = k0;
                }
                if (d2 > rv * rv) {
                    float d = (float) Math.sqrt(d2);
                    float sc = (rv + (d - rv) * k) / d;
                    o[j] = cx + dx * sc; o[j + 1] = cy + dy * sc; o[j + 2] = cz + dz * sc;
                } else {
                    o[j] = s[i]; o[j + 1] = s[i + 1]; o[j + 2] = s[i + 2];
                }
            }
            pos.position(blk * 3);
            pos.put(o, 0, (end - blk) * 3);
        }
        pos.position(0);
    }
}
