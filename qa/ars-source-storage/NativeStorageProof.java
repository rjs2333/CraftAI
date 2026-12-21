package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.Dispatcher;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Exercises scalar methods on actual upstream storage objects only: no tile constructor, world or mod boot. */
public final class NativeStorageProof {
    static void expect(boolean condition){if(!condition)throw new AssertionError("ars_storage_native_scalar");}
    public static void main(String[] args)throws Exception{
        var chunkLookup=net.minecraft.server.level.ChunkMap.class.getMethod("getVisibleChunkIfPresent",long.class);
        expect(chunkLookup.getReturnType()==net.minecraft.server.level.ChunkHolder.class&&Modifier.isPublic(chunkLookup.getModifiers()));
        System.out.println("PASS exact patched NeoForge .268 public visible holder method");
        String root="com.hollingsworth.arsnouveau.";
        var storage=Class.forName(root+"common.capability.SourceStorage");
        var cap=Class.forName(root+"api.source.ISourceCap",false,storage.getClassLoader());
        var jar=Class.forName(root+"common.block.tile.SourceJarTile",false,storage.getClassLoader());
        var machine=Class.forName(root+"api.source.AbstractSourceMachine",false,storage.getClassLoader());
        var field=machine.getField("sourceStorage");
        expect(Modifier.isPublic(field.getModifiers()) && field.getType()==storage && machine.isAssignableFrom(jar));

        var anonymous=Class.forName(jar.getName()+"$1",false,storage.getClassLoader());
        var construct=anonymous.getDeclaredConstructor(jar,int.class,int.class);
        expect(construct.trySetAccessible());
        // Only instantiate the native storage itself, never the tile. A write callback here would hit its null owner.
        var empty=construct.newInstance(null,10000,10000);
        var partial=storage.getConstructor(int.class,int.class,int.class,int.class).newInstance(10000,10000,10000,3000);
        for(var receiver : new Object[]{empty,partial}){
            int amount=receiver==empty?0:3000;
            var a=ArsSourceApi.fromCapability(receiver,cap,storage);
            var b=ArsSourceApi.fromCapability(receiver,cap,storage);
            expect(a.equals(b)&&a.stock().stored()==amount&&a.stock().capacity()==10000
                    &&a.stock().receive()&&a.stock().provide());
        }
        System.out.println("PASS official Ars 5.14.0 native Source Storage getters: exact jar-zero and 3000/10000 in-memory control; no tile or world");
        expect(args.length==1);
        var template=Files.readString(Path.of(args[0]));
        new Observer();
        var zero=ArsSourceApi.classify(ArsSourceApi.fromCapability(empty,cap,storage),87);
        var positive=ArsSourceApi.classify(ArsSourceApi.fromCapability(partial,cap,storage),87);
        for(var name:List.of("empty","partial","obscured","unsupported","revoked")){
            var reading=switch(name){
                case "empty"->zero;
                case "partial"->positive;
                case "obscured"->localRejection("ars_nouveau:source_jar",false);
                case "unsupported"->localRejection("ars_nouveau:creative_source_jar",true);
                default->null;
            };
            expect(template.contains("local case, x, y, z = \"empty\", 12, 65, -8"));
            var script=template.replace("local case, x, y, z = \"empty\", 12, 65, -8",
                    "local case, x, y, z = \""+name+"\", 12, 65, -8");
            verifyLua(name,script,reading);
        }
        System.out.println("PASS exact one-world witness Lua text: 5 typed MineAI VM receipts; setup is still offline, no world");
    }
    static ArsSourceApi.ArsSourceReading localRejection(String block,boolean clear)throws Exception{
        var at=new Policy.Cell(12,65,-8);
        return ArsSourceApi.inspect(new Policy.Site(at,Policy.Kind.STATION,block),new ArsSourceApi.View(){
            public ArsSourceApi.Access access(Policy.Cell c){return ArsSourceApi.Access.SEEN;}
            public boolean clearToCenter(Policy.Cell c){return clear;}
            public String block(Policy.Cell c){return block;}
            public ArsSourceApi.Sample storage(Policy.Cell c){throw new AssertionError("non-eligible tank read");}
        },87);
    }
    static void verifyLua(String kind,String script,ArsSourceApi.ArsSourceReading exact){
        var api=ApiRegistry.function("workshop.ars.source_storage");
        expect(api!=null);
        var vm=ScriptEngine.IN_USE.start("ars-source-replay",script,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try{
            var start=vm.start();
            expect(start instanceof ScriptRun.Call);
            var run=(ScriptRun.Call)start;
            expect(run.function().equals("workshop.ars.source_storage"));
            expect(api.decode(api.named(run.args(),run.options())).equals(new ArsSourceApi.ArsSourceTarget(12,65,-8)));
            var call=Dispatcher.invocation(run);
            expect(Dispatcher.runsOnServer(call));
            Object result;
            if(exact==null){
                var replies=new ArrayList<String>();
                Dispatcher.serve(call.function(),call.args(),null,"ars-source-no-body",replies::add);
                expect(replies.size()==1);
                var nativeReply=ApiReply.parse(replies.getFirst());
                expect(nativeReply.ok());
                result=nativeReply.value();
            }else result=api.returns().encode(exact);
            var end=vm.resume(ScriptRun.Result.ok(result));
            String tail=exact==null?"unavailable|-1|-1|-1":exact.status()+"|"+exact.stored_source()+"|"+exact.capacity_source()+"|"+exact.tick();
            expect(end instanceof ScriptRun.Done done && done.ok()&&("ARS_SOURCE_QA|"+kind+"|"+tail+"|END").equals(done.value()));
        }finally{vm.close();}
    }
}
