package longlong.worksite;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Local facts only. Neither a suggested formula nor a free-form skill is evidence of completion. */
final class StarGuide {
    private StarGuide() {}
    private static final Gson JSON = new Gson();
    private static final int LIMIT = 4;

    private record Formula(String id, String input, int cost, String output, int quantity, int ticks, String requirement) {}
    private record Batch(String recipe, String input, String output, int amount, int batches, String source, boolean rotated) {}
    private record Page(String block, String version, String front, long energy, String supply,
                        List<Formula> recipes, List<Batch> observed, List<String> stale, boolean more) {}

    static String read(ServerPlayer owner, Player actor, BlockPos pos, String output) {
        if (!StarLab.reachable(owner, pos) || output == null || !output.isEmpty()
                && (!output.contains(":") || ResourceLocation.tryParse(output) == null)) return "";
        var state = owner.serverLevel().getBlockState(pos);
        if (state.isAir()) return "";
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        var sample = StarLab.read(owner, pos, actor);
        String version = sample == null ? StarField.version(block) : sample.version();
        var recipes = new ArrayList<Formula>();
        if (sample != null) {
            var kiln = StarCook.kiln(owner, pos);
            if (kiln != null) {
                for (var plan : StarCook.recipes(owner, kiln, actor)) add(recipes, plan, "", output);
            } else {
                for (var choice : StarMetal.choices(owner, pos, actor))
                    add(recipes, choice.plan(), choice.requirement(), output);
            }
        }

        var observed = new ArrayList<Batch>();
        var stale = new ArrayList<String>();
        var book = StarBook.get(owner, false);
        if (book != null) for (var row : book.data.lessons.values()) {
            if (!row.block().equals(block) || !output.isEmpty() && !row.output().equals(output)) continue;
            if (row.batches() > 0 && row.version().equals(version) && StarLab.valid(owner, row)) {
                observed.add(new Batch(row.recipe(), row.input(), row.output(), row.yield(),
                        row.batches(), row.actor(), row.rotated()));
            } else if (stale.size() <= LIMIT) stale.add(row.recipe());
            if (observed.size() > LIMIT) break;
        }
        boolean more = recipes.size() > LIMIT || observed.size() > LIMIT || stale.size() > LIMIT;
        return JSON.toJson(new Page(block, version, sample == null ? "" : sample.front(),
                sample == null ? -1 : sample.energy(), sample == null ? "" : sample.supply(),
                first(recipes), first(observed), first(stale), more));
    }

    private static <T> List<T> first(List<T> rows) {
        return rows.subList(0, Math.min(rows.size(), LIMIT));
    }

    private static void add(List<Formula> rows, StarMachine.Plan plan, String requirement, String output) {
        if (rows.size() > LIMIT) return;
        String made = StarEvents.item(plan.output());
        if (output.isEmpty() || output.equals(made))
            rows.add(new Formula(plan.id(), StarEvents.item(plan.input()), plan.input().getCount(),
                    made, plan.output().getCount(), plan.ticks(), requirement));
    }
}
