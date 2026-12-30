package longlong.worksite;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static longlong.worksite.PantryRecipes.*;

/** Bounded search across the entire order, not independent estimates summed after the fact. */
final class PantryPlanner {
    private static final int DEPTH = 7;
    private static final int BRANCHES = 96;
    private static final int GROUPS = 128;

    enum Issue { GAP, LOCKED, UNKNOWN, LOOP, LIMIT, CONFLICT }
    record Batch(Choice choice, int runs, Proof proof) {}
    record Plan(Map<Key, Integer> goals, List<Batch> batches, Map<Key, Integer> used,
                Map<Key, Integer> surplus, Map<Key, Integer> gaps, List<Recipe> references, Set<Issue> issues) {
        boolean ready() { return issues.isEmpty(); }
    }

    private interface Job {}
    private record Order(List<Key> remaining) implements Job {}
    private record Need(Key key, int count, List<Key> path) implements Job {}
    private record Grid(Recipe recipe, int index, List<Key> selected, List<Key> path) implements Job {}

    private static final class State {
        final ArrayDeque<Job> jobs;
        final LinkedHashMap<Key, Integer> stock, made, tools, purchases;
        final boolean quote;
        final ArrayList<Batch> batches;
        final LinkedHashSet<Recipe> references;
        final EnumSet<Issue> issues;

        State(Map<Key, Integer> stock, List<Key> order, boolean quote) {
            this.quote = quote;
            this.stock = new LinkedHashMap<>(stock);
            made = new LinkedHashMap<>();
            tools = new LinkedHashMap<>();
            purchases = new LinkedHashMap<>();
            batches = new ArrayList<>();
            references = new LinkedHashSet<>();
            issues = EnumSet.noneOf(Issue.class);
            jobs = new ArrayDeque<>();
            jobs.addLast(new Order(order));
        }

        State(State previous) {
            jobs = new ArrayDeque<>(previous.jobs);
            stock = new LinkedHashMap<>(previous.stock);
            made = new LinkedHashMap<>(previous.made);
            tools = new LinkedHashMap<>(previous.tools);
            quote = previous.quote;
            purchases = new LinkedHashMap<>(previous.purchases);
            batches = new ArrayList<>(previous.batches);
            references = new LinkedHashSet<>(previous.references);
            issues = previous.issues.clone();
        }

        int count(Key key) {
            return made.getOrDefault(key, 0) + tools.getOrDefault(key, 0) + stock.getOrDefault(key, 0);
        }

        void stop(Issue reason) {
            issues.add(reason);
            jobs.clear();
        }
    }

    private final PantryRecipes recipes;
    private final Map<Key, Integer> original;
    private final Map<Key, Integer> goals;
    private final Map<Key, Integer> earmarked = new HashMap<>();
    private final ArrayDeque<State> alternatives = new ArrayDeque<>();
    private final Set<Key> cycles = new LinkedHashSet<>();
    private int remaining;
    private boolean limited;

    PantryPlanner(PantryRecipes recipes, Map<Key, Integer> stock, Map<Key, Integer> goals) {
        this.recipes = recipes;
        // Keep the starting balance of every requested product intact for the whole order.
        // Newly produced surplus and returns are still shared between all goals.
        this.original = new LinkedHashMap<>(stock);
        goals.keySet().forEach(original::remove);
        this.goals = goals;
    }

    Plan solve(int budget) {
        remaining = budget;
        // Prefer uncommitted substitutes, but keep whole-order backtracking for nested dependencies.
        goals.forEach((key, n) -> {
            for (var route : recipes.routes(key)) {
                if (!route.usable()) continue;
                int batches = 1 + (n - 1) / route.yield();
                for (var slot : route.slots()) {
                    if (slot.options().size() == 1) earmarked.merge(slot.options().getFirst(), batches, Integer::sum);
                }
                break;
            }
        });
        var order = new ArrayList<>(goals.keySet());
        // Prefer a producer even when its by-product was requested first (cake → buckets).
        if (order.size() > 1) {
            var contributes = new LinkedHashSet<Key>();
            for (var key : order) {
                for (var route : recipes.routes(key)) {
                    if (!route.usable()) continue;
                    var proof = recipes.example(route).flatMap(recipes::verify);
                    if (proof.isPresent() && proof.get().returns().keySet().stream().anyMatch(goals::containsKey)) {
                        contributes.add(key);
                        break;
                    }
                }
            }
            order.sort(Comparator.comparing(k -> !contributes.contains(k)));
        }
        var first = new State(original, order, false);
        run(first);
        if (first.issues.isEmpty()) return result(first);

        // A quote is a separate counterfactual ledger. It can never enter the real search frontier.
        // Build it before exhaustive backtracking so a large tag cannot crowd out a useful shortfall.
        State quote = new State(original, order, true);
        run(quote);
        if (quote.issues.isEmpty() && quote.purchases.isEmpty()) return result(quote);
        while (!alternatives.isEmpty() && remaining > 0 && !recipes.expired()) {
            var next = alternatives.removeLast();
            run(next);
            if (next.issues.isEmpty()) return result(next);
        }
        limited |= !alternatives.isEmpty() || recipes.expired() || recipes.partial();
        if (quote.issues.isEmpty() && funded(quote)) {
            quote.issues.add(Issue.GAP);
            if (quote.purchases.keySet().stream().anyMatch(cycles::contains)) quote.issues.add(Issue.LOOP);
            if (limited) quote.issues.add(Issue.LIMIT);
            return result(quote);
        }
        if (limited) first.issues.add(Issue.LIMIT);
        if (first.issues.remove(Issue.GAP)) first.issues.add(Issue.UNKNOWN);
        // No complete bill: never publish an unfinished branch's consumption, products or returns.
        return new Plan(goals, List.of(), Map.of(), Map.of(), Map.of(), List.copyOf(first.references),
                Set.copyOf(first.issues));
    }

