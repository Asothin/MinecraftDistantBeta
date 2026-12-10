import java.io.*;
import java.lang.reflect.Field;
import java.net.Socket;
import java.util.IdentityHashMap;

/**
 * Multiplayer handshake. Everything here is plain Java (no ModLoaderMp classes), so a client without ModLoaderMp loads it fine:
 * the sender is only set by mod_DistantBetaMp. No answer from the server (no server_DistantBeta in its mods folder, no ModLoaderMp ...)
 * means the cache is not used at all: the distant terrain comes from the world seed alone.
 */
final class DBNet {
    static final int PROTO = 2;
    static final int UP = 1;                       // the "dimension" of the HeightsBeta stream in the chunk packets (the Overworld is 0, the Nether -1)
    static final int T_HELLO = 1, T_HELLO_REPLY = 2, T_REQUEST = 3, T_CHUNK = 4, T_NONE = 5, T_SAME = 6;
    static final long WAIT_MS = 4000;

    interface Sender { void send(int type, int[] ints, String[] strs); }
    static volatile Sender sender;                 // set by mod_DistantBetaMp
    static File base;                              // .minecraft (tests set it)
    static boolean serverChunks = true;            // client option: ask the server for its saved chunks when it offers them

    /** What the server told us about the world (root == null: no usable server mod, no cache). */
    static final class Session {
        final File root;                           // config/DistantBeta/servercache/<worldid>
        final String worldId;
        final boolean hasSeed;
        final long seed;
        DBRemote remote;
        DBRemote remoteUp;                         // HeightsBeta: the server's upper layers (y 128..255) of the Overworld's chunks: a stream of its own, "dimension" 1 (null: the server offers none)
        Session(File root, String worldId, boolean hasSeed, long seed) { this.root = root; this.worldId = worldId; this.hasSeed = hasSeed; this.seed = seed; }
    }

    private static Object curWorld;
    private static long since, lastHello;
    private static int curDim;
    private static volatile Session session;
    private static volatile Object sessionWorld;
    private static boolean logged;

    /**
     * Render thread, every frame while a multiplayer world is shown. Returns null while the server has not answered yet.
     * (A new world object means a new connection or dimension: the handshake is repeated.)
     */
    static Session session(Object world, int dim) {
        final long now = System.currentTimeMillis();
        if (world != curWorld) { curWorld = world; curDim = dim; since = now; lastHello = 0; session = null; sessionWorld = null; logged = false; }
        Session s = session;
        if (s != null && sessionWorld == world) return s;
        if (now - since > WAIT_MS) {
            s = new Session(null, null, false, 0);
            session = s; sessionWorld = world;
            DBLog.log("[DistantBeta] this server does not run server_DistantBeta (no answer): the distant terrain is generated from the world seed and nothing is cached");
            return s;
        }
        Sender snd = sender;
        if (snd != null && now - lastHello > 1500) {
            lastHello = now;
            try { snd.send(T_HELLO, new int[] {PROTO, dim}, new String[0]); } catch (Throwable t) { DBLog.log("[DistantBeta] hello failed: " + t); }
        }
        return null;
    }

    /** Main thread (a packet arrived). */
    static void handle(int type, int[] ints, String[] strs) {
        try {
            if (type == T_HELLO_REPLY) onHello(ints, strs);
            else if (type == T_CHUNK) onChunk(ints);
            else if (type == T_NONE) onNone(ints);
            else if (type == T_SAME) onSame(ints);
        } catch (Throwable t) { DBLog.log("[DistantBeta] bad packet from the server: " + t); }
    }

    private static void onHello(int[] ints, String[] strs) {
        if (curWorld == null || session != null && sessionWorld == curWorld) return;
        if (ints == null || ints.length < 5 || ints[0] != PROTO || strs == null || strs.length < 1) return;
        final String id = strs[0];
        if (id == null || id.length() == 0 || id.length() > 64 || !id.matches("[A-Za-z0-9_\\-]+")) return;
        final boolean streaming = (ints[1] & 1) != 0, hasSeed = (ints[1] & 2) != 0;
        final long seed = ((long) ints[3] << 32) | (ints[4] & 0xFFFFFFFFL);
        final File root = new File(new File(new File(new File(base != null ? base : net.minecraft.client.Minecraft.b(), "config"), "DistantBeta"), "servercache"), id);
        Session s = new Session(root, id, hasSeed, seed);
        if (streaming && serverChunks) {
            s.remote = new DBRemote(curDim, Math.max(2, ints[2]));
            if ((ints[1] & 4) != 0 && curDim == 0) s.remoteUp = new DBRemote(UP, Math.max(2, ints[2]));         // flag 4: the server has HeightsBeta chunks to send (older servers never set it)
        }
        session = s; sessionWorld = curWorld;
        writeInfo(root, id, strs.length > 1 ? clean(strs[1]) : "");
        if (!logged) { logged = true; DBLog.log("[DistantBeta] server world id " + id + ", cache in " + root + (s.remote != null ? ", saved chunks are streamed from the server (up to " + s.remote.maxDist + " chunks)" : "")); }
    }

