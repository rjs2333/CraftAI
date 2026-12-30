package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.Locale;
import java.util.OptionalInt;
import longlong.learning.SkillCard;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.SkillNotebookData.*;
import static longlong.worksite.WorkshopCommands.message;

/** One owner request at a time. Only the explicit "coal" verbs make a single sided delivery. */
final class SkillNotebook {
    private SkillNotebook() {}

    enum Action { LIST, TEACH, SHOW, REVIEW, COUNTER, REVISE, RESTORE, FORGET,
        DEMO, EXAM, FINISH, CANCEL, EXPORT, CONFIRM, IMPORT }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("skill").executes(c -> run(c, Action.LIST, null));
        var teach = Commands.literal("teach");
        for (var task : Task.values()) teach.then(Commands.literal(task.key()).then(reason(Action.TEACH, task)));
        root.then(teach);
        for (var action : Action.values()) {
            if (action == Action.TEACH || action == Action.CONFIRM) continue;
            var verb = Commands.literal(action.name().toLowerCase(Locale.ROOT));
            var page = Commands.argument("page", IntegerArgumentType.integer(1, LIMIT));
            switch (action) {
                case LIST -> verb.executes(c -> run(c, action, null));
                case IMPORT -> verb.then(Commands.argument("card", StringArgumentType.greedyString())
                        .executes(c -> run(c, action, null)));
                case EXPORT -> verb.then(page.executes(c -> run(c, action, null))
                        .then(Commands.literal("confirm").executes(c -> run(c, Action.CONFIRM, null))));
                case DEMO, EXAM -> verb.then(page.executes(c -> run(c, Action.SHOW, null))
                        .then(Commands.literal("coal").executes(c -> run(c, action, null))));
                case COUNTER, REVISE -> verb.then(page.then(reason(action, null)));
                case RESTORE -> verb.then(page.then(Commands.argument("exception", IntegerArgumentType.integer(1, MAX_EXCEPTIONS))
                        .executes(c -> run(c, action, null))));
                default -> verb.then(page.executes(c -> run(c, action, null)));
            }
            root.then(verb);
        }
        return root;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> reason(Action action, Task task) {
        return Commands.argument("why", StringArgumentType.greedyString())
                .suggests((c, builder) -> SharedSuggestionProvider.suggest(REASONS, builder))
                .executes(c -> run(c, action, task));
    }

    private static boolean authorized(ServerPlayer owner) {
        if (owner == null) return false;
        var server = owner.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(owner.getGameProfile())
                && server.getPlayerList().getPlayer(owner.getUUID()) == owner
                && owner.isAlive() && !owner.isSpectator()
                && WorkshopConfig.enabled(Feature.LEARNING) && WorkshopConfig.enabled(Feature.MACHINES);
    }

    static String summary(ServerPlayer player) {
        if (!authorized(player)) return "";
        var book = SkillNotebookData.peek(player);
        if (book != null && book.pending(player))
            return "第 " + book.exam.page() + " 页已投煤，尚未验收。先别取货。投煤后 60 秒内，对准原炉的同一面，"
                    + "在「技能学习」点「更多」里的「验收这次投煤」，选第 " + book.exam.page() + " 页核对新产出。";
        return book == null ? EMPTY : book.summary();
    }

    static OptionalInt verifiedCount(ServerPlayer player) {
        if (!authorized(player)) return OptionalInt.empty();
        var book = SkillNotebookData.peek(player);
        return OptionalInt.of(book == null ? 0 : (int)book.pages().stream().filter(Page::verified).count());
    }

    /** Read a code handed to a teammate; no access to an owner's notebook, coordinates or world. */
    static Component cardHint(String token) {
        var parsed = SkillCard.parse(token);
        if (parsed.error() != null) return message(SkillCardCommands.error(parsed.error()));
        return message("skillcard.hint", SkillCardCommands.description(parsed.card()));
    }

