package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** One trip to the local server, optionally followed by redemption of its one-use review. */
final class JournalExchange extends JournalFrame {
    private final String route;
    private final JournalAction.Target target;
    private final ItemStack paper;
    private final List<Component> body = new ArrayList<>();
    private final List<FormattedCharSequence> lines = new ArrayList<>();
    private List<JournalTranscript.Choice> links = List.of();
    private JournalAction.Review review;
    private Component reviewedTitle;
    private boolean busy = true, submitted, success, copied;
    private int scroll, rows, shortcuts, first, stop, compass;
    private Key up, down, approval;
    private int revision;

    private JournalExchange(Screen from, String route, JournalAction.Target target, ItemStack paper) {
        super(from, JournalLabels.label(route), route.startsWith("paper") || route.equals("@paper")
                ? Items.PAPER : Items.WRITABLE_BOOK);
        this.route = route;
        this.target = target;
        this.paper = paper;
    }

    static void send(Screen from, String route, JournalAction.Target target, int slot, Item sample) {
        var mc = Minecraft.getInstance();
        var page = new JournalExchange(from, route, target, null);
        if (page.session == null) return;
        mc.setScreen(page);
        if (mc.screen != page) return;
        var s = page.session;
        var request = new JournalAction.Request(route, target, slot, sample);
        page.waitFor(s.server().submit(() -> JournalAction.begin(s.server(), s.owner(), s.dimension(), request)));
    }

    static void readPaper(ItemStack item) {
        var mc = Minecraft.getInstance();
        var page = new JournalExchange(null, "@paper", null, item);
        if (page.session == null) return;
        mc.setScreen(page);
        if (mc.screen != page) return;
        var s = page.session;
        page.waitFor(s.server().submit(() -> JournalAction.readPaper(s.server(), s.owner(), s.dimension(), item)));
    }

    @Override public Component getTitle() {
        return reviewedTitle == null ? super.getTitle() : reviewedTitle;
    }

    Screen origin() {
        if (parent instanceof JournalForm form && (submitted || review == null && success)) return form.parent;
        return parent;
    }

    private void waitFor(CompletableFuture<? extends JournalAction.Answer> future) {
        int current = ++revision;
        future.whenComplete((answer, failure) -> minecraft.execute(() -> {
            if (current != revision || minecraft.screen != this || !session.current(minecraft)) {
                if (answer instanceof JournalAction.Review stale) discard(stale);
                return;
            }
            if (paper != null && !ItemStack.matches(paper, minecraft.player.getMainHandItem())) {
                minecraft.player.displayClientMessage(ui("changed"), true);
                minecraft.setScreen(null);
                return;
            }
            busy = false;
            scroll = first = 0;
            body.clear();
            if (failure != null || answer == null) {
                body.add(ui("unavailable"));
            } else if (answer instanceof JournalAction.Review question) {
                review = question;
                reviewedTitle = question.title();
                body.addAll(question.details());
            } else if (answer instanceof JournalAction.Result result) {
                success = result.ok();
                if (result.view() != null) {
                    JournalController.present(result.view());
                    if (minecraft.screen != this) return;
                }
                var text = new JournalTranscript(route, result);
                body.addAll(text.lines);
                links = text.choices();
                if (result.estimate() != null) {
                    result.estimate().thenAccept(estimate -> minecraft.execute(() -> {
                        if (revision != current || minecraft.screen != this || !session.current(minecraft)) return;
                        body.clear();
                        body.add(Component.literal(estimate.getString()));
                        links = List.of();
                        scroll = first = 0;
                        rebuildWidgets();
                    }));
                }
            }
            rebuildWidgets();
        }));
    }

    private void confirm() {
        var pending = review;
        if (pending == null || busy || !session.current(minecraft) || minecraft.screen != this) return;
        busy = submitted = true;
        review = null;
        body.clear();
        rebuildWidgets();
        waitFor(session.server().submit(() -> JournalAction.confirm(
                session.server(), session.owner(), session.dimension(), pending.ticket())));
    }

    private void discard(JournalAction.Review old) {
        session.server().execute(() -> JournalAction.cancel(session.server(),old.ticket()));
    }

    @Override public void removed() {
        revision++;
        if (review != null) {
            discard(review);
            review = null;
        }
    }

    @Override public void onClose() {
        minecraft.setScreen(session.current(minecraft) ? origin() : null);
    }

    private boolean irreversible() {
        return review != null && review.losesCommission()
                || route.startsWith("journey forget ") || route.startsWith("skill forget ")
                || route.equals("lookout off")
                || route.equals("base revoke") || route.equals("disconnect") || route.equals("relay undo");
    }

