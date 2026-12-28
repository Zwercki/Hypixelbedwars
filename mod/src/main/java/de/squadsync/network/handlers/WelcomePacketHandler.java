package de.squadsync.network.handlers;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.squadsync.network.SquadManager;
import de.squadsync.network.SquadMember;
import de.squadsync.network.packet.PacketHandler;
import de.squadsync.network.packet.SquadPacket;
import de.squadsync.util.ChatUtil;

import java.util.ArrayList;
import java.util.List;

public class WelcomePacketHandler implements PacketHandler {

    @Override
    public void handle(SquadPacket packet, SquadManager manager) {
        String room = packet.getString("room", manager.getRoomCode());
        List<SquadMember> members = parseMembers(packet.getData());
        manager.updateMembers(members);

        if (manager.isAutoPartyRoom()) {
            // Unobtrusive announcement is printed by PartySyncController on ROOM_STATE.
            manager.consumePendingCreateNotification();
            return;
        }

        if (manager.consumePendingCreateNotification() && room != null) {
            ChatUtil.sendRoomCreated(room);
        } else if (room != null) {
            ChatUtil.sendSuccess("Verbunden mit Raum " + room + " (" + members.size() + " Spieler).");
        }
    }

    static List<SquadMember> parseMembers(JsonObject data) {
        List<SquadMember> members = new ArrayList<SquadMember>();
        if (data == null || !data.has("members") || !data.get("members").isJsonArray()) {
            return members;
        }
        JsonArray arr = data.getAsJsonArray("members");
        for (JsonElement element : arr) {
            if (element.isJsonObject()) {
                JsonObject obj = element.getAsJsonObject();
                String name = obj.has("name") && obj.get("name").isJsonPrimitive()
                        ? obj.get("name").getAsString()
                        : "Unbekannt";
                String uuid = obj.has("uuid") && obj.get("uuid").isJsonPrimitive()
                        ? obj.get("uuid").getAsString()
                        : "";
                members.add(new SquadMember(name, uuid));
            }
        }
        return members;
    }
}
