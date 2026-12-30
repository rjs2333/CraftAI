package longlong.worksite;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import longlong.worksite.JournalMemory.Column;
import longlong.worksite.JournalMemory.Note;
import longlong.worksite.JournalMemory.Rules;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;

import static longlong.worksite.JourneyRoute.*;

/** Real source books: hiding a page must not look like withdrawing its evidence. */
public final class JournalMemoryTest {
    private static final String WORLD = "minecraft:overworld";
    private static final UUID OWNER = new UUID(94, 73);
    private static final BlockPos HERE = new BlockPos(117, 64, 204);

    private static Scene site(int x, int y) {
        return new Scene(new Pos(WORLD, x, y, 0), "minecraft:plains", "minecraft:stone", Light.DAY, false);
    }

    private static Album.Page choice(Album.View view, String code) {
        return view.choices().stream().filter(p -> code.equals(p.code())).findFirst().orElseThrow();
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var ownerBook = new AlbumBook(OWNER, WORLD);
        var sources = new AlbumSources();
        var shop = new ShopBook();
        shop.open(null, "minecraft:iron_ingot", 2);
        shop.recordSale(OWNER, 4, 1, "minecraft:toolsmith", 7);
        sources.shop(shop);
        var base = new BaseBook();
        base.record(8, "trade", "minecraft:iron_ingot", 4, 1, "minecraft:toolsmith");
        base.record(8, "inspect", "minecraft:torch", 3, 0, "");
        sources.base(base);
        var factory = new CompoundTag();
        factory.putInt("sprintTicks", 625);
        sources.factory(FactoryChallengeBook.load(factory, null), true);
        var wishes = new WishBook();
        assert wishes.choose(WishBook.Idea.WOOL, false, false);
        sources.wishes(wishes, WORLD);

        var book = new JourneyBook(OWNER, WORLD);
        var start = site(32, 64);
        var hill = site(40, 73);
        var trip = new JourneyRoute(Theme.HIGH, start);
        assert trip.record(hill, true) == Step.FIRST_MATCH;
        assert trip.turn(hill.pos()) && book.complete(trip, start);
        assert book.confirm(new JourneyBook.Draft("小路重逢", start, 0, 0), start.pos()) == 1;
        assert book.seal(1, "信中私语", start.pos(), 20);
        var note = Note.of(book.page(1));
        assert note.letter() && note.story().equals("小路重逢");
        assert !note.preview().toString().contains("信中私语") && !note.preview().toString().contains("plains");
        sources.journey(book);

        var original = sources.view(ownerBook, HERE, 20);
        var topics = EnumSet.of(Topic.of(original.here().source()));
        for (var page : original.choices()) topics.add(Topic.of(page.source()));
        assert topics.equals(EnumSet.allOf(Topic.class));
        assert Topic.of(choice(original, "B1").source()) == Topic.STOCK;
        assert Topic.of(choice(original, "B2").source()) == Topic.BUILD;
        var rules = Rules.DEFAULT.toggle(Topic.BUILD, Column.PICK)
                .toggle(Topic.NOTE, Column.PICK).toggle(Topic.NOTE, Column.SHOW)
                .toggle(Topic.HERE, Column.SHOW).toggle(Topic.STOCK, Column.TELL);
        var suggested = sources.view(ownerBook, HERE, 21, rules, false, false, 0);
        var manual = sources.view(ownerBook, HERE, 21, rules, true, false, 0);
        assert manual.choices().stream().map(Album.Page::code).toList().containsAll(List.of("B2", "R1"));
        assert manual.choices().size() == 2 && suggested.choices().size() + 2 == original.choices().size();
        assert Album.find(suggested, choice(manual, "R1")) == null;
        assert !ownerBook.isDirty() && manual.here() != null && !manual.here().saved();
        assert ownerBook.add(choice(manual, "B2").source().ref(), "一路有光", 9, 22, false, null, null) == 1;
        assert ownerBook.add(choice(suggested, "B1").source().ref(), "留给自己", 9, 23, false, null, null) == 2;
        assert ownerBook.add(choice(manual, "R1").source().ref(), "我写的事", 9, 24, false, null, null) == 3;
        assert ownerBook.add(manual.here().source().ref(), "不公开的地点", 9, 25, true, HERE,
                new Album.Photo(new byte[Album.Photo.BYTES])) == 4;

        ownerBook = AlbumBook.load(ownerBook.save(new CompoundTag(), null), OWNER, WORLD);
        var normal = sources.view(ownerBook, HERE, 26, rules, false, false, 0);
        assert normal.pages().size() == 2 && normal.here() == null && normal.shelves().hasHidden();
        assert normal.shelves().privatePlaces() && !normal.toString().contains("不公开的地点");
        assert sources.view(ownerBook, HERE, 26, rules, true, false, 0).choices().isEmpty();
        var one = sources.view(ownerBook, HERE, 26, rules, false, false, 3);
        assert one.pages().size() == 3 && one.pages().getFirst().code().equals("R1") && one.here() == null;
        var all = sources.view(ownerBook, HERE, 27, rules, false, true, 0);
        assert all.pages().size() == 4 && all.here().saved() && all.here().photo() != null;
        assert !ownerBook.isDirty() && ownerBook.entries().size() == 4;
        var allowed = all.pages().stream().filter(rules::mention).toList();
        assert allowed.size() == 1 && allowed.getFirst().code().equals("B2");
        var summary = Album.describe(allowed);
        assert summary.contains("B2") && !summary.contains("B1") && !summary.contains("一路有光");
        assert !all.toString().contains("信中私语");
        var expired = sources.view(ownerBook, HERE, 25 + AlbumBook.WEEK, rules, false, false, 0);
        assert expired.notice().equals("retired") && ownerBook.find(4) == null && ownerBook.find(3) != null;
        assert book.forget(1);
        var latest = new AlbumSources();
        latest.journey(book);
        latest.base(base);
        latest.view(ownerBook, HERE, 26 + AlbumBook.WEEK, rules, false, false, 0);
        assert ownerBook.find(3) == null && ownerBook.entries().size() == 2;
        assert base.receipts.size() == 2 && book.journal() != null && shop.opening().day() == 7;
    }
}
