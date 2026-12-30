package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalLabels;
import longlong.worksite.PantryView;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.Trial.*;

/** journalpicker: use the player's controls; route strings below are only expected receipt destinations. */
final class JournalPickerStage implements Stage {
    private static final String TORCH = "minecraft:torch", SIGN = "minecraft:oak_sign";
    private static final String ABSENT = "minecraft:journalpicker_missing";
    private static final String SKU = "minecraft:amethyst_shard";
    private static final String OPEN = "shop open " + SKU + " ";
    private static final Component CLOSE = Component.literal("×");
    private static final Component DIAGRAM = PantryView.text("recipe_button");
    private static final Component PLAN = PantryView.text("plan_button");
    private static final Component SUMMARY = picker("summary");
    private static final Component CHECK = picker("check");
    private static final Component QUANTITY = picker("quantity");

    private record Move(String name, Predicate<Minecraft> client, Consumer<ServerPlayer> server) {}
    private final ArrayDeque<Move> moves = new ArrayDeque<>();
    private CompletableFuture<Boolean> pending;
    private int since, next;
    private BlockPos counter;
    private List<ItemStack> original;

    @Override public boolean tick(ServerPlayer player, BlockPos site, Villager buyer, int tick) {
        if (tick == 0) {
            check(buyer == null && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && !player.hasPermissions(2), "journalpicker requires a fresh survival fixture");
            prepare(player, site);
            recipes();
            inventory();
            stall();
            next = 15;
        }
        if (moves.isEmpty()) {
            checkStall(player, true);
            log("journalpicker: recipe diagram + ID summary, 257 + 3 bag plan, empty stall only, no automation");
            return true;
        }
        Move move = moves.getFirst();
        check(tick - since < 300, "journalpicker stalled: " + move.name());
        if (pending != null) {
            if (!pending.isDone()) return false;
            boolean done = pending.join();
            pending = null;
            if (done) {
                advance(tick);
                return false;
            }
        }
        if (tick < next) return false;
        if (move.server() != null) {
            move.server().accept(player);
            advance(tick);
            return false;
        }
        var server = player.serverLevel().getServer();
        var owner = player.getUUID();
        var dimension = player.serverLevel().dimension();
        var mc = Minecraft.getInstance();
        pending = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && mc.level != null && mc.player != null
                    && owner.equals(mc.player.getUUID()) && dimension.equals(mc.level.dimension()),
                    "journalpicker session changed");
            check(!(mc.screen instanceof ChatScreen), "unexpected chat at " + move.name());
            return mc.getOverlay() == null && move.client().test(mc);
        });
        next = tick + 5; // Allow a frame between input, inspecting the result and taking its photo.
        return false;
    }

    private void advance(int tick) {
        log("picker @" + tick + ": " + moves.removeFirst().name());
        since = tick;
    }

    private void until(String name, Predicate<Minecraft> action) { moves.add(new Move(name, action, null)); }
    private void server(String name, Consumer<ServerPlayer> action) { moves.add(new Move(name, null, action)); }
    private void act(String name, Consumer<Screen> action) {
        until(name, mc -> { action.accept(mc.screen); return true; });
    }
    private void press(Component label) { act("click " + label.getString(), s -> click(s, label)); }
    private void capture(String name) { act(name, s -> photo("journalpicker-" + name)); }
    private static Component picker(String key) { return Component.translatable("craftai.journal.picker." + key); }
    private static Component desk(String key) { return Component.translatable("ourscraft.desk." + key); }

    private void prepare(ServerPlayer p, BlockPos site) {
        var level = p.serverLevel();
        var manager = level.getRecipeManager();
        var torch = manager.byKey(ResourceLocation.parse(TORCH)).orElseThrow().value();
        var output = torch.getResultItem(level.registryAccess());
        check(torch.getType() == RecipeType.CRAFTING && output.is(Items.TORCH) && output.getCount() == 4
                && manager.byKey(ResourceLocation.parse(ABSENT)).isEmpty(), "unexpected live torch or missing-ID fixture");
        counter = site.north(2);
        check(level.isEmptyBlock(counter) && level.isEmptyBlock(counter.above()), "counter space occupied");
        level.setBlockAndUpdate(counter, Blocks.CHEST.defaultBlockState());
        var bag = p.getInventory();
        // Seven old torches across hotbar and pack must not offset an order for 257 NEW ones.
        bag.setItem(1, new ItemStack(Items.TORCH, 4));
        bag.setItem(9, new ItemStack(Items.TORCH, 3));
        bag.setItem(10, new ItemStack(Items.COAL, 64));
        bag.setItem(11, new ItemStack(Items.COAL));
        bag.setItem(12, new ItemStack(Items.STICK, 64));
        bag.setItem(13, new ItemStack(Items.STICK, 2));
        bag.setItem(14, new ItemStack(Items.OAK_PLANKS, 6));
        p.inventoryMenu.broadcastChanges();
        original = bag.items.stream().map(ItemStack::copy).toList();
        checkStall(p, false);
        aim(p, counter);
    }

    private void checkStall(ServerPlayer p, boolean opened) {
        var level = p.serverLevel();
        var state = level.getBlockState(counter);
        check(state.is(Blocks.CHEST) && state.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                && level.getBlockEntity(counter) instanceof ChestBlockEntity chest && chest.isEmpty(),
                "the single stall chest must remain empty");
        check(p.getMainHandItem().isEmpty() && p.getInventory().countItem(Items.AMETHYST_SHARD) == 0,
                "no hand or inventory sample for the stall");
        for (int i = 0; i < original.size(); i++)
            check(ItemStack.matches(original.get(i), p.getInventory().items.get(i)), "inventory changed in slot " + i);
        var page = CampPage.current(level.getServer(), p.getUUID());
        check(page != null && !page.configured() && !page.working(), "ordinary stall must not register or start a base");
        var access = JournalAccess.read(level.getServer(), p.getUUID(), level.dimension());
        check(access != null && access.shopEnabled(), "shop feature unavailable");
        var stall = access.stall();
        if (!opened) check(stall == null, "no stall before approval: " + stall);
        else check(stall != null && stall.state() == JournalAccess.Counter.READY && stall.reserve() == 5
                && stall.item().equals(Items.AMETHYST_SHARD.getDescription()), "wrong approved stall: " + stall);
    }

    private void journal(String tab) {
        until("aim at counter and press J", mc -> {
            if (mc.screen != null || !mc.isWindowActive() || !(mc.hitResult instanceof BlockHitResult hit)
                    || hit.getType() != HitResult.Type.BLOCK || !counter.equals(hit.getBlockPos())) return false;
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        until("journal ready", mc -> DeskDriver.deskReady(mc.screen));
        press(desk(tab));
    }

    private void more(String mode) {
        press(ui("more"));
        var label = JournalLabels.name("@pick/" + mode);
        until("more -> " + mode, mc -> {
            DeskDriver.expect(mc.screen, "JournalMenu");
            var target = find(mc.screen, label);
            if (target == null) {
                click(mc.screen, Component.literal("›"));
                return false;
            }
            click(mc.screen, target);
            return true;
        });
    }

    private static void mode(Screen s, String name) {
        title(s, "JournalPickerScreen", picker("title." + name));
    }

    private void select(String mode, Item item) {
        until("pick " + item, mc -> {
            mode(mc.screen, mode);
            var tile = find(mc.screen, item.getDefaultInstance().getHoverName());
            if (tile == null) return false; // Bag reads and the all-items index complete on later ticks.
            click(mc.screen, tile);
            return true;
        });
    }

    private static long tiles(Screen s, Item item) {
        var name = item.getDefaultInstance().getHoverName();
        return s.children().stream().filter(child -> child instanceof AbstractButton b && b.visible
                && b.getMessage().equals(name)).count();
    }

    private static EditBox field(Screen screen, Component label) {
        var fields = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> box.visible && box.active && box.getMessage().equals(label)).toList();
        check(fields.size() == 1, "expected one active field " + label + " on " + screen);
        return fields.getFirst();
    }

    private void type(Component label, String text) {
        act("type " + text, screen -> {
            var box = field(screen, label);
            check(screen.mouseClicked(box.getX() + 6, box.getY() + 6, 0) && box.isFocused(), "focus " + label);
            screen.mouseReleased(box.getX() + 6, box.getY() + 6, 0);
            screen.keyPressed(InputConstants.KEY_END, 0, 0);
            for (int i = box.getValue().length(); i > 0 && !box.getValue().isEmpty(); i--)
                check(screen.keyPressed(InputConstants.KEY_BACKSPACE, 0, 0), "erase " + label);
            for (char ch : text.toCharArray()) check(screen.charTyped(ch, 0), "type into " + label);
            check(box.getValue().equals(text), "field value " + box.getValue() + " instead of " + text);
        });
    }

    private void recipes() {
        journal("pantry");
        press(desk("do.diagram"));
        select("recipe", Items.OAK_SIGN);
        until("product has a verified method", mc -> button(mc.screen, DIAGRAM).active && button(mc.screen, SUMMARY).active);
        capture("product");
        press(DIAGRAM);
        worksheet("recipe", "pantry recipe " + SIGN, card -> {
            check(card.steps().size() == 1, "expected a single sign diagram");
            var diagram = card.steps().getFirst();
            check(diagram.id().equals(SIGN) && diagram.type().equals("minecraft:crafting")
                    && diagram.output().is(Items.OAK_SIGN) && diagram.output().getCount() == 3
                    && diagram.width() == 3 && diagram.height() == 3 && diagram.cells().size() == 9,
                    "incorrect oak sign diagram: " + diagram);
            for (int i = 0; i < 9; i++) {
                var cell = diagram.cells().get(i);
                check(i == 6 || i == 8 ? cell.blank() : cell.selected().is(i == 7 ? Items.STICK : Items.OAK_PLANKS),
                        "incorrect sign slot " + i);
            }
        });
        capture("diagram");
        press(CLOSE);
        press(picker("number"));
        act("recipe number screen", s -> mode(s, "number"));
        lookup(TORCH);
        until("valid ID enables both views", mc -> button(mc.screen, SUMMARY).active && button(mc.screen, DIAGRAM).active);
        type(picker("number"), TORCH + " extra");
        act("reject trailing words and invalidate prior result", s -> {
            check(!button(s, CHECK).active, "a malformed ID can be checked");
            rejectSubmission(s);
        });
        capture("invalid-id");
        lookup(ABSENT);
        until("missing ID rejected by this world", mc -> {
            if (!button(mc.screen, CHECK).active) return false;
            rejectSubmission(mc.screen);
            return true;
        });
        capture("missing-id");
        lookup(TORCH);
        until("verified torch ID", mc -> button(mc.screen, SUMMARY).active && button(mc.screen, DIAGRAM).active);
        capture("verified-id");
        press(SUMMARY);
        until("torch summary: crafting, four, alternative fuels + stick", mc -> {
            var s = mc.screen;
            if (!receipt(s, "recipe " + TORCH, false, true, "recipe")) return false;
            expectLine(s, "craftai.command.recipe", TORCH, "4", Items.TORCH.getDescription().getString(), "minecraft:crafting");
            var ingredients = arguments(s, "craftai.command.ingredients");
            check(ingredients.size() == 1, "expected one candidate list");
            var slots = ingredients.getFirst().split(" \\+ ");
            check(slots.length == 2 && slots[1].equals("minecraft:stick")
                    && Set.of(slots[0].split(" / ")).equals(Set.of("minecraft:coal", "minecraft:charcoal")),
                    "incorrect torch candidates " + ingredients);
            return true;
        });
        capture("summary");
        press(ui("back"));
        press(CommonComponents.GUI_BACK);
        press(CommonComponents.GUI_CANCEL);
    }

    private void lookup(String id) {
        type(picker("number"), id);
        act("request exact holder " + id, s -> {
            click(s, CHECK);
            check(!button(s, CHECK).active && !button(s, SUMMARY).active && !button(s, DIAGRAM).active,
                    "lookup retained an unverified action");
        });
    }

    private static void rejectSubmission(Screen s) {
        mode(s, "number");
        for (var label : List.of(SUMMARY, DIAGRAM)) {
            var b = button(s, label);
            check(!b.active, "invalid ID enabled " + label);
            double x = b.getX() + b.getWidth() / 2., y = b.getY() + b.getHeight() / 2.;
            check(!s.mouseClicked(x, y, 0) && Minecraft.getInstance().screen == s,
                    "invalid ID left the picker via " + label);
        }
    }

    private void inventory() {
        more("bag");
        press(picker("bag"));
        select("bag", Items.TORCH);
        type(QUANTITY, "257");
        select("bag", Items.TORCH);
        act("same bag item retains target", s -> {
            check(field(s, QUANTITY).getValue().equals("257"), "bag target reset");
            check(tiles(s, Items.TORCH) == 1 && tiles(s, Items.OAK_SIGN) == 0,
                    "the two stacks must share a single inventory tile");
        });
        press(picker("count"));
        until("bag: four hotbar + three pack = seven, short 250", mc -> {
            if (!receipt(mc.screen, "bag " + TORCH + " 257", false, true, "bag")) return false;
            expectLine(mc.screen, "craftai.command.bag", TORCH, "7", "257", "250");
            return true;
        });
        capture("stock");
        press(ui("back"));
        press(CommonComponents.GUI_CANCEL);
        press(ui("back"));
        press(desk("do.plan"));
        select("plan", Items.TORCH);
        type(QUANTITY, "257");
        select("plan", Items.OAK_SIGN);
        type(QUANTITY, "513");
        act("reject five rows", s -> check(!button(s, PLAN).active, "257 + 513 exceeded the four-row budget"));
        capture("overflow");
        type(QUANTITY, "3");
        select("plan", Items.TORCH);
        act("return to the same 257-torch goal", s -> {
            // One catalog tile and one editable goal, even when the server needs two rows.
            check(tiles(s, Items.TORCH) == 2 && field(s, QUANTITY).getValue().equals("257") && button(s, PLAN).active,
                    "reselecting the torch duplicated or reset its goal");
        });
        capture("goals");
        press(PLAN);
        worksheet("bag", "pantry plan " + TORCH + " 256 " + TORCH + " 1 " + SIGN + " 3", card -> {
            var title = product(Items.TORCH, 257) + " + " + product(Items.OAK_SIGN, 3);
            check(card.ready() && card.title().getString().equals(title) && card.rows().size() == 4,
                    "wrong joint bill " + card.title().getString() + ": " + card.issues() + " " + card.rows());
            row(card, "use", Items.COAL, 65, 65);
            row(card, "use", Items.STICK, 66, 66);
            row(card, "use", Items.OAK_PLANKS, 6, 6);
            row(card, "extra", Items.TORCH, 3, 0);
            check(card.steps().size() == 2 && card.steps().stream().anyMatch(step -> step.id().equals(TORCH)
                    && step.batches() == 65 && step.output().is(Items.TORCH) && step.output().getCount() == 4)
                    && card.steps().stream().anyMatch(step -> step.id().equals(SIGN) && step.batches() == 1
                    && step.output().is(Items.OAK_SIGN) && step.output().getCount() == 3), "wrong batch totals");
        });
        capture("bill");
        press(CLOSE);
        press(CommonComponents.GUI_CANCEL);
        press(CLOSE);
        server("65 batches + one sign batch, all materials retained", p -> {
            checkStall(p, false);
            aim(p, counter);
        });
    }

    private static String product(Item item, int count) {
        return PantryView.text("product", PantryView.name(item.getDefaultInstance()), count).getString();
    }

    private static void row(PantryView.Card card, String kind, Item item, int count, int available) {
        check(card.rows().stream().anyMatch(r -> r.label().equals(kind) && r.item().is(item)
                && r.amount() == count && r.available() == available), "wrong " + kind + " " + item + ": " + card.rows());
    }

    private void worksheet(String source, String route, Consumer<PantryView.Card> inspect) {
        until("native worksheet " + source, mc -> {
            var s = mc.screen;
            if (s.getClass().getSimpleName().equals("JournalExchange")) {
                if (!DeskDriver.ready(s, route)) return false;
                throw new AssertionError("expected native worksheet, got a receipt for " + route);
            }
            title(s, "PantryScreen", PantryView.text(source.equals("recipe") ? "diagram" : "worksheet"));
            // Only read the detached card that actually backs the visible grid. Never invoke a planner.
            try {
                var field = s.getClass().getDeclaredField("book");
                field.setAccessible(true);
                var book = (PantryView) field.get(s);
                check(book.source().equals(source) && !book.ideas() && book.cards().size() == 1
                        && book.owner().equals(mc.player.getUUID()) && book.server() == mc.getSingleplayerServer(),
                        "wrong worksheet: " + book.source());
                inspect.accept(book.cards().getFirst());
                return true;
            } catch (ReflectiveOperationException error) {
                throw new AssertionError("cannot inspect PantryScreen.book", error);
            }
        });
    }

    private void stall() {
        journal("shop");
        more("stall");
        type(picker("search"), SKU);
        select("stall", Items.AMETHYST_SHARD);
        capture("stall");
        press(picker("stall_next"));
        reserve(3);
        reviewStall(4);
        capture("cancel");
        press(ui("cancel"));
        server("cancelled review grants nothing", p -> checkStall(p, false));
        reserve(4);
        reviewStall(5);
        capture("confirm");
        press(ui("confirm"));
        until("opened an empty stall, no sales", mc -> {
            if (!receipt(mc.screen, OPEN + "5", true, true, "shop.opened")) return false;
            String item = Items.AMETHYST_SHARD.getDescription().getString();
            expectLine(mc.screen, "craftai.command.shop.stock", item, "0", "5");
            expectLine(mc.screen, "craftai.command.shop.ledger", item, "0", "0");
            return true;
        });
        capture("opened");
        press(ui("back"));
        act("back to the stall picker", s -> mode(s, "stall"));
        press(CommonComponents.GUI_CANCEL);
        press(ui("back"));
        press(CLOSE);
        until("return to survival", mc -> mc.screen == null);
    }

    private void reserve(int from) {
        act("increase reserve from " + from, s -> {
            DeskDriver.expect(s, "JournalForm");
            check(button(s, ui("sample", Items.AMETHYST_SHARD.getDescription())).active,
                    "catalog product missing from stall form");
            var keep = field(s, ui("reserve"));
            check(keep.getValue().equals(Integer.toString(from)), "wrong initial reserve");
            click(s, Component.literal("+"));
            check(keep.getValue().equals(Integer.toString(from + 1)), "reserve did not increase");
        });
        press(ui("next"));
    }

    private void reviewStall(int keep) {
        until("review the targeted chest, amethyst and reserve " + keep, mc -> {
            if (!review(mc.screen, OPEN + keep, "stall")) return false;
            expectLine(mc.screen, "craftai.journal.action.stall", Items.AMETHYST_SHARD.getDescription().getString(),
                    Integer.toString(keep));
            var block = arguments(mc.screen, "craftai.journal.action.block");
            check(block.size() == 3 && block.getFirst().equals(Blocks.CHEST.getName().getString())
                    && block.get(1).equals(counter.toShortString()), "wrong stall chest: " + block);
            return true;
        });
        server("preview has no effect", p -> checkStall(p, false));
    }

    private static List<String> arguments(Screen s, String key) {
        var matches = lines(s, key);
        check(matches.size() == 1, "expected one " + key + ": " + matches);
        var text = (TranslatableContents) matches.getFirst().getContents();
        return java.util.Arrays.stream(text.getArgs())
                .map(value -> value instanceof Component c ? c.getString() : String.valueOf(value)).toList();
    }

    private static void expectLine(Screen s, String key, String... expected) {
        var actual = arguments(s, key);
        check(actual.equals(List.of(expected)), "wrong " + key + ": " + actual);
    }
}
