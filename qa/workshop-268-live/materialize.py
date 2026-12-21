#!/usr/bin/env python3
"""Stage one pinned .268 QA witness; compile/data verification only, never launch a game."""
import ast
from argparse import ArgumentParser
from hashlib import file_digest
import importlib.util
import os
from pathlib import Path
import shutil
import subprocess
import sys
from zipfile import ZipFile

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
HOST="src/craftai/wave/SharedFixture.java"
PRODUCT="worksite-observer-0.2.1-flint-trial-nf268-neoforge-1.21.1.jar"
PRODUCT_SHA="7042a3522e7c2fd716b6c0c4e5e63f98150618766fbbd6a29a8b18e793bdab4f"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"
WITNESS="craftai-wave-shared-witness.jar"
WITNESS_SHA="0e199f68b7e875c0e671ff67e42f428ece997e3c76532b4c9216a91a5effa4f6"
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
          "import craftai.wave.ae2.Ae2Diagnostics.Step;\nimport craftai.wave.meksides.MekSidesCases;\nimport craftai.wave.mekheat.MekHeatCases;\nimport craftai.wave.legacy.LegacyMekRecipeCase;\nimport craftai.wave.arssource.ArsSourceCases;")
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
    private ArsSourceCases.Room sourceRoom;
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
            var t=MekHeatCases.prepareCombined(heatRoom,chosen,level,body,ArsSourceCases.sites(sourceRoom));
            return new Program(()->MekHeatCases.call(t),sink->MekHeatCases.sink(t,r->sink.accept((v,b)->MekHeatCases.verify(t,v,b,r))));
        });
    }
    private Case legacyRecipe() {
        return new Case(LegacyMekRecipeCase.ID,false,(level,body)->{
            var t=LegacyMekRecipeCase.prepare(level,body);
            return new Program(()->LegacyMekRecipeCase.call(t),sink->LegacyMekRecipeCase.sink(t,r->sink.accept((v,b)->LegacyMekRecipeCase.verify(t,v,b,r))));
        });
    }
    private Case source(ArsSourceCases.Case chosen) {
        return new Case(chosen.id(),chosen.denied(),(level,body)->{
            var t=ArsSourceCases.prepare(sourceRoom,chosen,level,body);
            return new Program(()->ArsSourceCases.call(t),sink->ArsSourceCases.sink(t,r->sink.accept((v,b)->ArsSourceCases.verify(t,v,b,r))));
        });
    }
    private static boolean sharedScope(Case chosen) {
        return sharedMek(chosen)||chosen.id.startsWith("ars_source_");
    }
    private static boolean sharedMek(Case chosen) {
        return chosen.id.startsWith("mek_sides_")||chosen.id.startsWith("mek_heat_")||chosen.id.equals(LegacyMekRecipeCase.ID);
    }
    private final List<Case> CASES=List.of(layout(LayoutCases.Case.POWAH),layout(LayoutCases.Case.ARS),ae(),
            mek(MekSidesCases.Case.ENRICH),legacyRecipe(),heat(MekHeatCases.Case.QUANTUM_UNBOUND),heat(MekHeatCases.Case.HEATER_UNSUPPORTED),
            source(ArsSourceCases.Case.EMPTY),source(ArsSourceCases.Case.PARTIAL),source(ArsSourceCases.Case.OBSCURED),source(ArsSourceCases.Case.CREATIVE),
            mek(MekSidesCases.Case.DENIED),heat(MekHeatCases.Case.DENIED),source(ArsSourceCases.Case.REVOKED));

