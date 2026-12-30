package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalBusiness;
import longlong.worksite.JournalCare;
import longlong.worksite.JournalItems;
import longlong.worksite.JournalLabels;
import longlong.worksite.JournalMemory;
import longlong.worksite.LanternWalk;
import longlong.worksite.Souvenir;
import longlong.worksite.SouvenirDesign;
import longlong.worksite.SouvenirFiles;
import longlong.worksite.SouvenirPrint;
import longlong.worksite.StarJournal;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.*;

/** Open only Trial's copy of journalfirst. The old three acts set the number, not the new achievements. */
final class StarUpgradeStage extends StarActions {
    private static final UUID OWNER = UUID.fromString("07d0b3e1-3db7-50dd-b815-0a92a05af3ad");
    private static final Path SLOT = Path.of("saves", "TrialUpgrade").toAbsolutePath().normalize();
    private static final BlockPos HOME = new BlockPos(-5, 248, -2);
    private static final BlockPos GOODS = HOME.north(2), TILL = HOME.west(2), ROAD = HOME.south(2).below();
    private static final BlockPos FEET = HOME.offset(3, 0, 9);
    private static final String J = "craftai.journal.", DESK = "ourscraft.desk.";
    private static final String CARD = "hunt.ink", NOTE = "回家时，路边的三盏灯还亮着。";
    private static final List<CampPage.Line> RECEIPTS = List.of(
            new CampPage.Line(1, 1, "lamp", Items.TORCH, 1, 0),
            new CampPage.Line(2, 1, "lamp", Items.TORCH, 1, 0),
            new CampPage.Line(3, 1, "lamp", Items.TORCH, 1, 0),
            new CampPage.Line(4, 1, "inspect", Items.TORCH, 3, 0));
    private final DeskDriver desk = new DeskDriver();
    private MinecraftServer previous;
    private SouvenirPrint reviewed;
    private boolean reopen;

    boolean reload() {
        boolean requested = reopen;
        reopen = false;
        return requested;
    }

    @Override protected void setup(ServerPlayer player, BlockPos origin) {
        check(origin.equals(FEET), "expected journalfirst logout by the village road, got " + origin);
        legacy(player, false);
        letter("letter");
        openDesk();
        settings();
        ledger();
        reviewTicket();
        openDesk();
        stars(4);
        press("tab.notes");
        page("NOTES", v -> {
            check(v.rows().stream().noneMatch(r -> r.id().startsWith("lesson:") || r.id().startsWith("note:")),
                    "old lamps and receipts must not create machine lessons or Skill drafts");
            return true;
        });
        history(false, "empty");
        remember();
        history(true, "four");
        closeDesk();
        server("one new page beside the original lamps; reopen this copy", p -> {
            notebook(p, true);
            previous = p.serverLevel().getServer();
            reopen = true;
            return true;
        });
        server("same save and owner on a fresh server", p -> {
            check(previous != p.serverLevel().getServer(), "wire StarUpgradeStage.reload() in Trial.extra");
            previous = null;
            legacy(p, true);
            return true;
        });
        letter("letter-rejoined");
        openDesk();
        stars(5);
        history(true, "rejoined");
        close("StarScreen");
        tap(DESK + "album");
        tap(J + "ui.more");
        button(JournalLabels.name("@more/hunt"), false);
        button(JournalLabels.name("journey list"), false);
        client("read the single saved memory", mc -> {
            if (!desk.result(mc.screen, "journey list", false)) return false;
            desk.requireLine("journey.page", "1", NOTE);
            check(BookControls.lines(mc.screen, "craftai.command.journey.page").size() == 1, "duplicate memory");
            return true;
        });
        shot("starsupgrade-page");
        server("new story and old receipts coexist", p -> {
            notebook(p, true);
            log("PASS starsupgrade: journalfirst address, 7 tiles, 3 lamps, B3/B4 and one original ticket; "
                    + "no imported star awards; hunt.ink act 4 and one confirmed note survived re-entry");
            return true;
        });
    }

