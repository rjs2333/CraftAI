#!/usr/bin/env python3
"""Source-only, first-push staging for the IF + Bees shared one-client fixture."""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PROFILE = ROOT / "qa/wave-2202/if-bees"
MAGIC = ROOT / "qa/wave1-magic-shared"
BASE_REF = "refs/heads/qa/wave1-magic-shared-live"
TECH_REF = "refs/heads/qa/wave1-tech-shared-live"
EXPLICIT = "explicit-wave1-tech-thin-v1"
RELEASE = json.loads((HERE / "release-lock.json").read_text())
SPEC = importlib.util.spec_from_file_location("if_bees_profile", PROFILE / "materialize.py")
M = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(M)
G = M.G
HEX40 = re.compile("[a-f0-9]{40}")
HEX64 = re.compile("[a-f0-9]{64}")
PRODUCT = "f27fabd71c34bed4b0c867e3eb8d7326d34392d5"
PRODUCT_SHA = "de1ce41d71b9d62d73b4275307c62a2f159ff10eb4203fc5ac0421849b0c9442"
ADDITIONS = frozenset({
    ".github/workflows/wave1-tech-shared.yml",
    "qa/wave1-tech-shared/README.zh-CN.md",
    "qa/wave1-tech-shared/stage-ci.py",
    "qa/wave1-tech-shared/release-lock.json",
    "qa/wave1-tech-shared/src/craftai/wave/industrial/IndustrialFluidLaserCases.java",
    "qa/wave1-tech-shared/src/craftai/wave/bees/ProductiveBeesHiveCases.java",
    *("qa/wave-2202/if-bees/" + n for n in (
        "IndustrialBeesCases.java", "PROFILE.zh-CN.md", "group.json", "materialize.py", "source-lock.json")),
})
BASE_FILES = frozenset((*M.BASE, "launch-adapter.sh", "run-ci.sh", "summarize-startup.py",
                        "src/craftai/wave/ReadonlyProbe.java"))
GAME_MODS = ("industrialforegoing","titanium","productivebees")


def read_json(path):
    with path.open("rb") as f:
        raw = f.read(262_145)
    M.need(len(raw) <= 262_144,"oversize_json")
    return json.loads(raw)


def git(*args):
    return subprocess.check_output(["git","-C",str(ROOT),*args],stderr=subprocess.DEVNULL,text=True).strip()


def gate():
    env = os.environ
    expected = {"GITHUB_ACTIONS":"true","GITHUB_REPOSITORY":"rjs2333/CraftAI","GITHUB_EVENT_NAME":"push",
                "GITHUB_RUN_ATTEMPT":"1","GITHUB_REF":TECH_REF,"CRAFTAI_WAVE_ONE_SHOT":EXPLICIT}
    M.need(all(env.get(key)==value for key,value in expected.items()),"wrong_ci_profile_gate")
    head = env.get("GITHUB_SHA","")
    M.need(HEX40.fullmatch(head) and git("rev-parse","HEAD")==head,"wrong_ci_checkout")
    event = read_json(Path(env["GITHUB_EVENT_PATH"]))
    M.need(event.get("created") is True and event.get("deleted") is False
           and event.get("before")=="0"*40 and event.get("after")==head and event.get("ref")==TECH_REF,
           "not_created_branch_event")
    M.need(git("rev-parse","HEAD^")==RELEASE["shared_parent"] and git("rev-parse","HEAD^^")==PRODUCT
           and git("rev-parse","HEAD^1^{tree}")==RELEASE["shared_tree"],
           "wrong_deploy_parents")
    changed = git("diff","--name-status","--no-renames","HEAD^","HEAD").splitlines()
    M.need(set(changed)=={"A\t"+path for path in ADDITIONS} and len(changed)==len(ADDITIONS),"wrong_deploy_paths")
    for name in ADDITIONS:
        record=git("ls-tree","-l","HEAD","--",name).split()
        M.need(len(record)==5 and record[0:2]==["100644","blob"] and record[4]==name
               and record[3].isdigit() and 0<int(record[3])<=100_000,"not_plain_reviewed_source")
    M.need(not git("status","--porcelain","--untracked-files=no"),"changed_deploy_checkout")
    print("PASS tech_first_push_exact_source_only")


def locked_shared():
    files = RELEASE["shared_sources"]
    M.need(set(files)==BASE_FILES and HEX40.fullmatch(RELEASE["shared_parent"])
           and RELEASE["merged_product_sha256"]==PRODUCT_SHA
           and HEX64.fullmatch(RELEASE["witness_sha256"]),"bad_release_lock")
    for name,digest in files.items():
        p = MAGIC/name
        M.need(p.is_file() and not p.is_symlink() and HEX64.fullmatch(digest) and M.sha(p)==digest,
               "shared_source_digest")
    return {n:(MAGIC/n).read_text() for n in BASE_FILES}


def render_diagnostics(text):
    roster = "|".join(["startup","world","bind","save"]+[r[2] for r in G["cases"]])
    return M.slice_between(text," (startup|world|bind|save|",r"\s*$",f" ({roster})")


