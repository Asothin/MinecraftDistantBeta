import java.io.*;
import java.util.zip.*;

/** Chunk serialisation: shapes and paintings survive, and caches from before them still load. */
public class ExTest {
    public static void main(String[] a) throws Exception {
        byte[] b = new byte[32768], m = new byte[16384];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 64; y++) b[(x * 16 + z) * 128 + y] = 1;
        int i = (3 * 16 + 4) * 128 + 64; b[i] = 66; m[i >> 1] = (byte) ((m[i >> 1] & 0xF0) | 6);       // a curved rail
        i = (5 * 16 + 5) * 128 + 64; b[i] = 53;                                                       // stairs
        i = (7 * 16 + 5) * 128 + 64; b[i] = 31; m[i >> 1] = (byte) ((m[i >> 1] & 0x0F) | (1 << 4));  // tall grass (odd index: high nibble)
        short[] mats = new short[32768];
        int n = DBBlocks.cook(b, m, mats, new int[4096]);
        DBChunk c = new DBChunk();
        c.setFromDense(mats);
        c.ex = DBBlocks.extras(b, m);
        c.pn = new int[] {3 | (4 << 4) | (65 << 8) | (2 << 15) | (7 << 17)};
        c.exOk = true;
        System.out.println("extras " + c.ex.length + " (expect 4: rail + restore + stairs + grass)");
        DBChunk d = DBChunk.fromBytes(c.toBytes());
        if (d == null || !d.exOk || d.ex.length != c.ex.length || d.pn.length != 1 || d.pn[0] != c.pn[0]) throw new RuntimeException("round trip");
        for (int k = 0; k < c.ex.length; k++) if (c.ex[k] != d.ex[k]) throw new RuntimeException("ex " + k);
        // old format: cut the appended part off
        byte[] raw = c.toBytes();
        InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(raw));
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int r;
        while ((r = in.read(buf)) > 0) all.write(buf, 0, r);
        byte[] plain = all.toByteArray();
        int tail = 1 + 4 + 4 * c.ex.length + 4 + 4 * c.pn.length;
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        DeflaterOutputStream dz = new DeflaterOutputStream(bo);
        dz.write(plain, 0, plain.length - tail); dz.close();
        DBChunk old = DBChunk.fromBytes(bo.toByteArray());
        if (old == null || old.exOk || old.ex.length != 0 || old.pn.length != 0) throw new RuntimeException("old format");
        System.out.println("round trip ok, old cache ok");
        for (int v : c.ex) System.out.println(String.format("  x=%d z=%d y=%d meta=%d id=%d restore=%b", v & 15, (v >> 4) & 15, (v >> 8) & 127, (v >> 15) & 15, (v >> 19) & 255, (v & (1 << 27)) != 0));
    }
}
