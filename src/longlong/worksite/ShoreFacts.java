package longlong.worksite;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import longlong.worksite.JournalMemory.Topic;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Items;

/** Project the owner's current evidence, never a second event log. Day zero means undated. */
final class ShoreFacts {
    private final ServerPlayer p;
    private final StarBook.Data data;
    private final UUID companion;
    private final Set<Topic> visible;
    private final List<Memory> memories = new ArrayList<>();

    static List<Memory> read(ServerPlayer p, StarBook b, UUID companion) {
        if (!StarEvents.local(p) || b == null || b != StarBook.get(p, false)) return List.of();
        if (companion != null) {
            var selected = DesktopConnectionPreferences.find(p.serverLevel().getServer(), p.getUUID());
            if (selected == null || !selected.matches(p.getUUID(), companion, p.level().dimension().location().toString()))
                return List.of();
        }
        return new ShoreFacts(p, b.data, companion).collect();
    }

    private ShoreFacts(ServerPlayer p, StarBook.Data data, UUID companion) {
        this.p = p;
        this.data = data;
        this.companion = companion;
        // The same projection is available to the paired studio. Never use explicit reveal here.
        this.visible = JournalMemory.rules(p).mentioned();
    }

    private List<Memory> collect() {
        if (companion != null)
            add("meet", "meet", data.firstPairing.getOrDefault(companion, 0L),
                    "从这里开始同行", "你在这本手账里选了我做搭档。");
        if (!data.silent) {
            firsts();
            chapters();
            dream();
            progress();
        }
        originals();
        shop();
        relay();
        skills();
        return List.copyOf(memories);
    }

    private void add(String id, String kind, long day, String title, String story) {
        memories.add(new Memory(id, kind, day, title, story, null));
    }

    // As with album pages, a reused slot is not a stable reference. Do not expose coordinates or UUIDs.
    static String revision(String code, Object evidence) {
        return code + ":" + Album.Ref.of(code, evidence).revision();
    }

    private void firsts() {
        for (var key : StarJournal.shareable(p, data)) {
            if (data.retired.contains(key)) continue;
            var row = data.firsts.get(key);
            String kind = switch (key) {
                case "village", "log", "emerald", "nether", "end", "dragon", "machine", "line", "steel", "star" -> key;
                case "steel_made" -> "steel";
                case "star_altar", "star_craft" -> "story";
                case "infuser", "infuser_craft", "infuser_placed", "factory" -> "machine";
                default -> "story";
            };
            String detail = switch (key) {
                case "village" -> "我悄悄回头看了一眼。等我们有了自己的家，还会不会认得来时的路？";
                case "log" -> "背包里有了第一根原木。以后盖家的时候，会不会用上它？";
                case "emerald" -> "背包里多了一颗绿宝石。那抹绿，刚好够记一页。";
                case "table" -> "亲手拼好了工作台。往后有好些东西，可以从这里做起了。";
                case "nether" -> "走过传送门，脚下已经是下界。";
                case "end" -> "我们把踏进末地的这一天，夹在了手账里。";
                case "dragon" -> "末地的这一战，你击败了末影龙。";
                case "machine" -> "守着" + item(row.item()) + "，等到了这一批成品。";
                case "factory" -> "工厂挑战第一次过关，手账里多了一笔实绩。";
                case "line" -> "两道工序接上了。成品箱连续收到了两批" + item(row.item()) + "。";
                case "infuser" -> "背包里添了一台冶金灌注机。";
                case "infuser_craft" -> "冶金灌注机，是你亲手合出来的。";
                case "infuser_placed" -> "你给冶金灌注机挑了位置，把它放了下来。";
                case "steel" -> "背包里添了钢锭。这一页记下的是拿到它的那一刻。";
                case "steel_made" -> "这回，我们见证了钢锭做出来的那一刻。";
                case "star" -> "你终于拿到 ATM 之星啦。要不要回最初的村庄，一起拍张毕业照？";
                case "star_altar" -> "守到这一炉走完，出料时见到了 ATM 之星。";
                case "star_craft" -> "你亲手合出了 ATM 之星。";
                default -> "";
            };
            if (!detail.isEmpty()) add("first:" + key, kind, row.day(), StarJournal.text("first." + key).getString(), detail);
        }
    }

    private static String item(String id) {
        return StarJournal.item(id).getString();
    }

