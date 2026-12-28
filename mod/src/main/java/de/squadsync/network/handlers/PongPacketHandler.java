package de.squadsync.network.handlers;

import de.squadsync.network.SquadManager;
import de.squadsync.network.packet.PacketHandler;
import de.squadsync.network.packet.SquadPacket;
import de.squadsync.util.ChatUtil;

public class PongPacketHandler implements PacketHandler {

    @Override
    public void handle(SquadPacket packet, SquadManager manager) {
        long clientTime = packet.getLong("clientTime", packet.getTs());
        long rtt = Math.max(0L, System.currentTimeMillis() - clientTime);
        ChatUtil.sendSuccess("Ping: " + rtt + " ms");
    }
}
