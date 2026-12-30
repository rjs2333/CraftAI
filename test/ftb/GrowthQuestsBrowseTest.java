package longlong.worksite;

import com.google.gson.Gson;
import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import dev.ftb.mods.ftbquests.quest.Chapter;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.CheckmarkTask;
import dev.ftb.mods.ftbquests.quest.task.ItemTask;
import dev.ftb.mods.ftbquests.quest.theme.QuestTheme;
import dev.ftb.mods.ftbquests.quest.translation.TranslationKey;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Standalone FTB book, with real task state and no Minecraft world or player. */
public final class GrowthQuestsBrowseTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        QuestTheme.instance = new QuestTheme();
        var registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        taskEdges(book(registry));
        var book = book(registry);
        var broken = chapter(book, 0xB001, "Malformed");
        var invalid = new CompoundTag();
        invalid.putBoolean("invisible", true);
        invalid.putInt("invisible_until_tasks", -1); // FTB visibility rejects a negative stream limit.
        check(broken, 0xB011).readData(invalid, registry);

        var start = chapter(book, 0xCA01, "Tools");
        var flexible = new CompoundTag();
        flexible.putString("progression_mode", "flexible");
        start.readData(flexible, registry);
        var first = new Quest(0xCA11, start);
        start.addQuest(first);
        var rock = new ItemTask(0xCA12, first).setStackAndCount(new ItemStack(Items.STONE), 4);
        first.addTask(rock);
        book.getTranslationManager().addTranslation(first, "en_us", TranslationKey.TITLE, "Carry stones");
        book.getTranslationManager().addTranslation(first, "zh_cn", TranslationKey.TITLE, "&a带上石头&r");
        var ordered = check(start, 0xCA21);
        var sequential = new CompoundTag();
        sequential.putBoolean("require_sequential_tasks", true);
        ordered.readData(sequential, registry);
        ordered.addTask(new ItemTask(0xCA23, ordered).setStackAndCount(new ItemStack(Items.DIAMOND), 19));
        var locked = new Quest(0xCA31, start);
        start.addQuest(locked);
        locked.addDependency(first);
        locked.addTask(new ItemTask(0xCA32, locked).setStackAndCount(new ItemStack(Items.WOODEN_PICKAXE), 1));
        var hidden = new CompoundTag();
        hidden.putBoolean("invisible", true);
        check(start, 0xCA41).readData(hidden, registry);
        start.addQuest(new Quest(0xCA51, start)); // No objective: not a usable story target.
        var cycle = chapter(book, 0xCB01, "Loop");
        var self = check(cycle, 0xCB11);
        self.addDependency(self);
        var later = chapter(book, 0xCC01, "Other");
        for (int i = 0; i < 11; i++) check(later, 0xCC11 + 16 * i);
        book.refreshIDMap();

        var team = new TeamData(UUID.randomUUID(), book);
        team.setProgress(rock, 1);
        team.setStarted(first.getId(), new Date());
        assert team.canStartTasks(locked) && !team.areDependenciesComplete(locked);
        var one = reader(team).browse("", 1);
        var two = reader(team).browse("", 2);
        assert one.state().equals("ready") && one.page() == 1 && one.more() && one.entries().size() == 12 : one;
        assert two.page() == 2 && !two.more() && two.entries().size() == 1 : two;
        assert two.entries().getFirst().id().equals("000000000000CCB1");
        assert reader(team).browse("", Integer.MAX_VALUE).entries().isEmpty();
        for (var page : List.of(one, two)) {
            assert !new Gson().toJson(page).contains(team.getTeamId().toString());
            for (var row : page.entries()) {
                var target = reader(team).snapshot(Set.of(row.id())).entries().get(row.id());
                assert new GrowthQuests.Entry(row.id(), row.item(), row.status(), row.current(), row.total()).equals(target);
            }
        }
        var stone = new GrowthQuests.Choice("000000000000CA11", "Tools", "带上石头", "minecraft:stone", "started", 1, 4);
        for (var query : List.of(" 石头 ", "Ca11", "CRAFT:Sto"))
            assert reader(team).browse(query, 1).entries().equals(List.of(stone)) : query;
        assert reader(team).browse("oOL", 1).entries().equals(one.entries().subList(0, 2));
        assert reader(team).browse("other", 1).entries().size() == 11;
        var step = one.entries().get(1);
        assert step.item().isEmpty() && step.current() == -1 && step.total() == -1;
        for (var query : List.of("diamond", "pickaxe", "CA31", "CA41", "CA51", "B011", "loop"))
            assert reader(team).browse(query, 1).entries().isEmpty() : query;
        team.setCompleted(0xCA22, new Date());
        assert reader(team).browse("diamond", 1).entries().getFirst().total() == 19;
        team.setCompleted(first.getId(), new Date());
        assert reader(team).browse("CA11", 1).entries().isEmpty();
        var unlocked = reader(team).snapshot(Set.of(locked.getCodeString())).entries().get(locked.getCodeString());
        assert unlocked != null && unlocked.item().equals("minecraft:wooden_pickaxe") : unlocked;
        assert !locked.getTitle().getString().isBlank();
        var pick = reader(team).browse("Wooden_Pick", 1).entries().getFirst();
        assert pick.id().equals("000000000000CA31") && pick.status().equals("ready");
        var other = new TeamData(UUID.randomUUID(), book);
        assert reader(other).browse("Wooden_Pick", 1).entries().isEmpty();
        var strict = new CompoundTag();
        strict.putString("match_components", "strict");
        rock.readData(strict, registry);
        rock.setStackAndCount(new ItemStack(Items.STONE), 4);
        assert reader(other).browse("minecraft:stone", 1).entries().isEmpty();
        assert reader(other).browse("CA11", 1).entries().getFirst().item().isEmpty();
        team.setCompleted(locked.getId(), new Date());
        var exact = reader(team).browse("", 1);
        assert !exact.more() && exact.entries().size() == 12;
        team.setLocked(true);
        assert reader(team).browse("", 1).equals(new GrowthQuests.Page("unavailable", 1, false, List.of()));
        System.out.println("PASS quest browse: 12+1, exact end, search and locale, snapshot parity, unlocks, "
                + "team switch, hidden and sequential steps, malformed and cyclic chapters");
    }

    private static ClientQuestFile book(RegistryAccess registry) {
        return new ClientQuestFile() {
            @Override public RegistryAccess holderLookup() { return registry; }
            @Override public String getLocale() { return "en_us"; } // Server's fallback, without client settings.
        };
    }

    private static void taskEdges(ClientQuestFile book) throws Exception {
        assert QuestObjectBase.parseHexId("7FFFFFFFFFFFFFFF").orElseThrow() == Long.MAX_VALUE;
        assert QuestObjectBase.parseHexId("8000000000000000").isEmpty() && book.getBase(Long.MIN_VALUE) == null;
        var page = chapter(book, 0xDA01, "Parts");
        var parent = new Quest(0xDA11, page);
        page.addQuest(parent);
        var part = new ItemTask(0xDA12, parent).setStackAndCount(new ItemStack(Items.GLASS), 2);
        parent.addTask(part);
        parent.addTask(new CheckmarkTask(0xDA13, parent));
        var viaPart = check(page, 0xDA21);
        viaPart.addDependency(part);
        var viaQuest = check(page, 0xDA31);
        viaQuest.addDependency(parent);
        var viaStart = check(page, 0xDA41);
        var rule = new CompoundTag();
        rule.putString("dependency_requirement", "one_started");
        viaStart.readData(rule, book.holderLookup());
        viaStart.addDependency(part);
        book.refreshIDMap();
        var team = new TeamData(UUID.randomUUID(), book);
        var ids = Set.of(parent.getCodeString(), part.getCodeString(), viaPart.getCodeString(),
                viaQuest.getCodeString(), viaStart.getCodeString());
        assert reader(team).snapshot(ids).entries().keySet().equals(Set.of(parent.getCodeString()));
        var now = new Date();
        team.setStarted(parent.getId(), now);
        team.setStarted(part.getId(), now);
        team.setProgress(part, 2); // Reaching the counter alone is not an FTB completion.
        assert team.areDependenciesComplete(viaStart) && !team.areDependenciesComplete(viaPart);
        assert reader(team).snapshot(ids).entries().keySet().equals(Set.of(viaStart.getCodeString()));
        team.setCompleted(part.getId(), now);
        assert !team.isCompleted(parent) && team.areDependenciesComplete(viaPart);
        var entries = reader(team).snapshot(ids).entries();
        assert entries.keySet().equals(Set.of(parent.getCodeString(), viaPart.getCodeString(), viaStart.getCodeString()));
        assert entries.get(parent.getCodeString()).status().equals("started");
        assert reader(team).browse("DA12", 1).entries().isEmpty();
        assert reader(team).browse("DA21", 1).entries().getFirst().status().equals("ready");
        var route = reader(team).routes().stream().filter(r -> r.id().getPath().equals("da21")).findFirst().orElseThrow();
        assert ((TranslatableContents) route.prerequisite().getContents()).getKey().equals("craftai.command.coach.met");

        var other = new TeamData(UUID.randomUUID(), book);
        other.setCompleted(parent.getId(), now);
        assert reader(other).snapshot(ids).entries().keySet().equals(Set.of(parent.getCodeString(), viaQuest.getCodeString()));
        parent.removeTask(part);
        assert reader(team).browse("DA21", 1).entries().isEmpty() : "detached task";
        parent.addTask(new CheckmarkTask(part.getId(), parent));
        book.refreshIDMap();
        assert reader(team).browse("DA21", 1).entries().isEmpty() : "obsolete task with a reused ID";
        System.out.println("PASS FTB task edges: started vs counter vs completion, separate quest and task IDs, "
                + "coach text, detached/replaced tasks, signed hex limits");
    }

    private static PackCoachFtb reader(TeamData team) throws Exception {
        var book = team.getFile();
        return new PackCoachFtb(book, team, List.of(), "zh_cn", book.holderLookup());
    }

    private static Chapter chapter(ClientQuestFile book, long id, String name) {
        var group = book.getDefaultChapterGroup();
        var chapter = new Chapter(id, book, group, name);
        group.addChapter(chapter);
        book.getTranslationManager().addTranslation(chapter, "en_us", TranslationKey.TITLE, name);
        return chapter;
    }

    private static Quest check(Chapter chapter, long id) {
        var q = new Quest(id, chapter);
        chapter.addQuest(q);
        q.addTask(new CheckmarkTask(id + 1, q));
        chapter.getQuestFile().getTranslationManager().addTranslation(q, "en_us", TranslationKey.TITLE, "Check");
        return q;
    }
}
