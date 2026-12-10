import java.util.Arrays;

/**
 * Block table for the distant renderer (Beta 1.7.3 ids): which blocks are drawn, which terrain.png
 * tile each face uses, which blocks give light, and how partial blocks are simplified.
 *
 * Kinds:  NONE     not drawn (plants, torches, signs, buttons, glass ...)
 *         SOLID    drawn as a full block (stairs, cactus, portal, farmland, beds ... included)
 *         WATER    translucent water (shaded by the mesher)
 *         ICE      translucent ice (shaded by the mesher)
 *         HALF     slab / door / trapdoor: half a block at 1:1, a full block on bigger cells
 *         FENCE    fence: posts joined by bars at 1:1, a full block on bigger cells
 *         FLAT     rails, ladders, snow layers: only a flat texture over the block below
 *         CROP     wheat: drawn only when fully grown
 *
 * The high detail ring (config highDetailRender) replaces the simple versions of these by the real shapes: plants, torches, stairs,
 * rails, ladders, levers, buttons, redstone, repeaters, signs, beds and so on. Those are "extras" that the chunk keeps next to its
 * materials (see extras()) and that only exist for chunks in the ring.
 */
final class DBBlocks {
    static final int NONE = 0, SOLID = 1, WATER = 2, ICE = 3, HALF = 4, FENCE = 5, FLAT = 6, CROP = 7, FIRE = 8;
    static final int F_LIQ = 1, F_ICE = 2, F_HALF = 4, F_FENCE = 8, F_FIRE = 16, F_DOOR = 32, F_TRAP = 256,
        F_SHAPE = 1 << 12, F_REPL = 1 << 13, F_SSOL = 1 << 26, F_ORIENT = 1 << 27, F_THIN = 8 | 16 | 32 | 256 | (1 << 12);   // trapdoor: bits 9-11 = metadata & 7   // door: bits 6-7 = which side of the block it stands on
    static final int F_FLOW = 1 << 28;                  // Flowing Liquids: water / lava with its level (bits 22-25) in the mesher's grid (never stored, never a key of mat())
    // shapes of the high detail ring (only ever in the mesher's grid, never stored): bits 14-21 = block id, 22-25 = metadata;
    // F_REPL: replaces the cell's cube (stairs, beds, cane, ripe wheat) instead of only filling air; F_SSOL: light does not pass through
    static int shId(int flag) { return (flag >> 14) & 255; }
    static int shMeta(int flag) { return (flag >> 22) & 15; }
    static int trapMat(int meta) { return mat(4, DBTextures.opq(84), 4, F_TRAP | ((meta & 7) << 9)); }

    /** Door material: lower/upper half, d = metadata of the lower half (rotation, open). */
    static int doorMat(int id, boolean upper, int d) {
        final boolean iron = id == 71;
        final int state = (d & 4) == 0 ? ((d & 3) - 1) & 3 : d & 3;
        final int face = DBTextures.opq(iron ? (upper ? 82 : 98) : (upper ? 81 : 97)), edge = iron ? 22 : 4;
        return mat(edge, face, edge, F_DOOR | (state << 6));
    }           // material flags

    private static final int[] KIND = new int[256];
    private static final int[] TOP = new int[256], SIDE = new int[256], BOT = new int[256];
    private static final int[] LIGHT = new int[256];
    static int lightOf(int id) { return LIGHT[id & 255]; }

    // ---- material registry (worker thread only) ----
    private static final int MAXM = 8192;
    static final int[] mTop = new int[MAXM], mSide = new int[MAXM], mBot = new int[MAXM], mFlag = new int[MAXM];
    /** Block Rotation: the six faces (-y, +y, -z, +z, -x, +x) of a material with F_ORIENT, each tile | direction the tile's top points to << 16 (a direction code like the face index); null for every other material. */
    static final int[][] mFace = new int[MAXM][];
    private static final java.util.HashMap<String, Integer> oIdx = new java.util.HashMap<String, Integer>();
    private static int nm = 1;
    private static final java.util.HashMap<Long, Integer> mIdx = new java.util.HashMap<Long, Integer>();

