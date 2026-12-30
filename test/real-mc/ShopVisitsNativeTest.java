package longlong.worksite;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;

/** Native Path and MerchantOffer contracts, without starting a server. */
public final class ShopVisitsNativeTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var stop = new BlockPos(2, 64, 0);
        var start = node(0, 64, PathType.WALKABLE);
        var door = node(1, 64, PathType.WALKABLE_DOOR);
        var end = node(2, 64, PathType.WALKABLE);
        var route = new Path(List.of(start, door, end), stop, true);
        assert ShopVisitsPath.reaches(route, stop);
        assert !ShopVisitsPath.reaches(null, stop);
        assert !ShopVisitsPath.reaches(new Path(List.of(start, door), stop, false), stop);
        assert !ShopVisitsPath.reaches(new Path(List.of(start, door), stop, true), stop);
        assert !ShopVisitsPath.reaches(route, stop.above());
        for (var danger : List.of(PathType.LAVA, PathType.DANGER_FIRE, PathType.DAMAGE_OTHER,
                PathType.WATER, PathType.POWDER_SNOW, PathType.DOOR_IRON_CLOSED)) {
            assert !ShopVisitsPath.reaches(new Path(List.of(start, node(1, 64, danger), end), stop, true), stop);
        }
        assert !ShopVisitsPath.reaches(new Path(List.of(node(0, 67, PathType.WALKABLE), door, end), stop, true), stop);
        route.setNextNodeIndex(route.getNodeCount());
        assert route.isDone() && !ShopVisitsPath.reaches(route, stop);

        var buyer = new UUID(1, 2);
        var item = "minecraft:iron_ingot";
        var name = ShopCommands.itemName(item);
        assert name.getContents() instanceof TranslatableContents label && label.getKey().equals("item.minecraft.iron_ingot");
        var receipt = WorkshopCommands.message("shop.sold", 4, name, 1);
        assert receipt.getContents() instanceof TranslatableContents text && text.getArgs()[1] == name;
        assert ShopCommands.itemName("removed:old_product").getString().equals("removed:old_product");
        var cost = new ItemCost(Items.IRON_INGOT, 4);
        var payout = new ItemStack(Items.EMERALD);
        var offer = new MerchantOffer(cost, payout, 1, 1, 0.05F);
        var soldOut = offer.copy();
        soldOut.setToOutOfStock();
        var doubleInput = new MerchantOffer(cost, Optional.of(new ItemCost(Items.COAL)), payout, 1, 1, 0.05F);
        assert ShopTrades.demand(buyer, List.of(offer), "minecraft:wheat") == null;
        assert ShopTrades.demand(buyer, List.of(doubleInput), item) == null;
        assert ShopTrades.demand(buyer, List.of(soldOut), item).remaining() == 0;
        var offers = List.of(soldOut, doubleInput, offer);
        assert ShopTrades.demand(buyer, offers, item).equals(new ShopTrades.Quote(buyer, 4, 1, 1));
        assert offer.getUses() == 0 && soldOut.isOutOfStock();
        var book = new ShopBook();
        book.open(null, item, 2);
        book.recordSale(buyer, 4, 1, "minecraft:toolsmith", 1);
        var ticket = new ShopVisits.Ticket(buyer, 0);
        assert ticket.arrive(book, 20);
        var session = new ShopTrades.Session(buyer, offers);
        var payment = new ItemStack(Items.IRON_INGOT, 4);
        assert offer.take(payment, ItemStack.EMPTY) && payment.isEmpty();
        offer.increaseUses();
        assert session.record(book, offer, "minecraft:toolsmith", 2).remaining() == 0;
        assert session.record(book, offer, "minecraft:toolsmith", 2) == null
                && ShopTrades.demand(buyer, offers, item).remaining() == 0;
        assert book.visits() == 1 && book.totals(buyer).sales() == 2 && book.totals(buyer).earned() == 2;
        System.out.println("PASS native path checks, translatable item and missing ID, current demand, single sale after arrival");
    }

    private static Node node(int x, int y, PathType type) {
        var node = new Node(x, y, 0);
        node.type = type;
        return node;
    }
}
