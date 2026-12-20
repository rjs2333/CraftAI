package longlong.worksite;

import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.ModList;

import java.util.UUID;

/** Typed station security on the native integrated client. Registration is disabled by default. */
final class MekanismOwnerInputStation {
    private MekanismOwnerInputStation() {}
    static LocatorOwnerInput.StationAccess exact() {
        return (owner,body,level,point,tile)->{
            if (!ModList.get().getModContainerById("mekanism").map(x->x.getModInfo().getVersion().toString())
                    .filter("10.7.19"::equals).isPresent() || tile.getClass()!=TileEntityEnrichmentChamber.class
                    || level.getBlockEntity(point)!=tile) return false;
            var state=level.getBlockState(point);
            if (!"mekanism:enrichment_chamber".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))
                return false;
            // Use UUID overload: player/OP bypass must not stand in for native access.
            UUID host=owner.getUUID(), partner=body.getUUID();
            return !host.equals(partner)
                    && IBlockSecurityUtils.INSTANCE.canAccess(host,level,point,state,tile)
                    && IBlockSecurityUtils.INSTANCE.canAccess(partner,level,point,state,tile);
        };
    }
}