    // Keep in step with StarJournal.mentioned. Its public history summary only returns eight titles.
    private boolean mentioned(String theme) {
        return switch (theme) {
            case "shop" -> visible.contains(Topic.FIRST) && visible.contains(Topic.STOCK);
            case "wish" -> visible.contains(Topic.WISH);
            case "relay" -> visible.contains(Topic.BUILD);
            case "hunt" -> visible.contains(Topic.NOTE);
            case "trip" -> visible.contains(Topic.TRIP);
            case "factory", "skill" -> visible.contains(Topic.FACTORY);
            default -> visible.containsAll(Set.of(Topic.WISH, Topic.FIRST, Topic.BUILD, Topic.FACTORY, Topic.TRIP, Topic.NOTE));
        };
    }

    private void chapters() {
        for (var row : data.history) {
            var card = StarTrail.card(data, row.id());
            if (card == null || !mentioned(card.theme())) continue;
            var draft = data.drafts.get(row.id());
            if (draft != null && (companion == null || !companion.equals(draft.author()))) continue;
            String story = switch (row.id()) {
                case "cross.home" -> "走出三十二格，又带着 ATM 之星回到起点。相册新添了一页，我们约好的结局也到了。";
                case "cross.loop" -> "两次见证出星，又带着两颗星，收下了新的一页相册。";
                case "factory.catch" -> "经历过堵料，这条线终于连着交了两批货。";
                default -> "第 " + row.number() + " 幕落幕了。那时的约定是：「"
                        + (draft == null ? StarJournal.text("card." + row.id() + ".body").getString()
                        : draft.body()) + "」";
            };
            if (!row.ending().isEmpty())
                story += "还选了一个结尾：" + StarJournal.text("ending." + row.ending()).getString() + "。";
            add("act:" + row.number(), chapterKind(card), row.day(), StarJournal.title(data, row.id()).getString(), story);
        }
    }

    private static String chapterKind(StarDeck.Card card) {
        return switch (card.id()) {
            case "cross.home" -> "perfect";
            case "cross.star", "cross.ignite", "cross.loop" -> "story";
            case "cross.steel", "cross.steelhome" -> "steel";
            case "cross.dragon", "cross.back" -> "dragon";
            case "cross.lights", "shop.hand", "shop.post" -> "lights";
            case "cross.machine", "cross.osmium" -> "machine";
            case "cross.ferry", "cross.raw" -> "travel";
            case "factory.line", "factory.catch" -> "line";
            case "trip.nether", "trip.ember" -> "nether";
            case "wish.planter", "wish.wildflower", "wish.grove", "relay.garden", "hunt.roots" -> "garden";
            case "shop.emerald", "shop.new_goods", "shop.neighbors", "shop.rounds", "shop.appointment",
                    "shop.shift", "shop.partners", "shop.market" -> "sale";
            default -> switch (card.theme()) {
                case "shop", "relay", "skill" -> card.theme();
                case "wish" -> "dream";
                case "trip", "hunt" -> "travel";
                case "factory" -> "machine";
                default -> "story";
            };
        };
    }

    private void dream() {
        var d = data.dream;
        if (!StarDreams.mayMention(p, d) || d.idea.isEmpty()) return;
        String title = StarJournal.text("dream." + d.idea).getString();
        String key = d.idea + ":" + d.introduced;
        add("dream:" + key, "dream", d.introduced, title, StarJournal.text("dream.line." + d.idea).getString());
        if (d.state.equals("done")) {
            var home = List.of(key, d.site, d.fulfilled);
            add(revision("home", home), "home", d.fulfilled, d.name, StarJournal.text("dream.home." + d.idea).getString());
            if (d.idea.equals("garden"))
                add(revision("garden", home), "garden", d.fulfilled, "窗边的小花园", "选这处家时，身旁就有好几株花。");
        }
    }

