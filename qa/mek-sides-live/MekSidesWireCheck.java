package craftai.wave.meksides;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import java.util.ArrayList;
import java.util.List;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSideChannel;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSideSnapshot;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSidesObservation;

public final class MekSidesWireCheck {
    public static void main(String[] args) {
        new longlong.worksite.Observer();
        var rows=new ArrayList<MekanismMachineSideSnapshot>();
        var sides=List.of("front","back","left","right","top","bottom");
        var faces=List.of("east","west","south","north","up","down");
        for(int n=0;n<6;n++) {
            var channels=new ArrayList<MekanismMachineSideChannel>();
            channels.add(new MekanismMachineSideChannel("item",n==2?"input":"none","enabled",
                    n==2?"allowed":"blocked","blocked",List.of("input","none","output")));
            for(var resource:List.of("energy","fluid","chemical","heat")) {
                channels.add(new MekanismMachineSideChannel(resource,"","not_configurable","unknown","unknown",List.of()));
            }
            rows.add(new MekanismMachineSideSnapshot(sides.get(n),faces.get(n),List.copyOf(channels)));
        }
        String live=roundTrip(new MekanismMachineSidesObservation("observed","mekanism:enrichment_chamber",
                "east",rows,"read_only",36));
        String hidden=roundTrip(new MekanismMachineSidesObservation("unavailable","","",List.of(),"read_only",-1));
        if (!live.startsWith("MEKSIDES|observed|mekanism:enrichment_chamber|east|36|")
                || !live.contains("left=south=item,input,enabled,allowed,blocked,input~none~output")
                || live.chars().filter(c->c==';').count()!=5
                || !hidden.equals("MEKSIDES|unavailable|||-1||END")) throw new AssertionError("bad witness wire");
        System.out.println("PASS actual registered MineAI Lua witness script encodes six-face and unavailable wires; replies are offline fixtures");
    }

    private static String roundTrip(MekanismMachineSidesObservation reply) {
        var prog=ScriptEngine.IN_USE.start("mek-thin-wire",MekSidesCases.luaSource(1,64,2),
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),ignored->{});
        try {
            var started=prog.start();
            if (!(started instanceof ScriptRun.Call call)||!call.function().equals("workshop.mekanism_machine.sides")
                    ||call.args().size()!=3) throw new AssertionError("not exactly real API call");
            var function=ApiRegistry.function(call.function());
            var ended=prog.resume(ScriptRun.Result.ok(function.returns().encode(reply)));
            if (!(ended instanceof ScriptRun.Done d)||!d.ok()||!(d.value() instanceof String text))
                throw new AssertionError("Lua did not finish");
            return text;
        } finally {prog.close();}
    }
}
