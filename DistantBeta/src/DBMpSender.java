/** Sends the mod's packets through ModLoaderMp (kept out of the mod_ class so ModLoader sees only one mod in the jar). */
final class DBMpSender implements DBNet.Sender {
    private final BaseModMp mod;
    DBMpSender(BaseModMp mod) { this.mod = mod; }
    public void send(int type, int[] ints, String[] strs) {
        Packet230ModLoader p = new Packet230ModLoader();
        p.packetType = type;
        p.dataInt = ints;
        p.dataFloat = new float[0];
        p.dataString = strs;
        ModLoaderMp.SendPacket(mod, p);
    }
}
