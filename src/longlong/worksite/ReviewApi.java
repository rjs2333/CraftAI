package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import longlong.learning.TrialMemory;
import longlong.ledger.StockEvidence;
import java.util.Optional;

/** Voluntary, in-memory feedback only. The model cannot supply the measurements. */
public final class ReviewApi {
    private ReviewApi() {}

    private static final SessionBook SESSIONS = new SessionBook();

    private record Context(Observer.Settings settings, TrialMemory memory, long tick) {
        Optional<StockEvidence> read(ServerCall call) {
            return StockEvidence.from(settings.scope(), Observer.measure(call.her(), settings));
        }
    }

    private static Context open(ServerCall call) {
        var body = call.her();
        var level = body.serverLevel();
        var settings = Observer.authorized(body, Feature.LEARNING);
        if (settings != null && !WorkshopConfig.enabled(Feature.MACHINES)) return null;
        var memory = SESSIONS.access(level.getServer(), body.getUUID(), body, body.resolveOwnerPlayer(),
                settings, call.isReplay());
        return memory == null ? null : new Context(settings, memory, level.getGameTime());
    }

    public record Hypothesis(@Doc("Input registry ID discovered in the current pack.") String input,
                             @Doc("Predicted positive input loss.") int consume,
                             @Doc("A distinct output registry ID.") String output,
                             @Doc("Predicted positive output gain.") int gain,
                             @Doc("What you chose to investigate this time.") TrialMemory.Focus focus) {}

    public record Ticket(@Doc("Ticket from this session's begin.") String ticket) {}

    @Fn("Start a bounded before/after comparison of approved storage. No action is issued.")
    @Example("return workshop.learning.begin(\"example:input\", 1, \"example:output\", 1, \"stock\")")
    @Note("Only in an opted-in fixture. Check current recipes and constraints yourself. The focus is a hypothesis.")
    public static TrialMemory.Receipt begin(ServerCall call, Hypothesis args) {
        var context = open(call);
        if (context == null) return new TrialMemory.Receipt("unavailable", "");
        var goal = new TrialMemory.Goal(args.input(), args.consume(), args.output(), args.gain(), args.focus());
        return context.memory().begin(context.tick(), goal, context.read(call));
    }

    @Fn("Read approved storage again and compare both predicted changes once.")
    @Example("return workshop.learning.check(\"ticket-from-begin\")")
    @Note("A paired change measures correlation only. Verify delivery and attribution independently. On unresolved changes, inspect again before acting.")
    public static String check(ServerCall call, Ticket args) {
        var context = open(call);
        return context == null ? "unavailable" : context.memory().check(context.tick(), args.ticket(), context.read(call));
    }

    @Fn("Read this session's weak evidence for a check to consider on a different task.")
    @Example("return workshop.learning.advice()")
    @Note("Undetermined means start from fresh observations. No suggestion authorizes an action or proves a recipe.")
    public static TrialMemory.Advice advice(ServerCall call) {
        var context = open(call);
        return context == null ? new TrialMemory.Advice("unavailable", 0, 0, 0) : context.memory().advice();
    }

    @Fn("Discard this companion's pending comparison and all short-term evidence.")
    @Example("return workshop.learning.forget()")
    public static String forget(ServerCall call) {
        var body = call.her();
        SESSIONS.forget(body.serverLevel().getServer(), body.getUUID());
        return "cleared";
    }
}
