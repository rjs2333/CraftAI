#!/usr/bin/env python3
"""Stage exact, upstream 8.7 altar inputs. Do not copy third-party bytes into git."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
from urllib.parse import quote
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
PACK_SHA = "3eaae2c40ba2305f6892761f01ea66866fdd193edc4611c187514e26b2d41cce"
PACK_SIZE = 206514552
PACK = ("https://www.curseforge.com/api/v1/mods/925200/files/10130060/download",
        "https://mediafilez.forgecdn.net/files/10130/60/All-the-Mods-10-8.7.zip")
SOURCE = "kubejs/startup_scripts/Modern-Industrialization/multiblocks/"
SCRIPTS = {
    "casing.js": (673, "103966626ee5ef0a25f8c73dc9818fd9458f22a152e0be01c4e55dee17c6e031"),
    "runic_star_altar.js": (5470, "18a536be93ef11e2f7a127f86756c5bf8b58cf3f9a150e363c7f246ab8922060"),
}


def check(ok, message):
    if not ok:
        raise ValueError(message)


def get(path, size, digest, urls):
    check(not path.exists(), "use a fresh staging folder")
    pending = path.with_suffix(path.suffix + ".part")
    for url in urls:
        r = subprocess.run(["curl", "-fsSL", "--proto", "=https", "--proto-redir", "=https",
                            "--connect-timeout", "16", "--max-time", "180", "--max-filesize", str(size),
                            "--retry", "1", "--output", str(pending), url])
        if r.returncode == 0 and pending.is_file() and pending.stat().st_size == size:
            with pending.open("rb") as f:
                if hashlib.file_digest(f, "sha256").hexdigest() == digest:
                    pending.rename(path)
                    return
        pending.unlink(missing_ok=True)
    raise ValueError(f"official dependency unavailable or digest wrong: {path.name}")


def stage_pack(archive, game, pins):
    with archive.open("rb") as f:
        check(archive.stat().st_size == PACK_SIZE and hashlib.file_digest(f, "sha256").hexdigest() == PACK_SHA,
              "wrong official ATM10 archive")
    with ZipFile(archive) as pack:
        manifest = json.loads(pack.read("manifest.json"))
        check((manifest["name"], manifest["version"], manifest["minecraft"]["version"], manifest["overrides"])
              == ("All the Mods 10", "8.7", "1.21.1", "overrides")
              and manifest["minecraft"]["modLoaders"] == [{"id": "neoforge-21.1.268", "primary": True}],
              "not the specified standard ATM10 pack")
        present = {(x["projectID"], x["fileID"]) for x in manifest["files"] if x["required"]}
        check(len(pins) == 10 and len({p["name"] for p in pins}) == len(pins)
              and all((x["projectID"], x["fileID"]) in present and x["directory"] == "mods" for x in pins),
              "thin dependencies do not match official manifest")
        for name, (size, digest) in SCRIPTS.items():
            entry = pack.read("overrides/" + SOURCE + name)
            check(len(entry) == size and hashlib.sha256(entry).hexdigest() == digest, f"wrong asset: {name}")
            path = game / SOURCE / name
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open("xb") as f:
                f.write(entry)

        # Preserve the original first statement byte-for-byte. Omit unrelated recipes so
        # an isolated client does not need every first-star dependency.
        recipe_path = "kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js"
        source = pack.read("overrides/" + recipe_path)
        check(hashlib.sha256(source).hexdigest() ==
              "3b9b6a50b319a97325a7e986f40d3901f3f6ebfe8d022c77cd5dadca23692328",
              "wrong original awakening source")
        begin, marker, finish = b"ServerEvents.recipes(allthemods => {", b"    //Infused Patrick Star", b"})"
        selected, found, _ = source.partition(marker)
        check(found == marker and source.count(marker) == 1 and selected.startswith(begin)
              and selected.count(b".itemIn(") == 4 and selected.count(b".itemOut(") == 1
              and selected.count(b"recipes.modern_industrialization.star_altar(") == 1,
              "wrong single original awakening statement")
        out = game / recipe_path
        out.parent.mkdir(parents=True, exist_ok=True)
        with out.open("xb") as fixture:
            fixture.write(selected + finish + b"\n")


def main(home, game):
    check(home == game.parent and (game / "mods").is_dir() and not (game / "kubejs").exists(),
          "not a clean runner profile")
    pins = json.loads((HERE / "pack-pins.json").read_text())
    archive = home / "All-the-Mods-10-8.7.zip"
    get(archive, PACK_SIZE, PACK_SHA, PACK)
    stage_pack(archive, game, pins)
    for pin in pins:
        name = pin["name"]
        check(Path(name).name == name and name.endswith(".jar"), "wrong mod filename")
        n = pin["fileID"]
        path = f"/files/{n // 1000}/{n % 1000}/{quote(name, safe='')}"
        get(game / "mods" / name, pin["fileLength"], pin["sha256"],
            tuple("https://" + domain + path for domain in ("mediafilez.forgecdn.net", "edge.forgecdn.net")))
    print("PASS 10 exact official jars, 2 original registration scripts and 1 unchanged original awakening statement")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: stage.py HOME GAME")
    main(*(Path(p).resolve(strict=True) for p in sys.argv[1:]))
