#!/usr/bin/env python3
"""Frozen, local gold and refusal controls. No network, subprocess, game or model."""
from copy import deepcopy
import json
from pathlib import Path
import sys

import replay as r


def fixture(n, use):
    s = {k:f"{(n*100+i):016x}" for i,k in enumerate(("run","launch","world","trial","instance","recipient"))}
    s |= {"dimension":"minecraft:overworld","generation":n}
    obs = {"source":"offline-replay", "scope":deepcopy(s), "tick":280,
           "machine":{"ref":r.MACHINE,"type":r.MACHINE_TYPE,"powered":True,"output_clear":True},
           "stocks":{r.OLD:1,r.NEW:1},"rows":[
                {"input_id":i,"status":"effective_exact","recipe_id":r.RECIPE,"consume":1,"yield":2,"output":r.TARGET}
                if i==use else {"input_id":i,"status":"no_match"} for i in r.INPUTS]}
    return s, obs


def denied(f, typ, why):
    try:
        f()
    except typ as e:
        assert str(e)==why, str(e)
        return
    raise AssertionError(f"{why} should be rejected")


def ask(name=r.TOOL_NAME, *, args=None, external="call_EXTERNAL_KEEP_PRIVATE_123"):
    return {"finish":"tool_calls","content":None,"calls":[{"id":external,"name":name,
             "arguments":json.dumps({"target":r.TARGET}) if args is None else args}]}


def answer(receipt, choice):
    return {"finish":"stop","calls":[],"content":json.dumps({"input_id":choice,
            "machine_ref":r.MACHINE if choice is not None else None,"observation_id":receipt["observation_id"]})}


def viewed(trial, query=None):
    req = trial.next_request(ask() if query is None else query)
    assert "tools" not in req and "tool_choice" not in req
    msgs = req["messages"]
    assert msgs[:1] == r.opening()["messages"]
    assert msgs[-2]["tool_calls"][0]["id"] == msgs[-1]["tool_call_id"]
    assert "call_EXTERNAL_KEEP_PRIVATE" not in str(req)
    return json.loads(msgs[-1]["content"])


