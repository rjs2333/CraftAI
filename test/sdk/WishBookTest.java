package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import static longlong.worksite.WishBook.Idea.*;
import static longlong.worksite.WishBook.State.*;

public final class WishBookTest {
    public static void main(String[] args) {
        var book = new WishBook();
        var lake = new WishBook.Site("minecraft:overworld", new BlockPos(-8, 70, 23));
        var hill = new WishBook.Site("minecraft:overworld", new BlockPos(37, 91, -2));
        assert book.suggest(false, false) == WOOL;
        assert book.suggest(false, true) == COTTAGE;
        assert book.suggest(true, true) == FRAME;
        assert !book.choose(FRAME, false, true);
        assert book.current() == null && book.entry(FRAME) == null;
        assert !book.change("done", lake, 1);
        assert book.choose(FRAME, true, false);
        assert book.change("pass", lake, 1);
        assert book.suggest(true, true) == COTTAGE;
        assert book.entry(FRAME).state() == DECLINED;
        assert !book.choose(FRAME, false, true) && book.current() == null;
        assert book.choose(COTTAGE, false, true);
        assert !book.change("move", hill, 0);
        assert !book.change("done", hill, 1);
        assert book.change("accept", lake, 0);
        assert book.change("later", hill, 0);
        var next = WishBook.load(book.save(new CompoundTag(), null), null);
        assert next.current() == COTTAGE && next.entry(COTTAGE).state() == LATER;
        assert next.suggest(true, true) == WOOL;
        assert next.change("accept", hill, 0);
        assert next.entry(COTTAGE).place().equals(lake);
        assert !next.change("accept", hill, 0);
        assert next.change("move", hill, 0);
        assert next.entry(COTTAGE).place().equals(hill);
        assert !next.change("done", new WishBook.Site("minecraft:the_nether", hill.pos()), 4);
        assert next.change("done", hill, 4);
        assert !next.change("done", hill, 5);
        assert !next.change("pass", hill, 5);
        assert next.summary(false, false).contains("4") && !next.summary(false, false).contains("37");
        var restored = WishBook.load(next.save(new CompoundTag(), null), null);
        assert restored.entry(COTTAGE).equals(new WishBook.Entry(DONE, hill, 4));
        assert restored.choose(FRAME, true, true);
        assert restored.entry(FRAME).state() == PROPOSED;
        assert restored.change("accept", lake, 0);
        assert restored.choose(WOOL, true, true);
        assert restored.pending() == WOOL && restored.resumeCommand().equals("wish");
        assert restored.change("later", hill, 0);
        assert restored.pending() == FRAME && restored.resumeCommand().equals("wish choose frame");
        assert restored.current() == WOOL && restored.entry(WOOL).state() == LATER;
        assert restored.choose(BEE, true, true);
        assert restored.change("pass", hill, 0);
        var promised = WishBook.load(restored.save(new CompoundTag(), null), null);
        assert promised.current() == null && promised.pending() == FRAME;
        var reminder = promised.summary(true, true);
        assert reminder.contains("绿宝石") && reminder.contains("愿望清单") && reminder.contains("看约定")
                && !reminder.contains("蜜蜂") && !reminder.contains("/craftai") && !reminder.contains("/ourscraft");
        assert promised.current() == null && promised.resumeCommand().equals("wish choose frame");
        assert promised.entry(FRAME).place().equals(lake);
        assert promised.choose(FRAME, true, true);
        assert promised.change("done", lake, 6);
        assert promised.pending() == null && promised.resumeCommand().equals("wish");
        assert promised.suggest(true, true) == RAIL;
        assert book.entry(FRAME).state() == DECLINED;
        assert new WishBook().entry(COTTAGE) == null;
        System.out.println("PASS personal wishes: evidence, deferral, consent, move, re-entry and completed page");
    }
}
