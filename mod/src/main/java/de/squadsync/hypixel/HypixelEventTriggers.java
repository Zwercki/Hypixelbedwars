package de.squadsync.hypixel;

import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Smart, rate-limited triggers for refreshing Hypixel party info only when
 * the player changes lobby/world or receives relevant Hypixel party messages.
 */
public class HypixelEventTriggers {

    private static final String[] PARTY_KEYWORDS = {
            "joined the party",
            "has left the party",
            "left the party",
            "has been removed from the party",
            "have been kicked from the party",
            "was kicked from the party",
            "has disbanded the party",
            "the party was disbanded",
            "the party was transferred",
            "promoted",
            "demoted",
            "are not currently in a party",
            "you are not in a party",
            "you have joined",
            "the party leader",
            "party invite",
            "has left the party."
    };

    private final HypixelModApiBridge bridge;

    public HypixelEventTriggers(HypixelModApiBridge bridge) {
        this.bridge = bridge;
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (!bridge.isOnHypixel()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && event.entity != null && event.entity == mc.thePlayer) {
            bridge.requestPartyInfo(800L, false);
        }
    }

    @SubscribeEvent
    public void onChatReceived(ClientChatReceivedEvent event) {
        if (event.type != 0 || event.message == null || !bridge.isOnHypixel()) {
            return;
        }
        String raw = event.message.getUnformattedText();
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String clean = EnumChatFormatting.getTextWithoutFormattingCodes(raw);
        if (clean == null || clean.isEmpty()) {
            return;
        }
        // Ignore player chat lines to avoid spoofed triggers.
        if (clean.contains(": ")) {
            return;
        }

        String lower = clean.toLowerCase();
        if (isPartySystemMessage(lower)) {
            bridge.requestPartyInfo(400L, false);
        }
    }

    private static boolean isPartySystemMessage(String lower) {
        for (String keyword : PARTY_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
