import java.io.File;
import java.lang.reflect.*;
import java.util.*;
public class MpTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd world = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
        mod_DistantBeta.distantDetails = Boolean.getBoolean("det"); mod_DistantBeta.radius = Integer.getInteger("rad", 192).intValue(); mod_DistantBeta.cache = true; mod_DistantBeta.liveUpdates = false;
        File root = new File(a[0], "servercache/test-id");
        DBNet.Session ses = new DBNet.Session(root, "test-id", false, 0);
        ses.remote = new DBRemote(0, 40);
        DBManager m = new DBManager(world, ses);
        m.setView(8.0, 70.0, 8.0, 128f);
        m.start();
        Field mapF = DBManager.class.getDeclaredField("map"); mapF.setAccessible(true);
        Map<Long, DBChunk> map = (Map<Long, DBChunk>) mapF.get(m);
        for (int i = 0; i < 600 && !(map.size() >= 200 && map.containsKey(Long.valueOf(DBRemote.key(10, 2))) && map.containsKey(Long.valueOf(DBRemote.key(10, 3)))); i++) Thread.sleep(100);   // (with Live Changes off the game's own area is made here too)
        System.out.println("chunks made: " + map.size() + ", asked the server about " + countAsked(ses.remote));
        // the server answers: chunk (10,2) has a saved version (all stone up to y=60), (10,3) has none
        byte[] bl = new byte[32768]; for (int i = 0; i < bl.length; i++) bl[i] = (byte) (i % 128 < 60 ? 1 : 0);
        byte[] pl = payload(bl);
        long k = DBRemote.key(10, 2);
        ses.remote.onChunk(10, 2, 100, pl);
        ses.remote.onNone(10, 3);
        int gaps = 0; long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 10000) { DBChunk c0 = map.get(Long.valueOf(k)); if (c0 == null) gaps++; else if (c0.src == 1) break; Thread.sleep(1); }
        System.out.println("replaced in " + (System.currentTimeMillis() - t0) + " ms, moments with the chunk missing: " + gaps);
        DBChunk c = map.get(Long.valueOf(k));
        System.out.println("chunk (10,2) src=" + (c == null ? "missing" : String.valueOf(c.src)) + ", chunk (10,3) src=" + map.get(DBRemote.key(10, 3)).src);
        m.stop = true; { Field thf = DBManager.class.getDeclaredField("thread"); thf.setAccessible(true); ((Thread) thf.get(m)).join(60000); }   // (it saves the cache and the stamps when it ends)
        String[] files = root.list();
        System.out.println("cache files in server folder: " + (files == null ? "none" : Arrays.toString(files)));
        DBStore st = new DBStore(null, root);
        DBChunk cc = DBChunk.fromBytes(st.get(10, 2));
        System.out.println("cached (10,2): src=" + cc.src + " reload ok");
        if (c == null || c.src != 1 || cc.src != 1) throw new Error("server data not used / cached");
        // second session: the cached chunk is drawn at once and checked against the server (its save time 100 goes along)
        for (int phase = 2; phase <= 3; phase++) {
            DBNet.Session s2 = new DBNet.Session(root, "test-id", false, 0);
            s2.remote = new DBRemote(0, 40);
            DBManager m3 = new DBManager(world, s2);
            m3.setView(8.0, 70.0, 8.0, 128f); m3.start();
            Map<Long, DBChunk> map3 = (Map<Long, DBChunk>) mapF.get(m3);
            for (int i = 0; i < 100 && !map3.containsKey(Long.valueOf(k)); i++) Thread.sleep(100);
            DBChunk shown = map3.get(Long.valueOf(k));
            System.out.println("phase " + phase + ": cached chunk shown at once: src=" + shown.src);
            int[] asked = null; int stampSent = -1;
            for (int i = 0; i < 100 && stampSent < 0; i++) { int[] q = s2.remote.drain(1000); if (q != null) for (int j = 0; j < q.length; j += 3) { if (q[j] == 10 && q[j + 1] == 2) stampSent = q[j + 2]; else s2.remote.onNone(q[j], q[j + 1]); } Thread.sleep(50); }   // (the other questions are answered so that the 192 in flight never block it)
            System.out.println("  asked the server for (10,2) holding save time " + stampSent);
            if (stampSent != 100) throw new Error("stamp not sent");
            if (phase == 2) { s2.remote.onSame(10, 2); Thread.sleep(500); System.out.println("  answer SAME: chunk kept, src=" + map3.get(Long.valueOf(k)).src); }
            else {
                byte[] bl2 = new byte[32768]; for (int i = 0; i < bl2.length; i++) bl2[i] = (byte) (i % 128 < 40 ? 1 : 0);   // the chunk was changed on the server
                s2.remote.onChunk(10, 2, 200, payload(bl2));
                for (int i = 0; i < 100; i++) { Thread.sleep(50); if (s2.remote.stampOf(10, 2) == 200) break; }
                DBChunk now = map3.get(Long.valueOf(k));
                System.out.println("  answer with newer data: stamp now " + s2.remote.stampOf(10, 2) + ", height changed: " + (now.ht[0] != shown.ht[0]));
                if (s2.remote.stampOf(10, 2) != 200) throw new Error("changed chunk not taken");
            }
            m3.stop = true; Thread.sleep(1500);
        }
        // no server mod: nothing cached
        File root2 = new File(a[0], "none");
        DBManager m2 = new DBManager(world, new DBNet.Session(null, null, false, 0));
        m2.setView(8.0, 70.0, 8.0, 128f); m2.start();
        Thread.sleep(3000); m2.stop = true; Thread.sleep(500);
        System.out.println("no-mod manager made chunks: " + ((Map) mapF.get(m2)).size() + ", cacheDir=" + m2.cacheDir());
    }
    static int countAsked(DBRemote r) { int n = 0; int[] q; while ((q = r.drain(1000)) != null) n += q.length / 2; return n; }
    static byte[] payload(byte[] blocks) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream o = new java.io.DataOutputStream(new java.util.zip.DeflaterOutputStream(bo));
        o.writeByte(10); o.writeUTF("");
        o.writeByte(10); o.writeUTF("Level");
        o.writeByte(7); o.writeUTF("Blocks"); o.writeInt(32768); o.write(blocks);
        o.writeByte(7); o.writeUTF("Data"); o.writeInt(16384); o.write(new byte[16384]);
        o.writeByte(0); o.writeByte(0); o.close();
        byte[] z = bo.toByteArray(); byte[] r = new byte[z.length + 1]; r[0] = 2; System.arraycopy(z, 0, r, 1, z.length); return r;
    }
}
