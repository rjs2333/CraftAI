"""Evidence reader accepts codec omission, never a present malformed/partial pack config."""
import gzip
import unittest
from closeout import closeout, exact, PACK_LIMIT, PACK_NAME_MAX, verified_pack_config
import test_single as sample


class PackDefault(unittest.TestCase):
    def test_omitted_whole_field_default(self):
        self.assertEqual(verified_pack_config({}),(("vanilla",),()))
        self.assertEqual(verified_pack_config({"DataPacks":{"Enabled":["vanilla"],"Disabled":[]}}),(("vanilla",),()))
        fixture=sample.Review();fixture.setup_save();self.addCleanup(fixture.doCleanups)
        world=fixture.game/"saves"/("locator-single-isolated-"+sample.RUN)
        path=world/"level.dat"
        data=exact["nbt"](gzip.decompress(path.read_bytes()))
        del data["Data"]["DataPacks"]
        sample.nbt(path,data)
        self.assertTrue(closeout(fixture.game,sample.RUN)["body_and_native_save_checked"])
        for link in (False,True):
            root=world/"datapacks";root.mkdir(exist_ok=True)
            override=root/"craftai-blind-fixture-override"
            if link: override.symlink_to(root/"not-present")
            else: override.mkdir()
            observed=[]
            with self.assertRaises(ValueError): closeout(fixture.game,sample.RUN,observed.append)
            self.assertEqual(observed[-1],"pack_directory")
            if link: override.unlink()
            else: override.rmdir()

    def test_present_invalid_subfields_and_override_do_not_default(self):
        good={"Enabled":["vanilla"],"Disabled":[]}
        for value in (None,[],{},{"Enabled":[]},{"Disabled":[]},good|{"extra":[]},
                      good|{"Enabled":"vanilla"},good|{"Disabled":(1,)},good|{"Enabled":[True]},
                      good|{"Enabled":[""]},good|{"Disabled":["broken\u0000name"]},
                      good|{"Enabled":["v"*(PACK_NAME_MAX+1)]},good|{"Disabled":["x"]*(PACK_LIMIT+1)},
                      good|{"Enabled":["vanilla","file/craftai-blind-fixture-override"]},
                      good|{"Disabled":["file/craftai-blind-fixture-override"]}):
            with self.subTest(value_type=type(value)), self.assertRaises(ValueError):
                verified_pack_config({"DataPacks":value})

    def test_full_closeout_present_malformed_never_matches_missing(self):
        fixture=sample.Review();fixture.setup_save();self.addCleanup(fixture.doCleanups)
        world=fixture.game/"saves"/("locator-single-isolated-"+sample.RUN)
        path=world/"level.dat"
        data=exact["nbt"](gzip.decompress(path.read_bytes()))
        for present in ({"Enabled":["vanilla"]},{"Enabled":["vanilla"],"Disabled":42},
                        {"Enabled":["file/craftai-blind-fixture-override"],"Disabled":[]}):
            data["Data"]["DataPacks"]=present
            sample.nbt(path,data)
            observed=[]
            with self.assertRaises(ValueError): closeout(fixture.game,sample.RUN,observed.append)
            self.assertEqual(observed[-1],"pack_metadata")
