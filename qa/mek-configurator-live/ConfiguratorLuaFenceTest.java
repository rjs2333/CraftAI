package craftai.wave.mekconfig;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import java.util.Map;
import longlong.worksite.Observer;

public final class ConfiguratorLuaFenceTest {
    public static void main(String[] argv) {
        new Observer();
        var fn="workshop.mekanism_machine.sides";
        var code="""
            local ok, err=pcall(function()
              return workshop.mekanism_machine.sides(1,64,2)
            end)
            assert(not ok)
            local after=workshop.mekanism_machine.sides(1,64,2)
            assert(after.status=='unavailable')
            return 'negative_continue'
            """;
        var run=ScriptEngine.IN_USE.start("cfg_pcall_canary",code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var first=run.start();
            if (!(first instanceof ScriptRun.Call c)||!fn.equals(c.function())) throw new AssertionError(first);
            var resume=run.resume(ScriptRun.Result.failed(Map.of("kind","withheld","message","test refusal")));
            if (!(resume instanceof ScriptRun.Call readAfter)||!fn.equals(readAfter.function())) throw new AssertionError(resume);
            var done=run.resume(ScriptRun.Result.ok(Map.of("status","unavailable")));
            if (!(done instanceof ScriptRun.Done good)||!good.ok()||!"negative_continue".equals(good.value()))
                throw new AssertionError(done);
        } finally {run.close();}
        System.out.println("PASS genuine MineAI Lua VM: pcall handles failed host call and resumes independent follow-up read");
    }
}
