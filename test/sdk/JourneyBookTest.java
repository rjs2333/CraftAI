package longlong.worksite;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static longlong.worksite.JourneyBook.*;
import static longlong.worksite.JourneyRoute.*;

public final class JourneyBookTest {
    private static final UUID OWNER = new UUID(0, 7);
    private static final String DIM = "minecraft:overworld";
    private static final String OTHER = "minecraft:the_nether";
    private static final String STORY = "河畔的纸风车 | 别把我的故事发出去";
    private static final String LETTER = "下次记得带一块南瓜派";

    private static Scene spot(int x) {
        return new Scene(new Pos(DIM, x, 64, -8), "minecraft:plains", "minecraft:grass_block", Light.DAY, false);
    }

    private static Draft draft(int x, String story) { return new Draft(story, spot(x), 0, 0); }

    public static void main(String[] args) {
        assert Journey.summary(null).isEmpty() && !Journey.hasMemory(null);
        assert !validText("  ") && !validText("a\nb") && !validText("a§cb") && !validText("a\u202eb");
        assert validText("鱼".repeat(80)) && !validText("鱼".repeat(81));

        var book = new JourneyBook(OWNER, DIM);
        var draft = draft(100, STORY);
        var site = spot(100).pos();
        var elsewhere = spot(120).pos();
        var foreign = new Pos(OTHER, 100, 64, -8);
        assert book.check(draft, site) == null && !book.isDirty() && book.hunt(elsewhere) == null;
        assert book.check(draft, elsewhere) == Issue.MOVED_AWAY && book.confirm(draft, elsewhere) == 0;
        assert book.confirm(draft, foreign) == 0 && book.size() == 0;
        assert book.confirm(draft, site) == 1 && book.size() == 1 && book.isDirty();
        assert book.check(draft(106, "太近"), spot(106).pos()) == Issue.DUPLICATE;
        assert book.hunt(site) == null && book.hunt(foreign) == null;
        var hunt = book.hunt(elsewhere);
        assert hunt.current().story().equals(STORY) && !hunt.hinted() && hunt.coordinates() == null;
        assert !hunt.current().at(elsewhere) && !hunt.current().at(foreign);
        assert !hunt.current().at(new Pos(DIM, 100, 68, -8));
        assert hunt.current().at(new Pos(DIM, 100, 67, -8));
        assert hunt.hint().equals(spot(100)) && hunt.coordinates().equals(site);
        assert !hunt.skip(elsewhere);

        assert !book.seal(1, LETTER, elsewhere, 800) && book.seal(1, LETTER, site, 800);
        assert !book.seal(1, "覆盖", site, 801);
        assert book.page(1).open(site, 1999) == null && book.page(1).open(elsewhere, 2000) == null;
        assert book.page(1).open(site, 2000).equals(LETTER);
        assert book.page(1).open(site, 2001).equals(LETTER) && book.page(1).open(foreign, 2001) == null;
        var sameAtNight = new Scene(site, spot(100).biome(), spot(100).block(), Light.NIGHT, false);
        var noMove = new Draft(STORY, sameAtNight, 1, 0);
        assert book.check(noMove, site) == Issue.SAME_SITE && book.confirm(noMove, site) == 0;
        assert !book.page(1).moved() && book.page(1).letter().due() == 2000;
        assert book.confirm(new Draft(STORY, spot(120), 1, 0), elsewhere) == 1;
        assert book.page(1).moved() && book.page(1).original().equals(spot(100));
        assert book.page(1).open(site, 2001) == null && book.page(1).open(elsewhere, 2001).equals(LETTER);
        assert book.hunt(site).hint().pos().equals(elsewhere);

        assert book.confirm(draft(140, "河畔漂来的小木船"), spot(140).pos()) == 2;
        assert book.confirm(draft(160, "山上的 RED 门"), spot(160).pos()) == 3;
        assert book.confirm(draft(180, "试过三个店名"), spot(180).pos()) == 4;
        assert book.quiz(1, "纸风车") == Answer.RIGHT && book.quiz(2, "纸风车") == Answer.WRONG;
        assert book.quiz(2, "小木船") == Answer.RIGHT && book.quiz(3, "red") == Answer.RIGHT;
        assert book.quiz(1, "河畔") == Answer.MANY && book.quiz(2, "河畔") == Answer.MANY;
        assert book.quiz(1, "没写过") == Answer.NONE && book.quiz(1, "南瓜派") == Answer.NONE;
        hunt = new Hunt(List.of(book.page(1), book.page(2), book.page(3)));
        hunt.hint();
        assert hunt.skip(spot(140).pos()) && hunt.current().id() == 3 && hunt.coordinates() == null;
        hunt = book.hunt(site);
        var seen = new HashSet<Integer>();
        do {
            assert seen.add(hunt.current().id()) && hunt.coordinates() == null;
            hunt.hint();
        } while (hunt.skip(site));
        assert seen.size() == 3;

        var data = book.save(new CompoundTag(), null);
        var restored = JourneyBook.load(data, OWNER, DIM);
        assert restored.readable() && restored.pages().equals(book.pages()) && !restored.isDirty();
        assert restored.page(1).open(elsewhere, 1999) == null && restored.page(1).open(elsewhere, 2000).equals(LETTER);
        assert restored.page(1).open(elsewhere, 2100).equals(LETTER) && !restored.isDirty();
        String summary = JourneyPlay.idleSummary(restored);
        assert summary.contains("4 处") && summary.length() <= 180 && !summary.contains("|") && !summary.contains("\n");
        assert summary.contains("出道题") && summary.contains("翻手记") && !summary.contains("quiz")
                && !summary.contains("/craftai") && !summary.contains("/ourscraft");
        assert !summary.contains("纸风车") && !summary.contains("南瓜派") && !summary.contains(OWNER.toString());
        assert !restored.isDirty() && restored.forget(2) && !restored.forget(2) && restored.page(3).id() == 3;
        assert new JourneyBook(OWNER, DIM).size() == 0;
        assert !JourneyBook.load(data, new UUID(0, 9), DIM).readable();
        assert !JourneyBook.load(data, OWNER, OTHER).readable();
        data.getList("pages", Tag.TAG_COMPOUND).getCompound(0).getCompound("site").remove("x");
        var broken = JourneyBook.load(data, OWNER, DIM);
        assert !broken.readable() && broken.size() == 0 && broken.confirm(draft, site) == 0 && !broken.isDirty();

        var full = new JourneyBook(OWNER, DIM);
        for (int id = 1; id <= MAX; id++)
            assert full.confirm(draft(10 * id, "第" + id + "站"), spot(10 * id).pos()) == id;
        assert full.check(draft(0, STORY), spot(0).pos()) == Issue.FULL;
        assert full.forget(8) && full.confirm(draft(0, STORY), spot(0).pos()) == 8;
        System.out.println("PASS Journey: confirmation, 3D arrival, hints/skip, quiz, letter timing, relocation, scope, caps and NBT");
    }
}
