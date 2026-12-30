package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.CampPage;
import longlong.worksite.JournalCare;
import longlong.worksite.JournalItems;
import longlong.worksite.JournalLabels;
import longlong.worksite.LanternWalk.Step;
import longlong.worksite.SouvenirDesign;
import longlong.worksite.SouvenirFiles;
import longlong.worksite.SouvenirPrint;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.DeskDriver.Action.*;
import static ourscraft.trial.Trial.*;

/** A new survival player's evening. The fixture supplies props and positions, never actions or receipts. */
final class JournalFirstStage implements Stage {
    private static final String J = "craftai.journal.";
    private static final String SLIP = J + "journalitem.";
    private static final String PRINT = "craftai.command.souvenir.";
    private static final Component CLOSE = Component.literal("×");
    private static final Path TICKETS = Path.of(SouvenirFiles.DIRECTORY);

    private record Move(String description, Predicate<Minecraft> client, Predicate<ServerPlayer> visit) {}
    private final ArrayDeque<Move> moves = new ArrayDeque<>();
    private final DeskDriver desk = new DeskDriver();
    private CompletableFuture<Boolean> input;
    private int now, since, next;
    private BlockPos home, goods, till, road;
    private long proof;

    @Override public boolean tick(ServerPlayer p, BlockPos site, Villager buyer, int tick) throws Exception {
        if (tick == 0) {
            check(buyer == null && !p.hasPermissions(2) && !p.isCreative(), "new survival player, no customer");
            prepare(p, site);
            introduction();
            counter();
            letter();
            souvenir();
            log("journalfirst: survival owner, no cheats, no villager, 27 paper + 3 torches and one sample");
        }
        now = tick;
        if (moves.isEmpty()) {
            try (var files = Files.list(TICKETS)) { check(files.count() == 1, "one authorized ticket"); }
            var design = new SouvenirDesign(false);
            design.nextPalette();
            new SouvenirStage().verify("ticket-0001.png", new SouvenirPrint(new SouvenirDesign.Ticket(1, 3, 0), design));
            var shop = facts(p);
            check(!shop.working() && shop.sales() == 0 && shop.earned() == 0 && shop.receipts().size() == 4
                    && shop.receipts().getLast().event().equals("inspect") && shop.inspected(), "final ledger");
            check(stock(p).countItem(Items.PAPER) == 27 && p.getInventory().countItem(Items.PAPER) == 1
                    && p.getInventory().countItem(JournalItems.PROMISE_LETTER.get()) == 1, "paper and letter retained");
            log("PASS journalfirst: no chat screen, saved address, sampled stock, marked 7 tiles, 3 lights, "
                    + "letter B" + proof + ", inspection B" + shop.receipts().getLast().id()
                    + ", zero sales, one exact ticket and a closed shop");
            return true;
        }
        Move move = moves.getFirst();
        check(tick - since < 320, "stalled: " + move.description());
        if (input != null) {
            if (!input.isDone()) return false;
            boolean done = input.join();
            input = null;
            if (done) { advance(); return false; }
        }
        if (tick < next) return false;
        if (move.visit() != null) {
            if (move.visit().test(p)) advance();
        } else {
            var mc = Minecraft.getInstance();
            var server = p.serverLevel().getServer();
            var id = p.getUUID();
            input = mc.submit(() -> {
                check(mc.player != null && mc.getSingleplayerServer() == server && mc.player.getUUID().equals(id),
                        "unexpected session");
                return mc.getOverlay() == null && move.client().test(mc);
            });
            next = tick + 5;
        }
        return false;
    }

    private void advance() {
        log("first @" + now + ": " + moves.removeFirst().description());
        since = now;
    }

