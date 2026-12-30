package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.StarJournal.Tab;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.*;

/** The notebook remembers A. Only the first batch after accepting factory.two (B) sets this exam. */
final class StarRepeatStage extends StarActions {
    private static final String CARD = "factory.two";
    private static final String MACHINE = "minecraft:furnace";
    private record Recipe(Item raw, Item product, String id, int ticks) {}
    private record Kiln(BlockPos pos, Direction front, Recipe recipe, FurnaceBlockEntity tile) {}
    private enum Point {
        EMPTY(0, 0), A(1, 0), ACCEPTED(1, 0), B(2, 0), C(2, 1), D(3, 1);
        final int stones, glass;
        Point(int stones, int glass) { this.stones = stones; this.glass = glass; }
        int batches() { return stones + glass; }
    }

    private List<Kiln> kilns;
    private UUID ticket;
    private int previous;

    @Override protected void setup(ServerPlayer p, BlockPos site) {
        check(p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "fresh survival trial");
        var stone = recipe(p, Items.COBBLESTONE, Items.STONE);
        var glass = recipe(p, Items.SAND, Items.GLASS);
        check(!stone.id.equals(glass.id), "two different smelting recipes");
        workshop(p.serverLevel(), site.north(4), Direction.SOUTH);
        // D deliberately faces the same way as A: comparing against the lifetime lesson fails this exam.
        kilns = List.of(place(p, site.north(3).west(), Direction.SOUTH, stone),
                place(p, site.east(3), Direction.WEST, stone),
                place(p, site.west(3), Direction.EAST, glass),
                place(p, site.north(3).east(), Direction.SOUTH, stone));
        p.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 3));
        p.getInventory().setItem(10, new ItemStack(Items.SAND));
        p.getInventory().setItem(11, new ItemStack(Items.COAL, 4));
        p.inventoryMenu.broadcastChanges();

        client("J", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            mc.getToasts().clear();
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        client("open stars", mc -> {
            if (!DeskDriver.deskReady(mc.screen)) return false;
            DeskDriver.press(mc.screen, "ourscraft.star.short");
            return true;
        });
        page("TONIGHT", v -> true);
        smelt(Point.EMPTY, Point.A);
        accept();
        smelt(Point.ACCEPTED, Point.B);
        progress(2, "starsrepeat-b-step2");
        smelt(Point.B, Point.C);
        progress(2, "starsrepeat-c-step2");
        smelt(Point.C, Point.D);
        press("tab.history");
        page("HISTORY", v -> {
            var acts = v.rows().stream().filter(r -> r.id().startsWith("act:")).toList();
            check(acts.size() == 1 && acts.getFirst().id().equals("act:1")
                    && acts.getFirst().title().equals(text("act", 1, text("card." + CARD + ".title"))),
                    "expected just one factory.two in history");
            return true;
        });
        shot("starsrepeat-history");
        server("stable receipt and four original outputs", player -> {
            verify(player, Point.D);
            log("PASS starsrepeat: A old lesson; B rotated but step 2; C glass still step 2; "
                    + "D repeats B, one factory.two receipt; three stone and one glass");
            return true;
        });
    }

    private static Recipe recipe(ServerPlayer p, Item raw, Item product) {
        var input = new SingleRecipeInput(new ItemStack(raw));
        var level = p.serverLevel();
        var holder = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level).orElseThrow();
        check(ItemStack.matches(holder.value().assemble(input, level.registryAccess()), new ItemStack(product)),
                "unexpected live result for " + holder.id());
        return new Recipe(raw, product, holder.id().toString(), holder.value().getCookingTime());
    }

    private static Kiln place(ServerPlayer p, BlockPos pos, Direction front, Recipe recipe) {
        var level = p.serverLevel();
        check(level.isEmptyBlock(pos) && level.setBlockAndUpdate(pos,
                Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, front)), "free kiln site");
        return new Kiln(pos, front, recipe, (FurnaceBlockEntity) level.getBlockEntity(pos));
    }

    private void accept() {
        press("tab.themes");
        client("select " + CARD, mc -> {
            var v = view(mc.screen);
            if (v == null || v.tab() != Tab.THEMES || !ready(mc.screen)) return false;
            if (!v.theme().equals("factory")) {
                DeskDriver.press(mc.screen, "ourscraft.star.do.back_theme");
                return false;
            }
            var offer = v.rows().stream().filter(r -> r.id().equals(CARD)).findFirst().orElseThrow();
            var button = BookControls.find(mc.screen, offer.title());
            if (button == null) {
                BookControls.click(mc.screen, Component.literal("›"));
                return false;
            }
            BookControls.click(mc.screen, button);
            return true;
        });
        shot("starsrepeat-offer");
        press("do.begin");
        page("THEMES", v -> v.rows().stream().noneMatch(r -> r.id().equals(CARD)));
        progress(1, "starsrepeat-accepted");
        server("new act, no batch yet", p -> { verify(p, Point.ACCEPTED); return true; });
    }

    private void progress(int step, String picture) {
        press("tab.tonight");
        page("TONIGHT", v -> {
            var row = v.rows().getFirst();
            var goal = text(step == 1 ? "goal.machine" : "goal.master", Items.FURNACE.getDescription());
            check(row.id().equals(CARD) && row.lines().contains(text("progress", step, 2, goal, 0, 1))
                    && row.actions().stream().anyMatch(a -> a.code().equals("shelve")),
                    "expected active " + CARD + " step " + step + ", got " + row);
            return true;
        });
        shot(picture);
    }

    private void smelt(Point before, Point after) {
        var k = kilns.get(before.batches());
        var r = k.recipe;
        server(after + " " + k.pos.toShortString() + " facing " + k.front + " " + r.id,
                p -> { aim(p, k.pos); return true; });
        press("tab.work");
        var title = text("try", r.product.getDefaultInstance().getHoverName());
        page("WORK", v -> v.rows().stream().anyMatch(row -> row.id().startsWith("cook:" + k.pos.asLong() + "/" + MACHINE + "/")
                && row.title().equals(title) && row.lines().contains(text("cost_fuel"))));
        button(title, true);
        press("do.run");
        client("confirm one batch", mc -> ready(mc.screen) && BookControls.find(mc.screen, text("back")) != null);
        server(after + " preview costs nothing", p -> {
            verify(p, before);
            previous = 0;
            return true;
        });
        press("do.run");
        page("WORK", v -> v.busy() && v.rows().getFirst().lines().contains(text("lab.running")));
        server(after + " native smelt", p -> {
            var tag = k.tile.saveWithoutMetadata(p.registryAccess());
            int cook = tag.getInt("CookTime");
            if (tag.getCompound("RecipesUsed").isEmpty()) {
                check(tag.getInt("BurnTime") > 0 && tag.getInt("CookTimeTotal") == r.ticks && cook > previous
                        && ItemStack.matches(k.tile.getItem(0), new ItemStack(r.raw))
                        && k.tile.getItem(1).isEmpty() && k.tile.getItem(2).isEmpty(), "unfinished " + after + ": " + tag);
                inventory(p, after);
                if (previous == 0 || cook == r.ticks - 1) ledger(p, before);
                previous = cook;
                return false;
            }
            check(previous == r.ticks - 1 && cook == 0 && tag.getCompound("RecipesUsed").getInt(r.id) == 1
                    && k.tile.getItem(0).isEmpty() && ItemStack.matches(k.tile.getItem(2), new ItemStack(r.product)),
                    "missed native completion " + after + ": " + tag);
            log("starsrepeat " + after + ": " + previous + " -> 0; " + r.id + " uses 0 -> 1");
            return true;
        });
        page("WORK", v -> !v.busy() && v.rows().getFirst().lines().contains(text("lab.done")));
        server(after + " physical output and chapter ledger", p -> { verify(p, after); return true; });
        press("tab.notes");
        int count = after == Point.C ? after.glass : after.stones;
        page("NOTES", v -> v.rows().stream().anyMatch(row -> row.id().equals("lesson:" + MACHINE + "|" + r.id)
                && row.lines().contains(text(count == 1 ? "observed" : "rotated", count))));
        button(text("lesson", r.product.getDescription()), true);
        shot("starsrepeat-lesson-" + after);
    }

    private static void inventory(ServerPlayer p, Point at) {
        var bag = p.getInventory();
        check(bag.countItem(Items.COAL) == 4 - at.batches() && bag.countItem(Items.COBBLESTONE) == 3 - at.stones
                && bag.countItem(Items.SAND) == 1 - at.glass && bag.countItem(Items.STONE) == 0
                && bag.countItem(Items.GLASS) == 0, "unexpected material balance at " + at);
    }

    private void verify(ServerPlayer p, Point at) {
        inventory(p, at);
        for (int i = 0; i < kilns.size(); ++i) {
            var k = kilns.get(i);
            var tag = k.tile.saveWithoutMetadata(p.registryAccess());
            var uses = tag.getCompound("RecipesUsed");
            check(p.serverLevel().getBlockEntity(k.pos) == k.tile
                    && k.tile.getBlockState().getValue(AbstractFurnaceBlock.FACING) == k.front
                    && tag.getInt("CookTime") == 0 && k.tile.getItem(0).isEmpty() && k.tile.getItem(1).isEmpty(),
                    "wrong furnace at " + k.pos);
            if (i < at.batches())
                check(uses.size() == 1 && uses.getInt(k.recipe.id) == 1
                        && ItemStack.matches(k.tile.getItem(2), new ItemStack(k.recipe.product)), "lost output at " + k.pos);
            else check(uses.isEmpty() && k.tile.isEmpty() && tag.getInt("BurnTime") == 0, "expected cold kiln at " + k.pos);
        }
        ledger(p, at);
        log("starsrepeat " + at + ": stone=" + at.stones + ", glass=" + at.glass
                + ", coal=" + p.getInventory().countItem(Items.COAL) + "; " + switch (at) {
                    case EMPTY, A -> "no act";
                    case ACCEPTED -> "factory.two 1/2";
                    case B, C -> "factory.two 2/2, first=B, no finish";
                    case D -> "act:1 factory.two";
                });
    }

    // Read only the owner's existing book. All starts, debits, lesson updates and receipts come from the game.
    private static Object data(ServerPlayer p) {
        try {
            var get = Class.forName("longlong.worksite.StarBook").getDeclaredMethod("get", ServerPlayer.class, boolean.class);
            get.setAccessible(true);
            return read(get.invoke(null, p, false), "data");
        } catch (ReflectiveOperationException e) { throw new AssertionError("read StarBook", e); }
    }

    private static Object read(Object obj, String key) {
        try {
            var f = obj.getClass().getDeclaredField(key);
            f.setAccessible(true);
            return f.get(obj);
        } catch (ReflectiveOperationException e) { throw new AssertionError(key, e); }
    }

    private static void lesson(Map<?, ?> lessons, Kiln k, int count) {
        var r = k.recipe;
        var row = lessons.get(MACHINE + "|" + r.id);
        check(row != null && read(row, "batches").equals(count) && read(row, "rotated").equals(count > 1)
                && read(row, "actor").equals("journal") && read(row, "recipe").equals(r.id)
                && read(row, "yield").equals(1) && read(row, "ticks").equals(r.ticks)
                && read(row, "input").equals(BuiltInRegistries.ITEM.getKey(r.raw).toString())
                && read(row, "output").equals(BuiltInRegistries.ITEM.getKey(r.product).toString())
                && read(row, "front").equals(k.front.getName()) && read(read(row, "first"), "pos").equals(k.pos.asLong()),
                "wrong lesson for " + r.id + " x" + count + ": " + row);
    }

    private void ledger(ServerPlayer p, Point at) {
        var data = data(p);
        var lessons = (Map<?, ?>) read(data, "lessons");
        check(lessons.size() == (at.stones > 0 ? 1 : 0) + at.glass, "unexpected lessons at " + at);
        if (at.stones > 0) lesson(lessons, kilns.getFirst(), at.stones);
        if (at.glass > 0) lesson(lessons, kilns.get(2), at.glass);
        var trip = read(data, "trip");
        var history = (List<?>) read(data, "history");
        if (at == Point.D) {
            check(trip == null && history.size() == 1 && read(history.getFirst(), "number").equals(1)
                    && read(history.getFirst(), "id").equals(CARD), "expected one finish after D: " + history);
            return;
        }
        check(history.isEmpty(), "early finish at " + at + ": " + history);
        if (at == Point.EMPTY || at == Point.A) {
            check(trip == null, "no chapter before accepting " + CARD);
            return;
        }
        check(trip != null && read(trip, "id").equals(CARD) && read(trip, "count").equals(0)
                && read(trip, "step").equals(at == Point.ACCEPTED ? 0 : 1), "wrong chapter step at " + at);
        if (at == Point.ACCEPTED && ticket == null) ticket = (UUID) read(trip, "ticket");
        check(ticket.equals(read(trip, "ticket")), "chapter replaced at " + at);
        if (at == Point.ACCEPTED) return;
        var b = kilns.get(1);
        var first = read(trip, "firstBatch");
        var stone = lessons.get(MACHINE + "|" + b.recipe.id);
        check(first != null && read(first, "recipe").equals(b.recipe.id)
                && read(first, "signature").equals(read(stone, "signature"))
                && read(first, "facing").equals(b.front.getName()) && read(read(first, "at"), "pos").equals(b.pos.asLong())
                && read(read(first, "at"), "world").equals(p.level().dimension().location().toString()),
                "this act must keep B, not the old lesson or the glass batch: " + first);
    }
}