    static synchronized int mat(int top, int side, int bot, int flag) {   // (the mesher threads register shape materials too)
        long k = ((long) top << 52) | ((long) side << 40) | ((long) bot << 28) | flag;
        Integer v = mIdx.get(Long.valueOf(k));
        if (v != null) return v.intValue();
        if (nm >= MAXM) return 1;
        int m = nm++;
        mTop[m] = top; mSide[m] = side; mBot[m] = bot; mFlag[m] = flag;
        mIdx.put(Long.valueOf(k), Integer.valueOf(m));
        return m;
    }

    private static void s(int id, int kind, int top, int side, int bot) {
        KIND[id] = kind; TOP[id] = top; SIDE[id] = side; BOT[id] = bot;
    }
    private static void s(int id, int tile) { s(id, SOLID, tile, tile, tile); }

    static {
        Arrays.fill(KIND, NONE);
        s(1, 1); s(2, SOLID, 0, 3, 2); s(3, 2); s(4, 16); s(5, 4); s(7, 17);
        s(8, WATER, 205, 205, 205); s(9, WATER, 205, 205, 205);
        s(10, 237); s(11, 237);
        s(12, 18); s(13, 19); s(14, 32); s(15, 33); s(16, 34);
        s(17, SOLID, 21, 20, 21); s(18, SOLID, 53, 53, 53);
        s(19, 48); s(20, 49);                              // glass: alpha-tested cutout
         s(21, 160); s(22, 144);
        s(23, SOLID, 62, 45, 62); s(24, SOLID, 176, 192, 208); s(25, SOLID, 75, 74, 74);
        s(26, SOLID, 134, 4, 4);                         // bed -> full block
        s(27, FLAT, 179, 179, 179); s(28, FLAT, 195, 195, 195); s(66, FLAT, 128, 128, 128);
        s(70, FLAT, 1, 1, 1); s(72, FLAT, 4, 4, 4);        // pressure plates: a flat texture on the block below, like snow layers
        s(29, 107); s(33, 107);                          // pistons
        s(35, 64);
        s(41, 23); s(42, 22);
        s(43, SOLID, 6, 5, 6); s(44, HALF, 6, 5, 6);
        s(45, 7); s(46, SOLID, 9, 8, 10); s(47, SOLID, 4, 35, 4); s(48, 36); s(49, 37);
        s(51, FIRE, 31, 31, 31);                        // fire: crossed flame planes at 1:1
        s(52, 65);                                       // spawner
        s(53, 4); s(67, 16);                             // stairs -> full block
        s(54, SOLID, 25, 26, 25);
        s(56, 50); s(57, 24);
        s(58, SOLID, 43, 60, 4);
        s(59, CROP, DBTextures.opq(95), DBTextures.opq(95), DBTextures.opq(95));
        s(60, SOLID, 87, 2, 2);                          // farmland -> full block
        s(61, SOLID, 62, 45, 62); s(62, SOLID, 62, 45, 62);
        s(64, HALF, 4, 4, 4); s(71, HALF, 22, 22, 22); s(96, HALF, 4, 4, 4);
        s(65, FLAT, 83, 83, 83);
        s(73, 51); s(74, 51);
        s(78, FLAT, 66, 66, 66);
        s(79, ICE, 67, 67, 67);
        s(80, 66);
        s(81, SOLID, 69, 70, 71);                        // cactus -> full block
        s(82, 72);
        s(83, DBTextures.opq(73));                       // sugar cane -> full block with its tile made opaque
        s(84, SOLID, 75, 74, 74);
        s(85, FENCE, 4, 4, 4);
        s(86, SOLID, 102, 118, 102);
        s(87, 103); s(88, 104); s(89, 105);
        s(90, 14);                                       // nether portal -> full block
        s(91, SOLID, 102, 118, 102);

        LIGHT[10] = 15; LIGHT[11] = 15; LIGHT[50] = 14; LIGHT[51] = 15; LIGHT[62] = 13; LIGHT[74] = 9;
        LIGHT[76] = 7; LIGHT[89] = 15; LIGHT[90] = 11; LIGHT[91] = 15;
    }


    // ------------------------------------------------------------------ real shapes of the high detail ring
    static boolean hasShape(int id) {
        switch (id) {
            case 6: case 26: case 27: case 28: case 30: case 31: case 32: case 37: case 38: case 39: case 40: case 50: case 53: case 55:
            case 59: case 63: case 65: case 66: case 67: case 68: case 69: case 75: case 76: case 77: case 83: case 93: case 94:
                return true;
            default: return false;
        }
    }