    private static String clean(String t) {
        if (t == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length() && b.length() < 120; i++) { char c = t.charAt(i); b.append(c < 32 ? ' ' : c); }
        return b.toString().trim();
    }

    /** info.txt next to the cache: which server and world this world id belongs to, and when it last answered. */
    private static void writeInfo(File root, String id, String level) {
        try {
            root.mkdirs();
            String connected = connectedAddress();
            java.util.Date now = new java.util.Date();
            Writer w = new OutputStreamWriter(new FileOutputStream(new File(root, "info.txt")), "UTF-8");
            try {
                w.write("# DistantBeta: which server this cache belongs to. Written by the client at every successful handshake; safe to delete.\n");
                w.write("worldid=" + id + "\n");
                if (level.length() > 0) w.write("level-name=" + level + "\n");
                if (connected.length() > 0) w.write("server-address=" + connected + "\n");
                w.write("last-handshake=" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss z").format(now) + "\n");
            } finally { w.close(); }
        } catch (Throwable t) { DBLog.log("[DistantBeta] cannot write info.txt: " + t); }
    }

    /** The address of the socket the game is connected with (host/ip:port), found by looking through the connection's fields. */
    private static String connectedAddress() {
        try {
            Object nh = net.minecraft.client.Minecraft.class.getMethod("s").invoke(ModLoader.getMinecraftInstance());
            Socket sk = findSocket(nh, 0, new IdentityHashMap<Object, Boolean>());
            if (sk != null && sk.getRemoteSocketAddress() != null) return clean(sk.getRemoteSocketAddress().toString());
        } catch (Throwable t) { }
        return "";
    }

    private static Socket findSocket(Object o, int depth, IdentityHashMap<Object, Boolean> seen) throws Exception {
        if (o == null || depth > 3 || seen.put(o, Boolean.TRUE) != null) return null;
        if (o instanceof Socket) return (Socket) o;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType().isArray()) continue;
                String tn = f.getType().getName();
                if (tn.startsWith("java.") && !tn.equals("java.net.Socket")) continue;
                f.setAccessible(true);
                Socket r = findSocket(f.get(o), depth + 1, seen);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static DBRemote remote() { Session s = session; return s != null && sessionWorld == curWorld ? s.remote : null; }

    private static DBRemote remoteFor(int dim) {
        final Session s = session;
        if (s == null || sessionWorld != curWorld) return null;
        return dim == UP ? s.remoteUp : s.remote;
    }

    /** dim, cx, cz, save time, byte count, bytes */
    private static void onChunk(int[] ints) {
        DBRemote r = ints.length > 0 ? remoteFor(ints[0]) : null;
        if (r == null || ints.length < 6 || ints[0] != r.dim) return;
        byte[] b = DBRemote.unpack(ints, 4);
        if (b != null) r.onChunk(ints[1], ints[2], ints[3], b);
    }

    private static void onNone(int[] ints) {
        DBRemote r = ints.length > 0 ? remoteFor(ints[0]) : null;
        if (r == null || ints.length < 3 || ints[0] != r.dim) return;
        for (int i = 1; i + 1 < ints.length; i += 2) r.onNone(ints[i], ints[i + 1]);
    }

    private static void onSame(int[] ints) {
        DBRemote r = ints.length > 0 ? remoteFor(ints[0]) : null;
        if (r == null || ints.length < 3 || ints[0] != r.dim) return;
        for (int i = 1; i + 1 < ints.length; i += 2) r.onSame(ints[i], ints[i + 1]);
    }

    /** Render thread: sends the worker's questions. */
    static void pump(Session s) {
        if (s == null) return;
        pumpOne(s.remote);
        pumpOne(s.remoteUp);
    }

    private static void pumpOne(DBRemote r) {
        if (r == null) return;
        Sender snd = sender;
        if (snd == null) return;
        int[] q = r.drain(48);      // triples: cx, cz, save time held
        if (q == null) return;
        int[] pkt = new int[q.length + 1];
        pkt[0] = r.dim;
        System.arraycopy(q, 0, pkt, 1, q.length);
        try { snd.send(T_REQUEST, pkt, new String[0]); } catch (Throwable t) { DBLog.log("[DistantBeta] request failed: " + t); }
    }
}
