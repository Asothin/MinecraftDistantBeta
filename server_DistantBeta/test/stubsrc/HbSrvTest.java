import java.io.*;
import java.util.*;

/** The server side of the HeightsBeta chunks: hello flag 4, dimension 1 questions answered from &lt;level&gt;/HeightsBeta/region only. Run in an empty working folder. */
public class HbSrvTest {
    static int fail;
    static void check(boolean ok, String what) { System.out.println((ok ? "ok:   " : "FAIL: ") + what); if (!ok) fail++; }

    static List<Packet230ModLoader> drain(long waitMs) throws Exception {
        Thread.sleep(waitMs);
        final List<Packet230ModLoader> r = new ArrayList<Packet230ModLoader>();
        synchronized (ModLoaderMp.sent) { for (Object[] o : ModLoaderMp.sent) r.add((Packet230ModLoader) o[1]); ModLoaderMp.sent.clear(); }
        return r;
    }
    static Packet230ModLoader req(int dim, int... trip) { Packet230ModLoader q = new Packet230ModLoader(); q.packetType = 3; q.dataInt = new int[1 + trip.length]; q.dataInt[0] = dim; System.arraycopy(trip, 0, q.dataInt, 1, trip.length); return q; }
    static int count(List<Packet230ModLoader> l, int type) { int n = 0; for (Packet230ModLoader p : l) if (p.packetType == type) n++; return n; }

