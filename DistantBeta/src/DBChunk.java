import java.io.*;
import java.util.zip.*;

/**
 * Per-chunk block data for the distant renderer. Every (x,z) column is stored as runs of materials from y = 0
 * upwards (air is material 0), so caves, overhangs, tree trunks and buildings are kept exactly. The meshes are
 * built from this: 1:1 cells are the real blocks, bigger cells use the block that fills most of the cell (air
 * included). Chunks are serialised into the world's DistantBetaCache.
 */
final class DBChunk {
    static final int H = 128;

    final int[] rs = new int[257];                            // index of the first run of each column
    short[] rm = new short[256];                              // run materials
    byte[] rl = new byte[256];                                // run lengths (1..128, unsigned)
    final byte[] ht = new byte[256];                          // y of the highest drawn block of each column (-1 = empty column)
    final int[] gt = new int[256];                            // biome grass colour (0xRRGGBB)
    final int[] lf = new int[256];                            // biome foliage colour
    final int[] wt = new int[256];                            // lit floor colour under the water / ice surface
    final byte[] bl = new byte[256];                          // block light (0..15) just above the top surface
    boolean lit;                                              // light data present (real chunks only)
    final int[] ls = new int[257];                            // index of the first light run of each column
    byte[] lv = new byte[0];                                  // light run values: sky light << 4 | block light
    byte[] ll = new byte[0];                                  // light run lengths (1..128, unsigned)
    byte src;                                                 // 0 = world generator, 1 = real world data
    int crc;                                                  // checksum of the live chunk this came from
    boolean derive;                                           // read from a compact cache entry: gt, lf and wt still have to be rebuilt (DBManager.derive)
    boolean exOk;                                             // shapes (ex, pn) were collected for this chunk (only chunks in the high detail ring get them)
    boolean exHd = true, exRot, exFlow;                       // what ex holds: the real shapes of the High Detail renderer (exHd), the blocks of Block Rotation (exRot), the levels of the flowing water and lava (exFlow)

    /** Does the chunk carry what is wanted now: the real shapes (hd), the blocks of Block Rotation (rot) and / or the levels of the flowing liquids (flow)? Nothing wanted: always. */
    boolean hasEx(boolean hd, boolean rot, boolean flow) { return (!hd && !rot && !flow) || (exOk && (!hd || exHd) && (!rot || exRot) && (!flow || exFlow)); }
    int[] ex = new int[0];                                    // blocks with a real shape for the ring: x | z << 4 | y << 8 | meta << 15 | id << 19 (bit 27: restore)
    byte signs;                                               // 0 = not looked at yet, 1 = no signs among the shapes (ex), 2 = has signs (DBManager.hasSigns)
    int[] pn = new int[0];                                    // paintings: x | z << 4 | y << 8 (the wall block) | direction << 15 | art << 17
    DBChunk base;                                             // Nether: this is a copy of base whose light has been spread across the chunk borders (DBLight); base is what the cache keeps
    DBChunk up;                                               // HeightsBeta: the blocks of this chunk at y 128..255, as a chunk of its own whose y 0 is y 128 (null: nothing there). Set by withUp only; never serialised with the chunk
    boolean upper;                                            // this chunk is such an upper layer (its cache entries are kept as they are: nothing is simplified)

    /** The top of the highest drawn block of column col in world y, the upper layer (y 128 and up) included; -1 = empty. */
    int topAt(int col) { return up != null && up.ht[col] >= 0 ? 128 + up.ht[col] : ht[col]; }

    /** hasEx for the chunk and its upper layer: both must carry what is wanted. */
    boolean hasExAll(boolean hd, boolean rot, boolean flow) { return hasEx(hd, rot, flow) && (up == null || up.hasEx(hd, rot, flow)); }

    /** Run-length encodes mats[(x*16+z)*128+y]. */
    void setFromDense(short[] mats) {
        int n = 0;
        for (int col = 0; col < 256; col++) {
            rs[col] = n;
            int base = col * H;
            int y = 0, top = -1;
            while (y < H) {
                short m = mats[base + y];
                int e = y + 1;
                while (e < H && mats[base + e] == m) e++;
                if (n == rm.length) { rm = java.util.Arrays.copyOf(rm, n * 2); rl = java.util.Arrays.copyOf(rl, n * 2); }
                rm[n] = m; rl[n] = (byte) (e - y); n++;
                if (m != 0) top = e - 1;
                y = e;
            }
            ht[col] = (byte) top;
        }
        rs[256] = n;
        rm = java.util.Arrays.copyOf(rm, n); rl = java.util.Arrays.copyOf(rl, n);
    }

