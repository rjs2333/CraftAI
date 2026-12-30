package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.lang.reflect.InvocationTargetException;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** One crosshair reading by the actual local player. DeskAdvice uses the same gate and sight line. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class Checkup {
    static final int MAX_QUOTE = 4096;

    private Checkup() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("checkup")
                .executes(c -> inspect(c.getSource(), false, null, 0, null))
                .then(Commands.literal("detail").executes(c -> inspect(c.getSource(), true, null, 0, null)))
                .then(Commands.literal("cancel").executes(c -> cancel(c.getSource())))
                .then(Commands.literal("quote")
                        .executes(c -> hint(c.getSource()))
                        .then(Commands.argument("item", ResourceLocationArgument.id())
                                .suggests((c, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, MAX_QUOTE))
                                        .executes(c -> inspect(c.getSource(), false, ResourceLocationArgument.getId(c, "item"),
                                                IntegerArgumentType.getInteger(c, "count"), null)))));
    }

    static MutableComponent line(String key, Object... args) {
        return WorkshopCommands.message("checkup." + key, args).copy();
    }

    static int refuse(ServerPlayer owner, String key) {
        JournalReply.tell(owner, line(key).withStyle(ChatFormatting.YELLOW));
        return 0;
    }

    private static int cancel(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        JournalReply.tell(player, line(CheckupQuote.stop(player) ? "quote.cancelled" : "quote.idle"));
        return 1;
    }

    private static int hint(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        if (!CheckupQuote.installed()) return refuse(source.getPlayer(), "quote.absent");
        JournalReply.tell(source.getPlayer(), line("quote.hint").withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style.withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND,
                        "/ourscraft checkup quote minecraft:stone 64"))));
        return 1;
    }

    static boolean allowed(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(owner.getGameProfile())
                && server.getPlayerList().getPlayer(owner.getUUID()) == owner
                && owner.isAlive() && !owner.isSpectator()
                && WorkshopConfig.enabled(Feature.MACHINES) && WorkshopConfig.enabled(Feature.INVENTORY)
                && WorkshopConfig.enabled(Feature.RECIPES);
    }

    static boolean canQuote(ServerPlayer owner) {
        if (!allowed(owner) || !CheckupQuote.installed()) return false;
        try {
            return CheckupAe2.supported();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            propagate(unavailable);
            return false;
        }
    }

    static int quote(CommandSourceStack source, ResourceLocation item, int count, BooleanSupplier stillNeeded) {
        if (count < 1 || count > MAX_QUOTE) return 0;
        return inspect(source, false, item, count, stillNeeded);
    }

    private static int inspect(CommandSourceStack source, boolean detail, ResourceLocation item, int count,
                               BooleanSupplier stillNeeded) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (source.getLevel() != player.serverLevel() || !allowed(player)) return refuse(player, "disabled");
        try {
            if (item != null && !CheckupQuote.installed()) return refuse(player, "quote.absent");
            var site = sight(player);
            if (site == null) return refuse(player, "aim");
            if (item != null) return CheckupQuote.start(player, site, item, count, stillNeeded);
            if (site.block().equals("ae2:pattern_provider")) return hint(source);
            var sample = CheckupMachine.read(player, site);
            if (sample == null) return refuse(player, "unsupported");
            var evidence = site.stamp().append("\n").append(sample.evidence());
            var action = line("details").withStyle(ChatFormatting.AQUA)
                    .withStyle(s -> s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, evidence))
                            .withClickEvent(JournalReply.link(ClickEvent.Action.RUN_COMMAND, "/ourscraft checkup detail")));
            JournalReply.tell(player, line("card", site.tile().getBlockState().getBlock().getName(),
                    line("result." + sample.result())).append(" ").append(action));
            if (detail) JournalReply.tell(player, evidence);
            return 1;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            propagate(failure);
            return refuse(player, item == null ? "unknown" : "quote.unknown");
        }
    }

    static void propagate(Throwable failure) {
        if (failure instanceof InvocationTargetException invocation
                && invocation.getCause() instanceof Error error && !(error instanceof LinkageError)) throw error;
    }

    // Only the short-lived world label is retained. No readings, positions or grants are cached.
    private static final WeakHashMap<ServerLevel, Integer> WORLDS = new WeakHashMap<>();
    private static int generation;

    record Site(ServerLevel level, BlockEntity tile, Direction face, long tick, int world) {
        String block() { return BuiltInRegistries.BLOCK.getKey(tile.getBlockState().getBlock()).toString(); }

        MutableComponent stamp() {
            return line("stamp", world, level.dimension().location().toString(), tick, block(),
                    tile.getBlockPos().toShortString(), WorkshopCommands.message("skill.direction." + face.getSerializedName()));
        }

        boolean same(Site now) {
            return now != null && now.level == level && now.tile == tile && now.face == face;
        }
    }

    // Same unloaded-chunk barrier as SkillNotebookTarget. The ray has no container access.
    private record Geometry(ServerLevel level) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Blocks.BARRIER.defaultBlockState() : chunk.getBlockState(pos);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    static Site sight(ServerPlayer player) {
        var level = player.serverLevel();
        var eye = player.getEyePosition();
        var ray = player.getViewVector(1).scale(Math.min(6, player.blockInteractionRange()));
        var hit = new Geometry(level).clip(new ClipContext(eye, eye.add(ray), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInside()) return null;
        var end = hit.getLocation();
        if (ProjectileUtil.getEntityHitResult(player, eye, end, player.getBoundingBox().expandTowards(ray).inflate(1),
                entity -> entity.isPickable() && !entity.isSpectator(), eye.distanceToSqr(end)) != null) return null;
        var pos = hit.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !player.mayInteract(level, pos) || !player.canInteractWithBlock(pos, 0)) return null;
        var tile = chunk.getBlockEntities().get(pos);
        if (tile == null || tile.isRemoved() || tile.getLevel() != level || !pos.equals(tile.getBlockPos())
                || tile.getBlockState() != chunk.getBlockState(pos)) return null;
        return new Site(level, tile, hit.getDirection(), level.getGameTime(), WORLDS.computeIfAbsent(level, l -> ++generation));
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) { CheckupQuote.poll(event.getServer()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { CheckupQuote.clear(event.getServer()); }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) CheckupQuote.stop(player);
    }
}
