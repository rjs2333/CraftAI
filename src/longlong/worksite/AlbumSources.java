package longlong.worksite;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.JournalMemory.Rules;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import static longlong.worksite.Album.*;
import static longlong.worksite.WorkshopCommands.message;

/** One bounded read of the owner's existing books. No block lookups, player chat, sealed letters or other players. */
final class AlbumSources {
    private final LinkedHashMap<String, Source> live = new LinkedHashMap<>();
    private final Set<String> unavailable = new HashSet<>();

    static AlbumSources read(ServerPlayer owner) {
        var sources = new AlbumSources();
        boolean inventory = WorkshopConfig.enabled(Feature.INVENTORY);
        if (inventory) sources.shop(ShopBook.existing(owner));
        else sources.unavailable.add("S");
        sources.journey(JourneyBook.get(owner, false));
        // Match the original ledger's read gate. No station access or standing authority is needed to read a receipt.
        if (inventory) sources.base(BaseBook.find(owner));
        else sources.unavailable.add("B");
        if (inventory && WorkshopConfig.enabled(Feature.MACHINES) && WorkshopConfig.enabled(Feature.RECIPES))
            sources.factory(FactoryChallengeBook.existing(owner), WorkshopConfig.enabled(Feature.COOPERATION));
        else sources.unavailable.add("F");
        sources.wishes(WishBook.get(owner, false), owner.serverLevel().dimension().location().toString());
        return sources;
    }

    private void add(String code, Object evidence, Kind kind, String scene, long day, Component label, Component detail) {
        live.put(code, new Source(Ref.of(code, evidence), kind, scene, day, label, detail));
    }

    void shop(ShopBook shop) {
        if (shop == null || shop.opening() == null) return;
        var sale = shop.opening();
        add("S1", sale, Kind.FACT, "opening", sale.day(), text("opening"), ShopCommands.firstLine(sale));
    }

    void base(BaseBook book) {
        if (book == null) return;
        for (var r : book.memories()) {
            if (r.number() < 1 || r.day() < 1 || r.quantity() < 1 || !Policy.registryId(r.item())) continue;
            var item = ShopCommands.itemName(r.item());
            Component detail;
            String key = "base.receipt." + r.action();
            switch (r.action()) {
                case "trade" -> {
                    if (r.earned() < 1 || !Policy.registryId(r.witness())) continue;
                    var job = ResourceLocation.parse(r.witness());
                    var buyer = job.getNamespace().equals("minecraft")
                            ? Component.translatable("entity.minecraft.villager." + job.getPath())
                            : Component.translatable("entity.minecraft.villager");
                    detail = message(key, r.number(), r.day(), buyer, item, r.quantity(), r.earned());
                }
                case "lamp", "torches", "inspect" -> {
                    if (!r.item().equals("minecraft:torch") || r.action().equals("inspect") && r.quantity() != 3
                            || r.action().equals("lamp") && r.quantity() != 1) continue;
                    detail = message(key, r.number(), r.day(), item, r.quantity());
                }
                case "made", "buffer", "arch", "counter" -> detail = message(key, r.number(), r.day(), item, r.quantity());
                default -> { continue; }
            }
            add("B" + r.number(), r, Kind.FACT, r.action(), r.day(), text(r.action()), detail);
        }
    }

    void journey(JourneyBook journal) {
        if (journal == null) return;
        if (!journal.readable()) {
            unavailable.add("J");
            unavailable.add("R");
            return;
        }
        var trip = journal.journal();
        if (trip != null) {
            var theme = message("journey.theme." + trip.theme().name().toLowerCase(Locale.ROOT));
            add("J1", trip, Kind.FACT, "trip", 0, theme, text("return", trip.stops().size()));
        }
        for (var page : journal.pages()) {
            // The player confirmed a story, not its truth. A sealed letter is a separate capability.
            String story = page.story();
            if (story.codePointCount(0, story.length()) > 36) story = story.substring(0, story.offsetByCodePoints(0, 36)) + "…";
            add("R" + page.id(), List.of(page.site(), page.original(), page.story()), Kind.PLAYER_REPORT, "report",
                    0, text("report", page.id()), text("excerpt", story));
        }
    }

