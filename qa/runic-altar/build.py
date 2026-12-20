#!/usr/bin/env python3
"""Compile only the disposable MI altar Lua witness with lock-checked existing inputs."""
import hashlib
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
MINEAI = "mineai-0.1.4-neoforge-1.21.1.jar"
NUMEN_API = "META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"
NUMEN_SHA = "bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e"
MI = "Modern-Industrialization-2.5.14.jar"
MI_SHA = "4325bb5f0ffad602f3d73f2849d94d0abb4344613fc2f21505f1dddf39e5e3b0"
FORBIDDEN = "forbidden_arcanus-1.21.1-2.6.2.jar"
FORBIDDEN_SHA = "b6a37ddceb2d1a4260f2463983c4c24f0835244de4bdcb040027dca89d70772d"
CANDIDATE = "worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def exact(path, expected):
    if not path.is_file() or digest(path) != expected:
        raise ValueError(f"missing or wrong pinned input: {path.name}")
    return path


def main(inputs, mods):
    if not mods.is_dir() or (mods.parent / "saves").exists() or (mods / "craftai-runic-altar-witness.jar").exists():
        raise ValueError("need an unused staging profile and output")
    libs = []
    for line in (ROOT / "dependencies.sha256").read_text().splitlines():
        expected, relative = line.split("  ", 1)
        libs.append(exact(inputs / relative, expected))
    libs.extend((exact(mods / MI, MI_SHA), exact(mods / FORBIDDEN, FORBIDDEN_SHA)))
    candidate = ROOT / "build" / CANDIDATE
    if not candidate.is_file():
        raise ValueError("run the CraftAI full check with these inputs first")
    libs.append(candidate)
    with tempfile.TemporaryDirectory() as directory:
        temp = Path(directory)
        api = temp / "numen-api.jar"
        with zipfile.ZipFile(inputs / "game" / "mods" / MINEAI) as package:
            api.write_bytes(package.read(NUMEN_API))
        libs.append(exact(api, NUMEN_SHA))
        classes = temp / "classes"
        classes.mkdir()
        cmd = [str(Path(os.environ["JAVA_HOME"]) / "bin" / "java"), "-Xmx420m", "-m",
               "jdk.compiler/com.sun.tools.javac.Main", "-proc:none", "-source", "21", "-target", "21",
               "-encoding", "UTF-8", "-cp", os.pathsep.join(map(str, libs)), "-d", str(classes)]
        subprocess.run(cmd + [str(p) for p in sorted((HERE / "src").rglob("*.java"))], check=True)
        with zipfile.ZipFile(mods / "craftai-runic-altar-witness.jar", "x", zipfile.ZIP_DEFLATED) as out:
            for folder in (classes, HERE / "resources"):
                for p in sorted(folder.rglob("*")):
                    if p.is_file():
                        out.writestr(zipfile.ZipInfo(p.relative_to(folder).as_posix()), p.read_bytes(),
                                     compress_type=zipfile.ZIP_DEFLATED)
    print("PASS Lua game witness compilation and packaging against checked .267 inputs")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: build.py INPUTS MODS")
    main(*(Path(value).resolve(strict=True) for value in sys.argv[1:]))
