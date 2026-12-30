package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

public final class ShopBookTest {
    private static final String IRON = "minecraft:iron_ingot";
    private static final UUID BUYER = new UUID(0, 4);
    private static final String FRAME = new UUID(0, 1) + "|" + new UUID(0, 2) + "|" + new UUID(0, 3)
            + "|minecraft:overworld";
    private static final ShopTrades.Quote OFFER = new ShopTrades.Quote(BUYER, 4, 1, 2);

    public static void main(String[] args) {
        var book = new ShopBook();
        book.open(null, IRON, 3);
        var first = new ShopSnapshot(IRON, 3, 6, OFFER, book.totals(BUYER));
        assert first.shortfall() == 1 && first.availableTrades() == 0;
        assert first.wire(FRAME).equals("CWSH1|" + FRAME + "|" + IRON + "|3|6|4|1|2|0|0|0|0|0");
        assert !book.totals(BUYER).returning();
        var reduced = new ShopSnapshot(IRON, 2, 6, OFFER, book.totals(BUYER));
        assert reduced.shortfall() == 0 && reduced.availableTrades() == 1;
        assert new ShopSnapshot(IRON, 0, 64, OFFER, book.totals(BUYER)).availableTrades() == 2;
        var missing = new ShopSnapshot(IRON, 3, -1, OFFER, book.totals(BUYER));
        assert missing.shortfall() == -1 && missing.availableTrades() == -1;
        var soldOut = new ShopSnapshot(IRON, 0, 64, new ShopTrades.Quote(BUYER, 4, 1, 0), book.totals(BUYER));
        assert soldOut.availableTrades() == 0 && soldOut.shortfall() == -1;
        assert book.totals(BUYER).sales() == 0;

        book.recordSale(BUYER, 4, 1, "minecraft:toolsmith", 7);
        book.close();
        var saved = book.save(new CompoundTag(), null);
        var restored = ShopBook.load(saved, null);
        restored.rememberCounter(IRON, 1);
        restored.rememberCounter("minecraft:paper", 2);
        assert restored.itemId().equals(IRON) && restored.reserve() == 3;
        var opening = new ShopBook.Opening(7, "minecraft:toolsmith", IRON, 4, 1);
        assert restored.opening().equals(opening);
        assert restored.totals(BUYER).equals(new ShopBook.Totals(1, 1, 4, 1, true));
        assert !restored.totals(new UUID(0, 5)).returning();
        var noMenu = new ShopSnapshot(IRON, 3, 2, null, restored.totals(null));
        assert noMenu.availableTrades() == -1 && noMenu.shortfall() == -1;
        assert noMenu.wire(FRAME).endsWith("|3|2|0|0|0|0|1|1|4|1");
        var reprice = new ShopSnapshot(IRON, 3, 6, new ShopTrades.Quote(BUYER, 5, 2, 1), restored.totals(BUYER));
        assert reprice.shortfall() == 2;
        assert reprice.wire(FRAME).endsWith("|3|6|5|2|1|1|1|1|4|1");
        restored.open(null, "minecraft:wheat", 0);
        assert restored.totals(BUYER).sales() == 0 && !restored.totals(BUYER).returning();
        restored.recordSale(BUYER, 20, 1, "minecraft:farmer", 8);
        assert ShopBook.load(restored.save(new CompoundTag(), null), null).opening().equals(opening);
        var previous = saved.copy();
        previous.remove("opening");
        var olderBook = ShopBook.load(previous, null);
        olderBook.recordSale(BUYER, 5, 1, "minecraft:armorer", 9);
        assert olderBook.opening() == null && olderBook.totals(BUYER).sales() == 2;
        var edited = saved.copy();
        edited.getCompound("opening").putString("profession", "invalid|text");
        assert ShopBook.load(edited, null).opening() == null;
        restored.open(null, IRON, 1);
        assert restored.totals(BUYER).sales() == 1;
        assert new ShopBook().totals(BUYER).sales() == 0;
        assert ShopBook.load(saved, null).totals(BUYER).sales() == 1;
        checkScopedRead();
        System.out.println("PASS stall stock, reserve, sold-out, repricing, per-product buyers, save/reload and scoped Lua read");
    }

    private static void checkScopedRead() {
        new Observer();
        String method = "workshop.desktop.shop";
        var run = ScriptEngine.IN_USE.start("shop_read",
                "local r=" + method + "('" + new UUID(0, 1) + "','" + new UUID(0, 2)
                        + "','minecraft:overworld')\nassert(r=='')\nreturn 'denied'",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var call = (ScriptRun.Call) run.start();
            var invocation = Dispatcher.invocation(call);
            assert method.equals(call.function()) && Dispatcher.runsOnServer(invocation);
            var replies = new ArrayList<String>();
            Dispatcher.serve(invocation.function(), invocation.args(), null, "no-player-body", replies::add);
            assert replies.size() == 1;
            var reply = ApiReply.parse(replies.getFirst());
            assert reply.ok();
            var result = run.resume(ScriptRun.Result.ok(reply.value()));
            assert result instanceof ScriptRun.Done done && done.ok() : result;
        } finally {
            run.close();
        }
    }
}
