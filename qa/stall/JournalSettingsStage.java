package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalCare;
import longlong.worksite.JournalMemory;
import longlong.worksite.JournalSettings;
import longlong.worksite.JournalSettingsDisplay;
import longlong.worksite.JournalSettingsPreferences.Display;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import org.lwjgl.glfw.GLFW;

import static longlong.worksite.WorkshopFeatures.Feature.*;
import static ourscraft.trial.Trial.*;

/** A fresh private survival save, without a shop, cheats or a companion. All changes go through widgets. */
final class JournalSettingsStage implements Stage {
    private static final String ROOT = "craftai.journal.";
    private static final String S = ROOT + "settings.", C = ROOT + "care.", A = ROOT + "connections.";
    private static final String B = ROOT + "business.", M = ROOT + "memory.", V = ROOT + "media05.";
    private static final String CFG = "longlong_worksite_observer.configuration.";
    private static final List<String> TABS = List.of("basic", "companion", "business", "workshop", "memory",
            "media", "connect", "permissions", "compat", "advanced");
    private static final Display QUIET = new Display(true, false);
    private static final String UI_CODE = "ourscraft:ui:1:COMPACT:QUIET";
    private static final String BASE_CODE = "ourscraft:prefs:1:COMPANION:PRESET:PRESET:PRESET:PRESET:PRESET";

    // Deliberately independent of the production enabled() calculation.
    private record State(Layer base, Layer world, Set<Feature> enabled) {}
    private static final State INITIAL = new State(Layer.defaults(), Layer.INHERIT, Set.of(Feature.values()));
    private static final State BASIC = new State(INITIAL.base(), Layer.INHERIT.withProfile(Profile.BASIC),
            Set.of(RECIPES, INVENTORY));
    private static final State CUSTOM = new State(INITIAL.base(), BASIC.world()
            .withChoice(RECIPES, Choice.OFF).withChoice(INVENTORY, Choice.OFF)
            .withChoice(LEARNING, Choice.ON).withChoice(MACHINES, Choice.ON).withChoice(COOPERATION, Choice.ON),
            Set.of(LEARNING, MACHINES, COOPERATION));
    private static final State OTHER_BASE = new State(INITIAL.base().withProfile(Profile.BASIC),
            CUSTOM.world(), CUSTOM.enabled());

    private record Step(String name, Predicate<Minecraft> input, Consumer<ServerPlayer> observation) {}
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private CompletableFuture<Boolean> pending;
    private int next, since;
    private boolean compact, reopen;
    private UUID owner;
    private Path save;
    private MinecraftServer beforeReload;
    // Screen references and the two exact, whitelisted codes are used only on the client thread.
    private Screen desk, home;
    private String visibleUi, visibleBase;

