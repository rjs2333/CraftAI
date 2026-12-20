from copy import deepcopy
from verify_transition import EXPECTED, KEYS, SAVE_KEYS, SCHEMA, strict_object, validate

doc = {"schema": SCHEMA, "independent_close_check": dict.fromkeys(SAVE_KEYS, True),
       "events": [dict(zip(KEYS, x)) for x in EXPECTED]}
assert validate(doc)
for stage,key,val in [(2,"native_reads",1),(5,"owner_click",1),(5,"save","B"),
                      (5,"server_instance",1),(1,"source","ttl"),(4,"closed",True),(7,"raw_uuid","private")]:
    bad = deepcopy(doc)
    bad["events"][stage][key] = val
    assert not validate(bad)
for key in SAVE_KEYS:
    bad=deepcopy(doc)
    bad["independent_close_check"][key]=False
    assert not validate(bad)
bad=deepcopy(doc)
bad["events"]=bad["events"][:-1]
assert not validate(bad)
try:
    strict_object([("stage","a1"),("stage","a2")])
except ValueError:
    pass
else:
    raise AssertionError("accepted duplicate JSON key")
print("PASS synthetic receipt gate: target/action/clock substitution, duplicate keys, native read, old admission, locks")
