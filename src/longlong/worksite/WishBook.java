package longlong.worksite;

import java.util.EnumMap;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** One list per owner and save. A promise has a dimension; declining applies everywhere. */
final class WishBook extends SavedData {
    private static final Factory<WishBook> FACTORY = new Factory<>(WishBook::new, WishBook::load, DataFixTypes.LEVEL);

    enum Idea {
        FRAME("第一笔生意让小店有了故事，想在展示框里挂一颗绿宝石。"),
        COTTAGE("想在我们记过故事的地方安个家。把床放好，屋里留扇窗，还有一扇门。"),
        WOOL("想把十六种颜色的羊毛拼在一起，给我们的小屋挂一幅彩虹。"),
        BEE("我想认识一只有名字的蜜蜂。我们能给它起个名字吗？"),
        RAIL("我想和你去兜风。咱们一起给车站铺一段能跑起来的铁轨吧。");

        final String story;
        Idea(String story) { this.story = story; }
        String key() { return name().toLowerCase(Locale.ROOT); }
        boolean available(boolean sale, boolean memory) {
            return switch (this) {
                case FRAME -> sale;
                case COTTAGE -> memory;
                default -> true;
            };
        }
    }

    enum State {
        PROPOSED, ACCEPTED, LATER, DECLINED, DONE;
        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    record Site(String dimension, BlockPos pos) {
        Site { pos = pos.immutable(); }
        static Site here(ServerPlayer owner) {
            return new Site(owner.serverLevel().dimension().location().toString(), owner.blockPosition());
        }
    }
    record Entry(State state, Site place, long day) {}
    private final EnumMap<Idea, Entry> pages = new EnumMap<>(Idea.class);
    private Idea focus;

    static WishBook get(ServerPlayer player, boolean create) {
        var store = player.serverLevel().getServer().overworld().getDataStorage();
        String id = "ourscraft_wishes_" + player.getUUID();
        return create ? store.computeIfAbsent(FACTORY, id) : store.get(FACTORY, id);
    }

    Idea current() { return focus; }
    Entry entry(Idea idea) { return pages.get(idea); }

    // Browsing another page must not bury a promise. The guide only suggests what to open;
    // it never moves the cursor or resumes a deferred wish on the owner's behalf.
    Idea pending() {
        if (focus != null) {
            var state = entry(focus).state;
            if (state == State.ACCEPTED || state == State.PROPOSED) return focus;
        }
        for (var page : pages.entrySet())
            if (page.getValue().state == State.ACCEPTED) return page.getKey();
        return null;
    }

    String resumeCommand() {
        var idea = pending();
        return idea != null && idea != focus ? "wish choose " + idea.key() : "wish";
    }

    Idea suggest(boolean sale, boolean memory) {
        for (var idea : Idea.values())
            if (!pages.containsKey(idea) && idea.available(sale, memory)) return idea;
        return null;
    }

    boolean choose(Idea idea, boolean sale, boolean memory) {
        if (idea == null) return false;
        var old = entry(idea);
        if ((old == null || old.state == State.DECLINED) && !idea.available(sale, memory)) return false;
        focus = idea;
        if (old == null || old.state == State.DECLINED) {
            pages.put(idea, new Entry(State.PROPOSED, null, 0));
        }
        setDirty();
        return true;
    }

    boolean change(String action, Site here, long day) {
        if (focus == null) return false;
        Entry page = entry(focus);
        if (page.state == State.DONE || page.state == State.DECLINED) return false;
        Entry next = switch (action) {
            case "accept" -> page.state == State.ACCEPTED ? null :
                    new Entry(State.ACCEPTED, page.place == null ? here : page.place, 0);
            case "move" -> page.state != State.ACCEPTED ? null : new Entry(State.ACCEPTED, here, 0);
            case "later" -> page.state == State.LATER ? null : new Entry(State.LATER, page.place, 0);
            case "pass" -> new Entry(State.DECLINED, null, 0);
            case "done" -> page.state != State.ACCEPTED || !page.place.dimension.equals(here.dimension)
                    || day < 1 ? null : new Entry(State.DONE, page.place, day);
            default -> null;
        };
        if (next == null) return false;
        pages.put(focus, next);
        if (next.state == State.DECLINED) focus = null;
        setDirty();
        return true;
    }

    String summary(boolean sale, boolean memory) {
        var promise = pending();
        if (promise != null && promise != focus)
            return promise.story + " 这件事我们已经约好了。在手账「今晚玩什么」里打开「愿望清单」，点「看约定」就能翻回那一页。";
        if (focus == null) {
            Idea candidate = suggest(sale, memory);
            if (candidate == null) return "愿望都聊过了，旧愿望要等你主动翻到那一页。";
            return candidate.story + " 只是个提议。想听缘由，在「愿望清单」点「听大肥鱼许愿」吧。";
        }
        var page = entry(focus);
        return switch (page.state) {
            case PROPOSED -> focus.story + " 还没定呢。去喜欢的地方，在「愿望清单」点「看约定」，选「答应她」或「晚些再说」。";
            case ACCEPTED -> focus.story + " 我记得约好的地点。到那里，在「愿望清单」点「看约定」，照着这一页做，再点「一起核对」。";
            case LATER -> "上次说好先搁一搁。想继续时，在「愿望清单」点「看约定」，再选「答应她」。";
            case DONE -> "第 " + page.day + " 天我们一起实现了这个愿望：" + focus.story;
            case DECLINED -> throw new IllegalStateException();
        };
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (focus != null) tag.putString("current", focus.key());
        for (var e : pages.entrySet()) {
            var page = e.getValue();
            var row = new CompoundTag();
            row.putString("state", page.state.key());
            if (page.place != null) {
                row.putLong("place", page.place.pos.asLong());
                row.putString("dimension", page.place.dimension);
            }
            if (page.state == State.DONE) row.putLong("day", page.day);
            tag.put(e.getKey().key(), row);
        }
        return tag;
    }

    static WishBook load(CompoundTag tag, HolderLookup.Provider registries) {
        var book = new WishBook();
        for (var idea : Idea.values()) {
            if (!tag.contains(idea.key(), Tag.TAG_COMPOUND)) continue;
            var row = tag.getCompound(idea.key());
            for (var state : State.values()) {
                if (!state.key().equals(row.getString("state"))) continue;
                var dim = row.getString("dimension");
                var pos = row.contains("place", Tag.TAG_LONG) && Policy.registryId(dim)
                        ? new Site(dim, BlockPos.of(row.getLong("place"))) : null;
                long day = row.getLong("day");
                if ((state == State.DONE || state == State.ACCEPTED) && pos == null
                        || state == State.DONE && day < 1) continue;
                book.pages.put(idea, new Entry(state, pos, day));
                if (state != State.DECLINED && idea.key().equals(tag.getString("current"))) book.focus = idea;
            }
        }
        return book;
    }
}
