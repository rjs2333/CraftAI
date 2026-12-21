package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import longlong.worksite.ArsSourceApi.*;

public final class ArsSourceLuaTest {
    private static final String API="workshop.ars.source_storage", JAR="ars_nouveau:source_jar";
    private static final Policy.Cell ORIGIN=new Policy.Cell(10,65,-9), AT=new Policy.Cell(12,65,-8);
    private static final Policy.Site SITE=site(AT,JAR,Policy.Kind.STATION);
    static Policy.Site site(Policy.Cell at,String block,Policy.Kind kind){return new Policy.Site(at,kind,block);}
    static Policy.Scope scope(Policy.Site... approved){return new Policy.Scope(6,List.of(approved));}

    static final class Fixture implements View {
        final List<String> reads=new ArrayList<>();
        Access state=Access.SEEN;
        boolean clear=true;
        String identity=JAR;
        Sample sample=stock(0,10000,true,true);
        public Access access(Policy.Cell c){check(c,"access");return state;}
        public boolean clearToCenter(Policy.Cell c){check(c,"sight");return clear;}
        public String block(Policy.Cell c){check(c,"block");return identity;}
        public Sample storage(Policy.Cell c){check(c,"store");return sample;}
        private void check(Policy.Cell c,String phase){assert AT.equals(c);reads.add(phase);}
        ArsSourceReading run(Policy.Site approved) throws Exception {
            reads.clear();
            return ArsSourceApi.inspect(approved,this,87);
        }
    }

    static Sample stock(int amount,int capacity,boolean accepts,boolean supplies) {
        return new Sample(new NativeStock(amount,capacity,accepts,supplies),"");
    }
    static void hidden(ArsSourceReading r,String state,String reason,String block) {
        assert r.status().equals(state)&&r.reason().equals(reason)&&r.block().equals(block):r;
        assert r.stored_source()==-1&&r.capacity_source()==-1&&r.tick()==-1:r;
        assert r.receive().equals("unknown")&&r.provide().equals("unknown")&&r.connection().equals("unknown")&&r.port_model().equals("unknown"):r;
    }

    public interface Contract {
        int getSource(); int getSourceCapacity(); boolean canReceive(); boolean canExtract();
    }
    public static class NativeFns implements Contract {
        final List<String> called=new ArrayList<>();
        public int getSource(){called.add("stored");return 3000;}
        public int getSourceCapacity(){called.add("capacity");return 10000;}
        public boolean canReceive(){called.add("receive");return true;}
        public boolean canExtract(){called.add("extract");return false;}
        public int receiveSource(int amount,boolean simulate){throw new AssertionError("tried to write");}
        public int extractSource(int amount,boolean simulate){throw new AssertionError("tried to drain");}
    }
    public static final class Unverified extends NativeFns {
        @Override public int getSource(){throw new AssertionError("unsafe override called");}
    }

