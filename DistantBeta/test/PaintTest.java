import java.io.*;
import java.util.*;
import java.util.zip.*;
/** A saved chunk's Painting entities are found (and other entities skipped). */
public class PaintTest {
    static void tag(DataOutputStream o, int t, String n) throws IOException { o.writeByte(t); o.writeUTF(n); }
    public static void main(String[] a) throws Exception {
        File w = new File(a[0], "saves/World2"); w.mkdirs();
        DBStore st = new DBStore(w);
        int cx = 5, cz = -3;
        File f = st.chunkFile(cx, cz); f.getParentFile().mkdirs();
        DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(f)));
        tag(o, 10, ""); tag(o, 10, "Level");
        tag(o, 7, "Blocks"); o.writeInt(32768); o.write(new byte[32768]);
        tag(o, 9, "Entities"); o.writeByte(10); o.writeInt(3);
        tag(o, 8, "id"); o.writeUTF("Pig"); tag(o, 3, "TileX"); o.writeInt(1); o.writeByte(0);
        tag(o, 8, "id"); o.writeUTF("Painting"); tag(o, 1, "Dir"); o.writeByte(2); tag(o, 8, "Motive"); o.writeUTF("Pool");
        tag(o, 3, "TileX"); o.writeInt(cx * 16 + 6); tag(o, 3, "TileY"); o.writeInt(70); tag(o, 3, "TileZ"); o.writeInt(cz * 16 + 9); o.writeByte(0);
        tag(o, 8, "id"); o.writeUTF("Painting"); tag(o, 1, "Dir"); o.writeByte(0); tag(o, 8, "Motive"); o.writeUTF("Fighters");
        tag(o, 3, "TileX"); o.writeInt(cx * 16 + 1); tag(o, 3, "TileY"); o.writeInt(66); tag(o, 3, "TileZ"); o.writeInt(cz * 16 + 2); o.writeByte(0);
        tag(o, 7, "Data"); o.writeInt(16384); o.write(new byte[16384]);
        o.writeByte(0); o.writeByte(0); o.close();
        ArrayList<int[]> p = new ArrayList<int[]>();
        boolean ok = st.readSavedChunk(cx, cz, new byte[32768], new byte[16384], new byte[16384], new byte[16384], new boolean[2], p);
        System.out.println("read=" + ok + " paintings=" + p.size());
        for (int[] v : p) System.out.println("  " + Arrays.toString(v) + " art=" + iq.values()[v[4]].A);
    }
}
