package ourscraft.trial;

import java.util.Arrays;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalAction.Review;
import longlong.worksite.JournalBusiness;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.*;

/** Start with Trial's first sale. Exercise real shop placements, player placements and crafting orders. */
final class CommissionStage implements Stage {
    private Villager other;
    private int step, next;
    private String expected;

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager customer, int tick) throws Exception {
        check(tick < 2650, "commission timeout at step " + step);
        if (tick < next) return false;
        if (expected != null && !heard(expected)) {
            check(tick < next + 60, "missing commission chat: " + expected);
            return false;
        }
        expected = null;
        next = tick + 10;
        var level = p.serverLevel();
        var goods = start.north(2);
        var till = start.west(2);
        var stock = (Container) level.getBlockEntity(goods);
        var south = start.south(2).below();
        var east = start.east(3).south().below();
        var west = start.west(2).north().below();
        var north = start.east(3).north(2).below();
        var spare = start.east(2).north(2);
        switch (step++) {
            case 0 -> {
                check(customer != null && customer.getOffers().getFirst().getUses() == 1
                        && stock.countItem(Items.IRON_INGOT) == 2, "start after the real toolsmith sale");
                level.setDayTime(14800);
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                other = EntityType.VILLAGER.create(level);
                other.setVillagerData(customer.getVillagerData());
                other.setNoAi(true);
                other.moveTo(start.getX() - 1.5, start.getY(), start.getZ() + 1.5, 0, 0);
                check(level.addFreshEntity(other), "second toolsmith");
                int slot = p.getInventory().getFreeSlot();
                check(slot >= 0 && slot < 9, "free sample slot");
                p.getInventory().selected = slot;
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
                aim(p, goods);
                command(p, "base goods 4 2");
                aim(p, till);
                command(p, "base till");
                aim(p, south);
                command(p, "base road");
                command(p, "base focus road");
                supply(stock, 2);
                level.setBlockAndUpdate(south.south(2).above(), Blocks.GLASS.defaultBlockState());
                face(p, customer);
                refuse(p, "commission offer");
                level.removeBlock(south.south(2).above(), false);
                expected = "七格路面";
            }
            case 1 -> {
                freshChat();
                face(p, customer);
                command(p, "commission");
                expected = "店里的熟客";
            }
            case 2 -> {
                check(heard("模组提议") && heard("不是原版交易") && heard("初遇的路边"), "mod proposal, not dialogue");
                click(p, "commission decline 1");
                command(p, "commission");
                refuse(p, "commission accept 1");
                expected = "已婉拒 #1";
            }
            case 3 -> {
                check(occurrences("模组提议") == 1, "decline silenced repeat invitations");
                face(p, customer);
                click(p, "commission offer");
                face(p, other);
                refuse(p, "commission accept 2");
                face(p, customer);
                command(p, "commission accept 2");
                level.setBlockAndUpdate(spare, Blocks.BARREL.defaultBlockState());
                aim(p, spare);
                var original = business(p);
                var change = tillReview(p, target(p, spare), false, 2);
                JournalAction.cancel(level.getServer(), change.ticket());
                expired(p, change);
                check(till.equals(original.shop().till()) && original.equals(business(p)),
                        "cancelling the #2 warning must keep till A");
                progress(p, 2, 0);
                log("commission journal: till B warned for #2; cancelled, still on A at 0/3");
                command(p, "base till");
                check(spare.equals(business(p).shop().till()), "legacy command selected till B");
                aim(p, till);
                command(p, "base till");
                check(till.equals(business(p).shop().till()), "legacy command returned to till A");
                refuse(p, "commission status");
                log("PASS commission: selecting till B and returning to A did not restore agreement 2");
                command(p, "commission cancel 2");
                face(p, customer);
                command(p, "commission offer");
                refuse(p, "commission cancel 2");
                command(p, "commission accept 3");
                refuse(p, "commission deliver 3");
                check(stock.countItem(Items.TORCH) == 2, "acceptance did not spend any stock");
                expected = "已接下 #3";
                next = tick + 48;
            }
            case 4 -> {
                check(level.isEmptyBlock(south.above()) && stock.countItem(Items.TORCH) == 2,
                        "acceptance does not silently start the shop");
                check(heard("确认开店") && !heard("离店等客"), "standalone commission keeps its own immediate start");
                command(p, "base open 1");
                next = tick + 139;
            }
            case 5 -> {
                check(stock.countItem(Items.TORCH) == 0 && level.isEmptyBlock(south.south(6).above()), "two, not three");
                command(p, "commission status");
                refuse(p, "base inspect");
                supply(stock, 1);
                expected = "新灯 2/3";
                next = tick + 65;
            }
            case 6 -> {
                checkLights(p, south, Direction.SOUTH);
                command(p, "commission status");
                refuse(p, "commission deliver 3");
                expected = "三盏新灯已经亮了";
            }
            case 7 -> {
                click(p, "base inspect");
                stand(p, start.east().south());
                aim(p, east);
                var redraw = review(p, "base road", target(p, east), 3);
                JournalAction.cancel(level.getServer(), redraw.ticket());
                expired(p, redraw);
                log("commission journal: redraw warned for #3 before changing the inspected road");
                command(p, "base road");
                face(p, customer);
                refuse(p, "commission deliver 3");
                command(p, "commission cancel 3");
                command(p, "commission offer");
                command(p, "commission accept 4");
                refuse(p, "commission deliver 4");
                supply(stock, 2);
                command(p, "base open 1");
                expected = "不能拿另一条路的凭证";
                next = tick + 148;
            }
            case 8 -> {
                var third = east.east(6).above();
                check(stock.countItem(Items.TORCH) == 0 && level.isEmptyBlock(third), "two shop placements before help");
                reselectWorkingTill(p, till);
                stand(p, third.north(2));
                placeByHand(p, third);
                next = tick + 20;
            }
            case 9 -> {
                checkLights(p, east, Direction.EAST);
                refuse(p, "base inspect");
                refuse(p, "commission status");
                var third = east.east(6).above();
                check(p.canInteractWithBlock(third, 0) && p.gameMode.destroyBlock(third) && level.isEmptyBlock(third),
                        "player removes only the hand-placed torch");
                supply(stock, 1);
                stand(p, start.east().south());
                expected = "只取下自己补的那支";
                next = tick + 68;
            }
            case 10 -> {
                checkLights(p, east, Direction.EAST);
                check(stock.countItem(Items.TORCH) == 0, "shop spent the third torch after the refusal");
                command(p, "base inspect");
                level.setBlockAndUpdate(east.east(2).above(), Blocks.GLASS.defaultBlockState());
                face(p, customer);
                refuse(p, "commission deliver 4");
                level.removeBlock(east.east(2).above(), false);
                stand(p, start);
                face(p, other);
                refuse(p, "commission deliver 4");
                refuse(p, "commission leave 4");
                expected = "别的村民不能代领";
                log("PASS commission: silence, old clicks, shop pause, 2/3, reroute, previous inspection, live obstruction");
            }
            case 11 -> {
                freshChat();
                face(p, customer);
                command(p, "commission status");
                expected = "验收回执 B8";
            }
            case 12 -> {
                // The handover changes the agreement, not the shop, target, or server tick.
                var before = business(p);
                aim(p, spare);
                var box = target(p, spare);
                var move = tillReview(p, box, false, 4);
                face(p, customer);
                click(p, "commission deliver 4");
                aim(p, spare);
                check(box.equals(target(p, spare)), "same till B and face after handover");
                expired(p, move);
                check(before.equals(business(p)), "a till review for delivered #4 must not move the till");
                face(p, customer);
                log("commission journal: #4 delivered after reselecting A; outstanding move to B expired");
                expected = "当面交回";
            }
            case 13 -> {
                check(heard("模组感谢笺 #4") && heard("点灯 B5、B6、B7 · 验收 B8")
                        && suggestion("/craftai souvenir lamps").equals("craftai souvenir lamps"),
                        "only new placement and inspection receipts, with a keepsake link");
                log("PASS commission: manual third light refused, same agreement recovered with B5 B6 B7 and inspection B8");
                photo("commission-home");
                next = tick + 20;
            }
            case 14 -> {
                face(p, customer);
                refuse(p, "commission deliver 4");
                refuse(p, "commission offer");
                stand(p, start.north());
                aim(p, west);
                command(p, "base road");
                stand(p, start);
                face(p, customer);
                command(p, "commission offer");
                command(p, "commission accept 5");
                supply(stock, 3);
                command(p, "base open 1");
                next = tick + 148;
            }
            case 15 -> {
                checkLights(p, west, Direction.WEST);
                command(p, "base inspect");
                var original = customer.getOnPos();
                customer.moveTo(start.getX() + 4.5, start.getY(), start.getZ() + .5, 90, 0);
                aim(p, start.east().below());
                refuse(p, "commission leave 5");
                aim(p, original);
                var before = business(p);
                var revoke = review(p, "base revoke", null, 5);
                command(p, "commission leave 5");
                expired(p, revoke);
                check(before.shop().open() && before.equals(business(p)), "expired #5 review changed the shop");
                log("commission journal: #5 revoke warning expired after leaving the note");
                refuse(p, "commission leave 5");
                command(p, "commission notes");
                command(p, "commission note 4");
                check(suggestion("/craftai souvenir lamps").equals("craftai souvenir lamps"), "print link was offered");
                expected = "原地留笺，未当面交付";
            }
            case 16 -> {
                check(heard("可在相册里找验收回执 B8") && heard("验收 B12"), "old note never directs to a newer print");
                check(customer.getOffers().getFirst().getUses() == 1 && stock.countItem(Items.IRON_INGOT) == 2
                        && p.getInventory().countItem(Items.EMERALD) == 1 && stock.countItem(Items.TORCH) == 0
                        && ((Container) level.getBlockEntity(till)).isEmpty(), "no fabricated payment, sale or refund");
                command(p, "base stop");
                var server = level.getServer();
                server.saveEverything(false, true, true);
                var file = server.getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_commission_" + p.getUUID() + ".dat");
                var n = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
                var rows = n.getList("notes", Tag.TAG_COMPOUND);
                check(!n.contains("current") && rows.size() == 2 && n.getInt("serial") == 5, "only completed notes saved");
                check(rows.getCompound(0).getLong("inspection") == 12 && !rows.getCompound(0).getBoolean("byHand")
                        && rows.getCompound(1).getBoolean("byHand") && rows.getCompound(1).getBoolean("regular")
                        && Arrays.equals(rows.getCompound(1).getLongArray("lamps"), new long[]{5, 6, 7}),
                        "durable route evidence and handover mode");
                log("PASS commission: 9 real torches, original toolsmith and original spot, 2 notes, no second payment");
            }
            case 17 -> {
                command(p, "base revoke");
                stand(p, start);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
                aim(p, goods);
                command(p, "base goods 24 0");
                aim(p, till);
                command(p, "base till");
                level.setBlockAndUpdate(spare, Blocks.CRAFTING_TABLE.defaultBlockState());
                aim(p, spare);
                command(p, "base bench");
                stand(p, start.east(3));
                aim(p, north);
                command(p, "base road");
                face(p, customer);
                command(p, "commission offer");
                command(p, "commission accept 6");
                supply(stock, 3);
                command(p, "base focus road");
                command(p, "base open 1");
                next = tick + 148;
            }
            case 18 -> {
                checkLights(p, north, Direction.NORTH);
                command(p, "base inspect");
                stock.setItem(2, new ItemStack(Items.SUGAR_CANE, 64));
                stock.setItem(3, new ItemStack(Items.SUGAR_CANE, 32));
                stock.setChanged();
                command(p, "base order 96");
                next = tick + 32 * 40 + 24;
            }
            case 19 -> {
                check(stock.countItem(Items.PAPER) == 96 && stock.countItem(Items.SUGAR_CANE) == 0,
                        "32 real paper batches after inspection");
                var server = level.getServer();
                server.saveEverything(false, true, true);
                var file = server.getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_base_" + p.getUUID() + ".dat");
                var n = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
                var recent = n.getList("journal", Tag.TAG_COMPOUND);
                var road = n.getList("roadReceipts", Tag.TAG_COMPOUND);
                check(recent.size() == 32 && recent.getCompound(0).getLong("id") == 17
                        && recent.getCompound(31).getLong("id") == 48 && road.size() == 4
                        && road.getCompound(3).getLong("id") == 16, "ordinary ledger rolled; road proof stayed on disk");
                command(p, "commission status");
                face(p, customer);
                command(p, "commission deliver 6");
                command(p, "commission note 6");
                expected = "点灯 B13、B14、B15 · 验收 B16";
            }
            case 20 -> {
                check(!heard("店铺的近期账页已翻过这一页") && heard("验收 B16") && heard("制作灯路纪念票"),
                        "current road remains eligible for a keepsake after the ordinary ledger rolls");
                log("PASS commission: 96 paper, B17-B48 rolled all recent receipts, B13-B16 still delivered");
                command(p, "base stop");
                var manual = start.east(5).north(2).below();
                stand(p, start.east(5));
                aim(p, manual);
                command(p, "base road");
                for (int i = 0; i <= 6; i += 3) {
                    var target = manual.north(i).above();
                    stand(p, target.east(2));
                    placeByHand(p, target);
                }
                next = tick + 20;
            }
            case 21 -> {
                checkLights(p, start.east(5).north(2).below(), Direction.NORTH);
                command(p, "base inspect");
                check(customer.getOffers().getFirst().getUses() == 1 && stock.countItem(Items.IRON_INGOT) == 2
                        && p.getInventory().countItem(Items.EMERALD) == 1 && ((Container)level.getBlockEntity(till)).isEmpty(),
                        "manual inspection and busy shop did not invent another sale");
                log("PASS commission: manual lights outside a commission still accepted");
                replaceEmptyTill(p, start, till);
                check(stock.countItem(Items.PAPER) == 96 && p.getInventory().countItem(Items.EMERALD) == 1
                        && customer.getOffers().getFirst().getUses() == 1, "replacing the till spent no stock or payment");
                return true;
            }
            default -> throw new AssertionError("invalid commission step");
        }
        return false;
    }

    private static JournalBusiness.Snapshot business(ServerPlayer p) {
        var level = p.serverLevel();
        var reply = JournalBusiness.read(level.getServer(), p.getUUID(), level.dimension());
        check(reply.result() == JournalBusiness.Result.READY && reply.view().enabled() && reply.view().shop() != null,
                "expected the owner's registered shop");
        return reply.view();
    }

    private static JournalAction.Target target(ServerPlayer p, BlockPos pos) {
        var pick = p.pick(p.blockInteractionRange(), 1, false);
        if (!(pick instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !pos.equals(hit.getBlockPos())) throw new AssertionError("expected block under cursor: " + pos);
        return new JournalAction.Target(pos, hit.getDirection(), p.getDirection(), null);
    }

    // Zero means this action must not warn that a commission will be lost.
    private static Review review(ServerPlayer p, String route, JournalAction.Target target, int order) {
        var level = p.serverLevel();
        var request = new JournalAction.Request(route, target, -1, null);
        var answer = JournalAction.begin(level.getServer(), p.getUUID(), level.dimension(), request);
        if (!(answer instanceof Review review)) throw new AssertionError(route + ": expected review, got " + answer);
        if (target != null) {
            var name = level.getBlockState(target.block()).getBlock().getName();
            var face = JournalAction.text("side." + target.face().getName());
            check(review.details().contains(JournalAction.text("block", name, target.block().toShortString(), face)),
                    route + ": review must identify the selected block and face");
        }
        int warnings = 0;
        for (var line : review.details()) {
            if (line.getContents() instanceof TranslatableContents t
                    && t.getKey().equals("craftai.journal.action.site_change")) {
                check(t.getArgs().length > 0 && Integer.valueOf(order).equals(t.getArgs()[0]),
                        route + ": wrong commission number in " + line);
                warnings++;
            }
        }
        check(warnings == (order == 0 ? 0 : 1), route + ": site warning for #" + order + ": " + review.details());
        return review;
    }

    private static Review tillReview(ServerPlayer p, JournalAction.Target target, boolean same, int order) {
        var review = review(p, "base till", target, order);
        check(review.details().contains(JournalAction.text("till_same")) == same
                && review.details().contains(JournalAction.text("base.till")) != same,
                "expected exactly the applicable till terms: " + review.details());
        return review;
    }

    private static JournalAction.Result confirm(ServerPlayer p, Review review) {
        var level = p.serverLevel();
        return JournalAction.confirm(level.getServer(), p.getUUID(), level.dimension(), review.ticket());
    }

    private static void expired(ServerPlayer p, Review review) {
        var result = confirm(p, review);
        check(!result.ok() && result.lines().contains(JournalAction.text("expired")),
                "old site review should be void: " + result.lines());
    }

    private static void reselectWorkingTill(ServerPlayer p, BlockPos till) {
        var before = business(p);
        var shop = before.shop();
        check(shop.open() && shop.focus().equals("road") && till.equals(shop.till())
                && shop.road().lamps() == 2 && !shop.road().inspected(), "working on the third lamp for #4");
        aim(p, till);
        var same = tillReview(p, target(p, till), true, 0);
        check(before.equals(business(p)), "till preview changed the shop");
        var result = confirm(p, same);
        check(result.ok() && result.lines().contains(JournalAction.text("till_same")) && before.equals(business(p)),
                "reselecting the marked till changed the open shop: " + result.lines());

        progress(p, 4, 2);
        log("commission journal: same marked till A, still open, #4 still at 2/3");
    }

    private static void progress(ServerPlayer p, int order, int lamps) {
        var level = p.serverLevel();
        var status = new JournalAction.Request("commission status", null, -1, null);
        var answer = JournalAction.begin(level.getServer(), p.getUUID(), level.dimension(), status);
        check(answer instanceof JournalAction.Result r && r.ok() && r.lines().stream().anyMatch(line ->
                line.getContents() instanceof TranslatableContents t && t.getKey().equals("craftai.command.commission.progress")
                        && t.getArgs().length >= 2 && t.getArgs()[0].equals(order) && t.getArgs()[1].equals(lamps)),
                "expected active commission #" + order + " at " + lamps + "/3: " + answer);
    }

    // Only after all handovers and the manual inspection. No shop interval elapses during this replacement.
    private static void replaceEmptyTill(ServerPlayer p, BlockPos start, BlockPos till) throws Exception {
        stand(p, start);
        aim(p, till);
        command(p, "base open 1");
        var before = business(p);
        var level = p.serverLevel();
        var original = level.getBlockEntity(till);
        var state = level.getBlockState(till);
        check(before.shop().open() && till.equals(before.shop().till()) && state.is(Blocks.BARREL)
                && original instanceof Container box && box.isEmpty(), "replace only the empty marked till");
        var face = target(p, till);
        var old = tillReview(p, face, true, 0);
        check(level.removeBlock(till, false) && level.setBlockAndUpdate(till, state), "replace barrel in place");
        var replacement = level.getBlockEntity(till);
        check(replacement != original && replacement instanceof Container box && box.isEmpty()
                && state.equals(level.getBlockState(till)) && face.equals(target(p, till)), "only the barrel identity changed");
        expired(p, old);
        refuse(p, "base open 1"); // Same coordinates do not grant access to the unmarked replacement.
        var fresh = tillReview(p, face, false, 0);
        check(before.equals(business(p)), "the replacement must not be registered by a stale ticket or preview");
        var changed = confirm(p, fresh);
        var after = business(p).shop();
        check(changed.ok() && !after.open() && till.equals(after.till()) && before.shop().road().equals(after.road()),
                "a fresh barrel at A requires a real till change and a pause: " + changed.lines());
        command(p, "base open 1"); // Reopening requires the new barrel to carry the actual worksite stamp.
        command(p, "base stop");
        log("commission journal: same position, new barrel; old ticket expired, new approval paused, reopened and stopped");
    }

    private static void face(ServerPlayer p, Villager v) {
        p.lookAt(EntityAnchorArgument.Anchor.EYES, v.getEyePosition());
    }

    private static void stand(ServerPlayer p, BlockPos pos) {
        p.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    private static void placeByHand(ServerPlayer p, BlockPos target) {
        p.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(target));
        var picked = p.pick(5, 1, false);
        check(picked instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getDirection() == Direction.UP && hit.getBlockPos().equals(target.below()), "visible lamp support");
        var held = p.getMainHandItem();
        var torch = new ItemStack(Items.TORCH);
        try {
            p.setItemInHand(InteractionHand.MAIN_HAND, torch);
            var action = p.gameMode.useItemOn(p, p.serverLevel(), torch, InteractionHand.MAIN_HAND, (BlockHitResult) picked);
            check(action.consumesAction() && p.serverLevel().getBlockState(target).is(Blocks.TORCH), "hand-placed torch");
        } finally {
            p.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static void supply(Container box, int amount) {
        check(box.getItem(1).isEmpty(), "previous torches must actually have been spent");
        box.setItem(1, new ItemStack(Items.TORCH, amount));
        box.setChanged();
    }

    private static void checkLights(ServerPlayer p, BlockPos first, Direction along) {
        for (int i = 0; i <= 6; i++) {
            var feet = first.relative(along, i).above();
            var state = p.serverLevel().getBlockState(feet);
            check((i % 3 == 0 ? state.is(Blocks.TORCH) : state.isAir())
                    && p.serverLevel().getBrightness(LightLayer.BLOCK, feet) >= 8, "path at " + i);
        }
    }

    private static void click(ServerPlayer p, String sub) throws Exception {
        String rendered = suggestion("/craftai " + sub);
        check(rendered.equals("craftai " + sub), "missing rendered commission action: " + sub);
        command(p, rendered.substring("craftai ".length()));
    }

    private static void refuse(ServerPlayer p, String sub) throws Exception {
        check(attempt(p, sub) == 0, "unexpected success: " + sub);
    }
}
