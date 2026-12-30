package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import java.util.List;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;

import static longlong.worksite.Album.*;
import static longlong.worksite.JourneyRoute.*;

/** Real book transitions against the locked components and registries. No running server or player profile. */
public final class AlbumEvidenceTest {
    private static final String WORLD = "minecraft:overworld";
    private static final UUID OWNER = new UUID(2, 3);
    private static final BlockPos SPOT = new BlockPos(1793, 67, -424);

    private static Scene site(int x, int y) {
        return new Scene(new Pos(WORLD, x, y, 0), "minecraft:plains", "minecraft:stone", Light.DAY, false);
    }

    private static Page choice(View view, String code) {
        return view.choices().stream().filter(p -> p.code().equals(code)).findFirst().orElseThrow();
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var commands = new CommandDispatcher<CommandSourceStack>();
        commands.register(Commands.literal("ourscraft").then(Album.command()));
        for (String input : List.of("ourscraft album", "ourscraft album source 1")) {
            var result = commands.parse(input, null);
            assert result.getContext().getCommand() != null && !result.getReader().canRead();
        }
        assert commands.parse("ourscraft album source 0", null).getReader().canRead();

        var sources = new AlbumSources();
        var album = new AlbumBook(OWNER, WORLD);
        var opening = new ShopBook();
        opening.open(null, "minecraft:iron_ingot", 2);
        sources.shop(opening);
        assert sources.view(album, SPOT, 1).choices().isEmpty();
        opening.recordSale(OWNER, 4, 1, "minecraft:toolsmith", 7);
        opening.recordSale(OWNER, 5, 1, "minecraft:toolsmith", 8);
        sources.shop(ShopBook.load(opening.save(new CompoundTag(), null), null));
        var base = new BaseBook();
        base.record(10, "torches", "minecraft:torch", 4, 0, "minecraft:torch");
        base.record(10, "lamp", "minecraft:torch", 1, 0, "");
        sources.base(base);
        assert sources.view(album, SPOT, 1).choices().stream().noneMatch(p -> p.source().scene().equals("inspect"));
        base.record(11, "inspect", "minecraft:torch", 3, 0, "");
        base.record(11, "inspect", "minecraft:torch", 1, 0, "");
        base.record(11, "trade", "minecraft:iron_ingot", 4, 1, "minecraft:toolsmith");
        base.record(11, "made", "minecraft:stick", 4, 0, "minecraft:stick");
        sources.base(base);
        var factory = new CompoundTag();
        factory.putInt("sprintTicks", 599);
        sources.factory(FactoryChallengeBook.load(factory, null), true);
        assert sources.view(album, SPOT, 1).choices().stream().noneMatch(p -> p.code().startsWith("F"));
        factory.putInt("sprintTicks", 625);
        sources.factory(FactoryChallengeBook.load(factory, null), true);

        var journey = new JourneyBook(OWNER, WORLD);
        var start = site(32, 64);
        var hill = site(40, 73);
        var journeyEntry = new JourneyBook.Draft("秘密手记", start, 0, 0);
        assert journey.confirm(journeyEntry, start.pos()) == 1;
        assert journey.seal(1, "密封信件", start.pos(), 200);
        var trip = new JourneyRoute(Theme.HIGH, start);
        assert trip.record(hill, true) == Step.FIRST_MATCH;
        assert trip.turn(hill.pos()) && journey.complete(trip, start);
        sources.journey(journey);
        var promises = new WishBook();
        var place = new WishBook.Site(WORLD, SPOT);
        assert promises.choose(WishBook.Idea.WOOL, false, false);
        assert promises.change("accept", place, 0);
        assert promises.choose(WishBook.Idea.BEE, false, false);
        sources.wishes(promises, WORLD);

        var draft = sources.view(album, SPOT, 12);
        assert !album.isDirty() && draft.pages().isEmpty() && draft.choices().size() == 11;
        assert draft.here() != null && !draft.here().saved();
        assert find(sources.view(album, SPOT.east(), 13), draft.here()) == null;
        assert choice(draft, "S1").source().day() == 7;
        assert choice(draft, "B3").source().scene().equals("inspect") && choice(draft, "B3").source().day() == 11;
        assert choice(draft, "F1").source().day() == 0 && choice(draft, "J1").source().day() == 0;
        assert choice(draft, "R1").source().kind() == Kind.PLAYER_REPORT;
        assert choice(draft, "R1").source().detail().toString().contains("秘密手记");
        assert !draft.toString().contains("密封信件");
        assert choice(draft, "W3").source().kind() == Kind.PROMISE && choice(draft, "W4").source().kind() == Kind.BELIEF;
        for (var page : draft.choices()) {
            assert album.add(page.source().ref(), "自取名 | " + page.code(), 12, 18, false, null, null) > 0;
            assert album.add(page.source().ref(), "副本", 12, 18, false, null, null) == 0;
        }
        var serialized = album.save(new CompoundTag(), null);
        assert !serialized.toString().contains("秘密手记") && !serialized.toString().contains("密封信件");
        album = AlbumBook.load(serialized, OWNER, WORLD);
        int id = album.add(draft.here().source().ref(), "私人地名 |", 12, 33, true, SPOT, null);
        var saved = sources.view(album, SPOT, 33);
        assert saved.here().saved() && saved.here().id() == id && saved.here().code().equals("H" + id);
        assert saved.choices().isEmpty() && saved.pages().size() == 12;
        String summary = describe(saved.pages());
        assert summary.contains("亲历事实9页") && summary.contains("互相约定1页") && summary.contains("玩家转述1页");
        assert summary.contains("大肥鱼的想法1页") && summary.length() <= 180;
        assert summary.contains("最新一页是亲历事实") && summary.contains("第 12 天收录") && summary.contains("仅供回忆");
        assert summary.contains("「故事与纪念」") && summary.contains("「翻开相册」") && summary.contains("「已收录」");
        assert summary.contains("A" + id + "，") && summary.contains("「看来源 H" + id + "」");
        assert !summary.contains("/ourscraft") && !summary.contains("/craftai");
        assert !summary.contains("|") && !summary.contains("私人") && !summary.contains("秘密") && !summary.contains("1793");
        var expired = sources.view(album, SPOT, 33 + AlbumBook.WEEK);
        assert !expired.here().saved() && expired.notice().equals("retired") && !describe(expired.pages()).contains("H" + id);

        assert journey.forget(1);
        assert journey.confirm(new JourneyBook.Draft("同号新手记", start, 0, 0), start.pos()) == 1;
        assert promises.change("pass", place, 0);
        assert promises.choose(WishBook.Idea.WOOL, false, false) && promises.change("later", place, 0);
        for (int i = 0; i < 32; i++) base.record(12, "lamp", "minecraft:torch", 1, 0, "");
        factory.putInt("sprintTicks", 608);
        var fresh = new AlbumSources();
        fresh.journey(journey);
        fresh.wishes(promises, WORLD);
        fresh.base(base);
        fresh.factory(FactoryChallengeBook.load(factory, null), true);
        fresh.shop(opening);
        var changed = fresh.view(album, SPOT, 34 + AlbumBook.WEEK);
        assert changed.notice().equals("retired") && changed.pages().size() == 2;
        assert changed.pages().stream().allMatch(p -> List.of("J1", "S1").contains(p.code()));
        var latest = changed.pages().getFirst();
        String revised = describe(changed.pages());
        assert find(changed, choice(draft, "R1")) == null && !revised.contains("约定");
        assert revised.contains("第 " + latest.day() + " 天收录");
        assert revised.contains("A" + latest.id() + "，") && revised.contains("「看来源 " + latest.code() + "」");
        assert choice(changed, "R1").source().detail().toString().contains("同号新手记");
        assert album.remove(changed.pages().getFirst().id());
        assert fresh.view(album, SPOT, 35 + AlbumBook.WEEK).pages().size() == 1;
        assert opening.opening().day() == 7 && journey.journal() != null && base.receipts.size() == 32;
        System.out.println("PASS album: original books, four kinds, privacy, reuse, withdrawal, replacement, source links");
    }
}