    // Only historical evidence can fill gaps in pre-Star saves. Current inventory, nearby blocks,
    // unlocked quests and dimension alone do not establish an acquisition or a completion.
    private void progress() {
        if (visible.contains(Topic.TRIP)) {
            legacy("nether", "story/enter_the_nether", "去过下界");
            legacy("end", "story/enter_the_end", "去过末地");
            legacy("dragon", "end/kill_dragon", "击败末影龙");
        }
        if (!visible.contains(Topic.FACTORY)) return;
        if (!recorded("table") && p.getStats().getValue(Stats.ITEM_CRAFTED, Items.CRAFTING_TABLE) > 0)
            add("stat:table", "story", 0, "亲手做过工作台", "合成记录里，有你亲手做的工作台。");
        if (StarProgress.done(p, "story/smelt_iron"))
            add("adv:iron", "story", 0, "铁锭到手", "原版进度记下了你获得铁锭的那一步。");
        if (StarProgress.done(p, "story/mine_diamond"))
            add("adv:diamond", "story", 0, "一抹钻石蓝", "原版进度记下了你获得钻石的那一步。");
        var quests = GrowthQuests.read(p, Set.copyOf(StarProgress.ATM));
        if (!quests.state().equals("ready")) return;
        for (String id : StarProgress.ATM) {
            var q = quests.entries().get(id);
            if (!StarProgress.matches(id, q) || !q.status().equals("done")) continue;
            String route = switch (id) {
                case StarProgress.STEAM -> "蒸汽时代";
                case StarProgress.IE -> "沉浸工程";
                case StarProgress.STEEL -> "通用机械";
                case StarProgress.STAR -> "星辰";
                case StarProgress.AUTOMATION -> "自动化";
                default -> "队伍";
            };
            add(revision("team", List.of(quests.team(), id)), "story", 0, route + "任务 · " + item(q.item()),
                    "这是当前队伍一起走过的进度，任务书上已经打了勾。");
        }
    }

    private boolean recorded(String key) {
        return data.firsts.containsKey(key) || data.retired.contains(key);
    }

    private void legacy(String key, String advancement, String title) {
        if (!recorded(key) && StarProgress.done(p, advancement))
            add("adv:" + key, key, 0, title, "这一步记在原版进度里，没留下那天的日子。");
    }

    /** Ask the album for all live originals, without opening a real album or retiring its pages. */
    private void originals() {
        long now = p.serverLevel().getGameTime();
        var candidates = AlbumSources.read(p).view(null, null, now).choices();
        Map<Album.Ref, Album.Source> sources = new HashMap<>();
        for (var candidate : candidates) {
            var s = candidate.source();
            if (!visible.contains(Topic.of(s))) continue;
            sources.put(s.ref(), s);
            String code = s.ref().code();
            String kind = switch (s.scene()) {
                case "opening", "trade" -> "sale";
                case "made", "buffer", "arch", "counter" -> "shop";
                case "lamp", "torches", "inspect" -> "lights";
                case "trip", "report" -> "travel";
                case "energy", "sprint" -> "machine";
                case "wish" -> "dream";
                default -> "story";
            };
            // A note is evidence of writing, not proof of the story. Its excerpt is private.
            String detail = s.kind() == Album.Kind.PLAYER_REPORT
                    ? "你在这里留了一页手记。故事还在原来的那一页。" : s.detail().getString();
            add("source:" + code + ":" + s.ref().revision(), kind, s.day(), s.label().getString(), detail);
        }

        var album = AlbumBook.get(p, false);
        if (album == null || !album.readable()) return;
        String dimension = p.level().dimension().location().toString();
        for (var entry : album.entries()) {
            if (entry.until() > 0 && now >= entry.until()) continue;
            String detail;
            if (entry.place() != null) {
                if (!visible.contains(Topic.HERE)) continue;
                detail = entry.photo() == null ? "我们给脚下的地方留了个名字。" : "在这里，我们收下了一张现场照。";
            } else {
                var source = sources.get(entry.ref());
                if (source == null) continue;
                detail = "那天收进相册的，是一页" + source.kind().label + "。";
            }
            // The date belongs to the act of saving, not the event depicted. Never send pixels or captions.
            add(revision("album", List.of(dimension, entry.id())), "photo", entry.day(), "相册 · A" + entry.id(), detail);
        }
    }

