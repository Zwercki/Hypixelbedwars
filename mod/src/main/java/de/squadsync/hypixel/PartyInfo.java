package de.squadsync.hypixel;

import de.squadsync.util.UuidUtil;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Immutable snapshot of the player's current Hypixel party from hypixel:party_info.
 */
public final class PartyInfo {

    public enum PartyRole {
        LEADER,
        MOD,
        MEMBER;

        public static PartyRole fromId(int id) {
            if (id == 0) {
                return LEADER;
            }
            if (id == 1) {
                return MOD;
            }
            return MEMBER;
        }
    }

    private final boolean inParty;
    private final String leaderUuid;
    private final Map<String, PartyRole> members;
    private final long receivedAt;

    public PartyInfo(boolean inParty, String leaderUuid, Map<String, PartyRole> rawMembers) {
        this.inParty = inParty;
        this.receivedAt = System.currentTimeMillis();

        if (!inParty || rawMembers == null || rawMembers.isEmpty()) {
            this.leaderUuid = null;
            this.members = Collections.emptyMap();
            return;
        }

        Map<String, PartyRole> normalized = new LinkedHashMap<String, PartyRole>();
        String detectedLeader = UuidUtil.normalize(leaderUuid);
        for (Map.Entry<String, PartyRole> entry : rawMembers.entrySet()) {
            String key = UuidUtil.normalize(entry.getKey());
            if (key.isEmpty()) {
                continue;
            }
            PartyRole role = entry.getValue() != null ? entry.getValue() : PartyRole.MEMBER;
            normalized.put(key, role);
            if (role == PartyRole.LEADER && detectedLeader.isEmpty()) {
                detectedLeader = key;
            }
        }
        this.leaderUuid = detectedLeader.isEmpty() ? null : detectedLeader;
        this.members = Collections.unmodifiableMap(normalized);
    }

    public static PartyInfo notInParty() {
        return new PartyInfo(false, null, Collections.<String, PartyRole>emptyMap());
    }

    public boolean isInParty() {
        return inParty;
    }

    public String getLeaderUuid() {
        return leaderUuid;
    }

    public Map<String, PartyRole> getMembers() {
        return members;
    }

    public Set<String> getMemberUuids() {
        return members.keySet();
    }

    public int getMemberCount() {
        return members.size();
    }

    public PartyRole getRole(String uuid) {
        return members.get(UuidUtil.normalize(uuid));
    }

    public long getReceivedAt() {
        return receivedAt;
    }
}
