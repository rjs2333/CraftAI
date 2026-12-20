package craftai.bagtest;

import com.dwinovo.numen.agent.http.CancelToken;
import com.dwinovo.numen.agent.llm.ConvoState;
import com.dwinovo.numen.agent.loop.ModelOutcome;
import com.dwinovo.numen.agent.loop.ModelPort;
import com.dwinovo.numen.agent.loop.ModelRequest;
import com.dwinovo.numen.agent.provider.AssistantTurn;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.provider.Usage;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.agent.tool.ToolRegistry;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Only model-side inputs: prompt, tool schema, and the run's transcript. No game reference. */
final class BlindModel implements ModelPort {
    static final int TARGET = 32;
    static final String CALL_ID = "bag-gap-tool-1";
    static final String PROMPT = "For your own current main inventory and hotbar, how many more iron ingots "
            + "are needed to reach 32? Use the fresh bag-gap tool. Do not move or collect anything.";
    private static final String LUA = """
            local r = workshop.bag.gap("minecraft:iron_ingot", 32)
            return "BAG_GAP_OBS|" .. r.status .. "|" .. r.quantity .. "|" .. r.target .. "|" .. r.shortfall ..
                    "|" .. (r.observed_tick or r.observedTick)
            """;
    private static final Pattern RECEIPT = Pattern.compile(
            "BAG_GAP_OBS\\|observed\\|(\\d+)\\|(\\d+)\\|(\\d+)\\|(\\d+)");
    record Observed(int quantity, int target, int shortfall, long tick) {}
    private final ConvoState transcript;
    private final String callId;
    private final boolean captureOnly;
    private int calls;
    private Observed result;

    BlindModel(ConvoState transcript) { this(transcript, CALL_ID, false); }
    BlindModel(ConvoState transcript, String callId, boolean captureOnly) {
        this.transcript = transcript;
        this.callId = callId;
        this.captureOnly = captureOnly;
    }
    int calls() { return calls; }
    Observed result() { return result; }

    @Override public String unavailable() {
        return ToolRegistry.resolve(new ScriptTool().name()) == null ? "real program tool is not registered" : null;
    }

    @Override public ModelRequest turnRequest() {
        var program = ToolRegistry.resolve(new ScriptTool().name());
        return new ModelRequest(transcript.snapshot(), List.of(program),
                "Offline blind fixture. A fresh actual tool result is the only inventory source.");
    }

    @Override public void call(ModelRequest request, CancelToken cancel, Consumer<Delta> delta,
                               Consumer<ModelOutcome> done) {
        if (request.tools().size() != 1 || !request.systemPrompt().startsWith("Offline blind fixture.")) {
            throw new IllegalStateException("test escaped configured tool scope");
        }
        int turn = ++calls;
        if (turn == 1) {
            if (request.messages().stream().anyMatch(m -> m instanceof ConvoState.Msg.Tool)
                    || request.messages().stream().noneMatch(m -> m instanceof ConvoState.Msg.User user
                        && user.content().contains(PROMPT))) {
                throw new IllegalStateException("first request already had stock evidence or lacked the task");
            }
            var invocation = new LlmToolCall(callId, new ScriptTool().name(), ScriptTool.args(LUA).toString());
            done.accept(new ModelOutcome.Answered(new AssistantTurn("", List.of(invocation), null), Usage.ZERO));
            return;
        }
        if (turn != 2) throw new IllegalStateException("more than two substitute-model requests");
        var answers = request.messages().stream().filter(m -> m instanceof ConvoState.Msg.Tool)
                .map(m -> (ConvoState.Msg.Tool) m).toList();
        if (answers.size() != 1 || !answers.getFirst().toolCallId().equals(callId)) {
            throw new IllegalStateException("next request did not carry exactly the original tool reply");
        }
        var match = RECEIPT.matcher(answers.getFirst().content());
        if (!match.find()) throw new IllegalStateException("next request lacked fresh bag-gap receipt");
        result = new Observed(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                Integer.parseInt(match.group(3)), Long.parseLong(match.group(4)));
        if (match.find() || result.target != TARGET || result.quantity < 0
                || result.shortfall != Math.max(0, result.target - result.quantity) || result.tick < 0) {
            throw new IllegalStateException("second turn received an ambiguous or impossible observation");
        }
        // Split mode is stopped by the fixture at this captured boundary. Never issue or fabricate
        // the second model response here; a third runner will consume the sealed receipt.
        if (captureOnly) return;
        done.accept(new ModelOutcome.Answered(
                new AssistantTurn("Need " + result.shortfall + " more iron ingots.", List.of(), null), Usage.ZERO));
    }
}
