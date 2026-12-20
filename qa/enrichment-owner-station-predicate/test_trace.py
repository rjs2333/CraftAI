from pathlib import Path
import os
import unittest
from tempfile import TemporaryDirectory
import verify_trace

FIRST="case cancelled\ncallback validated\nui approve_key_received\n"
GOOD=FIRST+"predicate companion_sight\ncaptured_expected yes\napproval_terminal station_denied\n"

class Verify(unittest.TestCase):
    def setUp(self):
        self.tmp=TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path=Path(self.tmp.name)
        self.trace=self.path/"owner-lua-phase.private"
    def test_fixed_output(self):
        for content,status in [
            (GOOD,"terminal=station_denied first=companion_sight captured_expected=yes"),
            (FIRST+"predicate available\ncaptured_expected no\napproval_terminal server_bound\n",
             "terminal=server_bound first=available captured_expected=no"),
            (FIRST+"predicate not_reached\ncaptured_expected no\napproval_terminal owner_ray_denied\n",
             "terminal=owner_ray_denied first=not_reached captured_expected=no"),
            (FIRST+"approval_terminal owner_scope_denied\n",
             "terminal=owner_scope_denied first=unobserved captured_expected=unobserved"),
        ]:
            self.trace.write_text(content)
            self.assertEqual("STATION_PREDICATE "+status,verify_trace.verify(self.path))
    def test_invalid(self):
        for text in (GOOD[:-1],GOOD*2,GOOD.replace("companion_sight","other_private"),
                     GOOD.replace("companion_sight","available"),GOOD.replace("station_denied","owner_ray_denied"),
                     GOOD.replace("yes","some_private"),GOOD+"case owner_read\n",
                     GOOD.replace("ui approve_key_received\n",""),
                     GOOD.replace("predicate companion_sight\ncaptured_expected yes","captured_expected yes\npredicate companion_sight"),
                     "wrong /private/path\n"+GOOD,
                     "nonascii 龍\n"+GOOD,"x y\n"*10000+GOOD):
            self.trace.write_text(text)
            self.assertIsNone(verify_trace.verify(self.path))
    def test_symlink_fifo(self):
        other=self.path/"other"
        other.write_text(GOOD)
        self.trace.symlink_to(other)
        self.assertIsNone(verify_trace.verify(self.path))
        self.trace.unlink()
        os.mkfifo(self.trace)
        self.assertIsNone(verify_trace.verify(self.path))

if __name__=="__main__": unittest.main()
