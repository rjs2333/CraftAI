from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from types import SimpleNamespace
import json
import os

import checkout_gate as gate
from run_review_display import claim

sha="1"*40
env={"GITHUB_ACTIONS":"true","RUNNER_ENVIRONMENT":"github-hosted","GITHUB_REPOSITORY":gate.REPO,
     "GITHUB_REF":gate.REF,"GITHUB_EVENT_NAME":"push","GITHUB_RUN_ATTEMPT":"1","GITHUB_SHA":sha,
     "CRAFTAI_OWNER_LUA_SEAM_GITHUB_GATE":"one-native-owner-lua-seam-confirm-r3"}
event={"repository":{"full_name":gate.REPO},"ref":gate.REF,"after":sha,"before":"0"*40,
       "created":True,"deleted":False,"forced":False}
assert gate.exact_event(env,event)
for change in ({"GITHUB_RUN_ATTEMPT":"2"},{"GITHUB_EVENT_NAME":"workflow_dispatch"},
               {"GITHUB_REF":"refs/heads/qa/mekanism-enrichment-owner-physical-close-r3"},
               {"GITHUB_REF":"refs/heads/qa/mekanism-enrichment-owner-lua-seam-live"},
               {"GITHUB_REF":"refs/heads/qa/mekanism-enrichment-owner-lua-seam-diag-r2"},
               {"GITHUB_REPOSITORY":"some-fork/CraftAI"},{"RUNNER_ENVIRONMENT":"self-hosted"}):
    assert not gate.exact_event(env|change,event)
for change in ({"before":"2"*40},{"after":"2"*40},{"forced":True},{"created":False},{"deleted":True}):
    assert not gate.exact_event(env,event|change)
try: gate.strict_object([("created",True),("created",False)])
except ValueError: pass
else: raise AssertionError("duplicate event accepted")

names=sorted(gate.NEW)
listing="".join(f"100644 {'9'*40} 0\t{x}\0" for x in names)
with TemporaryDirectory() as d:
    tmp=Path(d)
    mirror=tmp/"mirror"
    for n in names:
        p=mirror/n
        p.parent.mkdir(parents=True,exist_ok=True)
        p.touch()
    assert gate.regular_manifest(mirror,listing)
    assert not gate.regular_manifest(mirror,listing[:-1])
    assert not gate.regular_manifest(mirror,listing.replace("100644","120000",1))
    last=mirror/names[-1]
    last.unlink()
    last.symlink_to(tmp/"dangling")
    assert not gate.regular_manifest(mirror,listing)
    last.unlink()
    last.touch()

    newhome=tmp/"owner-lua-seam-r3.a1b2c3d4"
    newhome.mkdir()
    oldhome=tmp/"owner-lua-seam-r2.a1b2c3d4"
    oldhome.mkdir()
    oldtoken=oldhome/"run.private"
    marker=newhome/"run.private"
    run="1"*16
    marker.write_text(f"owner-r3 {run}\n")
    marker.chmod(0o600)
    assert not claim(newhome,run)
    marker.write_text(f"owner-lua-seam-r2 {run}\n")
    assert not claim(newhome,run)
    oldtoken.write_text(f"owner-lua-seam-confirm-r3 {run}\n")
    oldtoken.chmod(0o600)
    assert not claim(oldhome,run)
    marker.write_text(f"owner-lua-seam-confirm-r3 {run}\n")
    assert claim(newhome,run)
    try: second=claim(newhome,run)
    except FileExistsError: second=False
    assert not second

    current=Path.cwd()
    received=tmp/"event.json"
    received.write_text(json.dumps(event))
    args=env|{"GITHUB_EVENT_PATH":str(received),"GITHUB_WORKSPACE":str(current),"RUNNER_TEMP":str(tmp)}
    responses=[f"{sha} {gate.PARENT}",gate.PARENT_TREE,"\n".join(names),listing,""]
    with patch.dict(os.environ,args,clear=True):
        with patch.object(gate.subprocess,"run",side_effect=[SimpleNamespace(stdout=x) for x in responses]):
            assert gate.checkout_gate()
        for index,new in ((0,f"{sha} {'8'*40}"),(1,"9"*40),(2,responses[2]+"\nextra"),(3,listing[:-1])):
            vals=responses.copy()
            vals[index]=new
            with patch.object(gate.subprocess,"run",side_effect=[SimpleNamespace(stdout=x) for x in vals]):
                assert not gate.checkout_gate()
print("PASS fresh-only exact SHA/tree/ref/paths, symlinks, old tokens and duplicate arm")
