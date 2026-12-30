package longlong.worksite;

import java.util.Arrays;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import static longlong.worksite.Album.*;
import static longlong.worksite.AlbumBook.*;

public final class AlbumBookTest {
    private static final UUID OWNER = new UUID(173, 42);
    private static final String WORLD = "minecraft:overworld";

    public static void main(String[] args) {
        assert !summary(null).isBlank();
        assert validTitle("鱼".repeat(24)) && !validTitle("鱼".repeat(25));
        for (var s : new String[] {"", " ", "a\nb", "a§b", "a\u202eb", "a\ud800b"}) assert !validTitle(s);

        var album = new AlbumBook(OWNER, WORLD);
        var here = new BlockPos(1793, -10, -424);
        var other = here.offset(1, 0, 0);
        var key = here(here);
        var bytes = new byte[Photo.BYTES];
        Arrays.fill(bytes, (byte) 71);
        var photo = new Photo(bytes);
        bytes[0] = 42;
        assert photo.rgb()[0] == 71;
        assert album.add(key, "未确认", 1, 33, false, other, photo) == 0;
        assert album.add(Ref.of("S1", "sale"), "不是现场", 1, 33, false, null, photo) == 0;
        assert !album.isDirty() && album.entries().isEmpty();
        assert album.add(key, "凉亭", 1, 33, true, here, photo) == 1 && album.isDirty();
        assert album.add(key, "第二次", 1, 34, false, here, null) == 0;
        assert album.rename(1, "晚风 | 私人地名") && !album.rename(1, " ");
        var data = album.save(new CompoundTag(), null);
        var restored = load(data, OWNER, WORLD);
        assert restored.readable() && !restored.isDirty();
        assert restored.find(1).title().equals("晚风 | 私人地名") && restored.find(1).place().equals(here);
        assert Arrays.equals(restored.find(1).photo().rgb(), photo.rgb());
        assert restored.find(1).until() == 33 + WEEK && restored.find(1).tick() == 33;
        assert !restored.retire(33 + WEEK - 1, ref -> true);
        assert restored.retire(33 + WEEK, ref -> false) && restored.isDirty();
        assert load(restored.save(new CompoundTag(), null), OWNER, WORLD).entries().isEmpty();
        assert !load(data, new UUID(173, 43), WORLD).readable();
        assert !load(data, OWNER, "minecraft:the_end").readable();
        var bad = data.copy();
        bad.getList("pages", Tag.TAG_COMPOUND).getCompound(0).putByteArray("rgb", new byte[5]);
        assert !load(bad, OWNER, WORLD).readable();
        bad = data.copy();
        bad.getList("pages", Tag.TAG_COMPOUND).getCompound(0).putLong("place", other.asLong());
        assert !load(bad, OWNER, WORLD).readable();

        assert album.remove(1) && !album.remove(1) && !album.rename(1, "新名字");
        assert !album.save(new CompoundTag(), null).toString().contains("私人");
        for (int i = 1; i <= LIMIT; i++) {
            var pos = here.offset(i, 0, 0);
            assert album.add(here(pos), "亭子 " + i, 3, 35, false, pos, null) == i + 1;
        }
        assert album.add(key, "溢出", 3, 35, false, here, null) == 0;
        assert album.remove(2) && album.add(key, "新页", 3, 35, false, here, null) == LIMIT + 2;
        assert !album.retire(2 * WEEK, ref -> false) && album.find(1) == null;
        assert load(album.save(new CompoundTag(), null), OWNER, WORLD).entries().size() == LIMIT;
        System.out.println("PASS album: scoped NBT, duplicate, place, photo, rename, expiry, removal");
    }
}
