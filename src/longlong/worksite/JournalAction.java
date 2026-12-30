package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Single-player journal boundary. A review is not a grant: only the server retains the action,
 * the exact focused object and its guards. A client can redeem a particular review once.
 */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class JournalAction {
    private JournalAction() {}
    public enum Aim { NONE, BLOCK, ENTITY }
    public record Target(BlockPos block, Direction face, Direction forward, UUID entity) {}
    public record Request(String route, Target target, int slot, Item sample) {}
    public sealed interface Answer permits Review, Result {}
    public record Review(UUID ticket, Component title, List<Component> details, boolean losesCommission) implements Answer {}
    public record Result(boolean ok, List<Component> lines, Runnable view,
                         CompletableFuture<Component> estimate, List<ClickEvent> shortcuts,
                         List<String> related) implements Answer {
        static Result refused(String reason) {
            return new Result(false, List.of(text(reason)), null, null, List.of(), List.of());
        }
    }
    private record Pending(UUID ticket, int tick, ServerPlayer owner, Request request, JournalSubject subject,
                           JournalItems.View paper) {}
    private static final Map<MinecraftServer, Pending> PENDING = new IdentityHashMap<>();
    private static final int VALID_TICKS = 600;

    // These are the mod's own argument parsers. No server command text, global dispatcher,
    // command chat packet, event handler or other mod's redirects enter this route.
    private static final class Handlers {
        static final CommandDispatcher<CommandSourceStack> TREE = handlers();
        private static CommandDispatcher<CommandSourceStack> handlers() {
            var tree = new CommandDispatcher<CommandSourceStack>();
            WorkshopCommands.actions().build().getChildren().forEach(tree.getRoot()::addChild);
            return tree;
        }
    }

    public static Component text(String key, Object... args) {
        return Component.translatableEscape("craftai.journal.action." + key, args);
    }

    private static boolean starts(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + " ");
    }

    /** A disabled branch is absent from the command parser. Explain why before asking for a target. */
    public static String unavailableReason(String route) {
        return switch (route) {
            case "factory power", "factory energy", "factory power here", "factory energy here" ->
                    FactoryChallenge.electricBlocker();
            default -> null;
        };
    }

    /** The same rule drives crosshair pick mode and server-side review. */
    public static Aim aim(String path) {
        if (path.equals("connect") || starts(path, "crew invite") || path.equals("crew maid")
                || path.equals("commission offer") || starts(path, "commission accept")
                || starts(path, "commission deliver")) return Aim.ENTITY;
        if (starts(path, "base goods") || starts(path, "shop open") || starts(path, "shop hand")
                || starts(path, "pantry chest") || starts(path, "checkup quote")
                || starts(path, "commission leave") || starts(path, "relay start")
                || starts(path, "relay blueprint import") || starts(path, "coach me")
                || starts(path, "skill teach") || starts(path, "skill review") || starts(path, "skill revise")
                || starts(path, "skill counter") || starts(path, "skill demo") || starts(path, "skill exam")
                || starts(path, "skill finish") || starts(path, "skill import")
                || starts(path, "skill export")) return Aim.BLOCK;
        return switch (path) {
            case "base till", "base bench", "base road", "base annex", "shop invite",
                    "crew chest", "crew check", "relay blueprint porch", "checkup", "checkup detail",
                    "factory stock", "factory sprint", "factory jam", "factory power", "factory energy",
                    "factory power here", "factory energy here" -> Aim.BLOCK;
            default -> Aim.NONE;
        };
    }

    /** Only readings, returning to a view, and immediate stops can skip approval. */
    public static boolean immediate(String path) {
        if (starts(path, "pantry") || starts(path, "bag") || starts(path, "recipe")
                || starts(path, "album") || starts(path, "souvenir") || starts(path, "coach")
                || starts(path, "skill show") || starts(path, "crew tales") || starts(path, "commission note")
                || starts(path, "journey list") || starts(path, "journey journal") || starts(path, "journey open")
                || starts(path, "relay record") || starts(path, "checkup quote")) return true;
        return switch (path) {
            case "desk", "play", "base", "base status", "base ledger", "base ideas", "base stop",
                 "base ideas off", "base remote off", "base noannex", "lookout", "lookout status",
                 "lookout quiet", "disallow-follow", "disallow-delivery",
                 "shop", "shop status", "shop first", "shop visit", "shop cancel", "shop close",
                 "story", "story status", "story pause", "commission status", "commission notes",
                 "checkup", "checkup detail", "checkup cancel", "skill", "skill list", "crew", "crew status",
                 "journey", "journey hint", "journey coords", "journey status", "wish", "wish list", "wish status",
                 "factory", "factory status", "factory cancel", "relay", "relay status", "relay preview",
                 "relay preview simple", "relay blueprint", "relay blueprint status", "relay blueprint view",
                 "relay blueprint refresh" -> true;
            default -> false;
        };
    }

    private static ServerPlayer owner(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        if (!server.isSameThread() || server.isDedicatedServer() || server.isPublished()) return null;
        var owner = server.getPlayerList().getPlayer(id);
        return owner != null && owner.serverLevel().dimension().equals(dimension)
                && owner.isAlive() && !owner.isSpectator()
                && WorkshopCommands.localOwner(owner.createCommandSourceStack()) ? owner : null;
    }

    public static Answer begin(MinecraftServer server, UUID id, ResourceKey<Level> dimension, Request request) {
        var player = owner(server, id, dimension);
        if (player == null) return Result.refused("owner");
        PENDING.remove(server);
        String route = request.route();
        if (route.isBlank() || route.length() > 1024 || route.chars().anyMatch(Character::isISOControl))
            return Result.refused("invalid");
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty())
            return Result.refused("cursor");
        String unavailable = unavailableReason(route);
        if (unavailable != null) return Result.refused(unavailable);
        if (!route.startsWith("paper ")) {
            var parsed = Handlers.TREE.parse(route, player.createCommandSourceStack());
            if (parsed.getReader().canRead() || parsed.getContext().getCommand() == null)
                return Result.refused("invalid");
        }
        var subject = JournalSubject.read(player, request);
        if (subject == null) return Result.refused("aim");
        if (route.startsWith("journey forget ") && subject.deletion() == null)
            return new Result(false, List.of(JournalMemory.text("gone")), null, null, List.of(), List.of());
        if (!matchesSample(player, request)) return Result.refused("sample");
        if (route.equals("story check") && subject.proof() == JournalSubject.Proof.UNAVAILABLE)
            return apply(player, new Request("story status", null, -1, null));
        if (immediate(route)) return apply(player, request);
        var paper = switch (route) {
            case "paper order" -> JournalItems.preview(player, JournalItems.Kind.ORDER);
            case "paper story" -> JournalItems.preview(player, JournalItems.Kind.STORY);
            case "paper commission" -> JournalItems.preview(player, JournalItems.Kind.COMMISSION);
            default -> null;
        };
        if (route.startsWith("paper commission ")) {
            try { paper = JournalItems.previewCommission(player, Integer.parseInt(route.substring("paper commission ".length()))); }
            catch (NumberFormatException invalid) { return Result.refused("invalid"); }
        }
        if (route.startsWith("paper ") && paper == null) return Result.refused("invalid");
        if (paper != null && !paper.ok()) return paper(player, paper);
        var review = new Review(UUID.randomUUID(), JournalLabels.heading(route, subject),
                paper != null ? paper.lines() : JournalTerms.describe(player, request, subject),
                route.startsWith("base ") && subject.commission() != null);
        PENDING.put(server, new Pending(review.ticket(), server.getTickCount(), player, request, subject, paper));
        return review;
    }

    public static Result confirm(MinecraftServer server, UUID id, ResourceKey<Level> dimension, UUID ticket) {
        var player = owner(server, id, dimension);
        if (player == null) return Result.refused("owner");
        var pending = PENDING.get(server);
        if (pending == null || pending.owner != player || !pending.ticket.equals(ticket))
            return Result.refused("expired");
        PENDING.remove(server);
        if (expired(server, pending) || player.containerMenu != player.inventoryMenu
                || !player.inventoryMenu.getCarried().isEmpty()
                || !Objects.equals(pending.subject, JournalSubject.read(player, pending.request)))
            return Result.refused("expired");
        if (!matchesSample(player, pending.request)) return Result.refused("sample");
        if (pending.paper != null) return paper(player, JournalItems.issue(player, pending.paper));
        return apply(player, pending.request);
    }

    public static Result readPaper(MinecraftServer server, UUID id, ResourceKey<Level> dimension, ItemStack held) {
        var player = owner(server, id, dimension);
        return player == null ? Result.refused("owner") : paper(player, JournalItems.read(player, held));
    }

    private static Result paper(ServerPlayer player, JournalItems.View view) {
        return JournalReply.call(player, source -> {
            JournalReply.tell(player, view.title());
            view.lines().forEach(line -> JournalReply.tell(player, line));
            for (int i = 0; i < view.next().size(); i++) {
                var link = JournalReply.link(ClickEvent.Action.RUN_COMMAND, "/ourscraft " + view.next().get(i));
                JournalReply.tell(player, view.nextLabel(i).copy().withStyle(style -> style.withClickEvent(link)));
            }
            return view.ok() ? 1 : 0;
        });
    }

    private static boolean matchesSample(ServerPlayer player, Request request) {
        if (request.sample() == null) return !starts(request.route(), "base goods") && request.slot() == -1;
        if (request.slot() < 0 || request.slot() >= player.getInventory().items.size()) return false;
        var stack = player.getInventory().items.get(request.slot());
        return !stack.isEmpty() && stack.is(request.sample()) && stack.getComponentsPatch().isEmpty()
                && (!starts(request.route(), "base goods") || !stack.is(Items.EMERALD));
    }

    public static void cancel(MinecraftServer server, UUID ticket) {
        if (!server.isSameThread()) return;
        var pending = PENDING.get(server);
        if (pending != null && pending.ticket.equals(ticket)) PENDING.remove(server);
    }

    private static boolean expired(MinecraftServer server, Pending pending) {
        int elapsed = server.getTickCount() - pending.tick;
        return elapsed < 0 || elapsed >= VALID_TICKS;
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var pending = PENDING.get(server);
        if (pending != null && (server.isPublished() || expired(server, pending))) PENDING.remove(server);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var server = player.serverLevel().getServer();
            var pending = PENDING.get(server);
            if (pending != null && pending.owner == player) PENDING.remove(server);
        }
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { PENDING.remove(event.getServer()); }

    private static Result apply(ServerPlayer owner, Request request) {
        return JournalReply.call(owner, source -> {
            try {
                // A sample is selected in place. Never change the hotbar slot or move the marker pen.
                if (starts(request.route(), "base goods")) {
                    String[] fields = request.route().split(" ");
                    if (fields.length != 4) throw new NumberFormatException();
                    int price = Integer.parseInt(fields[2]), keep = Integer.parseInt(fields[3]);
                    if (price < 1 || price > 64 || keep < 0 || keep > 1728) throw new NumberFormatException();
                    ItemStack sample = owner.getInventory().items.get(request.slot());
                    return BaseCommands.goods(source, price, keep, sample, true);
                }
                return Handlers.TREE.execute(request.route(), source);
            } catch (CommandSyntaxException | NumberFormatException invalid) {
                source.sendFailure(text("invalid"));
                return 0;
            }
        });
    }
}
