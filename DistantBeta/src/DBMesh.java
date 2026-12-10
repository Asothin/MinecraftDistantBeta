import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * LOD mesh. Vertices are stored in world space (relative to ox/oz) grouped into batches that share
 * one texture (type + resolution tier). Distances beyond R are "squeezed" along the view ray so
 * the far terrain fits inside the vanilla far plane. The squeeze is recomputed in slices: with
 * frames = N each frame refreshes 1/N of the vertices; in between the mesh is simply translated
 * with the camera, so it never swims.
 */
final class DBMesh {
    float[] src;        // unsqueezed world-space positions (x-ox, y, z-oz)
    float[] tmp;        // squeezed positions
    FloatBuffer pos;    // direct buffers handed to GL
    FloatBuffer uv;
    ByteBuffer col;
    int count;          // vertex count
    int nb;             // batches
    int[] bStart, bCount, bType, bTier;   // bType < 0 = untextured
    byte[] bTrans;                        // 1 = translucent water, 2 = translucent ice (offline tests: the merged mesh of the tiles)
    boolean[] bGlow;                      // additive block-light pass (drawn after the normal batches)
    double ox, oz;
    float fogEnd;       // fog end in squeezed units
    float R, c;         // squeeze: distances beyond R are compressed by factor c
    // The game's own chunks end at the edge of this block rectangle (relative to ox/oz). Along every view ray the
    // squeeze starts where the ray leaves it, so distant terrain is always BEHIND everything the game draws, and it
    // is compressed just enough to stay inside the far plane (farLim). The depth buffer mapping is never changed.
    float wx0, wz0, wx1, wz1, farLim, dmax;
    private boolean primed;
    private int slice;

    /** cx,cy,cz = camera relative to (ox,0,oz). Outputs positions relative to (ox,0,oz). */
    void update(float cx, float cy, float cz, int frames) {
        int from, to;
        if (!primed || frames <= 1) {
            from = 0; to = count; slice = 0; primed = true;
        } else {
            int per = (count + frames - 1) / frames;
            from = slice * per;
            to = Math.min(count, from + per);
            slice = (slice + 1) % frames;
            if (from >= to) return;
        }
        final float[] s = src, o = tmp;
        final float r = R, k0 = c, x0 = wx0, x1 = wx1, z0 = wz0, z1 = wz1, fl = farLim, dm = dmax;
        final boolean camIn = cx > x0 && cx < x1 && cz > z0 && cz < z1;
        for (int i = from * 3, n = to * 3; i < n; i += 3) {
            float dx = s[i] - cx, dy = s[i + 1] - cy, dz = s[i + 2] - cz;
            float d2 = dx * dx + dy * dy + dz * dz;
            float rv, k;
            if (camIn) {
                float t = 1e30f;
                if (dx > 1e-6f) t = (x1 - cx) / dx; else if (dx < -1e-6f) t = (x0 - cx) / dx;
                if (dz > 1e-6f) { float tz = (z1 - cz) / dz; if (tz < t) t = tz; }
                else if (dz < -1e-6f) { float tz = (z0 - cz) / dz; if (tz < t) t = tz; }
                if (t >= 1.0f) { o[i] = s[i]; o[i + 1] = s[i + 1]; o[i + 2] = s[i + 2]; continue; }
                rv = t * (float) Math.sqrt(d2);
                k = dm <= rv ? 1.0f : (fl - rv) / (dm - rv);
                if (k > 1.0f) k = 1.0f; else if (k < 0.01f) k = 0.01f;
            } else {
                rv = r; k = k0;
            }
            if (d2 > rv * rv) {
                float d = (float) Math.sqrt(d2);
                float sc = (rv + (d - rv) * k) / d;
                o[i] = cx + dx * sc; o[i + 1] = cy + dy * sc; o[i + 2] = cz + dz * sc;
            } else {
                o[i] = s[i]; o[i + 1] = s[i + 1]; o[i + 2] = s[i + 2];
            }
        }
        pos.position(from * 3);
        pos.put(o, from * 3, (to - from) * 3);
        pos.position(0);
    }
}
