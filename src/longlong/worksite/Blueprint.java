package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import static longlong.worksite.BlueprintReview.*;
import static longlong.worksite.BuildRelayPlan.*;
import static longlong.worksite.WorkshopCommands.message;

/** Server-owned, read-only workbench attached to the relay's single live session. */
final class Blueprint {
    record Frame(BlueprintPlan plan, Report report) {}
    record Page(MinecraftServer server, UUID owner, ResourceKey<Level> dimension, Component title, Frame frame,
                int ticket, boolean creative, boolean relayDraft, List<Supply> supplies) {}
    static final AtomicReference<Page> OPEN = new AtomicReference<>();
    static java.util.function.Consumer<Page> journalView;

    final BuildRelaySite site;
    final BlueprintPlan plan;
    private final List<Cell> volume;
    private final Component title;
    private BlueprintReview review;
    private Frame frame;
    private int opened;

    private Blueprint(BuildRelaySite site, BlueprintPlan plan, Component title, int ticket) {
        this.site = site;
        this.plan = plan;
        this.title = title;
        this.volume = plan.volume();
        preview(ticket);
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("blueprint").executes(c -> BuildRelay.blueprint(c, "status"));
        for (var verb : List.of("porch", "status", "view", "refresh", "cancel"))
            root.then(Commands.literal(verb).executes(c -> BuildRelay.blueprint(c, verb)));
        for (var verb : List.of("import", "export"))
            root.then(Commands.literal(verb).then(Commands.argument("name", StringArgumentType.word())
                    .executes(c -> BuildRelay.blueprint(c, verb))));
        for (var verb : List.of("approve", "check"))
            root.then(Commands.literal(verb).then(Commands.argument("ticket", IntegerArgumentType.integer(1))
                    .executes(c -> BuildRelay.blueprint(c, verb))));
        return root;
    }

    static int menu(ServerPlayer p) {
        send(p, "intro");
        send(p, "files");
        JournalReply.tell(p, button("porch", "porch").copy().append(suggest("import")).append(suggest("export")));
        return 1;
    }

    static Component entry() { return button("entry", ""); }
    static Component desk() { return button("view", "view"); }
    static Component takeaway() { return suggest("export"); }

    static int viewRelay(BuildRelaySite site, BuildRelayGame game) {
        var sketch = game.sketch();
        if (sketch == null) return fail(site.owner, "nothing");
        return new Blueprint(site, sketch, text("relay"), game.ticket()).open(true);
    }

    static Blueprint select(CommandContext<CommandSourceStack> c, boolean porch, int ticket) {
        var p = c.getSource().getPlayer();
        BlueprintPlan plan;
        Component title;
        if (porch) {
            plan = BlueprintPlan.porch();
            title = text("porch");
        } else {
            var name = StringArgumentType.getString(c, "name");
            try {
                plan = BlueprintFiles.read(c.getSource().getServer().getServerDirectory(), name);
                title = text("file", name + ".json");
            } catch (IOException | IllegalArgumentException e) {
                fail(p, "invalid");
                return null;
            }
        }
        var site = BuildRelaySite.blueprint(p);
        if (site == null || site.floorState() < 0) {
            var floor = site == null ? null : site.floor();
            if (floor != null && !floor.hasBlockEntity()) send(p, "ground", floor.getBlock().getName());
            else fail(p, "floor");
            return null;
        }
        if (porch) send(p, "story");
        return new Blueprint(site, plan, title, ticket);
    }

    static int export(CommandContext<CommandSourceStack> c, BlueprintPlan plan) {
        var p = c.getSource().getPlayer();
        if (plan == null) return fail(p, "nothing");
        var name = StringArgumentType.getString(c, "name");
        try {
            BlueprintFiles.write(c.getSource().getServer().getServerDirectory(), name, plan);
        } catch (FileAlreadyExistsException e) {
            return fail(p, "exists");
        } catch (IOException | IllegalArgumentException e) {
            return fail(p, "write");
        }
        send(p, "saved", name + ".json", button("reuse", "import " + name));
        return 1;
    }

