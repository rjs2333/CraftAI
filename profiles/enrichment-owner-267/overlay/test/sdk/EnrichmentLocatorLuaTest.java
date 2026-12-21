package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.ServerCall;
import longlong.learning.EnrichmentLocator;
import static longlong.learning.EnrichmentLocator.*;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

public final class EnrichmentLocatorLuaTest {
    private static final String READ="workshop.enrichment_locator.read",RECALL="workshop.enrichment_locator.recall";
    private static final Point A=new Point(3,64,2), B=new Point(4,64,2);
    private static final Scope WORLD=new Scope(new UUID(0,1),"minecraft:overworld",new UUID(0,2),new UUID(0,3));
    private static final Placement MA=new Placement(A,new UUID(0,4),BLOCK), MB=new Placement(B,new UUID(0,5),BLOCK);
    private static final String RECIPE="mekanism:processing/iron/dust/from_ore";

    private static final class Fixture implements Bridge {
        long sequence,tick=10,reload;
        int locations,readCalls;
        boolean allow=true;
        @Override public Optional<Grant> authorize(Scope s) {
            return allow && WORLD.equals(s)?Optional.of(new Grant(s,1)):Optional.empty();
        }
        @Override public Optional<Site> approvedSite(Grant grant,Point at) {
            locations++;
            return Optional.ofNullable(A.equals(at)?MA:B.equals(at)?MB:null).map(p->new Site(p,tick,reload));
        }
        @Override public Optional<NativeRead> readOnce(Grant grant,Site site) {
            readCalls++;
            // B is intentionally unpowered; its explicit route must not be substituted with A.
            var recipe=new Route(RECIPE,reload==0?"minecraft:iron_ore":"minecraft:iron_nugget",1,TARGET,2);
            return Optional.of(new NativeRead(site,++sequence,recipe,site.placement().equals(MA),true,1));
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("craftai.learning.enrichment.lua","true"); // isolated SDK JVM
        new Observer();
        var read=ApiRegistry.function(READ);
        var recall=ApiRegistry.function(RECALL);
        assert read.positionals().size()==3 && recall.positionals().isEmpty() && ApiTester.lint().isEmpty();
        assert ApiRegistry.function("workshop.mekanism.crystallizing")!=null;

        // Real SDK ServerCall and API invocation at the production handler, with no live body.
        var ctor=ServerCall.class.getDeclaredConstructor(NumenPlayer.class,ApiFunction.class,Record.class,String.class);
        var invoke=ApiFunction.class.getDeclaredMethod("invoke",Object.class,Record.class);
        ctor.setAccessible(true);
        invoke.setAccessible(true);
        run(READ,"(3,64,2)","unavailable","",ctx->{
            try {
                var server=ctor.newInstance(null,ctx.fn,ctx.decoded,"local-qa");
                return (EnrichmentLocatorLua.EnrichmentLocatorReply)invoke.invoke(ctx.fn,server,ctx.decoded);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        var readArgs=new EnrichmentLocatorLua.EnrichmentLocatorPoint(3,64,2);
        assert EnrichmentLocatorLua.read(null,readArgs).status().equals("unavailable");

        // Real Lua catalog, parsing and codecs; positive route uses the same production selector
        // with a native-port substitute. Not an actual game entity or native sample.
        var bridge=new Fixture();
        var store=new Store();
        Function<Invocation,EnrichmentLocatorLua.EnrichmentLocatorReply> controller=ctx->{
            Point point=ctx.decoded instanceof EnrichmentLocatorLua.EnrichmentLocatorPoint p?EnrichmentLocatorLua.point(p):null;
            return EnrichmentLocatorLua.execute(store.automaticSession(WORLD,bridge),point);
        };
        run(READ,"(3,64,2)","current_recipe","minecraft:iron_ore",controller);
        assert bridge.locations==1 && bridge.readCalls==1;
        bridge.tick++;
        run(RECALL,"()","current_recipe","minecraft:iron_ore",controller);
        assert bridge.locations==2 && bridge.readCalls==2;
        run(READ,"(4,64,2)","no_current_route","",controller);
        assert bridge.locations==3 && bridge.readCalls==3;
        bridge.reload++;
        bridge.tick++;
        run(RECALL,"()","current_recipe","minecraft:iron_nugget",controller);
        assert bridge.locations==4 && bridge.readCalls==4;
        bridge.allow=false;
        run(RECALL,"()","unavailable","",controller);
        assert bridge.locations==4 && bridge.readCalls==4;
        bridge.allow=true;
        run(RECALL,"()","unavailable","",controller);
        assert bridge.locations==4 && bridge.readCalls==4 : "revoked locator reappeared";
        invalid(new EnrichmentLocatorLua.EnrichmentLocatorPoint(3.25,64,2));
        invalid(new EnrichmentLocatorLua.EnrichmentLocatorPoint(Double.NaN,64,2));
        invalid(new EnrichmentLocatorLua.EnrichmentLocatorPoint(30_000_001,64,2));

        fenceTests();
        System.out.println("PASS opt-in actual MineAI Lua VM, disabled live handler no-body, fresh route codecs and explicit target");
        System.out.println("PASS expiry/rollback, world/body replacement, scope change, epoch revoke and no old lease revival; no gameplay");
    }

    private record Invocation(ApiFunction fn,Record decoded) {}
    private static void run(String fnName,String args,String status,String input,Function<Invocation,EnrichmentLocatorLua.EnrichmentLocatorReply> real) {
        int n=input.isEmpty()?-1:1, produce=input.isEmpty()?-1:2;
        String recipe=input.isEmpty()?"":RECIPE;
        String output=input.isEmpty()?"":TARGET;
        String code=("local r = "+fnName+args+"\nassert(r.status=='"+status+"' and r.input=='"+input
                +"' and r.consume=="+n+" and r.recipe=='"+recipe+"' and r.output=='"+output+"' and r.yield=="+produce
                +" and r.observation==nil and r.x==nil) return r.status");
        var fn=ApiRegistry.function(fnName);
        ScriptRun script=ScriptEngine.IN_USE.start("locator-opt-in-local",code,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var started=script.start();
            if (!(started instanceof ScriptRun.Call call) || !fnName.equals(call.function())) throw new AssertionError(started);
            var decoded=fn.decode(fn.named(call.args(),call.options()));
            var result=real.apply(new Invocation(fn,decoded));
            var end=script.resume(ScriptRun.Result.ok(fn.returns().encode(result)));
            assert end instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()):end;
        } finally {
            script.close();
        }
    }

    private static void invalid(EnrichmentLocatorLua.EnrichmentLocatorPoint p) {
        try { EnrichmentLocatorLua.point(p); } catch (IllegalArgumentException refused) { return; }
        throw new AssertionError("non-exact position passed");
    }

    private static void fenceTests() {
        Object body=new Object(), level=new Object(), changedBody=new Object(), replacedLevel=new Object();
        String scope="known owner:body:one site";
        long started=10, deadline=started+1_000_000_000L;
        var time=Duration.ofSeconds(1);
        var calls=new AtomicInteger();
        var f=new EnrichmentLocatorLua.Fence(body,level,scope,started,20,time);
        assert EnrichmentLocatorLua.ready(f,body,level,scope,deadline-1,21,()->calls.incrementAndGet()==1);
        assert !EnrichmentLocatorLua.ready(f,body,level,scope,deadline,21,()->{calls.incrementAndGet();return true;});
        assert calls.get()==1;
        for (Object[] changes:new Object[][]{{changedBody,level,scope},{body,replacedLevel,scope},
                                             {body,level,scope+" and changed authorization"},{body,level,null}}) {
            var same=new EnrichmentLocatorLua.Fence(body,level,scope,started,20,time);
            assert !EnrichmentLocatorLua.ready(same,changes[0],changes[1],changes[2],started+1,21,
                    ()->{throw new AssertionError("stale lease asked native host");});
            assert !same.allows(body,level,scope,started+2,22);
        }
        var rolled=new EnrichmentLocatorLua.Fence(body,level,scope,started,20,time);
        assert rolled.allows(body,level,scope,started+1,25);
        assert !rolled.allows(body,level,scope,started+2,24);
        var changedEpoch=new EnrichmentLocatorLua.Fence(body,level,scope,started,20,time);
        assert !EnrichmentLocatorLua.ready(changedEpoch,body,level,scope,started+1,21,()->false);
        assert !EnrichmentLocatorLua.ready(changedEpoch,body,level,scope,started+2,22,()->true);
        assert new EnrichmentLocatorLua.Fence(body,level,scope,started,20,time).allows(body,level,scope,started+1,20);
    }
}
