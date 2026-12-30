package longlong.worksite;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static longlong.worksite.PantryPlanner.Issue;
import static longlong.worksite.PantryRecipes.Key;

/** Private, one-shot projections of the same recipes, bag and proofs as /ourscraft pantry. */
final class DeskAdvicePantry {
    private static final Pattern NAME = Pattern.compile("[\\p{IsHan}&&\\p{Lo}]{1,28}");
    private static final Pattern COUNT = Pattern.compile("[1-9][0-9]{0,2}");
    private static final int MAX_ITEMS = 8_192;
    private static final long NAME_NS = 15_000_000L;
    private static final String BY_ID = "请用完整物品 ID 再问。";
    private static final String LARGE = "物品太多，没法核完所有同名项。" + BY_ID;
    private static final String IDEAS = "游戏里看创意桌：/ourscraft pantry";
    private static final String RECIPE = "游戏里看图：/ourscraft pantry recipe ";
    private static final String PLAN = "游戏里看备料单：/ourscraft pantry plan ";

    private DeskAdvicePantry() {}

    // count == 0 is a recipe lookup, never a zero-quantity plan.
    record Query(String target, boolean byName, int count) {
        static Query parse(String topic) {
            int colon = topic.indexOf(':');
            if (colon < 0) return null;
            String kind = topic.substring(0, colon);
            String value = topic.substring(colon + 1);
            int count = 0;
            if (kind.equals("plan") || kind.equals("plan-name")) {
                int split = value.indexOf(':');
                if (split < 0 || !COUNT.matcher(value.substring(0, split)).matches()) return null;
                count = Integer.parseInt(value, 0, split, 10);
                if (count > Pantry.MAX_COUNT) return null;
                value = value.substring(split + 1);
            } else if (!kind.equals("recipe") && !kind.equals("recipe-name")) return null;
            boolean byName = kind.endsWith("-name");
            if (byName ? !NAME.matcher(value).matches() : !DeskAdvice.publicId(value)) return null;
            return new Query(value, byName, count);
        }
    }

    record Target(Item item, String refusal) {}

