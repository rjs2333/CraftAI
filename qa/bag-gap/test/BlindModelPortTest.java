package craftai.bagtest;

import com.dwinovo.numen.agent.inbox.EventQueue;
import com.dwinovo.numen.agent.llm.ConvoState;
import com.dwinovo.numen.agent.loop.AgentLoop;
import com.dwinovo.numen.agent.loop.HostPort;
import com.dwinovo.numen.agent.loop.LoopEvent;
import com.dwinovo.numen.agent.loop.MemoryPort;
import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.agent.tool.ToolRegistry;
import java.util.ArrayList;
import java.util.List;

public final class BlindModelPortTest {
    public static void main(String[] argv) {
        ToolRegistry.register(new ScriptTool());
        for (int qty : new int[]{7, 13, 24}) {
            exercise(qty, false);
            exercise(qty, true);
        }
    }

    private static void exercise(int qty, boolean capture) {
        var transcript = new ConvoState();
        String id = capture ? "mockcall_" + "e".repeat(24) : BlindModel.CALL_ID;
        var model = new BlindModel(transcript, id, capture);
        var events = new ArrayList<LoopEvent>();
        var tools = new ToolPort() {
            @Override public void run(List<LlmToolCall> calls, Sink sink) {
                if (calls.size() != 1 || !calls.getFirst().id().equals(id)
                        || !calls.getFirst().arguments().contains("workshop.bag.gap")) {
                    throw new AssertionError("unexpected script request");
                }
                var call = calls.getFirst();
                sink.started(call);
                sink.finished(call, "BAG_GAP_OBS|observed|" + qty + "|32|" + (32 - qty) + "|100");
                sink.called(call, new ScriptCall.Called("workshop.bag.gap", "same", "", "ok"));
                sink.settled();
            }
            @Override public void arrived(EventQueue.Entry entry, boolean retry) {}
            @Override public List<String> cancel(boolean force) { return List.of(); }
        };
        var loop = new AgentLoop("offline-control", model, tools, transcript,
                new EventQueue(EventQueue.Journal.NONE), new MemoryPort() {
            @Override public boolean compactionDue() { return false; }
            @Override public Compaction compaction(boolean b) { return null; }
            @Override public void clear() {}
        }, new HostPort() {
            @Override public long now() { return 5000L; }
            @Override public int initiativeLevel() { return EventQueue.DEFAULT_LEVEL; }
            @Override public boolean externallyDriven() { return false; }
            @Override public String injectionPreamble() { return ""; }
            @Override public boolean bodyTaskRunning() { return false; }
            @Override public String activity() { return ""; }
        });
        loop.subscribe(events::add);
        loop.push(List.of(new EventQueue.Entry("query", BlindModel.PROMPT, 5000L, true)));
        for (int i = 0; i < 6; i++) loop.tick();
        int finishEvent = -1, apiEvent = -1, finalEvent = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof LoopEvent.ToolFinished) finishEvent = i;
            if (events.get(i) instanceof LoopEvent.ApiCalled) apiEvent = i;
            if (events.get(i) instanceof LoopEvent.AssistantMessage answer && !answer.turn().hasToolCalls()) finalEvent = i;
        }
        boolean order = 0 <= finishEvent && finishEvent < apiEvent
                && (capture ? finalEvent < 0 : apiEvent < finalEvent);
        if (!order || model.calls() != 2 || model.result() == null || model.result().quantity() != qty
                || model.result().shortfall() != 32 - qty
                || events.stream().filter(e -> e instanceof LoopEvent.ToolFinished).count() != 1
                || events.stream().filter(e -> e instanceof LoopEvent.ApiCalled).count() != 1
                || events.stream().filter(e -> e instanceof LoopEvent.RunEnded) .count() != (capture ? 0 : 1)) {
            throw new AssertionError("offline substituted tools were not consumed by the real AgentLoop: " + events);
        }
        System.out.println("PASS offline AgentLoop control: " + (capture ? "capture without local answer" : "local control answer")
                + ", quantity " + qty + " only in simulated tool response, shortfall " + model.result().shortfall());
    }
}
