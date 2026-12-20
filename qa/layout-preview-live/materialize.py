#!/usr/bin/env python3
"""Render the already-proven shared client fixture for a new no-production layout witness. Compile only."""
from argparse import ArgumentParser
import hashlib
from pathlib import Path
import re
import shutil
import subprocess
import sys

HERE=Path(__file__).resolve().parent
MODE="layout_preview_readonly"
GATE="layout-preview-shared-explicit"
CORE="src/craftai/wave/SharedFixture.java"
CASES="src/craftai/wave/layout/LayoutCases.java"
PRODUCT="worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
PRODUCT_SHA="385d489bd0a5ac8cd9d8158136b4a93a12e49c6d4dde8483d7e78f24fd35b9c8"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"
WITNESS="craftai-wave-shared-witness.jar"
WITNESS_SHA="31b3dde0e5b7eccc49cc8e1dee8a5870e0d485d8426ba93985a3daf8ad60d5a8"

def need(ok,name):
    if not ok: raise ValueError(name)

def digest(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def one(text,before,after):
    need(text.count(before)==1,"baseline_render_shape")
    return text.replace(before,after,1)

def section(text,start,end,new):
    need(text.count(start)==1 and text.count(end)==1,"baseline_render_section")
    lo=text.index(start);hi=text.index(end,lo)
    return text[:lo]+new+text[hi:]

def render_host(s):
    s=one(s,"import craftai.wave.ars.ArsApparatusCases;\nimport craftai.wave.occultism.OccultismRitualCases;","import craftai.wave.layout.LayoutCases;")
    s=one(s,'"ars_occultism_readonly"','"'+MODE+'"')
    s=one(s,'List.of("ars_nouveau", "occultism", "curios", "geckolib", "modonomicon", "smartbrainlib")',
          'List.of("powah", "ars_nouveau", "curios", "geckolib", "guideme")')
    s=section(s,'    private static Case ars(','    private volatile Binding','''    private LayoutCases.Room room;

    private Case layout(LayoutCases.Case target){
        return new Case(target.id(),target.denied(),(level,body)-> {
            var ticket=LayoutCases.prepare(room,target,level,body);
            return new Program(()->LayoutCases.call(ticket), receiver->LayoutCases.sink(ticket,
                    receipt->receiver.accept((verifyLevel,verifyBody)->LayoutCases.verify(ticket,verifyLevel,verifyBody,receipt))));
        });
    }

    private final List<Case> CASES=List.of(layout(LayoutCases.Case.POWAH),layout(LayoutCases.Case.ARS),
            layout(LayoutCases.Case.BLOCKED),layout(LayoutCases.Case.DENIED));

''')
    s=one(s,'                writePolicy(true);','                room=LayoutCases.stage(level,owner,body);\n                writePolicy(true);')
    s=one(s,'"sites", List.of(), "radius", 6, "bag_ledger_enabled", true',
          '"sites", LayoutCases.sites(room), "layout_preview_plots", LayoutCases.plots(room), "radius", 10')
    s=one(s,'"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true));',
          '"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true,\n'
          '                        "layout_scene", LayoutCases.save(room,level)));')
    s=one(s,'                var saves = game.resolve("saves");',
          '                need(!Files.exists(game.resolve("servers.dat"),java.nio.file.LinkOption.NOFOLLOW_LINKS),"not_blank_profile");\n'
          '                var saves = game.resolve("saves");')
    return s

def render_build(s):
    s=section(s,"    need(len(args) == 8,","    base = base.resolve(",
            '''    need(len(args)==2,"usage_EXPECT_INPUTS_OUT")
    base,output=map(Path,args)
    mods=[]
''')
    return one(s,"and six upstream mods","without runtime mods")

def render_read(s):
    return one(s,'    stream = io.BytesIO(raw)','    return nbt_data(raw)\n\n\ndef nbt_data(raw):\n'
          '    need(len(raw) <= LIMIT, "native save too large")\n    stream = io.BytesIO(raw)')

def render_verifier(s):
    s=one(s,"from read_native import nbt, not_locked","from read_native import nbt, not_locked\nfrom layout_native import verify_scene")
    s=section(s,"CASES = (","KEY = re.compile(",'''CASES = (
    ("layout_powah","preview",("blueprint_only","blueprint_only")),
    ("layout_ars","preview",("blueprint_only","blueprint_only")),
    ("layout_blocked","preview",("cannot_place","blueprint_only")),
    ("layout_denied","unavailable",("","")),
)
AUTHORIZED = len(CASES)-1
EVENTS = ["launch","summoned",*(["verified"]*AUTHORIZED),"revoked","verified","saved"]
''')
    s=one(s,'suite="ars_occultism_readonly"','suite="'+MODE+'"')
    s=section(s,'        got = ((','        need(got==expected,','''        got=r["left"],r["right"]
        seen=r["observationTick"]
        need(r["worldUnchanged"] is True and type(seen) is int and
             ((seen==-1) if i>=AUTHORIZED else t<=seen<=u),"layout_runtime_observation")
''')
    s=one(s,'    need(json.loads(policy.read_text(),object_pairs_hook=strict)=={',
          '''    cfg=json.loads(policy.read_text(),object_pairs_hook=strict)
    sites=cfg.get("sites")
    plots=cfg.get("layout_preview_plots")
    need(cfg=={''')
    s=one(s,'"companions":[str(body)],"sites":[],"radius":6,"bag_ledger_enabled":True}',
          '"companions":[str(body)],"sites":sites,"layout_preview_plots":plots,"radius":10}')
    s=one(s,'    need(not_locked(world/"session.lock"),"world_lock_changed")',
          '    verify_scene(world,last["layout_scene"],sites,plots)\n    need(not_locked(world/"session.lock"),"world_lock_changed")')
    return s

def render_runner(s):
    s=one(one(s,"ars-occultism-shared-explicit",GATE),"ars_occultism_readonly",MODE)
    return one(s,'game=$1 run=$2','test "${CRAFTAI_SHARED_PRODUCT_SHA:-}" = '+PRODUCT_SHA+'\n'
               'test "${CRAFTAI_SHARED_WITNESS_SHA:-}" = '+WITNESS_SHA+'\n'
               'game=$1 run=$2')

def emit(path,text):
    path.parent.mkdir(parents=True,exist_ok=True)
    with path.open("x",encoding="utf8") as f:f.write(text)
    if path.suffix==".sh":path.chmod(0o700)

def stage(args):
    sources={}
    for line in (HERE/"shared-source.sha256").read_text().splitlines():
        expected,name=line.split("  ",1)
        p=args.shared/name
        need(p.is_file() and not p.is_symlink() and digest(p)==expected,"wrong_shared_input")
        sources[name]=p.read_text()
    official=[tuple(s.split("\t")) for s in (HERE/"official-mods.tsv").read_text().splitlines()]
    need(len(official)==6 and len({k for k,_,_ in official})==6,"official_locks")
    need(args.product.name==PRODUCT and args.product.is_file() and not args.product.is_symlink()
         and digest(args.product)==PRODUCT_SHA,"wrong_product")
    if args.runtime_mods:
        for file,sha,url in official:
            p=args.runtime_mods/file
            need(re.fullmatch(r"[a-f0-9]{64}",sha) and p.is_file() and not p.is_symlink() and digest(p)==sha,"wrong_runtime_mod")
    need(not args.output.exists() and not args.output.is_symlink(),"output_not_fresh")
    args.output.mkdir(mode=0o700)
    out=args.output
    outputs={
        CORE:render_host(sources[CORE]),
        CASES:(HERE/CASES).read_text(),
        "build-witness.py":render_build(sources["build-witness.py"]),
        "verify-shared.py":render_verifier(sources["verify-shared.py"]),
        "read_native.py":render_read(sources["read_native.py"]),
        "layout_native.py":(HERE/"layout_native.py").read_text(),
        "test-closeout.py":(HERE/"test-closeout.py").read_text(),
        "check-staged-mods.py":sources["check-staged-mods.py"],
        "run-private.sh":render_runner(sources["run-private.sh"]),
        "dependencies.sha256":sources["dependencies.sha256"],
        "resources/META-INF/neoforge.mods.toml":one(sources["resources/META-INF/neoforge.mods.toml"],
                                                  "CraftAI Two-Adapter Shared Lua Witness","CraftAI Layout Preview Shared Lua Witness"),
        "mod-inputs.tsv":"".join(f"{name}\t{sha}\n" for name,sha,url in official),
        "official-mods.tsv":(HERE/"official-mods.tsv").read_text(),
    }
    for name,data in outputs.items():emit(out/name,data)
    witness=out/WITNESS
    # Only compilation; optional game profile population is inert and has no launcher.
    run=subprocess.run([sys.executable,"-B",str(out/"build-witness.py"),str(args.inputs),str(witness)],capture_output=True,text=True)
    if run.returncode!=0:
        emit(out/"compile-private.log",run.stdout+run.stderr)
        raise ValueError("layout_witness_compile")
    need(digest(witness)==WITNESS_SHA,"wrong_witness_binary")
    sub=subprocess.run([sys.executable,"-B",str(out/"test-closeout.py")],check=False)
    need(sub.returncode==0,"layout_closeout_controls")
    if args.runtime_mods:
        target=out/"game/mods"
        target.mkdir(mode=0o700,parents=True)
        for jar in [args.inputs/"game/mods"/MINEAI,args.product,witness,*[args.runtime_mods/k for k,_,_ in official]]:
            shutil.copyfile(jar,target/jar.name)
    print("PASS layout_shared_witness_staged_no_game")
    print("witness_sha256="+digest(witness))
    print("product_sha256="+digest(args.product))
    print("runtime_exact_stage="+str(bool(args.runtime_mods)).lower())

def main():
    p=ArgumentParser()
    for k in ("shared","inputs","product","output"):p.add_argument("--"+k,type=lambda x:Path(x).absolute(),required=True)
    p.add_argument("--runtime-mods",type=lambda x:Path(x).absolute())
    try:stage(p.parse_args())
    except (ValueError,KeyError,TypeError,IndexError,OSError): print("FAIL layout_preview_materialize",file=sys.stderr);return 1
    return 0
if __name__=="__main__":raise SystemExit(main())
