"""Pinned source derivation: same owner/SDK path, one FIFO-driven read and real revocation."""
import hashlib
import sys
from tempfile import TemporaryDirectory
from pathlib import Path

HERE=Path(__file__).resolve().parent
BASE=HERE.parent/"enrichment-blind-local-sdk"
PIN="06f8a2fbd3789422e1749b25e1cd236ef230f48f64ecfd260ec7fdc4f230ba32"
NAME="craftai-enrichment-single-isolated-witness.jar"
MODE="enrichment_single_isolated_fixture"
ID="craftai_enrichment_single_isolated"
OLD_ALIAS="locator-blind-local-"
NEW_ALIAS="locator-single-isolated-"


def base(name,pin):
    p=BASE/name
    raw=p.read_bytes()
    if hashlib.sha256(raw).hexdigest()!=pin: raise ValueError("unexpected_source_pin")
    return raw


def rep(x,old,new):
    if x.count(old)!=1: raise ValueError("unexpected_source_anchor")
    return x.replace(old,new,1)


def derive():
    base("derive_live.py",PIN)
    sys.path.insert(0,str(BASE))
    try:
        import derive_live as old
        x=old.derive()
    finally: sys.path.pop(0)
    x=x.replace("craftai_blind_local_sdk_witness",ID).replace(OLD_ALIAS,NEW_ALIAS)
    x=x.replace("enrichment_blind_local_fixture",MODE).replace("craftai.live.blind_local_fixture.explicit","craftai.live.single_isolated_fixture.explicit")
    a=x.index("    static boolean localTip("); z=x.index("    private static final String BODY",a)
    x=x[:a]+'''    private static final String IRON_ID="mekanism:processing/iron/dust/from_ore";
    private final SingleNativeWire wire;
    private long withdrawCallbackMs;

'''+x[z:]
    x=rep(x,'Pattern.compile("LOCATOR[|](current_recipe|unavailable)[|]END")',
        'Pattern.compile("LOCATOR[|](current_recipe|unavailable)[|]([a-z0-9_:./-]{0,128})[|]([a-z0-9_:./-]{0,128})[|](-1|[1-9][0-9]?)[|]END")')
    x=rep(x,'private record Receipt(Ticket ticket,boolean current) {}',
        'private record Receipt(Ticket ticket,boolean current,String recipe,String material,int units) {}')
    x=rep(x,'        mark("game","mod_ready");','        wire=new SingleNativeWire(run);\n        mark("game","mod_ready");')
    x=rep(x,'                row("launch",Map.of("world",world,"models",0,"actor","local_substitute","goal",localGoal));',
        '                row("launch",Map.of("world",world,"models",0,"actor","keyless_fifo_single","goal",localGoal));')
    x=rep(x,'            if (poseLocked && step<=4 &&','            if (wire.failed) { fail("single_wire"); return; }\n            if (poseLocked && step<=2 &&')
    x=x.replace("step<=4","step<=2").replace("step==4","step==2").replace("step==5","step==3")
    x=rep(x,'                mark("callback","validated");\n                pending=null; receipt=null; step++;',
        '''                if (step==1) {
                    long elapsed=(System.nanoTime()-approvalInputTime)/1_000_000L;
                    need(beforeWindow(approvalInputTime,System.nanoTime()) && wire.publish(
                            new SingleNativeWire.Actual(tick,elapsed,receipt.recipe,receipt.material,receipt.units)));
                    row("read_window",Map.of("since_yes_ms",elapsed));
                }
                if (step==2) {
                    long elapsed=(System.nanoTime()-approvalInputTime)/1_000_000L;
                    long f7=(withdrawalInputTime-approvalInputTime)/1_000_000L;
                    need(beforeWindow(approvalInputTime,System.nanoTime()) && f7>=0 && elapsed>=f7
                            && wire.revoked(new SingleNativeWire.Revoked(elapsed)));
                    row("revoke_window",Map.of("dispatch_f7_since_yes_ms",f7,"denial_since_yes_ms",elapsed));
                }
                mark("callback","validated");
                pending=null; receipt=null; step++;''')
    x=rep(x,'                        poseLocked=true;',
          '                        poseLocked=true;\n                        wire.observeRealPreGrantReady();')
    # The model chooses before real F8/Yes opens the short lease; this is just fixture pacing.
    x=rep(x,'                    wantApprove=true;','                    wantApprove=wire.requested;')
    x=rep(x,'                    if (approveQueueDrained) {','                    if (approveQueueDrained && wire.requested) {')
    x=rep(x,'send("cold",localTip(localGoal,"cold"),true,false,tick);','send("cold",true,true,false,tick);')
    a=x.index("                case 2 -> { captureTruth"); z=x.index("                    wantWithdraw=true;",a)
    x=x[:a]+'''                case 2 -> {
                    if (!wire.release) return;
'''+x[z:]
    x=rep(x,'                case 5 -> {\n                    need(withdrawQueueDrained', '                case 3 -> {\n                    if (!wire.done) return;\n                    need(withdrawQueueDrained')
    x=rep(x,'        var resources=s.getResourceManager();\n','')
    x=rep(x,'        var accepted=recipeGeneration==0?ore:nugget;\n        var rejected=recipeGeneration==0?nugget:ore;', '        var accepted=ore;\n        var rejected=nugget;')
    a=x.index('        if (arm.equals("cold"))'); z=x.index('    private void send(',a)
    x=x[:a]+'''        need(arm.equals("cold"));
        row("native_cold",Map.of("tick",tick,"generation",0,"id",IRON_ID,
                "material","minecraft:iron_ore","units",2,
                "same_body_and_station",true,"opposite_input_rejected",true));
    }

'''+x[z:]
    x=rep(x,'+(t.id.equals("changed")?"minecraft:iron_nugget":"minecraft:iron_ore")+','+"minecraft:iron_ore"+')
    x=rep(x," return 'LOCATOR|'..r.status..'|END'", " return 'LOCATOR|'..r.status..'|'..r.recipe..'|'..r.input..'|'..r.yield..'|END'")
    x=rep(x,'            Boolean result;', '            Boolean result;\n            String recipe,material;\n            int units;')
    x=rep(x,'                result=frame.group(1).equals("current_recipe");','''                result=frame.group(1).equals("current_recipe");
                recipe=frame.group(2); material=frame.group(3); units=Integer.parseInt(frame.group(4));
                need(result?(IRON_ID.equals(recipe)&&"minecraft:iron_ore".equals(material)&&units==2)
                           :(recipe.isEmpty()&&material.isEmpty()&&units==-1));''')
    x=rep(x,'receipt=new Receipt(t,result);','receipt=new Receipt(t,result,recipe,material,units);')
    if any(z in x for z in ("reloadFixtureOnly","case 4","case 5","localTip","OwnerLuaInspection","MekanismEnrichmentHostBridge","NativePermit")):
        raise ValueError("historical_or_private_path")
    return x


