package de.squadsync.hypixel;

import de.squadsync.network.SquadManager;
import de.squadsync.network.SquadMember;
import de.squadsync.util.ChatUtil;
import de.squadsync.util.UuidUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Coordinates Hypixel party detection, automatic SquadSync room matching,
 * manual room overrides, and party-vs-mod presence categorization.
 */
public class PartySyncController implements HypixelModApiBridge.Listener {

    public static final class PresenceSummary {
        private final List<String> connectedWithMod;
        private final List<String> partyWithoutMod;

        public PresenceSummary(List<String> connectedWithMod, List<String> partyWithoutMod) {
            this.connectedWithMod = connectedWithMod;
            this.partyWithoutMod = partyWithoutMod;
        }

        public List<String> getConnectedWithMod() {
            return connectedWithMod;
        }

        public List<String> getPartyWithoutMod() {
            return partyWithoutMod;
        }
    }

    private final SquadManager squadManager;
    private final PlayerNameResolver nameResolver;
    private HypixelModApiBridge bridge;

    private volatile boolean autoMode = true;
    private volatile boolean manualSyncPending = false;
    private volatile PartyInfo currentParty = PartyInfo.notInParty();
    private volatile String lastAnnouncedAutoRoom = null;

    public PartySyncController(SquadManager squadManager, PlayerNameResolver nameResolver) {
        this.squadManager = squadManager;
        this.nameResolver = nameResolver;
    }

    public void attachBridge(HypixelModApiBridge bridge) {
        this.bridge = bridge;
    }

    public boolean isAutoMode() {
        return autoMode;
    }

    public PartyInfo getCurrentParty() {
        return currentParty;
    }

    public void setManualMode() {
        this.autoMode = false;
        this.manualSyncPending = false;
        this.lastAnnouncedAutoRoom = null;
    }

    public void onManualLeave() {
        this.autoMode = true;
        this.manualSyncPending = false;
        this.lastAnnouncedAutoRoom = null;
        squadManager.leaveRoom();
    }

    public void triggerManualSync() {
        this.autoMode = true;
        if (bridge == null || !bridge.isOnHypixel()) {
            ChatUtil.sendError("Du bist aktuell nicht mit Hypixel verbunden.");
            return;
        }
        this.manualSyncPending = true;
        if (!squadManager.isConnected() || !squadManager.isAutoPartyRoom()) {
            this.lastAnnouncedAutoRoom = null;
        }
        ChatUtil.sendInfo("Synchronisiere Hypixel-Party...");
        bridge.requestPartyInfo(0L, true);
    }

    @Override
    public void onHypixelConnected() {
        if (autoMode && bridge != null) {
            bridge.requestPartyInfo(1000L, false);
        }
    }

    @Override
    public void onServerDisconnected() {
        this.currentParty = PartyInfo.notInParty();
        this.lastAnnouncedAutoRoom = null;
        this.manualSyncPending = false;
        if (squadManager.isAutoPartyRoom()) {
            squadManager.leaveRoomSilent();
        }
    }

    @Override
    public void onPartyInfoReceived(PartyInfo info) {
        this.currentParty = info;
        if (info.isInParty()) {
            nameResolver.prefetchMissing(info.getMemberUuids(), squadManager.getConnectedMembersByUuid());
        }

        if (!autoMode) {
            return;
        }

        if (!info.isInParty() || info.getLeaderUuid() == null) {
            if (squadManager.isAutoPartyRoom() && squadManager.getRoomCode() != null) {
                squadManager.leaveRoomSilent();
                this.lastAnnouncedAutoRoom = null;
                ChatUtil.sendInfo("Party verlassen \u2013 Squad-Verbindung getrennt.");
            } else if (manualSyncPending) {
                ChatUtil.sendInfo("Du bist aktuell in keiner Hypixel-Party.");
            }
            this.manualSyncPending = false;
            return;
        }

        String targetRoom = UuidUtil.toPartyRoomId(info.getLeaderUuid());
        String currentRoom = squadManager.getRoomCode();
        SquadManager.ConnectionState state = squadManager.getState();

        boolean alreadyInTarget = squadManager.isAutoPartyRoom()
                && targetRoom.equalsIgnoreCase(currentRoom)
                && state != SquadManager.ConnectionState.DISCONNECTED;

        if (alreadyInTarget) {
            if (manualSyncPending && state == SquadManager.ConnectionState.CONNECTED) {
                announceAutoParty(squadManager.getMembers());
                this.manualSyncPending = false;
            }
            return;
        }

        this.lastAnnouncedAutoRoom = null;
        squadManager.joinAutoPartyRoom(targetRoom);
    }

    @Override
    public void onPartyInfoError(int errorId) {
        if (manualSyncPending) {
            ChatUtil.sendError("Konnte Hypixel-Party nicht abfragen (Code " + errorId + ").");
            manualSyncPending = false;
        }
    }

    public void onRoomStateUpdated(String room, List<SquadMember> connected) {
        if (connected != null) {
            for (SquadMember member : connected) {
                nameResolver.remember(member.getUuid(), member.getName());
            }
        }

        if (!squadManager.isAutoPartyRoom()) {
            return;
        }
        String activeRoom = squadManager.getRoomCode();
        if (activeRoom == null || !activeRoom.equalsIgnoreCase(room)) {
            return;
        }

        if (!activeRoom.equalsIgnoreCase(lastAnnouncedAutoRoom)) {
            this.lastAnnouncedAutoRoom = activeRoom;
            announceAutoParty(connected != null ? connected : Collections.<SquadMember>emptyList());
        }
        this.manualSyncPending = false;
    }

    public PresenceSummary getPresenceSummary() {
        PartyInfo party = this.currentParty;
        Map<String, SquadMember> connectedByUuid = squadManager.getConnectedMembersByUuid();
        List<SquadMember> connectedList = squadManager.getMembers();

        if (party == null || !party.isInParty()) {
            List<String> connected = new ArrayList<String>();
            for (SquadMember m : connectedList) {
                connected.add(m.getName());
            }
            return new PresenceSummary(connected, Collections.<String>emptyList());
        }

        List<String> withMod = new ArrayList<String>();
        List<String> withoutMod = new ArrayList<String>();

        for (Map.Entry<String, PartyInfo.PartyRole> entry : party.getMembers().entrySet()) {
            String uuid = entry.getKey();
            PartyInfo.PartyRole role = entry.getValue();
            String displayName = nameResolver.resolveDisplayName(uuid, connectedByUuid);
            if (role == PartyInfo.PartyRole.LEADER) {
                displayName = displayName + " [Leader]";
            }

            if (connectedByUuid.containsKey(uuid)) {
                withMod.add(displayName);
            } else {
                withoutMod.add(displayName);
            }
        }

        return new PresenceSummary(withMod, withoutMod);
    }

    private void announceAutoParty(List<SquadMember> connected) {
        PartyInfo party = this.currentParty;
        if (party != null && party.isInParty()) {
            Map<String, SquadMember> byUuid = squadManager.getConnectedMembersByUuid();
            int withMod = 0;
            for (String uuid : party.getMemberUuids()) {
                if (byUuid.containsKey(uuid)) {
                    withMod++;
                }
            }
            ChatUtil.sendAutoPartyConnected(withMod, party.getMemberCount());
        } else {
            int count = connected != null ? connected.size() : 0;
            ChatUtil.sendAutoPartyConnected(count, count);
        }
    }
}
