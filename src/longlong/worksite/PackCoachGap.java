package longlong.worksite;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.PackCoach.Route;
import static longlong.worksite.PackCoach.link;
import static longlong.worksite.WorkshopCommands.message;

/** A click identifies an observed step, never a client-provided amount or item. */
final class PackCoachGap {
    private PackCoachGap() {}

    // FTB Task has a final parent quest. Reusing the ID after a reload is not the same step.
    record Target(UUID team, WeakReference<Object> step, ResourceLocation item, long total,
                  boolean consumes, boolean inBook) {
        boolean same(Target other) {
            var current = step.get();
            return current != null && other != null && current == other.step.get() && team.equals(other.team)
                    && item.equals(other.item) && total == other.total && consumes == other.consumes && inBook == other.inBook;
        }
    }

    record Card(UUID token, ResourceLocation route, Target target) {
        boolean matches(Route now) {
            return now != null && route.equals(now.id()) && target.same(now.target());
        }

        boolean stillNeeded(List<Route> routes, int count) {
            return routes != null && routes.stream().anyMatch(r -> matches(r) && r.gap() == count);
        }
    }

    // Server-thread only. Values retain neither the player/world nor a cached inventory or shortfall.
    private static final Map<ServerPlayer, Cards> OPEN = new WeakHashMap<>();

    static final class Cards {
        private final LinkedHashMap<ResourceLocation, Card> recent = new LinkedHashMap<>();

        Card remember(Route route) {
            var card = recent.remove(route.id());
            if (card == null || !card.matches(route)) card = new Card(UUID.randomUUID(), route.id(), route.target());
            recent.put(route.id(), card);
            if (recent.size() > PackCoach.LIMIT) recent.pollFirstEntry();
            return card;
        }

        Card match(Route now, UUID token) {
            var card = recent.get(now.id());
            return card != null && card.token().equals(token) && card.matches(now) ? card : null;
        }

        Component options(Route route, boolean me) {
            if (route.gap() <= 0) return null;
            if (route.target() == null) return message("coach.gap.variant");
            int limit = me ? Checkup.MAX_QUOTE : Pantry.MAX_COUNT;
            if (route.gap() > limit) return message("coach.gap.limit", limit);
            return links(remember(route), route.gap(), me);
        }
    }

    static Component options(CommandSourceStack source, Route route) {
        if (route.gap() <= 0) return null;
        if (!Pantry.allowed(source, true)) return message("coach.gap.disabled");
        var owner = source.getPlayer();
        return OPEN.computeIfAbsent(owner, p -> new Cards()).options(route, Checkup.canQuote(owner));
    }

    private static Component links(Card card, long gap, boolean me) {
        var suffix = " " + card.route() + " " + card.token();
        var actions = Component.empty();
        if (gap <= Pantry.MAX_COUNT) actions.append(link(message("coach.gap.pantry"), " pantry" + suffix));
        if (me) {
            if (!actions.getSiblings().isEmpty()) actions.append("  ");
            actions.append(link(message("coach.gap.me"), " me" + suffix));
        }
        return message("coach.gap.recheck", actions);
    }

    static int follow(CommandSourceStack source, Route now, UUID token, boolean me) {
        var owner = source.getPlayer();
        var cards = OPEN.get(owner);
        var card = cards == null ? null : cards.match(now, token);
        if (card == null) return PackCoach.fail(source, "gap.changed");
        if (!Pantry.allowed(source, true) || me && !Checkup.canQuote(owner)) {
            return PackCoach.fail(source, "gap.disabled");
        }
        if (now.gap() == 0) return PackCoach.fail(source, "gap.covered");
        int limit = me ? Checkup.MAX_QUOTE : Pantry.MAX_COUNT;
        if (now.gap() < 0) return PackCoach.fail(source, "gap.changed");
        if (now.gap() > limit) return PackCoach.fail(source, "gap.limit", limit);

        int count = (int) now.gap();
        var item = now.target().item();
        var stack = BuiltInRegistries.ITEM.get(item).getDefaultInstance();
        source.sendSuccess(() -> message("coach.gap.count", stack.getItem().getDescription(), count), false);
        if (me) return Checkup.quote(source, item, count, () -> stillNeeded(owner, card, count));
        return Pantry.plan(source, new PantryRecipes.Key(stack), count);
    }

    private static boolean stillNeeded(ServerPlayer owner, Card card, int count) {
        if (!ShopCounter.authorized(owner)) return false;
        try {
            return card.stillNeeded(PackCoach.read(owner, true), count);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Checkup.propagate(failure);
            return false;
        }
    }
}
