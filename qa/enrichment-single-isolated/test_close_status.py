from types import SimpleNamespace
from unittest import TestCase
from unittest.mock import Mock
import subprocess
import supervisor
from close_status import CODES, fail_code, wait_stage

class Closing(TestCase):
    def test_exit_failure_layers_are_fixed(self):
        for number, label in CODES.items():
            self.assertEqual(wait_stage(Mock(wait=Mock(return_value=number))), label)
        for number, label in [(0,None),(-9,"outer_wrapper_signaled"),(101,"outer_wrapper_unclassified"),(False,"outer_wrapper_unclassified")]:
            self.assertEqual(wait_stage(Mock(wait=Mock(return_value=number))),label)
        timed=Mock(wait=Mock(side_effect=subprocess.TimeoutExpired("raw-private-sentinel",70)))
        self.assertEqual(wait_stage(timed),"outer_native_close_timeout")

    def test_preserves_strict_inner_natural_gates(self):
        ns={"__name__":"verification_only","__file__":supervisor.__file__}
        exec(supervisor.source(),ns)
        for stage, save, expected in [("input_ledger","none",64),("client_exit","none",63),
               ("save_readback","none",66),("save_readback","receipt_order",67),("save_readback","receipt_values",68),
               ("save_readback","policy_absent",70),("save_readback","nbt_checked",71),("unknown","none",72)]:
            self.assertEqual(fail_code(SimpleNamespace(stage=stage,save=save)),expected)
        self.assertTrue(callable(ns["input_closeout"]))
        self.assertTrue(callable(ns["closeout_or_denied"]))