    private Capture capture() {
        var readings = new HashMap<Cell, Reading>();
        for (var cell : volume) readings.put(cell, site.survey(cell, plan.blocks().get(cell)));
        return new Capture(plan, site.owner.getUUID(), site.level.dimension().location().toString(), site.center.asLong(),
                site.mode == GameType.CREATIVE, site.floorState(), readings);
    }

    private void preview(int ticket) {
        opened = site.level.getServer().getTickCount();
        var initial = capture();
        review = new BlueprintReview(initial, ticket);
        frame = new Frame(plan, review.inspect(initial));
    }

    Frame frame() { return frame; }
    boolean locked() { return review.locked(); }
    void edit(Cell cell, Paint paint) { review.edit(cell, paint); }

    void observed(Cell cell, BlockState state) {
        review.observed(cell, Block.getId(state), BuildRelaySite.paint(state));
    }

    void tick(int now) {
        if (!locked() && !review.stale() && now - opened >= 1200) {
            review.expire();
            send(site.owner, "expired", button("refresh", "refresh"));
        }
        if (now % 10 == 0) frame = new Frame(plan, review.inspect(capture()));
    }

    String summary() {
        var r = frame.report;
        String view = "在手账「共建课堂」点「看剖面」，";
        if (r.stale()) return "蓝图工作台：现场有变或审批已失效。" + view
                + (r.locked() ? "选「收起图纸」并确认，再选图重审。" : "选「重看现场」再审一次。");
        return "蓝图工作台：" + (r.locked() ? "已锁图，亲手搭好 " + r.count(Mark.MINE) + " 格。" : "正在审图。")
                + view + "可以逐层看图，也能查随身余料。";
    }

