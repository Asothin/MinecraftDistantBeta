import java.io.*;
import java.util.*;
public class ModTest {
    static Map<Object, int[]> counts() { Map<Object, int[]> m = new IdentityHashMap<Object, int[]>(); synchronized (ModLoaderMp.sent) { for (Object[] o : ModLoaderMp.sent) { Packet230ModLoader p = (Packet230ModLoader) o[1]; if (p.packetType == 4) { int[] c = m.get(o[0]); if (c == null) m.put(o[0], c = new int[1]); c[0]++; } } } return m; }
    public static void main(String[] a) throws Exception {
        mod_DistantBetaMp m = new mod_DistantBetaMp();
        System.out.println("hasClientSide=" + m.hasClientSide() + " perSecond=" + mod_DistantBetaMp.perSecond + " perPlayer=" + mod_DistantBetaMp.perPlayer);
        dl A = new dl(), B = new dl(), C = new dl();
        Packet230ModLoader h = new Packet230ModLoader(); h.packetType = 1; h.dataInt = new int[] {2, 0};
        m.HandlePacket(h, A);
        Packet230ModLoader r = (Packet230ModLoader) ModLoaderMp.sent.get(0)[1];
        System.out.println("hello reply: ints " + Arrays.toString(r.dataInt) + " strings " + Arrays.toString(r.dataString));
        ModLoaderMp.sent.clear();
        // one request with every kind of answer: (33,2) stale stamp -> chunk, (33,2) current stamp -> same, (100,100) -> none
        Packet230ModLoader q = new Packet230ModLoader(); q.packetType = 3; q.dataInt = new int[] {0, 33, 2, 5, 33, 2, 1700000000, 100, 100, 0};
        m.HandlePacket(q, A);
        Thread.sleep(500);
        for (Object[] o : ModLoaderMp.sent) { Packet230ModLoader p = (Packet230ModLoader) o[1]; System.out.println("  reply type " + p.packetType + " " + (p.dataInt.length > 12 ? "chunk " + Arrays.toString(Arrays.copyOf(p.dataInt, 5)) : Arrays.toString(p.dataInt))); }
        ModLoaderMp.sent.clear();
        // three players ask for 30 chunks each at once
        long t0 = System.currentTimeMillis();
        for (dl p : new dl[] {A, B, C}) {
            int[] ints = new int[1 + 30 * 3]; ints[0] = 0;
            for (int i = 0; i < 30; i++) { ints[1 + i * 3] = 33; ints[2 + i * 3] = 2; ints[3 + i * 3] = 0; }
            Packet230ModLoader rq = new Packet230ModLoader(); rq.packetType = 3; rq.dataInt = ints; m.HandlePacket(rq, p);
        }
        int[] seen = new int[3]; String order = ""; int last = 0;
        while (System.currentTimeMillis() - t0 < 15000) {
            int total = 0; for (int[] c : counts().values()) total += c[0];
            if (total >= 90) break;
            Thread.sleep(20);
        }
        long took = System.currentTimeMillis() - t0;
        StringBuilder sb = new StringBuilder(); dl[] ps = {A, B, C};
        synchronized (ModLoaderMp.sent) { for (Object[] o : ModLoaderMp.sent) { Packet230ModLoader p = (Packet230ModLoader) o[1]; if (p.packetType == 4) sb.append(o[0] == A ? 'A' : o[0] == B ? 'B' : 'C'); } }
        System.out.println("90 chunks to 3 players in " + took + " ms; order " + sb);
    }
}
