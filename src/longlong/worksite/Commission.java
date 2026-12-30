package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;

import static longlong.worksite.CommissionBook.*;
import static longlong.worksite.CommissionSite.*;
import static longlong.worksite.WorkshopCommands.message;

/** An optional story around a real shop. It observes the base, never opens it or spends its stock. */
final class Commission {
    private Commission() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("commission").executes(c -> run(c.getSource(), "main", 0));
        for (String verb : List.of("status", "offer", "notes"))
            root.then(Commands.literal(verb).executes(c -> run(c.getSource(), verb, 0)));
        for (String verb : List.of("accept", "decline", "cancel", "deliver", "leave", "note")) {
            var action = Commands.literal(verb).then(Commands.argument("number", IntegerArgumentType.integer(1))
                    .executes(c -> run(c.getSource(), verb, IntegerArgumentType.getInteger(c, "number"))));
            // Typed cancellation still works if permissions were disabled and the old card is gone.
            if (verb.equals("cancel")) action.executes(c -> run(c.getSource(), verb, 0));
            root.then(action);
        }
        return root;
    }

    private static boolean enabled(ServerPlayer p) {
        return p != null && BaseOperations.allowed(p) && WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES);
    }

    private static long now(ServerPlayer p) { return p.serverLevel().getServer().overworld().getGameTime(); }

    /** Before base inspection: a manual torch must not consume an active commission's last placement. */
    static boolean awaitingLamps(ServerPlayer owner, BaseBook b) {
        if (!enabled(owner) || b == null || !b.dimension.equals(BaseOperations.dimension(owner))) return false;
        var book = CommissionBook.get(owner, false);
        return book != null && book.awaitingLamps(b, now(owner));
    }

    static String summary(ServerPlayer owner) {
        if (!enabled(owner)) return "村庄委托暂不可查，请在单人世界里确认店铺权限。";
        var book = CommissionBook.get(owner, false);
        var r = book == null || !book.readable() ? null : book.current();
        var dimension = BaseOperations.dimension(owner);
        long time = now(owner);
        var base = r != null && r.accepted() && r.left(time) > 0 && r.road().dimension().equals(dimension)
                ? BaseBook.find(owner) : null;
        return describe(book, base, time, dimension);
    }

    // No registry identifiers, coordinates, player text or merchant names enter the desktop reply.
    static String describe(CommissionBook book, BaseBook b, long now, String dimension) {
        if (book != null && !book.readable()) return "村庄委托记录暂时无法核实。";
        var r = book == null ? null : book.current();
        if (r == null) {
            if (book == null || book.latest() == null) return "目前没有在办的村庄委托。";
            return "目前没有在办的村庄委托。上次点亮了回家的路，三盏灯都已验收，感谢笺留在游戏里。";
        }
        if (r.left(now) == 0) return "点亮回家的路已过期，未交回。请在游戏里查看。";
        if (!r.road().dimension().equals(dimension)) return "请回到委托所在的世界，再核实这段村路。";
        if (!r.accepted()) return "村庄委托《点亮回家的路》还没接下。";
        if (!r.road().matches(b)) return "店铺授权或村路已变，原委托不能按新路线交回。";
        var proof = proof(r, b);
        if (proof == null) return "这段村路的点灯凭证不齐，暂不能交回。";
        if (proof.inspected()) return "三盏灯已有验收回执。还要到现场核实路况，交给原村民或在原处留笺。";
        if (proof.lamps().size() == 3) return "账上记了三盏新灯，还要回村检查通行和亮度。";
        return "已接下点亮回家的路。店里记了" + proof.lamps().size() + "盏新灯，共需三盏。"
                + (b.open ? "还未验收。" : "店铺目前已暂停。");
    }

    private static int run(CommandSourceStack s, String verb, int id) {
        if (!WorkshopCommands.localOwner(s) || !s.getServer().isSameThread()) return 0;
        var p = s.getPlayer();
        if (s.getLevel() != p.serverLevel()) return fail(s, "disabled");
        boolean closing = verb.equals("cancel") || verb.equals("decline");
        if (!closing && !enabled(p)) return fail(s, "disabled");
        var book = CommissionBook.get(p, false);
        if (book != null && !book.readable()) return fail(s, "unreadable");
        if (verb.equals("note") || verb.equals("notes")) return history(s, book, id);
        var r = book == null ? null : book.current();
        if (id != 0 && (r == null || r.id() != id)) return fail(s, "stale", refresh());
        if (closing) {
            if (r == null || verb.equals("decline") && r.accepted()) return fail(s, "stale", refresh());
            book.close();
            line(s, r.accepted() ? "cancelled" : "declined", r.id());
            return 1;
        }
        long time = now(p);
        if (verb.equals("offer")) {
            if (r != null && r.left(time) > 0) return fail(s, "busy", refresh());
            return propose(s, book, aim(p).villager(), time);
        }
        if (r == null) {
            if (verb.equals("main") && (book == null || book.firstVisit())) {
                var v = aim(p).villager();
                if (v != null) return propose(s, book, v, time);
            }
            if (book != null && book.latest() != null)
                line(s, "last", book.latest().id(), link("notes", "commission notes"));
            line(s, "idle", link("offer", "commission offer"), link("shop", "base"));
            return 1;
        }
        if (r.left(time) == 0) {
            line(s, "expired", r.id(), action("cancel", r), link("offer", "commission offer"));
            return id == 0 ? 1 : 0;
        }
        if (!r.road().dimension().equals(BaseOperations.dimension(p))) return paused(s, r, "away");
        var b = BaseBook.find(p);
        if (!r.road().matches(b)) return paused(s, r, "changed");
        var visit = survey(p, b, !r.accepted());
        if (visit.issue() != null) return paused(s, r, visit.issue());
        if (!r.accepted()) {
            if (id == 0) return invitation(s, r, b, visit, time);
            if (!verb.equals("accept")) return fail(s, "stale", refresh());
            var v = aim(p).villager();
            if (v == null || !r.villager().equals(v.getUUID())) return paused(s, r, "person");
            var here = spot(p.serverLevel(), b, v);
            if (here == null || !originalSpot(p.serverLevel(), b, r.spot())
                    || (r.spot().place() == Place.MEETING ? r.spot().pos().distSqr(here.pos()) > 9 : !r.spot().equals(here)))
                return paused(s, r, "moved");
            book.accept(b, time, visit.low());
            line(s, "accepted", r.id());
            return progress(s, book.current(), b, visit, time);
        }
        if (verb.equals("accept")) return fail(s, "stale", refresh());
        if (id == 0) return progress(s, r, b, visit, time);
        return handover(s, book, b, visit, verb.equals("deliver"));
    }

    private static int handover(CommandSourceStack s, CommissionBook book, BaseBook b, Survey visit, boolean byHand) {
        var p = s.getPlayer();
        var r = book.current();
        var proof = proof(r, b);
        if (proof == null) return paused(s, r, "missing");
        if (!proof.inspected()) return paused(s, r, "unfinished");
        var target = aim(p);
        if (byHand) {
            if (target.villager() == null || !r.villager().equals(target.villager().getUUID()))
                return paused(s, r, "person");
        } else if (!canLeave(p.serverLevel(), b, r, target)) {
            return paused(s, r, "spot");
        }
        var note = book.finish(BaseOperations.day(p.serverLevel()), byHand, visit.low(), proof);
        StarEvents.emit(p, "shop_order", byHand ? "hand" : "note", 1);
        return show(s, note, b);
    }

    private static int propose(CommandSourceStack s, CommissionBook book, Villager v, long time) {
        if (v == null) return fail(s, "aim", link("offer", "commission offer"));
        var p = s.getPlayer();
        var b = BaseBook.find(p);
        var visit = survey(p, b, true);
        if (visit.issue() != null) {
            line(s, "retry", link("shop", "base"), link("offer", "commission offer"));
            return fail(s, visit.issue());
        }
        var spot = spot(p.serverLevel(), b, v);
        if (spot == null) return fail(s, "near", link("offer", "commission offer"));
        if (book == null) book = CommissionBook.get(p, true);
        var r = book.offer(v.getUUID(), resident(p, v, spot.place()), spot, b, time, visit.low());
        if (r == null) return fail(s, "missing");
        return invitation(s, r, b, visit, time);
    }

    private static int invitation(CommandSourceStack s, Order r, BaseBook b, Survey visit, long time) {
        mark(s.getPlayer(), b, r.spot());
        line(s, "proposal", r.id(), who(r.resident()), place(r.resident()), visit.low());
        line(s, "terms", (r.left(time) + 19) / 20, action("accept", r), action("decline", r));
        return 1;
    }

    private static int progress(CommandSourceStack s, Order r, BaseBook b, Survey visit, long time) {
        var proof = proof(r, b);
        if (proof == null) return paused(s, r, "missing");
        mark(s.getPlayer(), b, r.spot());
        int count = proof.lamps().size();
        line(s, "progress", r.id(), count, (r.left(time) + 1199) / 1200, refresh(), action("cancel", r));
        if (count < 3) {
            line(s, "stock", visit.torches(), 3 - count, link("shop", "base"));
            var booking = StoryPage.booking(s.getPlayer(), b);
            if (booking != null) s.sendSuccess(() -> booking, false);
            else if (!b.open) line(s, "open", link("open", "base open"));
            else line(s, "working", link("stop", "base stop"));
        } else if (!proof.inspected() && LanternWalk.needsLetter(s.getPlayer(), b)) {
            s.sendSuccess(StoryPage::letterReminder, false);
        } else {
            if (!proof.inspected()) line(s, "inspect", link("inspect", "base inspect"));
            else line(s, "checked", proof.inspection(), visit.low());
            line(s, "handover", who(r.resident()), place(r.resident()), action("deliver", r), action("leave", r));
        }
        return 1;
    }

    private static int history(CommandSourceStack s, CommissionBook book, int id) {
        if (book == null || book.latest() == null) return fail(s, "none");
        if (id == 0) {
            for (var note : book.notes()) {
                line(s, "row", note.id(), note.day(), who(note.resident()), note.proof().inspection(),
                        link("note", "commission note " + note.id()));
            }
            return 1;
        }
        for (var note : book.notes()) if (note.id() == id) return show(s, note, BaseBook.find(s.getPlayer()));
        return fail(s, "gone", link("notes", "commission notes"));
    }

    private static int show(CommandSourceStack s, Note note, BaseBook b) {
        var lamps = note.proof().lamps();
        long inspection = note.proof().inspection();
        line(s, "letter", note.id(), note.day(), who(note.resident()), place(note.resident()),
                message("commission." + (note.byHand() ? "hand" : "left")));
        line(s, "thanks." + (note.resident().regular() ? "regular"
                : note.resident().place().name().toLowerCase(Locale.ROOT)));
        line(s, "memory", note.dark(), note.light(), lamps.get(0), lamps.get(1), lamps.get(2), inspection);
        boolean latest = true;
        if (b != null) for (var row : b.memories()) {
            if (!row.action().equals("inspect") || !row.item().equals("minecraft:torch")
                    || row.quantity() != 3 || row.day() < 1 || row.earned() != 0) continue;
            if (row.number() == inspection) {
                if (latest) line(s, "keepsake", link("print", "souvenir lamps"), link("album", "album"));
                else line(s, "album", inspection, link("album", "album"));
                return 1;
            }
            latest = false;
        }
        line(s, "archive");
        return 1;
    }

    private static Component who(Resident resident) {
        String job = resident.profession();
        var role = job.startsWith("minecraft:") && !job.equals("minecraft:none")
                ? Component.translatable("entity.minecraft.villager." + job.substring(10))
                : Component.translatable("entity.minecraft.villager");
        return resident.regular() ? message("commission.regular", role) : role;
    }

    private static Component place(Resident resident) {
        return message("commission.place." + resident.place().name().toLowerCase(Locale.ROOT));
    }

    private static Component refresh() { return link("refresh", "commission status"); }
    private static Component action(String verb, Order r) { return link(verb, "commission " + verb + " " + r.id()); }

    static Component link(String label, String command) {
        var click = command.equals("base open") ? ClickEvent.Action.SUGGEST_COMMAND : ClickEvent.Action.RUN_COMMAND;
        return message("commission.link." + label).copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(JournalReply.link(click, "/craftai " + command)));
    }

    private static int paused(CommandSourceStack s, Order order, String issue) {
        line(s, "pause", order.id(), refresh(), action(order.accepted() ? "cancel" : "decline", order));
        return fail(s, issue);
    }

    private static int fail(CommandSourceStack s, String key, Object... args) {
        s.sendFailure(message("commission." + key, args));
        return 0;
    }

    private static void line(CommandSourceStack s, String key, Object... args) {
        s.sendSuccess(() -> message("commission." + key, args), false);
    }
}
