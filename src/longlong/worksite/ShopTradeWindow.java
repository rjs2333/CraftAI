package longlong.worksite;

import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.WorkshopCommands.message;

/** Local, one-way handoff. No world, player, menu, stack or mutable chat component crosses threads.
 * The server reference is an identity token only on the client. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class ShopTradeWindow {
    private record Window(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                          int menuId, int revision, ShopSnapshot view) {}
    private static volatile Window window;

    public record Lines(Component price, Component remaining, Component goods, Component action, boolean enough) {}

    private ShopTradeWindow() {}

    static void publish(ServerPlayer player, MerchantMenu menu, ShopSnapshot view) {
        window = new Window(player.serverLevel().getServer(), player.getUUID(), player.serverLevel().dimension(),
                menu.containerId, menu.getStateId(), view);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var active = window;
        var server = event.getServer();
        if (active == null || active.server != server) return;
        var player = server.getPlayerList().getPlayer(active.owner);
        var book = player == null ? null : ShopBook.active(player);
        if (book == null || player.serverLevel().dimension() != active.dimension
                || !(player.containerMenu instanceof MerchantMenu menu) || menu.containerId != active.menuId
                || ShopTrades.live(player, menu) == null) {
            window = null;
            return;
        }
        // Slot updates immediately; external chest changes need only a bounded check four times a second.
        if (active.revision != menu.getStateId() || server.getTickCount() % 5 == 0)
            publish(player, menu, book.snapshot(player));
    }

    static void closed(ServerPlayer player, int menuId) {
        var active = window;
        if (active != null && active.menuId == menuId) clear(player);
    }

    static void clear(ServerPlayer player) {
        var active = window;
        if (active != null && active.server == player.serverLevel().getServer()
                && active.owner.equals(player.getUUID())) window = null;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        var active = window;
        if (active != null && active.server == event.getServer()) window = null;
    }

    /** Only called by the local client, with its own player and currently displayed merchant menu. */
    public static Lines read(MinecraftServer integrated, Player player, MerchantMenu menu) {
        var active = window;
        if (active == null || active.server != integrated || active.menuId != menu.containerId
                || player.containerMenu != menu || !active.owner.equals(player.getUUID())
                || player.level().dimension() != active.dimension || !player.isAlive() || player.isSpectator()) return null;
        return lines(active.view, menu);
    }

    static Lines lines(ShopSnapshot view, MerchantMenu menu) {
        var sku = BuiltInRegistries.ITEM.get(ResourceLocation.parse(view.item())).getDefaultInstance();
        var a = menu.getSlot(0).getItem();
        var b = menu.getSlot(1).getItem();
        int payment = count(a, sku) + count(b, sku);
        int carried = count(menu.getCarried(), sku);
        int bag = 0;
        // MerchantMenu: two input slots, output slot, then the 36 backpack/hotbar slots.
        for (int i = 3; i < 39; i++) bag += count(menu.getSlot(i).getItem(), sku);
        var goods = message("visit.trade_goods", payment, bag, view.stock() < 0 ? "?" : view.stock(), view.reserve());
        if (carried > 0) goods = goods.copy().append(message("visit.trade_cursor", carried));
        var name = ShopCommands.itemName(view.item());
        var offer = view.offer();
        if (offer == null)
            return new Lines(message("visit.trade_none", name), Component.empty(), goods, message("visit.trade_other"), false);

        var price = message("visit.trade_price", name, offer.cost(), offer.payout());
        var remaining = message("visit.trade_remaining", offer.remaining());
        var result = menu.getSlot(2).getItem();
        int need = offer.cost() - payment - bag - carried;
        Component action;
        if (offer.remaining() == 0) action = message("visit.trade_sold_out");
        else if (payment >= offer.cost() && (a.isEmpty() || b.isEmpty()) && result.is(Items.EMERALD)
                && result.getCount() == offer.payout() && result.getComponentsPatch().isEmpty())
            action = message("visit.trade_take");
        else if (payment >= offer.cost()) action = message("visit.trade_check");
        else if (need <= 0) action = message("visit.trade_load");
        else if (view.stock() < 0) action = message("visit.trade_unknown");
        else {
            int missing = need - Math.max(0, view.stock() - view.reserve());
            action = missing > 0 ? message("visit.trade_missing", missing) : message("visit.trade_collect", need);
        }
        return new Lines(price, remaining, goods, action, offer.remaining() > 0 && need <= 0);
    }

    private static int count(ItemStack stack, ItemStack sku) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, sku) ? stack.getCount() : 0;
    }
}
