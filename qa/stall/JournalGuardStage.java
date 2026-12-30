package ourscraft.trial;

import java.util.UUID;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalAction.Request;
import longlong.worksite.JournalAction.Result;
import longlong.worksite.JournalAction.Review;
import longlong.worksite.JournalAction.Target;
import longlong.worksite.JournalBusiness;
import longlong.worksite.JournalItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ourscraft.trial.Trial.*;

/** Integrated-server side of JournalExchange. Never dispatch a command or write a business book. */
final class JournalGuardStage implements Stage {
    private static final int SAMPLE = 10;
    private static final String ACTION = "craftai.journal.action.";
    private static final String PAPER = "craftai.journal.journalitem.";
    private ServerPlayer owner;
    private BlockPos goods, till, bench;
    private Review pending;

    @Override public boolean tick(ServerPlayer player, BlockPos start, Villager unused, int tick) {
        switch (tick) {
            case 0 -> {
                check(!player.isCreative() && !player.hasPermissions(2) && unused == null, "isolated survival owner");
                owner = player;
                goods = start.north(3);
                till = goods.east();
                bench = start.east(2);
                prepare();
                registration();
                pending = review("base open 2");
                check(!business().shop().open(), "review did not open the shop");
            }
            case 600 -> {
                // Opening has no aim requirement. No intervening begin can supersede this ticket.
                refused(confirm(pending), ACTION + "expired");
                check(!business().shop().open(), "expired approval left the shop closed");
                stock(27, 3);
                placeOrder();
                issueOrder();
                pending = review("base revoke");
                order(1, 0);
                log("journalguard: expired opening rejected; order #1 issued once at 0/3");
            }
            case 645 -> {
                // At least one real 40-tick work interval. The old review predates a durable receipt.
                order(1, 3);
                refused(confirm(pending), ACTION + "expired");
                stock(30, 0);
                papersAfterWork();
                revoke();
            }
            case 690 -> {
                check(business().shop() == null, "revoked stations stayed revoked");
                stock(30, 3);
                papers(1);
                log("journalguard: no second batch after revocation with fresh cane available");
                return true;
            }
        }
        return false;
    }

