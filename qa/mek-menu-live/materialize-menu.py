#!/usr/bin/env python3
"""Render a native menu-only supplement to the accepted one-client QA. Does not launch it."""
from pathlib import Path
import runpy

HERE=Path(__file__).resolve().parent
base=runpy.run_path(str(HERE.parent/"mek-sides-live"/"materialize.py"))
SOURCE="src/craftai/wave/meksides/MekMenuCase.java"
WITNESS_SHA="8de308fc1f2c441f7e8a7c14666d7dbc18837b3700978e974a9a378e605f9947"
env=base["stage"].__globals__
original_core=env["render_core"]
original_verify=env["render_verifier"]
original_write=env["write"]
replace=base["replace"]


def focus_cases(text):
    text=replace(text,"for (var station:Station.values()) {","for (var station:List.of(Station.ENRICH)) {")
    roster="return Arrays.stream(Station.values()).map(station->{"
    if text.count(roster)!=2: raise ValueError("focused_station_roster")
    return text.replace(roster,"return List.of(Station.ENRICH).stream().map(station->{")


def focus_region(text):
    start=text.index("REQUIRED={")
    end=text.index("\n}",start)+2
    text=text[:start]+'REQUIRED={"enrich":"mekanism:enrichment_chamber"}'+text[end:]
    text=replace(text,'len(rows)==4 and type(policy_sites) is list and len(policy_sites)==4','len(rows)==1 and type(policy_sites) is list and len(policy_sites)==1')
    return text


def render_core(text):
    s=original_core(text)
    s=replace(s,'''            mekanism(MekSidesCases.Case.ENRICH), mekanism(MekSidesCases.Case.SEPARATOR),
            mekanism(MekSidesCases.Case.DISABLED_TOP), mekanism(MekSidesCases.Case.TANK),
            mekanism(MekSidesCases.Case.DENIED));''',
        "            mekanism(MekSidesCases.Case.ENRICH), mekanism(MekSidesCases.Case.DENIED));")
    s=replace(s,"import craftai.wave.meksides.MekSidesCases;",
              "import craftai.wave.meksides.MekSidesCases;\nimport craftai.wave.meksides.MekMenuCase;")
    s=replace(s,"    private MekSidesCases.Room mekRoom;", """    private MekSidesCases.Room mekRoom;
    private volatile MekMenuCase menu;
    private boolean menuDone;
""")
    s=replace(s,"            var next = task;", """            var pilot = menu;
            if (pilot != null) {
                pilot.client(mc);
                return;
            }
            var next = task;""")
    s=replace(s,"            if (done == CASES.size()) {",'''            if (done == CASES.size()-1 && !menuDone) {
                phase = "mek_menu_enrich";
                need(!revoked&&sameInventory()&&Boolean.getBoolean("craftai.live.menu"),"menu_bad_policy_epoch");
                if (menu==null) {
                    var site=MekSidesCases.policySites(mekRoom).stream().filter(row->
                          "mekanism:enrichment_chamber".equals(row.get("block"))).findFirst().orElseThrow();
                    var p=new net.minecraft.core.BlockPos((int)site.get("x"),(int)site.get("y"),(int)site.get("z"));
                    menu=new MekMenuCase(level,owner,body,p,policy);
                } else {
                    var outcome=menu.server(level,owner,body);
                    if (outcome!=null) {
                        need(sameInventory(),"menu_mutated_inventory");
                        record("mek_menu",Map.of("result",outcome,"tick",tick));
                        menuDone=true;
                        menu=null;
                    }
                }
                return;
            }
            if (done == CASES.size()) {''')
    s=replace(s,"                done++;",'''                System.out.println(pending.next.denied
                        ? "CRAFTAI_MEK_FOCUS_STEP lua_scope_denied"
                        : "CRAFTAI_MEK_FOCUS_STEP lua_baseline_verified");
                done++;''')
    s=replace(s,'            fail("client");','            focusedFailure("client",ex);')
    s=replace(s,'            fail("server");','            focusedFailure("server",ex);')
    s=replace(s,'    private synchronized void fail(String surface) {', '''    private void focusedFailure(String surface,Throwable error) {
        String reason = reason(error);
        System.out.println("CRAFTAI_MEK_FOCUS_FAILURE " + surface + " " + reason);
        fail(surface);
    }

    private static String reason(Throwable error) {
        if (!(error instanceof IllegalStateException) || error.getMessage()==null) return "unclassified";
        return switch (error.getMessage()) {
            case "menu_initial_visibility", "menu_native_direction", "menu_native_side_targets",
                 "menu_cannot_change_in_one_click", "menu_transition_timeout", "menu_owner_no_longer_visible",
                 "menu_wrong_scope", "menu_unauthorized_or_rebound", "menu_native_security",
                 "menu_wrong_server_container", "menu_early_mutation", "menu_selection_mutated_machine",
                 "menu_extra_face_or_resource_changed", "menu_invalid_restore", "menu_close_mutated_machine",
                 "menu_client_context", "menu_client_not_clean", "menu_native_use_failed",
                 "menu_client_container_mismatch", "menu_side_tab_missing", "menu_target_resource_unobservable",
                 "menu_wrong_resource_selection", "menu_side_window_missing", "menu_resource_changed",
                 "menu_side_button_missing", "menu_widget_click_rejected", "menu_ack_container_changed",
                 "menu_mutated_inventory", "menu_bad_policy_epoch", "menu_wrong_initial_mode",
                 "menu_policy_link", "menu_policy_size", "menu_policy_missing",
                 "case_timeout", "dispatcher_timeout_or_binding_lost", "receipt_race_or_duplicate",
                 "client_body_not_visible", "mutated_inventory_or_stale_receipt", "mutated_inventory",
                 "case_policy_gate", "mek_wrong_status", "mek_wrong_ticket", "mek_read_mutated_machine",
                 "mek_native_receipt_mismatch", "mek_denial_leaked", "mek_fixture_identity_changed",
                 "mek_wrong_native_facing", "mek_changed_before_read", "mek_wrong_principal", "mek_wrong_world",
                 "mek_fixture_placement", "mek_fixture_space", "mek_fixture_placement_not_visible",
                 "mek_default_item_not_applied_to_entity", "mek_original_enrich" -> error.getMessage();
            default -> "unclassified";
        };
    }

    private synchronized void fail(String surface) {''')
    return s


