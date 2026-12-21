#!/usr/bin/env python3
"""Stage one pinned .268 QA witness; compile/data verification only, never launch a game."""
import ast
from argparse import ArgumentParser
from hashlib import file_digest
from pathlib import Path
import shutil
import subprocess
import sys

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
HOST="src/craftai/wave/SharedFixture.java"
PRODUCT="worksite-observer-0.2.1-flint-trial-nf268-neoforge-1.21.1.jar"
PRODUCT_SHA="e430892a435c20d3ffcf7e0f41dd90d363dbc4017fa3e0e97f2852232d7344a1"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"
WITNESS="craftai-wave-shared-witness.jar"
WITNESS_SHA="e379e28f56459719d3392bd6dfcf0220a7c9b05214948cfd1bf0017760922eeb"
MODE="workshop_268_readonly"
RUNTIME_MODS='List.of("ae2", "guideme", "powah", "ars_nouveau", "mekanism", "curios", "geckolib", "cloth_config", "numen", "longlong_worksite_observer")'

def require(ok,why):
    if not ok:raise ValueError(why)

def sha(p):
    with p.open("rb") as f:return file_digest(f,"sha256").hexdigest()

def one(s,a,b):
    require(s.count(a)==1,"shared_template_shape")
    return s.replace(a,b,1)

def cut(s,a,b,n):
    require(s.count(a)==1 and s.count(b)==1,"shared_template_section")
    i=s.index(a)
    return s[:i]+n+s[s.index(b,i):]

