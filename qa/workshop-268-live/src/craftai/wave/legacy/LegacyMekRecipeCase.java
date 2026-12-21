package craftai.wave.legacy;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import mekanism.api.recipes.basic.BasicChemicalCrystallizerRecipe;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.LevelResource;

/** One older API, genuine native RecipeManager and receipt, no new observation site or machine actions. */
public final class LegacyMekRecipeCase {
    public static final String ID="mek_stock_crystallizing";
    private static final String API="workshop.mekanism.crystallizing";
    private static final String STOCK="mekanism:processing/lategame/antimatter_pellet/from_gas";
    private static final String CHEMICAL="mekanism:antimatter", ITEM="mekanism:pellet_antimatter";
    private static final ResourceLocation RECIPE=ResourceLocation.parse(STOCK);
    private static final Pattern FRAME=Pattern.compile("MEKLEGACY[|]effective_exact[|]mekanism:processing/lategame/antimatter_pellet/from_gas"
              +"[|]mekanism:antimatter[|](1000)[|]mekanism:pellet_antimatter[|](1)[|]([0-9]{1,16})[|]END");
    private LegacyMekRecipeCase(){}
    private record Native(RecipeHolder<?> holder,long amount,int count) {}
    public record Result(String caseId,String status,int luaCalls,int amount,int resultCount,boolean nativeRecipeUnchanged) {}
    public static final class Ticket{
        private final ServerLevel level;
        private final NumenPlayer body;
        private final UUID owner;
        private final long armed;
        private final Object epoch;
        private final byte[] policy;
        private final Native nativeRecipe;
        private Ticket(ServerLevel level, NumenPlayer body,UUID owner,Native nativeRecipe){
            this.level=level;this.body=body;this.owner=owner;this.nativeRecipe=nativeRecipe;
            this.armed=level.getGameTime();this.epoch=level.getServer().getResourceManager();this.policy=policy(level);
        }
    }
    public static final class Receipt{
        private final Ticket ticket;
        private final long tick;private final int amount,count;
        private Receipt(Ticket ticket,long tick,int amount,int count){
            this.ticket=ticket;this.tick=tick;this.amount=amount;this.count=count;
        }
    }
    private static void need(boolean ok,String fixed){if(!ok)throw new IllegalStateException(fixed);}
    private static Native observe(ServerLevel level){
        var holder=level.getRecipeManager().byKey(RECIPE).orElseThrow(()->new IllegalStateException("legacy_native_missing"));
        need(holder.id().equals(RECIPE)&&holder.value() instanceof BasicChemicalCrystallizerRecipe,"legacy_native_type");
        var recipe=(BasicChemicalCrystallizerRecipe)holder.value();
        var inputs=recipe.getInput().getRepresentations();
        var outputs=recipe.getOutputDefinition();
        need(inputs.size()==1&&outputs.size()==1,"legacy_native_shape");
        var input=inputs.getFirst();var output=outputs.getFirst();
        need(!input.isEmpty()&&CHEMICAL.equals(input.getTypeRegistryName().toString())
             &&recipe.getInput().getNeededAmount(input)==input.getAmount()&&input.getAmount()==1000
             &&!output.isEmpty()&&ITEM.equals(BuiltInRegistries.ITEM.getKey(output.getItem()).toString())
             &&output.getCount()==1&&ItemStack.matches(recipe.getOutput(input),output),"legacy_native_recipe_stock");
        return new Native(holder,input.getAmount(),output.getCount());
    }
    private static byte[] policy(ServerLevel level){
        var file=level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            var data=in.readNBytes(8193);
            need(data.length>0 && data.length<8193,"legacy_policy_size");
            return data;
        }catch(IOException unavailable){throw new IllegalStateException("legacy_policy_unavailable");}
    }
    private static UUID owner(ServerLevel level,NumenPlayer body){
        var p=body.resolveOwnerPlayer();
        need(level.getServer() instanceof IntegratedServer s && s.isSameThread()&&!s.isPublished()
             &&!s.getWorldData().isAllowCommands()&&body.serverLevel()==level&&body.isAlive()
             &&p!=null&&p.serverLevel()==level&&!(p instanceof NumenPlayer),"legacy_wrong_world_or_actor");
        return p.getUUID();
    }
    public static Ticket prepare(ServerLevel level,NumenPlayer body){
        return new Ticket(level,body,owner(level,body),observe(level));
    }
    private static LlmToolCall envelope(){
        var code="""
            local r=workshop.mekanism.crystallizing('mekanism:processing/lategame/antimatter_pellet/from_gas')
            assert(r.status=='effective_exact' and r.id=='mekanism:processing/lategame/antimatter_pellet/from_gas'
                and r.chemical=='mekanism:antimatter' and r.amount==1000
                and r.item=='mekanism:pellet_antimatter' and r.count==1 and r.tick>=0)
            return 'MEKLEGACY|'..r.status..'|'..r.id..'|'..r.chemical..'|'..r.amount..'|'..r.item..'|'..r.count..'|'..r.tick..'|END'
            """;
        return new LlmToolCall(ID,new ScriptTool().name(),ScriptTool.args(code).toString());
    }
    public static LlmToolCall call(Ticket ticket){
        need(ClientNumenLookup.resolve(ticket.body.getUUID())!=null,"legacy_client_actor_missing");
        return envelope();
    }
    public static ToolPort.Sink sink(Ticket ticket,Consumer<Receipt> received){
        var command=envelope();
        return new ToolPort.Sink(){
            int start,calls,end,finish,settled;
            Receipt result;
            private void exact(LlmToolCall c){need(command.equals(c),"legacy_wrong_envelope");}
            @Override public void started(LlmToolCall c){exact(c);need(++start==1&&"lua".equals(c.name()),"legacy_start");}
            @Override public void called(LlmToolCall c,ScriptCall.Called f){
                exact(c);need(++calls==1&&API.equals(f.function()),"legacy_host_callback");
            }
            @Override public void ended(LlmToolCall c,ScriptCall.Ending status,List<ScriptCall.Called> trace){
                exact(c);need(++end==1&&status!=null&&status.status()==ScriptCall.Status.OK
                     &&trace.size()==1&&API.equals(trace.getFirst().function()),"legacy_trace");
            }
            @Override public void finished(LlmToolCall c,String reply){
                exact(c);need(++finish==1&&reply!=null&&reply.length()<2048,"legacy_wire_length");
                var m=FRAME.matcher(reply);need(m.find(),"legacy_wire");
                result=new Receipt(ticket,Long.parseLong(m.group(3)),Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)));
                need(!m.find(),"legacy_wire_duplicate");
            }
            @Override public void settled(){
                need(++settled==1&&start==1&&calls==1&&end==1&&finish==1&&result!=null,"legacy_settlement");
                received.accept(result);
            }
        };
    }
    public static Result verify(Ticket ticket,ServerLevel level,NumenPlayer body,Receipt evidence){
        need(level==ticket.level&&body==ticket.body&&ticket.owner.equals(owner(level,body))
             &&ticket.epoch==level.getServer().getResourceManager()&&Arrays.equals(ticket.policy,policy(level))
             &&evidence!=null&&evidence.ticket==ticket,"legacy_stale_principal_epoch");
        var now=level.getGameTime(); var observed=observe(level);
        need(now>ticket.armed&&now-ticket.armed<600&&evidence.tick>=ticket.armed&&evidence.tick<=now
             &&observed.holder==ticket.nativeRecipe.holder&&observed.amount==ticket.nativeRecipe.amount
             &&observed.count==ticket.nativeRecipe.count&&evidence.amount==observed.amount&&evidence.count==observed.count,"legacy_native_lua_mismatch");
        return new Result(ID,"effective_exact",1,evidence.amount,evidence.count,true);
    }
}
