#!/usr/bin/env python3
"""Stage one shared singleplayer Mekanism witness; compile only, never launch here."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys

HERE=Path(__file__).resolve().parent
CORE="src/craftai/wave/SharedFixture.java"
CASES="src/craftai/wave/meksides/MekSidesCases.java"
RELEASE=json.loads((HERE/"profile-lock.json").read_text())
MODE="mek_sides_readonly"
GATE="mek-sides-shared-explicit"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"
PRODUCT="worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
WITNESS="craftai-wave-shared-witness.jar"
BASE=("build-witness.py","check-staged-mods.py","verify-shared.py","read_native.py","run-private.sh",
      "dependencies.sha256","resources/META-INF/neoforge.mods.toml",CORE,
      "launch-adapter.sh","summarize-startup.py")


def require(ok,reason):
    if not ok: raise ValueError(reason)


def replace(s,old,new):
    require(s.count(old)==1,"shared_profile_shape")
    return s.replace(old,new)


def segment(s,start,end,new):
    i=s.index(start);j=s.index(end,i)
    require(s.count(start)==1,"shared_profile_shape")
    return s[:i]+new+s[j:]


def sha(path):
    with path.open("rb") as data: return hashlib.file_digest(data,"sha256").hexdigest()


def render_core(s):
    s=replace(s,"import craftai.wave.ars.ArsApparatusCases;\nimport craftai.wave.occultism.OccultismRitualCases;",
              "import craftai.wave.meksides.MekSidesCases;")
    s=replace(s,'ars_occultism_readonly',MODE)
    s=segment(s,'    private static Case ars(','    private volatile Binding',"""    private MekSidesCases.Room mekRoom;
    private Case mekanism(MekSidesCases.Case target) {
        return new Case(target.id(), target.denied(), (level, body) -> {
            var ticket = MekSidesCases.prepare(mekRoom, target, level, body);
            return new Program(() -> MekSidesCases.call(ticket), receiver -> MekSidesCases.sink(ticket,
                    receipt -> receiver.accept((verifyLevel, verifyBody) ->
                            MekSidesCases.verify(ticket, verifyLevel, verifyBody, receipt))));
        });
    }

    private final List<Case> CASES = List.of(
            mekanism(MekSidesCases.Case.ENRICH), mekanism(MekSidesCases.Case.SEPARATOR),
            mekanism(MekSidesCases.Case.DISABLED_TOP), mekanism(MekSidesCases.Case.TANK),
            mekanism(MekSidesCases.Case.DENIED));

