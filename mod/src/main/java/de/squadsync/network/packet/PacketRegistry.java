package de.squadsync.network.packet;

import de.squadsync.network.SquadManager;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class PacketRegistry {

    private final Map<PacketType, CopyOnWriteArrayList<PacketHandler>> handlers =
            new ConcurrentHashMap<PacketType, CopyOnWriteArrayList<PacketHandler>>();

    public void register(PacketType type, PacketHandler handler) {
        if (type == null || handler == null) {
            return;
        }
        CopyOnWriteArrayList<PacketHandler> list = handlers.get(type);
        if (list == null) {
            CopyOnWriteArrayList<PacketHandler> created = new CopyOnWriteArrayList<PacketHandler>();
            CopyOnWriteArrayList<PacketHandler> existing = handlers.putIfAbsent(type, created);
            list = existing != null ? existing : created;
        }
        list.add(handler);
    }

    public void unregister(PacketType type, PacketHandler handler) {
        if (type == null || handler == null) {
            return;
        }
        List<PacketHandler> list = handlers.get(type);
        if (list != null) {
            list.remove(handler);
        }
    }

    public void dispatch(SquadPacket packet, SquadManager manager) {
        if (packet == null || packet.getType() == null) {
            return;
        }
        List<PacketHandler> list = handlers.get(packet.getType());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (PacketHandler handler : list) {
            try {
                handler.handle(packet, manager);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
}
