package longlong.worksite;

import java.util.Locale;
import longlong.worksite.StoryBook.Act;
import longlong.worksite.StoryBook.Failure;
import longlong.worksite.StoryBook.Route;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import static longlong.worksite.WorkshopCommands.message;

/** Inline choices suggest editable commands. The player, not the narrator, submits each one. */
record StoryPage(CommandSourceStack source, StoryBook s, BaseBook b, CrewBook.Story handoff) {
    private static Component button(String key, String action) {
        String command = "/ourscraft " + action;
        return message(key).copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(command))));
    }

    static Component link(String label, String action) {
        return button("story.link." + label, action);
    }

    static Component story(String action) { return link(action, "story " + action); }
    private static Component base(String action) { return button("base.link." + action, "base " + action); }

    // An accepted commission and the story must offer the same departure, never immediate work instead.
    static Component booking(ServerPlayer owner, BaseBook b) {
        if (b.departure != null)
            return message(b.departure == Route.TRADE ? "story.waiting_trade" : "story.waiting", base("stop"));
        if (b.open || !LanternWalk.canDepart(owner, b)) return null;
        return message("story.easy", link("depart", "base depart 1"), link("depart_trade", "base depart 1 trade"));
    }

    static Component letterReminder() {
        return message("story.before_inspect", journalHint());
    }

    static Component journalHint() {
        return JournalAction.text("lights_key", Component.keybind("key.craftai.journal"))
                .copy().withStyle(ChatFormatting.AQUA);
    }

    // Automatic updates point to the bound journal key. Only an explicit story query offers reply links.
    static Component kilnNotice(StoryBook book) {
        return message("story.kiln.result", book.kilnSeconds(), journalHint());
    }

    static Component kilnResult(StoryBook book) {
        var next = book.failure == Failure.NONE ? link("mail", "story check") : story("retry");
        return message("story.kiln.result", book.kilnSeconds(), next);
    }

    private void line(String key, Object... args) {
        source.sendSuccess(() -> message("story." + key, args), false);
    }

    private void links(Component... buttons) {
        var row = Component.empty();
        for (var button : buttons) row.append(button).append(" ");
        source.sendSuccess(() -> row, false);
    }

    int show() {
        if (s == null || s.act == Act.INVITATION) {
            line("invite");
            line("terms", link("base", "base"), link("crew", "crew"));
            links(story("start"), story("decline"));
        } else if (s.act == Act.DECLINED) {
            line("declined");
        } else if (s.act == Act.DONE) {
            JournalReply.related(source.getPlayer(), "souvenir lamps");
            JournalReply.offerLetter(source.getPlayer());
            line("end." + key(s.route), s.route == Route.KILN ? s.kilnSeconds() : s.work);
            line("done", s.inspection, link("album", "album"));
            var crew = s.route == Route.CREW ? link("tales", "crew tales " + s.work) : link("crew", "crew");
            links(base("ledger"), crew, story("start"));
        } else if (s.paused) {
            line("paused", story("resume"), story("decline"));
            line("separate", link("base", "base"), base("stop"));
        } else {
            if (s.failure != Failure.NONE) {
                String reason = s.route == Route.KILN && s.failure == Failure.EMPTY ? "kiln" : key(s.failure);
                source.sendFailure(message("story.failed." + reason, story("retry")));
            }
            switch (s.act) {
                case DEPART -> depart();
                case SHIFT -> shift();
                case HOME -> home();
                default -> throw new IllegalStateException(s.act.name());
            }
            links(story("status"), story("pause"), story("decline"));
        }
        return 1;
    }

    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }

    private void choices() {
        var row = Component.empty();
        for (var route : Route.values()) {
            if (route == s.route) continue;
            if (route == Route.LIGHTS && b.lampMask == 7 && s.act == Act.SHIFT) continue;
            if (route == Route.STOCK && (b.bench == null || !BaseWorkshop.supported(b.item()))) continue;
            if (route == Route.KILN && !FactoryChallengeStation.enabled(FactoryChallengeRound.Subject.SPRINT)) continue;
            row.append(story(key(route))).append(" ");
        }
        line(s.act == Act.DEPART ? "choose" : "switch", row);
    }

    private void depart() {
        line("depart", ShopCommands.itemName(b.product), link("base", "base"));
        var booked = booking(source.getPlayer(), b);
        if (booked != null) {
            source.sendSuccess(() -> booked, false);
            if (b.departure == null) line("manual", base("open"));
            return;
        }
        if (b.road == null || b.inspected) line("mark", base("road"));
        if (!b.open || b.bench == null && BaseWorkshop.supported(b.item()))
            line("open", base("bench"), base("open"));
        line("away");
        choices();
    }

    private void shift() {
        long proof = s.evidence(b, handoff);
        if (proof > 0) {
            if (s.route == Route.KILN) {
                source.sendSuccess(() -> kilnResult(s), false);
                return;
            }
            line(s.route == Route.CREW ? "handoff" : "receipt", proof);
            if (s.failure == Failure.NONE) line("send", link("mail", "story check"));
            return;
        }
        switch (s.route) {
            case TRADE -> line("trade", ShopCommands.itemName(b.product), link("base", "base"));
            case LIGHTS -> line("lights", base("road"), link("base", "base"));
            case CREW -> line("crew", link("invite", "crew invite"), link("crew", "crew"));
            case KILN -> {
                var owner = source.getPlayer();
                var round = FactoryChallenge.activeRound(owner);
                if (!b.dimension.equals(BaseOperations.dimension(owner))) line("dimension");
                else if (round == null) line("kiln.start", link("sprint", "factory sprint"));
                else if (s.watching(round)) line("kiln.firing", round.made, link("factory", "factory status"));
                else line("kiln.other", link("factory", "factory status"), link("cancel_sprint", "factory cancel"));
            }
            case STOCK -> {
                if (b.pending()) {
                    if (s.newOrder(b)) line("partial", b.delivered, b.requested, link("base", "base"));
                    else line("old", link("base", "base"));
                } else {
                    line("stock", ShopCommands.itemName(b.product), link("order", "base order 4"));
                    links(message("base.inputs." + ResourceLocation.parse(b.product).getPath()), link("base", "base"));
                }
            }
        }
        if (!b.open) line("closed", link("base", "base"));
        if (s.failure == Failure.NONE) line("risk", link("risk", "story check"));
        choices();
    }

    private void home() {
        JournalReply.offerLetter(source.getPlayer());
        line("home." + key(s.route), s.route == Route.KILN ? s.kilnSeconds() : s.work);
        long proof = s.evidence(b, null);
        if (b.road == null || b.inspected && proof == 0) {
            if (b.inspected) line("again");
            line("mark", base("road"));
            line("relight", base("open"));
        } else if (proof == 0) {
            line("road", base("inspect"), link("base", "base"));
        } else {
            line("inspected", proof);
        }
        if (s.failure == Failure.NONE)
            line(proof == 0 ? "risk" : "finish", link(proof == 0 ? "risk" : "check", "story check"));
        else line("repair", base("road"));
    }
}
