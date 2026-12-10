import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Tiny software rasteriser for DBMesh (quads, z-buffer, perspective-correct UVs, nearest texturing). */
public class Soft {
    final int W, H;
    final float[] zb;
    final int[] img;
    Soft(int w, int h) { W = w; H = h; zb = new float[w * h]; img = new int[w * h]; }

    void clear(int sky) {
        java.util.Arrays.fill(zb, Float.MAX_VALUE);
        for (int y = 0; y < H; y++) {
            float t = y / (float) H;
            int r = (int) (((sky >> 16) & 255) * (1 - 0.35f * t) + 255 * 0.35f * t);
            int g = (int) (((sky >> 8) & 255) * (1 - 0.35f * t) + 255 * 0.35f * t);
            int b = (int) ((sky & 255) * (1 - 0.35f * t) + 255 * 0.35f * t);
            for (int x = 0; x < W; x++) img[y * W + x] = (r << 16) | (g << 8) | b;
        }
    }

    void render(DBMesh m, DBTextures tex, double cx, double cy, double cz, double yaw, double pitch, double fovDeg, float fogNear, float fogFar) {
        double fx = Math.sin(yaw) * Math.cos(pitch), fy = Math.sin(pitch), fz = -Math.cos(yaw) * Math.cos(pitch);
        double rx = Math.cos(yaw), ry = 0, rz = Math.sin(yaw);
        double ux = ry * fz - rz * fy, uy = rz * fx - rx * fz, uz = rx * fy - ry * fx;
        double f = 1.0 / Math.tan(Math.toRadians(fovDeg) / 2) * (H / 2.0);
        for (int b = 0; b < m.nb; b++) {
            if (m.bGlow != null && m.bGlow[b]) continue;
            int type = m.bType[b], tier = m.bTier[b];
            int[] tp = type >= 0 && tex != null ? tex.px[type][tier] : null;
            int tw = tp == null ? 0 : (int) Math.round(Math.sqrt(tp.length));
            int start = m.bStart[b], cnt = m.bCount[b];
            for (int q = start; q < start + cnt; q += 4) {
                // subdivide big quads so the ones crossing the camera plane are clipped per sub-quad
                int N = 12;
                for (int gi = 0; gi < N; gi++) for (int gj = 0; gj < N; gj++) {
                    float[] sx = new float[4], sy = new float[4], sw = new float[4], su = new float[4], sv = new float[4];
                    int[] c = new int[4];
                    boolean ok = true;
                    for (int k = 0; k < 4; k++) {
                        double a = (gi + ((k == 2 || k == 3) ? 1 : 0)) / (double) N, bq = (gj + ((k == 1 || k == 2) ? 1 : 0)) / (double) N;
                        // corners 0..3 form the quad loop; bilinear in (a along 0->3 edge, bq along 0->1 edge)
                        double[] wxyz = new double[3], uvv = new double[2], cc = new double[3];
                        for (int d = 0; d < 3; d++) {
                            double p0 = m.src[(q) * 3 + d], p1 = m.src[(q + 1) * 3 + d], p2 = m.src[(q + 2) * 3 + d], p3 = m.src[(q + 3) * 3 + d];
                            wxyz[d] = p0 * (1 - a) * (1 - bq) + p3 * a * (1 - bq) + p1 * (1 - a) * bq + p2 * a * bq;
                        }
                        for (int d = 0; d < 2; d++) {
                            double p0 = m.uv.get(q * 2 + d), p1 = m.uv.get((q + 1) * 2 + d), p2 = m.uv.get((q + 2) * 2 + d), p3 = m.uv.get((q + 3) * 2 + d);
                            uvv[d] = p0 * (1 - a) * (1 - bq) + p3 * a * (1 - bq) + p1 * (1 - a) * bq + p2 * a * bq;
                        }
                        double wx = wxyz[0] + m.ox - cx, wy = wxyz[1] - cy, wz = wxyz[2] + m.oz - cz;
                        double zc = wx * fx + wy * fy + wz * fz;
                        if (zc < 0.3) { ok = false; break; }
                        double xc = wx * rx + wy * ry + wz * rz, yc = wx * ux + wy * uy + wz * uz;
                        sx[k] = (float) (W / 2.0 + xc / zc * f);
                        sy[k] = (float) (H / 2.0 - yc / zc * f);
                        sw[k] = (float) (1.0 / zc);
                        su[k] = (float) (uvv[0] * sw[k]);
                        sv[k] = (float) (uvv[1] * sw[k]);
                        c[k] = ((m.col.get(q * 4) & 255) << 16) | ((m.col.get(q * 4 + 1) & 255) << 8) | (m.col.get(q * 4 + 2) & 255);
                    }
                    if (!ok) continue;
                    tri(sx, sy, sw, su, sv, c, 0, 1, 2, tp, tw, fogNear, fogFar);
                    tri(sx, sy, sw, su, sv, c, 0, 2, 3, tp, tw, fogNear, fogFar);
                }
            }
        }
    }

