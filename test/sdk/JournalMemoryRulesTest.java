package longlong.worksite;

import java.util.UUID;
import longlong.worksite.JournalMemory.Column;
import longlong.worksite.JournalMemory.DeletionTarget;
import longlong.worksite.JournalMemory.Rules;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.nbt.CompoundTag;

public final class JournalMemoryRulesTest {
    private static final UUID OWNER = new UUID(17, 25);

    public static void main(String[] args) {
        for (Topic topic : Topic.values()) {
            assert Rules.DEFAULT.enabled(topic, Column.PICK) == (topic != Topic.HERE);
            assert Rules.DEFAULT.enabled(topic, Column.SHOW);
            assert Rules.DEFAULT.enabled(topic, Column.TELL);
        }
        assert Rules.DEFAULT.toggle(Topic.HERE, Column.PICK).equals(Rules.DEFAULT);
        var manual = Rules.DEFAULT.toggle(Topic.NOTE, Column.PICK);
        assert !manual.automatic().contains(Topic.NOTE) && manual.mentioned().contains(Topic.NOTE);
        var quiet = manual.toggle(Topic.STOCK, Column.TELL);
        assert quiet.shown().contains(Topic.STOCK) && quiet.automatic().contains(Topic.STOCK);
        var hidden = quiet.toggle(Topic.HERE, Column.SHOW);
        assert !hidden.shown().contains(Topic.HERE) && !hidden.mentioned().contains(Topic.HERE);
        assert hidden.toggle(Topic.HERE, Column.TELL).equals(hidden);
        var restored = hidden.toggle(Topic.HERE, Column.SHOW);
        assert restored.shown().contains(Topic.HERE) && !restored.mentioned().contains(Topic.HERE);
        assert restored.toggle(Topic.HERE, Column.TELL).equals(quiet);

        var data = new JournalMemoryData(OWNER, hidden);
        var encoded = data.save(new CompoundTag(), null);
        assert !data.isDirty() && hidden.equals(JournalMemoryData.decode(encoded, OWNER));
        assert JournalMemoryData.decode(encoded, new UUID(17, 26)) == null;
        var damaged = encoded.copy();
        damaged.getCompound("NOTE").remove("mention");
        assert JournalMemoryData.decode(damaged, OWNER) == null;
        damaged = encoded.copy();
        damaged.getCompound("HERE").putBoolean("mention", true);
        assert JournalMemoryData.decode(damaged, OWNER) == null;
        damaged = encoded.copy();
        damaged.getCompound("HERE").putBoolean("suggest", true);
        assert JournalMemoryData.decode(damaged, OWNER) == null;

        String dimension = "minecraft:overworld";
        var book = new JourneyBook(OWNER, dimension);
        var pos = new JourneyRoute.Pos(dimension, 72, 65, 40);
        var scene = new JourneyRoute.Scene(pos, "minecraft:plains", "minecraft:stone", JourneyRoute.Light.DAY, false);
        var draft = new JourneyBook.Draft("风从树下过", scene, 0, 0);
        assert book.confirm(draft, pos) == 1;
        var original = new DeletionTarget(book.page(1));
        assert original.equals(new DeletionTarget(book.page(1)));
        assert book.seal(1, "回家再看", pos, 30);
        var sealed = new DeletionTarget(book.page(1));
        assert !sealed.equals(original) && !sealed.toString().contains("回家再看");
        assert book.forget(1) && book.confirm(draft, pos) == 1;
        assert !new DeletionTarget(book.page(1)).equals(original);
        assert book.page(1).letter() == null;
    }
}
