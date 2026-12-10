import java.io.File;
import java.lang.reflect.*;
import java.util.Map; import java.util.Arrays;

public class VoxTest {
    static byte[] B = new byte[32768], M = new byte[16384];
    static void set(int x, int y, int z, int id, int meta) {
        int i = (x * 16 + z) * 128 + y; B[i] = (byte) id;
        if ((i & 1) == 0) M[i >> 1] = (byte) ((M[i >> 1] & 0xF0) | meta); else M[i >> 1] = (byte) ((M[i >> 1] & 0x0F) | (meta << 4));
    }
    public static void main(String[] a) throws Exception {
        String out = a[0];
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 777L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures();
        mod_DistantBeta.tex.begin(null, new File(out, "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        Field bf = DBManager.class.getDeclaredField("blocks"); bf.setAccessible(true);
        Field mf = DBManager.class.getDeclaredField("meta"); mf.setAccessible(true);
        Method build = DBManager.class.getDeclaredMethod("build", int.class, int.class, boolean.class, int.class); build.setAccessible(true);

        Method gm = null;
        for (int cx = -4; cx <= 4; cx++) for (int cz = -4; cz <= 4; cz++) {
            byte[] bb = (byte[]) bf.get(m);
            Arrays.fill(bb, (byte) 0); Arrays.fill((byte[]) mf.get(m), (byte) 0);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int wx = cx * 16 + x, wz = cz * 16 + z;
                int h = 64 + (int) (9 * Math.sin(wx / 17.0) * Math.cos(wz / 13.0) + 5 * Math.sin(wx / 5.0 + wz / 7.0));
                for (int y = 0; y < 128; y++) {
                    int id = 0;
                    if (y == 0) id = 7;
                    else if (y < h - 3) id = 1;
                    else if (y < h) id = 3;
                    else if (y == h) id = 2;
                    else if (y <= 62) id = 9;
                    // cave tunnel along x at z~ 8, y~50 with a mouth rising to the surface near x = 20
                    double dz = wz - 4, dy = y - 52;
                    if (id == 1 && dz * dz + dy * dy < 12) id = 0;
                    if (id != 0 && wx > 18 && wx < 24 && wz > 0 && wz < 10 && y > 52 && y <= h && dz*dz < 9) id = 0;
                    bb[(x * 16 + z) * 128 + y] = (byte) id;
                }
            }
            // spruce-like trees on a grid
            for (int x = 3; x < 16; x += 8) for (int z = 3; z < 16; z += 8) {
                int wx = cx * 16 + x, wz = cz * 16 + z;
                int h = 64 + (int) (9 * Math.sin(wx / 17.0) * Math.cos(wz / 13.0) + 5 * Math.sin(wx / 5.0 + wz / 7.0));
                if (h < 63) continue;
                for (int y = h + 1; y < h + 8; y++) bb[(x * 16 + z) * 128 + y] = 17;
                for (int y = h + 3; y < h + 10; y++) { int r = Math.max(0, (h + 10 - y) / 3 + 0); for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) { int xx = x + dx, zz = z + dz; if (xx < 0 || xx > 15 || zz < 0 || zz > 15) continue; int i = (xx * 16 + zz) * 128 + y; if (bb[i] == 0) bb[i] = 18; } }
            }
            if (cx == 0 && cz == -2) {
                byte[] mt = (byte[]) mf.get(m);
                int[][] ps = {{10, 5}, {11, 5}, {12, 5}, {13, 5}};
                for (int[] q : ps) {
                    int h = 69; for (int y = 60; y <= 69; y++) bb[(q[0] * 16 + q[1]) * 128 + y] = 1;
                    int i = (q[0] * 16 + q[1]) * 128;
                    for (int y = h + 1; y < h + 4; y++) bb[i + y] = 0;
                    if (q[0] == 10) { bb[i + h + 1] = 64; bb[i + h + 2] = 64; mt[(i + h + 2) >> 1] |= (byte) (8 << (((i + h + 2) & 1) * 4)); }
                    if (q[0] == 11) { bb[i + h + 1] = 1; bb[i + h + 2] = 1; }
                    if (q[0] == 12) { bb[i + h + 1] = 96; bb[i + h + 2] = 0; }
                    if (q[0] == 13) { bb[i + h + 1] = 96; mt[(i + h + 1) >> 1] |= (byte) (5 << (((i + h + 1) & 1) * 4)); }
                }
            }
            if ((cx == 0 && cz == -1) || (cx == 0 && cz == -2)) {
                for (int y = 60; y <= 69; y++) { bb[(5 * 16 + (cz == -1 ? 0 : 15)) * 128 + y] = 1; }
                if (cz == -1) bb[(5 * 16 + 0) * 128 + 70] = 44; else bb[(5 * 16 + 15) * 128 + 70] = 1;
                if (cz == -1) bb[(5 * 16 + 0) * 128 + 69] = 44;
            }
            DBChunk ck = (DBChunk) build.invoke(m, cx, cz, true, 0);
            if (a.length > 2) {
                byte[] sky = new byte[16384], blk = new byte[16384];
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                    int top = 0; for (int y = 127; y > 0; y--) if (bb[(x*16+z)*128+y] != 0 && bb[(x*16+z)*128+y] != 9) { top = y; break; }
                    for (int y = 0; y < 128; y++) {
                        int i = (x*16+z)*128+y; int sv = y > top ? 15 : 0; int bv = 0;
                        if (bb[i] == 0 && y <= top && cx * 16 + x > 10 && cx * 16 + x < 40) bv = 12;
                        sky[i >> 1] |= (byte) (sv << ((i & 1) * 4)); blk[i >> 1] |= (byte) (bv << ((i & 1) * 4));
                    }
                }
                ck.setLight(sky, blk);
            }
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ck);
        }
        Field rv = DBManager.class.getDeclaredField("revealR"); rv.setAccessible(true); rv.setFloat(m, 100000f);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Method bm = DBManager.class.getDeclaredMethod("buildMesh", double.class, double.class, double.class, float.class); bm.setAccessible(true);
        mod_DistantBeta.radius = 110; mod_DistantBeta.meshThreads = Integer.getInteger("mt", 0); mod_DistantBeta.detailCurve = Float.parseFloat(a[1]); mod_DistantBeta.maxLevel = 4;
        double[][] cams = {{-56, 90, -56, 135, -28}, {50, 95, 50, 315, -25}, {14, 74, -32, 190, -22}};
        for (int i = 0; i < cams.length; i++) {
            m.setWindow((int) cams[i][0] - 4, (int) cams[i][2] - 4, (int) cams[i][0] + 4, (int) cams[i][2] + 4);
            for (int w = 0; w < 3; w++) { long t0 = System.nanoTime(); bm.invoke(m, cams[i][0], cams[i][1], cams[i][2], 128f); if (i == 1) System.out.println("build ms " + (System.nanoTime() - t0) / 1000000); }
            DBMesh mesh = (DBMesh) bm.invoke(m, cams[i][0], cams[i][1], cams[i][2], 128f);
            Soft r = new Soft(1000, 560); r.clear(0x7BAEFF);
            r.render(mesh, mod_DistantBeta.tex, cams[i][0], cams[i][1], cams[i][2], Math.toRadians(cams[i][3]), Math.toRadians(cams[i][4]), 70, 1e9f, 1e9f);
            r.save(out + "/vox" + a[1] + (a.length > 2 ? "L" : "") + "_" + i + ".png");
            System.out.println("mesh " + i + " verts=" + mesh.count);
        }
    }
}
