package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Exact stock component identity. Live altar ingredients are evaluated independently by StarAltar. */
public final class AtmAlloyApi {
    private static final String ID = "allthemodium:unobtainium_vibranium_alloy_block";
    // Standard ATM10 8.7 runic_multis/recipes/star_altar.js. On 1.21.1 the custom_name
    // persistent FLAT_CODEC takes a JSON string whose contents are the styled Component JSON.
    private static final String SIGNATURE = """
            {"id":"allthemodium:unobtainium_vibranium_alloy_block","components":{
              "minecraft:enchantments":{"levels":{"minecraft:unbreaking":1}},
              "minecraft:custom_name":"{\\"extra\\":[{\\"italic\\":false,\\"text\\":\\"Awakened Unobtainium-Vibranium Alloy Block\\"}],\\"text\\":\\"\\"}"
            }}
            """;
    private static final int FIRST_STAR_TARGET = 2;
    private AtmAlloyApi() {}

    public record Result(
            @Doc("observed, item_unavailable, signature_unavailable or unavailable. Negative means not observed.") String status,
            @Doc("Unmodified block quantity in your own main inventory and hotbar.") long ordinary,
            @Doc("Exact ATM10 8.7 Awakened block quantity in that inventory.") long awakened,
            @Doc("Same item ID with any different component set; not counted as Awakened.") long other,
            @Doc("Stock ATM10 8.7 first-star reference target, not a live recipe lookup.") int stock_target,
            @Doc("Stock target minus exact Awakened quantity, floored at zero; -1 when not observed.") long stock_shortfall,
            @Doc("Current world observation tick; -1 when unavailable.") long tick) {}

    @Fn("Read your own present alloy blocks in three component-distinct groups. Uses the stock ATM10 8.7 signature and target, not current recipe or production eligibility.")
    @Example("return workshop.atm.awakened_alloy()")
    public static Result awakened_alloy(ServerCall call) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null || !body.serverLevel().getServer().isSameThread()) return unavailable("unavailable");
        var settings = Observer.authorized(body, Feature.INVENTORY);
        if (settings == null || !settings.bag()) return unavailable("unavailable");

        var id = ResourceLocation.parse(ID);
        if (!BuiltInRegistries.ITEM.containsKey(id)) return unavailable("item_unavailable");
        var item = BuiltInRegistries.ITEM.get(id);
        var level = body.serverLevel();
        var plain = new ItemStack(item);
        var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var decoded = ItemStack.SINGLE_ITEM_CODEC.parse(ops, JsonParser.parseString(SIGNATURE)).result();
        if (decoded.isEmpty()) return unavailable("signature_unavailable");
        var awakened = decoded.get();
        if (!awakened.is(item) || ItemStack.isSameItemSameComponents(plain, awakened)) {
            return unavailable("signature_unavailable");
        }
        var counts = group(body.getInventory().items, s -> !s.isEmpty() && s.is(item),
                ItemStack::isSameItemSameComponents, ItemStack::getCount, plain, awakened);
        return observed(counts, level.getGameTime());
    }

    static Result unavailable(String status) {
        return new Result(status, -1, -1, -1, FIRST_STAR_TARGET, -1, -1);
    }

    record Counts(long ordinary, long variant, long other) {}

    static Result observed(Counts counts, long tick) {
        if (tick < 0) return unavailable("unavailable");
        return new Result("observed", counts.ordinary(), counts.variant(), counts.other(), FIRST_STAR_TARGET,
                Math.max(0, FIRST_STAR_TARGET - counts.variant()), tick);
    }

    /** Group by complete native stack identity, without knowledge of the pack's signature or target. */
    static <S> Counts group(Iterable<S> items, Predicate<S> sameItem, BiPredicate<S, S> sameComponents,
                           ToIntFunction<S> count, S plain, S variant) {
        long nPlain = 0, nVariant = 0, nOther = 0;
        for (var stack : items) {
            if (!sameItem.test(stack)) continue;
            int n = count.applyAsInt(stack);
            if (n <= 0) continue;
            if (sameComponents.test(stack, plain)) nPlain += n;
            else if (sameComponents.test(stack, variant)) nVariant += n;
            else nOther += n;
        }
        return new Counts(nPlain, nVariant, nOther);
    }
}