    private void step(int offset) {
        scroll = Math.clamp((long) scroll + offset, 0, Math.max(0,lines.size()-rows));
        up.active = scroll > 0;
        down.active = scroll + rows < lines.size();
        if (approval != null && !down.active) approval.active = true;
    }

    @Override protected void init() {
        int count = Math.min(4, links.size()-first);
        shortcuts = count <= 0 ? 0 : count <= 2 ? 1 : 2;
        boolean diagram = review != null && (route.equals("base road") || route.equals("base annex"));
        int reserved = (shortcuts + (diagram ? 1 : 0)) * 23;
        lines.clear();
        int wrap = Math.min(388, width - 12) - 49;
        for (var line : body) lines.addAll(font.split(line, wrap));
        layout(388, busy ? 108 : Math.min(254, 98 + reserved + 12 * Math.max(3, lines.size())));
        closeKey();
        approval = null;
        if (busy) return;
        int foot = bottom-31;
        stop = foot - reserved - 5;
        rows = Math.max(1,(stop - (y+54))/12);
        if (review != null) scroll = 0;
        up = key(right-28,y+53,19,19,Component.literal("↑"),false,() -> step(-rows));
        down = key(right-28,stop-22,19,19,Component.literal("↓"),false,() -> step(rows));
        up.visible = down.visible = lines.size()>rows;
        key(x+10,foot,71,21,ui(review == null ? "back" : "cancel"),false,this::onClose);
        if (review != null) {
            if (target != null)
                key(x+86,foot,75,21,ui("retarget"),false,() -> JournalMarker.begin(parent,route));
            String choice = review.losesCommission() ? "break_promise" : irreversible() ? "sure" : "confirm";
            approval = key(right-127,foot,117,21,ui(choice),true,this::confirm);
            approval.warn = irreversible();
            approval.active = false;
        } else {
            if (links.size()>4) {
                key(x+86,foot,65,21,ui("others"),false,() -> {
                    first = first+4<links.size() ? first+4 : 0;
                    rebuildWidgets();
                });
            }
            if (target != null && !success)
                key(right-138,foot,62,21,ui("retarget"),false,() -> JournalMarker.begin(parent,route));
            key(right-71,foot,61,21,ui("tab"),false,() -> JournalController.visit(this,"@desk"));
            int half = (panel-22)/2;
            for (int i=0; i<count; i++) {
                var link = links.get(first+i);
                boolean stopLink = link.route().equals("base stop") || link.route().equals("shop close");
                var button = key(x+10+(i%2)*(half+3),foot-23*(shortcuts-i/2),count == 1 ? panel-20 : half-1,20,
                        link.label(),i==0 && !stopLink,() -> follow(link));
                button.setTooltip(Tooltip.create(link.label()));
            }
        }
        step(0);
    }

    private void follow(JournalTranscript.Choice link) {
        if (link.copy() == null) JournalController.visit(this,link.route());
        else {
            minecraft.keyboardHandler.setClipboard(link.copy());
            copied = true;
        }
    }

    @Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical) {
        if (busy || vertical == 0) return false;
        step(vertical > 0 ? -2 : 2);
        return true;
    }

    @Override public void tick() {
        super.tick();
        if (minecraft.screen != this) return;
        if (paper != null && !ItemStack.matches(paper,minecraft.player.getMainHandItem())) minecraft.setScreen(null);
        if (review != null && ++compass % 5 == 0) JournalMarker.outline(minecraft,target,route);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float time) {
        paper(g);
        if (busy) {
            center(g,font,ui("reading"),x,y+28,panel,bottom-y-28,MUTED);
        } else {
            var band = ui(copied ? "copied" : review != null ? approval.active ? "before" : "read_more"
                    : success ? "result" : "refused");
            int color = review != null || success ? GREEN : RED;
            g.fill(x+10,y+34,right-10,y+49,0xFFF5E0B4);
            g.fill(x+10,y+34,x+12,y+49,color);
            fit(g,band,x+17,y+37,panel-31,color);
            for (int i=0; i<rows && scroll+i<lines.size(); i++)
                g.drawString(font,lines.get(scroll+i),x+13,y+56+i*12,INK,false);
            if (review != null && route.equals("base road")) {
                int row = bottom-57;
                for (int i=0; i<7; i++) {
                    int l = x+panel/2-70+20*i;
                    g.fill(l,row,l+18,row+18,i%3==0 ? 0xFFFFCE72 : 0xFFE6D1AA);
                    if (i%3==0) g.renderItem(Items.TORCH.getDefaultInstance(),l+1,row+1);
                    else center(g,font,Component.literal(String.valueOf(i+1)),l,row,18,18,MUTED);
                }
            } else if (review != null && route.equals("base annex"))
                center(g,font,ui("arch"),x,bottom-59,panel,22,GREEN);
        }
        super.render(g,mx,my,time);
    }
}
