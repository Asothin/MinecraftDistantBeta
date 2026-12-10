import java.util.*;
public class ModLoaderMp {
    public static final List<Object[]> sent = Collections.synchronizedList(new ArrayList<Object[]>());
    public static void SendPacketTo(BaseModMp m, dl player, Packet230ModLoader p) { p.modId = m.getId(); sent.add(new Object[] {player, p}); }
}
