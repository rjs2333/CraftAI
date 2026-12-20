#!/usr/bin/env python3
"""Stage one Configurator thin integrated client from locked public shared source; never launch here."""
from pathlib import Path
import runpy

HERE=Path(__file__).resolve().parent
shared=runpy.run_path(str(HERE.parent/"mek-sides-live"/"materialize.py"))
env=shared["stage"].__globals__
replace=shared["replace"]
segment=shared["segment"]
old_core=env["render_core"]
old_close=env["render_verifier"]
old_write=env["write"]
GATE="mek-configurator-companion-once"
SOURCE="src/craftai/wave/mekconfig/ConfiguratorCase.java"
PIN="557448fd3790064dd4705e3c36e77d109036fda082c21ab3b930991e98b37756"


def render_core(source):
    s=old_core(source)
    s=replace(s,"import craftai.wave.meksides.MekSidesCases;",
              "import craftai.wave.meksides.MekSidesCases;\nimport craftai.wave.mekconfig.ConfiguratorCase;")
    s=segment(s,"    private Case mekanism(","    private volatile Binding",'''    private ConfiguratorCase configurator;
    private Case configure(boolean denied) {
        if (denied) return new Case("cfg_revoked",true,(level,body)-> {
            configurator.armDenied(level,body);
            return new Program(configurator::callDenied, receiver -> configurator.sinkDenied(receipt ->
                    receiver.accept((world,again) -> configurator.verifyDenied(world,again,receipt))));
        });
        return new Case("cfg_native_item_north",false,(level,body)-> {
            var site=MekSidesCases.policySites(mekRoom).getFirst();
            var at=new net.minecraft.core.BlockPos((int)site.get("x"),(int)site.get("y"),(int)site.get("z"));
            configurator=new ConfiguratorCase(level,body.resolveOwnerPlayer(),body,at,policy);
            return new Program(configurator::call, receiver -> configurator.sink(receipt ->
                    receiver.accept((world,again) -> configurator.verify(world,again,receipt))));
        });
    }
    private final List<Case> CASES=List.of(configure(false),configure(true));

''')
    s=replace(s,"                mekRoom = MekSidesCases.stage(level, owner, body);",
              "                ConfiguratorCase.stageSeparatedCompanion(level,owner,body);\n"
              "                mekRoom = MekSidesCases.stage(level, owner, body);")
    s=replace(s,"                writePolicy(true);",'''                writePolicy(true);
                var selected=MekSidesCases.policySites(mekRoom).getFirst();
                var at=new net.minecraft.core.BlockPos((int)selected.get("x"),(int)selected.get("y"),(int)selected.get("z"));
                ConfiguratorCase.stageFixtureToolAndRoof(level,body,at);''')

    begin=s.index("                var savedSlots =")
    end=s.index("                binding =",begin)
    s=s[:begin]+s[end:]
    s=replace(s,"    private List<Map<String, Object>> mainSlots;\n","")
    s=replace(s,'"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true,',
              '"owner", ownerId.toString(), "slots", currentSlots(), "zero_model", true,')
    s=replace(s,"MekSidesCases.saveRows(mekRoom,level,body)","configurator.savedRows(level,body)")
    s=segment(s,"    private boolean sameInventory()","    private void writePolicy",'''    private boolean sameInventory() {
        var original = new ArrayList<ItemStack>();
        inventory.stream().filter(item -> !item.isEmpty()).forEach(original::add);
        for (var fresh:body.getInventory().items) {
            if (fresh.isEmpty()) continue;
            boolean match=false;
            for (int i=0;i<original.size();i++) {
                if (ItemStack.matches(fresh,original.get(i))) {
                    original.remove(i);match=true;break;
                }
            }
            if (!match) return false;
        }
        return original.isEmpty();
    }

    private List<Map<String, Object>> currentSlots() {
        var savedSlots=new ArrayList<Map<String,Object>>();
        for (int i=0;i<body.getInventory().items.size();i++) {
            var item=body.getInventory().items.get(i);
            if (!item.isEmpty()) savedSlots.add(Map.of("slot",i,"count",item.getCount(),
                   "item",item.getItemHolder().unwrapKey().orElseThrow().location().toString()));
        }
        return List.copyOf(savedSlots);
    }

''')
    s=replace(s,'                done++;','                System.out.println(pending.next.denied ? "CRAFTAI_MEK_CFG_STEP revoked_click_no_change"\n                      : "CRAFTAI_MEK_CFG_STEP native_companion_one_face");\n                done++;')
    return s


