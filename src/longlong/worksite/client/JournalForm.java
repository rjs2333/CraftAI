package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalItems;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Edits a player's choices, never an executable command line. */
final class JournalForm extends JournalFrame {
    private final String original;
    private JournalAction.Target target;
    private final List<Quantity> quantities = new ArrayList<>();
    private String field, note = "";
    private int length;
    private boolean pickSample, requireSlot;
    private int slot = -1;
    private Item product;
    private Supplier<String> value;
    private Key next;
    private EditBox input;
    private Component explanation;
    private int firstControl;

    static boolean offer(Screen parent, String route, JournalAction.Target target) {
        // A receipt reopens the existing shift. Only an explicit number edits its limit.
        if (route.equals("base open")) return false;
        var form = new JournalForm(parent, route, target);
        if (form.value == null) return false;
        Minecraft.getInstance().setScreen(form);
        return true;
    }

    private JournalForm(Screen parent, String route, JournalAction.Target target) {
        super(parent, JournalLabels.name(route), Items.WRITABLE_BOOK);
        original = route;
        this.target = target;
        String[] w = route.split(" ", 5);
        var key = JournalLabels.key(route);
        explanation = hint(route);
        switch (key) {
            case "base.goods" -> {
                selectInitial(null, true);
                var price = number("price", 1, 64, suggestedPrice(product));
                var keep = number("reserve", 0, 1728, integer(w, 3, 3));
                value = () -> "base goods " + price.value + " " + keep.value;
            }
            case "shop.hand", "shop.open" -> {
                boolean preset = key.equals("shop.open") && w.length >= 3;
                selectInitial(preset ? BuiltInRegistries.ITEM.get(ResourceLocation.parse(w[2])) : null, !preset);
                var keep = number("reserve", 0, 36000000, integer(w, preset ? 3 : 2, 3));
                value = () -> "shop open " + BuiltInRegistries.ITEM.getKey(product) + " " + keep.value;
            }
            case "base.depart", "base.depart.trade", "base.open" -> {
                boolean opening = key.equals("base.open");
                var count = number("trades", 1, 16, integer(w, 2, opening ? 2 : 1));
                explanation = ui(opening ? "now" : "away");
                value = () -> (opening ? "base open " : "base depart ") + count.value
                        + (key.equals("base.depart.trade") ? " trade" : "");
            }
            case "base.order" -> quantity("base order", "amount", 1, 256, integer(w, 2, 8));
            case "base.ideas.allow" -> quantity("base ideas allow", "budget", 1, 3, integer(w, 3, 1));
            case "pantry.hand", "pantry.chest.hand" -> quantity(key.equals("pantry.hand") ? "pantry hand" :
                    "pantry chest hand", "amount", 1, 256, 1);
            case "relay.record" -> quantity("relay record", "page", 1, 8, integer(w, 2, 1));
            case "crew.invite" -> {
                var row = number("row", 0, Integer.MAX_VALUE, integer(w, 2, 0));
                explanation = ui("auto_offer");
                value = () -> row.valid() && row.amount() == 0 ? "crew invite" : "crew invite " + row.value;
            }
            case "relay.start.blind" -> write("relay start blind", "theme", 24, ui("station").getString());
            case "relay.finish" -> write("relay finish", "name", 24, "");
            case "relay.blueprint.import", "relay.blueprint.export" -> write("relay blueprint " + w[2], "file", 32, "");
            case "journey.remember" -> write("journey remember", "memory", 160, "");
            case "journey.open", "journey.move", "journey.forget", "journey.quiz", "journey.seal", "journey.keep" -> {
                if (w.length >= 3 && !w[1].equals("quiz") && !w[1].equals("keep")
                        && !w[1].equals("seal") && !w[1].equals("forget")) break;
                if (w.length == 4 && w[1].equals("forget") && w[3].equals("confirm")) break;
                boolean stop = w[1].equals("keep");
                var page = number(stop ? "stop" : "page", 1, stop ? 24 : 32, integer(w, 2, 1));
                if (w[1].equals("quiz") || w[1].equals("seal") || stop) field(w[1], 160, "");
                value = () -> "journey " + w[1] + " " + page.value
                        + (w[1].equals("forget") ? " confirm" : field != null ? " " + note.strip() : "");
            }
            case "skill.show", "skill.review", "skill.revise", "skill.counter", "skill.restore", "skill.forget",
                    "skill.demo", "skill.exam", "skill.finish", "skill.cancel", "skill.export" -> {
                var page = number("page", 1, 16, integer(w, 2, 1));
                var exception = w[1].equals("restore") ? number("exception", 1, 4, 1) : null;
                if (w[1].equals("counter") || w[1].equals("revise")) field("reason", 96, "");
                boolean burn = w[1].equals("demo") || w[1].equals("exam");
                if (burn) explanation = JournalAction.text("coal");
                value = () -> "skill " + w[1] + " " + page.value + (exception != null ? " " + exception.value
                        : field != null ? " " + note.strip() : burn ? " coal" : "");
            }
            case "skill.import" -> write("skill import", "card", 512, "");
            default -> {
                if (key.startsWith("skill.teach."))
                    write("skill teach " + w[2], "reason", 96, ui("reason." + w[2]).getString());
            }
        }
    }

