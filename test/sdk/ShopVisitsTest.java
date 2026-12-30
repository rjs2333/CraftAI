package longlong.worksite;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

public final class ShopVisitsTest {
    public static void main(String[] args) {
        var buyer = new UUID(1, 2);
        String iron = "minecraft:iron_ingot";
        var book = new ShopBook();
        book.open(null, iron, 2);
        var first = new ShopVisits.Ticket(buyer, 0);
        assert !first.arrive(book, 1) && book.visits() == 0;

        // A first sale made away from the counter is still a sale, not a visit.
        book.recordSale(buyer, 4, 1, "minecraft:toolsmith", 1);
        var saved = book.save(new CompoundTag(), null);
        book = ShopBook.load(saved, null);
        assert book.visits() == 0 && book.totals(buyer).returning();
        assert !new ShopVisits.Ticket(new UUID(1, 3), 0).arrive(book, 1);
        var late = new ShopVisits.Ticket(buyer, 5);
        assert late.seconds(5) == 30 && late.seconds(late.deadline) == 0;
        assert !late.arrive(book, late.deadline);
        assert book.visits() == 0;

        var visit = new ShopVisits.Ticket(buyer, 100);
        assert visit.arrive(book, 160) && visit.seconds(160) == 15;
        assert !visit.arrive(book, 161) && visit.seconds(180) == 14;
        assert book.visits() == 1 && book.totals(buyer).equals(new ShopBook.Totals(1, 1, 4, 1, true));
        var snapshot = new ShopSnapshot(iron, 2, 6, null, book.totals(null));
        assert snapshot.wire("scope").equals("CWSH1|scope|minecraft:iron_ingot|2|6|0|0|0|0|1|1|4|1");
        book.close();
        book = ShopBook.load(book.save(new CompoundTag(), null), null);
        assert book.visits() == 1 && book.counter() == null;
        book.open(null, "minecraft:wheat", 0);
        assert book.visits() == 0 && !new ShopVisits.Ticket(buyer, 0).arrive(book, 1);
        book.open(null, iron, 0);
        assert new ShopVisits.Ticket(buyer, 1000).arrive(book, 1040);
        assert book.visits() == 2 && book.totals(buyer).sales() == 1;
        assert new ShopBook().visits() == 0 && ShopBook.load(saved, null).visits() == 0;
        System.out.println("PASS verified buyer, arrival once, expiry, reload, product isolation and unchanged CWSH1");
    }
}
