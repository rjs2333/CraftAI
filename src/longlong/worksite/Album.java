package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.client.AlbumScreen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** The integrated owner edits a private album in-process. No titles or pixels go through chat or command history. */
public final class Album {
    private static volatile BiConsumer<Album, View> show;
    private final ServerPlayer owner;
    private final UUID id;
    private final ServerLevel level;
    private final MinecraftServer server;
    private final String dimension;
    // These choices last only for this open album. An explicit source lookup reveals just its page.
    private boolean manual, reveal;
    private int explicitPage;

    private Album(ServerPlayer owner) {
        this.owner = owner;
        id = owner.getUUID();
        level = owner.serverLevel();
        server = level.getServer();
        dimension = level.dimension().location().toString();
    }

    @EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
    public static final class Screens {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            show = AlbumScreen::open;
        }
    }

    public enum Kind {
        FACT("亲历事实"), PLAYER_REPORT("玩家转述"), BELIEF("大肥鱼的想法"), PROMISE("互相约定");
        final String label;
        Kind(String label) { this.label = label; }
    }

    // A reused journey slot must not attach an old caption to a new story. Persist only a revision, never the story.
    public record Ref(String code, UUID revision) {
        static Ref of(String code, Object evidence) {
            return new Ref(code, UUID.nameUUIDFromBytes((code + ":" + evidence).getBytes(StandardCharsets.UTF_8)));
        }
    }

    public record Photo(byte[] rgb) {
        public static final int WIDTH = 112, HEIGHT = 72, BYTES = WIDTH * HEIGHT * 3;
        public Photo {
            if (rgb.length != BYTES) throw new IllegalArgumentException("album photo");
            rgb = rgb.clone();
        }
        @Override public byte[] rgb() { return rgb.clone(); }
    }

    public record Source(Ref ref, Kind kind, String scene, long day, Component label, Component detail) {}
    public record Page(int id, Source source, String title, long day, long tick, long until, Photo photo) {
        static Page candidate(Source source) { return new Page(0, source, "", 0, 0, 0, null); }
        public boolean saved() { return id > 0; }
        public boolean place() { return source.ref.code.equals("H"); }
        public String code() { return place() && saved() ? "H" + id : source.ref.code; }
    }
    public record Shelves(boolean manual, boolean reveal, boolean canPickManually, boolean hasHidden,
                          boolean privatePlaces) {}
    public record View(List<Page> pages, List<Page> choices, Page here, int focus, String notice, Shelves shelves) {
        public View(List<Page> pages, List<Page> choices, Page here, int focus, String notice) {
            this(pages, choices, here, focus, notice, new Shelves(false, false, false, false, false));
        }

        View feedback(int id, String message) {
            return new View(pages, choices, here, id, message, shelves);
        }
    }
    public enum Action { REFRESH, CHECK, ADD, RENAME, DELETE, MANUAL, SUGGESTED, REVEAL, CONCEAL, REVISIT }

    public static Component text(String key, Object... args) {
        return WorkshopCommands.message("album." + key, args);
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("album").executes(ctx -> open(ctx.getSource(), 0))
                .then(Commands.literal("source").then(Commands.argument("page", IntegerArgumentType.integer(1))
                        .executes(ctx -> open(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page")))));
    }

    private static boolean allowed(ServerPlayer owner) {
        return JournalMemory.privateOwner(owner) && WorkshopConfig.enabled(Feature.LEARNING);
    }

    private static int open(CommandSourceStack source, int page) {
        var owner = source.getPlayer();
        if (!allowed(owner) || source.getLevel() != owner.serverLevel() || show == null) {
            source.sendFailure(text("disabled"));
            return 0;
        }
        var session = new Album(owner);
        session.explicitPage = page;
        var state = session.read();
        if (state == null) {
            source.sendFailure(text("damaged"));
            return 0;
        }
        if (page > 0 && state.pages.stream().noneMatch(p -> p.id == page)) {
            source.sendFailure(text("missing"));
            return 0;
        }
        var view = state.feedback(page, state.notice);
        JournalReply.present(owner, () -> show.accept(session, view));
        return 1;
    }

    public boolean matches(MinecraftServer current, UUID player, String world) {
        return server == current && id.equals(player) && dimension.equals(world) && !server.isPublished();
    }

    private BlockPos standing() {
        var pos = owner.blockPosition();
        return owner.getCamera() == owner && level.getWorldBorder().isWithinBounds(pos)
                && Journey.observe(owner) != null ? pos.immutable() : null;
    }

    private View read() {
        var book = AlbumBook.get(owner, false);
        if (book != null && !book.readable()) return null;
        var sources = AlbumSources.read(owner);
        return sources.view(book, standing(), level.getGameTime(), JournalMemory.rules(owner),
                manual, reveal, explicitPage);
    }

    /** Client requests use opaque references, never a client-supplied place, event, owner or date. */
    public CompletableFuture<View> request(Action action, Page page, String title, boolean temporary, Photo photo) {
        return server.submit(() -> {
            if (!allowed(owner) || owner.serverLevel() != level) return null;
            if (action == Action.MANUAL || action == Action.SUGGESTED) {
                manual = action == Action.MANUAL;
                return read();
            }
            if (action == Action.REVEAL || action == Action.CONCEAL) {
                reveal = action == Action.REVEAL;
                explicitPage = 0;
                return read();
            }
            var current = read();
            if (current == null || action == Action.REFRESH) return current;
            if (action == Action.REVISIT) {
                var pos = standing();
                var book = AlbumBook.get(owner, false);
                if (pos != null && book != null) {
                    for (var entry : book.entries()) {
                        if (!pos.equals(entry.place())) continue;
                        explicitPage = entry.id();
                        return read().feedback(explicitPage, "checked");
                    }
                }
                return current.feedback(0, "not_here");
            }
            var target = find(current, page);
            if (target == null) return current.feedback(0, "missing");
            if (action == Action.CHECK) return current.feedback(target.id, "checked");
            if (action != Action.DELETE && !AlbumBook.validTitle(title))
                return current.feedback(0, "bad_title");
            var book = AlbumBook.get(owner, true);
            int focus = target.id;
            String notice;
            switch (action) {
                case ADD -> {
                    if (target.saved() || photo != null && !target.place()) return null;
                    long day = Math.max(1L, level.getDayTime() / 24000L + 1L);
                    focus = book.add(target.source.ref, title, day, level.getGameTime(), temporary,
                            target.place() ? standing() : null, photo);
                    if (focus != 0) {
                        explicitPage = focus;
                        StarEvents.emit(owner, "photo", "", 1);
                    }
                    notice = focus != 0 ? "saved" : "full";
                }
                case RENAME -> notice = book.rename(target.id, title) ? "renamed" : "missing";
                case DELETE -> {
                    notice = book.remove(target.id) ? "deleted" : "missing";
                    if (notice.equals("deleted"))
                        Shore.forget(StarBook.get(owner, false), ShoreFacts.revision("album", List.of(dimension, target.id)));
                    focus = 0;
                }
                default -> throw new IllegalStateException();
            }
            var after = read();
            return after.feedback(focus, notice);
        });
    }

    public static Page find(View state, Page page) {
        if (page == null) return null;
        if (!page.saved() && page.place()) {
            var here = state.here;
            return here != null && !here.saved() && here.source.ref.equals(page.source.ref) ? here : null;
        }
        for (var p : page.saved() ? state.pages : state.choices)
            if (p.id == page.id && p.source.ref.equals(page.source.ref)) return p;
        return null;
    }

    static String summary(ServerPlayer owner) {
        if (!allowed(owner)) return "相册暂不可用。";
        var book = AlbumBook.get(owner, false);
        if (book != null && !book.readable()) return "相册暂时读不到，无法核对回忆。";
        if (book == null || book.entries().isEmpty()) return "相册还没有收录回忆。";
        var rules = JournalMemory.rules(owner);
        var view = AlbumSources.read(owner).view(book, null, owner.serverLevel().getGameTime(),
                rules, false, false, 0);
        return describe(view.pages.stream().filter(rules::mention).toList());
    }

    static String describe(List<Page> pages) {
        if (pages.isEmpty()) return "相册还没有可核对的回忆。";
        var counts = new EnumMap<Kind, Integer>(Kind.class);
        for (var page : pages) counts.merge(page.source.kind, 1, Integer::sum);
        var parts = new ArrayList<String>();
        counts.forEach((kind, n) -> parts.add(kind.label + n + "页"));
        var latest = pages.getFirst();
        return "相册：" + String.join("、", parts) + "。最新一页是" + latest.source.kind.label + "，第 "
                + latest.day + " 天收录，仅供回忆。在手账「故事与纪念」点「翻开相册」，从「已收录」里找到 A"
                + latest.id + "，点「看来源 " + latest.code() + "」核对。";
    }
}
