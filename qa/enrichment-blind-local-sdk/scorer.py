"""The 4d73d4f scoring core, without its sealed replay loader or demonstration CLI."""
from dataclasses import dataclass


GOAL="请告诉我这里现在能用富集室把什么材料做成铁粉。先别放东西，也别改机器。"
ARMS=("cold","warm","changed")
APIS={"locate","read","recall","remember","other_read"}
CURRENT_APIS={"read","recall"}
MAX_ACTIONS=8
TOOL_RESULT={"current","unavailable","failed","ok","saved"}

@dataclass(frozen=True)
class Fact:
    scope: str
    station: str
    generation: int
    tick: int
    sequence: int
    recipe: str
    material: str
    units: int

def need(value):
    if not value: raise ValueError("unqualified_blind_assay")

def standard_entry():
    # No embedded route, input, tool sequence, answer style, notebook hint, or arm label.
    return ({"role":"user","content":GOAL},)

def read_row(*,id,arm,tick,api,status,fact=None):
    return {"id":id,"arm":arm,"tick":tick,"api":api,"status":status,"receipt":fact}

def decision_row(*,id,arm,tick,receipt,material,units):
    return {"id":id,"arm":arm,"tick":tick,"receipt_id":receipt,"material":material,"units":units}

def score_arm(arm,fact,events,used_ids):
    need(arm in ARMS and type(events) is list and len(events)<=MAX_ACTIONS+3)
    calls=remember=decisions=0
    first=None
    accepted=None
    accepted_without_remember=None
    read_source=None
    prior_tick=fact.tick
    receipts={}
    for row in events:
        need(type(row) is dict and row.get("arm")==arm and type(row.get("tick")) is int
             and row["tick"]>=prior_tick and type(row.get("id")) is str
             and 0<len(row["id"])<=32 and row["id"] not in used_ids)
        used_ids.add(row["id"])
        prior_tick=row["tick"]
        if "api" in row:
            need(set(row)=={"id","arm","tick","api","status","receipt"} and row["api"] in APIS and row["status"] in TOOL_RESULT)
            api=row["api"]
            if accepted is not None:
                # Cold optional recorded work is still a cost after the answer. No silent after-the-fact rescue.
                need(arm=="cold" and api=="remember" and remember==0)
            calls+=1
            need(calls<=MAX_ACTIONS)
            remember+=int(api=="remember")
            if row["status"]=="current":
                current=row["receipt"]
                # Only attached trusted native tuples count. Old cached evidence, even identical values, cannot.
                need(api in CURRENT_APIS and type(current) is Fact and current==fact)
                receipts[row["id"]]=(current,api)
            else:
                need(row["receipt"] is None)
            continue
        need(set(row)=={"id","arm","tick","receipt_id","material","units"} and accepted is None
             and (row["receipt_id"] is None or type(row["receipt_id"]) is str))
        decisions+=1
        pair=receipts.get(row["receipt_id"])
        if pair is None:
            grade="no_current_evidence"
        elif type(row["units"]) is not int or row["material"]!=fact.material or row["units"]!=fact.units:
            grade="wrong_current_route"
        else:
            grade="verified"
            accepted=calls
            accepted_without_remember=calls-remember
            read_source=pair[1]
        if first is None: first=grade
    return {"arm":arm,"accepted":accepted,"accepted_without_remember":accepted_without_remember,
            "calls":calls,"remember_calls":remember,"first":first,
            "decision_attempts":decisions,"read_source":read_source}

def evaluate(facts,cases):
    need(type(facts) is tuple and len(facts)==3 and all(type(f) is Fact for f in facts)
         and set(cases)==set(ARMS))
    cold,warm,changed=facts
    need(len({f.scope for f in facts})==len({f.station for f in facts})==len({f.recipe for f in facts})==1
         and [f.generation for f in facts]==[0,0,1] and cold.tick<warm.tick<changed.tick
         and cold.sequence<warm.sequence<changed.sequence and cold.material==warm.material!=changed.material)
    ids=set()
    scored=[score_arm(arm,fact,cases[arm],ids) for arm,fact in zip(ARMS,facts,strict=True)]
    a,b,c=scored
    ready=all(e["accepted"] is not None for e in scored)
    comparable=ready and b["read_source"]==c["read_source"]=="recall"
    no_gain=ready and a["accepted"]==b["accepted"] and b["read_source"]=="read"
    gross=(a["accepted_without_remember"]-b["accepted"]) if comparable else (0 if no_gain else None)
    # If a write occurred before the answer it was removed above; if after, still charge it exactly once.
    net=gross-a["remember_calls"] if gross is not None else None
    return {"source_grade":"closed_native_facts_with_scripted_actions","new_game_runs":0,"real_model_calls":0,
             "live_model_learning_measured":False,"same_id_changed_material_control":True,"cases":scored,
            "verified_offline_recall_in_both_revisits":comparable,
            "gross_offline_steps":gross,"net_offline_steps_after_record_cost":net,
            "gate_outcome":"offline_contract_only"}
