package de.squadsync.util;

import de.squadsync.SquadSyncConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

public final class ChatUtil {

    private ChatUtil() {
    }

    public static void sendInfo(String message) {
        sendRaw(new ChatComponentText(SquadSyncConstants.CHAT_PREFIX + EnumChatFormatting.GRAY + message));
    }

    public static void sendSuccess(String message) {
        sendRaw(new ChatComponentText(SquadSyncConstants.CHAT_PREFIX + EnumChatFormatting.GREEN + message));
    }

    public static void sendError(String message) {
        sendRaw(new ChatComponentText(SquadSyncConstants.CHAT_PREFIX + EnumChatFormatting.RED + message));
    }

    public static void sendAutoPartyConnected(int withMod, int total) {
        sendRaw(new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "["
                        + EnumChatFormatting.AQUA + "Squad"
                        + EnumChatFormatting.DARK_GRAY + "] "
                        + EnumChatFormatting.GREEN + "Verbunden mit Party "
                        + EnumChatFormatting.GRAY + "("
                        + EnumChatFormatting.GREEN + withMod
                        + EnumChatFormatting.GRAY + "/"
                        + EnumChatFormatting.WHITE + total
                        + EnumChatFormatting.GRAY + " mit Mod)"
        ));
    }

    public static void sendSquadMessage(String sender, String message) {
        IChatComponent component = new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "["
                        + EnumChatFormatting.AQUA + "Squad"
                        + EnumChatFormatting.DARK_GRAY + "] "
                        + EnumChatFormatting.YELLOW + sender
                        + EnumChatFormatting.DARK_GRAY + ": "
                        + EnumChatFormatting.WHITE + message
        );
        sendRaw(component);
    }

    public static void sendRoomCreated(String roomCode) {
        IChatComponent prefix = new ChatComponentText(
                SquadSyncConstants.CHAT_PREFIX + EnumChatFormatting.GREEN + "Raum erstellt: "
        );

        IChatComponent codePart = new ChatComponentText(
                EnumChatFormatting.GOLD + "" + EnumChatFormatting.BOLD + roomCode
        );
        ChatStyle codeStyle = new ChatStyle()
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/squad copy " + roomCode))
                .setChatHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText(EnumChatFormatting.YELLOW + "Klicken, um " + roomCode + " zu kopieren")
                ));
        codePart.setChatStyle(codeStyle);

        IChatComponent space = new ChatComponentText(" ");

        IChatComponent copyButton = new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "[" + EnumChatFormatting.AQUA + "Kopieren" + EnumChatFormatting.DARK_GRAY + "]"
        );
        ChatStyle copyStyle = new ChatStyle()
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/squad copy " + roomCode))
                .setChatHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText(EnumChatFormatting.GRAY + "Kopiert " + roomCode)
                ));
        copyButton.setChatStyle(copyStyle);

        prefix.appendSibling(codePart);
        prefix.appendSibling(space);
        prefix.appendSibling(copyButton);
        sendRaw(prefix);
    }

    public static void sendRaw(final IChatComponent component) {
        final Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                if (mc.thePlayer != null) {
                    mc.thePlayer.addChatMessage(component);
                }
            }
        };
        if (mc.isCallingFromMinecraftThread()) {
            task.run();
        } else {
            mc.addScheduledTask(task);
        }
    }
}
