package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import longlong.worksite.JournalItems.Kind;
import longlong.worksite.JournalItemsBook.Ref;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.WorkshopCommands.message;

/** Resolve each reference against the books that own the facts. No command execution or task creation. */
record JournalItemsPage(Ref ref, List<Component> lines, List<String> next, String problem) {
    static Component text(String key, Object... args) {
        return Component.translatable("craftai.journal.journalitem." + key, args);
    }

    private static JournalItemsPage error(String reason) {
        return new JournalItemsPage(null, List.of(), List.of(), reason);
    }

    static JournalItemsPage lookup(ServerPlayer owner, Kind kind, int note, boolean existing) {
        var base = BaseBook.find(owner);
        return switch (kind) {
            case ORDER -> order(base, existing);
            case STORY -> story(base, StoryBook.get(owner, false), existing);
            case COMMISSION -> commission(base, CommissionBook.get(owner, false), note, existing);
        };
    }

    static JournalItemsPage order(BaseBook b, boolean existing) {
        if (b == null) return error(existing ? "damaged" : "no_order");
        if (b.requested == 0)
            return error(existing ? "expired" : "no_order");
        if (b.grant == null || b.orderNumber < 1 || b.requested < 1 || b.requested > 256 || b.delivered < 0
                || b.cancelled && b.delivered >= b.requested
                || !Policy.registryId(b.product) || !BaseWorkshop.supported(b.item())) return error("damaged");
        var ref = new Ref(Kind.ORDER, b.orderNumber, b.grant + "/" + b.product + "/" + b.requested);
        String phase = b.cancelled ? "cancelled" : !b.pending() ? "filled"
                : b.delivered > 0 ? "partial" : "accepted";
        var lines = new ArrayList<Component>();
        lines.add(text("order", b.orderNumber, ShopCommands.itemName(b.product), message("base.phase." + phase)));
        lines.add(text("progress", b.delivered, b.requested));
        if (b.pending()) {
            lines.add(message("base.inputs." + ResourceLocation.parse(b.product).getPath()));
            lines.add(text(b.open ? "pending" : "stopped"));
        } else {
            lines.add(text(b.cancelled ? "cancelled" : "filled"));
        }
        return new JournalItemsPage(ref, lines, List.of("base status", "base ledger"), null);
    }

    static JournalItemsPage story(BaseBook b, StoryBook s, boolean existing) {
        if (s == null) return error(existing ? "damaged" : "no_story");
        if (s.act == StoryBook.Act.UNREADABLE) return error("damaged");
        if (s.act != StoryBook.Act.HOME && s.act != StoryBook.Act.DONE)
            return error(existing ? "expired" : "no_story");
        boolean done = s.act == StoryBook.Act.DONE;
        if (s.route == null || b == null) return error("damaged");
        if (!done && !s.sameShop(b)) return error("expired");
        long inspection = done ? s.inspection : s.evidence(b, null);
        var lines = new ArrayList<Component>();
        Ref ref;
        switch (s.route) {
            case KILN -> {
                // Two sprints can take exactly the same time. Use a real inspection, never ticks, as the key.
                if (inspection < 1) return error(existing ? "expired" : "kiln_wait");
                ref = new Ref(Kind.STORY, inspection, "KILN/" + s.kilnSeconds());
                lines.add(text("kiln", s.kilnSeconds()));
            }
            case CREW -> {
                if (s.work < 1) return error("damaged");
                ref = new Ref(Kind.STORY, s.work, "CREW");
                lines.add(text("crew", s.work));
            }
            default -> {
                String event = switch (s.route) {
                    case TRADE -> "trade";
                    case STOCK -> "made";
                    case LIGHTS -> "lamp";
                    default -> throw new IllegalStateException(s.route.name());
                };
                var row = receipt(b, s.work, event);
                if (row == Row.INVALID) return error("damaged");
                ref = new Ref(Kind.STORY, s.work, s.route.name());
                lines.add(text(event, s.work));
                if (row == Row.ARCHIVED) lines.add(text("archived"));
            }
        }
        if (done && inspection <= 0) return error("damaged");
        if (inspection > 0 && !inspection(b, inspection, lines)) return error("damaged");
        if (!done) {
            if (s.paused) lines.add(text("paused"));
            else if (s.failure != StoryBook.Failure.NONE) lines.add(text("repair"));
            else if (inspection > 0) lines.add(text("return"));
            else if (b.road == null || b.inspected) lines.add(text("mark"));
            else lines.add(text("inspect", b.lamps()));
        }
        return new JournalItemsPage(ref, lines, List.of("story status", "base ledger", "base status"), null);
    }

    static JournalItemsPage commission(BaseBook b, CommissionBook book, int id, boolean existing) {
        if (book == null && existing) return error("damaged");
        if (book != null && !book.readable()) return error("damaged");
        if (book == null || book.latest() == null)
            return error(existing || id != 0 ? "expired" : "no_commission");
        var note = id == 0 ? book.latest() : book.notes().stream().filter(n -> n.id() == id).findFirst().orElse(null);
        if (note == null) return error("expired");
        var lamps = note.proof().lamps();
        long check = note.proof().inspection();
        if (b == null || note.id() < 1 || lamps.size() != 3 || lamps.get(0) >= lamps.get(1)
                || lamps.get(1) >= lamps.get(2) || lamps.get(2) >= check) return error("damaged");
        for (long lamp : lamps) if (receipt(b, lamp, "lamp") == Row.INVALID) return error("damaged");
        var lines = new ArrayList<Component>();
        lines.add(text("note", note.id(), note.day(), message(note.byHand() ? "commission.hand" : "commission.left")));
        lines.add(text("lamps", lamps.get(0), lamps.get(1), lamps.get(2)));
        lines.add(text("light", note.dark(), note.light()));
        if (!inspection(b, check, lines)) return error("damaged");
        var ref = new Ref(Kind.COMMISSION, note.id(), lamps + "/" + check);
        return new JournalItemsPage(ref, lines, List.of("commission note " + note.id(), "base ledger"), null);
    }

    private enum Row { PRESENT, ARCHIVED, INVALID }

    /** A rolled-out row can still be attested by the checked story or a retained village proof. */
    private static Row receipt(BaseBook b, long number, String event) {
        if (number < 1 || number > b.serial) return Row.INVALID;
        for (var r : b.memories()) {
            if (r.number() != number) continue;
            if (!event.equals(r.action()) || r.day() < 1 || r.quantity() < 1) return Row.INVALID;
            boolean valid = switch (event) {
                case "inspect", "lamp" -> r.item().equals("minecraft:torch") && r.earned() == 0
                        && r.quantity() == (event.equals("lamp") ? 1 : 3);
                case "trade" -> r.earned() > 0 && Policy.registryId(r.witness()) && Policy.registryId(r.item());
                case "made" -> Policy.registryId(r.item()) && r.earned() == 0;
                default -> false;
            };
            return valid ? Row.PRESENT : Row.INVALID;
        }
        return b.receipts.size() == 32 && b.receipts.getFirst().number() > number ? Row.ARCHIVED : Row.INVALID;
    }

    private static boolean inspection(BaseBook b, long number, List<Component> lines) {
        Row row = receipt(b, number, "inspect");
        if (row == Row.INVALID) return false;
        lines.add(text("accepted", number));
        if (row == Row.ARCHIVED) {
            lines.add(text("old"));
        } else {
            boolean latest = Souvenir.sources(null, b).stream().anyMatch(source -> source.receipt() == number);
            lines.add(text(latest ? "ticket" : "older"));
        }
        return true;
    }
}
