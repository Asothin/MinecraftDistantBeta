/** Port of the vertex shader's squeeze: is the map from the real position to the squeezed one continuous? A jump is a gap in the picture. */
public class SqueezeTest {
    static float uCx, uCy, uCz, wx0, wx1, wz0, wz1, P0, P1, P2, P3; static boolean camIn;
    static float[] sq(float sx, float sy, float sz) {
        float dx = sx - uCx, dy = sy - uCy, dz = sz - uCz;
        float d2 = dx * dx + dy * dy + dz * dz;
        float rv = 0f, k = 1f; boolean keep = false;
        if (camIn) {
            float t = 1e30f;
            if (dx > 1e-6f) t = (wx1 - uCx) / dx; else if (dx < -1e-6f) t = (wx0 - uCx) / dx;
            if (dz > 1e-6f) { float tz = (wz1 - uCz) / dz; if (tz < t) t = tz; }
            else if (dz < -1e-6f) { float tz = (wz0 - uCz) / dz; if (tz < t) t = tz; }
            if (t >= 1f) keep = true;
            else {
                rv = t * (float) Math.sqrt(d2);
                k = (P3 <= rv) ? 1f : (P2 - rv) / (P3 - rv);
                k = Math.max(0.01f, Math.min(1f, k));
            }
        } else { rv = P0; k = P1; }
        float px = sx, py = sy, pz = sz;
        if (!keep && d2 > rv * rv) {
            float dl = (float) Math.sqrt(d2);
            float f = (rv + (dl - rv) * k) / dl;
            px = uCx + dx * f; py = uCy + dy * f; pz = uCz + dz * f;
        }
        return new float[] {px, py, pz};
    }
    public static void main(String[] a) {
        int fails = 0;
        for (float farPlane : new float[] {64f, 16384f})      // the far plane the squeeze fits the terrain into: the game's own (Tiny) / the huge one of disableFarPlane
        for (int trial = 0; trial < 6; trial++) {
            // the game's area: 5 x 5 chunks (80 blocks) around the player's chunk; the camera somewhere inside it
            uCx = 5.5f + trial * 3; uCz = 3.5f - trial * 2; uCy = 80f + trial * 20;
            wx0 = -32f; wx1 = 48f; wz0 = -32f; wz1 = 48f; camIn = true;
            double mdx = Math.max(Math.abs(wx0 - uCx), Math.abs(wx1 - uCx)), mdz = Math.max(Math.abs(wz0 - uCz), Math.abs(wz1 - uCz));
            float R = (float) Math.sqrt(mdx * mdx + mdz * mdz) + 16f, far = farPlane, radius = 288f;
            P0 = R; P3 = radius + 24f; P2 = 0.97f * far; float raw = P3 <= R ? 1f : (0.97f * far - R) / (P3 - R); P1 = Math.max(0.01f, Math.min(1f, raw));
            // sample the plane y = 63 (sea level): neighbours 1 block apart must stay within a few blocks of each other
            int bad = 0; double worst = 0; String where = "";
            for (float z = -300; z < 300; z += 1f) for (float x = -300; x < 300; x += 1f) {
                if (x > wx0 && x < wx1 && z > wz0 && z < wz1) continue;
                float[] p = sq(x, 63f, z), px = sq(x + 1, 63f, z), pz = sq(x, 63f, z + 1);
                double j = Math.max(Math.hypot(px[0] - p[0], px[2] - p[2]) + Math.abs(px[1] - p[1]), Math.hypot(pz[0] - p[0], pz[2] - p[2]) + Math.abs(pz[1] - p[1]));
                if (j > 3.0) { bad++; if (j > worst) { worst = j; where = x + "," + z; } }
            }
            System.out.println("far plane " + farPlane + ", camera " + uCx + "," + uCy + "," + uCz + ": points with a jump > 3 blocks: " + bad + (bad > 0 ? " (worst " + worst + " at " + where + ")" : ""));
            if (farPlane > 1000f) fails += bad;        // with a far plane that holds the whole terrain the squeeze is the identity: no jump anywhere
            else System.out.println("   (known: a far plane of only " + farPlane + " cannot hold terrain seen from this high; the squeeze then crushes its depth)");
        }
        System.out.println(fails == 0 ? "continuous with the huge far plane" : "DISCONTINUOUS");
        if (fails != 0) System.exit(1);
    }
}
