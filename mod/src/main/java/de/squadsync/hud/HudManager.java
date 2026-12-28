package de.squadsync.hud;

import de.squadsync.config.SquadSyncConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Central registry, renderer, keybind listener, and config coordinator for all HUD widgets.
 */
public class HudManager {

    private final SquadSyncConfig config;
    private final List<HudElement> elements = new ArrayList<HudElement>();
    private final KeyBinding openEditorKey;

    private volatile boolean testMode = false;
    private volatile boolean pendingOpenEditor = false;

    public HudManager(SquadSyncConfig config) {
        this.config = config;
        this.config.load();
        this.openEditorKey = new KeyBinding("SquadSync HUD-Editor", Keyboard.KEY_RSHIFT, "SquadSync");
        ClientRegistry.registerKeyBinding(this.openEditorKey);
    }

    public void register(HudElement element) {
        if (element == null) {
            return;
        }
        SquadSyncConfig.HudConfigEntry saved = config.getHudEntry(element.getId());
        if (saved != null) {
            element.setRelPosition(saved.relX, saved.relY);
            element.setScale(saved.scale);
            element.setEnabled(saved.enabled);
        }
        elements.add(element);
    }

    public List<HudElement> getElements() {
        return Collections.unmodifiableList(elements);
    }

    public boolean isTestMode() {
        return testMode;
    }

    public boolean toggleTestMode() {
        this.testMode = !this.testMode;
        return this.testMode;
    }

    public void setTestMode(boolean enabled) {
        this.testMode = enabled;
    }

    public void requestOpenEditor() {
        this.pendingOpenEditor = true;
    }

    public void saveConfig() {
        for (HudElement element : elements) {
            config.setHudEntry(element.getId(), element.getRelX(), element.getRelY(), element.getScale(), element.isEnabled());
        }
        config.save();
    }

    public void resetAll() {
        for (HudElement element : elements) {
            element.resetToDefault();
        }
        saveConfig();
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.currentScreen != null) {
            return;
        }
        if (openEditorKey.isPressed()) {
            mc.displayGuiScreen(new HudEditorScreen(this));
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (pendingOpenEditor) {
            pendingOpenEditor = false;
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && !(mc.currentScreen instanceof HudEditorScreen)) {
                mc.displayGuiScreen(new HudEditorScreen(this));
            }
        }
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.gameSettings.showDebugInfo || mc.currentScreen instanceof HudEditorScreen) {
            return;
        }
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }

        ScaledResolution res = event.resolution != null ? event.resolution : new ScaledResolution(mc);
        int screenW = res.getScaledWidth();
        int screenH = res.getScaledHeight();

        for (HudElement element : elements) {
            if (!element.isEnabled()) {
                continue;
            }
            boolean inGame = element.shouldRenderInGame();
            if (inGame || testMode) {
                element.render(mc.fontRendererObj, screenW, screenH, !inGame && testMode);
            }
        }
    }
}
