package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import longlong.maid.RolePolicy;

public final class CooperationApi {
    private CooperationApi() {}

    static boolean hasHouseholdApi() {
        return ApiRegistry.function("tlm.maid.list") != null;
    }

    @Fn("Report existing local roles and whether the household API is available.")
    @Example("return workshop.cooperation.roles()")
    @Note("No orders or role changes. Local emergency handling stays in control. API availability does not establish protection.")
    public static RolePolicy.Division roles(ServerCall call) {
        var body = call.her();
        var settings = Observer.authorized(body, Feature.COOPERATION);
        if (settings == null || !settings.roles() || call.isReplay()) return RolePolicy.describe(false, false, false);
        boolean urgent = body.isOnFire() || body.isFreezing() || body.getAirSupply() <= 0
                || body.getHealth() <= body.getMaxHealth() / 4;
        return RolePolicy.describe(true, hasHouseholdApi(), urgent);
    }
}
