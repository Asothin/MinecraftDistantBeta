import java.io.File;
import java.lang.reflect.*;
import java.util.*;
public class LakeTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
        while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
        DBManager m = new DBManager(world);
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        short stone = (short) DBBlocks.material(1, 0), sand = (short) DBBlocks.material(12, 0), water = (short) DBBlocks.material(9, 0);
        short[] d = new short[32768];
        for (int c = 0; c < 256; c++) for (int y = 0; y < 128; y++) d[c * 128 + y] = y < 50 ? stone : y == 50 ? sand : y < 64 ? water : 0;
        for (int cx = -40; cx <= 40; cx++) for (int cz = -40; cz <= 40; cz++) {
            DBChunk ch = new DBChunk(); ch.setFromDense(d); ch.src = 1;
            Arrays.fill(ch.gt, 0x5DAA3C); Arrays.fill(ch.lf, 0x48B518); Arrays.fill(ch.wt, 0x101830);
            map.put(Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)), ch);
        }
        mod_DistantBeta.radius = 500; mod_DistantBeta.revealSpeed = 0; mod_DistantBeta.seabedRadius = Integer.getInteger("sb", 256);
        Field hv = DBManager.class.getDeclaredField("haveView"); hv.setAccessible(true); hv.setBoolean(m, true);
        Field vrF = DBManager.class.getDeclaredField("vr"); vrF.setAccessible(true); vrF.setFloat(m, 160f);
        Field ob = DBManager.class.getDeclaredField("outbox"); ob.setAccessible(true);
        Method scan = DBManager.class.getDeclaredMethod("scan", double.class, double.class, double.class, float.class, float.class, boolean.class, boolean.class); scan.setAccessible(true);
        Field kt = DBManager.class.getDeclaredField("keepTiles"); kt.setAccessible(true); kt.setBoolean(m, true);
        m.setWindow(-128, -128, 128, 128);
        scan.invoke(m, 0.0, 70.0, 0.0, 160f, 500f, true, true);
        Map<Long, DBTile> outbox = (Map<Long, DBTile>) ob.get(m);
        // per distance band: how many quads lie at floor (51), at water surface (63.89), other
        TreeMap<Integer, int[]> bands = new TreeMap<Integer, int[]>();
        for (DBTile t : outbox.values()) {
            if (t == DBTile.REMOVED || t.src == null) continue;
            for (int i = 0; i < t.count; i += 4) {
                float y = t.src[i * 3 + 1];
                float x = (float) (t.src[i * 3] + t.ox), z = (float) (t.src[i * 3 + 2] + t.oz);
                int dist = (int) Math.max(Math.abs(x), Math.abs(z)) - 128;
                int band = dist < 0 ? -1 : dist / 64;
                int[] c = bands.get(band); if (c == null) { c = new int[3]; bands.put(band, c); }
                // quad is horizontal when 4 y equal
                boolean flat = t.src[i * 3 + 1] == t.src[(i + 1) * 3 + 1] && t.src[i * 3 + 1] == t.src[(i + 2) * 3 + 1];
                if (!flat) continue;
                if (Math.abs(y - 51f) < 0.01f) c[0]++; else if (y > 63f) c[1]++; else c[2]++;
            }
        }
        for (Map.Entry<Integer, int[]> e : bands.entrySet()) System.out.println("band " + e.getKey() + ": floor(y=51) " + e.getValue()[0] + ", surface " + e.getValue()[1] + ", other flat " + e.getValue()[2]);
    }
}
