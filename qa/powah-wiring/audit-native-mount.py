#!/usr/bin/env python3
"""Read exact published bytecode; no Minecraft or Forge runtime starts."""
import hashlib
from pathlib import Path
import re
import subprocess
import sys

def main(file):
    expected="0e604a7356111c1dd44a00ea42fc1aa960d9faeb978261349df1138fcee4d0b4"
    with file.open("rb") as f:
        if hashlib.file_digest(f,"sha256").hexdigest()!=expected: raise ValueError("pinned_file")
    cmd=["java","-m","jdk.jdeps/com.sun.tools.javap.Main","-p","-c","-classpath",str(file)]
    def code(name):
        return subprocess.run(cmd+[name],check=True,capture_output=True,text=True,timeout=10).stdout
    def body(data,name):
        m=re.search(r"(?m)^  (?:public|protected|private) [^\n]+ "+name+r"\([^\n]*\);\n(.*?)(?=\n  (?:public|protected|private|static)|\Z)",data,re.S)
        if m is None: raise ValueError("native_method")
        return m[1]
    rod=code("owmii.powah.block.energizing.EnergizingRodBlock")
    assert "iconst_1" in body(rod,"checkValidEnergySide")
    survive=body(code("owmii.powah.lib.block.AbstractEnergyBlock"),"canSurvive")
    assert all(x in survive for x in ("BlockStateProperties.FACING","BlockPos.relative","IEnergyConnector","EnergyUtil.hasEnergy"))
    update=body(code("owmii.powah.lib.block.AbstractBlock"),"updateShape")
    assert "canSurvive" in update and "destroyBlock" in update
    cable=code("owmii.powah.block.cable.CableBlock").splitlines()[1]
    orb=code("owmii.powah.block.energizing.EnergizingOrbBlock").splitlines()[1]
    assert "owmii.powah.api.energy.IEnergyConnector" in cable and "owmii.powah.api.energy.IEnergyConnector" not in orb
    cap=body(code("owmii.powah.block.energizing.EnergizingRodTile"),"isEnergyPresent")
    assert "BlockStateProperties.FACING" in cap
    print("PASS pinned Powah native mounting, facing-only FE and unsupported-shape destruction rules")

if __name__=="__main__":
    if len(sys.argv)!=2: raise SystemExit("usage: audit-native-mount.py POWAH_OFFICIAL_JAR")
    try: main(Path(sys.argv[1]))
    except Exception:
        print("FAIL native_mount_audit",file=sys.stderr)
        raise SystemExit(1) from None
