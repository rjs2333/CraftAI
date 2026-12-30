package longlong.worksite;

import dev.ftb.mods.ftbfiltersystem.FilterSystemAPIImpl;
import dev.ftb.mods.ftbfiltersystem.api.FTBFilterSystemAPI;
import dev.ftb.mods.ftbfiltersystem.filter.ItemTagFilter;
import java.util.HashMap;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Use the shipped tag data and Filter System parser. The live XMod / ItemTask path runs in coachftb. */
public final class PackCoachLogsTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var items = BuiltInRegistries.ITEM;
        try (var resources = new MultiPackResourceManager(PackType.SERVER_DATA,
                List.of(ServerPacksSource.createVanillaPackSource()))) {
            var loader = new TagLoader<Holder<Item>>(items::getHolder, "tags/item");
            var tags = new HashMap<TagKey<Item>, List<Holder<Item>>>();
            loader.loadAndBuild(resources).forEach((id, values) ->
                    tags.put(TagKey.create(Registries.ITEM, id), List.copyOf(values)));
            items.bindTags(tags);
        }
        FTBFilterSystemAPI._init(FilterSystemAPIImpl.INSTANCE);
        var api = FTBFilterSystemAPI.api();
        api.getRegistry().register(ItemTagFilter.ID, ItemTagFilter::fromString, ItemTagFilter::new);
        var logs = api.parseFilter("item_tag(minecraft:logs)");
        assert PackCoachFtb.logTag(logs);
        assert logs.test(new ItemStack(Items.BIRCH_LOG));
        assert logs.test(new ItemStack(Items.SPRUCE_LOG));
        assert !logs.test(new ItemStack(Items.BIRCH_PLANKS));
        assert !PackCoachFtb.logTag(api.parseFilter("item_tag(minecraft:oak_logs)"));
        assert !PackCoachFtb.logTag(api.parseFilter("item_tag(minecraft:planks)"));
        assert !PackCoachFtb.logTag(api.parseFilter("item_tag(minecraft:logs) item_tag(minecraft:planks)"));
        System.out.println("PASS FTB Filter System: minecraft:logs accepts birch and spruce, rejects planks; oak_logs is distinct");
    }
}
