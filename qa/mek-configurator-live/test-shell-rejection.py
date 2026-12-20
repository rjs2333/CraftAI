#!/usr/bin/env python3
"""Actually execute three bash prefixes with hostile inputs and side-effect tripwires."""
from pathlib import Path
import shlex
import subprocess
import sys
import tempfile

ci=Path(sys.argv[1]).resolve(strict=True)
stage=Path(sys.argv[2]).resolve(strict=True)
adapter=stage/"launch-adapter.sh"
private=stage/"run-private.sh"
ref="refs/heads/qa/mekanism-configurator-companion-live"
with tempfile.TemporaryDirectory(prefix="mek-config-shell-") as sandbox:
    root=Path(sandbox)
    spy=root/"called.log"
    shims=root/"bin";j21=root/"j21";j25=root/"j25"
    shims.mkdir();(j21/"bin").mkdir(parents=True);(j25/"bin").mkdir(parents=True)
    def filtered(name,dest,status=93,extra=""):
        dest.write_text("#!/bin/sh\n"+extra+"\nprintf '%s\\n' "+shlex.quote(name)+" >> "+shlex.quote(str(spy))+"\nexit "+str(status)+"\n")
        dest.chmod(0o700)
    for name in ("mktemp","curl","install","xvfb-run","timeout","sudo","apt-get","flock"):
        filtered(name,shims/name)
    filtered("java21",j21/"bin/java")
    filtered("java25",j25/"bin/java")
    # Fake preflight validation intentionally isolates the shell gate's behavior.
    # No actual project Python, Git, installation or networking is allowed here.
    filtered("python3",shims/"python3",0,"exit 0")
    filtered("cmp",shims/"cmp",0,"exit 0")
    filtered("git",shims/"git",0,'''case "$*" in
    *'HEAD^{tree}') echo cb801d9063727dab482f623a7e197bc6eaf438ee;;
    *HEAD) echo 2c61f63c0780485088d82d171978eda1c210a643;;
    *) exit 94;;
    esac
    exit 0''')
    game=root/"game";mods=game/"mods";mods.mkdir(parents=True)
    (mods/"craftai-wave-shared-witness.jar").touch()
    profile=root/"profile.json";profile.touch()
    launcher=root/"headlessmc.jar";launcher.touch()
    env={"PATH":str(shims)+":/usr/bin:/bin","HOME":str(root),"RUNNER_TEMP":str(root),
         "JAVA_HOME_21_X64":str(j21),"JAVA_HOME_25_X64":str(j25),"WAVE_PROFILE":str(profile),
         "WAVE_HMC_JAR":str(launcher),"HMC_FILES_LOCATION":str(root/"hmc"),"CRAFTAI_SHARED_JVM_FLAGS":"-Dfixture=yes",
         "CRAFTAI_SHARED_GAME":str(game),"CRAFTAI_SHARED_WITNESS":"mek-configurator-companion-once",
         "CRAFTAI_WAVE_ONE_SHOT":"explicit-mek-configurator-once-v1","GITHUB_ACTIONS":"true",
         "GITHUB_REPOSITORY":"rjs2333/CraftAI","GITHUB_EVENT_NAME":"push","GITHUB_RUN_ATTEMPT":"1","GITHUB_REF":ref}
    args=[str(game),"0123456789abcdef","--",str(adapter)]
    counters=[0,0]

    def run(script,flags=None,changes=None,expect=None):
        spy.unlink(missing_ok=True)
        lock=game/".craftai-shared-launch.lock"
        if lock.is_file() and not lock.is_symlink(): lock.unlink()
        r=subprocess.run(["/bin/bash",str(script),*(flags or [])],env=env|(changes or {}),
                         capture_output=True,timeout=8)
        actual=spy.read_text().splitlines() if spy.exists() else []
        assert r.returncode!=0 and actual==([expect] if expect else []), ("wrong gate outcome",script.name,actual,r.returncode)
        if expect is None:
            assert not lock.is_file()
            counters[0]+=1
        else: counters[1]+=1

    attributes={"GITHUB_ACTIONS":"false","GITHUB_REPOSITORY":"another/fork","GITHUB_EVENT_NAME":"workflow_dispatch",
                "GITHUB_RUN_ATTEMPT":"2","GITHUB_REF":"refs/heads/main","CRAFTAI_WAVE_ONE_SHOT":""}
    for key,value in attributes.items():
        for script,flags in ((ci,[]),(adapter,[]),(private,args)):
            run(script,flags,{key:value})
    run(adapter,changes={"WAVE_PROFILE":str(root/"missing-profile")})
    run(adapter,changes={"WAVE_HMC_JAR":str(root/"missing-launcher")})
    symlink=root/"alias.json";symlink.symlink_to(profile)
    run(adapter,changes={"WAVE_PROFILE":str(symlink)})
    run(private,[str(game),"INVALID","--",str(adapter)])
    run(private,[str(game)+" ","0123456789abcdef","--",str(adapter)])
    run(private,args,{"CRAFTAI_SHARED_WITNESS":"unexpected"})
    for name in ("saves","servers.dat","craftai-wave-private.jsonl","shared-client-console.private.log",".craftai-shared-launch.lock"):
        stale=game/name;stale.symlink_to(root/"missing")
        run(private,args)
        assert stale.is_symlink()
        stale.unlink()
    mods.rename(game/"backing")
    mods.symlink_to(game/"backing",target_is_directory=True)
    run(private,args)
    mods.unlink();(game/"backing").rename(mods)
    # Approved-shaped inputs reach the intercept stubs, not real processes.
    run(ci,expect="mktemp")
    run(adapter,expect="xvfb-run")
    run(private,args,expect="flock")
    print(f"PASS real bash: {counters[0]} invalid prefixes stopped before all side effects; {counters[1]} controls reached a stub")
