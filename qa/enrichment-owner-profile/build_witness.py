"""Stage four pinned JARs, no amendments to profile and no game/input."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import derive

sys.path.insert(0,str(derive.OLD))
try:
    from materialize import MEK,MAVEN_SHA,MEK_SHA,MINEAI,NUMEN_SHA,check,digest,compile_java,classes,write_jar
finally: sys.path.pop(0)
HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
PRODUCTION="craftai-worksite-observer-0.2.1-flint-trial-enrichment-owner-267.jar"
PIN="c637f27e0b0fdffb6b0da6832c3c396389a78ae3e37010d147b787cefd8ab079"
WITNESS="craftai-owner-profile-observation-witness.jar"
FORBIDDEN=(b"OwnerLuaInspection",b"LocatorOwnerInput",b"LocatorOwnerLocalInput",b"NativePermit",
           b"attachOwner",b"MekanismEnrichmentOwnerProfile",b"MekanismEnrichmentHostBridge",b"java/lang/reflect",
           b"installOwner",b"enableLua",b"java/lang/invoke/MethodHandles$Lookup\x00")

def build(a):
    check(a.stage.is_absolute() and a.stage.parent.resolve()==a.stage.parent and not a.stage.exists() and not a.stage.is_symlink())
    check(a.product.name==PRODUCTION and a.mek.name==MEK and digest(a.product.read_bytes())==PIN
          and digest(a.mek.read_bytes())==MEK_SHA and digest(a.maven.read_bytes())==MAVEN_SHA)
    deps=[]
    for line in (ROOT/"dependencies.sha256").read_text().splitlines():
        sha,name=line.split("  ",1)
        f=a.inputs/name
        check(digest(f.read_bytes())==sha)
        deps.append(f)
    mine=a.inputs/"game/mods"/MINEAI
    with TemporaryDirectory(prefix="craftai-owner-profile-compile-") as folder:
        tmp=Path(folder)
        api=tmp/"numen-api.jar"
        with ZipFile(mine) as z:
            raw=z.read("META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar")
            check(digest(raw)==NUMEN_SHA)
            api.write_bytes(raw)
        cp=[api,a.mek,a.maven,*deps]   # intentionally omit production profile from witness's compiler classpath
        generated=tmp/"OwnerLuaProfileWitness.java"
        generated.write_text(derive.witness(),encoding="utf-8")
        out=tmp/"witness"
        compile_java(out,cp,generated)
        bytecode=classes(out)
        check(bytecode and all(k.startswith("craftai/ownerprofile/OwnerLuaProfileWitness") for k in bytecode)
              and not any(search in v for v in bytecode.values() for search in FORBIDDEN))
        oldtests=derive.OLD/"test/craftai/ownerlua"
        for name in ("OwnerLuaConfirmKeysTest.java","OwnerLuaPoseTest.java"):
            (tmp/name).write_text((oldtests/name).read_text().replace("craftai.ownerlua","craftai.ownerprofile")
                                  .replace("OwnerLuaFixture","OwnerLuaProfileWitness"),encoding="utf-8")
        tests=tmp/"tests"
        compile_java(tests,[out,*cp],HERE/"ProfileWindowTest.java",*(tmp/name for name in
                     ("OwnerLuaConfirmKeysTest.java","OwnerLuaPoseTest.java")))
        for typename in ("ProfileWindowTest","OwnerLuaConfirmKeysTest","OwnerLuaPoseTest"):
            subprocess.run(["java","-cp",os.pathsep.join(map(str,[tests,out,*cp])),
                            "craftai.ownerprofile."+typename],check=True)
        mods=a.stage/"mods"
        mods.mkdir(parents=True)
        manifest=derive.HISTORICAL_MANIFEST.read_bytes().replace(b"craftai_locator_owner_lua_acceptance",
                       b"craftai_owner_profile_witness").replace(b"CraftAI owner-to-Lua seam witness",b"CraftAI production owner profile observation witness")
        write_jar(mods/WITNESS,bytecode|{"META-INF/neoforge.mods.toml":manifest})
        for p in (a.product,mine,a.mek): shutil.copyfile(p,mods/p.name)
        check(digest((mods/a.product.name).read_bytes())==PIN and set(p.name for p in mods.iterdir())=={PRODUCTION,MEK,MINEAI,WITNESS})
        for p in sorted(mods.iterdir()): print("artifact_sha256",p.name,digest(p.read_bytes()))
    print("PASS exact production profile copied byte-for-byte; compile-only public SDK witness without host API")

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    for arg in ("product","inputs","mek","maven","stage"): parser.add_argument("--"+arg,type=Path,required=True)
    try: build(parser.parse_args())
    except (OSError,ValueError,KeyError,subprocess.SubprocessError): raise SystemExit("FAIL isolated_profile_witness") from None
