"""Keyless replay, patched network, synthetic game frames/closed-save annotations only."""
from unittest import TestCase, mock
import json

import provider
from roundtrip import GOAL, TOOL, Reject, Transaction

USER=[{"role":"user","content":GOAL}]
RECORD=(33,258,577,"mekanism:processing/iron/dust/from_ore","minecraft:iron_ore",2)
CLOSED={"body_and_native_save_checked":True,"runner_process_isolation_verified":True,"real_lua_calls":3,
        "confirmed_input_to_sdk_ms":258,"confirmed_input_to_denial_ms":577}
CALL={"id":"sensitive-synthetic-provider-id","type":"function","function":{"name":TOOL,"arguments":"{}"}}
FIRST=("tool_calls",{"tool_calls":[CALL]})
FINAL=("stop",{"content":'{"material":"minecraft:iron_ore"}'})


class Trial(TestCase):
    def setUp(self):
        socket_fence=mock.patch("socket.socket",side_effect=AssertionError("must remain offline"))
        socket_fence.start()
        self.addCleanup(socket_fence.stop)

    def test_same_true_shape_receipt_return_and_counter(self):
        def fake(phase,messages,tools):
            if phase=="first":
                self.assertEqual(messages,USER)
                self.assertEqual([x["function"]["name"] for x in tools],[TOOL])
                return FIRST
            self.assertEqual(messages[1],USER[0])
            self.assertEqual(messages[0]["role"],"system")
            self.assertNotIn("minecraft:iron_ore",messages[0]["content"])
            self.assertEqual(messages[3]["tool_call_id"],CALL["id"])
            self.assertEqual(json.loads(messages[3]["content"]),{
                "recipe":RECORD[3],"input":RECORD[4],"output":"mekanism:dust_iron","yield":2})
            self.assertNotIn("257",messages[3]["content"])
            self.assertEqual(tools,[])
            return FINAL
        backend=mock.Mock(side_effect=fake)
        t=Transaction(backend)
        self.assertEqual(t.start(USER),("read","s1"))
        self.assertTrue(t.finish(RECORD,CLOSED)["final_model_receipt_exchange_succeeded"])
        self.assertEqual(backend.call_count,2)
        with self.assertRaises(Reject): t.finish(RECORD,CLOSED)
        self.assertEqual(backend.call_count,2)

    def test_first_final_guess_or_write_never_opens_real_read(self):
        for first in (FINAL, ("tool_calls",{"tool_calls":[CALL,CALL]}),
              ("tool_calls",{"tool_calls":[CALL|{"function":{"name":"write","arguments":"{}"}}]}),
              ("tool_calls",{"tool_calls":[CALL|{"function":{"name":TOOL,"arguments":"{\"x\":1}"}}]})):
            backend=mock.Mock(return_value=first)
            t=Transaction(backend)
            with self.assertRaises(Reject): t.start(USER)
            with self.assertRaises(Reject): t.finish(RECORD,CLOSED)
            self.assertEqual(backend.call_count,1)

    def test_bad_close_binding_does_not_return_receipt(self):
        for bad in ({"real_lua_calls":2},{"runner_process_isolation_verified":False},{"body_and_native_save_checked":False},
                    {"confirmed_input_to_sdk_ms":260},{"confirmed_input_to_denial_ms":700}):
            backend=mock.Mock(return_value=FIRST)
            t=Transaction(backend); t.start(USER)
            with self.assertRaises(Reject): t.finish(RECORD,CLOSED|bad)
            self.assertEqual(backend.call_count,1)

    def test_wrong_or_ambiguous_final_never_counted_as_pass(self):
        for reply in (("stop",{"content":"铁粒"}),("stop",{"content":"不是铁矿石"}),
                      ("stop",{"content":"可能是铁矿石"}),("stop",{"content":"铁粒或铁矿石"}),
                      ("tool_calls",{"tool_calls":[CALL]}),("stop",{"content":""}),
                      ("stop",{"content":"铁矿石不适用"}),("stop",{"content":"粗铁（不是铁矿石）"}),
                      ("stop",{"content":'{"material":"minecraft:iron_ore","note":"不适用"}'}),
                      ("stop",{"content":'{"material":"minecraft:iron_ore"}但是不适用'}),
                      ("stop",{"content":'{"material":"minecraft:iron_ore","material":"minecraft:iron_ore"}'}),
                      ("stop",{"content":'{"material":"minecraft:iron_nugget"}'})):
            backend=mock.Mock(side_effect=[FIRST,reply])
            t=Transaction(backend);t.start(USER)
            with self.assertRaises(Reject): t.finish(RECORD,CLOSED)
            self.assertEqual(backend.call_count,2)

    def test_exact_new_host_grant_attempt_and_reject_sanitization(self):
        sha="a"*40; game="b"*40
        env={"GITHUB_ACTIONS":"true","GITHUB_REPOSITORY":provider.REPO,"GITHUB_REF":"refs/heads/main",
             "GITHUB_EVENT_NAME":"workflow_dispatch","GITHUB_RUN_ATTEMPT":"1","GITHUB_WORKFLOW_REF":provider.REF,
             "GITHUB_JOB":"primary","RUNNER_ENVIRONMENT":"github-hosted","LIVE_APPROVAL":"success",
             "LIVE_KEYLESS_STAGE":"success","LIVE_BUDGET_APPROVED":"true","GITHUB_SHA":sha,"GITHUB_WORKFLOW_SHA":sha,
             "LIVE_REVIEWED_WORKFLOW_SHA":sha,"LIVE_REVIEWED_GAME_SHA":game,"GITHUB_RUN_ID":"54",
             "LIVE_EXACT_GRANT":f"54:{sha}:{game}"}
        self.assertEqual(provider.gate(env,game),("54",sha))
        for k,v in (("GITHUB_RUN_ATTEMPT","2"),("LIVE_APPROVAL","skipped"),("LIVE_KEYLESS_STAGE","failure"),
                    ("GITHUB_RUN_ID","55"),("LIVE_EXACT_GRANT",f"54:{sha}"),
                    ("LIVE_REVIEWED_GAME_SHA","f"*40),("RUNNER_DEBUG","1"),("GITHUB_REF","refs/heads/unapproved")):
            with self.assertRaises(Reject): provider.gate(env|{k:v},game)
        self.assertEqual(provider.masked_failure(Reject("secret-sentinel")), "native_or_local_failure")
