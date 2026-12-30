package longlong.worksite;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import longlong.worksite.WishBook.Idea;
import longlong.worksite.WishBook.State;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.WorkshopCommands.message;

/** Optional personal goals. No timer or repeated prompting; only a requested ride is sampled. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class Wishes {
    private Wishes() {}

    private record Ride(ServerPlayer player, Minecart cart, Vec3 start, Vec3 previous, int tick) {}
    private static final Map<MinecraftServer, Ride> RIDES = new IdentityHashMap<>();

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("wish").executes(c -> run(c.getSource(), "status", null));
        for (var op : List.of("status", "list", "offer"))
            root.then(Commands.literal(op).executes(c -> run(c.getSource(), op, null)));
        for (var op : List.of("accept", "later", "pass", "move", "check")) {
            var action = Commands.literal(op).executes(c -> run(c.getSource(), op, null));
            for (var idea : Idea.values())
                action.then(Commands.literal(idea.key()).executes(c -> run(c.getSource(), op, idea)));
            root.then(action);
        }
        var choose = Commands.literal("choose");
        for (var idea : Idea.values())
            choose.then(Commands.literal(idea.key()).executes(c -> run(c.getSource(), "choose", idea)));
        return root.then(choose);
    }

    private static boolean allowed(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        var server = player.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(player.getGameProfile())
                && server.getPlayerList().getPlayer(player.getUUID()) == player && WorkshopConfig.enabled(Feature.LEARNING);
    }

    private static boolean hasSale(ServerPlayer player) {
        if (!WorkshopConfig.enabled(Feature.INVENTORY)) return false;
        var shop = ShopBook.existing(player);
        return shop != null && shop.hasSale();
    }

    static String summary(ServerPlayer player) {
        if (!allowed(player)) return "";
        return view(player).summary(hasSale(player), Journey.hasMemory(player));
    }

    private static WishBook view(ServerPlayer player) {
        var book = WishBook.get(player, false);
        return book == null ? new WishBook() : book;
    }

    private static int run(CommandSourceStack source, String op, Idea selected) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!allowed(player)) return fail(player, "disabled");
        var book = view(player);
        if (op.equals("list")) {
            boolean sale = hasSale(player), memory = Journey.hasMemory(player);
            for (var idea : Idea.values()) {
                var entry = book.entry(idea);
                var state = entry != null ? entry.state().key() : idea.available(sale, memory) ? "new" : "locked";
                say(player, "row", link("choose " + idea.key(), "name." + idea.key()), text("state." + state));
            }
            return 1;
        }
        if (op.equals("status")) return show(player, book);
        if (op.equals("offer") || op.equals("choose")) {
            boolean sale = hasSale(player), memory = Journey.hasMemory(player);
            if (selected == null) selected = book.suggest(sale, memory);
            if (selected == null) return fail(player, "all");
            book = WishBook.get(player, true);
            if (!book.choose(selected, sale, memory)) return fail(player, "need." + selected.key());
            RIDES.remove(source.getServer());
            return show(player, book);
        }
        var idea = book.current();
        if (selected != null && selected != idea) return fail(player, "stale");
        if (idea == null) return fail(player, "none");
        var entry = book.entry(idea);
        if (op.equals("check")) {
            if (entry.state() == State.DONE) {
                say(player, "already", entry.day(), link("list"));
                return 0;
            }
            if (entry.state() != State.ACCEPTED) return fail(player, "not_accepted");
            if (!entry.place().dimension().equals(player.serverLevel().dimension().location().toString())
                    || !entry.place().pos().closerThan(player.blockPosition(), 7)) return fail(player, "near");
            return check(player, book, idea, entry.place().pos());
        }
        if (!book.change(op, WishBook.Site.here(player), 0)) return fail(player, "invalid");
        RIDES.remove(source.getServer());
        if (op.equals("pass")) {
            say(player, "passed");
            return 1;
        }
        return show(player, book);
    }

    private static int show(ServerPlayer player, WishBook book) {
        var idea = book.current();
        if (idea == null) {
            var promise = book.pending();
            if (promise != null)
                say(player, "title", link("choose " + promise.key(), "name." + promise.key()), text("state.accepted"));
            else if (book.suggest(hasSale(player), Journey.hasMemory(player)) == null)
                say(player, "archive", link("list"));
            else say(player, "intro", link("offer"), link("list"));
            return 1;
        }
        var entry = book.entry(idea);
        say(player, "title", text("name." + idea.key()), text("state." + entry.state().key()));
        if (entry.state() == State.LATER) {
            say(player, "deferred", link("accept", idea), link("pass", idea));
            return 1;
        }
        if (idea == Idea.COTTAGE && entry.place() != null) recall(player, entry.place());
        if (idea == Idea.FRAME && WorkshopConfig.enabled(Feature.INVENTORY)) {
            var shop = ShopBook.existing(player);
            if (shop != null && shop.opening() != null) JournalReply.tell(player, ShopCommands.firstLine(shop.opening()));
        }
        if (entry.state() == State.DONE) {
            say(player, "memory", entry.day(), location(entry.place()), link("list"));
            return 1;
        }
        say(player, "reason." + idea.key());
        if (entry.state() == State.ACCEPTED) {
            say(player, "promised", location(entry.place()), link("check", idea), link("move", idea), link("later", idea));
        } else {
            say(player, "choices", link("accept", idea), link("later", idea), link("pass", idea));
        }
        return 1;
    }

    // Refer to the one current page at the agreed site. Never copy its story or letter into the wish save.
    private static void recall(ServerPlayer player, WishBook.Site site) {
        if (Journey.inProgress(player) || !player.serverLevel().dimension().location().toString().equals(site.dimension()))
            return;
        var journal = JourneyBook.get(player, false);
        if (journal == null || !journal.readable()) return;
        var place = site.pos();
        var here = new JourneyRoute.Pos(site.dimension(), place.getX(), place.getY(), place.getZ());
        for (var page : journal.pages()) {
            if (!page.at(here)) continue;
            say(player, "page", page.id(), Component.literal(page.story()));
            break;
        }
    }

    private static int check(ServerPlayer player, WishBook book, Idea idea, BlockPos at) {
        var level = player.serverLevel();
        var area = new AABB(at).inflate(5, 4, 5);
        switch (idea) {
            case FRAME -> {
                if (!WorkshopConfig.enabled(Feature.INVENTORY)) return fail(player, "inventory");
                if (level.getEntitiesOfClass(ItemFrame.class, area, f -> f.isAlive() && f.getItem().is(Items.EMERALD)).isEmpty())
                    return fail(player, "missing.frame");
            }
            case BEE -> {
                if (level.getEntitiesOfClass(Bee.class, area, bee -> bee.isAlive() && bee.hasCustomName()).isEmpty())
                    return fail(player, "missing.bee");
            }
            case COTTAGE -> {
                for (int dx : new int[]{-4, 4}) for (int dz : new int[]{-4, 4})
                    if (!loaded(level, at.offset(dx, 0, dz))) return fail(player, "unloaded");
                boolean bed = false, door = false, glass = false;
                for (var block : BlockPos.betweenClosed(at.offset(-4,-1,-4), at.offset(4,4,4))) {
                    var state = level.getBlockState(block);
                    bed |= state.is(BlockTags.BEDS);
                    door |= state.is(BlockTags.DOORS);
                    glass |= state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE)
                            || state.getBlock() instanceof StainedGlassBlock || state.getBlock() instanceof StainedGlassPaneBlock;
                }
                // Sky light can lag a freshly placed roof and also counts distant cliffs as cover.
                boolean roof = false;
                for (int h = 2; h <= 5 && !roof; h++) {
                    var p = at.above(h);
                    var state = level.getBlockState(p);
                    roof = !state.is(BlockTags.LEAVES) && (state.isFaceSturdy(level, p, Direction.DOWN)
                            || state.isFaceSturdy(level, p, Direction.UP));
                }
                if (!bed || !door || !glass || !roof)
                    return fail(player, "missing.cottage", mark(bed), mark(door), mark(glass), mark(roof));
            }
            case WOOL -> {
                var target = OrdinaryDeliveryApi.aimed(player);
                if (target == null || !target.closerThan(at, 7)) return fail(player, "aim");
                int colors = colors(level, target, at);
                if (colors < 16) return fail(player, "missing.wool", colors);
            }
            case RAIL -> {
                if (!(player.getVehicle() instanceof Minecart cart) || !cart.isOnRails()) return fail(player, "cart");
                var start = player.position();
                RIDES.put(level.getServer(), new Ride(player, cart, start, start, level.getServer().getTickCount()));
                say(player, "riding");
                return 1;
            }
        }
        return complete(player, book);
    }

    private static boolean loaded(ServerLevel level, BlockPos at) {
        return level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null;
    }

    // Follow only face-connected vanilla wool in the small area the owner selected.
    private static int colors(ServerLevel level, BlockPos seed, BlockPos center) {
        var queue = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var colors = new HashSet<String>();
        queue.add(seed);
        while (!queue.isEmpty() && visited.size() < 512 && colors.size() < 16) {
            BlockPos at = queue.removeFirst();
            if (!visited.add(at) || !at.closerThan(center, 8) || !loaded(level, at)) continue;
            var state = level.getBlockState(at);
            if (!state.is(BlockTags.WOOL)) continue;
            var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            if (!id.getNamespace().equals("minecraft")) continue;
            colors.add(id.getPath());
            for (var step : Direction.values()) queue.addLast(at.relative(step));
        }
        return colors.size();
    }

    @SubscribeEvent
    public static void travel(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 5 != 0) return;
        var ride = RIDES.get(server);
        if (ride == null) return;
        var player = ride.player();
        if (!allowed(player) || player.level() != ride.cart().level()) {
            RIDES.remove(server);
            return;
        }
        var book = WishBook.get(player, false);
        if (book == null || book.current() != Idea.RAIL || book.entry(Idea.RAIL).state() != State.ACCEPTED) {
            RIDES.remove(server);
            return;
        }
        var position = player.position();
        if (player.getVehicle() != ride.cart() || ride.cart().isRemoved() || !ride.cart().isOnRails()
                || server.getTickCount() - ride.tick() > 2400
                || ride.previous().distanceToSqr(position) > 36) {
            RIDES.remove(server);
            say(player, "stopped");
        } else if (ride.start().subtract(position).horizontalDistanceSqr() >= 24 * 24) {
            RIDES.remove(server);
            complete(player, book);
        } else RIDES.put(server, new Ride(player, ride.cart(), ride.start(), position, ride.tick()));
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { RIDES.remove(event.getServer()); }

    private static int complete(ServerPlayer player, WishBook book) {
        long day = Math.max(1, player.serverLevel().getDayTime() / 24000 + 1);
        if (!book.change("done", WishBook.Site.here(player), day)) return fail(player, "invalid");
        String key = book.current().key();
        say(player, "done." + key, day);
        StarEvents.emit(player, "wish", key, 1);
        return 1;
    }

    private static Component location(WishBook.Site place) {
        var dim = switch (place.dimension()) {
            case "minecraft:overworld" -> text("overworld");
            case "minecraft:the_nether" -> text("nether");
            case "minecraft:the_end" -> text("end");
            default -> Component.literal(place.dimension());
        };
        return dim.copy().append(" · " + place.pos().toShortString());
    }
    private static Component mark(boolean ok) { return text(ok ? "yes" : "no"); }
    private static Component text(String key, Object... args) { return message("wish." + key, args); }
    private static Component link(String action) { return link(action, "button." + action); }
    private static Component link(String action, Idea idea) {
        return link(action + " " + idea.key(), "button." + action);
    }
    private static Component link(String action, String caption) {
        return text(caption).copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, "/craftai wish " + action)));
    }
    private static void say(ServerPlayer player, String key, Object... args) { JournalReply.tell(player, text(key, args)); }
    private static int fail(ServerPlayer player, String key, Object... args) {
        JournalReply.tell(player, text(key, args).copy().withStyle(ChatFormatting.GOLD));
        return 0;
    }
}