    /** Material of a block that the ring draws with its real shape (0 = none). top is the main texture tile of the shape. */
    static int shapeMat(int id, int meta) {
        int top, flag = F_SHAPE | (id << 14) | ((meta & 15) << 22);
        switch (id) {
            case 6: top = (meta & 3) == 1 ? 63 : (meta & 3) == 2 ? 79 : 15; break;
            case 30: top = 11; break;
            case 31: top = (meta & 3) == 1 ? 39 : (meta & 3) == 2 ? 56 : 55; break;
            case 32: top = 55; break;
            case 37: top = 13; break;
            case 38: top = 12; break;
            case 39: top = 29; break;
            case 40: top = 28; break;
            case 59: top = 88 + Math.min(meta & 15, 7); flag |= F_REPL; break;
            case 83: top = 73; flag |= F_REPL; break;
            case 50: top = 80; break;
            case 75: top = 115; break;
            case 76: top = 99; break;
            case 53: top = 4; flag |= F_REPL | F_SSOL; break;
            case 67: top = 16; flag |= F_REPL | F_SSOL; break;
            case 26: top = 134; flag |= F_REPL | F_SSOL; break;
            case 63: case 68: top = 4; break;
            case 65: top = 83; break;
            case 66: top = (meta & 15) < 6 ? 128 : 112; break;
            case 27: top = (meta & 8) != 0 ? 179 : 163; break;
            case 28: top = 195; break;
            case 69: top = 16; break;
            case 77: top = 1; break;
            case 55: top = 164; break;
            case 93: top = 131; break;
            case 94: top = 147; break;
            default: return 0;
        }
        return mat(top, 0, 0, flag);
    }

    private static final int[] SHC = new int[4096], MTC = new int[4096];       // (id, meta) -> material + 1 ... lazily, 0 = not computed, -1 = none

    /** shapeMat() for the mesher threads: remembers the result (a benign race: every thread computes the same number). */
    static int shapeMatC(int id, int meta) {
        final int k = ((id & 255) << 4) | (meta & 15);
        int v = SHC[k];
        if (v == 0) { v = shapeMat(id & 255, meta & 15); SHC[k] = v == 0 ? -1 : v; }
        return v < 0 ? 0 : v;
    }

    /** material() for the mesher threads, remembered like shapeMatC(). */
    static int materialC(int id, int meta) {
        final int k = ((id & 255) << 4) | (meta & 15);
        int v = MTC[k];
        if (v == 0) { v = material(id & 255, meta & 15); MTC[k] = v == 0 ? -1 : v; }
        return v < 0 ? 0 : v;
    }

    // ------------------------------------------------------------------ Block Rotation (blockRotation)
    // Blocks whose faces depend on how they were placed or what stands next to them: furnace, dispenser, pumpkin, crafting table, piston (and its arm), chest, lever,
    // and the slab with the metadata the game gives one tile on every face. Like the real shapes they are "extras" of the chunk (the chunk keeps the plain cube), and
    // their materials only exist in the mesher's grid (never stored).

    /** Does Block Rotation look at this block (meta = its metadata; the slabs only from metadata 4 on, where the game draws tile 6 on every face)? */
    static boolean rotId(int id, int meta) {
        switch (id) {
            case 23: case 33: case 29: case 34: case 54: case 58: case 61: case 62: case 69: case 86: case 91: return true;
            case 43: case 44: return meta >= 4;
            default: return false;
        }
    }

    /** The six faces from their tiles (bottom, top, -z, +z, -x, +x), the tiles upright (the top and the bottom with their top towards -z). */
    static int[] six(int bot, int top, int nz, int pz, int nx, int px) {
        return new int[] {bot | (2 << 16), top | (2 << 16), nz | (1 << 16), pz | (1 << 16), nx | (1 << 16), px | (1 << 16)};
    }

