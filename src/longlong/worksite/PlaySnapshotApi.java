package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import net.minecraft.world.item.crafting.Ingredient;

/** Fixed native current-world projection for the read-only two-route recommendation. */
public final class PlaySnapshotApi {
    private static final String ARS = "ars_nouveau:enchanting_apparatus", MEK = "mekanism:enrichment_chamber";
    private static final String CORE = "ars_nouveau:arcane_core", PEDESTAL = "ars_nouveau:arcane_pedestal";
    private static final String TECH = "mekanism:processing/iron/dust/from_ore", MAGIC = "ars_nouveau:ring_of_lesser_discount";
    private static final String ENRICH = "mekanism:enriching";
    private static final String ARS_TILE = "com.hollingsworth.arsnouveau.common.block.tile.";
    private static final long MAX_LUA = 9_007_199_254_740_991L;
    private static final long MAX_STOCK = 36_000_000;
    private static final Map<ServerLevel, Generation> GENERATIONS = new WeakHashMap<>();

    private PlaySnapshotApi() {}

    @Fn("Read current scoped recipe, storage and structure evidence for two fixed play suggestions.")
    @Example("return workshop.play.snapshot()")
    @Note("Does not craft, move, inspect unknown areas, or make a recommendation. The same-tick tuple belongs to the current game owner and companion.")
    public static String snapshot(ServerCall call) {
        if (call == null || call.isReplay() || call.her() == null) return "CWPLAY2|unavailable";
        var body = call.her();
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return "CWPLAY2|unavailable";
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return "CWPLAY2|unavailable";
        long tick = level.getGameTime();
        if (tick < 0 || tick > MAX_LUA) return "CWPLAY2|unavailable";
        try {
            var stock = stock(body, settings);
            var generation = generation(level);
            return String.join("|", "CWPLAY2", generation.id, settings.owner().toString(), body.getUUID().toString(),
                    settings.dimension(), Long.toString(tick), Long.toString(generation.epoch), stock.complete ? "1" : "0",
                    tech(body, settings, stock), magic(call, body, settings, stock));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            fatalCause(failure);
            return "CWPLAY2|unavailable";
        }
    }

    private static final class Generation {
        private final String id = UUID.randomUUID().toString();
        private WeakReference<Object> resources = new WeakReference<>(null);
        private long epoch;
    }

    private static synchronized Generation generation(ServerLevel level) throws ReflectiveOperationException {
        var g = GENERATIONS.computeIfAbsent(level, ignored -> new Generation());
        // Public on the pinned patched runtime; the SRG compile jar omits the NeoForge accessor.
        var nativeResources = MinecraftServer.class.getMethod("getServerResources").invoke(level.getServer());
        if (nativeResources == null) throw new IllegalStateException("no_native_epoch");
        if (g.resources.get() != nativeResources) {
            g.resources = new WeakReference<>(nativeResources);
            g.epoch++;
        }
        return g;
    }

    private record Stock(Map<String, Long> counts, boolean complete) {
        long known(String item) { return counts.getOrDefault(item, 0L); }
    }

    private static Stock stock(NumenPlayer body, Observer.Settings settings) {
        var totals = new HashMap<String, Long>();
        int selected = 0, measured = 0;
        for (var site : settings.scope().approved()) {
            if (site.kind() != Policy.Kind.STOCK) continue;
            if (++selected > 3) continue;
            var stacks = Observer.exactStock(body, settings, site.at());
            if (stacks == null) continue;
            measured++;
            for (var stack : stacks) totals.merge(stack.id(), (long)stack.count(), Long::sum);
        }
        if (totals.values().stream().anyMatch(n -> n < 0 || n > MAX_STOCK)) return new Stock(Map.of(), false);
        return new Stock(Map.copyOf(totals), selected > 0 && selected == measured);
    }

