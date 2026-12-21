package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.List;

public final class DeliveryOrderLuaTest {
    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        for (String method : List.of("submit", "status", "advance", "feed", "take")) {
            String fn = "workshop.delivery." + method;
            String id = "a".repeat(64);
            String action = method.equals("advance") ? ",'" + "b".repeat(64) + "'" : "";
            String source = "local r=" + fn + "('" + id + "',5,64,2,'mekanism:dust_iron',8" + action + ")\n"
                    + ((method.equals("feed") || method.equals("take"))
                        ? "assert(r.status=='unavailable' and not r.issued and r.tick==-1 and r.quantity==0 and r.slot_before==-1)\nreturn r.status"
                        : "assert(r.id=='" + id + "' and r.state=='unavailable' and r.item_id=='')\n"
                          + "assert(r.quantity==-1 and r.remaining==-1 and r.companion_deposited==-1)\n"
                          + "assert(not r.unattributed_known and r.unattributed_delta==0)\nreturn r.state");
            var run = ScriptEngine.IN_USE.start("fixture_delivery_" + method, source,
                    ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
            try {
                var first = run.start();
                assert first instanceof ScriptRun.Call : first;
                var c = (ScriptRun.Call) first;
                var invocation = Dispatcher.invocation(c);
                assert fn.equals(c.function()) && Dispatcher.runsOnServer(invocation);
                var messages = new ArrayList<String>();
                Dispatcher.serve(invocation.function(), invocation.args(), null, "delivery-no-body", messages::add);
                assert messages.size() == 1;
                var frame = ApiReply.parse(messages.getFirst());
                assert frame.ok();
                var last = run.resume(ScriptRun.Result.ok(frame.value()));
                assert last instanceof ScriptRun.Done d && d.ok() && "unavailable".equals(d.value()) : last;
            } finally {
                run.close();
            }
        }
        System.out.println("PASS actual MineAI Lua submit/status/advance/feed/take default-deny without native owner binding");
    }
}
