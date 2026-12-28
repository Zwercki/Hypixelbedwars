package de.squadsync.hud;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Interactive drag-and-drop, scroll-to-scale, snapping HUD layout editor.
 * Displays dummy data so players can arrange widgets comfortably in the lobby.
 */
public class HudEditorScreen extends GuiScreen {

    private static final float SNAP_THRESHOLD = 6.0f;
    private static final float EDGE_MARGIN = 4.0f;
    private static final int BTN_RESET = 1;
    private static final int BTN_TEST_MODE = 2;
    private static final int BTN_DONE = 3;

    private final HudManager hudManager;

    private HudElement draggingElement = null;
    private float dragOffsetX = 0.0f;
    private float dragOffsetY = 0.0f;
    private int lastMouseX = 0;
    private int lastMouseY = 0;

    private Float snapLineX = null;
    private Float snapLineY = null;

    private GuiButton testModeButton;

    public HudEditorScreen(HudManager hudManager) {
        this.hudManager = hudManager;
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
        int centerX = this.width / 2;
        int y = this.height - 28;
        this.buttonList.add(new GuiButton(BTN_RESET, centerX - 155, y, 75, 20, "Reset"));
        this.testModeButton = new GuiButton(BTN_TEST_MODE, centerX - 75, y, 130, 20, getTestModeLabel());
        this.buttonList.add(this.testModeButton);
        this.buttonList.add(new GuiButton(BTN_DONE, centerX + 60, y, 75, 20, "Fertig"));
    }

