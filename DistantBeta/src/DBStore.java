import java.io.*;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;

/**
 * The world's DistantBetaCache folder: processed chunk columns stored in region files (16x16 chunks),
 * plus helpers that read the world's own saved chunks (Beta 1.7.3 c.x.z.dat files) so terrain that
 * was explored earlier, with every change the player made, can be shown without loading it.
 * Used by the worker thread only.
 */
final class DBStore {
    static final int MAGIC = 0x44424332, VER = 9;
    final File dir;               // .../saves/<world>/DistantBetaCache
    final File worldDir;          // .../saves/<world> (null in multiplayer)
    boolean enabled = true;       // false: never read or write DistantBetaCache (saved chunks are still readable)
    private final HashMap<Long, HashMap<Long, byte[]>> regions = new HashMap<Long, HashMap<Long, byte[]>>();
    private final HashMap<Long, Boolean> dirty = new HashMap<Long, Boolean>();

    DBStore(File worldDir) {
        this(worldDir, new File(worldDir, "DistantBetaCache"));
    }

    /** worldDir: where the game keeps the chunk files of the dimension (saves/&lt;world&gt; or saves/&lt;world&gt;/DIM-1); cacheDir: this mod's cache for it. */
    DBStore(File worldDir, File cacheDir) {
        this.worldDir = worldDir;
        this.dir = cacheDir;
    }

