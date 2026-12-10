import java.io.File;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

/** Renders every shape of the high detail zone with the software rasteriser: ShowcaseTest <outdir> [hdOff]. */
public class ShowcaseTest {
    static byte[] B, M;
    static void set(int x, int y, int z, int id, int meta) {
        int i = (x * 16 + z) * 128 + y; B[i] = (byte) id;
        if ((i & 1) == 0) M[i >> 1] = (byte) ((M[i >> 1] & 0xF0) | meta); else M[i >> 1] = (byte) ((M[i >> 1] & 0x0F) | (meta << 4));
    }
    static int art(String n) { iq[] a = iq.values(); for (int i = 0; i < a.length; i++) if (a[i].A.equals(n)) return i; throw new RuntimeException(n); }

    public static void main(String[] a) throws Exception {
        String out = a[0];
        boolean hdOff = a.length > 1 && a[1].equals("off");
        int hdRad = a.length > 2 ? Integer.parseInt(a[2]) : 128;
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
        Field exf = DBManager.class.getDeclaredField("exWanted"); exf.setAccessible(true);
        Field pif = DBManager.class.getDeclaredField("paintsIn"); pif.setAccessible(true);
        Method build = DBManager.class.getDeclaredMethod("build", int.class, int.class, boolean.class, int.class); build.setAccessible(true);

        for (int cx = -2; cx <= 4; cx++) for (int cz = -2; cz <= 2; cz++) {
            B = (byte[]) bf.get(m); M = (byte[]) mf.get(m);
            Arrays.fill(B, (byte) 0); Arrays.fill(M, (byte) 0);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 128; y++) {
                int id = 0; if (y == 0) id = 7; else if (y < 60) id = 1; else if (y < 63) id = 3; else if (y == 63) id = 2;
                B[(x * 16 + z) * 128 + y] = (byte) id;
            }
            ArrayList<int[]> paints = new ArrayList<int[]>();
            if (cz == 0 && cx == 0) {                                            // plants, torches, stairs, rails, crops
                for (int k = 0; k < 4; k++) { set(2 + k * 2, 64, 2, 53, k); set(2 + k * 2, 64, 4, 67, k); }
                set(2, 64, 6, 50, 5); set(4, 64, 6, 1, 0); set(5, 64, 6, 50, 1); set(8, 64, 6, 1, 0); set(7, 64, 6, 50, 2);
                set(10, 64, 5, 1, 0); set(10, 64, 6, 50, 3); set(12, 64, 7, 1, 0); set(12, 64, 6, 50, 4); set(14, 64, 6, 76, 5); set(15, 64, 6, 75, 5);
                set(1, 64, 8, 37, 0); set(2, 64, 8, 38, 0); set(3, 64, 8, 6, 0); set(4, 64, 8, 6, 1); set(5, 64, 8, 6, 2);
                set(6, 64, 8, 31, 1); set(7, 64, 8, 31, 2); set(8, 64, 8, 31, 0); set(9, 64, 8, 39, 0); set(10, 64, 8, 40, 0); set(11, 64, 8, 30, 0); set(12, 64, 8, 32, 0);
                for (int k = 0; k < 8; k++) { set(1 + k, 63, 10, 60, 7); set(1 + k, 64, 10, 59, k); }
                set(11, 63, 10, 12, 0); set(12, 63, 10, 9, 0); set(11, 64, 10, 83, 0); set(11, 65, 10, 83, 0); set(11, 66, 10, 83, 0);
                set(1, 64, 12, 66, 0); set(3, 64, 12, 66, 1); set(5, 64, 12, 66, 6); set(7, 64, 12, 66, 7); set(9, 64, 12, 66, 8); set(11, 64, 12, 66, 9);
                set(1, 64, 14, 27, 0); set(3, 64, 14, 27, 8); set(5, 64, 14, 28, 0);
                set(9, 64, 14, 1, 0); set(9, 65, 14, 66, 1); set(8, 64, 14, 66, 2); set(10, 64, 14, 66, 3);
                set(12, 64, 14, 70, 0); set(14, 64, 14, 72, 0);
            }
            if (cz == 0 && cx == 1) {                                            // redstone, levers, buttons, ladders, signs, beds, fences
                set(2, 64, 2, 55, 15); set(3, 64, 2, 55, 10); set(4, 64, 2, 55, 5); set(5, 64, 2, 55, 0); set(6, 64, 2, 55, 0);
                set(3, 64, 4, 55, 12); set(4, 64, 4, 55, 12); set(5, 64, 4, 55, 12); set(4, 64, 3, 55, 12); set(8, 64, 2, 55, 0);
                set(10, 64, 4, 55, 9); set(10, 64, 5, 55, 9); set(11, 64, 5, 55, 9); set(10, 64, 6, 55, 9);
                set(10, 64, 2, 93, 0); set(12, 64, 2, 94, 9); set(14, 64, 2, 93, 14);
                set(4, 64, 7, 69, 5); set(6, 64, 7, 69, 13); set(7, 64, 8, 1, 0); set(8, 64, 8, 69, 1); set(7, 65, 8, 1, 0); set(8, 65, 8, 69, 9);
                set(11, 64, 8, 1, 0); set(12, 64, 8, 77, 1); set(11, 65, 8, 1, 0); set(12, 65, 8, 77, 9);
                for (int y = 64; y < 68; y++) { set(2, y, 10, 1, 0); set(3, y, 10, 65, 5); }
                set(6, 64, 10, 63, 0); set(8, 64, 10, 63, 4); set(10, 64, 10, 63, 2); set(12, 64, 10, 1, 0); set(13, 64, 10, 68, 5);
                set(2, 64, 13, 26, 0); set(2, 64, 14, 26, 8); set(5, 64, 13, 26, 3); set(6, 64, 13, 26, 11);
                for (int x = 9; x < 13; x++) set(x, 64, 13, 85, 0);
                set(11, 64, 14, 85, 0); set(13, 64, 13, 1, 0); set(11, 64, 15, 85, 0);
            }
            if (cz == 0 && cx == 2) {                                            // paintings on a wall, doors, trapdoors
                for (int x = 1; x < 15; x++) for (int y = 64; y < 70; y++) set(x, y, 3, 5, 0);
                String[] names = {"Kebab", "Aztec", "Pool", "Courbet", "Wanderer", "Match", "Fighters"};
                int[] px = {1, 3, 5, 8, 11, 13, 1}, py = {65, 65, 65, 65, 65, 65, 67};
                int[] tx = {2, 4, 7, 11, 13, 14};
                paints.add(new int[] {32 + 2, 65, 3, 0, art("Kebab")}); paints.add(new int[] {32 + 5, 65, 3, 0, art("Pool")}); paints.add(new int[] {32 + 9, 65, 3, 0, art("Match")}); paints.add(new int[] {32 + 13, 65, 3, 0, art("Wanderer")}); paints.add(new int[] {32 + 7, 67, 3, 0, art("Fighters")});
                set(2, 64, 8, 64, 0); set(2, 65, 8, 64, 8); set(5, 64, 8, 64, 5); set(5, 65, 8, 64, 8 | 5 & 0); set(8, 64, 8, 96, 0); set(10, 64, 8, 96, 7); set(12, 64, 8, 71, 1); set(12, 65, 8, 71, 9);
            }
            exf.setBoolean(m, !hdOff);
            pif.set(m, paints);
            DBChunk ck = (DBChunk) build.invoke(m, cx, cz, true, 0);
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ck);
        }
        mod_DistantBeta.highDetailRender = !hdOff; mod_DistantBeta.highDetailRadius = hdRad;
        Field rv = DBManager.class.getDeclaredField("revealR"); rv.setAccessible(true); rv.setFloat(m, 100000f);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Method bm = DBManager.class.getDeclaredMethod("buildMesh", double.class, double.class, double.class, float.class); bm.setAccessible(true);
        mod_DistantBeta.radius = 300; mod_DistantBeta.meshThreads = 0; mod_DistantBeta.detailCurve = 0.5f; mod_DistantBeta.maxLevel = 4;
        // {camx, camy, camz, yaw, pitch}
        double[][] cams = {{8, 68.5, 0.5, 180, -38, 50}, {8, 67, 6.5, 180, -35, 50}, {8, 66.5, 9.5, 180, -30, 50},
                           {24, 68.5, 0.5, 180, -38, 50}, {24, 67, 6.5, 180, -35, 50}, {24, 66.5, 9.5, 180, -30, 50},
                           {38, 67, -2, 180, -10, 60}, {40, 70, 4.5, 180, -40, 50},
                           {8, 80, 13, 180, -89.5, 40}, {24, 80, 8, 180, -89.5, 40}, {8, 80, 5, 180, -89.5, 40}, {20.5, 76, 3.5, 180, -89.5, 28}, {28.5, 74, 8, 180, -89.5, 30}, {26, 76, 12, 180, -89.5, 28}, {28, 66.5, 0, 180, -35, 24}, {26.5, 66.2, 5.2, 180, -20, 24}};
        for (int i = 0; i < cams.length; i++) {
            m.setWindow((int) cams[i][0] - 4, (int) cams[i][2] - 12, (int) cams[i][0] + 4, (int) cams[i][2] - 4);
            DBMesh mesh = (DBMesh) bm.invoke(m, cams[i][0], cams[i][1], cams[i][2], 128f);
            Soft r = new Soft(1100, 640); r.clear(0x7BAEFF);
            r.render(mesh, mod_DistantBeta.tex, cams[i][0], cams[i][1], cams[i][2], Math.toRadians(cams[i][3]), Math.toRadians(cams[i][4]), cams[i][5], 1e9f, 1e9f);
            r.save(out + "/show" + (hdOff ? "Off" : hdRad != 128 ? "R" + hdRad : "") + "_" + i + ".png");
            System.out.println("view " + i + " verts=" + mesh.count);
        }
    }
}
