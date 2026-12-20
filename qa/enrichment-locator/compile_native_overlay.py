#!/usr/bin/env python3
"""Compile optional typed .267 witness classes only; never starts a Minecraft runtime."""
from argparse import ArgumentParser
from hashlib import sha256
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

ROOT=Path(__file__).resolve().parents[2]
MEK="004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43"
MAVEN="91172bc294d6eab02fc9f45f4ea01fd0e418962d128cf489abea7b6957d988ee"
API="bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e"
OUTER="game/mods/mineai-0.1.4-neoforge-1.21.1.jar"
NESTED="META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"


def check(file,sha):
    if sha256(file.read_bytes()).hexdigest()!=sha:
        raise SystemExit("REJECTED native locator input pin")


def compile_all(args):
    check(args.mek,MEK)
    check(args.maven_artifact,MAVEN)
    pinned=[]
    for row in (ROOT/"dependencies.sha256").read_text().splitlines():
        sha,file=row.split("  ",1)
        path=args.locked/file
        check(path,sha)
        pinned.append(path)
    with ZipFile(args.craftai) as z:
        required={"longlong/worksite/Observer.class","longlong/learning/EnrichmentLocator.class"}
        if not required.issubset(z.namelist()):
            raise SystemExit("REJECTED missing required production classes")
    with TemporaryDirectory(prefix="native-enrichment-compile-") as tmp:
        nested=Path(tmp)/"numen-api.jar"
        with ZipFile(args.locked/OUTER) as game:
            nested.write_bytes(game.read(NESTED))
        check(nested,API)
        args.out.mkdir(mode=0o700)
        sources=ROOT/"qa/enrichment-locator/src/longlong/worksite"
        classpath=os.pathsep.join(str(x) for x in (args.craftai,args.mek,args.maven_artifact,nested,*pinned))
        subprocess.run(["java","--module","jdk.compiler/com.sun.tools.javac.Main","-proc:none",
                        "-source","21","-target","21","-encoding","UTF-8","-cp",classpath,"-d",str(args.out),
                        str(sources/"MekanismEnrichmentHostBridge.java"),str(sources/"EnrichmentLocatorNativeCheck.java")],
                       check=True)
        tests=Path(tmp)/"tests"
        tests.mkdir()
        test_cp=os.pathsep.join((str(args.out),classpath))
        qa=ROOT/"qa/enrichment-locator/test/longlong/worksite/EnrichmentLocatorNativeGateTest.java"
        subprocess.run(["java","--module","jdk.compiler/com.sun.tools.javac.Main","-proc:none",
                        "-source","21","-target","21","-encoding","UTF-8","-cp",test_cp,"-d",str(tests),str(qa)],check=True)
        subprocess.run(["java","-ea","-cp",os.pathsep.join((str(tests),test_cp)),
                        "longlong.worksite.EnrichmentLocatorNativeGateTest"],check=True)
    print("PASS exact .267 + Mek 10.7.19.85 artifact and two native overlay sources compile; no runtime launched")


if __name__=="__main__":
    cli=ArgumentParser()
    for name in ("craftai","locked","mek","maven-artifact","out"):
        cli.add_argument("--"+name,type=Path,required=True)
    compile_all(cli.parse_args())
