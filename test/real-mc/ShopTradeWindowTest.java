package longlong.worksite;

import java.util.Arrays;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/** Fits the native merchant menu with an ownerless inventory; no world, server or client is started. */
public final class ShopTradeWindowTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var inventory = new Inventory(null);
        var menu = new MerchantMenu(7, inventory);
        var offers = new MerchantOffers();
        var offer = new MerchantOffer(new ItemCost(Items.IRON_INGOT, 4), new ItemStack(Items.EMERALD), 8, 1, .05f);
        offers.add(offer);
        menu.setOffers(offers);
        var item = "minecraft:iron_ingot";
        var buyer = new UUID(1, 2);
        var book = new ShopBook();
        book.open(null, item, 3);
        var session = new ShopTrades.Session(buyer, offers);
        var quote = session.current(menu, item);
        var first = new ShopSnapshot(item, 3, 6, quote, book.totals(buyer));
        var ask = ShopTradeWindow.lines(first, menu);
        check(ask.goods(), "trade_goods", 0, 0, 6, 3);
        check(ask.action(), "trade_missing", 1);
        check(ask.remaining(), "trade_remaining", 8);

        var ready = new ShopSnapshot(item, 2, 2, quote, book.totals(buyer));
        var unknown = new ShopSnapshot(item, 2, -1, quote, book.totals(buyer));
        check(ShopTradeWindow.lines(unknown, menu).action(), "trade_unknown");
        var renamed = new ItemStack(Items.IRON_INGOT, 32);
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("engraved"));
        inventory.setItem(12, renamed);
        inventory.setItem(0, new ItemStack(Items.IRON_INGOT, 3));
        inventory.setItem(9, new ItemStack(Items.IRON_INGOT, 1));
        var bag = ShopTradeWindow.lines(ready, menu);
        check(bag.goods(), "trade_goods", 0, 4, 2, 2);
        check(bag.action(), "trade_load");
        assert bag.enough() && ShopTradeWindow.lines(unknown, menu).enough();
        inventory.setItem(12, ItemStack.EMPTY);
        menu.setSelectionHint(0);
        menu.tryMoveItems(0);
        assert menu.getSlot(2).getItem().is(Items.EMERALD);
        var loaded = ShopTradeWindow.lines(ready, menu);
        check(loaded.goods(), "trade_goods", 4, 0, 2, 2);
        check(loaded.action(), "trade_take");
        check(ShopTradeWindow.lines(unknown, menu).action(), "trade_take");
        assert loaded.enough() && offer.getUses() == 0;
        assert ready.shortfall() == 4 && ready.availableTrades() == 0; // Lua remains box-only.

        menu.getSlot(0).setByPlayer(new ItemStack(Items.IRON_INGOT, 2));
        menu.getSlot(1).setByPlayer(new ItemStack(Items.IRON_INGOT, 2));
        assert menu.getSlot(2).getItem().isEmpty();
        check(ShopTradeWindow.lines(ready, menu).action(), "trade_check");
        menu.getSlot(1).setByPlayer(ItemStack.EMPTY);
        check(ShopTradeWindow.lines(first, menu).action(), "trade_collect", 2);
        menu.setCarried(new ItemStack(Items.IRON_INGOT, 2));
        var cursor = ShopTradeWindow.lines(ready, menu);
        check(cursor.action(), "trade_load");
        check(cursor.goods().getSiblings().getFirst(), "trade_cursor", 2);
        offer.setToOutOfStock();
        var soldOut = new ShopSnapshot(item, 2, 2, session.current(menu, item), book.totals(buyer));
        check(ShopTradeWindow.lines(soldOut, menu).action(), "trade_sold_out");
        var none = new ShopSnapshot(item, 2, 2, null, book.totals(buyer));
        check(ShopTradeWindow.lines(none, menu).action(), "trade_other");
        assert book.totals(null).sales() == 0;
        System.out.println("PASS native trade window: reserve, bag, slots, result, cursor, missing box and sold-out");
    }

    private static void check(Component component, String suffix, Object... args) {
        var text = (TranslatableContents)component.getContents();
        assert text.getKey().equals("craftai.command.visit." + suffix) : text;
        assert Arrays.equals(text.getArgs(), args) : text;
    }
}