    public static void main(String[] a) throws Exception {
        final File dir = new File(a[0]); dir.mkdirs();
        { FileWriter w = new FileWriter(new File(dir, "server.properties")); w.write("level-name=srvworld\n"); w.close(); }
        new File(dir, "config").mkdirs();
        { FileWriter w = new FileWriter(new File(dir, "config/DistantBetaServer.properties")); w.write("distantChunkStreaming=true\nstreamChunksPerSecond=500\nstreamPlayerChunksPerSecond=0\n"); w.close(); }
        final File lv = new File(dir, "srvworld"); lv.mkdirs();
        { DataOutputStream o = new DataOutputStream(new java.util.zip.GZIPOutputStream(new FileOutputStream(new File(lv, "level.dat"))));
          o.writeByte(10); o.writeUTF(""); o.writeByte(10); o.writeUTF("Data"); o.writeByte(4); o.writeUTF("RandomSeed"); o.writeLong(42L); o.writeByte(0); o.writeByte(0); o.close(); }
        final Random r = new Random(3);
        final byte[] bl = new byte[32768], da = new byte[16384], sk = new byte[16384], bk = new byte[16384];
        for (int i = 0; i < bl.length; i++) bl[i] = (byte) (i % 128 < 60 ? 1 : 0);
        ServerTest.nbtChunk(DBRegion.legacyFile(lv, 5, -3), bl, da, sk, bk, false);                // an ordinary chunk of the world (old file layout)
        final File hb = new File(lv, "HeightsBeta");
        final dl A = new dl();

        // 1. no HeightsBeta here: nothing changes for the clients, and dimension 1 questions are not answered
        System.setProperty("user.dir", dir.getPath());
        mod_DistantBetaMp m = new mod_DistantBetaMp();
        Packet230ModLoader h = new Packet230ModLoader(); h.packetType = 1; h.dataInt = new int[] {2, 0};
        m.HandlePacket(h, A);
        List<Packet230ModLoader> got = drain(50);
        check(got.size() == 1 && got.get(0).packetType == 2 && got.get(0).dataInt[1] == 3, "no HeightsBeta: hello flags are 1 | 2 (" + (got.isEmpty() ? "-" : String.valueOf(got.get(0).dataInt[1])) + ")");
        m.HandlePacket(req(1, 33, 2, 0), A);
        m.HandlePacket(req(0, 5, -3, 0), A);
        got = drain(400);
        check(count(got, 4) == 1 && got.get(0).dataInt[0] == 0 && count(got, 5) == 0 && count(got, 6) == 0, "no HeightsBeta: a question for dimension 1 is ignored, the ordinary chunk is sent as before (" + got.size() + " packets)");

        // 2. HeightsBeta saved some chunks: flag 4
        final byte[] ub = new byte[32768], ud = new byte[16384], us = new byte[16384], uk = new byte[16384];
        for (int i = 0; i < ub.length; i++) ub[i] = (byte) (i % 128 == 72 ? 4 : 0);
        HbRegion.put(DBRegion.regionFile(hb, 33, 2), 33, 2, HbRegion.nbt(33, 2, ub, ud, us, uk, null, null), 1700000500);
        HbRegion.put(DBRegion.regionFile(hb, 34, 2), 34, 2, HbRegion.nbt(34, 2, ub, ud, us, uk, null, null), 1700000600);
        { final File f = DBRegion.legacyFile(hb, 5, -3); ServerTest.nbtChunk(f, ub, ud, us, uk, false); }     // an old-format file there: never looked at
        m.HandlePacket(h, A);
        got = drain(50);
        check(got.size() == 1 && got.get(0).dataInt[1] == 7, "HeightsBeta saved chunks: hello flags 1 | 2 | 4 (" + (got.isEmpty() ? "-" : String.valueOf(got.get(0).dataInt[1])) + ")");

        // 3. the answers: chunk / same / none, each marked dimension 1
        m.HandlePacket(req(1, 33, 2, 5, 34, 2, 1700000600, 40, 40, 0, 5, -3, 0), A);
        got = drain(600);
        Packet230ModLoader chunk = null, same = null, none = null;
        for (Packet230ModLoader p : got) { if (p.packetType == 4) chunk = p; else if (p.packetType == 6) same = p; else if (p.packetType == 5) none = p; }
        check(chunk != null && chunk.dataInt[0] == 1 && chunk.dataInt[1] == 33 && chunk.dataInt[2] == 2 && chunk.dataInt[3] == 1700000500, "a chunk HeightsBeta has saved is sent, marked dimension 1, with its save time");
        if (chunk != null) {
            final byte[] raw = DBRemote.unpack(chunk.dataInt, 4);
            final byte[] want = DBRegion.readRawRegion(hb, 33, 2);
            check(Arrays.equals(raw, want), "... as the region file stores it");
            final byte[] b2 = new byte[32768], d2 = new byte[16384], s2 = new byte[16384], k2 = new byte[16384];
            final boolean[] lit = new boolean[1]; final ArrayList<int[]> pt = new ArrayList<int[]>();
            check(DBRemote.decode(new DBRemote.Data(raw, 1700000500), b2, d2, s2, k2, lit, pt) && Arrays.equals(b2, ub), "... and the client reads the blocks of the upper half from it");
        }
        check(same != null && same.dataInt[0] == 1 && same.dataInt.length == 3 && same.dataInt[1] == 34 && same.dataInt[2] == 2, "a chunk the client holds with the same save time: 'same' (dimension 1)");
        check(none != null && none.dataInt[0] == 1 && none.dataInt.length == 5 && none.dataInt[1] == 40 && none.dataInt[3] == 5, "chunks HeightsBeta has not saved (no region file, an old-format file): 'none' (dimension 1), nothing is read or made");
        check(count(got, 4) == 1, "nothing else is sent (" + got.size() + " packets)");

        // 4. the ordinary dimensions are what they were
        m.HandlePacket(req(0, 5, -3, 0, 33, 2, 0), A);
        got = drain(500);
        int c0 = 0, n0 = 0;
        for (Packet230ModLoader p : got) { if (p.packetType == 4 && p.dataInt[0] == 0 && p.dataInt[1] == 5) c0++; if (p.packetType == 5 && p.dataInt[0] == 0 && p.dataInt[1] == 33) n0++; }
        check(c0 == 1 && n0 == 1, "dimension 0: the world's chunk is sent, the HeightsBeta chunk of the same place is not mistaken for it (" + c0 + " chunks, " + n0 + " none)");
        check(!new File(hb, "DistantBetaCache").exists() && !new File(hb, "region").getName().isEmpty() && new File(hb, "region/r.1.0.mcr").isFile(), "nothing is written into HeightsBeta's folder");
        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILED");
        System.exit(fail == 0 ? 0 : 1);
    }
}
