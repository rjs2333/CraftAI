#!/usr/bin/env python3
"""Build the independent locator QA jars, never start a client."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
SOURCES=ROOT/"qa/enrichment-locator"
PRODUCT="worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"
NESTED="META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"
MEK="Mekanism-1.21.1-10.7.19.85.jar"
WITNESS="craftai-locator-native-witness.jar"


def require(ok):
    if not ok: raise ValueError("locator QA materialization")


def compile_source(out,classpath,source):
    subprocess.run(["java","--module","jdk.compiler/com.sun.tools.javac.Main","-proc:none","-source","21","-target","21",
                    "-encoding","UTF-8","-cp",os.pathsep.join(map(str,classpath)),"-d",str(out),str(source)],check=True)


def entries(folder):
    return {p.relative_to(folder).as_posix():p.read_bytes() for p in folder.rglob("*.class")}


def write_jar(path,items):
    with ZipFile(path,"x",compression=ZIP_DEFLATED) as jar:
        for name,data in sorted(items.items()): jar.writestr(ZipInfo(name),data,compress_type=ZIP_DEFLATED)


def materialize(a):
    require(a.product.name==PRODUCT and a.mek.name==MEK and not a.game.exists())
    mine=a.inputs/"game/mods"/MINEAI
    cp=[a.inputs/line.split("  ",1)[1] for line in (ROOT/"dependencies.sha256").read_text().splitlines()]
    with TemporaryDirectory(prefix="locator-materialize-") as tmp:
        d=Path(tmp)
        overlay=d/"overlay"
        subprocess.run([sys.executable,"-B",str(SOURCES/"compile_native_overlay.py"),
                        "--craftai",str(a.product),"--locked",str(a.inputs),"--mek",str(a.mek),
                        "--maven-artifact",str(a.maven),"--out",str(overlay)],check=True)
        api=d/"numen-api.jar"
        with ZipFile(mine) as jar: api.write_bytes(jar.read(NESTED))
        compile_source(overlay,[overlay,a.product,api,a.mek,a.maven,*cp],
                       HERE/"overlay/longlong/worksite/LocatorNativeLifecycle.java")
        tests=d/"tests"
        tests.mkdir()
        host_cp=[overlay,a.product,api,a.mek,a.maven,*cp]
        compile_source(tests,host_cp,HERE/"test/longlong/worksite/LocatorLifecycleGateTest.java")
        subprocess.run(["java","-ea","-cp",os.pathsep.join(map(str,[tests,*host_cp])),
                        "longlong.worksite.LocatorLifecycleGateTest"],check=True)
        added=entries(overlay)
        require(len(added)==19 and all(k.startswith(("longlong/worksite/MekanismEnrichmentHostBridge",
                                             "longlong/worksite/EnrichmentLocatorNativeCheck",
                                             "longlong/worksite/LocatorNativeLifecycle")) for k in added))
        with ZipFile(a.product) as current: base={name:current.read(name) for name in current.namelist()}
        require(not set(base).intersection(added))
        mods=a.game/"mods"
        mods.mkdir(parents=True)
        write_jar(mods/PRODUCT,base|added)
        witness=d/"game"
        witness.mkdir()
        compile_source(witness,[mods/PRODUCT,api,a.mek,a.maven,*cp],HERE/"src/craftai/locator/LocatorGameFixture.java")
        write_jar(mods/WITNESS,entries(witness)|{"META-INF/neoforge.mods.toml":(HERE/"resources/META-INF/neoforge.mods.toml").read_bytes()})
        for f in (mine,a.mek): shutil.copyfile(f,mods/f.name)
        require({p.name for p in mods.iterdir()}=={PRODUCT,WITNESS,MINEAI,MEK})
    print("PASS exactly four pinned/thin jars and two isolated witness packages; no game started")
    for f in sorted(mods.iterdir()): print(f"artifact_sha256 {f.name} {hashlib.sha256(f.read_bytes()).hexdigest()}")


if __name__=="__main__":
    cli=argparse.ArgumentParser()
    for name in ("product","inputs","mek","maven","game"): cli.add_argument("--"+name,type=Path,required=True)
    try: materialize(cli.parse_args())
    except Exception: raise SystemExit("FAIL isolated_native_locator_materialization") from None
