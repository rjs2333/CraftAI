package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalBusiness;
import longlong.worksite.JournalBusiness.Preferences;
import longlong.worksite.JournalMemory;
import longlong.worksite.JournalMemory.Topic;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.DeskDriver.control;
import static ourscraft.trial.Trial.*;

/** Preferences and their consumers in a fresh survival world. Every edit goes through a visible widget. */
final class JournalSwitchStage implements Stage {
    private static final String J = "craftai.journal.", S = J + "settings.", B = J + "business.";
    private static final String M = J + "memory.", V = J + "media05.", A = J + "connections.";
    private static final String ALBUM = "craftai.command.album.";
    private static final String CAPTION = "云上的小站";
    private enum Shop { UNMARKED, CLOSED, OPEN }
    private record Move(String name, Predicate<Minecraft> client, Predicate<ServerPlayer> server) {}
    private final ArrayDeque<Move> moves = new ArrayDeque<>();
    private final DeskDriver desk = new DeskDriver();
    private CompletableFuture<Boolean> input;
    private int now, since, next;
    private BlockPos goods, till;
    private Screen settings;

    @Override public boolean tick(ServerPlayer player, BlockPos start, Villager buyer, int tick) {
        var server = player.serverLevel().getServer();
        check(!server.isPublished() && server.isSingleplayerOwner(player.getGameProfile())
                && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && !player.hasPermissions(2),
                "journalswitch requires the private survival owner, no cheats");
        if (tick == 0) {
            check(buyer == null, "no customer fixture");
            prepare(player, start);
            openSettings();
            business();
            media();
            memory();
            permissions();
        }
        now = tick;
        var move = moves.getFirst();
        check(now - since < 320, "journalswitch stalled: " + move.name());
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
        if (now < next) return false;
        if (move.server() != null) return move.server().test(player) && advance();
        var mc = Minecraft.getInstance();
        var owner = player.getUUID();
        var dimension = player.serverLevel().dimension();
        input = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && mc.player != null && owner.equals(mc.player.getUUID())
                    && mc.level != null && dimension.equals(mc.level.dimension()), "journalswitch session changed");
            check(!(mc.screen instanceof ChatScreen), "unexpected chat");
            return mc.getOverlay() == null && move.client().test(mc);
        });
        next = now + 4;
        return false;
    }

    private boolean advance() {
        moves.removeFirst();
        since = now;
        return moves.isEmpty();
    }

    private void waitFor(String name, Predicate<Minecraft> action) { moves.add(new Move(name, action, null)); }
    private void server(String name, Predicate<ServerPlayer> action) { moves.add(new Move(name, null, action)); }
    private void act(String name, Consumer<Screen> action) {
        waitFor(name, mc -> { action.accept(mc.screen); return true; });
    }

    private void press(String key) { act(key, s -> DeskDriver.press(s, key)); }
    private void capture(String name) { act(name, s -> photo("switch-" + name)); }

    private static AbstractButton require(Screen screen, String key, boolean enabled) {
        var b = control(screen, key);
        check(b != null && b.active == enabled, "expected " + key + " enabled=" + enabled);
        return b;
    }

    private void ready(String type, String key) {
        waitFor(type + ": " + key, mc -> {
            DeskDriver.expect(mc.screen, type);
            var b = control(mc.screen, key);
            return b != null && b.active;
        });
    }

    private void openSettings() {
        waitFor("foreground world for J", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        waitFor("desk from J", mc -> DeskDriver.deskReady(mc.screen));
        press(J + "do.settings");
        ready("JournalSettingsScreen", S + "tab.business");
        act("settings parent", s -> settings = s);
    }

    private void home() {
        ready("JournalSettingsScreen", S + "tab.business");
        act("same settings parent", s -> check(s == settings, "returned to another settings screen"));
    }

    private void closeToWorld(String type) {
        act("close " + type, s -> {
            DeskDriver.expect(s, type);
            click(s, Component.literal("×"));
        });
        waitFor("world with empty cursor", mc -> mc.screen == null && mc.player.containerMenu.getCarried().isEmpty());
    }

    private void prepare(ServerPlayer player, BlockPos start) {
        goods = start.north(2);
        till = start.west(2);
        var level = player.serverLevel();
        level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
        var chest = (Container) level.getBlockEntity(goods);
        chest.setItem(0, new ItemStack(Items.PAPER, 27));
        chest.setItem(1, new ItemStack(Items.SUGAR_CANE, 3));
        chest.setChanged();
        player.getInventory().setItem(9, new ItemStack(Items.PAPER));
        player.inventoryMenu.broadcastChanges();
        state("before preferences", Shop.UNMARKED, Preferences.DEFAULT);
    }

    private static CampPage facts(ServerPlayer p) {
        return CampPage.current(p.serverLevel().getServer(), p.getUUID());
    }

    private void state(String name, Shop expected, Preferences preferences) {
        server(name, p -> {
            var level = p.serverLevel();
            var reply = JournalBusiness.read(level.getServer(), p.getUUID(), level.dimension());
            var access = JournalAccess.read(level.getServer(), p.getUUID(), level.dimension());
            var camp = facts(p);
            check(reply.result() == JournalBusiness.Result.READY && reply.view().enabled()
                    && preferences.equals(reply.view().preferences()), name + ": actual preferences " + reply.view());
            boolean granted = expected != Shop.UNMARKED, open = expected == Shop.OPEN;
            var shop = reply.view().shop();
            check((shop != null) == granted && camp.configured() == granted && camp.working() == open
                    && camp.till() == granted && !camp.bench() && !camp.path() && camp.annex().isEmpty()
                    && !camp.remote() && camp.ideas() == 0, name + ": wrong grant or work state");
            if (granted) check(goods.equals(shop.goods()) && till.equals(shop.till()) && shop.open() == open
                    && shop.product().keep() == 3 && shop.product().price() == 24, name + ": station terms");
            check(access != null && access.cooperation() && access.baseEnabled() && access.stall() == null
                    && (access.station() != null) == granted && !access.peer().selected() && !access.peer().live()
                    && access.peer().follow() == JournalAccess.Right.OFF && access.peer().delivery() == JournalAccess.Right.OFF,
                    name + ": unexpected peer, permissions or stall");
            if (granted) check(!access.station().remote() && !access.station().ideas(),
                    name + ": local opening must not authorize remote access or advice");
            var chest = (Container) level.getBlockEntity(goods);
            check(chest.countItem(Items.PAPER) == 27 && chest.countItem(Items.SUGAR_CANE) == 3
                    && ((Container) level.getBlockEntity(till)).isEmpty()
                    && ItemStack.matches(p.getInventory().getItem(9), new ItemStack(Items.PAPER))
                    && camp.receipts().isEmpty() && camp.sales() == 0 && camp.earned() == 0 && camp.crafted() == 0
                    && camp.requested() == 0 && camp.limit() == 2, name + ": inventory, spend or task changed");
            log("switch: " + name + " / " + expected + " / " + preferences + " / paper 27 + sample, cane 3, sales 0");
            return true;
        });
    }

    private void business() {
        press(S + "tab.business");
        ready("JournalBusinessScreen", B + "goods");
        press(B + "tab.stock");
        stockControls(true, true);
        press(B + "stock.auto");
        stockControls(false, true);
        press(B + "road.auto");
        stockControls(false, false);
        capture("stock-off");
        press(B + "tab.build");
        press(B + "design.off");
        ready("JournalBusinessScreen", B + "design.auto");
        act("unmarked plot", s -> {
            require(s, B + "design.off", false);
            require(s, B + "mark", false);
            require(s, B + "unmark", false);
            require(s, B + "revoke", false);
        });
        state("restrictions saved", Shop.UNMARKED, Preferences.RESTRICTED);
        capture("build-off");
        press(B + "back");
        home();
        press(S + "tab.business");
        ready("JournalBusinessScreen", B + "goods");
        press(B + "tab.stock");
        stockControls(false, false);
        preferenceReview("stock.auto", false);
        state("restoration only previewed", Shop.UNMARKED, Preferences.RESTRICTED);
        capture("restore-review");
        press(B + "cancel");
        stockControls(false, false);
        state("restoration cancelled", Shop.UNMARKED, Preferences.RESTRICTED);
        preferenceReview("stock.auto", false);
        press(B + "confirm");
        stockControls(true, false);
        preferenceReview("road.auto", false);
        press(B + "confirm");
        stockControls(true, true);
        press(B + "tab.build");
        preferenceReview("design.auto", false);
        press(B + "confirm");
        ready("JournalBusinessScreen", B + "design.off");
        act("automatic design restored", s -> require(s, B + "design.auto", false));
        state("restored without authority", Shop.UNMARKED, Preferences.DEFAULT);
        press(B + "back");
        home();
    }

    private void stockControls(boolean stock, boolean torches) {
        ready("JournalBusinessScreen", B + "stock.auto");
        act("stock and torch switches", s -> {
            button(s, JournalBusiness.text("stock.auto", JournalBusiness.text(stock ? "on" : "off")));
            button(s, JournalBusiness.text("road.auto", JournalBusiness.text(torches ? "on" : "off")));
            require(s, B + "order", false);
        });
    }

    private void preferenceReview(String choice, boolean pause) {
        press(B + choice);
        waitFor("read " + choice, mc -> {
            var screen = mc.screen;
            require(screen, B + "cancel", true);
            var more = control(screen, B + "next");
            boolean last = more == null || !more.active;
            require(screen, B + (pause ? "confirm.pause" : "confirm"), last);
            if (!last) click(screen, more);
            return last;
        });
    }

    // The plus/minus widgets expose the row, unit and current value. Only those numeric controls are exercised.
    private static Component mediaStep(boolean plus, String row, String unit, int value) {
        return Component.translatable(V + (plus ? "increase" : "decrease"),
                Component.translatable(V + row), Component.translatable(V + unit, value));
    }

    private void limits(int views, int minutes) {
        act("read " + views + " views / " + minutes + " minutes", s -> {
            DeskDriver.expect(s, "JournalMediaScreen");
            for (boolean plus : new boolean[]{false, true}) {
                check(button(s, mediaStep(plus, "views", "frames", views)).active == (plus ? views < 6 : views > 1),
                        "view count boundary");
                check(button(s, mediaStep(plus, "minutes", "mins", minutes)).active == (plus ? minutes < 10 : minutes > 1),
                        "session duration boundary");
            }
            require(s, V + "save", true);
        });
    }

    private void openMedia(int views, int minutes) {
        press(S + "tab.media");
        limits(views, minutes);
    }

    private void restoreLimits() {
        act("restore frame count", s -> click(s, mediaStep(true, "views", "frames", 5)));
        act("restore duration", s -> click(s, mediaStep(true, "minutes", "mins", 9)));
        limits(6, 10);
    }

    private void media() {
        openMedia(6, 10);
        for (int value = 6; value > 1; value--) {
            var less = mediaStep(false, "views", "frames", value);
            act("reduce views", s -> click(s, less));
        }
        limits(1, 10);
        capture("media-draft");
        press(V + "cancel");
        home();
        openMedia(6, 10);
        act("reduce views", s -> click(s, mediaStep(false, "views", "frames", 6)));
        act("shorten session", s -> click(s, mediaStep(false, "minutes", "mins", 10)));
        limits(5, 9);
        press(V + "save");
        home();
        openMedia(5, 9);
        capture("media-saved");
        restoreLimits();
        press(V + "cancel");
        home();
        openMedia(5, 9);
        restoreLimits();
        press(V + "save");
        home();
        openMedia(6, 10);
        press(V + "cancel");
        home();
        act("media evidence", s -> log("switch: reopened media 6/10 after cancel, 5/9 after save and cancelled reset, 6/10 restored"));
    }

    // The normal 550x325 layout shows one row per topic. Match the column first, then the labelled row's height.
    private static AbstractButton cell(Screen s, Topic topic, String column, boolean on, boolean enabled) {
        var buttons = s.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.getMessage().getContents() instanceof TranslatableContents t
                        && t.getKey().startsWith(M + column + "."))
                .sorted(Comparator.comparingInt(AbstractButton::getY)).toList();
        check(buttons.size() == Topic.values().length, "expected all memory rows in journalswitch");
        var b = buttons.get(topic.ordinal());
        check(b.active == enabled && b.getMessage().equals(JournalMemory.text(column + (on ? ".on" : ".off"))),
                topic + " / " + column + " wrong label or availability");
        return b;
    }

    private void memoryRules(boolean automaticStock, boolean showPlace, boolean mentionPlace) {
        server("read memory rules", p -> {
            var level = p.serverLevel();
            var snapshot = JournalMemory.read(level.getServer(), p.getUUID(), level.dimension());
            var automatic = EnumSet.complementOf(EnumSet.of(Topic.HERE));
            var shown = EnumSet.allOf(Topic.class);
            var mentioned = EnumSet.allOf(Topic.class);
            if (!automaticStock) automatic.remove(Topic.STOCK);
            if (!showPlace) shown.remove(Topic.HERE);
            if (!mentionPlace) mentioned.remove(Topic.HERE);
            check(snapshot.status() == JournalMemory.Status.READY && snapshot.learning()
                    && snapshot.rules().equals(new JournalMemory.Rules(automatic, shown, mentioned)),
                    "wrong memory scope: " + snapshot);
            log("switch: stock automatic=" + automaticStock + ", H1 shown=" + showPlace + ", mentioned=" + mentionPlace);
            return true;
        });
    }

    private void openMemory() {
        press(S + "tab.memory");
        ready("JournalMemoryScreen", M + "manage");
    }

    private void restrictMemory() {
        act("manual stock memories", s -> click(s, cell(s, Topic.STOCK, "pick", true, true)));
        act("hide places", s -> click(s, cell(s, Topic.HERE, "show", true, true)));
        act("hidden places cannot be mentioned", s -> {
            cell(s, Topic.STOCK, "pick", false, true);
            cell(s, Topic.HERE, "pick", false, false);
            cell(s, Topic.HERE, "show", false, true);
            cell(s, Topic.HERE, "tell", false, false);
            require(s, M + "manage", false);
            require(s, M + "save", true);
        });
    }

    private void openAlbum() {
        press(M + "manage");
        press(M + "open_album");
        waitFor("native album", mc -> {
            var s = mc.screen;
            if (s != null && s.getClass().getSimpleName().equals("JournalExchange")) {
                check(!DeskDriver.ready(s, "album"), "album action returned a receipt instead of a view");
                return false;
            }
            DeskDriver.expect(s, "AlbumScreen");
            return true;
        });
    }

    private static EditBox caption(Screen s) {
        return s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(b -> b.visible).findFirst().orElseThrow(() -> new AssertionError("missing caption field"));
    }

    private void citation() {
        ready("AlbumScreen", ALBUM + "cite");
        act("same live place", s -> {
            var source = (TranslatableContents) require(s, ALBUM + "cite", true).getMessage().getContents();
            check(source.getArgs()[0].equals("H1"), "expected the original H1 place");
            require(s, ALBUM + "rename", true);
        });
    }

    private void hidden() {
        ready("AlbumScreen", M + "album.reveal");
        act("hidden page is absent from ordinary shelf", s -> {
            require(s, M + "album.revisit", true);
            check(control(s, ALBUM + "cite") == null && control(s, ALBUM + "rename") == null
                    && control(s, ALBUM + "delete") == null, "hidden page leaked into the shelf");
        });
    }

    private void memory() {
        openMemory();
        memoryRules(true, true, true);
        openAlbum();
        press(ALBUM + "here");
        act("type a place name", s -> {
            var field = caption(s);
            check(s.mouseClicked(field.getX() + 5, field.getY() + 5, 0) && field.isFocused(), "focus place caption");
            for (char c : CAPTION.toCharArray()) check(s.charTyped(c, 0), "type caption");
            check(field.getValue().equals(CAPTION), "typed place name");
        });
        press(ALBUM + "save");
        citation();
        capture("album-original");
        closeToWorld("AlbumScreen");

        openSettings();
        openMemory();
        restrictMemory();
        memoryRules(true, true, true);
        press(M + "cancel");
        act("draft discarded", s -> {
            require(s, M + "save", false);
            cell(s, Topic.HERE, "tell", true, true);
        });
        memoryRules(true, true, true);
        restrictMemory();
        press(M + "save");
        ready("JournalMemoryScreen", M + "manage");
        memoryRules(false, false, false);
        capture("memory-saved");
        openAlbum();
        hidden();
        capture("album-hidden");
        press(ALBUM + "pick");
        press(M + "album.manual");
        ready("AlbumScreen", M + "album.auto");
        capture("album-manual");
        press(M + "album.auto");
        ready("AlbumScreen", ALBUM + "pick");
        press(ALBUM + "shelf");
        press(M + "album.reveal");
        citation();
        capture("album-revealed");
        press(M + "album.conceal");
        hidden();
        press(M + "album.revisit");
        citation();
        press(ALBUM + "rename");
        act("title survived hiding", s -> check(caption(s).getValue().equals(CAPTION), "lost place caption"));
        press(ALBUM + "cancel");
        memoryRules(false, false, false);
        closeToWorld("AlbumScreen");

        openSettings();
        openMemory();
        act("show without allowing mentions", s -> click(s, cell(s, Topic.HERE, "show", false, true)));
        act("mention stays opt-in", s -> cell(s, Topic.HERE, "tell", false, true));
        press(M + "save");
        ready("JournalMemoryScreen", M + "manage");
        memoryRules(false, true, false);
        press(M + "defaults");
        press(M + "save");
        ready("JournalMemoryScreen", M + "manage");
        memoryRules(true, true, true);
        openAlbum();
        citation();
        act("normal shelf restored", s -> {
            require(s, ALBUM + "here_saved", true);
            check(control(s, M + "album.conceal") == null, "still temporarily revealed");
        });
        press(ALBUM + "pick");
        act("manual shelf no longer needed", s -> check(control(s, M + "album.manual") == null, "manual shelf retained"));
        closeToWorld("AlbumScreen");
        state("all settings round trips", Shop.UNMARKED, Preferences.DEFAULT);
    }

    // With an actual open shop, missing permission to request advice cannot be explained by a closed shop.
    private void register(BlockPos pos, Step step, DeskDriver.Action action) {
        server("aim at " + action, p -> { aim(p, pos); return true; });
        waitFor("pointed " + action, mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && pos.equals(hit.getBlockPos()));
        server("register " + action, p -> desk.follow(facts(p), now, step, action));
    }

    private void exchange(String route, String term, String approval) {
        waitFor("review " + route, mc -> {
            var s = mc.screen;
            if (!DeskDriver.ready(s, route)) return false;
            check(!lines(s, J + "action." + term).isEmpty(), "missing terms for " + route);
            var button = require(s, J + "ui." + approval, !hasMore(s));
            if (DeskDriver.readMore(s)) return false;
            click(s, button);
            return true;
        });
        waitFor("receipt " + route, mc -> desk.result(mc.screen, route, true) && !DeskDriver.readMore(mc.screen));
        press(J + "ui.back");
    }

    private static boolean hasMore(Screen s) {
        var down = find(s, Component.literal("↓"));
        return down != null && down.active;
    }

    private void permissions() {
        register(goods, Step.GOODS, DeskDriver.Action.PAPER);
        register(till, Step.TILL, DeskDriver.Action.TILL);
        state("explicitly marked only", Shop.CLOSED, Preferences.DEFAULT);
        openSettings();
        press(S + "tab.business");
        ready("JournalBusinessScreen", B + "open");
        press(B + "open");
        press(J + "ui.next");
        exchange("base open 2", "business", "confirm");
        ready("JournalBusinessScreen", B + "stop");
        server("first actual stock observation", p -> facts(p).stock() == 27);
        state("deliberately opened, no peer", Shop.OPEN, Preferences.DEFAULT);
        press(B + "back");
        home();
        press(S + "tab.permissions");
        ready("JournalAccessScreen", A + "action.stop");
        press(A + "tab.peer");
        act("no live peer", s -> {
            require(s, A + "action.select", true);
            for (String name : new String[]{"disconnect", "follow", "delivery", "no_follow", "no_delivery"})
                require(s, A + "action." + name, false);
        });
        press(A + "tab.advice");
        act("open shop cannot substitute for pairing", s -> {
            require(s, A + "action.connect", true);
            for (String name : new String[]{"remote", "no_remote", "one", "two", "three", "no_ideas"})
                require(s, A + "action." + name, false);
        });
        capture("unpaired-advice");
        press(A + "back");
        home();
        press(S + "tab.business");
        ready("JournalBusinessScreen", B + "stop");
        press(B + "tab.stock");
        press(B + "stock.auto");
        stockControls(false, true);
        var manual = new Preferences(false, true, "auto");
        state("narrowed while open", Shop.OPEN, manual);
        preferenceReview("stock.auto", true);
        capture("pause-review");
        press(B + "cancel");
        stockControls(false, true);
        state("pause cancelled", Shop.OPEN, manual);
        preferenceReview("stock.auto", true);
        press(B + "confirm.pause");
        stockControls(true, true);
        act("restoration paused the shop", s -> require(s, B + "stop", false));
        state("relaxation did not resume work", Shop.CLOSED, Preferences.DEFAULT);
        capture("shop-paused");
        press(B + "revoke");
        exchange("base revoke", "base.revoke", "sure");
        ready("JournalBusinessScreen", B + "tab.shop");
        act("grant released", s -> require(s, B + "revoke", false));
        press(B + "back");
        home();
        press(S + "back");
        closeToWorld("CampScreen");
        state("explicit revocation", Shop.UNMARKED, Preferences.DEFAULT);
    }
}