    private static int integer(String[] words, int index, int fallback) {
        if (index >= words.length || !words[index].matches("[0-9]{1,10}")) return fallback;
        long value = Long.parseLong(words[index]);
        return value > Integer.MAX_VALUE ? fallback : (int) value;
    }

    private Quantity number(String key, int min, int max, int initial) {
        var q = new Quantity(key, min, max, initial);
        quantities.add(q);
        return q;
    }

    private void quantity(String prefix, String key, int min, int max, int initial) {
        var q = number(key, min, max, initial);
        value = () -> prefix + " " + q.value;
    }

    private void field(String label, int max, String initial) {
        field = label;
        length = max;
        note = initial;
        explanation = ui("rule." + label);
    }

    private void write(String prefix, String label, int max, String initial) {
        field(label, max, initial);
        value = () -> prefix + " " + note.strip();
    }

    private static int suggestedPrice(Item item) {
        return item == Items.STICK ? 32 : item == Items.IRON_INGOT ? 4 : 24;
    }

    private void selectInitial(Item preset, boolean require) {
        pickSample = true;
        requireSlot = require;
        var inventory = Minecraft.getInstance().player.getInventory();
        if (preset != null && preset != Items.AIR) product = preset;
        else if (suitable(inventory.getSelected())) {
            slot = inventory.selected;
            product = inventory.getSelected().getItem();
        }
        explanation = ui(require ? "sample_hint" : "catalog_hint");
    }

    private boolean suitable(ItemStack stack) {
        return !stack.isEmpty() && stack.getComponentsPatch().isEmpty() && !stack.is(JournalItems.JOURNAL.get())
                && !stack.is(JournalItems.FISH_MARKER.get()) && (!original.startsWith("base ") || !stack.is(Items.EMERALD));
    }

    private void select(int index, Item item) {
        slot = index;
        product = item;
        if (original.startsWith("base ")) quantities.getFirst().value = String.valueOf(suggestedPrice(product));
        minecraft.setScreen(this);
    }

    void retarget(JournalAction.Target nextTarget) {
        target = nextTarget;
        minecraft.setScreen(this);
    }

    private final class Quantity {
        final String key;
        final int min, max;
        String value;
        EditBox box;
        Key less, more;
        Quantity(String key, int min, int max, int initial) {
            this.key = key;
            this.min = min;
            this.max = max;
            value = String.valueOf(initial);
        }
        long amount() { return value.isEmpty() ? min : Long.parseLong(value); }
        boolean valid() { return !value.isEmpty() && amount() >= min && amount() <= max; }

        void mount(int top) {
            var label = ui(key);
            int left = right - 134;
            box = new EditBox(font, left+27, top+1, 70, 18, label);
            box.setMaxLength(String.valueOf(max).length());
            box.setFilter(v -> v.matches("[0-9]*"));
            box.setValue(value);
            addRenderableWidget(box);
            less = JournalForm.this.key(left,top,22,20,Component.literal("−"),false,() -> change(-1));
            more = JournalForm.this.key(left+102,top,22,20,Component.literal("+"),false,() -> change(1));
            box.setResponder(v -> { value = v; sync(); });
        }
        void change(int delta) {
            int step = hasShiftDown() && max > 16 ? 10 : 1;
            box.setValue(String.valueOf(Math.clamp(amount() + delta * step, min, max)));
        }
        void update() {
            less.active = amount() > min;
            more.active = amount() < max || value.isEmpty();
            box.setTextColor(valid() ? 0xFFFFFFFF : 0xFFFF947D);
        }
    }

