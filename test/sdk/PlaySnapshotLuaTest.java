package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.List;

public final class PlaySnapshotLuaTest {
    public static void main(String[] args) {
        new Observer();
        assert PlaySnapshotApi.row(2,new int[]{1,1,1},-1,0,List.of("minecraft:iron_ore~1~N~2"))
                .equals("2;1;1;1;-1;0;minecraft:iron_ore~1~N~2");
        assert PlaySnapshotApi.pedestalSetup(8,8,true) == 8;
        assert PlaySnapshotApi.pedestalSetup(7,8,true) == -1;
        assert PlaySnapshotApi.pedestalSetup(8,8,false) == -1;
        assert PlaySnapshotApi.pedestalSetup(9,8,true) == 9; // native counts only filled pedestals
        var run = ScriptEngine.IN_USE.start("play_no_body","return workshop.play.snapshot()",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), ignored -> {});
        try {
            var step = (ScriptRun.Call)run.start();
            assert "workshop.play.snapshot".equals(step.function()) && step.args().isEmpty();
            var call = Dispatcher.invocation(step);
            assert Dispatcher.runsOnServer(call);
            var frames = new ArrayList<String>();
            Dispatcher.serve(call.function(),call.args(),null,"play-no-body",frames::add);
            assert frames.size() == 1;
            var reply = ApiReply.parse(frames.getFirst());
            assert reply.ok();
            var done = run.resume(ScriptRun.Result.ok(reply.value()));
            assert done instanceof ScriptRun.Done d && d.ok() && "CWPLAY2|unavailable".equals(d.value());
        } finally { run.close(); }
        System.out.println("PASS P1 native snapshot transport and default deny in actual MineAI Lua; no game");
    }
}
