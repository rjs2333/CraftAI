package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.StarJournal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import static ourscraft.trial.Trial.*;

/** Actual inventory -> journal clicks on the integrated client. No command or direct submission of a journal action. */
abstract class StarActions implements Stage {
    private record Step(String name, Predicate<Minecraft> action, Predicate<ServerPlayer> server, int budget) {}
    private final Deque<Step> moves = new ArrayDeque<>();
    private CompletableFuture<Boolean> pending;
    private int since, next, tick;
    protected abstract void setup(ServerPlayer p, BlockPos site) throws Exception;

    @Override public boolean tick(ServerPlayer p, BlockPos site, Villager customer, int tick) throws Exception {
        this.tick = tick;
        if (tick == 0) {
            check(!p.hasPermissions(2) && !p.isCreative(), "survival without cheats");
            setup(p, site);
        }
        if (moves.isEmpty()) return true;
        var move = moves.getFirst();
        check(tick - since < move.budget, "stalled: " + move.name);
        if (pending != null) {
            if (!pending.isDone()) return false;
            boolean done = pending.join();
            pending = null;
            if (done) { advance(); return false; }
        }
        if (tick < next) return false;
        if (move.server != null) {
            if (move.server.test(p)) advance();
        } else {
            var mc = Minecraft.getInstance();
            pending = mc.submit(() -> mc.getOverlay() == null && move.action.test(mc));
            next = tick + 4;
        }
        return false;
    }

    private void advance() {
        log("star @" + tick + ": " + moves.removeFirst().name);
        since = tick;
        next = tick + 5;
    }

    void client(String key, Predicate<Minecraft> task) { client(key, 600, task); }
    void client(String key, int budget, Predicate<Minecraft> task) { moves.add(new Step(key, task, null, budget)); }
    void server(String key, Predicate<ServerPlayer> task) { moves.add(new Step(key, null, task, 600)); }
    void doNext(String key, Consumer<Minecraft> run) {
        client(key, mc -> { run.accept(mc); return true; });
    }

    static StarJournal.View view(Screen screen) {
        if (screen == null || !screen.getClass().getSimpleName().equals("StarScreen")) return null;
        try {
            var field = screen.getClass().getDeclaredField("view");
            field.setAccessible(true);
            return (StarJournal.View)field.get(screen);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    static boolean ready(Screen screen) {
        if (view(screen) == null) return false;
        try {
            var field = screen.getClass().getDeclaredField("update");
            var quiet = screen.getClass().getDeclaredField("passive");
            field.setAccessible(true);
            quiet.setAccessible(true);
            return field.get(screen) == null || quiet.getBoolean(screen);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    void journal() {
        journal(null);
    }

    void journal(String inventoryShot) {
        doNext("inventory", mc -> {
            // Report conflicts in a fresh pack without changing anyone's controls.
            var shared = Arrays.stream(mc.options.keyMappings)
                    .filter(key -> key.matches(InputConstants.KEY_J, 0))
                    .map(key -> key.getName()).toList();
            log("star J bindings: " + shared);
            mc.setScreen(new InventoryScreen(mc.player));
        });
        if (inventoryShot != null) shot(inventoryShot);
        button(BookControls.ui("tab"), false);
        button(StarJournal.text("short"), false);
        page("TONIGHT", v -> true);
    }

    void button(Component label, boolean requireReady) {
        client(label.getString(), mc -> {
            var s = mc.screen;
            if (s == null || requireReady && !ready(s)) return false;
            var b = BookControls.find(s, label);
            if (b == null || !b.active) return false;
            BookControls.click(s, b);
            return true;
        });
    }

    void press(String key) { button(StarJournal.text(key), true); }

    void page(String tab, Predicate<StarJournal.View> rule) {
        client(tab, mc -> {
            var state = view(mc.screen);
            if (state == null || !ready(mc.screen) || !state.tab().name().equals(tab)) return false;
            for (var row : state.rows()) {
                check(!row.title().getString().contains("ourscraft.star."), "title " + row.title());
                for (var line : row.lines()) check(!line.getString().contains("ourscraft.star."), "line " + line);
            }
            return rule.test(state);
        });
    }

    void pick(String text) {
        client("pick " + text, mc -> {
            if (!ready(mc.screen)) return false;
            for (var widget : mc.screen.children())
                if (widget instanceof AbstractButton b && b.visible && b.active && b.getMessage().getString().contains(text)) {
                    BookControls.click(mc.screen, b);
                    return true;
                }
            return false;
        });
    }

    void shot(String name) {
        doNext("photo " + name, mc -> photo(name));
        server("frame", p -> tick - since >= 8);
    }
}