    private void run(State current) {
        while (!current.jobs.isEmpty()) {
            if (--remaining < 0 || recipes.expired() || current.batches.size() >= GROUPS) {
                limited = true;
                current.stop(Issue.LIMIT);
                return;
            }
            var job = current.jobs.removeFirst();
            if (job instanceof Need need) need(current, need);
            else if (job instanceof Order order) order(current, order.remaining());
            else grid(current, (Grid) job);
        }
    }

    private void order(State state, List<Key> keys) {
        for (int i = state.quote ? 0 : lastChoice(keys.size()); i >= 0; i--) {
            var target = branch(state, i);
            var rest = new ArrayList<>(keys);
            var key = rest.remove(i);
            if (!rest.isEmpty()) target.jobs.addFirst(new Order(rest));
            target.jobs.addFirst(new Need(key, goals.get(key), List.of()));
        }
    }

    /** Replay exactly the proposed batches, starting with only original stock plus the published list. */
    private boolean funded(State quote) {
        var pool = new HashMap<>(original);
        quote.purchases.forEach((key, n) -> pool.merge(key, n, Math::addExact));
        for (var batch : quote.batches) {
            var recipe = batch.choice().recipe();
            for (int i = 0; i < batch.runs(); i++) {
                for (var input : batch.choice().inputs()) if (take(pool, input, 1) != 0) return false;
                pool.merge(recipe.output(), recipe.yield(), Math::addExact);
                batch.proof().returns().forEach((key, n) -> pool.merge(key, n, Math::addExact));
                batch.proof().tools().forEach((key, n) -> pool.merge(key, n, Math::addExact));
            }
        }
        return goals.entrySet().stream().allMatch(e -> pool.getOrDefault(e.getKey(), 0) >= e.getValue());
    }

    private Plan result(State state) {
        var used = new LinkedHashMap<Key, Integer>();
        original.forEach((key, count) -> {
            int n = count - state.stock.getOrDefault(key, 0);
            if (n > 0) used.put(key, n);
        });
        return new Plan(goals, List.copyOf(state.batches), used,
                state.issues.isEmpty() ? state.made : Map.of(), state.purchases,
                List.copyOf(state.references), Set.copyOf(state.issues));
    }

    private static int take(Map<Key, Integer> stock, Key key, int quantity) {
        int before = stock.getOrDefault(key, 0);
        if (before > quantity) stock.put(key, before - quantity);
        else stock.remove(key);
        return Math.max(0, quantity - before);
    }

    private void need(State state, Need need) {
        var key = need.key();
        int missing = need.path().isEmpty() ? need.count() : take(state.tools, key, need.count());
        missing = take(state.made, key, missing);
        // Starting balances of requested outputs are excluded from stock.
        if (!need.path().isEmpty()) missing = take(state.stock, key, missing);
        if (missing == 0) return;
        if (need.path().contains(key) || need.path().size() >= DEPTH) {
            if (need.path().contains(key)) cycles.add(key);
            state.stop(need.path().contains(key) ? Issue.LOOP : Issue.LIMIT);
            return;
        }
        var routes = recipes.routes(key);
        var choices = routes.stream().filter(Recipe::usable)
                .sorted(Comparator.<Recipe>comparingInt(r -> unavailable(state, r))
                        .thenComparing(Recipe::id)).toList();
        if (state.quote && !need.path().isEmpty() && !goals.containsKey(key)
                && (choices.isEmpty() || !hasInput(state, choices.getFirst()))) {
            // Buy the missing input itself, not a speculative upstream batch (one plank, not a log).
            // It goes straight to the pending grid and never credits the inventory or any surplus.
            state.purchases.merge(key, missing, Math::addExact);
            return;
        }
        if (choices.isEmpty()) {
            if (!routes.isEmpty()) state.references.add(routes.getFirst());
            Issue reason = need.path().isEmpty() || !routes.isEmpty() ? Issue.UNKNOWN : Issue.GAP;
            if (routes.stream().anyMatch(Recipe::locked)) reason = Issue.LOCKED;
            state.stop(reason);
            return;
        }
        var path = append(need.path(), key);
        state.jobs.addFirst(new Need(key, missing, need.path()));
        for (int i = state.quote ? 0 : lastChoice(choices.size()); i >= 0; i--) {
            var target = branch(state, i);
            target.jobs.addFirst(new Grid(choices.get(i), 0, List.of(), path));
        }
    }

