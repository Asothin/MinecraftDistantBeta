import java.io.*;
import java.util.*;
import java.util.zip.*;
public class ServerTest {
    static void nbtChunk(File f, byte[] blocks, byte[] data, byte[] sky, byte[] blk, boolean paint) throws Exception {
        f.getParentFile().mkdirs();
        DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(f)));
        o.writeByte(10); o.writeUTF("");
        o.writeByte(10); o.writeUTF("Level");
        o.writeByte(3); o.writeUTF("xPos"); o.writeInt(5);
        o.writeByte(7); o.writeUTF("Blocks"); o.writeInt(32768); o.write(blocks);
        o.writeByte(7); o.writeUTF("Data"); o.writeInt(16384); o.write(data);
        if (sky != null) { o.writeByte(7); o.writeUTF("SkyLight"); o.writeInt(16384); o.write(sky); o.writeByte(7); o.writeUTF("BlockLight"); o.writeInt(16384); o.write(blk); }
        o.writeByte(9); o.writeUTF("Entities"); o.writeByte(10); o.writeInt(paint ? 2 : 1);
        o.writeByte(8); o.writeUTF("id"); o.writeUTF("Zombie"); o.writeByte(0);
        if (paint) {
            o.writeByte(8); o.writeUTF("id"); o.writeUTF("Painting");
            o.writeByte(8); o.writeUTF("Motive"); o.writeUTF("Kebab");
            o.writeByte(1); o.writeUTF("Dir"); o.writeByte(2);
            o.writeByte(3); o.writeUTF("TileX"); o.writeInt(85); o.writeByte(3); o.writeUTF("TileY"); o.writeInt(70); o.writeByte(3); o.writeUTF("TileZ"); o.writeInt(-3);
            o.writeByte(0);
        }
        o.writeByte(0); o.writeByte(0); o.close();
    }
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        dir.mkdirs();
        // server.properties + level.dat with a seed
        FileWriter w = new FileWriter(new File(dir, "server.properties")); w.write("level-name=srvworld\n"); w.close();
        File lv = new File(dir, "srvworld"); lv.mkdirs();
        DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(new File(lv, "level.dat"))));
        o.writeByte(10); o.writeUTF(""); o.writeByte(10); o.writeUTF("Data"); o.writeByte(4); o.writeUTF("RandomSeed"); o.writeLong(-1234567890123L); o.writeByte(0); o.writeByte(0); o.close();
        Random r = new Random(5);
        byte[] bl = new byte[32768], da = new byte[16384], sk = new byte[16384], bk = new byte[16384];
        r.nextBytes(da); r.nextBytes(sk); r.nextBytes(bk);
        for (int i = 0; i < bl.length; i++) bl[i] = (byte) (i % 128 < 60 ? 1 : 0);
        nbtChunk(DBRegion.legacyFile(lv, 5, -3), bl, da, sk, bk, true);
        nbtChunk(DBRegion.legacyFile(lv, 6, -3), bl, da, null, null, false);
        DBStore st = new DBStore(lv);
        byte[] b2 = new byte[32768], d2 = new byte[16384], s2 = new byte[16384], k2 = new byte[16384];
        byte[] b3 = new byte[32768], d3 = new byte[16384], s3 = new byte[16384], k3 = new byte[16384];
        // legacy c.x.z.dat: sent as stored, read by the client like a save
        byte[] raw = DBRegion.readRaw(lv, 5, -3);
        boolean[] lit = new boolean[1]; ArrayList<int[]> paints = new ArrayList<int[]>();
        if (!DBRemote.decode(new DBRemote.Data(raw, 7), b2, d2, s2, k2, lit, paints) || !Arrays.equals(bl, b2) || !Arrays.equals(da, d2) || !Arrays.equals(sk, s2) || !Arrays.equals(bk, k2) || !lit[0]) throw new Error("legacy data mismatch");
        boolean[] lit3 = new boolean[2]; ArrayList<int[]> p3 = new ArrayList<int[]>();
        if (!st.readSavedChunk(5, -3, b3, d3, s3, k3, lit3, p3) || !Arrays.equals(b2, b3) || p3.size() != paints.size() || !Arrays.equals(p3.get(0), paints.get(0))) throw new Error("differs from the single player reader");
        System.out.println("legacy chunk: sent as stored (" + raw.length + " bytes), client read == single player read, paints " + Arrays.toString(paints.get(0)));
        // McRegion file (what Beta 1.7.3 writes): chunk (33,2) -> region/r.1.0.mcr, local (1,2)
        File tmp = new File(dir, "tmpchunk.dat"); nbtChunk(tmp, bl, da, sk, bk, true);
        java.io.ByteArrayOutputStream rawBo = new java.io.ByteArrayOutputStream();
        { GZIPInputStream gi = new GZIPInputStream(new FileInputStream(tmp)); byte[] buf = new byte[4096]; int n; while ((n = gi.read(buf)) > 0) rawBo.write(buf, 0, n); gi.close(); }
        java.io.ByteArrayOutputStream zBo = new java.io.ByteArrayOutputStream();
        { DeflaterOutputStream z = new DeflaterOutputStream(zBo); z.write(rawBo.toByteArray()); z.close(); }
        byte[] zb = zBo.toByteArray();
        File rf = DBRegion.regionFile(lv, 33, 2); rf.getParentFile().mkdirs();
        DataOutputStream ro = new DataOutputStream(new FileOutputStream(rf));
        byte[] hdr = new byte[8192];
        int idx = (33 & 31) + (2 & 31) * 32, sectors = (zb.length + 5 + 4095) / 4096;
        int off = (2 << 8) | sectors; hdr[4096 + idx * 4] = (byte) (1700000000 >> 24); hdr[4097 + idx * 4] = (byte) (1700000000 >> 16); hdr[4098 + idx * 4] = (byte) (1700000000 >> 8); hdr[4099 + idx * 4] = (byte) 1700000000; hdr[idx * 4] = (byte) (off >> 24); hdr[idx * 4 + 1] = (byte) (off >> 16); hdr[idx * 4 + 2] = (byte) (off >> 8); hdr[idx * 4 + 3] = (byte) off;
        ro.write(hdr); ro.writeInt(zb.length + 1); ro.writeByte(2); ro.write(zb); ro.write(new byte[sectors * 4096 - zb.length - 5]); ro.close();
        byte[] rraw = DBRegion.readRaw(lv, 33, 2);
        if (rraw == null || rraw[0] != 2) throw new Error("region chunk not read raw");
        if (!Arrays.equals(Arrays.copyOfRange(rraw, 1, rraw.length), zb)) throw new Error("raw bytes are not what the file holds");
        boolean[] litR = new boolean[1]; ArrayList<int[]> pR = new ArrayList<int[]>();
        if (!DBRemote.decode(new DBRemote.Data(rraw, 1234), b2, d2, s2, k2, litR, pR) || !Arrays.equals(bl, b2) || !Arrays.equals(sk, s2) || pR.size() != 1) throw new Error("region payload wrong");
        if (!st.hasSavedChunk(33, 2) || st.hasSavedChunk(34, 2)) throw new Error("hasSavedChunk wrong for region");
        boolean[] lit5 = new boolean[2]; ArrayList<int[]> p5 = new ArrayList<int[]>();
        if (!st.readSavedChunk(33, 2, b3, d3, s3, k3, lit5, p5) || !Arrays.equals(b3, bl) || !lit5[0]) throw new Error("single player read of region failed");
        if (DBRegion.readRaw(lv, 34, 2) != null || DBRegion.stamp(lv, 34, 2) != -1) throw new Error("empty region slot not none");
        System.out.println("McRegion chunk: raw bytes are the file's own, stamp " + DBRegion.stamp(lv, 33, 2) + " (header says 1700000000), client read OK");
        System.out.println("seed " + DBSrvChunks.readSeed(new File(lv, "level.dat")));
        int[] ints = DBRemote.pack(rraw, new int[] {0, 33, 2, 1234});
        Packet230ModLoader pk = new Packet230ModLoader(); pk.modId = 7; pk.packetType = 4; pk.dataInt = ints; pk.dataFloat = new float[0]; pk.dataString = new String[0];
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); pk.a(new DataOutputStream(bo));
        Packet230ModLoader pk2 = new Packet230ModLoader(); pk2.a(new DataInputStream(new ByteArrayInputStream(bo.toByteArray())));
        byte[] back = DBRemote.unpack(pk2.dataInt, 4);
        if (!Arrays.equals(back, rraw) || pk2.dataInt[1] != 33 || pk2.dataInt[3] != 1234) throw new Error("packet roundtrip failed");
        System.out.println("Packet230 roundtrip OK (" + bo.size() + " bytes on the wire for " + rraw.length + " chunk bytes)");
    }
}
