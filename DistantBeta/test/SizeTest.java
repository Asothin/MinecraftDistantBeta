import java.io.*;
import java.util.*;
import java.util.zip.*;
public class SizeTest {
    static int deflated(DBChunk c) { byte[] b = c.toBytes(); return b.length; }
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        List<byte[]> chunks = new ArrayList<byte[]>();
        long onDisk = 0, logical = 0;
        for (File f : new File(dir, "details").listFiles()) {
            if (!f.getName().endsWith(".dbd")) continue;
            DataInputStream in = new DataInputStream(new FileInputStream(f)); in.readInt(); byte[] b = new byte[(int) f.length() - 4]; in.readFully(b); in.close();
            chunks.add(b); logical += f.length(); onDisk += (f.length() + 4095) / 4096 * 4096;
        }
        System.out.println("detail files: " + chunks.size() + ", logical " + logical + " B (avg " + logical / chunks.size() + "), on disk with 4 KB clusters " + onDisk + " B (avg " + onDisk / chunks.size() + ")");
        String[] names = {"baseline", "no biome colours gt+lf", "no gt", "no lf", "no wt (floor colour under water)", "no bl (block light top)", "no ex/pn (shapes+paintings)", "no light runs", "ex only (no pn)"};
        long[] tot = new long[names.length];
        long raw = 0; long exInts = 0; int exChunks = 0; int litCount = 0;
        for (byte[] b : chunks) {
            DBChunk c0 = DBChunk.fromBytes(b);
            if (c0.exOk) exChunks++; if (c0.lit) litCount++;
            exInts += c0.ex.length + c0.pn.length;
            for (int v = 0; v < names.length; v++) {
                DBChunk c = DBChunk.fromBytes(b);
                switch (v) {
                    case 1: Arrays.fill(c.gt, 0); Arrays.fill(c.lf, 0); break;
                    case 2: Arrays.fill(c.gt, 0); break;
                    case 3: Arrays.fill(c.lf, 0); break;
                    case 4: Arrays.fill(c.wt, 0); break;
                    case 5: Arrays.fill(c.bl, (byte) 0); break;
                    case 6: c.ex = new int[0]; c.pn = new int[0]; c.exOk = false; break;
                    case 7: c.lit = false; break;
                    case 8: c.pn = new int[0]; break;
                }
                tot[v] += deflated(c);
            }
            // level 9
        }
        for (int v = 0; v < names.length; v++) System.out.printf("%-38s %9d B  (%+.1f%%)%n", names[v], tot[v], 100.0 * (tot[v] - tot[0]) / tot[0]);
        System.out.println("chunks with shapes (exOk): " + exChunks + ", total ex+pn ints " + exInts + ", lit chunks " + litCount);
        // field sizes before compression and the run counts
        long runs = 0; for (byte[] b : chunks) runs += DBChunk.fromBytes(b).rs[256];
        System.out.println("avg runs per chunk " + runs / chunks.size() + " (each 3 bytes raw: material short + length)");
        // recompress the whole serialised stream with level 9
        long l9 = 0;
        for (byte[] b : chunks) {
            ByteArrayOutputStream raws = new ByteArrayOutputStream(); InflaterInputStream ii = new InflaterInputStream(new ByteArrayInputStream(b)); byte[] buf = new byte[8192]; int n; while ((n = ii.read(buf)) > 0) raws.write(buf, 0, n);
            raw += raws.size();
            Deflater d = new Deflater(9); ByteArrayOutputStream o = new ByteArrayOutputStream(); DeflaterOutputStream dos = new DeflaterOutputStream(o, d); dos.write(raws.toByteArray()); dos.close(); l9 += o.size();
        }
        System.out.println("uncompressed avg " + raw / chunks.size() + " B; deflate level 1 (now) avg " + tot[0] / chunks.size() + " B; level 9 avg " + l9 / chunks.size() + " B (" + String.format("%+.1f%%", 100.0 * (l9 - tot[0]) / tot[0]) + ")");
    }
}
