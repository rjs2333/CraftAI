package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.BuildRelayPlan.*;
import static longlong.worksite.WorkshopCommands.message;

@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class BuildRelay {
    private static final Map<MinecraftServer, BuildRelay> ACTIVE = new IdentityHashMap<>();
    // A single integrated client. Publish only immutable geometry, never a live board or a command.
    private record Guide(MinecraftServer server, UUID owner, ResourceKey<Level> dimension, BlockPos center,
                         Draft draft, Blueprint.Frame blueprint) {}
    private static volatile Guide guide;
    private static int nextTicket = ThreadLocalRandom.current().nextInt(10000, 100000);
    private final BuildRelaySite site;
    // Exactly one session owns the plot. Blueprints never receive a creative board or its undo rights.
    private final BuildRelayGame game;
    private final Blueprint blueprint;
    private int lastAction;
    private int previewTick;
    private int boundaryUntil;
    private record Click(UseItemOnBlockEvent event, Cell target, Paint paint, int count, int tick) {}
    private record Placement(Click click, BlockEvent.EntityPlaceEvent event) {}
    private Click click;
    private Placement pending;

    private BuildRelay(BuildRelaySite site, Mode mode, String goal, Idea brief) {
        this.site = site;
        this.blueprint = null;
        this.game = new BuildRelayGame(mode, goal, brief, site.mode == GameType.CREATIVE);
        lastAction = site.level.getServer().getTickCount();
    }

    private BuildRelay(Blueprint blueprint) {
        this.site = blueprint.site;
        this.blueprint = blueprint;
        this.game = null;
        lastAction = site.level.getServer().getTickCount();
    }

    static int newTicket() { return ++nextTicket; }
    private boolean busy() { return game != null && game.busy(); }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var client = Commands.literal("client");
        for (var idea : Idea.values()) {
            client.then(Commands.literal(key(idea)).executes(c -> start(c, Mode.CLIENT, "", idea)));
        }
        var root = Commands.literal("relay").executes(c -> run(c, "status"))
                .then(Blueprint.command())
                .then(Commands.literal("start")
                        .then(Commands.literal("blind").then(Commands.argument("goal", StringArgumentType.greedyString())
                                .executes(c -> start(c, Mode.BLIND, StringArgumentType.getString(c, "goal").strip(), null))))
                        .then(Commands.literal("fusion").executes(c -> start(c, Mode.FUSION, "", null)))
                        .then(client))
                .then(Commands.literal("preview").executes(c -> run(c, "preview"))
                        .then(Commands.literal("simple").executes(c -> run(c, "simple"))))
                .then(Commands.literal("finish").then(Commands.argument("title", StringArgumentType.greedyString())
                        .executes(c -> run(c, "finish"))))
                .then(Commands.literal("record").executes(c -> record(c, 1))
                        .then(Commands.argument("number", IntegerArgumentType.integer(1, BuildRelayBook.KEEP))
                                .executes(c -> record(c, IntegerArgumentType.getInteger(c, "number")))));
        for (var verb : new String[]{"confirm", "follow", "check"})
            root.then(Commands.literal(verb).then(Commands.argument("ticket", IntegerArgumentType.integer(1))
                    .executes(c -> run(c, verb))));
        for (var verb : new String[]{"status", "again", "pass", "undo", "cancel"})
            root.then(Commands.literal(verb).executes(c -> run(c, verb)));
        return root;
    }

    private static boolean allowed(ServerPlayer player) {
        if (player == null || !player.serverLevel().getServer().isSameThread()) return false;
        var type = player.gameMode.getGameModeForPlayer();
        var server = player.serverLevel().getServer();
        return !server.isDedicatedServer() && !server.isPublished() && server.isSingleplayerOwner(player.getGameProfile())
                && server.getPlayerList().getPlayer(player.getUUID()) == player && player.isAlive()
                && !player.serverLevel().isDebug() && player.mayBuild()
                && (type == GameType.CREATIVE || type == GameType.SURVIVAL)
                && WorkshopConfig.enabled(Feature.COOPERATION) && WorkshopConfig.enabled(Feature.LEARNING);
    }

    static boolean live(BuildRelaySite site) {
        var relay = ACTIVE.get(site.level.getServer());
        return relay != null && relay.site == site && site.nearby() && allowed(site.owner);
    }

    static boolean inProgress(ServerPlayer player) {
        var relay = ACTIVE.get(player.serverLevel().getServer());
        return relay != null && relay.site.owner == player;
    }

    static String summary(ServerPlayer player) {
        if (!allowed(player)) return "建筑接龙：当前不可用。";
        var relay = ACTIVE.get(player.serverLevel().getServer());
        if (relay != null && relay.site.owner == player && relay.site.nearby())
            return relay.blueprint == null ? relay.game.summary() : relay.blueprint.summary();
        var latest = BuildRelayBook.read(player, 1);
        return latest == null ? "想玩建筑接龙？对准 9×9 空地正中的地面，在手账「共建课堂」点「接龙共建」。"
                : "建筑接龙：本档最近的作品接了 " + latest.work().turns().size() + " 轮。在「共建课堂」点「更多」，翻开「作品册」就能回看。";
    }

    private static int start(CommandContext<CommandSourceStack> c, Mode mode, String goal, Idea brief) {
        var p = c.getSource().getPlayer();
        if (!WorkshopCommands.localOwner(c.getSource())) return 0;
        if (!allowed(p)) return fail(p, "disabled");
        var server = p.serverLevel().getServer();
        if (ACTIVE.containsKey(server)) return fail(p, "active");
        if (mode == Mode.BLIND && !BuildRelayBook.validName(goal)) return fail(p, "invalid");
        var site = BuildRelaySite.select(p);
        if (site == null) return fail(p, "plot");
        var relay = new BuildRelay(site, mode, goal, brief);
        ACTIVE.put(server, relay);
        JournalReply.tell(p, message("relay.start." + key(mode), brief == null ? "" : idea(brief)));
        return relay.status();
    }

    static int blueprint(CommandContext<CommandSourceStack> c, String verb) {
        if (!WorkshopCommands.localOwner(c.getSource())) return 0;
        var p = c.getSource().getPlayer();
        var server = p.serverLevel().getServer();
        var relay = ACTIVE.get(server);
        if (relay != null && (relay.site.owner != p || relay.busy())) return fail(p, "busy");
        if ("cancel".equals(verb)) {
            if (relay == null || relay.blueprint == null) return Blueprint.fail(p, "inactive");
            return run(c, "cancel");
        }
        if (!allowed(p)) return fail(p, "disabled");
        int now = server.getTickCount();
        if (relay != null && (!live(relay.site) || now - relay.lastAction >= 12000)) {
            stop(server);
            relay = null;
        }
        if ("porch".equals(verb) || "import".equals(verb)) {
            if (relay != null) return fail(p, "active");
            var plan = Blueprint.select(c, "porch".equals(verb), newTicket());
            if (plan == null) return 0;
            ACTIVE.put(server, new BuildRelay(plan));
            return plan.status();
        }
        if (relay == null)
            return "status".equals(verb) ? Blueprint.menu(p) : Blueprint.fail(p, "inactive");
        relay.settle(false);
        relay.lastAction = now;
        if (relay.blueprint == null) {
            relay.expirePreview(now);
            if ("status".equals(verb)) return Blueprint.menu(p);
            if ("view".equals(verb)) return Blueprint.viewRelay(relay.site, relay.game);
            if (!"export".equals(verb)) return fail(p, "active");
            return Blueprint.export(c, relay.game.sketch());
        }
        if ("export".equals(verb)) return Blueprint.export(c, relay.blueprint.plan);
        int result = relay.blueprint.run(c, verb);
        if (result == 1 && "check".equals(verb)) {
            stop(server);
            if (relay.blueprint.plan.equals(BlueprintPlan.porch())) StarEvents.emit(p, "relay", "porch", 1);
        }
        return result;
    }

    private static int run(CommandContext<CommandSourceStack> c, String verb) {
        if (!WorkshopCommands.localOwner(c.getSource())) return 0;
        var p = c.getSource().getPlayer();
        var server = p.serverLevel().getServer();
        var relay = ACTIVE.get(server);
        if (relay != null && (relay.site.owner != p || relay.busy())) return fail(p, "busy");
        if ("cancel".equals(verb)) {
            stop(server);
            return say(p, "cancel");
        }
        if (!allowed(p)) return fail(p, "disabled");
        if (relay == null || !live(relay.site) || server.getTickCount() - relay.lastAction >= 12000) {
            stop(server);
            if (!"status".equals(verb)) return fail(p, "inactive");
            say(p, "start");
            JournalReply.tell(p, Blueprint.entry());
            return 1;
        }
        var game = relay.game;
        relay.settle(false); // The command itself reports progress or replaces the current move.
        relay.lastAction = server.getTickCount();
        if (relay.blueprint != null)
            return "status".equals(verb) || "preview".equals(verb)
                    ? relay.blueprint.run(c, "status") : Blueprint.fail(p, "separate");
        relay.expirePreview(relay.lastAction);
        switch (verb) {
            case "preview", "again", "simple":
                if (game.following()) return "preview".equals(verb) ? relay.progress() : fail(p, "locked");
                if (game.full()) return fail(p, game.creative ? "full" : "hand_full");
                if ("simple".equals(verb) && game.creative) return fail(p, "only_survival");
                var choice = BuildRelayGame.Preview.valueOf(verb.toUpperCase(Locale.ROOT));
                var draft = game.preview(relay.site, choice, newTicket());
                if (draft == null) return fail(p, game.mine() == 0 ? "empty" : "blocked");
                relay.previewTick = relay.lastAction;
                return relay.preview();
            case "follow":
                if (game.creative) return fail(p, "only_survival");
                if (game.following()) return fail(p, "locked");
                if (!game.follow(relay.site, IntegerArgumentType.getInteger(c, "ticket")))
                    return fail(p, "hand_expired");
                say(p, "following");
                return relay.progress();
            case "check":
                if (game.creative) return fail(p, "only_survival");
                int code = IntegerArgumentType.getInteger(c, "ticket");
                if (!game.following() || code != game.ticket()) return fail(p, "hand_expired");
                var followed = game.draft();
                if (!game.check(relay.site, code)) {
                    if (!game.following()) return fail(p, "detached");
                    relay.progress();
                    return 0;
                }
                relay.built(followed);
                say(p, "checked", game.rounds(), game.last().mine(), game.last().followed());
                if (game.full()) return say(p, "hand_full");
                return say(p, "hand_next", button("preview", "preview"), suggest("finish"));
            case "pass":
                game.pass();
                return say(p, "pass");
            case "confirm":
                return relay.confirm(IntegerArgumentType.getInteger(c, "ticket"));
            case "undo":
                if (!game.creative) return fail(p, "manual");
                var result = game.undo(relay.site);
                if (result == null) return fail(p, "no_undo");
                if (result.removed() > 0 && result.skipped() == 0) StarEvents.emit(p, "relay", "undo", 1);
                say(p, "undo", result.removed(), result.skipped());
                return relay.status();
            case "finish":
                var title = StringArgumentType.getString(c, "title").strip();
                if (!BuildRelayBook.validName(title)) return fail(p, "invalid");
                if (game.following()) {
                    relay.progress();
                    return 0;
                }
                var work = game.finish(title);
                if (work == null) return fail(p, game.creative ? "unfinished" : "hand_unfinished");
                var at = relay.site.center;
                var entry = new BuildRelayBook.Entry(work, relay.site.level.dimension().location().toString(),
                        at.getX(), at.getY(), at.getZ());
                BuildRelayBook.record(p, entry);
                stop(server);
                for (var target : StarCrafts.recorded(entry, BuildRelayBook.read(p, 2)))
                    StarEvents.emit(p, "relay", target, 1);
                return show(p, entry);
            default:
                return relay.status();
        }
    }

    private int status() {
        if (game.following()) return progress();
        if (game.draft() != null) return preview();
        var p = site.owner;
        if (game.full()) return say(p, game.creative ? "full" : "hand_full");
        if (!game.creative) say(p, "survival");
        boundaryUntil = lastAction + 200;
        say(p, "bounds", site.center.getX(), site.center.getY(), site.center.getZ());
        return say(p, "turn", game.rounds() + 1, game.mine(), button("preview", "preview"));
    }

    private void expirePreview(int now) {
        if (game.draft() != null && !game.following() && now - previewTick >= 1200) game.expire();
    }

    private int preview() {
        var p = site.owner;
        var draft = game.draft();
        boundaryUntil = 0;
        boolean timber = draft.body() == Paint.OAK_PLANKS && draft.trim() == Paint.COBBLESTONE;
        var bill = materials(draft);
        if (timber) JournalReply.tell(p, bill);
        else say(p, (draft.joint() == null ? "gesture." : "join.") + key(draft.idea()));
        int count = draft.blocks().size();
        var materials = bill.copy().append("\n").append(map(draft));
        JournalReply.tell(p, message(game.creative ? "relay.preview" : "relay.hand_preview", game.mine(), count).copy()
                .withStyle(style -> style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, materials))));
        var buttons = message("relay.options").copy();
        if (game.creative) buttons.append(button("confirm", "confirm " + game.ticket(), game.ticket()));
        else {
            buttons.append(button("follow", "follow " + game.ticket(), game.ticket()));
            if (!timber) buttons.append(button("simple", "preview simple"));
        }
        buttons.append(button("again", "again")).append(button(game.creative ? "pass" : "skip", "pass"));
        buttons.append(Blueprint.desk()).append(Blueprint.takeaway());
        JournalReply.tell(p, buttons);
        return 1;
    }

    private static Component materials(Draft draft) {
        long body = draft.blocks().values().stream().filter(paint -> paint == draft.body()).count();
        long trim = draft.blocks().size() - body;
        var blue = BuildRelaySite.block(draft.body()).getName();
        var gold = BuildRelaySite.block(draft.trim()).getName();
        if (body == 0) return message("relay.gold", gold, trim);
        if (trim == 0) return message("relay.blue", blue, body);
        return message("relay.materials", blue, body, gold, trim);
    }

    private int progress() {
        game.audit(site);
        var p = site.owner;
        if (!game.following()) return fail(p, "detached");
        var left = game.outline();
        var check = button("check", "check " + game.ticket(), game.ticket());
        if (left.blocks().isEmpty()) return say(p, "ready", check);
        var next = left.blocks().entrySet().stream().filter(e -> site.occupied(e.getKey()))
                .findFirst().orElseGet(() -> left.blocks().entrySet().iterator().next());
        say(p, "missing", left.blocks().size(), materials(left));
        return say(p, site.occupied(next.getKey()) ? "correct" : "cell", site.absolute(next.getKey()).toShortString(),
                BuildRelaySite.block(next.getValue()).getName(), check, button("skip", "pass"));
    }

    static Component map(Draft draft) {
        // Each digit marks the highest planned layer in that column.
        var heights = new int[2 * RADIUS + 1][2 * RADIUS + 1];
        for (var cell : draft.blocks().keySet()) {
            var row = heights[cell.z() + RADIUS];
            int col = cell.x() + RADIUS;
            row[col] = Math.max(row[col], cell.y() + 1);
        }
        var text = new StringBuilder();
        for (var row : heights) {
            text.append('\n');
            for (int y : row) text.append(y == 0 ? "·  " : y + " ");
        }
        return message("relay.map", text.toString());
    }

    private static Component button(String label, String command, Object... args) {
        return message("relay.button." + label, args).copy().withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style.withClickEvent(JournalReply.link(ClickEvent.Action.RUN_COMMAND,
                        "/craftai relay " + command)));
    }

    private void built(Draft draft) {
        for (var target : StarCrafts.built(game.mode, game.creative, game.rounds(), draft))
            StarEvents.emit(site.owner, "relay", target, 1);
    }

    private int confirm(int code) {
        var p = site.owner;
        var accepted = game.draft();
        var result = game.confirm(site, code);
        return switch (result) {
            case BUSY -> fail(p, "busy");
            case PREVIEW_ONLY -> fail(p, "manual");
            case EXPIRED -> fail(p, "expired");
            case CONFLICT -> fail(p, "conflict");
            case PLACED, PARTIAL -> {
                if (result == BuildRelayGame.Result.PLACED) built(accepted);
                say(p, result == BuildRelayGame.Result.PLACED ? "placed" : "partial",
                        game.rounds(), game.last().mine(), game.last().placed());
                if (game.full()) yield say(p, "full");
                yield say(p, "next", button("preview", "preview"), suggest("undo"), suggest("finish"));
            }
        };
    }

    private static Component suggest(String verb) {
        return message("relay.button." + verb).copy().withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style.withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND,
                        "/craftai relay " + verb + (verb.equals("finish") ? " " : ""))));
    }

    private static int record(CommandContext<CommandSourceStack> c, int n) {
        if (!WorkshopCommands.localOwner(c.getSource())) return 0;
        var p = c.getSource().getPlayer();
        if (!allowed(p)) return fail(p, "disabled");
        var entry = BuildRelayBook.read(p, n);
        return entry == null ? fail(p, "no_record") : show(p, entry);
    }

    private static int show(ServerPlayer p, BuildRelayBook.Entry entry) {
        var w = entry.work();
        say(p, "record", w.title(), w.turns().size(), entry.dimension(), entry.x(), entry.y(), entry.z());
        if (w.mode() == Mode.BLIND) say(p, "reveal", w.goal(), idea(w.guess()));
        else say(p, "record." + key(w.mode()), idea(w.guess()));
        int i = 0;
        for (var t : w.turns()) {
            if (t.followed() > 0) say(p, "hand_row", ++i, t.mine(), idea(t.idea()), t.followed());
            else say(p, "row", ++i, t.mine(), idea(t.idea()), t.placed(), t.undone());
        }
        return 1;
    }

    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static Component idea(Idea idea) { return message("relay.idea." + key(idea)); }
    private static int say(ServerPlayer p, String key, Object... args) {
        JournalReply.tell(p, message("relay." + key, args));
        return 1;
    }
    private static int fail(ServerPlayer p, String key) {
        JournalReply.tell(p, message("relay." + key).copy().withStyle(ChatFormatting.RED));
        return 0;
    }

    private static BuildRelay observing(BlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return null;
        var relay = ACTIVE.get(level.getServer());
        if (relay == null || relay.site.level != level) return null;
        var cell = relay.site.relative(event.getPos());
        if (relay.blueprint == null ? !cell.inside()
                : !relay.blueprint.plan.contains(cell) && !event.getPos().equals(relay.site.center.below())) return null;
        return live(relay.site) ? relay : null;
    }

    // Correlate a real hand use with a single air-to-block snapshot on the same server tick.
    // Only retain the event stack until vanilla has finished this interaction, never scan a bag.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void using(UseItemOnBlockEvent e) {
        if (e.getUsePhase() != UseItemOnBlockEvent.UsePhase.ITEM_AFTER_BLOCK
                || !(e.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var relay = ACTIVE.get(level.getServer());
        if (relay == null || relay.site.mode == GameType.CREATIVE || e.getPlayer() != relay.site.owner || !live(relay.site)) return;
        relay.settle(true);
        var owner = relay.site.owner;
        var cell = relay.site.relative(e.getPos().relative(e.getFace()));
        var stack = e.getItemStack();
        if (relay.blueprint != null && (!relay.blueprint.locked()
                || !relay.blueprint.plan.blocks().containsKey(cell) || !Blueprint.plain(stack))) return;
        if (!cell.inside() || stack != owner.getItemInHand(e.getHand()) || owner.getAbilities().instabuild
                || !(stack.getItem() instanceof BlockItem item) || !owner.canInteractWithBlock(e.getPos(), 0)) return;
        var paint = BuildRelaySite.paint(item.getBlock().defaultBlockState());
        if (paint != null && stack.is(item.getBlock().asItem()))
            relay.click = new Click(e, cell, paint, stack.getCount(), level.getServer().getTickCount());
    }

    private void settle(boolean warnOnMismatch) {
        var receipt = pending;
        pending = null;
        click = null;
        if (receipt == null) return;
        var use = receipt.click;
        // NeoForge temporarily restores the original stack during EntityPlaceEvent. A later
        // cancellation rolls the block back. Read the debit and the final state only afterwards.
        if (receipt.event.isCanceled() || use.event.isCanceled()
                || use.event.getItemStack().getCount() != use.count - 1
                || !site.same(use.target, use.paint)) return;
        if (blueprint != null) {
            blueprint.edit(use.target, use.paint);
            lastAction = site.level.getServer().getTickCount();
            return;
        }
        var plan = game.draft();
        boolean locked = game.following();
        if (game.edit(use.target, use.paint)) lastAction = site.level.getServer().getTickCount();
        if (warnOnMismatch && locked && game.following() && plan.blocks().containsKey(use.target)
                && plan.blocks().get(use.target) != use.paint) progress();
    }

    private void changed(Cell cell) {
        if (pending != null && pending.click.target.equals(cell)) pending = null;
        if (blueprint == null) game.edit(cell, null);
        else blueprint.edit(cell, null);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent e) {
        var relay = observing(e);
        if (relay == null) return;
        var site = relay.site;
        site.edits++;
        if (e instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            var snapshots = multi.getReplacedBlockSnapshots();
            if (snapshots.size() > 64) stop(site.level.getServer());
            else for (var snapshot : snapshots) relay.changed(site.relative(snapshot.getPos()));
            return;
        }
        var paint = e.getEntity() == site.owner && e.getBlockSnapshot().getState() == Blocks.AIR.defaultBlockState()
                ? BuildRelaySite.paint(e.getPlacedBlock()) : null;
        var cell = site.relative(e.getPos());
        if (relay.blueprint != null || !relay.game.creative) {
            var use = relay.click;
            relay.click = null;
            if (use != null && use.paint == paint && use.target.equals(cell)
                    && use.tick == site.level.getServer().getTickCount()) relay.pending = new Placement(use, e);
            else relay.changed(cell);
            return;
        }
        if (site.ownPlacement(cell, paint)) return;
        if (relay.game.edit(cell, paint))
            relay.lastAction = site.level.getServer().getTickCount();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void broken(BlockEvent.BreakEvent e) {
        var relay = observing(e);
        if (relay != null && !relay.busy()) relay.changed(relay.site.relative(e.getPos()));
    }

    @SubscribeEvent
    public static void notified(BlockEvent.NeighborNotifyEvent e) {
        var relay = observing(e);
        if (relay == null) return;
        relay.site.edits++;
        var cell = relay.site.relative(e.getPos());
        var paint = BuildRelaySite.paint(e.getState());
        if (relay.pending != null && relay.pending.click.target.equals(cell)) {
            if (paint != relay.pending.click.paint) relay.changed(cell);
            return;
        }
        if (relay.blueprint != null) relay.blueprint.observed(cell, e.getState());
        else if (e.getState() == Blocks.AIR.defaultBlockState()) relay.changed(cell);
        else relay.game.observed(cell, paint);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {
        var server = e.getServer();
        var relay = ACTIVE.get(server);
        if (relay == null) return;
        int now = server.getTickCount();
        if (!live(relay.site) || now - relay.lastAction >= 12000) {
            if (relay.blueprint != null && server.getPlayerList().getPlayer(relay.site.owner.getUUID()) == relay.site.owner)
                Blueprint.send(relay.site.owner, "ended");
            stop(server);
            return;
        }
        relay.settle(true);
        if (relay.blueprint != null) {
            relay.blueprint.tick(now);
            var site = relay.site;
            var frame = relay.blueprint.frame();
            if (guide == null || guide.blueprint != frame)
                guide = new Guide(server, site.owner.getUUID(), site.level.dimension(), site.center, null, frame);
            return;
        }
        relay.expirePreview(now);
        if (now % 10 == 0) relay.game.audit(relay.site);
        var draft = relay.game.outline();
        var old = guide;
        if (draft == null && now >= relay.boundaryUntil) {
            if (old != null && old.server == server) guide = null;
        } else if (old == null || old.server != server || old.draft != draft) {
            var site = relay.site;
            if (draft != null && draft.blocks().isEmpty()) relay.progress();
            guide = new Guide(server, site.owner.getUUID(), site.level.dimension(), site.center, draft, null);
        }
    }

    private static void stop(MinecraftServer server) {
        ACTIVE.remove(server);
        var page = Blueprint.OPEN.get();
        if (page != null && page.server() == server) Blueprint.OPEN.compareAndSet(page, null);
        var old = guide;
        if (old != null && old.server == server) guide = null;
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var relay = ACTIVE.get(level.getServer());
        if (relay == null || relay.site.level != level) return;
        var chunk = e.getChunk().getPos();
        var center = relay.site.center;
        int width = relay.blueprint == null ? 2 * RADIUS + 1 : relay.blueprint.plan.width();
        int depth = relay.blueprint == null ? 2 * RADIUS + 1 : relay.blueprint.plan.depth();
        int west = center.getX() - width / 2, north = center.getZ() - depth / 2;
        if (chunk.getMinBlockX() < west + width && chunk.getMaxBlockX() >= west
                && chunk.getMinBlockZ() < north + depth && chunk.getMaxBlockZ() >= north) {
            if (relay.blueprint != null) Blueprint.send(relay.site.owner, "unloaded");
            stop(level.getServer());
        }
    }

    private static void leave(PlayerEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var server = p.serverLevel().getServer();
        var relay = ACTIVE.get(server);
        if (relay != null && relay.site.owner == p) stop(server);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { leave(e); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { leave(e); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { stop(e.getServer()); }

    @EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
    public static final class Outline {
        private Outline() {}

        @SubscribeEvent
        public static void render(RenderLevelStageEvent event) {
            var frame = guide;
            if (frame == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES
                    || frame.draft != null && frame.draft.blocks().isEmpty()) return;
            var mc = Minecraft.getInstance();
            if (mc.getSingleplayerServer() != frame.server || mc.player == null || mc.level == null
                    || !mc.player.getUUID().equals(frame.owner) || !mc.level.dimension().equals(frame.dimension)) return;
            var eye = event.getCamera().getPosition();
            var pose = event.getPoseStack();
            var buffers = mc.renderBuffers().bufferSource();
            pose.pushPose();
            try {
                pose.translate(frame.center.getX() - eye.x, frame.center.getY() - eye.y, frame.center.getZ() - eye.z);
                if (frame.blueprint != null) {
                    BlueprintScreen.draw(frame.blueprint, pose, buffers.getBuffer(RenderType.debugFilledBox()), true);
                    buffers.endBatch(RenderType.debugFilledBox());
                    BlueprintScreen.draw(frame.blueprint, pose, buffers.getBuffer(RenderType.lines()), false);
                } else if (frame.draft == null) {
                    var lines = buffers.getBuffer(RenderType.lines());
                    LevelRenderer.renderLineBox(pose, lines, -RADIUS, .015, -RADIUS, RADIUS + 1, .025,
                            RADIUS + 1, .2f, 1, .48f, .92f);
                    LevelRenderer.renderLineBox(pose, lines, 0, .015, 0, 1, .025, 1, .2f, 1, .48f, .92f);
                } else {
                    draw(frame.draft, pose, buffers.getBuffer(RenderType.debugFilledBox()), true);
                    buffers.endBatch(RenderType.debugFilledBox());
                    draw(frame.draft, pose, buffers.getBuffer(RenderType.lines()), false);
                }
                buffers.endBatch(RenderType.lines());
            } finally {
                pose.popPose();
            }
        }

        static void draw(Draft draft, PoseStack pose, VertexConsumer out, boolean fill) {
            // A narrow gap keeps adjacent cells readable. Edges sit just outside their translucent faces.
            double a = fill ? .04 : .035, b = 1 - a;
            draft.blocks().forEach((c, paint) -> {
                boolean main = paint == draft.body();
                int x = c.x(), y = c.y(), z = c.z();
                if (fill) {
                    LevelRenderer.addChainedFilledBoxVertices(pose, out, x + a, y + a, z + a, x + b, y + b, z + b,
                            main ? .02f : 1, main ? .64f : .55f, main ? 1 : .04f, .32f);
                } else {
                    LevelRenderer.renderLineBox(pose, out, x + a, y + a, z + a, x + b, y + b, z + b,
                            main ? .02f : 1, main ? .4f : .43f, main ? .67f : .03f, .96f);
                }
            });
        }
    }
}
