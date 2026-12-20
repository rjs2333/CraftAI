package longlong.worksite;

import java.time.Duration;
import java.util.Objects;

/** Isolation-only, read-only audit surface. This does not provide an approval operation. */
public final class OwnerLuaInspection {
    private final LocatorOwnerInput host;
    private MekanismEnrichmentHostBridge bridge;

    public OwnerLuaInspection() {
        if (!"enrichment_owner_lua_seam".equals(System.getProperty("craftai.live.mode"))
                || !Boolean.getBoolean("craftai.live.owner_lua_seam.explicit"))
            throw new IllegalStateException("owner_lua_seam_disabled");
        host=Objects.requireNonNull(LocatorOwnerLocalInput.register(MekanismOwnerInputStation.exact(),permit->{
            if (bridge!=null) throw new IllegalStateException("seam_only_one_explicit_owner_grant");
            var made=MekanismEnrichmentHostBridge.fromOwner(permit);
            var lease=made.enableLua(Duration.ofSeconds(30));
            bridge=made;
            return lease;
        }));
    }

    public boolean bound(){ return host.holdsBinding(); }
    public long withdrawals(){ return host.withdrawals(); }
    public long reads(){ return bridge==null?0:bridge.samples(); }
}
