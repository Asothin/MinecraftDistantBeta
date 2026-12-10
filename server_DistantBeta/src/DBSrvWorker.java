import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/**
 * Answers the clients' questions about saved chunks outside the server thread. Each player has a queue; the queues are served in turn,
 * one chunk (as the world file stores it, still compressed) per player per round, so many players asking at once share the connection.
 * Questions that need no chunk ("never saved", "your copy is current") are answered at once, in batches, and cost almost nothing.
 * Limits: streamPlayerChunksPerSecond per player (0 = none) and streamChunksPerSecond for everyone together.
 */
final class DBSrvWorker extends Thread {
    private static final class PQ {
        dl player;
        final ArrayDeque<int[]> q = new ArrayDeque<int[]>();     // {dim, cx, cz, save time the client holds}; dim 1 = the HeightsBeta chunks (the blocks at y 128..255) of the Overworld
        double tokens;
        long last;
    }

    private final BaseModMp mod;
    private final LinkedBlockingQueue<Object[]> incoming = new LinkedBlockingQueue<Object[]>();
    private final ArrayList<PQ> players = new ArrayList<PQ>();
    private final IdentityHashMap<Object, PQ> byPlayer = new IdentityHashMap<Object, PQ>();
    private int turn;

    DBSrvWorker(BaseModMp m) { super("server_DistantBeta"); mod = m; setDaemon(true); }

    /** Server thread: a client's questions, {dim, cx, cz, stamp, cx, cz, stamp ...}. */
    void add(dl player, int[] ints) {
        if (ints.length >= 4 && (ints[0] == 0 || ints[0] == -1 || ints[0] == 1 && mod_DistantBetaMp.hbOffered())) incoming.add(new Object[] {player, ints});
    }

    private static double cap() { return Math.max(1, mod_DistantBetaMp.perPlayer); }

    private void intake(Object[] m) {
        PQ pq = byPlayer.get(m[0]);
        if (pq == null) {
            pq = new PQ();
            pq.player = (dl) m[0]; pq.tokens = cap(); pq.last = System.nanoTime();
            byPlayer.put(m[0], pq);
            players.add(pq);
        }
        final int[] a = (int[]) m[1];
        for (int i = 1; i + 2 < a.length && pq.q.size() < mod_DistantBetaMp.queueMax; i += 3) pq.q.add(new int[] {a[0], a[i], a[i + 1], a[i + 2]});
    }

    private void flush(PQ pq, int type, int dim, int[] list, int n) {
        for (int i = 0; i < n; i += 32) {
            final int m = Math.min(32, n - i);
            int[] pk = new int[1 + m * 2];
            pk[0] = dim;
            System.arraycopy(list, i * 2, pk, 1, m * 2);
            mod_DistantBetaMp.send(mod, pq.player, type, pk, new String[0]);
        }
    }