    private String getTestModeLabel() {
        return "Test-HUD: " + (hudManager.isTestMode() ? "\u00A7aAN" : "\u00A77AUS");
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        if (button.id == BTN_RESET) {
            hudManager.resetAll();
        } else if (button.id == BTN_TEST_MODE) {
            hudManager.toggleTestMode();
            if (testModeButton != null) {
                testModeButton.displayString = getTestModeLabel();
            }
        } else if (button.id == BTN_DONE) {
            this.mc.displayGuiScreen(null);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.lastMouseX = mouseX;
        this.lastMouseY = mouseY;

        // Subtle dark dim (OptiFine safe, no blur shader)
        RenderUtil.drawRect(0, 0, this.width, this.height, 0x66000000);

        // Top instruction bar
        String hint = "Ziehen: Verschieben  |  Mausrad: Skalieren  |  Rechtsklick: Ein/Aus  |  ESC: Speichern";
        int hintWidth = this.fontRendererObj.getStringWidth(hint);
        RenderUtil.drawRoundedRect((this.width - hintWidth) * 0.5f - 8.0f, 8.0f, hintWidth + 16.0f, 16.0f, 4.0f, 0xCC000000);
        this.fontRendererObj.drawStringWithShadow(hint, (this.width - hintWidth) * 0.5f, 12.0f, 0xFFE0E0E0);

        // Snap guide lines
        if (snapLineX != null) {
            RenderUtil.drawRect(snapLineX - 0.5f, 0, 1.0f, this.height, 0x9955FFFF);
        }
        if (snapLineY != null) {
            RenderUtil.drawRect(0, snapLineY - 0.5f, this.width, 1.0f, 0x9955FFFF);
        }

        List<HudElement> elements = hudManager.getElements();
        for (HudElement element : elements) {
            element.renderDummy(this.fontRendererObj, this.width, this.height);

            float px = element.getPixelX(this.width, this.fontRendererObj, true);
            float py = element.getPixelY(this.height, this.fontRendererObj, true);
            float w = element.getScaledWidth(this.fontRendererObj, true);
            float h = element.getScaledHeight(this.fontRendererObj, true);

            boolean hovered = element.isMouseOver(mouseX, mouseY, this.width, this.height, this.fontRendererObj, true);
            boolean active = (element == draggingElement) || hovered;

            if (!element.isEnabled()) {
                RenderUtil.drawRoundedRect(px, py, w, h, 4.0f, 0x77000000);
                RenderUtil.drawRoundedOutline(px - 1.0f, py - 1.0f, w + 2.0f, h + 2.0f, 5.0f, 1.0f, 0x99FF5555);
                String offLabel = "\u00A7c[AUS]";
                int ow = this.fontRendererObj.getStringWidth(offLabel);
                this.fontRendererObj.drawStringWithShadow(offLabel, px + (w - ow) * 0.5f, py + (h - 8.0f) * 0.5f, 0xFFFFFFFF);
            } else if (active) {
                RenderUtil.drawRoundedOutline(px - 1.5f, py - 1.5f, w + 3.0f, h + 3.0f, 5.5f, 1.2f, 0xCC55FFFF);
                String scaleBadge = String.format(Locale.ROOT, "%.2fx", element.getScale());
                int bw = this.fontRendererObj.getStringWidth(scaleBadge);
                float bx = px;
                float by = py - 12.0f;
                if (by < 26.0f) {
                    by = py + h + 3.0f;
                }
                RenderUtil.drawRoundedRect(bx - 2.0f, by - 1.0f, bw + 4.0f, 10.0f, 2.0f, 0xCC000000);
                this.fontRendererObj.drawStringWithShadow(scaleBadge, bx, by, 0xFF55FFFF);
            }
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);

        List<HudElement> elements = hudManager.getElements();
        for (int i = elements.size() - 1; i >= 0; i--) {
            HudElement element = elements.get(i);
            if (!element.isMouseOver(mouseX, mouseY, this.width, this.height, this.fontRendererObj, true)) {
                continue;
            }
            if (mouseButton == 0) {
                this.draggingElement = element;
                this.dragOffsetX = mouseX - element.getPixelX(this.width, this.fontRendererObj, true);
                this.dragOffsetY = mouseY - element.getPixelY(this.height, this.fontRendererObj, true);
                return;
            } else if (mouseButton == 1) {
                element.setEnabled(!element.isEnabled());
                hudManager.saveConfig();
                return;
            }
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (clickedMouseButton != 0 || draggingElement == null) {
            return;
        }
        float w = draggingElement.getScaledWidth(this.fontRendererObj, true);
        float h = draggingElement.getScaledHeight(this.fontRendererObj, true);
        float rawX = mouseX - dragOffsetX;
        float rawY = mouseY - dragOffsetY;

        float snappedX = rawX;
        float snappedY = rawY;
        snapLineX = null;
        snapLineY = null;

        // X snapping: left margin, center, right margin
        float centerX = this.width * 0.5f;
        if (Math.abs(rawX - EDGE_MARGIN) <= SNAP_THRESHOLD) {
            snappedX = EDGE_MARGIN;
            snapLineX = EDGE_MARGIN;
        } else if (Math.abs((rawX + w * 0.5f) - centerX) <= SNAP_THRESHOLD) {
            snappedX = centerX - w * 0.5f;
            snapLineX = centerX;
        } else if (Math.abs((rawX + w) - (this.width - EDGE_MARGIN)) <= SNAP_THRESHOLD) {
            snappedX = this.width - EDGE_MARGIN - w;
            snapLineX = this.width - EDGE_MARGIN;
        }

        // Y snapping: top margin, center, bottom margin
        float centerY = this.height * 0.5f;
        if (Math.abs(rawY - EDGE_MARGIN) <= SNAP_THRESHOLD) {
            snappedY = EDGE_MARGIN;
            snapLineY = EDGE_MARGIN;
        } else if (Math.abs((rawY + h * 0.5f) - centerY) <= SNAP_THRESHOLD) {
            snappedY = centerY - h * 0.5f;
            snapLineY = centerY;
        } else if (Math.abs((rawY + h) - (this.height - EDGE_MARGIN)) <= SNAP_THRESHOLD) {
            snappedY = this.height - EDGE_MARGIN - h;
            snapLineY = this.height - EDGE_MARGIN;
        }

        draggingElement.setPositionFromPixels(snappedX, snappedY, this.width, this.height, this.fontRendererObj, true);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (draggingElement != null) {
            draggingElement = null;
            snapLineX = null;
            snapLineY = null;
            hudManager.saveConfig();
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        float delta = wheel > 0 ? 0.05f : -0.05f;
        List<HudElement> elements = hudManager.getElements();
        for (int i = elements.size() - 1; i >= 0; i--) {
            HudElement element = elements.get(i);
            if (element.isMouseOver(lastMouseX, lastMouseY, this.width, this.height, this.fontRendererObj, true)) {
                element.setScale(element.getScale() + delta);
                hudManager.saveConfig();
                break;
            }
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void onGuiClosed() {
        hudManager.saveConfig();
    }
}
