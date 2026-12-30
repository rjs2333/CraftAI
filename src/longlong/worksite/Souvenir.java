package longlong.worksite;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import longlong.worksite.SouvenirDesign.Ticket;
import longlong.worksite.client.SouvenirScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Read-only entry to the print studio. No command, chat link or server callback can save a picture. */
public final class Souvenir {
    private static volatile Consumer<Session> show;

    private Souvenir() {}

    @EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
    public static final class Screens {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            show = SouvenirScreen::open;
        }
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("souvenir").executes(c -> open(c.getSource(), ""))
                .then(Commands.literal("opening").executes(c -> open(c.getSource(), "opening")))
                .then(Commands.literal("lamps").executes(c -> open(c.getSource(), "lamps")));
    }

    public record Source(Ticket ticket, long receipt, String product, String profession) {
        public Component caption() {
            return ticket.opening() ? Component.literal("S1 · ").append(ShopCommands.firstLine(new ShopBook.Opening(
                    ticket.day(), profession, product, ticket.count(), ticket.emeralds())))
                    : text("receipt", "B" + receipt, ticket.day(), ticket.count());
        }
    }

    // Do not infer a first trade from a later receipt, or inspection from torch placement.
    static List<Source> sources(ShopBook shop, BaseBook base) {
        var result = new ArrayList<Source>(2);
        var sale = shop == null ? null : shop.opening();
        if (sale != null && shop.hasSale() && sale.day() > 0 && sale.cost() > 0 && sale.payout() > 0) {
            result.add(new Source(new Ticket(sale.day(), sale.cost(), sale.payout()), 0,
                    sale.product(), sale.profession()));
        }
        if (base != null) {
            for (var r : base.memories()) {
                if (r.action().equals("inspect") && r.number() > 0 && r.day() > 0
                        && r.item().equals("minecraft:torch") && r.quantity() == 3 && r.earned() == 0) {
                    result.add(new Source(new Ticket(r.day(), r.quantity(), 0), r.number(), "", ""));
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    public record Session(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                          List<Source> choices, int initial) {
        public CompletableFuture<Boolean> recheck(Source selected) {
            return server.submit(() -> {
                var player = server.getPlayerList().getPlayer(owner);
                return player != null && ShopCounter.authorized(player)
                        && player.serverLevel().dimension().equals(dimension)
                        && sources(ShopBook.existing(player), BaseBook.find(player)).contains(selected);
            });
        }
    }

    public static Component text(String key, Object... args) {
        return WorkshopCommands.message("souvenir." + key, args);
    }

    private static int open(CommandSourceStack source, String requested) {
        var player = source.getPlayer();
        if (!WorkshopCommands.localOwner(source) || !ShopCounter.authorized(player)
                || source.getLevel() != player.serverLevel() || show == null) {
            source.sendFailure(text("disabled"));
            return 0;
        }
        var shop = ShopBook.existing(player);
        var choices = sources(shop, BaseBook.find(player));
        for (int i = 0; i < choices.size(); i++) {
            var key = choices.get(i).ticket().opening() ? "opening" : "lamps";
            if (requested.isEmpty() || requested.equals(key)) {
                var session = new Session(source.getServer(), player.getUUID(), player.serverLevel().dimension(), choices, i);
                JournalReply.present(player, () -> show.accept(session));
                return 1;
            }
        }
        boolean legacy = shop != null && shop.hasSale() && shop.opening() == null;
        var why = requested.equals("lamps") ? "missing.lamps" : legacy ? "missing.legacy"
                : requested.equals("opening") ? "missing.opening" : "missing.either";
        var message = text(why).copy();
        for (var cmd : List.of("shop first", "base ledger")) {
            message.append(" ").append(Component.literal("/ourscraft " + cmd).withStyle(style ->
                    style.withColor(ChatFormatting.AQUA)
                            .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, "/ourscraft " + cmd))));
        }
        source.sendFailure(message);
        return 0;
    }
}
