package de.squadsync.network.handlers;

import de.squadsync.network.SquadManager;
import de.squadsync.network.SquadMember;
import de.squadsync.network.packet.PacketHandler;
import de.squadsync.network.packet.PacketType;
import de.squadsync.network.packet.SquadPacket;
import de.squadsync.util.ChatUtil;

import java.util.List;

public class MemberPacketHandler implements PacketHandler {

    @Override
    public void handle(SquadPacket packet, SquadManager manager) {
        List<SquadMember> members = WelcomePacketHandler.parseMembers(packet.getData());
        manager.updateMembers(members);

        PacketType type = packet.getType();
        if (type == PacketType.ROOM_STATE) {
            String room = packet.getString("room", manager.getRoomCode());
            manager.notifyRoomStateUpdated(room, members);
            return;
        }

        String name = packet.getString("name", packet.getSender() != null ? packet.getSender() : "Unbekannt");
        if (type == PacketType.MEMBER_JOIN) {
            if (manager.isAutoPartyRoom()) {
                ChatUtil.sendSuccess(name + " ist dem Squad beigetreten (Mod aktiv).");
            } else {
                ChatUtil.sendSuccess(name + " ist dem Squad beigetreten (" + members.size() + " Spieler).");
            }
        } else if (type == PacketType.MEMBER_LEAVE) {
            if (manager.isAutoPartyRoom()) {
                ChatUtil.sendInfo(name + " hat das Squad verlassen.");
            } else {
                ChatUtil.sendInfo(name + " hat das Squad verlassen (" + members.size() + " Spieler).");
            }
        }
    }
}
