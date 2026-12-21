#!/usr/bin/env python3
"""Produce the local witness classes from the exact .268 inputs. No launcher, runtime, or download."""
from pathlib import Path
from zipfile import ZipFile
import argparse
import hashlib
import os
import subprocess
import sys

HERE=Path(__file__).resolve().parent
PATCHED="mc/libraries/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-client.jar"
MINEAI="game/mods/mineai-0.1.4-neoforge-1.21.1.jar"
API="META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"
API_SHA="bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e"
MEK_SHA="004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43"

def need(ok):
    if not ok: raise ValueError("fixture_compile")

def sha(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def prepare(args):
    need(not args.output.exists() and not args.output.is_symlink())
    rows={}
    for line in (HERE.parents[1]/"dependencies.sha256").read_text().splitlines():
        digest,rel=line.split("  ",1)
        p=args.inputs/rel
        need(rel not in rows and p.is_file() and not p.is_symlink() and sha(p)==digest)
        rows[rel]=p
    need(len(rows)==17 and PATCHED in rows and MINEAI in rows and args.mek.is_file()
         and not args.mek.is_symlink() and args.mek.name=="Mekanism-1.21.1-10.7.19.85.jar" and sha(args.mek)==MEK_SHA)
    with ZipFile(rows[MINEAI]) as z: source=z.read(API)
    need(hashlib.sha256(source).hexdigest()==API_SHA)
    args.output.mkdir(mode=0o700,parents=False)
    api=args.output/"numen-api.jar"
    api.write_bytes(source)
    cp=os.pathsep.join(map(str,(rows[PATCHED],api,args.mek,*[p for k,p in rows.items() if k!=PATCHED])))
    destination=args.output/"classes";destination.mkdir()
    sources=sorted((HERE/"src").rglob("*.java"))+sorted((HERE/"test").rglob("*.java"))
    with (args.output/"compile.private.log").open("wb") as log:
        cmd=["java","-m","jdk.compiler/com.sun.tools.javac.Main","-proc:none","-source","21","-target","21","-encoding","UTF-8",
             "-cp",cp,"-d",str(destination),*map(str,sources)]
        need(subprocess.run(cmd,stdout=log,stderr=subprocess.STDOUT,timeout=60).returncode==0)
        ctrl=["java","-cp",os.pathsep.join((str(destination),cp)),"craftai.wave.mekheat.WitnessWireControls"]
        need(subprocess.run(ctrl,stdout=log,stderr=subprocess.STDOUT,timeout=20).returncode==0)
    print("PASS exact .268, original Mekanism .85, native MineAI 0.1.4 witness compile; receipt wire controls passed; no game")

def main():
    parser=argparse.ArgumentParser()
    for n in ("inputs","mek","output"):
        parser.add_argument("--"+n,required=True,type=lambda s:Path(s).absolute())
    try:prepare(parser.parse_args())
    except Exception:
        print("FAIL mek_heat_fixture_compile_only",file=sys.stderr)
        return 1
    return 0
if __name__=="__main__": raise SystemExit(main())
