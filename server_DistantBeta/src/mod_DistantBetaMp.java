import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * server_DistantBeta: the server half of DistantBeta's multiplayer support (put the jar in the server's mods folder; needs ModLoader and ModLoaderMp).
 * - keeps a world id in &lt;level-name&gt;/DistantBetaCache/worldid.txt;
 * - answers clients that have DistantBeta (and only them: the mod never sends anything on its own) with that id, the seed and its settings;
 * - with distantChunkStreaming=true it also sends the saved chunks of the world that those clients ask for.
 * Version() must be identical in the client's DistantBeta.jar (ModLoaderMp matches the two sides by it).
 */
public class mod_DistantBetaMp extends BaseModMp {
    static final int PROTO = 2;
    static final int T_HELLO = 1, T_HELLO_REPLY = 2, T_REQUEST = 3, T_CHUNK = 4, T_NONE = 5, T_SAME = 6;

    // config/DistantBetaServer.properties
    static boolean streaming = false;      // distantChunkStreaming
    static int maxDist = 40;               // streamMaxDistance (chunks around the player)
    static int perSecond = 100;            // streamChunksPerSecond (all players together)
    static int perPlayer = 20;             // streamPlayerChunksPerSecond (0 = no limit per player)
    static int queueMax = 4096;            // per player

    static File levelDir;
    static String worldId;
    static Long seed;
    private static boolean worldReady;
    private DBSrvWorker worker;

    static final long startedAt = System.currentTimeMillis();
    static String level = "world", address = "", configIp = "", configPort = "25565";
    static volatile String publicIp;                  // found by the lookup, null until then or if it failed
    static boolean lookupIp = false;                  // publicIpLookup (off by default)
    private static boolean hooked;

    public mod_DistantBetaMp() {
        loadConfig();
        log("loaded (distantChunkStreaming=" + streaming + ")");
        try { if (new File(readLevelName(), "level.dat").isFile()) ensureWorld(); } catch (Throwable t) { }   // an existing world: id and start note right away
    }

    public String Version() { return "DistantBeta multiplayer 1"; }

    /** The server does not require clients to have DistantBeta: players without it connect and play as usual and are never sent anything. */
    public boolean hasClientSide() { return false; }

    static void log(String s) { System.out.println("[server_DistantBeta] " + s); }

    private static void loadConfig() {
        try {
            File dir = new File("config");
            dir.mkdirs();
            File f = new File(dir, "DistantBetaServer.properties");
            Properties p = new Properties();
            if (f.isFile()) { FileInputStream in = new FileInputStream(f); try { p.load(in); } finally { in.close(); } }
            streaming = Boolean.parseBoolean(p.getProperty("distantChunkStreaming", "false").trim());
            maxDist = clamp(Integer.parseInt(p.getProperty("streamMaxDistance", "40").trim()), 2, 128);
            perSecond = clamp(Integer.parseInt(p.getProperty("streamChunksPerSecond", "100").trim()), 1, 5000);
            perPlayer = clamp(Integer.parseInt(p.getProperty("streamPlayerChunksPerSecond", "20").trim()), 0, 5000);
            lookupIp = Boolean.parseBoolean(p.getProperty("publicIpLookup", "false").trim());
            FileWriter w = new FileWriter(f);
            try {
                w.write("# server_DistantBeta settings. Only players with the DistantBeta mod are ever sent anything.\n"
                    + "# distantChunkStreaming: false = clients cache the chunks the game loads for them and generate everything else from the world seed.\n"
                    + "#   true = clients may also ask this server for saved chunks outside their view distance (builds, changes, explored terrain), read from the world folder\n"
                    + "#   (with HeightsBeta also its chunks, the blocks at y 128-255, read from <level-name>/HeightsBeta/region: only chunks that are saved there are ever sent).\n"
                    + "distantChunkStreaming=" + streaming + "\n"
                    + "# streamMaxDistance: furthest chunk (around the player) the server answers for. 40 chunks = 640 blocks (the client's radius).\n"
                    + "streamMaxDistance=" + maxDist + "\n"
                    + "# streamChunksPerSecond: most saved chunks sent per second, all players together (a chunk is a few KB to ~15 KB). Divide your upload speed by the chunk size to pick it.\n"
                    + "streamChunksPerSecond=" + perSecond + "\n"
                    + "# streamPlayerChunksPerSecond: most saved chunks sent per second to one player. 0 = no limit per player (only the ceiling above). Waiting players are served in turn.\n"
                    + "streamPlayerChunksPerSecond=" + perPlayer + "\n"
                    + "# publicIpLookup: add this server's public IP to the note in worldid.txt (asked once at start from api.ipify.org). false (default) = no IP is written anywhere; a failed lookup also leaves it out.\n"
                    + "publicIpLookup=" + lookupIp + "\n");
            } finally { w.close(); }
        } catch (Throwable t) { log("config problem, using defaults: " + t); }
    }

