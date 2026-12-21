"""Build the exact additional production profile offline; no game, launch, network, or credentials."""
import argparse
from contextlib import chdir
import hashlib
import os
from pathlib import Path
import runpy
import shutil
import subprocess
import tempfile
import tomllib
from zipfile import ZIP_DEFLATED,ZipFile,ZipInfo

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
MEK="Mekanism-1.21.1-10.7.19.85.jar"
MEKSHA="004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43"
MAVENSHA="91172bc294d6eab02fc9f45f4ea01fd0e418962d128cf489abea7b6957d988ee"
TEST_RUNTIME={
    "org/apache/logging/log4j/log4j-core/2.22.1/log4j-core-2.22.1.jar":"46dccecac556623d8e2ce8648496824a82951d139062a4e61148aff1a25ed18d",
    "org/ow2/asm/asm/9.10.1/asm-9.10.1.jar":"ed825d10ab1399c8c0cb669e688cf0c8c82629b4c8399b58352b68e92ca10fcb",
    "org/ow2/asm/asm-tree/9.10.1/asm-tree-9.10.1.jar":"3dfb0d5b6a106cd40b5b250e39935fbf2f927f4477546a5369a3ac609cf0506b",
    "org/ow2/asm/asm-commons/9.10.1/asm-commons-9.10.1.jar":"6d0abefb7cbf972ea16edb37ec14835372505063a45f976ab7ea889ed9497895",
    "org/ow2/asm/asm-util/9.10.1/asm-util-9.10.1.jar":"1bb99d091fba2597dc6d51193e9bbcf0d8447e7ed96bd8f0198b18152f09655c",
    "org/ow2/asm/asm-analysis/9.10.1/asm-analysis-9.10.1.jar":"dede75a21306b65974ecd8f87114ff6970f09fb794157a4ca09ab25c888c2bfc",
    "org/apache/logging/log4j/log4j-api/2.22.1/log4j-api-2.22.1.jar":"5d7beae7ff15d8516d6517121d7f12a79a6ac180df64b5fcec55d5be21056e53",
    "net/jodah/typetools/0.6.3/typetools-0.6.3.jar":"408300867804be05d1083cc0287dd3a21295a9e76090e288013ba5a4182dc96d",
}
META="META-INF/neoforge.mods.toml"
OUT="craftai-worksite-observer-0.2.1-flint-trial-enrichment-owner-267.jar"
MANDATE=b'\n[[dependencies.longlong_worksite_observer]]\nmodId="mekanism"\ntype="required"\nversionRange="[10.7.19]"\nordering="AFTER"\nside="CLIENT"\n'

def need(yes):
    if not yes: raise ValueError("unsupported_or_dirty_owner_profile")

def digest(p):
    with p.open("rb") as source: return hashlib.file_digest(source,"sha256").hexdigest()

def build(a):
    need(a.mek.name==MEK and digest(a.mek)==MEKSHA and digest(a.maven)==MAVENSHA)
    need(a.output.is_absolute() and a.output.parent.resolve()==a.output.parent and a.output.name==OUT
         and not a.output.exists() and not a.output.is_symlink())
    extras=[]
    for rel,sha in TEST_RUNTIME.items():
        f=a.test_runtime/rel
        need(digest(f)==sha)
        extras.append(f)
    canonical=runpy.run_path(str(ROOT/"check"))
    os.chdir(ROOT)
    with tempfile.TemporaryDirectory(prefix="owner-native-267-build-") as folder:
        t=Path(folder)
        deps=canonical["dependencies"](a.inputs,t)
        raw=t/"product"; out=t/"profile"
        compile_=canonical["compile_java"]
        compile_(raw,list(map(str,(ROOT/"src").rglob("*.java"))),deps)
        base=canonical["package"](t,raw)
        cp=[base,a.mek,a.maven,*deps]
        compile_(out,list(map(str,(HERE/"src").rglob("*.java"))),cp)
        # NeoForge's SDK test writes logs/latest.log through Log4j. Keep that
        # runtime output in this disposable build directory, not the checkout.
        tests=list((HERE/"test/longlong/worksite").glob("*Test.java"))
        test_classpath=[p.resolve(strict=True) for p in (out,*cp,*extras)]
        with chdir(t):
            canonical["run_tests"](t,"sdk",tests,test_classpath)
        with ZipFile(base) as z:
            need(z.testzip() is None and len(z.namelist())==len(set(z.namelist())))
            files={key:z.read(key) for key in z.namelist()}
        profile={key.relative_to(out).as_posix():key.read_bytes() for key in out.rglob("*.class")}
        allow=("MekanismEnrichmentHostBridge","MekanismEnrichmentOwnerProfile","MekanismOwnerInputStation")
        need(all(f"longlong/worksite/{v}.class" in profile for v in allow)
             and all(key.startswith(tuple(f"longlong/worksite/{v}" for v in allow)) for key in profile)
             and not set(profile)&set(files))
        metadata=files[META]+MANDATE
        meta=tomllib.loads(metadata.decode("utf-8"))
        by={x["modId"]:x for x in meta["dependencies"]["longlong_worksite_observer"]}
        need(by["neoforge"]["versionRange"]=="[21.1.267]" and by["minecraft"]["versionRange"]=="[1.21.1]"
             and by["numen"]["versionRange"]=="[0.1.4]" and by["numen_api"]["versionRange"]=="[0.1.4]"
             and by["mekanism"]["versionRange"]=="[10.7.19]" and by["mekanism"]["side"]=="CLIENT")
        files[META]=metadata
        fn=t/OUT
        with ZipFile(fn,"x",compression=ZIP_DEFLATED) as z:
            for k,v in sorted((files|profile).items()):
                need(not (("Witness" in k) or ("Fixture" in k) or ("OwnerLuaInspection" in k) or
                          ("Probe" in k) or ("StationDiagnostic" in k)) and b"enrichment-locator-host-v1" not in v
                     and (k.endswith(".class") or k==META))
                z.writestr(ZipInfo(k),v,compress_type=ZIP_DEFLATED)
        with ZipFile(fn) as z: need(z.testzip() is None and set(z.namelist())==set(files)|set(profile))
        print("base_sha256",digest(base))
        print("profile_sha256",digest(fn))
        print("entries",len(files),len(profile))
        with a.output.open("xb") as fd, fn.open("rb") as source: shutil.copyfileobj(source,fd)
    print("PASS offline optional client profile, no model/game/QA witness; not a game receipt")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    for arg in ("inputs","mek","maven","test-runtime","output"): p.add_argument("--"+arg,type=Path,required=True)
    try: build(p.parse_args())
    except (OSError,ValueError,KeyError,subprocess.SubprocessError): raise SystemExit("FAIL owner_profile_build") from None
