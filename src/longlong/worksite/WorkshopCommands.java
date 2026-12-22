package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.Arrays;
import longlong.ledger.BagTarget;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Local owner tools; no model, transport, files, recipes learned or changed, or other inventory read. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class WorkshopCommands {
    private static final String TEXT = "craftai.command.";
    private WorkshopCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("craftai").requires(WorkshopCommands::localOwner)
                .executes(c -> help(c.getSource()))
                .then(Commands.literal("connect").executes(c -> connect(c.getSource())))
                .then(Commands.literal("allow-follow").executes(c -> followPermission(c.getSource(), true)))
                .then(Commands.literal("disallow-follow").executes(c -> followPermission(c.getSource(), false)))
                .then(Commands.literal("allow-delivery").executes(c -> deliveryPermission(c.getSource(), true)))
                .then(Commands.literal("disallow-delivery").executes(c -> deliveryPermission(c.getSource(), false)))
                .then(Commands.literal("disconnect").executes(c -> disconnect(c.getSource())))
                .then(Commands.literal("recipe").then(Commands.argument("id", ResourceLocationArgument.id())
                        .suggests((c, b) -> SharedSuggestionProvider.suggestResource(
                                c.getSource().getRecipeNames(), b))
                        .executes(c -> recipe(c.getSource(), ResourceLocationArgument.getId(c, "id")))))
                .then(Commands.literal("bag").then(Commands.argument("item", ResourceLocationArgument.id())
                        .suggests((c, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                        .then(Commands.argument("target", IntegerArgumentType.integer(1, 36_000_000))
                                .executes(c -> bag(c.getSource(), ResourceLocationArgument.getId(c, "item"),
                                        IntegerArgumentType.getInteger(c, "target")))))));
    }

    static boolean localOwner(CommandSourceStack source) {
        var player = source.getPlayer();
        return player != null && source.getServer().getPlayerList().getPlayer(player.getUUID()) == player
                && !source.getServer().isDedicatedServer() && !source.getServer().isPublished()
                && source.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    private static int help(CommandSourceStack source) {
        if (!localOwner(source)) return 0;
        source.sendSuccess(() -> message("help", WorkshopConfig.profileLabel()), false);
        return 1;
    }

    private static int recipe(CommandSourceStack source, ResourceLocation id) {
        if (!localOwner(source)) return 0;
        if (!WorkshopConfig.enabled(Feature.RECIPES)) return failure(source, "recipes_disabled");
        var level = source.getLevel();
        var match = level.getRecipeManager().byKey(id);
        if (match.isEmpty()) return failure(source, "unknown_recipe", id);
        var recipe = match.get().value();
        try {
            var result = recipe.getResultItem(level.registryAccess());
            if (result.isEmpty() || recipe.isSpecial()) return failure(source, "dynamic_recipe", id);
            var ingredients = recipe.getIngredients().stream().filter(i -> !i.isEmpty())
                    .limit(9).map(WorkshopCommands::showIngredient).toList();
            source.sendSuccess(() -> message("recipe", id, result.getCount(),
                    result.getHoverName(), BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())), false);
            if (!ingredients.isEmpty()) {
                source.sendSuccess(() -> message("ingredients", String.join(" + ", ingredients)), false);
            }
            return 1;
        } catch (RuntimeException unavailable) {
            return failure(source, "dynamic_recipe", id);
        }
    }

    private static String showIngredient(Ingredient ingredient) {
        var stacks = ingredient.getItems();
        String ids = Arrays.stream(stacks).limit(3).map(ItemStack::getItem)
                .map(BuiltInRegistries.ITEM::getKey).map(Object::toString)
                .distinct().reduce((a,b) -> a + " / " + b).orElse("?");
        return stacks.length > 3 ? ids + " / …" : ids;
    }

    private static int bag(CommandSourceStack source, ResourceLocation id, int target) {
        if (!localOwner(source)) return 0;
        if (!WorkshopConfig.enabled(Feature.INVENTORY)) return failure(source, "inventory_disabled");
        if (!BuiltInRegistries.ITEM.containsKey(id)) return failure(source, "unknown_item", id);
        var owner = (ServerPlayer) source.getEntity();
        long quantity = count(owner, id);
        long shortfall = BagTarget.shortfall(quantity, target);
        source.sendSuccess(() -> message("bag", id, quantity, target, shortfall), false);
        return 1;
    }

    static long count(Player player, ResourceLocation id) {
        return player.getInventory().items.stream().filter(stack -> !stack.isEmpty()
                && id.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))).mapToLong(ItemStack::getCount).sum();
    }

    private static int connect(CommandSourceStack source) {
        if (!localOwner(source)) return 0;
        if (!WorkshopConfig.enabled(Feature.COOPERATION)) return failure(source, "cooperation_disabled");
        var owner = (ServerPlayer) source.getEntity();
        var eyes = owner.getEyePosition();
        var ray = owner.getViewVector(1.0F).scale(Math.min(6.0D, owner.entityInteractionRange()));
        var hitBlock = owner.serverLevel().clip(new ClipContext(eyes, eyes.add(ray), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, owner));
        var end = hitBlock.getType() == HitResult.Type.MISS ? eyes.add(ray) : hitBlock.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(owner, eyes, end, owner.getBoundingBox().expandTowards(ray)
                .inflate(1.0D), entity -> entity.isPickable() && !entity.isSpectator(), eyes.distanceToSqr(end));
        if (hit == null || !(hit.getEntity() instanceof NumenPlayer companion) || !DesktopScopeApi.bind(owner, companion))
            return failure(source, "look_at_companion");
        source.sendSuccess(() -> message("connected", companion.getDisplayName()), false);
        return 1;
    }

    private static int followPermission(CommandSourceStack source, boolean enable) {
        if (!localOwner(source)) return 0;
        if (!DesktopScopeApi.setFollow((ServerPlayer)source.getEntity(), enable))
            return failure(source, "follow_needs_connection");
        source.sendSuccess(() -> message(enable ? "follow_enabled" : "follow_disabled"), false);
        return 1;
    }

    private static int deliveryPermission(CommandSourceStack source, boolean enable) {
        if (!localOwner(source)) return 0;
        if (!DesktopScopeApi.setDelivery((ServerPlayer)source.getEntity(), enable))
            return failure(source, "delivery_needs_connection");
        source.sendSuccess(() -> message(enable ? "delivery_enabled" : "delivery_disabled"), false);
        return 1;
    }

    private static int disconnect(CommandSourceStack source) {
        if (!localOwner(source)) return 0;
        DesktopScopeApi.unbind((ServerPlayer) source.getEntity());
        source.sendSuccess(() -> message("disconnected"), false);
        return 1;
    }

    private static int failure(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(message(key, args));
        return 0;
    }

    /** Minecraft's network component codec permits primitive values and components,
     * not ResourceLocation or arbitrary Java objects. Preserve localization and
     * numeric arguments while converting unsupported values to their display text. */
    static Component message(String key, Object... args) {
        return Component.translatableEscape(TEXT + key, args);
    }
}
