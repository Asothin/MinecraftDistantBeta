import java.util.*;
public class NetTest {
    public static void main(String[] a) throws Exception {
        DBNet.base = new java.io.File("/tmp/mcbase");
        final List<int[]> sent = new ArrayList<int[]>();
        DBNet.sender = new DBNet.Sender() { public void send(int t, int[] i, String[] s) { sent.add(new int[] {t, i.length}); } };
        Object w1 = new Object();
        if (DBNet.session(w1, 0) != null) throw new Error("answered before the server did");
        if (sent.size() != 1 || sent.get(0)[0] != 1) throw new Error("no hello sent");
        DBNet.handle(2, new int[] {1, 3, 40, -288, -1912276171}, new String[] {"271081d8-85f5-4f52-8962-e6448a493a3d"});
        DBNet.Session s = DBNet.session(w1, 0);
        System.out.println("root " + s.root + " seed " + s.hasSeed + " " + s.seed + " remote " + (s.remote != null));
        // streaming requests
        for (int i = 0; i < 300; i++) s.remote.want(i, 0);
        DBNet.pump(s);
        System.out.println("request packet ints: " + sent.get(sent.size() - 1)[1] + " (first int dim + 48 pairs = 97)");
        for (int k = 0; k < 10; k++) DBNet.pump(s);
        int total = 0; for (int[] x : sent) if (x[0] == 3) total += (x[1] - 1) / 2;
        System.out.println("requests in flight capped at " + total);
        // answers free the window
        s.remote.onNone(0, 0);
        // bad packets are ignored
        DBNet.handle(4, new int[] {0, 1}, null); DBNet.handle(2, new int[] {1}, new String[0]); DBNet.handle(2, new int[] {1, 0, 0, 0, 0}, new String[] {"../x"});
        // another world: handshake again; a server that never answers -> fallback after the wait
        Object w2 = new Object();
        if (DBNet.session(w2, -1) != null) throw new Error();
        Thread.sleep(DBNet.WAIT_MS + 300);
        DBNet.Session n = DBNet.session(w2, -1);
        System.out.println("no answer -> root " + n.root + " remote " + n.remote);
    }
}
