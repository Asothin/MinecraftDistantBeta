import java.io.File;
import java.lang.reflect.*;
import java.util.*;

/**
 * Paintings in the mesh: every block of a painting is the wall's own face (no quad on top of it to z-fight with), the size class sits in the texture coordinate, pieces across a chunk edge are all there,
 * and in the game's render area only the paintings are meshed, and only where the game's own cut-off could have removed them.
 */
public class PaintMeshTest {
    static int fail = 0;
    static boolean SIGNS;
    static void check(boolean ok, String what) { if (!ok) { fail++; System.out.println("FAIL: " + what); } else System.out.println("ok: " + what); }

    static long key(int cx, int cz) { return ((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL); }

    /** the world: flat stone to y 63, a stone wall along z = 8 from x = 40 to x = 75, y 64..71 (one block thick). */
    static DBChunk chunk(int cx, int cz, boolean paintings, short stone) {
        short[] m = new short[256 * 128];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            for (int y = 0; y < 64; y++) m[(x * 16 + z) * 128 + y] = stone;
            final int wx = cx * 16 + x;
            if (cz == 0 && z == 8 && wx >= 40 && wx <= 75) for (int y = 64; y <= 71; y++) m[(x * 16 + z) * 128 + y] = stone;
        }
        DBChunk c = new DBChunk();
        c.setFromDense(m);
        c.src = 1; c.exOk = true;
        if (SIGNS && cx == 4 && cz == 0) c.ex = new int[] {6 | (11 << 4) | (64 << 8) | (4 << 15) | (63 << 19), 7 | (9 << 4) | (66 << 8) | (3 << 15) | (68 << 19)};      // a standing sign (metadata 4) and a wall sign on the wall (metadata 3: facing +z)
        if (paintings && cz == 0) {
            final List<Integer> l = new ArrayList<Integer>();
            // Pool (2 x 1) on the +z face (direction 2), stored on x = 50, y 66; Pigscene (4 x 4) stored on x = 63 (the pieces cross into chunk 4), y 66
            final int pool = art("Pool"), pig = art("Pigscene");
            if (cx == 3) { l.add((50 - 48) | (8 << 4) | (66 << 8) | (2 << 15) | (pool << 17)); l.add((63 - 48) | (8 << 4) | (66 << 8) | (2 << 15) | (pig << 17)); }
            c.pn = new int[l.size()];
            for (int i = 0; i < c.pn.length; i++) c.pn[i] = l.get(i);
        }
        return c;
    }

    static int art(String name) { for (iq q : iq.values()) if (q.A.equals(name)) return q.ordinal(); throw new IllegalStateException(name); }

    static class R { long total, paint, sign; int[] cls = new int[8]; float zMin = 1e9f, zMax = -1e9f, uMin = 1e9f, uMax = -1e9f; int tiles; HashSet<Integer> paintChunks = new HashSet<Integer>(); }

