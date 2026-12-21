"""Keyless preparation for one fixed plan; no authorized model settings are read or written."""
from pathlib import Path
import os
import re
import secrets
import subprocess
import sys

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
sys.path.insert(0,str(HERE.parent/"enrichment-single-isolated"))
from stage import prefix,readonly_source
from safe_tree import directory,load,root_fd

CLEAN={"PATH":"/usr/bin:/usr/sbin:/bin","LANG":"C.UTF-8","GIT_TERMINAL_PROMPT":"0"}
HEX=re.compile("[a-f0-9]{40}")


def need(ok):
    if not ok: raise ValueError("keyless_plan_gate")


def git(*args):
    result=subprocess.run(["/usr/bin/git",*args],cwd=ROOT,env=CLEAN,check=True,timeout=15,
                          stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,stdin=subprocess.DEVNULL,close_fds=True)
    return result.stdout


def exact_checkout(candidate):
    need(HEX.fullmatch(candidate) and git("rev-parse","HEAD").strip()==candidate.encode()
         and not git("status","--porcelain","--untracked-files=all"))


def fixed_plan():
    runtime=Path(os.environ["RUNNER_TEMP"])
    need(runtime.is_absolute() and runtime.resolve()==runtime and runtime.is_dir())
    return runtime/"craftai-live-single-primary-plan"


def plan_contents(root,candidate):
    exact_checkout(candidate)
    need(root==fixed_plan())
    with root_fd(root) as src:
        expected={"work","envelope","fence","keyless-plan"}
        need(set(os.listdir(src))==expected)
        for d in expected-{"keyless-plan"}:
            with directory(src,d): pass
        raw=load(src,"keyless-plan",128,0o600).decode("ascii")
    match=re.fullmatch(r"([a-f0-9]{16}) ([a-f0-9]{40})\n",raw)
    need(match and match[2]==candidate)
    j21,j25=(Path(os.environ["JAVA_HOME_"+v+"_X64"]).resolve(strict=True) for v in ("21","25"))
    return root/"envelope/root",root/"work",root/"envelope/source",j21,j25,root/"fence",match[1]


def prepare(candidate):
    exact_checkout(candidate)
    # Shell entry is intended only for the no-secrets stage of this one hosted design.
    need(os.environ.get("GITHUB_REPOSITORY")=="rjs2333/CraftAI-Test-Lab"
         and os.environ.get("GITHUB_JOB")=="primary" and os.environ.get("GITHUB_RUN_ATTEMPT")=="1"
         and os.environ.get("LIVE_STAGE_MODE")=="keyless-trusted-stage"
         and not any(name in os.environ for name in (
             "APPROVED_PRIMARY_KEY","APPROVED_PRIMARY_MODEL","APPROVED_PRIMARY_URL","LIVE_EXACT_GRANT"))
         and os.environ.get("GITHUB_EVENT_NAME")=="workflow_dispatch"
         and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted")
    os.umask(0o077)
    root=fixed_plan()
    root.mkdir(mode=0o700) # fails on old/symlink/repeated plans
    nonce=secrets.token_hex(8)
    try:
        work=root/"work";work.mkdir()
        enclosing=root/"envelope";enclosing.mkdir()
        enclosure=enclosing/"root";enclosure.mkdir()
        home=work/("single-native-isolation-r1."+nonce[:8]);home.mkdir()
        (root/"fence").mkdir(mode=0o700)
        for name in ("usr","proc","dev","dev/shm","etc","etc/fonts","tmp","work","bridge","observer","jdk21","jdk25"):
            (enclosure/name).mkdir(parents=True,exist_ok=True)
        for name in ("null","zero","urandom"): (enclosure/"dev"/name).touch()
        for name in ("bin","sbin","lib","lib64"): (enclosure/name).symlink_to("usr/"+name)
        readonly_source(enclosing/"source")
        j21=Path(os.environ["JAVA_HOME_21_X64"]).resolve(strict=True)
        j25=Path(os.environ["JAVA_HOME_25_X64"]).resolve(strict=True)
        subprocess.run(["/bin/bash","-s","--",str(ROOT),str(home)],input=prefix(),text=True,cwd=ROOT,
             env=CLEAN|{"JAVA_HOME_21_X64":str(j21),"JAVA_HOME_25_X64":str(j25),"RUNNER_TEMP":os.environ["RUNNER_TEMP"]},
             timeout=1200,check=True,close_fds=True)
        cfg=home/"hmc/config.properties";cfg.write_text(cfg.read_text().replace(str(home),"/work/"+home.name).replace(str(j21),"/jdk21"))
        with (root/"keyless-plan").open("x") as f:f.write(nonce+" "+candidate+"\n")
    except Exception:
        # Retain the fresh failed location until GitHub destroys this VM. A second invocation never takes it.
        raise


if __name__=="__main__":
    try:
        need(len(sys.argv)==2)
        prepare(sys.argv[1])
    except Exception: raise SystemExit("FAIL keyless_native_plan") from None
    print("PASS reviewed fresh native plan staged without credentials")
