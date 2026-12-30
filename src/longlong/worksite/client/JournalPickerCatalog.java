package longlong.worksite.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import longlong.worksite.Policy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import static longlong.worksite.JournalPickerDraft.matches;
import static longlong.worksite.JournalPickerDraft.normalize;

/** Per-screen language index. Only the visible cells need item stacks, even in a large mod pack. */
final class JournalPickerCatalog {
    static final List<Item> COMMON = List.of(
            Items.TORCH, Items.STICK, Items.OAK_PLANKS, Items.CRAFTING_TABLE, Items.CHEST, Items.FURNACE,
            Items.PAPER, Items.BOOK, Items.LANTERN, Items.OAK_SIGN, Items.OAK_FENCE, Items.OAK_SLAB,
            Items.COBBLESTONE, Items.STONE, Items.GLASS, Items.COAL, Items.IRON_INGOT, Items.GOLD_INGOT,
            Items.REDSTONE, Items.DIAMOND, Items.EMERALD, Items.BUCKET, Items.BREAD, Items.CAKE);

    private record Name(Item item, String name, String path) {}
    private final Iterator<Item> unseen = BuiltInRegistries.ITEM.iterator();
    private final List<Name> names = new ArrayList<>();
    private final List<Item> exact = new ArrayList<>(), direct = new ArrayList<>(), fuzzy = new ArrayList<>();
    private String query = "";

    boolean indexing() { return unseen.hasNext(); }

    void advance(FeatureFlagSet enabled, boolean stall) {
        long start = System.nanoTime();
        do {
            var item = unseen.next();
            if (item == Items.AIR || !item.isEnabled(enabled)) continue;
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (stall && !Policy.registryId(id.toString())) continue;
            var entry = new Name(item, normalize(item.getDescription().getString()), normalize(id.getPath()));
            names.add(entry);
            include(entry);
        } while (indexing() && System.nanoTime() - start < 2_000_000L);
    }

    void filter(String text) {
        query = normalize(text);
        exact.clear();
        direct.clear();
        fuzzy.clear();
        names.forEach(this::include);
    }

    private void include(Name entry) {
        var item = entry.item();
        if (query.isEmpty()) {
            direct.add(item);
            return;
        }
        String id = query.indexOf(':') >= 0 ? normalize(BuiltInRegistries.ITEM.getKey(item).toString()) : entry.path();
        if (entry.name().equals(query) || id.equals(query)) exact.add(item);
        else if (entry.name().contains(query) || id.contains(query)) direct.add(item);
        else if (matches(entry.name(), query) || matches(id, query)) fuzzy.add(item);
    }

    int size() { return exact.size() + direct.size() + fuzzy.size(); }

    Item item(int index) {
        if (index < exact.size()) return exact.get(index);
        index -= exact.size();
        return index < direct.size() ? direct.get(index) : fuzzy.get(index - direct.size());
    }
}