def materialize():
    sys.path.insert(0,str(BASE))
    try:
        import build_fixture as old
    finally: sys.path.pop(0)
    return old


def build(a):
    old=materialize()
    raw=base("build_fixture.py","6b381246e643a5ced584a7282c7a629de975cb8294cad9970a08721489501a09").decode()
    raw=rep(raw,'generated.write_text(derive.derive(),encoding="utf-8")',
        '''generated.write_text(derive_single.derive(),encoding="utf-8")
        wire=tmp/"PeerWire.java"
        wire.write_text("package craftai.blindlocal;\\n"+(LIVE.parent/"blind-live-isolation"/"PeerWire.java").read_text())
        adapter=LIVE/"SingleNativeWire.java"'''.replace("LIVE.parent/", "LIVE.parent/"))
    raw=rep(raw,"compile_java(out,cp,generated)","compile_java(out,cp,generated,wire,adapter)")
    raw=rep(raw,'all(k.startswith("craftai/blindlocal/BlindLocalSdkWitness") for k in bytecode)',
        'all(k.startswith(("craftai/blindlocal/BlindLocalSdkWitness","craftai/blindlocal/SingleNativeWire","craftai/blindlocal/PeerWire")) for k in bytecode)')
    start=raw.index('        oldtests=OLD/'); stop=raw.index('        mods=a.stage',start)
    raw=raw[:start]+raw[stop:]
    raw=raw.replace("craftai_blind_local_sdk_witness",ID).replace("craftai-blind-local-sdk-witness.jar",NAME)
    scope={"__name__":"single_materialized_build","__file__":str(BASE/"build_fixture.py"),"__builtins__":__builtins__}
    sys.path.insert(0,str(BASE))
    try: exec(compile(raw,"single-review-materializer","exec"),scope)
    finally: sys.path.pop(0)
    scope["derive_single"]=sys.modules[__name__]
    scope["LIVE"]=HERE
    scope["build"](a)


if __name__=="__main__":
    import argparse
    parser=argparse.ArgumentParser()
    for key in ("product","inputs","mek","maven","stage"): parser.add_argument("--"+key,type=Path,required=True)
    try: build(parser.parse_args())
    except Exception: raise SystemExit("FAIL isolated_single_witness") from None