    /** A material with faces of its own (grid only; flags: F_ORIENT and F_REPL: it takes the place of the plain cube). */
    static synchronized int omat(int[] faces, int flag) {
        final String k = java.util.Arrays.toString(faces) + "/" + flag;
        Integer v = oIdx.get(k);
        if (v != null) return v.intValue();
        if (nm >= MAXM) return 1;
        final int m = nm++;
        mTop[m] = faces[1] & 0xFFFF; mSide[m] = faces[3] & 0xFFFF; mBot[m] = faces[0] & 0xFFFF;
        mFlag[m] = flag | F_ORIENT | F_REPL;
        mFace[m] = faces.clone();
        oIdx.put(k, Integer.valueOf(m));
        return m;
    }

    /** Block of the front face of a furnace / dispenser / chest ... : the face whose number is the metadata (2 = -z, 3 = +z, 4 = -x, 5 = +x). */
    private static int[] fronted(int bot, int top, int front, int frontTile, int sideTile) {
        return six(bot, top, front == 2 ? frontTile : sideTile, front == 3 ? frontTile : sideTile, front == 4 ? frontTile : sideTile, front == 5 ? frontTile : sideTile);
    }

    /**
     * The material Block Rotation puts in the grid for a block (0 = nothing: the plain cube stays, and the chest, which looks at its neighbours, is done by the mesher).
     * The tiles are the game's own (BlockFurnace, BlockDispenser, BlockPumpkin, BlockWorkbench, BlockPistonBase, BlockPistonExtension, BlockStep).
     */
    static int rotMat(int id, int meta) {
        meta &= 15;
        switch (id) {
            case 61: case 62: return omat(fronted(62, 62, meta, id == 62 ? 61 : 44, 45), 0);        // furnace: the front is the face the metadata names (61 = lit)
            case 23: return omat(fronted(62, 62, meta, 46, 45), 0);                                   // dispenser
            case 86: case 91: {                                                                       // pumpkin / jack o'lantern: metadata 0 = front towards +z, 1 = -x, 2 = -z, 3 = +x
                final int front = meta == 2 ? 2 : meta == 3 ? 5 : meta == 0 ? 3 : meta == 1 ? 4 : -1;
                return omat(fronted(102, 102, front, id == 91 ? 120 : 119, 118), 0);
            }
            case 58: return omat(six(4, 43, 60, 59, 60, 59), 0);                                      // crafting table: the -z and -x faces have one side tile, the +z and +x faces the other
            case 33: case 29: {                                                                       // piston: the face with the pad, the back, and four sides turned so that the wooden rim points to the pad
                final int bm = id == 29 ? 106 : 107, o = meta & 7;
                if (o > 5) return 0;
                if ((meta & 8) != 0) return mat(108, 0, 0, F_SHAPE | F_REPL | (id << 14) | (meta << 22));      // extended: a body 12/16 deep (emitShape)
                final int[] f = new int[6];
                for (int d = 0; d < 6; d++) {
                    final boolean end = d == o || d == (o ^ 1);
                    f[d] = (d == o ? bm : d == (o ^ 1) ? 109 : 108) | ((end ? (d < 2 ? 2 : 1) : o) << 16);
                }
                return omat(f, 0);
            }
            case 34: return mat(107, 0, 0, F_SHAPE | (id << 14) | (meta << 22));                       // the pad and the arm of an extended piston (emitShape)
            case 43: case 44: return mat(6, 6, 6, (id == 44 ? F_HALF : 0) | F_REPL);                  // metadata 4 and up: tile 6 on all six faces
            case 69: return shapeMat(69, meta);
            default: return 0;
        }
    }

    private static final int[] RMC = new int[4096];

    /** rotMat() for the mesher threads: remembers the result (a benign race: every thread computes the same number). */
    static int rotMatC(int id, int meta) {
        final int k = ((id & 255) << 4) | (meta & 15);
        int v = RMC[k];
        if (v == 0) { v = rotMat(id & 255, meta & 15); RMC[k] = v == 0 ? -1 : v; }
        return v < 0 ? 0 : v;
    }

    /** The chest as the stored chunks have it, a plain cube of the tiles 25 / 26: the material Block Rotation looks for in the grid. */
    static int plainChest() { return materialC(54, 0); }

