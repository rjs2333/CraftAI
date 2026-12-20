package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import static longlong.learning.EnrichmentLocator.*;
import java.util.OptionalLong;
import net.minecraft.core.BlockPos;

/** Scripted approved-directory query for the QA world only. It performs no recipe lookup. */
public final class LocatorFixtureDirectory {
    private LocatorFixtureDirectory() {}
    public static BlockPos findOne(NumenPlayer body) {
        var level=body.serverLevel();
        if (!level.getServer().isSameThread()) throw new IllegalStateException("locator_directory_thread");
        var settings=Observer.authorized(body);
        if (settings==null || !settings.bag()) throw new IllegalStateException("locator_directory_withheld");
        var bridge=new MekanismEnrichmentHostBridge(body,new MekanismEnrichmentHostBridge.Epochs() {
            @Override public OptionalLong authorization(){return OptionalLong.of(0);}
            @Override public OptionalLong reload(){return OptionalLong.of(0);}
        });
        var grant=bridge.authorize(bridge.scope()).orElseThrow();
        BlockPos found=null;
        for (var approved:settings.scope().approved()) {
            if (approved.kind()!=Policy.Kind.STATION || !BLOCK.equals(approved.expectedBlock())) continue;
            var c=approved.at();
            if (bridge.approvedSite(grant,new Point(c.x(),c.y(),c.z())).isEmpty()) continue;
            if (found!=null) throw new IllegalStateException("locator_directory_ambiguous");
            found=new BlockPos(c.x(),c.y(),c.z());
        }
        if (found==null || bridge.samples()!=0) throw new IllegalStateException("locator_directory_missing");
        return found;
    }
}
