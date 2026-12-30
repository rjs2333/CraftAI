package longlong.worksite;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

/** A single visit, not a permission. Both reads run on the integrated server, returning only display data. */
public record JournalPicker(MinecraftServer server, UUID owner, ResourceKey<Level> dimension) {
    public enum State { READY, LIMITED, DENIED, FAILED }
    public record Results<T>(State state, List<T> rows) {
        static <T> Results<T> denied() { return new Results<>(State.DENIED, List.of()); }
        public static <T> Results<T> failed() { return new Results<>(State.FAILED, List.of()); }
    }

    public record Stock(ResourceLocation item, long count) {}
    public record Choice(ResourceLocation product, ResourceLocation recipe, Component method, int amount,
                         List<ResourceLocation> samples) {}

    private ServerPlayer player() {
        if (!server.isSameThread()) return null;
        var player = server.getPlayerList().getPlayer(owner);
        if (player == null || !player.isAlive() || player.isSpectator()
                || !player.serverLevel().dimension().equals(dimension)
                || !WorkshopCommands.localOwner(player.createCommandSourceStack())) return null;
        return player;
    }

    /** Match the bag query's main inventory + hotbar and item-ID semantics. Never export a live stack. */
    public Results<Stock> bag() {
        var player = player();
        if (player == null || !WorkshopConfig.enabled(WorkshopFeatures.Feature.INVENTORY)) return Results.denied();
        var counts = new LinkedHashMap<ResourceLocation, Long>();
        for (var stack : player.getInventory().items) {
            if (!stack.isEmpty()) counts.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()),
                    (long) stack.getCount(), Long::sum);
        }
        return new Results<>(State.READY,
                counts.entrySet().stream().map(e -> new Stock(e.getKey(), e.getValue())).toList());
    }

    private PantryRecipes recipeBook() {
        var player = player();
        if (player == null || !Pantry.allowed(player.createCommandSourceStack(), false)) return null;
        return Pantry.recipes(player);
    }

    public Results<Choice> recipes(ResourceLocation product) {
        var book = recipeBook();
        return book == null ? Results.denied() : recipes(book, product);
    }

    public Results<Choice> lookup(ResourceLocation id) {
        var book = recipeBook();
        return book == null ? Results.denied() : lookup(book, id);
    }

    /** Direct by-key access includes readable machine recipes without indexing their other recipes. */
    static Results<Choice> lookup(PantryRecipes book, ResourceLocation id) {
        var result = book.lookup(id).map(JournalPicker::choice);
        return new Results<>(book.partial() || book.expired() ? State.LIMITED : State.READY,
                result.stream().toList());
    }

    /** Keep every matching holder's own ID; a product ID is never a fallback recipe ID. */
    static Results<Choice> recipes(PantryRecipes book, ResourceLocation product) {
        var item = BuiltInRegistries.ITEM.getOptional(product).orElse(Items.AIR);
        if (item == Items.AIR) return new Results<>(State.READY, List.of());
        book.index();
        var routes = book.routes(new PantryRecipes.Key(new ItemStack(item)));
        routes.sort(Comparator.comparing(PantryRecipes.Recipe::usable).reversed()
                .thenComparing(PantryRecipes.Recipe::id));
        var choices = routes.stream().map(JournalPicker::choice).toList();
        return new Results<>(book.partial() || book.expired() ? State.LIMITED : State.READY, choices);
    }

    private static Choice choice(PantryRecipes.Recipe route) {
        var samples = route.slots().stream().filter(slot -> !slot.options().isEmpty())
                .map(slot -> slot.options().getFirst().id()).distinct().toList();
        return new Choice(route.output().id(), route.id(), method(route), route.yield(), samples);
    }

    private static Component method(PantryRecipes.Recipe route) {
        // The same ore can have a furnace and a blast furnace recipe with identical input and output icons.
        var type = route.holder().value().getType();
        if (type == RecipeType.SMELTING) return Items.FURNACE.getDescription();
        if (type == RecipeType.BLASTING) return Items.BLAST_FURNACE.getDescription();
        if (type == RecipeType.SMOKING) return Items.SMOKER.getDescription();
        if (type == RecipeType.CAMPFIRE_COOKING) return Items.CAMPFIRE.getDescription();
        if (type == RecipeType.SMITHING) return Items.SMITHING_TABLE.getDescription();
        return PantryView.text("kind." + route.kind().name().toLowerCase(Locale.ROOT));
    }
}
