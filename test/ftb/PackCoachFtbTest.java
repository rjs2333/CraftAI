package longlong.worksite;

import com.mojang.serialization.JsonOps;
import dev.ftb.mods.ftblibrary.config.Tristate;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Optional standalone lane: actual FTB in-memory model and our reader. Live server binding is tested by PackCoachStage. */
public final class PackCoachFtbTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        QuestTheme.instance = new QuestTheme();
        gapFlow();
        optionalDependencies();
        var book = book();
        var group = book.getDefaultChapterGroup();
        var page = new Chapter(0xCA01, book, group, "coach");
        group.addChapter(page);
        title(book, page, "Chapter");
        var hidden = new Chapter(0xCB01, book, group, "secret");
        var invisible = new CompoundTag();
        invisible.putBoolean("always_invisible", true);
        hidden.readData(invisible, RegistryAccess.EMPTY);
        group.addChapter(hidden);
        check(hidden, 0xCB11);

        var first = new Quest(0xCA11, page);
        page.addQuest(first);
        var task = new ItemTask(0xCA12, first).setStackAndCount(new ItemStack(Items.COBBLESTONE), 4);
        first.addTask(task);
        title(book, first, "Stone");
        book.getTranslationManager().addTranslation(first, "zh_cn", TranslationKey.TITLE, "收集圆石");
        var second = check(page, 0xCA21);
        title(book, second, "Next");
        second.addDependency(first);
        var secret = check(page, 0xCA31);
        var hide = new CompoundTag();
        hide.putBoolean("invisible", true);
        secret.readData(hide, RegistryAccess.EMPTY);
        var seq = check(page, 0xCA41);
        title(book, seq, "Check first");
        var order = new CompoundTag();
        order.putBoolean("require_sequential_tasks", true);
        seq.readData(order, RegistryAccess.EMPTY);
        seq.addTask(new ItemTask(0xCA43, seq).setStackAndCount(new ItemStack(Items.DIAMOND), 19));
        book.refreshIDMap();

        var team = new TeamData(UUID.randomUUID(), book);
        var bag = List.of(new ItemStack(Items.COBBLESTONE, 2), new ItemStack(Items.DIAMOND, 30));
        team.setProgress(task, 1);
        team.setStarted(first.getId(), new Date());
        assert !team.canStartTasks(second) && !secret.isSearchable(team);
        var routes = read(book, team, bag);
        assert routes.stream().map(r -> r.id().getPath()).toList().equals(List.of("ca11", "ca41"));
        var wanted = Set.of("000000000000CA11", "000000000000CA12", "000000000000CA21",
                "000000000000CA31", "000000000000CA41", "000000000000CB11", "FFFFFFFFFFFFFFFF");
        var initial = snapshot(book, team, wanted);
        assert initial.state().equals("ready") && initial.team().equals(team.getTeamId());
        assert initial.entries().keySet().equals(Set.of("000000000000CA11", "000000000000CA41"));
        assert initial.entries().get("000000000000CA11").equals(new GrowthQuests.Entry(
                "000000000000CA11", "minecraft:cobblestone", "started", 1, 4));
        assert initial.entries().get("000000000000CA41").equals(new GrowthQuests.Entry(
                "000000000000CA41", "", "ready", -1, -1)) : "must not reveal the later diamond task";
        var stone = routes.getFirst();
        var title = (TranslatableContents) stone.title().getContents();
        assert ((Component) title.getArgs()[1]).getString().equals("收集圆石") : title;
        var progress = (TranslatableContents) stone.progress().getContents();
        assert List.of(progress.getArgs()).equals(List.of(1L, 4L));
        var material = (TranslatableContents) stone.materials().getContents();
        assert List.of(material.getArgs()).equals(List.of(2L, 2L)); // held, not delivered
        assert routes.getLast().materials() == null;
        assert ((TranslatableContents) routes.getLast().progress().getContents()).getKey().equals("craftai.command.coach.pending");

        task.setConsumeItems(Tristate.TRUE);
        var after = read(book, team, bag).getFirst();
        assert List.of(((TranslatableContents) after.materials().getContents()).getArgs()).equals(List.of(2L, 1L));
        assert team.getProgress(task) == 1 && bag.getFirst().getCount() == 2 && !team.isCompleted(first);
        team.setLocked(true);
        assert read(book, team, bag).isEmpty();
        var locked = snapshot(book, team, wanted);
        assert locked.state().equals("unavailable") && locked.entries().isEmpty() && locked.team() == null;
        team.setLocked(false);
        team.setCompleted(first.getId(), new Date());
        routes = read(book, team, bag);
        var finished = snapshot(book, team, wanted).entries();
        assert finished.get("000000000000CA11").status().equals("done");
        assert finished.get("000000000000CA21").status().equals("ready");
        assert routes.getFirst().id().getPath().equals("ca21");
        var prerequisite = (TranslatableContents) routes.getFirst().prerequisite().getContents();
        assert ((Component) prerequisite.getArgs()[0]).getString().equals("收集圆石") : prerequisite;
        var other = new TeamData(UUID.randomUUID(), book);
        assert read(book, other, bag).getFirst().id().getPath().equals("ca11");
        var changedTeam = snapshot(book, other, wanted);
        assert !initial.team().equals(changedTeam.team()) && changedTeam.team().equals(other.getTeamId());
        var switched = changedTeam.entries();
        assert switched.get("000000000000CA11").equals(new GrowthQuests.Entry(
                "000000000000CA11", "minecraft:cobblestone", "ready", 0, 4));
        assert !switched.containsKey("000000000000CA21") && finished.get("000000000000CA11").status().equals("done");
        other.setCompleted(first.getId(), new Date());
        var bothDone = snapshot(book, other, wanted);
        assert bothDone.entries().get("000000000000CA11").status().equals("done");
        assert !bothDone.team().equals(initial.team()) : "the same completed quest belongs to a different team";
        other.setCompleted(first.getId(), null);
        team.setCompleted(0xCA42L, new Date());
        var unlocked = read(book, team, bag).getLast();
        assert snapshot(book, team, wanted).entries().get("000000000000CA41").item().equals("minecraft:diamond");
        assert ((TranslatableContents) unlocked.materials().getContents()).getKey().equals("craftai.command.coach.ready");
        assert !team.isCompleted(seq) && !team.isCompleted(seq.getTasksAsList().getLast());

        var craftOnly = new CompoundTag();
        craftOnly.putBoolean("only_from_crafting", true);
        task.readData(craftOnly, RegistryAccess.EMPTY);
        task.setStackAndCount(new ItemStack(Items.COBBLESTONE), 2);
        var craft = read(book, other, bag).getFirst();
        assert ((TranslatableContents) craft.materials().getContents()).getKey().equals("craftai.command.coach.craft_bag");
        assert craft.target() == null && craft.gap() < 0;
        assert other.getProgress(task) == 0;

        title(book, check(page, 0xCA51), "Third");
        title(book, check(page, 0xCA61), "Fourth");
        var current = check(page, 0xCA71);
        title(book, current, "Underway");
        book.refreshIDMap();
        other.setStarted(current.getId(), new Date());
        var preferred = read(book, other, bag);
        assert preferred.size() == 3 && preferred.getFirst().id().getPath().equals("ca71");
        var more = Set.of("000000000000CA11", "000000000000CA41", "000000000000CA51",
                "000000000000CA61", "000000000000CA71");
        assert snapshot(book, other, more).entries().keySet().equals(more);
        assert snapshot(book, other, Set.of("000000000000CA61")).entries().size() == 1;

        // A real cycle would otherwise enter FTB's recursive visibility/exclusion evaluation.
        first.addDependency(second);
        assert read(book, team, bag).isEmpty();
        assert snapshot(book, team, more).entries().isEmpty();
        System.out.println("PASS coach FTB: one_completed, full index vs three cards, done/locked/team switch, gap, hidden/sequential steps and cycle");
    }

    private static GrowthQuests.Snapshot snapshot(ClientQuestFile file, TeamData team, Set<String> ids) throws Exception {
        return new PackCoachFtb(file, team, List.of(), "zh_cn", file.holderLookup()).snapshot(ids);
    }

    private static void optionalDependencies() throws Exception {
        var book = book();
        var group = book.getDefaultChapterGroup();
        var chapter = new Chapter(0xAB01, book, group, "branches");
        group.addChapter(chapter);
        var page = new CompoundTag();
        page.putString("progression_mode", "flexible");
        chapter.readData(page, RegistryAccess.EMPTY);
        title(book, chapter, "Branches");
        var left = check(chapter, 0xAB11);
        var right = check(chapter, 0xAB21);
        title(book, left, "Left");
        title(book, right, "Right");
        var either = check(chapter, 0xAB31);
        var rules = new CompoundTag();
        rules.putString("dependency_requirement", "one_completed");
        either.readData(rules, RegistryAccess.EMPTY);
        either.addDependency(left);
        either.addDependency(right);
        title(book, either, "Either");
        var both = check(chapter, 0xAB41);
        both.addDependency(left);
        both.addDependency(right);
        var wanted = Set.of("000000000000AB31", "000000000000AB41");
        book.refreshIDMap();
        for (var parent : List.of(left, right)) {
            var team = new TeamData(UUID.randomUUID(), book);
            assert team.canStartTasks(either) && !team.areDependenciesComplete(either);
            assert snapshot(book, team, wanted).entries().isEmpty();
            team.setStarted(parent.getId(), new Date());
            assert snapshot(book, team, wanted).entries().isEmpty();
            team.setCompleted(parent.getId(), new Date());
            assert team.areDependenciesComplete(either) && !team.areDependenciesComplete(both);
            assert snapshot(book, team, wanted).entries().keySet().equals(Set.of("000000000000AB31"));
            var unlocked = read(book, team, List.of()).stream().filter(r -> r.id().getPath().equals("ab31"))
                    .findFirst().orElseThrow();
            var line = (TranslatableContents) unlocked.prerequisite().getContents();
            assert ((Component) line.getArgs()[0]).getString().equals(parent == left ? "Left" : "Right");
            team.setCompleted((parent == left ? right : left).getId(), new Date());
            assert snapshot(book, team, wanted).entries().keySet().equals(wanted);
        }
    }

    private static ClientQuestFile book() {
        // FTB's ItemTask serializer asks its book for the registry. Use Minecraft's own registry without a client world.
        var registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        return new ClientQuestFile() {
            @Override public RegistryAccess holderLookup() { return registry; }
        };
    }

    private static void gapFlow() throws Exception {
        var book = book();
        var group = book.getDefaultChapterGroup();
        var page = new Chapter(0xCA01, book, group, "gap");
        group.addChapter(page);
        var q = new Quest(0xCA11, page);
        page.addQuest(q);
        title(book, page, "Shop");
        title(book, q, "Stone");
        var step = new ItemTask(0xCA12, q).setStackAndCount(new ItemStack(Items.STONE), 4);
        step.setConsumeItems(Tristate.TRUE);
        q.addTask(step);
        book.refreshIDMap();
        var team = new TeamData(UUID.randomUUID(), book);
        team.setProgress(step, 1);
        var held = new ItemStack(Items.STONE, 2);
        var bag = List.of(held);
        var current = read(book, team, bag).getFirst();
        assert current.gap() == 1 && current.target().item().equals(ResourceLocation.parse("minecraft:stone"));
        var cards = new PackCoachGap.Cards();
        var card = cards.remember(current);
        String suffix = " ftbquests:ca11 " + card.token();
        var pantry = "/craftai coach pantry" + suffix;
        var me = "/craftai coach me" + suffix;
        assert links(cards.options(current, true)).equals(List.of(pantry, me));
        assert links(cards.options(current, false)).equals(List.of(pantry));
        assert cards.match(current, UUID.randomUUID()) == null;
        assert card.stillNeeded(read(book, team, bag), 1);
        assert team.getProgress(step) == 1 && held.getCount() == 2;

        held.setCount(1);
        var changed = read(book, team, bag);
        assert cards.match(changed.getFirst(), card.token()) == card && changed.getFirst().gap() == 2;
        assert !card.stillNeeded(changed, 1) && card.stillNeeded(changed, 2);
        held.setCount(3);
        var enough = read(book, team, bag).getFirst();
        assert enough.gap() == 0 && cards.options(enough, true) == null && !card.stillNeeded(List.of(enough), 1);
        held.setCount(2);
        var other = new TeamData(UUID.randomUUID(), book);
        other.setProgress(step, 1);
        var different = read(book, other, bag);
        assert different.getFirst().gap() == 1 && cards.match(different.getFirst(), card.token()) == null;
        assert !card.stillNeeded(different, 1);
        team.setLocked(true);
        assert !card.stillNeeded(read(book, team, bag), 1);
        team.setLocked(false);
        step.setConsumeItems(Tristate.FALSE);
        assert !card.matches(read(book, team, bag).getFirst());
        step.setConsumeItems(Tristate.TRUE);
        step.setStackAndCount(new ItemStack(Items.STONE), 5);
        assert !card.matches(read(book, team, bag).getFirst());
        step.setStackAndCount(new ItemStack(Items.COBBLESTONE), 4);
        assert !card.matches(read(book, team, bag).getFirst());
        var named = new ItemStack(Items.STONE);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("special"));
        step.setStackAndCount(named, 4);
        var variant = read(book, team, bag).getFirst();
        assert variant.target() == null && !card.matches(variant) && links(cards.options(variant, true)).isEmpty();
        for (String mode : List.of("strict", "fuzzy")) {
            var config = new CompoundTag();
            config.putString("match_components", mode);
            step.readData(config, RegistryAccess.EMPTY);
            step.setStackAndCount(new ItemStack(Items.STONE), 4);
            assert read(book, team, bag).getFirst().target() == null;
        }
        q.removeTask(step);
        var replacement = new ItemTask(0xCA12, q).setStackAndCount(new ItemStack(Items.STONE), 4);
        replacement.setConsumeItems(Tristate.TRUE);
        q.addTask(replacement);
        book.refreshIDMap();
        var swapped = read(book, team, bag);
        assert swapped.getFirst().gap() == 1 && !card.stillNeeded(swapped, 1);
        assert cards.match(swapped.getFirst(), card.token()) == null;
        var next = cards.remember(swapped.getFirst());
        assert !next.token().equals(card.token());
        var hidden = new CompoundTag();
        hidden.putBoolean("invisible", true);
        q.readData(hidden, RegistryAccess.EMPTY);
        assert !next.stillNeeded(read(book, team, bag), 1);
        q.readData(new CompoundTag(), RegistryAccess.EMPTY);
        var fresh = new TeamData(UUID.randomUUID(), book);
        replacement.setStackAndCount(new ItemStack(Items.STONE), 1);
        var unnumbered = read(book, fresh, List.of()).getFirst();
        assert unnumbered.gap() == -1 && cards.options(unnumbered, true) == null;
        var hiddenCount = snapshot(book, fresh, Set.of("000000000000CA11")).entries().get("000000000000CA11");
        assert hiddenCount.equals(new GrowthQuests.Entry("000000000000CA11", "minecraft:stone", "ready", -1, -1));
        for (int n : List.of(256, 257, 4096, 4097)) {
            replacement.setStackAndCount(new ItemStack(Items.STONE), n);
            var route = read(book, fresh, List.of()).getFirst();
            var actions = links(cards.options(route, true));
            assert actions.stream().anyMatch(s -> s.startsWith("/craftai coach pantry ")) == (n <= 256);
            assert actions.stream().anyMatch(s -> s.startsWith("/craftai coach me ")) == (n <= 4096);
            assert links(cards.options(route, false)).isEmpty() == (n > 256);
        }
    }

    private static List<String> links(Component options) {
        var wire = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, options).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, wire).getOrThrow();
        var body = (TranslatableContents) decoded.getContents();
        if (!body.getKey().equals("craftai.command.coach.gap.recheck")) return List.of();
        var actions = (Component) body.getArgs()[0];
        return actions.getSiblings().stream().map(c -> c.getStyle().getClickEvent())
                .filter(java.util.Objects::nonNull).map(click -> {
                    assert click.getAction() == ClickEvent.Action.RUN_COMMAND;
                    return click.getValue();
                }).toList();
    }

    private static List<PackCoach.Route> read(ClientQuestFile file, TeamData team, List<ItemStack> bag) throws Exception {
        return new PackCoachFtb(file, team, bag, "zh_cn", RegistryAccess.EMPTY).routes();
    }

    private static void title(ClientQuestFile file, QuestObjectBase entry, String value) {
        file.getTranslationManager().addTranslation(entry, "en_us", TranslationKey.TITLE, value);
    }

    private static Quest check(Chapter page, long id) {
        var q = new Quest(id, page);
        page.addQuest(q);
        q.addTask(new CheckmarkTask(id + 1, q));
        return q;
    }
}
