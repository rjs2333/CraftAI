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

/** Strict preflight only. This SDK has no verified companion-controlled normal Mekanism screen. */
public final class MekanismSideControlApi {
    private static final String NATIVE_TYPE="mekanism.common.tile.component.config.DataType";
    private static final Set<String> RESOURCES=Set.of("item","energy","fluid","chemical","heat");
    private static final Set<String> RELATIVE=Set.of("front","back","left","right","top","bottom");
    private static final Set<String> WORLD=Set.of("north","south","west","east","up","down");
    private static final Set<String> MODES=Set.of("none","input","input_1","input_2","output","output_1","output_2",
            "input_output","energy","extra");
    private static final Set<String> READ_FAILURES=Set.of("unsupported_machine","mod_unavailable","version_unsupported","adapter_unavailable");
    private MekanismSideControlApi() {}

    public record MekanismControlledSideRequest(
            @Doc("X of the exact approved station.") int x,
            @Doc("Y of the exact approved station.") int y,
            @Doc("Z of the exact approved station.") int z,
            @Doc("Exactly one native resource channel: item, energy, fluid, chemical or heat.") String resource,
            @Doc("Exactly one machine-relative face, such as right or top.") String relative_face,
            @Doc("Expected neighbouring world direction for this relative face.") String expected_world_direction,
            @Doc("Expected exact current native mode as read from sides().") String expected_old_mode,
            @Doc("Requested one-step native mode.") String desired_mode) {}

    public record MekanismControlledSidePreflight(
            @Doc("Fixed preflight status. A valid changed request is unsupported by this MineAI release.") String status,
            @Doc("Diagnostic code only, with no menu identity or private values.") String reason,
            @Doc("Fresh mode of this exact target only after the existing scoped and dual-UUID native read.") String observed_mode,
            @Doc("Fresh direction of this exact target after the same authorized read.") String world_direction,
            @Doc("Native one-step direction: left_click, right_click, or empty. A manual reference, not a click receipt.")
            String proposed_gesture,
            @Doc("Always false in this version; no action was applied.") boolean applied,
            @Doc("Not attempted; no post-write reading exists.") String result_readback) {}

    @Fn("Preflight one Mekanism menu face; never writes in MineAI 0.1.4.")
    @Example("return workshop.mekanism_sidecheck.preflight_side(12, 64, -8, 'item', 'right', 'north', 'output', 'input_output')")
    @Note("Checks the authorized, visible station, both native UUID permissions, exact direction and old mode. It deliberately does not inspect menus because it cannot drive them. A valid changed request reports client_gui_control_unavailable; do not call it repeatedly or claim a write.")
    @Note("Does not click as the owner, open a screen, send a packet, write a mode, grant permission or emulate a client.")
    public static MekanismControlledSidePreflight preflight_side(ServerCall call,MekanismControlledSideRequest request) {
        if (call==null || call.isReplay() || call.her()==null) return stopped("unavailable","live_companion_required");
        if (!valid(request)) return stopped("invalid_request","one_explicit_target_required");
        // The established read-only adapter enforces owner scope, visibility, logical server thread
        // and both native UUID permissions; it never borrows either role to open or edit a menu.
        var read=MekanismMachineSidesApi.sides(call,new MekanismMachineSidesPosition(request.x,request.y,request.z));
        var status=read.status();
        if (!"observed".equals(status)) return stopped(READ_FAILURES.contains(status)?status:"unavailable","native_observation_not_exact");
        try {
            var loader=MekanismSideControlApi.class.getClassLoader();
            var nativeMode=Class.forName(NATIVE_TYPE,false,loader);
            if (!nativeMode.isEnum()) return stopped("adapter_unavailable","native_mode_order_unavailable");
            var order=Arrays.stream(nativeMode.getEnumConstants()).map(v->((Enum<?>)v).name().toLowerCase(Locale.ROOT)).toList();
            return evaluate(request,read,order);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return stopped("adapter_unavailable","native_mode_order_unavailable");
        }
    }