def render_verify(text):
    s=original_verify(text)
    s=replace(s,'''    ("mek_sides_separator", "observed", (6,5)),
    ("mek_sides_disabled_top", "observed", (6,5)),
    ("mek_sides_tank", "unsupported_machine", (0,0)),
''',"")
    s=replace(s,'*(["verified"]*AUTHORIZED),"revoked"','*(["verified"]*AUTHORIZED),"mek_menu","revoked"')
    s=replace(s,'    saves = game/"saves"', '''    menu=next(e["data"] for e in events if e["event"]=="mek_menu")
    need(set(menu)=={"result","tick"} and type(menu["tick"]) is int
         and verified[AUTHORIZED-1]["verified_tick"]<menu["tick"]<revoked,
         "wrong_native_menu_epoch")
    result=menu["result"]
    need(type(result) is dict and all(type(result.get(k)) is int
        for k in ("targetChanges","otherFacesUnchanged","nativeOpenCount","modeClicks"))
        and all(type(result.get(k)) is bool for k in ("allOtherResourcesUnchanged","restored","menuClosed")),
        "wrong_native_menu_types")
    need(result=={"status":"native_menu_roundtrip","resource":"item","relative":"right","world":"north",
                         "nativeModes":["output","input_output","output"],"targetChanges":1,"otherFacesUnchanged":5,
                         "nativeOpenCount":1,"modeClicks":2,"allOtherResourcesUnchanged":True,"restored":True,
                         "menuClosed":True},"wrong_native_menu_roundtrip")
    saves = game/"saves"''')
    return replace(s,'    for case,status,_ in CASES:', '    print("PASS mek_native_menu_single_face_restored")\n    for case,status,_ in CASES:')


def write(path,text,exec=False):
    if path.name=="MekSidesCases.java":
        text=focus_cases(text)
    if path.name=="region_check.py":
        text=focus_region(text)
    if path.name=="run-private.sh":
        text=replace(text,"-Dcraftai.live.wave.trace=true","-Dcraftai.live.wave.trace=true -Dcraftai.live.menu=true")
    if path.name=="launch-adapter.sh":
        text=replace(text,"qa/mekanism-common-sides-live","qa/mekanism-common-menu-focused-live")
    if path.name=="summarize-startup.py":
        text=(HERE/"fixed-diagnostics.py").read_text()
    original_write(path,text,exec)
    if path.name=="SharedFixture.java":
        for name in (SOURCE,SOURCE.replace("MekMenuCase","MenuMatrix")):
            target=path.parents[3]/name
            original_write(target,(HERE/name).read_text())


env.update(render_core=render_core,render_verifier=render_verify,write=write,GATE="mek-single-menu-explicit")
env["RELEASE"]["witness_sha256"]=WITNESS_SHA

if __name__=="__main__": raise SystemExit(base["main"]())
