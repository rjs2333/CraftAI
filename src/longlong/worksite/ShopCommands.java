package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import static longlong.worksite.WorkshopCommands.message;

@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class ShopCommands {
    private ShopCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("shop")
                .executes(c -> status(c.getSource()))
                .then(Commands.literal("status").executes(c -> status(c.getSource())))
                .then(Commands.literal("first").executes(c -> first(c.getSource())))
                .then(Commands.literal("close").executes(c -> close(c.getSource())))
                .then(Commands.literal("invite").executes(c -> ShopVisits.invite(c.getSource())))
                .then(Commands.literal("visit").executes(c -> ShopVisits.status(c.getSource())))
                .then(Commands.literal("cancel").executes(c -> ShopVisits.cancel(c.getSource())))
                .then(Commands.literal("hand").then(Commands.argument("reserve", IntegerArgumentType.integer(0, 36_000_000))
                        .executes(c -> open(c.getSource(), null, IntegerArgumentType.getInteger(c, "reserve")))))
                .then(Commands.literal("open").then(Commands.argument("item", ResourceLocationArgument.id())
                        .suggests((c, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                        .then(Commands.argument("reserve", IntegerArgumentType.integer(0, 36_000_000))
                                .executes(c -> open(c.getSource(), ResourceLocationArgument.getId(c, "item"),
                                        IntegerArgumentType.getInteger(c, "reserve"))))));
    }

    private static int open(CommandSourceStack source, ResourceLocation item, int keep) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!ShopCounter.authorized(player)) return fail(source, "shop.disabled");
        if (item == null) {
            // 'hand' is an explicit, one-off sample. Do not consume it or silently discard a custom name or components.
            var sample = player.getMainHandItem();
            if (sample.isEmpty() || !sample.getComponentsPatch().isEmpty()) return fail(source, "shop.sample");
            item = BuiltInRegistries.ITEM.getKey(sample.getItem());
        }
        if (!Policy.registryId(item.toString()) || !BuiltInRegistries.ITEM.containsKey(item)
                || BuiltInRegistries.ITEM.get(item) == Items.AIR) {
            source.sendFailure(message("unknown_item", item));
            return 0;
        }
        var counter = ShopCounter.aimed(player);
        if (counter == null) return fail(source, "shop.chest");
        ShopTradeWindow.clear(player);
        ShopVisits.end(player, "visit.reopened");
        ShopBook.of(player).open(counter, item.toString(), keep);
        if (BaseOperations.syncStall(player))
            source.sendSuccess(() -> JournalAction.text("shared_stopped"), false);
        source.sendSuccess(() -> message("shop.opened"), false);
        String product = item.toString();
        String target = StarTown.stockTarget(product, counter.stock(player, product), counter.minimum(player, product, keep));
        if (target != null) StarEvents.emit(player, "shop_stock", target, 1);
        return status(source);
    }

    private static int close(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        ShopTradeWindow.clear(source.getPlayer());
        ShopVisits.end(source.getPlayer(), "visit.closed");
        ShopBook.of(source.getPlayer()).close();
        if (BaseOperations.stop(source.getPlayer()))
            source.sendSuccess(() -> message("base.stopped"), false);
        source.sendSuccess(() -> message("shop.closed"), false);
        return 1;
    }

    private static int fail(CommandSourceStack source, String key) {
        source.sendFailure(message(key));
        return 0;
    }

    private static int status(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!ShopCounter.authorized(player)) return fail(source, "shop.disabled");
        var book = ShopBook.of(player);
        boolean open = ShopBook.active(player) != null;
        if (!open) {
            if (book.itemId().isEmpty()) {
                source.sendSuccess(() -> message("shop.instructions"), false);
            } else {
                String draft = "/craftai shop open " + book.itemId() + " " + book.reserve();
                var link = message("shop.reopen").copy().withStyle(s -> s.withColor(ChatFormatting.AQUA)
                        .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, draft)));
                source.sendSuccess(() -> message("shop.closed_plan", itemName(book.itemId()), book.reserve(), link), false);
            }
        } else {
            var reading = book.snapshot(player);
            source.sendSuccess(() -> stock(reading), false);
        }
        if (!book.itemId().isEmpty()) {
            var totals = book.totals(null);
            var ledger = message("shop.ledger", itemName(book.itemId()), totals.sales(), totals.earned()).copy();
            if (book.opening() != null) ledger.append(" ").append(message("shop.first_link").copy()
                    .withStyle(s -> s.withColor(ChatFormatting.AQUA)
                            .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, "/craftai shop first"))));
            source.sendSuccess(() -> ledger, false);
            if (totals.sales() > 0)
                source.sendSuccess(() -> message("shop.last", totals.lastCost(), totals.lastPayout()), false);
            if (open && totals.sales() > 0 && WorkshopConfig.enabled(WorkshopFeatures.Feature.COOPERATION))
                source.sendSuccess(() -> ShopVisits.progress(player, book), false);
        }
        return 1;
    }

    private static int first(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!ShopCounter.authorized(player)) return fail(source, "shop.disabled");
        var book = ShopBook.existing(player);
        if (book == null || !book.hasSale()) return fail(source, "shop.not_yet");
        if (book.opening() == null) return fail(source, "shop.legacy");
        source.sendSuccess(() -> firstLine(book.opening()), false);
        return 1;
    }

    static Component firstLine(ShopBook.Opening sale) {
        var job = ResourceLocation.parse(sale.profession());
        var buyer = job.getNamespace().equals("minecraft") && BuiltInRegistries.VILLAGER_PROFESSION.containsKey(job)
                ? Component.translatable("entity.minecraft.villager." + job.getPath())
                : Component.translatable("entity.minecraft.villager");
        return message("shop.first", sale.day(), buyer, itemName(sale.product()), sale.cost(), sale.payout());
    }

    // Open/load already validate the ID. A saved product can outlive its mod.
    static Component itemName(String itemId) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(itemId))
                .map(Item::getDescription).orElseGet(() -> Component.literal(itemId));
    }

    private static Component stock(ShopSnapshot view) {
        if (view.stock() < 0) return message("shop.unreadable");
        return message("shop.stock", itemName(view.item()), view.stock(), view.reserve());
    }

    // The player cannot type slash commands while trading. Leave one summary in chat per menu.
    @SubscribeEvent
    public static void opened(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getContainer() instanceof MerchantMenu menu)
                || player.containerMenu != menu) return;
        var book = ShopBook.active(player);
        if (book == null) return;
        var view = book.snapshot(player);
        if (ShopTrades.live(player, menu) != null) ShopTradeWindow.publish(player, menu, view);
        var quote = view.offer();
        if (quote == null) {
            player.sendSystemMessage(message("shop.no_offer", itemName(view.item())));
            return;
        }
        player.sendSystemMessage(message(view.totals().returning() ? "shop.regular" : "shop.quote",
                quote.cost(), itemName(view.item()), quote.payout(), quote.remaining()));
        if (quote.remaining() == 0) player.sendSystemMessage(message("shop.sold_out"));
        else if (view.availableTrades() > 0)
            player.sendSystemMessage(message("shop.ready", view.stock(), view.reserve(), view.availableTrades()));
        else {
            var lines = ShopTradeWindow.lines(view, menu);
            player.sendSystemMessage(message("visit.trade_chat", lines.goods(), lines.action()));
        }
    }
}