    public static void main(String[] args) throws Exception {
        new Observer();
        var fn=ApiRegistry.function(API);
        assert fn!=null&&fn.positionals().size()==3&&ApiRegistry.function("workshop.ars.apparatus_recipe")!=null;
        assert ApiTester.lint().isEmpty():ApiTester.lint();
        try{Class.forName("com.hollingsworth.arsnouveau.common.block.tile.SourceJarTile",false,Observer.class.getClassLoader());
            throw new AssertionError("default regression must not load any Ars JAR");}
        catch(ClassNotFoundException expected){}
        assert ArsSourceApi.target(new ArsSourceTarget(12,65,-8)).equals(AT);
        assert ArsSourceApi.target(new ArsSourceTarget(30_000_000,65,-8))==null&&ArsSourceApi.target(null)==null;
        assert fn.decode(fn.named(List.of(12,65,-8),Map.of())).equals(new ArsSourceTarget(12,65,-8));
        for(var bad:List.<List<?>>of(List.of(12,65),List.of("x",65,-8),List.of(12.25,65,-8),List.of(12,65,-8,"east"))){
            boolean rejected=false;
            try{fn.decode(fn.named(new ArrayList<Object>(bad),Map.of()));}catch(ApiFunction.BadArgument expected){rejected=true;}
            assert rejected:bad;
        }

        fullGate();
        var f=new Fixture();
        assert ArsSourceApi.approval(scope(SITE),ORIGIN,AT).equals(SITE);
        hidden(f.run(ArsSourceApi.approval(scope(),ORIGIN,AT)),"unavailable","scope_unavailable","");
        assert f.reads.isEmpty(); // revoked exact station: no access or model/environment metadata
        assert ArsSourceApi.approval(scope(SITE),new Policy.Cell(25,65,-8),AT)==null;
        assert ArsSourceApi.approval(scope(site(AT,JAR,Policy.Kind.STOCK)),ORIGIN,AT)==null;
        assert ArsSourceApi.approval(scope(site(AT,"minecraft:chest",Policy.Kind.STATION)),ORIGIN,AT)==null;
        hidden(f.run(site(AT,JAR,Policy.Kind.STOCK)),"unavailable","scope_unavailable","");
        assert f.reads.isEmpty();
        hidden(ArsSourceApi.classify(ArsSourceApi.snapshot(null),87),"unknown","tile_unobserved",JAR);

        var zero=f.run(SITE);
        assert zero.status().equals("observed")&&zero.stored_source()==0&&zero.capacity_source()==10000
                &&zero.role().equals("finite_source_jar")&&zero.port_model().equals("shared_native_source_storage")
                &&zero.receive().equals("supported")&&zero.provide().equals("supported")&&zero.connection().equals("unknown");
        assert f.reads.equals(List.of("access","sight","block","store"));
        lua(zero,"assert(r.status=='observed' and r.stored_source==0 and r.capacity_source==10000 and r.tick==87)");

        f.sample=stock(3000,10000,true,true);
        var nonzero=f.run(SITE);
        lua(nonzero,"assert(r.status=='observed' and r.stored_source==3000 and r.provide=='supported')");
        assert nonzero.stored_source()==3000; // current observation; no cached zero
        f.sample=Sample.absent("storage_not_initialized");
        var notInitialized=f.run(SITE);
        hidden(notInitialized,"unknown","storage_not_initialized",JAR);
        lua(notInitialized,"assert(r.status=='unknown' and r.stored_source==-1 and r.capacity_source==-1 and r.receive=='unknown')");
        f.sample=stock(10001,10000,true,true);
        hidden(f.run(SITE),"unknown","inconsistent_storage",JAR);
        hidden(ArsSourceApi.classify(stock(-1,10000,true,true),87),"unknown","inconsistent_storage",JAR);
        hidden(ArsSourceApi.classify(stock(1,Integer.MAX_VALUE,true,true),87),"unknown","inconsistent_storage",JAR);

        f.state=Access.UNLOADED;
        hidden(f.run(SITE),"unknown","station_unloaded",""); assert f.reads.equals(List.of("access"));
        f.state=Access.DENIED;
        hidden(f.run(SITE),"unavailable","station_unavailable",""); assert f.reads.equals(List.of("access"));
        f.state=Access.SEEN;f.clear=false;
        hidden(f.run(SITE),"unknown","station_sight_unverified","");assert f.reads.equals(List.of("access","sight"));
        f.clear=true;f.identity="ars_nouveau:creative_source_jar";
        hidden(f.run(SITE),"unavailable","station_unavailable","");assert f.reads.equals(List.of("access","sight","block"));
        var unsupported=f.run(site(AT,f.identity,Policy.Kind.STATION));
        hidden(unsupported,"unsupported_container","native_shape_not_supported",f.identity);
        assert f.reads.equals(List.of("access","sight","block"));
        lua(unsupported,"assert(r.status=='unsupported_container' and r.role=='unknown' and r.stored_source==-1)");

        var original=new NativeFns();
        var sample=ArsSourceApi.fromCapability(original,Contract.class,NativeFns.class);
        assert original.called.equals(List.of("stored","capacity","receive","extract")):original.called;
        var observed=ArsSourceApi.classify(sample,87);
        assert observed.stored_source()==3000&&observed.receive().equals("supported")&&observed.provide().equals("unsupported");
        var unverified=new Unverified();
        var skipped=ArsSourceApi.fromCapability(unverified,Contract.class,NativeFns.class);
        assert skipped.stock()==null&&skipped.reason().equals("unverified_storage")&&unverified.called.isEmpty();

        var airChecks=new ArrayList<BlockPos>();
        var eye=new Vec3(10.5,65.5,-7.5);
        var destination=new BlockPos(12,65,-8);
        var protectedIntermediate=new BlockPos(11,65,-8);
        assert ArsSourceApi.clearAirRay(eye,destination,6,p->{airChecks.add(p.immutable());return true;});
        assert airChecks.equals(List.of(new BlockPos(10,65,-8),protectedIntermediate));
        airChecks.clear();
        assert !ArsSourceApi.clearAirRay(eye,destination,6,p->{
            if(p.equals(protectedIntermediate))return false;
            airChecks.add(p.immutable());return true;
        });
        assert airChecks.equals(List.of(new BlockPos(10,65,-8))); // no shape, target, or beyond-denial read
        airChecks.clear();
        assert !ArsSourceApi.clearAirRay(eye,new BlockPos(100,65,-8),6,p->{airChecks.add(p.immutable());return true;});
        assert airChecks.isEmpty();
        lua(null,"assert(r.status=='unavailable' and r.block=='' and r.stored_source==-1 and r.tick==-1)");
        System.out.println("PASS Ars Source Lua VM: typed current positive and zero, unknown without reads, unsupported, revoke/no body; original capability only, no writes");
    }