    /** Trial.extra consumes this once, after the first visit has closed all screens. */
    boolean reload() {
        boolean request = reopen;
        reopen = false;
        return request;
    }

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws IOException {
        var server = player.serverLevel().getServer();
        if (tick == 0) {
            String scenario = Files.readString(Path.of("scenario.txt")).strip();
            compact = scenario.equals("journalcompact");
            check(compact || scenario.equals("journalsettings"), "unexpected settings scenario");
            owner = player.getUUID();
            save = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            check(customer == null, "settings starts without a trade fixture");
            plan();
        }
        check(owner.equals(player.getUUID()) && server.isSingleplayerOwner(player.getGameProfile())
                && !server.isPublished() && !player.hasPermissions(2)
                && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "expected private survival owner");
        Step step = steps.getFirst();
        check(tick - since < 180, "settings: stalled at " + step.name());
        if (pending != null) {
            if (!pending.isDone()) return false;
            boolean done;
            try {
                done = pending.join();
            } catch (CompletionException failed) {
                throw new AssertionError("settings: " + step.name(), failed.getCause());
            }
            pending = null;
            if (done) return advance(tick);
        }
        if (tick < next) return false;
        if (step.observation() != null) {
            step.observation().accept(player);
            return advance(tick);
        }
        var mc = Minecraft.getInstance();
        var dimension = player.serverLevel().dimension();
        pending = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && !server.isPublished() && mc.player != null
                    && owner.equals(mc.player.getUUID()) && mc.level != null && dimension.equals(mc.level.dimension()),
                    "settings session changed");
            check(!(mc.screen instanceof ChatScreen), "settings opened chat");
            if (mc.getOverlay() != null) return false;
            return step.input().test(mc);
        });
        next = tick + 3;
        return false;
    }

    private boolean advance(int tick) {
        steps.removeFirst();
        since = tick;
        return steps.isEmpty();
    }

    private void waitFor(String name, Predicate<Minecraft> input) {
        steps.add(new Step(name, input, null));
    }

    private void act(String name, Consumer<Minecraft> action) {
        waitFor(name, mc -> { action.accept(mc); return true; });
    }

    private void observe(String name, Consumer<ServerPlayer> observation) {
        steps.add(new Step(name, null, observation));
    }

    private void plan() {
        checkpoint("initial", INITIAL);
        openDesk(true);
        help("start", ROOT + "do.help");
        openSettings();
        help("settings", S + "help");
        settingsReady(false);
        sections();
        presets();
        transfer();
        closeDesk();

        observe("request same-save reopen", p -> {
            beforeReload = p.serverLevel().getServer();
            reopen = true;
            log("settings: requesting one reopen after world and display saves");
        });
        observe("same save on a new server", p -> {
            var server = p.serverLevel().getServer();
            check(server != beforeReload, "wire JournalSettingsStage.reload() in Trial.extra");
            check(save.equals(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()), "wrong save reopened");
            beforeReload = null;
        });
        checkpoint("reloaded", CUSTOM);
        openDesk(false);
        openSettings();
        rows(CUSTOM, false, false);
        press(S + "display");
        display(QUIET, QUIET);
        press(S + "restore");
        saveAndWait("display");
        display(Display.DEFAULTS, Display.DEFAULTS);
        checkpoint("display reset only", CUSTOM);
        press(S + "world");
        press(S + "clear");
        rows(INITIAL, false, true);
        escape();
        rows(CUSTOM, false, false);
        checkpoint("cancel clear", CUSTOM);
        press(S + "clear");
        saveAndWait("world");
        rows(INITIAL, false, false);
        checkpoint("inherit restored", INITIAL);
        capture("restored");
        closeDesk();
    }

    private void openDesk(boolean inventory) {
        waitFor(inventory ? "open inventory" : "journal key after reload", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            log("settings: focused, no screen or overlay, pressing " + (inventory ? "E" : "J"));
            mc.getToasts().clear();
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(inventory ? GLFW.GLFW_KEY_E : GLFW.GLFW_KEY_J));
            return true;
        });
        if (inventory) {
            waitFor("inventory journal button laid out", mc -> {
                if (mc.screen == null) return false;
                check(mc.screen instanceof InventoryScreen, "E should open survival inventory");
                var inv = (InventoryScreen) mc.screen;
                var button = find(inv, ROOT + "ui.tab");
                return button != null && button.active && button.getX() == (inv.width - 176) / 2 + 128
                        && button.getY() == (inv.height - 166) / 2 + 61;
            });
            capture("inventory");
            press(ROOT + "ui.tab");
        }
        waitFor("home desk", mc -> {
            if (!DeskDriver.deskReady(mc.screen)) return false;
            desk = mc.screen;
            require(desk, ROOT + "do.settings", true);
            require(desk, ROOT + "do.help", true);
            return true;
        });
        press("ourscraft.desk.night");
    }

    private void openSettings() {
        press(ROOT + "do.settings");
        settingsReady(true);
    }

    private void settingsReady(boolean entering) {
        waitFor("live settings with ten tabs", mc -> {
            var screen = mc.screen;
            DeskDriver.expect(screen, "JournalSettingsScreen");
            if (!active(screen, S + "tab.companion")) return false;
            if (entering) home = screen;
            check(screen == home, "returned to a different settings instance");
            check(screen.width == (compact ? 320 : 550) && screen.height == (compact ? 240 : 325),
                    "unexpected GUI size " + screen.width + "x" + screen.height);
            check(screen.getTitle().getString().equals(compact ? "Settings" : "设置中心"), "wrong settings locale");
            for (String tab : TABS) {
                var key = require(screen, S + "tab." + tab, true);
                check(mc.font.width(key.getMessage()) <= key.getWidth() - (key.getWidth() > 90 ? 26 : 6),
                        "clipped settings tab " + tab);
            }
            bounds(screen);
            return true;
        });
    }

    private void help(String topic, String key) {
        press(key);
        act("guide: " + topic, mc -> {
            DeskDriver.expect(mc.screen, "JournalGuideHelp");
            check(id(mc.screen.getTitle()).equals(ROOT + "guide." + topic + ".title"), "wrong help topic " + topic);
            require(mc.screen, ROOT + "guide.back", true);
            bounds(mc.screen);
        });
        capture("help-" + topic);
        press(ROOT + "guide.back");
        act("back from help", mc -> check(mc.screen == (topic.equals("start") ? desk : home), "lost help parent"));
    }

    private void closeDesk() {
        press(S + "back");
        act("settings return to same desk", mc -> {
            check(mc.screen == desk, "lost desk parent");
            require(desk, ROOT + "do.settings", true);
            click(desk, desk.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                    .filter(b -> b.visible && b.getMessage().getString().equals("×")).findFirst().orElseThrow(), "close desk");
        });
        act("back in world", mc -> {
            check(mc.screen == null && mc.player.containerMenu.getCarried().isEmpty(), "expected empty cursor in world");
            desk = home = null;
        });
    }

    private void sections() {
        press(S + "tab.basic");
        rows(INITIAL, false, false);
        capture("basic");

        child("companion", "JournalCareScreen", C + "title", C + "to_work");
        act("companion name editor", mc -> {
            check(mc.screen.children().stream().anyMatch(EditBox.class::isInstance), "companion name field missing");
            require(mc.screen, C + "save", false);
        });
        capture("companion");
        back(C);

        child("business", "JournalBusinessScreen", B + "title", B + "tab.stock");
        press(B + "tab.stock");
        act("business page without a shop", mc -> {
            require(mc.screen, B + "tab.stock", false);
            require(mc.screen, B + "tab.shop", true);
        });
        capture("business");
        back(B);

        child("workshop", "JournalCareScreen", C + "title", C + "to_companion");
        act("workshop is not the companion editor", mc ->
                check(mc.screen.children().stream().noneMatch(EditBox.class::isInstance), "wrong workshop page"));
        capture("workshop");
        back(C);

        memory(true);
        child("media", "JournalMediaScreen", V + "title", V + "cancel");
        capture("media");
        press(V + "cancel");
        settingsReady(false);
        connection(true);

        child("permissions", "JournalAccessScreen", A + "permissions", A + "action.connect");
        act("no grant to revoke in a new world", mc -> {
            require(mc.screen, A + "tab.sites", true);
            require(mc.screen, A + "action.revoke", false);
            require(mc.screen, A + "action.stop", false);
        });
        capture("permissions");
        back(A);

        press(S + "tab.compat");
        act("optional mod list", mc -> {
            check(mc.screen == home, "compatibility left settings");
            require(home, S + "prev", false);
            require(home, S + "next", true);
            bounds(home);
        });
        capture("compat");
        press(S + "next");
        press(S + "prev");
        act("returned to first mod page", mc -> require(mc.screen, S + "prev", false));
        press(S + "tab.advanced");
        press(S + "refresh");
        settingsReady(false);
        act("diagnostics after refresh", mc -> {
            require(mc.screen, S + "export.display", true);
            require(mc.screen, S + "export.base", true);
            require(mc.screen, S + "enter", true);
            require(mc.screen, S + "paste", true);
            log("settings: reached all ten categories and both help topics");
        });
        capture("advanced");
        press(S + "tab.basic");
    }

    private void child(String tab, String type, String title, String readyKey) {
        press(S + "tab." + tab);
        waitFor("loaded " + tab, mc -> {
            DeskDriver.expect(mc.screen, type);
            check(id(mc.screen.getTitle()).equals(title), "wrong title for " + tab);
            if (!active(mc.screen, readyKey)) return false;
            bounds(mc.screen);
            return true;
        });
    }

    private void back(String prefix) {
        press(prefix + "back");
        settingsReady(false);
    }

    private void memory(boolean enabled) {
        child("memory", "JournalMemoryScreen", M + "title", M + "manage");
        press(M + "manage");
        act("learning gate in memory", mc -> {
            require(mc.screen, M + "open_album", enabled);
            require(mc.screen, M + "list", enabled);
        });
        capture(enabled ? "memory" : "memory-locked");
        press(M + "range");
        back(M);
    }

    private void connection(boolean enabled) {
        child("connect", "JournalAccessScreen", A + "connect", A + "action.permissions");
        act("cooperation gate without a paired peer", mc -> {
            require(mc.screen, A + "tab.world", true);
            require(mc.screen, A + "action.select", enabled);
            require(mc.screen, A + "action.follow", false);
            require(mc.screen, A + "action.delivery", false);
        });
        capture(enabled ? "connect" : "connect-locked");
        back(A);
    }

    private void presets() {
        cycle(null, 1);
        rows(BASIC, false, true);
        press(S + "tab.advanced");
        notice("unsaved");
        press(S + "cancel");
        rows(INITIAL, false, false);
        checkpoint("cancel preset", INITIAL);
        cycle(null, 1);
        saveAndWait("world");
        rows(BASIC, false, false);
        checkpoint("basic preset", BASIC);
        memory(false);
        connection(false);
        // Each row starts inherited; step through PRESET, ON, OFF using actual table hit targets.
        cycle(RECIPES, 3);
        cycle(INVENTORY, 3);
        cycle(LEARNING, 2);
        cycle(MACHINES, 2);
        cycle(COOPERATION, 2);
        rows(CUSTOM, false, true);
        checkpoint("five previews not committed", BASIC);
        capture("world-draft");
        saveAndWait("world");
        rows(CUSTOM, false, false);
        checkpoint("five independent switches", CUSTOM);
        capture("world-saved");
    }

    private void transfer() {
        press(S + "display");
        display(Display.DEFAULTS, Display.DEFAULTS);
        toggle("compact", false);
        toggle("tips", true);
        display(QUIET, Display.DEFAULTS);
        press(S + "cancel");
        display(Display.DEFAULTS, Display.DEFAULTS);
        toggle("compact", false);
        toggle("tips", true);
        saveAndWait("display");
        display(QUIET, QUIET);
        checkpoint("client save did not change the world", CUSTOM);
        capture("display");

        press(S + "tab.advanced");
        export(true);
        export(false);
        enterCode(true, true);
        enterCode(false, true);
        checkpoint("both extended codes rejected", CUSTOM);
        press(S + "tab.basic");
        press(S + "display");
        display(QUIET, QUIET);
        press(S + "restore");
        saveAndWait("display");
        display(Display.DEFAULTS, Display.DEFAULTS);
        press(S + "tab.advanced");
        enterCode(true, false);
        notice("pasted.display");
        display(QUIET, Display.DEFAULTS);
        escape();
        display(Display.DEFAULTS, Display.DEFAULTS);
        press(S + "tab.advanced");
        enterCode(true, false);
        saveAndWait("display");
        display(QUIET, QUIET);

        // With compact layout selected both window sizes use the short name for instance defaults.
        press(S + "shared");
        rows(CUSTOM, true, false);
        cycle(null, 1);
        rows(OTHER_BASE, true, true);
        saveAndWait("instance");
        checkpoint("base changed, world still overrides it", OTHER_BASE);
        press(S + "tab.advanced");
        enterCode(false, false);
        notice("pasted");
        rows(CUSTOM, true, true);
        checkpoint("import not committed", OTHER_BASE);
        press(S + "cancel");
        rows(OTHER_BASE, true, false);
        press(S + "tab.advanced");
        enterCode(false, false);
        saveAndWait("instance");
        rows(CUSTOM, true, false);
        checkpoint("original defaults restored by code", CUSTOM);
        press(S + "world");
        rows(CUSTOM, false, false);
        press(S + "tab.advanced");
        capture("saved-status");
        press(S + "tab.basic");
    }

    private void saveAndWait(String target) {
        press(S + "save");
        waitFor("saved " + target, mc -> {
            check(mc.screen == home, "save left settings");
            if (!active(home, S + "tab.basic")) return false;
            require(home, S + "save", false);
            require(home, S + "cancel", false);
            status(home, "saved." + target);
            return true;
        });
    }

    /** Only observations use server APIs. No command dispatcher, save helper, grant or simulated data. */
    private void checkpoint(String name, State expected) {
        observe(name, player -> {
            var server = player.serverLevel().getServer();
            var dimension = player.serverLevel().dimension();
            var reply = JournalSettings.read(server, owner, dimension);
            check(reply.result() == JournalSettings.Result.READY && reply.snapshot() != null, "settings unavailable: " + name);
            var state = reply.snapshot();
            check(state.source() == JournalSettings.Source.INSTANCE && state.config().equals(expected.base())
                    && state.world().equals(expected.world()), "wrong config source or layer: " + name);

            var care = JournalCare.read(server, owner, dimension).snapshot();
            var memory = JournalMemory.read(server, owner, dimension);
            var access = JournalAccess.read(server, owner, dimension);
            var on = expected.enabled();
            boolean stock = on.contains(INVENTORY) && on.contains(LEARNING);
            check(care != null && care.recipes() == on.contains(RECIPES) && care.machines() == on.contains(MACHINES)
                    && care.cooperation() == on.contains(COOPERATION) && care.materials() == stock,
                    "care switches did not take effect: " + name);
            check(memory.status() == JournalMemory.Status.READY && memory.learning() == on.contains(LEARNING),
                    "learning switch did not take effect: " + name);
            check(access != null && access.cooperation() == on.contains(COOPERATION) && access.shopEnabled() == stock
                    && access.baseEnabled() == (stock && on.contains(MACHINES) && on.contains(COOPERATION)),
                    "shop or workshop availability: " + name);
            check(!access.peer().selected() && !access.peer().live() && access.station() == null
                    && access.stall() == null && !care.shopOpen(), "settings must not grant rights: " + name);
            log("settings: " + name + " / enabled " + on.size() + " / world fields "
                    + (state.world().choices().size() + (state.world().profile() == null ? 0 : 1)));
        });
    }

    private void rows(State expected, boolean base, boolean draft) {
        act("six " + (base ? "base" : "world") + " rows", mc -> {
            check(mc.screen == home, "wrong editor");
            require(home, S + (base ? "restore" : "clear"), true);
            require(home, S + "save", draft);
            require(home, S + "cancel", draft);
            Layer layer = base ? expected.base() : expected.world();
            Profile profile = expected.world().profile() == null ? expected.base().profile() : expected.world().profile();
            row(home, CFG + "profile", layer.profile() == null ? S + "inherit" : CFG + "profile." + layer.profile(),
                    CFG + "profile." + profile);
            for (Feature feature : Feature.values()) {
                var value = layer.choices().get(feature);
                row(home, featureKey(feature), value == null ? S + "inherit" : CFG + "choice." + value,
                        CFG + (expected.enabled().contains(feature) ? "choice.ON" : "choice.OFF"));
            }
            bounds(home);
        });
    }

    private static String featureKey(Feature feature) {
        return feature == null ? CFG + "profile" : S + "feature." + feature.name().toLowerCase(Locale.ROOT);
    }

    private void cycle(Feature feature, int presses) {
        String field = featureKey(feature);
        for (int i = 0; i < presses; i++) {
            act("cycle " + field, mc -> click(mc.screen, valueButton(mc.screen, S + "row", field), field));
        }
    }

    private void toggle(String name, boolean wasOn) {
        act("toggle " + name, mc -> {
            var button = valueButton(mc.screen, S + "toggle", S + name);
            check(argument(button, 1).equals(CFG + (wasOn ? "choice.ON" : "choice.OFF")), "toggle state " + name);
            click(mc.screen, button, name);
        });
    }

    private void display(Display preview, Display saved) {
        act("display preview and persisted client values", mc -> {
            check(mc.screen == home && saved.equals(JournalSettingsDisplay.read()), "unexpected saved display settings");
            require(home, S + "save", !preview.equals(saved));
            require(home, S + "cancel", !preview.equals(saved));
            check(argument(valueButton(home, S + "toggle", S + "compact"), 1)
                    .equals(CFG + (preview.compact() ? "choice.ON" : "choice.OFF")), "compact preview");
            check(argument(valueButton(home, S + "toggle", S + "tips"), 1)
                    .equals(CFG + (preview.tips() ? "choice.ON" : "choice.OFF")), "tooltip preview");
            check((require(home, S + "native", true).getTooltip() != null) == preview.tips(), "tooltip visibility");
            check((require(home, S + "tab.basic", true).getWidth() < 90) == (compact || preview.compact()),
                    "navigation width should reflect the window and the preview");
            bounds(home);
        });
    }

    private static void row(Screen screen, String field, String choice, String result) {
        var key = valueButton(screen, S + "row", field);
        check(key.active && argument(key, 1).equals(choice) && argument(key, 2).equals(result),
                "wrong choice or effective result for " + field);
    }

    private static AbstractButton valueButton(Screen screen, String group, String field) {
        for (var child : screen.children()) {
            if (child instanceof AbstractButton b && b.visible && id(b.getMessage()).equals(group)
                    && argument(b, 0).equals(field)) return b;
        }
        throw new AssertionError("missing setting " + field);
    }

    private static String argument(AbstractButton b, int index) {
        var parts = ((TranslatableContents) b.getMessage().getContents()).getArgs();
        check(index < parts.length && parts[index] instanceof Component, "missing setting value " + index);
        return id((Component) parts[index]);
    }

    private static String id(Component message) {
        return message.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    private static AbstractButton find(Screen screen, String key) {
        for (var child : screen.children()) {
            if (child instanceof AbstractButton b && b.visible && key.equals(id(b.getMessage()))) return b;
        }
        return null;
    }

    private static boolean active(Screen screen, String key) {
        var button = find(screen, key);
        return button != null && button.active;
    }

    private static AbstractButton require(Screen screen, String key, boolean enabled) {
        var button = find(screen, key);
        check(button != null && button.active == enabled, "expected " + key + " enabled=" + enabled);
        check(!button.getMessage().getString().equals(key), "missing translation " + key);
        return button;
    }

    private static void bounds(Screen screen) {
        for (var child : screen.children()) {
            if (child instanceof AbstractButton b && b.visible) {
                check(b.getWidth() > 0 && b.getHeight() > 0 && b.getX() >= 0 && b.getY() >= 0
                        && b.getRight() <= screen.width && b.getBottom() <= screen.height,
                        "out of bounds: " + screen.getClass().getSimpleName() + " " + id(b.getMessage()));
            }
        }
    }

    private void press(String key) {
        act("click " + key, mc -> DeskDriver.press(mc.screen, key));
    }

    private static void click(Screen screen, AbstractButton button, String description) {
        check(button.active && button.visible && button.getX() >= 0 && button.getY() >= 0
                && button.getRight() <= screen.width && button.getBottom() <= screen.height,
                "unavailable " + description);
        check(screen.mouseClicked(button.getX() + button.getWidth() * .5, button.getY() + button.getHeight() * .5, 0),
                "click " + description);
    }

    private void escape() {
        act("cancel with Escape", mc -> check(mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0), "Escape ignored"));
    }

    private void capture(String name) {
        act("capture " + name, mc -> photo((compact ? "compact-" : "settings-") + name));
    }

    private void notice(String key) {
        act("notice " + key, mc -> status(mc.screen, key));
    }

    /** The footer is painted text, not a button. Read only its message, never a draft, handler or private action. */
    private static void status(Screen screen, String key) {
        DeskDriver.expect(screen, "JournalSettingsScreen");
        try {
            var field = screen.getClass().getDeclaredField("notice");
            field.setAccessible(true);
            check(field.get(screen) instanceof Component message && id(message).equals(S + key)
                    && !message.getString().equals(S + key), "expected settings feedback " + key);
        } catch (ReflectiveOperationException failed) {
            throw new AssertionError("cannot read the settings footer", failed);
        }
    }

    /** Read what the player can actually transcribe. The explicit Copy and Paste controls are never pressed. */
    private void export(boolean ui) {
        String name = ui ? "display" : "base";
        press(S + "export." + name);
        act("read visible " + name + " code", mc -> {
            check(mc.screen == home && home.children().stream().noneMatch(EditBox.class::isInstance),
                    "export must be read-only");
            var copy = require(home, S + "copy", true);
            require(home, S + "return", true);
            bounds(home);
            var lines = home.children().stream().filter(StringWidget.class::isInstance)
                    .map(StringWidget.class::cast).filter(line -> line.visible)
                    .sorted(java.util.Comparator.comparingInt(StringWidget::getY)).toList();
            var code = new StringBuilder();
            int end = 0;
            for (var line : lines) {
                check(!line.active && line.getX() >= 0 && line.getRight() <= home.width && line.getY() >= end
                        && line.getBottom() < copy.getY() && mc.font.width(line.getMessage()) <= line.getWidth(),
                        "overlapping or clipped preference code");
                end = line.getBottom();
                code.append(line.getMessage().getString());
            }
            String actual = code.toString();
            check(actual.equals(ui ? UI_CODE : BASE_CODE), "wrong fields or scope in " + name + " export");
            if (ui) visibleUi = actual;
            else visibleBase = actual;
        });
        capture("code-" + name);
        press(S + "return");
    }

    private static EditBox input(Screen screen) {
        var boxes = screen.children().stream().filter(EditBox.class::isInstance)
                .map(EditBox.class::cast).filter(box -> box.visible && box.active).toList();
        check(boxes.size() == 1, "expected one editable code field");
        return boxes.getFirst();
    }

    private void enterCode(boolean ui, boolean invalid) {
        String name = ui ? "display" : "base";
        press(S + "enter");
        act("type " + name + " code", mc -> {
            check(mc.screen == home, "wrong code editor");
            var field = input(home);
            require(home, S + "fill", true);
            require(home, S + "review", true);
            bounds(home);
            check(field.getValue().isEmpty() && field.getX() >= 0 && field.getY() >= 0
                    && field.getRight() <= home.width && field.getBottom() <= home.height, "bad code field");
            check(home.mouseClicked(field.getX() + 4, field.getY() + field.getHeight() * .5, 0)
                    && field.isFocused(), "focus code input");
            String value = (ui ? visibleUi : visibleBase) + (invalid ? ":extra" : "");
            for (char c : value.toCharArray()) check(home.charTyped(c, 0), "preference character rejected");
            check(value.equals(field.getValue()), "code was changed or truncated");
        });
        if (!invalid) capture("input-" + name);
        press(S + "review");
        if (invalid) {
            notice("invalid_code");
            act("retain rejected entry for correction", mc -> check(input(home).getValue()
                    .equals((ui ? visibleUi : visibleBase) + ":extra"), "lost rejected entry"));
            capture("rejected-" + name);
            press(S + "erase");
            act("clear rejected code", mc -> check(input(home).getValue().isEmpty(), "code not cleared"));
            press(S + "return");
        } else {
            act("input left for review", mc -> check(mc.screen == home
                    && home.children().stream().noneMatch(EditBox.class::isInstance), "still in code editor"));
        }
    }
}