    int run(CommandContext<CommandSourceStack> c, String verb) {
        var p = site.owner;
        var now = site.level.getServer().getTickCount();
        if (!locked() && now - opened >= 1200) review.expire();
        if (verb.equals("refresh")) {
            if (locked()) return fail(p, "locked");
            preview(BuildRelay.newTicket());
        } else if (verb.equals("approve") || verb.equals("check")) {
            int ticket = IntegerArgumentType.getInteger(c, "ticket");
            if (ticket != review.ticket) return fail(p, "ticket");
            if (site.mode != GameType.SURVIVAL) return fail(p, "creative");
            var current = capture();
            if (verb.equals("approve")) {
                if (locked()) return fail(p, "locked");
                if (!review.approve(current, ticket)) {
                    status();
                    return 0;
                }
                send(p, "approved", ticket);
            } else {
                if (!locked()) return fail(p, "unapproved");
                if (!review.check(current, ticket)) {
                    status();
                    return review.stale() ? 0 : fail(p, "unfinished");
                }
                send(p, "done", title, plan.blocks().size());
                if (plan.equals(BlueprintPlan.porch())) {
                    var ledger = text("ledger").copy().withStyle(ChatFormatting.AQUA).withStyle(style ->
                            style.withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, "/craftai shop status")));
                    send(p, "light", ledger);
                }
                return 1;
            }
        } else if (verb.equals("view")) {
            frame = new Frame(plan, review.inspect(capture()));
            return open(false);
        }
        return status();
    }

    private int open(boolean relayDraft) {
        var page = new Page(site.level.getServer(), site.owner.getUUID(), site.level.dimension(), title, frame, review.ticket,
                site.mode == GameType.CREATIVE, relayDraft, supplies());
        JournalReply.present(site.owner, () -> {
            if (page.server().isSameThread() || journalView == null) OPEN.set(page);
            else journalView.accept(page);
        });
        return 1;
    }

    static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem item
                && BuildRelaySite.paint(item.getBlock().defaultBlockState()) != null
                && ItemStack.isSameItemSameComponents(stack, new ItemStack(item.getBlock()));
    }

    static void countStock(Map<Paint, Integer> bag, Iterable<ItemStack> slots) {
        for (var stack : slots) {
            if (!plain(stack)) continue;
            var state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
            bag.merge(BuildRelaySite.paint(state), stack.getCount(), Integer::sum);
        }
    }

    private List<Supply> supplies() {
        var inventory = site.owner.getInventory();
        var bag = new EnumMap<Paint, Integer>(Paint.class);
        countStock(bag, inventory.items);
        countStock(bag, inventory.offhand);
        return frame.report.supplies(plan, bag);
    }

    int status() {
        var p = site.owner;
        var r = review.inspect(capture());
        frame = new Frame(plan, r);
        send(p, "counts", title, r.count(Mark.PRESENT, Mark.OTHER, Mark.MINE), plan.blocks().size(),
                r.count(Mark.MINE), r.count(Mark.OTHER));
        for (var row : supplies())
            send(p, "supply", material(row.paint()), row.total(), amount(row.need()), row.stock(), amount(row.shortage()));
        int wrong = r.count(Mark.WRONG), blocked = r.count(Mark.BLOCKED, Mark.TEMPORARY);
        int unknown = r.count(Mark.UNKNOWN), restricted = r.count(Mark.RESTRICTED);
        if (wrong + blocked + unknown + restricted > 0)
            send(p, "conflicts", wrong, blocked, unknown, restricted);
        if (r.built() && !r.handBuilt()) send(p, "notmine");
        else hint(r);
        var actions = desk().copy().append(takeaway());
        if (r.stale()) send(p, "stale");
        else if (r.prebuilt()) send(p, "prebuilt");
        else if (site.mode == GameType.CREATIVE) send(p, "creative");
        else if (locked()) actions.append(button("check", "check " + review.ticket, review.ticket));
        else if (r.clear()) actions.append(button("approve", "approve " + review.ticket, review.ticket));
        if (!locked() && !r.prebuilt() && !r.clear()) actions.append(button("refresh", "refresh"));
        JournalReply.tell(p, actions.append(button("cancel", "cancel")));
        return 1;
    }

    private void hint(Report report) {
        for (var mark : List.of(Mark.UNKNOWN, Mark.RESTRICTED, Mark.TEMPORARY, Mark.WRONG, Mark.OTHER, Mark.BLOCKED, Mark.OPEN)) {
            if (mark == Mark.OPEN && (report.stale() || report.prebuilt())) return;
            for (var c : volume) {
                if (report.marks().get(c) != mark) continue;
                var paint = plan.blocks().get(c);
                send(site.owner, "hint", label(mark), c.y() + 1, c.z() + plan.depth() / 2 + 1,
                        c.x() + plan.width() / 2 + 1, paint == null ? text("air") : material(paint));
                var detail = detail(report, c);
                if (detail != null) JournalReply.tell(site.owner, detail);
                return;
            }
        }
    }

    static Component detail(Report report, Cell cell) {
        if (report.marks().get(cell) == Mark.TEMPORARY && !report.stale())
            return text(report.locked() ? "temporary.locked" : "temporary.preview");
        var obstacle = report.obstacles().get(cell);
        if (obstacle == null) return null;
        if (obstacle.side().equals("entity")) return text("obstacle.entity");
        if (obstacle.side().equals("here")) return text("obstacle.here", Component.translatable(obstacle.blockKey()));
        var side = text("side." + obstacle.side());
        if (obstacle.blockKey() == null) return text("obstacle.unreadable", side);
        var block = Component.translatable(obstacle.blockKey());
        if (obstacle.side().equals("down") && cell.y() == 0) return text("obstacle.ground", block);
        return text("obstacle.near", side, block);
    }

    static Object amount(int value) { return value < 0 ? "?" : value; }
    static Component material(Paint paint) { return BuildRelaySite.block(paint).getName(); }
    static Component label(Mark mark) { return text("mark." + mark.name().toLowerCase(Locale.ROOT)); }
    static Component text(String key, Object... args) { return message("blueprint." + key, args); }

    static void send(ServerPlayer p, String key, Object... args) { JournalReply.tell(p, text(key, args)); }

    static int fail(ServerPlayer p, String key) {
        JournalReply.tell(p, text(key).copy().withStyle(ChatFormatting.RED));
        return 0;
    }

    private static Component suggest(String verb) {
        return text("button." + verb).copy().withStyle(ChatFormatting.AQUA).withStyle(style ->
                style.withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, "/craftai relay blueprint " + verb + " ")));
    }

    private static Component button(String label, String command, Object... args) {
        return text("button." + label, args).copy().withStyle(ChatFormatting.AQUA).withStyle(style ->
                style.withClickEvent(JournalReply.link(ClickEvent.Action.RUN_COMMAND, ("/craftai relay blueprint " + command).strip())));
    }
}