def host(s):
    s=one(s,"import craftai.wave.ars.ArsApparatusCases;\nimport craftai.wave.occultism.OccultismRitualCases;",
          "import craftai.wave.layout.LayoutCases;\nimport craftai.wave.ae2.Ae2EdgeCases;\n"
          "import craftai.wave.ae2.Ae2Diagnostics;\nimport craftai.wave.ae2.Ae2Diagnostics.Code;\n"
          "import craftai.wave.ae2.Ae2Diagnostics.Step;\nimport craftai.wave.meksides.MekSidesCases;\nimport craftai.wave.mekheat.MekHeatCases;\nimport craftai.wave.legacy.LegacyMekRecipeCase;")
    s=one(s,"ars_occultism_readonly",MODE)
    s=s.replace("21.1.267","21.1.268")
    s=one(s,'List.of("ars_nouveau", "occultism", "curios", "geckolib", "modonomicon", "smartbrainlib")',RUNTIME_MODS)
    s=one(s,'                var saves = game.resolve("saves");',
          '                need(!Files.exists(game.resolve("servers.dat"),java.nio.file.LinkOption.NOFOLLOW_LINKS),"not_fresh_singleplayer_profile");\n'
          '                var saves = game.resolve("saves");')
    s=cut(s,"    private static Case ars(","    private volatile Binding",'''    private LayoutCases.Room layoutRoom;
    private Ae2EdgeCases.Room aeRoom;
    private MekSidesCases.Room mekRoom;
    private MekHeatCases.Room heatRoom;
    private Ae2Diagnostics.Stable<Ae2EdgeCases.NativeTruth> aeStable;
    private Ae2EdgeCases.NativeTruth aeProof;
    private volatile Step clientStep=Step.STARTUP,serverStep=Step.STARTUP;
    private int staged=-1;
    private long mutationTick,settleLimit;
    private net.minecraft.core.BlockPos mekOrigin,mekReadPad;
    private boolean policyWritten;
    private Case layout(LayoutCases.Case chosen) {
        return new Case(chosen.id(),false,(level,body)->{
            var t=LayoutCases.prepare(layoutRoom,chosen,level,body);
            return new Program(()->LayoutCases.call(t),sink->LayoutCases.sink(t,r->sink.accept((v,b)->LayoutCases.verify(t,v,b,r))));
        });
    }
    private Case ae() {
        return new Case("ae2_linked",false,(level,body)->{
            var t=Ae2EdgeCases.prepare(aeRoom,Ae2EdgeCases.Case.LINKED,level,body,aeProof);
            return new Program(()->Ae2EdgeCases.call(t),sink->Ae2EdgeCases.sink(t,r->sink.accept((v,b)->Ae2EdgeCases.verify(t,v,b,r))));
        });
    }
    private Case mek(MekSidesCases.Case chosen) {
        return new Case(chosen.id(),chosen.denied(),(level,body)->{
            var t=MekSidesCases.prepare(mekRoom,chosen,level,body);
            return new Program(()->MekSidesCases.call(t),sink->MekSidesCases.sink(t,r->sink.accept((v,b)->MekSidesCases.verify(t,v,b,r))));
        });
    }
    private Case heat(MekHeatCases.Case chosen) {
        return new Case(chosen.id(),chosen.denied(),(level,body)->{
            var t=MekHeatCases.prepare(heatRoom,chosen,level,body);
            return new Program(()->MekHeatCases.call(t),sink->MekHeatCases.sink(t,r->sink.accept((v,b)->MekHeatCases.verify(t,v,b,r))));
        });
    }
    private Case legacyRecipe() {
        return new Case(LegacyMekRecipeCase.ID,false,(level,body)->{
            var t=LegacyMekRecipeCase.prepare(level,body);
            return new Program(()->LegacyMekRecipeCase.call(t),sink->LegacyMekRecipeCase.sink(t,r->sink.accept((v,b)->LegacyMekRecipeCase.verify(t,v,b,r))));
        });
    }
    private static boolean sharedMek(Case chosen) {
        return chosen.id.startsWith("mek_sides_")||chosen.id.startsWith("mek_heat_")||chosen.id.equals(LegacyMekRecipeCase.ID);
    }
    private final List<Case> CASES=List.of(layout(LayoutCases.Case.POWAH),layout(LayoutCases.Case.ARS),ae(),
            mek(MekSidesCases.Case.ENRICH),legacyRecipe(),heat(MekHeatCases.Case.QUANTUM_UNBOUND),heat(MekHeatCases.Case.HEATER_UNSUPPORTED),
            mek(MekSidesCases.Case.DENIED),heat(MekHeatCases.Case.DENIED));

''')
    s=one(s,'                writePolicy(true);','''                mekOrigin=owner.blockPosition();
                var parking=WorkshopParking.find(level,owner,body,mekOrigin,false);
                WorkshopParking.seat(level,owner,body,mekOrigin,parking,false);
                mekRoom=MekSidesCases.stage(level,owner,body);
                heatRoom=MekHeatCases.stageCombined(level,owner,body,mekOrigin.offset(2,0,-1),
                         mekOrigin.offset(-2,0,1),mekOrigin.offset(1,0,2));
                layoutRoom=LayoutCases.stage(level,owner,body);
                aeRoom=Ae2EdgeCases.stage(level,owner,body);
                writePolicy(CASES.getFirst());''')
    s=cut(s,'            if (next.denied && !revoked) {','            var p = next.prepare.run(level, body);','''            if(staged!=done){
                staged=done;
                serverStep=Step.POLICY;
                // A stable exact three-station scope through all Mek positives, then one real revocation.
                if(!sharedMek(next)||done==0||!sharedMek(CASES.get(done-1))||next.denied!=CASES.get(done-1).denied)
                    writePolicy(next);
                serverStep=Step.SELECT;
                if(next.id.equals("ae2_linked")){
                    Ae2EdgeCases.select(aeRoom,Ae2EdgeCases.Case.LINKED,level,owner,body);
                    mutationTick=tick;
                    settleLimit=System.nanoTime()+60_000_000_000L;
                    aeStable=new Ae2Diagnostics.Stable<>(tick);
                }
                if(sharedMek(next)){
                    if(mekReadPad==null)mekReadPad=WorkshopParking.find(level,owner,body,mekOrigin,true);
                    WorkshopParking.seat(level,owner,body,mekOrigin,mekReadPad,true);
                }
                if(next.denied && !revoked){
                    revoked=true;
                    record("revoked",Map.of("tick",tick));
                }
            }
            need(next.denied==revoked && sameInventory(),"case_policy_gate");
            if(next.id.equals("ae2_linked")){
                serverStep=Step.STABILIZE;
                if(tick==mutationTick)return;
                var checked=Ae2EdgeCases.probe(aeRoom,level,Ae2EdgeCases.Case.LINKED);
                if(!aeStable.accept(tick,checked.truth())){
                    Ae2Diagnostics.need(tick-mutationTick<900&&System.nanoTime()<settleLimit,
                            checked.pending()==null?Code.UNCHANGED_TICKS_PENDING:checked.pending());
                    return;
                }
                aeProof=checked.truth();
            }
            serverStep=Step.ARM;
''')
    s=one(s,'private void writePolicy(boolean enabled) throws Exception {','''private void writePolicy(Case chosenPolicy) throws Exception {
        var plots=chosenPolicy.id.startsWith("layout_")?LayoutCases.plots(layoutRoom):
                chosenPolicy.id.equals("ae2_linked")?Ae2EdgeCases.plots(aeRoom,Ae2EdgeCases.Case.LINKED):List.of();
        var sites=chosenPolicy.id.startsWith("layout_")?LayoutCases.sites(layoutRoom):
                chosenPolicy.id.equals("ae2_linked")?Ae2EdgeCases.sites(aeRoom):
                java.util.stream.Stream.concat(MekSidesCases.policySites(mekRoom).stream(),MekHeatCases.policySites(heatRoom).stream()).toList();''')
    s=one(s,'"enabled", enabled,','"enabled", !chosenPolicy.denied,')
    s=one(s,'"sites", List.of(), "radius", 6, "bag_ledger_enabled", true',
          '"sites", sites, "radius", 10, "layout_preview_plots", plots')
    s=one(s,'        if (enabled) Files.writeString(policy, data, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);',
          '''        if(!policyWritten){
            Files.writeString(policy,data,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            policyWritten=true;
        }''')
    s=one(s,'"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true));','''"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true,
                        "layout_scene",LayoutCases.save(layoutRoom,level),
                        "ae2_scene",Ae2EdgeCases.save(aeRoom,level),
                        "mek_scene",MekSidesCases.saveRows(mekRoom,level,body),
                        "heat_scene",MekHeatCases.saveRows(heatRoom,level,body)));''')
    s=one(s,'                phase = "world";','                phase = "world"; clientStep=Step.WORLD;')
    s=one(s,'                phase = "bind";','                phase = "bind"; serverStep=Step.BIND;')
    s=one(s,'                phase = "save";','                phase = "save"; serverStep=Step.SAVE;')
    s=one(s,'            if (dispatched != next) {','            clientStep=Step.DISPATCH;\n            if (dispatched != next) {')
    s=one(s,'(name, ignored) -> fail("unexpected_program_cut")',
            '(name, ignored) -> fail("client",new Ae2Diagnostics.Failure(Code.PROGRAM_CUT))')
    s=one(s,'                var pending = task;',
            '                serverStep=Step.VERIFY;\n                var pending = task;')
    s=one(s,'need(tick - pending.tick < 600 && System.nanoTime() < pending.deadline, "case_timeout");',
          'Ae2Diagnostics.need(tick-pending.tick<600 && System.nanoTime()<pending.deadline,Code.CASE_TIMEOUT);')
    s=one(s,'                task = null; // drop in-flight before clearing returned; client cannot redispatch an old task',
          '                System.out.println("CRAFTAI_WORKSHOP_PROOF "+pending.next.id);\n'
          '                task = null; // drop in-flight before clearing returned; client cannot redispatch an old task')
    s=one(s,'fail("client");','fail("client",ex);')
    s=one(s,'fail("server");','fail("server",ex);')
    s=one(s,'private synchronized void fail(String surface) {','private synchronized void fail(String surface,Throwable error) {')
    s=one(s,'        System.out.println("CRAFTAI_WAVE_FAILED " + surface + " " + phase);',
            '        System.out.println("CRAFTAI_WAVE_FAILED " + surface + " " + phase);\n'
            '        Step step="server".equals(surface)?serverStep:clientStep;\n'
            '        System.out.println("CRAFTAI_WORKSHOP_DIAG "+surface+" "+phase+" "+step.name()+" "+Ae2Diagnostics.code(error).name());')
    return s

