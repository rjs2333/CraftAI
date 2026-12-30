package longlong.worksite.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.Shore;
import longlong.worksite.ShoreData;
import longlong.worksite.ShoreData.Art;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

/** Preview a local recipe before attaching it to one visible memory. */
final class ShoreWorkshop extends JournalFrame {
    private final Memory original;
    private final String identity;
    private Art draft;
    private EditBox name, note;
    private String message = "选一份配方，在这里看它动起来。";
    private CompletableFuture<String> saving;
    private boolean confirm;
    private int[] ink;
    private int ticks;

    ShoreWorkshop(ShoreScreen parent, Memory original, String identity) {
        super(parent, Component.literal("Pixelbolt  ·  配画室"), Items.BRUSH);
        this.original = original;
        this.identity = identity;
    }

    @Override protected void init() {
        layout(420, 220);
        closeKey();
        int l = x + panel / 2, w = right - l - 10;
        var art = original.art();
        String title = name == null ? art == null ? "" : art.title() : name.getValue();
        String story = note == null ? art == null ? "" : art.story() : note.getValue();
        name = field(l, y + 54, w, 48, "画名", title);
        note = field(l, y + 91, w, 400, "寄语", story);
        if (draft == null && art != null && art.recipe() != null) display(art);
        key(l, y+119, w/2-2, 18, Component.literal("试画灯塔"), false, this::sample);
        key(l+w/2+2, y+119, w-w/2-2, 18, Component.literal("粘贴配方"), false, this::paste);
        key(l, y+142, w, 18, Component.literal("复制配方"), false, () -> {
            if (draft == null) { message = "还没有可复制的配方。"; return; }
            minecraft.keyboardHandler.setClipboard(draft.recipe());
            message = "已复制，可在另一页粘贴再改。";
        });
        key(l, y+165, w, 19, Component.literal("保存配画"), true, this::save);
    }

    private EditBox field(int l, int t, int w, int limit, String label, String text) {
        var box = addRenderableWidget(new EditBox(font, l, t, w, 17, Component.literal(label)));
        box.setMaxLength(limit);
        box.setValue(text);
        box.setResponder(value -> confirm = false);
        return box;
    }

    private void sample() {
        try (var in = ShoreWorkshop.class.getResourceAsStream("/assets/longlong_worksite_observer/shore/tower.json")) {
            if (in == null) { message = "安装包缺少样画。"; return; }
            name.setValue("星潮塔");
            note.setValue("无论走到哪里，总有一盏灯替我们守着海。");
            display(ShoreRecipe.compile(name.getValue(), note.getValue(),
                    new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException | IllegalArgumentException e) { message = "样画读取失败。"; }
    }

    private void paste() {
        try {
            display(ShoreRecipe.compile(name.getValue(), note.getValue(), minecraft.keyboardHandler.getClipboard()));
        } catch (IllegalArgumentException e) {
            message = "配方不支持或超限，已保留原预览。";
        }
    }

    private void display(Art art) {
        draft = art;
        ink = draft.palette().stream().mapToInt(c -> 0xff000000 | Integer.decode(c)).toArray();
        message = "预览中  ·  " + art.animation().frames().size() + " 帧";
        confirm = false;
        ticks = 0;
    }

    private void save() {
        if (saving != null || !session.current(minecraft)) return;
        if (draft == null || name.getValue().isBlank() || note.getValue().isBlank()) {
            message = "请先选配方，填写画名和寄语。";
            return;
        }
        if (original.art() != null && !confirm) {
            confirm = true;
            message = "再次点保存，替换这一页原有的配画。";
            return;
        }
        String title = name.getValue(), story = note.getValue(), recipe = draft.recipe();
        saving = session.server().submit(() -> Shore.illustrate(session.server(), session.owner(), session.dimension(),
                identity, original, title, story, recipe));
    }

    @Override public void tick() {
        super.tick();
        ticks++;
        if (minecraft.screen != this || saving == null || !saving.isDone()) return;
        String result = saving.join();
        saving = null;
        if (result.equals("ok")) {
            onClose();
            if (minecraft.screen == parent) ((ShoreScreen)parent).refreshArt();
        } else message = switch (result) {
            case "stale" -> "这页已变化，请返回画卷重新打开。";
            case "full" -> "配方容量已满，请缩短配方。";
            default -> "请检查文字和配方。";
        };
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        paper(g);
        int l = x + panel/2;
        g.fill(x+8, y+36, l-9, y+166, NAVY);
        if (draft != null) {
            var rows = draft.at(ticks * 50L);
            int w = rows.getFirst().length(), h = rows.size();
            int scale = Math.min(9, Math.min((l-x-21)/w, 126/h));
            int left = (x+l-w*scale)/2, top = y+101-h*scale/2;
            for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
                int c = ShoreData.DIGITS.indexOf(rows.get(j).charAt(i));
                if (c >= 0) g.fill(left+i*scale, top+j*scale, left+(i+1)*scale, top+(j+1)*scale, ink[c]);
            }
        } else g.drawCenteredString(font, "试画或粘贴 JSON", (x+l)/2, y+96, GOLD);
        fit(g, Component.literal(original.title()), x+9, y+174, l-x-17, INK);
        g.drawString(font, "画名", l, y+40, INK, false);
        g.drawString(font, "寄语", l, y+77, INK, false);
        fit(g, Component.literal(message), x+9, bottom-19, panel-18, GREEN);
        super.render(g, mx, my, delta);
    }
}
