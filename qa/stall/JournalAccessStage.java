package ourscraft.trial;

import com.dwinovo.numen.entity.NumenPlayer;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Predicate;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalAccess.Presence;
import longlong.worksite.JournalAccess.Right;
import longlong.worksite.LanternWalk;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.Trial.*;

/** Private survival save. The fixture supplies actors and stock; the journal issues every grant. */
final class JournalAccessStage implements Stage {
    private static final String J = "craftai.journal.";
    private static final String A = J + "connections.";
    private static final String S = J + "settings.";

    // Expected routes and receipt keys, never sent to the server by this stage.
    private enum Edit {
        SELECT("connect", "connected", true),
        FOLLOW("allow-follow", "follow_enabled", true),
        DELIVERY("allow-delivery", "delivery_enabled", true),
        NO_FOLLOW("disallow-follow", "follow_disabled", false),
        NO_DELIVERY("disallow-delivery", "delivery_disabled", false),
        REMOTE("base remote on", "base.remote_on", true),
        NO_REMOTE("base remote off", "base.remote_off", false),
        DISCONNECT("disconnect", "disconnected", true);

        final String route, receipt;
        final boolean review;

        Edit(String route, String receipt, boolean review) {
            this.route = route;
            this.receipt = receipt;
            this.review = review;
        }

        String buttonKey() { return A + "action." + name().toLowerCase(Locale.ROOT); }
        String approval() { return this == DISCONNECT ? "sure" : "confirm"; }
    }

    private enum Pair {
        NONE, READ_ONLY, FOLLOW_ONLY, DELIVERY_ONLY, BOTH;

        boolean follow() { return this == FOLLOW_ONLY || this == BOTH; }
        boolean delivery() { return this == DELIVERY_ONLY || this == BOTH; }
    }

    private enum Station { NONE, GOODS, QQ }
    private record State(Pair pair, Station station) {}
    private record Step(String name, Predicate<Minecraft> client, Predicate<ServerPlayer> server) {}

    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final DeskDriver desk = new DeskDriver();
    private State planned = new State(Pair.NONE, Station.NONE);
    private CompletableFuture<Boolean> pending;
    private int now, since, next;
    private UUID owner, companion;
    private String companionName;
    private BlockPos goods;
    // Client thread only.
    private Screen panel;
    private long nextPress;

    @Override public boolean tick(ServerPlayer player, BlockPos site, Villager customer, int tick) throws Exception {
        var level = player.serverLevel();
        var server = level.getServer();
        if (tick == 0) owner = player.getUUID();
        check(customer == null && owner.equals(player.getUUID()) && server.isSingleplayerOwner(player.getGameProfile())
                && !server.isPublished() && !player.hasPermissions(2)
                && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "private survival owner, no cheats");
        if (tick == 0) {
            var body = CompanionSetup.prepare(player, site, false);
            companion = body.getUUID();
            companionName = body.getDisplayName().getString();
            goods = site.north(2);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, body.getBoundingBox().getCenter());
            plan();
            next = 18;
        }
        now = tick;
        Step step = steps.getFirst();
        check(tick - since < 240, "journalaccess stalled: " + step.name());
        if (pending != null) {
            if (!pending.isDone()) return false;
            boolean done;
            try {
                done = pending.join();
            } catch (CompletionException failure) {
                throw new AssertionError("journalaccess: " + step.name(), failure.getCause());
            }
            pending = null;
            if (done) return advance();
        }
        if (tick < next) return false;
        if (step.server() != null) return step.server().test(player) && advance();

