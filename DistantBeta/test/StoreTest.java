import java.io.*;
import java.util.zip.*;
public class StoreTest {
    static void tag(DataOutputStream o, int t, String n) throws IOException { o.writeByte(t); o.writeUTF(n); }
    static int decodeAt(DBChunk d, int col, int y) { short[] o = new short[32768]; d.decode(o); return o[col * 128 + y]; }
    public static void main(String[] a) throws Exception {
        File w = new File(a[0], "saves/World1"); w.mkdirs();
        DBStore st = new DBStore(w);
        int cx = -37, cz = 70;
        File f = st.chunkFile(cx, cz); f.getParentFile().mkdirs();
        DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(f)));
        tag(o, 10, ""); tag(o, 10, "Level");
        tag(o, 3, "xPos"); o.writeInt(cx);
        tag(o, 7, "Blocks"); byte[] b = new byte[32768]; b[5] = 42; b[32767] = 9; o.writeInt(b.length); o.write(b);
        tag(o, 9, "Entities"); o.writeByte(10); o.writeInt(1); tag(o, 8, "id"); o.writeUTF("Pig"); o.writeByte(0);
        tag(o, 7, "Data"); byte[] m = new byte[16384]; m[2] = 0x35; o.writeInt(m.length); o.write(m);
        tag(o, 1, "TerrainPopulated"); o.writeByte(1);
        o.writeByte(0); o.writeByte(0); o.close();
        byte[] rb = new byte[32768], rm = new byte[16384];
        System.out.println("path=" + f.getPath().replace(a[0], "") + " read=" + st.readSavedChunk(cx, cz, rb, rm) + " b5=" + rb[5] + " last=" + rb[32767] + " m2=" + rm[2]);
        DBChunk c = new DBChunk(); c.src = 1; c.crc = 12345; short[] dm = new short[32768]; for (int y = 0; y < 60; y++) dm[7 * 128 + y] = 5; for (int y = 70; y < 75; y++) dm[7 * 128 + y] = 77; c.setFromDense(dm); byte[] lk = new byte[16384]; java.util.Arrays.fill(lk, (byte) 0xF7); lk[7 * 64 + 10] = 0x21; c.setLight(lk, lk); c.gt[3] = 0x123456; c.bl[9] = 14;
        st.put(cx, cz, c.toBytes()); st.flush();
        DBStore st2 = new DBStore(w);
        DBChunk d = DBChunk.fromBytes(st2.get(cx, cz));
        System.out.println("roundtrip: src=" + d.src + " crc=" + d.crc + " runs7=" + (d.rs[8] - d.rs[7]) + " ht=" + d.ht[7] + " m@72=" + decodeAt(d, 7, 72) + " lit=" + d.lit + " lruns=" + d.ls[256] + " lv@col7=" + (d.lv[d.ls[7]] & 255) + " gt=" + Integer.toHexString(d.gt[3]) + " bl=" + d.bl[9] + " bytes=" + st2.get(cx, cz).length);
        System.out.println("missing -> " + st2.get(1, 1) + "; files: " + java.util.Arrays.toString(st.dir.list()));
    }
}
