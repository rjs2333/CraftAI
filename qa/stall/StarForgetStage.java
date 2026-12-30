package ourscraft.trial;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import longlong.worksite.StarJournal;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Silence is reversible. Forgetting one first must survive a new pickup and a full server restart. */
final class StarForgetStage extends StarActions {
    private static final String EMERALD = "first:emerald", TABLE = "first:table";
    private MinecraftServer departing;
    private boolean reopen;

    boolean reload() {
        boolean requested = reopen;
        reopen = false;
        return requested;
    }

    @Override protected void setup(ServerPlayer player, BlockPos site) {
        var owner = player.getUUID();
        check(player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && player.getInventory().countItem(Items.EMERALD) == 0, "fresh survival inventory");
        journal();
        press("tab.themes");
        press("do.back_theme");
        press("do.back_theme");
        accept("wood");
        history(false);
        sample(0);
        pickup();
        history(false, EMERALD);
        server("finish the wood story with a birch log", p -> {
            // The first automatic dream can also change the journal revision before the next click.
            if (p.serverLevel().getServer().getTickCount() % 60 != 1) return false;
            check(p.getInventory().add(new ItemStack(Items.BIRCH_LOG)), "birch log received");
            return true;
        });
        history(false, "act:1", EMERALD);

        // A pending story gives tonight() a definite, non-random positive control.
        press("tab.themes");
        accept("table");
        history(false, "act:1", EMERALD);
        hints(true);
        press("do.silence");
        history(true, "act:1", EMERALD);
        hints(false);
        shot("starsforget-silent");
        press("do.speak");
        history(false, "act:1", EMERALD);
        hints(true);

        press("first.emerald");
        press("do.delete");
        shot("starsforget-confirm");
        press("back");
        history(false, "act:1", EMERALD);
        shared(List.of("emerald"), "wood");
        deleteSelected();
        history(false, "act:1");
        shared(List.of(), "wood");
        reacquire();
        shared(List.of(), "wood");
        refresh();
        history(false, "act:1");
        shot("starsforget-repicked");

        // A different, newly earned first must still be recorded and shared after deletion.
        craftTable();
        journal();
        press("tab.history");
        history(false, "act:2", "act:1", TABLE);
        shared(List.of("table"), "table", "wood");
        shot("starsforget-table");
        button(text("act", 1, text("card.cross.wood.title")), true);
        deleteSelected();
        history(false, "act:2", TABLE);
        shared(List.of("table"), "table");
        doNext("close the journal before saving", mc -> mc.setScreen(null));
        server("reopen the same world with one emerald still in the bag", p -> {
            departing = p.serverLevel().getServer();
            reopen = true;
            return true;
        });
        server("fresh server, same survival owner and inventory", p -> {
            check(p.serverLevel().getServer() != departing, "wire StarForgetStage.reload() in Trial.extra");
            departing = null;
            check(owner.equals(p.getUUID()) && !p.hasPermissions(2)
                    && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && p.getInventory().countItem(Items.EMERALD) == 1
                    && p.getInventory().countItem(Items.CRAFTING_TABLE) == 1, "same player's saved items");
            return true;
        });
        sample(1);
        shared(List.of("table"), "table");
        journal();
        press("tab.history");
        history(false, "act:2", TABLE);
        shot("starsforget-rejoined");
        reacquire();
        shared(List.of("table"), "table");
        refresh();
        history(false, "act:2", TABLE);
        press("first.table");
        shot("starsforget-retained");
        server("retained unrelated memory", p -> {
            log("PASS starsforget: silence and restore; emerald footprint absent after two new pickups and restart; "
                    + "first table and act 2 retained, act 1 forgotten");
            return true;
        });
    }

    private void accept(String card) {
        page("THEMES", v -> v.theme().equals("cross"));
        press("card.cross." + card + ".title");
        press("do.begin");
        press("tab.tonight");
        page("TONIGHT", v -> v.rows().stream().anyMatch(r -> r.id().equals("cross." + card)
                && r.actions().stream().anyMatch(a -> a.code().equals("shelve"))));
        press("tab.history");
    }

    private void history(boolean silent, String... expected) {
        var ids = Set.of(expected);
        page("HISTORY", v -> {
            var rows = v.rows().stream().map(StarJournal.Row::id).toList();
            if (rows.size() != ids.size() || !rows.containsAll(ids)
                    || v.tools().stream().noneMatch(t -> t.code().equals(silent ? "speak" : "silence"))) return false;
            log("starsforget history: silent=" + silent + ", rows=" + rows);
            return true;
        });
    }

    private void deleteSelected() {
        press("do.delete");
        client("confirm deletion beside Back", mc -> {
            var back = BookControls.button(mc.screen, text("back"));
            var yes = BookControls.button(mc.screen, text("do.delete"));
            check(yes.getY() == back.getY(), "delete confirmation");
            BookControls.click(mc.screen, yes);
            return true;
        });
    }