    static boolean valid(MekanismControlledSideRequest r) {
        return r!=null && Math.abs((long)r.x)<=30_000_000 && Math.abs((long)r.z)<=30_000_000
                && Math.abs((long)r.y)<=2048 && member(RESOURCES,r.resource) && member(RELATIVE,r.relative_face)
                && member(WORLD,r.expected_world_direction) && member(MODES,r.expected_old_mode) && member(MODES,r.desired_mode);
    }

    private static boolean member(Set<String> choices,String value) {
        return value!=null && choices.contains(value);
    }

    /** Projection only; pure test seam after genuine authorized native read. Does not inspect the unrelated human menu. */
    static MekanismControlledSidePreflight evaluate(MekanismControlledSideRequest r,MekanismMachineSidesObservation seen,List<String> order) {
        if (!valid(r)) return stopped("invalid_request","one_explicit_target_required");
        if (seen==null || !"observed".equals(seen.status()) || seen.faces().size()!=6) {
            return stopped("unavailable","native_observation_not_exact");
        }
        var faces=seen.faces().stream().filter(row->r.relative_face.equals(row.relative())).toList();
        if (faces.size()!=1 || !member(WORLD,faces.getFirst().direction())) return stopped("unavailable","exact_face_required");
        var face=faces.getFirst();
        var channels=face.channels().stream().filter(row->r.resource.equals(row.resource())).toList();
        if (channels.size()!=1) return stopped("unavailable","exact_resource_required");
        var channel=channels.getFirst();
        if ("disabled_by_machine".equals(channel.native_side())) return stopped("unsupported_face","native_side_disabled");
        if (!"enabled".equals(channel.native_side())) return stopped("unsupported_channel","native_channel_unavailable");
        if (!member(MODES,channel.mode())) return stopped("unavailable","native_current_mode_unknown");
        var current=channel.mode();
        var direction=face.direction();
        if (!r.expected_world_direction.equals(direction)) return report("stale","world_direction_changed",current,direction,"");
        if (!r.expected_old_mode.equals(current)) return report("stale","native_old_mode_changed",current,direction,"");
        if (order==null || order.size()!=MODES.size() || !MODES.containsAll(order) || order.stream().distinct().count()!=order.size()
                || channel.supported_modes().isEmpty()
                || !MODES.containsAll(channel.supported_modes()) || !channel.supported_modes().contains(current)) {
            return stopped("adapter_unavailable","native_mode_order_unavailable");
        }
        if (!channel.supported_modes().contains(r.desired_mode)) return report("unsupported_mode","mode_not_supported",current,direction,"");
        if (current.equals(r.desired_mode)) return report("already_matches","no_change_needed",current,direction,"");
        String gesture=next(order,channel.supported_modes(),current,1).equals(r.desired_mode)?"left_click"
                : next(order,channel.supported_modes(),current,-1).equals(r.desired_mode)?"right_click":"";
        if (gesture.isEmpty()) return report("not_single_menu_step","multiple_native_clicks_required",current,direction,"");
        // A server-side FakeClient is not a live LocalPlayer with its own actual Mekanism screen.
        // No real owner menu is queried or used.
        return report("client_gui_control_unavailable","no_verified_companion_screen_route",current,direction,gesture);
    }

    private static String next(List<String> order,List<String> support,String current,int step) {
        int from=order.indexOf(current);
        for (int at=1;at<order.size();at++) {
            String value=order.get(Math.floorMod(from+step*at,order.size()));
            if (support.contains(value)) return value;
        }
        return current;
    }

    private static MekanismControlledSidePreflight stopped(String status,String reason) {return report(status,reason,"","","");}
    private static MekanismControlledSidePreflight report(String status,String reason,String timeMode,String world,String gesture) {
        return new MekanismControlledSidePreflight(status,reason,timeMode,world,gesture,false,"not_attempted");
    }
}
