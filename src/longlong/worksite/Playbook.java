package longlong.worksite;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** A local snapshot taken when the owner opens the guide. Does not inspect a chest, machine or any entities. */
public record Playbook(MinecraftServer server, UUID owner, boolean firstSale, boolean memory, boolean newWish, String wishCommand,
                       List<String> ongoing, Map<String, Component> notes) {
    private static Component note(String key, Object... args) {
        return Component.translatableEscape("ourscraft.book.note." + key, args);
    }

    // The guide and the companion both put time-sensitive activities ahead of longer-term plans.
    private static List<String> ongoing(ServerPlayer owner, WishBook wishes) {
        var pages = new ArrayList<String>();
        boolean cooperation = WorkshopConfig.enabled(Feature.COOPERATION);
        if (WorkshopConfig.enabled(Feature.INVENTORY)) {
            if (cooperation && ShopVisits.inProgress(owner)) pages.add("shop");
            if (FactoryChallenge.inProgress(owner)) pages.add("factory");
        }
        if (cooperation && BuildRelay.inProgress(owner)) pages.add("relay");
        if (Journey.inProgress(owner)) pages.add(Journey.travelling(owner) ? "trip" : "hunt");
        if (wishes != null && wishes.pending() != null) pages.add("wish");
        return List.copyOf(pages);
    }

    /** Answer an explicit "what shall we play?" with one next step, without starting or changing a round. */
    static String tonight(ServerPlayer owner) {
        if (!owner.isAlive() || owner.isSpectator() || !WorkshopConfig.enabled(Feature.LEARNING)) return "";
        var wishes = WishBook.get(owner, false);
        var pages = ongoing(owner, wishes);
        if (!pages.isEmpty()) {
            return switch (pages.getFirst()) {
                case "shop" -> ShopVisits.summary(owner);
                case "factory" -> FactoryChallenge.summary(owner);
                case "relay" -> BuildRelay.summary(owner);
                case "trip", "hunt" -> Journey.summary(owner);
                case "wish" -> Wishes.summary(owner);
                default -> throw new IllegalStateException("Unknown activity");
            };
        }
        if (BaseOperations.allowed(owner) && WorkshopConfig.enabled(Feature.MACHINES)) {
            var story = StoryBook.get(owner, false);
            if (story != null && story.active() && !story.paused)
                return Story.summary(owner) + " 翻开手账「故事与纪念」，点「进入故事」接上这一幕。";
            var shop = BaseBook.find(owner);
            if (shop != null && shop.open && !shop.inspected && shop.lamps() == 3)
                return "三支火把都插好了。走到路中间，在手账「守店安排」点「一起验路」，看看整条路是不是都亮了。";
            if (shop != null && shop.open && shop.pending())
                return "补货单还差 " + (shop.requested - shop.delivered) + " 件。打开手账「守店安排」，点「查看约定」看看还缺什么。";
        }
        String continuation = StarJournal.tonight(owner);
        if (!continuation.isEmpty()) return continuation;
        var shop = WorkshopConfig.enabled(Feature.INVENTORY) ? ShopBook.existing(owner) : null;
        if (shop != null && shop.hasSale()) {
            if (wishes == null || wishes.entry(WishBook.Idea.FRAME) == null)
                return "我们做成第一单了！我想在店门口挂一颗绿宝石。愿意听听吗？在手账「故事与纪念」点「听听愿望」吧。";
            if (WorkshopConfig.enabled(Feature.COOPERATION) && shop.totals(null).sales() > 0
                    && ShopBook.active(owner) != null && shop.visits() == 0)
                return "店里有熟客了，今晚给他留条小路吧！备好货，对准货箱 4 格内的空地，在「合伙开店」点「邀熟客」。";
        }
        if (Journey.hasMemory(owner))
            return "今晚我出题，你带路？我们留过手记了。离旧址远一点，在「今晚玩什么」里打开「记忆寻宝」，点「出道题」猜猜是哪儿。";
        if (owner.isCreative() && WorkshopConfig.enabled(Feature.COOPERATION))
            return "来玩建筑接龙吧！对准 9×9 空地正中的地面，在「建筑接龙」点「开一局盲猜」。谜底可以写车站。你先搭几块，别告诉我答案。";
        return "今天去找个能看见家的高处吧。打开手账「今晚玩什么」，在「异世界旅行社」点「挑一趟登高短线」。我帮你记回来的路。";
    }

    static Playbook read(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        if (!owner.isAlive() || owner.isSpectator() || !WorkshopConfig.enabled(Feature.LEARNING))
            return new Playbook(server, owner.getUUID(), false, false, false, "wish", List.of(), Map.of("all", note("disabled")));

        var notes = new HashMap<String, Component>();
        var wishes = WishBook.get(owner, false);
        var pages = ongoing(owner, wishes);
        boolean sale = false;
        if (WorkshopConfig.enabled(Feature.INVENTORY)) {
            var shop = ShopBook.existing(owner);
            if (shop != null && !shop.itemId().isEmpty()) {
                var totals = shop.totals(null);
                notes.put("shop", note("sales", ShopCommands.itemName(shop.itemId()), totals.sales(), totals.earned()));
                sale = shop.hasSale();
            }
            var best = FactoryChallengeBook.existing(owner);
            if (best != null && best.sprint > 0)
                notes.put("factory", note("best", String.format(java.util.Locale.ROOT, "%.2f", best.sprint / 20.0)));
        } else {
            notes.put("shop", note("inventory"));
            notes.put("factory", note("inventory"));
        }
        boolean firstSale = sale && !pages.contains("wish") && (wishes == null || wishes.entry(WishBook.Idea.FRAME) == null);
        if (firstSale) notes.put("wish", note("frame"));
        else if (wishes != null && (pages.contains("wish") || wishes.current() != null)) {
            var idea = pages.contains("wish") ? wishes.pending() : wishes.current();
            notes.put("wish", note("wish", WorkshopCommands.message("wish.name." + idea.key()),
                    WorkshopCommands.message("wish.state." + wishes.entry(idea).state().key())));
        }
        if (WorkshopConfig.enabled(Feature.COOPERATION)) {
            var work = BuildRelayBook.read(owner, 1);
            if (work != null) notes.put("relay", note("work", work.work().title(), work.work().turns().size()));
        } else notes.put("relay", note("cooperation"));
        if (WorkshopConfig.enabled(Feature.MACHINES)) {
            var skills = SkillNotebookData.peek(owner);
            if (skills != null && !skills.pages().isEmpty()) notes.put("skill", note("pages", skills.pages().size()));
        } else notes.put("skill", note("machines"));
        var journey = JourneyBook.get(owner, false);
        boolean memory = journey != null && journey.readable() && journey.size() > 0;
        if (memory) notes.put("hunt", note("clues", journey.size()));
        if (journey != null && journey.readable() && journey.journal() != null)
            notes.put("trip", note("stops", journey.journal().stops().size()));
        boolean newWish = wishes == null || wishes.suggest(sale, memory) != null;
        return new Playbook(server, owner.getUUID(), firstSale, memory, newWish,
                wishes == null ? "wish" : wishes.resumeCommand(), pages, Map.copyOf(notes));
    }
}
