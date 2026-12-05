package io.github.harryhello.creativebackpack.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

/** Group opacity for complete item models, including their overlapping faces and translucent parts. */
final class FadedItemLayer implements AutoCloseable {
    // Multiply both RGB and alpha in the composite pass, since the layer is premultiplied.
    private static final float OPACITY = 0.45f;
    private TextureTarget target;

    void render(GuiGraphics gui, int x, int y, int width, int height, Runnable drawItems) {
        gui.flush();
        var window = Minecraft.getInstance().getWindow();
        double guiScale = window.getGuiScale();
        int framebufferW = window.getWidth(), framebufferH = window.getHeight();
        // The hosted catalog can be translated and uniformly scaled by its container.
        var pose = gui.pose().last().pose();
        float sx = pose.m00(), sy = pose.m11(), tx = pose.m30(), ty = pose.m31();
        int left = Math.max(0, (int) Math.floor((x * sx + tx) * guiScale));
        int top = Math.max(0, (int) Math.floor((y * sy + ty) * guiScale));
        int right = Math.min(framebufferW, (int) Math.ceil(((x + width) * sx + tx) * guiScale));
        int bottom = Math.min(framebufferH, (int) Math.ceil(((y + height) * sy + ty) * guiScale));
        if (right <= left || bottom <= top) return;

        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            try {
                ensureTarget(right - left, bottom - top);
                target.clear(Minecraft.ON_OSX);
                target.bindWrite(false);
                // Keep vanilla item projection and lighting. Shift the framebuffer viewport
                // instead so that only the catalog rectangle needs color and depth storage.
                RenderSystem.viewport(-left, bottom - framebufferH, framebufferW, framebufferH);
                drawItems.run();
                gui.flush();
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
            }
        }
        composite(gui, ((float) (left / guiScale) - tx) / sx, ((float) (top / guiScale) - ty) / sy,
            ((float) (right / guiScale) - tx) / sx, ((float) (bottom / guiScale) - ty) / sy);
    }

    private void ensureTarget(int width, int height) {
        if (target == null || target.width != width || target.height != height) {
            close();
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            target.setClearColor(0f, 0f, 0f, 0f);
        }
    }

    private void composite(GuiGraphics gui, float x1, float y1, float x2, float y2) {
        var shader = RenderSystem.getShader();
        int texture = RenderSystem.getShaderTexture(0);
        float[] color = RenderSystem.getShaderColor().clone();
        boolean blending = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderColor(OPACITY, OPACITY, OPACITY, OPACITY);
            RenderSystem.setShaderTexture(0, target.getColorTextureId());
            var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            var matrix = gui.pose().last().pose();
            quad.addVertex(matrix, x1, y1, 0).setUv(0, 1);
            quad.addVertex(matrix, x1, y2, 0).setUv(0, 0);
            quad.addVertex(matrix, x2, y2, 0).setUv(1, 0);
            quad.addVertex(matrix, x2, y1, 0).setUv(1, 1);
            BufferUploader.drawWithShader(quad.buildOrThrow());
        } finally {
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.defaultBlendFunc();
            if (!blending) RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest();
        }
    }

    @Override public void close() {
        if (target == null) return;
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        target.destroyBuffers();
        target = null;
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
    }
}
