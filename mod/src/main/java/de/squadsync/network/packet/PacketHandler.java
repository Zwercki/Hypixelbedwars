package de.squadsync.network.packet;

import de.squadsync.network.SquadManager;

@FunctionalInterface
public interface PacketHandler {
    void handle(SquadPacket packet, SquadManager manager);
}
