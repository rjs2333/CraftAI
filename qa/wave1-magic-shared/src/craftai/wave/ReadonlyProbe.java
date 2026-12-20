package craftai.wave;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;

/** A true, isolated optional-mod/legacy-registry smoke; no action or persistent bag refresh. */
public final class ReadonlyProbe {
    private static final Pattern RECEIPT = Pattern.compile("WAVE_PROBE[|]([a-z_]+)[|](-?\\d+)[|](-?\\d+)[|]END");

    public enum Plan {
        IF_ABSENT("probe_if_absent","workshop.industrial.fluid_laser_recipe","allthemods:industrialforegoing/laser_drill_fluid/ether_gas",
                  "industrialforegoing","mod_unavailable","r.tick","r.amount_mb","r.id=='' and r.fluid=='' and #r.conditions==0"),
        BEES_ABSENT("probe_bees_absent","workshop.bees.hive_recipe","productivebees:withered",
                  "productivebees","mod_unavailable","r.tick","-1","r.recipe_id=='' and r.bee=='' and #r.declarations==0"),
        ARS_ABSENT("probe_ars_absent","workshop.ars.apparatus_recipe","ars_nouveau:ring_of_lesser_discount",
                  "ars_nouveau","mod_unavailable","r.tick","r.source_cost","r.id=='' and #r.pedestals==0"),
        OCCULTISM_ABSENT("probe_occultism_absent","workshop.occultism.ritual_recipe","occultism:ritual/craft_stable_wormhole",
                  "occultism","mod_unavailable","r.tick","-1","r.id=='' and #r.ingredients==0"),
        BAG_LOOKUP("probe_bag_lookup","workshop.bag.lookup","minecraft:iron_ingot",
                  "","unknown","r.observedTick or r.observed_tick","r.quantity","true");

        final String id,api,input,mod,status,primary,secondary,shape;
        Plan(String id,String api,String input,String mod,String status,String primary,String secondary,String shape) {
            this.id=id; this.api=api; this.input=input; this.mod=mod; this.status=status;
            this.primary=primary; this.secondary=secondary; this.shape=shape;
        }
        public String id() { return id; }
    }

    public record Result(String caseId,String status,int luaCalls,long primary,long secondary,boolean inventoryUnchanged) {}
    public record Receipt(Ticket ticket,String status,long primary,long secondary) {}
    public static final class Ticket {
        final Plan plan;
        final ServerLevel level;
        final NumenPlayer body;
        final long tick;
        final Path policy,bag;
        final String policyBytes;
        final AtomicBoolean issued=new AtomicBoolean(), attached=new AtomicBoolean(), verified=new AtomicBoolean();
        private Ticket(Plan plan,ServerLevel level,NumenPlayer body,long tick,Path policy,Path bag,String policyBytes) {
            this.plan=plan;this.level=level;this.body=body;this.tick=tick;
            this.policy=policy;this.bag=bag;this.policyBytes=policyBytes;
        }
    }
    private ReadonlyProbe() {}

    private static void need(boolean ok) {
        if (!ok) throw new IllegalStateException("wave_readonly_probe");
    }

    public static Ticket prepare(Plan plan,ServerLevel level,NumenPlayer body) {
        try {
            need(level.getServer().isSameThread() && body.serverLevel()==level && body.resolveOwnerPlayer()!=null);
            var root=level.getServer().getWorldPath(LevelResource.ROOT);
            var owner=body.resolveOwnerPlayer().getUUID().toString();
            var id=body.getUUID().toString();
            var policy=root.resolve("serverconfig/worksite-observer.json");
            String encoded=Files.readString(policy);
            var cfg=JsonParser.parseString(encoded).getAsJsonObject();
            need(cfg.get("enabled").getAsBoolean() && cfg.get("isolated_fixture").getAsBoolean()
                    && cfg.get("owner").getAsString().equals(owner)
                    && cfg.get("dimension").getAsString().equals(level.dimension().location().toString())
                    && cfg.getAsJsonArray("companions").size()==1
                    && cfg.getAsJsonArray("companions").get(0).getAsString().equals(id));
            var bag=root.resolve("craftai-bag-"+owner+"-"+id+".bin");
            if (plan.mod.isEmpty()) need(cfg.get("bag_ledger_enabled").getAsBoolean() && Files.notExists(bag));
            else need(!ModList.get().isLoaded(plan.mod));
            return new Ticket(plan,level,body,level.getGameTime(),policy,bag,encoded);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("wave_readonly_probe_inputs");
        }
    }

    private static LlmToolCall envelope(Ticket t) {
        var p=t.plan;
        String lua=("""
                local r = %s('%s')
                assert(%s)
                return "WAVE_PROBE|" .. r.status .. "|" .. (%s) .. "|" .. (%s) .. "|END"
                """).formatted(p.api,p.input,p.shape,p.primary,p.secondary);
        return new LlmToolCall(p.id,new ScriptTool().name(),ScriptTool.args(lua).toString());
    }

    public static LlmToolCall call(Ticket t) {
        need(t.issued.compareAndSet(false,true));
        return envelope(t);
    }

    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> receiver) {
        need(t.attached.compareAndSet(false,true));
        var expected=envelope(t);
        return new ToolPort.Sink() {
            int starts,calls,endings,finishes,settlements;
            Receipt result;
            void exact(LlmToolCall call) { need(expected.equals(call)); }
            @Override public void started(LlmToolCall actual) {
                exact(actual);need(t.issued.get() && ++starts==1 && "lua".equals(actual.name()));
            }
            @Override public void called(LlmToolCall actual,ScriptCall.Called detail) {
                exact(actual);need(++calls==1 && t.plan.api.equals(detail.function()));
            }
            @Override public void ended(LlmToolCall actual,ScriptCall.Ending end,List<ScriptCall.Called> trace) {
                exact(actual);need(++endings==1 && end!=null && trace.size()==1 && t.plan.api.equals(trace.getFirst().function()));
            }
            @Override public void finished(LlmToolCall actual,String output) {
                exact(actual); need(++finishes==1 && output!=null && output.length()<=4096);
                var m=RECEIPT.matcher(output);
                need(m.find());
                result=new Receipt(t,m.group(1),Long.parseLong(m.group(2)),Long.parseLong(m.group(3)));
                need(!m.find());
            }
            @Override public void settled() {
                need(++settlements==1 && starts==1 && calls==1 && endings==1 && finishes==1 && result!=null);
                receiver.accept(result);
            }
        };
    }

    public static Result verify(Ticket t,ServerLevel level,NumenPlayer body,Receipt got) {
        try {
            long tick=level.getGameTime();
            need(level.getServer().isSameThread() && t.level==level && t.body==body && got!=null && got.ticket==t
                    && tick>t.tick && tick-t.tick<600 && t.verified.compareAndSet(false,true)
                    && got.status.equals(t.plan.status) && got.primary==-1 && got.secondary==-1
                    && Files.readString(t.policy).equals(t.policyBytes));
            if (t.plan.mod.isEmpty()) need(Files.notExists(t.bag));
            else need(!ModList.get().isLoaded(t.plan.mod));
            // Full unchanged inventory is verified by the outer shared coordinator.
            return new Result(t.plan.id,got.status,1,got.primary,got.secondary,true);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("wave_readonly_probe_changed");
        }
    }
}