        var mc = Minecraft.getInstance();
        var dimension = level.dimension();
        pending = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && !server.isPublished() && mc.player != null
                    && owner.equals(mc.player.getUUID()) && mc.level != null && dimension.equals(mc.level.dimension()),
                    "access session changed");
            check(!(mc.screen instanceof ChatScreen), "journalaccess opened chat");
            return mc.getOverlay() == null && step.client().test(mc);
        });
        next = tick + 4;
        return false;
    }

    private boolean advance() {
        steps.removeFirst();
        since = now;
        if (!steps.isEmpty()) return false;
        log("PASS journalaccess: owned companion, reviews and cancellations, independent grants, same-peer reset, "
                + "withdrawals, goods-only QQ gate and disconnect; no chat screen");
        return true;
    }

    private void client(String name, Predicate<Minecraft> step) { steps.add(new Step(name, step, null)); }
    private void server(String name, Predicate<ServerPlayer> step) { steps.add(new Step(name, null, step)); }

    private void plan() {
        observe("summoned but not selected", planned);
        client("actual companion under crosshair", mc -> mc.screen == null && aimingAtCompanion(mc));
        openSettings();
        page("connect");
        controls(planned, false, "unselected");
        exchange(Edit.SELECT, null);
        pair(Edit.SELECT, Pair.READ_ONLY);
        controls(planned, false, "read-only");
        exchange(Edit.FOLLOW, null);
        pair(Edit.FOLLOW, Pair.FOLLOW_ONLY);
        exchange(Edit.DELIVERY, null);
        pair(Edit.DELIVERY, Pair.BOTH);
        pair(Edit.NO_DELIVERY, Pair.FOLLOW_ONLY);
        pair(Edit.DELIVERY, Pair.BOTH);
        controls(planned, false, "both");
        exchange(Edit.SELECT, null); // Cancelling a re-selection must preserve both grants.
        pair(Edit.SELECT, Pair.READ_ONLY);
        controls(planned, false, "reselected");
        pair(Edit.DELIVERY, Pair.DELIVERY_ONLY);
        pair(Edit.FOLLOW, Pair.BOTH);
        pair(Edit.NO_FOLLOW, Pair.DELIVERY_ONLY);
        pair(Edit.FOLLOW, Pair.BOTH);

        press(A + "back");
        page("permissions");
        press(A + "tab.advice");
        controls(planned, true, "no-station");
        client("click disabled QQ control", mc -> {
            var key = DeskDriver.control(mc.screen, Edit.REMOTE.buttonKey());
            check(key != null && !key.active, "no station must block QQ permission");
            mc.screen.mouseClicked(key.getX() + key.getWidth() / 2., key.getY() + key.getHeight() / 2., 0);
            check(mc.screen == panel, "disabled QQ control opened an action");
            return true;
        });
        observe("no QQ grant without stock registration", planned);
        closeSettings();

        registerStock();
        openSettings();
        page("permissions");
        press(A + "tab.advice");
        controls(planned, true, "goods-only");
        exchange(Edit.REMOTE, null);
        exchange(Edit.REMOTE, new State(Pair.BOTH, Station.QQ));
        controls(planned, true, "qq-on");
        exchange(Edit.NO_REMOTE, new State(Pair.BOTH, Station.GOODS));
        exchange(Edit.REMOTE, new State(Pair.BOTH, Station.QQ));
        press(A + "tab.peer");
        controls(planned, false, null);
        exchange(Edit.DISCONNECT, null);
        exchange(Edit.DISCONNECT, new State(Pair.NONE, Station.GOODS));
        controls(planned, false, "disconnected");
        press(A + "tab.advice");
        controls(planned, true, "qq-revoked");
        closeSettings();
        observe("disconnect retained the unopened station, no remaining permissions", planned);
    }

    private void openSettings() {
        client("press J", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            mc.getToasts().clear();
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_J));
            return true;
        });
        client("journal settings gear", mc -> {
            if (!DeskDriver.deskReady(mc.screen)) return false;
            DeskDriver.press(mc.screen, J + "do.settings");
            return true;
        });
    }

    private void page(String name) {
        client("settings tab " + name, mc -> {
            DeskDriver.expect(mc.screen, "JournalSettingsScreen");
            var key = DeskDriver.control(mc.screen, S + "tab." + name);
            if (key == null || !key.active) return false;
            click(mc.screen, key);
            return true;
        });
        client("loaded " + name, mc -> {
            title(mc.screen, "JournalAccessScreen", Component.translatable(A + name));
            panel = mc.screen;
            return loaded(mc.screen);
        });
    }

    private void press(String key) {
        client(key, mc -> {
            var button = DeskDriver.control(mc.screen, key);
            if (button == null || !button.active) return false;
            DeskDriver.press(mc.screen, key);
            return true;
        });
    }

    private void closeSettings() {
        press(A + "back");
        press(S + "back");
        client("close journal", mc -> {
            DeskDriver.expect(mc.screen, "CampScreen");
            click(mc.screen, Component.literal("×"));
            panel = null;
            return true;
        });
        client("world with empty cursor", mc -> mc.screen == null && mc.player.containerMenu.getCarried().isEmpty());
    }

    private boolean aimingAtCompanion(Minecraft mc) {
        return mc.hitResult instanceof EntityHitResult hit && hit.getEntity().getUUID().equals(companion);
    }

    private boolean loaded(Screen screen) {
        check(screen == panel, "lost the access page");
        var other = DeskDriver.control(screen, A + "action.permissions");
        if (other == null) other = DeskDriver.control(screen, A + "action.connect");
        return other != null && other.active;
    }

    private void controls(State expected, boolean advice, String shot) {
        client("access controls " + expected + (advice ? " QQ" : " peer"), mc -> {
            if (!loaded(mc.screen)) return false;
            boolean selected = expected.pair != Pair.NONE;
            if (advice) {
                require(Edit.REMOTE, selected && expected.station == Station.GOODS);
                require(Edit.NO_REMOTE, expected.station == Station.QQ);
                var idea = DeskDriver.control(panel, A + "action.one");
                check(idea != null && !idea.active, "no suggestions while the station is closed");
            } else {
                require(Edit.SELECT, true);
                require(Edit.DISCONNECT, selected);
                require(Edit.FOLLOW, selected && !expected.pair.follow());
                require(Edit.NO_FOLLOW, expected.pair.follow());
                require(Edit.DELIVERY, selected && !expected.pair.delivery());
                require(Edit.NO_DELIVERY, expected.pair.delivery());
            }
            if (shot != null) photo("access-" + shot);
            return true;
        });
    }

    private void require(Edit edit, boolean active) {
        var key = DeskDriver.control(panel, edit.buttonKey());
        check(key != null && key.active == active, edit + " should be " + (active ? "enabled" : "disabled"));
    }

    private void pair(Edit edit, Pair after) {
        exchange(edit, new State(after, planned.station));
    }

    /** A null result means click Cancel. Capture immutable expectations now, not from the UI under test. */
    private void exchange(Edit edit, State result) {
        var before = planned;
        boolean cancel = result == null;
        String label = (cancel ? "cancel " : "accept ") + edit;
        client("click " + edit, mc -> {
            if (!loaded(mc.screen) || Util.getMillis() < nextPress) return false;
            if (edit == Edit.SELECT) check(aimingAtCompanion(mc), "selection ray changed");
            DeskDriver.press(panel, edit.buttonKey());
            nextPress = Util.getMillis() + 500; // Respect the page's duplicate-click interval across returns.
            return true;
        });
        if (edit.review) {
            client("read terms for " + label, mc -> {
                var screen = mc.screen;
                if (!DeskDriver.ready(screen, edit.route)) return false;
                var approve = button(screen, ui(edit.approval()));
                var key = J + "action." + edit.route.replace(' ', '.');
                check(!lines(screen, key).isEmpty() && button(screen, ui("cancel")).active, "missing terms: " + key);
                if (edit == Edit.SELECT) {
                    check(lines(screen, J + "action.person").stream().anyMatch(line ->
                                    line.getString().contains(companionName)),
                            "selection preview should name the actual companion");
                    check(button(screen, ui("retarget")).active, "can change the selection before applying");
                }
                var more = find(screen, Component.literal("↓"));
                if (more != null && more.active) {
                    check(!approve.active, "unread terms for " + edit);
                    click(screen, more);
                    return false;
                }
                check(approve.active, "disabled after reading " + edit);
                if (cancel && edit == Edit.SELECT && before.pair == Pair.NONE) photo("access-select-review");
                if (cancel && edit == Edit.DISCONNECT) photo("access-disconnect-review");
                return true;
            });
            observe("preview " + edit, before);
            press(J + "ui." + (cancel ? "cancel" : edit.approval()));
        }
        if (!cancel) {
            client("receipt " + edit, mc -> {
                if (!receipt(mc.screen, edit.route, edit.review, true, edit.receipt)) return false;
                click(mc.screen, ui("back"));
                return true;
            });
            planned = result;
        }
        observe(label, planned);
        controls(planned, edit == Edit.REMOTE || edit == Edit.NO_REMOTE, null);
    }

    private void registerStock() {
        server("place unregistered chest and sample", player -> {
            var level = player.serverLevel();
            level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
            var chest = (ChestBlockEntity) level.getBlockEntity(goods);
            chest.setItem(0, new ItemStack(Items.PAPER, 27));
            chest.setChanged();
            player.getInventory().setItem(9, new ItemStack(Items.PAPER));
            player.inventoryMenu.broadcastChanges();
            aim(player, goods);
            return true;
        });
        observe("placing a chest is not permission", planned);
        client("actual chest and sample visible", mc -> mc.screen == null
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && goods.equals(hit.getBlockPos()) && mc.player.getInventory().getItem(9).is(Items.PAPER));
        server("register stock via J, sample picker and review", player -> {
            var page = CampPage.current(player.serverLevel().getServer(), owner);
            if (!desk.follow(page, now, LanternWalk.Step.GOODS, DeskDriver.Action.PAPER, null, "access-stock"))
                return false;
            desk.requireLine("base.stock_once", "27", "3", "24");
            return true;
        });
        planned = new State(Pair.BOTH, Station.GOODS);
        observe("goods granted without opening or remote access", planned);
    }

    private void observe(String label, State expected) {
        server(label, player -> {
            var level = player.serverLevel();
            var server = level.getServer();
            check(server.getPlayerList().getPlayer(companion) instanceof NumenPlayer body
                    && body.isAlive() && body.serverLevel() == level && owner.equals(body.getOwnerUuid())
                    && body.resolveOwnerPlayer() == player, label + ": lost the real owned companion");
            var access = JournalAccess.read(server, owner, level.dimension());
            check(access != null && access.cooperation() && access.baseEnabled() && access.stall() == null,
                    label + ": wrong access context");
            var peer = access.peer();
            boolean selected = expected.pair != Pair.NONE;
            check(peer.selected() == selected && peer.live() == selected && !peer.moving(),
                    label + ": selection or session mismatch");
            if (selected) {
                check(peer.presence() == Presence.HERE && peer.tag().equals(companion.toString().substring(0, 8))
                        && peer.dimension().equals(level.dimension().location().toString()),
                        label + ": wrong companion or dimension");
            } else {
                check(peer.presence() == Presence.NONE && peer.tag().isEmpty() && peer.dimension().isEmpty(),
                        label + ": selection survived despite an unbound save");
            }
            check(peer.follow() == (expected.pair.follow() ? Right.ON : Right.OFF)
                    && peer.delivery() == (expected.pair.delivery() ? Right.ON : Right.OFF),
                    label + ": wanted " + expected.pair + ", got follow=" + peer.follow() + ", delivery=" + peer.delivery());

            var camp = CampPage.current(server, owner);
            boolean registered = expected.station != Station.NONE;
            boolean remote = expected.station == Station.QQ;
            var station = access.station();
            check((station != null) == registered && camp.configured() == registered && camp.remote() == remote
                    && !camp.till() && !camp.working() && camp.sales() == 0 && camp.receipts().isEmpty(),
                    label + ": unexpected registration, QQ permission or business activity");
            if (registered) {
                check(station.remote() == remote && !station.ideas() && station.remaining() == 0
                        && goods.equals(station.shop().goods()) && !station.shop().open()
                        && camp.product() == Items.PAPER && camp.keep() == 3 && camp.price() == 24,
                        label + ": stock terms or unrelated grant changed");
                check(level.getBlockEntity(goods) instanceof ChestBlockEntity chest && chest.countItem(Items.PAPER) == 27
                        && player.getInventory().countItem(Items.PAPER) == 1, label + ": stock or sample changed");
            }
            log("access: " + label + " | selected=" + peer.selected() + " live=" + peer.live()
                    + " follow=" + peer.follow() + " delivery=" + peer.delivery()
                    + " goods=" + camp.configured() + " QQ=" + camp.remote());
            return true;
        });
    }
}