''')
    s=one(s,'                writePolicy(true);','''                mekOrigin=owner.blockPosition();
                var parking=WorkshopParking.find(level,owner,body,mekOrigin,false);
                WorkshopParking.seat(level,owner,body,mekOrigin,parking,false);
                mekRoom=MekSidesCases.stage(level,owner,body);
                heatRoom=MekHeatCases.stageCombined(level,owner,body,mekOrigin.offset(2,0,-1),
                         mekOrigin.offset(-2,0,1),mekOrigin.offset(1,0,2));
                layoutRoom=LayoutCases.stage(level,owner,body);
                aeRoom=Ae2EdgeCases.stage(level,owner,body);
                sourceRoom=ArsSourceCases.stage(level,owner,body,mekOrigin);
                writePolicy(CASES.getFirst());''')
    s=cut(s,'            if (next.denied && !revoked) {','            var p = next.prepare.run(level, body);','''            if(staged!=done){
                staged=done;
                serverStep=Step.POLICY;
                // Rotate only the scoped layout/AE2/compatibility epochs. Keep the exact compatibility
                // stations when toggling enabled=false; both mods see the same single revocation.
                if(!sharedScope(next)||done==0||!sharedScope(CASES.get(done-1))||next.denied!=CASES.get(done-1).denied)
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
            if(next.id.startsWith("ars_source_")){
                serverStep=Step.STABILIZE;
                if(!ArsSourceCases.settle(sourceRoom,level,owner,body))return;
            }
            serverStep=Step.ARM;
''')
    s=one(s,'private void writePolicy(boolean enabled) throws Exception {','''private void writePolicy(Case chosenPolicy) throws Exception {
        var plots=chosenPolicy.id.startsWith("layout_")?LayoutCases.plots(layoutRoom):
                chosenPolicy.id.equals("ae2_linked")?Ae2EdgeCases.plots(aeRoom,Ae2EdgeCases.Case.LINKED):List.of();
        var sites=chosenPolicy.id.startsWith("layout_")?LayoutCases.sites(layoutRoom):
                chosenPolicy.id.equals("ae2_linked")?Ae2EdgeCases.sites(aeRoom):
                java.util.stream.Stream.concat(java.util.stream.Stream.concat(MekSidesCases.policySites(mekRoom).stream(),
                        MekHeatCases.policySites(heatRoom).stream()),ArsSourceCases.sites(sourceRoom).stream()).toList();''')
    s=one(s,'"enabled", enabled,','"enabled", !chosenPolicy.denied,')
    s=one(s,'    private boolean policyWritten;','    private boolean policyWritten;\n    private String previousPolicy;')
    s=one(s,'        else {\n            var next = policy.resolveSibling(','''        else {
            try(var in=Files.newInputStream(policy,java.nio.file.LinkOption.NOFOLLOW_LINKS)){
                var old=in.readNBytes(8193);
                WorkshopPolicyProof.check(previousPolicy,data,new String(old,StandardCharsets.UTF_8),revoked,chosenPolicy.denied);
            }
            var next = policy.resolveSibling(''')
    s=one(s,'            Files.move(next, policy, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);\n        }',
          '            Files.move(next, policy, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);\n        }\n        previousPolicy=data;')
    s=one(s,'                    record("revoked",Map.of("tick",tick));',
          '                    record("revoked",Map.of("tick",tick,"scope_unchanged",true));')
    s=one(s,'"sites", List.of(), "radius", 6, "bag_ledger_enabled", true',
          '"sites", sites, "radius", 10, "layout_preview_plots", plots')
    s=one(s,'        if (enabled) Files.writeString(policy, data, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);',
          '''        if(!policyWritten){
            Files.writeString(policy,data,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            policyWritten=true;
        }''')
    s=one(s,'''record("saved", Map.of("cases", done, "all_same_world", true, "body", binding.body.toString(),
                        "owner", ownerId.toString(), "slots", mainSlots, "zero_model", true));''','''record("saved", Map.ofEntries(
                        Map.entry("cases",done),Map.entry("all_same_world",true),Map.entry("body",binding.body.toString()),
                        Map.entry("owner",ownerId.toString()),Map.entry("slots",mainSlots),Map.entry("zero_model",true),
                        Map.entry("layout_scene",LayoutCases.save(layoutRoom,level)),
                        Map.entry("ae2_scene",Ae2EdgeCases.save(aeRoom,level)),
                        Map.entry("mek_scene",MekSidesCases.saveRows(mekRoom,level,body)),
                        Map.entry("heat_scene",MekHeatCases.saveRows(heatRoom,level,body)),
                        Map.entry("ars_scene",ArsSourceCases.save(sourceRoom,level))));''')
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
    ars=HERE.parent/"ars-source-storage"
    outputs["resources/craftai/wave/ars_source_one_world.lua"]=(ars/"single-world.lua").read_text()
    outputs["ars-source-closeout.py"]=(ars/"closeout.py").read_text()
    outputs["test-ars-source-closeout.py"]=(ars/"test-closeout.py").read_text()
    for source in (HERE,heat,ars):
        for path in sorted((source/"src").rglob("*.java")):
            relative=path.relative_to(source).as_posix()
            require(relative not in outputs,"witness_class_collision")
            outputs[relative]=path.read_text()
    forge=HERE.parent/"skillforge-268"
    spec=importlib.util.spec_from_file_location("workshop_skillforge_overlay",forge/"assemble.py")
    mod=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    outputs=mod.overlay_outputs(outputs)
    for name,value in outputs.items():emit(out/name,value)
    witness=out/WITNESS
    p=subprocess.run([sys.executable,"-B",str(out/"build-witness.py"),str(a.inputs),str(witness),
          *[str(a.mods/name) for name,_,_ in pins]],env=dict(os.environ,CRAFTAI_SKILLFORGE_PRODUCT=str(a.product)),capture_output=True,text=True,check=False)
    if p.returncode:
        emit(out/"compile-private.log",p.stdout+p.stderr)
        raise ValueError("compile")
    require(sha(witness)==WITNESS_SHA,"witness_digest")
    subprocess.run(["java","-cp",str(witness),"craftai.wave.ae2.Ae2Diagnostics"],check=True)
    subprocess.run(["java","-cp",str(witness),"craftai.wave.ParkingProof"],check=True)
    subprocess.run([sys.executable,"-B",str(out/"test-closeout.py")],check=True)
    subprocess.run([sys.executable,"-B",str(out/"test-heat-closeout.py")],check=True)
    subprocess.run([sys.executable,"-B",str(out/"test-ars-source-closeout.py")],check=True)
    subprocess.run([sys.executable,"-B",str(forge/"test_closeout.py")],check=True)
    libs=[a.inputs/path for _,path in (line.split("  ",1) for line in (ROOT/"dependencies.sha256").read_text().splitlines())]
    classes=out/"offline-classes";classes.mkdir()
    sdk=classes/"numen-sdk.jar"
    with ZipFile(a.inputs/"game/mods"/MINEAI) as z:
        sdk.write_bytes(z.read("META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"))
    require(sha(sdk)=="bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e","offline_nested_sdk")
    cp=os.pathsep.join(str(path) for path in (classes,witness,a.product,sdk,*libs,*[a.mods/n for n,_,_ in pins]))
    subprocess.run(["java","-Xmx384m","-m","jdk.compiler/com.sun.tools.javac.Main","-proc:none","-source","21","-target","21",
                    "-encoding","UTF-8","-cp",cp,"-d",str(classes),str(forge/"test/craftai/wave/skillforge/ProtocolSmoke.java"),
                    str(heat/"test/craftai/wave/mekheat/WitnessWireControls.java"),
                    str(ars/"test/craftai/wave/arssource/ArsFixtureHotbarControls.java")],check=True)
    subprocess.run(["java","-Xmx256m","-ea","-cp",cp,"craftai.wave.skillforge.ProtocolSmoke"],check=True)
    subprocess.run(["java","-Xmx256m","-cp",cp,"craftai.wave.WorkshopPolicyProof"],check=True)
    subprocess.run(["java","-Xmx256m","-cp",cp,"craftai.wave.mekheat.WitnessWireControls"],check=True)
    subprocess.run(["java","-Xmx256m","-cp",cp,"craftai.wave.arssource.ArsFixtureHotbarControls"],check=True)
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