def render_close(source):
    s=old_close(source)
    s=replace(s,"from region_check import verify_mek_regions",
              "from region_check import load_chunk, verify_mek_regions\nfrom geometry_saved import verify_geometry")
    s=replace(s,'    verify_mek_regions(world,last["native_sites"],sites)',
              '    verify_mek_regions(world,last["native_sites"],sites)\n'
              '    verify_geometry(world,last["native_sites"],companion,owner,pd,level,body,load_chunk)')
    s=segment(s,"CASES = (","KEY = re.compile(",'''CASES = (
    ("cfg_native_item_north", "companion_configurator_one_native_face"),
    ("cfg_revoked", "revoked_no_change"),
)
AUTHORIZED=1
EVENTS=["launch","summoned","verified","revoked","verified","saved"]
''')
    s=replace(s,"((case,status,expected),row)","((case,status),row)")
    s=segment(s,'        need(row["case"]==case==r["caseId"]','        previous=u', '''        need(row["case"]==case and row["denied"] is (i>=AUTHORIZED)
             and ((u<revoked) if i<AUTHORIZED else (t>=revoked)),"wrong_case_policy_epoch")
        if i==0:
            need(r=={"status":status,"luaReads":2,"luaUses":1,"nativeClicks":1,"actualCompanion":True,
                     "before":"output","observedAfter":"input_output","otherFiveUnchanged":True,
                     "otherChannelsUnchanged":True} and r["actualCompanion"] is True
                 and r["otherFiveUnchanged"] is True and r["otherChannelsUnchanged"] is True,"wrong_positive_result")
        else:
            need(r=={"status":status,"luaReads":2,"luaUses":1,"nativeClicks":0,"mainDenied":1,"emptyOffhandDenied":1,
                     "nativeDenied":True,"unchanged":True}
                 and r["nativeDenied"] is True and r["unchanged"] is True
                 and type(r["mainDenied"]) is int and type(r["emptyOffhandDenied"]) is int,"wrong_revocation_result")
        need(all(type(r[k]) is int for k in ("luaReads","luaUses","nativeClicks")),"non_numeric_click_counts")
''')
    s=replace(s,'    for case,status,_ in CASES:', '    for case,status in CASES:')
    s=replace(s,'    policy = world/"serverconfig"', '''    tools=[row for row in inv if row.get("id")=="mekanism:configurator"]
    need(len(tools)==1 and 0<=tools[0]["Slot"]<9 and tools[0]["count"]==1
         and "mekanism:configurator_mode" not in tools[0].get("components",{}),"saved_original_configurator_not_held")
    policy = world/"serverconfig"''')
    return s


def focus_sites(text):
    text=replace(text,'Direction.EAST,1,2','Direction.EAST,0,2')
    text=replace(text,"for (var station:Station.values()) {","for (var station:List.of(Station.ENRICH)) {")
    target="return Arrays.stream(Station.values()).map(station->{"
    if text.count(target)!=2: raise ValueError("cfg_shared_roster")
    return text.replace(target,"return List.of(Station.ENRICH).stream().map(station->{")


def region(text):
    text=segment(text,"REQUIRED={","\n\ndef need(",'''REQUIRED={"enrich":"mekanism:enrichment_chamber"}
# Locked original .85 defaults, except right faces' ITEM output(4) -> input_output(7).
STOCK={"enrich":{"config0":[1,1,1,1,1,1],"eject0":0,"config3":[1,1,7,8,1,1],"eject3":0}}
''')
    text=replace(text,'return parsed["block_entities"]','return parsed')
    text=replace(text,'t for t in chunks[cell]','t for t in chunks[cell]["block_entities"]')
    return replace(text,'len(rows)==4 and type(policy_sites) is list and len(policy_sites)==4',
                        'len(rows)==1 and type(policy_sites) is list and len(policy_sites)==1')


