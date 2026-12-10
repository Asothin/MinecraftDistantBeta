import java.io.*;
import java.util.*;
import java.util.zip.*;
public class SizeTest2 {
    static int z(byte[] b, int lvl) throws Exception { Deflater d = new Deflater(lvl); ByteArrayOutputStream o = new ByteArrayOutputStream(); DeflaterOutputStream s = new DeflaterOutputStream(o, d); s.write(b); s.close(); return o.size(); }
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        long base = 0, noHt = 0, cnt = 0, soa = 0, runsAll = 0, deep16 = 0, deep32 = 0, deep48 = 0, rsBytes = 0, matBytes = 0, byteMat = 0, solidDeep = 0;
        long bytesDeep = 0;
        for (File f : new File(dir, "details").listFiles()) {
            DataInputStream in = new DataInputStream(new FileInputStream(f)); in.readInt(); byte[] b = new byte[(int) f.length() - 4]; in.readFully(b); in.close();
            DBChunk c = DBChunk.fromBytes(b);
            base += c.toBytes().length;
            DBChunk c2 = DBChunk.fromBytes(b); Arrays.fill(c2.ht, (byte) 0); noHt += c2.toBytes().length;
            // per-column run counts: compressibility
            ByteArrayOutputStream rc = new ByteArrayOutputStream(); DataOutputStream rd = new DataOutputStream(rc);
            for (int col = 0; col < 256; col++) rd.writeShort(c.rs[col + 1] - c.rs[col]);
            rsBytes += z(rc.toByteArray(), 1);
            // runs deeper than D below the top block of the column
            for (int col = 0; col < 256; col++) {
                int y = 0; int top = c.ht[col];
                for (int i = c.rs[col]; i < c.rs[col + 1]; i++) {
                    int len = c.rl[i] & 255;
                    runsAll++;
                    if (y + len - 1 < top - 16) deep16++;
                    if (y + len - 1 < top - 32) deep32++;
                    if (y + len - 1 < top - 48) deep48++;
                    y += len;
                }
            }
            cnt++;
        }
        System.out.println("chunks " + cnt + ", baseline " + base / cnt + " B/chunk");
        System.out.printf("ht stored: %d B/chunk of the total (%.1f%%)%n", (base - noHt) / cnt, 100.0 * (base - noHt) / base);
        System.out.printf("per-column run counts (rs), compressed alone: %d B/chunk (%.1f%%) - derivable, every column's run lengths add up to 128%n", rsBytes / cnt, 100.0 * rsBytes / base);
        System.out.printf("runs entirely deeper than 16 / 32 / 48 blocks below the column's top block: %.0f%% / %.0f%% / %.0f%% of all runs%n", 100.0 * deep16 / runsAll, 100.0 * deep32 / runsAll, 100.0 * deep48 / runsAll);
    }
}