    private void legacy(ServerPlayer p, boolean rejoined) {
        var level = p.serverLevel();
        var server = level.getServer();
        check(OWNER.equals(p.getUUID()) && server.isSingleplayerOwner(p.getGameProfile())
                && !server.isPublished() && !server.isDedicatedServer() && level.dimension() == Level.OVERWORLD
                && !p.hasPermissions(2) && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && p.blockPosition().equals(FEET), "wrong journalfirst survival owner or saved position");
        try {
            check(server.getWorldPath(LevelResource.ROOT).toRealPath().equals(SLOT)
                    && Files.readString(Path.of("upgrade.txt")).strip().equals("OursTrial:journalfirst"),
                    "starsupgrade requires the isolated TrialUpgrade copy");
            var folder = Path.of(SouvenirFiles.DIRECTORY);
            String ticket = "ticket-0001.png";
            try (var files = Files.list(folder)) {
                check(files.count() == 1 && Files.isRegularFile(folder.resolve(ticket), LinkOption.NOFOLLOW_LINKS),
                        "copy the one exported journalfirst ticket separately from the save");
            }
            if (rejoined) new SouvenirStage().verify(ticket, reviewed);
        } catch (Exception e) { throw new AssertionError("read copied journalfirst fixture", e); }

        var care = JournalCare.read(server, OWNER, level.dimension());
        check(care.result() == JournalCare.Result.READY && care.snapshot().preferences().name().equals("哥哥")
                && !care.snapshot().enabled() && !care.snapshot().shopOpen(), "old name without a new grant");
        var page = CampPage.current(server, OWNER);
        check(page != null && page.configured() && page.till() && !page.working() && !page.remote()
                && page.product() == Items.PAPER && page.price() == 24 && page.keep() == 3
                && page.sales() == 0 && page.earned() == 0 && page.path() && page.lit() == 3 && page.inspected()
                && page.receipts().equals(RECEIPTS) && page.walk().step() == LanternWalk.Step.PRINT
                && !page.walk().inProgress(), "expected closed paper shop, lamps B1-B3 and inspection B4");
        sites(JournalAccess.read(server, OWNER, level.dimension()));
        check(level.getBlockState(GOODS).is(Blocks.CHEST) && level.getBlockEntity(GOODS) instanceof Container stock
                && stock.countItem(Items.PAPER) == 27 && stock.countItem(Items.TORCH) == 0
                && level.getBlockState(TILL).is(Blocks.BARREL) && level.getBlockEntity(TILL) instanceof Container cash
                && cash.isEmpty(), "original stock and empty till");
        for (int i = 0; i < 7; i++) {
            var tile = ROAD.south(i);
            check(level.getBlockState(tile).is(Blocks.STONE_BRICKS)
                    && level.getBlockState(tile.above()).is(Blocks.TORCH) == (i % 3 == 0), "old road at " + tile);
        }
        var bag = p.getInventory();
        check(bag.countItem(Items.PAPER) == 1 && bag.getItem(1).is(JournalItems.JOURNAL.get())
                && bag.getItem(2).is(JournalItems.PROMISE_LETTER.get())
                && bag.countItem(JournalItems.PROMISE_LETTER.get()) == 1, "original journal, letter and sample");
        notebook(p, rejoined);
        log("starsupgrade " + (rejoined ? "rejoined" : "loaded")
                + ": closed paper shop 24/3, 27 + 1 paper, 0 sales, 7 road tiles, lamps 0/3/6, signed B3/B4");
    }

    private static void sites(JournalAccess view) {
        check(view != null && view.station() != null && view.stall() == null, "old station and no manual stall");
        var shop = view.station().shop();
        check(GOODS.equals(shop.goods()) && TILL.equals(shop.till()) && !shop.open() && !shop.departing()
                && new JournalBusiness.Road(ROAD, ROAD.south(6), 3, 0, true).equals(shop.road()),
                "saved addresses and inspected road");
    }

    private static void notebook(ServerPlayer p, boolean written) {
        var book = JournalMemory.notebook(p.serverLevel().getServer(), OWNER, p.level().dimension());
        check(book.status() == JournalMemory.Status.READY
                && book.notes().equals(written ? List.of(new JournalMemory.Note(1, NOTE, false)) : List.of()),
                "expected " + (written ? "one confirmed memory" : "empty memory book"));
    }

