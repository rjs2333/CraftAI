#!/usr/bin/env python3
"""Build only the merge-neutral shared observation witness; do not start the game."""
import hashlib
from pathlib import Path
import os
import subprocess
import sys
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

HERE = Path(__file__).resolve().parent
API = "META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"
API_SHA = "bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e"
MINEAI = "game/mods/mineai-0.1.4-neoforge-1.21.1.jar"
PATCHED = "mc/libraries/net/neoforged/neoforge/21.1.267/neoforge-21.1.267-client.jar"

def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def need(ok, reason):
    if not ok: raise SystemExit(f"FAIL shared_witness_{reason}")

def main(args):
    need(len(args) == 8, "usage_EXPECT_INPUTS_OUT_ARS_CURIOS_GECKOLIB_OCCULTISM_MODONOMICON_SMARTBRAINLIB")
    base, output, *mods = map(Path,args)
    pins = dict(line.split("\t") for line in (HERE/"mod-inputs.tsv").read_text().splitlines())
    need(len(pins)==6 and len(set(mods))==6,"mod_pins")
    mods = [p.resolve(strict=True) for p in mods]
    for (name, expected), path in zip(pins.items(),mods,strict=True):
        need(path.is_file() and sha(path)==expected, "wrong_"+name)
    base = base.resolve(strict=True)
    inputs = {}
    for line in (HERE/"dependencies.sha256").read_text().splitlines():
        digest, file = line.split("  ")
        path = base/file
        need(path.is_file() and sha(path)==digest, "wrong_sdk_input")
        inputs[file] = path
    need(len(inputs)==17, "missing_sdk_input")
    output = output.absolute()
    need(not output.exists() and output.name=="craftai-wave-shared-witness.jar","output")
    with tempfile.TemporaryDirectory(prefix="craftai-wave-witness-") as tmp:
        temp = Path(tmp)
        with ZipFile(inputs[MINEAI]) as z:
            api = temp/"numen-api.jar"
            api.write_bytes(z.read(API))
        need(sha(api)==API_SHA,"wrong_nested_sdk")
        out = temp/"class"
        out.mkdir()
        classpath = [inputs[PATCHED],api,*(p for k,p in inputs.items() if k!=PATCHED),*mods]
        javac = ["java","-Xmx448m","-m","jdk.compiler/com.sun.tools.javac.Main","-proc:none",
                 "-source","21","-target","21","-encoding","UTF-8","-cp",os.pathsep.join(map(str,classpath)),
                 "-d",str(out),*map(str,sorted((HERE/"src").rglob("*.java")))]
        subprocess.run(javac,check=True)
        with ZipFile(output,"x") as z:
            for root in (out,HERE/"resources"):
                for p in sorted(root.rglob("*")):
                    if p.is_file(): z.writestr(ZipInfo(p.relative_to(root).as_posix()), p.read_bytes(), ZIP_DEFLATED)
        with ZipFile(output) as z:
            need(z.testzip() is None and all(n.startswith("craftai/wave/") or n=="META-INF/neoforge.mods.toml"
                                            for n in z.namelist()),"jar_entries")
    print("PASS fixed .267+MineAI and six upstream mods; shared witness compiled only; no game",flush=True)
    print("witness_sha256="+sha(output),flush=True)
if __name__=="__main__":
    main(sys.argv[1:])
