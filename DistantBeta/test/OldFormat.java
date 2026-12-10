import java.io.*;
import java.util.zip.*;

/** The cache entry format of builds before the compact one (a copy of the old DBChunk.toBytes), to check that old caches still read. */
public class OldFormat {
    public static byte[] write(DBChunk c) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(4096);
        Deflater df = new Deflater(Deflater.BEST_SPEED);
        DataOutputStream o = new DataOutputStream(new DeflaterOutputStream(bo, df));
        o.writeByte(c.src);
        o.writeInt(c.crc);
        o.writeInt(c.rs[256]);
        for (int col = 0; col < 256; col++) o.writeShort(c.rs[col + 1] - c.rs[col]);
        final java.util.HashMap<Integer, Integer> pal = new java.util.HashMap<Integer, Integer>();
        final java.util.ArrayList<Integer> order = new java.util.ArrayList<Integer>();
        for (int i = 0; i < c.rs[256]; i++) {
            final int m = c.rm[i];
            if (m != 0 && !pal.containsKey(Integer.valueOf(m))) { pal.put(Integer.valueOf(m), Integer.valueOf(order.size() + 1)); order.add(Integer.valueOf(m)); }
        }
        o.writeShort(order.size());
        for (Integer m : order) { o.writeShort(DBBlocks.mTop[m.intValue()]); o.writeShort(DBBlocks.mSide[m.intValue()]); o.writeShort(DBBlocks.mBot[m.intValue()]); o.writeShort(DBBlocks.mFlag[m.intValue()]); }
        for (int i = 0; i < c.rs[256]; i++) { o.writeShort(c.rm[i] == 0 ? 0 : pal.get(Integer.valueOf(c.rm[i])).intValue()); o.writeByte(c.rl[i]); }
        o.write(c.ht);
        for (int i = 0; i < 256; i++) { o.writeInt(c.gt[i]); o.writeInt(c.lf[i]); o.writeInt(c.wt[i]); }
        o.write(c.bl);
        o.writeBoolean(c.lit);
        if (c.lit) {
            o.writeInt(c.ls[256]);
            for (int col = 0; col < 256; col++) o.writeShort(c.ls[col + 1] - c.ls[col]);
            o.write(c.lv, 0, c.ls[256]); o.write(c.ll, 0, c.ls[256]);
        }
        o.writeBoolean(c.exOk);
        o.writeInt(c.ex.length);
        for (int v : c.ex) o.writeInt(v);
        o.writeInt(c.pn.length);
        for (int v : c.pn) o.writeInt(v);
        o.close();
        df.end();
        return bo.toByteArray();
    }
}