    private static int run(CommandContext<CommandSourceStack> context, Action action, Task task) {
        var source = context.getSource();
        if (!WorkshopCommands.localOwner(source)) return 0;
        var owner = source.getPlayer();
        if (!authorized(owner)) return fail(source, "skill.disabled");
        if (switch (action) {
            case DEMO, EXAM, FINISH, CANCEL, EXPORT, CONFIRM, IMPORT -> !SkillCardCommands.direct(source, owner);
            default -> false;
        }) return fail(source, "skillcard.owner");
        var book = SkillNotebookData.of(owner);
        if (action == Action.IMPORT)
            return SkillCardCommands.receive(source, book, StringArgumentType.getString(context, "card"));
        if (action == Action.LIST) {
            for (var page : book.pages()) {
                say(source, "skill.row", page.number(), page.demo().face().block(), task(page.task()),
                        side(page.demo().face()), page.exceptions().size());
            }
            say(source, "skill.start");
            say(source, "skillcard.help");
            return say(source, "skill.help");
        }
        String reason = switch (action) {
            case TEACH, COUNTER, REVISE -> StringArgumentType.getString(context, "why").strip();
            default -> null;
        };
        if (reason != null && !validReason(reason)) return fail(source, "skill.reason");
        if (action == Action.TEACH) {
            var now = SkillNotebookTarget.aimed(owner, task, null, null);
            if (now == null) return fail(source, "skill.aim." + task.key());
            if (now.access() != Access.READY) return blocked(source, task, now.face());
            var existing = book.find(task, now.face().block());
            if (existing != null) return fail(source, "skill.duplicate", existing.number());
            var page = book.teach(task, now, reason);
            if (page == null) return fail(source, "skill.full", LIMIT);
            var target = StarCrafts.taught(page);
            if (target != null) StarEvents.emit(owner, "skill", target, 1);
            describe(source, page);
            if (page.card() != null) return SkillCardCommands.progress(source, book, page);
            return say(source, "skill.next", page.number());
        }
        int number = IntegerArgumentType.getInteger(context, "page");
        var page = book.get(number);
        if (page == null) return fail(source, "skill.missing", number);
        switch (action) {
            case EXPORT, CONFIRM -> {
                return SkillCardCommands.share(source, book, page, action == Action.CONFIRM);
            }
            case DEMO, EXAM, FINISH, CANCEL -> {
                return SkillCardExam.run(source, book, page, action);
            }
            case SHOW -> {
                book.select(page);
                describe(source, page);
                if (page.card() == null) say(source, page.rotated() ? "skill.verified" : "skill.unverified", page.number());
                else {
                    SkillCardCommands.progress(source, book, page);
                    SkillCardCommands.showLocalEvidence(source, page);
                }
                int i = 0;
                for (var entry : page.exceptions()) {
                    var pos = BlockPos.of(entry.face().site().pos());
                    say(source, entry.conflict() ? "skill.exception_conflict" : "skill.exception", ++i,
                            entry.face().site().dimension(), pos.getX(), pos.getY(),
                            pos.getZ(), side(entry.face()), mode(entry.face()), why(entry), number);
                }
                return say(source, "skill.manage", number);
            }
            case FORGET -> {
                book.forget(page);
                return say(source, "skill.forgot", number);
            }
            case RESTORE -> {
                if (!book.restore(page, IntegerArgumentType.getInteger(context, "exception")))
                    return fail(source, "skill.no_exception", number);
                return say(source, "skill.restored", number);
            }
            default -> { /* Only the remaining verbs need a fresh reading. */ }
        }

        var taught = page.demo().face();
        var now = SkillNotebookTarget.aimed(owner, page.task(), taught.block(),
                action == Action.REVISE ? null : taught.side());
        if (now == null) {
            if (action == Action.REVIEW) book.review(page, null);
            return fail(source, "skill.unknown", taught.block());
        }
        var face = now.face();
        if (action == Action.REVISE) {
            if (now.access() != Access.READY) return blocked(source, page.task(), face);
            if (page.exceptionAt(face.site()) != null) return fail(source, "skill.excluded", number);
            var revised = book.revise(page, now, reason);
            if (page.task() == Task.LABEL && !taught.side().equals(revised.demo().face().side()))
                StarEvents.emit(owner, "skill", "shift", 1);
            describe(source, revised);
            return say(source, "skill.revised", number);
        }
        if (now.access() == Access.AIM) {
            if (action == Action.REVIEW) book.review(page, now);
            return fail(source, "skill.point", side(face), direction(face.direction()), number);
        }
        if (action == Action.COUNTER) {
            if (!book.counter(page, now, reason)) return fail(source, "skill.limit", MAX_EXCEPTIONS, number);
            var target = StarCrafts.counter(page, now);
            if (target != null) StarEvents.emit(owner, "skill", target, 1);
            if (page.card() != null) say(source, "skillcard.revoked", number);
            return say(source, "skill.counter", number, side(face), direction(face.direction()), mode(face));
        }
        var result = book.review(page, now);
        if (page.verified() && !book.get(number).verified()) say(source, "skillcard.revoked", number);
        if (result == Result.CONFLICT) {
            if (taught.mode().equals(face.mode()))
                return fail(source, "skill.denied", side(face), direction(face.direction()), mode(face), task(page.task()));
            return fail(source, "skill.conflict", side(face), direction(face.direction()), mode(taught), mode(face),
                    task(page.task()), number);
        }
        if (result == Result.EXCEPTION)
            return fail(source, "skill.skip", side(face), direction(face.direction()), why(page.exceptionAt(face.site())), number);
        if (result != Result.ROTATED && result != Result.MATCH)
            return fail(source, "skill.unknown", taught.block());
        if (page.card() != null && !page.evidence().sameEnvironment(page, face))
            return fail(source, "skillcard.mismatch", number);
        if (page.card() != null && page.card().smelting() && WorkshopConfig.enabled(Feature.RECIPES)
                && SkillCardExam.recipe(owner) == null) {
            book.invalidate(book.get(number));
            return fail(source, "skillcard.recipe");
        }
        var target = StarCrafts.reviewed(page, book.get(number));
        if (target != null) StarEvents.emit(owner, "skill", target, 1);
        say(source, "skill.rotation", direction(taught.front()), direction(face.front()), side(face),
                direction(taught.direction()), direction(face.direction()));
        say(source, "skill.match", mode(face), task(page.task()), why(page));
        if (page.card() != null) return SkillCardCommands.progress(source, book, book.get(number));
        return say(source, result == Result.ROTATED ? "skill.verified" : "skill.try_again", number);
    }

