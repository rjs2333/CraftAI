"""Reuse exact historical fetch/build prefix; stage read-only source and launch one keyless scope."""
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

from derive_single import HERE, base, rep

ROOT=HERE.parents[1]
COPY={
    "enrichment-single-isolated":("derive_single.py","closeout.py","close_status.py","driver.py","inside.py","safe_tree.py","supervisor.py"),
    "enrichment-blind-local-sdk":("closeout.py","derive_live.py","scorer.py"),
    "enrichment-owner-profile":("run_review_display.py","drive_plan.py"),
    "enrichment-owner-lua-seam":("read_native.py","seam_diag.py"),
    "enrichment-owner-physical":("drive_local_xvfb.py","one_shot.py","run_display.py","verify_scope.py","stage_diag.py"),
}

def readonly_source(src):
    for directory,names in COPY.items():
        dest=src/"qa"/directory
        dest.mkdir(parents=True,mode=0o700)
        for name in names:
            f=ROOT/"qa"/directory/name
            if not f.is_file() or f.is_symlink(): raise ValueError("unexpected_source")
            shutil.copyfile(f,dest/name)


def prefix():
    old=base("run-ci.sh","c492074edf7a2774cfcb0b1b09f9346916743450e5d977eff58e37a304f771e1").decode()
    old=old[:old.index("run=$(python3")]
    old=rep(old,'root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)','root="$1"')
    old=rep(old,'entry="$root/qa/enrichment-blind-local-sdk"','entry="$root/qa/enrichment-single-isolated"')
    a=old.index('python3 -B "$entry/checkout_gate.py" github-gate'); b=old.index('export HOME="$home"',a)
    old=old[:a]+'''home="$2"
[[ -d "$home" && -z "$(ls -A -- "$home")" && ! -L "$home" ]]
''' +old[b:]
    return rep(old,'"$entry/build_fixture.py"','"$entry/derive_single.py"')


def real():
    from checkout_gate import checkout_gate
    if not checkout_gate(): raise ValueError("not_first_push")
    for name in ("/usr/bin/sudo","/usr/bin/unshare","/usr/bin/xvfb-run","/usr/bin/xdotool"):
        if not os.access(name,os.X_OK): raise ValueError("isolated_runner_prereq")
    os.umask(0o077)
    runtime=Path(os.environ["RUNNER_TEMP"])
    j21,j25=(Path(os.environ["JAVA_HOME_"+v+"_X64"]).resolve(strict=True) for v in ("21","25"))
    run=secrets.token_hex(8)
    with TemporaryDirectory(prefix="single-live-stage.",dir=runtime) as w, TemporaryDirectory(prefix="single-live-chroot.",dir=runtime) as e:
        work,envelope=Path(w),Path(e)
        home=work/("single-native-isolation-r1."+run[:8]); home.mkdir(mode=0o700)
        enclosure=envelope/"root"; enclosure.mkdir(mode=0o700)
        for part in ("usr","proc","dev","dev/shm","etc","etc/fonts","tmp","work","bridge","observer","jdk21","jdk25"):
            (enclosure/part).mkdir(parents=True,exist_ok=True)
        for part in ("dev/null","dev/zero","dev/urandom"): (enclosure/part).touch()
        for part in ("bin","sbin","lib","lib64"): (enclosure/part).symlink_to("usr/"+part)
        source=envelope/"source"; readonly_source(source)
        subprocess.run(["/bin/bash","-s","--",str(ROOT),str(home)],input=prefix(),text=True,cwd=ROOT,
                       timeout=1200,check=True)
        # Same pinned installation reused, now with only the fresh child's fixed mount aliases.
        launcher=home/"hmc/config.properties"
        launcher.write_text(launcher.read_text().replace(str(home),"/work/"+home.name).replace(str(j21),"/jdk21"))
        subprocess.run(["/usr/bin/timeout","--kill-after=15s","440s",sys.executable,"-B",
                        str(HERE/"outer.py"),str(enclosure),str(work),str(source),str(j21),str(j25),run],
                       cwd=ROOT,check=True)


if __name__=="__main__":
    try: real()
    except Exception: raise SystemExit("FAIL isolated_stage_or_runner") from None