    static Target resolve(Query query) {
        if (!query.byName()) {
            var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(query.target())).orElse(Items.AIR);
            return item == Items.AIR ? new Target(null, "本档没有这个可用物品，请核对完整物品 ID。")
                    : new Target(item, null);
        }
        // In single player the client injects its current language on every resource reload.
        // Look up only base translation keys; never construct names from player stacks or item components.
        if (BuiltInRegistries.ITEM.size() > MAX_ITEMS) return new Target(null, LARGE);
        var language = Language.getInstance();
        long until = System.nanoTime() + NAME_NS;
        Item match = null;
        for (var item : BuiltInRegistries.ITEM) {
            if (System.nanoTime() - until >= 0) return new Target(null, LARGE);
            if (item == Items.AIR || !query.target().equals(language.getOrDefault(item.getDescriptionId(), "")))
                continue;
            if (match != null) return new Target(null, "本地有不止一种物品叫这个名字。" + BY_ID);
            match = item;
        }
        if (language != Language.getInstance()) return new Target(null, "游戏语言刚刚变了。" + BY_ID);
        if (match == null) return new Target(null, "本地没找到完全同名的物品。" + BY_ID);
        return new Target(match, null);
    }

    static String read(ServerPlayer owner, Query query) {
        boolean bag = query == null || query.count() > 0;
        if (!Pantry.allowed(owner.createCommandSourceStack(), bag))
            return "请在本地单人档用主人角色退出旁观，确认" + (bag ? "库存和配方查询都" : "配方查询") + "已开启。";
        Key target = null;
        if (query != null) {
            var selected = resolve(query);
            if (selected.refusal() != null) return selected.refusal();
            target = new Key(new ItemStack(selected.item()));
            if (!target.stack().isItemEnabled(owner.serverLevel().enabledFeatures())
                    || !DeskAdvice.publicId(target.id().toString())) return "本档暂不支持查询这个物品。";
        }
        var stock = bag ? PantryStock.bag(owner).available() : Map.<Key, Integer>of();
        var catalog = Pantry.recipes(owner);
        catalog.index();
        if (query == null) return leftovers(catalog, stock);
        if (!bag) return recipe(catalog, target);
        return plan(catalog, stock, target, query.count());
    }

    static String recipe(PantryRecipes catalog, Key target) {
        var example = catalog.example(target);
        if (example.isEmpty()) {
            String reason = catalog.partial() || catalog.expired() ? "这次没查全本档配方。"
                    : "本档没有能确认并推荐的已解锁配方。";
            return reason + "在游戏里输入 /ourscraft pantry recipe 后按空格，用 Tab 选配方编号。";
        }
        var choice = example.get();
        var recipe = choice.recipe();
        String id = recipe.id().toString();
        if (!DeskAdvice.publicId(id)) return "本档配方编号不适合在私聊里显示，请在游戏里查配方图。";
        var costs = new LinkedHashMap<Key, Integer>();
        for (var input : choice.inputs()) costs.merge(input, 1, Integer::sum);
        String source = switch (recipe.kind()) {
            case SHAPED, SHAPELESS -> "工作台";
            case CUT -> "切石机";
            case COOK -> "烧制（热源另备）";
            default -> throw new IllegalArgumentException("unverified recipe");
        };
        String intro = "本档" + source + "配方：每批出 ";
        String link = RECIPE + id;
        String product = target.id() + "×" + recipe.yield();
        if (intro.length() + product.length() + link.length() > DeskAdvice.LIMIT - 42)
            product = recipe.yield() + " 件";
        return bill(intro + product + "。", "示例用料：", costs, link);
    }

    static String leftovers(PantryRecipes catalog, Map<Key, Integer> stock) {
        if (stock.isEmpty()) return "你的背包主栏和快捷栏里没有余料。带点材料再来吧。" + IDEAS;
        var selection = PantryIdeas.pick(catalog, stock);
        for (var idea : selection.ideas()) {
            var plan = idea.plan();
            if (!plan.ready() || plan.used().isEmpty()) continue;
            var goal = plan.goals().entrySet().iterator().next();
            String id = goal.getKey().id().toString();
            if (!DeskAdvice.publicId(id) || !goal.getKey().stack().getComponentsPatch().isEmpty()) continue;
            return bill("按本档配方，你背包里的余料够做 " + id + "×" + goal.getValue() + "。",
                    "要用：", plan.used(), IDEAS);
        }
        return (selection.limited() ? "这次只查了部分配方，" : "按本档配方和你的背包，")
                + "暂时没找到能确认够料的点子。" + IDEAS;
    }

    static String plan(PantryRecipes catalog, Map<Key, Integer> stock, Key target, int count) {
        var plan = new PantryPlanner(catalog, stock, Map.of(target, count)).solve(Pantry.PLAN_BUDGET);
        String link = PLAN + target.id() + " " + count;
        String amount = target.id().toString().length() <= 36 ? target.id() + "×" + count : count + " 个";
        String start = "按你的背包和本档配方，新做 " + amount;
        if (plan.ready()) {
            int runs = plan.batches().stream().filter(b -> b.choice().recipe().output().equals(target))
                    .mapToInt(PantryPlanner.Batch::runs).sum();
            int extra = plan.surplus().getOrDefault(target, 0);
            String surplus = extra > 0 ? "，会多出 " + extra + " 个" : "";
            return bill(start + " 够料，成品要做 " + runs + " 批" + surplus + "。", "要用：", plan.used(), link);
        }
        var issues = plan.issues();
        if (issues.contains(Issue.CONFLICT)) return start + " 遇到配方冲突，暂时算不准。" + link;
        if (issues.contains(Issue.LOCKED)) return start + " 涉及未解锁的配方，暂时算不准。" + link;
        if (issues.contains(Issue.LOOP) || issues.contains(Issue.UNKNOWN)) {
            String why = issues.contains(Issue.LOOP) ? "多级配方有循环" : "部分配方无法核实";
            var direct = directGaps(plan, stock, target, count);
            if (!direct.isEmpty()) return bill(start + "，" + why + "。", "只按这条配方直接做还缺：", direct, link);
            return start + "，" + why + "，缺口不确定。" + link;
        }
        if (plan.gaps().isEmpty()) return start + " 还没算完，不能确定够不够料。" + link;
        return bill(start + "，" + (issues.contains(Issue.LIMIT) ? "搜索未完成，" : ""),
                "按一种做法估算还缺：", plan.gaps(), link);
    }

    // Coal unpacks from a block which itself needs nine coal. An unresolved upstream loop does not
    // invalidate the verified torch grids, but its inflated recursive gap isn't a shopping list.
    private static Map<Key, Integer> directGaps(PantryPlanner.Plan plan, Map<Key, Integer> stock, Key target, int count) {
        var needed = new LinkedHashMap<Key, Integer>();
        long made = 0;
        for (var batch : plan.batches()) {
            var recipe = batch.choice().recipe();
            if (!recipe.output().equals(target)) continue;
            if (!batch.proof().tools().isEmpty() || !batch.proof().returns().isEmpty()) return Map.of();
            made += (long)recipe.yield() * batch.runs();
            for (var input : batch.choice().inputs()) needed.merge(input, batch.runs(), Integer::sum);
        }
        if (made < count || needed.containsKey(target)) return Map.of();
        needed.replaceAll((item, n) -> n - stock.getOrDefault(item, 0));
        needed.values().removeIf(n -> n <= 0);
        return needed;
    }

    // Preserve whole IDs and the complete read-only game link. Never turn a truncated list into a total.
    private static String bill(String intro, String label, Map<Key, Integer> counts, String link) {
        StringBuilder items = new StringBuilder();
        int shown = 0;
        for (var row : counts.entrySet()) {
            String id = row.getKey().id().toString();
            if (shown == 3 || !DeskAdvice.publicId(id)) break;
            String variant = row.getKey().stack().getComponentsPatch().isEmpty() ? "" : "（带组件）";
            String part = (shown == 0 ? "" : "、") + id + variant + "×" + row.getValue();
            if (intro.length() + label.length() + items.length() + part.length() + link.length()
                    > DeskAdvice.LIMIT - 12) break;
            items.append(part);
            shown++;
        }
        if (shown == 0) return intro + "用料明细请在游戏里核对。" + link;
        if (shown < counts.size()) items.append("等 ").append(counts.size()).append(" 项");
        return intro + label + items + "。" + link;
    }
}