    private static void describe(CommandSourceStack source, Page page) {
        var face = page.demo().face();
        if (page.evidence().fromCard())
            say(source, "skillcard.note", page.number(), face.block(), task(page.task()), direction(face.front()),
                    side(face), direction(face.direction()), mode(face));
        else say(source, "skill.note", page.number(), face.block(), task(page.task()), direction(face.front()),
                side(face), direction(face.direction()), mode(face), why(page.demo()));
    }

    private static int blocked(CommandSourceStack source, Task task, Face face) {
        return fail(source, task.accepts(face.block(), face.mode()) ? "skill.denied" : "skill.blocked",
                side(face), direction(face.direction()), mode(face), task(task));
    }

    static Component task(Task task) { return message("skill.task." + task.key()); }
    static Component side(Face face) { return message("skill.side." + face.side()); }
    static Component direction(String name) { return message("skill.direction." + name); }
    static Component mode(Face face) { return message("skill.mode." + face.mode()); }
    private static Component why(Page page) {
        return page.evidence().fromCard() ? message("skillcard.why") : why(page.demo());
    }
    private static Component why(Example entry) {
        return REASONS.contains(entry.reason()) ? message("skill.why." + entry.reason()) : Component.literal(entry.reason());
    }

    static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(message(key, args));
        return 0;
    }

    static int say(CommandSourceStack source, String key, Object... args) {
        source.sendSuccess(() -> message(key, args), false);
        return 1;
    }
}