    static void fullGate(){
        class NeverWait extends CompletableFuture<ChunkResult<String>> {
            int polls;
            @Override public ChunkResult<String> getNow(ChunkResult<String> fallback){polls++;return super.getNow(fallback);}
            @Override public ChunkResult<String> join(){throw new AssertionError("wait/join on chunk");}
            @Override public ChunkResult<String> get(){throw new AssertionError("wait/get on chunk");}
            @Override public ChunkResult<String> get(long duration,java.util.concurrent.TimeUnit unit) {
                throw new AssertionError("timed wait on chunk");
            }
        }
        var loading=new NeverWait();
        assert ArsSourceApi.completedFull(true,loading)==null&&loading.polls==1;
        assert !loading.isDone()&&!loading.isCancelled(); // no attempt to complete a currently-loading holder
        assert loading.complete(ChunkResult.of("already-full"));
        assert ArsSourceApi.completedFull(false,loading)==null&&loading.polls==1; // demoted visible holder
        assert "already-full".equals(ArsSourceApi.completedFull(true,loading))&&loading.polls==2;
        var unloaded=CompletableFuture.completedFuture(ChunkResult.<String>error("unloaded"));
        assert ArsSourceApi.completedFull(true,unloaded)==null;
        var failed=CompletableFuture.<ChunkResult<String>>failedFuture(new IllegalStateException("fixture"));
        assert ArsSourceApi.completedFull(true,failed)==null;
        var cancelled=new NeverWait();assert cancelled.cancel(false);
        assert ArsSourceApi.completedFull(true,cancelled)==null;
        assert ArsSourceApi.completedFull(true,null)==null;
    }

    static void lua(ArsSourceReading reply,String check) {
        var nativeFunction=ApiRegistry.function(API);
        var program="local r="+API+"(12,65,-8)\n"+check+"""
            assert(r.connection=='unknown' and r.action==nil and r.rate==nil and r.neighbors==nil)
            return r.status
            """;
        var vm=ScriptEngine.IN_USE.start("ars-source-test",program,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try{
            var began=vm.start(); assert began instanceof ScriptRun.Call:began;
            var actual=(ScriptRun.Call)began; assert actual.function().equals(API)&&actual.args().size()==3;
            var invoke=Dispatcher.invocation(actual);assert Dispatcher.runsOnServer(invoke);
            Object original;
            if(reply!=null)original=nativeFunction.returns().encode(reply);
            else{
                var messages=new ArrayList<String>();
                Dispatcher.serve(invoke.function(),invoke.args(),null,"ars-source-no-body",messages::add);
                assert messages.size()==1;
                var response=ApiReply.parse(messages.getFirst());assert response.ok();
                original=response.value();
            }
            var result=vm.resume(ScriptRun.Result.ok(original));
            assert result instanceof ScriptRun.Done done && done.ok()&&(reply==null?"unavailable":reply.status()).equals(done.value()):result;
        }finally{vm.close();}
    }
}
