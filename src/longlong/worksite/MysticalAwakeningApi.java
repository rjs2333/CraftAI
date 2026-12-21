package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.RecipeMatcher;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforgespi.language.IModInfo;

/** The effective logical-server recipe and one bounded, read-only native altar worksite. */
public final class MysticalAwakeningApi {
    private static final String MOD = "mysticalagriculture";
    private static final String TYPE = MOD + ":awakening";
    private static final String ALTAR = MOD + ":awakening_altar";
    private static final String PEDESTAL = MOD + ":awakening_pedestal";
    private static final String VESSEL = MOD + ":essence_vessel";
    private static final String TILE = "com.blakebr0.mysticalagriculture.tileentity.";
    private static final String RECIPE = "com.blakebr0.mysticalagriculture.crafting.recipe.AwakeningRecipe";
    private static final int ROLE_SLOTS = 4;
    private static final long MAX_LUA_INT = 9_007_199_254_740_991L;
    private static final AwakeningStack UNKNOWN = new AwakeningStack("",-1,"unknown");
    private static final AwakeningStack EMPTY = new AwakeningStack("",0,"empty");

    private MysticalAwakeningApi() {}

    public record Query(@Doc("Exact currently loaded Awakening recipe ID.") String id) {}
    public record SiteQuery(@Doc("Approved altar X.") int x, @Doc("Approved altar Y.") int y,
                            @Doc("Approved altar Z.") int z, @Doc("Exact Awakening recipe to compare.") String id) {}
    public record AwakeningPick(@Doc("item or tag.") String kind, @Doc("An item or tag ID without #.") String id) {}
    public record AwakeningRequirement(@Doc("One stack on this role slot; alternatives are OR, not separate loads.") List<AwakeningPick> one_of) {}
    public record AwakeningStack(@Doc("Exact item ID. Empty for empty or unknown.") String item,
                        @Doc("Count; 0 is observed empty, -1 is unknown.") int count,
                        @Doc("default, modified, empty, or unknown. Modified stacks are not interchangeable.") String components) {}
    public record AwakeningRecipeView(
            @Doc("effective_exact, invalid_id, missing_recipe, wrong_recipe_type, unsupported_recipe, unavailable, mod_unavailable, version_unsupported, or adapter_unavailable.") String status,
            @Doc("Current declarative recipe ID.") String id,
            @Doc("One item for the central altar slot.") List<AwakeningPick> center,
            @Doc("Four separate ritual pedestal requirements. The list is not world orientation.") List<AwakeningRequirement> pedestals,
            @Doc("Four declared stacks for essence vessels; actual vessels need not follow list order.") List<AwakeningStack> essences,
            @Doc("Declared base result, never a produced stack; some recipes transfer input components.") AwakeningStack declared_output,
            @Doc("Logical server observation tick, or -1 for unknown.") long tick) {}
    public record AwakeningRingSlot(@Doc("Native relative X offset from the authorised altar.") int dx,
                           @Doc("Native relative Z offset from the authorised altar.") int dz,
                           @Doc("pedestal, essence_vessel, or unobserved.") String role,
                           @Doc("Actual slot with components disclosure marker, not history.") AwakeningStack stack) {}
    public record AwakeningDeficit(@Doc("Required exact essence item ID.") String item,
                          @Doc("Quantity absent according to the native essence calculation.") int missing) {}
    public record AwakeningPlan(
            @Doc("observed, unavailable, mod_unavailable, version_unsupported, or adapter_unavailable.") String status,
            @Doc("Same tick declarations; separate from present inventory and original ritual activation.") AwakeningRecipeView recipe,
            @Doc("observed_4_4, observed_other, or incomplete_observation.") String layout,
            @Doc("Actual central input, not the requested ingredient.") AwakeningStack center,
            @Doc("Actual output slot; no inference about how the output got there.") AwakeningStack output,
            @Doc("Eight native relative positions; unread positions never mean empty.") List<AwakeningRingSlot> ring,
            @Doc("matches, mismatch, or unknown.") String center_check,
            @Doc("matches, mismatch, or unknown; one ingredient per pedestal.") String pedestal_check,
            @Doc("matches, mismatch, or unknown. An empty deficit list means zero only if this says matches.") String essence_check,
            @Doc("Native per-essence shortages. Only populated when all vessel readings are established.") List<AwakeningDeficit> deficits,
            @Doc("matches, mismatch, or unknown for the recipe against a copied grid. Not proof of activation, production or output space.") String native_input_check,
            @Doc("Logical server observation tick; -1 for unknown.") long tick) {}

