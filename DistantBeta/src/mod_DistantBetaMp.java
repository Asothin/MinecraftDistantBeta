/**
 * DistantBeta multiplayer link: needs ModLoaderMp on the client. Its only jobs are to send and receive the mod's packets;
 * everything else is in DBNet / DBRemote (plain Java), so single player and servers without the mod work as before.
 * Version() must be identical in server_DistantBeta.jar (ModLoaderMp matches the two sides by it).
 */
public class mod_DistantBetaMp extends BaseModMp {
    public mod_DistantBetaMp() {
        DBNet.sender = new DBMpSender(this);
        DBLog.log("[DistantBeta] multiplayer link loaded");
    }

    public String Version() { return "DistantBeta multiplayer 1"; }

    public void HandlePacket(Packet230ModLoader p) {
        if (p != null) DBNet.handle(p.packetType, p.dataInt, p.dataString);
    }
}