    private static String tech(NumenPlayer body, Observer.Settings settings, Stock stock) {
        try {
            var mod = ModList.get().getModContainerById("mekanism");
            if (mod.isEmpty()) return "-";
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !"10.7.19".equals(version.toString())) return "-";
            var level = body.serverLevel();
            var holder = level.getRecipeManager().byKey(ResourceLocation.parse(TECH)).orElse(null);
            if (holder == null) return "-";
            var current = holder.value();
            var type = current.getClass();
            if (!type.getName().equals("mekanism.api.recipes.basic.BasicEnrichingRecipe")
                    || !ResourceLocation.parse(ENRICH).equals(BuiltInRegistries.RECIPE_TYPE.getKey(current.getType()))) return "-";
            var output = type.getMethod("getOutputDefinition").invoke(current);
            if (!(output instanceof List<?> items) || items.size() != 1 || !(items.getFirst() instanceof ItemStack result)
                    || !result(result, "mekanism:dust_iron")) return "-";
            var ingredient = type.getMethod("getInput").invoke(current);
            var sized = ingredient.getClass().getMethod("ingredient").invoke(ingredient);
            var selector = sized.getClass().getMethod("ingredient").invoke(sized);
            // An ID-only stock ledger cannot prove custom component-aware inputs.
            if (!(selector instanceof Ingredient)
                    || !Boolean.FALSE.equals(Ingredient.class.getMethod("isCustom").invoke(selector))) return "-";
            var examples = ingredient.getClass().getMethod("getRepresentations").invoke(ingredient);
            if (!(examples instanceof List<?> choices) || choices.isEmpty() || choices.size() > 64) return "-";
            var references = new ArrayList<ItemStack>();
            for (var choice : choices) {
                if (!(choice instanceof ItemStack s) || !result(s, itemId(s))
                        || !Boolean.TRUE.equals(type.getMethod("test", ItemStack.class).invoke(current,s))) return "-";
                references.add(s);
            }
            references.sort(Comparator.<ItemStack>comparingLong(s -> stock.known(itemId(s)) - s.getCount()).reversed()
                    .thenComparing(PlaySnapshotApi::itemId));
            var feed = references.getFirst();
            int[] flags;
            try { flags = techStation(body, settings, result); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                fatalCause(failure);
                flags = new int[]{0,-1,-1};
            }
            return row(result.getCount(), flags, -1, 0, List.of(material(itemId(feed), feed.getCount(), "N", stock)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            fatalCause(failure);
            return "-";
        }
    }

    private static int[] techStation(NumenPlayer body, Observer.Settings settings, ItemStack result)
            throws ReflectiveOperationException {
        var site = unique(settings, MEK);
        if (site == null) return new int[]{0,-1,-1};
        var target = ProductionEvidenceApi.approvedNative(body, settings, site);
        if (target == null || !"observed".equals(target.status()) || target.tile() == null) return new int[]{0,-1,-1};
        var tile = target.tile();
        var access = tile.getClass();
        var nativeFacts = ProductionEvidenceApi.nativeFacts(access, PlaySnapshotApi.class.getClassLoader(), tile);
        if (!"observed".equals(nativeFacts.status())) return new int[]{1,-1,-1};
        int powered = -1;
        if (nativeFacts.required() > 0 && nativeFacts.energyRate() > 0 && nativeFacts.energy() >= 0
                && access.getMethod("canFunction").invoke(tile) instanceof Boolean canFunction) {
            // Divide to avoid multiplication overflow. This is a current sample, never an output promise.
            powered = canFunction && nativeFacts.energy() / nativeFacts.required() >= nativeFacts.energyRate() ? 1 : 0;
        }
        // Existing unknown/in-progress input is not available to this new route.
        if (nativeFacts.input().quantity() != 0 || nativeFacts.progress() != 0) return new int[]{1,-1,-1};
        var inventory = access.getMethod("getInventorySlots",Direction.class).invoke(tile,(Object)null);
        if (!(inventory instanceof List<?> slots) || slots.size() != 3) return new int[]{1,powered,-1};
        Object output = null;
        for (var slot : slots) {
            if (slot == null || !slot.getClass().getName().equals("mekanism.common.inventory.slot.OutputInventorySlot")) continue;
            if (output != null) return new int[]{1,powered,-1};
            output = slot;
        }
        if (output == null || !(output.getClass().getMethod("getStack").invoke(output) instanceof ItemStack existing))
            return new int[]{1,powered,-1};
        int limit = (int)output.getClass().getMethod("getLimit",ItemStack.class).invoke(output,result);
        int canAccept = limit <= 0 ? -1
                : (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing,result))
                && (long)(existing.isEmpty() ? 0 : existing.getCount()) + result.getCount() <= limit ? 1 : 0;
        return new int[]{1,powered,canAccept};
    }