    private void letter(String picture) {
        client("select the original letter", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            mc.getToasts().clear();
            KeyMapping.click(mc.options.keyHotbarSlots[2].getDefaultKey());
            return true;
        });
        client("use held letter", mc -> {
            if (!mc.player.getMainHandItem().is(JournalItems.PROMISE_LETTER.get())) return false;
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        client("old physical letter resolves B3, B4 and lamp ticket", mc -> {
            if (mc.screen == null || !desk.result(mc.screen, "@paper", false)) return false;
            var key = J + "journalitem.";
            check(BookControls.lines(mc.screen, key + "lamp").equals(List.of(Component.translatable(key + "lamp", 3L)))
                    && BookControls.lines(mc.screen, key + "accepted").equals(List.of(Component.translatable(key + "accepted", 4L)))
                    && BookControls.lines(mc.screen, key + "ticket").size() == 1, "old letter references");
            return true;
        });
        shot("starsupgrade-" + picture);
        tap(J + "ui.back");
        client("paper closed", mc -> mc.screen == null);
    }

    private void openDesk() {
        client("J", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        client("journal open", mc -> DeskDriver.deskReady(mc.screen));
    }

    private void tap(String key) {
        client(key, mc -> {
            if (mc.screen == null) return false;
            var button = DeskDriver.control(mc.screen, key);
            if (button == null || !button.active) return false;
            BookControls.click(mc.screen, button);
            return true;
        });
    }

    private void close(String expected) {
        doNext("close " + expected, mc -> {
            DeskDriver.expect(mc.screen, expected);
            BookControls.click(mc.screen, Component.literal("×"));
        });
    }

    private void closeDesk() {
        close("StarScreen");
        close("CampScreen");
        client("back in world", mc -> mc.screen == null);
    }

    private static Object field(Object screen, String name) {
        try {
            var f = screen.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(screen);
        } catch (ReflectiveOperationException e) { throw new AssertionError(name, e); }
    }

    private void settings() {
        tap(J + "do.settings");
        tap(J + "settings.tab.companion");
        client("read saved address", mc -> {
            DeskDriver.expect(mc.screen, "JournalCareScreen");
            var box = mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElse(null);
            if (box == null) return false;
            check(box.getValue().equals("哥哥"), "companion address lost");
            return true;
        });
        shot("starsupgrade-name");
        tap(J + "care.back");
        tap(J + "settings.tab.permissions");
        tap(J + "connections.tab.sites");
        client("read displayed station addresses", mc -> {
            DeskDriver.expect(mc.screen, "JournalAccessScreen");
            var shown = (JournalAccess) field(mc.screen, "view");
            if (shown == null) return false;
            sites(shown);
            return true;
        });
        shot("starsupgrade-sites");
        tap(J + "connections.back");
        tap(J + "settings.back");
    }

    private void ledger() {
        tap(DESK + "receipts");
        tap(DESK + "do.history");
        client("original four dated ledger entries", mc -> {
            if (!desk.result(mc.screen, "base ledger", false)) return false;
            for (String event : List.of("lamp", "inspect")) {
                var key = "craftai.command.base.receipt." + event;
                var expected = RECEIPTS.stream().filter(r -> r.event().equals(event)).map(r ->
                        Component.translatableEscape(key, r.id(), r.day(), r.item().getDescription(), r.quantity())).toList();
                check(BookControls.lines(mc.screen, key).equals(expected), "wrong old receipt: " + event);
            }
            return true;
        });
        shot("starsupgrade-ledger");
        tap(J + "ui.back");
    }

    private void reviewTicket() {
        tap(DESK + "night");
        tap(DESK + "do.gift");
        tap("craftai.command.souvenir.color"); // The original journalfirst print used the next palette.
        tap("craftai.command.souvenir.review");
        client("inspect the actual B4 print preview without exporting", mc -> {
            DeskDriver.expect(mc.screen, "SouvenirScreen");
            var consent = DeskDriver.control(mc.screen, "craftai.command.souvenir.consent");
            if (consent == null || !consent.active) return false; // Enabled only after this impression has been drawn.
            var session = (Souvenir.Session) field(mc.screen, "session");
            var source = new Souvenir.Source(new SouvenirDesign.Ticket(1, 3, 0), 4, "", "");
            check(session.choices().equals(List.of(source)), "only B4 can supply a ticket, no first sale");
            reviewed = (SouvenirPrint) field(mc.screen, "print");
            return true;
        });
        shot("starsupgrade-ticket");
        close("SouvenirScreen");
    }

    private void stars(int next) {
        button(text("short"), false);
        page("TONIGHT", v -> {
            check(v.heading().equals(text("number", next)) && v.rows().stream()
                    .flatMap(r -> r.actions().stream()).noneMatch(a -> a.code().equals("shelve")),
                    "expected next act " + next + " and no outstanding promise");
            return true;
        });
        shot("starsupgrade-next-" + next);
    }

    private void history(boolean written, String picture) {
        press("tab.history");
        page("HISTORY", v -> {
            check(v.rows().size() == (written ? 1 : 0), "legacy receipts cannot become new acts or firsts");
            if (written) {
                var row = v.rows().getFirst();
                check(row.id().equals("act:4") && row.title().equals(text("act", 4, text("card." + CARD + ".title")))
                        && row.lines().contains(text("where", text("dimension.overworld"), FEET.getX(), FEET.getY(), FEET.getZ())),
                        "wrong fourth act or place: " + row);
            }
            return true;
        });
        shot("starsupgrade-" + picture);
    }

    private void remember() {
        press("tab.themes");
        client("find hunt.ink", mc -> {
            var v = view(mc.screen);
            if (v == null || !ready(mc.screen) || v.tab() != StarJournal.Tab.THEMES) return false;
            if (!v.theme().equals("hunt")) {
                DeskDriver.press(mc.screen, "ourscraft.star.do.next_theme");
                return false;
            }
            check(v.rows().stream().anyMatch(r -> r.id().equals(CARD)), "memory card unavailable");
            return true;
        });
        press("card." + CARD + ".title");
        press("do.begin");
        page("THEMES", v -> v.rows().stream().noneMatch(r -> r.id().equals(CARD)));
        press("tab.tonight");
        page("TONIGHT", v -> v.rows().getFirst().id().equals(CARD)
                && v.rows().getFirst().lines().contains(text("goal.note")));
        shot("starsupgrade-active");
        press("do.go");
        button(JournalLabels.name("journey remember"), false);
        doNext("write a memory by the lamps", mc -> {
            DeskDriver.expect(mc.screen, "JournalForm");
            var box = mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow();
            check(mc.screen.mouseClicked(box.getX() + 6, box.getY() + 6, 0), "focus memory field");
            for (char c : NOTE.toCharArray()) check(mc.screen.charTyped(c, 0), "type memory");
            check(box.getValue().equals(NOTE), "memory text changed");
        });
        tap(J + "ui.next");
        String draft = "journey remember " + NOTE;
        client("review the draft", mc -> BookControls.review(mc.screen, draft, "draft"));
        tap(J + "ui.confirm");
        client("preview is not a saved page", mc -> {
            if (!desk.result(mc.screen, draft, true)) return false;
            desk.requireLine("journey.draft", NOTE);
            return true;
        });
        shot("starsupgrade-draft");
        server("no fourth act before confirmation", p -> {
            var history = StarJournal.request(p.serverLevel().getServer(), OWNER, p.level().dimension(),
                    new StarJournal.Request(StarJournal.Tab.HISTORY, "hunt", "", "", 0, ""));
            check(history.rows().isEmpty(), "draft counted as a completed memory");
            return true;
        });
        button(JournalLabels.label("journey confirm"), false);
        client("review keeping this place", mc -> BookControls.review(mc.screen, "journey confirm", "journey.confirm"));
        tap(J + "ui.confirm");
        client("confirmed memory #1", mc -> {
            if (!desk.result(mc.screen, "journey confirm", true)) return false;
            desk.requireLine("journey.saved", "1");
            return true;
        });
        tap(J + "ui.back");
        close("JournalMenu");
        page("TONIGHT", v -> v.heading().equals(text("number", 5)));
    }
}