    /**
     * Blocks that the ring draws with their real shape (hd) and the blocks of Block Rotation (rot), packed x | z << 4 | y << 8 | meta << 15 | id << 19. Rails are baked onto the top
     * face of the block below by cook(); a second entry with bit 27 set gives that block's own material back (its id and metadata).
     */
    static int[] extras(byte[] blocks, byte[] meta, boolean hd, boolean rot, boolean flow) {
        int n = 0;
        int[] out = new int[16];
        for (int i = 0; i < 32768; i++) {
            final int id = blocks[i] & 255;
            if (id == 0) continue;
            final int md = nib(meta, i);
            if (!(hd && hasShape(id) || rot && rotId(id, md) || flow && flowId(id, md))) continue;
            final int pos = (i >> 11) | (((i >> 7) & 15) << 4) | ((i & 127) << 8);
            if (n + 2 > out.length) out = Arrays.copyOf(out, out.length * 2);
            out[n++] = pos | (md << 15) | (id << 19);
            if (hd && (id == 27 || id == 28 || id == 66) && (i & 127) > 0) {
                final int bid = blocks[i - 1] & 255;
                if (bid != 0) out[n++] = (pos - 256) | (nib(meta, i - 1) << 15) | (bid << 19) | (1 << 27);
            }
        }
        return Arrays.copyOf(out, n);
    }

    static int[] extras(byte[] blocks, byte[] meta, boolean hd, boolean rot) { return extras(blocks, meta, hd, rot, false); }

    static int[] extras(byte[] blocks, byte[] meta) { return extras(blocks, meta, true, false); }

    private static int nib(byte[] meta, int i) {
        if (meta == null) return 0;
        final int b = meta[i >> 1];
        return (i & 1) == 0 ? b & 15 : (b >> 4) & 15;
    }

    // ------------------------------------------------------------------ Flowing Liquids (flowingLiquids)
    // The level of a water / lava block (metadata 0 = a source, 1-7 = the further it has flowed, +8 = falling) gives its height. The chunk keeps the blocks whose level is not 0 as extras (a source needs no
    // entry: it is what the plain material means); in the mesher's grid they become materials with F_FLOW and the level in bits 22-25, and all lava in the high detail radius becomes F_FLOW lava (level 0).

    /** Water (8 flowing, 9 still) or lava (10, 11) with a level other than 0. */
    static boolean flowId(int id, int meta) { return id >= 8 && id <= 11 && (meta & 15) != 0; }

    private static final int[] FLM = new int[32];

    /** The grid material of water (lava = false) or lava with a level (0 = none: the registry is full). */
    static synchronized int flowMat(boolean lava, int level) {
        final int k = (lava ? 16 : 0) | (level & 15);
        if (FLM[k] != 0) return FLM[k];
        if (nm >= MAXM) return 0;
        final int m = nm++;
        mTop[m] = mSide[m] = mBot[m] = lava ? DBTextures.LAVA : DBTextures.WATER;
        mFlag[m] = F_FLOW | (lava ? 0 : F_LIQ) | ((level & 15) << 22);
        FLM[k] = m;
        return m;
    }

    private static final int[] FMC = new int[32];

    /** flowMat() for the mesher threads: remembers the result (a benign race: every thread computes the same number). */
    static int flowMatC(boolean lava, int level) {
        final int k = (lava ? 16 : 0) | (level & 15);
        int v = FMC[k];
        if (v == 0) { v = flowMat(lava, level); FMC[k] = v == 0 ? -1 : v; }
        return v < 0 ? 0 : v;
    }

    /** 0 = not a liquid of Flowing Liquids, 1 = water, 2 = lava (ice is neither). */
    static int liquidKind(int m) {
        if (m == 0) return 0;
        final int t = mTop[m];
        if (t == DBTextures.LAVA) return (mFlag[m] & (F_SHAPE | F_ORIENT)) == 0 ? 2 : 0;
        return t == DBTextures.WATER && (mFlag[m] & (F_LIQ | F_ICE)) == F_LIQ ? 1 : 0;
    }

    /** Level of a liquid material: that of its F_FLOW material, 0 for the plain one (a source). */
    static int liquidLevel(int m) { return (mFlag[m] & F_FLOW) != 0 ? (mFlag[m] >> 22) & 15 : 0; }

    static int kind(int id) { return KIND[id & 255]; }
    static int light(int id) { return LIGHT[id & 255]; }
    static int flatTile(int id, int meta) {
        switch (id) {
            case 27: return DBTextures.opq((meta & 8) != 0 ? 179 : 163);
            case 28: return DBTextures.opq(195);
            case 66: return DBTextures.opq(meta < 6 ? 128 : 112);
            default: return TOP[id & 255];
        }
    }