    void tri(float[] sx, float[] sy, float[] sw, float[] su, float[] sv, int[] c, int a, int b, int d, int[] tp, int tw, float fn, float ff) {
        float x0 = sx[a], y0 = sy[a], x1 = sx[b], y1 = sy[b], x2 = sx[d], y2 = sy[d];
        float den = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (Math.abs(den) < 1e-9f) return;
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(W - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(H - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5f, py = y + 0.5f;
                float l0 = ((y1 - y2) * (px - x2) + (x2 - x1) * (py - y2)) / den;
                float l1 = ((y2 - y0) * (px - x2) + (x0 - x2) * (py - y2)) / den;
                float l2 = 1 - l0 - l1;
                if (l0 < -1e-4f || l1 < -1e-4f || l2 < -1e-4f) continue;
                float w = l0 * sw[a] + l1 * sw[b] + l2 * sw[d];
                float z = 1.0f / w;
                int idx = y * W + x;
                if (z >= zb[idx]) continue;
                float oz0 = zb[idx];
                zb[idx] = z;
                int rgb;
                int vc = (int) (l0 * ((c[a] >> 16) & 255) + l1 * ((c[b] >> 16) & 255) + l2 * ((c[d] >> 16) & 255)) << 16
                    | (int) (l0 * ((c[a] >> 8) & 255) + l1 * ((c[b] >> 8) & 255) + l2 * ((c[d] >> 8) & 255)) << 8
                    | (int) (l0 * (c[a] & 255) + l1 * (c[b] & 255) + l2 * (c[d] & 255));
                if (tp != null) {
                    float u = (l0 * su[a] + l1 * su[b] + l2 * su[d]) / w, v = (l0 * sv[a] + l1 * sv[b] + l2 * sv[d]) / w;
                    u -= (float) Math.floor(u); v -= (float) Math.floor(v);
                    int t = tp[Math.min(tw - 1, (int) (v * tw)) * tw + Math.min(tw - 1, (int) (u * tw))];
                    if ((t >>> 24) < 128) { zb[idx] = oz0; continue; }
                    int r = ((t >> 16) & 255) * ((vc >> 16) & 255) / 255, g = ((t >> 8) & 255) * ((vc >> 8) & 255) / 255, bl = (t & 255) * (vc & 255) / 255;
                    rgb = (r << 16) | (g << 8) | bl;
                } else rgb = vc;
                if (ff > fn) {
                    float fg = Math.max(0, Math.min(1, (z - fn) / (ff - fn)));
                    int r = (int) (((rgb >> 16) & 255) * (1 - fg) + 200 * fg), g = (int) (((rgb >> 8) & 255) * (1 - fg) + 215 * fg), bl = (int) ((rgb & 255) * (1 - fg) + 255 * fg);
                    rgb = (r << 16) | (g << 8) | bl;
                }
                img[idx] = rgb;
            }
        }
    }

    void save(String path) throws Exception {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        bi.setRGB(0, 0, W, H, img, 0, W);
        ImageIO.write(bi, "png", new File(path));
    }
}
