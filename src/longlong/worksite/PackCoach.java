package longlong.worksite;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.UUID;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import static longlong.worksite.WorkshopCommands.message;

/** On-demand only. A chat link is a request to look again, not a saved permission or row number. */
final class PackCoach {
    static final int LIMIT = 3;
    private enum Action { DETAILS, BOOK, RECIPE, PANTRY, ME }

    // Only the public gap is used outside the in-game card. -1 is not zero.
    record Route(ResourceLocation id, Component title, Component next, Component progress,
                 Component prerequisite, Component materials, long gap, PackCoachGap.Target target) {
        Route(ResourceLocation id, Component title, Component next, Component progress,
              Component prerequisite, Component materials, long gap) {
            this(id, title, next, progress, prerequisite, materials, gap, null);
        }
    }

    private PackCoach() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("coach").executes(c -> show(c.getSource(), null, Action.DETAILS, null))
                .then(Commands.argument("route", ResourceLocationArgument.id())
                        .executes(c -> show(c.getSource(), ResourceLocationArgument.getId(c, "route"), Action.DETAILS, null)))
                .then(Commands.literal("book").then(Commands.argument("route", ResourceLocationArgument.id())
                        .executes(c -> show(c.getSource(), ResourceLocationArgument.getId(c, "route"), Action.BOOK, null))))
                .then(Commands.literal("recipe").then(Commands.argument("route", ResourceLocationArgument.id())
                        .executes(c -> show(c.getSource(), ResourceLocationArgument.getId(c, "route"), Action.RECIPE, null))))
                .then(gap("pantry", Action.PANTRY)).then(gap("me", Action.ME));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> gap(String name, Action action) {
        return Commands.literal(name).then(Commands.argument("route", ResourceLocationArgument.id())
                .then(Commands.argument("card", UuidArgument.uuid()).executes(c -> show(c.getSource(),
                        ResourceLocationArgument.getId(c, "route"), action, UuidArgument.getUuid(c, "card")))));
    }

    /** Null means an unsupported book; never substitute vanilla guidance for a loaded FTB pack. */
    static List<Route> read(ServerPlayer player, boolean ftb) throws ReflectiveOperationException {
        if (ftb) return PackCoachFtb.supported() ? PackCoachFtb.read(player) : null;
        return PackCoachVanilla.read(player, WorkshopConfig.enabled(Feature.RECIPES));
    }

    private static int show(CommandSourceStack source, ResourceLocation requested, Action action, UUID card) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (source.getLevel() != player.serverLevel() || !ShopCounter.authorized(player)) {
            return fail(source, "disabled");
        }
        boolean ftb = ModList.get().isLoaded("ftbquests");
        try {
            var routes = read(player, ftb);
            if (routes == null) return fail(source, "version");
            if (requested != null) {
                for (Route route : routes) {
                    if (!route.id().equals(requested)) continue;
                    if (action == Action.PANTRY || action == Action.ME) {
                        if (!ftb) return fail(source, "stale");
                        return PackCoachGap.follow(source, route, card, action == Action.ME);
                    }
                    if (action == Action.RECIPE) {
                        var id = PackCoachVanilla.starterRecipe(route.id());
                        if (ftb || id == null) return fail(source, "stale");
                        return Pantry.reference(source, id);
                    }
                    if (action == Action.BOOK) {
                        if (!ftb) return fail(source, "stale");
                        PackCoachFtb.open(player, route.id());
                    } else {
                        details(source, route, ftb);
                    }
                    return 1;
                }
                return fail(source, "stale");
            }

            if (routes.isEmpty()) return fail(source, ftb ? "none_ftb" : "none_vanilla");
            say(source, message(ftb ? "coach.ftb" : "coach.vanilla"));
            for (Route route : routes) say(source, card(route));
            return routes.size();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (failure instanceof InvocationTargetException call && call.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return fail(source, ftb ? "unavailable" : "unavailable_vanilla");
        }
    }

    private static void details(CommandSourceStack source, Route route, boolean ftb) {
        say(source, message(ftb ? "coach.ftb_detail" : "coach.vanilla_detail", route.title()));
        say(source, message("coach.next", route.next(), route.progress()));
        say(source, route.prerequisite());
        if (route.materials() != null) say(source, route.materials());
        var back = link(message("coach.refresh"), "");
        if (ftb) {
            var actions = PackCoachGap.options(source, route);
            if (actions != null) say(source, actions);
            say(source, message("coach.links", link(message("coach.open"), " book " + route.id()), back));
        } else if (PackCoachVanilla.starterRecipe(route.id()) != null) {
            say(source, message("coach.links", link(message("coach.layout"), " recipe " + route.id()), back));
        } else say(source, back);
    }

    static Component card(Route route) {
        return link(message("coach.route", route.title(), route.progress()), " " + route.id());
    }

    static Component link(Component label, String suffix) {
        return label.copy().withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style.withClickEvent(
                        JournalReply.link(ClickEvent.Action.RUN_COMMAND, "/craftai coach" + suffix)));
    }

    // Pack text is data: never relay its click/hover/style, selectors or embedded commands.
    static Component label(Component input) {
        if (input.getContents() instanceof TranslatableContents key && key.getArgs().length == 0
                && input.getSiblings().isEmpty()) return Component.translatable(key.getKey());
        String text = input.getString(96).replaceAll("§.|[\\p{Cc}\\p{Cf}]", " ").strip();
        return Component.literal(text);
    }

    private static void say(CommandSourceStack source, Component text) {
        source.sendSuccess(() -> text, false);
    }

    static int fail(CommandSourceStack source, String reason, Object... args) {
        source.sendFailure(reason.equals("stale") || reason.equals("gap.changed")
                ? message("coach." + reason, link(message("coach.refresh"), ""))
                : message("coach." + reason, args));
        return 0;
    }
}
