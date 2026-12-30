package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalBusiness;
import longlong.worksite.JournalCare;
import longlong.worksite.JournalLabels;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.DeskDriver.control;
import static ourscraft.trial.Trial.*;

/** Private survival world. Widgets issue every request; server observations never redeem a review. */
final class JournalConsentStage implements Stage {
    private static final String J = "craftai.journal.", U = J + "ui.", C = J + "care.";
    private static final String D = "ourscraft.desk.", TERM = J + "action.";
    private static final String NAME = "店长";
    private static final Component MINUS = Component.literal("−");
    private enum Entry { SETTINGS, FRIENDS }
    private final DeskDriver desk = new DeskDriver();
    private final Set<UUID> reviews = new HashSet<>();
    private BlockPos goods, till;

    @FunctionalInterface private interface Visit { boolean run(ServerPlayer player) throws Exception; }
    private record Move(String name, Predicate<Minecraft> client, Visit server) {}
    private final ArrayDeque<Move> moves = new ArrayDeque<>();
    private CompletableFuture<Boolean> input;
    private int now, since, next;

    @Override public boolean tick(ServerPlayer player, BlockPos start, Villager customer, int tick) throws Exception {
        var server = player.serverLevel().getServer();
        check(!server.isPublished() && server.isSingleplayerOwner(player.getGameProfile())
                && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && !player.hasPermissions(2),
                "journalconsent requires the private survival owner, no cheats");
        if (tick == 0) {
            check(customer == null, "start before any sale");
            prepare(player, start);
            reopening();
            reminders();
            server("native village offers after closing", p -> {
                village(p, start.south(2));
                return true;
            });
        }
        now = tick;
        var move = moves.getFirst();
        check(now - since < 320, "journalconsent stalled: " + move.name());
        if (input != null) {
            if (!input.isDone()) return false;
            try {
                if (input.join()) return advance();
            } catch (CompletionException failure) {
                throw new AssertionError(move.name() + ": " + failure.getCause(), failure.getCause());
            } finally {
                input = null;
            }
        }
        if (tick < next) return false;
        if (move.server() != null) return move.server().run(player) && advance();
        var mc = Minecraft.getInstance();
        var owner = player.getUUID();
        var dimension = player.serverLevel().dimension();
        input = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && mc.player != null && owner.equals(mc.player.getUUID())
                    && mc.level != null && dimension.equals(mc.level.dimension()), "consent session changed");
            check(!(mc.screen instanceof ChatScreen), "unexpected chat");
            return mc.getOverlay() == null && move.client().test(mc);
        });
        next = tick + 4;
        return false;
    }

    private boolean advance() {
        moves.removeFirst();
        since = now;
        return moves.isEmpty();
    }

    private void waitFor(String name, Predicate<Minecraft> action) { moves.add(new Move(name, action, null)); }
    private void server(String name, Visit action) { moves.add(new Move(name, null, action)); }
    private void act(String name, Consumer<Screen> action) {
        waitFor(name, mc -> { action.accept(mc.screen); return true; });
    }

    private void press(String key) { act(key, s -> DeskDriver.press(s, key)); }
    private void capture(String name) { act(name, s -> photo("consent-" + name)); }

    private void openDesk(String page) {
        waitFor("foreground for J", mc -> {
            if (!mc.isWindowActive() || mc.screen != null) return false;
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        waitFor("open journal", mc -> DeskDriver.deskReady(mc.screen));
        press(D + page);
    }

    private void closeDesk() {
        act("close desk", s -> {
            DeskDriver.expect(s, "CampScreen");
            click(s, Component.literal("×"));
        });
        waitFor("back to world", mc -> mc.screen == null && mc.player.containerMenu.getCarried().isEmpty());
    }

    private void menu(String route) {
        waitFor("menu " + route, mc -> {
            var s = mc.screen;
            DeskDriver.expect(s, "JournalMenu");
            var key = find(s, JournalLabels.name(route));
            if (key == null) {
                click(s, Component.literal("›"));
                return false;
            }
            click(s, key);
            return true;
        });
    }

    private void link(String route) {
        act("receipt link " + route, s -> click(s, JournalLabels.label(route)));
    }

    private void ready(String type, String key) {
        waitFor(type + ": " + key, mc -> {
            DeskDriver.expect(mc.screen, type);
            var b = control(mc.screen, key);
            return b != null && b.active;
        });
    }

    // As in DeskDriver, observe only the current client exchange. No handler or server ticket map access.
    private static Object displayed(Screen s, String name) {
        try {
            var field = s.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(s);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("JournalExchange." + name, failure);
        }
    }

    private void review(String route, String key) {
        waitFor("unsubmitted review " + route, mc -> {
            var s = mc.screen;
            if (!DeskDriver.ready(s, route)) return false;
            boolean irreversible = route.equals("lookout off");
            var approval = button(s, ui(irreversible ? "sure" : "confirm"));
            check(find(s, ui(irreversible ? "confirm" : "sure")) == null && button(s, ui("cancel")).active
                    && !Boolean.TRUE.equals(displayed(s, "submitted")) && !lines(s, key).isEmpty(),
                    "missing consent or terms for " + route);
            var down = find(s, Component.literal("↓"));
            if (down != null && down.active) {
                check(!approval.active, "unread terms must block " + route);
                click(s, down);
                return false;
            }
            check(approval.active && displayed(s, "review") instanceof JournalAction.Review question
                    && reviews.add(question.ticket()), "expected a fresh one-use review for " + route);
            return true;
        });
    }

    private void accepted(String route, boolean submitted, String key) {
        waitFor("receipt " + route, mc -> {
            if (!desk.result(mc.screen, route, submitted)) return false;
            desk.requireLine(key);
            return !DeskDriver.readMore(mc.screen);
        });
    }

    private static boolean contains(Component line, String key) {
        if (line.getContents() instanceof TranslatableContents t && t.getKey().equals(key)) return true;
        return line.getSiblings().stream().anyMatch(part -> contains(part, key));
    }

    private void refused(String route, String key) {
        waitFor("refusal " + key, mc -> {
            var s = mc.screen;
            if (!DeskDriver.ready(s, route)) return false;
            // Vanilla wraps failures in a styled parent. Check the underlying reason, not just a red heading.
            var body = (List<?>) displayed(s, "body");
            check(Boolean.TRUE.equals(displayed(s, "submitted")) && Boolean.FALSE.equals(displayed(s, "success"))
                    && displayed(s, "review") == null && button(s, ui("back")).active
                    && body.stream().map(Component.class::cast).anyMatch(c -> contains(c, "craftai.command." + key)),
                    "expected " + key + " for " + route + ", got " + body);
            return !DeskDriver.readMore(s);
        });
    }

    private static EditBox field(Screen s) {
        var fields = s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(b -> b.visible).toList();
        check(fields.size() == 1, "expected one visible field");
        return fields.getFirst();
    }

    private static void type(Screen s, String value) {
        var box = field(s);
        check(s.mouseClicked(box.getRight() - 6, box.getY() + 7, 0) && box.isFocused(), "focus input");
        if (box.getValue().equals("0")) check(s.keyPressed(GLFW.GLFW_KEY_BACKSPACE, 0, 0), "clear initial zero");
        check(box.getValue().isEmpty(), "expected a fresh input");
        for (char c : value.toCharArray()) check(s.charTyped(c, 0), "type input");
        check(box.getValue().equals(value), "input truncated or clamped: " + value);
    }

    private void prepare(ServerPlayer p, BlockPos start) {
        goods = start.north(2);
        till = start.west(2);
        var level = p.serverLevel();
        level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
        var box = (Container) level.getBlockEntity(goods);
        box.setItem(0, new ItemStack(Items.PAPER, 27));
        box.setChanged();
        p.getInventory().setItem(9, new ItemStack(Items.PAPER));
        p.getInventory().setItem(10, new ItemStack(Items.DIAMOND));
        p.inventoryMenu.broadcastChanges();
        register(goods, Step.GOODS, DeskDriver.Action.PAPER);
        register(till, Step.TILL, DeskDriver.Action.TILL);
    }

    private void register(BlockPos pos, Step step, DeskDriver.Action action) {
        server("aim " + action, p -> { aim(p, pos); return true; });
        waitFor("target " + action, mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos));
        server("register " + action, p -> desk.follow(CampPage.current(p.serverLevel().getServer(), p.getUUID()),
                now, step, action));
    }

    private void shop(String event, int limit, boolean open) {
        server(event, p -> {
            var level = p.serverLevel();
            var reply = JournalBusiness.read(level.getServer(), p.getUUID(), level.dimension());
            var view = reply.view();
            check(reply.result() == JournalBusiness.Result.READY && view.enabled() && view.limit() == limit
                    && view.shop() != null && view.shop().open() == open && goods.equals(view.shop().goods())
                    && till.equals(view.shop().till()) && view.shop().product().keep() == 3
                    && view.shop().product().price() == 24 && view.shop().sold() == 0, event + ": " + view);
            check(((Container) level.getBlockEntity(goods)).countItem(Items.PAPER) == 27
                    && ((Container) level.getBlockEntity(till)).isEmpty()
                    && p.getInventory().countItem(Items.PAPER) == 1, "stock or cash changed: " + event);
            log("consent: " + event + " / open=" + open + " limit=" + limit + " stock=27 keep=3 sales=0");
            return true;
        });
    }

    private void oneTradeReview(String route) {
        review(route, TERM + "business");
        act("read one-trade terms", s -> {
            var terms = lines(s, TERM + "business");
            check(terms.size() == 1, "one shop terms line");
            var args = ((TranslatableContents) terms.getFirst().getContents()).getArgs();
            check(args.length == 4 && args[0].equals(Items.PAPER.getDescription())
                    && args[1].toString().equals("24") && args[2].toString().equals("3")
                    && args[3].toString().equals("1"), "terms must retain price 24, reserve 3 and limit 1");
        });
    }

    private void openOne(String route) {
        press(U + "confirm");
        accepted(route, true, "base.opened");
        act("opening receipt limit", s -> {
            desk.requireLine("base.opened", null, "1");
            desk.requireLine("base.state", null, "24", "3", "1");
        });
        shop(route, 1, true);
    }

    private void stop() {
        link("base stop");
        accepted("base stop", false, "base.stopped");
        press(U + "back");
        shop("stopped", 1, false);
    }

    private void reopening() {
        shop("registered", 2, false);
        openDesk("shop");
        press(D + "do.open");
        act("set one trade", s -> {
            DeskDriver.expect(s, "JournalForm");
            check(field(s).getValue().equals("2"), "fresh shift limit");
            click(s, MINUS);
            check(field(s).getValue().equals("1") && !button(s, MINUS).active, "one is the minimum");
        });
        press(U + "next");
        oneTradeReview("base open 1");
        shop("limit draft", 2, false);
        openOne("base open 1");
        stop();

        // Use both unnumbered paths. The ordinary shop button has an explicit limit and cannot catch this bug.
        press(D + "do.status");
        accepted("base status", false, "base.rest");
        act("closed shop receipt", s -> desk.requireLine("base.state", null, "24", "3", "1"));
        link("base open");
        oneTradeReview("base open");
        shop("bare receipt preview", 1, false);
        capture("reopen-review");
        press(U + "cancel");
        shop("reopen cancelled", 1, false);
        press(U + "more");
        menu("base open");
        oneTradeReview("base open");
        shop("bare menu preview", 1, false);
        openOne("base open");
        capture("reopened");
        press(U + "back");
        press(U + "back");
        closeDesk();
    }

    // JournalCare.read has already looked up this owner's book. Use its non-creating lookup
    // and the native NBT serializer: NeoForge queues the file write on an IO worker.
    private static CompoundTag lookoutData(ServerPlayer player) throws ReflectiveOperationException {
        var find = Class.forName("longlong.worksite.LookoutBook")
                .getDeclaredMethod("find", ServerPlayer.class, boolean.class);
        find.setAccessible(true);
        var book = (SavedData) find.invoke(null, player, false);
        check(book != null, "missing owner lookout book");
        return book.save(new CompoundTag(), player.serverLevel().getServer().overworld().registryAccess());
    }

    private void careState(String event, boolean enabled, boolean quiet, boolean checkHistory) {
        server(event, p -> {
            var level = p.serverLevel();
            var server = level.getServer();
            var reply = JournalCare.read(server, p.getUUID(), level.dimension());
            var state = reply.snapshot();
            check(reply.result() == JournalCare.Result.READY && state.enabled() == enabled && state.quiet() == quiet
                    && state.shopOpen() && state.materials() && state.cooperation()
                    && NAME.equals(state.preferences().name()), event + ": " + state);
            check(p.getInventory().countItem(Items.DIAMOND) == 1, "material must stay in the bag");
            if (checkHistory) {
                // A quiet flag alone cannot establish that cancellation kept or permanent off forgot the material.
                var data = lookoutData(p);
                var seen = data.getCompound("seen");
                check(data.getInt("version") == 1 && data.contains("enabled", Tag.TAG_BYTE)
                        && data.getBoolean("enabled") == enabled && data.contains("seen", Tag.TAG_COMPOUND)
                        && NAME.equals(data.getCompound("care").getString("name"))
                        && (enabled ? seen.getBoolean("diamond") : seen.isEmpty()), event + ": serialized material history");
            }
            log("consent: " + event + " / enabled=" + enabled + " quiet=" + quiet
                    + (checkHistory ? " / NBT seen.diamond=" + enabled : ""));
            return true;
        });
    }

    private void chooseTip(Entry entry, String key, String action) {
        if (entry == Entry.SETTINGS) {
            ready("JournalCareScreen", C + key);
            press(C + key);
        } else menu("lookout " + action);
    }

    private void tipAction(Entry entry, String key, String action) {
        chooseTip(entry, key, action);
        String route = "lookout " + action;
        if (action.equals("quiet")) {
            accepted(route, false, "lookout.quiet");
        } else {
            review(route, TERM + "lookout." + action);
            press(U + "confirm");
            accepted(route, true, "lookout.on");
        }
        press(U + "back");
        careState(entry + " " + action, true, action.equals("quiet"), false);
    }

    private void reminderCycle(Entry entry) {
        tipAction(entry, "enable", "on");
        tipAction(entry, "focus", "quiet");
        chooseTip(entry, "disable", "off");
        review("lookout off", C + "disable.detail");
        careState(entry + " off preview while quiet", true, true, true);
        capture(entry == Entry.SETTINGS ? "settings-forget" : "friends-forget");
        press(U + "cancel");
        careState(entry + " off cancelled", true, true, true);
        tipAction(entry, "resume", "resume");

        chooseTip(entry, "disable", "off");
        review("lookout off", C + "disable.detail");
        careState(entry + " off preview after resume", true, false, true);
        act("confirm once", s -> {
            DeskDriver.press(s, U + "sure");
            check(control(s, U + "sure") == null && displayed(s, "review") == null
                    && Boolean.TRUE.equals(displayed(s, "submitted")), "approval still redeemable in the UI");
        });
        accepted("lookout off", true, "lookout.off");
        act("new opt-in required", s -> check(button(s, JournalLabels.label("lookout on")).active
                && find(s, JournalLabels.label("lookout resume")) == null, "off offered a silent resume"));
        press(U + "back");
        careState(entry + " off confirmed", false, false, true);
    }

    private void deniedResume(Entry entry) {
        menu("lookout resume");
        review("lookout resume", TERM + "lookout.resume");
        press(U + "confirm");
        refused("lookout resume", "lookout.consent");
        if (entry == Entry.FRIENDS) capture("resume-denied");
        press(U + "back");
        careState(entry + " resume denied", false, false, false);
    }

    private void reminders() {
        openDesk("friends");
        press(J + "do.settings");
        ready("JournalSettingsScreen", J + "settings.tab.companion");
        press(J + "settings.tab.companion");
        ready("JournalCareScreen", C + "enable");
        act("save a preference independent of consent", s -> type(s, NAME));
        press(C + "save");
        ready("JournalCareScreen", C + "enable");
        careState("name alone", false, false, false);
        reminderCycle(Entry.SETTINGS);
        ready("JournalCareScreen", C + "enable");
        act("off in settings", s -> check(!control(s, C + "disable").active && control(s, C + "resume") == null,
                "permanent off should require enable"));
        press(C + "back");
        ready("JournalSettingsScreen", J + "settings.back");
        press(J + "settings.back");

        press(D + "friends");
        press(U + "more");
        deniedResume(Entry.SETTINGS);
        reminderCycle(Entry.FRIENDS);
        deniedResume(Entry.FRIENDS);
        press(U + "back");
        shop("reminder changes preserved the open shop", 1, true);
        press(D + "shop");
        press(D + "do.status");
        accepted("base status", false, "base.working");
        stop();
        closeDesk();
    }

    private void village(ServerPlayer owner, BlockPos pos) {
        var level = owner.serverLevel();
        var buyer = EntityType.VILLAGER.create(level);
        check(buyer != null, "create real villager");
        buyer.setVillagerData(buyer.getVillagerData().setProfession(VillagerProfession.CLERIC).setLevel(1));
        buyer.setNoAi(true);
        buyer.setPersistenceRequired();
        buyer.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 180, 0);
        check(level.addFreshEntity(buyer), "spawn cleric");
        var offers = buyer.getOffers();
        var trade = offers.stream().filter(o -> o.getCostA().is(Items.ROTTEN_FLESH) && o.getCostB().isEmpty()
                && o.getResult().is(Items.EMERALD) && !o.isOutOfStock()).findFirst().orElseThrow();
        int row = offers.indexOf(trade) + 1, price = trade.getCostA().getCount();
        int remaining = trade.getMaxUses() - trade.getUses();
        check(row > 0 && offers.size() < 100, "small native offer list");
        var id = buyer.getUUID();
        owner.lookAt(EntityAnchorArgument.Anchor.EYES, buyer.getEyePosition());
        waitFor("real cleric in crosshair", mc -> mc.hitResult instanceof EntityHitResult hit
                && id.equals(hit.getEntity().getUUID()));
        openDesk("friends");
        press(U + "more");
        menu("@more/crew");
        missingOffer("100");
        missingOffer("2147483647");
        menu("crew invite");
        act("type native row", s -> type(s, Integer.toString(row)));
        press(U + "next");
        review("crew invite " + row, TERM + "offer");
        act("compare visible quote with native trade", s -> {
            var offer = (TranslatableContents) lines(s, TERM + "offer").getFirst().getContents();
            var args = offer.getArgs();
            check(args.length == 4 && args[0].equals(row) && args[1].equals(Items.ROTTEN_FLESH.getDescription())
                    && args[2].equals(price) && args[3].equals(remaining),
                    "wrong row, price or availability: " + offer);
        });
        capture("real-offer");
        press(U + "cancel");
        press(U + "cancel");
        noInvitation();
        press(U + "back");
        press(U + "back");
        closeDesk();
        server("no sale or invitation", p -> {
            check(trade.getUses() == 0 && !buyer.isTrading() && p.getInventory().countItem(Items.EMERALD) == 0,
                    "preview or missing row spent the native offer");
            log("consent: native offers=" + offers.size() + " row=" + row + " price=" + price
                    + "; 100 and 2147483647 refused, no invitation");
            return true;
        });
    }

    private void missingOffer(String row) {
        menu("crew invite");
        act("enter unavailable row " + row, s -> {
            DeskDriver.expect(s, "JournalForm");
            if (row.equals("100")) type(s, row);
            else {
                type(s, "2147483648");
                check(!button(s, ui("next")).active, "overflow must not become automatic selection");
                check(s.keyPressed(GLFW.GLFW_KEY_BACKSPACE, 0, 0) && s.charTyped('7', 0)
                        && field(s).getValue().equals(row), "edit back to maximum integer");
            }
        });
        press(U + "next");
        review("crew invite " + row, TERM + "crew.invite");
        act("no invented quote", s -> check(lines(s, TERM + "offer").isEmpty(), "out-of-range row became a quote"));
        press(U + "confirm");
        refused("crew invite " + row, "crew.no_offer");
        if (row.equals("100")) capture("missing-offer");
        press(U + "back");
        noInvitation();
    }

    private void noInvitation() {
        menu("crew status");
        accepted("crew status", false, "crew.start");
        press(U + "back");
    }
}
