import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multiplayer, option "serverChunks": saved chunks of the server's world. The worker asks for them (through the main thread, which owns
 * the connection); the server answers with the chunk as its world file stores it (compressed NBT), "none" (never saved: the generator's
 * terrain is right) or "same" (the chunk's save time is the one the client sent: its cached copy is current). What arrives is built exactly
 * like a chunk read from a single player save, so the cache comes out the same. The save time of every chunk taken from the server is
 * kept in stamps.dat next to the cache, which is how a chunk changed on the server since is noticed.
 */
final class DBRemote {
    static final Object NONE = new Object();            // the server has no saved chunk here
    static final Object SAME = new Object();            // the cached copy is the server's current one
    /** A chunk from the server: [type][compressed NBT] (see DBRegion.readRaw) and the time the server saved it. */
    static final class Data { final byte[] b; final int stamp; Data(byte[] b, int stamp) { this.b = b; this.stamp = stamp; } }

    final int dim, maxDist;                             // dimension (0 / -1), furthest chunk (in chunks) the server answers for
    /** key -> Long (asked at that time) | NONE | SAME | Data. */
    private final ConcurrentHashMap<Long, Object> st = new ConcurrentHashMap<Long, Object>();
    private final ConcurrentLinkedQueue<Long> out = new ConcurrentLinkedQueue<Long>();
    private final AtomicInteger inflight = new AtomicInteger();
    private final ConcurrentHashMap<Long, Integer> stamps = new ConcurrentHashMap<Long, Integer>();   // save time of the server's chunk held in the cache
    private volatile boolean stampsDirty;
    private File stampFile;
    volatile DBManager mgr;
    boolean noneInvalidates;                            // HeightsBeta's upper layers: a "none" for a chunk the cache holds a copy of makes the chunk again (the server's blocks up there are gone)
    private long lastRetry = System.currentTimeMillis();

    DBRemote(int dim, int maxDist) { this.dim = dim; this.maxDist = maxDist; }

    static Long key(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }

    // ------------------------------------------------------------------ stamps.dat
    void attach(File cacheDir) {
        stampFile = new File(cacheDir, "stamps.dat");
        try {
            if (!stampFile.isFile()) return;
            DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(stampFile)));
            try {
                if (in.readInt() != 0x44425354) return;                // "DBST"
                final int n = in.readInt();
                for (int i = 0; i < n; i++) { int cx = in.readInt(), cz = in.readInt(), s = in.readInt(); stamps.put(key(cx, cz), Integer.valueOf(s)); }
            } finally { in.close(); }
        } catch (Throwable t) { stamps.clear(); }
    }

    void flushStamps() {
        if (!stampsDirty || stampFile == null) return;
        stampsDirty = false;
        try {
            stampFile.getParentFile().mkdirs();
            File tmp = new File(stampFile.getPath() + ".tmp");
            DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)));
            try {
                o.writeInt(0x44425354); o.writeInt(stamps.size());
                for (Map.Entry<Long, Integer> e : stamps.entrySet()) { long k = e.getKey().longValue(); o.writeInt((int) (k >> 32)); o.writeInt((int) k); o.writeInt(e.getValue().intValue()); }
            } finally { o.close(); }
            stampFile.delete();
            tmp.renameTo(stampFile);
        } catch (Throwable t) { DBLog.log("[DistantBeta] could not write stamps.dat: " + t); }
    }

    int stampOf(int cx, int cz) { Integer s = stamps.get(key(cx, cz)); return s == null ? 0 : s.intValue(); }

    void setStamp(int cx, int cz, int s) { stamps.put(key(cx, cz), Integer.valueOf(s)); stampsDirty = true; }

    // ------------------------------------------------------------------ questions
    /** null = not asked yet; Long = asked; NONE; SAME; Data. */
    Object get(int cx, int cz) { return st.get(key(cx, cz)); }

    /** Worker thread: queue a question (once per session). */
    void want(int cx, int cz) {
        Long k = key(cx, cz);
        if (st.putIfAbsent(k, Long.valueOf(System.currentTimeMillis())) == null) out.add(k);
    }

    /** Main thread: the next questions to send as {cx, cz, save time held (0 = none)} triples, never more than 192 unanswered ones. */
    int[] drain(int max) {
        int room = Math.min(max, 192 - inflight.get());
        if (room <= 0) return null;
        final long now = System.currentTimeMillis();
        if (now - lastRetry > 8000) {                    // answers that never came (e.g. dropped by a busy server) are asked again
            lastRetry = now;
            for (Map.Entry<Long, Object> e : st.entrySet()) {
                Object v = e.getValue();
                if (v instanceof Long && now - ((Long) v).longValue() > 30000) { e.setValue(Long.valueOf(now)); out.add(e.getKey()); }
            }
        }
        int[] tmp = new int[room * 3];
        int n = 0;
        while (n < room) {
            Long k = out.poll();
            if (k == null) break;
            final int cx = (int) (k.longValue() >> 32), cz = (int) k.longValue();
            tmp[3 * n] = cx; tmp[3 * n + 1] = cz; tmp[3 * n + 2] = stampOf(cx, cz);
            n++;
        }
        if (n == 0) return null;
        inflight.addAndGet(n);
        return Arrays.copyOf(tmp, n * 3);
    }

    // ------------------------------------------------------------------ answers (main thread)
    private void answered(Object old) { if (old instanceof Long || old == null) inflight.decrementAndGet(); }

    void onChunk(int cx, int cz, int stamp, byte[] raw) {
        answered(st.put(key(cx, cz), new Data(raw, stamp)));
        DBManager m = mgr;
        if (m != null) m.invalidate(cx, cz);               // it was drawn from the generator (or an older copy) meanwhile: redo it from the real data
    }

    /** The chunk is in the cache now: later it is read from there (the data is let go). */
    void done(int cx, int cz, Object data) { st.replace(key(cx, cz), data, SAME); }

    void onNone(int cx, int cz) {
        answered(st.put(key(cx, cz), NONE));
        if (noneInvalidates && stamps.remove(key(cx, cz)) != null) {
            stampsDirty = true;
            DBManager m = mgr;
            if (m != null) m.invalidate(cx, cz);
        }
    }

    /** The cache lost the chunk the stamps say it has: it is asked for again, without a save time. */
    void again(int cx, int cz) {
        final Long k = key(cx, cz);
        stamps.remove(k); stampsDirty = true;
        st.remove(k);
        want(cx, cz);
    }

    void onSame(int cx, int cz) { answered(st.put(key(cx, cz), SAME)); }

    // ------------------------------------------------------------------ chunk (the same NBT a saved chunk file holds)
    static boolean decode(Data d, byte[] blocks, byte[] meta, byte[] sky, byte[] blk, boolean[] lit, ArrayList<int[]> paints) {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(DBRegion.inflate(d.b), 1 << 16));
            try {
                if (in.readByte() != 10) return false;
                in.readUTF();
                boolean[] got = new boolean[4];
                DBStore.compound(in, blocks, meta, sky, blk, got, paints);
                lit[0] = got[2] && got[3];
                return got[0];
            } finally { in.close(); }
        } catch (Throwable t) { return false; }
    }

    /** The packet's ints back to bytes: ints[off] = byte length, then 4 bytes per int. */
    static byte[] unpack(int[] ints, int off) {
        final int len = ints[off];
        if (len < 0 || len > (ints.length - off - 1) * 4) return null;
        byte[] b = new byte[len];
        for (int i = 0; i < len; i++) b[i] = (byte) (ints[off + 1 + (i >> 2)] >> (24 - ((i & 3) << 3)));
        return b;
    }

    static int[] pack(byte[] b, int[] head) {
        int[] r = new int[head.length + 1 + ((b.length + 3) >> 2)];
        System.arraycopy(head, 0, r, 0, head.length);
        r[head.length] = b.length;
        for (int i = 0; i < b.length; i++) r[head.length + 1 + (i >> 2)] |= (b[i] & 255) << (24 - ((i & 3) << 3));
        return r;
    }
}
