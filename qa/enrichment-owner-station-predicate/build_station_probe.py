#!/usr/bin/env python3
"""Build and run offline fixture contract only. Does not start game or input."""
import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

import derive
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(derive.BASE))
from materialize import (PRODUCT,MINEAI,MEK,WITNESS,MEK_SHA,MAVEN_SHA,NUMEN_SHA,
                         check,digest,compile_java,classes,write_jar)
sys.path.pop(0)

PREFIX="longlong/worksite/"
REPLACED={PREFIX+"LocatorOwnerInput"+s+".class" for s in ("","$ApprovalStep","$Grant","$Loaded","$NativePermit","$StationAccess")}

def stage(a):
    check(a.destination.is_absolute() and not a.destination.exists() and not a.destination.is_symlink()
          and a.destination.parent.resolve()==a.destination.parent and a.product.name==PRODUCT and a.mek.name==MEK)
    check(digest(a.mek.read_bytes())==MEK_SHA and digest(a.maven.read_bytes())==MAVEN_SHA)
    deps=[]
    for row in (derive.ROOT/"dependencies.sha256").read_text().splitlines():
        sha,name=row.split("  ",1)
        f=a.inputs/name
        check(digest(f.read_bytes())==sha)
        deps.append(f)
    mine=a.inputs/"game/mods"/MINEAI
    with TemporaryDirectory(prefix="craftai-station-predicate-compile-") as directory:
        temp=Path(directory)
        sources=temp/"derived"
        derive.derive(sources)
        api=temp/"numen-api.jar"
        with ZipFile(mine) as z:
            nested=z.read("META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar")
            check(digest(nested)==NUMEN_SHA)
            api.write_bytes(nested)
        cp=[a.product,api,a.mek,a.maven,*deps]
        overlay=temp/"overlay"
        compile_java(overlay,cp,HERE/"StationProbe.java",
                     *(sources/name for name in ("LocatorOwnerInput.java","OwnerLuaInspection.java","MekanismOwnerInputStation.java")),
                     HERE.parent/"enrichment-locator/src/longlong/worksite/MekanismEnrichmentHostBridge.java")
        added=classes(overlay)
        check(REPLACED<=set(added) and all(p in REPLACED or p.startswith(tuple(PREFIX+n for n in
             ("OwnerLuaInspection","MekanismEnrichmentHostBridge","MekanismOwnerInputStation","StationProbe"))) for p in added))
        with ZipFile(a.product) as z:
            check(z.testzip() is None and len(z.namelist())==len(set(z.namelist())))
            product={p:z.read(p) for p in z.namelist()}
        check(set(product)&set(added)==REPLACED and all("LocatorNativeLifecycle" not in p
                  and b"enrichment-locator-host-v1" not in data for p,data in product.items()))
        tests=temp/"tests"
        compile_java(tests,[overlay,*cp],HERE/"StationProbeTest.java")
        subprocess.run(["java","-cp",os.pathsep.join(map(str,[tests,overlay,*cp])),
                        "longlong.worksite.StationProbeTest"],check=True)
        witness=temp/"witness"
        compile_java(witness,[overlay,*cp],sources/"OwnerLuaFixture.java")
        key_tests=temp/"key-tests"
        compile_java(key_tests,[witness,overlay,*cp],derive.BASE/"test/craftai/ownerlua/OwnerLuaConfirmKeysTest.java")
        subprocess.run(["java","-cp",os.pathsep.join(map(str,[key_tests,witness,overlay,*cp])),
                        "craftai.ownerlua.OwnerLuaConfirmKeysTest"],check=True)
        isolated=classes(witness)
        check("craftai/ownerlua/OwnerLuaFixture.class" in isolated and
              all(p.startswith("craftai/ownerlua/OwnerLuaFixture") for p in isolated))
        mods=a.destination/"mods"
        mods.mkdir(parents=True)
        write_jar(mods/PRODUCT,product|added)
        write_jar(mods/WITNESS,isolated|{"META-INF/neoforge.mods.toml":
                  (derive.BASE/"resources/META-INF/neoforge.mods.toml").read_bytes()})
        shutil.copyfile(mine,mods/MINEAI)
        shutil.copyfile(a.mek,mods/MEK)
        for f in sorted(mods.iterdir()): print("artifact_sha256",f.name,digest(f.read_bytes()))
    print("PASS exact isolated four-JAR staging; no game/client/input")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    for arg in ("product","mek","maven","inputs","destination"): p.add_argument("--"+arg,type=Path,required=True)
    try: stage(p.parse_args())
    except (OSError,ValueError,KeyError,subprocess.SubprocessError):
        raise SystemExit("FAIL isolated_station_predicate_materialize") from None