    @Fn("Read the effective Mystical Agriculture Awakening altar recipe by ID from the current logical server.")
    @Example("return workshop.mystical.awakening_recipe('mysticalagriculture:awakened_supremium_block_awakening')")
    @Note("Requires Mystical Agriculture 8.0.30 and Cucumber 8.0.16. Reads the current manager, not a saved Modpack recipe.")
    public static AwakeningRecipeView awakening_recipe(ServerCall call, Query query) {
        try {
            var scope = scope(call, Feature.RECIPES);
            if (scope == null) return absentRecipe("unavailable");
            var mod = modState();
            if (!mod.isEmpty()) return absentRecipe(mod);
            return recipe(scope.level, query.id).view;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            rethrowFatal(failed);
            return absentRecipe("adapter_unavailable");
        }
    }

    @Fn("Compare one authorised Awakening altar with an exact live recipe, showing each pedestal and vessel.")
    @Example("return workshop.mystical.awakening_plan(0, 64, 0, 'mysticalagriculture:awakened_supremium_block_awakening')")
    @Note("Reads only loaded visible sites through the existing owner worksite mechanism. No activation, ingredient moves or forced chunk loads.")
    @Note("The actual output slot and the base recipe output are different. A matching input does not mean the ritual ran.")
    public static AwakeningPlan awakening_plan(ServerCall call, SiteQuery query) {
        try {
            var scope = scope(call, Feature.MACHINES);
            if (scope == null) return absentPlan("unavailable");
            var mod = modState();
            if (!mod.isEmpty()) return absentPlan(mod);
            var origin = new BlockPos(query.x,query.y,query.z);
            if (!visible(scope, origin, ALTAR)) return absentPlan("unavailable");
            var tile = scope.level.getBlockEntity(origin);
            if (!isTile(tile,"AwakeningAltarTileEntity")) return absentPlan("adapter_unavailable");
            var api = tile.getClass();
            var altar = inventory(tile,2);
            // The original isActive() is not a getter: adjacent redstone can latch the live flag.
            if (altar == null || !(api.getMethod("getPedestalPositions").invoke(tile) instanceof List<?> raw)
                    || raw.size()!=2*ROLE_SLOTS) return absentPlan("adapter_unavailable");
            var input = altar.getStackInSlot(0).copy();
            var output = altar.getStackInSlot(1).copy();
            var recipe = recipe(scope.level,query.id);
            var ring = new ArrayList<AwakeningRingSlot>();
            var pedestalStacks = new ArrayList<ItemStack>();
            var vesselStacks = new ArrayList<ItemStack>();
            var seen = new HashSet<BlockPos>();
            for (var cell : raw) {
                if (!(cell instanceof BlockPos pos) || !seen.add(pos)) return absentPlan("adapter_unavailable");
                int dx=pos.getX()-origin.getX(), dz=pos.getZ()-origin.getZ();
                if (pos.getY()!=origin.getY() || Math.abs(dx)>3 || Math.abs(dz)>3 || dx==0 && dz==0) {
                    return absentPlan("adapter_unavailable");
                }
                boolean pedestal=visible(scope,pos,PEDESTAL);
                boolean vessel=!pedestal && visible(scope,pos,VESSEL);
                if (pedestal || vessel) {
                    var found=scope.level.getBlockEntity(pos);
                    if (isTile(found,pedestal?"AwakeningPedestalTileEntity":"EssenceVesselTileEntity")) {
                        var handler=inventory(found,1);
                        if (handler!=null) {
                            var held=handler.getStackInSlot(0).copy();
                            (pedestal?pedestalStacks:vesselStacks).add(held);
                            ring.add(new AwakeningRingSlot(dx,dz,pedestal?"pedestal":"essence_vessel",stack(held)));
                            continue;
                        }
                    }
                }
                // Do not inspect unloaded, hidden, disallowed or unexpected block entities.
                ring.add(new AwakeningRingSlot(dx,dz,"unobserved",UNKNOWN));
            }
            long tick=scope.level.getGameTime();
            if (!validTick(tick)) return absentPlan("adapter_unavailable");
            return project(scope.level, recipe, input, output, ring, pedestalStacks, vesselStacks, tick);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            rethrowFatal(failed);
            return absentPlan("adapter_unavailable");
        }
    }

