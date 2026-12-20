#!/usr/bin/env python3
"""Reuse the exact shared client witness skeleton; stage and compile only, no launcher invocation."""
from argparse import ArgumentParser
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys

HERE=Path(__file__).resolve().parent
CORE="src/craftai/wave/SharedFixture.java"
CASE="src/craftai/wave/ae2/Ae2EdgeCases.java"
MODE="ae2_edge_readonly"
PRODUCT="worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
PRODUCT_SHA="464cf254ddbeafae63d2538dc70cabd287ea2e6bf4681b2fa1ac7d9b5debbf31"
WITNESS="craftai-wave-shared-witness.jar"
WITNESS_SHA="644a305c688d2e46d7ad6c324374ac029c978d7788e62e486e803374f43b4ff2"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"

def require(ok,why):
    if not ok:raise ValueError(why)
def sha(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def one(s,a,b):
    require(s.count(a)==1,"shared_template_shape")
    return s.replace(a,b,1)
def cut(s,a,b,n):
    require(s.count(a)==1 and s.count(b)==1,"shared_template_section")
    i=s.index(a);j=s.index(b,i)
    return s[:i]+n+s[j:]

def host(s):
    s=one(s,"import craftai.wave.ars.ArsApparatusCases;\nimport craftai.wave.occultism.OccultismRitualCases;","import craftai.wave.ae2.Ae2EdgeCases;")
    s=one(s,'ars_occultism_readonly',MODE)
    s=one(s,'List.of("ars_nouveau", "occultism", "curios", "geckolib", "modonomicon", "smartbrainlib")','List.of("ae2", "guideme")')
    s=one(s,'                var saves = game.resolve("saves");',
          '                need(!Files.exists(game.resolve("servers.dat"),java.nio.file.LinkOption.NOFOLLOW_LINKS),"not_blank_profile");\n'
          '                var saves = game.resolve("saves");')
    s=cut(s,'    private static Case ars(','    private volatile Binding','''    private Ae2EdgeCases.Room aeRoom;
    private int stagedCase=-1;
    private long settleTick,settleLimit;
    private boolean policyWritten;
    private Case edge(Ae2EdgeCases.Case chosen){
        return new Case(chosen.id(),chosen.denied(),(level,body)->{
            var ticket=Ae2EdgeCases.prepare(aeRoom,chosen,level,body);
            return new Program(()->Ae2EdgeCases.call(ticket),sink->Ae2EdgeCases.sink(ticket,
                    receipt->sink.accept((v,b)->Ae2EdgeCases.verify(ticket,v,b,receipt))));
        });
    }
    private final List<Case> CASES=java.util.Arrays.stream(Ae2EdgeCases.Case.values()).map(this::edge).toList();

''')
    s=one(s,'                writePolicy(true);','                aeRoom=Ae2EdgeCases.stage(level,owner,body);\n'
          '                writePolicy(Ae2EdgeCases.Case.LINKED);')
    s=one(s,'"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true));',
           '"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true,\n'
           '                        "ae2_scene", Ae2EdgeCases.save(aeRoom,level)));')
    s=cut(s,'            if (next.denied && !revoked) {','            var p = next.prepare.run(level, body);','''            var chosen=Ae2EdgeCases.Case.values()[done];
            if(stagedCase!=done){
                stagedCase=done;
                Ae2EdgeCases.select(aeRoom,chosen,level,owner,body);
                writePolicy(chosen);
                if(next.denied && !revoked){
                    revoked=true;
                    record("revoked",Map.of("tick",tick));
                }
                settleTick=tick;
                settleLimit=System.nanoTime()+60_000_000_000L;
            }
            need(next.denied==revoked && sameInventory(),"case_policy_gate");
            if(!Ae2EdgeCases.ready(aeRoom,level,chosen)){
                need(tick-settleTick<900 && System.nanoTime()<settleLimit,"ae2_native_never_settled");
                return;
            }
''')
    s=one(s,'private void writePolicy(boolean enabled)', 'private void writePolicy(Ae2EdgeCases.Case current)')
    s=one(s,'"enabled", enabled,','"enabled", !current.denied(),')
    s=one(s,'"sites", List.of(), "radius", 6, "bag_ledger_enabled", true',
          '"sites", Ae2EdgeCases.sites(aeRoom), "radius", 10, "layout_preview_plots", Ae2EdgeCases.plots(aeRoom,current)')
    s=one(s,'        if (enabled) Files.writeString(policy, data, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);',
          '''        if(!policyWritten){
            Files.writeString(policy,data,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            policyWritten=true;
        }''')
    return s

def verifier(s):
    s=one(s,"from read_native import nbt, not_locked","from read_native import nbt, not_locked\nfrom ae2_native import verify_ae2")
    s=cut(s,'CASES = (','KEY = re.compile(','''CASES = (
    ("ae2_linked","observed",("connected","node_headroom",1,"local_cable_only",True,"CONTROLLER_ONLINE")),
    ("ae2_color_cut","observed",("no_native_edge","unknown",-1,"no_native_edge_on_selected_side",False,"CONTROLLER_ONLINE")),
    ("ae2_ad_hoc","observed",("connected","unknown",-1,"ad_hoc_budget_shared",True,"NO_CONTROLLER")),
    ("ae2_protected","unknown",("unknown","unknown",-1,"facing_cell_unobserved",True,"NO_CONTROLLER")),
    ("ae2_unapproved","unknown",("unknown","unknown",-1,"facing_cell_unobserved",True,"NO_CONTROLLER")),
    ("ae2_denied","unavailable",("unknown","unknown",-1,"scope_unavailable",True,"NO_CONTROLLER")),
)
AUTHORIZED=len(CASES)-1
EVENTS=["launch","summoned",*(["verified"]*AUTHORIZED),"revoked","verified","saved"]
''')
    s=one(s,'suite="ars_occultism_readonly"','suite="ae2_edge_readonly"')
    s=cut(s,'        got = ((','        need(got==expected,','''        seen=r["observationTick"]
        need(r["worldUnchanged"] is True and type(seen) is int and
             (t<=seen<=u if status=="observed" else seen==-1),"ae2_runtime_observation")
        got=(r["connection"],r["nodeHint"],r["channels"],r["reason"],r["nativeEdge"],r["nativeController"])
        need(type(got[2]) is int and type(got[4]) is bool,"ae2_proof_types")
''')
    s=one(s,'    need(json.loads(policy.read_text(),object_pairs_hook=strict)=={',
          '''    cfg=json.loads(policy.read_text(),object_pairs_hook=strict)
    sites,plots=cfg.get("sites"),cfg.get("layout_preview_plots")
    need(cfg=={''')
    s=one(s,'"companions":[str(body)],"sites":[],"radius":6,"bag_ledger_enabled":True}',
          '"companions":[str(body)],"sites":sites,"layout_preview_plots":plots,"radius":10}')
    s=one(s,'    need(not_locked(world/"session.lock"),"world_lock_changed")',
          '    verify_ae2(world,last["ae2_scene"],sites,plots)\n    need(not_locked(world/"session.lock"),"world_lock_changed")')
    return s

def source_read(s):
    return one(s,'    stream = io.BytesIO(raw)','    return nbt_data(raw)\n\n\ndef nbt_data(raw):\n'
              '    need(len(raw) <= LIMIT, "native save too large")\n    stream = io.BytesIO(raw)')

def emit(p,s):
    p.parent.mkdir(parents=True,exist_ok=True)
    with p.open("x",encoding="utf8") as f:f.write(s)
    if p.suffix==".sh":p.chmod(0o700)

def materialize(a):
    src={}
    for row in (HERE/"shared-source.sha256").read_text().splitlines():
        expected,name=row.split("  ",1);p=a.shared/name
        require(p.is_file() and not p.is_symlink() and sha(p)==expected,"public_fixture_source_digest")
        src[name]=p.read_text()
    pins=[x.split("\t") for x in (HERE/"official-mods.tsv").read_text().splitlines()]
    require(len(pins)==2,"native_mods_count")
    for file,expected,url in pins:
        mod=a.mods/file
        require(mod.is_file() and not mod.is_symlink() and sha(mod)==expected,"native_mod_digest")
    require(a.product.is_file() and not a.product.is_symlink() and a.product.name==PRODUCT
            and sha(a.product)==PRODUCT_SHA,"product_digest")
    require(not a.output.exists() and not a.output.is_symlink(),"not_fresh_output")
    a.output.mkdir(mode=0o700);out=a.output
    build=one(one(src["build-witness.py"],'len(args) == 8, "usage_EXPECT_INPUTS_OUT_ARS_CURIOS_GECKOLIB_OCCULTISM_MODONOMICON_SMARTBRAINLIB"',
                  'len(args)==4,"usage_EXPECT_INPUTS_OUT_AE2_GUIDEME"'),'len(pins)==6 and len(set(mods))==6','len(pins)==2 and len(set(mods))==2')
    build=one(build,'and six upstream mods','and two exact AE2 runtime mods')
    outputs={
        CORE:host(src[CORE]),CASE:(HERE/CASE).read_text(),
        "build-witness.py":build,"verify-shared.py":verifier(src["verify-shared.py"]),
        "read_native.py":source_read(src["read_native.py"]),
        "dependencies.sha256":src["dependencies.sha256"],
        "resources/META-INF/neoforge.mods.toml":one(src["resources/META-INF/neoforge.mods.toml"],
            "CraftAI Two-Adapter Shared Lua Witness","CraftAI AE2 Local Side Witness"),
        "layout_native.py":(HERE.parent/"layout-preview-live/layout_native.py").read_text(),
        "ae2_native.py":(HERE/"ae2_native.py").read_text(),
        "test-closeout.py":(HERE/"test-closeout.py").read_text(),
        "check-staged-mods.py":one(one(one(src["check-staged-mods.py"],"len(need)==9","len(need)==5"),"len(staged)==9","len(staged)==5"),
                                   "shared_stage_exact_nine_mods","ae2_stage_exact_five_mods"),
        "mod-inputs.tsv":"".join(f"{f}\t{h}\n" for f,h,_ in pins),
        "run-private.sh":(HERE/"run-private.sh").read_text(),
    }
    for name,text in outputs.items():emit(out/name,text)
    witness=out/WITNESS
    p=subprocess.run([sys.executable,"-B",str(out/"build-witness.py"),str(a.inputs),str(witness),*[str(a.mods/f) for f,_,_ in pins]],
                     capture_output=True,text=True,check=False)
    if p.returncode!=0:
        emit(out/"compile-private.log",p.stdout+p.stderr)
        raise ValueError("witness_compile")
    require(sha(witness)==WITNESS_SHA,"witness_jar_digest")
    subprocess.run([sys.executable,"-B",str(out/"test-closeout.py")],check=True)
    if a.stage_runtime:
        mods=out/"game/mods";mods.mkdir(parents=True,mode=0o700)
        for f in [a.inputs/"game/mods"/MINEAI,a.product,witness,*[a.mods/f for f,_,_ in pins]]:
            shutil.copyfile(f,mods/f.name)
    print("PASS source_only_ae2_witness")
    print("witness_sha256="+sha(witness))
    print("product_sha256="+sha(a.product))
    print("no_game_started=true")

def main():
    p=ArgumentParser()
    for arg in ("shared","inputs","product","mods","output"):p.add_argument("--"+arg,type=lambda x:Path(x).absolute(),required=True)
    p.add_argument("--stage-runtime",action="store_true")
    try:materialize(p.parse_args())
    except (ValueError,KeyError,TypeError,IndexError,OSError,subprocess.CalledProcessError):
        print("FAIL ae2_fixture_materialize",file=sys.stderr);return 1
    return 0
if __name__=="__main__":raise SystemExit(main())