def render_ci(text):
    # Reuse the official/Mojang/NeoForge preparation and single-launch implementation from
    # the exact common commit. Only the profile, branch, counts and pins differ.
    text = text.replace(BASE_REF,TECH_REF)
    text = M.replace(text,"explicit-wave1-magic-thin-v1",EXPLICIT)
    text = M.slice_between(text,"root=$(cd ","cd \"$root\"",
        'root=$(git rev-parse --show-toplevel)\nqa="${CRAFTAI_TECH_STAGE:?}"\n'
        'test "$(realpath -- "$qa")" = "$qa"\n')
    text = M.replace(text,f'test "$(git rev-parse HEAD^)" = {PRODUCT}',
                     f'test "$(git rev-parse HEAD^)" = {RELEASE["shared_parent"]}\n'
                     f'test "$(git rev-parse HEAD^^)" = {PRODUCT}')
    text = M.slice_between(text,'git diff --name-status HEAD^ HEAD | awk', 'cmp dependencies.sha256 ',
        'python3 -B "$root/qa/wave1-tech-shared/stage-ci.py" --verify-only\n')
    text = M.replace(text,'craftai-wave1-magic.XXXXXXXX','craftai-wave1-tech.XXXXXXXX')
    text = M.replace(text,'-eq 6 && test "${#urls[@]}" -eq 6','-eq 3 && test "${#urls[@]}" -eq 3')
    text = M.slice_between(text, '  if [[ "$name" == GeckoLib ]]; then', '  mod="$game/mods/$file"',
        '  [[ "$url" =~ ^https://mediafilez\\.forgecdn\\.net/files/[0-9]{4,5}/[0-9]{3}/[A-Za-z0-9._+-]+\\.jar$'
        ' && "${url##*/}" == "$file" ]]\n')
    text = M.replace(text,'six_exact_official_magic_mods','three_exact_official_tech_mods')
    text = M.replace(text,'ars-occultism-shared-explicit',G["approval"])
    text,count = re.subn(r'(test "\$CRAFTAI_SHARED_WITNESS_SHA" = )[a-f0-9]{64}',r'\g<1>'+RELEASE["witness_sha256"],text)
    M.need(count==1,"wrong_witness_gate")
    return text


def stage(out):
    M.validate_group()
    M.need(not out.exists() and not out.is_symlink(),"nonempty_stage")
    source = locked_shared()
    pin = json.loads((PROFILE/"source-lock.json").read_text())["case_modules"]
    witness = {
        "industrial": HERE/M.MODULES["industrial"][0],
        "bees": HERE/M.MODULES["bees"][0],
        "probe": MAGIC/M.MODULES["probe"][0],
    }
    M.need(all(M.sha(path)==pin[lane]["sha256"] and not path.is_symlink() for lane,path in witness.items()),
           "witness_source_digest")
    M.need(tuple(m["id"] for m in G["mods"])==GAME_MODS,"wrong_official_mod_ids")
    blobs = {
        M.CORE: M.render_core(source[M.CORE]),
        "build-witness.py": M.render_build(source["build-witness.py"]),
        "verify-shared.py": M.render_verifier(source["verify-shared.py"]),
        "test-closeout.py": M.render_test(source["test-closeout.py"]),
        "run-private.sh": M.replace(M.replace(source["run-private.sh"],"ars-occultism-shared-explicit",G["approval"]),M.FIRST,M.MODE),
        "check-staged-mods.py": M.replace(M.replace(M.replace(source["check-staged-mods.py"],
            "len(need)==9","len(need)==6"),"len(staged)==9","len(staged)==6"),
            "shared_stage_exact_nine_mods","shared_stage_exact_six_mods"),
        "read_native.py": source["read_native.py"],
        "dependencies.sha256": source["dependencies.sha256"],
        "resources/META-INF/neoforge.mods.toml": source["resources/META-INF/neoforge.mods.toml"],
        "launch-adapter.sh": M.replace(source["launch-adapter.sh"],BASE_REF,TECH_REF),
        "run-ci.sh": render_ci(source["run-ci.sh"]),
        "summarize-startup.py": render_diagnostics(source["summarize-startup.py"]),
        "src/craftai/wave/IndustrialBeesCases.java": (PROFILE/"IndustrialBeesCases.java").read_text(),
    }
    for lane,path in witness.items():
        blobs[M.MODULES[lane][0]]=path.read_text()
    pins, urls = [], []
    for mod in G["mods"]:
        name,num,digest=mod["name"],mod["file"],mod["sha256"]
        M.need(type(num) is int and 1_000_000 <= num <= 99_999_999
               and re.fullmatch(r"[A-Za-z0-9._+-]+\.jar",name) and HEX64.fullmatch(digest),"wrong_official_mod_pin")
        pins.append(f'{mod["id"]}\t{digest}\n')
        urls.append(f"https://mediafilez.forgecdn.net/files/{num//1000}/{num%1000:03d}/{name}\t{name}\n")
    blobs["mod-inputs.tsv"]="".join(pins)
    blobs["upstream-downloads.tsv"]="".join(urls)
    out.mkdir(mode=0o700)
    for name,body in blobs.items():
        M.write(out/name,body, name.endswith(".sh"))
    M.need("launch --offline" in blobs["launch-adapter.sh"]
           and blobs["launch-adapter.sh"].count('launch --offline')==1
           and blobs["run-ci.sh"].count('"$qa/launch-adapter.sh"')==1,"duplicated_launch")
    print("PASS tech_shared_source_profile_staged")


def main():
    parser=argparse.ArgumentParser()
    g=parser.add_mutually_exclusive_group(required=True)
    g.add_argument("--out",type=lambda x:Path(x).absolute())
    g.add_argument("--verify-only",action="store_true")
    args=parser.parse_args()
    try:
        gate()
        if not args.verify_only:
            run_tmp=Path(os.environ["RUNNER_TEMP"]).resolve(strict=True)
            M.need(args.out.parent.resolve(strict=True)==run_tmp,"stage_outside_runner_temp")
            stage(args.out)
    except (OSError,ValueError,TypeError,KeyError,subprocess.CalledProcessError):
        print("FAIL tech_shared_source_stage",file=sys.stderr)
        return 1
    return 0


if __name__=="__main__":
    raise SystemExit(main())
