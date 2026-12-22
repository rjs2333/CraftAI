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
import net.minecraft.core.BlockPos;

public final class OrdinaryDeliveryAtLuaTest {
    public static void main(String[] args) {
        String world = "00000000-0000-0000-0000-000000000001", owner = "00000000-0000-0000-0000-000000000002";
        String id = "a".repeat(64), dimension = "minecraft:overworld", block = "minecraft:chest";
        var query = new OrdinaryDeliveryApi.DesktopDeliveryAt(world, owner, dimension, id, 1, "minecraft:iron_ingot",
                "additional", 8, 3, 64, -2, block);
        var pos = new BlockPos(3, 64, -2);
        assert OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, pos, block);
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, "minecraft:the_nether", pos, block);
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, new BlockPos(4,64,-2), block);
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, new BlockPos(3,65,-2), block);
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, new BlockPos(3,64,-1), block);
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, pos, "minecraft:barrel");
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, null, block);
        assert !OrdinaryDeliveryApi.capturedTargetMatches(query, dimension, pos, null);

        new Observer();
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        for (String method : List.of("submit", "submit_at")) {
            String function = "workshop.desktop_delivery." + method;
            String actualArgs = "'" + world + "','" + owner + "','" + dimension + "','" + id + "',1,'minecraft:iron_ingot','additional',8"
                    + (method.equals("submit_at") ? ",3,64,-2,'" + block + "'" : "");
            var run = ScriptEngine.IN_USE.start("fixture_" + method,
                    "local r=" + function + "(" + actualArgs + ")\nassert(r.state=='not_allowed' or r.state=='unavailable')\nreturn r.state",
                    ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
            try {
                var first = run.start();
                assert first instanceof ScriptRun.Call : first;
                var call = (ScriptRun.Call) first;
                var invocation = Dispatcher.invocation(call);
                assert function.equals(call.function()) && Dispatcher.runsOnServer(invocation);
                var messages = new ArrayList<String>();
                Dispatcher.serve(invocation.function(), invocation.args(), null, "no-player-body", messages::add);
                assert messages.size() == 1;
                var response = ApiReply.parse(messages.getFirst());
                assert response.ok();
                var last = run.resume(ScriptRun.Result.ok(response.value()));
                assert last instanceof ScriptRun.Done done && done.ok() : last;
            } finally { run.close(); }
        }
        System.out.println("PASS legacy submit and captured submit_at SDK registration, real server-call lane without player, exact dimension/coordinates/block match");
    }
}