""")
    s=replace(s,'List.of("ars_nouveau", "occultism", "curios", "geckolib", "modonomicon", "smartbrainlib")','List.of("mekanism")')
    s=replace(s,"                writePolicy(true);",
              "                mekRoom = MekSidesCases.stage(level, owner, body);\n                writePolicy(true);")
    s=replace(s,'"sites", List.of(), "radius", 6', '"sites", MekSidesCases.policySites(mekRoom), "radius", 6')
    s=replace(s,'"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true));',
              '"owner", ownerId.toString(), "slots", mainSlots, "zero_model", true,\n'
              '                        "native_sites", MekSidesCases.saveRows(mekRoom,level,body)));')
    return s


def render_build(s):
    s=replace(s,'len(args) == 8, "usage_EXPECT_INPUTS_OUT_ARS_CURIOS_GECKOLIB_OCCULTISM_MODONOMICON_SMARTBRAINLIB"',
              'len(args) == 3, "usage_EXPECT_INPUTS_OUT_MEKANISM"')
    s=replace(s,"len(pins)==6 and len(set(mods))==6","len(pins)==1 and len(set(mods))==1")
    return replace(s,"and six upstream mods","and one original Mekanism mod")


def render_verifier(s):
    s=replace(s,"from read_native import nbt, not_locked","from read_native import nbt, not_locked\nfrom region_check import verify_mek_regions")
    s=segment(s,"CASES = (","KEY = re.compile(",'''CASES = (
    ("mek_sides_enrich", "observed", (6,5)),
    ("mek_sides_separator", "observed", (6,5)),
    ("mek_sides_disabled_top", "observed", (6,5)),
    ("mek_sides_tank", "unsupported_machine", (0,0)),
    ("mek_sides_denied", "unavailable", (0,0)),
)
AUTHORIZED = len(CASES)-1
EVENTS = ["launch","summoned",*(["verified"]*AUTHORIZED),"revoked","verified","saved"]
''')
    s=replace(s,'suite="ars_occultism_readonly"',f'suite="{MODE}"')
    s=segment(s,'        got = ((','        need(got==expected,',
              '''        got = r["faces"],r["channels"]
        need(r["originalUnchanged"] is True and all(type(n) is int for n in got),"mek_wrong_read_evidence")
''')
    s=replace(s,'    need(json.loads(policy.read_text(),object_pairs_hook=strict)=={',
              '''    cfg=json.loads(policy.read_text(),object_pairs_hook=strict)
    sites=cfg.get("sites")
    need(cfg=={''')
    s=replace(s,'"companions":[str(body)],"sites":[],"radius":6,"bag_ledger_enabled":True}',
              '"companions":[str(body)],"sites":sites,"radius":6,"bag_ledger_enabled":True}')
    s=replace(s,'    need(not_locked(world/"session.lock"),"world_lock_changed")',
              '    verify_mek_regions(world,last["native_sites"],sites)\n'
              '    need(not_locked(world/"session.lock"),"world_lock_changed")')
    return s


def render_reader(s):
    return replace(s,'    stream = io.BytesIO(raw)',
                   '    return nbt_data(raw)\n\n\ndef nbt_data(raw):\n'
                   '    need(len(raw) <= LIMIT, "native save too large")\n    stream = io.BytesIO(raw)')


def write(path,s,exec=False):
    path.parent.mkdir(exist_ok=True,parents=True)
    with path.open("x") as output: output.write(s)
    if exec:path.chmod(0o700)


def stage(args):
    require(not args.output.exists() and not args.output.is_symlink(),"not_fresh_output")
    locked=RELEASE["shared_sources"]
    require(set(locked)==set(BASE),"invalid_source_lock")
    base={}
    for name in BASE:
        file=args.shared/name
        require(not file.is_symlink() and sha(file)==locked[name],"shared_source_digest")
        base[name]=file.read_text()
    pin=RELEASE["modus"]
    require(args.mek.name==pin["name"] and sha(args.mek)==pin["sha256"],"mek_artifact_digest")
    require(args.product.name==PRODUCT and sha(args.product)==RELEASE["product_sha256"],"product_digest")
    out=args.output
    outputs={
        CORE:render_core(base[CORE]),
        "build-witness.py":render_build(base["build-witness.py"]),
        "verify-shared.py":render_verifier(base["verify-shared.py"]),
        "read_native.py":render_reader(base["read_native.py"]),
        "run-private.sh":replace(replace(base["run-private.sh"],"ars-occultism-shared-explicit",GATE),"ars_occultism_readonly",MODE),
        "check-staged-mods.py":replace(replace(replace(base["check-staged-mods.py"],
                "len(need)==9","len(need)==4"),"len(staged)==9","len(staged)==4"),"shared_stage_exact_nine_mods","shared_stage_exact_four_mods"),
        "launch-adapter.sh":replace(base["launch-adapter.sh"],"qa/wave1-magic-shared-live","qa/mekanism-common-sides-live"),
        "summarize-startup.py":segment(base["summarize-startup.py"],"|ars_stock","\\s*$",
            "|mek_sides_enrich|mek_sides_separator|mek_sides_disabled_top|mek_sides_tank|mek_sides_denied)"),
        "dependencies.sha256":base["dependencies.sha256"],
        "resources/META-INF/neoforge.mods.toml":base["resources/META-INF/neoforge.mods.toml"],
        CASES:(HERE/CASES).read_text(),
        "region_check.py":(HERE/"region_check.py").read_text(),
        "mod-inputs.tsv":"mekanism\t"+pin["sha256"]+"\n",
    }
    out.mkdir(mode=0o700)
    for name,text in outputs.items():write(out/name,text,name.endswith(".sh"))
    mods=out/"game/mods"
    mods.mkdir(parents=True,mode=0o700)
    p=args.inputs/"game/mods"/MINEAI
    for source in (args.mek,args.product,p):shutil.copyfile(source,mods/source.name)
    build=subprocess.run([sys.executable,"-B",str(out/"build-witness.py"),str(args.inputs),str(mods/WITNESS),str(args.mek)],
                         capture_output=True,text=True)
    require(build.returncode==0,"mek_witness_compile")
    require(sha(mods/WITNESS)==RELEASE["witness_sha256"],"witness_digest")
    print("PASS mek_shared_profile_staged_without_game")
    print("witness_sha256="+sha(mods/WITNESS))
    print("product_sha256="+sha(mods/PRODUCT))


def main():
    parser=argparse.ArgumentParser()
    for name in ("shared","inputs","mek","product","output"):parser.add_argument("--"+name,type=lambda p:Path(p).absolute(),required=True)
    try: stage(parser.parse_args())
    except (ValueError,KeyError,TypeError,OSError):
        print("FAIL mek_sides_profile_stage",file=sys.stderr)
        return 1
    return 0


if __name__=="__main__": raise SystemExit(main())
