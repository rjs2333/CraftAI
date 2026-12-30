package longlong.worksite;

import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Only player-facing facts cross to the local client. Never retain an inventory or a live permission. */
public record CampPage(MinecraftServer server, UUID owner, boolean configured, boolean till, boolean bench,
                       boolean path, int lit, boolean inspected, boolean working, boolean remote,
                       int keep, int price, int limit, String reason, Item product,
                       long sales, long earned, long crafted, int requested, int made, boolean cancelled,
                       int stock, int shiftSales, String priority, String annex, int built, int needed, int ideas,
                       List<Line> receipts, LanternWalk walk, String buildingPreference) {
    public record Line(long id, long day, String event, Item item, int quantity, int earned) {}

    static CampPage read(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        BaseBook b = ShopCounter.authorized(owner) ? BaseBook.find(owner) : null;
        if (b == null) b = new BaseBook();
        boolean configured = b.grant != null;
        var receipts = b.receipts.stream().skip(Math.max(0, b.receipts.size() - 5))
                .map(r -> new Line(r.number(), r.day(), r.action(),
                        net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                                net.minecraft.resources.ResourceLocation.parse(r.item())), r.quantity(), r.earned()))
                .toList();
        var product = configured ? b.item() : owner.getMainHandItem().getItem();
        int price = product == Items.STICK ? 32 : product == Items.IRON_INGOT ? 4 : 24;
        BaseAnnex annex = b.annex;
        return new CampPage(server, owner.getUUID(), configured, b.till != null, b.bench != null,
                b.road != null, b.lamps(), b.inspected, b.open, b.qq, configured ? b.keep(product) : 3,
                configured ? b.price : price, b.limit, b.reason, product, b.sold, b.earnings, b.produced,
                b.requested, b.delivered, b.cancelled, b.observed < 0 ? -1 : b.stock, b.salesThisShift(owner), b.focus,
                annex == null ? "" : annex.design(), annex == null ? 0 : annex.built(),
                annex == null ? 0 : annex.count(), BaseIdeas.remaining(b), receipts, LanternWalk.read(owner, b),
                b.preferences.annex());
    }

    public static CampPage current(MinecraftServer server, UUID owner) {
        var player = server.getPlayerList().getPlayer(owner);
        return player != null && !server.isPublished() && server.isSingleplayerOwner(player.getGameProfile())
                ? read(player) : null;
    }
}
