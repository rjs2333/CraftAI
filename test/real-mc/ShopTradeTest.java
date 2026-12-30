package longlong.worksite;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;

/** Vanilla prices and item debits; no game world or real player is created. */
public final class ShopTradeTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var buyer = new UUID(0, 4);
        String iron = "minecraft:iron_ingot";
        var book = new ShopBook();
        book.open(null, iron, 3);
        var emerald = new ItemStack(Items.EMERALD);
        var offer = new MerchantOffer(new ItemCost(Items.IRON_INGOT, 5), emerald, 2, 1, 0.05F);
        offer.setSpecialPriceDiff(-1);
        var secondInput = new MerchantOffer(new ItemCost(Items.IRON_INGOT, 4),
                Optional.of(new ItemCost(Items.COAL)), emerald, 2, 1, 0.05F);
        var session = new ShopTrades.Session(buyer, List.of(offer, secondInput));
        assert session.quote(secondInput, iron) == null;
        assert session.quote(offer, "minecraft:wheat") == null;
        var quote = session.quote(offer, iron);
        assert quote.equals(new ShopTrades.Quote(buyer, 4, 1, 2));
        assert session.record(book, offer, "minecraft:toolsmith", 1) == null && book.opening() == null;
        assert !offer.take(new ItemStack(Items.IRON_INGOT, 3), ItemStack.EMPTY);
        assert book.totals(buyer).sales() == 0;
        String scope = new UUID(0, 1) + "|" + new UUID(0, 2) + "|" + new UUID(0, 3) + "|minecraft:overworld";
        System.out.println(new ShopSnapshot(iron, 3, 6, quote, book.totals(buyer)).wire(scope));
        var payment = new ItemStack(Items.IRON_INGOT, 8);
        for (int i = 1; i <= 2; i++) {
            assert offer.take(payment, ItemStack.EMPTY);
            offer.increaseUses(); // AbstractVillager.notifyTrade, before the NeoForge callback
            assert session.record(book, offer, "minecraft:toolsmith", i).remaining() == 2 - i;
            assert session.record(book, offer, "minecraft:toolsmith", i) == null;
            assert book.totals(buyer).sales() == i;
        }
        assert payment.isEmpty() && offer.isOutOfStock();
        var restored = ShopBook.load(book.save(new CompoundTag(), null), null);
        assert restored.totals(buyer).equals(new ShopBook.Totals(2, 2, 4, 1, true));
        assert restored.opening().equals(new ShopBook.Opening(1, "minecraft:toolsmith", iron, 4, 1));
        assert new ShopTrades.Session(buyer, List.of(offer)).record(restored, offer, "minecraft:toolsmith", 2) == null;
        System.out.println(new ShopSnapshot(iron, 3, 2, null, restored.totals(null)).wire(scope));
        offer.resetUses();
        offer.resetSpecialPriceDiff();
        var newVisit = new ShopTrades.Session(buyer, List.of(offer));
        var today = newVisit.quote(offer, iron);
        assert today.cost() == 5;
        assert newVisit.record(restored, offer.copy(), "minecraft:toolsmith", 3) == null;
        System.out.println(new ShopSnapshot(iron, 3, 13, today, restored.totals(buyer)).wire(scope));
        System.out.println("PASS native price, debit to zero, two sales, duplicate callback, NBT and price change");
    }
}
