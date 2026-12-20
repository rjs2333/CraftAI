from copy import deepcopy
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
import importlib
import os

from one_shot import REPO, REF, EMPTY, consume_launch, exact_event, fresh_game, game_child, proc_identity, checkout_gate

env={"GITHUB_ACTIONS":"true","RUNNER_ENVIRONMENT":"github-hosted","GITHUB_REPOSITORY":REPO,"GITHUB_REF":REF,
     "GITHUB_EVENT_NAME":"push","GITHUB_RUN_ATTEMPT":"1","GITHUB_SHA":"1"*40,
     "CRAFTAI_OWNER_PHYSICAL_GATE":"one-native-owner-physical-close-r3"}
data={"repository":{"full_name":REPO},"ref":REF,"before":EMPTY,"after":"1"*40,
      "created":True,"deleted":False,"forced":False}
assert exact_event(env,data)
for key,value in (("GITHUB_RUN_ATTEMPT","2"),("GITHUB_EVENT_NAME","workflow_dispatch"),
                  ("GITHUB_ACTIONS","false"),("RUNNER_ENVIRONMENT","self-hosted"),
                  ("GITHUB_REF","refs/heads/qa/mekanism-enrichment-owner-physical-live"),
                  ("GITHUB_REF","refs/heads/qa/mekanism-enrichment-owner-physical-diag-r2"),("GITHUB_REF","refs/heads/main"),("GITHUB_SHA",EMPTY)):
    bad=env|{key:value}
    assert not exact_event(bad,data)
for key,value in (("created",1),("forced",True),("deleted",True),("before","9"*40),
                  ("after","9"*40),("ref","refs/heads/unknown"),("repository",{})):
    bad=deepcopy(data)
    bad[key]=value
    assert not exact_event(env,bad)

with TemporaryDirectory() as d:
    outer=Path(d)
    home=outer/"owner-physical-r3.a1b2C3d4"
    home.mkdir(mode=0o700)
    game=home/"game"
    (game/"mods").mkdir(parents=True)
    names=("worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar","craftai-locator-owner-physical-witness.jar",
           "Mekanism-1.21.1-10.7.19.85.jar","mineai-0.1.4-neoforge-1.21.1.jar")
    for n in names: (game/"mods"/n).touch()
    (game/"options.txt").touch()
    assert fresh_game(game,home)
    assert not fresh_game(game,outer)
    (game/"saves").mkdir()
    assert not fresh_game(game,home)
    (game/"saves").rmdir()
    block=game/"mods"/names[0]
    block.unlink()
    block.symlink_to(outer/"nonexistent")
    assert not fresh_game(game,home)
    block.unlink()
    block.touch()
    assert fresh_game(game,home)
    run="a"*16
    assert not consume_launch(home,run)
    arm=home/"launch.private"
    stray=outer/"not-a-grant"
    stray.write_text(run+"\n")
    arm.symlink_to(stray)
    assert not consume_launch(home,run)
    arm.unlink()
    arm.write_text(run+"\n")
    arm.chmod(0o600)
    assert not consume_launch(home,run)  # original run's token schema
    arm.write_text("owner-r2 "+run+"\n")
    assert not consume_launch(home,run)  # the R2 arm schema is not accepted
    arm.write_text("owner-r3 "+run+"\n")
    old=outer/"owner-physical-r2.a1b2C3d4"
    old.mkdir(mode=0o700)
    old_file=old/"launch.private"
    old_file.write_text("owner-r3 "+run+"\n")
    old_file.chmod(0o600)
    assert not consume_launch(old,run)  # even with a valid R3 token, an old home cannot arm
    assert not consume_launch(home,run,now=lambda:arm.stat().st_mtime+100)
    assert consume_launch(home,run)
    assert not consume_launch(home,run)
    args=[os.fsencode("-Dcraftai.live.run="+run),os.fsencode("-Dcraftai.live.game="+str(game)),
          b"-Dcraftai.live.mode=enrichment_owner_physical"]
    starter=444
    identities={555:(500,150),500:(444,100),444:(1,80),777:(1,151)}
    assert game_child(555,starter,80,run,game,identities.__getitem__,lambda _:args)
    assert not game_child(777,starter,80,run,game,identities.__getitem__,lambda _:args)
    assert not game_child(555,starter,81,run,game,identities.__getitem__,lambda _:args)
    assert not game_child(555,starter,80,"b"*16,game,identities.__getitem__,lambda _:args)
    assert not game_child(555,starter,80,run,game,identities.__getitem__,lambda _:args+[b"launch"])
    assert not game_child(444,starter,80,run,game,identities.__getitem__,lambda _:args)
    assert proc_identity(os.getpid())[0]==os.getppid()
    event=outer/"event.json"
    import json
    event.write_text(json.dumps(data))
    root=Path.cwd()
    with patch.dict("os.environ",env|{"GITHUB_WORKSPACE":str(root),"GITHUB_EVENT_PATH":str(event),
                                     "RUNNER_TEMP":str(outer)},clear=True):
        import one_shot
        expected=[sub for sub in sorted(one_shot.NEW)]
        listing="".join("100644 "+"f"*40+" 0\t"+x+"\0" for x in expected)
        replies=["1"*40+" "+one_shot.PARENT,one_shot.PARENT_TREE,"\n".join(expected),listing,""]
        from types import SimpleNamespace
        # Real test of shell's checkout-gate subcommands without a fake extra event to CI.
        with patch.object(one_shot.subprocess,"run",side_effect=[SimpleNamespace(stdout=x) for x in replies]):
            assert checkout_gate()
        invalid=replies.copy()
        invalid[1]="0"*40
        with patch.object(one_shot.subprocess,"run",side_effect=[SimpleNamespace(stdout=x) for x in invalid]):
            assert not checkout_gate()
        invalid=replies.copy()
        invalid[2]+="\nsrc/foreign.java"
        with patch.object(one_shot.subprocess,"run",side_effect=[SimpleNamespace(stdout=x) for x in invalid]):
            assert not checkout_gate()
        invalid=replies.copy()
        invalid[3]=invalid[3].replace("100644", "120000",1)
        with patch.object(one_shot.subprocess,"run",side_effect=[SimpleNamespace(stdout=x) for x in invalid]):
            assert not checkout_gate()
        assert not one_shot.regular_manifest(root,listing[:-1])
        assert not one_shot.regular_manifest(root,listing+listing)
        from tempfile import TemporaryDirectory as scratch
        with scratch() as mirror:
            m=Path(mirror)
            for n in expected:
                target=m/n
                target.parent.mkdir(parents=True,exist_ok=True)
                target.touch()
            assert one_shot.regular_manifest(m,listing)
            bad=m/expected[-1]
            bad.unlink()
            bad.symlink_to(m/"nonexistent")
            assert not one_shot.regular_manifest(m,listing)
print("PASS first-push/retry/fork/parent-tree, stale staging, symlinks, atomic claim, exact-window ancestry")
