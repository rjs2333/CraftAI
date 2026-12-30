package longlong.worksite.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalLabels;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Rebuild plain localized text, with only the handler's own buttons. Never dispatch text from a note. */
final class JournalTranscript {
    record Choice(Component label, String route, String copy) {}

    final List<Component> lines = new ArrayList<>();
    private final LinkedHashMap<String, Choice> links = new LinkedHashMap<>();
    private final List<ClickEvent> trusted;
    private Choice early;

    JournalTranscript(String route, JournalAction.Result result) {
        trusted = result.shortcuts();
        if (result.ok()) for (var next : result.related()) {
            if (route.equals("base inspect") && next.equals("story check"))
                links.put(next, new Choice(JournalLabels.settle(), next, null));
            else add(next);
        }
        for (var line : result.lines()) {
            var cleaned = read(line, true);
            if (!cleaned.getString().isBlank()) lines.add(cleaned);
            if (line.getContents() instanceof TranslatableContents translation
                    && (translation.getKey().equals("craftai.command.relay.preview")
                    || translation.getKey().equals("craftai.command.relay.hand_preview"))) {
                var hover = line.getStyle().getHoverEvent();
                var bill = hover == null ? null : hover.getValue(HoverEvent.Action.SHOW_TEXT);
                if (bill != null) lines.add(Component.literal(bill.getString()));
            }
        }
        if (lines.isEmpty()) lines.add(JournalFrame.ui(result.ok() ? "done" : "failed"));
        if (result.ok()) {
            if (route.startsWith("base order ")) add("paper order");
            if (route.equals("base inspect")) add("story");
            if (route.startsWith("commission note ")) add("paper commission " + route.substring("commission note ".length()));
            if (route.startsWith("commission deliver ") || route.startsWith("commission leave ")) add("paper commission");
            if (route.equals("skill list") || route.equals("skill")) add("@more/skill");
            if (route.startsWith("factory ") && !route.equals("factory cancel")) add("factory cancel");
            if (route.startsWith("journey ") && !route.equals("journey status")) add("journey");
            if (route.startsWith("shop open ")) add("shop status");
        }
        // Waiting or inspecting is the normal path. Keep deliberate early submission in More.
        if (early != null) links.putIfAbsent(early.route(), early);
    }

    List<Choice> choices() {
        // Every receipt already has a permanent Journal button.
        return links.values().stream().filter(c -> !c.route().equals("desk") && !c.route().equals("@desk")).toList();
    }

    private Component add(String route) {
        var caption = JournalLabels.label(route);
        links.putIfAbsent(route, new Choice(caption, route, null));
        return caption;
    }

    private Component shortcut(Component source, ClickEvent link) {
        if (link.getAction() == ClickEvent.Action.COPY_TO_CLIPBOARD) {
            var caption = JournalFrame.ui("copy");
            links.putIfAbsent("@copy", new Choice(caption, "", link.getValue()));
            return caption;
        }
        String raw = link.getValue();
        if (!raw.startsWith("/ourscraft ") && !raw.startsWith("/craftai ")) return null;
        String route = raw.substring(raw.indexOf(' ')+1).strip();
        if (route.startsWith("checkup quote")) route = "@pick/quote";
        var caption = JournalLabels.label(route);
        if (route.startsWith("coach ") && source.getContents() instanceof TranslatableContents)
            caption = Component.literal(source.getString());
        if (route.equals("story check") && source.getContents() instanceof TranslatableContents entry) {
            switch (entry.getKey()) {
                case "craftai.command.story.link.mail" -> caption = JournalLabels.mail();
                case "craftai.command.story.link.check" -> caption = JournalLabels.settle();
                case "craftai.command.story.link.risk" -> {
                    early = new Choice(JournalLabels.early(), route, null);
                    return early.label();
                }
            }
        }
        links.putIfAbsent(route, new Choice(caption, route, null));
        return caption;
    }

    private boolean ourLink(Component source) {
        var link = source.getStyle().getClickEvent();
        return link != null && trusted.stream().anyMatch(item -> item == link);
    }

    // Legacy chat rows end in separate action buttons. Keep embedded prices, conditions
    // and non-clickable status words (for example the inspection result) in the text.
    private static boolean trailingAction(String key, int index) {
        return switch (key) {
            case "craftai.command.base.till" -> true;
            case "craftai.command.story.finish", "craftai.command.story.send",
                    "craftai.command.story.risk" -> index == 0;
            case "craftai.command.base.working", "craftai.command.base.road",
                    "craftai.command.story.road", "craftai.command.story.kiln.result",
                    "craftai.command.story.done" -> index == 1;
            case "craftai.command.base.departing", "craftai.command.base.depart_trade",
                    "craftai.command.base.opened", "craftai.command.base.welcome" -> index == 2;
            case "craftai.command.base.totals" -> index == 3;
            default -> false;
        };
    }

    private Component read(Component source, boolean separate) {
        var link = source.getStyle().getClickEvent();
        Component label = ourLink(source) ? shortcut(source, link) : null;
        if (source.getContents() instanceof TranslatableContents entry) {
            String key = entry.getKey();
            Object[] args = entry.getArgs().clone();
            for (int i=0; i<args.length; i++) {
                if (args[i] instanceof Component component)
                    args[i] = read(component, trailingAction(key, i));
            }
            // Some legacy actions turn an entire explanation into a shortcut. Keep the
            // conditions on screen and put only the short action name on the button.
            boolean keepBody = false;
            switch (key) {
                case "craftai.command.skillcard.confirm" -> {
                    args = new Object[] {Component.translatable("craftai.journal.do.skill.share")};
                    keepBody = true;
                }
                case "craftai.command.checkup.quote.hint" -> keepBody = true;
                case "craftai.command.factory.here.required" -> {
                    if (args.length == 1) args[0] = JournalLabels.name("factory " + args[0] + " here");
                }
                case "craftai.command.factory.setup.power", "craftai.command.factory.setup.energy" -> {
                    if (args.length == 1 && " here".equals(args[0])) {
                        var name = JournalLabels.name(key.endsWith(".power") ? "factory power here" : "factory energy here");
                        args[0] = JournalAction.text("trial_here", name);
                    }
                }
            }
            if (label == null || keepBody)
                label = Component.translatableWithFallback(key, entry.getFallback(), args);
            else if (separate) label = Component.empty();
        }
        if (label == null) label = Component.literal(source.plainCopy().getString());
        var result = label.copy();
        for (var child : source.getSiblings()) result.append(read(child, separate));
        return result;
    }
}
