import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Iterator;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import net.minecraft.client.Minecraft;

/**
 * Background worker. Keeps vertical column spans of every chunk around the player and builds the LOD
 * mesh for everything OUTSIDE the area the game itself renders (so the two never overlap).
 *
 * Chunk data comes from, in this order: the live chunk (while the game has it loaded, so player
 * changes show up), the world's own saved chunk file (explored earlier), the world generator (never
 * visited). Everything is cached in saves/&lt;world&gt;/DistantBetaCache. With Live Changes off the world
 * is not read at all: the cache, else the generator (also for the chunks inside the game's own area
 * that are meshed: the ring along its edge).
 *
 * The mesh is built per 16x16 chunk: each chunk uses one cell size (1, 2, 4, 8 or 16 blocks) chosen by
 * its distance from the edge of the real render area.
 */
final class DBManager implements Runnable {
    final fd world;
    private final yf gen;                 // overworld terrain generator (null in the Nether)
    private final qn hell;                 // Nether terrain generator (null in the overworld)
    final boolean nether;
    private final xv biomes;
    private final long seed;
    private final ConcurrentHashMap<Long, DBChunk> map = new ConcurrentHashMap<Long, DBChunk>();
    private final ConcurrentHashMap<Long, DBTile> outbox = new ConcurrentHashMap<Long, DBTile>();   // finished tiles for the render thread
    private final byte[] blocks = new byte[32768];
    private final byte[] meta = new byte[16384];
    private final short[] mc = new short[32768];
    private final int[] lights = new int[512];
    private final byte[] skyL = new byte[16384], blkL = new byte[16384];   // the game's own light of the chunk being built
    private boolean haveLight;
    private kd[] biomeArr = new kd[256];
    private DBStore store;
    private final DBNet.Session ses;           // multiplayer: what the server said (null in single player)

    // ---- HeightsBeta (the Overworld is 256 blocks tall): the blocks at y 128..255 of a chunk are its upper layer (DBChunk.up), made, cached and streamed like a chunk of their own, but only for the chunks that
    // have something up there: the ones HeightsBeta saved (saves/<world>/HeightsBeta/region), the ones the game has loaded (Live Changes is needed for all of it) and, from a server, the ones its HeightsBeta region has.
    private DBStore hbStore;                   // the cache of the upper layers (saves/<world>/HeightsBeta/DistantBetaCache, or servercache/<id>/HeightsBetaCache), and where they are read from (saves/<world>/HeightsBeta)
    private DBRemote hbRemote;                 // multiplayer: the server's upper layers (null: none offered)
    private volatile boolean hbAct;            // HeightsBeta is on for this world, Live Changes is on and this is the Overworld
    private volatile long hbAt;
    private boolean hbReady;                   // worker thread: hbStore / hbRemote are set up for the current state
    private boolean nHd, nRot, nFlow;          // obtain(): what a cached chunk must carry to be used as it is (the upper layer must carry it too)

    volatile boolean stop;
    private volatile double px, py, pz;
    private volatile float vr = 128f;     // vanilla render distance (blocks)
    private volatile boolean haveView;
    private volatile int dataVersion;

    // the block area the game's own chunk renderers cover (RenderGlobal min/max block)
    private volatile int wx0, wz0, wx1, wz1;
    private volatile boolean haveWin;

    private Thread thread;
    private final long startTime = System.currentTimeMillis();
    private float lastRr = -1;
    private boolean lastTex;
    private float revealR;

    // mesh state
    private double lastMx, lastMz, lastMy;
    private float lastMr = -1;
    private int lastMver = -1;
    private long lastMtime, lastFlush;
    private int lastWRgb, lastIRgb;
    private float lastWA, lastIA;
    private int lastWx0, lastWz0, lastWx1, lastWz1;

    // live capture (main thread -> worker)
    private static final class Live { int cx, cz, crc; byte[] b, m, sky, blk; int[] pn; byte[] ub, um, usky, ublk; int[] upn; }       // (u...: the upper half of the chunk, HeightsBeta)
    private final ArrayBlockingQueue<Live> liveQ = new ArrayBlockingQueue<Live>(24);
    private final ConcurrentHashMap<Long, Integer> liveCrc = new ConcurrentHashMap<Long, Integer>();
    private final CRC32 crc32 = new CRC32();
    private int liveCursor;
    private java.lang.reflect.Field provField;
    private volatile boolean liveBroken;          // captureLive failed: the game's chunks cannot be read

    private static BufferedImage grassMap, foliageMap;
    private static final int[] FALLBACK = new int[DBTextures.N];
    private static final int DEF_WATER = 0x2642FF, DEF_ICE = 0x7DADFF;
    private static final float DEF_WATER_A = 0.60f, DEF_ICE_A = 0.62f;
    static {
        Arrays.fill(FALLBACK, 0x808080);
        FALLBACK[DBTextures.GRASS] = 0x5DAA3C;
        FALLBACK[DBTextures.STONE] = 0x7D7D7D;
        FALLBACK[DBTextures.DIRT] = 0x866043;
        FALLBACK[DBTextures.BEDROCK] = 0x303030;
        FALLBACK[DBTextures.WATER] = DEF_WATER;
        FALLBACK[DBTextures.LAVA] = 0xE65A14;
        FALLBACK[DBTextures.SAND] = 0xDBCF8E;
        FALLBACK[DBTextures.GRAVEL] = 0x837F7E;
        FALLBACK[DBTextures.SANDSTONE] = 0xD8C88C;
        FALLBACK[DBTextures.SNOW] = 0xF2F8F8;
        FALLBACK[DBTextures.ICE] = DEF_ICE;
        FALLBACK[DBTextures.CLAY] = 0xA0A6B4;
        FALLBACK[DBTextures.GRASS_SIDE] = 0x77703F;
        FALLBACK[DBTextures.SNOW_SIDE] = 0xD8DCDC;
        FALLBACK[DBTextures.LEAVES] = 0x3F7A25;
        FALLBACK[DBTextures.SPRUCE] = 0x619961;
        FALLBACK[DBTextures.BIRCH] = 0x80A755;
        FALLBACK[DBTextures.PLANKS] = 0x9C7F4E;
        grassMap = loadMap("/misc/grasscolor.png");
        foliageMap = loadMap("/misc/foliagecolor.png");
    }

    /** The grass / foliage colour maps of the active texture pack (the game tints with these; a pack's maps differ from vanilla's). Called when a world's LOD manager is created. */
    static void loadPackMaps(net.minecraft.client.Minecraft mc) {
        final BufferedImage g = packMap(mc, "/misc/grasscolor.png"), f = packMap(mc, "/misc/foliagecolor.png");
        if (g != null) grassMap = g;
        if (f != null) foliageMap = f;
        DBLog.log("[DistantBeta] biome colour maps from the active texture pack: grass " + (g != null ? g.getWidth() + "x" + g.getHeight() : "default") + ", foliage " + (f != null ? f.getWidth() + "x" + f.getHeight() : "default"));
    }

    private static BufferedImage packMap(net.minecraft.client.Minecraft mc, String res) {
        try {
            java.io.InputStream in = mc.D.a.a(res);
            if (in != null) {
                try { final BufferedImage im = javax.imageio.ImageIO.read(in); if (im != null && im.getWidth() >= 2 && im.getHeight() >= 2) return im; } finally { in.close(); }
            }
        } catch (Throwable t) { /* the class path copy below */ }
        return loadMap(res);
    }

    private static BufferedImage loadMap(String res) {
        try {
            java.io.InputStream in = DBManager.class.getResourceAsStream(res);
            if (in != null) {
                try { return javax.imageio.ImageIO.read(in); } finally { in.close(); }
            }
        } catch (Throwable t) { /* default colours */ }
        return null;
    }

    /** Average colour of a tile (texture-pack aware once the texture cache is ready). */
    static int tileColor(int t) {
        DBTextures tx = mod_DistantBeta.tex;
        if (tx != null && tx.ready) return tx.avg[t];
        return FALLBACK[t];
    }

    private DBRemote remote;                 // multiplayer with the server mod: the server's saved chunks beyond the view distance (null otherwise)

    DBManager(fd world) { this(world, null); }

    /** ses == null: a single player world. Otherwise a multiplayer world: the cache comes from the server's world id (ses.root), and nothing is cached when the server has no mod. */
    DBManager(fd world, DBNet.Session ses) {
        this.world = world;
        this.ses = ses;
        this.seed = ses != null && ses.hasSeed ? ses.seed : world.s();
        // The terrain generator reads world.a() (the world's own biome manager and its shared
        // scratch arrays). Give it a private shell world so the worker thread never races the game.
        this.nether = world.t instanceof wd;
        fd shell = makeShell(world, nether);
        if (nether) { this.hell = new qn(shell, seed); this.gen = null; }
        else { this.gen = new yf(shell, seed); this.hell = null; }
        this.biomes = shell.t.b;
        if (ses != null) {
            if (ses.root != null) {
                store = nether ? new DBStore(null, new File(ses.root, "DIM-1")) : new DBStore(null, ses.root);
                store.enabled = mod_DistantBeta.cache;
                remote = ses.remote;
                if (remote != null) { remote.mgr = this; if (store.enabled) remote.attach(store.dir); }
                DBLog.log("[DistantBeta] server world " + ses.worldId + (nether ? " (Nether)" : "") + (store.enabled ? ": cache in " + store.dir : ": cache off"));
            } else {
                DBLog.log("[DistantBeta] multiplayer without the server mod: cache off");
            }
        } else {
            File wdir = findWorldDir(world);
            if (wdir != null) {
                store = nether ? new DBStore(new File(wdir, "DIM-1"), new File(new File(wdir, "DistantBetaCache"), "DIM-1")) : new DBStore(wdir);
                store.enabled = mod_DistantBeta.cache;
            }
        }
        if (store != null) {
            if (nether) {                       // details made before populate was seeded per chunk do not match: a new folder, the old one goes
                store.detailDir = "details_" + mod_DistantBeta.NETHER_MODES[mod_DistantBeta.netherMode];       // each mode has its own
                for (String dn : new String[] { "details", "details2" }) {
                    try { File od = new File(store.dir, dn); File[] of = od.listFiles(); if (of != null) { for (File f : of) f.delete(); od.delete(); } } catch (Throwable t) { }
                }
            }
            if (ses == null) DBLog.log("[DistantBeta] " + (nether ? "Nether" : "world") + " folder: " + store.worldDir + (store.enabled ? " (cache in " + store.dir + ")" : " (cache off)"));
        }
    }

    /** Main thread (multiplayer): the server's data for this chunk arrived, so it is made again from it. */
    void invalidate(int cx, int cz) { redo.add(new int[] {cx, cz}); }

    private final java.util.concurrent.ConcurrentLinkedQueue<int[]> redo = new java.util.concurrent.ConcurrentLinkedQueue<int[]>();

    /**
     * The server's data arrived for chunks that were drawn from the generator meanwhile: they are redone from it right away
     * (the generated chunk stays on screen until the real one replaces it).
     */
    private void drainRedo(int[] win) {
        int n = 0;
        int[] c;
        while ((c = redo.poll()) != null && !stop) {
            final Long k = key(c[0], c[1]);
            if (!map.containsKey(k) || (mod_DistantBeta.liveUpdates && !liveBroken && inWin(c[0], c[1], win))) continue;      // not made yet (it will use the data) or the game's own (fed live)
            map.put(k, obtain(c[0], c[1]));
            bleed(c[0], c[1]);
            if ((++n & 15) == 0) { dataVersion++; maybeMesh(); }
        }
        if (n > 0) { dataVersion++; maybeMesh(); }
    }

    /** saves/&lt;world&gt; of the loaded single-player world, or null. */
    static File findWorldDir(fd w) {
        try {
            java.lang.reflect.Field f = fd.class.getDeclaredField("w");
            f.setAccessible(true);
            Object handler = f.get(w);
            if (handler == null) return null;
            File d = savesChild(((wt) handler).a("DistantBeta"));
            if (d != null) return d;
            for (Class<?> c = handler.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (java.lang.reflect.Field ff : c.getDeclaredFields()) {
                    if (!File.class.isAssignableFrom(ff.getType())) continue;
                    ff.setAccessible(true);
                    d = savesChild((File) ff.get(handler));
                    if (d != null) return d;
                }
            }
        } catch (Throwable t) { /* no cache */ }
        return null;
    }

    private static File savesChild(File f) {
        for (File d = f; d != null; d = d.getParentFile()) {
            File par = d.getParentFile();
            if (par != null && par.getName().equalsIgnoreCase("saves")) return d;
        }
        return null;
    }

    long seedValue() { return seed; }

    File cacheDir() { return store != null && store.enabled ? store.dir : null; }

    private static fd makeShell(fd real, boolean nether) {
        try {
            Class<?> uc = Class.forName("sun.misc.Unsafe");
            java.lang.reflect.Field uf = uc.getDeclaredField("theUnsafe");
            uf.setAccessible(true);
            Object unsafe = uf.get(null);
            java.lang.reflect.Method alloc = uc.getMethod("allocateInstance", Class.class);
            fd shell = (fd) alloc.invoke(unsafe, fd.class);
            java.lang.reflect.Field fx = fd.class.getDeclaredField("x");     // world info (seed)
            fx.setAccessible(true);
            fx.set(shell, fx.get(real));
            java.lang.reflect.Field ft = fd.class.getDeclaredField("t");     // world provider
            ft.setAccessible(true);
            xa prov = nether ? (xa) new wd() : (xa) new rh();
            ft.set(shell, prov);
            prov.a(shell);                                                    // builds provider.b (biome manager)
            return shell;
        } catch (Throwable t) {
            throw new RuntimeException("DistantBeta: cannot create generator world", t);
        }
    }

    void start() {
        thread = new Thread(this, "DistantBeta-worker");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    void setView(double x, double y, double z, float vanillaRadius) {
        px = x; py = y; pz = z; vr = vanillaRadius; haveView = true;
    }

    /** Block area covered by the game's chunk renderers: [x0,x1) x [z0,z1). */
    void setWindow(int x0, int z0, int x1, int z1) {
        wx0 = x0; wz0 = z0; wx1 = x1; wz1 = z1; haveWin = true;
    }

    void clearWindow() { haveWin = false; }

    /** Moves the tiles the worker has finished into dst (render thread). Returns true if anything changed. */
    boolean collect(DBTiles dst) {
        boolean any = false;
        for (java.util.Map.Entry<Long, DBTile> e : outbox.entrySet()) {
            Long k = e.getKey();
            DBTile t = e.getValue();
            if (outbox.remove(k, t)) { dst.put(k, t); any = true; }
        }
        return any;
    }

    private void publish(Long k, DBTile t) {
        DBTile old = outbox.put(k, t);
        if (old != null && old != DBTile.REMOVED) old.release();       // the render thread never saw it
    }

    /** Squeeze parameters for the current player position and render window. */
    DBTile.Sq squeezeParams(double mx, double mz) {
        return DBTile.Sq.compute(mx, mz, window(), vr, mod_DistantBeta.radius);
    }

    // ------------------------------------------------------------------ live chunks (main thread)
    /** Looks at a few loaded chunks per call; changed ones are handed to the worker. */
    void captureLive(int perCall) {
        if (!mod_DistantBeta.liveUpdates || liveBroken || !haveWin) return;
        int cx0 = wx0 >> 4, cz0 = wz0 >> 4, cx1 = (wx1 - 1) >> 4, cz1 = (wz1 - 1) >> 4;
        int w = cx1 - cx0 + 1, h = cz1 - cz0 + 1, total = w * h;
        if (w <= 0 || h <= 0 || total > 4096) return;
        try {
            if (provField == null) { provField = fd.class.getDeclaredField("v"); provField.setAccessible(true); }
            cl prov = (cl) provField.get(world);
            if (prov == null) return;
            final boolean hbOn = hbActive();
            for (int n = 0; n < perCall; n++) {
                int k = (liveCursor++ & 0x7FFFFFFF) % total;
                int cx = cx0 + k % w, cz = cz0 + k / w;
                if (!prov.a(cx, cz)) continue;                  // not loaded: never force a load
                lm ch = prov.b(cx, cz);
                if (ch == null || ch.b == null || ch.b.length != 32768 || ch.e == null) continue;
                crc32.reset();
                crc32.update(ch.b, 0, 32768);
                crc32.update(ch.e.a, 0, Math.min(16384, ch.e.a.length));
                final boolean lit = ch.f != null && ch.g != null && ch.f.a != null && ch.g.a != null && ch.f.a.length == 16384 && ch.g.a.length == 16384;
                if (lit) { crc32.update(ch.f.a, 0, 16384); crc32.update(ch.g.a, 0, 16384); }
                final int[] pn = paintsOf(ch, cx, cz, 0);
                for (int v : pn) { crc32.update(v); crc32.update(v >> 8); crc32.update(v >> 16); crc32.update(v >> 24); }
                final byte[][] up = hbOn ? DBHeights.live(ch) : null;              // HeightsBeta: what the chunk has at y 128 and up (null: nothing, or HeightsBeta is not on: the checksum is the same as ever then)
                int[] upn = null;
                if (up != null) {
                    crc32.update(up[0], 0, 32768);
                    for (int a = 1; a < 4; a++) if (up[a] != null) crc32.update(up[a], 0, Math.min(16384, up[a].length));
                    upn = paintsOf(ch, cx, cz, DBChunk.H);
                    for (int v : upn) { crc32.update(v); crc32.update(v >> 8); crc32.update(v >> 16); crc32.update(v >> 24); }
                }
                int crc = (int) crc32.getValue();
                Long key = key(cx, cz);
                Integer old = liveCrc.get(key);
                if (old != null && old.intValue() == crc) continue;
                Live l = new Live();
                l.cx = cx; l.cz = cz; l.crc = crc; l.pn = pn;
                l.b = ch.b.clone();
                l.m = ch.e.a.clone();
                if (lit) { l.sky = ch.f.a.clone(); l.blk = ch.g.a.clone(); }
                if (up != null) {
                    l.ub = up[0].clone(); l.um = up[1] == null ? null : up[1].clone(); l.upn = upn;
                    if (up[2] != null && up[3] != null) { l.usky = up[2].clone(); l.ublk = up[3].clone(); }
                }
                if (liveQ.offer(l)) liveCrc.put(key, Integer.valueOf(crc));
            }
        } catch (Throwable t) {
            liveBroken = true;                                  // (the worker makes the chunks inside the game's area then, as with Live Changes off)
            DBLog.log("[DistantBeta] live chunk capture unavailable: " + t);
        }
    }

    /** Paintings of a loaded chunk (main thread): x | z << 4 | y << 8 of the wall block | direction << 15 | art << 17. */
    private static int[] paintsOf(lm ch, int cx, int cz, int yo) {
        int[] out = new int[0];
        try {
            int n = 0;
            if (ch.m == null) return out;
            for (java.util.List lst : ch.m) {
                if (lst == null) continue;
                for (Object o : lst.toArray()) {
                    if (!(o instanceof qv)) continue;
                    final qv p = (qv) o;
                    if (p.e == null) continue;
                    final int lx = p.b - cx * 16, lz = p.d - cz * 16;
                    if (lx < 0 || lx > 15 || lz < 0 || lz > 15 || p.c < yo || p.c > yo + 127) continue;      // (yo 128: the paintings of the upper layer, HeightsBeta, with the y of the layer)
                    if (n == out.length) out = Arrays.copyOf(out, n + 4);
                    out[n++] = lx | (lz << 4) | ((p.c - yo) << 8) | ((p.a & 3) << 15) | (p.e.ordinal() << 17);
                }
            }
            return Arrays.copyOf(out, n);
        } catch (Throwable t) { return new int[0]; }
    }

    /** Paintings read from a saved chunk ({tileX, tileY, tileZ, direction, art}) in the same packing. */
    private static int[] packPaints(int cx, int cz, java.util.ArrayList<int[]> list) {
        if (list == null || list.isEmpty()) return new int[0];
        int[] out = new int[list.size()];
        int n = 0;
        for (int[] p : list) {
            final int lx = p[0] - cx * 16, lz = p[2] - cz * 16;
            if (lx < 0 || lx > 15 || lz < 0 || lz > 15 || p[1] < 0 || p[1] > 127) continue;
            out[n++] = lx | (lz << 4) | (p[1] << 8) | ((p[3] & 3) << 15) | (p[4] << 17);
        }
        return Arrays.copyOf(out, n);
    }

    private boolean exWanted;                    // build(): collect the shapes of the high detail zone (exHdW), the blocks of Block Rotation (exRotW) and the levels of flowing water and lava (exFlowW)
    private boolean exHdW, exRotW, exFlowW;
    private java.util.ArrayList<int[]> paintsIn;  // build(): paintings read from the saved chunk

    private void drainLive() {
        for (int i = 0; i < 6; i++) {
            Live l = liveQ.poll();
            if (l == null) return;
            System.arraycopy(l.b, 0, blocks, 0, 32768);
            Arrays.fill(meta, (byte) 0);
            System.arraycopy(l.m, 0, meta, 0, Math.min(16384, l.m.length));
            haveLight = l.sky != null;
            if (haveLight) { System.arraycopy(l.sky, 0, skyL, 0, 16384); System.arraycopy(l.blk, 0, blkL, 0, 16384); }
            exHdW = hdOn(); exRotW = rotOn(); exFlowW = flowOn(); exWanted = exHdW || exRotW || exFlowW;       // loaded chunks are next to the game's render area: always keep their shapes
            paintsIn = null;
            DBChunk c = build(l.cx, l.cz, true, l.crc);
            if (c.exOk) c.pn = l.pn;
            haveLight = false;
            final Long lk = key(l.cx, l.cz);
            final boolean hbw = hbWork();
            if (hbw) {                                                  // HeightsBeta: the upper half of the chunk, if it has one (it is made after the lower half: they share the scratch arrays)
                final DBChunk prev = map.get(lk);
                DBChunk u = null;
                if (l.ub != null) {
                    System.arraycopy(l.ub, 0, blocks, 0, 32768);
                    Arrays.fill(meta, (byte) 0);
                    if (l.um != null) System.arraycopy(l.um, 0, meta, 0, Math.min(16384, l.um.length));
                    final boolean ul = l.usky != null && l.ublk != null;
                    if (ul) { System.arraycopy(l.usky, 0, skyL, 0, 16384); System.arraycopy(l.ublk, 0, blkL, 0, 16384); }
                    u = upperFrom(l.cx, l.cz, ul, l.crc, null);
                    if (u.exOk) u.pn = l.upn == null ? new int[0] : l.upn;
                }
                if (u != null) { if (hbStore != null) hbStore.put(l.cx, l.cz, u.toBytes()); c = c.withUp(u); }
                else if (prev != null && prev.up != null && hbStore != null) hbStore.remove(l.cx, l.cz);       // it had one and has none now
            }
            map.put(lk, c);
            bleed(l.cx, l.cz);
            if (store != null) { store.put(l.cx, l.cz, c.toBytes()); store.dropDetail(l.cx, l.cz); }
            dataVersion++;
        }
    }

    // ------------------------------------------------------------------ worker loop
    public void run() {
        try {
            loop();
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] worker died:");
            DBLog.trace(t);
        } finally {
            if (store != null) { store.flush(); if (remote != null) remote.flushStamps(); }
            hbFlush();
            if (pool != null) pool.shutdownNow();
        }
    }

    int[] window() {
        if (haveWin) return new int[] {wx0, wz0, wx1, wz1};
        int r = (int) Math.ceil(vr / 16.0) * 16;
        int x = ((int) Math.floor(px) - r) & ~15, z = ((int) Math.floor(pz) - r) & ~15;
        return new int[] {x, z, x + 2 * r + 16, z + 2 * r + 16};
    }

    /** The high detail renderer: real shapes and alpha textures in the first highDetailRadius blocks beyond the game's render area. */
    static boolean hdOn() {
        return mod_DistantBeta.highDetailRender && mod_DistantBeta.highDetailRadius > 0 && mod_DistantBeta.textures;
    }

    /** Block Rotation: the faces the game shows for blocks with a front / a state, wherever the terrain is meshed 1:1 (also with High Detail off). */
    static boolean rotOn() {
        return mod_DistantBeta.blockRotation && mod_DistantBeta.textures;
    }

    /** Flowing Liquids: water and lava inside the high detail radius (also with High Detail off) have the heights the game gives them from their level. */
    static boolean flowOn() {
        return mod_DistantBeta.flowingLiquids && mod_DistantBeta.textures && mod_DistantBeta.highDetailRadius > 0;
    }

    static int hdRadius() { return mod_DistantBeta.highDetailRadius; }

    /** Blocks between the middle of chunk (cx, cz) and the edge of the game's render area (the distance the detail curve is based on). */
    private static double beyond(int cx, int cz, int[] win) {
        final double cxm = (cx << 4) + 8, czm = (cz << 4) + 8;
        return Math.max(Math.max(win[0] - cxm, cxm - win[2]), Math.max(win[1] - czm, czm - win[3]));
    }

    /** Is the chunk (nearly) in the high detail zone, i.e. should its shapes be collected? */
    private boolean hdWant(int cx, int cz, int[] win) {
        return hdOn() && beyond(cx, cz, win) <= hdRadius() + 48;
    }

    /**
     * Can the chunk be meshed 1:1 (cell size 1: the zone and the stretch beyond it before the cells grow)? Then it needs the blocks of Block Rotation. The detail curve decides how far that
     * is (maxLevel 0: the whole radius), with a margin for the hysteresis and the player's move.
     */
    private boolean rotReach(int cx, int cz, int[] win) {
        if (!rotOn()) return false;
        final double e = beyond(cx, cz, win);
        if (e <= hdRadius() + 48) return true;
        final int ml = mod_DistantBeta.maxLevel;
        if (ml <= 0) return e <= mod_DistantBeta.radius;
        final float curve = mod_DistantBeta.detailCurve;
        if (curve <= 0f) return false;                                       // every mesh at the largest size
        final double hd = hdOn() ? hdRadius() : 0.0;
        final double winHalf = Math.max(win[2] - win[0], win[3] - win[1]) / 2.0;      // (the player is not always in the middle: the real span is a little smaller, the margin below covers that)
        final double rest = Math.max(16.0, Math.max(16.0, mod_DistantBeta.radius - winHalf) - hd);
        final double tMax = Math.min(1.0, Math.pow(1.25 / (ml + 1), 1.0 / curve));
        return e <= hd + rest * tMax + 32.0;
    }

    /** Is the chunk (nearly) in the high detail zone, where Block Rotation has to be there when the chunk is first drawn? (Further out a cached chunk that lacks it is drawn as it is and redone in the background: upgradeEx.) */
    private boolean rotWant(int cx, int cz, int[] win) {
        return rotOn() && beyond(cx, cz, win) <= hdRadius() + 48;
    }

    /** Does the chunk need the levels of the flowing liquids (it is in, or next to, the high detail zone)? A cached chunk that lacks them is redone when it is loaded there, or in the background (upgradeEx). */
    private boolean flowWant(int cx, int cz, int[] win) {
        return flowOn() && beyond(cx, cz, win) <= hdRadius() + 48;
    }

    private static boolean inWin(int cx, int cz, int[] w) {
        int bx = cx << 4, bz = cz << 4;
        return bx >= w[0] && bx + 16 <= w[2] && bz >= w[1] && bz + 16 <= w[3];
    }