    private static Long rkey(int cx, int cz) { return Long.valueOf((((long) (cx >> 4)) << 32) ^ ((long) (cz >> 4) & 0xFFFFFFFFL)); }
    private static Long ckey(int cx, int cz) { return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL)); }

    private HashMap<Long, byte[]> region(int cx, int cz) {
        Long rk = rkey(cx, cz);
        HashMap<Long, byte[]> r = regions.get(rk);
        if (r != null) return r;
        r = new HashMap<Long, byte[]>();
        regions.put(rk, r);
        File f = new File(dir, "r." + (cx >> 4) + "." + (cz >> 4) + ".dbc");
        if (f.isFile()) {
            try {
                DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16));
                try {
                    if (in.readInt() != MAGIC || in.readInt() != VER) {
                        in.close();
                        f.delete();                                      // cache of an older version: throw it away
                    } else {
                        int n = in.readInt();
                        for (int i = 0; i < n; i++) {
                            int x = in.readInt(), z = in.readInt(), len = in.readInt();
                            byte[] b = new byte[len];
                            in.readFully(b);
                            r.put(ckey(x, z), b);
                        }
                    }
                } finally { in.close(); }
            } catch (Throwable t) {
                DBLog.log("[DistantBeta] cache region unreadable, rebuilding it: " + f.getName());
                r.clear();
            }
        }
        return r;
    }

    byte[] get(int cx, int cz) { return enabled ? region(cx, cz).get(ckey(cx, cz)) : null; }

    void put(int cx, int cz, byte[] b) {
        if (b == null || !enabled) return;
        region(cx, cz).put(ckey(cx, cz), b);
        dirty.put(rkey(cx, cz), Boolean.TRUE);
    }

    /** Takes the chunk out of the cache (HeightsBeta: its upper layer is gone). */
    void remove(int cx, int cz) {
        if (!enabled) return;
        if (region(cx, cz).remove(ckey(cx, cz)) != null) dirty.put(rkey(cx, cz), Boolean.TRUE);
    }

    // ---- details: populated (trees, cacti, ...) versions of chunks the game has not generated yet; removed once the real chunk is cached.
    // Stored like the main cache, in region files (details/r.X.Z.dbd, 16x16 chunks); only the most recently used regions stay in memory.
    // Older builds wrote one file per chunk (details/d.cx.cz.dbd): those are read into the region file the first time it is needed, then deleted.
    private static final int DMAGIC = 0x44424431, PMAGIC = 0x44424432, DMAX = 12;
    String detailDir = "details";
    private final java.util.LinkedHashMap<Long, HashMap<Long, byte[]>> dregions = new java.util.LinkedHashMap<Long, HashMap<Long, byte[]>>(16, 0.75f, true);
    private final java.util.HashSet<Long> ddirty = new java.util.HashSet<Long>();
    private final java.util.HashSet<Long> dscanned = new java.util.HashSet<Long>();

    File detailFile(int cx, int cz) { return new File(new File(dir, detailDir), "d." + cx + "." + cz + ".dbd"); }
    private File detailRegionFile(int rx, int rz) { return new File(new File(dir, detailDir), "r." + rx + "." + rz + ".dbd"); }

    private HashMap<Long, byte[]> detailRegion(int cx, int cz) {
        final Long rk = rkey(cx, cz);
        HashMap<Long, byte[]> r = dregions.get(rk);
        if (r != null) return r;
        r = new HashMap<Long, byte[]>();
        final int rx = cx >> 4, rz = cz >> 4;
        final File f = detailRegionFile(rx, rz);
        if (f.isFile()) {
            try {
                DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16));
                try {
                    if (in.readInt() == PMAGIC) {
                        final int n = in.readInt();
                        for (int i = 0; i < n; i++) {
                            final int x = in.readInt(), z = in.readInt(), len = in.readInt();
                            final byte[] b = new byte[len];
                            in.readFully(b);
                            r.put(ckey(x, z), b);
                        }
                    }
                } finally { in.close(); }
            } catch (Throwable t) {
                DBLog.log("[DistantBeta] details region unreadable, rebuilding it: " + f.getName());
                r.clear();
            }
        }
        if (dscanned.add(rk)) importOldDetails(rx, rz, r, rk);
        dregions.put(rk, r);
        while (dregions.size() > DMAX) {                          // least recently used first
            final java.util.Iterator<java.util.Map.Entry<Long, HashMap<Long, byte[]>>> it = dregions.entrySet().iterator();
            final java.util.Map.Entry<Long, HashMap<Long, byte[]>> e = it.next();
            if (e.getKey().equals(rk)) break;
            if (ddirty.remove(e.getKey())) writeDetailRegion(e.getKey(), e.getValue());
            it.remove();
        }
        return r;
    }

    /** One file per chunk (older builds) into the region; the files are deleted once the region file is written. */
    private void importOldDetails(int rx, int rz, HashMap<Long, byte[]> r, Long rk) {
        final java.util.ArrayList<File> done = new java.util.ArrayList<File>();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                final int x = (rx << 4) + dx, z = (rz << 4) + dz;
                final File f = detailFile(x, z);
                if (!f.isFile()) continue;
                done.add(f);
                try {
                    final DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)));
                    try {
                        if (in.readInt() == DMAGIC) {
                            final byte[] b = new byte[(int) f.length() - 4];
                            in.readFully(b);
                            final Long k = ckey(x, z);
                            if (!r.containsKey(k)) r.put(k, b);
                        }
                    } finally { in.close(); }
                } catch (Throwable t) { /* unreadable: dropped */ }
            }
        }
        if (done.isEmpty()) return;
        if (writeDetailRegion(rk, r)) for (File f : done) f.delete();
        else ddirty.add(rk);
    }

    private boolean writeDetailRegion(Long rk, HashMap<Long, byte[]> r) {
        final int rx = (int) (rk.longValue() >> 32), rz = (int) rk.longValue();
        final File f = detailRegionFile(rx, rz);
        if (r.isEmpty()) { f.delete(); return true; }
        final File tmp = new File(f.getParentFile(), "r." + rx + "." + rz + ".tmp");
        try {
            f.getParentFile().mkdirs();
            DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16));
            try {
                o.writeInt(PMAGIC); o.writeInt(r.size());
                for (java.util.Map.Entry<Long, byte[]> e : r.entrySet()) {
                    final long k = e.getKey().longValue();
                    o.writeInt((int) (k >> 32)); o.writeInt((int) k);
                    o.writeInt(e.getValue().length);
                    o.write(e.getValue());
                }
            } finally { o.close(); }
            if (f.exists()) f.delete();
            if (!tmp.renameTo(f)) { tmp.delete(); return false; }
            return true;
        } catch (Throwable t) {
            tmp.delete();
            DBLog.log("[DistantBeta] could not write details region: " + t);
            return false;
        }
    }

    byte[] getDetail(int cx, int cz) {
        if (!enabled) return null;
        return detailRegion(cx, cz).get(ckey(cx, cz));
    }

    void putDetail(int cx, int cz, byte[] b) {
        if (b == null || !enabled) return;
        detailRegion(cx, cz).put(ckey(cx, cz), b);
        ddirty.add(rkey(cx, cz));
    }

    /** The real chunk is cached now: its populated copy is no longer needed. */
    void dropDetail(int cx, int cz) {
        if (!enabled) return;
        final Long rk = rkey(cx, cz);
        HashMap<Long, byte[]> r = dregions.get(rk);
        if (r == null) {
            if (!dscanned.contains(rk)) { final File f = detailFile(cx, cz); if (f.isFile()) f.delete(); }
            if (!detailRegionFile(cx >> 4, cz >> 4).isFile()) return;       // nothing stored for this region: do not read it
            r = detailRegion(cx, cz);
        }
        if (r.remove(ckey(cx, cz)) != null) ddirty.add(rk);
    }

    void flush() {
        if (!enabled) return;
        if (!ddirty.isEmpty()) {
            for (Long rk : ddirty) {
                final HashMap<Long, byte[]> r = dregions.get(rk);
                if (r != null) writeDetailRegion(rk, r);
            }
            ddirty.clear();
        }
        if (dirty.isEmpty()) return;
        dir.mkdirs();
        for (Long rk : dirty.keySet()) {
            HashMap<Long, byte[]> r = regions.get(rk);
            if (r == null) continue;
            int rx = (int) (rk.longValue() >> 32), rz = (int) rk.longValue();
            File f = new File(dir, "r." + rx + "." + rz + ".dbc");
            File tmp = new File(dir, "r." + rx + "." + rz + ".tmp");
            try {
                DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16));
                try {
                    o.writeInt(MAGIC); o.writeInt(VER); o.writeInt(r.size());
                    for (java.util.Map.Entry<Long, byte[]> e : r.entrySet()) {
                        long k = e.getKey().longValue();
                        o.writeInt((int) (k >> 32)); o.writeInt((int) k);
                        o.writeInt(e.getValue().length);
                        o.write(e.getValue());
                    }
                } finally { o.close(); }
                if (f.exists()) f.delete();
                tmp.renameTo(f);
            } catch (Throwable t) {
                DBLog.log("[DistantBeta] could not write cache region: " + t);
            }
        }
        dirty.clear();
    }

    // ------------------------------------------------------------------ the game's own chunk files
    File chunkFile(int cx, int cz) {
        return new File(new File(new File(worldDir, Integer.toString(cx & 63, 36)), Integer.toString(cz & 63, 36)),
            "c." + Integer.toString(cx, 36) + "." + Integer.toString(cz, 36) + ".dat");
    }

    boolean hasSavedChunk(int cx, int cz) { return worldDir != null && DBRegion.has(worldDir, cx, cz); }

    /** Reads Blocks (32768) and Data (16384) of a saved chunk. */
    boolean readSavedChunk(int cx, int cz, byte[] blocks, byte[] meta) {
        return readSavedChunk(cx, cz, blocks, meta, new byte[16384], new byte[16384], new boolean[2]);
    }

    /** Also reads the saved sky and block light; lit[0] tells whether both were present. */
    boolean readSavedChunk(int cx, int cz, byte[] blocks, byte[] meta, byte[] sky, byte[] blk, boolean[] lit) {
        return readSavedChunk(cx, cz, blocks, meta, sky, blk, lit, null);
    }

    /** Also collects the chunk's paintings (when paints is not null) as {tileX, tileY, tileZ, direction, art index}. */
    boolean readSavedChunk(int cx, int cz, byte[] blocks, byte[] meta, byte[] sky, byte[] blk, boolean[] lit, java.util.ArrayList<int[]> paints) {
        if (worldDir == null) return false;                      // multiplayer: the server's chunks come through DBRemote
        try {
            InputStream raw = DBRegion.open(worldDir, cx, cz);       // region file (Beta 1.7.3) or the older one-file-per-chunk format
            if (raw == null) return false;
            DataInputStream in = new DataInputStream(new BufferedInputStream(raw, 1 << 16));
            try {
                if (in.readByte() != 10) return false;
                in.readUTF();
                boolean[] got = new boolean[4];
                compound(in, blocks, meta, sky, blk, got, paints);
                lit[0] = got[2] && got[3];
                return got[0];
            } finally { in.close(); }
        } catch (Throwable t) { return false; }
    }

    static void compound(DataInputStream in, byte[] blocks, byte[] meta, byte[] sky, byte[] blk, boolean[] got, java.util.ArrayList<int[]> paints) throws IOException {
        while (true) {
            int t = in.readByte();
            if (t == 0) return;
            String name = in.readUTF();
            if (t == 10) {
                compound(in, blocks, meta, sky, blk, got, paints);
            } else if (t == 9 && paints != null && name.equals("Entities")) {
                final int et = in.readByte(), n = in.readInt();
                for (int i = 0; i < n; i++) { if (et == 10) entity(in, paints); else payload(in, et); }
            } else if (t == 7 && name.equals("Blocks")) {
                int len = in.readInt();
                if (len == blocks.length) { in.readFully(blocks); got[0] = true; } else skip(in, len);
            } else if (t == 7 && name.equals("SkyLight")) {
                int len = in.readInt();
                if (len == sky.length) { in.readFully(sky); got[2] = true; } else skip(in, len);
            } else if (t == 7 && name.equals("BlockLight")) {
                int len = in.readInt();
                if (len == blk.length) { in.readFully(blk); got[3] = true; } else skip(in, len);
            } else if (t == 7 && name.equals("Data")) {
                int len = in.readInt();
                if (len == meta.length) { in.readFully(meta); got[1] = true; } else skip(in, len);
            } else {
                payload(in, t);
            }
        }
    }

    /** One entity compound: kept when it is a painting. */
    private static void entity(DataInputStream in, java.util.ArrayList<int[]> paints) throws IOException {
        String id = null, motive = null;
        int dir = 0, tx = 0, ty = 0, tz = 0;
        while (true) {
            final int t = in.readByte();
            if (t == 0) break;
            final String name = in.readUTF();
            if (t == 8 && name.equals("id")) id = in.readUTF();
            else if (t == 8 && name.equals("Motive")) motive = in.readUTF();
            else if (t == 1 && name.equals("Dir")) dir = in.readByte();
            else if (t == 3 && name.equals("TileX")) tx = in.readInt();
            else if (t == 3 && name.equals("TileY")) ty = in.readInt();
            else if (t == 3 && name.equals("TileZ")) tz = in.readInt();
            else payload(in, t);
        }
        if (!"Painting".equals(id) || motive == null) return;
        final iq[] arts = iq.values();
        for (int i = 0; i < arts.length; i++) if (arts[i].A.equals(motive)) { paints.add(new int[] {tx, ty, tz, dir & 3, i}); return; }
    }

    private static void skip(DataInputStream in, long n) throws IOException {
        byte[] b = new byte[4096];
        while (n > 0) {
            int r = in.read(b, 0, (int) Math.min(b.length, n));
            if (r < 0) throw new EOFException();
            n -= r;
        }
    }

    private static void payload(DataInputStream in, int t) throws IOException {
        switch (t) {
            case 1: skip(in, 1); break;
            case 2: skip(in, 2); break;
            case 3: case 5: skip(in, 4); break;
            case 4: case 6: skip(in, 8); break;
            case 7: skip(in, in.readInt()); break;
            case 8: in.readUTF(); break;
            case 9: {
                int et = in.readByte(), n = in.readInt();
                for (int i = 0; i < n; i++) payload(in, et);
                break;
            }
            case 10: {
                while (true) {
                    int ct = in.readByte();
                    if (ct == 0) break;
                    in.readUTF();
                    payload(in, ct);
                }
                break;
            }
            case 11: skip(in, 4L * in.readInt()); break;
            default: throw new IOException("bad tag " + t);
        }
    }
}