    /** Material of a block (0 = nothing is drawn for it). */
    static int material(int id, int meta) {
        id &= 255;
        switch (KIND[id]) {
            case NONE: case FLAT: return 0;
            case HALF: if (id == 96) return trapMat(meta);
                if (id == 64 || id == 71) return doorMat(id, (meta & 8) != 0, meta); break;
            case FENCE: return mat(4, 4, 4, F_FENCE);
            case FIRE: return mat(31, 31, 31, F_FIRE);
            case WATER: return mat(205, 205, 205, F_LIQ);
            case ICE: return mat(67, 67, 67, F_LIQ | F_ICE);
            case CROP: return (meta & 15) >= 7 ? mat(DBTextures.opq(95), DBTextures.opq(95), DBTextures.opq(95), 0) : 0;
            default: break;
        }
        int top = TOP[id], side = SIDE[id], bot = BOT[id], flag = KIND[id] == HALF ? F_HALF : 0;
        switch (id) {
            case 17: {                                   // log
                int m = meta & 3;
                side = m == 1 ? 116 : (m == 2 ? 117 : 20);
                break;
            }
            case 18: {                                   // leaves: opaque textures
                int m = meta & 3;
                top = side = bot = m == 1 ? 133 : (m == 2 ? 255 : 53);
                break;
            }
            case 35: {                                   // wool
                int j = ~(meta & 15);
                top = side = bot = (meta & 15) == 0 ? 64 : 113 + ((j & 8) >> 3) + (j & 7) * 16;
                break;
            }
            case 43: case 44: {                          // slabs
                int m = meta & 3;
                if (m == 1) { top = 176; side = 192; bot = 208; }
                else if (m == 2) { top = side = bot = 4; }
                else if (m == 3) { top = side = bot = 16; }
                break;
            }
            case 60: top = (meta & 15) > 0 ? 86 : 87; break;
            default: break;
        }
        return mat(top, side, bot, flag);
    }

    /**
     * Turns raw block ids + metadata of a chunk into materials (out[(x*16+z)*128+y]) and lists the
     * light sources (packed x | z<<4 | y<<8 | level<<16). Returns the number of light sources.
     */
    static int cook(byte[] blocks, byte[] meta, short[] out, int[] lights) {
        int nl = 0;
        for (int i = 0; i < 32768; i++) {
            int id = blocks[i] & 255;
            if (id == 0) { out[i] = 0; continue; }
            int md = 0;
            if (meta != null) { int b = meta[i >> 1]; md = (i & 1) == 0 ? b & 15 : (b >> 4) & 15; }
            out[i] = (short) material(id, md);
            if ((id == 64 || id == 71) && (md & 8) != 0 && (i & 127) > 0 && (blocks[i - 1] & 255) == id) {   // upper half: rotation and open state are in the lower half
                int lm = meta != null ? ((i - 1) & 1) == 0 ? meta[(i - 1) >> 1] & 15 : (meta[(i - 1) >> 1] >> 4) & 15 : 0;
                out[i] = (short) doorMat(id, true, lm);
            }
            int lv = LIGHT[id];
            if (lv > 0 && nl < lights.length) {
                int y = i & 127, z = (i >> 7) & 15, x = (i >> 11) & 15;
                lights[nl++] = x | (z << 4) | (y << 8) | (lv << 16);
            }
        }
        // rails and snow layers lie on top of the block below: that block shows their texture on its top face
        for (int i = 0; i < 32768; i++) {
            int id = blocks[i] & 255;
            if (id == 0 || KIND[id] != FLAT || id == 65 || (i & 127) == 0) continue;
            int j = i - 1;
            int mb = out[j];
            if (mb == 0 || (mFlag[mb] & F_LIQ) != 0) continue;
            int md = 0;
            if (meta != null) { int b = meta[i >> 1]; md = (i & 1) == 0 ? b & 15 : (b >> 4) & 15; }
            int side = mSide[mb];
            if (id == 78 && side == DBTextures.GRASS_SIDE) side = DBTextures.SNOW_SIDE;
            out[j] = (short) mat(flatTile(id, md), side, mBot[mb], mFlag[mb]);
        }
        return nl;
    }
}