    /** Run-length encodes the game's own light (nibble arrays, index (x*16+z)*128+y) of every column. */
    void setLight(byte[] sky, byte[] blk) {
        byte[] v = new byte[2048], l = new byte[2048];
        int n = 0;
        for (int col = 0; col < 256; col++) {
            ls[col] = n;
            final int base = col * H;
            int prev = -1, run = 0;
            for (int y = 0; y <= H; y++) {
                int cur = -2;
                if (y < H) {
                    final int i = base + y, sh = (i & 1) << 2;
                    cur = (((sky[i >> 1] >> sh) & 15) << 4) | ((blk[i >> 1] >> sh) & 15);
                }
                if (cur == prev) { run++; continue; }
                if (run > 0) {
                    if (n == v.length) { v = java.util.Arrays.copyOf(v, n * 2); l = java.util.Arrays.copyOf(l, n * 2); }
                    v[n] = (byte) prev; l[n] = (byte) run; n++;
                }
                prev = cur; run = 1;
            }
        }
        ls[256] = n;
        lv = java.util.Arrays.copyOf(v, n); ll = java.util.Arrays.copyOf(l, n);
        lit = true;
    }

    /** Expands the light runs to out[(x*16+z)*128+y] = sky light << 4 | block light. */
    void lightDense(byte[] out) {
        for (int col = 0; col < 256; col++) {
            int y = col * H;
            for (int r = ls[col]; r < ls[col + 1]; r++) {
                final int len = ll[r] & 0xFF;
                final byte v = lv[r];
                for (int k = 0; k < len; k++) out[y++] = v;
            }
        }
    }

    /**
     * A copy that shares everything with this chunk but the light, which is v (index (x*16+z)*128+y, sky light << 4 | block light). base of the copy is the chunk as the cache holds it:
     * the copy is only ever used for drawing (toBytes gives what the original gives).
     */
    DBChunk withLight(byte[] v) {
        final DBChunk o = new DBChunk();
        System.arraycopy(rs, 0, o.rs, 0, 257);
        o.rm = rm; o.rl = rl;
        System.arraycopy(ht, 0, o.ht, 0, 256); System.arraycopy(gt, 0, o.gt, 0, 256); System.arraycopy(lf, 0, o.lf, 0, 256);
        System.arraycopy(wt, 0, o.wt, 0, 256); System.arraycopy(bl, 0, o.bl, 0, 256);
        o.src = src; o.crc = crc; o.derive = derive;
        o.exOk = exOk; o.exHd = exHd; o.exRot = exRot; o.exFlow = exFlow; o.ex = ex; o.signs = signs; o.pn = pn;
        byte[] lvn = new byte[2048], lln = new byte[2048];
        int n = 0;
        for (int col = 0; col < 256; col++) {
            o.ls[col] = n;
            final int b0 = col * H;
            int prev = v[b0], run = 1;
            for (int y = 1; y <= H; y++) {
                if (y < H && v[b0 + y] == prev) { run++; continue; }
                if (n == lvn.length) { lvn = java.util.Arrays.copyOf(lvn, n * 2); lln = java.util.Arrays.copyOf(lln, n * 2); }
                lvn[n] = (byte) prev; lln[n] = (byte) run; n++;
                if (y < H) { prev = v[b0 + y]; run = 1; }
            }
        }
        o.ls[256] = n;
        o.lv = java.util.Arrays.copyOf(lvn, n); o.ll = java.util.Arrays.copyOf(lln, n);
        o.lit = true;
        o.base = base != null ? base : this;
        return o;
    }

    /**
     * A copy that shares everything with this chunk but the upper layer u (HeightsBeta, y 128..255; null = none). Like withLight it is only used for drawing: toBytes gives what the original gives,
     * and the tiles made from the chunk are made again because the chunk is another object.
     */
    DBChunk withUp(DBChunk u) {
        final DBChunk o = new DBChunk();
        System.arraycopy(rs, 0, o.rs, 0, 257);
        o.rm = rm; o.rl = rl;
        System.arraycopy(ht, 0, o.ht, 0, 256); System.arraycopy(gt, 0, o.gt, 0, 256); System.arraycopy(lf, 0, o.lf, 0, 256);
        System.arraycopy(wt, 0, o.wt, 0, 256); System.arraycopy(bl, 0, o.bl, 0, 256);
        o.lit = lit; System.arraycopy(ls, 0, o.ls, 0, 257); o.lv = lv; o.ll = ll;
        o.src = src; o.crc = crc; o.derive = derive;
        o.exOk = exOk; o.exHd = exHd; o.exRot = exRot; o.exFlow = exFlow; o.ex = ex; o.signs = signs; o.pn = pn;
        o.base = base != null ? base : this;
        o.up = u;
        return o;
    }