    private record NativeRecipe(AwakeningRecipeView view, Recipe<?> value, Ingredient center, List<Ingredient> pedestal) {}
    private static NativeRecipe rejected(String status) {
        return new NativeRecipe(absentRecipe(status),null,null,List.of());
    }
    private static NativeRecipe recipe(ServerLevel level, String id) throws ReflectiveOperationException {
        if (!Policy.registryId(id)) return rejected("invalid_id");
        var holder=level.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
        if (holder==null) return rejected("missing_recipe");
        var recipe=holder.value();
        var type=BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        if (type==null || !TYPE.equals(type.toString())) return rejected("wrong_recipe_type");
        var api=recipe.getClass();
        if (!RECIPE.equals(api.getName()) ||
                !(api.getMethod("getAltarIngredient").invoke(recipe) instanceof Ingredient center) ||
                !(api.getMethod("getEssences").invoke(recipe) instanceof List<?> nativeEssences) ||
                nativeEssences.size()!=ROLE_SLOTS || recipe.getIngredients().size()!=2*ROLE_SLOTS) {
            return rejected("unsupported_recipe");
        }
        var current=level.registryAccess();
        var core=plainChoices(center,current);
        if (core==null) return rejected("unsupported_recipe");
        var pedestal=new ArrayList<Ingredient>();
        var requirements=new ArrayList<AwakeningRequirement>();
        var essences=new ArrayList<AwakeningStack>();
        // Exact 8.0.30 class exposes an interleaved list: essence, pedestal, essence, pedestal, ...
        // getEssences() preserves counts/components; the Ingredient entries at even indexes don't.
        for (int i=0;i<ROLE_SLOTS;i++) {
            var ing=recipe.getIngredients().get(2*i+1);
            var choices=plainChoices(ing,current);
            if (choices==null || !(nativeEssences.get(i) instanceof ItemStack essence)) return rejected("unsupported_recipe");
            pedestal.add(ing);
            requirements.add(new AwakeningRequirement(choices));
            essences.add(stack(essence));
        }
        var view=declaration(holder.id().toString(),core,requirements,essences,stack(recipe.getResultItem(current)),level.getGameTime());
        return "effective_exact".equals(view.status) ? new NativeRecipe(view,recipe,center,List.copyOf(pedestal))
                : rejected("unsupported_recipe");
    }
    private static AwakeningPlan project(ServerLevel level,NativeRecipe recipe,ItemStack input,ItemStack output,
                                List<AwakeningRingSlot> ring,List<ItemStack> ped,List<ItemStack> ess,long tick) throws ReflectiveOperationException {
        var layout=layout(ped.size(),ess.size());
        String center="unknown",pedestal="unknown",essence="unknown",nativeCheck="unknown";
        List<AwakeningDeficit> deficits=List.of();
        if (recipe.value!=null && recipe.view.tick==tick) {
            center=match(recipe.center.test(input));
            if ("observed_4_4".equals(layout)) {
                pedestal=match(ped.stream().noneMatch(ItemStack::isEmpty) && RecipeMatcher.findMatches(ped,recipe.pedestal)!=null);
                deficits=missing(recipe.value,ess);
                if (deficits!=null) {
                    essence=match(deficits.isEmpty());
                    var grid=new ArrayList<ItemStack>(9);
                    grid.add(input);
                    grid.addAll(ped);
                    grid.addAll(ess);
                    nativeCheck=match(matchesRecipe(recipe.value,CraftingInput.of(3,3,grid),level));
                } else deficits=List.of();
            }
        }
        return new AwakeningPlan("observed",recipe.view,layout,
                stack(input),stack(output),List.copyOf(ring),center,pedestal,essence,deficits,nativeCheck,tick);
    }
    @SuppressWarnings("unchecked")
    private static boolean matchesRecipe(Recipe<?> recipe,CraftingInput grid,ServerLevel level) {
        // Verified exact native class. Never call getActiveRecipe(), assemble() or getRemainingItems().
        return ((Recipe<CraftingInput>)recipe).matches(grid,level);
    }
    private static List<AwakeningDeficit> missing(Recipe<?> recipe,List<ItemStack> actual) throws ReflectiveOperationException {
        if (!(recipe.getClass().getMethod("getMissingEssences",List.class).invoke(recipe,actual) instanceof Map<?,?> deficits)
                || deficits.size()>ROLE_SLOTS) return null;
        var result=new ArrayList<AwakeningDeficit>(deficits.size());
        for (var entry : deficits.entrySet()) {
            if (!(entry.getKey() instanceof ItemStack need) || !(entry.getValue() instanceof Integer amount)
                    || need.isEmpty() || amount<1 || amount>need.getCount()) return null;
            var id=stack(need).item;
            if (!Policy.registryId(id)) return null;
            result.add(new AwakeningDeficit(id,amount));
        }
        return List.copyOf(result);
    }
    private static String match(boolean value) { return value?"matches":"mismatch"; }
    static String layout(int ped,int ess) {
        if (ped+ess!=2*ROLE_SLOTS) return "incomplete_observation";
        return ped==ROLE_SLOTS && ess==ROLE_SLOTS ? "observed_4_4" : "observed_other";
    }
    private static List<AwakeningPick> plainChoices(Ingredient ing,HolderLookup.Provider registries) throws ReflectiveOperationException {
        if (ing.isEmpty() || !Boolean.FALSE.equals(Ingredient.class.getMethod("isCustom").invoke(ing))) return null;
        var ops=registries.createSerializationContext(JsonOps.INSTANCE);
        return parseChoices(Ingredient.CODEC_NONEMPTY.encodeStart(ops,ing).result().orElse(null));
    }
    static List<AwakeningPick> parseChoices(JsonElement encoded) {
        if (encoded==null) return null;
        List<JsonElement> list=encoded.isJsonArray()?encoded.getAsJsonArray().asList():List.of(encoded);
        if (list.isEmpty() || list.size()>16) return null;
        var result=new ArrayList<AwakeningPick>();
        for (var entry : list) {
            if (!entry.isJsonObject() || entry.getAsJsonObject().size()!=1) return null;
            var kv=entry.getAsJsonObject().entrySet().iterator().next();
            var value=kv.getValue();
            if (!("item".equals(kv.getKey()) || "tag".equals(kv.getKey())) || !value.isJsonPrimitive() ||
                    !value.getAsJsonPrimitive().isString() || !Policy.registryId(value.getAsString())) return null;
            var option=new AwakeningPick(kv.getKey(),value.getAsString());
            if (!result.contains(option)) result.add(option);
        }
        return List.copyOf(result);
    }
    static AwakeningRecipeView declaration(String id,List<AwakeningPick> core,List<AwakeningRequirement> ped,List<AwakeningStack> essence,AwakeningStack out,long tick) {
        if (!Policy.registryId(id) || !validTick(tick) || core==null || core.isEmpty() || ped.size()!=ROLE_SLOTS
                || essence.size()!=ROLE_SLOTS || !plainStack(out) || essence.stream().anyMatch(s->!plainStack(s))
                || ped.stream().anyMatch(r->r==null || r.one_of.isEmpty())) return absentRecipe("unsupported_recipe");
        return new AwakeningRecipeView("effective_exact",id,List.copyOf(core),List.copyOf(ped),List.copyOf(essence),out,tick);
    }
    private static boolean plainStack(AwakeningStack stack) {
        return stack!=null && Policy.registryId(stack.item) && stack.count>0 && "default".equals(stack.components);
    }
    private static AwakeningStack stack(ItemStack stack) {
        if (stack.isEmpty()) return EMPTY;
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id==null?UNKNOWN:new AwakeningStack(id.toString(),stack.getCount(),stack.getComponentsPatch().isEmpty()?"default":"modified");
    }
    private static boolean isTile(BlockEntity tile,String suffix) {
        return tile!=null && !tile.isRemoved() && (TILE+suffix).equals(tile.getClass().getName());
    }
    private static IItemHandler inventory(BlockEntity tile,int size) throws ReflectiveOperationException {
        return tile.getClass().getMethod("getInventory").invoke(tile) instanceof IItemHandler inv && inv.getSlots()==size ? inv : null;
    }
    private record Scope(NumenPlayer body,ServerLevel level,Observer.Settings settings) {}
    private static Scope scope(ServerCall call, Feature feature) {
        if (call==null || call.isReplay() || call.her()==null) return null;
        var body=call.her();
        var level=body.serverLevel();
        if (!level.getServer().isSameThread()) return null;
        var settings=Observer.authorized(body, feature);
        return settings==null?null:new Scope(body,level,settings);
    }
    private static boolean visible(Scope scope,BlockPos pos,String block) {
        return Observer.visibleStation(scope.body,scope.settings,new Policy.Cell(pos.getX(),pos.getY(),pos.getZ()),block);
    }
    private static String modState() throws ReflectiveOperationException {
        var ma=ModList.get().getModContainerById(MOD);
        var cu=ModList.get().getModContainerById("cucumber");
        if (ma.isEmpty() || cu.isEmpty()) return "mod_unavailable";
        var version=IModInfo.class.getMethod("getVersion");
        return "8.0.30".equals(String.valueOf(version.invoke(ma.get().getModInfo())))
                && "8.0.16".equals(String.valueOf(version.invoke(cu.get().getModInfo())))?"":"version_unsupported";
    }
    private static boolean validTick(long tick) { return tick>=0 && tick<=MAX_LUA_INT; }
    static AwakeningRecipeView absentRecipe(String status) {
        return new AwakeningRecipeView(status,"",List.of(),List.of(),List.of(),UNKNOWN,-1);
    }
    static AwakeningPlan absentPlan(String status) {
        return new AwakeningPlan(status,absentRecipe(status),"incomplete_observation",UNKNOWN,UNKNOWN,
                List.of(),"unknown","unknown","unknown",List.of(),"unknown",-1);
    }
    private static void rethrowFatal(Throwable failed) {
        if (failed instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }
}
