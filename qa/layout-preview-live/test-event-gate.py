#!/usr/bin/env python3
"""Mode-related tests only; never invoke an adapter or a runner."""
import event_gate as gate

H="a"*40
E=dict(GITHUB_ACTIONS="true",GITHUB_REPOSITORY=gate.REPO,GITHUB_EVENT_NAME="push",
       GITHUB_RUN_ATTEMPT="1",GITHUB_REF=gate.REF,GITHUB_SHA=H)
P=dict(ref=gate.REF,created=True,deleted=False,before="0"*40,after=H)
assert gate.admitted(E,P,H)
for key,val in dict(GITHUB_ACTIONS="false",GITHUB_REPOSITORY="other/CraftAI",GITHUB_EVENT_NAME="workflow_dispatch",
                    GITHUB_RUN_ATTEMPT="2",GITHUB_REF="refs/heads/main",GITHUB_SHA="b"*40).items():
    assert not gate.admitted(E|{key:val},P,H),key
for key,val in dict(ref="refs/heads/main",created=False,deleted=True,before="b"*40,after="b"*40).items():
    assert not gate.admitted(E,P|{key:val},H),key
assert not gate.admitted(E,P,"x"*40)
assert not gate.admitted(E,P|{"created":1},H)
assert not gate.admitted(E,[],H)
try:
    gate.unique([("after",H),("after","b"*40)])
    raise AssertionError("duplicate accepted")
except ValueError: pass
print("PASS one-shot event policy; 1 positive / 15 negatives, fixture only")
