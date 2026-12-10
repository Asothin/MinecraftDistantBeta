/**
 * Nether: light across the borders between generated chunks.
 *
 * The block light of a generated chunk (DBManager.netherLight: the lava sea, glowstone, fire ...) is made from the blocks of that chunk alone, so it stops dead at the chunk's edge: the next
 * generated chunk is dark right up to the seam, and one block further it is lit by a source of its own. This lets the light of the neighbours flow in: every cell next to the border takes
 * (the light of the cell across the border - 1) when that is more, and the new levels spread through the see-through cells of the chunk, 1 less per block, like the game's own light does.
 *
 * It works on the chunks the mesher draws from and changes nothing in the cache: the copy of the chunk that comes out (DBChunk.withLight) shares all its data and writes the light it was
 * made with (base). It is always made from that original light plus what the four neighbours have now, so doing it again changes nothing, and the order the chunks arrive in does not matter.
 * Cells of lava, fire and glowstone count as 15 on the far side whatever the cached light says (the flood of a chunk treats lava and glowstone as solid, so their own cells hold 0).
 */
final class DBLight {
    private static final int GLOWSTONE_TILE = 105;
    private static final int MASK = (1 << 19) - 1;

    private final short[] mat = new short[32768];
    private final byte[] val = new byte[32768], cur = new byte[32768];
    private final int[] q = new int[MASK + 1];
    private final int[] across = new int[DBChunk.H];

    /** A cell of a source of light that the generator (and its populate) places in the Nether: its light is 15. */
    static boolean emits(int m) {
        if (m == 0) return false;
        final int t = DBBlocks.mTop[m];
        return t == DBTextures.LAVA || t == DBTextures.FIRE || t == GLOWSTONE_TILE;
    }

    private static boolean has(DBChunk c) { return c != null && c.lit; }

    /** Light of the cells of column col of chunk c across a border (index y): the light it holds, and 15 for what emits. */
    private void column(DBChunk c, int col) {
        java.util.Arrays.fill(across, 0);
        int y = 0;
        for (int r = c.ls[col]; r < c.ls[col + 1]; r++) {
            final int len = c.ll[r] & 0xFF, v = c.lv[r] & 15;
            if (v > 0) for (int k = y; k < y + len && k < DBChunk.H; k++) across[k] = v;
            y += len;
        }
        if (c.src != 0) return;                                  // a real chunk's light is the game's: its lava cells have 15 already
        y = 0;
        for (int r = c.rs[col]; r < c.rs[col + 1]; r++) {
            final int len = c.rl[r] & 0xFF;
            if (emits(c.rm[r])) for (int k = y; k < y + len && k < DBChunk.H; k++) across[k] = 15;
            y += len;
        }
    }

    /**
     * The chunk a with the light of its neighbours (west, east, north, south: null where there is none), or null when that changes nothing: a is returned as a new copy only when its light is
     * another one than it has now. Only generated chunks (src 0) with light data are changed; the neighbours' light is used as it is.
     */
    DBChunk spread(DBChunk a, DBChunk w, DBChunk e, DBChunk n, DBChunk s) {
        if (a == null || a.src != 0 || !a.lit) return null;
        if (!has(w) && !has(e) && !has(n) && !has(s)) return null;
        final DBChunk own = a.base != null ? a.base : a;           // the light the chunk was made with
        own.lightDense(val);
        boolean decoded = false, any = false;
        int head = 0, tail = 0;
        for (int side = 0; side < 4; side++) {
            final DBChunk nb = side == 0 ? w : side == 1 ? e : side == 2 ? n : s;
            if (!has(nb)) continue;
            for (int t = 0; t < 16; t++) {
                final int ca = side == 0 ? t : side == 1 ? 15 * 16 + t : side == 2 ? t * 16 : t * 16 + 15;           // the column of a next to the border
                final int cb = side == 0 ? 15 * 16 + t : side == 1 ? t : side == 2 ? t * 16 + 15 : t * 16;           // the column of the neighbour next to it
                column(nb, cb);
                for (int y = 0; y < DBChunk.H; y++) {
                    final int c = across[y] - 1;
                    if (c <= 0) continue;
                    final int i = ca * DBChunk.H + y;
                    if (c <= (val[i] & 15)) continue;
                    if (!decoded) { a.decode(mat); decoded = true; }
                    if (!DBManager.lightTrans(mat[i])) continue;
                    val[i] = (byte) ((val[i] & 0xF0) | c);
                    q[tail++ & MASK] = i;
                    any = true;
                }
            }
        }
        if (!any && a.base == null) return null;                   // nothing comes in, and the chunk is the original: nothing changes
        while (head != tail) {
            final int i = q[head++ & MASK];
            final int l = val[i] & 15;
            if (l <= 1) continue;
            for (int d = 0; d < 6; d++) {
                final int j = DBManager.nbr(i, d);
                if (j < 0 || (val[j] & 15) >= l - 1 || !DBManager.lightTrans(mat[j])) continue;
                val[j] = (byte) ((val[j] & 0xF0) | (l - 1));
                if (tail - head < MASK) q[tail++ & MASK] = j;
            }
        }
        if (a.base != null) {                                       // a has had light spread into it before: it changes when the light is another one now (more, or less when a neighbour was made again with less)
            a.lightDense(cur);
            if (java.util.Arrays.equals(val, cur)) return null;
        }
        return a.withLight(val);
    }
}
