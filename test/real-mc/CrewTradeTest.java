package longlong.worksite;

import java.util.Optional;
import java.util.UUID;
import longlong.worksite.CrewRound.End;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;

/** Native 1.21.1 costs, component-aware inventory baselines and the optional-free command tree. */
public final class CrewTradeTest {
    private static final UUID BUYER = new UUID(1, 2);

    private static CrewRound.Offer quote(MerchantOffer offer) {
        return CrewOrder.quote(BUYER, "minecraft:toolsmith", 3, offer);
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var root = Crew.command().build();
        assert root.getChild("invite").getChild("row") != null;
        assert root.getChild("maid") != null && root.getChild("tales").getChild("order") != null;
        var iron = new ItemCost(Items.IRON_INGOT, 5);
        var gem = new ItemStack(Items.EMERALD);
        var twoInputs = new MerchantOffer(iron, Optional.of(new ItemCost(Items.COAL)), gem, 1, 1, .05f);
        assert quote(twoInputs) == null;
        assert quote(new MerchantOffer(iron, new ItemStack(Items.EMERALD, 2), 1, 1, .05f)) == null;
        assert quote(new MerchantOffer(new ItemCost(Items.EMERALD), gem, 1, 1, .05f)) == null;
        var keepsake = gem.copy();
        keepsake.set(DataComponents.CUSTOM_NAME, Component.literal("do not count"));
        assert quote(new MerchantOffer(iron, keepsake, 1, 1, .05f)) == null;

        var offer = new MerchantOffer(iron, gem, 1, 1, .05f);
        var terms = quote(offer);
        assert terms.price() == 5 && terms.remaining() == 1 && terms.item().equals("minecraft:iron_ingot");
        var bag = new SimpleContainer(new ItemStack(Items.IRON_INGOT, 6), new ItemStack(Items.EMERALD, 7), keepsake);
        var book = new CrewBook();
        var order = book.begin(terms, 0);
        assert order.reserve(BaseStock.count(bag, Items.IRON_INGOT), BaseStock.count(bag, Items.EMERALD), 2, null);
        assert order.purse == 7;
        offer.setSpecialPriceDiff(-1);
        assert offer.take(bag.getItem(0), ItemStack.EMPTY);
        offer.increaseUses();
        assert quote(offer) == null : "sold out for new invitations";
        assert order.sale(6, 7, offer.getCostA().getCount(), offer.getUses()) && order.paid == 4;
        assert !order.collected(BaseStock.count(bag, Items.IRON_INGOT), BaseStock.count(bag, Items.EMERALD));
        assert bag.addItem(offer.getResult().copy()).isEmpty();
        assert order.collected(BaseStock.count(bag, Items.IRON_INGOT), BaseStock.count(bag, Items.EMERALD));
        assert order.delivered(2, 3, 7);
        var first = book.close(order, End.COMPLETE);
        assert Crew.recap(first).contains("主人已存入单箱");

        var maid = new UUID(3, 4);
        var handoff = book.begin(terms, 700);
        assert handoff.reserve(8, 3, 12, maid) && handoff.sale(8, 3, 4, 1) && handoff.collected(4, 4);
        assert handoff.tossed(3, 1) && handoff.delivered(12, 13, 3);
        var second = book.close(handoff, End.COMPLETE);
        assert Crew.recap(second).contains("指定女仆已拾取") && !Crew.recap(second).contains(maid.toString());
        var abandoned = book.begin(terms, 900);
        assert abandoned.reserve(5, 0, 0, maid);
        var stopped = book.close(abandoned, End.CANCELLED);
        assert !stopped.collected() && stopped.paid() == -1 && Crew.recap(stopped).contains("已取消");
        var nbt = book.save(new CompoundTag(), null);
        var restored = CrewBook.load(nbt, null);
        assert restored.find(1).equals(first) && restored.find(0).equals(stopped);
        assert restored.together(BUYER).equals(second) && restored.together(maid).equals(second);
        assert restored.nickname(BUYER) == 1 && restored.nickname(maid) == 2;
        var other = new UUID(1, 3);
        assert restored.together(other) == null : "same profession isn't the same customer";
        assert restored.nickname(other) != restored.nickname(BUYER);
        nbt.getList("stories", Tag.TAG_COMPOUND).getCompound(1).remove("vault");
        assert CrewBook.load(nbt, null).find(2) == null : "missing balance is not zero";
        for (int i = 4; i <= 10; i++) {
            var late = restored.begin(terms, 1500);
            assert late.id == i && late.step == CrewRound.Step.INVITED && late.maid == null;
            restored.close(late, End.TIMEOUT);
        }
        assert restored.find(2) == null && restored.find(3) != null && restored.together(maid) == null;
        assert Crew.recap(restored.find(0)).contains("已超时");
        var crowd = new CrewBook();
        for (int i = 1; i <= 16; i++) {
            var buyer = new UUID(i, 1);
            var partner = new UUID(i, 2);
            var row = new CrewRound.Offer(buyer, terms.job(), terms.item(), 1, 5, 0, 1);
            var incoming = crowd.begin(row, 0);
            assert incoming.reserve(5, 1, 0, partner);
            int buyerName = crowd.nickname(buyer);
            int partnerName = crowd.nickname(partner);
            assert buyerName != partnerName && buyerName <= 18 && partnerName <= 18;
            crowd.close(incoming, End.CANCELLED);
            crowd = CrewBook.load(crowd.save(new CompoundTag(), null), null);
            assert crowd.nickname(buyer) == buyerName && crowd.nickname(partner) == partnerName;
            var names = new java.util.HashSet<Integer>();
            for (int j = Math.max(1, i - 7); j <= i; j++) {
                assert names.add(crowd.nickname(new UUID(j, 1)));
                assert names.add(crowd.nickname(new UUID(j, 2)));
            }
        }
        System.out.println("PASS native crew quote, tagged stock, debit, discounted sale, cancellation, NBT and eight-story memory");
    }
}
