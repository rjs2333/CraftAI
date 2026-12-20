package longlong.worksite;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSidesObservation;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSidesPosition;

/** Read-only projection of the original ITEM Configurator's next step. No action hook exists here. */
public final class MekanismConfiguratorApi {
    private static final String MODE="mekanism.common.tile.component.config.DataType";
    private static final Set<String> NATIVE_MODES=Set.of("none","input","input_1","input_2","output","output_1",
        "output_2","input_output","energy","extra");
    private MekanismConfiguratorApi() {}

    public record MekanismItemPreflightRequest(
            @Doc("Exact approved station X.") int x,
            @Doc("Exact approved station Y.") int y,
            @Doc("Exact approved station Z.") int z,
            @Doc("Machine-relative face, e.g. left.") String relative_face,
            @Doc("Expected world-facing side, e.g. west.") String expected_world_direction,
            @Doc("Exact expected old native ITEM mode.") String expected_old_mode,
            @Doc("Exact desired ITEM mode, one native forward step.") String desired_mode) {}

    public record MekanismItemPreflightReply(
            @Doc("candidate_read_only, rejected, or unavailable. No machine action is attempted.") String status,
            @Doc("Fixed diagnostic code.") String reason,
            @Doc("Exact prior mode only for a valid authorized preflight.") String observed_mode,
            @Doc("Exact next native ITEM mode only for a valid authorized preflight.") String proposed_mode,
            @Doc("Absolute world face only for a valid authorized preflight.") String world_direction,
            @Doc("Always false. Not an interaction result.") boolean applied) {}

    @Fn("Check if a request is one native forward ITEM Configurator step, without changing the station.")
    @Example("return workshop.mekanism_configurator.preflight_item(12, 64, -8, 'left', 'west', 'output_1', 'output_2')")
    @Note("Reads an exact visible station and checks both owner and companion's native block rights; never equips, moves, sneaks, clicks, or writes.")
    @Note("A matching step does not prove it is physically reachable or that the companion can act. MineAI 0.1.4 does not expose a cancellable, exact program token to this add-on.")
    public static MekanismItemPreflightReply preflight_item(ServerCall call,MekanismItemPreflightRequest request) {
        if (call==null||call.isReplay()||call.her()==null) return stopped("unavailable","live_companion_required");
        if (!valid(request)) return stopped("rejected","one_exact_item_target_required");
        // Reuse live authorization and native observation, not a saved or supplied matrix.
        var seen=MekanismMachineSidesApi.sides(call,new MekanismMachineSidesPosition(request.x,request.y,request.z));
        if (!"observed".equals(seen.status())) return stopped("unavailable","native_observation_unavailable");
        try {
            var type=Class.forName(MODE,false,MekanismConfiguratorApi.class.getClassLoader());
            if (!type.isEnum()) return stopped("unavailable","unknown_mode_order");
            var order=Arrays.stream(type.getEnumConstants()).map(value->((Enum<?>)value).name().toLowerCase(Locale.ROOT)).toList();
            return evaluate(request,seen,order);
        } catch (ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            return stopped("unavailable","unknown_mode_order");
        }
    }

    static boolean valid(MekanismItemPreflightRequest request) {
        return request!=null&&MekanismSideControlApi.valid(new MekanismSideControlApi.MekanismControlledSideRequest(
                request.x,request.y,request.z,"item",request.relative_face,request.expected_world_direction,request.expected_old_mode,request.desired_mode))
                &&!request.expected_old_mode.equals(request.desired_mode);
    }

    static MekanismItemPreflightReply evaluate(MekanismItemPreflightRequest r,MekanismMachineSidesObservation seen,List<String> nativeOrder) {
        if (!valid(r)) return stopped("rejected","one_exact_item_target_required");
        if (seen==null||!"observed".equals(seen.status())||seen.faces().size()!=6)
            return stopped("unavailable","native_observation_unavailable");
        var faces=seen.faces().stream().filter(row->r.relative_face.equals(row.relative())).toList();
        if (faces.size()!=1||!r.expected_world_direction.equals(faces.getFirst().direction()))
            return stopped("rejected","unexpected_world_face");
        var candidates=faces.getFirst().channels().stream().filter(row->"item".equals(row.resource())).toList();
        if (candidates.size()!=1||!"enabled".equals(candidates.getFirst().native_side()))
            return stopped("rejected","unsupported_item_face");
        var c=candidates.getFirst();
        if (!r.expected_old_mode.equals(c.mode())) return stopped("rejected","unexpected_old_mode");
        if (nativeOrder==null||nativeOrder.size()!=NATIVE_MODES.size()||!NATIVE_MODES.containsAll(nativeOrder)
                ||nativeOrder.stream().distinct().count()!=nativeOrder.size()||c.supported_modes().size()<2
                ||!NATIVE_MODES.containsAll(c.supported_modes())||!c.supported_modes().contains(c.mode()))
            return stopped("unavailable","unknown_mode_order");
        int from=nativeOrder.indexOf(c.mode());
        for (int i=1;i<nativeOrder.size();i++) {
            var next=nativeOrder.get((from+i)%nativeOrder.size());
            if (!c.supported_modes().contains(next)) continue;
            if (!next.equals(r.desired_mode)) return stopped("rejected","not_one_native_item_step");
            return new MekanismItemPreflightReply("candidate_read_only","program_lifetime_not_supported",
                                                 c.mode(),next,r.expected_world_direction,false);
        }
        return stopped("rejected","not_one_native_item_step");
    }

    private static MekanismItemPreflightReply stopped(String status,String reason) {
        return new MekanismItemPreflightReply(status,reason,"","","",false);
    }
}
