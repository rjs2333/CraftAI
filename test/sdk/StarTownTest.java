package longlong.worksite;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;

/** Exercise actual chapter matching and the two 0.5 ledgers, without a server. */
public final class StarTownTest {
    public static void main(String[] args) {
        var shop = new StarDeck.Builder("shop");
        var wish = new StarDeck.Builder("wish");
        StarTown.shop(shop);
        StarTown.wish(wish);
        var trails = new HashSet<List<StarDeck.Goal>>();
        var early = Set.of("inventory", "overworld", "survival");
        for (var deck : List.of(shop, wish)) {
            assert deck.cards.size() == 16;
            var available = deck.cards.values().stream().filter(c -> c.visible(early::contains)).toList();
            assert available.size() >= 4 && available.stream().anyMatch(StarDeck.Card::quiet)
                    && available.stream().anyMatch(c -> !c.quiet());
            for (var card : deck.cards.values()) assert trails.add(card.goals()) : card.id();
        }

        var first = shop.cards.get("shop.emerald");
        assert !first.visible(early::contains);
        assert first.visible(Set.of("inventory", "villager")::contains);
        assert first.visible(Set.of("inventory", "base")::contains);
        assert !first.visible(Set.of("inventory", "villager", "sale")::contains);
        var sale = first.goals().getFirst();
        assert sale.matches("shop", "opening");
        assert !sale.matches("shop", "managed") && !sale.matches("shop", "new_goods");
        assert !sale.matches("shop_visit", "") && !sale.matches("shop_stock", "");
        assert !sale.matches("shop_order", "hand") && !sale.matches("shop_order", "note");
        assert !shop.cards.get("shop.post").goals().getFirst().matches("shop_order", "hand");
        assert !shop.cards.get("shop.hand").goals().getFirst().matches("shop_order", "note");
        assert StarTown.stockTarget("minecraft:bread", -1, 0) == null;
        assert StarTown.stockTarget("minecraft:bread", 2, 2) == null;
        assert StarTown.stockTarget("minecraft:bread", 2, 0).isEmpty();
        assert StarTown.stockTarget("minecraft:bread", 2, 1).equals("pantry");
        assert StarTown.stockTarget("minecraft:rotten_flesh", 1, 0).equals("salvage");

        var ledger = new ShopBook();
        var a = new UUID(0, 1);
        var b = new UUID(0, 2);
        ledger.open(null, "minecraft:paper", 0);
        assert !ledger.hasSale();
        var market = shop.cards.get("shop.market").goals();
        assert market.get(0).matches("shop", StarTown.saleTarget(ledger.totals(a), false));
        ledger.recordSale(a, 24, 1, "minecraft:cartographer", 1);
        assert !market.get(1).matches("shop", StarTown.saleTarget(ledger.totals(a), false));
        assert market.get(1).matches("shop", StarTown.saleTarget(ledger.totals(b), false));
        ledger.recordSale(b, 24, 1, "minecraft:cartographer", 2);
        assert market.get(2).matches("shop", StarTown.saleTarget(ledger.totals(b), false));
        var visit = shop.cards.get("shop.appointment").goals();
        assert visit.get(0).matches("shop_visit", "") && !visit.get(1).matches("shop_visit", "");
        assert !visit.get(1).matches("shop", StarTown.saleTarget(ledger.totals(b), false));
        assert visit.get(1).matches("shop", StarTown.saleTarget(ledger.totals(b), true));
        ledger.open(null, "minecraft:stick", 0);
        assert ledger.hasSale();
        assert market.get(0).matches("shop", StarTown.saleTarget(ledger.totals(a), false));

        var book = new WishBook();
        var site = new WishBook.Site("minecraft:overworld", BlockPos.ZERO);
        for (var idea : WishBook.Idea.values()) {
            var card = wish.cards.get("wish." + idea.key());
            assert card.needs().contains("wish/" + idea.key());
            assert !card.visible(Set.of("iron", "inventory", "memory", "sale")::contains);
            assert card.goals().size() == 1;
            assert book.choose(idea, true, true);
            assert book.change("accept", site, 0) && book.change("done", site, 1);
            assert card.goals().getFirst().matches("wish", book.current().key());
            assert !book.change("done", site, 2);
        }
        assert book.suggest(true, true) == null;
        System.out.println("PASS StarTown: 32 distinct trails, early moods, sale and stock proofs, five wish IDs");
    }
}
