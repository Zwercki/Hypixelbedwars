package de.squadsync.hud;

import de.squadsync.bedwars.SquadTracker;
import de.squadsync.network.SquadManager;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.EnumChatFormatting;

import java.util.Arrays;
import java.util.List;

/**
 * Minimalist dark rounded HUD displaying each connected squadmate's live
 * Bedwars location, respawn countdown, or Final Kill status.
 */
public class SquadLocationHud extends HudElement {

    private static final float PADDING_X = 7.0f;
    private static final float PADDING_Y = 5.0f;
    private static final float HEADER_HEIGHT = 13.0f;
    private static final float ROW_HEIGHT = 12.0f;
    private static final float COLUMN_GAP = 14.0f;
    private static final float DOT_AREA = 8.0f;
    private static final float CORNER_RADIUS = 5.0f;

    private static final int BG_COLOR = 0xCC000000;      // #000000 @ 80% alpha
    private static final int BORDER_COLOR = 0x33FFFFFF;  // subtle thin white outline
    private static final int DIVIDER_COLOR = 0x26FFFFFF;

    private static final List<SquadTracker.DisplayEntry> DUMMY_ENTRIES = Arrays.asList(
            new SquadTracker.DisplayEntry("Alex", "Base", 0xFFAAAAAA, 0xFF55FF55, false),
            new SquadTracker.DisplayEntry("Max", "Mitte", 0xFF55FF55, 0xFF55FF55, false),
            new SquadTracker.DisplayEntry("Lukas", "Dia Links", 0xFF55FFFF, 0xFF55FF55, false),
            new SquadTracker.DisplayEntry("Jonas", "Dia Rot-Gelb", 0xFF55FFFF, 0xFF55FF55, false),
            new SquadTracker.DisplayEntry("Tim", "Tot (3s)", 0xFFFF5555, 0xFFFF5555, false),
            new SquadTracker.DisplayEntry("Paul", "Final Kill", 0xFFAA0000, 0xFFAA0000, true)
    );

    private final SquadManager squadManager;
    private final SquadTracker squadTracker;

    public SquadLocationHud(SquadManager squadManager, SquadTracker squadTracker) {
        super("squad_location", "Squad-Tracker", 0.015f, 0.22f, 1.0f, true);
        this.squadManager = squadManager;
        this.squadTracker = squadTracker;
    }

    @Override
    public boolean shouldRenderInGame() {
        return squadTracker.isInActiveMatch() && squadManager.isConnected();
    }

    private List<SquadTracker.DisplayEntry> getRows(boolean dummy) {
        if (dummy) {
            return DUMMY_ENTRIES;
        }
        List<SquadTracker.DisplayEntry> live = squadTracker.getDisplayEntries();
        return live.isEmpty() ? DUMMY_ENTRIES : live;
    }

    @Override
    public float getBaseWidth(FontRenderer font, boolean dummy) {
        List<SquadTracker.DisplayEntry> rows = getRows(dummy);
        float maxNameW = 0.0f;
        float maxStatusW = 0.0f;
        for (SquadTracker.DisplayEntry row : rows) {
            maxNameW = Math.max(maxNameW, font.getStringWidth(row.name));
            maxStatusW = Math.max(maxStatusW, font.getStringWidth(row.statusText));
        }
        float contentW = DOT_AREA + maxNameW + COLUMN_GAP + maxStatusW;
        float headerW = font.getStringWidth("SQUAD");
        return Math.max(contentW, headerW) + PADDING_X * 2.0f;
    }

    @Override
    public float getBaseHeight(FontRenderer font, boolean dummy) {
        List<SquadTracker.DisplayEntry> rows = getRows(dummy);
        return PADDING_Y * 2.0f + HEADER_HEIGHT + (rows.size() * ROW_HEIGHT);
    }

    @Override
    protected void renderContent(FontRenderer font, boolean dummy) {
        List<SquadTracker.DisplayEntry> rows = getRows(dummy);
        float width = getBaseWidth(font, dummy);
        float height = getBaseHeight(font, dummy);

        // Panel background + subtle border
        RenderUtil.drawRoundedRect(0.0f, 0.0f, width, height, CORNER_RADIUS, BG_COLOR);
        RenderUtil.drawRoundedOutline(0.0f, 0.0f, width, height, CORNER_RADIUS, 0.9f, BORDER_COLOR);

        // Header
        font.drawStringWithShadow(EnumChatFormatting.GOLD + "" + EnumChatFormatting.BOLD + "SQUAD", PADDING_X, PADDING_Y, 0xFFFFFFFF);
        RenderUtil.drawRect(PADDING_X, PADDING_Y + HEADER_HEIGHT - 3.0f, width - PADDING_X * 2.0f, 0.7f, DIVIDER_COLOR);

        // Rows
        float y = PADDING_Y + HEADER_HEIGHT;
        for (SquadTracker.DisplayEntry row : rows) {
            // Crisp status indicator dot
            RenderUtil.drawCircle(PADDING_X + 2.2f, y + 4.0f, 2.0f, row.dotColorArgb);

            // Player name (muted + strikethrough on Final Kill)
            String nameDisplay = row.strikethrough
                    ? (EnumChatFormatting.DARK_GRAY + "" + EnumChatFormatting.STRIKETHROUGH + row.name)
                    : row.name;
            font.drawStringWithShadow(nameDisplay, PADDING_X + DOT_AREA, y, row.strikethrough ? 0xFF777777 : 0xFFEEEEEE);

            // Right-aligned location / status text
            String statusDisplay = row.strikethrough
                    ? (EnumChatFormatting.STRIKETHROUGH + row.statusText)
                    : row.statusText;
            float statusW = font.getStringWidth(row.statusText);
            font.drawStringWithShadow(statusDisplay, width - PADDING_X - statusW, y, row.statusColorArgb);

            y += ROW_HEIGHT;
        }
    }
}
