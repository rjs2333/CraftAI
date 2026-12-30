package longlong.worksite;

import net.minecraft.network.chat.Component;

/** Names belong to actions, not the chat syntax used by legacy shortcuts. */
public final class JournalLabels {
    private JournalLabels() {}

    public static String key(String route) {
        if (route.startsWith("@")) return route.substring(1).replace('/', '.');
        var w = route.split(" ", 5);
        if (w.length == 1) return w[0];
        String verb = w[0] + "." + w[1];
        return switch (w[0]) {
            case "album", "bag", "recipe" -> w[0];
            case "coach" -> switch (w[1]) {
                case "pantry", "me", "book", "recipe" -> verb;
                default -> "coach.details";
            };
            case "pantry" -> w[1].equals("chest") && w.length > 2 ? verb + "." + w[2] : verb;
            case "base" -> {
                if (w[1].equals("depart") && w.length > 3) yield "base.depart.trade";
                yield w.length > 2 && (w[1].equals("remote") || w[1].equals("focus") || w[1].equals("ideas"))
                        ? verb + "." + w[2] : verb;
            }
            case "skill" -> {
                if (w[1].equals("export") && w.length == 4) yield "skill.share";
                yield w[1].equals("teach") && w.length > 2 ? verb + "." + w[2] : verb;
            }
            case "journey" -> w[1].equals("plan") && w.length > 2 ? verb + "." + w[2] : verb;
            case "factory" -> w.length == 3 ? verb + ".here" : verb;
            case "wish" -> w.length > 2 && w[1].equals("choose") ? verb + "." + w[2] : verb;
            case "relay" -> {
                if (w[1].equals("start") && w.length > 3 && w[2].equals("client")) yield "relay.client." + w[3];
                yield w.length > 2 && (w[1].equals("start") || w[1].equals("blueprint") || w[1].equals("preview"))
                        ? verb + "." + w[2] : verb;
            }
            default -> verb;
        };
    }

    public static Component name(String route) {
        return Component.translatable("craftai.journal.do." + key(route));
    }

    public static Component settle() {
        return Component.translatable("ourscraft.desk.do.sign");
    }

    public static Component mail() {
        return Component.translatable("ourscraft.desk.do.mail");
    }

    public static Component early() {
        return Component.translatable("craftai.journal.do.story.early");
    }

    // The same story check posts a letter while away and settles the books after returning.
    static Component heading(String route, JournalSubject subject) {
        if (route.equals("story check")) {
            if (subject.early()) return early();
            if (subject.act() == StoryBook.Act.HOME) return settle();
            if (subject.act() == StoryBook.Act.SHIFT) return mail();
        }
        return label(route);
    }

    public static Component label(String route) {
        var w = route.split(" ", 5);
        if (w.length >= 3 && w[2].matches("[1-9][0-9]{0,18}")) {
            // Use the unit from the form. Numeric story text and build names are not IDs.
            String unit = switch (key(route)) {
                case "skill.show", "skill.review", "skill.revise", "skill.counter", "skill.restore",
                     "skill.forget", "skill.demo", "skill.exam", "skill.finish", "skill.cancel",
                     "skill.export", "skill.share", "journey.move", "journey.forget", "journey.quiz",
                     "journey.seal", "journey.open", "relay.record" -> "page_number";
                case "journey.list", "journey.journal" -> "sheet_number";
                case "journey.keep" -> "stop_number";
                case "crew.invite" -> "row_number";
                case "crew.tales", "paper.commission", "commission.accept", "commission.decline",
                     "commission.cancel", "commission.deliver", "commission.leave", "commission.note",
                     "relay.confirm", "relay.follow", "relay.check" -> "number";
                default -> null;
            };
            if (unit != null) return Component.translatable("craftai.journal.ui." + unit, name(route), w[2]);
        }
        if (w.length >= 3 && w[0].equals("wish") && !w[1].equals("choose"))
            return Component.translatable("craftai.journal.ui.which", name(route),
                    WorkshopCommands.message("wish.name." + w[2]));
        return name(route);
    }
}
