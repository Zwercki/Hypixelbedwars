package de.squadsync.hud;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

/**
 * Pure OpenGL / GlStateManager 2D drawing utilities.
 * Fully compatible with OptiFine (no custom shaders or fullscreen blur).
 */
public final class RenderUtil {

    private static final int CORNER_SEGMENTS = 8;

    private RenderUtil() {
    }

    public static void drawRect(float x, float y, float width, float height, int argb) {
        float x1 = Math.min(x, x + width);
        float y1 = Math.min(y, y + height);
        float x2 = Math.max(x, x + width);
        float y2 = Math.max(y, y + height);

        float a = ((argb >> 24) & 0xFF) / 255.0f;
        float r = ((argb >> 16) & 0xFF) / 255.0f;
        float g = ((argb >> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;

        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.color(r, g, b, a);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION);
        wr.pos(x1, y2, 0.0).endVertex();
        wr.pos(x2, y2, 0.0).endVertex();
        wr.pos(x2, y1, 0.0).endVertex();
        wr.pos(x1, y1, 0.0).endVertex();
        tessellator.draw();

        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    public static void drawRoundedRect(float x, float y, float width, float height, float radius, int argb) {
        float r = clampRadius(width, height, radius);
        if (r <= 0.0f) {
            drawRect(x, y, width, height, argb);
            return;
        }

        float a = ((argb >> 24) & 0xFF) / 255.0f;
        float red = ((argb >> 16) & 0xFF) / 255.0f;
        float green = ((argb >> 8) & 0xFF) / 255.0f;
        float blue = (argb & 0xFF) / 255.0f;

        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.color(red, green, blue, a);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLE_FAN, DefaultVertexFormats.POSITION);
        wr.pos(x + width * 0.5f, y + height * 0.5f, 0.0).endVertex();
        addRoundedPerimeter(wr, x, y, width, height, r, true);
        tessellator.draw();

        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    public static void drawRoundedOutline(float x, float y, float width, float height, float radius, float lineWidth, int argb) {
        float r = clampRadius(width, height, radius);

        float a = ((argb >> 24) & 0xFF) / 255.0f;
        float red = ((argb >> 16) & 0xFF) / 255.0f;
        float green = ((argb >> 8) & 0xFF) / 255.0f;
        float blue = (argb & 0xFF) / 255.0f;

        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(lineWidth);
        GlStateManager.color(red, green, blue, a);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION);
        addRoundedPerimeter(wr, x, y, width, height, r, false);
        tessellator.draw();

        GL11.glLineWidth(1.0f);
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    public static void drawCircle(float cx, float cy, float radius, int argb) {
        float a = ((argb >> 24) & 0xFF) / 255.0f;
        float red = ((argb >> 16) & 0xFF) / 255.0f;
        float green = ((argb >> 8) & 0xFF) / 255.0f;
        float blue = (argb & 0xFF) / 255.0f;

        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.color(red, green, blue, a);

        int segments = 16;
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLE_FAN, DefaultVertexFormats.POSITION);
        wr.pos(cx, cy, 0.0).endVertex();
        for (int i = 0; i <= segments; i++) {
            double angle = (Math.PI * 2.0 * i) / segments;
            wr.pos(cx + Math.cos(angle) * radius, cy + Math.sin(angle) * radius, 0.0).endVertex();
        }
        tessellator.draw();

        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    private static float clampRadius(float width, float height, float radius) {
        float maxRadius = Math.min(width, height) * 0.5f;
        return Math.max(0.0f, Math.min(radius, maxRadius));
    }

    private static void addRoundedPerimeter(WorldRenderer wr, float x, float y, float width, float height, float r, boolean closeLoop) {
        float right = x + width;
        float bottom = y + height;

        // Top-right corner: -90° to 0°
        addArc(wr, right - r, y + r, r, -90.0, 0.0);
        // Bottom-right corner: 0° to 90°
        addArc(wr, right - r, bottom - r, r, 0.0, 90.0);
        // Bottom-left corner: 90° to 180°
        addArc(wr, x + r, bottom - r, r, 90.0, 180.0);
        // Top-left corner: 180° to 270°
        addArc(wr, x + r, y + r, r, 180.0, 270.0);

        if (closeLoop) {
            wr.pos(right - r, y, 0.0).endVertex();
        }
    }

    private static void addArc(WorldRenderer wr, float cx, float cy, float r, double startDeg, double endDeg) {
        for (int i = 0; i <= CORNER_SEGMENTS; i++) {
            double deg = startDeg + ((endDeg - startDeg) * i) / CORNER_SEGMENTS;
            double rad = Math.toRadians(deg);
            wr.pos(cx + Math.cos(rad) * r, cy + Math.sin(rad) * r, 0.0).endVertex();
        }
    }
}
