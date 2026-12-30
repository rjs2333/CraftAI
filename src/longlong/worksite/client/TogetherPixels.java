package longlong.worksite.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import longlong.gamechat.TogetherFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** Invoked exclusively during the world render pass, before GUI layers. */
final class TogetherPixels {
    private static final int READ_FRAMEBUFFER_BINDING = 0x8CAA, PACK_BUFFER_BINDING = 0x88ED;
    private static final int PACK_ROW_LENGTH = 0x0D02, PACK_SKIP_ROWS = 0x0D03;
    private static final int PACK_SKIP_PIXELS = 0x0D04, PACK_ALIGNMENT = 0x0D05;
    private static final int RGBA = 0x1908, UNSIGNED_BYTE = 0x1401;
    private TogetherPixels() {}

    static TogetherFrame read(Minecraft mc, TogetherFrame.Crop crop) {
        RenderSystem.assertOnRenderThread();
        var target = mc.getMainRenderTarget();
        // Fail closed when a shader, capture tool or mod owns a different
        // buffer. Never switch targets, read the window, or copy a full frame.
        if (target.frameBufferId <= 0 || GlStateManager._getInteger(READ_FRAMEBUFFER_BINDING) != target.frameBufferId
                || GlStateManager._getInteger(PACK_BUFFER_BINDING) != 0
                || GlStateManager._getInteger(PACK_ROW_LENGTH) != 0
                || GlStateManager._getInteger(PACK_SKIP_ROWS) != 0
                || GlStateManager._getInteger(PACK_SKIP_PIXELS) != 0
                || GlStateManager._getInteger(PACK_ALIGNMENT) > 4)
            throw new IllegalStateException("World framebuffer unavailable");
        var buffer = ByteBuffer.allocateDirect(crop.width() * crop.height() * 4);
        RenderSystem.readPixels(crop.x(), crop.y(), crop.width(), crop.height(), RGBA, UNSIGNED_BYTE, buffer);
        return TogetherFrame.sample(crop, buffer);
    }

    static ResourceLocation preview(Minecraft mc, TogetherFrame frame) {
        var image = new NativeImage(frame.width(), frame.height(), false);
        for (int y = 0; y < frame.height(); y++) for (int x = 0; x < frame.width(); x++) {
            int rgb = frame.rgb(x, y);
            image.setPixelRGBA(x, y, 0xFF000000 | (rgb & 255) << 16 | (rgb & 0xFF00) | (rgb >> 16));
        }
        var texture = new DynamicTexture(image);
        return mc.getTextureManager().register("ourscraft_view", texture);
    }
}
