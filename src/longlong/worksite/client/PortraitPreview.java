package longlong.worksite.client;

import com.mojang.blaze3d.platform.NativeImage;
import longlong.worksite.PhotoSession;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

/** Only the local player opens this page. A closed preview can never commit later. */
final class PortraitPreview extends JournalFrame {
    final PhotoSession.Job job;
    private ResourceLocation preview;
    private long start;
    private boolean submitted;

    PortraitPreview(PhotoSession.Job job) {
        super(null, Component.literal("一起拍张照"), Items.SPYGLASS);
        this.job = job;
    }

    @Override protected void init() {
        job.previewOpen = true;
        key(width/2-31, height-23, 62, 17, Component.literal("取消"), false, this::onClose);
    }

    void show(NativeImage image) {
        preview = minecraft.getTextureManager().register("ourscraft_preview", new DynamicTexture(image));
    }

    boolean ready() { return start != 0 && System.nanoTime() - start >= 3_000_000_000L; }

    void submitted() { submitted = true; }

    @Override public void tick() {
        super.tick();
        if (minecraft.screen != this) return;
        if (!job.state.equals("accepted") || minecraft.options.keyUp.isDown() || minecraft.options.keyDown.isDown()
                || minecraft.options.keyLeft.isDown() || minecraft.options.keyRight.isDown()) onClose();
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        var keys = minecraft.options;
        if (keys.keyUp.matches(key, scan) || keys.keyDown.matches(key, scan) ||
                keys.keyLeft.matches(key, scan) || keys.keyRight.matches(key, scan) || keys.keyJump.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public void removed() {
        if (!submitted) job.cancelled = true;
        if (preview != null) minecraft.getTextureManager().release(preview);
        preview = null;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        String caption = "等同伴站好，一起看镜头…";
        if (preview != null) {
            if (start == 0) start = System.nanoTime();
            int w = Math.min(width-16, (height-62)*16/9);
            int h = w*9/16, l = (width-w)/2, t = (height-h)/2;
            g.fill(0,0,width,height,0xff0b2428);
            g.fill(l-3,t-3,l+w+3,t+h+3,PAPER);
            g.blit(preview,l,t,w,h,0f,0f,1,1,1,1);
            int countdown = Math.max(0, 3-(int)((System.nanoTime()-start)/1_000_000_000L));
            caption = countdown == 0 ? "留住这一刻" : "看镜头  ·  " + countdown;
        }
        g.drawCenteredString(font, caption, width/2, 10, GOLD);
        super.render(g, mx, my, tick);
    }
}