def emit(p,s):
    p.parent.mkdir(parents=True,exist_ok=True)
    if p.suffix==".py":ast.parse(s,filename=p.name)
    with p.open("x",encoding="utf8") as f:f.write(s)
    if p.suffix==".sh":p.chmod(0o700)

def materialize(a):
    src={}
    for row in (HERE/"shared-source.sha256").read_text().splitlines():
        digest,name=row.split("  ",1)
        p=a.shared/name
        require(p.is_file() and not p.is_symlink() and sha(p)==digest,"public_source_digest")
        src[name]=p.read_text()
    pins=[x.split("\t") for x in (HERE/"official-mods.tsv").read_text().splitlines()]
    require(len(pins)==8 and len({name for name,_,_ in pins})==8,"optional_count")
    for name,digest,_ in pins:
        p=a.mods/name
        require(p.is_file() and not p.is_symlink() and sha(p)==digest,"optional_digest")
    require(a.product.name==PRODUCT and a.product.is_file() and not a.product.is_symlink()
            and sha(a.product)==PRODUCT_SHA,"product_digest")
    require(not a.output.exists() and not a.output.is_symlink(),"not_fresh_output")
    a.output.mkdir(mode=0o700)
    out=a.output
    build=one(one(src["build-witness.py"],'len(args) == 8, "usage_EXPECT_INPUTS_OUT_ARS_CURIOS_GECKOLIB_OCCULTISM_MODONOMICON_SMARTBRAINLIB"',
              'len(args)==10,"usage_EXPECT_INPUTS_OUT_EXACT_EIGHT_OPTIONAL"'),'len(pins)==6 and len(set(mods))==6','len(pins)==8 and len(set(mods))==8')
    build=build.replace("21.1.267","21.1.268").replace("six upstream mods","eight exact ATM10 mods and their dependencies")
    staged=one(one(one(src["check-staged-mods.py"],"len(need)==9","len(need)==11"),"len(staged)==9","len(staged)==11"),
                "shared_stage_exact_nine_mods","workshop_268_exact_eleven_mods")
    staged=one(staged,"worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar",PRODUCT)
    reader=one(src["read_native.py"],'    stream = io.BytesIO(raw)','    return nbt_data(raw)\n\n\ndef nbt_data(raw):\n'
             '    need(len(raw)<=LIMIT,"native save too large")\n    stream = io.BytesIO(raw)')
    outputs={
        HOST:host(src[HOST]),
        "build-witness.py":build,"read_native.py":reader,"check-staged-mods.py":staged,
        "dependencies.sha256":(ROOT/"dependencies.sha256").read_text(),
        "layout_native.py":(ROOT/"qa/layout-preview-live/layout_native.py").read_text(),
        "verify-shared.py":(HERE/"verify-shared.py").read_text(),
        "test-closeout.py":(HERE/"test-closeout.py").read_text(),
        "run-private.sh":(HERE/"run-private.sh").read_text(),
        "mod-inputs.tsv":"".join(f"{n}\t{d}\n" for n,d,_ in pins),
        "resources/META-INF/neoforge.mods.toml":one(src["resources/META-INF/neoforge.mods.toml"],
            "CraftAI Two-Adapter Shared Lua Witness","CraftAI Combined 268 Workshop and Legacy Lua Witness")
    }
    heat=HERE.parent/"mek-heat-coverage"
    outputs["heat-closeout.py"]=(heat/"heat-closeout.py").read_text()
    outputs["test-heat-closeout.py"]=(heat/"test-closeout.py").read_text()
    for source in (HERE,heat):
        for path in sorted((source/"src").rglob("*.java")):
            relative=path.relative_to(source).as_posix()
            require(relative not in outputs,"witness_class_collision")
            outputs[relative]=path.read_text()
    for name,value in outputs.items():emit(out/name,value)
    witness=out/WITNESS
    p=subprocess.run([sys.executable,"-B",str(out/"build-witness.py"),str(a.inputs),str(witness),
          *[str(a.mods/name) for name,_,_ in pins]],capture_output=True,text=True,check=False)
    if p.returncode:
        emit(out/"compile-private.log",p.stdout+p.stderr)
        raise ValueError("compile")
    require(sha(witness)==WITNESS_SHA,"witness_digest")
    subprocess.run(["java","-cp",str(witness),"craftai.wave.ae2.Ae2Diagnostics"],check=True)
    subprocess.run(["java","-cp",str(witness),"craftai.wave.ParkingProof"],check=True)
    subprocess.run([sys.executable,"-B",str(out/"test-closeout.py")],check=True)
    subprocess.run([sys.executable,"-B",str(out/"test-heat-closeout.py")],check=True)
    if a.stage_runtime:
        mods=out/"game/mods"
        mods.mkdir(mode=0o700,parents=True)
        for path in (a.inputs/"game/mods"/MINEAI,a.product,witness,*[a.mods/name for name,_,_ in pins]):
            shutil.copyfile(path,mods/path.name)
    print("PASS source-only workshop .268 witness",sha(witness))

def main():
    p=ArgumentParser()
    for n in ("shared","inputs","product","mods","output"):p.add_argument("--"+n,type=lambda x:Path(x).absolute(),required=True)
    p.add_argument("--stage-runtime",action="store_true")
    try:materialize(p.parse_args())
    except (ValueError,KeyError,TypeError,IndexError,SyntaxError,OSError,subprocess.CalledProcessError):
        print("FAIL workshop_268_materialization",file=sys.stderr)
        return 1
    return 0

if __name__=="__main__":
    raise SystemExit(main())