    /** Expands to out[(x*16+z)*128+y]. */
    void decode(short[] out) {
        for (int col = 0; col < 256; col++) {
            int y = col * H;
            for (int r = rs[col]; r < rs[col + 1]; r++) {
                int len = rl[r] & 0xFF;
                short m = rm[r];
                for (int k = 0; k < len; k++) out[y++] = m;
            }
        }
    }

    // ------------------------------------------------------------------ cache entries
    // Compact entry: MARK, then a deflate (level 9) stream. It stores only what cannot be rebuilt: the runs (materials as palette bytes, lengths
    // in a second stream, no per-column counts: a column ends when its lengths add up to 128), the light runs and the shapes. The heights come
    // from the runs; the biome colours and the floor colour under water are rebuilt by DBManager.derive. Hidden deep blocks are simplified first.
    // Older entries (a bare zlib stream, which never starts with MARK) are still read.
    static final int MARK = 0xB5;
    static final int PRUNE_DEPTH = 16;                         // blocks below the top of a column that always stay exactly as they were
    static int PRUNE_Y = 48;                                   // walled-in blocks below this height are simplified (config cacheHiddenDepth; 0 = nothing is simplified)

    static boolean compact(byte[] b) { return b != null && b.length > 0 && (b[0] & 0xFF) == MARK; }

    /** A full opaque block as the mesher sees it on 1:1 cells (half blocks and anything with a shape do not count). */
    private static boolean opaque(int m) {
        if (m == 0) return false;
        if ((DBBlocks.mFlag[m] & (DBBlocks.F_LIQ | DBBlocks.F_THIN | DBBlocks.F_HALF | DBBlocks.F_SSOL | DBBlocks.F_REPL)) != 0) return false;
        return !DBTextures.cut(DBBlocks.mTop[m]);
    }

    /**
     * Only the runs, with every block that nobody can see simplified: an opaque block that is deeper than PRUNE_DEPTH below the top of its
     * column, lies below the height PRUNE_Y and has opaque blocks on all six sides inside this chunk (columns on the chunk edge keep everything: the neighbour is unknown).
     * A stretch of such blocks becomes the material most of it already is, so ore, gravel and dirt pockets deep inside the rock stop
     * breaking the runs. Returns this chunk when nothing changes.
     */
    DBChunk pruned() {
        if (PRUNE_Y <= 0 || upper) return this;
        final int n = 16 * 16 * H;
        final short[] d = new short[n];
        decode(d);
        final boolean[] opq = new boolean[n];
        for (int i = 0; i < n; i++) opq[i] = opaque(d[i]);
        if (exOk) for (int e : ex) opq[((e & 15) * 16 + ((e >> 4) & 15)) * H + ((e >> 8) & 127)] = false;     // real shapes: not a wall, never touched
        final boolean[] wild = new boolean[n];
        boolean any = false;
        for (int x = 1; x < 15; x++) {
            for (int z = 1; z < 15; z++) {
                final int col = (x * 16 + z) * H, last = Math.min(ht[x * 16 + z] - PRUNE_DEPTH, PRUNE_Y - 1);
                for (int y = 0; y <= last; y++) {
                    final int i = col + y;
                    if (!opq[i] || !opq[i + 1] || (y > 0 && !opq[i - 1]) || !opq[i - H] || !opq[i + H] || !opq[i - 16 * H] || !opq[i + 16 * H]) continue;
                    wild[i] = true;
                    any = true;
                }
            }
        }
        if (!any) return this;
        final short[] cand = new short[16];
        final int[] cnt = new int[16];
        boolean changed = false;
        for (int c = 0; c < 256; c++) {
            final int col = c * H;
            for (int y = 0; y < H; y++) {
                if (!wild[col + y]) continue;
                int e = y;
                while (e < H && wild[col + e]) e++;
                int nc = 0;
                for (int k = y; k < e; k++) {
                    final short m = d[col + k];
                    int j = 0;
                    while (j < nc && cand[j] != m) j++;
                    if (j == nc) { if (nc == cand.length) continue; cand[nc] = m; cnt[nc] = 0; nc++; }
                    cnt[j]++;
                }
                int best = 0;
                for (int j = 1; j < nc; j++) if (cnt[j] > cnt[best]) best = j;
                for (int k = y; k < e; k++) if (d[col + k] != cand[best]) { d[col + k] = cand[best]; changed = true; }
                y = e;
            }
        }
        if (!changed) return this;
        final DBChunk w = new DBChunk();
        w.setFromDense(d);
        return w;
    }