    private void refresh() {
        // Require a fresh server answer rather than accepting the pre-pickup page.
        press("tab.tonight");
        page("TONIGHT", v -> true);
        press("tab.history");
    }

    private void pickup() {
        server("drop a fresh emerald", p -> {
            var drop = new ItemEntity(p.serverLevel(), p.getX(), p.getY() + .1, p.getZ(),
                    new ItemStack(Items.EMERALD), 0, 0, 0);
            drop.setNoPickUpDelay();
            check(p.serverLevel().addFreshEntity(drop), "new emerald item entity");
            return true;
        });
        sample(1);
    }

    private void reacquire() {
        server("remove the actual emerald", p -> {
            var bag = p.getInventory();
            int slot = bag.findSlotMatchingItem(new ItemStack(Items.EMERALD));
            check(slot >= 0 && bag.removeItem(slot, 1).is(Items.EMERALD)
                    && bag.countItem(Items.EMERALD) == 0, "bag emptied of emeralds");
            return true;
        });
        sample(0);
        pickup();
    }

    /** Observe the actual sample on the logical server, not a guessed delay between inventory edits. */
    private void sample(int amount) {
        server("inventory and StarEvents both observed emeralds=" + amount, p -> {
            if (p.getInventory().countItem(Items.EMERALD) != amount) return false;
            try {
                var field = Class.forName("longlong.worksite.StarEvents").getDeclaredField("sampled");
                field.setAccessible(true);
                var snapshot = ((Map<?, ?>) field.get(null)).get(p);
                return snapshot != null && (int) method(snapshot.getClass(), "emeralds").invoke(snapshot) == amount;
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
    }

    private static Method method(Class<?> type, String name, Class<?>... args) throws ReflectiveOperationException {
        var m = type.getDeclaredMethod(name, args);
        m.setAccessible(true);
        return m;
    }

    private void hints(boolean enabled) {
        server("tonight " + (enabled ? "suggests the accepted table story" : "is empty while silent"), p -> {
            try {
                var tonight = (String) method(StarJournal.class, "tonight", ServerPlayer.class).invoke(null, p);
                check(enabled ? tonight.contains(text("card.cross.table.title").getString()) : tonight.isEmpty(),
                        "tonight must follow the silence switch");
                return true;
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        if (enabled) shared(List.of("emerald"), "wood");
        else shared(List.of());
    }

    /** Exactly the two history projections used by StarStudio.context; no pairing or fake ServerCall. */
    private void shared(List<String> firsts, String... cards) {
        server("shared firsts=" + firsts + ", stories=" + Arrays.toString(cards), p -> {
            try {
                var type = Class.forName("longlong.worksite.StarBook");
                var book = method(type, "get", ServerPlayer.class, boolean.class).invoke(null, p, false);
                check(book != null, "existing star journal is readable");
                var field = type.getDeclaredField("data");
                field.setAccessible(true);
                var data = field.get(book);
                var shareable = method(StarJournal.class, "shareable", ServerPlayer.class, field.getType());
                var previous = method(StarJournal.class, "previous", ServerPlayer.class, field.getType());
                var titles = Arrays.stream(cards).map(id -> text("card.cross." + id + ".title").getString()).toList();
                check(firsts.equals(shareable.invoke(null, p, data)), "unexpected firsts shared with the companion");
                check(titles.equals(previous.invoke(null, p, data)), "unexpected stories shared with the companion");
                return true;
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
    }

    private void craftTable() {
        doNext("close journal", mc -> mc.setScreen(null));
        server("four oak planks in the last hotbar slot", p -> {
            check(p.getInventory().getItem(8).isEmpty() && p.getInventory().countItem(Items.CRAFTING_TABLE) == 0,
                    "no table before crafting");
            p.getInventory().setItem(8, new ItemStack(Items.OAK_PLANKS, 4));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        doNext("open inventory", mc -> mc.setScreen(new InventoryScreen(mc.player)));
        client("fill the 2x2 crafting grid", mc -> {
            if (!(mc.screen instanceof InventoryScreen)) return false;
            var menu = mc.player.inventoryMenu;
            if (!menu.getSlot(44).getItem().is(Items.OAK_PLANKS)) return false;
            mc.gameMode.handleInventoryMouseClick(menu.containerId, 44, 0, ClickType.PICKUP, mc.player);
            for (int i = 1; i <= 4; i++)
                mc.gameMode.handleInventoryMouseClick(menu.containerId, i, 1, ClickType.PICKUP, mc.player);
            return true;
        });
        client("take the real table", mc -> {
            var menu = mc.player.inventoryMenu;
            if (!menu.getSlot(0).getItem().is(Items.CRAFTING_TABLE)) return false;
            mc.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, mc.player);
            return true;
        });
        server("four planks consumed, one table crafted", p -> p.getInventory().countItem(Items.OAK_PLANKS) == 0
                && p.getInventory().countItem(Items.CRAFTING_TABLE) == 1);
        doNext("leave inventory", mc -> mc.screen.onClose());
    }
}