    private boolean hasInput(State state, Recipe recipe) {
        for (var slot : recipe.slots())
            for (var key : slot.options()) if (state.count(key) > 0) return true;
        return false;
    }

    private int unavailable(State state, Recipe route) {
        int missing = 0;
        for (var slot : route.slots())
            if (!slot.blank() && slot.options().stream().noneMatch(k -> state.count(k) > 0)) missing++;
        return missing;
    }

    private void grid(State state, Grid grid) {
        var recipe = grid.recipe();
        int index = grid.index();
        while (index < recipe.slots().size() && recipe.slots().get(index).blank()) index++;
        if (index == recipe.slots().size()) {
            finish(state, new Choice(recipe, grid.selected()));
            return;
        }
        var slot = recipe.slots().get(index);
        if (slot.limited()) limited = true;
        var options = new LinkedHashSet<Key>();
        try {
            // Ingredient.getItems() lists examples, not every matching component variant in a real inventory.
            for (var key : state.stock.keySet()) if (slot.ingredient().test(key.stack())) options.add(key);
            for (var key : state.made.keySet()) if (slot.ingredient().test(key.stack())) options.add(key);
            for (var key : state.tools.keySet()) if (slot.ingredient().test(key.stack())) options.add(key);
        } catch (RuntimeException | LinkageError unknown) {
            state.stop(Issue.UNKNOWN);
            return;
        }
        for (var key : slot.options()) {
            if (!options.isEmpty() && state.count(key) == 0 && !(state.quote && original.containsKey(key))
                    && recipes.routes(key).stream().noneMatch(Recipe::usable))
                continue;
            options.add(key);
        }
        var choices = new ArrayList<>(options);
        var ranks = new HashMap<Key, Integer>();
        for (var key : choices) {
            int score = rank(state, key);
            // Prefer topping up the same plank over consuming timber promised to a species-specific slot.
            if (state.quote && grid.selected().contains(key) && original.containsKey(key)
                    && !earmarked.containsKey(key)) score = Math.min(score, 1);
            ranks.put(key, score);
        }
        choices.sort(Comparator.<Key>comparingInt(ranks::get)
                .thenComparing(k -> !k.stack().getComponentsPatch().isEmpty()).thenComparing(Key::id));
        for (int i = state.quote ? 0 : lastChoice(choices.size()); i >= 0; i--) {
            var target = branch(state, i);
            var key = choices.get(i);
            target.jobs.addFirst(new Grid(recipe, index + 1, append(grid.selected(), key), grid.path()));
            target.jobs.addFirst(new Need(key, 1, grid.path()));
        }
    }

    private int rank(State state, Key key) {
        if (state.made.containsKey(key) || state.tools.containsKey(key)) return 0;
        if (state.count(key) > earmarked.getOrDefault(key, 0)) return 1;
        if (state.count(key) > 0) return 2;
        return recipes.routes(key).stream().filter(Recipe::usable)
                .mapToInt(r -> 3 + unavailable(state, r)).min().orElse(20);
    }

    private int lastChoice(int size) {
        int keep = Math.min(size - 1, BRANCHES - alternatives.size());
        if (keep < size - 1) limited = true;
        return keep;
    }

    private State branch(State state, int index) {
        if (index == 0) return state;
        var other = new State(state);
        alternatives.addLast(other);
        return other;
    }

    private void finish(State state, Choice selected) {
        var recipe = selected.recipe();
        var proof = recipes.verify(selected);
        if (proof.isEmpty()) {
            // Stop this branch: a rejected combination is never an intermediate product.
            state.stop(Issue.CONFLICT);
            return;
        }
        var validated = proof.get();
        validated.returns().forEach((key, n) -> state.made.merge(key, n, Math::addExact));
        validated.tools().forEach((key, n) -> state.tools.merge(key, n, Math::addExact));
        state.made.merge(recipe.output(), recipe.yield(), Math::addExact);
        var batches = state.batches;
        int runs = 1;
        if (!batches.isEmpty() && batches.getLast().choice().equals(selected)) runs += batches.removeLast().runs();
        batches.add(new Batch(selected, runs, validated));
    }

    private static <T> List<T> append(List<T> prefix, T value) {
        var result = new ArrayList<>(prefix);
        result.add(value);
        return List.copyOf(result);
    }
}
