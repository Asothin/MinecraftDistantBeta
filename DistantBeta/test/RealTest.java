import java.io.File;
import java.lang.reflect.*;
import java.util.Map; import java.util.Arrays;

public class RealTest {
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
        // flat world: bedrock, stone to 56, dirt, grass at 60
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            set(x, 0, z, 7, 0);
            for (int y = 1; y < 57; y++) set(x, y, z, 1, 0);
            for (int y = 57; y < 60; y++) set(x, y, z, 3, 0);
            set(x, 60, z, 2, 0);
        }
        for (int x = 2; x < 9; x++) set(x, 61, 2, 85, 0);            // fence line
        set(5, 61, 3, 85, 0); set(5, 61, 4, 85, 0);                  // branch
        set(12, 61, 2, 50, 5);                                       // torch (not drawn, lights)
        set(3, 61, 6, 44, 0); set(4, 61, 6, 44, 3);                  // slabs
        set(7, 61, 6, 35, 1); set(8, 61, 6, 35, 14);                 // wool orange / red
        for (int y = 61; y < 65; y++) set(11, y, 9, 17, 0);          // trunk
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int y = 64; y < 67; y++) set(11 + dx, y, 9 + dz, 18, 0);
        for (int x = 2; x < 8; x++) set(x, 61, 10, 66, 0);           // rails
        set(9, 61, 12, 78, 0);                                       // snow layer
        for (int x = 0; x < 4; x++) for (int y = 61; y < 63; y++) set(x, y, 8, 20, 0);   // glass wall
        set(13, 61, 12, 81, 0); set(13, 62, 12, 81, 0);              // cactus
        set(14, 61, 3, 51, 0);                                       // fire
        for (int x = 6; x < 9; x++) for (int z = 12; z < 15; z++) set(x, 60, z, 11, 0);   // lava
        set(2, 61, 13, 59, 7); set(3, 61, 13, 59, 3);                // wheat grown / young
        set(2, 61, 14, 53, 0); set(3, 61, 14, 64, 0); set(4, 61, 14, 96, 0); set(5, 61, 14, 90, 0); set(5, 62, 14, 90, 0);
        for (int y = 61; y < 66; y++) { set(0, y, 15, 4, 0); set(4, y, 15, 4, 0); }        // arch
        for (int x = 0; x <= 4; x++) set(x, 66, 15, 4, 0);
        bf.set(m, B); // share arrays
        System.arraycopy(B, 0, (byte[]) bf.get(m), 0, 32768);
        System.arraycopy(M, 0, (byte[]) mf.get(m), 0, 16384);
        DBChunk c = (DBChunk) build.invoke(m, 0, 0, true, 0);
        map.put(Long.valueOf(0L), c);
        // fill neighbours with the same flat world (copies) so there are no walls to nowhere
        for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 2; cz++) {
            if (cx == 0 && cz == 0) continue;
            byte[] bb = (byte[]) bf.get(m);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { for (int y = 0; y < 128; y++) bb[(x*16+z)*128+y] = 0; for (int y = 1; y < 57; y++) bb[(x*16+z)*128+y] = 1; for (int y = 57; y < 60; y++) bb[(x*16+z)*128+y] = 3; bb[(x*16+z)*128+60] = 2; bb[(x*16+z)*128] = 7; }
            Arrays.fill((byte[]) mf.get(m), (byte) 0);
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), (DBChunk) build.invoke(m, cx, cz, true, 0));
        }
        System.out.println("light above torch neighbour col(11,2): " + c.bl[11 * 16 + 2] + ", far col(0,15): " + c.bl[0 * 16 + 15] + ", lava col(7,13): " + c.bl[7 * 16 + 13]);
        Field rv = DBManager.class.getDeclaredField("revealR"); rv.setAccessible(true); rv.setFloat(m, 100000f);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Method bm = DBManager.class.getDeclaredMethod("buildMesh", double.class, double.class, double.class, float.class); bm.setAccessible(true);
        mod_DistantBeta.radius = 200; mod_DistantBeta.detailCurve = 4f;
        // window far to the west: chunk (0,0) and neighbours are LOD
        m.setWindow(-96, -100, -16, 100);
        double[][] cams = {{7.5, 64.5, -4, 180, -22}, {-4, 65, 8, 90, -25}, {20, 68, 22, 315, -28}};
        for (int i = 0; i < cams.length; i++) {
            DBMesh mesh = (DBMesh) bm.invoke(m, cams[i][0], cams[i][1], cams[i][2], 128f);
            Soft r = new Soft(1000, 560); r.clear(0x7BAEFF);
            r.render(mesh, mod_DistantBeta.tex, cams[i][0], cams[i][1], cams[i][2], Math.toRadians(cams[i][3]), Math.toRadians(cams[i][4]), 70, 1e9f, 1e9f);
            r.save(out + "/real" + i + ".png");
            System.out.println("mesh " + i + " verts=" + mesh.count);
        }
    }
}
