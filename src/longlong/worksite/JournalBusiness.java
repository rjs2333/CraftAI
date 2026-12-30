package longlong.worksite;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** Per-world restrictions on existing grants. No station, grant or open flag is accepted from the GUI. */
public final class JournalBusiness {
    private JournalBusiness() {}

    public record Preferences(boolean autoStock, boolean autoTorches, String annex) {
        public static final Preferences DEFAULT = new Preferences(true, true, "auto");
        public static final Preferences RESTRICTED = new Preferences(false, false, "off");

        public Preferences {
            if (!valid(annex)) throw new IllegalArgumentException("Unknown annex preference");
        }

        private static boolean valid(String choice) {
            return "auto".equals(choice) || "counter".equals(choice) || "arch".equals(choice) || "off".equals(choice);
        }

        /** A new design can change the footprint even if it uses less wood. */
        public boolean relaxes(Preferences previous) {
            return autoStock && !previous.autoStock || autoTorches && !previous.autoTorches
                    || !annex.equals("off") && !annex.equals(previous.annex);
        }

        static Preferences read(CompoundTag book) {
            // Only the complete absence of the new field denotes the original 0.4 behavior.
            if (!book.contains("business")) return DEFAULT;
            CompoundTag tag = book.getCompound("business");
            if (!flag(tag, "stock") || !flag(tag, "torches") || !valid(tag.getString("annex"))) return null;
            return new Preferences(tag.getBoolean("stock"), tag.getBoolean("torches"), tag.getString("annex"));
        }

        private static boolean flag(CompoundTag tag, String key) {
            return tag.contains(key, Tag.TAG_BYTE) && (tag.getByte(key) == 0 || tag.getByte(key) == 1);
        }

        void write(CompoundTag book) {
            var tag = new CompoundTag();
            tag.putBoolean("stock", autoStock);
            tag.putBoolean("torches", autoTorches);
            tag.putString("annex", annex);
            book.put("business", tag);
        }
    }

    public record Product(Component name, int price, int reserve, int keep, Component shared, int sharedReserve,
                          int observedStock, int autoMade, Component ingredients) {}
    public record Order(long number, int requested, int delivered, boolean cancelled) {
        public boolean pending() { return !cancelled && delivered < requested; }
    }
    public record Road(BlockPos start, BlockPos end, int lamps, int made, boolean inspected) {}
    public record Plot(BlockPos from, BlockPos to, String design, int built, int count) {}
    public record Shop(String dimension, BlockPos goods, BlockPos till, BlockPos bench, Road road, Plot plot,
                       boolean open, boolean departing, Component activity, String focus, Product product,
                       Order order, long sold, long earnings) {}
    public record Snapshot(UUID revision, Preferences preferences, boolean enabled, int limit, int trades, Shop shop) {}
    public enum Result { READY, SAVED, PAUSED, STALE, UNAVAILABLE }
    public record Reply(Result result, Snapshot view) {}

    public static MutableComponent text(String key, Object... args) {
        return Component.translatable("craftai.journal.business." + key, args);
    }

    /** Server thread, after the journal's local-owner check. A read never creates a book. */
    public static Preferences preferences(ServerPlayer owner) {
        var b = BaseBook.find(owner);
        return b == null ? Preferences.DEFAULT : b.preferences;
    }

    /** Summary for open/depart reviews; zero means reuse the stored limit, just like base open. */
    public static Component terms(ServerPlayer owner, int limit) {
        var b = BaseBook.find(owner);
        if (b == null || b.grant == null) return text("setup");
        var shop = describe(owner, b);
        var result = text("terms.focus", focus(shop.focus()))
                .append("\n").append(stockTerms(shop, b.preferences, limit > 0 ? limit : b.limit))
                .append("\n").append(torchTerms(shop, b.preferences))
                .append("\n").append(annexTerms(shop.plot(), b.preferences));
        if (b.stallReserve > 0) result.append("\n").append(text("terms.shared", shop.product().shared(),
                b.stallReserve, shop.product().keep()));
        if (b.pending()) {
            int remaining = b.requested - b.delivered;
            result.append("\n").append(text("terms.order", b.orderNumber, remaining,
                    BaseWorkshop.orderCost(owner, b.item(), remaining)));
        }
        return result;
    }

    public static Component focus(String name) {
        return Component.translatable("craftai.command.base.focus." + name);
    }

    public static Component stockTerms(Shop shop, Preferences preferences, int limit) {
        if (!preferences.autoStock()) return text("stock.manual");
        if (shop == null) return text("stock.next");
        var product = shop.product();
        if (product.ingredients() == null) return text("stock.unsupported");
        if (shop.bench() == null) return text("stock.no_bench", product.ingredients());
        return text("stock.cap", product.autoMade(), limit * product.price(), product.ingredients());
    }