    private void loop() throws InterruptedException {
        while (!stop) {
            Minecraft mcr = ModLoader.getMinecraftInstance();
            if (mcr != null && mcr.f != world) { stop = true; break; }
            if (!haveView) { Thread.sleep(50); continue; }
            drainLive();
            long now = System.currentTimeMillis();
            if (now - lastFlush > 15000) { if (store != null) { store.flush(); if (remote != null) remote.flushStamps(); } hbFlush(); lastFlush = now; }

            int[] win = window();
            final boolean liveOn = mod_DistantBeta.liveUpdates && !liveBroken;
            if (!redo.isEmpty()) drainRedo(win);
            int pcx = ((int) Math.floor(px)) >> 4;
            int pcz = ((int) Math.floor(pz)) >> 4;
            int inner = Math.min(Math.min(pcx - (win[0] >> 4), ((win[2] - 1) >> 4) - pcx),
                Math.min(pcz - (win[1] >> 4), ((win[3] - 1) >> 4) - pcz)) - 1;
            int rmin = Math.max(0, inner);
            int rmax = (mod_DistantBeta.radius >> 4) + 2;
            boolean did = false;
            int made = 0;

            outer:
            for (int ring = rmin; ring <= rmax; ring++) {
                for (int i = -ring; i <= ring; i++) {
                    for (int side = 0; side < 4; side++) {
                        int cx, cz;
                        if (side == 0) { cx = pcx + i; cz = pcz - ring; }
                        else if (side == 1) { cx = pcx + i; cz = pcz + ring; }
                        else {
                            if (i == -ring || i == ring) continue;
                            cz = pcz + i; cx = (side == 2) ? pcx - ring : pcx + ring;
                        }
                        if (ring == 0 && side > 0) continue;
                        if (liveOn && inWin(cx, cz, win)) continue;   // the game renders this one itself (and captureLive feeds it); without Live Changes nothing does, so the ring along the edge of the game's area is made here like the distant chunks
                        Long key = key(cx, cz);
                        if (map.containsKey(key)) continue;
                        map.put(key, obtain(cx, cz));
                        bleed(cx, cz);
                        did = true;
                        made++;
                        if ((made & 15) == 0) { dataVersion++; drainLive(); Thread.sleep(1); }
                        if ((made & 7) == 0) { if (!redo.isEmpty()) drainRedo(win); maybeMesh(); }   // show terrain as it is generated, nearest first
                        if (stop) break outer;
                        if ((made & 7) == 0) {                  // player walked far: restart the spiral around the new position
                            int ncx = ((int) Math.floor(px)) >> 4, ncz = ((int) Math.floor(pz)) >> 4;
                            if (Math.abs(ncx - pcx) > 4 || Math.abs(ncz - pcz) > 4) break outer;
                        }
                    }
                }
                if (ring == rmin) { dataVersion++; }
            }
            if (did) dataVersion++;
            if (stop) break;
            upgradeEx(win);

            maybeMesh();
            evict(pcx, pcz, rmax + 6);
            if (!did) Thread.sleep(60);
        }
    }

    private long lastUpg;

    /**
     * Chunks that came into the high detail zone (or the stretch where the terrain is meshed 1:1) after they were loaded, or that come from a cache without the blocks of Block Rotation: redo them so that they carry what is wanted,
     * the nearest first, a few at a time. A chunk that turns out to have none of those blocks only gets its flags (its tiles are not drawn again for nothing).
     */
    private void upgradeEx(int[] win) {
        if (!hdOn() && !rotOn() && !flowOn()) return;
        final long now = System.currentTimeMillis();
        if (now - lastUpg < 400) return;
        lastUpg = now;
        final int pad = ((rotOn() ? Math.max(mod_DistantBeta.radius, hdRadius() + 48) : hdRadius() + 48) >> 4) + 2;
        final int x0 = (win[0] >> 4) - pad, x1 = ((win[2] - 1) >> 4) + pad, z0 = (win[1] >> 4) - pad, z1 = ((win[3] - 1) >> 4) + pad;
        final int K = 6;
        final int[] bcx = new int[K], bcz = new int[K];
        final double[] bd = new double[K];
        int cnt = 0;
        for (int cz = z0; cz <= z1; cz++) {
            for (int cx = x0; cx <= x1; cx++) {
                if (inWin(cx, cz, win)) continue;
                final DBChunk c = map.get(key(cx, cz));
                if (c == null || c.hasExAll(hdWant(cx, cz, win), rotReach(cx, cz, win), flowWant(cx, cz, win))) continue;
                final double d = beyond(cx, cz, win);
                if (cnt == K && d >= bd[K - 1]) continue;
                int j = cnt < K ? cnt++ : K - 1;
                while (j > 0 && bd[j - 1] > d) { bd[j] = bd[j - 1]; bcx[j] = bcx[j - 1]; bcz[j] = bcz[j - 1]; j--; }
                bd[j] = d; bcx[j] = cx; bcz[j] = cz;
            }
        }
        for (int k = 0; k < cnt; k++) {
            final int cx = bcx[k], cz = bcz[k];
            final DBChunk c = map.get(key(cx, cz));
            final boolean wh = hdWant(cx, cz, win), wr = rotReach(cx, cz, win), wf = flowWant(cx, cz, win);
            if (c == null || c.hasExAll(wh, wr, wf)) continue;
            final DBChunk n = obtain(cx, cz, true);
            if (!n.exOk) { n.exOk = true; n.exHd = true; }  // (a chunk that cannot be redone is not tried again)
            if (wh) n.exHd = true;
            if (wr) n.exRot = true;
            if (wf) n.exFlow = true;
            if (n.up != null && !n.up.exOk) { n.up.exOk = true; n.up.exHd = true; }
            if (n.up != null) { if (wh) n.up.exHd = true; if (wr) n.up.exRot = true; if (wf) n.up.exFlow = true; }
            if (n.ex.length == 0 && n.pn.length == 0 && c.ex.length == 0 && c.pn.length == 0
                && (n.up == null || n.up.ex.length == 0 && n.up.pn.length == 0) && (c.up == null || c.up.ex.length == 0 && c.up.pn.length == 0)) {      // nothing to show: the chunk stays as it is, with the flags of the new one
                c.exOk = true; c.exHd = n.exHd; c.exRot = n.exRot; c.exFlow = n.exFlow;
                if (c.up != null && n.up != null) { c.up.exOk = true; c.up.exHd = n.up.exHd; c.up.exRot = n.up.exRot; c.up.exFlow = n.up.exFlow; }
                continue;
            }
            map.put(key(cx, cz), n);
            bleed(cx, cz);
            dataVersion++;
        }
    }

    private DBLight spreader;
    private final java.util.ArrayDeque<Long> bleedQ = new java.util.ArrayDeque<Long>();

    /**
     * Nether: chunk (cx, cz) was just put in the map. The light of a generated chunk is made inside the chunk (netherLight); here the light crosses the borders: the chunk takes what its
     * neighbours have, they take what it has, and the chunks that change pass it on (DBLight). A chunk that changes is replaced by a copy, so the tiles that were made from it are made again.
     */
    private void bleed(int cx, int cz) {
        if (!nether) return;
        if (spreader == null) spreader = new DBLight();
        bleedQ.clear();
        bleedQ.add(key(cx, cz)); bleedQ.add(key(cx - 1, cz)); bleedQ.add(key(cx + 1, cz)); bleedQ.add(key(cx, cz - 1)); bleedQ.add(key(cx, cz + 1));
        boolean changed = false;
        for (int guard = 0; !bleedQ.isEmpty() && guard < 4096 && !stop; guard++) {
            final Long k = bleedQ.poll();
            final int x = (int) (k.longValue() >> 32), z = (int) k.longValue();
            final DBChunk a = map.get(k);
            if (a == null || a.src != 0 || !a.lit) continue;
            final DBChunk r = spreader.spread(a, map.get(key(x - 1, z)), map.get(key(x + 1, z)), map.get(key(x, z - 1)), map.get(key(x, z + 1)));
            if (r == null) continue;
            map.put(k, r);
            changed = true;
            bleedQ.add(key(x - 1, z)); bleedQ.add(key(x + 1, z)); bleedQ.add(key(x, z - 1)); bleedQ.add(key(x, z + 1));
        }
        if (changed) dataVersion++;
    }

    private static Long key(int cx, int cz) {
        return Long.valueOf(((long) cx << 32) ^ ((long) cz & 0xFFFFFFFFL));
    }

    private void evict(int pcx, int pcz, int maxDist) {
        for (Iterator<Long> it = map.keySet().iterator(); it.hasNext();) {
            long k = it.next().longValue();
            int cx = (int) (k >> 32);
            int cz = (int) k;
            if (Math.abs(cx - pcx) > maxDist || Math.abs(cz - pcz) > maxDist) { it.remove(); liveCrc.remove(Long.valueOf(k)); }
        }
    }

    // ------------------------------------------------------------------ chunk data
    /** Does the world have a saved chunk file for this chunk that the distant terrain may read? Not with Live Changes off: the world is not read at all then (only the cache and the generator). */
    private boolean hasSaved(int cx, int cz) { return mod_DistantBeta.liveUpdates && store != null && store.hasSavedChunk(cx, cz); }

    /** Distant Details, for this dimension: in the Nether Nether Populate OFF turns them off, whatever the global setting says. */
    private boolean detailsOn() { return mod_DistantBeta.distantDetails && !(nether && mod_DistantBeta.netherMode == mod_DistantBeta.NP_OFF); }

    /** Cached data, else the saved chunk (Live Changes on), else the generator. */
    private DBChunk obtain(int cx, int cz) { return obtain(cx, cz, false); }

    /** upgrade: redo a chunk of the cache that lacks the blocks of Block Rotation where it can be meshed 1:1 (else only in the high detail zone: further out it is drawn as it is and redone later). */
    private DBChunk obtain(int cx, int cz, boolean upgrade) {
        final DBChunk c = obtainBase(cx, cz, upgrade);
        if (!hbWork()) return c;                                  // (without HeightsBeta this is all there is)
        final DBChunk u = upperFor(cx, cz);
        return u == null ? c : c.withUp(u);
    }

    private DBChunk obtainBase(int cx, int cz, boolean upgrade) {
        final boolean details = detailsOn() && !detailsOff;
        final int[] winO = window();
        final boolean needHd = hdWant(cx, cz, winO), rotAll = rotReach(cx, cz, winO), needFlow = flowWant(cx, cz, winO);
        final boolean needRot = upgrade ? rotAll : rotWant(cx, cz, winO);      // what a cached chunk must have to be used as it is
        nHd = needHd; nRot = needRot; nFlow = needFlow;
        exHdW = needHd; exRotW = rotAll; exFlowW = needFlow; exWanted = needHd || rotAll || needFlow;          // what a chunk made now collects: the blocks of Block Rotation where it can be meshed 1:1, the shapes and the levels of the flowing liquids in the zone
        final boolean needEx = exWanted;
        paintsIn = null;
        Object rs = null;                                // multiplayer: what the server said about this chunk (null = not asked)
        final boolean ask = remote != null && remoteRange(cx, cz);
        if (ask) rs = remote.get(cx, cz);
        if (store != null) {
            byte[] raw = store.get(cx, cz);
            if (raw != null) {
                DBChunk c = cached(raw, cx, cz, false);
                if (c != null && c.src == 1 && !(rs instanceof DBRemote.Data) && (c.hasEx(needHd, needRot, needFlow) || !hasSaved(cx, cz))) {
                    if (ask && rs == null) remote.want(cx, cz);       // a real chunk from the cache: drawn now, and checked against the server's copy (its save time) once per session
                    return c;
                }
                if (ask && rs == null) { remote.want(cx, cz); rs = remote.get(cx, cz); }
                // bare generated terrain cached by older versions is only used when the populated version is off
                if (c != null && !details && !hasSaved(cx, cz) && (remote == null || rs == DBRemote.NONE || !ask)) return withTrees(c, cx, cz);
            }
        }
        if (ask && rs == null) { remote.want(cx, cz); rs = remote.get(cx, cz); }
        DBChunk c;
        final boolean[] lit = new boolean[1];
        final java.util.ArrayList<int[]> paints = needEx ? new java.util.ArrayList<int[]>() : null;
        final boolean fromServer = rs instanceof DBRemote.Data && DBRemote.decode((DBRemote.Data) rs, blocks, meta, skyL, blkL, lit, paints);
        if (fromServer || (store != null && mod_DistantBeta.liveUpdates && store.readSavedChunk(cx, cz, blocks, meta, skyL, blkL, lit, paints))) {
            haveLight = lit[0];
            paintsIn = paints;
            c = build(cx, cz, true, 0);
            haveLight = false;
            if (store != null) { store.put(cx, cz, c.toBytes()); store.dropDetail(cx, cz); }
            if (fromServer) { remote.setStamp(cx, cz, ((DBRemote.Data) rs).stamp); if (store != null && store.enabled) remote.done(cx, cz, rs); }
            return c;
        }
        if (details) {
            if (store != null) {
                byte[] raw = store.getDetail(cx, cz);
                if (raw != null) { c = cached(raw, cx, cz, true); if (c != null && c.hasEx(needHd, needRot, needFlow)) return c; }
            }
            c = detailChunk(cx, cz);
            if (c != null) {
                if (store != null) store.putDetail(cx, cz, c.toBytes());
                return c;
            }
        }
        c = generate(cx, cz);
        if (store != null) store.put(cx, cz, c.toBytes());
        return withTrees(c, cx, cz);
    }

    /**
     * A chunk from the cache. Entries of the compact format come without biome colours and water floor colours: they are rebuilt here.
     * Entries of the older format are written back in the compact one (once, as they are used), which is how an existing cache shrinks.
     */
    private DBChunk cached(byte[] raw, int cx, int cz, boolean detail) {
        final DBChunk c = DBChunk.fromBytes(raw);
        if (c == null) return null;
        if (c.derive) derive(c, cx, cz);
        else if (store != null && store.enabled && !DBChunk.compact(raw)) {
            final byte[] nb = c.toBytes();
            if (nb != null) { if (detail) store.putDetail(cx, cz, nb); else store.put(cx, cz, nb); }
        }
        return c;
    }

    private final short[] dcol = new short[DBChunk.H];

    /** Rebuilds what the cache does not store, exactly as build() made it: biome grass / foliage colours and the lit floor colour under water or ice. */
    private void derive(DBChunk c, int cx, int cz) {
        biomeArr = biomes.a(biomeArr, cx * 16, cz * 16, 16, 16);
        final double[] temps = biomes.a, rain = biomes.b;
        final boolean real = c.src == 1;
        for (int idx = 0; idx < 256; idx++) {
            final float t01 = (float) Math.max(0.0, Math.min(1.0, temps[idx]));
            final float rn = (float) Math.max(0.0, Math.min(1.0, rain[idx])) * t01;
            c.gt[idx] = grassColor(biomeArr[idx], t01, rn, !real);
            c.lf[idx] = foliageColor(t01, rn);
        }
        for (int idx = 0; idx < 256; idx++) {
            c.wt[idx] = 0;
            final int top = c.ht[idx];
            if (top < 0) continue;
            int y = 0;
            for (int r = c.rs[idx]; r < c.rs[idx + 1]; r++) {
                final int len = c.rl[r] & 0xFF;
                for (int k = 0; k < len; k++) dcol[y++] = c.rm[r];
            }
            if (!liq(dcol[top])) continue;
            int yy = top;
            while (yy > 0 && liq(dcol[yy])) yy--;
            int depth = top - yy;
            if (liq(dcol[yy])) depth++;
            final int floorM = dcol[yy];
            final int floorRgb = liq(floorM) || floorM == 0 ? 0x2038A0
                : (DBBlocks.mTop[floorM] == DBTextures.GRASS ? c.gt[idx] : tileColor(DBBlocks.mTop[floorM]));
            c.wt[idx] = scale(floorRgb, light(15 - 3 * depth));
        }
        c.derive = false;
    }

    // ------------------------------------------------------------------ HeightsBeta: the upper layer (y 128..255)
    /** Is HeightsBeta on for this world (it is 256 blocks tall), is this the Overworld, and is Live Changes on? Looked at once a second; any thread. */
    boolean hbActive() {
        final long now = System.currentTimeMillis();
        if (now - hbAt < 1000) return hbAct;
        hbAt = now;
        hbAct = !nether && mod_DistantBeta.liveUpdates && DBHeights.tall(world);
        return hbAct;
    }

    /** Worker thread: is HeightsBeta on, with its cache set up (hbStore stays null when there is no world folder to keep it in)? It is set up and taken down as the state changes. */
    private boolean hbWork() {
        if (!hbActive()) {
            if (hbReady) hbDrop();
            return false;
        }
        if (!hbReady) hbCreate();
        return true;
    }

    private void hbCreate() {
        hbReady = true;
        try {
            if (ses == null) {
                final File wdir = findWorldDir(world);
                if (wdir != null) {
                    final File hd = new File(wdir, "HeightsBeta");
                    hbStore = new DBStore(hd, new File(hd, "DistantBetaCache"));            // read: HeightsBeta/region; cache: HeightsBeta/DistantBetaCache
                    hbStore.enabled = mod_DistantBeta.cache;
                }
            } else if (ses.root != null) {
                hbStore = new DBStore(null, new File(ses.root, "HeightsBetaCache"));        // servercache/<world id>/HeightsBetaCache
                hbStore.enabled = mod_DistantBeta.cache;
                hbRemote = ses.remoteUp;
                if (hbRemote != null) { hbRemote.mgr = this; hbRemote.noneInvalidates = true; if (hbStore.enabled) hbRemote.attach(hbStore.dir); }
            }
        } catch (Throwable t) { DBLog.log("[DistantBeta] HeightsBeta: the cache for the upper layer cannot be set up: " + t); }
        DBLog.log("[DistantBeta] HeightsBeta is on for this world: the blocks at y 128-255 are drawn" + (hbStore != null ? " (saved chunks: " + (hbStore.worldDir != null ? hbStore.worldDir + File.separator + "region" : "from the server") + ", cache: " + hbStore.dir + (hbStore.enabled ? "" : " [off]") + ")" : " (the game's loaded chunks only)"));
    }

    /** HeightsBeta (or Live Changes) went off: the upper layers are taken off the chunks and the distant terrain is what it is without it. */
    private void hbDrop() {
        hbReady = false;
        hbFlush();
        hbStore = null; hbRemote = null;
        for (java.util.Map.Entry<Long, DBChunk> e : map.entrySet()) {
            final DBChunk c = e.getValue();
            if (c.up != null) map.put(e.getKey(), c.withUp(null));
        }
        dataVersion++;
        DBLog.log("[DistantBeta] HeightsBeta (or Live Changes) is off now: the upper layer is not drawn");
    }

    private void hbFlush() {
        final DBStore st = hbStore;
        if (st == null) return;
        st.flush();
        final DBRemote r = hbRemote;
        if (r != null) r.flushStamps();
    }

    /** The scratch arrays (blocks, meta, skyL, blkL) hold the upper half of a chunk: its layer, made like a chunk (y 0 of it is y 128). shift: paints come with the y of the world. */
    private DBChunk upperFrom(int cx, int cz, boolean lit, int crc, java.util.ArrayList<int[]> paints) {
        final boolean hl = haveLight;
        final java.util.ArrayList<int[]> pi = paintsIn;
        if (paints != null) for (int[] p : paints) p[1] -= DBChunk.H;           // (those that are not in the layer are dropped by packPaints)
        haveLight = lit; paintsIn = paints;
        try {
            final DBChunk u = build(cx, cz, true, crc);
            u.upper = true;
            return u;
        } finally { haveLight = hl; paintsIn = pi; }
    }

    private boolean hbRange(int cx, int cz) {
        final int pcx = ((int) Math.floor(px)) >> 4, pcz = ((int) Math.floor(pz)) >> 4;
        return Math.abs(cx - pcx) <= hbRemote.maxDist && Math.abs(cz - pcz) <= hbRemote.maxDist;
    }

    /**
     * The upper layer of a chunk (null: it has none, or the server has not told yet: the chunk is made again when it does). Only chunks HeightsBeta has saved (its region files) or the server
     * has are looked at: no chunk is generated up there, and nothing is populated (nothing grows at that height).
     */
    private DBChunk upperFor(int cx, int cz) {
        if (ses == null) return hbStore == null ? null : upperSaved(cx, cz);
        return upperRemote(cx, cz);
    }

    /** Single player: from the cache when HeightsBeta has not saved the chunk again since, else from its region file. */
    private DBChunk upperSaved(int cx, int cz) {
        final int stamp = DBRegion.stampRegion(hbStore.worldDir, cx, cz);
        if (stamp < 0) return null;                                              // not in HeightsBeta's region files: nothing to load
        final byte[] raw = hbStore.get(cx, cz);
        if (raw != null) {
            final DBChunk u = DBChunk.fromBytes(raw);
            if (u != null) {
                u.upper = true;
                if (u.src == 1 && u.crc == stamp && u.hasEx(nHd, nRot, nFlow)) return u;
            }
        }
        final java.util.ArrayList<int[]> paints = new java.util.ArrayList<int[]>();
        final boolean[] lit = new boolean[1];
        Arrays.fill(blocks, (byte) 0); Arrays.fill(meta, (byte) 0);
        if (!hbStore.readSavedChunk(cx, cz, blocks, meta, skyL, blkL, lit, paints)) return null;
        final DBChunk u = upperFrom(cx, cz, lit[0], stamp, paints);
        hbStore.put(cx, cz, u.toBytes());
        return u;
    }

    /** Multiplayer: what the server sent (and the cache keeps), else the cache (the game's loaded chunks put theirs there too). */
    private DBChunk upperRemote(int cx, int cz) {
        final boolean ask = hbRemote != null && hbRange(cx, cz);
        final Object r = ask ? hbRemote.get(cx, cz) : null;
        final byte[] raw = hbStore == null ? null : hbStore.get(cx, cz);
        if (r == DBRemote.NONE) {                                                // the server has nothing up there (any more)
            if (raw != null) hbStore.remove(cx, cz);
            return null;
        }
        DBChunk cu = raw == null ? null : DBChunk.fromBytes(raw);
        if (cu != null) cu.upper = true;
        if (r instanceof DBRemote.Data) {
            final java.util.ArrayList<int[]> paints = new java.util.ArrayList<int[]>();
            final boolean[] lit = new boolean[1];
            Arrays.fill(blocks, (byte) 0); Arrays.fill(meta, (byte) 0);
            if (DBRemote.decode((DBRemote.Data) r, blocks, meta, skyL, blkL, lit, paints)) {
                final DBChunk u = upperFrom(cx, cz, lit[0], 0, paints);
                if (hbStore != null) hbStore.put(cx, cz, u.toBytes());
                hbRemote.setStamp(cx, cz, ((DBRemote.Data) r).stamp);
                if (hbStore != null && hbStore.enabled) hbRemote.done(cx, cz, r);
                return u;
            }
        }
        if (ask && r == null) hbRemote.want(cx, cz);                             // (a cached copy is drawn now and checked against the server's once per session)
        if (r == DBRemote.SAME && cu == null) hbRemote.again(cx, cz);            // the cache lost it: asked for again, without a save time
        return cu;
    }

    /** Multiplayer: is the chunk close enough for the server to answer for it? */
    private boolean remoteRange(int cx, int cz) {
        final int pcx = ((int) Math.floor(px)) >> 4, pcz = ((int) Math.floor(pz)) >> 4;
        return Math.abs(cx - pcx) <= remote.maxDist && Math.abs(cz - pcz) <= remote.maxDist;
    }

    private boolean detailsOff;                 // the scratch world failed: use the imitation instead
    private boolean detailMode;                 // build() of a populated chunk (generated, but with the game's trees etc.)
    private DBWorld dw;

    /** The chunk as the game will populate it (trees, cacti, cane, pumpkins, snow ...), from a private scratch world; null on failure. */
    private DBChunk detailChunk(int cx, int cz) {
        try {
            if (dw == null) dw = DBWorld.create(world, seed, nether);
            if (!dw.details(cx, cz, blocks, meta)) {
                if (dw.failures >= 25) { detailsOff = true; DBLog.log("[DistantBeta] populate disabled after repeated failures; using generated look-alikes"); }
                return null;
            }
            haveLight = false;
            detailMode = true;
            DBChunk c = build(cx, cz, true, 0);
            c.src = 0;
            return c;
        } catch (Throwable t) {
            detailsOff = true;
            DBLog.log("[DistantBeta] populate unavailable: " + t);
            return null;
        } finally { detailMode = false; }
    }

    private final java.util.Random trng = new java.util.Random();