    @Override protected void init() {
        layout(370, 236);
        closeKey();
        firstControl = y + 60;
        if (pickSample) {
            var pick = key(x+12, firstControl, panel-24, 25,
                    product == null ? ui("pick_sample") : ui("sample", product.getDescription()), false,
                    () -> minecraft.setScreen(new Samples(this)));
            if (product != null) pick.icon = product.getDefaultInstance();
            firstControl += 32;
        }
        int row = firstControl;
        for (var q : quantities) { q.mount(row); row+=27; }
        if (field != null) {
            input = new EditBox(font, x+14, row+15, panel-28, 20, ui("field."+field));
            input.setMaxLength(length);
            input.setValue(note);
            input.setResponder(v -> { note = v; sync(); });
            addRenderableWidget(input);
            setInitialFocus(input);
        }
        key(x+12,bottom-31,72,21,ui("cancel"),false,this::onClose);
        if (target != null)
            key(x+89,bottom-31,78,21,ui("retarget"),false,() -> JournalMarker.begin(this,original));
        next = key(right-119,bottom-31,107,21,ui("next"),true,this::next);
        sync();
    }

    private Component error() {
        if (pickSample && (product == null || requireSlot && slot < 0)) return ui("need_sample");
        for (var q : quantities) if (!q.valid()) return ui("range",q.min,q.max);
        if (field != null) {
            String s = note.strip();
            if (s.isEmpty()) return ui("required");
            if (field.equals("quiz") && s.codePointCount(0,s.length()) < 2) return ui("range",2,80);
            if (field.equals("file") && !s.matches("[a-z0-9][a-z0-9_-]{0,31}")) return ui("rule.file");
            if (field.equals("reason") && s.codePointCount(0,s.length())>48) return ui("range",1,48);
            if ((field.equals("memory") || field.equals("keep") || field.equals("seal") || field.equals("quiz"))
                    && s.codePointCount(0,s.length())>80) return ui("range",1,80);
        }
        return null;
    }

    private void sync() {
        if (next == null) return;
        for (var q : quantities) q.update();
        next.active = error() == null;
    }

    private void next() {
        if (minecraft.screen != this || !session.current(minecraft) || error() != null) return;
        JournalExchange.send(this,value.get(),target,slot,slot < 0 ? null : product);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float time) {
        paper(g);
        int line = y+35;
        for (var l : font.split(explanation,panel-24)) {
            if (line + 9 > y+58) break;
            g.drawString(font,l,x+12,line,MUTED,false);
            line+=11;
        }
        int row = firstControl;
        for (var q : quantities) {
            fit(g,ui(q.key),x+13,row+5,panel-150,INK);
            row+=27;
        }
        if (field != null) fit(g,ui("field."+field),x+12,row,panel-24,GREEN);
        var invalid = error();
        var status = invalid != null ? invalid : target != null && target.block() != null
                ? ui("at", target.block().toShortString()) : ui("not_yet");
        g.fill(x+10,bottom-56,right-10,bottom-38,0xFFF5E3BB);
        fit(g,status,x+15,bottom-51,panel-30,invalid!=null?RED:GREEN);
        super.render(g,mx,my,time);
    }

    /** Read-only copy of the player's own 36 slots. No native inventory clicks or stack moves. */
    private static final class Samples extends JournalFrame {
        private final JournalForm editor;
        Samples(JournalForm editor) {
            super(editor, ui("pick_sample"), Items.CHEST);
            this.editor = editor;
        }
        @Override protected void init() {
            layout(336,219);
            closeKey();
            int step = Math.min(32,(panel-20)/9);
            int start = x + (panel-9*step)/2;
            var bag = minecraft.player.getInventory().items;
            for (int i=0;i<36;i++) {
                int slot = (i+9)%36;
                var sample = bag.get(slot).copy();
                var button = key(start+(i%9)*step,y+49+(i/9)*27+(i>=27?4:0),step-2,25,Component.empty(),
                        editor.slot == slot, () -> editor.select(slot, sample.getItem()));
                button.icon = sample;
                button.active = editor.suitable(sample);
                if (!sample.isEmpty()) {
                    var name = ui("stack",sample.getHoverName(),sample.getCount());
                    button.setTooltip(Tooltip.create(button.active ? name : ui("not_sample",name)));
                }
            }
            key(x+10,bottom-28,76,20,ui("back"),false,this::onClose);
        }
        @Override public void render(GuiGraphics g,int mx,int my,float time) {
            paper(g);
            fit(g,ui("bag_top"),x+12,y+35,panel-24,GREEN);
            fit(g,ui("sample_help"),x+12,bottom-44,panel-24,MUTED);
            super.render(g,mx,my,time);
        }
    }
}
