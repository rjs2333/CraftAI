package ourscraft.trial;

import java.util.concurrent.CompletableFuture;
import longlong.worksite.PantryView;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static ourscraft.trial.PackCoachStage.execute;
import static ourscraft.trial.Trial.*;

/** Reopen a real FTB task's links after changing the bag; verify the worksheet and live ME quotes. */
final class CoachSupplyStage implements Stage {
    private static final String ROUTE = "ftbquests:ca11";
    private final CheckupStage machine = new CheckupStage();
    private final PackCoachStage book = new PackCoachStage();
    private int step, next, slot;
    private String plan, quote;
    private long expired, heatNotes;
    private CompletableFuture<Void> sheet;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(tick < 1850, "coachmix timeout at step " + step);
        // Screenshots read the last rendered frame. Dismiss the ingredient unlock toasts before that frame.
        if ((step == 2 || step == 4 || step == 10) && tick == next - 5) {
            var mc = Minecraft.getInstance();
            mc.execute(() -> mc.getToasts().clear());
        }
        if (tick < next || sheet != null && !sheet.isDone()) return false;
        if (sheet != null) sheet.join();
        var bag = player.getInventory();
        var provider = origin.offset(6, 0, 5);
        int delay = 10;
        switch (step) {
            case 0 -> {
                // This also verifies the other network, missing CPU and the baseline estimate for all four.
                if (!machine.tick(player, origin, customer, tick)) return false;
                check(occurrences("AE2 试算结果｜") == 2 && heard("预计取用：minecraft:cobblestone ×4 件"),
                        "real network ready");
                book.startTeam(player);
                slot = bag.getFreeSlot();
                check(slot >= 0 && bag.countItem(Items.STONE) == 0, "fresh space for two loose stones");
                bag.setItem(slot, new ItemStack(Items.STONE, 2));
                player.containerMenu.broadcastChanges();
                freshChat();
                command(player, "coach");
            }
            case 1 -> {
                var route = suggestion("/craftai coach " + ROUTE);
                if (route.isEmpty()) return false;
                check(heard("为村路准备四块石头") && heard("队伍进度 1/4"), "right quest and live team");
                freshChat();
                check(execute(player, route) == 1, "open current quest detail");
            }
            case 2 -> {
                plan = suggestion("/craftai coach pantry " + ROUTE + " ");
                quote = suggestion("/craftai coach me " + ROUTE + " ");
                if (plan.isEmpty() || quote.isEmpty()) return false;
                check(heard("主背包匹配 2 个，还缺 1 个") && !heard("SECRET_") && !heard("0/19"),
                        "visible gap and no secret tasks");
                check(plan.substring(plan.lastIndexOf(' ')).equals(quote.substring(quote.lastIndexOf(' '))),
                        "one card for both links");
                photo("coachmix-gap");
                delay = 24;
            }
            case 3 -> {
                freshChat();
                heatNotes = occurrences(PantryView.text("cook", 200).getString());
                check(execute(player, plan) == 1, "follow the bag link from the actual detail card");
                delay = 16;
            }
            case 4 -> {
                if (!cookingSheet(1, 0)) return false;
                sheet = PackCoachStage.inspectSheet("worksheet", "coachmix-plan");
                delay = 24;
            }
            case 5 -> sheet = PackCoachStage.inspectSheet("worksheet", null);
            case 6 -> {
                unchanged(player, 2);
                freshChat();
                aim(player, provider);
                check(execute(player, quote) == 1, "quote one, not all four");
            }
            case 7 -> {
                if (!heard("预计取用：minecraft:cobblestone ×1 件")) return false;
                check(occurrences("AE2 试算结果｜") == 3, "one new quote");
                unchanged(player, 2);
                photo("coachmix-quote");
                delay = 24;
            }
            case 8 -> {
                bag.getItem(slot).shrink(1);
                player.containerMenu.broadcastChanges();
                aim(player, provider);
                check(execute(player, quote) == 1, "same card after bag changes");
            }
            case 9 -> {
                if (!heard("预计取用：minecraft:cobblestone ×2 件")) return false;
                unchanged(player, 1);
                check(occurrences("AE2 试算结果｜") == 4, "new quote used the new gap");
                int cobble = bag.getFreeSlot();
                check(cobble >= 0 && bag.countItem(Items.COBBLESTONE) == 0, "fresh slot for one ingredient");
                bag.setItem(cobble, new ItemStack(Items.COBBLESTONE));
                player.containerMenu.broadcastChanges();
                freshChat();
                heatNotes = occurrences(PantryView.text("cook", 200).getString());
                check(execute(player, plan) == 1, "same worksheet link after both product and input changed");
                delay = 16;
            }
            case 10 -> {
                if (!cookingSheet(2, 1)) return false;
                sheet = PackCoachStage.inspectSheet("worksheet", "coachmix-two");
                delay = 24;
            }
            case 11 -> sheet = PackCoachStage.inspectSheet("worksheet", null);
            case 12 -> {
                unchanged(player, 1);
                check(bag.countItem(Items.COBBLESTONE) == 1, "a reference does not consume the input");
                expired = occurrences("报价已过期");
                aim(player, provider);
                check(execute(player, quote) == 1, "request before change");
                // On the main thread before the result can be delivered, the last two stones arrive.
                bag.getItem(slot).grow(2);
                player.containerMenu.broadcastChanges();
            }
            case 13 -> {
                if (occurrences("报价已过期") == expired) return false;
                check(heard("回到任务详情"), "a changed shortfall points to the task, not the network");
                unchanged(player, 3);
                check(execute(player, plan) == 0 && execute(player, quote) == 0, "covered gap, no new plan or quote");
                check(attempt(player, "coach ftbquests:ca21") == 0, "no fabricated completion");
                book.seed(4); // Only the fixture can complete the task.
                bag.getItem(slot).shrink(2);
                player.containerMenu.broadcastChanges();
            }
            case 14 -> {
                check(book.progress() == 4 && bag.countItem(Items.STONE) == 1, "fixture completion");
                check(execute(player, plan) == 0 && execute(player, quote) == 0, "completed task invalidates both links");
                delay = 28;
            }
            case 15 -> {
                machine.verifyIdleAndStock();
                check(occurrences("AE2 试算结果｜") == 4 && occurrences(PantryView.text("source.bag").getString()) == 2,
                        "no late estimate or new plan");
                check(bag.countItem(Items.EMERALD) == 1 && bag.countItem(Items.STONE) == 1
                        && bag.countItem(Items.COBBLESTONE) == 1 && book.progress() == 4,
                        "no submissions, rewards or item use");
                log("coachmix: team 1/4 + bag 2 -> one stone on worksheet and ME; bag 1 -> two on ME;"
                        + " reopening worksheet: 2 cobble needed, 1 ready, 1 short; 200 ticks/batch, heat unchecked;"
                        + " filled mid-quote -> expired; covered & completed -> refused; 4 cobblestone, idle CPU");
                return true;
            }
            default -> throw new AssertionError("invalid coachmix step");
        }
        step++;
        next = tick + delay;
        return false;
    }

    private boolean cookingSheet(int count, int available) {
        var goal = PantryView.text("product", PantryView.name(new ItemStack(Items.STONE)), count);
        if (!heard(PantryView.text("estimate", goal).getString())) return false;
        var input = PantryView.name(new ItemStack(Items.COBBLESTONE));
        var rows = PantryView.text("row.need", input, count).getString() + " · "
                + PantryView.text("row.available", input, available).getString() + " · "
                + PantryView.text("row.gap", input, count - available).getString();
        if (!heard(rows) || occurrences(PantryView.text("cook", 200).getString()) == heatNotes) return false;
        check(heard("minecraft:smelting") && !heard("材料够做"), "cooking is a reference, not a promise of fuel");
        return true;
    }

    private void unchanged(ServerPlayer player, int expected) throws Exception {
        machine.verifyIdleAndStock();
        check(book.progress() == 1 && player.getInventory().countItem(Items.STONE) == expected,
                "no task submission or inventory mutation");
    }
}