    void factory(FactoryChallengeBook book, boolean energy) {
        if (!energy) unavailable.add("F2");
        if (book == null) return;
        if (book.sprint > 0)
            add("F1", book.sprint, Kind.FACT, "sprint", 0, message("factory.title.sprint"),
                    message("factory.best.sprint", String.format(Locale.ROOT, "%.2f", book.sprint / 20.0)));
        if (energy && book.energy > 0)
            add("F2", book.energy, Kind.FACT, "energy", 0, message("factory.title.energy"),
                    message("factory.best.energy", book.energy));
    }

    void wishes(WishBook book, String dimension) {
        if (book == null) return;
        for (var idea : WishBook.Idea.values()) {
            var entry = book.entry(idea);
            if (entry == null || entry.place() != null && !dimension.equals(entry.place().dimension())) continue;
            var kind = switch (entry.state()) {
                case PROPOSED -> Kind.BELIEF;
                case ACCEPTED -> Kind.PROMISE;
                case DONE -> Kind.FACT;
                case DECLINED, LATER -> null;
            };
            if (kind == null) continue;
            var name = message("wish.name." + idea.key());
            Component detail = switch (kind) {
                case BELIEF -> message("wish.reason." + idea.key());
                case PROMISE -> text("promised", name);
                case FACT -> text("fulfilled", name, entry.day());
                default -> throw new IllegalStateException();
            };
            add("W" + (idea.ordinal() + 1), List.of(idea, entry), kind, "wish", entry.day(), name, detail);
        }
    }

    private boolean missing(Ref ref) {
        if (unavailable.contains(ref.code()) || unavailable.contains(ref.code().substring(0, 1))) return false;
        var source = live.get(ref.code());
        return source == null || !ref.equals(source.ref());
    }

    private static Source place(Ref ref, long day, String status) {
        return new Source(ref, Kind.FACT, "place", day, text("place"), text(status));
    }

    View view(AlbumBook book, BlockPos standing, long now) {
        return view(book, standing, now, Rules.DEFAULT, false, false, 0);
    }

    View view(AlbumBook book, BlockPos standing, long now, Rules rules, boolean manual,
              boolean reveal, int explicitPage) {
        var here = standing == null ? null : Page.candidate(place(AlbumBook.here(standing), 0, "standing"));
        var pages = new ArrayList<Page>();
        var used = new HashSet<Ref>();
        boolean hasHidden = false, showingHidden = false;
        String notice = "";
        if (book != null) {
            // Validate against the entire evidence set first. A preference is never missing evidence.
            if (book.retire(now, this::missing)) notice = "retired";
            for (var e : book.entries().reversed()) {
                boolean at = e.place() != null && e.place().equals(standing);
                var source = e.place() == null ? live.get(e.ref().code())
                        : place(e.ref(), e.day(), at ? "revisited" : "recorded");
                if (source == null) {
                    notice = "partial";
                    continue;
                }
                used.add(e.ref());
                if (!rules.shown().contains(Topic.of(source))) {
                    hasHidden = true;
                    if (!reveal && e.id() != explicitPage) {
                        // The same shortcut is shown on every block; an explicit revisit resolves this one.
                        if (at) here = null;
                        continue;
                    }
                    showingHidden = true;
                }
                var page = new Page(e.id(), source, e.title(), e.day(), e.tick(), e.until(), e.photo());
                pages.add(page);
                if (at) here = page;
            }
        }
        var choices = live.values().stream().filter(s -> !used.contains(s.ref()))
                .filter(s -> rules.automatic().contains(Topic.of(s)) != manual)
                .map(Page::candidate).toList();
        var shelves = new Shelves(manual, reveal || showingHidden, !rules.automatic().equals(Rules.DEFAULT.automatic()),
                hasHidden, !reveal && !rules.shown().contains(Topic.HERE));
        return new View(List.copyOf(pages), choices, here, 0, notice, shelves);
    }
}
