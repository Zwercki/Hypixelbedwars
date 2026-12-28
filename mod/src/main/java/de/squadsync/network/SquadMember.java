package de.squadsync.network;

import de.squadsync.util.UuidUtil;

/**
 * Immutable representation of a client currently connected to a SquadSync room.
 */
public final class SquadMember {

    private final String name;
    private final String uuid;

    public SquadMember(String name, String uuid) {
        this.name = name != null ? name : "Unbekannt";
        this.uuid = UuidUtil.normalize(uuid);
    }

    public String getName() {
        return name;
    }

    public String getUuid() {
        return uuid;
    }

    @Override
    public String toString() {
        return name;
    }
}
