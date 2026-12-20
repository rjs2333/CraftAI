"""Recheck the independently supplied ATM10 8.7 and Occultism binary evidence without launching Minecraft."""
import hashlib
import json
import sys
import zipfile
from pathlib import Path


def require(flag, label):
    if not flag:
        raise SystemExit("FAIL " + label)


def digest(path):
    with Path(path).open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def verify(pack_path, mod_path):
    require(digest(pack_path) == "3eaae2c40ba2305f6892761f01ea66866fdd193edc4611c187514e26b2d41cce",
            "ATM10 archive pin")
    require(digest(mod_path) == "0cc4497dee91a3371230247f54b016034d29bae1be1ccfb8800cf4af0e9221d8",
            "Occultism archive pin")
    with zipfile.ZipFile(pack_path) as pack, zipfile.ZipFile(mod_path) as mod:
        manifest = json.loads(pack.read("manifest.json"))
        require(manifest["version"] == "8.7", "pack version")
        pins = {e["projectID"]: e["fileID"] for e in manifest["files"] if e["required"]}
        require(all(pins.get(k) == v for k, v in {361026: 10080419, 538392: 10095804, 309927: 9806453,
                                                 388172: 9939003, 661293: 7055149}.items()), "manifest pins")
        overrides = "overrides/"
        recipes = pack.read(overrides + "kubejs/server_scripts/modpack/att_items.js").decode()
        quests = pack.read(overrides + "config/ftbquests/quests/chapters/chapter_2_the_star.snbt").decode()
        tokens = ("allthetweaks:dragon_soul", "allthetweaks:pulsating_black_hole", "occultism:soul_gem",
                  "occultism:spawn_egg/familiar_dragon", "occultism:dragon_familiar",
                  "justdirethings:creaturecatcher", "occultism:stable_wormhole")
        require(all(t in recipes and t in quests for t in tokens), "actual pack recipe and quest branch")
        path = "data/occultism/recipe/ritual/"
        for name, behavior, pentacle, result, rows in (
                ("craft_stable_wormhole", "craft", "craft_foliot", "stable_wormhole", 6),
                ("craft_soul_gem", "craft", "craft_djinni", "soul_gem", 8),
                ("familiar_dragon", "summon_tamed", "possess_djinni", "spawn_egg/familiar_dragon", 8)):
            recipe_path = path + name + ".json"
            require(not any(p.endswith(recipe_path) for p in pack.namelist()), "unexpected pack override: " + name)
            raw = json.loads(mod.read(recipe_path))
            require(raw["type"] == "occultism:ritual" and raw["ritual_type"] == "occultism:" + behavior
                    and raw["pentacle_id"] == "occultism:" + pentacle and raw["result"]["id"] == "occultism:" + result
                    and len(raw["ingredients"]) == rows, "original declaration: " + name)
            if name == "familiar_dragon":
                require(raw["entity_to_summon"] == "occultism:dragon_familiar"
                        and raw["entity_to_sacrifice"]["tag"] == "c:horses"
                        and raw["ingredients"].count({"item": "minecraft:obsidian"}) == 2
                        and "components" in raw["result"], "summon entity vs decorated display egg")
            elif name == "craft_soul_gem":
                require(raw["ingredients"].count({"tag": "minecraft:soul_fire_base_blocks"}) == 3,
                        "three effective bowl rows, not one")
            else:
                require(raw["ingredients"].count({"tag": "c:gems/quartz"}) == 2
                        and raw["ingredients"].count({"tag": "c:ingots/gold"}) == 2,
                        "preserve quartz, gold multiplicity")
    print("PASS locked ATM10 8.7 + Occultism 1.228.0, two mainline branches, three original ritual declarations")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: python3 test/occultism-pins.py ATM10_8.7.zip Occultism_1.228.0.jar")
    verify(sys.argv[1], sys.argv[2])
