package longlong.worksite;

import java.lang.ref.WeakReference;
import java.util.Locale;
import longlong.learning.SkillCard;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.SkillNotebook.*;
import static longlong.worksite.SkillNotebookData.*;
import static longlong.worksite.WorkshopCommands.message;

/** One owner-selected rule, copied as inert text. No file paths, component data, scripts or automatic import. */
final class SkillCardCommands {
    private SkillCardCommands() {}

    record Preview(Page page, Face face, WeakReference<ServerPlayer> actor, long start) {
        boolean matches(Page current, Face target, ServerPlayer owner) {
            long elapsed = owner.serverLevel().getGameTime() - start;
            return page == current && face.equals(target) && actor.get() == owner && elapsed >= 0 && elapsed <= 600;
        }
    }

    // getPlayer() also resolves /execute as. Require the underlying player command source, not a command block.
    static boolean direct(CommandSourceStack source, ServerPlayer owner) {
        if (source.isSilent() || source.getLevel() != owner.serverLevel()) return false;
        try {
            var origin = CommandSourceStack.class.getDeclaredField("source");
            return origin.trySetAccessible() && origin.get(JournalReply.original(source)) == owner;
        } catch (ReflectiveOperationException | SecurityException unavailable) {
            return false;
        }
    }

    static int progress(CommandSourceStack source, SkillNotebookData book, Page page) {
        var card = page.card();
        var proof = page.evidence();
        int n = page.number();
        if (book.pending(source.getPlayer()) && book.exam.page() == n) return say(source, "skillcard.busy", n);
        if (!page.exceptions().isEmpty()) return say(source, "skillcard.exceptions", n);
        if (card.smelting()) {
            if (!proof.demonstrated()) return say(source, "skillcard.need_demo", n);
            say(source, "skillcard.count", proof.supports().size());
        } else {
            say(source, "skillcard.ports", proof.supports().size());
        }
        if (page.verified()) return say(source, card.smelting() ? "skillcard.verified" : "skillcard.port_verified", n);
        if (proof.supports().size() == 2) say(source, "skillcard.rotate");
        return say(source, card.smelting() ? "skillcard.next_exam" : "skillcard.next_port", n);
    }

    /** Like the notebook's exceptions, these locations are shown only by the owner's local show command. */
    static void showLocalEvidence(CommandSourceStack source, Page page) {
        var demo = page.demo().face();
        var origin = BlockPos.of(demo.site().pos());
        say(source, "skillcard.origin", page.card().environment(), demo.site().dimension(),
                origin.getX(), origin.getY(), origin.getZ());
        int i = 0;
        for (var face : page.evidence().supports()) {
            var pos = BlockPos.of(face.site().pos());
            say(source, "skillcard.witness", ++i, pos.getX(), pos.getY(), pos.getZ(),
                    direction(face.front()), side(face), direction(face.direction()),
                    message(page.card().smelting() ? "skillcard.stone" : "skillcard.port"));
        }
    }

    static int receive(CommandSourceStack source, SkillNotebookData book, String text) {
        var parsed = SkillCard.parse(text);
        if (parsed.error() != null) return fail(source, error(parsed.error()));
        var card = parsed.card();
        var task = Task.valueOf(card.task().toUpperCase(Locale.ROOT));
        var old = book.find(task, card.block());
        if (old != null) return fail(source,
                card.equals(old.card()) ? "skillcard.duplicate" : "skillcard.conflict", old.number());
        if (book.pages().size() == LIMIT) return fail(source, "skill.full", LIMIT);
        var owner = source.getPlayer();
        var now = SkillNotebookTarget.aimed(owner, task, card.block(), null);
        if (now == null || now.access() != Access.READY || !card.equals(SkillCardEvidence.rule(task, now.face())))
            return fail(source, "skillcard.import_face", card.block(), message("skill.side." + card.side()),
                    message("skill.mode." + card.mode()));
        if (card.smelting() && (!WorkshopConfig.enabled(Feature.RECIPES) || SkillCardExam.recipe(owner) == null))
            return fail(source, "skillcard.recipe");
        var page = book.accept(card, now);
        say(source, "skillcard.imported", page.number(), card.block(), side(now.face()), task(task));
        return progress(source, book, page);
    }

    static String error(SkillCard.Error error) {
        return error == SkillCard.Error.VERSION ? "skillcard.version" : "skillcard.format";
    }

    static Component description(SkillCard rule) {
        return message("skillcard.description", rule.block(), message("skill.task." + rule.task()),
                message("skill.side." + rule.side()), message("skill.mode." + rule.mode()), rule.environment(),
                message(rule.smelting() ? "skillcard.stone" : "skillcard.port"));
    }

    static Component copyButton(SkillCard rule) {
        return Component.literal(rule.token()).withStyle(s ->
                s.withUnderlined(true).withClickEvent(JournalReply.link(ClickEvent.Action.COPY_TO_CLIPBOARD, rule.token())));
    }

    static int share(CommandSourceStack source, SkillNotebookData book, Page page, boolean confirm) {
        var prior = book.preview;
        book.preview = null;
        int number = page.number();
        if (page.card() == null) return fail(source, "skillcard.unsupported");
        if (!page.verified()) return fail(source, "skillcard.unverified", number);
        var owner = source.getPlayer();
        var rule = page.card();
        var now = SkillNotebookTarget.aimed(owner, page.task(), rule.block(), rule.side());
        if (now == null) return fail(source, "skillcard.recheck", number);
        if (now.access() != Access.READY || !page.evidence().supports().contains(now.face())) {
            book.review(page, now);
            if (!book.get(number).verified()) return fail(source, "skillcard.revoked", number);
            return fail(source, "skillcard.recheck", number);
        }
        if (rule.smelting()) {
            if (!WorkshopConfig.enabled(Feature.RECIPES)) return fail(source, "skillcard.disabled");
            if (SkillCardExam.recipe(owner) == null) {
                book.invalidate(page);
                return fail(source, "skillcard.recipe");
            }
        }
        if (!confirm) {
            book.preview = new Preview(page, now.face(), new WeakReference<>(owner), owner.serverLevel().getGameTime());
            say(source, "skillcard.preview", number, description(rule));
            var command = "/ourscraft skill export " + number + " confirm";
            var button = message("skillcard.confirm", command).copy().withStyle(s ->
                    s.withUnderlined(true).withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, command)));
            source.sendSuccess(() -> button, false);
            return 1;
        }
        if (prior == null || !prior.matches(page, now.face(), owner)) return fail(source, "skillcard.expired", number);
        return say(source, "skillcard.exported", copyButton(rule));
    }
}
