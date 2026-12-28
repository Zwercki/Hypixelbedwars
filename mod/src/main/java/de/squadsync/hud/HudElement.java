package de.squadsync.hud;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;

/**
 * Reusable base class for all draggable, scalable SquadSync HUD elements.
 * Future widgets (e.g. Team-Chest Tracker) simply extend this class and register in HudManager.
 */
public abstract class HudElement {

    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 2.0f;

    private final String id;
    private final String displayName;
    private final float defaultRelX;
    private final float defaultRelY;
    private final float defaultScale;
    private final boolean defaultEnabled;

    private float relX;
    private float relY;
    private float scale;
    private boolean enabled;

    protected HudElement(String id, String displayName, float defaultRelX, float defaultRelY, float defaultScale, boolean defaultEnabled) {
        this.id = id;
        this.displayName = displayName;
        this.defaultRelX = defaultRelX;
        this.defaultRelY = defaultRelY;
        this.defaultScale = clampScale(defaultScale);
        this.defaultEnabled = defaultEnabled;

        this.relX = defaultRelX;
        this.relY = defaultRelY;
        this.scale = this.defaultScale;
        this.enabled = defaultEnabled;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public float getRelX() {
        return relX;
    }

    public float getRelY() {
        return relY;
    }

    public float getScale() {
        return scale;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setRelPosition(float relX, float relY) {
        this.relX = clamp(relX, 0.0f, 1.0f);
        this.relY = clamp(relY, 0.0f, 1.0f);
    }

    public void setScale(float scale) {
        this.scale = clampScale(scale);
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void resetToDefault() {
        this.relX = defaultRelX;
        this.relY = defaultRelY;
        this.scale = defaultScale;
        this.enabled = defaultEnabled;
    }

    public abstract float getBaseWidth(FontRenderer font, boolean dummy);

    public abstract float getBaseHeight(FontRenderer font, boolean dummy);

    public abstract boolean shouldRenderInGame();

    protected abstract void renderContent(FontRenderer font, boolean dummy);

    public float getScaledWidth(FontRenderer font, boolean dummy) {
        return getBaseWidth(font, dummy) * scale;
    }

    public float getScaledHeight(FontRenderer font, boolean dummy) {
        return getBaseHeight(font, dummy) * scale;
    }

    public float getPixelX(int screenW, FontRenderer font, boolean dummy) {
        float w = getScaledWidth(font, dummy);
        float maxX = Math.max(0.0f, screenW - w);
        return clamp(relX * screenW, 0.0f, maxX);
    }

    public float getPixelY(int screenH, FontRenderer font, boolean dummy) {
        float h = getScaledHeight(font, dummy);
        float maxY = Math.max(0.0f, screenH - h);
        return clamp(relY * screenH, 0.0f, maxY);
    }

    public void setPositionFromPixels(float px, float py, int screenW, int screenH, FontRenderer font, boolean dummy) {
        float w = getScaledWidth(font, dummy);
        float h = getScaledHeight(font, dummy);
        float clampedX = clamp(px, 0.0f, Math.max(0.0f, screenW - w));
        float clampedY = clamp(py, 0.0f, Math.max(0.0f, screenH - h));
        this.relX = screenW > 0 ? clampedX / screenW : 0.0f;
        this.relY = screenH > 0 ? clampedY / screenH : 0.0f;
    }

    public boolean isMouseOver(int mx, int my, int screenW, int screenH, FontRenderer font, boolean dummy) {
        float px = getPixelX(screenW, font, dummy);
        float py = getPixelY(screenH, font, dummy);
        float w = getScaledWidth(font, dummy);
        float h = getScaledHeight(font, dummy);
        return mx >= px && mx <= px + w && my >= py && my <= py + h;
    }

    public void render(FontRenderer font, int screenW, int screenH, boolean dummy) {
        float px = getPixelX(screenW, font, dummy);
        float py = getPixelY(screenH, font, dummy);

        GlStateManager.pushMatrix();
        GlStateManager.translate(px, py, 0.0f);
        GlStateManager.scale(scale, scale, 1.0f);
        renderContent(font, dummy);
        GlStateManager.popMatrix();
    }

    public void renderDummy(FontRenderer font, int screenW, int screenH) {
        render(font, screenW, screenH, true);
    }

    public static float clampScale(float value) {
        return clamp(value, MIN_SCALE, MAX_SCALE);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
