package longlong.worksite;

import java.util.Set;
import java.util.UUID;
import longlong.worksite.JournalItems.Kind;
import longlong.worksite.JournalItemsBook.Ref;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Persistence and save isolation on the locked SDK classpath, without game initialization. */
public final class JournalItemsTest {
    private static final UUID OWNER = new UUID(240, 5);
    private static final UUID OTHER = new UUID(240, 6);

    public static void main(String[] args) {
        var book = new JournalItemsBook(OWNER);
        var first = new Ref(Kind.ORDER, 1, "shop/minecraft:paper/7");
        var paper = book.issue(first);
        assert paper.getAllKeys().equals(Set.of("version", "owner", "world", "seal"));
        assert book.issue(first) == null;
        assert book.issue(new Ref(Kind.ORDER, 1, "shop/minecraft:bread/7")) == null;
        assert book.resolve(paper.copy()).equals(first);
        // Same owner, number and source in both saves. Even a locally known seal must match the world.
        var otherWorld = new JournalItemsBook(OWNER);
        var otherPaper = otherWorld.issue(first);
        var reopened = JournalItemsBook.load(otherWorld.save(new CompoundTag(), null), OWNER);
        assert reopened.resolve(otherPaper).equals(first) && reopened.resolve(paper) == null;
        assert !book.sameWorld(otherPaper) && book.resolve(otherPaper) == null;
        var wrongWorld = paper.copy();
        wrongWorld.putUUID("world", otherPaper.getUUID("world"));
        assert book.resolve(wrongWorld) == null && !reopened.isDirty();
        var foreign = paper.copy();
        foreign.putUUID("owner", OTHER);
        assert book.resolve(foreign) == null;
        var broken = paper.copy();
        broken.remove("seal");
        assert book.resolve(broken) == null;
        var saved = book.save(new CompoundTag(), null);
        var restored = JournalItemsBook.load(saved, OWNER);
        assert restored.readable() && !restored.isDirty();
        assert restored.resolve(paper).equals(first) && restored.issue(first) == null;
        assert !JournalItemsBook.load(saved, OTHER).readable();
        var damaged = saved.copy();
        damaged.getList("papers", Tag.TAG_COMPOUND).getCompound(0).putString("kind", "UNRECOGNIZED");
        var unreadable = JournalItemsBook.load(damaged, OWNER);
        assert !unreadable.readable() && unreadable.resolve(paper) == null;
        assert unreadable.issue(first) == null && !unreadable.isDirty();
        var duplicate = saved.copy();
        var rows = duplicate.getList("papers", Tag.TAG_COMPOUND);
        rows.add(rows.getCompound(0).copy());
        assert !JournalItemsBook.load(duplicate, OWNER).readable();
        var newer = new Ref(Kind.ORDER, 2, "shop/minecraft:bread/3");
        var next = restored.issue(newer);
        assert restored.resolve(paper) == null && restored.resolve(next).equals(newer);
        assert restored.issue(first) == null;
        var story = restored.issue(new Ref(Kind.STORY, 2, "CREW"));
        var notes = new CompoundTag[10];
        for (int id : new int[]{8, 7, 3, 4, 5, 6, 1, 2, 9})
            notes[id] = restored.issue(new Ref(Kind.COMMISSION, id, "proof/" + id));
        var after = JournalItemsBook.load(restored.save(new CompoundTag(), null), OWNER);
        assert after.readable() && after.resolve(notes[1]) == null;
        for (int id = 2; id < 10; id++) assert after.resolve(notes[id]).number() == id;
        assert after.resolve(next).equals(newer) && after.resolve(story).kind() == Kind.STORY;
        assert !after.isDirty();
    }
}
