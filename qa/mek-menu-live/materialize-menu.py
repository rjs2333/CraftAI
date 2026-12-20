#!/usr/bin/env python3
"""Render a native menu-only supplement to the accepted one-client QA. Does not launch it."""
from pathlib import Path
import runpy

HERE=Path(__file__).resolve().parent
base=runpy.run_path(str(HERE.parent/"mek-sides-live"/"materialize.py"))
SOURCE="src/craftai/wave/meksides/MekMenuCase.java"
WITNESS_SHA="958ae8fae196d01f764f01450b71b23aa6c0ac23fe269a9ae0ccc5871672dcb3"
env=base["stage"].__globals__
original_core=env["render_core"]
original_verify=env["render_verifier"]
original_write=env["write"]
replace=base["replace"]


def render_core(text):
    s=original_core(text)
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
    return s


def render_verify(text):
    s=original_verify(text)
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
    if path.name=="run-private.sh":
        text=replace(text,"-Dcraftai.live.wave.trace=true","-Dcraftai.live.wave.trace=true -Dcraftai.live.menu=true")
    if path.name=="launch-adapter.sh":
        text=replace(text,"qa/mekanism-common-sides-live","qa/mekanism-common-menu-live")
    if path.name=="summarize-startup.py":
        text=replace(text,"|mek_sides_denied)","|mek_sides_denied|mek_menu_enrich)")
    original_write(path,text,exec)
    if path.name=="SharedFixture.java":
        for name in (SOURCE,SOURCE.replace("MekMenuCase","MenuMatrix")):
            target=path.parents[3]/name
            original_write(target,(HERE/name).read_text())


env.update(render_core=render_core,render_verifier=render_verify,write=write,GATE="mek-single-menu-explicit")
env["RELEASE"]["witness_sha256"]=WITNESS_SHA

if __name__=="__main__": raise SystemExit(base["main"]())