    byte[] toBytes() {
        if (base != null) return base.toBytes();                  // the cache keeps the light the chunk was made with, not what spread into it from its neighbours
        final DBChunk w = pruned();                               // the runs that are written; everything else comes from this chunk
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(4096);
            bo.write(MARK);
            Deflater df = new Deflater(Deflater.BEST_COMPRESSION);
            DataOutputStream o = new DataOutputStream(new DeflaterOutputStream(bo, df, 4096));
            final int total = w.rs[256];
            // material numbers are only valid in this session: store what they mean (a palette of top / side / bottom tile and flags)
            final java.util.HashMap<Integer, Integer> pal = new java.util.HashMap<Integer, Integer>();
            final java.util.ArrayList<Integer> order = new java.util.ArrayList<Integer>();
            for (int i = 0; i < total; i++) {
                final int m = w.rm[i];
                if (m != 0 && !pal.containsKey(Integer.valueOf(m))) { pal.put(Integer.valueOf(m), Integer.valueOf(order.size() + 1)); order.add(Integer.valueOf(m)); }
            }
            final boolean wide = order.size() > 255;
            boolean anyBl = false;
            for (int i = 0; i < 256; i++) if (bl[i] != 0) { anyBl = true; break; }
            o.writeByte(src);
            o.writeInt(crc);
            o.writeByte((lit ? 1 : 0) | (exOk ? 2 : 0) | (anyBl ? 4 : 0) | (wide ? 8 : 0) | (exRot ? 16 : 0) | (exOk && !exHd ? 32 : 0) | (exFlow ? 64 : 0));
            o.writeShort(order.size());
            for (Integer m : order) { o.writeShort(DBBlocks.mTop[m.intValue()]); o.writeShort(DBBlocks.mSide[m.intValue()]); o.writeShort(DBBlocks.mBot[m.intValue()]); o.writeShort(DBBlocks.mFlag[m.intValue()]); }
            o.writeInt(total);
            for (int i = 0; i < total; i++) {
                final int pi = w.rm[i] == 0 ? 0 : pal.get(Integer.valueOf(w.rm[i])).intValue();
                if (wide) o.writeShort(pi); else o.writeByte(pi);
            }
            o.write(w.rl, 0, total);
            if (anyBl) o.write(bl);
            if (lit) {
                o.writeInt(ls[256]);
                o.write(lv, 0, ls[256]); o.write(ll, 0, ls[256]);
            }
            if (exOk) {
                o.writeInt(ex.length);
                for (int v : ex) o.writeInt(v);
                o.writeInt(pn.length);
                for (int v : pn) o.writeInt(v);
            }
            o.close();
            df.end();
            return bo.toByteArray();
        } catch (IOException e) { return null; }
    }

    /** Column starts from run lengths: a column ends when its runs add up to 128. Returns false when they do not. */
    private static boolean columns(byte[] len, int total, int[] start) {
        int n = 0;
        for (int col = 0; col < 256; col++) {
            start[col] = n;
            int sum = 0;
            while (sum < H) {
                if (n >= total || len[n] == 0) return false;
                sum += len[n] & 0xFF;
                n++;
            }
            if (sum != H) return false;
        }
        start[256] = n;
        return n == total;
    }

    static DBChunk fromBytes(byte[] b) {
        if (b == null || b.length < 2) return null;
        return compact(b) ? fromCompact(b) : fromOld(b);
    }

    private static DBChunk fromCompact(byte[] b) {
        try {
            DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(b, 1, b.length - 1)));
            DBChunk c = new DBChunk();
            c.src = in.readByte();
            c.crc = in.readInt();
            final int fl = in.readUnsignedByte();
            final boolean wide = (fl & 8) != 0;
            final int np = in.readUnsignedShort();
            final short[] pal = new short[np + 1];
            for (int i = 1; i <= np; i++) {
                final int top = in.readUnsignedShort(), side = in.readUnsignedShort(), bot = in.readUnsignedShort(), flag = in.readUnsignedShort();
                pal[i] = (short) DBBlocks.mat(top, side, bot, flag);          // this session's number for the same look
            }
            final int total = in.readInt();
            if (total < 256 || total > 256 * H) return null;
            c.rm = new short[total]; c.rl = new byte[total];
            final byte[] pi = new byte[wide ? 2 * total : total];
            in.readFully(pi);
            for (int i = 0; i < total; i++) {
                final int p = wide ? ((pi[2 * i] & 0xFF) << 8) | (pi[2 * i + 1] & 0xFF) : pi[i] & 0xFF;
                if (p > np) return null;
                c.rm[i] = pal[p];
            }
            in.readFully(c.rl);
            if (!columns(c.rl, total, c.rs)) return null;
            for (int col = 0; col < 256; col++) {                             // heights: the top of the highest run that is not air
                int y = 0, top = -1;
                for (int r = c.rs[col]; r < c.rs[col + 1]; r++) { y += c.rl[r] & 0xFF; if (c.rm[r] != 0) top = y - 1; }
                c.ht[col] = (byte) top;
            }
            if ((fl & 4) != 0) in.readFully(c.bl);
            c.lit = (fl & 1) != 0;
            if (c.lit) {
                final int lt = in.readInt();
                if (lt < 256 || lt > 256 * H) return null;
                c.lv = new byte[lt]; c.ll = new byte[lt];
                in.readFully(c.lv); in.readFully(c.ll);
                if (!columns(c.ll, lt, c.ls)) return null;
            }
            if ((fl & 2) != 0) {
                c.exOk = true;
                c.exRot = (fl & 16) != 0;
                c.exFlow = (fl & 64) != 0;
                c.exHd = (fl & 32) == 0;                                      // (entries of builds before Block Rotation hold the real shapes)
                final int ne = in.readInt();
                if (ne < 0 || ne > 32768 * 2) return null;
                c.ex = new int[ne]; for (int i = 0; i < ne; i++) c.ex[i] = in.readInt();
                final int np2 = in.readInt();
                if (np2 < 0 || np2 > 4096) return null;
                c.pn = new int[np2]; for (int i = 0; i < np2; i++) c.pn[i] = in.readInt();
            }
            c.derive = true;
            return c;
        } catch (IOException e) { return null; }
    }

    /** The format of builds before the compact one (kept readable so existing caches are not lost). */
    private static DBChunk fromOld(byte[] b) {
        try {
            DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(b)));
            DBChunk c = new DBChunk();
            c.src = in.readByte();
            c.crc = in.readInt();
            int total = in.readInt();
            if (total < 256 || total > 256 * H) return null;
            c.rm = new short[total]; c.rl = new byte[total];
            int n = 0;
            for (int col = 0; col < 256; col++) { c.rs[col] = n; n += in.readUnsignedShort(); }
            c.rs[256] = n;
            if (n != total) return null;
            final int np = in.readUnsignedShort();
            final short[] pal = new short[np + 1];
            for (int i = 1; i <= np; i++) {
                final int top = in.readUnsignedShort(), side = in.readUnsignedShort(), bot = in.readUnsignedShort(), flag = in.readUnsignedShort();
                pal[i] = (short) DBBlocks.mat(top, side, bot, flag);          // this session's number for the same look
            }
            for (int i = 0; i < total; i++) {
                final int pi = in.readUnsignedShort();
                if (pi > np) return null;
                c.rm[i] = pal[pi]; c.rl[i] = in.readByte();
            }
            in.readFully(c.ht);
            for (int i = 0; i < 256; i++) { c.gt[i] = in.readInt(); c.lf[i] = in.readInt(); c.wt[i] = in.readInt(); }
            in.readFully(c.bl);
            c.lit = in.readBoolean();
            if (c.lit) {
                int lt = in.readInt();
                if (lt < 256 || lt > 256 * H) return null;
                int ln = 0;
                for (int col = 0; col < 256; col++) { c.ls[col] = ln; ln += in.readUnsignedShort(); }
                c.ls[256] = ln;
                if (ln != lt) return null;
                c.lv = new byte[lt]; c.ll = new byte[lt];
                in.readFully(c.lv); in.readFully(c.ll);
            }
            try {
                c.exOk = in.readBoolean();
                int ne = in.readInt();
                if (ne >= 0 && ne <= 32768 * 2) { c.ex = new int[ne]; for (int i = 0; i < ne; i++) c.ex[i] = in.readInt(); }
                int np2 = in.readInt();
                if (np2 >= 0 && np2 <= 4096) { c.pn = new int[np2]; for (int i = 0; i < np2; i++) c.pn[i] = in.readInt(); }
            } catch (java.io.EOFException e) { c.exOk = false; c.ex = new int[0]; c.pn = new int[0]; }
            return c;
        } catch (IOException e) { return null; }
    }
}