    public static Component torchTerms(Shop shop, Preferences preferences) {
        if (!preferences.autoTorches()) return text("road.existing");
        if (shop == null || shop.road() == null) return text("road.unmarked");
        if (shop.road().lamps() == 3 || shop.road().made() >= 3) return text("road.enough");
        return text(shop.bench() == null ? "road.no_bench" : "road.craft", shop.road().made());
    }

    public static Component annexTerms(Plot plot, Preferences preferences) {
        String choice = preferences.annex();
        if (choice.equals("off")) return text("build.off");
        if (plot == null) return text("build.unmarked", text("build." + choice));
        var bounds = text("bounds", plot.from().toShortString(), plot.to().toShortString());
        if (plot.built() == 0) return text("build.ready", bounds, text("build." + choice));
        var design = text("design." + plot.design());
        if (plot.built() == plot.count()) return text("build.done", design, plot.built());
        if (!choice.equals("auto") && !choice.equals(plot.design()))
            return text("build.locked", design, plot.built(), plot.count());
        return text("build.remaining", bounds, design, plot.count() - plot.built());
    }

    private static Component activity(BaseBook b) {
        if (b.reason.equals("audit")) return Component.translatable("craftai.command.base.reason.audit");
        if (!b.open) return text("idle");
        return switch (b.reason) {
            case "bench", "inspect" -> text("activity." + b.reason);
            case "wood" -> b.annex != null && b.annex.canBuild(b.preferences)
                    ? text("activity.wood", b.annex.minimumPlanks(b.preferences)) : text("activity.no_build");
            case "material" -> !b.preferences.autoTorches() && b.road != null && !b.pending()
                    ? text("activity.material") : Component.translatable("craftai.command.base.reason.material");
            default -> Component.translatable("craftai.command.base.reason." + b.reason);
        };
    }

    private static Shop describe(ServerPlayer owner, BaseBook b) {
        var plot = b.annex == null ? null : b.annex.view();
        var road = b.road == null ? null : new Road(b.road, b.tile(6), b.lamps(), b.roadMade, b.inspected);
        var shared = b.stallReserve > 0 ? ShopCommands.itemName(b.stallItem) : null;
        var order = new Order(b.orderNumber, b.requested, b.delivered, b.cancelled);
        var product = new Product(ShopCommands.itemName(b.product), b.price, b.reserve, b.keep(b.item()),
                shared, b.stallReserve, b.open && b.observed >= 0 ? b.stock : -1,
                b.shift == BaseBook.currentShift(owner) ? b.autoMade : 0, BaseWorkshop.inputs(b.item()));
        return new Shop(b.dimension, b.goods, b.till, b.bench, road, plot, b.open, b.departure != null,
                activity(b), b.focus, product, order, b.sold, b.earnings);
    }

    private static Snapshot snapshot(ServerPlayer owner, BaseBook b) {
        boolean enabled = BaseOperations.allowed(owner) && WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES);
        if (b == null) return new Snapshot(null, Preferences.DEFAULT, enabled, 2, 0, null);
        return new Snapshot(b.reviewRevision, b.preferences, enabled, b.limit, b.salesThisShift(owner),
                b.grant == null ? null : describe(owner, b));
    }

    private static ServerPlayer owner(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        if (!server.isSameThread() || !server.isRunning() || server.isDedicatedServer() || server.isPublished())
            return null;
        var owner = server.getPlayerList().getPlayer(id);
        return owner != null && owner.isAlive() && !owner.isSpectator()
                && owner.serverLevel().dimension().equals(dimension)
                && WorkshopCommands.localOwner(owner.createCommandSourceStack()) ? owner : null;
    }

    public static Reply read(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        var owner = owner(server, id, dimension);
        return owner == null ? new Reply(Result.UNAVAILABLE, null)
                : new Reply(Result.READY, snapshot(owner, BaseBook.find(owner)));
    }

    public static Reply save(MinecraftServer server, UUID id, ResourceKey<Level> dimension,
                             UUID expected, Preferences next) {
        var owner = owner(server, id, dimension);
        if (owner == null) return new Reply(Result.UNAVAILABLE, null);
        var b = BaseBook.find(owner);
        if (!Objects.equals(expected, b == null ? null : b.reviewRevision))
            return new Reply(Result.STALE, snapshot(owner, b));
        if (b == null) b = BaseBook.of(owner);
        boolean wasOpen = b.open;
        b.prefer(next);
        return new Reply(wasOpen && !b.open ? Result.PAUSED : Result.SAVED, snapshot(owner, b));
    }
}