    /** Does this server have HeightsBeta (its mod, or the folder of its saved chunks)? Then clients that have it too may ask for its upper chunks (the blocks at y 128..255), which are read from &lt;level-name&gt;/HeightsBeta/region. */
    static boolean hbOffered() {
        try { Class.forName("HB", false, mod_DistantBetaMp.class.getClassLoader()); return true; } catch (Throwable t) { }
        return levelDir != null && new File(levelDir, "HeightsBeta").isDirectory();
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

    private static String readLevelName() {
        String lv = "world";
        try {
            File sp = new File("server.properties");
            if (sp.isFile()) {
                Properties p = new Properties();
                FileInputStream in = new FileInputStream(sp);
                try { p.load(in); } finally { in.close(); }
                lv = p.getProperty("level-name", "world").trim();
                if (lv.length() == 0) lv = "world";
                String ip = p.getProperty("server-ip", "").trim(), port = p.getProperty("server-port", "25565").trim();
                configPort = port;
            }
        } catch (Throwable t) { }
        level = lv;
        return lv;
    }

    static String stamp(long t) { return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss z").format(new Date(t)); }

    /** worldid.txt = the id and ONE note, "# <time> started|stopped ip=... level-name=...", replaced each time. */
    private static synchronized void note(String what, long when) {
        try {
            lastWhat = what; lastWhen = when;
            File idf = new File(new File(levelDir, "DistantBetaCache"), "worldid.txt");
            FileWriter w = new FileWriter(idf);
            try { w.write(worldId + "\n# " + stamp(when) + " " + what + (address.length() > 0 ? "  ip=" + address : "") + "  level-name=" + level + "\n"); } finally { w.close(); }
        } catch (Throwable t) { log("cannot write the note in worldid.txt: " + t); }
    }
    private static String lastWhat = "started";
    private static long lastWhen = startedAt;

    /** Asks for the public IP once, in the background (the note is written again when it is known). */
    private static void lookupPublicIp() {
        if (!lookupIp) return;
        Thread t = new Thread("server_DistantBeta ip") {
            public void run() {
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://api.ipify.org").openConnection();
                    c.setConnectTimeout(4000); c.setReadTimeout(4000);
                    BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()));
                    String ip;
                    try { ip = r.readLine(); } finally { r.close(); }
                    if (ip != null && ip.trim().matches("[0-9a-fA-F:.]{3,45}")) {
                        publicIp = ip.trim();
                        address = publicIp + ":" + configPort;
                        note(lastWhat, lastWhen);
                    }
                } catch (Throwable e) { log("public IP lookup failed (" + e + "): no IP is written to worldid.txt"); }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    /** Creates / reads the world id (the world folder exists by the time the first client asks). */
    private static synchronized boolean ensureWorld() {
        if (worldReady) return true;
        try {
            levelDir = new File(readLevelName());
            File cd = new File(levelDir, "DistantBetaCache");
            File idf = new File(cd, "worldid.txt");
            String id = null;
            if (idf.isFile()) {
                BufferedReader r = new BufferedReader(new FileReader(idf));
                try { String l; while (id == null && (l = r.readLine()) != null) { l = l.trim(); if (l.length() > 0 && !l.startsWith("#")) id = l; } } finally { r.close(); }
                if (id != null && !id.matches("[A-Za-z0-9_\\-]{1,64}")) id = null;
            }
            if (id == null) {
                id = UUID.randomUUID().toString();
                cd.mkdirs();
                FileWriter w = new FileWriter(idf);
                try { w.write(id + "\n"); } finally { w.close(); }
                log("new world id " + id + " (" + idf + ")");
            }
            worldId = id;
            worldReady = true;
            note("started", startedAt);
            lookupPublicIp();
            if (!hooked) {
                hooked = true;
                Runtime.getRuntime().addShutdownHook(new Thread("server_DistantBeta stop note") {
                    public void run() { note("stopped", System.currentTimeMillis()); }
                });
            }
            return true;
        } catch (Throwable t) { log("cannot read or create the world id: " + t); return false; }
    }

    public void HandlePacket(Packet230ModLoader p, dl player) {
        try {
            if (p == null || !ensureWorld()) return;
            if (p.packetType == T_HELLO) {
                if (p.dataInt == null || p.dataInt.length < 1 || p.dataInt[0] != PROTO) return;       // a client of another version: ignored, it falls back by itself
                if (seed == null) seed = DBSrvChunks.readSeed(new File(levelDir, "level.dat"));
                final long sd = seed != null ? seed.longValue() : 0L;
                int flags = (streaming ? 1 : 0) | (seed != null ? 2 : 0) | (streaming && hbOffered() ? 4 : 0);      // 4: HeightsBeta chunks can be asked for too (dimension 1); clients of other versions ignore the flag
                send(this, player, T_HELLO_REPLY, new int[] {PROTO, flags, maxDist, (int) (sd >> 32), (int) sd}, new String[] {worldId, level});
            } else if (p.packetType == T_REQUEST) {
                if (!streaming || p.dataInt == null || p.dataInt.length < 4) return;
                if (worker == null) { worker = new DBSrvWorker(this); worker.start(); }
                worker.add(player, p.dataInt);
            }
        } catch (Throwable t) { log("packet failed: " + t); }
    }

    static void send(BaseModMp mod, dl player, int type, int[] ints, String[] strs) {
        Packet230ModLoader p = new Packet230ModLoader();
        p.packetType = type;
        p.dataInt = ints;
        p.dataFloat = new float[0];
        p.dataString = strs;
        ModLoaderMp.SendPacketTo(mod, player, p);
    }
}
