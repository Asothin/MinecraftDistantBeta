import java.io.*;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * The game's saved chunks. Beta 1.7.3 writes McRegion files (region/r.X.Z.mcr, 32x32 chunks each, DIM-1/region in the Nether);
 * worlds from before that have one c.x.z.dat file per chunk. Both hold the same chunk NBT, so both are read here.
 */
final class DBRegion {
    private DBRegion() {}

    private static final class Hdr { long checked, mod, len; int[] offsets, stamps; }
    private static final HashMap<String, Hdr> headers = new HashMap<String, Hdr>();

    static File regionFile(File dimDir, int cx, int cz) {
        return new File(new File(dimDir, "region"), "r." + (cx >> 5) + "." + (cz >> 5) + ".mcr");
    }

    static File legacyFile(File dimDir, int cx, int cz) {
        return new File(new File(new File(dimDir, Integer.toString(cx & 63, 36)), Integer.toString(cz & 63, 36)),
            "c." + Integer.toString(cx, 36) + "." + Integer.toString(cz, 36) + ".dat");
    }

    private static Hdr hdr(File f) {
        final long now = System.currentTimeMillis();
        final String k = f.getPath();
        synchronized (headers) {
            Hdr h = headers.get(k);
            if (h != null && now - h.checked < 3000) return h;     // the game rewrites the file now and then: looked at again every few seconds
            final long mod = f.lastModified(), len = f.length();
            if (h != null && h.mod == mod && h.len == len) { h.checked = now; return h; }
            if (h == null) h = new Hdr();
            h.offsets = null; h.stamps = null;
            if (len >= 8192) {
                try {
                    RandomAccessFile r = new RandomAccessFile(f, "r");
                    try {
                        byte[] b = new byte[8192];
                        r.readFully(b);
                        int[] o = new int[1024], t = new int[1024];
                        for (int i = 0; i < 1024; i++) {
                            o[i] = ((b[i * 4] & 255) << 24) | ((b[i * 4 + 1] & 255) << 16) | ((b[i * 4 + 2] & 255) << 8) | (b[i * 4 + 3] & 255);
                            t[i] = ((b[4096 + i * 4] & 255) << 24) | ((b[4097 + i * 4] & 255) << 16) | ((b[4098 + i * 4] & 255) << 8) | (b[4099 + i * 4] & 255);
                        }
                        h.offsets = o; h.stamps = t;
                    } finally { r.close(); }
                } catch (IOException e) { h.offsets = null; h.stamps = null; }
            }
            h.mod = mod; h.len = len; h.checked = now;
            headers.put(k, h);
            return h;
        }
    }

    /** Is there a saved chunk (either format)? */
    static boolean has(File dimDir, int cx, int cz) { return stamp(dimDir, cx, cz) >= 0; }

    /**
     * When the chunk was last saved (seconds, at least 1: the region file's own timestamp, or the file's date for the older format),
     * or -1 when it was never saved. Only the file header is read, and only every few seconds.
     */
    static int stamp(File dimDir, int cx, int cz) {
        if (dimDir == null) return -1;
        File rf = regionFile(dimDir, cx, cz);
        if (rf.isFile()) {
            Hdr h = hdr(rf);
            if (h != null && h.offsets != null) {
                final int i = (cx & 31) + (cz & 31) * 32;
                if (h.offsets[i] != 0) return Math.max(1, h.stamps[i]);
            }
        }
        File lf = legacyFile(dimDir, cx, cz);
        return lf.isFile() ? (int) Math.max(1, lf.lastModified() / 1000) : -1;
    }

    /** The chunk exactly as stored (still compressed): byte 0 = 1 (gzip) or 2 (zlib), then the compressed NBT. null when it was never saved. */
    static byte[] readRaw(File dimDir, int cx, int cz) throws IOException {
        if (dimDir == null) return null;
        File rf = regionFile(dimDir, cx, cz);
        if (rf.isFile()) {
            Hdr h = hdr(rf);
            final int off = h == null || h.offsets == null ? 0 : h.offsets[(cx & 31) + (cz & 31) * 32];
            if (off != 0) {
                RandomAccessFile r = new RandomAccessFile(rf, "r");
                try {
                    r.seek((off >> 8) * 4096L);
                    final int len = r.readInt();
                    if (len < 2 || len > (off & 255) * 4096) return null;
                    byte[] data = new byte[len];                  // [type][compressed data]
                    r.readFully(data);
                    return data[0] == 1 || data[0] == 2 ? data : null;
                } finally { r.close(); }
            }
        }
        File f = legacyFile(dimDir, cx, cz);
        if (!f.isFile()) return null;
        byte[] b = new byte[(int) f.length() + 1];
        b[0] = 1;
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try { in.readFully(b, 1, b.length - 1); } finally { in.close(); }
        return b;
    }

    // ---- region files only (HeightsBeta keeps its upper halves of chunks in region/r.X.Z.mcr, never in the older format)
    private static final HashMap<String, Long> absent = new HashMap<String, Long>();

    /** Like stamp, for a folder that only ever holds region files: -1 when the chunk is not in one. A region file that does not exist is not looked for again for a few seconds. */
    static int stampRegion(File dimDir, int cx, int cz) {
        if (dimDir == null) return -1;
        final File rf = regionFile(dimDir, cx, cz);
        final String k = rf.getPath();
        final long now = System.currentTimeMillis();
        synchronized (absent) {
            final Long t = absent.get(k);
            if (t != null && now - t.longValue() < 3000) return -1;
        }
        if (!rf.isFile()) {
            synchronized (absent) { if (absent.size() > 4096) absent.clear(); absent.put(k, Long.valueOf(now)); }
            return -1;
        }
        final Hdr h = hdr(rf);
        if (h != null && h.offsets != null) {
            final int i = (cx & 31) + (cz & 31) * 32;
            if (h.offsets[i] != 0) return Math.max(1, h.stamps[i]);
        }
        return -1;
    }

    /** Like readRaw, for a folder that only holds region files: null when the chunk is not in one. */
    static byte[] readRawRegion(File dimDir, int cx, int cz) throws IOException {
        if (stampRegion(dimDir, cx, cz) < 0) return null;
        final File rf = regionFile(dimDir, cx, cz);
        final Hdr h = hdr(rf);
        final int off = h == null || h.offsets == null ? 0 : h.offsets[(cx & 31) + (cz & 31) * 32];
        if (off == 0) return null;
        final RandomAccessFile r = new RandomAccessFile(rf, "r");
        try {
            r.seek((off >> 8) * 4096L);
            final int len = r.readInt();
            if (len < 2 || len > (off & 255) * 4096) return null;
            final byte[] data = new byte[len];
            r.readFully(data);
            return data[0] == 1 || data[0] == 2 ? data : null;
        } finally { r.close(); }
    }

    /** The chunk's NBT stream (the root tag follows), or null when it was never saved. */
    static InputStream open(File dimDir, int cx, int cz) throws IOException {
        byte[] raw = readRaw(dimDir, cx, cz);
        return raw == null ? null : inflate(raw);
    }

    /** Raw chunk bytes (see readRaw) as a stream of NBT. */
    static InputStream inflate(byte[] raw) throws IOException {
        final ByteArrayInputStream in = new ByteArrayInputStream(raw, 1, raw.length - 1);
        return raw[0] == 1 ? new GZIPInputStream(in) : new InflaterInputStream(in);
    }
}