    /**
     * Generated terrain has no trees, cacti, pumpkins or sugar cane (the game adds them when a chunk is populated). Add procedural ones to
     * a copy used for drawing only: the cached chunk stays tree-free, and the same chunk always gets the same trees.
     * Trees stay inside the chunk so nothing depends on neighbours.
     */
    private DBChunk withTrees(DBChunk c, int cx, int cz) {
        if (!mod_DistantBeta.distantDetails || c.src != 0 || nether) return c;
        biomeArr = biomes.a(biomeArr, cx * 16, cz * 16, 16, 16);
        kd b = biomeArr[8 * 16 + 8];
        String n = b != null ? b.n : "";
        int count = 0; boolean spruce = false;
        if (n.equals("Forest")) count = 6;
        else if (n.equals("Rainforest")) count = 10;
        else if (n.equals("Taiga")) { count = 6; spruce = true; }
        else if (n.equals("Seasonal Forest")) count = 3;
        else if (n.equals("Swampland")) count = 3;
        else if (n.equals("Shrubland")) count = 1;
        trng.setSeed(seed * 341873128712L + cx * 132897987541L + cz * 42317861L);
        final short[] d = new short[32768];
        c.decode(d);
        final short log = (short) DBBlocks.material(17, spruce ? 1 : 0), lea = (short) DBBlocks.material(18, spruce ? 1 : 0);
        boolean any = false;
        for (int t = 0; t < count; t++) {
            final int x = 3 + trng.nextInt(10), z = 3 + trng.nextInt(10);
            final int col = (x * 16 + z) * 128;
            final int y = c.ht[x * 16 + z];
            if (y < 40 || y > 100) continue;
            final int top = DBBlocks.mTop[d[col + y]];
            if (top != DBTextures.GRASS && top != DBTextures.SNOW) continue;       // trees grow on land only
            final int h = spruce ? 6 + trng.nextInt(3) : 4 + trng.nextInt(3);
            boolean free = true;
            for (int k = 1; k <= h + 2 && free; k++) if (y + k > 127 || d[col + y + k] != 0) free = false;
            if (!free) continue;
            for (int k = 1; k <= h; k++) d[col + y + k] = log;
            if (spruce) {
                for (int k = 2; k <= h + 1; k++) {
                    final int r = k == h + 1 ? 0 : ((h - k) & 1) + 1 - (k >= h - 1 ? 1 : 0);
                    for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                        if (Math.abs(dx) == r && Math.abs(dz) == r && r > 0) continue;
                        int i = ((x + dx) * 16 + z + dz) * 128 + y + k;
                        if (d[i] == 0) d[i] = lea;
                    }
                }
            } else {
                for (int k = h - 2; k <= h + 1; k++) {
                    final int r = k >= h ? 1 : 2;
                    for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                        if (Math.abs(dx) == r && Math.abs(dz) == r && (k >= h || trng.nextBoolean())) continue;
                        int i = ((x + dx) * 16 + z + dz) * 128 + y + k;
                        if (d[i] == 0) d[i] = lea;
                    }
                }
            }
            any = true;
        }
        // cactus: desert sand
        if (n.equals("Desert")) {
            final short cac = (short) DBBlocks.material(81, 0);
            for (int t = 0; t < 8; t++) {
                final int x = 1 + trng.nextInt(14), z = 1 + trng.nextInt(14), col = (x * 16 + z) * 128, y = c.ht[x * 16 + z];
                if (y < 40 || y > 110 || DBBlocks.mTop[d[col + y]] != DBTextures.SAND) continue;
                final int h = 1 + trng.nextInt(3);
                boolean free = true;
                for (int k = 1; k <= h && free; k++) if (d[col + y + k] != 0) free = false;
                for (int q = 0; q < 4 && free; q++) {                                     // cacti need clear sides
                    final int nx = x + (q == 0 ? 1 : q == 1 ? -1 : 0), nz = z + (q == 2 ? 1 : q == 3 ? -1 : 0);
                    for (int k = 1; k <= h; k++) if (d[(nx * 16 + nz) * 128 + y + k] != 0) free = false;
                }
                if (!free) continue;
                for (int k = 1; k <= h; k++) d[col + y + k] = cac;
                any = true;
            }
        }
        // pumpkin patch: about 1 chunk in 32, on grass
        if (trng.nextInt(32) == 0) {
            final short pum = (short) DBBlocks.material(86, 0);
            final int px = 4 + trng.nextInt(8), pz = 4 + trng.nextInt(8);
            for (int t = 0; t < 24; t++) {
                final int x = Math.max(1, Math.min(14, px + trng.nextInt(7) - 3)), z = Math.max(1, Math.min(14, pz + trng.nextInt(7) - 3));
                final int col = (x * 16 + z) * 128, y = c.ht[x * 16 + z];
                if (y < 40 || y > 110 || DBBlocks.mTop[d[col + y]] != DBTextures.GRASS || d[col + y + 1] != 0) continue;
                d[col + y + 1] = pum; any = true;
            }
        }
        // sugar cane: sand / grass / dirt touching water, 10 tries per chunk as in the game
        {
            final short cane = (short) DBBlocks.material(83, 0);
            for (int t = 0; t < 10; t++) {
                for (int u = 0; u < 20; u++) {
                    final int x = 1 + trng.nextInt(14), z = 1 + trng.nextInt(14), col = (x * 16 + z) * 128, y = c.ht[x * 16 + z];
                    if (y < 50 || y > 100) continue;
                    final int tp = DBBlocks.mTop[d[col + y]];
                    if (d[col + y + 1] != 0 || (tp != DBTextures.SAND && tp != DBTextures.GRASS && tp != DBTextures.DIRT)) continue;
                    boolean wet = false;
                    for (int q = 0; q < 4 && !wet; q++) {
                        final int nx = x + (q == 0 ? 1 : q == 1 ? -1 : 0), nz = z + (q == 2 ? 1 : q == 3 ? -1 : 0);
                        final short nmat = d[(nx * 16 + nz) * 128 + y];
                        wet = liq(nmat) && (DBBlocks.mFlag[nmat] & DBBlocks.F_ICE) == 0;
                    }
                    if (!wet) continue;
                    final int h = 2 + trng.nextInt(trng.nextInt(3) + 1);
                    for (int k = 1; k <= h && y + k < 128 && d[col + y + k] == 0; k++) d[col + y + k] = cane;
                    any = true;
                    break;
                }
            }
        }
        if (!any) return c;
        DBChunk o = new DBChunk();
        o.setFromDense(d);
        System.arraycopy(c.gt, 0, o.gt, 0, 256); System.arraycopy(c.lf, 0, o.lf, 0, 256);
        System.arraycopy(c.wt, 0, o.wt, 0, 256); System.arraycopy(c.bl, 0, o.bl, 0, 256);
        o.src = 0; o.crc = c.crc; o.ex = c.ex; o.pn = c.pn; o.exOk = c.exOk; o.exHd = c.exHd; o.exRot = c.exRot; o.exFlow = c.exFlow;
        return o;
    }

    /** Terrain from the world generator only (no trees, no player changes). */
    DBChunk generate(int cx, int cz) {
        Arrays.fill(blocks, (byte) 0);
        if (nether) {                              // netherrack, the lava sea, soul sand, gravel, bedrock (no glowstone, fire or mushrooms: the game adds those when it populates the chunk)
            hell.a(cx, cz, blocks);
            hell.b(cx, cz, blocks);
            return build(cx, cz, false, 0);
        }
        biomeArr = biomes.a(biomeArr, cx * 16, cz * 16, 16, 16);
        double[] temps = biomes.a;
        gen.a(cx, cz, blocks, biomeArr, temps);   // 3D noise terrain + water
        gen.a(cx, cz, blocks, biomeArr);          // surface blocks (grass/sand/...)
        return build(cx, cz, false, 0);
    }

    static float light(int level) {
        if (level < 0) level = 0;
        if (level > 15) level = 15;
        float f = 1.0f - level / 15.0f;
        return (1.0f - f) / (f * 3.0f + 1.0f) * 0.95f + 0.05f;       // Beta's light brightness table
    }

    /**
     * scale(rgb, f * light(level)) that also remembers the light level the colour was made for: the top byte holds 1 + level, vtx() turns it into the vertex
     * alpha and the vertex shader corrects the colour for OptiFine's brightness setting (see DBGpu). The cache never holds any of this.
     */
    static int litc(int rgb, float f, int level) {
        final int l = level < 0 ? 0 : (level > 15 ? 15 : level);
        return scale(rgb, f * light(l)) | ((l + 1) << 24);
    }

    /**
     * A colour of the additive (block light) pass: lit by the block light level b (1..15), and tagged with b AND the sky light s of the same place: vertex alpha = (b - 1) x 16 + s, 1..239
     * (block level 1 with sky 0, which would be 0, is stored with sky 1: the tag field of a colour holds alpha + 16, and 0..16 are the normal tags). The vertex shader then adds only what
     * the block light has over the sky light there (DBGpu): the brighter of the two, like the game.
     */
    static int litg(int rgb, float f, int b, int s) {
        final int bl = b < 1 ? 1 : (b > 15 ? 15 : b), sl = s < 0 ? 0 : (s > 15 ? 15 : s);
        final int raw = Math.max(1, (bl - 1) * 16 + sl);
        return scale(rgb, f * light(bl)) | ((raw + 16) << 24);
    }

    /**
     * The game's light curve without its floor: (1 - f) / (3 f + 1), f = 1 - level / 15. The Overworld's light table is 0.05 + 0.95 x this (light), the Nether's (WorldProviderHell) is
     * 0.1 + 0.9 x this: the Nether's ambient level (netherAmbient, drawn by the normal pass) already is the floor, the block light adds only the curve on top of it.
     */
    static float curve(int level) {
        if (level < 0) level = 0;
        if (level > 15) level = 15;
        final float f = 1.0f - level / 15.0f;
        return (1.0f - f) / (f * 3.0f + 1.0f);
    }

    /** litg for the Nether: the colour carries the curve alone (see curve), not the Overworld's table, whose floor of 0.05 made every low level of lava, fire and glowstone light too bright. */
    static int litgNether(int rgb, float f, int b, int s) {
        final int bl = b < 1 ? 1 : (b > 15 ? 15 : b), sl = s < 0 ? 0 : (s > 15 ? 15 : s);
        final int raw = Math.max(1, (bl - 1) * 16 + sl);
        return scale(rgb, f * curve(bl)) | ((raw + 16) << 24);
    }

    /** litc for the normal pass (sk < 0), litg for the additive pass (lv = block light level, sk = sky light level). */
    static int lc(int rgb, float f, int lv, int sk) { return sk < 0 ? litc(rgb, f, lv) : litg(rgb, f, lv, sk); }

    /** Vertex alpha for a colour made by litc: level * 16; 255 = no level (the shader leaves such colours alone). */
    static int alphaOf(int rgb) {
        final int t = rgb >>> 24;
        return t == 0 ? 255 : (t <= 16 ? (t - 1) * 16 : t - 16);          // t > 16: a colour of the additive pass (litg), its tag is the alpha itself
    }

    static final float ICE_VANILLA_A = 0.624f, ICE_OPAQUE_A = 0.86f;

    /**
     * The brightest a channel of the distant ice's colour may be. Vanilla ice (opacity 0.624) always looked right with the colour cut off at 255 / P (what a vertex colour x pattern scale P
     * could hold: the blue channel of 195 shows as 168), but an ice texture that is more opaque has a brighter blue and lost far more of it that way. So the limit rises with the ice's
     * opacity: exactly 255 / P at vanilla's, white at 0.86 and above (the opacity of the texture pack that showed the problem); more translucent ice keeps vanilla's limit.
     */
    static int iceLimit(int rgb, float p, float ia) {
        final float lo = 255f / Math.max(1f, p);
        float t = (ia - ICE_VANILLA_A) / (ICE_OPAQUE_A - ICE_VANILLA_A);
        t = t < 0f ? 0f : (t > 1f ? 1f : t);
        final int cap = (int) (lo + t * (255f - lo));
        final int r = Math.min(cap, (rgb >> 16) & 255), g = Math.min(cap, (rgb >> 8) & 255), b = Math.min(cap, rgb & 255);
        return (r << 16) | (g << 8) | b;
    }

    /** Like scale, but a factor that would push a channel past white is lowered for all three channels, so a bright colour keeps its hue (scale clips each channel on its own: bright cyan turns grey). */
    static int fit(int rgb, float f) {
        final int m = Math.max((rgb >> 16) & 255, Math.max((rgb >> 8) & 255, rgb & 255));
        if (m > 0 && m * f > 255f) f = 255f / m;
        return scale(rgb, f);
    }

    static int scale(int rgb, float f) {
        int r = Math.min(255, (int) (((rgb >> 16) & 255) * f));
        int g = Math.min(255, (int) (((rgb >> 8) & 255) * f));
        int b = Math.min(255, (int) ((rgb & 255) * f));
        return (r << 16) | (g << 8) | b;
    }

    private static boolean liq(int m) { return m != 0 && (DBBlocks.mFlag[m] & DBBlocks.F_LIQ) != 0; }

    private final byte[] nlv = new byte[32768];
    private final int[] nq = new int[1 << 17];

    static boolean lightTrans(int m) {
        return m == 0 || (DBBlocks.mFlag[m] & (DBBlocks.F_LIQ | DBBlocks.F_THIN)) != 0 || DBTextures.cut(DBBlocks.mTop[m]);
    }

    /**
     * Block light of a chunk with no light data of its own (generated terrain) in the Nether, where there is no sky light at all: every light
     * source (lava, glowstone, fire ...) fills the open cells around it, 1 level less per block; solid blocks (lava included) stop it.
     * Only the chunk itself is looked at: the light crosses the chunk borders later, once the neighbours are there (bleed, DBLight).
     */
    private void netherLight() {
        Arrays.fill(skyL, (byte) 0);
        Arrays.fill(blkL, (byte) 0);
        Arrays.fill(nlv, (byte) 0);
        int head = 0, tail = 0;
        final int mask = nq.length - 1;
        for (int i = 0; i < 32768; i++) {
            final int e = DBBlocks.lightOf(blocks[i]);
            if (e <= 1) continue;
            for (int d = 0; d < 6; d++) {
                final int j = nbr(i, d);
                if (j < 0 || nlv[j] >= e - 1 || !lightTrans(mc[j])) continue;
                nlv[j] = (byte) (e - 1);
                nq[tail++ & mask] = j;
            }
        }
        while (head != tail) {
            final int i = nq[head++ & mask];
            final int l = nlv[i];
            if (l <= 1) continue;
            for (int d = 0; d < 6; d++) {
                final int j = nbr(i, d);
                if (j < 0 || nlv[j] >= l - 1 || !lightTrans(mc[j])) continue;
                nlv[j] = (byte) (l - 1);
                if (tail - head < mask) nq[tail++ & mask] = j;
            }
        }
        for (int i = 0; i < 32768; i++) {
            final int l = nlv[i];
            if (l > 0) blkL[i >> 1] |= (byte) ((i & 1) == 0 ? l : l << 4);
        }
    }

    /** Neighbour d (0..5) of cell i (index (x * 16 + z) * 128 + y) inside the chunk, or -1. */
    static int nbr(int i, int d) {
        switch (d) {
            case 0: return (i & 127) > 0 ? i - 1 : -1;
            case 1: return (i & 127) < 127 ? i + 1 : -1;
            case 2: return ((i >> 7) & 15) > 0 ? i - 128 : -1;
            case 3: return ((i >> 7) & 15) < 15 ? i + 128 : -1;
            case 4: return (i >> 11) > 0 ? i - 2048 : -1;
            default: return (i >> 11) < 15 ? i + 2048 : -1;
        }
    }

    private final int[] hy = new int[256];
    private static int iceMat = -1;

    /** Block columns, colours and light of one chunk from blocks[] / meta[] (real world) or blocks[] only (generated). */
    private DBChunk build(int cx, int cz, boolean real, int crc) {
        biomeArr = biomes.a(biomeArr, cx * 16, cz * 16, 16, 16);
        double[] temps = biomes.a;
        double[] rain = biomes.b;
        int nl = DBBlocks.cook(blocks, real ? meta : null, mc, lights);
        DBChunk out = new DBChunk();
        out.src = (byte) (real ? 1 : 0);
        out.crc = crc;
        if (exWanted) {
            out.ex = DBBlocks.extras(blocks, real ? meta : null, exHdW, exRotW, exFlowW);
            out.pn = packPaints(cx, cz, paintsIn);
            out.exOk = true; out.exHd = exHdW; out.exRot = exRotW; out.exFlow = exFlowW;
        }
        if (iceMat < 0) iceMat = DBBlocks.mat(DBTextures.ICE, DBTextures.ICE, DBTextures.ICE, DBBlocks.F_LIQ | DBBlocks.F_ICE);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int idx = x * 16 + z;
                int base = idx * 128;
                float t01 = (float) Math.max(0.0, Math.min(1.0, temps[idx]));
                float rn = (float) Math.max(0.0, Math.min(1.0, rain[idx])) * t01;
                kd biome = biomeArr[idx];
                out.gt[idx] = grassColor(biome, t01, rn, !real);
                out.lf[idx] = foliageColor(t01, rn);

                int h = 127;
                while (h > 0 && blocks[base + h] == 0) h--;
                hy[idx] = h;

                int top = 127;
                while (top >= 0 && mc[base + top] == 0) top--;
                if (top < 0) continue;
                int m0 = mc[base + top];
                // the generator never places ice or snow (the game adds them later, when the chunk is populated), so
                // freeze cold-biome water and cover cold land here, like the real world looks
                final double snowT = temps[idx] - (double) (top + 1 - 64) / 64.0 * 0.3;      // exactly the game's snow rule
                if (liq(m0) ? ((!real || detailMode) && t01 < 0.15f) : (!real && snowT < 0.5 && top < 127)) {
                    if (liq(m0)) mc[base + top] = (short) iceMat;
                    else if (DBBlocks.mTop[m0] != DBTextures.LAVA && DBBlocks.mTop[m0] != DBTextures.BEDROCK
                            && DBBlocks.mTop[m0] != DBTextures.SNOW && DBBlocks.mTop[m0] != DBTextures.ICE) {
                        int sd = DBBlocks.mSide[m0];
                        mc[base + top] = (short) DBBlocks.mat(DBTextures.SNOW, sd == DBTextures.GRASS_SIDE ? DBTextures.SNOW_SIDE : sd,
                            DBBlocks.mBot[m0], DBBlocks.mFlag[m0]);
                    }
                    m0 = mc[base + top];
                }
                if (liq(m0)) {
                    // Beta: every water block removes 3 levels of sky light, so the floor under d blocks of water
                    // is lit with level 15 - 3d. Stored relative to full daylight.
                    int yy = top;
                    while (yy > 0 && liq(mc[base + yy])) yy--;
                    int depth = top - yy;
                    if (liq(mc[base + yy])) depth++;
                    int floorM = mc[base + yy];
                    int floorRgb = liq(floorM) || floorM == 0 ? 0x2038A0
                        : (DBBlocks.mTop[floorM] == DBTextures.GRASS ? out.gt[idx] : tileColor(DBBlocks.mTop[floorM]));
                    out.wt[idx] = scale(floorRgb, light(15 - 3 * depth));
                }
            }
        }
        out.setFromDense(mc);
        if (haveLight) out.setLight(skyL, blkL);
        else if (nether) { netherLight(); out.setLight(skyL, blkL); }       // generated Nether terrain: block light from the lava sea, glowstone, fire ...

        // block light just above the top surface of every column (torches, lava, glowstone ... shine on their surroundings)
        if (nl > 0 && mod_DistantBeta.blockLight && !haveLight) {
            int ns = 0;
            final int[] sx = new int[nl], sy = new int[nl], sz = new int[nl], sl = new int[nl];
            for (int i = 0; i < nl; i++) {
                int v = lights[i];
                int x = v & 15, z = (v >> 4) & 15, y = (v >> 8) & 255, lv = (v >> 16) & 15;
                if (y < hy[x * 16 + z] - 1) continue;                 // buried: lava in a cave, a torch inside a hill ...
                sx[ns] = x; sy[ns] = y; sz[ns] = z; sl[ns] = lv; ns++;
            }
            if (ns > 0) {
                for (int idx = 0; idx < 256; idx++) {
                    if (out.ht[idx] < 0) continue;
                    int cxl = idx >> 4, czl = idx & 15, ay = out.ht[idx] + 1, best = 0;
                    for (int i = 0; i < ns; i++) {
                        int lv = sl[i] - Math.abs(sx[i] - cxl) - Math.abs(sz[i] - czl) - Math.abs(sy[i] - ay);
                        if (lv > best) best = lv;
                    }
                    out.bl[idx] = (byte) best;
                }
            }
        }
        return out;
    }

    private static int grassColor(kd biome, float temp, float rain, boolean canopyHint) {
        int g = 0x5DAA3C;
        if (grassMap != null) {
            int gx = (int) ((1.0f - temp) * 255.0f);
            int gy = (int) ((1.0f - rain) * 255.0f);
            g = grassMap.getRGB(gx, gy) & 0xFFFFFF;
        }
        String n = biome != null ? biome.n : null;
        if (canopyHint && n != null && (n.equals("Forest") || n.equals("Taiga") || n.equals("Rainforest")
                || n.equals("Swampland") || n.equals("Seasonal Forest"))) {
            g = mix(g, 0x1E3A12, 0.35f);   // hint of tree canopy (generated terrain has no trees)
        }
        return g;
    }

    private static int foliageColor(float temp, float rain) {
        if (foliageMap == null) return 0x48B518;
        int gx = (int) ((1.0f - temp) * 255.0f);
        int gy = (int) ((1.0f - rain) * 255.0f);
        return foliageMap.getRGB(gx, gy) & 0xFFFFFF;
    }

    static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    // ------------------------------------------------------------------ meshing
    private void maybeMesh() {
        if (meshers == null) startMeshers();
        long now = System.currentTimeMillis();
        if (map.isEmpty()) return;
        if (backlog == 0 && now - lastScan < 120) return;       // scanning is cheap, but not worth doing every iteration
        lastScan = now;
        double mx = px, mz = pz, my = py;
        int[] win = window();
        double winHalf = Math.max(Math.max(mx - win[0], win[2] - mx), Math.max(mz - win[1], win[3] - mz));
        float speed = mod_DistantBeta.revealSpeed;
        float rr = speed <= 0 ? mod_DistantBeta.radius
            : Math.min((float) mod_DistantBeta.radius, (float) winHalf + speed * (now - startTime) / 1000.0f);
        revealR = rr;
        scan(mx, my, mz, vr, rr, false, true);
    }

    private static int chan(int a, int b) {
        return Math.max(Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)),
            Math.max(Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)), Math.abs((a & 255) - (b & 255))));
    }

    // build-time state
    private int radius;
    private double ox, oz;
    private boolean textured;
    private int fullCell, halfCell;
    private boolean transW, transI;                        // waterTransparency / iceTransparency (GPU path, textured): water / ice in the high detail zone is drawn translucent
    private boolean exactT;                                // exactTextures (textured): the high detail zone draws the tiles as they are in the game files
    private boolean rotT;                                  // blockRotation (textured): the high detail zone draws the faces of blocks with a front / a state as the game does
    private boolean flowT;                                 // flowingLiquids (textured): the high detail zone draws water and lava with the heights the game gives them
    private int wRgb, iRgb;
    private float wA, iA;

    private static final int NB1 = DBTextures.N * DBTextures.BTIERS + 1;   // last batch of a pass = untextured
    private static final class Batch {
        float[] p = new float[3 * 512];
        float[] t = new float[2 * 512];
        byte[] c = new byte[4 * 512];
        int n;
    }

    // ------------------------------------------------------------------ mesher threads
    private Mesher[] meshers;
    private java.util.concurrent.ExecutorService pool;

    private void startMeshers() {
        final int n = Math.max(1, mod_DistantBeta.meshThreads);
        meshers = new Mesher[n];
        for (int i = 0; i < n; i++) meshers[i] = new Mesher();
        if (n > 1) {
            pool = java.util.concurrent.Executors.newFixedThreadPool(n - 1, new java.util.concurrent.ThreadFactory() {
                int k;
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "DistantBeta-mesher-" + (++k));
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    return t;
                }
            });
        }
        DBLog.log("[DistantBeta] meshing with " + n + " thread" + (n == 1 ? "" : "s"));
    }

    private DBTile buildOne(Mesher m, TileSt st, boolean publish, DBTile.Sq sq, double mx, double my, double mz) {
        st.failed = false;
        try {
            final DBTile t = m.buildTile(st.tx, st.tz, st.want, st.wantRefs, st.wantNbl);
            if (t != null && publish) { if (DBTile.gpu) t.fillRaw(); else t.squeeze(sq, mx, my, mz); }     // CPU mode: arrives already squeezed for the player
            return t;
        } catch (Throwable ex) {                      // one bad tile must not stop the worker
            st.failed = true;                         // (tried again when the render state changes, like a published tile)
            if (!m.buildErrLogged) { m.buildErrLogged = true; DBLog.log("[DistantBeta] tile build failed, skipping it:"); DBLog.trace(ex); }
            return null;
        }
    }

    // ------------------------------------------------------------------ tiles (incremental meshing)
    /** Worker-side bookkeeping of one tile: what its published mesh was built from. */
    static final int REFN = 9;
    private static final class TileSt {
        int tx, tz, stamp;
        final byte[] lev = new byte[16];            // cell level of each chunk in the published mesh (-1 = nothing drawn)
        final DBChunk[] refs = new DBChunk[REFN * 16];     // chunk data it was built from: self, W, E, N, S, then NW, NE, SW, SE (only where Flowing Liquids needs them: the corner cells of its grid) per chunk
        final byte[] nbl = new byte[64];            // levels of the neighbouring chunks (W, E, N, S) it was built with
        final byte[] want = new byte[16];
        final byte[] wantNbl = new byte[64];
        final DBChunk[] wantRefs = new DBChunk[REFN * 16];
        boolean published, hasLiquid, failed;      // failed: the last build threw (the tile is a hole until its data or the render state changes)
        int stateEp = -1, liqEp = -1;
        double dist;
        DBTile kept;                                 // offline tests only
        TileSt() { java.util.Arrays.fill(lev, (byte) -1); }
    }
    private final java.util.HashMap<Long, TileSt> tileSt = new java.util.HashMap<Long, TileSt>();
    private int stateEpoch, liqEpoch, lastStateSig = Integer.MIN_VALUE, scanId;
    private long lastScan, lastStats;
    private int backlog;
    private boolean keepTiles;

    private void prepareState() {
        radius = mod_DistantBeta.radius;
        DBTextures tx = mod_DistantBeta.tex;
        textured = mod_DistantBeta.textures && tx != null && tx.ready;
        if (textured) {
            wRgb = tx.waterRgb; wA = tx.waterA; iRgb = tx.iceRgb; iA = tx.iceA;
        } else {
            wRgb = DEF_WATER; wA = DEF_WATER_A; iRgb = DEF_ICE; iA = DEF_ICE_A;
        }
        fullCell = mod_DistantBeta.fullTexCell;
        halfCell = mod_DistantBeta.halfTexCell;
        transW = textured && DBTile.gpu && mod_DistantBeta.waterTransparency;
        transI = textured && DBTile.gpu && mod_DistantBeta.iceTransparency;
        exactT = textured && mod_DistantBeta.exactTextures;
        rotT = textured && mod_DistantBeta.blockRotation;
        flowT = textured && mod_DistantBeta.flowingLiquids;
        int sig = (hdOn() ? 1 << 28 : 0) | (flowT ? 1 << 27 : 0) | (rotT ? 1 << 26 : 0) | (exactT ? 1 << 25 : 0) | (textured ? 1 : 0) | (fullCell << 4) | (halfCell << 10) | (mod_DistantBeta.caveCulling ? 1 << 20 : 0) | (mod_DistantBeta.alwaysRenderPaintings ? 1 << 21 : 0) | (mod_DistantBeta.alwaysRenderSigns ? 1 << 22 : 0) | (transW ? 1 << 23 : 0) | (transI ? 1 << 24 : 0);
        if (sig != lastStateSig) { lastStateSig = sig; stateEpoch++; }
        // the measured water / ice look changed (animated water is sampled over the first seconds): only
        // tiles that contain water or ice need rebuilding
        long now = System.currentTimeMillis();
        final int dc = 5;
        final float da = 0.02f;
        if (now - lastStats > 600 && (Math.abs(wA - lastWA) > da || Math.abs(iA - lastIA) > da
            || chan(wRgb, lastWRgb) > dc || chan(iRgb, lastIRgb) > dc)) {
            lastWRgb = wRgb; lastWA = wA; lastIRgb = iRgb; lastIA = iA;
            liqEpoch++; lastStats = now;
        }
    }

    /**
     * Compares what every tile should look like now (cell size of each chunk, chunk data) with what was built, and
     * rebuilds the tiles that differ, nearest first, for at most ~40 ms (all of them when 'all'). A tile is a group
     * of 4 x 4 chunks; everything else stays untouched.
     */
    /** Does the chunk have a sign among its shapes (cached in the chunk)? */
    static boolean hasPn(DBChunk c) { return c != null && (c.pn.length > 0 || c.up != null && c.up.pn.length > 0); }

    static boolean hasSigns(DBChunk c) {
        if (c.up != null && hasSigns(c.up)) return true;                // (HeightsBeta: the upper layer's own)
        if (c.signs == 0) {
            byte r = 1;
            for (int v : c.ex) {
                if ((v & (1 << 27)) != 0) continue;
                final int id = (v >> 19) & 255;
                if (id == 63 || id == 68) { r = 2; break; }
            }
            c.signs = r;
        }
        return c.signs == 2;
    }

    /** Has the chunk signs, and is some part of it beyond the range the game draws them to? */
    private static boolean signsNear(DBChunk c, int bx, int bz, double mx, double mz) {
        if (!hasSigns(c)) return false;
        final double fx = Math.max(Math.abs(bx - mx), Math.abs(bx + 16 - mx)), fz = Math.max(Math.abs(bz - mz), Math.abs(bz + 16 - mz));
        return Math.sqrt(fx * fx + fz * fz) > DBTextures.PAINT_CUT[DBTextures.SIGN_CLASS] - DBTextures.PAINT_MARGIN[DBTextures.SIGN_CLASS] - 1.0;
    }

    /** Has the chunk (or a neighbour: a painting can reach into it) paintings, and is some part of it far enough for the game to have stopped drawing a painting? */
    private static boolean paintsNear(DBChunk[] grid, int ci, int gw, int bx, int bz, double mx, double mz) {
        final DBChunk c = grid[ci], w = grid[ci - 1], e = grid[ci + 1], n = grid[ci - gw], so = grid[ci + gw];
        if (!(hasPn(c) || hasPn(w) || hasPn(e) || hasPn(n) || hasPn(so))) return false;
        final double fx = Math.max(Math.abs(bx - mx), Math.abs(bx + 16 - mx)), fz = Math.max(Math.abs(bz - mz), Math.abs(bz + 16 - mz));
        return Math.sqrt(fx * fx + fz * fz) > DBTextures.PAINT_CUT[1] - DBTextures.PAINT_MARGIN[1] - 1.0;
    }

    private void scan(double mx, double my, double mz, float r, float rr, boolean all, boolean publish) {
        if (meshers == null) startMeshers();
        prepareState();
        final int[] win = window();
        final double winHalf = Math.max(Math.max(mx - win[0], win[2] - mx), Math.max(mz - win[1], win[3] - mz));
        final double span = Math.max(16.0, radius - winHalf);
        final boolean ringOn = haveWin && DBTile.gpu && DBGpu.ringReady && mod_DistantBeta.ringChunks > 0;
        final int ringBlocks = mod_DistantBeta.ringChunks * 16;
        final boolean hdOn = hdOn();
        final double hd = hdOn ? hdRadius() : 0.0;                // the high detail zone: 1:1 with real shapes; the detail curve starts after it
        // Water Transparency / Ice Transparency / Exact Textures / Block Rotation / Flowing Liquids use the High Detail Radius with High Detail off too: that zone is 1:1 (level 0 + the flag) so that the water and ice have their real faces,
        // every block its own exact tile, every block with a front, a state or a rotation its own faces and every flowing liquid its own heights, nothing else of the high detail zone
        final boolean zoneOn = hdOn || ((transW || transI || exactT || rotT || flowT) && mod_DistantBeta.highDetailRadius > 0);
        final double zr = mod_DistantBeta.highDetailRadius;
        final double rest = Math.max(16.0, span - hd);
        final int maxLevel = mod_DistantBeta.maxLevel;
        final float curve = mod_DistantBeta.detailCurve;
        final int cxMin = ((int) Math.floor(mx - radius) >> 4) - 1, cxMax = ((int) Math.floor(mx + radius) >> 4) + 1;
        final int czMin = ((int) Math.floor(mz - radius) >> 4) - 1, czMax = ((int) Math.floor(mz + radius) >> 4) + 1;
        final int tx0 = cxMin >> 2, tx1 = cxMax >> 2, tz0 = czMin >> 2, tz1 = czMax >> 2;
        final int gx0 = (tx0 << 2) - 1, gz0 = (tz0 << 2) - 1;
        final int gw = ((tx1 << 2) + 4) - gx0 + 1, gh = ((tz1 << 2) + 4) - gz0 + 1;
        final DBChunk[] grid = new DBChunk[gw * gh];
        for (int z = 0; z < gh; z++) for (int x = 0; x < gw; x++) grid[z * gw + x] = map.get(key(gx0 + x, gz0 + z));
        final int sid = ++scanId;
        final byte[] lv = new byte[gw * gh];
        java.util.Arrays.fill(lv, (byte) -1);
        // pass 1: cell size of every chunk
        for (int tz = tz0; tz <= tz1; tz++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                Long tk = key(tx, tz);
                TileSt st = tileSt.get(tk);
                if (st == null) { st = new TileSt(); st.tx = tx; st.tz = tz; tileSt.put(tk, st); }
                st.stamp = sid;
                for (int k = 0; k < 16; k++) {
                    final int cx = (tx << 2) + (k & 3), cz = (tz << 2) + (k >> 2);
                    final int bx = cx << 4, bz = cz << 4;
                    final DBChunk self = grid[(cz - gz0) * gw + (cx - gx0)];
                    int level = -1;
                    if (self != null && (!(bx >= win[0] && bx + 16 <= win[2] && bz >= win[1] && bz + 16 <= win[3]) || ringOn && Math.min(Math.min(bx - win[0], win[2] - bx - 16), Math.min(bz - win[1], win[3] - bz - 16)) < ringBlocks)) {   // else drawn by the game (the ring chunks inside its edge are meshed too and masked by depth when drawn)
                        double nx = (mx >= bx && mx <= bx + 16) ? 0 : Math.min(Math.abs(bx - mx), Math.abs(bx + 16 - mx));
                        double nz = (mz >= bz && mz <= bz + 16) ? 0 : Math.min(Math.abs(bz - mz), Math.abs(bz + 16 - mz));
                        if (Math.sqrt(nx * nx + nz * nz) <= rr) {
                            // cell size from the distance beyond the edge of the real render area: 1, 2, 4, 8 or 16 blocks
                            double cxm = bx + 8, czm = bz + 8;
                            double e = Math.max(Math.max(win[0] - cxm, cxm - win[2]), Math.max(win[1] - czm, czm - win[3]));
                            final int old0 = st.lev[k];
                            if (zoneOn && (e <= zr || (old0 >= 16 && e <= zr + 24))) {
                                level = 16;                                  // level 0 + the high detail flag
                            } else {
                                double t = Math.max(0.0, Math.min(1.0, (e - hd) / rest));
                                double u = curve <= 0f ? maxLevel + 1 : Math.pow(t, curve) * (maxLevel + 1);       // curve 0: every mesh at the largest size
                                level = Math.min(maxLevel, (int) Math.floor(u));
                                int old = old0;
                                if (old >= 0) old &= 15;
                                if (old > maxLevel) old = maxLevel;
                                if (old >= 0 && level != old) {   // hysteresis: a chunk near a threshold must not flip back and forth
                                    if (level > old && u < level + 0.15) level = old;
                                    else if (level < old && u > old - 0.15) level = old;
                                }
                            }
                        }
                    }
                    int want = level;
                    if (level < 0 && self != null && ringOn && hdOn && bx >= win[0] && bx + 16 <= win[2] && bz >= win[1] && bz + 16 <= win[3]
                        && (mod_DistantBeta.alwaysRenderPaintings && paintsNear(grid, (cz - gz0) * gw + (cx - gx0), gw, bx, bz, mx, mz) || mod_DistantBeta.alwaysRenderSigns && signsNear(self, bx, bz, mx, mz))) {
                        want = Mesher.PAINT_ONLY;                          // the game draws this chunk (and its paintings and signs up to a range): only those beyond that range are meshed
                    }
                    st.want[k] = (byte) want;
                    lv[(cz - gz0) * gw + (cx - gx0)] = (byte) level;          // (neighbours see nothing here: no skirts)
                }
            }
        }
        // pass 2: which tiles differ from what was built
        final java.util.ArrayList<TileSt> dirty = new java.util.ArrayList<TileSt>();
        for (int tz = tz0; tz <= tz1; tz++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                TileSt st = tileSt.get(key(tx, tz));
                boolean diff = false, any = false;
                for (int k = 0; k < 16; k++) {
                    final int cx = (tx << 2) + (k & 3), cz = (tz << 2) + (k >> 2);
                    final int level = st.want[k];
                    if (level >= 0) {
                        any = true;
                        final int ci = (cz - gz0) * gw + (cx - gx0);
                        DBChunk[] wr = st.wantRefs;
                        wr[k * REFN] = grid[ci]; wr[k * REFN + 1] = grid[ci - 1]; wr[k * REFN + 2] = grid[ci + 1]; wr[k * REFN + 3] = grid[ci - gw]; wr[k * REFN + 4] = grid[ci + gw];
                        final boolean dg = flowT && level >= 16 && level != Mesher.PAINT_ONLY;       // Flowing Liquids: the height of a liquid at a corner of the chunk needs the chunk on the diagonal too
                        wr[k * REFN + 5] = dg ? grid[ci - gw - 1] : null; wr[k * REFN + 6] = dg ? grid[ci - gw + 1] : null; wr[k * REFN + 7] = dg ? grid[ci + gw - 1] : null; wr[k * REFN + 8] = dg ? grid[ci + gw + 1] : null;
                        st.wantNbl[k * 4] = lv[ci - 1]; st.wantNbl[k * 4 + 1] = lv[ci + 1]; st.wantNbl[k * 4 + 2] = lv[ci - gw]; st.wantNbl[k * 4 + 3] = lv[ci + gw];
                        if (level != st.lev[k]) diff = true;
                        else {
                            for (int q = 0; q < REFN; q++) if (wr[k * REFN + q] != st.refs[k * REFN + q]) { diff = true; break; }
                            // a neighbour's cell size only matters to the cracks along the shared edge
                            for (int q = 0; q < 4 && !diff; q++) {
                                int a = st.wantNbl[k * 4 + q], b = st.nbl[k * 4 + q];
                                if (flowT && level >= 16 && level != Mesher.PAINT_ONLY && (a >= 0 && a < 16) != (b >= 0 && b < 16)) diff = true;      // Flowing Liquids: the lava of a zone chunk meets the full block lava of a chunk outside of the zone (lavaRamp)
                                if (a >= 0) a &= 15;
                                if (b >= 0) b &= 15;
                                if (a != b && (a >= 0 && a < (level & 15) || b >= 0 && b < (level & 15))) diff = true;
                            }
                        }
                    } else if (st.lev[k] != -1) diff = true;
                }
                if (!diff && (st.published || st.failed) && (st.stateEp != stateEpoch || (st.hasLiquid && st.liqEp != liqEpoch))) diff = true;
                if (diff && !(!any && !st.published)) {
                    st.dist = Math.hypot((tx << DBTile.SHIFT) + DBTile.SIZE / 2.0 - mx, (tz << DBTile.SHIFT) + DBTile.SIZE / 2.0 - mz);
                    dirty.add(st);
                }
            }
        }
        // tiles that left the area
        for (java.util.Iterator<java.util.Map.Entry<Long, TileSt>> it = tileSt.entrySet().iterator(); it.hasNext();) {
            java.util.Map.Entry<Long, TileSt> en = it.next();
            TileSt st = en.getValue();
            if (st.stamp == sid) continue;
            if (st.published && publish) publish(en.getKey(), DBTile.REMOVED);
            if (!keepTiles) it.remove();
        }
        java.util.Collections.sort(dirty, new java.util.Comparator<TileSt>() {
            public int compare(TileSt a, TileSt b) { return a.dist < b.dist ? -1 : (a.dist > b.dist ? 1 : 0); }
        });
        final DBTile.Sq sq = DBTile.Sq.compute(mx, mz, win, r, radius);
        final long t0 = System.nanoTime();
        if (stoneMat < 0) stoneMat = DBBlocks.mat(DBTextures.STONE, DBTextures.STONE, DBTextures.STONE, 0);   // the material registry is not thread safe
        final int nt = meshers.length;
        int done = 0;
        while (done < dirty.size()) {
            if (stop) return;
            if (!all && done > 0 && System.nanoTime() - t0 > 40000000L) break;
            final int n = Math.min(nt, dirty.size() - done);
            final DBTile[] res = new DBTile[n];
            final boolean pub = publish;
            if (n == 1 || pool == null) {
                for (int j = 0; j < n; j++) res[j] = buildOne(meshers[j], dirty.get(done + j), pub, sq, mx, my, mz);
            } else {
                final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(n - 1);
                for (int j = 1; j < n; j++) {
                    final int jj = j;
                    final TileSt st = dirty.get(done + j);
                    pool.execute(new Runnable() {
                        public void run() {
                            try { res[jj] = buildOne(meshers[jj], st, pub, sq, mx, my, mz); } finally { latch.countDown(); }
                        }
                    });
                }
                res[0] = buildOne(meshers[0], dirty.get(done), pub, sq, mx, my, mz);
                try { latch.await(); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
            }
            for (int j = 0; j < n; j++) {
                final TileSt st = dirty.get(done + j);
                final DBTile t = res[j];
                System.arraycopy(st.want, 0, st.lev, 0, 16);
                System.arraycopy(st.wantNbl, 0, st.nbl, 0, 64);
                System.arraycopy(st.wantRefs, 0, st.refs, 0, REFN * 16);
                st.stateEp = stateEpoch; st.liqEp = liqEpoch;
                st.hasLiquid = t != null && t.liquid;
                Long tk = key(st.tx, st.tz);
                if (t != null) {
                    t.key = tk.longValue();
                    if (publish) publish(tk, t);
                    if (keepTiles) { if (st.kept != null) st.kept.release(); st.kept = t; }
                    st.published = true;
                } else {
                    if (st.published && publish) publish(tk, DBTile.REMOVED);
                    st.published = false;
                    if (keepTiles) st.kept = null;
                }
            }
            done += n;
        }
        backlog = dirty.size() - done;
    }

    /**
     * Offline tests: builds every tile synchronously and merges them into one legacy mesh (positions relative to
     * floor(player / 32) * 32), the way the renderer used to receive it.
     */
    DBMesh buildMesh(double mx, double my, double mz, float r) {
        px = mx; py = my; pz = mz; vr = r;
        keepTiles = true;
        tileSt.clear();
        scan(mx, my, mz, r, revealR, true, false);
        final double mox = Math.floor(mx / 32.0) * 32.0, moz = Math.floor(mz / 32.0) * 32.0;
        final int NBT = 4 * NB1;
        int total = 0;
        final int[] cnt = new int[NBT];
        final java.util.ArrayList<DBTile> ts = new java.util.ArrayList<DBTile>();
        for (TileSt st : tileSt.values()) if (st.kept != null) ts.add(st.kept);
        for (DBTile t : ts) { total += t.count; for (int b = 0; b < t.nb; b++) cnt[t.bId[b]] += t.bCount[b]; }
        if (total == 0) return null;
        int nb = 0;
        for (int i = 0; i < NBT; i++) if (cnt[i] > 0) nb++;
        DBMesh m = new DBMesh();
        m.count = total; m.nb = nb;
        m.src = new float[total * 3];
        m.tmp = new float[total * 3];
        m.pos = ByteBuffer.allocateDirect(total * 12).order(ByteOrder.nativeOrder()).asFloatBuffer();
        m.uv = ByteBuffer.allocateDirect(total * 8).order(ByteOrder.nativeOrder()).asFloatBuffer();
        m.col = ByteBuffer.allocateDirect(total * 4).order(ByteOrder.nativeOrder());
        m.bStart = new int[nb]; m.bCount = new int[nb]; m.bType = new int[nb]; m.bTier = new int[nb]; m.bGlow = new boolean[nb]; m.bTrans = new byte[nb];
        int at = 0, bi = 0;
        for (int i = 0; i < NBT; i++) {
            if (cnt[i] == 0) continue;
            for (DBTile t : ts) {
                for (int b = 0; b < t.nb; b++) {
                    if (t.bId[b] != i) continue;
                    final float dx = (float) (t.ox - mox), dz = (float) (t.oz - moz);
                    for (int v = 0; v < t.bCount[b]; v++) {
                        int s0 = (t.bStart[b] + v) * 3, d0 = (at + v) * 3;
                        m.src[d0] = t.src[s0] + dx; m.src[d0 + 1] = t.src[s0 + 1]; m.src[d0 + 2] = t.src[s0 + 2] + dz;
                        m.uv.put(t.uv.get((t.bStart[b] + v) * 2)); m.uv.put(t.uv.get((t.bStart[b] + v) * 2 + 1));
                        for (int q = 0; q < 4; q++) m.col.put(t.col.get((t.bStart[b] + v) * 4 + q));
                    }
                    at += t.bCount[b];
                    if (m.bCount[bi] == 0) {
                        m.bStart[bi] = at - t.bCount[b]; m.bType[bi] = t.bType[b]; m.bTier[bi] = t.bTier[b]; m.bGlow[bi] = t.bGlow[b]; m.bTrans[bi] = (byte) t.trans(b);
                    }
                    m.bCount[bi] += t.bCount[b];
                }
            }
            bi++;
        }
        m.uv.flip(); m.col.flip();
        DBTile.Sq sq = DBTile.Sq.compute(mx, mz, window(), r, radius);
        m.ox = mox; m.oz = moz;
        m.R = sq.R; m.c = sq.c;
        m.wx0 = (float) (sq.wx0 - mox); m.wx1 = (float) (sq.wx1 - mox); m.wz0 = (float) (sq.wz0 - moz); m.wz1 = (float) (sq.wz1 - moz);
        m.farLim = sq.farLim; m.dmax = sq.dmax; m.fogEnd = sq.fogEnd;
        return m;
    }

    private static boolean airLike(int m) { return m == 0 || (DBBlocks.mFlag[m] & DBBlocks.F_THIN) != 0; }
    private static boolean isLiq(int m) { return m != 0 && (DBBlocks.mFlag[m] & DBBlocks.F_LIQ) != 0; }
    /** Light passes through air, water, glass, fences ... but not through solid blocks or slabs (their stored light is 0). */
    private static boolean lightPass(int m) {
        final int f = DBBlocks.mFlag[m];
        if ((f & DBBlocks.F_SSOL) != 0) return false;                 // stairs, beds: the light inside them is not what the faces see
        return (f & (DBBlocks.F_LIQ | DBBlocks.F_THIN)) != 0 || DBTextures.cut(DBBlocks.mTop[m]);
    }

    private static int shade(int rgb, float f) { return scale(rgb, f); }
    static int stoneMat = -1;



    /** Builds tile meshes. One instance per mesher thread: all scratch state lives here, everything else is read only. */
    private final class Mesher {
    private double ox, oz;
    private final Batch[] batches = new Batch[4 * NB1];       // normal, additive (block light), translucent (water, ice in the high detail zone) and translucent additive (their block light) batches

    /** The additive colour of this dimension (the Nether has its own light table, see litgNether); every unqualified litg / lc in the mesher comes here. */
    private int litg(int rgb, float f, int b, int s) { return nether ? DBManager.litgNether(rgb, f, b, s) : DBManager.litg(rgb, f, b, s); }
    private int lc(int rgb, float f, int lv, int sk) { return sk < 0 ? DBManager.litc(rgb, f, lv) : litg(rgb, f, lv, sk); }
    private boolean seabed;                                // coarse cells: water columns also get a floor (seen through the game's own water)
    private int floorMat;

    /** Surface height of the floor under the water / ice of column col of chunk c (floorMat = its material), or -1 when the column does not end in liquid. */
    private float floorOf(DBChunk c, int col) {
        int end = DBChunk.H, r = c.rs[col + 1] - 1;
        boolean liqSeen = false;
        for (; r >= c.rs[col]; r--) {
            final int len = c.rl[r] & 255, start = end - len, m = c.rm[r];
            if (m == 0 || airLike(m)) { if (liqSeen) return -1; end = start; continue; }
            if (isLiq(m)) { liqSeen = true; end = start; continue; }
            if (!liqSeen) return -1;
            floorMat = m;
            return end;
        }
        return -1;
    }

    private boolean hdz;                                   // this chunk is in the high detail zone (1:1 cells, real shapes, alpha tiles)
    private boolean tW, tI;                                // this chunk: water / ice is drawn translucent (the setting is on and the chunk is in the high detail zone)
    private boolean xt;                                    // this chunk: the tiles are drawn exactly (Exact Textures is on and the chunk is in the high detail zone)
    private boolean rot;                                   // this chunk: Block Rotation is on: the blocks of its extras come with their own faces (where the cells are 1 block: the zone and the stretch beyond it)
    private boolean rotZ;                                  // ... and the chunk is in the high detail zone: also the shapes of it (levers, extended pistons) and the chests
    private boolean flowZ;                                 // this chunk: Flowing Liquids is on and the chunk is in the high detail zone: water and lava get the game's heights (from their stored levels)
    private short lava0;                                   // flowZ: the material of lava at level 0 (the lava of the runs becomes this)
    private final boolean[] lavaRamp = new boolean[4];     // flowZ: towards W, E, N, S there is a chunk outside the high detail zone, whose lava is a full block (the tops of the lava of this chunk rise to meet it)
    // paintings of the chunk being meshed (planPaintings): one piece per block of a painting, drawn as the wall block's own face
    private int pcn;                                       // number of pieces
    private int[] pcWall = new int[64], pcFront = new int[64], pcSide = new int[64], pcCls = new int[64];
    private float[] pcUv = new float[64 * 4];              // u0, v0, u1, v1 in sheet fractions
    private boolean[] pcDone = new boolean[64];
    private byte[] gpt = new byte[0];                      // per grid cell: bit per side with a painting piece on it
    private final java.util.HashMap<Integer, Integer> pcMap = new java.util.HashMap<Integer, Integer>();
    private boolean paintOnly;                             // a chunk the game draws itself: only its paintings are meshed (they show beyond the game's cut-off for paintings)

    private Batch batch(int i) {
        Batch b = batches[i];
        if (b == null) b = batches[i] = new Batch();
        return b;
    }

    /** The batch tier of a tile: in the high detail zone with Exact Textures on the full tier is the exact texture (the tile as it is in the game files, no mip-maps), else the tier itself. */
    private int tierOf(int type, int tier) {
        return xt && tier == 0 && DBTextures.exactType(type) ? DBTextures.EXACT : tier;
    }

    private Batch batchFor(int type, int tier) {
        return textured ? batch(type * DBTextures.BTIERS + tierOf(type, tier)) : batch(NB1 - 1);
    }

    private Batch glowFor(int type, int tier) {
        return textured ? batch(NB1 + type * DBTextures.BTIERS + tierOf(type, tier)) : batch(2 * NB1 - 1);
    }

    /** The translucent family: water and ice only (type WATER or ICE), drawn after the opaque batches with their measured opacity. */
    private Batch transFor(int type, int tier) {
        return batch(2 * NB1 + type * DBTextures.BTIERS + tier);
    }

    /** The block light of the translucent water / ice: added over it afterwards, weighted by the opacity of the surface it lights (the mod draws it with the blend factors SRC_ALPHA, ONE). */
    private Batch transGlowFor(int type, int tier) {
        return batch(3 * NB1 + type * DBTextures.BTIERS + tier);
    }


    boolean buildErrLogged;

    /** Hides the faces behind it: a full opaque block (a half block only counts on bigger cells, where it is full). */
    private boolean opq(int m) {
        if (m == 0) return false;
        final int f = DBBlocks.mFlag[m];
        if ((f & (DBBlocks.F_LIQ | DBBlocks.F_THIN)) != 0) return false;
        if (gs == 1 && (f & DBBlocks.F_HALF) != 0) return false;
        return !DBTextures.cut(DBBlocks.mTop[m]);
    }

    /** Meshes the 16 chunks of a tile (cell level per chunk in lev, -1 = skip). Returns null when nothing is drawn. */
    DBTile buildTile(int tx, int tz, byte[] lev, DBChunk[] refs, byte[] nbl) {
        ox = (double) (tx << DBTile.SHIFT);
        oz = (double) (tz << DBTile.SHIFT);
        for (int i = 0; i < batches.length; i++) if (batches[i] != null) batches[i].n = 0;
        final byte[] nl4 = new byte[4];
        for (int k = 0; k < 16; k++) {
            int level = lev[k];
            if (level < 0) continue;
            System.arraycopy(nbl, k * 4, nl4, 0, 4);
            emitChunk((tx << 2) + (k & 3), (tz << 2) + (k >> 2), level, refs, k * REFN, nl4);
            if (stop) return null;
        }
        int total = 0, nb = 0;
        for (int i = 0; i < batches.length; i++) if (batches[i] != null && batches[i].n > 0) { total += batches[i].n; nb++; }
        if (total == 0) return null;
        DBTile t = new DBTile();
        t.tx = tx; t.tz = tz; t.ox = ox; t.oz = oz;
        t.count = total; t.nb = nb;
        t.bufs = DBTile.acquire(total);
        t.src = t.bufs.src; t.pos = t.bufs.pos; t.uv = t.bufs.uv; t.col = t.bufs.col;
        t.bId = new int[nb]; t.bStart = new int[nb]; t.bCount = new int[nb]; t.bType = new int[nb]; t.bTier = new int[nb]; t.bGlow = new boolean[nb];
        int at = 0, bi = 0, nt = 0;
        boolean first = true;
        float x0 = 0, x1 = 0, y0 = 0, y1 = 0, z0 = 0, z1 = 0;
        for (int i = 0; i < batches.length; i++) {
            Batch b = batches[i];
            if (b == null || b.n == 0) continue;
            System.arraycopy(b.p, 0, t.src, at * 3, b.n * 3);
            for (int q = 0, e = b.n * 3; q < e; q += 3) {
                final float vx = b.p[q], vy = b.p[q + 1], vz = b.p[q + 2];
                if (first) { x0 = x1 = vx; y0 = y1 = vy; z0 = z1 = vz; first = false; continue; }
                if (vx < x0) x0 = vx; else if (vx > x1) x1 = vx;
                if (vy < y0) y0 = vy; else if (vy > y1) y1 = vy;
                if (vz < z0) z0 = vz; else if (vz > z1) z1 = vz;
            }
            t.uv.put(b.t, 0, b.n * 2);
            if (!DBTile.gpu) for (int q = 3, e = b.n * 4; q < e; q += 4) b.c[q] = (byte) 255;      // the fixed-function path would take the level for transparency
            t.col.put(b.c, 0, b.n * 4);
            t.bId[bi] = i; t.bStart[bi] = at; t.bCount[bi] = b.n;
            final boolean tg = i >= 3 * NB1, trn = i >= 2 * NB1, glow = tg || (!trn && i >= NB1);
            int li = i - (tg ? 3 : trn ? 2 : glow ? 1 : 0) * NB1;
            t.bGlow[bi] = glow;
            if (li == NB1 - 1) { t.bType[bi] = -1; t.bTier[bi] = 0; }
            else {
                t.bType[bi] = li / DBTextures.BTIERS; t.bTier[bi] = li % DBTextures.BTIERS;
                if (!glow && (t.bType[bi] == DBTextures.WATER || t.bType[bi] == DBTextures.ICE)) t.liquid = true;
                if (trn) {
                    if (t.bTrans == null) t.bTrans = new byte[nb];
                    t.bTrans[bi] = (byte) (t.bType[bi] == DBTextures.WATER ? 1 : 2);
                    nt++;
                }
            }
            at += b.n; bi++;
        }
        t.uv.flip(); t.col.flip();
        t.hasTrans = nt > 0;
        t.bx0 = x0 - 1f; t.bx1 = x1 + 1f; t.by0 = y0 - 1f; t.by1 = y1 + 1f; t.bz0 = z0 - 1f; t.bz1 = z1 + 1f;
        return t;
    }


    // ------------------------------------------------------------------ voxel grid of one chunk
    private int gs, gn, gny, gsx, gsz;                   // cell size, cells per side, layers, index strides (x, z)
    private short[] gm = new short[1], gtm = new short[1];
    private byte[] glt = new byte[1];                       // light of every cell: sky << 4 | block (unlit chunks: full sky light)
    private final int[] lS2 = new int[DBChunk.H + 1], lB2 = new int[DBChunk.H + 1];     // light maxima per layer (light exists above the terrain too)
    private byte[] gh = new byte[1], gvis = new byte[1];
    private int[] gtop = new int[1], gstack = new int[1];
    private final int[] edgeMin = new int[4 * 16];
    private static final int HK = 6;
    private short[] hM = new short[1], tM = new short[1];
    private int[] hC = new int[1], tC = new int[1], hN = new int[1], tN = new int[1], hSol = new int[1], hLh = new int[1], hSeen = new int[1];
    private int seenStamp;


    private void hAdd(int L, int m, int ov) {
        final int b = L * HK;
        for (int j = 0; j < hN[L]; j++) if (hM[b + j] == m) { hC[b + j] += ov; return; }
        if (hN[L] < HK) { hM[b + hN[L]] = (short) m; hC[b + hN[L]] = ov; hN[L]++; }
    }

    private void tAdd(int L, int m) {
        final int b = L * HK;
        for (int j = 0; j < tN[L]; j++) if (tM[b + j] == m) { tC[b + j]++; return; }
        if (tN[L] < HK) { tM[b + tN[L]] = (short) m; tC[b + tN[L]] = 1; tN[L]++; }
    }

    /** Fills one grid column (the cell column whose blocks start at lx0,lz0 of chunk c); base = index of its gy=-1 cell. */
    private void fillColumn(DBChunk c, int lx0, int lz0, int base) {
        fillLight(c, lx0, lz0, base, 0);
        if (c.up != null) fillLight(c.up, lx0, lz0, base, DBChunk.H);                 // HeightsBeta: the blocks at y 128..255 are cells 128 / s .. of the same columns
        if (nether) for (int k = 0, e = gny + 2; k < e; k++) glt[base + k] = (byte) (glt[base + k] | 0xF0);   // no sky in the Nether: the sky part of the light is a constant (the brightness is the shader's ambient level)
        fillMaterials(c, lx0, lz0, base, 0);
        if (c.up != null) fillMaterials(c.up, lx0, lz0, base, DBChunk.H);
        if (!c.lit && !nether) underwaterDark(base);
    }

    /**
     * Terrain the game has not lit yet (generated) has full sky light everywhere. Under water that is wrong: every water block removes 3 levels of
     * sky light, so the floor under d blocks of water is lit with level 15 - 3d (dark from 5 blocks down) unless a block light reaches it.
     */
    private void underwaterDark(int base) {
        int depth = 0;
        for (int L = gny - 1; L >= 0; L--) {
            final int idx = base + 1 + L;
            if (liq(gm[idx])) {
                depth += gs;
                final int sky = depth >= 5 ? 0 : 15 - 3 * depth;
                glt[idx] = (byte) ((sky << 4) | (glt[idx] & 15));
            } else if (depth > 0) break;            // the floor: what is below keeps its value
        }
    }

    private void fillLight(DBChunk c, int lx0, int lz0, int base, int yo) {
        if (!c.lit) return;
        final int s = gs, ny = gny, off = yo / s;
        if (s == 1) {
            final int col = lx0 * 16 + lz0;
            int y = 0;
            for (int r = c.ls[col]; r < c.ls[col + 1]; r++) {
                final int len = c.ll[r] & 255;
                final byte v = c.lv[r];
                final int e = Math.min(y + len, ny + 1 - yo);                     // the column of the grid is only as tall as the terrain: the light above it is the sky (the fill value); never write past the column (it was the end of the array for the last column)
                for (int k = y; k < e; k++) glt[base + 1 + yo + k] = v;
                y += len;
            }
            return;
        }
        final int[] a = lS2, b = lB2;
        for (int L = 0; L <= (DBChunk.H - 1) / s; L++) { a[L] = 0; b[L] = 0; }
        for (int ax = lx0; ax < lx0 + s; ax++) {
            for (int az = lz0; az < lz0 + s; az++) {
                final int col = ax * 16 + az;
                int y = 0;
                for (int r = c.ls[col]; r < c.ls[col + 1]; r++) {
                    final int len = c.ll[r] & 255, v = c.lv[r] & 255;
                    final int sk = v >> 4, bk = v & 15;
                    for (int L = y / s; L <= (y + len - 1) / s; L++) { if (sk > a[L]) a[L] = sk; if (bk > b[L]) b[L] = bk; }
                    y += len;
                }
            }
        }
        for (int L = 0; L + off < ny && L * s < DBChunk.H; L++) glt[base + 1 + off + L] = (byte) ((a[L] << 4) | b[L]);
    }

    /** yo: the first block of the layer (0, or 128 for the upper layer of HeightsBeta); a layer's cells start at yo / s (the cell size divides 128). */
    private void fillMaterials(DBChunk c, int lx0, int lz0, int base, int yo) {
        final int s = gs, ny = gny, off = yo / s;
        if (s == 1) {
            final int col = lx0 * 16 + lz0;
            int y = 0;
            for (int r = c.rs[col]; r < c.rs[col + 1]; r++) {
                final int len = c.rl[r] & 255;
                short m = c.rm[r];
                if (m != 0) {
                    if (flowZ && DBBlocks.liquidKind(m) == 2) m = lava0;                      // Flowing Liquids: every lava block of the zone has its level (0 unless its chunk says otherwise: applyExtras)
                    for (int k = 0; k < len; k++) gm[base + 1 + yo + y + k] = m;
                }
                y += len;
            }
            return;
        }
        for (int L = 0; L < ny; L++) { hN[L] = 0; tN[L] = 0; hSol[L] = 0; hLh[L] = 0; }
        final int s3 = s * s * s;
        for (int ax = lx0; ax < lx0 + s; ax++) {
            for (int az = lz0; az < lz0 + s; az++) {
                final int col = ax * 16 + az;
                seenStamp++;
                int end = DBChunk.H;
                for (int r = c.rs[col + 1] - 1; r >= c.rs[col]; r--) {
                    final int len = c.rl[r] & 255, start = end - len;
                    final int m = c.rm[r];
                    end = start;
                    if (airLike(m)) continue;
                    final boolean lq = isLiq(m);
                    final int l1 = (start + len - 1) / s;
                    for (int L = start / s; L <= l1; L++) {
                        final int lo = Math.max(start, L * s), hi = Math.min(start + len, (L + 1) * s);
                        hAdd(L, m, hi - lo);
                        hSol[L] += hi - lo;
                        if (hSeen[L] != seenStamp) { hSeen[L] = seenStamp; tAdd(L, m); }
                        if (lq && hi - L * s > hLh[L]) hLh[L] = hi - L * s;
                    }
                }
            }
        }
        for (int L = 0, lim = Math.min(ny - off, (DBChunk.H + s - 1) / s); L < lim; L++) {
            if (hN[L] == 0 || hSol[L] * 2 < s3) continue;           // mostly air: empty
            int best = 0, bc = -1;
            for (int j = 0; j < hN[L]; j++) if (hC[L * HK + j] > bc) { bc = hC[L * HK + j]; best = hM[L * HK + j]; }
            int tb = best, tcn = -1;
            for (int j = 0; j < tN[L]; j++) if (tC[L * HK + j] > tcn) { tcn = tC[L * HK + j]; tb = tM[L * HK + j]; }
            gm[base + 1 + off + L] = (short) best;
            gtm[base + 1 + off + L] = (short) tb;
            if (isLiq(best)) gh[base + 1 + off + L] = (byte) Math.max(1, hLh[L]);
        }
    }

    /**
     * Builds the grid of cells (1:1 blocks, or the majority block of each s*s*s cell, air included) of one chunk and
     * a one cell border of its neighbours, then emits the visible faces. rf = self, W, E, N, S; nl = their levels.
     */
    private void emitChunk(int cx, int cz, int level, DBChunk[] rf, int base0, byte[] nlv) {
        hdz = level >= 16 && textured && hdOn();                // the high detail zone: real shapes
        final boolean zone = level >= 16 && level != PAINT_ONLY && textured;      // the high detail radius: translucent water / ice (also with High Detail off)
        tW = zone && transW; tI = zone && transI; xt = zone && exactT; rotZ = zone && rotT;
        flowZ = zone && flowT;
        lava0 = flowZ ? (short) DBBlocks.flowMatC(true, 0) : 0;
        if (lava0 == 0) flowZ = false;
        for (int q = 0; q < 4; q++) lavaRamp[q] = flowZ && nlv[q] >= 0 && nlv[q] < 16;       // (16 = in the zone too, -1 = nothing drawn there: the game's own lava or none)
        rot = rotT && textured && level != PAINT_ONLY;
        paintOnly = level == PAINT_ONLY;
        level &= 15;
        for (int q = 0; q < 4; q++) if (nlv[q] > 0) nlv[q] &= 15;    // (-1 = nothing drawn there)
        final DBChunk self = rf[base0];
        final int s = 1 << level, n = 16 / s;
        int topY = 0;
        for (int q = 0; q < REFN; q++) {
            final DBChunk c = rf[base0 + q];
            if (c == null) continue;
            for (int i = 0; i < 256; i++) if (c.topAt(i) > topY) topY = c.topAt(i);          // (the upper layer, HeightsBeta, counts: y up to 255)
        }
        final int ny = (topY + s) / s + 1;
        gs = s; gn = n; gny = ny;
        final int gdy = ny + 2;
        gsx = gdy; gsz = (n + 2) * gdy;
        final int N = (n + 2) * (n + 2) * gdy;
        if (gm.length < N) { gm = new short[N]; glt = new byte[N]; gtm = new short[N]; gh = new byte[N]; gvis = new byte[N]; gstack = new int[N]; }
        else { Arrays.fill(gm, 0, N, (short) 0); Arrays.fill(gtm, 0, N, (short) 0); Arrays.fill(gh, 0, N, (byte) 0); Arrays.fill(gvis, 0, N, (byte) 0); }
        Arrays.fill(glt, 0, N, (byte) 0xF0);
        if (gtop.length < (n + 2) * (n + 2)) gtop = new int[(n + 2) * (n + 2)];
        if (hM.length < ny * HK) {
            hM = new short[ny * HK]; tM = new short[ny * HK]; hC = new int[ny * HK]; tC = new int[ny * HK];
            hN = new int[ny]; tN = new int[ny]; hSol = new int[ny]; hLh = new int[ny]; hSeen = new int[ny];
        }
        if (stoneMat < 0) stoneMat = DBBlocks.mat(DBTextures.STONE, DBTextures.STONE, DBTextures.STONE, 0);

        // ---- fill: the chunk itself and the 4 neighbouring cell columns
        final boolean[] ok = new boolean[(n + 2) * (n + 2)];
        for (int gz = -1; gz <= n; gz++) {
            for (int gx = -1; gx <= n; gx++) {
                final boolean ix = gx >= 0 && gx < n, iz = gz >= 0 && gz < n;
                DBChunk src = null;
                int lx0 = 0, lz0 = 0;
                if (ix && iz) { src = self; lx0 = gx * s; lz0 = gz * s; }
                else if (gx < 0 && iz) { src = rf[base0 + 1]; lx0 = 16 - s; lz0 = gz * s; }
                else if (gx >= n && iz) { src = rf[base0 + 2]; lx0 = 0; lz0 = gz * s; }
                else if (gz < 0 && ix) { src = rf[base0 + 3]; lx0 = gx * s; lz0 = 16 - s; }
                else if (gz >= n && ix) { src = rf[base0 + 4]; lx0 = gx * s; lz0 = 0; }
                else if (flowZ) {                                                                 // the corner cells: the chunk on the diagonal (the corners of the liquid surfaces there are made of the four blocks around them)
                    if (gx < 0 && gz < 0) { src = rf[base0 + 5]; lx0 = 16 - s; lz0 = 16 - s; }
                    else if (gx >= n && gz < 0) { src = rf[base0 + 6]; lx0 = 0; lz0 = 16 - s; }
                    else if (gx < 0 && gz >= n) { src = rf[base0 + 7]; lx0 = 16 - s; lz0 = 0; }
                    else { src = rf[base0 + 8]; lx0 = 0; lz0 = 0; }
                }
                if (src == null) continue;
                fillColumn(src, lx0, lz0, ((gz + 1) * (n + 2) + gx + 1) * gdy);
                ok[(gz + 1) * (n + 2) + gx + 1] = true;
            }
        }
        for (int gz = -1; gz <= n; gz++) {                 // corners and missing neighbours: repeat the nearest cell column
            for (int gx = -1; gx <= n; gx++) {
                if (ok[(gz + 1) * (n + 2) + gx + 1]) continue;
                final int ax = Math.max(0, Math.min(n - 1, gx)), az = Math.max(0, Math.min(n - 1, gz));
                final int from = ((az + 1) * (n + 2) + ax + 1) * gdy, to = ((gz + 1) * (n + 2) + gx + 1) * gdy;
                System.arraycopy(gm, from, gm, to, gdy); System.arraycopy(glt, from, glt, to, gdy); System.arraycopy(gtm, from, gtm, to, gdy); System.arraycopy(gh, from, gh, to, gdy);
            }
        }
        if (hdz || rot || flowZ) applyExtras(rf, base0, n, ny, gdy);

        // highest cell of every column; the layer below the world is solid
        for (int gz = -1; gz <= n; gz++) {
            for (int gx = -1; gx <= n; gx++) {
                final int b = ((gz + 1) * (n + 2) + gx + 1) * gdy;
                int t = -1;
                for (int gy = ny - 1; gy >= 0; gy--) if (gm[b + 1 + gy] != 0) { t = gy; break; }
                gtop[(gz + 1) * (n + 2) + gx + 1] = t;
                gm[b] = (short) stoneMat; gtm[b] = (short) stoneMat;
            }
        }
        if (mod_DistantBeta.caveCulling) flood(n, ny, gdy);
        else Arrays.fill(gvis, 0, N, (byte) 1);

        pcn = 0;
        if (hdz && (!paintOnly || mod_DistantBeta.alwaysRenderPaintings)) planPaintings(rf, base0, n, ny, gdy);
        if (paintOnly) {
            if (!hdz) return;
            emitPaintPieces(cx << 4, cz << 4, true);
            if (mod_DistantBeta.alwaysRenderSigns) emitSigns(self, cx << 4, cz << 4, n, gdy, ny, s <= fullCell ? 0 : (s <= halfCell ? 1 : 2));
            return;
        }

        // ---- skirts towards finer neighbours (their blocks are real, ours are averaged: no cracks)
        final boolean skW = rf[base0 + 1] != null && nlv[0] >= 0 && nlv[0] < level;
        final boolean skE = rf[base0 + 2] != null && nlv[1] >= 0 && nlv[1] < level;
        final boolean skN = rf[base0 + 3] != null && nlv[2] >= 0 && nlv[2] < level;
        final boolean skS = rf[base0 + 4] != null && nlv[3] >= 0 && nlv[3] < level;
        for (int k = 0; k < n; k++) {
            int mw = 255, me = 255, mn = 255, ms = 255;
            for (int q = 0; q < s; q++) {
                final int o = k * s + q;
                if (skW) mw = Math.min(mw, rf[base0 + 1].topAt(15 * 16 + o));
                if (skE) me = Math.min(me, rf[base0 + 2].topAt(o));
                if (skN) mn = Math.min(mn, rf[base0 + 3].topAt(o * 16 + 15));
                if (skS) ms = Math.min(ms, rf[base0 + 4].topAt(o * 16));
            }
            edgeMin[k] = mw; edgeMin[16 + k] = me; edgeMin[32 + k] = mn; edgeMin[48 + k] = ms;
        }

        final int tier = s <= fullCell ? 0 : (s <= halfCell ? 1 : 2);
        seabed = s > 1 && mod_DistantBeta.seabedRadius > 0 && beyond(cx, cz, window()) <= mod_DistantBeta.seabedRadius;
        final int bx = cx << 4, bz = cz << 4;
        for (int gz = 0; gz < n; gz++) {
            for (int gx = 0; gx < n; gx++) {
                final int cb = ((gz + 1) * (n + 2) + gx + 1) * gdy;
                final int colTop = gtop[(gz + 1) * (n + 2) + gx + 1];
                for (int gy = 0; gy <= colTop; gy++) {
                    final int i = cb + 1 + gy;
                    if (gm[i] == 0) continue;
                    emitCell(self, bx, bz, gx, gy, gz, i, tier, gy == colTop,
                        gx == 0 && skW ? edgeMin[gz] : 1000, gx == n - 1 && skE ? edgeMin[16 + gz] : 1000,
                        gz == 0 && skN ? edgeMin[32 + gx] : 1000, gz == n - 1 && skS ? edgeMin[48 + gx] : 1000);
                }
            }
        }
        if (pcn > 0) emitPaintPieces(bx, bz, false);                       // pieces the wall's own face could not carry (stairs, slabs ...): a quad just off the wall
    }

    private int[] chestAt = new int[16];

    /**
     * The blocks with a real shape (plants, stairs, torches, rails ...: High Detail) and the blocks of Block Rotation (furnaces, pistons, levers ...) of this chunk and its
     * neighbours take the place of their cubes / air in the grid. The chests look at what stands around them (like the game's BlockChest): they are done last.
     */
    private void applyExtras(DBChunk[] rf, int base0, int n, int ny, int gdy) {
        if (gs > 1) return;                                            // (cells of 2 blocks and more are made of the majority block: no faces of single blocks there)
        final int[] ox = {0, -16, 16, 0, 0}, oz = {0, 0, 0, -16, 16};
        int chests = 0;
        for (int q = 0; q < 10; q++) {
            final DBChunk own = rf[base0 + (q >> 1)];
            final DBChunk c = (q & 1) == 0 ? own : own == null ? null : own.up;              // the chunk, then its upper layer (HeightsBeta: its shapes are at y 128 and up)
            if (c == null || c.ex.length == 0) continue;
            final int yo = (q & 1) == 0 ? 0 : DBChunk.H, qq = q >> 1;
            for (int v : c.ex) {
                final int gx = (v & 15) + ox[qq], gz = ((v >> 4) & 15) + oz[qq], y = ((v >> 8) & 127) + yo, md = (v >> 15) & 15, id = (v >> 19) & 255;
                if (gx < -1 || gx > n || gz < -1 || gz > n || y >= ny) continue;
                final int at = ((gz + 1) * (n + 2) + gx + 1) * gdy + 1 + y;
                if ((v & (1 << 27)) != 0) {                         // a block under a rail: its own look instead of the rail baked onto it
                    if (!hdz) continue;
                    final int bm = DBBlocks.materialC(id, md);
                    if (bm != 0 && gm[at] != 0 && !isLiq(gm[at])) gm[at] = (short) bm;
                    continue;
                }
                if (id >= 8 && id <= 11) {                          // flowing water / lava: its level (a source has no entry: it is what the plain material means)
                    if (flowZ) setFlow(at, id >= 10, md);
                    continue;
                }
                int sm = 0;
                if (rot && DBBlocks.rotId(id, md)) {
                    if (id == 54) {
                        if (chests == chestAt.length) chestAt = Arrays.copyOf(chestAt, chests * 2);
                        chestAt[chests++] = at;
                        continue;
                    }
                    sm = DBBlocks.rotMatC(id, md);
                    if (sm != 0 && (DBBlocks.mFlag[sm] & DBBlocks.F_SHAPE) != 0 && !rotZ) sm = 0;       // levers and extended pistons only in the high detail zone
                } else if (hdz) sm = DBBlocks.shapeMatC(id, md);
                if (sm == 0) continue;
                if ((DBBlocks.mFlag[sm] & DBBlocks.F_REPL) == 0 && gm[at] != 0) continue;
                gm[at] = (short) sm;
            }
        }
        if (flowZ) {                                                       // the chunks on the diagonals only have to say what the corner cells of the grid hold
            final int[] dx = {-16, 16, -16, 16}, dz = {-16, -16, 16, 16};
            for (int q = 0; q < 8; q++) {
                final DBChunk own = rf[base0 + 5 + (q >> 1)];
                final DBChunk c = (q & 1) == 0 ? own : own == null ? null : own.up;
                if (c == null || c.ex.length == 0) continue;
                final int yo = (q & 1) == 0 ? 0 : DBChunk.H, qq = q >> 1;
                for (int v : c.ex) {
                    final int id = (v >> 19) & 255;
                    if (id < 8 || id > 11 || (v & (1 << 27)) != 0) continue;
                    final int gx = (v & 15) + dx[qq], gz = ((v >> 4) & 15) + dz[qq], y = ((v >> 8) & 127) + yo;
                    if (gx < -1 || gx > n || gz < -1 || gz > n || y >= ny) continue;
                    setFlow(((gz + 1) * (n + 2) + gx + 1) * gdy + 1 + y, id >= 10, (v >> 15) & 15);
                }
            }
        }
        if (chests > 0) chestFaces(chests);
    }

    /** The cell at (grid index) holds water / lava (as the chunk's extras say it does): it gets the level. */
    private void setFlow(int at, boolean lava, int level) {
        final int k = DBBlocks.liquidKind(gm[at]);
        if (k != (lava ? 2 : 1)) return;
        final int fm = DBBlocks.flowMatC(lava, level);
        if (fm != 0) gm[at] = (short) fm;
    }

    /**
     * The faces of the chests (BlockChest.getBlockTexture of the game): top and bottom tile 25; a chest with no chest next to it has its front (tile 27) away from the wall, the other
     * sides tile 26 (the front is +z unless a solid block stands at -z / +z / -x / +x; x beats z); two chests in a row form a double chest: the two ends tile 26, the long sides
     * 41 / 42 (front, left / right half as seen from outside) or 57 / 58 (back), the front on the side that is not against a wall.
     */
    private void chestFaces(int chests) {
        final int plain = DBBlocks.plainChest();
        final short[] made = new short[chests];
        for (int k = 0; k < chests; k++) {
            final int i = chestAt[k];
            if (gm[i] != plain || edgeCell(i)) continue;              // (a chest in the ring around the grid is never drawn from here: it stays what the neighbouring chunk's grid makes of it)
            final int iN = i - gsz, iS = i + gsz, iW = i - gsx, iE = i + gsx;
            final boolean cN = gm[iN] == plain, cS = gm[iS] == plain, cW = gm[iW] == plain, cE = gm[iE] == plain;
            final boolean oN = opq(gm[iN]), oS = opq(gm[iS]), oW = opq(gm[iW]), oE = opq(gm[iE]);
            int nz = 26, pz = 26, nx = 26, px = 26;
            if (cN || cS) {                                          // a double chest along z: its long sides are the -x and +x faces
                final int pi = cN ? iN : iS;
                final boolean o11 = opqAt(pi - gsx), o12 = opqAt(pi + gsx);
                int front = 5;
                if ((oW || o11) && !oE && !o12) front = 5;
                if ((oE || o12) && !oW && !o11) front = 4;
                final int half = cN ? -1 : 0;
                nx = (front == 4 ? 42 : 58) + (-1 - half);
                px = (front == 5 ? 42 : 58) + half;
            } else if (cW || cE) {                                   // along x: the long sides are the -z and +z faces
                final int pi = cW ? iW : iE;
                final boolean o11 = opqAt(pi - gsz), o12 = opqAt(pi + gsz);
                int front = 3;
                if ((oN || o11) && !oS && !o12) front = 3;
                if ((oS || o12) && !oN && !o11) front = 2;
                final int half = cW ? -1 : 0;
                nz = (front == 2 ? 42 : 58) + half;
                pz = (front == 3 ? 42 : 58) + (-1 - half);
            } else {
                int front = 3;
                if (oN && !oS) front = 3;
                if (oS && !oN) front = 2;
                if (oW && !oE) front = 5;
                if (oE && !oW) front = 4;
                nz = front == 2 ? 27 : 26; pz = front == 3 ? 27 : 26; nx = front == 4 ? 27 : 26; px = front == 5 ? 27 : 26;
            }
            made[k] = (short) DBBlocks.omat(DBBlocks.six(25, 25, nz, pz, nx, px), 0);
        }
        for (int k = 0; k < chests; k++) if (made[k] != 0) gm[chestAt[k]] = made[k];
    }

    /** Is the cell with index idx opaque (a cell outside the grid, next to a chest of the ring, counts as open)? */
    private boolean lavaAt(int idx) { return DBBlocks.liquidKind(gm[idx]) == 2; }
    private boolean opqAt(int idx) { return idx >= 0 && idx < gsz * (gn + 2) && opq(gm[idx]); }

    /** Marks the cells that are reachable from the open sky through non-opaque cells; enclosed caves stay unmarked. */
    private void flood(int n, int ny, int gdy) {
        int sp = 0;
        final int w = n + 2;
        for (int gz = -1; gz <= n; gz++) {
            for (int gx = -1; gx <= n; gx++) {
                final int ci = (gz + 1) * w + gx + 1;
                final int b = ci * gdy;
                final int t = gtop[ci];
                int mt = t;
                if (gx > -1) mt = Math.max(mt, gtop[ci - 1]);
                if (gx < n) mt = Math.max(mt, gtop[ci + 1]);
                if (gz > -1) mt = Math.max(mt, gtop[ci - w]);
                if (gz < n) mt = Math.max(mt, gtop[ci + w]);
                for (int gy = t + 1; gy <= ny; gy++) {
                    gvis[b + 1 + gy] = 1;
                    if (gy <= mt + 1) gstack[sp++] = (gx + 1) | ((gz + 1) << 8) | ((gy + 1) << 16);
                }
                if (gx == -1 || gx == n || gz == -1 || gz == n) {      // the neighbouring chunk's air may be open (cliff, ravine, cave mouth)
                    for (int gy = 0; gy <= t; gy++) {
                        final int bi = b + 1 + gy;
                        if (gvis[bi] == 0 && !opq(gm[bi])) { gvis[bi] = 1; gstack[sp++] = (gx + 1) | ((gz + 1) << 8) | ((gy + 1) << 16); }
                    }
                }
            }
        }
        while (sp > 0) {
            final int v = gstack[--sp];
            final int x = v & 255, z = (v >> 8) & 255, y = v >> 16;
            final int i = (z * w + x) * gdy + y;
            for (int d = 0; d < 6; d++) {
                int nx = x, nz = z, ny2 = y, ni;
                switch (d) {
                    case 0: nx--; ni = i - gsx; break;
                    case 1: nx++; ni = i + gsx; break;
                    case 2: nz--; ni = i - gsz; break;
                    case 3: nz++; ni = i + gsz; break;
                    case 4: ny2--; ni = i - 1; break;
                    default: ny2++; ni = i + 1; break;
                }
                if (nx < 0 || nx >= w || nz < 0 || nz >= w || ny2 < 1 || ny2 > ny + 1) continue;
                if (gvis[ni] != 0 || opq(gm[ni])) continue;
                gvis[ni] = 1;
                gstack[sp++] = nx | (nz << 8) | (ny2 << 16);
            }
        }
    }

    /** Is the face of cell material m towards the neighbouring cell nm (index ni) visible? */
    private boolean show(int m, int nm, int ni) {
        if (nm == 0) return gvis[ni] != 0;
        final int nf = DBBlocks.mFlag[nm];
        if ((nf & (DBBlocks.F_FLOW | DBBlocks.F_LIQ)) == DBBlocks.F_FLOW) return DBBlocks.liquidKind(m) != 2;   // Flowing Liquids: lava (it does not hide what stands against it: the game draws their faces, and none between two lava blocks)
        if (opq(nm)) return false;
        if ((nf & DBBlocks.F_THIN) != 0) return gvis[ni] != 0;
        if (isLiq(m)) return !isLiq(nm);
        return nm != m;
    }

    /** Is the material solid in the game's sense (Material.isSolid: air, plants, fire, levers, redstone and the liquids are not; water is not, ice is)? */
    private boolean solidCell(int m) {
        if (m == 0) return false;
        final int f = DBBlocks.mFlag[m];
        if ((f & DBBlocks.F_LIQ) != 0) return (f & DBBlocks.F_ICE) != 0;
        if ((f & DBBlocks.F_FLOW) != 0 || (f & DBBlocks.F_FIRE) != 0) return false;
        if ((f & DBBlocks.F_SHAPE) != 0) {
            switch (DBBlocks.shId(f)) {
                case 26: case 29: case 33: case 34: case 53: case 63: case 67: case 68: return true;      // bed, pistons, stairs, signs
                default: return false;
            }
        }
        return true;
    }

    /**
     * The height of the liquid surface (the game's RenderBlocks.getFluidHeight) at one corner of the liquid block with grid index i: ax / az = 0 for the corner at the smaller x / z, 1 for the larger.
     * The four blocks around the corner decide: liquid of the same kind above any of them = 1; each of them that is liquid of the kind weighs with its level (a source or a falling block ten times more),
     * each that is not solid (air, plants ...) with a height of 0 and each solid one not at all.
     */
    private float cornerH(int i, int ax, int az, int kind) {
        float f = 0f;
        int l = 0;
        for (int q = 0; q < 4; q++) {
            final int ci = i + (ax - 1 + (q & 1)) * gsx + (az - 1 + (q >> 1)) * gsz;
            if (DBBlocks.liquidKind(gm[ci + 1]) == kind) return 1f;
            final int cm = gm[ci];
            if (DBBlocks.liquidKind(cm) != kind) {
                if (!solidCell(cm)) { f += 1f; l++; }
            } else {
                final int lv = DBBlocks.liquidLevel(cm);
                final float p = ((lv >= 8 ? 0 : lv) + 1) / 9f;
                if (lv >= 8 || lv == 0) { f += p * 10f; l += 10; }
                f += p; l++;
            }
        }
        return 1f - f / l;
    }

    /** Light (sky << 4 | block) a face sees: that of the open cell in front of it (the cell above for a face against a solid one). */
    private int lightAt(int ni, int i) {
        final int nm = gm[ni];
        if (nm == 0 || lightPass(nm)) return glt[ni] & 255;
        // a slab (like the game does) shows the brightest light around itself; a solid block: the light around this cell
        return openLight(opq(nm) || edgeCell(ni) ? i : ni) & 255;
    }


    /** Is cell index ni in the outer ring of the grid (its own neighbours are not stored)? */
    private boolean edgeCell(int ni) {
        final int gdy = gny + 2, y = ni % gdy, c = ni / gdy, w = gn + 2, cx = c % w, cz = c / w;
        return y == 0 || y == gdy - 1 || cx == 0 || cx == w - 1 || cz == 0 || cz == w - 1;
    }

    /** Brightest light of the see-through cells around cell i. */
    private int openLight(int i) {
        int sk = 0, bk = 0;
        for (int d = 0; d < 6; d++) {
            final int ni = d == 0 ? i - gsx : d == 1 ? i + gsx : d == 2 ? i - gsz : d == 3 ? i + gsz : d == 4 ? i - 1 : i + 1;
            final int nm = gm[ni];
            if (nm != 0 && !lightPass(nm)) continue;
            final int v = glt[ni] & 255;
            if ((v >> 4) > sk) sk = v >> 4;
            if ((v & 15) > bk) bk = v & 15;
        }
        return (sk << 4) | bk;
    }

    /** A trapdoor at 1:1: a 3/16 thick board, flat on the floor of its block when closed, upright against one side when open. */
    private void emitTrap(int bx, int bz, int gx, int gy, int gz, int i, int m, int tier) {
        if (gvis[i] == 0) return;
        final int md = (DBBlocks.mFlag[m] >> 9) & 7, d = md & 3;
        final float f = 0.1875f;
        float x1 = bx + gx, x2 = x1 + 1, z1 = bz + gz, z2 = z1 + 1, y1 = gy, y2 = gy + 1;
        int big;                                              // axis of the two big faces: 0 = x, 1 = z, 2 = y
        if ((md & 4) == 0) { y2 = y1 + f; big = 2; }
        else if (d == 0) { z1 = z2 - f; big = 1; }
        else if (d == 1) { z2 = z1 + f; big = 1; }
        else if (d == 2) { x1 = x2 - f; big = 0; }
        else { x2 = x1 + f; big = 0; }
        final int ln = openLight(i), skL = ln >> 4, bkL = ln & 15;
        final int faceTy = hdz ? DBTextures.real(DBBlocks.mSide[m]) : DBBlocks.mSide[m], edgeTy = DBBlocks.mTop[m];
        final float lx = x2 - x1, lz = z2 - z1;
        for (int pass = 0; pass < 2; pass++) {
        if (pass == 1 && (!mod_DistantBeta.blockLight || bkL <= 0)) break;
        final int lv = pass == 0 ? skL : bkL;
        for (int k = 0; k < 6; k++) {
            final boolean isBig = (big == 0 && k < 2) || (big == 1 && (k == 2 || k == 3)) || (big == 2 && k >= 4);
            final int ty = isBig ? faceTy : edgeTy;
            final Batch b = pass == 0 ? batchFor(ty, tier) : glowFor(ty, tier);
            final float shade = k == 5 ? 1.0f : k == 4 ? 0.5f : k < 2 ? 0.6f : 0.8f;
            final int col = lc(tintFor(ty, 0, 0, 0, tier), shade, lv, pass == 0 ? -1 : skL);
            switch (k) {
                case 0: case 1: { final float xs = k == 0 ? x1 : x2;
                    vtx(b, xs, y2, z1, 0, -y2, col); vtx(b, xs, y2, z2, lz, -y2, col); vtx(b, xs, y1, z2, lz, -y1, col); vtx(b, xs, y1, z1, 0, -y1, col); break; }
                case 2: case 3: { final float zs = k == 2 ? z1 : z2;
                    vtx(b, x1, y2, zs, 0, -y2, col); vtx(b, x2, y2, zs, lx, -y2, col); vtx(b, x2, y1, zs, lx, -y1, col); vtx(b, x1, y1, zs, 0, -y1, col); break; }
                default: { final float yy = k == 4 ? y1 : y2;
                    vtx(b, x1, yy, z1, 0, 0, col); vtx(b, x1, yy, z2, 0, lz, col); vtx(b, x2, yy, z2, lx, lz, col); vtx(b, x2, yy, z1, lx, 0, col); break; }
            }
        }
        }
    }

    /** A door at 1:1: a 3/16 thick board on one side of its block, textured with the door tile on both large faces. */
    private void emitDoor(int bx, int bz, int gx, int gy, int gz, int i, int m, int tier) {
        if (gvis[i] == 0) return;
        final int state = (DBBlocks.mFlag[m] >> 6) & 3;
        final float f = 0.1875f;
        float x1 = bx + gx, x2 = x1 + 1, z1 = bz + gz, z2 = z1 + 1;
        final float y1 = gy, y2 = gy + 1;
        switch (state) {
            case 0: z2 = z1 + f; break;
            case 1: x1 = x2 - f; break;
            case 2: z1 = z2 - f; break;
            default: x2 = x1 + f; break;
        }
        final boolean thinX = state == 1 || state == 3;
        final int ln = openLight(i), skL = ln >> 4, bkL = ln & 15;
        final int faceTy = hdz ? DBTextures.real(DBBlocks.mSide[m]) : DBBlocks.mSide[m], edgeTy = DBBlocks.mTop[m];
        final float fu = 0f, fv = 1f;
        for (int pass = 0; pass < 2; pass++) {
        if (pass == 1 && (!mod_DistantBeta.blockLight || bkL <= 0)) break;
        final int lv = pass == 0 ? skL : bkL;
        for (int d = 0; d < 6; d++) {
            final boolean big = thinX ? d < 2 : (d == 2 || d == 3);
            final int ty = big ? faceTy : edgeTy;
            final Batch b = pass == 0 ? batchFor(ty, tier) : glowFor(ty, tier);
            final float shade = d == 5 ? 1.0f : d == 4 ? 0.5f : d < 2 ? 0.6f : 0.8f;
            final int col = lc(tintFor(ty, 0, 0, 0, tier), shade, lv, pass == 0 ? -1 : skL);
            switch (d) {
                case 0: case 1: { final float xs = d == 0 ? x1 : x2;
                    vtx(b, xs, y2, z1, fu, -y2, col); vtx(b, xs, y2, z2, big ? fv : f, -y2, col);
                    vtx(b, xs, y1, z2, big ? fv : f, -y1, col); vtx(b, xs, y1, z1, fu, -y1, col); break; }
                case 2: case 3: { final float zs = d == 2 ? z1 : z2;
                    vtx(b, x1, y2, zs, fu, -y2, col); vtx(b, x2, y2, zs, big ? fv : f, -y2, col);
                    vtx(b, x2, y1, zs, big ? fv : f, -y1, col); vtx(b, x1, y1, zs, fu, -y1, col); break; }
                default: { final float yy = d == 4 ? y1 : y2;
                    vtx(b, x1, yy, z1, 0, 0, col); vtx(b, x1, yy, z2, 0, f, col);
                    vtx(b, x2, yy, z2, f, f, col); vtx(b, x2, yy, z1, f, 0, col); break; }
            }
        }
        }
    }

    /** Does a fence connect to this cell: another fence (or, with fenceConnections, a solid block). */
    private boolean fenceTo(int ni) {
        final int nm = gm[ni];
        return nm != 0 && ((DBBlocks.mFlag[nm] & DBBlocks.F_FENCE) != 0 || (mod_DistantBeta.fenceConnections && opq(nm) && (DBBlocks.mFlag[nm] & DBBlocks.F_LIQ) == 0));
    }

    private void emitCell(DBChunk self, int bx, int bz, int gx, int gy, int gz, int i, int tier, boolean surface,
                          int skW, int skE, int skN, int skS) {
        final int s = gs;
        final int m = gm[i];
        final int fl = DBBlocks.mFlag[m];
        final float x1 = bx + gx * s, x2 = x1 + s, z1 = bz + gz * s, z2 = z1 + s, y0 = gy * s;
        // columns of this cell in the chunk (for colours and light)
        final int cxl = gx * s + (s >> 1), czl = gz * s + (s >> 1), cidx = cxl * 16 + czl;
        if (s == 1 && (fl & DBBlocks.F_SHAPE) != 0) { emitShape(self, bx, bz, gx, gy, gz, i, m, tier); return; }
        if ((fl & DBBlocks.F_ORIENT) != 0) { emitOriented(bx, bz, gx, gy, gz, i, m, tier, skW, skE, skN, skS); return; }
        if (s == 1 && (fl & DBBlocks.F_DOOR) != 0) { emitDoor(bx, bz, gx, gy, gz, i, m, tier); return; }
        if (s == 1 && (fl & DBBlocks.F_TRAP) != 0) { emitTrap(bx, bz, gx, gy, gz, i, m, tier); return; }
        if (s == 1 && (fl & (DBBlocks.F_FIRE | DBBlocks.F_FENCE)) != 0) {
            if (gvis[i] == 0) return;
            if ((fl & DBBlocks.F_FIRE) != 0) {
                if (!textured) return;
                fire(batchFor(DBTextures.FIRE, tier), x1, z1, x2, z2, y0, y0 + 1f, 0xFFFFFF);
                fire(glowFor(DBTextures.FIRE, tier), x1, z1, x2, z2, y0, y0 + 1f, litg(0xFFFFFF, 1f, 15, 15));      // sky 15: no glow by day (the fire itself is bright), as before at night
            } else if (hdz) {
                // the game's fence: a 4 x 4 pixel post and two bars towards every neighbouring fence or solid block
                final int fln = glt[i] & 255;
                box(tier, x1 + 0.375f, y0, z1 + 0.375f, x1 + 0.625f, y0 + 1.0f, z1 + 0.625f, fln);
                final boolean cW = fenceTo(i - gsx), cE = fenceTo(i + gsx), cN = fenceTo(i - gsz), cS = fenceTo(i + gsz);
                final boolean ax = cW || cE, az = cN || cS;
                final boolean barX = ax || !az, barZ = az;                       // (no neighbour at all: a bar hidden inside the post)
                final float xa = cW ? x1 : x1 + 0.4375f, xb = cE ? x2 : x1 + 0.5625f, za = cN ? z1 : z1 + 0.4375f, zb = cS ? z2 : z1 + 0.5625f;
                for (int bar = 0; bar < 2; bar++) {
                    final float ya = y0 + (bar == 0 ? 0.75f : 0.375f), yb = y0 + (bar == 0 ? 0.9375f : 0.5625f);
                    if (barX) box(tier, xa, ya, z1 + 0.4375f, xb, yb, z1 + 0.5625f, fln);
                    if (barZ) box(tier, x1 + 0.4375f, ya, za, x1 + 0.5625f, yb, zb, fln);
                }
            } else {
                final int fln = glt[i] & 255;
                box(tier, x1 + 0.25f, y0, z1 + 0.25f, x2 - 0.25f, y0 + 1.0f, z2 - 0.25f, fln);
                if ((DBBlocks.mFlag[gm[i - gsx]] & DBBlocks.F_FENCE) != 0) box(tier, x1, y0 + 0.4f, z1 + 0.4f, x1 + 0.25f, y0 + 0.75f, z1 + 0.6f, fln);
                if ((DBBlocks.mFlag[gm[i + gsx]] & DBBlocks.F_FENCE) != 0) box(tier, x2 - 0.25f, y0 + 0.4f, z1 + 0.4f, x2, y0 + 0.75f, z1 + 0.6f, fln);
                if ((DBBlocks.mFlag[gm[i - gsz]] & DBBlocks.F_FENCE) != 0) box(tier, x1 + 0.4f, y0 + 0.4f, z1, x1 + 0.6f, y0 + 0.75f, z1 + 0.25f, fln);
                if ((DBBlocks.mFlag[gm[i + gsz]] & DBBlocks.F_FENCE) != 0) box(tier, x1 + 0.4f, y0 + 0.4f, z2 - 0.25f, x1 + 0.6f, y0 + 0.75f, z2, fln);
            }
            return;
        }
        if (!textured && DBTextures.cut(DBBlocks.mTop[m])) return;
        final boolean liq = (fl & DBBlocks.F_LIQ) != 0;
        final boolean lava = DBBlocks.mTop[m] == DBTextures.LAVA;        // lava is a light source: its faces are lit by its own light 15, like in the game
        final boolean half = s == 1 && (fl & DBBlocks.F_HALF) != 0;
        final int up = gm[i + 1];
        final boolean exposed = !opq(up);
        final int tm = gtm[i] != 0 ? gtm[i] : m;
        final int topTy = DBBlocks.mTop[tm];
        final int sideMat = m;
        final int sideTy = (!exposed && DBBlocks.mSide[sideMat] == DBTextures.GRASS_SIDE) ? DBTextures.DIRT : DBBlocks.mSide[sideMat], botTy = DBBlocks.mBot[m];
        final int gt = self.gt[cidx], lf = self.lf[cidx], wt = self.wt[cidx];
        float yTop = y0 + s;
        if (liq) {
            final int h = (!isLiq(up) && gh[i] > 0) ? gh[i] : s;
            yTop = y0 + h;
            if (!isLiq(up) && DBBlocks.mTop[m] == DBTextures.WATER) yTop -= 0.11f;
        } else if (half) yTop = y0 + 0.5f;
        float tNW = yTop, tSW = yTop, tSE = yTop, tNE = yTop;           // the height of the top at its corners (x1,z1) (x1,z2) (x2,z2) (x2,z1)
        final int lk = flowZ && s == 1 ? DBBlocks.liquidKind(m) : 0;    // Flowing Liquids: 1 = water, 2 = lava: the heights the game gives them from the levels of the blocks around
        if (lk != 0) {
            tNW = y0 + cornerH(i, 0, 0, lk); tSW = y0 + cornerH(i, 0, 1, lk); tSE = y0 + cornerH(i, 1, 1, lk); tNE = y0 + cornerH(i, 1, 0, lk);
            if (lk == 2 && (lavaRamp[0] || lavaRamp[1] || lavaRamp[2] || lavaRamp[3])) {
                // the seam to the chunks beyond the High Detail Radius: their lava is a full block, the game's lava is a ninth lower. A corner of the top on the shared edge rises to the full height where the lava
                // of the other side meets it (a ramp of a ninth over one block; both blocks that share the corner agree: they look at the same two blocks across the edge), so that nothing behind is seen between the two
                final float full = y0 + 1f;
                final boolean w = gx == 0 && lavaRamp[0], e = gx == gn - 1 && lavaRamp[1], no = gz == 0 && lavaRamp[2], so = gz == gn - 1 && lavaRamp[3];
                if (w && (lavaAt(i - gsx) || lavaAt(i - gsx - gsz)) || no && (lavaAt(i - gsz) || lavaAt(i - gsz - gsx))) tNW = Math.max(tNW, full);
                if (e && (lavaAt(i + gsx) || lavaAt(i + gsx - gsz)) || no && (lavaAt(i - gsz) || lavaAt(i - gsz + gsx))) tNE = Math.max(tNE, full);
                if (w && (lavaAt(i - gsx) || lavaAt(i - gsx + gsz)) || so && (lavaAt(i + gsz) || lavaAt(i + gsz - gsx))) tSW = Math.max(tSW, full);
                if (e && (lavaAt(i + gsx) || lavaAt(i + gsx + gsz)) || so && (lavaAt(i + gsz) || lavaAt(i + gsz + gsx))) tSE = Math.max(tSE, full);
            }
            yTop = Math.max(Math.max(tNW, tSW), Math.max(tSE, tNE));
        }
        final float u1 = bx + gx * s & 1023, u2 = u1 + s, v1 = bz + gz * s & 1023, v2 = v1 + s;
        // top
        final boolean see = liq && (DBBlocks.mTop[m] == DBTextures.WATER ? tW : (DBBlocks.mTop[m] == DBTextures.ICE && tI));         // translucent water / ice: its own colour and opacity over the real floor (a face of the translucent family)
        final boolean topVis = show(m, up, i + 1);
        if (topVis) {
            final int ty = liq ? DBBlocks.mTop[m] : topTy;
            final Batch b = see ? transFor(ty, tier) : batchFor(ty, tier);
            final int tint = see ? tintSee(ty, tier, ty == DBTextures.WATER ? wRgb : iRgb) : tintFor(ty, gt, lf, wt, tier);
            final int ln = lava ? lightAt(i + 1, i) | 15 : lightAt(i + 1, i);
            final int col = litc(tint, 1f, ln >> 4);
            vtx(b, x1, tNW, z1, u1, v1, col); vtx(b, x1, tSW, z2, u1, v2, col);
            vtx(b, x2, tSE, z2, u2, v2, col); vtx(b, x2, tNE, z1, u2, v1, col);
            if ((self.lit || lava) && (ln & 15) > 0 && mod_DistantBeta.blockLight) {      // the game's block light: additive pass (water and ice too: the translucent ones through their own additive family)
                final int gc = litg(tint, 1f, ln & 15, ln >> 4);
                final Batch gb = see ? transGlowFor(ty, tier) : glowFor(ty, tier);
                vtx(gb, x1, tNW, z1, u1, v1, gc); vtx(gb, x1, tSW, z2, u1, v2, gc);
                vtx(gb, x2, tSE, z2, u2, v2, gc); vtx(gb, x2, tNE, z1, u2, v1, gc);
            } else if (!self.lit && !lava && surface && mod_DistantBeta.blockLight) {   // no light data: estimated glow on the surface
                int gl = 0;
                for (int ax = gx * s; ax < gx * s + s; ax++) for (int az = gz * s; az < gz * s + s; az++) gl = Math.max(gl, self.bl[ax * 16 + az]);
                if (gl > 0) {
                    final int gc = litg(tint, 1f, gl, ln >> 4);
                    final Batch gb = see ? transGlowFor(ty, tier) : glowFor(ty, tier);
                    vtx(gb, x1, tNW, z1, u1, v1, gc); vtx(gb, x1, tSW, z2, u1, v2, gc);
                    vtx(gb, x2, tSE, z2, u2, v2, gc); vtx(gb, x2, tNE, z1, u2, v1, gc);
                }
            }
        }
        // translucent ice over opaque water (Water Transparency off): the water layer under it (the opaque look has it inside the ice's colour, see composite). Its top is flush with the ice's
        // bottom. With translucent water there is none: the game draws no water face next to ice (BlockFluid.shouldSideBeRendered), so the ice lies directly over the floor
        if (see && !tW && topVis && (DBBlocks.mFlag[m] & DBBlocks.F_ICE) != 0 && isLiq(gm[i - 1]) && DBBlocks.mTop[gm[i - 1]] == DBTextures.WATER) {
            final int lnU = lightAt(i + 1, i);
            final Batch wb = batchFor(DBTextures.WATER, tier);
            final int wcol = litc(fitWater(tier, underIce(wt)), 1f, lnU >> 4);
            vtx(wb, x1, y0, z1, u1, v1, wcol); vtx(wb, x1, y0, z2, u1, v2, wcol);
            vtx(wb, x2, y0, z2, u2, v2, wcol); vtx(wb, x2, y0, z1, u2, v1, wcol);
            if (self.lit && (lnU & 15) > 0 && mod_DistantBeta.blockLight) {
                final int wgc = litg(fitWater(tier, underIce(wt)), 1f, lnU & 15, lnU >> 4);
                final Batch wg = glowFor(DBTextures.WATER, tier);
                vtx(wg, x1, y0, z1, u1, v1, wgc); vtx(wg, x1, y0, z2, u1, v2, wgc);
                vtx(wg, x2, y0, z2, u2, v2, wgc); vtx(wg, x2, y0, z1, u2, v1, wgc);
            }
        }
        // the floor under distant water / ice: rays that reach it through the game's own water must find a sea floor, not the sky
        if (liq && surface && seabed && s > 1 && y0 < DBChunk.H) {                // (the sea floor of the lower layer: not under water high up in the sky, HeightsBeta)
            float sum = 0; int cnt = 0, fm = 0;
            for (int ax = gx * s; ax < gx * s + s; ax++) {
                for (int az = gz * s; az < gz * s + s; az++) {
                    final float fy = floorOf(self, ax * 16 + az);
                    if (fy < 0) continue;
                    sum += fy; cnt++; fm = floorMat;
                }
            }
            if (cnt > 0) {
                final float yf = Math.min(sum / cnt, yTop - 0.05f);
                final int ty = DBBlocks.mTop[fm] == DBTextures.GRASS || DBBlocks.mTop[fm] == DBTextures.WATER ? DBTextures.DIRT : DBBlocks.mTop[fm];
                final Batch fb = batchFor(ty, tier);
                final int dep = Math.max(0, Math.min(5, Math.round(yTop - yf)));
                final int fcol = litc(tintFor(ty, gt, lf, wt, tier), 1f, 15 - 3 * dep);
                vtx(fb, x1, yf, z1, u1, v1, fcol); vtx(fb, x1, yf, z2, u1, v2, fcol);
                vtx(fb, x2, yf, z2, u2, v2, fcol); vtx(fb, x2, yf, z1, u2, v1, fcol);
            }
        }
        // underside (glass: wound counter-clockwise seen from below, the draw culls its back faces like the game: a glass block shows its near faces only)
        if (!liq && show(m, gm[i - 1], i - 1)) {
            final int ty = botTy == DBTextures.GRASS ? DBTextures.DIRT : botTy;
            final boolean gl = ty == DBTextures.GLASS;
            final Batch b = batchFor(ty, tier);
            final int tint = tintFor(ty, gt, lf, wt, tier);
            final int ln = lava ? lightAt(i - 1, i) | 15 : lightAt(i - 1, i);
            final int col = litc(tint, 0.5f, ln >> 4);
            if (gl) {
                vtx(b, x1, y0, z1, u1, v1, col); vtx(b, x2, y0, z1, u2, v1, col);
                vtx(b, x2, y0, z2, u2, v2, col); vtx(b, x1, y0, z2, u1, v2, col);
            } else {
                vtx(b, x1, y0, z1, u1, v1, col); vtx(b, x1, y0, z2, u1, v2, col);
                vtx(b, x2, y0, z2, u2, v2, col); vtx(b, x2, y0, z1, u2, v1, col);
            }
            if ((self.lit || lava) && (ln & 15) > 0 && mod_DistantBeta.blockLight) {
                final int gc = litg(tint, 0.5f, ln & 15, ln >> 4);
                final Batch gb = glowFor(ty, tier);
                if (gl) {
                    vtx(gb, x1, y0, z1, u1, v1, gc); vtx(gb, x2, y0, z1, u2, v1, gc);
                    vtx(gb, x2, y0, z2, u2, v2, gc); vtx(gb, x1, y0, z2, u1, v2, gc);
                } else {
                    vtx(gb, x1, y0, z1, u1, v1, gc); vtx(gb, x1, y0, z2, u1, v2, gc);
                    vtx(gb, x2, y0, z2, u2, v2, gc); vtx(gb, x2, y0, z1, u2, v1, gc);
                }
            }
        }
        if (lk == 1 && show(m, gm[i - 1], i - 1)) {                          // the underside of flowing water: the game draws it where nothing is below (a fall over an overhang)
            final int ty = DBBlocks.mBot[m];
            final Batch b = see ? transFor(ty, tier) : batchFor(ty, tier);
            final int tint = see ? tintSee(ty, tier, wRgb) : tintFor(ty, gt, lf, wt, tier);
            final int lnB = lightAt(i - 1, i);
            final int col = litc(tint, 0.5f, lnB >> 4);
            vtx(b, x1, y0, z1, u1, v1, col); vtx(b, x2, y0, z1, u2, v1, col);
            vtx(b, x2, y0, z2, u2, v2, col); vtx(b, x1, y0, z2, u1, v2, col);
            if (self.lit && (lnB & 15) > 0 && mod_DistantBeta.blockLight) {
                final int gc = litg(tint, 0.5f, lnB & 15, lnB >> 4);
                final Batch gb = see ? transGlowFor(ty, tier) : glowFor(ty, tier);
                vtx(gb, x1, y0, z1, u1, v1, gc); vtx(gb, x2, y0, z1, u2, v1, gc);
                vtx(gb, x2, y0, z2, u2, v2, gc); vtx(gb, x1, y0, z2, u1, v2, gc);
            }
        }
        final int top1 = (gy + 1) * s;
        // sides: -x +x -z +z
        for (int side = 0; side < 4; side++) {
            final int ni = side == 0 ? i - gsx : side == 1 ? i + gsx : side == 2 ? i - gsz : i + gsz;
            final int skm = side == 0 ? skW : side == 1 ? skE : side == 2 ? skN : skS;
            boolean vis = show(m, gm[ni], ni);
            if (!vis && !liq && skm < 1000 && top1 > skm) vis = true;
            if (!vis) continue;
            if (pcn > 0 && s == 1 && paintable(m)) {                                  // a painting hangs on this face: the art is the face (nothing underneath to fight with)
                final int pk = pieceAt(i, side);
                if (pk >= 0) { pcDone[pk] = true; paintFace(pk, bx, bz, 0.5f); continue; }
            }
            final Batch b = see ? transFor(sideTy, tier) : batchFor(sideTy, tier);
            final int tintS = see ? tintSee(sideTy, tier, sideTy == DBTextures.WATER ? wRgb : iRgb) : tintFor(sideTy, gt, lf, wt, tier);
            final int ln = lava ? lightAt(ni, i) | 15 : lightAt(ni, i);
            final float shd = side < 2 ? 0.6f : 0.8f;
            final int col = litc(tintS, shd, ln >> 4);
            final boolean glowS = (self.lit || lava) && (ln & 15) > 0 && mod_DistantBeta.blockLight;
            final int gcS = glowS ? litg(tintS, shd, ln & 15, ln >> 4) : 0;
            final Batch gbS = glowS ? (see ? transGlowFor(sideTy, tier) : glowFor(sideTy, tier)) : null;
            final float xs = side == 0 ? x1 : x2, zs = side == 2 ? z1 : z2;
            final float yl = y0;
            final float yuA = side == 0 ? tNW : side == 1 ? tNE : side == 2 ? tNW : tSW;      // the top of the face at its first end (smaller z for the x faces, smaller x for the z faces) ...
            final float yuB = side == 0 ? tSW : side == 1 ? tSE : side == 2 ? tNE : tSE;      // ... and at its second end
            final boolean ccw = see || sideTy == DBTextures.GLASS;      // translucent water / ice and glass: wound counter-clockwise seen from outside (the -x and +z faces are the other way round in the opaque meshes), the draw culls the back faces
            switch (side) {
                case 0: case 1:
                    if (ccw && side == 0) {
                        vtx(b, xs, yl, z1, v1, -yl, col); vtx(b, xs, yl, z2, v2, -yl, col);
                        vtx(b, xs, yuB, z2, v2, -yuB, col); vtx(b, xs, yuA, z1, v1, -yuA, col);
                    } else {
                        vtx(b, xs, yuA, z1, v1, -yuA, col); vtx(b, xs, yuB, z2, v2, -yuB, col);
                        vtx(b, xs, yl, z2, v2, -yl, col); vtx(b, xs, yl, z1, v1, -yl, col);
                    }
                    if (glowS) {
                        if (ccw && side == 0) {
                            vtx(gbS, xs, yl, z1, v1, -yl, gcS); vtx(gbS, xs, yl, z2, v2, -yl, gcS);
                            vtx(gbS, xs, yuB, z2, v2, -yuB, gcS); vtx(gbS, xs, yuA, z1, v1, -yuA, gcS);
                        } else {
                            vtx(gbS, xs, yuA, z1, v1, -yuA, gcS); vtx(gbS, xs, yuB, z2, v2, -yuB, gcS);
                            vtx(gbS, xs, yl, z2, v2, -yl, gcS); vtx(gbS, xs, yl, z1, v1, -yl, gcS);
                        }
                    }
                    break;
                default:
                    if (ccw && side == 3) {
                        vtx(b, x1, yl, zs, u1, -yl, col); vtx(b, x2, yl, zs, u2, -yl, col);
                        vtx(b, x2, yuB, zs, u2, -yuB, col); vtx(b, x1, yuA, zs, u1, -yuA, col);
                    } else {
                        vtx(b, x1, yuA, zs, u1, -yuA, col); vtx(b, x2, yuB, zs, u2, -yuB, col);
                        vtx(b, x2, yl, zs, u2, -yl, col); vtx(b, x1, yl, zs, u1, -yl, col);
                    }
                    if (glowS) {
                        if (ccw && side == 3) {
                            vtx(gbS, x1, yl, zs, u1, -yl, gcS); vtx(gbS, x2, yl, zs, u2, -yl, gcS);
                            vtx(gbS, x2, yuB, zs, u2, -yuB, gcS); vtx(gbS, x1, yuA, zs, u1, -yuA, gcS);
                        } else {
                            vtx(gbS, x1, yuA, zs, u1, -yuA, gcS); vtx(gbS, x2, yuB, zs, u2, -yuB, gcS);
                            vtx(gbS, x2, yl, zs, u2, -yl, gcS); vtx(gbS, x1, yl, zs, u1, -yl, gcS);
                        }
                    }
                    break;
            }
        }
    }


    // ------------------------------------------------------------------ real shapes of the high detail zone
    /** One face of an axis aligned box: dir 0 = -x, 1 = +x, 2 = -z, 3 = +z, 4 = bottom, 5 = top; texture coordinates follow the world. */
    private void facePass(Batch bt, int dir, float xa, float ya, float za, float xb, float yb, float zb, int lv, int sk, int tint) {
        final int c;
        switch (dir) {
            case 0: c = lc(tint, 0.6f, lv, sk);
                vtx(bt, xa, yb, za, za, -yb, c); vtx(bt, xa, yb, zb, zb, -yb, c); vtx(bt, xa, ya, zb, zb, -ya, c); vtx(bt, xa, ya, za, za, -ya, c); break;
            case 1: c = lc(tint, 0.6f, lv, sk);
                vtx(bt, xb, yb, za, za, -yb, c); vtx(bt, xb, yb, zb, zb, -yb, c); vtx(bt, xb, ya, zb, zb, -ya, c); vtx(bt, xb, ya, za, za, -ya, c); break;
            case 2: c = lc(tint, 0.8f, lv, sk);
                vtx(bt, xa, yb, za, xa, -yb, c); vtx(bt, xb, yb, za, xb, -yb, c); vtx(bt, xb, ya, za, xb, -ya, c); vtx(bt, xa, ya, za, xa, -ya, c); break;
            case 3: c = lc(tint, 0.8f, lv, sk);
                vtx(bt, xa, yb, zb, xa, -yb, c); vtx(bt, xb, yb, zb, xb, -yb, c); vtx(bt, xb, ya, zb, xb, -ya, c); vtx(bt, xa, ya, zb, xa, -ya, c); break;
            case 4: c = lc(tint, 0.5f, lv, sk);
                vtx(bt, xa, ya, za, xa, za, c); vtx(bt, xa, ya, zb, xa, zb, c); vtx(bt, xb, ya, zb, xb, zb, c); vtx(bt, xb, ya, za, xb, za, c); break;
            default: c = lc(tint, 1f, lv, sk);
                vtx(bt, xa, yb, za, xa, za, c); vtx(bt, xa, yb, zb, xa, zb, c); vtx(bt, xb, yb, zb, xb, zb, c); vtx(bt, xb, yb, za, xb, za, c); break;
        }
    }

    /** A box face with its tile, lit with ln (sky << 4 | block light) in the normal pass and the additive pass. */
    private void sface(int tier, int dir, int ty, float xa, float ya, float za, float xb, float yb, float zb, int ln, int tint) {
        facePass(batchFor(ty, tier), dir, xa, ya, za, xb, yb, zb, ln >> 4, -1, tint);
        if ((ln & 15) > 0 && mod_DistantBeta.blockLight) facePass(glowFor(ty, tier), dir, xa, ya, za, xb, yb, zb, ln & 15, ln >> 4, tint);
    }

    /** A whole box (faces selected by the bits of mask), one tile on top / sides / bottom. */
    private void sbox(int tier, int tyTop, int tySide, int tyBot, float xa, float ya, float za, float xb, float yb, float zb, int ln, int tint, int mask) {
        if ((mask & 1) != 0) sface(tier, 0, tySide, xa, ya, za, xa, yb, zb, ln, tint);
        if ((mask & 2) != 0) sface(tier, 1, tySide, xb, ya, za, xb, yb, zb, ln, tint);
        if ((mask & 4) != 0) sface(tier, 2, tySide, xa, ya, za, xb, yb, za, ln, tint);
        if ((mask & 8) != 0) sface(tier, 3, tySide, xa, ya, zb, xb, yb, zb, ln, tint);
        if ((mask & 16) != 0) sface(tier, 4, tyBot, xa, ya, za, xb, ya, zb, ln, tint);
        if ((mask & 32) != 0) sface(tier, 5, tyTop, xa, yb, za, xb, yb, zb, ln, tint);
    }

    /** A textured quad (corners with their own texture coordinates, in tile fractions), shaded by shade and lit with ln. */
    private void q4(int tier, int ty, int ln, float shade, int tint,
                    float ax, float ay, float az, float au, float av, float bx, float by, float bz, float bu, float bv,
                    float cx, float cy, float cz, float cu, float cv, float dx, float dy, float dz, float du, float dv) {
        final Batch b = batchFor(ty, tier);
        final int col = litc(tint, shade, ln >> 4);
        vtx(b, ax, ay, az, au, av, col); vtx(b, bx, by, bz, bu, bv, col); vtx(b, cx, cy, cz, cu, cv, col); vtx(b, dx, dy, dz, du, dv, col);
        if ((ln & 15) > 0 && mod_DistantBeta.blockLight) {
            final Batch g = glowFor(ty, tier);
            final int gc = litg(tint, shade, ln & 15, ln >> 4);
            vtx(g, ax, ay, az, au, av, gc); vtx(g, bx, by, bz, bu, bv, gc); vtx(g, cx, cy, cz, cu, cv, gc); vtx(g, dx, dy, dz, du, dv, gc);
        }
    }

    /** Two crossed vertical planes corner to corner of the cell (plants, cobweb, sugar cane). */
    private void cross(int tier, int ty, float x1, float z1, float y0, int ln, int tint) {
        final float a = x1 + 0.05f, b = x1 + 0.95f, c = z1 + 0.05f, d = z1 + 0.95f, y1 = y0 + 1f;
        q4(tier, ty, ln, 1f, tint, a, y1, c, 0, 0, b, y1, d, 1, 0, b, y0, d, 1, 1, a, y0, c, 0, 1);
        q4(tier, ty, ln, 1f, tint, a, y1, d, 0, 0, b, y1, c, 1, 0, b, y0, c, 1, 1, a, y0, d, 0, 1);
    }

    /** A flat square lying on the floor of the cell, the tile rotated by r quarter turns (clockwise seen from above). */
    private void flat(int tier, int ty, float x1, float z1, float x2, float z2, float yA, float yB, float yC, float yD, int r, int ln, int tint,
                      float fx0, float fx1, float fz0, float fz1) {
        // corners (x1,z1) (x2,z1) (x2,z2) (x1,z2) with heights yA yB yC yD; fx0..fx1 / fz0..fz1 = the part of the cell that is drawn (0..1)
        final float[] u = new float[4], v = new float[4];
        final float[] xf = {fx0, fx1, fx1, fx0}, zf = {fz0, fz0, fz1, fz1};
        for (int k = 0; k < 4; k++) {
            switch (r & 3) {
                case 0: u[k] = xf[k]; v[k] = zf[k]; break;
                case 1: u[k] = zf[k]; v[k] = 1f - xf[k]; break;
                case 2: u[k] = 1f - xf[k]; v[k] = 1f - zf[k]; break;
                default: u[k] = 1f - zf[k]; v[k] = xf[k]; break;
            }
        }
        final float ax = x1 + (x2 - x1) * fx0, bx = x1 + (x2 - x1) * fx1, az = z1 + (z2 - z1) * fz0, bz = z1 + (z2 - z1) * fz1;
        q4(tier, ty, ln, 1f, tint, ax, yA, az, u[0], v[0], bx, yB, az, u[1], v[1], bx, yC, bz, u[2], v[2], ax, yD, bz, u[3], v[3]);
    }

    /** A box turned about the vertical axis: centre (cx, cz), half sizes hw along (ux, uz) and hn along the normal, from ya to yb. */
    private void rbox(int tier, int ty, float cx, float cz, float ux, float uz, float hw, float hn, float ya, float yb, int ln, int tint) {
        final float nx = -uz, nz = ux;                                  // the normal
        final float[] px = new float[4], pz = new float[4];
        final float[] su = {-1, 1, 1, -1}, sn = {-1, -1, 1, 1};
        for (int k = 0; k < 4; k++) { px[k] = cx + ux * hw * su[k] + nx * hn * sn[k]; pz[k] = cz + uz * hw * su[k] + nz * hn * sn[k]; }
        final float w = 2 * hw, t = 2 * hn, h = yb - ya;
        // the two big faces (towards -n, +n) and the two ends
        q4(tier, ty, ln, 0.8f, tint, px[0], yb, pz[0], 0, 0, px[1], yb, pz[1], w, 0, px[1], ya, pz[1], w, h, px[0], ya, pz[0], 0, h);
        q4(tier, ty, ln, 0.8f, tint, px[3], yb, pz[3], 0, 0, px[2], yb, pz[2], w, 0, px[2], ya, pz[2], w, h, px[3], ya, pz[3], 0, h);
        q4(tier, ty, ln, 0.6f, tint, px[0], yb, pz[0], 0, 0, px[3], yb, pz[3], t, 0, px[3], ya, pz[3], t, h, px[0], ya, pz[0], 0, h);
        q4(tier, ty, ln, 0.6f, tint, px[1], yb, pz[1], 0, 0, px[2], yb, pz[2], t, 0, px[2], ya, pz[2], t, h, px[1], ya, pz[1], 0, h);
        q4(tier, ty, ln, 1f, tint, px[0], yb, pz[0], 0, 0, px[1], yb, pz[1], w, 0, px[2], yb, pz[2], w, t, px[3], yb, pz[3], 0, t);
    }

    /** Is the cell a block that redstone dust connects to (from direction d: 0 = -x, 1 = +x, 2 = -z, 3 = +z)? */
    private boolean wired(int ni, int d) {
        final int nm = gm[ni];
        if (nm == 0 || (DBBlocks.mFlag[nm] & DBBlocks.F_SHAPE) == 0) return false;
        final int id = DBBlocks.shId(DBBlocks.mFlag[nm]), md = DBBlocks.shMeta(DBBlocks.mFlag[nm]);
        switch (id) {
            case 55: case 75: case 76: case 69: case 77: case 27: case 28: return true;
            case 93: case 94: return ((md & 1) != 0) == (d < 2);              // a repeater only connects along its own line
            default: return false;
        }
    }

    /** Blocks of the high detail zone that have a shape of their own (1:1 cells only). */
    private void emitShape(DBChunk self, int bx, int bz, int gx, int gy, int gz, int i, int m, int tier) {
        if (gvis[i] == 0) return;
        final int fl = DBBlocks.mFlag[m], id = DBBlocks.shId(fl), md = DBBlocks.shMeta(fl);
        final float x1 = bx + gx, x2 = x1 + 1, z1 = bz + gz, z2 = z1 + 1, y0 = gy;
        final int ty = DBBlocks.mTop[m];
        final boolean ssol = (fl & DBBlocks.F_SSOL) != 0;
        final int ln = ssol ? openLight(i) & 255 : glt[i] & 255;
        switch (id) {
            case 6: case 30: case 31: case 32: case 37: case 38: case 39: case 40: case 83: {
                final int tint = (ty == 39 || ty == 56) ? self.gt[gx * 16 + gz] : 0xFFFFFF;
                cross(tier, ty, x1, z1, y0, ln, tint);
                break;
            }
            case 59: {                                             // wheat: two pairs of parallel planes, a sixteenth lower (it stands on farmland)
                final float ya = y0 - 0.0625f, yb = ya + 1f;
                for (int k = 0; k < 2; k++) {
                    final float p = k == 0 ? 0.25f : 0.75f;
                    q4(tier, ty, ln, 1f, 0xFFFFFF, x1 + p, yb, z1, 0, 0, x1 + p, yb, z2, 1, 0, x1 + p, ya, z2, 1, 1, x1 + p, ya, z1, 0, 1);
                    q4(tier, ty, ln, 1f, 0xFFFFFF, x1, yb, z1 + p, 0, 0, x2, yb, z1 + p, 1, 0, x2, ya, z1 + p, 1, 1, x1, ya, z1 + p, 0, 1);
                }
                break;
            }
            case 50: case 75: case 76: {
                // a 2 x 2 pixel post, 10 pixels tall. On a wall (metadata 1..4 = wall at -x, +x, -z, +z) it is the game's: the foot touches the wall 0.2 up (the game
                // draws it at the block's centre minus 0.1 with a tilt of 0.4 per block of height, so the foot is on the wall's face) and the top is 0.25 further out
                float dx = 0, dz = 0, lift = 0;
                if (md >= 1 && md <= 4) { dx = md == 1 ? 1 : md == 2 ? -1 : 0; dz = md == 3 ? 1 : md == 4 ? -1 : 0; lift = 0.2f; }
                torch(tier, ty, x1 + 0.5f - dx * 0.5f, z1 + 0.5f - dz * 0.5f, dx * 0.25f, dz * 0.25f, y0 + lift, 0.625f, 0f, ln);
                break;
            }
            case 53: case 67: stairs(tier, m, md, x1, y0, z1, i, ln); break;
            case 26: bed(tier, md, x1, y0, z1, i); break;
            case 63: case 68: sign(tier, id == 68, md, x1, y0, z1, ln); break;
            case 65: {                                             // ladder: one plane near the wall (metadata 2..5 = wall at +z, -z, +x, -x)
                final float e = 0.05f;
                if (md == 2) q4(tier, ty, ln, 1f, 0xFFFFFF, x1, y0 + 1, z2 - e, 0, 0, x2, y0 + 1, z2 - e, 1, 0, x2, y0, z2 - e, 1, 1, x1, y0, z2 - e, 0, 1);
                else if (md == 3) q4(tier, ty, ln, 1f, 0xFFFFFF, x1, y0 + 1, z1 + e, 0, 0, x2, y0 + 1, z1 + e, 1, 0, x2, y0, z1 + e, 1, 1, x1, y0, z1 + e, 0, 1);
                else if (md == 4) q4(tier, ty, ln, 1f, 0xFFFFFF, x2 - e, y0 + 1, z1, 0, 0, x2 - e, y0 + 1, z2, 1, 0, x2 - e, y0, z2, 1, 1, x2 - e, y0, z1, 0, 1);
                else q4(tier, ty, ln, 1f, 0xFFFFFF, x1 + e, y0 + 1, z1, 0, 0, x1 + e, y0 + 1, z2, 1, 0, x1 + e, y0, z2, 1, 1, x1 + e, y0, z1, 0, 1);
                break;
            }
            case 66: case 27: case 28: {
                // rails: flat, or tilted up towards one side; metadata 0 = north-south, 1 = east-west, 2..5 = up towards +x, -x, -z, +z, 6..9 = curves
                final int sh = id == 66 ? md : md & 7;
                final float h = y0 + 0.0625f;
                float yA = h, yB = h, yC = h, yD = h;                   // corners (x1,z1) (x2,z1) (x2,z2) (x1,z2)
                int r = 0;
                switch (sh) {
                    case 1: r = 1; break;
                    case 2: r = 1; yB = yC = h + 1; break;
                    case 3: r = 1; yA = yD = h + 1; break;
                    case 4: yA = yB = h + 1; break;
                    case 5: yC = yD = h + 1; break;
                    case 7: r = 1; break;
                    case 8: r = 2; break;
                    case 9: r = 3; break;
                    default: break;
                }
                flat(tier, ty, x1, z1, x2, z2, yA, yB, yC, yD, r, ln, 0xFFFFFF, 0, 1, 0, 1);
                break;
            }
            case 55: {                                             // redstone dust, coloured by its power
                final float f = md / 15f;
                float cr = f * 0.6f + 0.4f, cg = f * f * 0.7f - 0.5f, cb = f * f * 0.6f - 0.7f;
                if (md == 0) cr = 0.3f;
                cg = Math.max(0f, Math.min(1f, cg)); cb = Math.max(0f, Math.min(1f, cb));
                final int tint = ((int) (cr * 255) << 16) | ((int) (cg * 255) << 8) | (int) (cb * 255);
                final boolean cw = wired(i - gsx, 0) || wired(i - gsx + 1, 0) || wired(i - gsx - 1, 0);
                final boolean ce = wired(i + gsx, 1) || wired(i + gsx + 1, 1) || wired(i + gsx - 1, 1);
                final boolean cn = wired(i - gsz, 2) || wired(i - gsz + 1, 2) || wired(i - gsz - 1, 2);
                final boolean cs = wired(i + gsz, 3) || wired(i + gsz + 1, 3) || wired(i + gsz - 1, 3);
                final float h = y0 + 0.0156f;
                if (!cw && !ce && !cn && !cs) flat(tier, 164, x1, z1, x2, z2, h, h, h, h, 0, ln, tint, 0, 1, 0, 1);
                else if ((cw || ce) && !cn && !cs) flat(tier, 165, x1, z1, x2, z2, h, h, h, h, 0, ln, tint, 0, 1, 0, 1);
                else if ((cn || cs) && !cw && !ce) flat(tier, 165, x1, z1, x2, z2, h, h, h, h, 1, ln, tint, 0, 1, 0, 1);
                else flat(tier, 164, x1, z1, x2, z2, h, h, h, h, 0, ln, tint, cw ? 0f : 0.3125f, ce ? 1f : 0.6875f, cn ? 0f : 0.3125f, cs ? 1f : 0.6875f);
                break;
            }
            case 93: case 94: repeater(tier, ty, md, x1, y0, z1, ln); break;
            case 69: if (rot) leverExact(tier, md, x1, y0, z1, ln); else lever(tier, md, x1, y0, z1, ln); break;
            case 29: case 33: pistonBase(tier, m, md, x1, y0, z1, i, ln); break;
            case 34: pistonHead(tier, md, x1, y0, z1, ln); break;
            case 77: {                                             // button: 6 x 4 pixels, 2 deep (1 when pressed)
                final float t = (md & 8) != 0 ? 0.0625f : 0.125f;
                final int d = md & 7;
                final int stone = DBTextures.STONE;
                if (d == 1) sbox(tier, stone, stone, stone, x1, y0 + 0.375f, z1 + 0.3125f, x1 + t, y0 + 0.625f, z1 + 0.6875f, ln, 0xFFFFFF, 62);
                else if (d == 2) sbox(tier, stone, stone, stone, x2 - t, y0 + 0.375f, z1 + 0.3125f, x2, y0 + 0.625f, z1 + 0.6875f, ln, 0xFFFFFF, 61);
                else if (d == 3) sbox(tier, stone, stone, stone, x1 + 0.3125f, y0 + 0.375f, z1, x1 + 0.6875f, y0 + 0.625f, z1 + t, ln, 0xFFFFFF, 59);
                else sbox(tier, stone, stone, stone, x1 + 0.3125f, y0 + 0.375f, z2 - t, x1 + 0.6875f, y0 + 0.625f, z2, ln, 0xFFFFFF, 55);
                break;
            }
            default: break;
        }
    }


    // ------------------------------------------------------------------ Block Rotation: faces of their own, pistons, levers
    private final int[] FDX = {0, 0, 0, 0, -1, 1}, FDY = {-1, 1, 0, 0, 0, 0}, FDZ = {0, 0, -1, 1, 0, 0};      // the direction codes: 0 = -y, 1 = +y, 2 = -z, 3 = +z, 4 = -x, 5 = +x

    private float shade6(int dir) { return dir == 1 ? 1.0f : dir == 0 ? 0.5f : dir >= 4 ? 0.6f : 0.8f; }

    /** The cell next to cell i in direction dir (a direction code). */
    private int nbr6(int i, int dir) {
        return dir == 0 ? i - 1 : dir == 1 ? i + 1 : dir == 2 ? i - gsz : dir == 3 ? i + gsz : dir == 4 ? i - gsx : i + gsx;
    }

    /**
     * One face (dir) of the box [x0..x1] x [y0..y1] x [z0..z1] (fractions of the cell whose minimum corner is cx, cy, cz) with the tile ty turned so that its top points in direction up and its
     * right side is where the player sees it from outside (right = up x normal, like the game's own texture coordinates). The face shows the part of the tile it covers within the cell.
     */
    private void oface(int tier, int dir, int ty, int up, float cx, float cy, float cz, float x0, float y0, float z0, float x1, float y1, float z1, int ln, float shade) {
        ofaceS(tier, dir, ty, up, cx, cy, cz, x0, y0, z0, x1, y1, z1, 1, ln, shade);
    }

    /** oface for a cell of sc blocks: the box is a fraction of the cell, the tile is repeated once per block. */
    private void ofaceS(int tier, int dir, int ty, int up, float cx, float cy, float cz, float x0, float y0, float z0, float x1, float y1, float z1, int sc, int ln, float shade) {
        final int nx = FDX[dir], ny = FDY[dir], nz = FDZ[dir], ux = FDX[up], uy = FDY[up], uz = FDZ[up];
        final int rx = uy * nz - uz * ny, ry = uz * nx - ux * nz, rz = ux * ny - uy * nx;
        final float[] p = new float[12], t = new float[8];
        for (int k = 0; k < 4; k++) {
            final boolean right = k == 1 || k == 2, top = k < 2;                   // top left, top right, bottom right, bottom left
            final float fx = nx != 0 ? (nx > 0 ? x1 : x0) : rx != 0 ? (right == (rx > 0) ? x1 : x0) : (top == (ux > 0) ? x1 : x0);
            final float fy = ny != 0 ? (ny > 0 ? y1 : y0) : ry != 0 ? (right == (ry > 0) ? y1 : y0) : (top == (uy > 0) ? y1 : y0);
            final float fz = nz != 0 ? (nz > 0 ? z1 : z0) : rz != 0 ? (right == (rz > 0) ? z1 : z0) : (top == (uz > 0) ? z1 : z0);
            p[k * 3] = cx + fx * sc; p[k * 3 + 1] = cy + fy * sc; p[k * 3 + 2] = cz + fz * sc;
            final float u = rx > 0 ? fx : rx < 0 ? 1 - fx : ry > 0 ? fy : ry < 0 ? 1 - fy : rz > 0 ? fz : 1 - fz;
            final float w = ux > 0 ? fx : ux < 0 ? 1 - fx : uy > 0 ? fy : uy < 0 ? 1 - fy : uz > 0 ? fz : 1 - fz;
            t[k * 2] = u * sc; t[k * 2 + 1] = (1 - w) * sc;
        }
        q4(tier, ty, ln, shade, 0xFFFFFF, p[0], p[1], p[2], t[0], t[1], p[3], p[4], p[5], t[2], t[3], p[6], p[7], p[8], t[4], t[5], p[9], p[10], p[11], t[6], t[7]);
    }

    /**
     * A cube with a tile of its own on every face (furnace, dispenser, pumpkin, crafting table, piston, chest: DBBlocks.mFace), the tiles turned as the material says. A cell of s blocks
     * shows the tile once per block, like the plain cubes do.
     */
    private void emitOriented(int bx, int bz, int gx, int gy, int gz, int i, int m, int tier, int skW, int skE, int skN, int skS) {
        final int[] fc = DBBlocks.mFace[m];
        if (fc == null) return;
        final int s = gs;
        final int top1 = (gy + 1) * s;
        for (int f = 0; f < 6; f++) {
            final int ni = nbr6(i, f);
            boolean vis = show(m, gm[ni], ni);
            if (!vis && f >= 2) {                                                         // the skirt towards a neighbour that is lower / not drawn: as the plain cubes have it
                final int skm = f == 2 ? skN : f == 3 ? skS : f == 4 ? skW : skE;
                if (skm < 1000 && top1 > skm) vis = true;
            }
            if (!vis) continue;
            if (s == 1 && pcn > 0 && f >= 2 && paintable(m)) {                            // a painting hangs on this face: the art is the face
                final int pk = pieceAt(i, f == 4 ? 0 : f == 5 ? 1 : f);
                if (pk >= 0) { pcDone[pk] = true; paintFace(pk, bx, bz, 0.5f); continue; }
            }
            ofaceS(tier, f, fc[f] & 0xFFFF, fc[f] >> 16, bx + gx * s, gy * s, bz + gz * s, 0, 0, 0, 1, 1, 1, s, lightAt(ni, i), shade6(f));
        }
    }

    /** An extended piston's base: a body 12/16 deep (the front 4/16 are missing) with the inner face (tile 110) in front, where the arm comes out. */
    private void pistonBase(int tier, int m, int md, float x1, float y0, float z1, int i, int ln) {
        final int o = md & 7;
        if (o > 5 || gvis[i] == 0) return;
        float ax = 0, ay = 0, az = 0, bx = 1, by = 1, bz = 1;
        switch (o) { case 0: ay = 0.25f; break; case 1: by = 0.75f; break; case 2: az = 0.25f; break; case 3: bz = 0.75f; break; case 4: ax = 0.25f; break; default: bx = 0.75f; break; }
        for (int d = 0; d < 6; d++) {
            final int ni = nbr6(i, d);
            if (d != o && !show(m, gm[ni], ni)) continue;                                 // (the front lies inside the cell, the other five on its boundary)
            final boolean end = d == o || d == (o ^ 1);
            oface(tier, d, d == o ? 110 : d == (o ^ 1) ? 109 : 108, end ? (d < 2 ? 2 : 1) : o, x1, y0, z1, ax, ay, az, bx, by, bz, d == o ? ln : lightAt(ni, i), shade6(d));
        }
    }

    /** The pad (4/16 thick, at the outer end of its cell) and the arm (4 x 4 pixels, 16 long, reaching 4/16 into the base's cell) of an extended piston. */
    private void pistonHead(int tier, int md, float x1, float y0, float z1, int ln) {
        final int o = md & 7;
        if (o > 5) return;
        float ax = 0, ay = 0, az = 0, bx = 1, by = 1, bz = 1;
        switch (o) { case 0: by = 0.25f; break; case 1: ay = 0.75f; break; case 2: bz = 0.25f; break; case 3: az = 0.75f; break; case 4: bx = 0.25f; break; default: ax = 0.75f; break; }
        for (int d = 0; d < 6; d++) {
            final boolean end = d == o || d == (o ^ 1);
            oface(tier, d, d == o ? ((md & 8) != 0 ? 106 : 107) : d == (o ^ 1) ? 107 : 108, end ? (d < 2 ? 2 : 1) : o, x1, y0, z1, ax, ay, az, bx, by, bz, ln, shade6(d));
        }
        // the arm: the wooden rim of the side tile (its top four rows) along 16 pixels, on the four sides around the axis
        final float cx = x1 + 0.5f, cy = y0 + 0.5f, cz = z1 + 0.5f;
        final float fx = FDX[o], fy = FDY[o], fz = FDZ[o];                                // towards the pad
        for (int d = 0; d < 6; d++) {
            if (d == o || d == (o ^ 1)) continue;
            final float nx = FDX[d], ny = FDY[d], nz = FDZ[d];
            final float sx = ny * fz - nz * fy, sy = nz * fx - nx * fz, sz = nx * fy - ny * fx;      // across the face: normal x axis
            final float lo = -0.75f, hi = 0.25f, w = 0.125f;                              // along the axis (from the cell's middle), half the width
            final float qx = cx + nx * w, qy = cy + ny * w, qz = cz + nz * w;
            q4(tier, 108, ln, shade6(d), 0xFFFFFF,
                qx + fx * lo - sx * w, qy + fy * lo - sy * w, qz + fz * lo - sz * w, 0f, 0f,
                qx + fx * hi - sx * w, qy + fy * hi - sy * w, qz + fz * hi - sz * w, 1f, 0f,
                qx + fx * hi + sx * w, qy + fy * hi + sy * w, qz + fz * hi + sz * w, 1f, 0.25f,
                qx + fx * lo + sx * w, qy + fy * lo + sy * w, qz + fz * lo + sz * w, 0f, 0.25f);
        }
    }

    /**
     * A lever as the game draws it (BlockLever / RenderBlocks.renderBlockLever): the cobblestone base (6 x 8 pixels, 3 deep; on a wall 1 = wall at -x, 2 = +x, 3 = -z, 4 = +z; on the floor
     * 5 = long in z, 6 = long in x) and the 2 x 2 pixel, 10 pixel long handle, tilted 40 degrees about the base one way when the lever is on (metadata bit 8) and the other when it is off:
     * on a wall off is up and on is down.
     */
    private void leverExact(int tier, int md, float x1, float y0, float z1, int ln) {
        final int d = md & 7;
        if (d < 1 || d > 6) return;
        final boolean on = (md & 8) != 0;
        final float[][] bb = {{0f, .25f, .3125f, .1875f, .75f, .6875f}, {.8125f, .25f, .3125f, 1f, .75f, .6875f}, {.3125f, .25f, 0f, .6875f, .75f, .1875f},
            {.3125f, .25f, .8125f, .6875f, .75f, 1f}, {.3125f, 0f, .25f, .6875f, .1875f, .75f}, {.25f, 0f, .3125f, .75f, .1875f, .6875f}};
        final float[] b = bb[d - 1];
        sbox(tier, 16, 16, 16, x1 + b[0], y0 + b[1], z1 + b[2], x1 + b[3], y0 + b[4], z1 + b[5], ln, 0xFFFFFF, 63);
        final double[][] c = new double[8][];
        final double h = 0.0625, a = on ? 0.69813174 : -0.69813174;
        for (int k = 0; k < 8; k++) {
            double x = (k == 1 || k == 2 || k == 5 || k == 6) ? h : -h, y = k < 4 ? 0 : 0.625, z = (k == 2 || k == 3 || k == 6 || k == 7) ? h : -h;
            z += on ? -h : h;
            double cs = Math.cos(a), sn = Math.sin(a), y2 = y * cs + z * sn, z2 = z * cs - y * sn; y = y2; z = z2;                    // tilt: about the x axis
            if (d == 6) { cs = Math.cos(Math.PI / 2); sn = Math.sin(Math.PI / 2); final double x2 = x * cs + z * sn; z = z * cs - x * sn; x = x2; }
            if (d < 5) {
                y -= 0.375;
                cs = Math.cos(Math.PI / 2); sn = Math.sin(Math.PI / 2); y2 = y * cs + z * sn; z2 = z * cs - y * sn; y = y2; z = z2;
                final double ry = d == 3 ? Math.PI : d == 2 ? Math.PI / 2 : d == 1 ? -Math.PI / 2 : 0;                            // about the vertical axis: towards the wall
                cs = Math.cos(ry); sn = Math.sin(ry); final double x2 = x * cs + z * sn; z = z * cs - x * sn; x = x2;
                c[k] = new double[] {x + 0.5, y + 0.5, z + 0.5};
            } else c[k] = new double[] {x + 0.5, y + 0.125, z + 0.5};
        }
        final float us = 7f / 16f, ue = 9f / 16f;
        for (int k = 0; k < 4; k++) {
            final int k2 = (k + 1) & 3;
            q4(tier, 96, ln, 1f, 0xFFFFFF,
                x1 + (float) c[k + 4][0], y0 + (float) c[k + 4][1], z1 + (float) c[k + 4][2], us, 6f / 16f, x1 + (float) c[k2 + 4][0], y0 + (float) c[k2 + 4][1], z1 + (float) c[k2 + 4][2], ue, 6f / 16f,
                x1 + (float) c[k2][0], y0 + (float) c[k2][1], z1 + (float) c[k2][2], ue, 1f, x1 + (float) c[k][0], y0 + (float) c[k][1], z1 + (float) c[k][2], us, 1f);
        }
        q4(tier, 96, ln, 1f, 0xFFFFFF,
            x1 + (float) c[4][0], y0 + (float) c[4][1], z1 + (float) c[4][2], us, 6f / 16f, x1 + (float) c[5][0], y0 + (float) c[5][1], z1 + (float) c[5][2], ue, 6f / 16f,
            x1 + (float) c[6][0], y0 + (float) c[6][1], z1 + (float) c[6][2], ue, 8f / 16f, x1 + (float) c[7][0], y0 + (float) c[7][1], z1 + (float) c[7][2], us, 8f / 16f);
    }

    /** A torch-like post: base centre (bcx, bcz) at height yb, leaning by (lx, lz) over its height; vTop..: texture rows, vCut = fraction cut off at the bottom. */
    private void torch(int tier, int ty, float bcx, float bcz, float lx, float lz, float yb, float height, float vCut, int ln) {
        final float h = 0.0625f, tcx = bcx + lx, tcz = bcz + lz, yt = yb + height;
        final float us = 7f / 16f, ue = 9f / 16f, vt = 6f / 16f, vb = vt + (1f - vt) * (1f - vCut);
        final float[] kx = {-h, h, h, -h}, kz = {-h, -h, h, h};
        for (int k = 0; k < 4; k++) {
            final int k2 = (k + 1) & 3;
            q4(tier, ty, ln, 1f, 0xFFFFFF, tcx + kx[k], yt, tcz + kz[k], us, vt, tcx + kx[k2], yt, tcz + kz[k2], ue, vt,
                bcx + kx[k2], yb, bcz + kz[k2], ue, vb, bcx + kx[k], yb, bcz + kz[k], us, vb);
        }
        q4(tier, ty, ln, 1f, 0xFFFFFF, tcx - h, yt, tcz - h, us, vt, tcx + h, yt, tcz - h, ue, vt, tcx + h, yt, tcz + h, ue, 8f / 16f, tcx - h, yt, tcz + h, us, 8f / 16f);
    }

    private void repeater(int tier, int ty, int md, float x1, float y0, float z1, int ln) {
        final int l = md & 3, delay = (md >> 2) & 3;
        final float[] off = {-0.0625f, 0.0625f, 0.1875f, 0.3125f};
        final int side = 5, bottom = 6;
        final float yt = y0 + 0.125f;
        sbox(tier, ty, side, bottom, x1, y0, z1, x1 + 1, yt, z1 + 1, ln, 0xFFFFFF, 1 | 2 | 4 | 8);
        flat(tier, ty, x1, z1, x1 + 1, z1 + 1, yt, yt, yt, yt, l, ln, 0xFFFFFF, 0, 1, 0, 1);
        final float t = off[delay];
        float fx = 0, fz = 0, mx = 0, mz = 0;
        switch (l) {
            case 0: fz = -0.3125f; mz = t; break;
            case 1: fx = 0.3125f; mx = -t; break;
            case 2: fz = 0.3125f; mz = -t; break;
            default: fx = -0.3125f; mx = t; break;
        }
        final int tt = ty == 147 ? 99 : 115;                     // 147 = powered repeater: lit torches
        torch(tier, tt, x1 + 0.5f + fx, z1 + 0.5f + fz, 0, 0, yt, 0.3125f, 0.5f, ln);
        torch(tier, tt, x1 + 0.5f + mx, z1 + 0.5f + mz, 0, 0, yt, 0.3125f, 0.5f, ln);
    }

    private void lever(int tier, int md, float x1, float y0, float z1, int ln) {
        final int d = md & 7;
        final boolean on = (md & 8) != 0;
        final int cob = 16, st = 96;
        float bx, by, bz;                                         // where the handle starts: the middle of the base's free face
        float nx = 0, ny = 0, nz = 0;                             // direction out of the base
        if (d >= 1 && d <= 4) {
            nx = d == 1 ? 1 : d == 2 ? -1 : 0; nz = d == 3 ? 1 : d == 4 ? -1 : 0;
            final float t = 0.1875f;                               // base thickness
            final float wx = nx != 0 ? t : 0.375f, wz = nz != 0 ? t : 0.375f;
            final float cx0 = nx != 0 ? (nx > 0 ? x1 : x1 + 1 - t) : x1 + 0.3125f, cz0 = nz != 0 ? (nz > 0 ? z1 : z1 + 1 - t) : z1 + 0.3125f;
            sbox(tier, cob, cob, cob, cx0, y0 + 0.25f, cz0, cx0 + wx, y0 + 0.75f, cz0 + wz, ln, 0xFFFFFF, 63);
            bx = nx != 0 ? (nx > 0 ? x1 + t : x1 + 1 - t) : x1 + 0.5f; bz = nz != 0 ? (nz > 0 ? z1 + t : z1 + 1 - t) : z1 + 0.5f; by = y0 + 0.5f;
            ny = on ? 0.9f : -0.9f;
        } else {
            final boolean alongX = d == 5;
            final float wx = alongX ? 0.5f : 0.375f, wz = alongX ? 0.375f : 0.5f;
            sbox(tier, cob, cob, cob, x1 + 0.5f - wx / 2, y0, z1 + 0.5f - wz / 2, x1 + 0.5f + wx / 2, y0 + 0.1875f, z1 + 0.5f + wz / 2, ln, 0xFFFFFF, 63);
            bx = x1 + 0.5f; bz = z1 + 0.5f; by = y0 + 0.1875f;
            ny = 1f;
            if (alongX) nx = on ? 0.9f : -0.9f; else nz = on ? 0.9f : -0.9f;
            nx = nx * 0.6f; nz = nz * 0.6f;
        }
        // the handle: a 2 x 2 pixel stick, 10 pixels long, pointing along (nx, ny, nz)
        final float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        final float dx = nx / len * 0.625f, dy = ny / len * 0.625f, dz = nz / len * 0.625f;
        final float h = 0.0625f;
        final float us = 7f / 16f, ue = 9f / 16f;
        final float[] kx = {-h, h, h, -h}, kz = {-h, -h, h, h};
        for (int k = 0; k < 4; k++) {
            final int k2 = (k + 1) & 3;
            q4(tier, st, ln, 1f, 0xFFFFFF, bx + dx + kx[k], by + dy, bz + dz + kz[k], us, 6f / 16f, bx + dx + kx[k2], by + dy, bz + dz + kz[k2], ue, 6f / 16f,
                bx + kx[k2], by, bz + kz[k2], ue, 1f, bx + kx[k], by, bz + kz[k], us, 1f);
        }
    }

    /** A sign: a plank board on a post (standing, metadata = 16ths of a turn) or flat on a wall (metadata 2..5), no text. */
    private void sign(int tier, boolean wall, int md, float x1, float y0, float z1, int ln) {
        final int ty = mod_DistantBeta.alwaysRenderSigns ? DBTextures.SIGN : DBTextures.PLANKS;      // SIGN: the same tile, a batch of its own that the ring shows beyond the game's range for signs
        final float cx = x1 + 0.5f, cz = z1 + 0.5f;
        if (wall) {
            // metadata 2 = facing -z (wall at +z), 3 = +z, 4 = -x, 5 = +x
            final float nx = md == 4 ? -1 : md == 5 ? 1 : 0, nz = md == 2 ? -1 : md == 3 ? 1 : 0;
            final float px = cx - nx * 0.4375f, pz = cz - nz * 0.4375f;
            rbox(tier, ty, px, pz, nz != 0 ? 1 : 0, nz != 0 ? 0 : 1, 0.5f, 0.0417f, y0 + 0.28125f, y0 + 0.78125f, ln, 0xFFFFFF);
        } else {
            final double a = md * Math.PI / 8.0;
            final float ux = (float) Math.cos(a), uz = (float) Math.sin(a);
            rbox(tier, ty, cx, cz, ux, uz, 0.5f, 0.0417f, y0 + 0.5f, y0 + 1f, ln, 0xFFFFFF);
            rbox(tier, ty, cx, cz, 1, 0, 0.0417f, 0.0417f, y0, y0 + 0.5f, ln, 0xFFFFFF);
        }
    }

    /** A bed: the head or foot half, 9/16 high. metadata: bits 0-1 = direction (the head lies at +z, -x, -z, +x), bit 3 = head half. */
    private void bed(int tier, int md, float x1, float y0, float z1, int i) {
        final int dir = md & 3;
        final boolean head = (md & 8) != 0;
        final int hx = dir == 1 ? -1 : dir == 3 ? 1 : 0, hz = dir == 0 ? 1 : dir == 2 ? -1 : 0;     // towards the head
        final float x2 = x1 + 1, z2 = z1 + 1, yt = y0 + 0.5625f;
        final int topTy = head ? 135 : 134, sideTy = head ? 151 : 150, endTy = head ? 152 : 149;
        final int ln = openLight(i) & 255;
        final float h0 = 1f, h1 = 1f - 0.5625f;
        for (int d = 0; d < 4; d++) {
            final int fx = d == 0 ? -1 : d == 1 ? 1 : 0, fz = d == 2 ? -1 : d == 3 ? 1 : 0;
            final boolean toHead = fx == hx && fz == hz, toFoot = fx == -hx && fz == -hz;
            if (head ? toFoot : toHead) continue;                                  // the joint with the other half
            final boolean end = head ? toHead : toFoot;
            final int ty = end ? endTy : sideTy;
            final float sh = d < 2 ? 0.6f : 0.8f;
            // the face's two bottom corners A and B; u runs along the bed from the foot end to the head end (on the end faces across them)
            final float ax = d == 1 ? x2 : x1, az = d == 3 ? z2 : z1;
            final float bx = d < 2 ? ax : x2, bz = d < 2 ? z2 : az;
            final float ua, ub;
            if (end) { ua = 0f; ub = 1f; }
            else {
                ua = hx != 0 ? (hx > 0 ? ax - x1 : x2 - ax) : (hz > 0 ? az - z1 : z2 - az);
                ub = hx != 0 ? (hx > 0 ? bx - x1 : x2 - bx) : (hz > 0 ? bz - z1 : z2 - bz);
            }
            q4(tier, ty, ln, sh, 0xFFFFFF, ax, yt, az, ua, h1, bx, yt, bz, ub, h1, bx, y0, bz, ub, h0, ax, y0, az, ua, h0);
        }
        // top: the tile's u axis runs from the foot end to the head end
        final int r = hx > 0 ? 0 : hz > 0 ? 1 : hx < 0 ? 2 : 3;
        flat(tier, topTy, x1, z1, x2, z2, yt, yt, yt, yt, r, ln, 0xFFFFFF, 0, 1, 0, 1);
    }

    /** A stair: the high half towards the direction the metadata points to (0 = +x, 1 = -x, 2 = +z, 3 = -z). */
    private void stairs(int tier, int m, int md, float x1, float y0, float z1, int i, int lnOwn) {
        final float x2 = x1 + 1, z2 = z1 + 1;
        final int sty = DBBlocks.mTop[m];
        final float mx = x1 + 0.5f, mz = z1 + 0.5f, ym = y0 + 0.5f, y1 = y0 + 1f;
        final int d4 = md & 3;
        final float hx1 = d4 == 0 ? mx : x1, hx2 = d4 == 1 ? mx : x2, hz1 = d4 == 2 ? mz : z1, hz2 = d4 == 3 ? mz : z2;
        final float lx1 = d4 == 1 ? mx : x1, lx2 = d4 == 0 ? mx : x2, lz1 = d4 == 3 ? mz : z1, lz2 = d4 == 2 ? mz : z2;
        final int[] nIdx = {i - gsx, i + gsx, i - gsz, i + gsz};
        for (int d = 0; d < 4; d++) {
            final int ni = nIdx[d];
            final boolean vis = show(m, gm[ni], ni);
            final int lnS = lightAt(ni, i);
            final boolean onEdge = d == 0 ? hx1 == x1 : d == 1 ? hx2 == x2 : d == 2 ? hz1 == z1 : hz2 == z2;
            if (vis) {                                                              // lower half, full footprint
                switch (d) {
                    case 0: sface(tier, 0, sty, x1, y0, z1, x1, ym, z2, lnS, 0xFFFFFF); break;
                    case 1: sface(tier, 1, sty, x2, y0, z1, x2, ym, z2, lnS, 0xFFFFFF); break;
                    case 2: sface(tier, 2, sty, x1, y0, z1, x2, ym, z1, lnS, 0xFFFFFF); break;
                    default: sface(tier, 3, sty, x1, y0, z2, x2, ym, z2, lnS, 0xFFFFFF); break;
                }
            }
            if (onEdge ? vis : true) {                                              // upper half: against the block edge it needs the neighbour to show, on the middle plane it is always visible
                final int lu = onEdge ? lnS : lnOwn;
                switch (d) {
                    case 0: sface(tier, 0, sty, hx1, ym, hz1, hx1, y1, hz2, lu, 0xFFFFFF); break;
                    case 1: sface(tier, 1, sty, hx2, ym, hz1, hx2, y1, hz2, lu, 0xFFFFFF); break;
                    case 2: sface(tier, 2, sty, hx1, ym, hz1, hx2, y1, hz1, lu, 0xFFFFFF); break;
                    default: sface(tier, 3, sty, hx1, ym, hz2, hx2, y1, hz2, lu, 0xFFFFFF); break;
                }
            }
        }
        if (show(m, gm[i - 1], i - 1)) sface(tier, 4, sty, x1, y0, z1, x2, y0, z2, lightAt(i - 1, i), 0xFFFFFF);
        final int up = i + 1;
        if (show(m, gm[up], up)) sface(tier, 5, sty, hx1, y1, hz1, hx2, y1, hz2, lightAt(up, i), 0xFFFFFF);
        sface(tier, 5, sty, lx1, ym, lz1, lx2, ym, lz2, lnOwn, 0xFFFFFF);
    }

    /** Only the signs of a chunk the game draws itself (they are the shapes of ex): the game stops drawing them at 64 blocks, the shader hides these closer than that. */
    private void emitSigns(DBChunk self, int bx, int bz, int n, int gdy, int ny, int tier) {
        for (int lay = 0; lay < 2; lay++) {
            final DBChunk c = lay == 0 ? self : self.up;                                  // (HeightsBeta: the upper layer's signs are at y 128 and up)
            if (c == null) continue;
            final int yo = lay == 0 ? 0 : DBChunk.H;
            for (int v : c.ex) {
                if ((v & (1 << 27)) != 0) continue;
                final int id = (v >> 19) & 255;
                if (id != 63 && id != 68) continue;
                final int gx = v & 15, gz = (v >> 4) & 15, gy = ((v >> 8) & 127) + yo;
                if (gy >= ny) continue;
                final int i = ((gz + 1) * (n + 2) + gx + 1) * gdy + 1 + gy;
                final int m = gm[i];
                if (m == 0 || (DBBlocks.mFlag[m] & DBBlocks.F_SHAPE) == 0) continue;
                final int sid = DBBlocks.shId(DBBlocks.mFlag[m]);
                if (sid == 63 || sid == 68) emitShape(self, bx, bz, gx, gy, gz, i, m, tier);
            }
        }
    }

    /** Level of a chunk the game draws itself, of which only the paintings are meshed (bit 4 = high detail zone, bit 5 = paintings only). */
    static final int PAINT_ONLY = 48;

    /**
     * The paintings of this chunk and its four neighbours as pieces, one per block of a painting: the wall block (grid cell), the side of it the painting hangs on,
     * the open cell in front, and the part of the art sheet the piece shows. Only pieces on a wall block of this chunk are kept (the neighbours do their own).
     */
    private void planPaintings(DBChunk[] rf, int base0, int n, int ny, int gdy) {
        pcMap.clear();
        pcn = 0;
        final int[] ox = {0, -16, 16, 0, 0}, oz = {0, 0, 0, -16, 16};
        final iq[] arts = iq.values();
        final int N = (n + 2) * (n + 2) * gdy;
        boolean any = false;
        for (int q = 0; q < 5 && !any; q++) { final DBChunk c = rf[base0 + q]; any = hasPn(c); }
        if (!any) return;
        if (gpt.length < N) gpt = new byte[N]; else Arrays.fill(gpt, 0, N, (byte) 0);
        for (int q = 0; q < 10; q++) {
            final DBChunk own = rf[base0 + (q >> 1)];
            final DBChunk c = (q & 1) == 0 ? own : own == null ? null : own.up;           // the chunk, then its upper layer (HeightsBeta: y 128 and up)
            if (c == null) continue;
            final int yo = (q & 1) == 0 ? 0 : DBChunk.H, qq = q >> 1;
            for (int v : c.pn) {
                final int lx = (v & 15) + ox[qq], lz = ((v >> 4) & 15) + oz[qq], y = ((v >> 8) & 127) + yo, dir = (v >> 15) & 3, art = v >> 17;
                if (art < 0 || art >= arts.length) continue;
                final iq a = arts[art];
                final int nx = dir == 1 ? -1 : dir == 3 ? 1 : 0, nz = dir == 0 ? -1 : dir == 2 ? 1 : 0;
                final int rx = nz, rz = -nx;                                       // to the right of someone looking at the painting
                final int wb = a.B / 16, hb = a.C / 16;
                final int kl = Math.round(0.5f + ((a.B == 32 || a.B == 64) ? 0.5f : 0f) - wb / 2f);      // the leftmost block, counted from the one the painting is stored on
                final int jl = Math.round(0.5f + ((a.C == 32 || a.C == 64) ? 0.5f : 0f) - hb / 2f);
                final int side = dir == 0 ? 2 : dir == 1 ? 0 : dir == 2 ? 3 : 1;
                final int cls = DBTextures.paintClass(a.B, a.C);
                for (int j = 0; j < hb; j++) {
                    for (int k = 0; k < wb; k++) {
                        final int gx = lx + rx * (kl + k), gz = lz + rz * (kl + k), gy = y + jl + j;
                        if (gx < 0 || gx >= n || gz < 0 || gz >= n || gy < 0 || gy >= ny) continue;
                        final int fgx = gx + nx, fgz = gz + nz;
                        final int iw = ((gz + 1) * (n + 2) + gx + 1) * gdy + 1 + gy, fi = ((fgz + 1) * (n + 2) + fgx + 1) * gdy + 1 + gy;
                        if (pcn == pcWall.length) {
                            final int m = pcn * 2;
                            pcWall = Arrays.copyOf(pcWall, m); pcFront = Arrays.copyOf(pcFront, m); pcSide = Arrays.copyOf(pcSide, m); pcCls = Arrays.copyOf(pcCls, m);
                            pcUv = Arrays.copyOf(pcUv, m * 4); pcDone = Arrays.copyOf(pcDone, m);
                        }
                        final float u0 = (a.D + 16 * k) / 256f, v0 = (a.E + 16 * (hb - 1 - j)) / 256f;
                        pcWall[pcn] = iw; pcFront[pcn] = fi; pcSide[pcn] = side; pcCls[pcn] = cls;
                        pcUv[pcn * 4] = u0; pcUv[pcn * 4 + 1] = v0; pcUv[pcn * 4 + 2] = u0 + 16f / 256f; pcUv[pcn * 4 + 3] = v0 + 16f / 256f;
                        final Integer key = Integer.valueOf(iw * 4 + side);
                        pcDone[pcn] = pcMap.containsKey(key);                      // two paintings on the same face (a stale entity): the first one is drawn
                        if (!pcDone[pcn]) { pcMap.put(key, Integer.valueOf(pcn)); gpt[iw] |= (byte) (1 << side); }
                        pcn++;
                    }
                }
            }
        }
    }

    /** Is the wall cell i a plain block whose side face the painting can replace? */
    private boolean paintable(int m) {
        return m != 0 && opq(m) && (DBBlocks.mFlag[m] & (DBBlocks.F_SHAPE | DBBlocks.F_DOOR | DBBlocks.F_TRAP | DBBlocks.F_FIRE | DBBlocks.F_FENCE | DBBlocks.F_LIQ | DBBlocks.F_HALF)) == 0;
    }

    /** The piece that hangs on the given side of wall cell i and has not been drawn yet, or -1. */
    private int pieceAt(int i, int side) {
        if (pcn == 0 || (gpt[i] & (1 << side)) == 0) return -1;
        final Integer pk = pcMap.get(Integer.valueOf(i * 4 + side));
        return pk != null && !pcDone[pk.intValue()] ? pk.intValue() : -1;
    }

    /**
     * One piece: the wall cell's side face with the art on it (off = 0.5: on the wall itself, instead of the wall's own face) or a quad off the wall (off > 0.5). The class of the painting is
     * added to the texture coordinate (2 x class: the sampler wraps it away) so that the shader knows how far the game draws it.
     */
    private void paintFace(int pk, int bx, int bz, float off) {
        final int iw = pcWall[pk], fi = pcFront[pk], side = pcSide[pk];
        final int gdy = gny + 2, wdt = gn + 2;
        final int gy = iw % gdy - 1, col = iw / gdy, gx = col % wdt - 1, gz = col / wdt - 1;
        final int nx = side == 0 ? -1 : side == 1 ? 1 : 0, nz = side == 2 ? -1 : side == 3 ? 1 : 0;
        final int rx = nz, rz = -nx;
        final float cx = bx + gx + 0.5f + nx * off, cz = bz + gz + 0.5f + nz * off, y0 = gy, y1 = gy + 1f;
        final float ax = cx - rx * 0.5f, az = cz - rz * 0.5f, bx2 = cx + rx * 0.5f, bz2 = cz + rz * 0.5f;
        final float c2 = mod_DistantBeta.alwaysRenderPaintings ? 2f * pcCls[pk] : 0f;      // no class: in the ring the game's own wall hides it, as in the game's range
        final float u0 = pcUv[pk * 4] + c2, v0 = pcUv[pk * 4 + 1], u1 = pcUv[pk * 4 + 2] + c2, v1 = pcUv[pk * 4 + 3];
        q4(1, DBTextures.PAINT, lightAt(fi, iw), 1f, 0xFFFFFF, ax, y1, az, u0, v0, bx2, y1, bz2, u1, v0, bx2, y0, bz2, u1, v1, ax, y0, az, u0, v1);
    }

    /**
     * Paintings that the wall faces did not take (cells of another shape than a plain block, or all of them in a chunk the game draws itself, where the wall is the game's): each piece with a visible open
     * cell in front of it is drawn as a quad at the wall (onWall) or just off it.
     */
    private void emitPaintPieces(int bx, int bz, boolean onWall) {
        for (int pk = 0; pk < pcn; pk++) {
            if (pcDone[pk]) continue;
            final int fi = pcFront[pk];
            if (gvis[fi] == 0) continue;
            final int fm = gm[fi];
            if (fm != 0 && opq(fm)) continue;
            pcDone[pk] = true;
            paintFace(pk, bx, bz, onWall ? 0.5f : 0.59f);
        }
    }

    // ------------------------------------------------------------------ face colours
    /** Colour of the translucent water / ice as the player sees it over the given lit floor colour. */
    private int composite(int floor, int ty) {
        final float fr = (floor >> 16) & 255, fg = (floor >> 8) & 255, fb = floor & 255;
        final float wr = (wRgb >> 16) & 255, wg = (wRgb >> 8) & 255, wb = wRgb & 255;
        float r, g, b;
        if (ty == DBTextures.WATER) {
            r = wr * wA + fr * (1 - wA);
            g = wg * wA + fg * (1 - wA);
            b = wb * wA + fb * (1 - wA);
        } else {
            // ice over a water block (lit with level 12) over the floor
            final float l12 = light(12);
            final float ir = (iRgb >> 16) & 255, ig = (iRgb >> 8) & 255, ib = iRgb & 255;
            float inR = wr * wA * l12 + fr * (1 - wA), inG = wg * wA * l12 + fg * (1 - wA), inB = wb * wA * l12 + fb * (1 - wA);
            r = ir * iA + inR * (1 - iA);
            g = ig * iA + inG * (1 - iA);
            b = ib * iA + inB * (1 - iA);
        }
        return (Math.min(255, (int) r) << 16) | (Math.min(255, (int) g) << 8) | Math.min(255, (int) b);
    }

    /** The water under a translucent ice block, over the lit floor: what composite() puts under the ice's own colour (the water lit with level 12, the floor as it is). */
    private int underIce(int floor) {
        final float l12 = light(12);
        final float fr = (floor >> 16) & 255, fg = (floor >> 8) & 255, fb = floor & 255;
        final float wr = (wRgb >> 16) & 255, wg = (wRgb >> 8) & 255, wb = wRgb & 255;
        final int r = Math.min(255, (int) (wr * wA * l12 + fr * (1 - wA))), g = Math.min(255, (int) (wg * wA * l12 + fg * (1 - wA))), b = Math.min(255, (int) (wb * wA * l12 + fb * (1 - wA)));
        return (r << 16) | (g << 8) | b;
    }

    /**
     * Vertex colour of a translucent water / ice face. Textured: plain white (lit by the caller like any face): the face is drawn from the game's own tile (DBTextures.glIdT), whose pixels carry
     * the colour and the opacity, so colour x texture blended with the texture's alpha is what the game draws. Without textures: the liquid's mean colour (drawn with its mean opacity).
     */
    private int tintSee(int ty, int tier, int rgb) {
        final DBTextures tx = mod_DistantBeta.tex;                          // null for an instant when the texture pack changes
        if (textured && tx != null) return 0xFFFFFF;
        return rgb;
    }

    /** The opaque water colour (what tintFor does for water): the colour times P, no channel past white. */
    private int fitWater(int tier, int rgb) {
        final DBTextures tx = mod_DistantBeta.tex;
        return textured && tx != null ? fit(rgb, tx.P[DBTextures.WATER][tier]) : rgb;
    }

    /** Vertex colour (0xRRGGBB, before face shading) of a face with texture type ty. */
    private int tintFor(int ty, int gt, int lf, int wt, int tier) {
        if (ty == DBTextures.WATER || ty == DBTextures.ICE) {
            int v = composite(wt, ty);
            final DBTextures tx = mod_DistantBeta.tex;                      // null for an instant when the texture pack changes
            // luminance pattern is normalised to its maximum. Ice: the vertex colour only holds half of it (the draw doubles it), and iceLimit says how far a channel may go
            if (textured && tx != null) v = ty == DBTextures.WATER ? fit(v, tx.P[ty][tier]) : scale(iceLimit(v, tx.P[ty][tier], iA), tx.P[ty][tier] * 0.5f);
            return v;
        }
        if (ty == DBTextures.GRASS) return gt;
        if (ty == DBTextures.LEAVES) return lf;
        if (ty == DBTextures.SPRUCE) return 0x619961;
        if (ty == DBTextures.BIRCH) return 0x80A755;
        if (textured) return 0xFFFFFF;
        if (ty == DBTextures.GRASS_SIDE) return mix(tileColor(DBTextures.DIRT), gt, 0.45f);
        return tileColor(ty);
    }


    /** Two crossed, double-sided diagonal planes. */
    private void fire(Batch b, float x1, float z1, float x2, float z2, float y1, float y2, int col) {
        vtx(b, x1, y2, z1, 0, -y2, col); vtx(b, x2, y2, z2, 1, -y2, col); vtx(b, x2, y1, z2, 1, -y1, col); vtx(b, x1, y1, z1, 0, -y1, col);
        vtx(b, x2, y2, z2, 0, -y2, col); vtx(b, x1, y2, z1, 1, -y2, col); vtx(b, x1, y1, z1, 1, -y1, col); vtx(b, x2, y1, z2, 0, -y1, col);
        vtx(b, x1, y2, z2, 0, -y2, col); vtx(b, x2, y2, z1, 1, -y2, col); vtx(b, x2, y1, z1, 1, -y1, col); vtx(b, x1, y1, z2, 0, -y1, col);
        vtx(b, x2, y2, z1, 0, -y2, col); vtx(b, x1, y2, z2, 1, -y2, col); vtx(b, x1, y1, z2, 1, -y1, col); vtx(b, x2, y1, z1, 0, -y1, col);
    }

    /** Opaque planks box (top and four sides) used for fence posts and bars, lit with ln (sky << 4 | block light). */
    private void box(int tier, float xa, float ya, float za, float xb, float yb, float zb, int ln) {
        final int ty = DBTextures.PLANKS;
        boxPass(batchFor(ty, tier), xa, ya, za, xb, yb, zb, ln >> 4, -1);
        if ((ln & 15) > 0 && mod_DistantBeta.blockLight) boxPass(glowFor(ty, tier), xa, ya, za, xb, yb, zb, ln & 15, ln >> 4);
    }

    private void boxPass(Batch bt, float xa, float ya, float za, float xb, float yb, float zb, int lv, int sk) {
        final int base = textured ? 0xFFFFFF : tileColor(DBTextures.PLANKS);
        int ct = lc(base, 1f, lv, sk), cx = lc(base, 0.6f, lv, sk), cz = lc(base, 0.8f, lv, sk);
        vtx(bt, xa, yb, za, xa, za, ct); vtx(bt, xa, yb, zb, xa, zb, ct); vtx(bt, xb, yb, zb, xb, zb, ct); vtx(bt, xb, yb, za, xb, za, ct);
        vtx(bt, xa, yb, za, za, -yb, cx); vtx(bt, xa, yb, zb, zb, -yb, cx); vtx(bt, xa, ya, zb, zb, -ya, cx); vtx(bt, xa, ya, za, za, -ya, cx);
        vtx(bt, xb, yb, za, za, -yb, cx); vtx(bt, xb, yb, zb, zb, -yb, cx); vtx(bt, xb, ya, zb, zb, -ya, cx); vtx(bt, xb, ya, za, za, -ya, cx);
        vtx(bt, xa, yb, za, xa, -yb, cz); vtx(bt, xb, yb, za, xb, -yb, cz); vtx(bt, xb, ya, za, xb, -ya, cz); vtx(bt, xa, ya, za, xa, -ya, cz);
        vtx(bt, xa, yb, zb, xa, -yb, cz); vtx(bt, xb, yb, zb, xb, -yb, cz); vtx(bt, xb, ya, zb, xb, -ya, cz); vtx(bt, xa, ya, zb, xa, -ya, cz);
    }

    /** Append a vertex in world space (the per-frame view-ray squeeze happens in DBMesh.update). */
    private void vtx(Batch b, float x, float y, float z, float u, float v, int rgb) {
        int n = b.n;
        if ((n + 1) * 3 > b.p.length) {
            b.p = Arrays.copyOf(b.p, b.p.length * 2);
            b.t = Arrays.copyOf(b.t, b.t.length * 2);
            b.c = Arrays.copyOf(b.c, b.c.length * 2);
        }
        b.p[n * 3] = (float) (x - ox);
        b.p[n * 3 + 1] = y;
        b.p[n * 3 + 2] = (float) (z - oz);
        b.t[n * 2] = u;
        b.t[n * 2 + 1] = v;
        b.c[n * 4] = (byte) (rgb >> 16);
        b.c[n * 4 + 1] = (byte) (rgb >> 8);
        b.c[n * 4 + 2] = (byte) rgb;
        b.c[n * 4 + 3] = (byte) alphaOf(rgb);
        b.n = n + 1;
    }

    }
}
