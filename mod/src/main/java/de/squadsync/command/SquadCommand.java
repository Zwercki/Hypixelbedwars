package de.squadsync.command;

import de.squadsync.hud.HudManager;
import de.squadsync.hypixel.PartyInfo;
import de.squadsync.hypixel.PartySyncController;
import de.squadsync.network.SquadManager;
import de.squadsync.updater.AutoUpdater;
import de.squadsync.util.ChatUtil;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SquadCommand extends CommandBase {

    private static final String[] SUBCOMMANDS = {
            "hud", "sync", "update", "create", "join", "leave", "status", "ping", "test", "help"
    };

    private static final String[] HUD_SUBCOMMANDS = {
            "test", "reset"
    };

    private final SquadManager manager;
    private final PartySyncController partySyncController;
    private final HudManager hudManager;
    private final AutoUpdater autoUpdater;

    public SquadCommand(SquadManager manager, PartySyncController partySyncController, HudManager hudManager, AutoUpdater autoUpdater) {
        this.manager = manager;
        this.partySyncController = partySyncController;
        this.hudManager = hudManager;
        this.autoUpdater = autoUpdater;
    }

    @Override
    public String getCommandName() {
        return "squad";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/squad <hud|sync|update|create|join|leave|status|ping|test|help>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) throws CommandException {
        if (args.length == 0) {
            sendHelp();
            return;
        }

        String sub = args[0].toLowerCase();
        if ("hud".equals(sub)) {
            if (args.length >= 2) {
                String hudSub = args[1].toLowerCase();
                if ("test".equals(hudSub)) {
                    boolean active = hudManager.toggleTestMode();
                    ChatUtil.sendInfo("HUD Test-Modus: " + (active ? "\u00A7aAN" : "\u00A77AUS"));
                    return;
                } else if ("reset".equals(hudSub)) {
                    hudManager.resetAll();
                    ChatUtil.sendSuccess("HUD-Positionen & Skalierung wurden zur\u00FCckgesetzt.");
                    return;
                }
            }
            hudManager.requestOpenEditor();
        } else if ("sync".equals(sub)) {
            partySyncController.triggerManualSync();
        } else if ("update".equals(sub)) {
            autoUpdater.startSelfUpdate();
        } else if ("create".equals(sub)) {
            partySyncController.setManualMode();
            manager.createRoom();
        } else if ("join".equals(sub)) {
            if (args.length < 2) {
                ChatUtil.sendError("Nutzung: /squad join <code>");
                return;
            }
            partySyncController.setManualMode();
            manager.joinRoom(args[1]);
        } else if ("leave".equals(sub)) {
            partySyncController.onManualLeave();
        } else if ("status".equals(sub)) {
            sendStatus();
        } else if ("ping".equals(sub)) {
            manager.sendPing();
        } else if ("test".equals(sub)) {
            if (args.length < 2) {
                ChatUtil.sendError("Nutzung: /squad test <nachricht>");
                return;
            }
            String message = buildString(args, 1);
            manager.sendTestMessage(message);
        } else if ("copy".equals(sub)) {
            if (args.length < 2) {
                return;
            }
            String code = args[1].trim().toUpperCase();
            GuiScreen.setClipboardString(code);
            ChatUtil.sendSuccess("Raum-Code " + code + " in die Zwischenablage kopiert!");
        } else if ("help".equals(sub)) {
            sendHelp();
        } else {
            ChatUtil.sendError("Unbekannter Unterbefehl: " + args[0]);
            sendHelp();
        }
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args, BlockPos pos) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, Arrays.asList(SUBCOMMANDS));
        }
        if (args.length == 2 && "hud".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, Arrays.asList(HUD_SUBCOMMANDS));
        }
        return Collections.emptyList();
    }

    private void sendStatus() {
        SquadManager.ConnectionState state = manager.getState();
        String room = manager.getRoomCode();
        String mode = partySyncController.isAutoMode() ? "Auto-Party" : "Manuell";
        PartyInfo party = partySyncController.getCurrentParty();

        ChatUtil.sendRaw(new ChatComponentText(
                EnumChatFormatting.DARK_GRAY + "--- "
                        + EnumChatFormatting.GOLD + "SquadSync Status"
                        + EnumChatFormatting.DARK_GRAY + " ---"
        ));
        ChatUtil.sendRaw(new ChatComponentText(
                EnumChatFormatting.GRAY + "Modus: " + EnumChatFormatting.AQUA + mode
                        + EnumChatFormatting.DARK_GRAY + " | "
                        + EnumChatFormatting.GRAY + "Status: "
                        + (state == SquadManager.ConnectionState.CONNECTED ? EnumChatFormatting.GREEN : EnumChatFormatting.YELLOW)
                        + state.getDisplayName()
        ));

        String roomLabel = room != null ? (manager.isAutoPartyRoom() ? "Hypixel-Party" : room) : "-";
        ChatUtil.sendRaw(new ChatComponentText(
                EnumChatFormatting.GRAY + "Raum: " + EnumChatFormatting.WHITE + roomLabel
        ));

        PartySyncController.PresenceSummary summary = partySyncController.getPresenceSummary();
        List<String> withMod = summary.getConnectedWithMod();
        List<String> withoutMod = summary.getPartyWithoutMod();

        if (party != null && party.isInParty()) {
            ChatUtil.sendRaw(new ChatComponentText(
                    EnumChatFormatting.GREEN + "Verbunden (Mod aktiv) [" + withMod.size() + "]:"
            ));
            if (withMod.isEmpty()) {
                ChatUtil.sendRaw(new ChatComponentText(EnumChatFormatting.DARK_GRAY + "  - keine"));
            } else {
                for (String name : withMod) {
                    ChatUtil.sendRaw(new ChatComponentText(
                            EnumChatFormatting.GREEN + "  \u25CF " + EnumChatFormatting.WHITE + name
                    ));
                }
            }

            ChatUtil.sendRaw(new ChatComponentText(
                    EnumChatFormatting.GRAY + "In Party, aber ohne Mod [" + withoutMod.size() + "]:"
            ));
            if (withoutMod.isEmpty()) {
                ChatUtil.sendRaw(new ChatComponentText(EnumChatFormatting.DARK_GRAY + "  - keine"));
            } else {
                for (String name : withoutMod) {
                    ChatUtil.sendRaw(new ChatComponentText(
                            EnumChatFormatting.DARK_GRAY + "  \u25CB " + EnumChatFormatting.GRAY + name
                    ));
                }
            }
        } else if (!withMod.isEmpty()) {
            ChatUtil.sendRaw(new ChatComponentText(
                    EnumChatFormatting.GREEN + "Verbunden (Mod aktiv) [" + withMod.size() + "]: "
                            + EnumChatFormatting.WHITE + joinList(withMod)
            ));
        } else {
            ChatUtil.sendRaw(new ChatComponentText(EnumChatFormatting.GRAY + "Mitspieler: keine"));
        }
    }

    private void sendHelp() {
        ChatUtil.sendInfo("/squad hud - HUD-Editor \u00F6ffnen (Rechts-Shift)");
        ChatUtil.sendInfo("/squad hud test - Dummy-HUD au\u00DFerhalb einer Runde umschalten");
        ChatUtil.sendInfo("/squad sync - Hypixel-Party sofort synchronisieren");
        ChatUtil.sendInfo("/squad update - Nach Update suchen & installieren");
        ChatUtil.sendInfo("/squad status - Status & Mod-Pr\u00E4senz anzeigen");
        ChatUtil.sendInfo("/squad ping - Roundtrip-Latenz messen (ms)");
        ChatUtil.sendInfo("/squad test <nachricht> - Testnachricht senden");
        ChatUtil.sendInfo("/squad create - Manuellen Raum erstellen");
        ChatUtil.sendInfo("/squad join <code> - Manuellem Raum beitreten");
        ChatUtil.sendInfo("/squad leave - Verbindung trennen (Auto-Modus aktiv)");
    }

    private static String joinList(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