    static R run(fd world, short stone, boolean paintings, int[] win, double camX, double camZ, boolean ring) throws Exception {
        DBTile.gpu = true; DBGpu.ringReady = ring;
        DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        for (int cx = -14; cx <= 14; cx++) for (int cz = -14; cz <= 14; cz++) map.put(Long.valueOf(key(cx, cz)), chunk(cx, cz, paintings, stone));
        mod_DistantBeta.radius = 224; mod_DistantBeta.revealSpeed = 0;
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 64f);
        Field pxF = DBManager.class.getDeclaredField("px"); pxF.setAccessible(true);
        Field pzF = DBManager.class.getDeclaredField("pz"); pzF.setAccessible(true);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        m.setWindow(win[0], win[1], win[2], win[3]);
        pxF.setDouble(m, camX); pzF.setDouble(m, camZ);
        scan.invoke(m, camX, 77.0, camZ, 64f, 224f, true, true);
        Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
        R r = new R();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED) continue;
            r.tiles++;
            for (int b = 0; b < t.nb; b++) {
                if (t.bGlow[b]) continue;
                r.total += t.bCount[b];
                if (t.bType[b] == DBTextures.SIGN) r.sign += t.bCount[b];
                if (t.bType[b] != DBTextures.PAINT) continue;
                for (int v = t.bStart[b]; v < t.bStart[b] + t.bCount[b]; v++) {
                    r.paint++;
                    final float u = t.uv.get(v * 2);
                    r.cls[(int) Math.floor(u * 0.5f)]++;
                    r.uMin = Math.min(r.uMin, u); r.uMax = Math.max(r.uMax, u);
                    final double z = t.src[v * 3 + 2] + t.oz, x = t.src[v * 3] + t.ox;
                    r.zMin = (float) Math.min(r.zMin, z); r.zMax = (float) Math.max(r.zMax, z);
                    r.paintChunks.add((int) Math.floor(x / 16.0));
                }
            }
        }
        return r;
    }

    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        mod_DistantBeta.highDetailRadius = 128;
        mod_DistantBeta.blockLight = true;
        final short stone = (short) DBBlocks.materialC(1, 0);

        // ---- the size classes are the six sizes of the game's arts
        final int[] want = {1, 2, 2, 3, 4, 5, 6};
        final int[][] sizes = {{16, 16}, {32, 16}, {16, 32}, {32, 32}, {64, 32}, {64, 48}, {64, 64}};
        for (int i = 0; i < sizes.length; i++) check(DBTextures.paintClass(sizes[i][0], sizes[i][1]) == want[i], "class of " + sizes[i][0] + " x " + sizes[i][1] + " = " + want[i]);
        for (iq q : iq.values()) {
            final int c = DBTextures.paintClass(q.B, q.C);
            final double range = ((q.B + q.C) / 16.0 + 1.0 / 32.0) / 3.0 * 64.0;
            check(Math.abs(DBTextures.PAINT_CUT[c] - range) < 0.01, "art " + q.A + " (" + q.B + " x " + q.C + "): class " + c + " range " + range);
            check(DBTextures.PAINT_MARGIN[c] >= 0.5 * Math.sqrt((q.B / 16.0) * (q.B / 16.0) + (q.C / 16.0) * (q.C / 16.0)) - 0.011, "art " + q.A + ": margin covers half the diagonal");
        }

        // ---- 1. beyond the game's render area (window -48..48; the wall at x 40..75 reaches in and out): the art is the face
        final int[] win = {-48, -48, 48, 48};
        R with = run(world, stone, true, win, 0.5, 0.5, true);
        R without = run(world, stone, false, win, 0.5, 0.5, true);
        System.out.println("with paintings: " + with.total + " vertices, " + with.paint + " painting vertices; without: " + without.total);
        // the 2 x 1 + the 4 x 4 painting: 18 pieces, only those in chunks that are beyond the window are meshed as part of the full terrain (x >= 48): Pool pieces at x 50, 51; Pigscene x 62..65
        check(with.paint == (2 + 16) * 4, "18 pieces of 4 vertices (" + with.paint + ")");
        check(with.total == without.total, "painting pieces replace wall faces one for one: total vertex count unchanged (" + with.total + " vs " + without.total + ")");
        check(with.zMin == 9f && with.zMax == 9f, "on the wall itself (z = " + with.zMin + " .. " + with.zMax + ")");
        check(with.cls[2] == 8 && with.cls[6] == 64 && with.cls[0] == 0, "size classes in the texture coordinates: Pool 2 (8 vertices), Pigscene 6 (64)");
        check(with.paintChunks.contains(3) && with.paintChunks.contains(4), "the 4 x 4 painting reaches over the chunk edge: both chunks have pieces " + with.paintChunks);

        // ---- 2. in the game's render area: only the paintings (the terrain outside the area is meshed as always), none of the wall
        final int[] big = {-160, -160, 160, 160};
        R none = run(world, stone, false, big, 0.5, 0.5, true);
        R pOnly = run(world, stone, true, big, 0.5, 0.5, true);
        System.out.println("window -160..160: " + pOnly.total + " vertices, " + pOnly.paint + " painting vertices; without paintings " + none.total);
        check(pOnly.paint == 18 * 4 && pOnly.total - none.total == 18 * 4, "only the 18 pieces are added in the render area (" + (pOnly.total - none.total) + " vertices more)");
        check(pOnly.zMin == 9f && pOnly.zMax == 9f, "on the game's wall (z = " + pOnly.zMin + ")");
        check(pOnly.paintChunks.contains(3) && pOnly.paintChunks.contains(4), "also across the chunk edge in paint-only chunks");
        check(pOnly.cls[2] == 8 && pOnly.cls[6] == 64, "size classes in the render area too");
        // without the ring (no depth copy program) nothing is added in the render area
        R noRing = run(world, stone, true, big, 0.5, 0.5, false);
        R noRing0 = run(world, stone, false, big, 0.5, 0.5, false);
        check(noRing.paint == 0 && noRing.total == noRing0.total, "no ring program: nothing added in the render area (" + (noRing.total - noRing0.total) + ")");
        // the camera right next to the wall: the game draws every painting there itself, nothing meshed
        R near = run(world, stone, true, big, 55.5, 12.5, true);
        check(near.paint == 0, "camera at the painting: nothing meshed (" + near.paint + ")");
        // the camera 62 blocks away from the Pool painting, 12 from the Pigscene: the chunks are meshed (the shader decides per pixel by the size of the painting)
        R mid = run(world, stone, true, big, 55.5, 70.5, true);
        check(mid.paint == 18 * 4, "camera 62 blocks off: meshed (" + mid.paint + ")");
        // the same camera, a window around it so that the wall is the game's own: unchanged
        check(none.paint == 0, "no paintings: nothing painted");

        // ---- the toggles
        mod_DistantBeta.alwaysRenderPaintings = false;
        R offFull = run(world, stone, true, win, 0.5, 0.5, true);
        check(offFull.paint == 72 && offFull.cls[0] == 72 && offFull.total == without.total, "alwaysRenderPaintings=false: the pieces are still the wall's faces, without a class (" + offFull.cls[0] + " vertices, total " + offFull.total + ")");
        R offArea = run(world, stone, true, big, 0.5, 0.5, true);
        check(offArea.paint == 0 && offArea.total == none.total, "alwaysRenderPaintings=false: nothing is added in the render area (" + (offArea.total - none.total) + ")");
        mod_DistantBeta.alwaysRenderPaintings = true;

        // ---- signs: boards of a type of their own (SIGN), in the render area only where the game stops drawing them (64 blocks)
        SIGNS = true;
        mod_DistantBeta.alwaysRenderSigns = true;
        R sFull = run(world, stone, false, win, 0.5, 0.5, true);
        mod_DistantBeta.alwaysRenderSigns = false;
        R sFullOff = run(world, stone, false, win, 0.5, 0.5, true);
        System.out.println("signs: on " + sFull.sign + " vertices, off " + sFullOff.sign + "; totals " + sFull.total + " / " + sFullOff.total);
        check(sFull.sign == 60, "beyond the render area: a standing sign (40 vertices) and a wall sign (20) as SIGN (" + sFull.sign + ")");
        check(sFullOff.sign == 0 && sFullOff.total == sFull.total, "alwaysRenderSigns=false: the boards are planks again, same geometry (" + sFullOff.total + " vs " + sFull.total + ")");
        mod_DistantBeta.alwaysRenderSigns = true;
        R sArea = run(world, stone, false, big, 0.5, 0.5, true);
        mod_DistantBeta.alwaysRenderSigns = false;
        R sAreaOff = run(world, stone, false, big, 0.5, 0.5, true);
        mod_DistantBeta.alwaysRenderSigns = true;
        check(sArea.sign == 60 && sArea.total - sAreaOff.total == 60 && sArea.paint == 0, "render area: only the two signs are added (" + (sArea.total - sAreaOff.total) + " vertices, " + sArea.sign + " of them SIGN)");
        check(sAreaOff.sign == 0 && sAreaOff.total == none.total, "alwaysRenderSigns=false: nothing is added in the render area (" + (sAreaOff.total - none.total) + ")");
        R sNear = run(world, stone, false, big, 70.5, 12.5, true);
        check(sNear.sign == 0, "camera next to the signs: the game draws them, nothing meshed (" + sNear.sign + ")");
        R sMid = run(world, stone, false, big, 70.5, 70.5, true);
        check(sMid.sign == 60, "camera 58 blocks off: meshed, the shader decides per pixel (" + sMid.sign + ")");
        R sNoRing = run(world, stone, false, big, 0.5, 0.5, false);
        check(sNoRing.sign == 0, "no ring program: nothing added in the render area (" + sNoRing.sign + ")");
        // both together
        R both = run(world, stone, true, big, 0.5, 0.5, true);
        check(both.paint == 72 && both.sign == 60 && both.total - none.total == 72 + 60, "paintings and signs together: 72 + 60 vertices added (" + (both.total - none.total) + ")");
        SIGNS = false;
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILURES");
        if (fail != 0) System.exit(1);
    }
}