    private static String magic(ServerCall call, NumenPlayer body, Observer.Settings settings, Stock stock) {
        var observed = ArsApparatusApi.apparatus_recipe(call,new ArsApparatusApi.ArsApparatusQuery(MAGIC));
        if (!"effective_exact".equals(observed.status()) || observed.tick() != body.serverLevel().getGameTime()
                || !MAGIC.equals(observed.id()) || !MAGIC.equals(observed.result().item())
                || observed.result().count() < 1 || observed.pedestals().isEmpty() || observed.pedestals().size() > 16) return "-";
        var assigned = new HashMap<String, Integer>();
        var materials = new ArrayList<String>();
        materials.add(choose(observed.reagent(), stock, assigned));
        for (var need : observed.pedestals()) materials.add(choose(need,stock,assigned));
        int[] flags;
        try { flags = magicStation(body, settings, observed.pedestals().size()); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            fatalCause(failure);
            flags = new int[]{0,-1,-1};
        }
        return row(observed.result().count(), flags, observed.pedestals().size(), observed.source_cost(),materials);
    }

    private static String choose(ArsApparatusApi.ArsApparatusSelector selector, Stock stock, Map<String,Integer> assigned) {
        if (!Policy.registryId(selector.id()) || selector.count() != 1) return "?~1~U~0";
        String chosen;
        if ("item".equals(selector.kind())) {
            chosen = selector.id();
        } else if ("tag".equals(selector.kind())) {
            var key = TagKey.create(Registries.ITEM,ResourceLocation.parse(selector.id()));
            var tag = BuiltInRegistries.ITEM.getTag(key).orElse(null);
            if (tag == null || tag.size() < 1 || tag.size() > 64) return "?~1~U~0";
            chosen = tag.stream().map(h -> BuiltInRegistries.ITEM.getKey(h.value()).toString())
                    .filter(Policy::registryId)
                    .min(Comparator.<String>comparingLong(i -> stock.known(i) - assigned.getOrDefault(i,0)).reversed()
                            .thenComparing(Comparator.naturalOrder())).orElse(null);
            if (chosen == null) return "?~1~U~0";
        } else return "?~1~U~0";
        assigned.merge(chosen,1,Integer::sum);
        return material(chosen,1,"item".equals(selector.kind()) ? "E" : "N",stock);
    }