    private void prepare() {
        var level = owner.serverLevel();
        level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(JournalItems.FISH_MARKER.get()));
        owner.getInventory().setItem(SAMPLE, new ItemStack(Items.PAPER));
        check(business().shop() == null, "no existing grant");
        read("base status");
        for (var route : java.util.List.of("factory power", "factory energy", "factory power here", "factory energy here"))
            refused(immediate(request(route)), ACTION + "power_mod");
        log("journalguard: four unavailable electric challenges explain the missing mod before targeting");
        refused(immediate(request("paper order")), PAPER + "no_order");
        papers(0);
    }

    private void registration() {
        var bag = owner.getInventory();
        var level = owner.serverLevel();
        var before = business();
        var target = aimAt(goods);
        var request = new Request("base goods 24 3", target, SAMPLE, Items.PAPER);
        var cancelled = review(request);
        JournalAction.cancel(level.getServer(), cancelled.ticket());
        refused(confirm(cancelled), ACTION + "expired");

        var switched = review(request);
        check(aimAt(till).forward() == target.forward(), "different block in the same compass direction");
        refused(confirm(switched), ACTION + "expired");
        check(aimAt(goods).equals(target), "returned to the original face");
        refused(confirm(switched), ACTION + "expired");

        var replaced = review(request);
        var original = level.getBlockEntity(goods);
        var state = level.getBlockState(goods);
        level.removeBlock(goods, false);
        level.setBlockAndUpdate(goods, state);
        check(original != level.getBlockEntity(goods) && state.equals(level.getBlockState(goods))
                && aimAt(goods).equals(target), "only the original chest identity changed");
        refused(confirm(replaced), ACTION + "expired");

        var chest = box(goods);
        chest.setItem(0, new ItemStack(Items.PAPER, 27));
        chest.setItem(1, new ItemStack(Items.SUGAR_CANE, 3));
        chest.setChanged();
        var renamed = review(request);
        bag.getItem(SAMPLE).set(DataComponents.CUSTOM_NAME, Component.literal("Personal copy"));
        refused(confirm(renamed), ACTION + "sample");
        bag.setItem(SAMPLE, new ItemStack(Items.PAPER));
        var swapped = review(request);
        bag.setItem(SAMPLE, new ItemStack(Items.STICK));
        refused(confirm(swapped), ACTION + "sample");
        bag.setItem(SAMPLE, new ItemStack(Items.PAPER));
        refused(confirm(swapped), ACTION + "expired");
        check(before.equals(business()), "cancel, changed target, replacement and samples granted nothing");

        var old = review(request);
        var fresh = review(request);
        JournalAction.cancel(level.getServer(), old.ticket());
        refused(confirm(old), ACTION + "expired");
        check(before.equals(business()), "a new goods review is still read-only");
        stock(27, 3);
        success(confirm(fresh), "register goods");
        refused(confirm(fresh), ACTION + "expired");
        var registered = business().shop();
        check(registered != null && goods.equals(registered.goods()) && registered.till() == null
                && !registered.open() && registered.product().price() == 24, "one goods grant at the selected chest");
        check(owner.getMainHandItem().is(JournalItems.FISH_MARKER.get()), "backpack sample did not replace the pen");
        approve(new Request("base till", aimAt(till), -1, null));
        approve(new Request("base bench", aimAt(bench), -1, null));
        var ready = business();
        check(till.equals(ready.shop().till()) && bench.equals(ready.shop().bench()), "registered till and bench");
        read("base status");
        readStock(true);
        check(ready.equals(business()), "status and chest plan preserved the closed shop and its reserve");
        stock(27, 3);
        log("journalguard: cancel, aim, chest identity, named/swapped sample, supersession and replay");
    }

    private void placeOrder() {
        approve(request("base open 2"));
        var before = business();
        check(before.shop().open() && before.limit() == 2 && before.shop().order().number() == 0, "shop opened once");
        var quote = review("base order 3");
        check(before.equals(business()), "order preview created no job or reservation");
        stock(27, 3);
        success(confirm(quote), "order three paper");
        refused(confirm(quote), ACTION + "expired");
        order(1, 0);
    }

    private void issueOrder() {
        var before = business();
        var cancelled = review("paper order");
        JournalAction.cancel(owner.serverLevel().getServer(), cancelled.ticket());
        refused(confirm(cancelled), ACTION + "expired");
        papers(0);
        var bag = owner.getInventory();
        int slot = bag.getFreeSlot();
        check(slot >= 0, "room for one real paper");
        var padding = new java.util.ArrayList<Integer>();
        for (int i = 0; i < bag.items.size(); i++) {
            if (!bag.getItem(i).isEmpty()) continue;
            padding.add(i);
            bag.setItem(i, new ItemStack(Items.DIRT));
        }
        check(bag.getFreeSlot() == -1, "all inventory slots occupied");
        refused(confirm(review("paper order")), PAPER + "full");
        check(before.equals(business()), "full bag changed order");
        papers(0);
        bag.setItem(slot, ItemStack.EMPTY);
        var ticket = review("paper order");
        papers(0);
        var issued = confirm(ticket);
        success(issued, "issue order");
        check(has(issued, PAPER + "issued"), "issued notice");
        refused(confirm(ticket), ACTION + "expired");
        refused(immediate(request("paper order")), PAPER + "already");
        papers(1);
        var document = bag.getItem(slot);
        check(document.is(JournalItems.WORKSHOP_ORDER.get()), "workshop order in the owner's inventory");
        for (int i : padding) {
            if (i == slot) continue;
            check(bag.getItem(i).is(Items.DIRT), "occupied slot preserved");
            bag.setItem(i, ItemStack.EMPTY);
        }
        log("journalguard: full bag refused the slip; freeing one slot issued the original exactly once");
        bag.setItem(slot, owner.getMainHandItem());
        owner.setItemInHand(InteractionHand.MAIN_HAND, document);
        readOrder(0);
        check(before.equals(business()), "issuance and reading did not amend the order");
        stock(27, 3);
    }

    private void papersAfterWork() {
        var before = business();
        read("base status");
        var ledger = read("base ledger");
        check(has(ledger, "craftai.command.base.receipt.made"), "real workshop receipt");
        readOrder(3);
        refused(immediate(request("paper order")), PAPER + "already");

        // The job is complete and the shop is open: a duplicate cannot hide behind 'busy'.
        var bag = owner.getInventory();
        var original = owner.getMainHandItem();
        int slot = bag.getFreeSlot();
        check(slot >= 0, "space to retain the original while handling a copy");
        bag.setItem(slot, original);
        owner.setItemInHand(InteractionHand.MAIN_HAND, original.copy());
        readOrder(3);
        papers(2);
        var held = owner.getMainHandItem();
        var expected = held.copy();
        var data = held.get(DataComponents.CUSTOM_DATA).copyTag();
        var paper = data.getCompound("ourscraft_paper");
        check(paper.hasUUID("seal"), "copy retained a real seal");
        paper.putUUID("seal", UUID.randomUUID());
        held.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        refused(readPaper(expected), PAPER + "moved");
        refused(readPaper(held.copy()), PAPER + "expired");
        papers(2);
        owner.setItemInHand(InteractionHand.MAIN_HAND, bag.removeItemNoUpdate(slot));
        papers(1);
        readOrder(3);
        check(before.equals(business()), "read, duplicate and forged papers did not change a completed order");
        order(1, 3);
        stock(30, 0);
        log("journalguard: real receipt 3/3; original and copy read the same job; switched/forged seal refused");
    }

    private void revoke() {
        approve(request("base order 3"));
        order(2, 0);
        refused(readPaper(owner.getMainHandItem().copy()), PAPER + "expired");
        var obsolete = review("paper order");
        var revoke = review("base revoke");
        order(2, 0);
        success(confirm(revoke), "revoke active shop");
        refused(confirm(obsolete), ACTION + "expired");
        refused(confirm(revoke), ACTION + "expired");
        refused(confirm(review("base open 2")), "craftai.command.base.none");
        refused(confirm(review("base order 3")), "craftai.command.base.closed");
        refused(immediate(request("paper order")), PAPER + "no_order");
        refused(readPaper(owner.getMainHandItem().copy()), PAPER + "expired");
        read("base status");
        readStock(false);
        check(business().shop() == null, "no station grant after revocation");
        papers(1);
        stock(30, 0);
        var chest = box(goods);
        chest.setItem(1, new ItemStack(Items.SUGAR_CANE, 3));
        chest.setChanged();
    }

    private Target aimAt(BlockPos pos) {
        aim(owner, pos);
        var pick = owner.pick(owner.blockInteractionRange(), 1, false);
        if (!(pick instanceof BlockHitResult hit) || pick.getType() != HitResult.Type.BLOCK
                || !hit.getBlockPos().equals(pos)) throw new AssertionError("expected block under cursor: " + pos);
        return new Target(pos, hit.getDirection(), owner.getDirection(), null);
    }

    private JournalBusiness.Snapshot business() {
        var level = owner.serverLevel();
        var reply = JournalBusiness.read(level.getServer(), owner.getUUID(), level.dimension());
        check(reply.result() == JournalBusiness.Result.READY && reply.view().enabled(), "owner can read workshop state");
        return reply.view();
    }

    private Container box(BlockPos pos) {
        return (Container) owner.serverLevel().getBlockEntity(pos);
    }

    private void stock(int paper, int cane) {
        var chest = box(goods);
        check(chest.countItem(Items.PAPER) == paper && chest.countItem(Items.SUGAR_CANE) == cane
                && box(till).isEmpty(), "expected " + paper + " paper, " + cane + " cane, empty till");
        check(ItemStack.matches(owner.getInventory().getItem(SAMPLE), new ItemStack(Items.PAPER)), "sample intact");
        var shop = business().shop();
        if (shop != null) check(shop.product().reserve() == 3 && shop.product().keep() == 3
                && shop.sold() == 0 && shop.earnings() == 0, "three reserved, no phantom sales");
    }

    private void order(long number, int delivered) {
        var shop = business().shop();
        check(shop != null && shop.open() && shop.order().equals(new JournalBusiness.Order(number, 3, delivered, false)),
                "open shop, order #" + number + " at " + delivered + "/3");
    }

    private void papers(int count) {
        check(owner.getInventory().countItem(JournalItems.WORKSHOP_ORDER.get()) == count, "expected " + count + " papers");
    }

    private void readStock(boolean reserved) {
        var result = immediate(new Request("pantry chest plan minecraft:paper 27", aimAt(goods), -1, null));
        success(result, "plan from pointed chest");
        check(has(result, "craftai.command.pantry.row.held") == reserved, "pantry respects the current reserve");
    }

    private Result readPaper(ItemStack expected) {
        var level = owner.serverLevel();
        return JournalAction.readPaper(level.getServer(), owner.getUUID(), level.dimension(), expected);
    }

    private void readOrder(int delivered) {
        var result = readPaper(owner.getMainHandItem().copy());
        success(result, "read held order");
        check(has(result, PAPER + "order") && result.lines().contains(Component.translatable(PAPER + "progress", delivered, 3)),
                "live progress on the issued paper: " + delivered + "/3");
        check(result.shortcuts().stream().map(link -> link.getValue()).toList().equals(
                java.util.List.of("/ourscraft base status", "/ourscraft base ledger")), "only read-only links on order");
    }

    private static Request request(String route) { return new Request(route, null, -1, null); }

    private JournalAction.Answer begin(Request request) {
        var level = owner.serverLevel();
        return JournalAction.begin(level.getServer(), owner.getUUID(), level.dimension(), request);
    }

    private Result immediate(Request request) {
        if (begin(request) instanceof Result result) return result;
        throw new AssertionError("expected an immediate answer: " + request.route());
    }

    private Result read(String route) {
        var result = immediate(request(route));
        success(result, route);
        return result;
    }

    private Review review(String route) { return review(request(route)); }

    private Review review(Request request) {
        var answer = begin(request);
        if (answer instanceof Review review && !review.details().isEmpty()) return review;
        throw new AssertionError("expected review: " + request.route() + " got " + answer);
    }

    private Result confirm(Review review) {
        var level = owner.serverLevel();
        return JournalAction.confirm(level.getServer(), owner.getUUID(), level.dimension(), review.ticket());
    }

    private void approve(Request request) { success(confirm(review(request)), request.route()); }

    private static boolean has(Result result, String key) {
        return result.lines().stream().anyMatch(line -> has(line, key));
    }

    // Failure styling and pantry rows can wrap the actual translation in an empty parent.
    private static boolean has(Component line, String key) {
        if (line.getContents() instanceof TranslatableContents text && text.getKey().equals(key)) return true;
        return line.getSiblings().stream().anyMatch(child -> has(child, key));
    }

    private static void success(Result result, String action) {
        check(result.ok() && !result.lines().isEmpty(), action + ": " + result.lines());
    }

    private static void refused(Result result, String reason) {
        check(!result.ok() && has(result, reason), "expected refusal " + reason + ", got " + result.lines());
    }
}
