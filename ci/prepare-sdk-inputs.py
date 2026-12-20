#!/usr/bin/env python3
"""Stage the public, locked compile/SDK classpath. This never launches Minecraft."""
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
MINEAI = "game/mods/mineai-0.1.4-neoforge-1.21.1.jar"
MINEAI_URL = "https://github.com/ailiujiarui/MineAI/releases/download/v0.1.4-1.21.1/" + PurePosixPath(MINEAI).name
NF_NAME = "neoforge-21.1.267"
NF_INSTALLER = NF_NAME + "-installer.jar"
NF_BASE = "https://maven.neoforged.net/releases"
MC_BASE = "https://libraries.minecraft.net"
SEEDS = (
    ("mc/versions/1.21.1/1.21.1.json", "https://piston-meta.mojang.com/v1/packages/467f556e32880aa59b8eb2d209e83d96202cf94a/1.21.1.json", "1f5f480e653e64eef1a7b68641b7c28dbf3b2a7f2884847a9058c21a7919d991"),
    ("mc/versions/1.21.1/1.21.1.jar", "https://piston-data.mojang.com/v1/objects/30c73b1c5da787909b2f73340419fdf13b9def88/client.jar", "499f6897d1837516680f3114072d8106e11c9adcd933fe5cf051b551089b0c99"),
    (NF_INSTALLER, f"{NF_BASE}/net/neoforged/neoforge/21.1.267/{NF_INSTALLER}", "25bbe66e82205abeccdfd23bdac61e6a8e9ff1333885f3c9f31d392a5ec97e60"),
)
# The official NeoForge installer derives these two files; neither is redistributed.
DERIVED = {
    "mc/libraries/net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar",
    "mc/libraries/net/neoforged/neoforge/21.1.267/neoforge-21.1.267-client.jar",
}

def require(condition, code):
    if not condition:
        raise SystemExit(f"FAIL sdk_inputs_{code}")

def verified(path, digest):
    if path.is_symlink() or not path.is_file():
        return False
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest() == digest

def get(stage, relative, url, digest):
    dest = stage / relative
    dest.parent.mkdir(parents=True, exist_ok=True)
    require(not dest.exists(), "unexpected_existing_input")
    with (stage / "bootstrap-private.log").open("ab") as log:
        rc = subprocess.run([
            "curl", "--proto", "=https", "--proto-redir", "=https", "--fail", "--silent",
            "--show-error", "--location", "--retry", "2", "--connect-timeout", "20",
            "--max-time", "90", "--max-filesize", "100000000", "--output", str(dest), url,
        ], stdout=log, stderr=log, check=False).returncode
    require(rc == 0, "official_download")
    require(verified(dest, digest), "download_digest")

def inputs_manifest():
    locked = {}
    for line in (ROOT / "dependencies.sha256").read_text().splitlines():
        digest, path = line.split("  ", 1)
        require(re.fullmatch("[0-9a-f]{64}", digest) and path not in locked and
                re.fullmatch(r"(?:game/mods|mc/libraries)/[A-Za-z0-9._/+-]+", path) and
                all(p not in ("", ".", "..") for p in path.split("/")), "bad_lock")
        locked[path] = digest
    require(len(locked) == 17 and MINEAI in locked and DERIVED <= locked.keys(), "lock_needs_review")
    return locked

def metadata(stage):
    vanilla = json.loads((stage / SEEDS[0][0]).read_bytes())
    with ZipFile(stage/NF_INSTALLER) as z:
        setup = json.loads(z.read("install_profile.json"))
        neo = json.loads(z.read("version.json"))
    require(vanilla.get("id") == "1.21.1" and neo.get("id") == NF_NAME and
            neo.get("inheritsFrom") == "1.21.1" and setup.get("minecraft") == "1.21.1",
            "upstream_profile")
    by_path = {}
    for data in (vanilla, setup, neo):
        for row in data.get("libraries", []):
            ar = row.get("downloads",{}).get("artifact",{})
            if ar.get("path") and ar.get("url"):
                by_path[ar["path"]] = ar["url"]
    return by_path

def main(stage):
    require(stage.is_dir() and not stage.is_symlink() and not list(stage.iterdir()), "stage_not_fresh")
    pins = inputs_manifest()
    for path, url, digest in SEEDS:
        get(stage,path,url,digest)
    get(stage,MINEAI,MINEAI_URL,pins[MINEAI])
    upstream = metadata(stage)
    for path, digest in pins.items():
        if path == MINEAI or path in DERIVED:
            continue
        lib = path.removeprefix("mc/libraries/")
        url = upstream.get(lib)
        require(url in (f"{MC_BASE}/{lib}",f"{NF_BASE}/{lib}"), "unexpected_library_source")
        get(stage, path, url, digest)
    print("PASS sdk_inputs_official_downloads_pinned", flush=True)
    mc = stage / "mc"
    (mc / "launcher_profiles.json").write_text('{"profiles":{}}\n',encoding="utf8")
    # The official installer prepares a compile classpath in a disposable directory. No game
    # process, auth flag, user account, profile selection, world, or credential is involved.
    with (stage / "installer-private.log").open("wb") as log:
        try:
            r = subprocess.run(["java", "-jar", str(stage / NF_INSTALLER), "--install-client", str(mc)],
                               cwd=stage, stdout=log, stderr=log, timeout=600, check=False)
        except subprocess.TimeoutExpired:
            raise SystemExit("FAIL sdk_inputs_official_installer_timeout") from None
    require(r.returncode == 0 and (mc/"versions"/NF_NAME/(NF_NAME+".json")).is_file(), "official_installer")
    require(all(verified(stage/path,digest) for path,digest in pins.items()), "installed_classpath")
    print("PASS sdk_inputs_all_17_including_derived",flush=True)

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("usage: prepare-sdk-inputs.py EMPTY_EPHEMERAL_DIRECTORY")
    main(Path(sys.argv[1]).absolute())