CI_GATE='test "${GITHUB_ACTIONS:-}" = true\ntest "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI\ntest "${GITHUB_EVENT_NAME:-}" = push\ntest "${GITHUB_RUN_ATTEMPT:-}" = 1\ntest "${GITHUB_REF:-}" = refs/heads/qa/mekanism-configurator-companion-live\ntest "${CRAFTAI_WAVE_ONE_SHOT:-}" = explicit-mek-configurator-once-v1'


def hardened_launcher(text):
    return segment(text,'test "${GITHUB_ACTIONS:-}" = true','# HeadlessMC', CI_GATE+'\ntest -f "$WAVE_PROFILE"\ntest ! -L "$WAVE_PROFILE"\ntest -f "$WAVE_HMC_JAR"\ntest ! -L "$WAVE_HMC_JAR"\n')


def hardened_private(text):
    text=replace(text,'umask 077','umask 077\n'+CI_GATE)
    text=replace(text,'test "$#" -gt 0 && [[ "$run" =~ ^[a-f0-9]{16}$ ]]','test "$#" -gt 0\n[[ "$run" =~ ^[a-f0-9]{16}$ ]]')
    text=replace(text,'[[ "$game" =~ ^/[A-Za-z0-9._/-]+$ ]] && test -d "$game" && test "$(realpath -- "$game")" = "$game"','[[ "$game" =~ ^/[A-Za-z0-9._/-]+$ ]]\ntest ! -L "$game"\ntest -d "$game"\ntest "$(realpath -- "$game")" = "$game"')
    text=replace(text,'test ! -L "$game/mods" && test -d "$game/mods"','test ! -L "$game/mods"\ntest -d "$game/mods"')
    text=replace(text,'test ! -e "$game/saves" && test ! -e "$game/servers.dat" && test ! -e "$game/craftai-wave-private.jsonl"','test ! -e "$game/saves"\ntest ! -L "$game/saves"\ntest ! -e "$game/servers.dat"\ntest ! -L "$game/servers.dat"\ntest ! -e "$game/craftai-wave-private.jsonl"\ntest ! -L "$game/craftai-wave-private.jsonl"\ntest ! -e "$game/shared-client-console.private.log"\ntest ! -L "$game/shared-client-console.private.log"\ntest ! -e "$game/.craftai-shared-launch.lock"\ntest ! -L "$game/.craftai-shared-launch.lock"')
    text=replace(text,'test -f "$game/mods/craftai-wave-shared-witness.jar" && test ! -L "$game/mods/craftai-wave-shared-witness.jar"','test -f "$game/mods/craftai-wave-shared-witness.jar"\ntest ! -L "$game/mods/craftai-wave-shared-witness.jar"')
    return text

def write(path,text,exec=False):
    if path.name=="MekSidesCases.java": text=focus_sites(text)
    if path.name=="region_check.py": text=region(text)
    if path.name=="run-private.sh":
        text=hardened_private(replace(text,"-Dcraftai.live.wave.trace=true","-Dcraftai.live.wave.trace=true -Dcraftai.live.configurator=true"))
    if path.name=="launch-adapter.sh":
        text=hardened_launcher(text)
    if path.name=="summarize-startup.py": text=(HERE/"fixed-diagnostics.py").read_text()
    old_write(path,text,exec)
    if path.name=="SharedFixture.java": old_write(path.parents[3]/SOURCE,(HERE/SOURCE).read_text())
    if path.name=="region_check.py": old_write(path.with_name("geometry_saved.py"),(HERE/"geometry_saved.py").read_text())


env.update(render_core=render_core,render_verifier=render_close,write=write,GATE=GATE)
env["RELEASE"]["witness_sha256"]=PIN

if __name__=="__main__":raise SystemExit(shared["main"]())