    public void run() {
        long next = System.nanoTime();
        final long step = 1000000000L / Math.max(1, mod_DistantBetaMp.perSecond);
        while (true) {
            try {
                if (players.isEmpty()) intake(incoming.take());
                Object[] m;
                while ((m = incoming.poll()) != null) intake(m);
                boolean progressed = false, waiting = false;
                final int n = players.size();
                final PQ[] round = players.toArray(new PQ[n]);
                for (int k = 0; k < n; k++) {
                    final PQ pq = round[(turn + k) % n];
                    final long now = System.nanoTime();
                    if (mod_DistantBetaMp.perPlayer > 0) pq.tokens = Math.min(cap(), pq.tokens + (now - pq.last) * mod_DistantBetaMp.perPlayer / 1e9);
                    pq.last = now;
                    // answers that need no chunk, per dimension (a batch holds one)
                    int[] none = new int[1024], same = new int[1024];
                    int nn = 0, ns = 0, dimN = 0, dimS = 0, cheap = 0;
                    boolean sent = false;
                    while (!pq.q.isEmpty() && cheap < 512) {
                        final int[] it = pq.q.peek();
                        final boolean up = it[0] == 1;                       // HeightsBeta: saved in <level-name>/HeightsBeta/region, in region files only
                        final File dimDir = it[0] == -1 ? new File(mod_DistantBetaMp.levelDir, "DIM-1") : up ? new File(mod_DistantBetaMp.levelDir, "HeightsBeta") : mod_DistantBetaMp.levelDir;
                        final int stamp = up ? DBRegion.stampRegion(dimDir, it[1], it[2]) : DBRegion.stamp(dimDir, it[1], it[2]);
                        if (stamp < 0 || stamp == it[3]) {
                            pq.q.poll(); cheap++; progressed = true;
                            if (stamp < 0) {
                                if (nn > 0 && dimN != it[0] || nn == 512) { flush(pq, mod_DistantBetaMp.T_NONE, dimN, none, nn); nn = 0; }
                                dimN = it[0]; none[nn * 2] = it[1]; none[nn * 2 + 1] = it[2]; nn++;
                            } else {
                                if (ns > 0 && dimS != it[0] || ns == 512) { flush(pq, mod_DistantBetaMp.T_SAME, dimS, same, ns); ns = 0; }
                                dimS = it[0]; same[ns * 2] = it[1]; same[ns * 2 + 1] = it[2]; ns++;
                            }
                            continue;
                        }
                        if (mod_DistantBetaMp.perPlayer > 0 && pq.tokens < 1) { waiting = true; break; }
                        pq.q.poll();
                        byte[] raw = null;
                        try { raw = up ? DBRegion.readRawRegion(dimDir, it[1], it[2]) : DBRegion.readRaw(dimDir, it[1], it[2]); } catch (Throwable t) { }
                        if (raw == null || raw.length > 250000) {          // unreadable, or too big for a packet: the client generates it
                            if (nn > 0 && dimN != it[0] || nn == 512) { flush(pq, mod_DistantBetaMp.T_NONE, dimN, none, nn); nn = 0; }
                            dimN = it[0]; none[nn * 2] = it[1]; none[nn * 2 + 1] = it[2]; nn++;
                            continue;
                        }
                        // dimension, cx, cz, save time, byte count, the bytes (4 per int)
                        final int[] pk = new int[5 + ((raw.length + 3) >> 2)];
                        pk[0] = it[0]; pk[1] = it[1]; pk[2] = it[2]; pk[3] = stamp; pk[4] = raw.length;
                        for (int i = 0; i < raw.length; i++) pk[5 + (i >> 2)] |= (raw[i] & 255) << (24 - ((i & 3) << 3));
                        mod_DistantBetaMp.send(mod, pq.player, mod_DistantBetaMp.T_CHUNK, pk, new String[0]);
                        if (mod_DistantBetaMp.perPlayer > 0) pq.tokens -= 1;
                        progressed = true;
                        sent = true;
                        break;                                          // one chunk per player per round
                    }
                    if (nn > 0) flush(pq, mod_DistantBetaMp.T_NONE, dimN, none, nn);
                    if (ns > 0) flush(pq, mod_DistantBetaMp.T_SAME, dimS, same, ns);
                    if (sent) {                                          // the ceiling for everyone together
                        next += step;
                        final long wait = next - System.nanoTime();
                        if (wait > 0) Thread.sleep(wait / 1000000L, (int) (wait % 1000000L));
                        else if (wait < -1000000000L) next = System.nanoTime();
                    }
                }
                turn++;
                for (Iterator<PQ> it = players.iterator(); it.hasNext(); ) {
                    PQ pq = it.next();
                    if (pq.q.isEmpty()) { it.remove(); byPlayer.remove(pq.player); }
                }
                if (!progressed && waiting) Thread.sleep(5);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                mod_DistantBetaMp.log("worker: " + t);
            }
        }
    }
}