    private void waitFor(String step, Predicate<Minecraft> test) { moves.add(new Move(step, test, null)); }
    private void server(String step, Predicate<ServerPlayer> test) { moves.add(new Move(step, null, test)); }
    private void act(String step, Consumer<Minecraft> action) {
        waitFor(step, mc -> { action.accept(mc); return true; });
    }
    private void press(String id) {
        waitFor(id, mc -> {
            Screen s = mc.screen;
            if (s == null || DeskDriver.control(s, id) == null) return false;
            DeskDriver.press(s, id);
            return true;
        });
    }
    private void capture(String name) { act(name, mc -> photo("first-" + name)); }
    private void close() { act("close", mc -> click(mc.screen, CLOSE)); }
    private void use() {
        waitFor("use item", mc -> {
            if (!mc.isWindowActive() || mc.screen != null) return false;
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
    }
    private void desk(Step expected, DeskDriver.Action action, String picture) {
        server(action.name(), p -> desk.follow(facts(p), now, expected, action, null, "first-" + picture));
    }
    private static CampPage facts(ServerPlayer p) {
        return CampPage.current(p.serverLevel().getServer(), p.getUUID());
    }
    private Container stock(ServerPlayer p) { return (Container) p.serverLevel().getBlockEntity(goods); }
    private void prepare(ServerPlayer p, BlockPos site) {
        home = site;
        goods = home.north(2);
        till = home.west(2);
        road = home.south(2).below();
        var level = p.serverLevel();
        workshop(level, home.north(5), Direction.SOUTH);
        for (int i = 0; i <= 6; i++) {
            level.setBlockAndUpdate(road.south(i), Blocks.STONE_BRICKS.defaultBlockState());
            for (int side : new int[]{-1, 1})
                level.setBlockAndUpdate(road.south(i).east(side), Blocks.SPRUCE_PLANKS.defaultBlockState());
        }
        level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
        stock(p).setItem(0, new ItemStack(Items.PAPER, 27));
        stock(p).setItem(1, new ItemStack(Items.TORCH, 3));
        stock(p).setChanged();
        p.getInventory().setItem(0, new ItemStack(JournalItems.FISH_MARKER.get()));
        p.getInventory().setItem(1, new ItemStack(JournalItems.JOURNAL.get()));
        p.getInventory().setItem(9, new ItemStack(Items.PAPER));
        p.inventoryMenu.broadcastChanges();
        level.setDayTime(14200);
        aim(p, goods);
        next = 18;
    }

    private void introduction() {
        waitFor("open survival inventory", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            mc.getToasts().clear();
            KeyMapping.click(mc.options.keyInventory.getDefaultKey());
            return true;
        });
        waitFor("backpack", mc -> mc.screen instanceof InventoryScreen inv
                && button(inv, ui("tab")).getX() > 0);
        capture("inventory");
        press(J + "ui.tab");
        waitFor("home", mc -> DeskDriver.deskReady(mc.screen));
        capture("home");
        press(J + "do.settings");
        press(J + "settings.tab.companion");
        waitFor("address", mc -> {
            var screen = mc.screen;
            var name = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElse(null);
            if (name == null) return false;
            check(screen.mouseClicked(name.getX() + 8, name.getY() + 8, 0), "address focus");
            for (char c : "哥哥".toCharArray()) check(screen.charTyped(c, 0), "type address");
            return true;
        });
        press(J + "care.save");
        server("address saved without enabling reminders", p -> {
            var result = JournalCare.read(p.serverLevel().getServer(), p.getUUID(), p.serverLevel().dimension());
            check(result.snapshot() != null && !result.snapshot().enabled(), "no implicit grant");
            return result.snapshot().preferences().name().equals("哥哥");
        });
        capture("address");
        press(J + "care.back");
        press(J + "settings.back");
        press("ourscraft.desk.shop");
        press(J + "do.help");
        waitFor("built-in help", mc -> {
            DeskDriver.expect(mc.screen, "JournalGuideHelp");
            return mc.screen.getTitle().getString().equals(Component.translatable(J + "guide.shop.title").getString());
        });
        capture("help");
        press(J + "guide.back");
        close();
    }

    private void counter() {
        desk(Step.GOODS, PAPER, "registered");
        server("sample stayed in the backpack", p -> {
            desk.requireLine("base.stock_once", "27", "3", "24");
            var start = facts(p);
            check(start.configured() && start.product() == Items.PAPER && start.price() == 24 && start.keep() == 3,
                    "paper at most 24, reserve 3");
            check(!start.working() && !start.till() && p.getInventory().getItem(9).is(Items.PAPER)
                    && p.getMainHandItem().is(JournalItems.FISH_MARKER.get()), "not open, hotbar untouched");
            aim(p, till);
            return true;
        });
        desk(Step.TILL, TILL, "till");
        server("aim along the seven tiles", p -> {
            check(facts(p).till() && !facts(p).path(), "cashbox only");
            aim(p, road);
            return true;
        });
        waitFor("pen aimed", mc -> mc.hitResult instanceof BlockHitResult hit && road.equals(hit.getBlockPos())
                && mc.player.getDirection() == Direction.SOUTH);
        use();
        press(J + "do.base.road");
        waitFor("marker path review", mc -> review(mc.screen, "base road", "path_cost"));
        capture("road-terms");
        press(J + "ui.retarget");
        server("review is not permission", p -> {
            check(!facts(p).path() && stock(p).countItem(Items.TORCH) == 3, "preview spent nothing");
            return now - since >= 16;
        });
        capture("road-marker");
        use();
        waitFor("retargeted", mc -> mc.screen != null && review(mc.screen, "base road", "path"));
        press(J + "ui.confirm");
        waitFor("path registered", mc -> desk.result(mc.screen, "base road", true));
        press(J + "ui.back");
        close();
        desk(Step.INVITE, PROMISE, "promise");
        desk(Step.READY, DEPART, "departure");
        server("wait at home", p -> {
            var shop = facts(p);
            check(shop.working() && shop.limit() == 1 && shop.walk().step() == Step.WALK
                    && stock(p).countItem(Items.TORCH) == 3 && shop.lit() == 0, "wait without spending");
            if (now - since < 90) return false;
            p.teleportTo(home.getX()+12.5, home.getY(), home.getZ()+.5);
            aim(p, road.south(3).above());
            return true;
        });
        server("three fresh placements", p -> {
            var shop = facts(p);
            if (shop.lit() == 0) return false;
            check(shop.walk().step() == Step.MAIL && shop.receipts().size() == shop.lit(),
                    "the first new lamp is enough to send word: " + shop);
            if (shop.lit() < 3) return false;
            check(shop.sales() == 0 && shop.earned() == 0 && shop.lit() == 3
                    && shop.receipts().size() == 3 && stock(p).countItem(Items.TORCH) == 0,
                    "three torches with no invented trade: " + shop);
            for (int i=0; i<3; i++) {
                var entry = shop.receipts().get(i);
                check(entry.event().equals("lamp") && entry.id() == i+1
                        && p.serverLevel().getBlockState(road.south(i*3).above()).is(Blocks.TORCH), "light " + i);
            }
            return true;
        });
        capture("away");
    }

    private void letter() {
        act("open J", mc -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J)));
        waitFor("mail at a distance", mc -> DeskDriver.deskReady(mc.screen));
        press("ourscraft.desk.night");
        capture("mail");
        press("ourscraft.desk.do.mail");
        waitFor("letter terms", mc -> review(mc.screen, "story check", "story.check"));
        press(J + "ui.confirm");
        waitFor("mailed", mc -> {
            if (!desk.result(mc.screen, "story check", true) || DeskDriver.readMore(mc.screen)) return false;
            var warning = lines(mc.screen, "craftai.command.story.risk");
            check(warning.size() == 1 && warning.getFirst().getString().strip().equals(
                    Component.translatable("craftai.command.story.risk", "").getString().strip()),
                    "warning only, no repeated reply label");
            check(find(mc.screen, JournalLabels.label("story check")) == null
                    && find(mc.screen, JournalLabels.mail()) == null && find(mc.screen, JournalLabels.settle()) == null
                    && find(mc.screen, JournalLabels.early()) == null, "no duplicate mail or premature signing");
            button(mc.screen, JournalLabels.label("base inspect"));
            return true;
        });
        capture("mailed");
        waitFor("take our letter", mc -> {
            title(mc.screen, "JournalExchange", Component.translatable("ourscraft.desk.do.mail"));
            var link = find(mc.screen, JournalLabels.label("paper story"));
            if (link == null) { DeskDriver.press(mc.screen, J + "ui.others"); return false; }
            click(mc.screen, link);
            return true;
        });
        waitFor("letter preview", mc -> {
            if (!DeskDriver.ready(mc.screen, "paper story")) return false;
            check(!lines(mc.screen, SLIP + "preview").isEmpty(), "preview before issuance");
            return !DeskDriver.readMore(mc.screen);
        });
        capture("letter-preview");
        server("not issued yet", p -> {
            check(p.getInventory().countItem(JournalItems.PROMISE_LETTER.get()) == 0, "no letter before confirmation");
            return true;
        });
        press(J + "ui.confirm");
        waitFor("issued", mc -> {
            if (!desk.result(mc.screen, "paper story", true)) return false;
            check(!lines(mc.screen, SLIP + "issued").isEmpty(), "issuance receipt");
            return !DeskDriver.readMore(mc.screen);
        });
        press(J + "ui.back");
        close();
        server("letter in third hotbar slot", p -> {
            check(p.getInventory().getItem(2).is(JournalItems.PROMISE_LETTER.get()), "physical letter");
            return true;
        });
        act("hold the letter", mc -> KeyMapping.click(mc.options.keyHotbarSlots[2].getDefaultKey()));
        waitFor("letter in main hand", mc -> mc.player.getMainHandItem().is(JournalItems.PROMISE_LETTER.get()));
        use();
        waitFor("open actual signed paper", mc -> {
            if (mc.screen == null || !desk.result(mc.screen, "@paper", false)) return false;
            var lamp = lines(mc.screen, SLIP + "lamp");
            check(lamp.size() == 1 && !lines(mc.screen, SLIP + "inspect").isEmpty(), "read the original letter");
            var line = (net.minecraft.network.chat.contents.TranslatableContents) lamp.getFirst().getContents();
            proof = Long.parseLong(line.getArgs()[0].toString());
            return !DeskDriver.readMore(mc.screen);
        });
        capture("letter");
        press(J + "do.story.status");
        waitFor("current act from held letter", mc -> {
            if (!desk.result(mc.screen, "story status", false) || DeskDriver.readMore(mc.screen)) return false;
            check(find(mc.screen, JournalLabels.label("paper story")) == null, "do not reissue our letter");
            button(mc.screen, JournalLabels.label("base inspect"));
            return true;
        });
        press(J + "ui.others");
        press(J + "do.story.early");
        waitFor("warning before early submission", mc -> {
            if (!DeskDriver.ready(mc.screen, "story check")) return false;
            title(mc.screen, "JournalExchange", JournalLabels.early());
            check(!lines(mc.screen, J + "action.story.no_inspection").isEmpty(),
                    "warn about the missing inspection before submitting");
            button(mc.screen, ui("cancel"));
            return !DeskDriver.readMore(mc.screen);
        });
        capture("early");
        press(J + "ui.cancel");
        server("cancelling keeps the letter and the remaining inspection", p -> facts(p).walk().step() == Step.RETURN);
        waitFor("back to world", mc -> mc.screen == null);
        server("return to the road", p -> {
            var shop = facts(p);
            check(shop.walk().step() == Step.RETURN && !shop.inspected() && shop.receipts().stream()
                    .anyMatch(r -> r.id() == proof && r.event().equals("lamp")), "letter references a real placement");
            p.teleportTo(home.getX()+3.5, home.getY(), home.getZ()+9.5);
            aim(p, road.south(3).above());
            return true;
        });
        server("look back", p -> now - since > 20);
        capture("homecoming");
        server("ready for inspection", p -> facts(p).walk().step() == Step.CHECK);
        act("open J for the walk home", mc -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J)));
        waitFor("back at the path", mc -> DeskDriver.deskReady(mc.screen));
        press("ourscraft.desk.night");
        press("ourscraft.desk.do.inspect");
        waitFor("inspection terms", mc -> review(mc.screen, "base inspect", "base.inspect"));
        press(J + "ui.confirm");
        waitFor("inspected", mc -> {
            if (!desk.result(mc.screen, "base inspect", true) || DeskDriver.readMore(mc.screen)) return false;
            String key = "craftai.command.base.welcome";
            var summary = lines(mc.screen, key);
            check(summary.size() == 1 && summary.getFirst().getString().strip().equals(
                    Component.translatable(key, 3, 0, "").getString().strip()), "no duplicate ledger caption");
            button(mc.screen, JournalLabels.label("base ledger"));
            return true;
        });
        capture("inspect");
        server("story ready to sign", p -> facts(p).walk().step() == Step.SIGN);
        press("ourscraft.desk.do.sign");
        waitFor("signing terms", mc -> review(mc.screen, "story check", "story.sign"));
        capture("settlement");
        press(J + "ui.confirm");
        waitFor("signed", mc -> {
            if (!desk.result(mc.screen, "story check", true)) return false;
            title(mc.screen, "JournalExchange", Component.translatable("ourscraft.desk.do.sign"));
            check(find(mc.screen, JournalLabels.label("souvenir lamps")) != null, "lamp ticket on signed receipt");
            return !DeskDriver.readMore(mc.screen);
        });
        capture("signed");
        press(J + "ui.back");
        waitFor("back in the journal", mc -> DeskDriver.deskReady(mc.screen));
        close();
    }

    private void souvenir() {
        server("signed, not printed", p -> {
            check(facts(p).walk().step() == Step.PRINT && Files.notExists(TICKETS), "verified road, no PNG yet");
            return true;
        });
        act("hold the journal", mc -> KeyMapping.click(mc.options.keyHotbarSlots[1].getDefaultKey()));
        waitFor("journal held", mc -> mc.player.getMainHandItem().is(JournalItems.JOURNAL.get()));
        use();
        waitFor("journal in hand", mc -> {
            if (mc.screen == null) return false;
            if (mc.screen.getClass().getSimpleName().equals("JournalMenu")) {
                DeskDriver.press(mc.screen, J + "do.desk");
                return false;
            }
            return DeskDriver.deskReady(mc.screen);
        });
        press("ourscraft.desk.night");
        press("ourscraft.desk.do.gift");
        press(PRINT + "color");
        press(PRINT + "review");
        capture("print-proof");
        server("review did not write", p -> Files.notExists(TICKETS));
        press(PRINT + "consent");
        waitFor("printed", mc -> Files.isRegularFile(TICKETS.resolve("ticket-0001.png"))
                && DeskDriver.control(mc.screen, PRINT + "close") != null);
        capture("printed");
        press(PRINT + "close");
        desk(Step.PRINT, STOP, "stop");
    }
}