    private void shop() {
        if (!WorkshopConfig.enabled(Feature.INVENTORY)) return;
        var book = ShopBook.existing(p);
        if (book != null && visible.contains(Topic.STOCK)) {
            if (!book.itemId().isEmpty()) {
                var totals = book.totals(null);
                String summary = "小店的账上，记着" + item(book.itemId()) + "。";
                if (totals.sales() > 0) summary += "卖了 " + totals.sales() + " 单，换回 " + totals.earned() + " 颗绿宝石。";
                if (book.visits() > 0) summary += "熟客应邀来过 " + book.visits() + " 次。";
                add("shop:" + book.itemId(), "shop", 0, "小店的账本", summary);
            }
            if (book.opening() == null && book.hasSale() && visible.contains(Topic.FIRST))
                add("sale:legacy", "sale", 0, "小店做成过生意", "旧账里有成交记录，没写哪一单是第一单。");
        }
        var base = BaseBook.find(p);
        if (base != null && base.grant != null && base.till != null && visible.contains(Topic.STOCK))
            add(revision("counter", base.grant), "shop", 0, "守店的柜台",
                    "货箱和钱箱都登记好了。守店时，这里卖的是" + item(base.product) + "。");
        if (!visible.contains(Topic.BUILD) || !BaseOperations.allowed(p) || !WorkshopConfig.enabled(Feature.MACHINES)) return;
        var orders = CommissionBook.get(p, false);
        if (orders != null && orders.readable()) {
            for (var n : orders.notes())
                add("order:" + n.id(), "lights", n.day(), "点灯之约",
                        n.byHand() ? "那段村路验收好了。我们当面交了这份委托。" : "那段村路验收好了。我们在约好的地方留下了验收单。");
        }
        var story = StoryBook.get(p, false);
        if (story == null || story.act != StoryBook.Act.DONE) return;
        long day = 0;
        if (base != null) {
            for (var r : base.memories())
                if (r.number() == story.inspection && r.action().equals("inspect")) day = r.day();
        }
        add("lights:" + story.inspection, "lights", day, "归途的三盏灯", "三幕故事走到了最后。验路那天，回家的路上三盏灯都亮了。");
    }

    private void relay() {
        if (!visible.contains(Topic.BUILD) || !WorkshopConfig.enabled(Feature.COOPERATION)
                || !p.mayBuild() || p.serverLevel().isDebug()) return;
        // Work numbers move on every insertion. Count identical works from the oldest end.
        Map<BuildRelayBook.Entry, Integer> copies = new HashMap<>();
        for (int n = BuildRelayBook.KEEP; n >= 1; n--) {
            var entry = BuildRelayBook.read(p, n);
            if (entry == null) continue;
            var work = entry.work();
            int copy = copies.merge(entry, 1, Integer::sum);
            int followed = work.turns().stream().mapToInt(BuildRelayGame.Turn::followed).sum();
            String detail = followed > 0 ? "照着商量好的样子，你亲手搭了 " + followed + " 块。"
                    : "你搭一手，我接一手。作品册里，又多了一页。";
            add(revision("relay:" + work.guess(), entry) + ":" + copy, "relay", 0,
                    "接龙作品 · " + work.turns().size() + " 轮", detail);
        }
    }

    private void skills() {
        if (!visible.contains(Topic.FACTORY)) return;
        for (var note : data.skills.values()) {
            if (companion != null && companion.equals(note.author()))
                add(revision("skill", note), "skill", note.day(), note.description(), "这一页记的是写下来的做法，留着下次动手时翻。");
        }
        if (!WorkshopConfig.enabled(Feature.MACHINES)) return;
        var notebook = SkillNotebookData.peek(p);
        if (notebook != null) {
            for (var page : notebook.pages()) {
                String task = page.task().zh;
                String title = item(page.demo().face().block()) + " · " + task;
                String detail = page.evidence().fromCard() ? "这页做法来自技能卡。" : "这一页，记下了你示范的那一面。";
                if (page.evidence().demonstrated()) detail += "示范这一炉交出了成品。";
                if (page.verified()) detail += "换了工位、换了方向，也经得起复验。";
                else if (page.rotated()) detail += "还在另一朝向核对过。";
                add(revision("demo", List.of(page.number(), page.task(), page.demo())), "skill", 0, title, detail);
            }
        }
        if (!StarLab.enabled(p)) return;
        for (var row : data.lessons.values()) {
            if (!StarLab.valid(p, row)) continue;
            String title = item(row.block()) + " · " + item(row.output());
            String detail = item(row.input()) + "送进去，一批出来 " + row.yield() + " 个" + item(row.output())
                    + "。这条配方做成了 " + row.batches() + " 批。";
            if (row.rotated()) detail += "换了台机器，换个朝向，也做成了。";
            add(revision("batch", List.of(row.block(), row.recipe(), row.signature(), row.first())),
                    "machine", row.day(), title, detail);
        }
    }
}