    private static int[] magicStation(NumenPlayer body, Observer.Settings settings, int required)
            throws ReflectiveOperationException {
        var at = unique(settings, ARS);
        if (at == null) return new int[]{0,-1,-1};
        var tile = approvedTile(body, settings, at, ARS, ARS_TILE+"EnchantingApparatusTile");
        if (!(tile instanceof Container apparatus)) return new int[]{0,-1,-1};
        if (apparatus.getContainerSize() != 1 || !apparatus.getItem(0).isEmpty()
                || tile.getClass().getField("isCrafting").getBoolean(tile))
            return new int[]{1,-1,-1};
        var state = tile.getBlockState();
        if (!state.hasProperty(BlockStateProperties.FACING)) return new int[]{1,-1,-1};
        var face = state.getValue(BlockStateProperties.FACING);
        var corePos = tile.getBlockPos().relative(face.getOpposite());
        var core = approvedTile(body, settings, cell(corePos), CORE, ARS_TILE+"ArcaneCoreTile");
        int formed = core == null || !core.getBlockState().hasProperty(BlockStateProperties.FACING) ? -1
                : core.getBlockState().getValue(BlockStateProperties.FACING).getAxis() == face.getAxis() ? 1 : 0;
        // The locked Ars native radius is |dx|, |dy|, |dz| <= 3. Avoid its
        // generic Level scan: count only individually approved FULL/visible empty pedestals.
        int empty = 0;
        boolean allApprovedClear = true;
        for (var site : settings.scope().approved()) {
            if (site.kind() != Policy.Kind.STATION || !PEDESTAL.equals(site.expectedBlock()) || !within(at,site.at())) continue;
            if (approvedTile(body,settings,site.at(),PEDESTAL,ARS_TILE+"ArcanePedestalTile") instanceof Container p
                    && p.getContainerSize() == 1 && p.getItem(0).isEmpty()) empty++;
            else allApprovedClear = false;
        }
        // The native matcher requires exactly the recipe's non-empty pedestal count.
        // A nearby approved but nonempty/unknown pedestal prevents a confident setup.
        // An unapproved pedestal remains unobserved, not a promise that crafting succeeds.
        return new int[]{1,formed,pedestalSetup(empty,required,allApprovedClear)};
    }

    static int pedestalSetup(int empty, int required, boolean allApprovedClear) {
        return allApprovedClear && empty >= required ? empty : -1;
    }

    private static boolean within(Policy.Cell a, Policy.Cell b) {
        return Math.abs((long)a.x()-b.x()) <= 3 && Math.abs((long)a.y()-b.y()) <= 3
                && Math.abs((long)a.z()-b.z()) <= 3;
    }

    private static BlockEntity approvedTile(NumenPlayer body, Observer.Settings s, Policy.Cell at, String block, String type) {
        if (!Observer.visibleStation(body,s,at,block)) return null;
        var level = body.serverLevel();
        var pos = new BlockPos(at.x(),at.y(),at.z());
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4,pos.getZ() >> 4);
        var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
        return tile != null && !tile.isRemoved() && tile.getLevel() == level && pos.equals(tile.getBlockPos())
                && tile.getClass().getName().equals(type) ? tile : null;
    }

    private static Policy.Cell unique(Observer.Settings s, String block) {
        Policy.Cell found = null;
        for (var site : s.scope().approved()) {
            if (site.kind() != Policy.Kind.STATION || !block.equals(site.expectedBlock())) continue;
            if (found != null) return null;
            found = site.at();
        }
        return found;
    }

    static String row(int result, int[] flags, int requiredPedestals, int sourceCost, List<String> inputs) {
        return result + ";" + flags[0] + ";" + flags[1] + ";" + flags[2] + ";" + requiredPedestals + ";"
                + sourceCost + ";" + String.join(",",inputs);
    }
    private static String material(String item, int count, String selector, Stock stock) {
        return item + "~" + count + "~" + selector + "~" + stock.known(item);
    }
    private static Policy.Cell cell(BlockPos pos) { return new Policy.Cell(pos.getX(),pos.getY(),pos.getZ()); }
    private static String itemId(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }
    private static boolean result(ItemStack s,String id) {
        return !s.isEmpty() && s.getCount() > 0 && s.getCount() <= 64 && s.getComponentsPatch().isEmpty()
                && Policy.registryId(id) && id.equals(itemId(s));
    }
    private static void fatalCause(Throwable failure) {
        if (failure instanceof InvocationTargetException e && e.getCause() instanceof Error fatal
                && !(fatal instanceof LinkageError)) throw fatal;
    }
}
