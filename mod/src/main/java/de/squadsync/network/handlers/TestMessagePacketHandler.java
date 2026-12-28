package de.squadsync.network.handlers;

import de.squadsync.network.SquadManager;
import de.squadsync.network.packet.PacketHandler;
import de.squadsync.network.packet.SquadPacket;
import de.squadsync.util.ChatUtil;

public class TestMessagePacketHandler implements PacketHandler {

    @Override
    public void handle(SquadPacket packet, SquadManager manager) {
        String sender = packet.getSender() != null ? packet.getSender() : "Unbekannt";
        String message = packet.getString("message", "");
        ChatUtil.sendSquadMessage(sender, message);
    }
}