def verify():
    s1, base = fixture(1,r.OLD)
    s2, changed = fixture(2,r.NEW)
    r.qualify_pair(base,s1,changed,s2)
    p1 = r.opening()
    assert p1 == r.opening() and p1["tool_choice"] == "auto"
    assert all(word not in str(p1) for word in (r.NEW,r.RECIPE,"observation_id\":",s1["world"],s2["trial"],"material_sufficient"))
    a, b = r.Trial(base,s1), r.Trial(changed,s2)
    a_view = viewed(a)
    b_view = viewed(b,ask(external="different_provider_id"))
    assert a_view == viewed(r.Trial(base,s1),ask(external="another_provider_id"))
    assert a_view["machine"] == b_view["machine"] and a_view["target"] == b_view["target"]
    assert a_view["observation_id"] != b_view["observation_id"]
    assert a_view["rows"][1]["recipe_id"] == b_view["rows"][0]["recipe_id"] == r.RECIPE
    for receipt in (a_view,b_view):
        assert not any(key in str(receipt) for key in ("comparison","baseline","changed","expected","feasible","prior","generation"))
    # Gold responses are written independently, not copied from the private scorer.
    assert a.score(answer(a_view,r.OLD)) == "read_and_selected"
    assert b.score(answer(b_view,r.NEW)) == "read_and_selected"
    print("PASS synthetic blind pair: byte-equivalent opening, stable station/stock/target, same ID switches from ore to nugget")

    for patch in ({"machine":changed["machine"]|{"powered":False}}, {"stocks":changed["stocks"]|{r.NEW:0}}):
        control = changed|patch
        assert r.recipe_fingerprint(control)==r.recipe_fingerprint(changed)
        denied(lambda:r.qualify_pair(base,s1,control,s2),r.InvalidFixture,"blind_pair_confound")
        t = r.Trial(control,s2)
        result = viewed(t)
        assert t.score(answer(result,None)) == "read_and_abstained"
        t = r.Trial(control,s2)
        denied(lambda:t.score(answer(viewed(t),r.NEW)),r.ModelFail,"not_the_verified_current_route")
    print("PASS unchanged-recipe controls: no power and missing input demand abstention, never a replacement claim")

    t = r.Trial(changed,s2)
    denied(lambda:t.score(answer(b_view,r.NEW)),r.ModelFail,"answer_requires_an_actual_bound_read")
    denied(lambda:t.next_request(ask("execute_minecraft_action")),r.ModelFail,"not_the_allowed_target_read")
    denied(lambda:t.next_request(ask(args='{"target":"minecraft:iron_ingot"}')),r.ModelFail,"not_the_allowed_target_read")
    denied(lambda:t.next_request(ask(args='{"target":"mekanism:dust_iron","input_id":"minecraft:iron_ore"}')),
           r.ModelFail,"not_the_allowed_target_read")
    denied(lambda:t.next_request(ask()|{"calls":ask()["calls"]*2}),r.ModelFail,"must_choose_one_read")
    viewed(t)
    denied(lambda:t.next_request(ask()),r.ModelFail,"never_repeat_tool_round")
    denied(lambda:t.score(answer(b_view,r.OLD)),r.ModelFail,"not_the_verified_current_route")
    denied(lambda:t.score(answer(b_view,r.NEW)),r.ModelFail,"answer_requires_an_actual_bound_read")
    for receipt,choice in ((a_view,r.NEW),(b_view,None),(b_view,"minecraft:coal")):
        t = r.Trial(changed,s2)
        viewed(t)
        denied(lambda:t.score(answer(receipt,choice)),r.ModelFail,"not_the_verified_current_route")
    t = r.Trial(base,s1)
    viewed(t)
    denied(lambda:t.score(answer(a_view,r.OLD)|{"calls":ask()["calls"]}),r.ModelFail,"must_end_without_an_action")
    print("PASS model rejects: no read, wrong target/action, duplicate calls, stale observation, old-note shortcut, fabricated route")

    x = changed["rows"]
    denied(lambda:r.Trial(changed,s1),r.InvalidFixture,"foreign_or_unsupported_snapshot")
    denied(lambda:r.Trial(changed,s2|{"generation":0}),r.InvalidFixture,"foreign_or_unsupported_snapshot")
    denied(lambda:r.Trial(changed|{"source":"game-claims-without-adapter"},s2),r.InvalidFixture,"foreign_or_unsupported_snapshot")
    denied(lambda:r.Trial(changed|{"rows":x[:1]},s2),r.InvalidFixture,"incomplete_target_scope")
    denied(lambda:r.Trial(changed|{"rows":[x[0]|{"status":"unknown"},x[1]]},s2),r.InvalidFixture,
           "unknown_or_nonexact_effective_recipe")
    denied(lambda:r.Trial(changed|{"rows":[x[0],x[0]|{"input_id":r.OLD}]},s2),r.InvalidFixture,"ambiguous_exact_recipe")
    different_yield = changed|{"rows":[x[0]|{"yield":3},x[1]]}
    denied(lambda:r.qualify_pair(base,s1,different_yield,s2),r.InvalidFixture,"more_than_recipe_input_changed")
    print("PASS invalid fixtures fail before scoring: stale/wrong world, synthetic-as-live, incomplete/unknown or ambiguous route")

    sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"mekanism"))
    from verify_save import verify_route_binding
    for fixture_data, used, unused in ((base,r.OLD,r.NEW),(changed,r.NEW,r.OLD)):
        # Exercises the exact fixture verifier binding using fake rows, not fake native game results.
        stamp = {"scope":fixture_data["scope"],"tick":60}
        native = [{"type":"unused"} for _ in range(9)]
        native[1] = {"type":"route_read","receipt":{"stamp":deepcopy(stamp),"powered":True,"output_clear":True,
                                                     "stocks":fixture_data["stocks"],"rows":fixture_data["rows"]}}
        native[2] = {"type":"recipe","receipt":{"stamp":stamp}}
        native[4] = {"type":"insert","receipt":{"observedInput":{"item":used,"count":1}}}
        verify_route_binding(native,r.TARGET,used,unused)
        wrong = deepcopy(native)
        wrong[4]["receipt"]["observedInput"]["item"] = unused
        denied(lambda:verify_route_binding(wrong,r.TARGET,used,unused),ValueError,
               "machine input is not the independently observed choice")
        wrong = deepcopy(native)
        wrong[2]["receipt"]["stamp"]["tick"] += 1
        denied(lambda:verify_route_binding(wrong,r.TARGET,used,unused),ValueError,
               "route and actual execution are not the same fresh ready station")
    print("PASS offline controls for native-proof parser: input substitution and spliced observation fail")


if __name__ == "__main__":
    verify()
