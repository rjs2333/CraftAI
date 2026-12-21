package longlong.worksite;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Only in the optional exact .267 client build; the base artifact has no bootstrap. */
@EventBusSubscriber(modid="longlong_worksite_observer",value=Dist.CLIENT)
public final class MekanismEnrichmentOwnerProfile {
    private static final AtomicBoolean STARTED=new AtomicBoolean();
    private MekanismEnrichmentOwnerProfile(){}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        if (!EnrichmentLocatorLua.enabled() || !Boolean.getBoolean("craftai.learning.enrichment.owner_input")) return;
        event.enqueueWork(()->registerOnce(STARTED,true,true,MekanismEnrichmentHostBridge::supported,()->
                Objects.requireNonNull(LocatorOwnerLocalInput.register(MekanismOwnerInputStation.exact(),
                         MekanismEnrichmentHostBridge::attachOwner))));
    }

    /** A feature opt-in installs input only; it is not an owner permit. */
    static boolean registerOnce(AtomicBoolean started,boolean feature,boolean input,BooleanSupplier compatible,Runnable registration) {
        if (!feature || !input || started.get() || !compatible.getAsBoolean() || !started.compareAndSet(false,true))
            return false;
        registration.run();
        return true;
    }
}
