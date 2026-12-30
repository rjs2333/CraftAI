package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.JourneyRoute.*;
import static longlong.worksite.WorkshopCommands.message;

/** Native, local-owner-only journey. Only confirmed pages and finished trips leave the session. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class Journey {
    private Journey() {}

    private static final Map<MinecraftServer, Visit> ACTIVE = new IdentityHashMap<>();
    private static final int MAX_TICKS = 20 * 60 * 20;

    private record Visit(ServerPlayer owner, ServerLevel level, int started, JourneyPlay play) {
        boolean current(ServerPlayer player) {
            return player == owner && player.serverLevel() == level
                    && level.getServer().getTickCount() - started < MAX_TICKS;
        }
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("journey").executes(c -> run(c.getSource(), "status", 0, ""));
        for (String op : List.of("status", "confirm", "hunt", "hint", "coords", "arrive", "skip",
                "change", "prepare", "go", "mark", "back", "home", "cancel"))
            root.then(Commands.literal(op).executes(c -> run(c.getSource(), op, 0, "")));
        root.then(Commands.literal("remember").then(Commands.argument("story", StringArgumentType.greedyString())
                .executes(c -> run(c.getSource(), "remember", 0, StringArgumentType.getString(c, "story").strip()))));
        for (String op : List.of("move", "open", "forget", "quiz", "seal", "keep")) {
            String name = op.equals("keep") ? "stop" : "page";
            var id = Commands.argument(name, IntegerArgumentType.integer(1, op.equals("keep") ? LIMIT : JourneyBook.MAX));
            switch (op) {
                case "quiz", "seal", "keep" -> id.then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> run(c.getSource(), op, IntegerArgumentType.getInteger(c, name),
                                StringArgumentType.getString(c, "text").strip())));
                case "forget" -> id.then(Commands.literal("confirm").executes(c ->
                        run(c.getSource(), op, IntegerArgumentType.getInteger(c, name), "")));
                default -> id.executes(c -> run(c.getSource(), op, IntegerArgumentType.getInteger(c, name), ""));
            }
            root.then(Commands.literal(op).then(id));
        }
        for (String op : List.of("list", "journal"))
            root.then(Commands.literal(op).executes(c -> run(c.getSource(), op, 1, ""))
                    .then(Commands.argument("sheet", IntegerArgumentType.integer(1, JourneyBook.MAX))
                            .executes(c -> run(c.getSource(), op, IntegerArgumentType.getInteger(c, "sheet"), ""))));
        var plan = Commands.literal("plan").executes(c -> run(c.getSource(), "plan", 0, "high"));
        for (String theme : List.of("high", "water", "edge"))
            plan.then(Commands.literal(theme).executes(c -> run(c.getSource(), "plan", 0, theme)));
        return root.then(plan);
    }

    private static boolean authorized(ServerPlayer player) {
        if (player == null) return false;
        var server = player.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(player.getGameProfile())
                && server.getPlayerList().getPlayer(player.getUUID()) == player
                && player.isAlive() && !player.isSpectator() && WorkshopConfig.enabled(Feature.LEARNING);
    }

    static boolean hasMemory(ServerPlayer player) {
        if (!authorized(player)) return false;
        var book = JourneyBook.get(player, false);
        return book != null && book.readable() && book.size() > 0;
    }

    static boolean inProgress(ServerPlayer player) {
        var trip = ACTIVE.get(player.serverLevel().getServer());
        return trip != null && trip.current(player);
    }

    static boolean travelling(ServerPlayer player) {
        var trip = ACTIVE.get(player.serverLevel().getServer());
        return trip != null && trip.current(player) && trip.play.travelling();
    }

    static String summary(ServerPlayer player) {
        if (!authorized(player)) return "";
        var visit = ACTIVE.get(player.serverLevel().getServer());
        if (visit != null && visit.current(player)) return visit.play.summary();
        return JourneyPlay.idleSummary(JourneyBook.get(player, false));
    }

    private static int run(CommandSourceStack source, String op, int id, String text) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        var server = source.getServer();
        if (!server.isSameThread()) return 0;
        if (op.equals("cancel")) {
            ACTIVE.remove(server);
            JournalReply.tell(player, message("journey.cancelled"));
            return 1;
        }
        if (!authorized(player)) {
            ACTIVE.remove(server);
            source.sendFailure(message("journey.disabled"));
            return 0;
        }
        var visit = ACTIVE.get(server);
        if (visit == null || !visit.current(player)) {
            ACTIVE.remove(server);
            var book = JourneyBook.get(player, true);
            if (!book.readable()) {
                source.sendFailure(message("journey.unreadable"));
                return 0;
            }
            visit = new Visit(player, player.serverLevel(), server.getTickCount(), new JourneyPlay(player, book));
        }
        int result = visit.play.act(op, id, text);
        if (visit.play.active()) ACTIVE.put(server, visit);
        else ACTIVE.remove(server);
        return result;
    }

    static Pos position(ServerPlayer player) {
        var feet = player.blockPosition();
        return new Pos(player.serverLevel().dimension().location().toString(), feet.getX(), feet.getY(), feet.getZ());
    }

    static Scene observe(ServerPlayer player) {
        if (!player.onGround() && !player.isInWater()) return null;
        var level = player.serverLevel();
        var pos = position(player);
        var ground = BlockPos.containing(player.getX(), player.getY() - 0.01, player.getZ());
        if (level.isOutsideBuildHeight(ground) || level.isOutsideBuildHeight(pos.y())) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.x() >> 4, pos.z() >> 4);
        if (chunk == null) return null;
        // Use this chunk's own quart cell. A smoothed Level biome lookup can consult neighbours.
        String biome = chunk.getNoiseBiome(QuartPos.fromBlock(pos.x()), QuartPos.fromBlock(pos.y()),
                QuartPos.fromBlock(pos.z())).unwrapKey().map(k -> k.location().toString()).orElse("");
        String block = BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(ground).getBlock()).toString();
        if (!Policy.registryId(biome) || !Policy.registryId(block)) return null;
        return new Scene(pos, biome, block, Light.at(level.getDayTime(), level.dimensionType().hasFixedTime()),
                player.isInWater());
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var visit = ACTIVE.get(server);
        if (visit == null) return;
        if (!authorized(visit.owner) || visit.owner.serverLevel() != visit.level) {
            ACTIVE.remove(server);
        } else if (!visit.current(visit.owner)) {
            ACTIVE.remove(server);
            visit.owner.sendSystemMessage(message("journey.timeout"));
        } else if (server.getTickCount() % 10 == 0 && !visit.play.tick()) {
            ACTIVE.remove(server);
        }
    }

    private static void leave(PlayerEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var server = player.serverLevel().getServer();
        var visit = ACTIVE.get(server);
        if (visit != null && visit.owner == player) ACTIVE.remove(server);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { leave(event); }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) { leave(event); }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { ACTIVE.remove(event.getServer()); }
}
