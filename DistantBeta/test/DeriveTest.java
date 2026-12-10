import java.io.File;
import java.lang.reflect.*;
import java.util.*;
/** Colours rebuilt from a compact cache entry (DBManager.derive) must equal the ones build() made; also times the extra work of loading. */
public class DeriveTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.distantDetails = false; mod_DistantBeta.cache = false;
        DBManager m = new DBManager(world, new DBNet.Session(null, null, false, 0));
        Method gen = DBManager.class.getDeclaredMethod("generate", int.class, int.class); gen.setAccessible(true);
        Method der = DBManager.class.getDeclaredMethod("derive", DBChunk.class, int.class, int.class); der.setAccessible(true);
        int n = 0, bad = 0, waterCols = 0, wtBad = 0; long tGen = 0, tEnc = 0, tDec = 0, tDer = 0, oldB = 0, newB = 0;
        for (int cx = -12; cx < 12; cx++) for (int cz = -12; cz < 12; cz++) {
            long t0 = System.nanoTime();
            DBChunk c = (DBChunk) gen.invoke(m, cx, cz);
            long t1 = System.nanoTime();
            byte[] nb = c.toBytes();
            long t2 = System.nanoTime();
            DBChunk d = DBChunk.fromBytes(nb);
            long t3 = System.nanoTime();
            der.invoke(m, d, cx, cz);
            long t4 = System.nanoTime();
            tGen += t1 - t0; tEnc += t2 - t1; tDec += t3 - t2; tDer += t4 - t3; newB += nb.length; oldB += OldFormat.write(c).length;
            boolean ok = Arrays.equals(c.gt, d.gt) && Arrays.equals(c.lf, d.lf) && Arrays.equals(c.wt, d.wt) && Arrays.equals(c.ht, d.ht) && Arrays.equals(c.bl, d.bl);
            for (int i = 0; i < 256; i++) { if (c.wt[i] != 0) waterCols++; if (c.wt[i] != d.wt[i]) wtBad++; }
            if (!ok) { bad++; if (bad < 4) System.out.println("MISMATCH chunk " + cx + "," + cz + " gt=" + Arrays.equals(c.gt, d.gt) + " lf=" + Arrays.equals(c.lf, d.lf) + " wt=" + Arrays.equals(c.wt, d.wt) + " ht=" + Arrays.equals(c.ht, d.ht)); }
            n++;
        }
        System.out.printf("%d generated chunks, %d with colours that differ after the round trip (water columns %d, floor colour mismatches %d)%n", n, bad, waterCols, wtBad);
        System.out.printf("per chunk: generate %.2f ms | write compact entry %.2f ms | read %.2f ms | rebuild colours %.2f ms | size %d B (old format %d B)%n",
            tGen / 1e6 / n, tEnc / 1e6 / n, tDec / 1e6 / n, tDer / 1e6 / n, newB / n, oldB / n);
        if (bad != 0) System.exit(1);
    }
}
