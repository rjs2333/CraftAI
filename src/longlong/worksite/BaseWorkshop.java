package longlong.worksite;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static longlong.worksite.JournalBusiness.text;

/** The granted inputs are a short list; the current world decides the actual recipe and yield. */
final class BaseWorkshop {
    private BaseWorkshop() {}

    private record Pattern(int width, List<Item> slots) {}
    private record Batch(ItemStack result, String recipe) {}

    private static List<Pattern> patterns(Item target) {
        if (target == Items.PAPER) return List.of(new Pattern(3, Collections.nCopies(3, Items.SUGAR_CANE)));
        if (target == Items.BREAD) return List.of(new Pattern(3, Collections.nCopies(3, Items.WHEAT)));
        if (target == Items.STICK) return List.of(new Pattern(1, Collections.nCopies(2, Items.OAK_PLANKS)));
        if (target == Items.TORCH) return List.of(new Pattern(1, List.of(Items.COAL, Items.STICK)),
                new Pattern(1, List.of(Items.CHARCOAL, Items.STICK)));
        return List.of();
    }

    static boolean supported(Item target) { return !patterns(target).isEmpty(); }

    /** Resolve exactly the same grid for the journal and for each real craft. No container is consulted. */
    private static Batch resolve(ServerLevel level, Item target, Pattern pattern) {
        List<ItemStack> stacks = pattern.slots.stream().map(Item::getDefaultInstance).toList();
        var input = CraftingInput.of(pattern.width, stacks.size() / pattern.width, stacks);
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElse(null);
        if (recipe == null || recipe.value().isSpecial()) return null;
        ItemStack result = recipe.value().assemble(input, level.registryAccess());
        if (!BaseStock.plain(result, target) || result.getCount() > result.getMaxStackSize()
                || recipe.value().getRemainingItems(input).stream().anyMatch(stack -> !stack.isEmpty())) return null;
        return new Batch(result, recipe.id().toString());
    }

    static int batches(int quantity, int perBatch) {
        return 1 + (quantity - 1) / perBatch;
    }

    private static Component ingredients(Pattern pattern, int runs) {
        var counts = new LinkedHashMap<Item, Integer>();
        for (Item item : pattern.slots) counts.merge(item, runs, Integer::sum);
        var list = Component.empty();
        for (var entry : counts.entrySet()) {
            if (!list.getSiblings().isEmpty()) list.append(" + ");
            list.append(text("cost.amount", entry.getKey().getDescription(), entry.getValue()));
        }
        return list;
    }

    /** Allowed inputs per attempt. Only orderCost quotes a recipe and yield. */
    static Component inputs(Item target) {
        var options = patterns(target);
        if (options.isEmpty()) return null;
        return target == Items.TORCH ? text("cost.fuel") : ingredients(options.getFirst(), 1);
    }

    static Component orderCost(ServerPlayer owner, Item target, int quantity) {
        if (quantity < 1 || quantity > 256) return text("cost.range");
        List<Pattern> options = patterns(target);
        if (options.isEmpty()) return text("cost.unsupported");
        // Orders can be placed while away. A dimension-aware recipe must see the worksite's level.
        var book = BaseBook.find(owner);
        var level = book == null || book.grant == null ? owner.serverLevel() : BaseOperations.siteLevel(owner, book);
        if (level == null) return text("cost.site");
        var cost = Component.empty();
        int firstYield = 0;
        for (Pattern pattern : options) {
            Batch batch = resolve(level, target, pattern);
            if (batch == null) continue;
            int each = batch.result.getCount();
            int runs = batches(quantity, each);
            if (target == Items.TORCH && each == firstYield)
                return text("cost.line", runs, each, runs * each, text("cost.torches", runs, runs));
            if (firstYield != 0) cost.append(text("cost.or"));
            else firstYield = each;
            cost.append(text("cost.line", runs, each, runs * each, ingredients(pattern, runs)));
        }
        return firstYield == 0 ? text("cost.missing") : cost;
    }

    static String craft(ServerPlayer owner, BaseBook b, ServerLevel level, Container box, Item target, boolean forRoad) {
        if (forRoad && !b.preferences.autoTorches()) return "material";
        if (!forRoad && !b.pending() && !b.preferences.autoStock()) return "supply";
        if (forRoad && b.roadMade >= 3) return "torchstock";
        if (b.bench == null) return "bench";
        boolean automatic = !forRoad && !b.pending();
        if (automatic && b.autoMade >= b.limit * b.price) return "madecap";
        if (!BaseOperations.ticking(level, b.bench)) return "asleep";
        if (!level.getBlockState(b.bench).is(Blocks.CRAFTING_TABLE)) return "nobench";
        var station = BaseMarket.station(level, Vec3.atCenterOf(b.bench));
        if (!BaseOperations.inYard(b, b.bench) || !level.getWorldBorder().isWithinBounds(b.bench)
                || !level.mayInteract(owner, b.bench) || !level.mayInteract(station, b.bench)
                || !level.mayInteract(station, b.goods)) return "blocked";
        List<Pattern> options = patterns(target);
        if (options.isEmpty()) return "supply";
        boolean compatible = false;
        for (Pattern pattern : options) {
            Batch batch = resolve(level, target, pattern);
            if (batch == null) continue;
            ItemStack result = batch.result;
            compatible = true;
            if (automatic && b.autoMade + result.getCount() > b.limit * b.price) return "madecap";
            BaseStock plan = new BaseStock(box);
            // Preserve merchandise even when the workshop uses that same SKU for lighting.
            if (!pattern.slots.stream().allMatch(item -> plan.take(item, 1, b.keep(item)))) continue;
            if (!plan.put(result)) return "full";
            if (!BaseStock.commit(plan)) return "audit";
            int qty = result.getCount();
            b.produced += qty;
            if (forRoad) b.roadMade += qty;
            if (automatic) b.autoMade += qty;
            if (!forRoad && b.pending()) b.delivered += qty;
            b.record(BaseOperations.day(level), forRoad ? "torches" : automatic ? "buffer" : "made",
                    BuiltInRegistries.ITEM.getKey(target).toString(), qty, 0, batch.recipe);
            return "made";
        }
        return compatible ? "material" : "recipe";
    }
}
