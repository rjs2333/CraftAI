package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Only packaged in a separately selected QA product overlay; exposes no approval entry. */
public final class OwnerApprovalInspection {
    private final LocatorOwnerInput host;
    public OwnerApprovalInspection() {
        if (!"enrichment_owner_physical".equals(System.getProperty("craftai.live.mode"))
                || !Boolean.getBoolean("craftai.live.owner_physical.explicit"))
            throw new IllegalStateException("owner_physical_disabled");
        host=Objects.requireNonNull(LocatorOwnerLocalInput.register(MekanismOwnerInputStation.exact()));
    }
    public boolean holdsBinding(){ return host.holdsBinding(); }
    public BooleanSupplier capture(){ return host.currentBindingProbe(); }
    public BlockPos exactStation(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        return host.exactStation(owner,body,level);
    }
}
