#!/usr/bin/env python3
"""Local compile/stage only. No launcher, downloads, input, env secrets, or existing saves."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
PRODUCT="worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
MINEAI="mineai-0.1.4-neoforge-1.21.1.jar"
MEK="Mekanism-1.21.1-10.7.19.85.jar"
WITNESS="craftai-locator-owner-lua-seam-witness.jar"
MEK_SHA="004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43"
MAVEN_SHA="91172bc294d6eab02fc9f45f4ea01fd0e418962d128cf489abea7b6957d988ee"
NUMEN_SHA="bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e"


def check(condition):
    if not condition: raise ValueError("owner_lua_seam_materialize")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def compile_java(out,classpath,*sources):
    out.mkdir()
    subprocess.run(["java","-XX:-UsePerfData","--module","jdk.compiler/com.sun.tools.javac.Main","-proc:none","-source","21",
                    "-target","21","-encoding","UTF-8","-cp",os.pathsep.join(map(str,classpath)),"-d",str(out),
                    *map(str,sources)],check=True)


def classes(folder):
    return {f.relative_to(folder).as_posix():f.read_bytes() for f in folder.rglob("*.class")}


def write_jar(out,files):
    with ZipFile(out,"x",compression=ZIP_DEFLATED) as z:
        for p,d in sorted(files.items()): z.writestr(ZipInfo(p),d,compress_type=ZIP_DEFLATED)


def stage(a):
    check(a.game.is_absolute() and not a.game.exists() and not a.game.is_symlink()
          and a.game.parent.resolve()==a.game.parent and a.product.name==PRODUCT and a.mek.name==MEK)
    check(digest(a.mek.read_bytes())==MEK_SHA and digest(a.maven.read_bytes())==MAVEN_SHA)
    deps=(ROOT/"dependencies.sha256").read_text().splitlines()
    inputs=[]
    for row in deps:
        sha,name=row.split("  ",1)
        f=a.inputs/name
        check(digest(f.read_bytes())==sha)
        inputs.append(f)
    mine=a.inputs/"game/mods"/MINEAI
    with TemporaryDirectory(prefix="craftai-owner-lua-seam-") as temp:
        tmp=Path(temp)
        api=tmp/"numen-api.jar"
        with ZipFile(mine) as z:
            nested=z.read("META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar")
        check(digest(nested)==NUMEN_SHA)
        api.write_bytes(nested)
        cp=[a.product,api,a.mek,a.maven,*inputs]
        overlay=tmp/"overlay"
        compile_java(overlay,cp,HERE/"overlay/longlong/worksite/OwnerLuaInspection.java",
                     HERE.parent/"enrichment-locator/src/longlong/worksite/MekanismEnrichmentHostBridge.java",
                     HERE.parent/"enrichment-owner-input/overlay/longlong/worksite/MekanismOwnerInputStation.java")
        tests=tmp/"tests"
        compile_java(tests,[overlay,*cp],HERE/"test/longlong/worksite/OwnerLuaEpochGateTest.java")
        subprocess.run(["java","-cp",os.pathsep.join(map(str,[tests,overlay,*cp])),
                        "longlong.worksite.OwnerLuaEpochGateTest"],check=True)
        additions=classes(overlay)
        check("longlong/worksite/OwnerLuaInspection.class" in additions
              and "longlong/worksite/MekanismEnrichmentHostBridge.class" in additions
              and all(p.startswith(("longlong/worksite/OwnerLuaInspection","longlong/worksite/MekanismEnrichmentHostBridge",
                                    "longlong/worksite/MekanismOwnerInputStation")) for p in additions))
        with ZipFile(a.product) as z:
            check(z.testzip() is None and len(z.namelist())==len(set(z.namelist())))
            product={p:z.read(p) for p in z.namelist()}
        check(set(product).isdisjoint(additions) and all("LocatorNativeLifecycle" not in p
                    and b"enrichment-locator-host-v1" not in data for p,data in product.items()))
        witness=tmp/"witness"
        compile_java(witness,[overlay,*cp],HERE/"src/craftai/ownerlua/OwnerLuaFixture.java")
        key_tests=tmp/"key-tests"
        compile_java(key_tests,[witness,overlay,*cp],*(HERE/"test/craftai/ownerlua"/test for test in
                     ("OwnerLuaConfirmKeysTest.java","OwnerLuaPoseTest.java")))
        subprocess.run(["java","-cp",os.pathsep.join(map(str,[key_tests,witness,overlay,*cp])),
                        "craftai.ownerlua.OwnerLuaConfirmKeysTest"],check=True)
        subprocess.run(["java","-cp",os.pathsep.join(map(str,[key_tests,witness,overlay,*cp])),
                        "craftai.ownerlua.OwnerLuaPoseTest"],check=True)
        isolated=classes(witness)
        check("craftai/ownerlua/OwnerLuaFixture.class" in isolated and
              all(p.startswith("craftai/ownerlua/OwnerLuaFixture") for p in isolated))
        mods=a.game/"mods"
        mods.mkdir(parents=True)
        write_jar(mods/PRODUCT,product|additions)
        write_jar(mods/WITNESS,isolated|{"META-INF/neoforge.mods.toml":(HERE/"resources/META-INF/neoforge.mods.toml").read_bytes()})
        shutil.copyfile(mine,mods/MINEAI)
        shutil.copyfile(a.mek,mods/MEK)
        check(set(x.name for x in mods.iterdir())=={PRODUCT,WITNESS,MINEAI,MEK})
        for f in sorted(mods.iterdir()): print("artifact_sha256",f.name,digest(f.read_bytes()))
    print("PASS exact pinned four-jar isolated QA stage; no game launched")


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    for p in ("product","mek","maven","inputs","game"):
        parser.add_argument("--"+p,type=Path,required=True)
    try: stage(parser.parse_args())
    except (OSError,ValueError,KeyError,subprocess.SubprocessError):
        raise SystemExit("FAIL isolated_owner_lua_seam_materialize") from None
