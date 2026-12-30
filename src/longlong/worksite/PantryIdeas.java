package longlong.worksite;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.BlockItem;
import static longlong.worksite.PantryRecipes.Key;

/** Names identify decoration themes only. Costs and feasibility always come from the live planner. */
final class PantryIdeas {
    record Idea(String theme, PantryPlanner.Plan plan) {}
    record Selection(List<Idea> ideas, boolean limited) {}
    private record Candidate(String theme, Key key, int priority) {}

    private PantryIdeas() {}

    static Selection pick(PantryRecipes recipes, Map<Key, Integer> stock) {
        if (stock.isEmpty()) return new Selection(List.of(), false);
        var families = new HashMap<String, Integer>();
        stock.forEach((key, count) -> {
            String path = key.id().getPath();
            families.merge(path, count, Integer::sum);
            int end = path.lastIndexOf('_');
            if (end > 0) families.merge(path.substring(0, end), count, Integer::sum);
        });
        var candidates = new ArrayList<Candidate>();
        for (var key : recipes.outputs()) {
            if (recipes.expired()) return new Selection(List.of(), true);
            if (!(key.stack().getItem() instanceof BlockItem)) continue;
            String path = key.id().getPath();
            String theme = theme(path);
            if (theme == null) continue;
            int end = path.lastIndexOf('_');
            int related = end > 0 ? families.getOrDefault(path.substring(0, end), 0) : 0;
            int priority = related > 0 ? -related : switch (theme) {
                case "light", "pot", "shelf", "window" -> 1;
                default -> 2;
            };
            candidates.add(new Candidate(theme, key, priority));
        }
        candidates.sort(Comparator.comparingInt(Candidate::priority).thenComparing(c -> c.key().id()));
        var themes = new HashSet<String>();
        var ideas = new ArrayList<Idea>();
        int attempts = 0;
        boolean limited = false;
        for (var candidate : candidates) {
            if (themes.contains(candidate.theme())) continue;
            if (recipes.expired() || ++attempts > 96) {
                limited = true;
                break;
            }
            var route = recipes.routes(candidate.key()).stream().filter(PantryRecipes.Recipe::usable).findFirst();
            if (route.isEmpty()) continue;
            var target = Map.of(candidate.key(), route.get().yield());
            var plan = new PantryPlanner(recipes, stock, target).solve(320);
            if (!plan.ready()) {
                if (plan.issues().contains(PantryPlanner.Issue.LIMIT)) limited = true;
                continue;
            }
            ideas.add(new Idea(candidate.theme(), plan));
            themes.add(candidate.theme());
            if (ideas.size() == 3) break;
        }
        return new Selection(List.copyOf(ideas), limited || recipes.expired() || recipes.partial());
    }

    private static String theme(String name) {
        if (name.endsWith("_sign")) return "sign";
        if (name.endsWith("_fence") || name.endsWith("_wall")) return "rail";
        if (name.endsWith("_stairs") || name.endsWith("_chair") || name.endsWith("_bench")) return "seat";
        if (name.endsWith("_slab") || name.endsWith("_table")) return "counter";
        if (name.endsWith("_trapdoor")) return "shutters";
        if (name.endsWith("lantern") || name.endsWith("candle") || name.endsWith("lamp")
                || name.equals("torch") || name.equals("soul_torch")) return "light";
        if (name.equals("flower_pot")) return "pot";
        if (name.endsWith("bookshelf") || name.endsWith("_shelf")) return "shelf";
        if (name.endsWith("_carpet")) return "rug";
        if (name.endsWith("glass_pane")) return "window";
        if (name.endsWith("_banner")) return "banner";
        return null;
    }
}
