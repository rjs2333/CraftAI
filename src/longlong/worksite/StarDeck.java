package longlong.worksite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

/** A story has an ordered trail of observable events. The trail describes the result, not how to get it. */
final class StarDeck {
    static final List<String> THEMES = List.of("shop", "wish", "relay", "skill", "hunt", "trip", "factory", "cross");

    record Goal(String kind, String target, int count) {
        Goal {
            if (kind.isBlank() || target == null || count < 1) throw new IllegalArgumentException("Empty goal");
        }

        static Goal parse(String key) {
            int star = key.lastIndexOf('*');
            int n = star < 0 ? 1 : Integer.parseInt(key.substring(star + 1));
            String[] parts = (star < 0 ? key : key.substring(0, star)).split("/", 2);
            return new Goal(parts[0], parts.length == 1 ? "" : parts[1], n);
        }

        boolean matches(String event, String value) {
            return kind.equals(event) && (target.isEmpty() || target.equals(value));
        }

        String key() { return kind + (target.isEmpty() ? "" : "/" + target); }
    }

    /** Each prerequisite is required; alternatives within one group express genuinely different routes. */
    record Card(String id, String theme, boolean quiet, List<String> needs, List<Goal> goals) {
        boolean visible(Predicate<String> facts) {
            for (String group : needs) {
                boolean found = false;
                for (String test : group.split("[|]")) {
                    if (test.startsWith("!") ? !facts.test(test.substring(1)) : facts.test(test)) {
                        found = true;
                        break;
                    }
                }
                if (!found) return false;
            }
            return true;
        }

        List<Goal> withEnding(Goal ending) {
            if (ending == null) return goals;
            var all = new ArrayList<>(goals);
            all.add(ending);
            return List.copyOf(all);
        }
    }

    static final class Builder {
        final Map<String, Card> cards = new LinkedHashMap<>();
        private final String theme;

        Builder(String theme) { this.theme = theme; }

        void add(String name, boolean quiet, String needs, String trail) {
            String id = theme + "." + name;
            Card value = new Card(id, theme, quiet, needs.isBlank() ? List.of() : List.of(needs.split(" ")),
                    java.util.Arrays.stream(trail.split(" ")).map(Goal::parse).toList());
            if (cards.putIfAbsent(id, value) != null) throw new IllegalArgumentException("Duplicate chapter: " + id);
        }
    }

    enum Mood { ANY, EXPLORE, QUIET }

    /** Pick without replacement. Favourites matter but a second theme wins a tie. */
    static List<Card> pick(List<Card> eligible, Mood mood, String favourite, List<String> recent,
                           Set<String> lastHand, Random random) {
        var pool = new ArrayList<>(eligible);
        if (mood == Mood.QUIET) pool.removeIf(c -> !c.quiet);
        if (mood == Mood.EXPLORE) pool.removeIf(c -> c.quiet);
        if (pool.stream().filter(c -> !lastHand.contains(c.id)).count() >= 3)
            pool.removeIf(c -> lastHand.contains(c.id));
        var recentStarts = recent.stream().map(StarTrail.DECK::get).filter(java.util.Objects::nonNull)
                .map(c -> c.goals().getFirst().key()).collect(java.util.stream.Collectors.toSet());
        var result = new ArrayList<Card>();
        while (result.size() < 3 && !pool.isEmpty()) {
            Card chosen = null;
            double best = Double.NEGATIVE_INFINITY;
            for (Card c : pool) {
                double weight = c.theme.equals(favourite) ? 3.0 : 1.0;
                if (recent.contains(c.id)) weight *= 0.08;
                else if (recentStarts.contains(c.goals().getFirst().key())) weight *= 0.35;
                if (lastHand.contains(c.id)) weight *= 0.03;
                if (result.stream().anyMatch(p -> p.theme.equals(c.theme))) weight *= 0.12;
                double score = Math.log(1.0 - random.nextDouble()) / weight;
                if (score > best) {
                    best = score;
                    chosen = c;
                }
            }
            result.add(chosen);
            pool.remove(chosen);
        }
        return List.copyOf(result);
    }

    private StarDeck() {}
}
