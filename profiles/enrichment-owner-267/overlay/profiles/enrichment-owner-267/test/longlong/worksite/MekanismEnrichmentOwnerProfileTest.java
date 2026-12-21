package longlong.worksite;

import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.IModBusEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

final class MekanismEnrichmentOwnerProfileTest {
    private static void need(boolean yes) { if (!yes) throw new AssertionError("owner_profile"); }
    public static void main(String[] args) {
        System.clearProperty("craftai.learning.enrichment.lua");
        System.clearProperty("craftai.learning.enrichment.owner_input");
        var anno=MekanismEnrichmentOwnerProfile.class.getAnnotation(EventBusSubscriber.class);
        need(anno!=null && anno.value().length==1 && anno.value()[0]==Dist.CLIENT);
        var bus=BusBuilder.builder().markerType(IModBusEvent.class).build();
        bus.register(MekanismEnrichmentOwnerProfile.class);
        // A non-null deferred queue is deliberately absent; default must never schedule or register.
        bus.post(new FMLClientSetupEvent(null,null));
        var gate=new AtomicBoolean();
        var started=new AtomicInteger();
        var probed=new AtomicInteger();
        for(boolean feature:new boolean[]{false,true})
            for(boolean input:new boolean[]{false,true})
                if(!feature||!input)
                    need(!MekanismEnrichmentOwnerProfile.registerOnce(gate,feature,input,
                            ()->{throw new AssertionError("disabled_touched_mekanism");},started::incrementAndGet));
        need(!MekanismEnrichmentOwnerProfile.registerOnce(gate,true,true,
                ()->{probed.incrementAndGet();return false;},started::incrementAndGet));
        need(probed.get()==1 && started.get()==0 && !gate.get());
        need(MekanismEnrichmentOwnerProfile.registerOnce(gate,true,true,
                ()->{probed.incrementAndGet();return true;},started::incrementAndGet));
        need(!MekanismEnrichmentOwnerProfile.registerOnce(gate,true,true,
                ()->{throw new AssertionError("repeated_compatibility_read");},started::incrementAndGet));
        need(probed.get()==2 && started.get()==1 && gate.get());
        var a=new UUID(0,1); var b=new UUID(0,2); var acl=new AtomicInteger();
        need(!MekanismEnrichmentHostBridge.Gate.both(a,a,id->{throw new AssertionError("same_uuid_read");}));
        need(!MekanismEnrichmentHostBridge.Gate.both(a,b,id->{acl.incrementAndGet();return !a.equals(id);}) && acl.get()==1);
        need(MekanismEnrichmentHostBridge.Gate.both(a,b,id->{acl.incrementAndGet();return true;}) && acl.get()==3);
        for (var e:new OptionalLong[]{null,OptionalLong.empty(),OptionalLong.of(-1),OptionalLong.of(1)})
            need(MekanismEnrichmentHostBridge.Gate.afterEpoch(e,2,
                     ()->{throw new AssertionError("unapproved_recipe_ref");}).isEmpty());
        need(MekanismEnrichmentHostBridge.Gate.afterEpoch(OptionalLong.of(2),2,()->"current").isPresent());
        System.out.println("PASS production profile defaults off, installed once, dual UUID guard and unknown/stale epoch zero provider getters");
    }
}
