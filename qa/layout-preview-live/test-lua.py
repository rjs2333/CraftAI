#!/usr/bin/env python3
"""Use actual MineAI Lua VM for synthetic witness schema tests; no native world."""
from pathlib import Path
import hashlib,os,subprocess,sys,tempfile
from zipfile import ZipFile

HERE=Path(__file__).resolve().parent
PRODUCT="385d489bd0a5ac8cd9d8158136b4a93a12e49c6d4dde8483d7e78f24fd35b9c8"
API="META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"
API_SHA="bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e"

def sha(path):
    with path.open("rb") as inp:return hashlib.file_digest(inp,"sha256").hexdigest()
def main(args):
    inputs,stage,product=map(lambda s:Path(s).resolve(strict=True),args)
    assert sha(product)==PRODUCT
    cp=[]
    for row in (stage/"dependencies.sha256").read_text().splitlines():
        h,file=row.split("  ",1)
        item=inputs/file
        assert sha(item)==h
        cp.append(item)
    assert len(cp)==17
    mineai=inputs/"game/mods/mineai-0.1.4-neoforge-1.21.1.jar"
    outjar=stage/"craftai-wave-shared-witness.jar"
    with tempfile.TemporaryDirectory(prefix="layout-witness-offline-") as tmp:
        temp=Path(tmp)
        with ZipFile(mineai) as z:
            data=z.read(API); assert hashlib.sha256(data).hexdigest()==API_SHA
        nested=temp/"api.jar";nested.write_bytes(data)
        libs=os.pathsep.join(str(x) for x in (nested,outjar,product,*cp))
        subprocess.run(["java","-Xmx384m","-m","jdk.compiler/com.sun.tools.javac.Main","-proc:none","-source","21","-target","21",
                        "-encoding","UTF-8","-cp",libs,"-d",tmp,str(HERE/"test/craftai/wave/layout/LayoutLuaEnvelopeTest.java")],check=True)
        subprocess.run(["java","-ea","-Xmx256m","-cp",tmp+os.pathsep+libs,"craftai.wave.layout.LayoutLuaEnvelopeTest"],check=True)
if __name__=="__main__":main(sys.argv[1:])
