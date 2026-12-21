"""Negative controls distinguish native file boundary, codec, metadata, identity and post-save locks."""
from unittest import TestCase
from unittest.mock import patch
import gzip
import os

from closeout import closeout, exact, scope
from close_status import CODES, NBT_CODES
import test_single as sample


class NativeFailureStages(TestCase):
    def test_split_points_are_reached_not_guessed_from_exception_strings(self):
        for case in ("missing_level","fifo_level","bad_gzip_level","bad_nbt_level","bad_level_root",
                     "missing_player_directory","missing_player","bad_gzip_player","bad_nbt_player",
                     "world_metadata","pack_directory","pack_metadata","lock_recheck","player_identity"):
            with self.subTest(case=case):
                fixture=sample.Review()
                fixture.setup_save()
                try:
                    self.exercise(fixture,case)
                finally:
                    fixture.doCleanups()

    def exercise(self,fixture,case):
        world=fixture.game/"saves"/("locator-single-isolated-"+sample.RUN)
        level=world/"level.dat"
        players=world/"playerdata"
        actor=next(players.glob("*.dat"))
        stage=case
        if case=="missing_level": level.unlink(); stage="level_missing"
        if case=="fifo_level": level.unlink(); os.mkfifo(level,0o600); stage="level_file"
        if case=="bad_gzip_level": level.write_bytes(b"net sentinel unrelated"); stage="level_gzip"
        if case=="bad_nbt_level": level.write_bytes(gzip.compress(b"not a native stream")); stage="level_parse"
        if case=="bad_level_root": sample.nbt(level,{"Other":3}); stage="level_root_fields"
        if case=="missing_player_directory": actor.unlink();players.rmdir(); stage="player_directory"
        if case=="missing_player": actor.unlink(); stage="player_missing"
        if case=="bad_gzip_player": actor.write_bytes(b"not gzip"); stage="player_gzip"
        if case=="bad_nbt_player": actor.write_bytes(gzip.compress(b"not NBT")); stage="player_parse"
        if case=="world_metadata":
            data=exact["nbt"](gzip.decompress(level.read_bytes()))
            data["Data"]["GameType"]=0;sample.nbt(level,data)
        if case=="pack_directory":
            (world/"datapacks").symlink_to(players,target_is_directory=True)
        if case=="pack_metadata":
            data=exact["nbt"](gzip.decompress(level.read_bytes()))
            data["Data"]["DataPacks"]["Enabled"]=["file/craftai-blind-fixture-override"]
            sample.nbt(level,data)
        if case=="player_identity":
            # Keep the exact authorized filename while giving it a different native UUID.
            sample.nbt(actor,{"Dimension":"minecraft:overworld","UUID":(0,0,0,14)})
        seen=[]
        from contextlib import nullcontext
        state=nullcontext()
        if case=="lock_recheck":
            which=iter((True,False)); state=patch.dict(scope,{"lock_free":lambda *_:next(which)})
        with state, self.assertRaises((KeyError,ValueError,OSError)):
            closeout(fixture.game,sample.RUN,seen.append)
        self.assertEqual(seen[-1],stage)
        self.assertEqual(CODES[NBT_CODES[stage]],"inner_"+stage)
