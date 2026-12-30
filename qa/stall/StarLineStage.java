package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.StarJournal.Tab;
import longlong.worksite.StarJournal.View;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.BookControls.click;
import static ourscraft.trial.Trial.*;

/** Two native smelts per lot. Only the fixture supplies items; the journal runs the line. */
final class StarLineStage implements Stage {
    private static final String STAR = "ourscraft.star.";
    private static final String CARD = "factory.catch";
    private static final Component CLOSE = Component.literal("×");
    private record Step(String name, Predicate<Minecraft> client, Predicate<ServerPlayer> server) {}
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private CompletableFuture<Boolean> input;
    private int next, since, now;
    private volatile boolean chat, confirmed, withdrawing;
    private final Consumer<ScreenEvent.Opening> guard = event -> {
        if (event.getNewScreen() instanceof ChatScreen) chat = true;
    };

    private AbstractFurnaceBlockEntity first, second, smoker;
    private ChestBlockEntity bin;
    private ItemStack reservedCoal;
    private String stoneRecipe, smoothRecipe;
    private int trace, changedAt;

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager buyer, int tick) throws Exception {
        now = tick;
        if (tick == 0) {
            check(buyer == null && !p.hasPermissions(2) && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "starsline requires the fresh survival trial");
            prepare(p, origin);
            chooseChapter();
            plan();
            clearJam();
            finish();
        }
        check(!chat, "starsline opened chat");
        observe(p);
        if (steps.isEmpty()) {
            check(trace == 10 && now - changedAt >= 40 && p.containerMenu == p.inventoryMenu, "stable final delivery");
            chapter(p, true);
            log("PASS starsline: 3 -> 1 cobblestone, 2 + 2 native smelts, 0 -> 1 -> 2 smooth stone, "
                    + "one full bin cleared by QUICK_MOVE, one factory.catch finish, no chat");
            return true;
        }
        Step step = steps.getFirst();
        check(tick - since < (step.server() == null ? 280 : 850),
                "starsline stalled: " + step.name() + ", physical step=" + trace);
        if (tick < next) return false;
        if (step.server() != null) {
            if (!step.server().test(p)) return false;
        } else if (input == null) {
            var mc = Minecraft.getInstance();
            var server = p.serverLevel().getServer();
            var id = p.getUUID();
            input = mc.submit(() -> {
                check(mc.getSingleplayerServer() == server && mc.player != null && id.equals(mc.player.getUUID())
                        && !(mc.screen instanceof ChatScreen), "unexpected session at " + step.name());
                return mc.getOverlay() == null && step.client().test(mc);
            });
            return false;
        } else {
            if (!input.isDone()) return false;
            boolean done = input.join();
            input = null;
            next = tick + 5; // Render the current page before another click or capture.
            if (!done) return false;
        }
        log("starsline @" + now + ": " + steps.removeFirst().name());
        since = tick;
        return false;
    }

    private void client(String name, Predicate<Minecraft> test) { steps.add(new Step(name, test, null)); }
    private void server(String name, Predicate<ServerPlayer> test) { steps.add(new Step(name, null, test)); }
    private void capture(String name) {
        client("photo " + name, mc -> { photo("starsline-" + name); return true; });
    }

    private void prepare(ServerPlayer p, BlockPos origin) {
        var level = p.serverLevel();
        workshop(level, origin.north(5), Direction.SOUTH);
        var center = origin.north(3);
        var furnace = Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH);
        level.setBlockAndUpdate(center.west(2), Blocks.SMOKER.defaultBlockState()
                .setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(center.west(), furnace);
        level.setBlockAndUpdate(center, furnace);
        level.setBlockAndUpdate(center.east(), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        first = (AbstractFurnaceBlockEntity) level.getBlockEntity(center.west());
        second = (AbstractFurnaceBlockEntity) level.getBlockEntity(center);
        smoker = (AbstractFurnaceBlockEntity) level.getBlockEntity(center.west(2));
        bin = (ChestBlockEntity) level.getBlockEntity(center.east());
        for (var kiln : List.of(first, second)) {
            kiln.setItem(1, new ItemStack(Items.COAL));
            kiln.setChanged();
        }
        check(bin.getContainerSize() == 27, "one single chest");
        for (int i = 0; i < 27; i++) bin.setItem(i, new ItemStack(Items.DIRT, 64));
        bin.setChanged();
        p.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 3)); // One spare exposes a third debit.
        p.getInventory().setItem(10, new ItemStack(Items.IRON_INGOT));
        p.inventoryMenu.broadcastChanges();
        stoneRecipe = recipe(p, Items.COBBLESTONE, Items.STONE);
        smoothRecipe = recipe(p, Items.STONE, Items.SMOOTH_STONE);
        log("starsline: " + stoneRecipe + " -> " + smoothRecipe + ", chest=27x64 dirt, one coal in each furnace");
        aim(p, first.getBlockPos());
        next = 15;
    }

    private static String recipe(ServerPlayer p, Item in, Item out) {
        var level = p.serverLevel();
        var input = new SingleRecipeInput(new ItemStack(in));
        var holder = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level).orElseThrow();
        check(ItemStack.matches(holder.value().assemble(input, level.registryAccess()), new ItemStack(out)),
                "unexpected recipe output: " + holder.id());
        return holder.id().toString();
    }

    private void open() {
        client("J", mc -> {
            if (!mc.isWindowActive() || mc.screen != null) return false;
            mc.getToasts().clear();
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        client("open stars", mc -> {
            if (!DeskDriver.deskReady(mc.screen)) return false;
            DeskDriver.press(mc.screen, STAR + "short");
            return true;
        });
        client("tonight loaded", mc -> page(mc.screen, Tab.TONIGHT) != null);
    }

    private void closeBook() {
        for (String name : List.of("StarScreen", "CampScreen")) client("close " + name, mc -> {
            DeskDriver.expect(mc.screen, name);
            click(mc.screen, CLOSE);
            return true;
        });
    }

    private void press(String key) {
        client(key, mc -> {
            DeskDriver.expect(mc.screen, "StarScreen");
            if (DeskDriver.control(mc.screen, STAR + key) == null) return false;
            DeskDriver.press(mc.screen, STAR + key);
            return true;
        });
    }

    private void chooseChapter() {
        client("guard chat", mc -> { NeoForge.EVENT_BUS.addListener(ScreenEvent.Opening.class, guard); return true; });
        open();
        press("tab.themes");
        client("choose " + CARD, mc -> {
            var view = page(mc.screen, Tab.THEMES);
            if (view == null) return false;
            if (!view.theme().equals("factory")) {
                DeskDriver.press(mc.screen, STAR + "do.back_theme");
                return false;
            }
            check(view.rows().stream().anyMatch(r -> r.id().equals(CARD)), "factory.catch missing with furnace + iron");
            return select(mc.screen, "card." + CARD + ".title");
        });
        capture("offer");
        press("do.begin");
        client("accepted", mc -> {
            var v = page(mc.screen, Tab.THEMES);
            return v != null && v.rows().stream().noneMatch(r -> r.id().equals(CARD));
        });
        progress(1, "blocked");
    }

    private void progress(int step, String goal) {
        press("tab.tonight");
        client(CARD + " " + step + "/2 " + goal, mc -> {
            var v = page(mc.screen, Tab.TONIGHT);
            if (v == null) return false;
            Row active = v.rows().getFirst();
            check(active.id().equals(CARD) && active.lines().contains(text("progress", step, 2, text("goal." + goal), 0, 1)),
                    "wrong factory goal: " + active.lines());
            DeskDriver.press(mc.screen, STAR + "current");
            return true;
        });
    }

    private static boolean select(Screen screen, String key) {
        if (DeskDriver.control(screen, STAR + key) == null) {
            click(screen, Component.literal("›"));
            return false;
        }
        DeskDriver.press(screen, STAR + key);
        return true;
    }

    private void mark(BlockPos pos, String op, String result) {
        server("aim " + pos.toShortString(), p -> { aim(p, pos); return true; });
        client("line at " + pos.toShortString(), mc -> {
            var v = page(mc.screen, Tab.WORK);
            if (v == null || v.rows().stream().noneMatch(r -> r.id().startsWith("line:" + pos.asLong() + "/")))
                return false;
            return select(mc.screen, "line");
        });
        press("do." + op);
        client(op + " -> " + result, mc -> text("notice." + result).equals(read(mc.screen, "notice")));
    }

    private void plan() {
        press("tab.work");
        mark(first.getBlockPos(), "first", "first");
        mark(smoker.getBlockPos(), "second", "chain");
        capture("mismatch");
        mark(second.getBlockPos(), "second", "second");
        mark(bin.getBlockPos(), "bin", "ready");
        capture("plan");
        server("only an empty bucket in the second fuel slot", p -> {
            reservedCoal = second.removeItem(1, 1);
            check(reservedCoal.is(Items.COAL), "second furnace started with coal");
            second.setItem(1, new ItemStack(Items.BUCKET));
            second.setChanged();
            return true;
        });
        press("do.start");
        press("do.start");
        client("a bucket is not fuel", mc -> {
            var v = page(mc.screen, Tab.WORK);
            return v != null && !v.busy() && text("notice.prefuel").equals(read(mc.screen, "notice"));
        });
        capture("prefuel");
        server("return the coal before retrying", p -> {
            check(first.getItem(1).is(Items.COAL) && second.getItem(1).is(Items.BUCKET)
                    && p.getInventory().countItem(Items.COBBLESTONE) == 3, "no debit with a spent fuel container");
            second.setItem(1, reservedCoal);
            second.setChanged();
            return true;
        });
        press("do.start");
        client("preview without debit", mc -> DeskDriver.control(mc.screen, STAR + "back") != null);
        capture("confirm");
        client("confirm two lots", mc -> {
            confirmed = true;
            DeskDriver.press(mc.screen, STAR + "do.start");
            return true;
        });
        client("confirmed and running", mc -> {
            var v = page(mc.screen, Tab.WORK);
            return v != null && v.busy() && DeskDriver.control(mc.screen, STAR + "do.stop") != null;
        });
    }

    private void clearJam() {
        server("first lot held for 40 ticks", p -> trace == 4 && now - changedAt >= 40);
        client("live blocked line, 0/2 delivered", mc -> {
            var v = page(mc.screen, Tab.WORK);
            if (v == null || !v.busy()) return false;
            return v.rows().stream().anyMatch(r -> r.id().startsWith("line:") && r.id().equals(read(mc.screen, "selected"))
                    && r.lines().contains(text("lab.blocked")) && r.lines().contains(text("two", 0)));
        });
        capture("blocked");
        progress(2, "line");
        capture("caught");
        closeBook();
        client("use full chest", mc -> {
            if (mc.screen != null || !mc.isWindowActive() || !(mc.hitResult instanceof BlockHitResult hit)
                    || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(bin.getBlockPos())) return false;
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        server("native chest menu", p -> p.containerMenu instanceof ChestMenu m && m.getContainer() == bin);
        client("full on client", mc -> visibleBin(mc, Items.DIRT, 64));
        capture("full");
        client("shift-click first stack", mc -> {
            check(visibleBin(mc, Items.DIRT, 64), "full slot lost before withdrawal");
            withdrawing = true;
            mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId, 0, 0, ClickType.QUICK_MOVE, mc.player);
            return true;
        });
        client("first delivery in chest", mc -> visibleBin(mc, Items.SMOOTH_STONE, 1));
        capture("one");
    }

    private static boolean visibleBin(Minecraft mc, Item item, int count) {
        if (!(mc.screen instanceof AbstractContainerScreen<?> chest)
                || !(chest.getMenu() instanceof ChestMenu menu) || mc.player.containerMenu != menu) return false;
        var stack = menu.getSlot(0).getItem();
        return stack.is(item) && stack.getCount() == count;
    }

    private void finish() {
        server("second delivery stable", p -> trace == 10 && now - changedAt >= 40);
        client("both deliveries in chest", mc -> visibleBin(mc, Items.SMOOTH_STONE, 2));
        capture("two");
        client("leave chest", mc -> mc.screen.keyPressed(InputConstants.KEY_ESCAPE, 0, 0));
        server("inventory menu restored", p -> p.containerMenu == p.inventoryMenu);
        open();
        press("tab.history");
        client("one factory.catch in history", mc -> {
            var v = page(mc.screen, Tab.HISTORY);
            if (v == null) return false;
            var acts = v.rows().stream().filter(r -> r.id().startsWith("act:")).toList();
            check(acts.size() == 1 && acts.getFirst().title().equals(text("act", 1, text("card." + CARD + ".title")))
                    && v.rows().stream().anyMatch(r -> r.id().equals("first:line")), "missing factory.catch or first line");
            DeskDriver.press(mc.screen, STAR + "act");
            return true;
        });
        capture("history");
        press("tab.work");
        client("journal 2/2", mc -> {
            var v = page(mc.screen, Tab.WORK);
            if (v == null) return false;
            check(!v.busy() && v.rows().stream().anyMatch(r -> r.id().startsWith("line:")
                    && r.lines().contains(text("two", 2))), "wrong final delivery count");
            return select(mc.screen, "line");
        });
        capture("delivered");
        closeBook();
        client("back in world", mc -> {
            if (mc.screen != null) return false;
            NeoForge.EVENT_BUS.unregister(guard);
            return true;
        });
    }

    // Read only the page sent to the client, its displayed notice, and the owner's existing receipt.
    private static Object read(Object object, String name) {
        try {
            var field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(name, ex); }
    }

    private static View page(Screen screen, Tab tab) {
        DeskDriver.expect(screen, "StarScreen");
        var v = (View) read(screen, "view");
        return v != null && v.tab() == tab ? v : null;
    }

    private void chapter(ServerPlayer p, boolean complete) throws ReflectiveOperationException {
        var get = Class.forName("longlong.worksite.StarBook").getDeclaredMethod("get", ServerPlayer.class, boolean.class);
        get.setAccessible(true);
        var data = read(get.invoke(null, p, false), "data");
        var trip = read(data, "trip");
        var history = (List<?>) read(data, "history");
        var line = ((Map<?, ?>) read(data, "firsts")).get("line");
        if (!complete) {
            check(trip != null && CARD.equals(read(trip, "id")) && (int) read(trip, "step") == 1
                    && history.isEmpty() && line == null, "first deposit must not finish the chapter");
            return;
        }
        check(trip == null && history.size() == 1 && CARD.equals(read(history.getFirst(), "id"))
                && line != null && "minecraft:smooth_stone".equals(read(line, "item")), "missing line receipt");
        var lessons = (Map<?, ?>) read(data, "lessons");
        check(lessons.size() == 2, "two distinct lessons");
        for (var recipe : List.of(stoneRecipe, smoothRecipe)) {
            var lesson = lessons.get("minecraft:furnace|" + recipe);
            check(lesson != null && (int) read(lesson, "batches") == 2 && "line".equals(read(lesson, "actor"))
                    && !(boolean) read(lesson, "rotated"), "two line batches, no rotation credit: " + recipe);
        }
    }

    private static int piece(ItemStack stack, Item expected) {
        if (stack.isEmpty()) return 0;
        check(stack.is(expected) && stack.getCount() == 1, "unexpected workpiece: " + stack);
        return 1;
    }

    // One tick per sample, independent of the journal's counters. Both output slots and the
    // gap between delivery and reloading must actually be observed, even if only for a tick.
    private void observe(ServerPlayer p) throws ReflectiveOperationException {
        int raw = p.getInventory().countItem(Items.COBBLESTONE);
        int dirt = p.getInventory().countItem(Items.DIRT);
        check(smoker.isEmpty() && p.getInventory().countItem(Items.STONE) == 0
                && p.getInventory().countItem(Items.SMOOTH_STONE) == 0
                && p.getInventory().countItem(Items.IRON_INGOT) == 1, "unexpected material outside the two furnaces and bin");
        var slot = bin.getItem(0);
        check(dirt == 0 && slot.is(Items.DIRT) && slot.getCount() == 64
                || withdrawing && dirt == 64 && (slot.isEmpty() || slot.is(Items.SMOOTH_STONE)), "chest slot 0: " + slot);
        for (int i = 1; i < 27; i++)
            check(bin.getItem(i).is(Items.DIRT) && bin.getItem(i).getCount() == 64, "changed filler: " + i);
        int delivered = slot.is(Items.SMOOTH_STONE) ? slot.getCount() : 0;
        int rawIn = piece(first.getItem(0), Items.COBBLESTONE), stoneOut = piece(first.getItem(2), Items.STONE);
        int stoneIn = piece(second.getItem(0), Items.STONE), smoothOut = piece(second.getItem(2), Items.SMOOTH_STONE);
        int pending = rawIn + stoneOut + stoneIn + smoothOut;
        int current = delivered * 5 + rawIn + 2 * stoneOut + 3 * stoneIn + 4 * smoothOut;
        check(pending <= 1 && raw + delivered + pending == 3 && current <= 10 && (confirmed || current == 0),
                "material balance at " + current + ": raw=" + raw + " in flight=" + pending + " bin=" + delivered);
        if (current == trace) return;
        check(current == trace + 1, "out-of-order material movement " + trace + " -> " + current);
        trace = current;
        changedAt = now;
        int stones = first.saveWithoutMetadata(p.registryAccess()).getCompound("RecipesUsed").getInt(stoneRecipe);
        int smooth = second.saveWithoutMetadata(p.registryAccess()).getCompound("RecipesUsed").getInt(smoothRecipe);
        check(stones == delivered + stoneOut + stoneIn + smoothOut && smooth == delivered + smoothOut,
                "native completions: " + stones + "/" + smooth);
        log("starsline @" + now + " step " + trace + " raw=" + raw + " kiln1=" + rawIn + "/" + stoneOut + " kiln2="
                + stoneIn + "/" + smoothOut + " RecipesUsed=" + stones + "/" + smooth + " bin=" + delivered);
        if (trace == 5) chapter(p, false);
        if (trace == 10) chapter(p, true);
    }
}
