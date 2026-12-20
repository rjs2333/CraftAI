#!/usr/bin/env python3
"""Provenance and local read boundary against already obtained official AE2 and MineAI jars."""
from pathlib import Path
import hashlib,json,re,subprocess,sys,zipfile

AE2_SHA="219cbf2b3e677567d843ddeea568eda75db35dea545b04b7b904c8587c264077"
MINEAI_SHA="192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969"
EXPECTED={
    "appeng.blockentity.networking.CableBusBlockEntity": {
        "getPart": ["CableBusContainer.getPart"],
    },
    "appeng.parts.CableBusContainer": {
        "getPart": ["CableBusStorage.getCenter"],
    },
    "appeng.parts.AEBasePart": {
        "getGridNode": ["IManagedGridNode.getNode"],
    },
    "appeng.me.GridNode": {
        "getConnections": ["Field connections:", "ImmutableList.copyOf"],
        "getLevel": ["Field level"],
        "hasGridBooted": ["IPathingService.isNetworkBooting"],
        "isPowered": ["IEnergyService.isNetworkPowered"],
        "getUsedChannels": ["Field lastUsedChannels"],
        "getMaxChannels": ["getChannelMode","DENSE_CAPACITY","2147483647"],
    },
    "appeng.me.GridConnection": {
        "getDirection": ["Field fromAtoB", "Direction.getOpposite"],
        "isInWorld": ["Field fromAtoB"],
        "getUsedChannels": ["Field lastUsedChannels"],
    },
    "appeng.me.service.PathingService": {
        "isNetworkBooting": ["Field booting"],
        "getControllerState": ["Field controllerState"],
        "getChannelMode": ["Field channelMode"],
    },
    "appeng.me.service.EnergyService": {
        "isNetworkPowered": ["Field publicHasPower"],
    },
}
FORBIDDEN=["IGrid.getNodes","getOtherSide","getChunk","getBlockState","write","repath","propagate","findConnections","beginVisit"]

def sha(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def javap(j,k):
    return subprocess.check_output(["java","-m","jdk.jdeps/com.sun.tools.javap.Main","-classpath",str(j),"-c","-p",k],text=True)

def accessor(body,method):
    chunks=re.split(r"(?m)(?=^  (?:public |private |protected |static |default |final |synchronized ))",body)
    for s in chunks:
        if s and re.search(r"\b"+method+r"\(",s.splitlines()[0]):
            return s
    raise ValueError("pinned method missing: "+method)

def audit(ae2,mineai):
    if sha(ae2)!=AE2_SHA or sha(mineai)!=MINEAI_SHA:
        raise ValueError("binary pin mismatch")
    with zipfile.ZipFile(ae2) as z:
        meta=z.read("META-INF/neoforge.mods.toml").decode()
        if 'modId="ae2"' not in meta or 'version="19.2.20"' not in meta:
            raise ValueError("mod identity mismatch")
        available=set(z.namelist())
        assert "assets/ae2/blockstates/cable_bus.json" in available
        assert all("appeng/parts/networking/"+name+".class" in available for name in
                   ("GlassCablePart","CoveredCablePart","SmartCablePart","CoveredDenseCablePart","SmartDenseCablePart"))
    checked=[]
    for cl,methods in EXPECTED.items():
        raw=javap(ae2,cl)
        for method,evidence in methods.items():
            s=accessor(raw,method)
            if not all(needle in s for needle in evidence) or any(k in s for k in FORBIDDEN):
                raise ValueError("local accessor boundary differs: "+cl+"#"+method)
            checked.append(cl+"#"+method)
    old=accessor(javap(mineai,"com.dwinovo.numen.plugins.ae2.Ae2NetworkApi"),"describe")
    if "IGrid.getNodes" not in old or "nodeChannels" not in old:
        raise ValueError("existing MineAI network contract changed")
    return {"scope":"binary dependency inspection only; no Minecraft world and no grid executed",
            "ae2_sha256":AE2_SHA,"mineai_sha256":MINEAI_SHA,"bounded_accessors":checked,
            "mineai_existing":"ae2.network.inspect exposes local node/channel stats but traverses grid nodes; not invoked by the new local face probe"}

if __name__=="__main__":
    if len(sys.argv)!=3:raise SystemExit("usage: audit_native.py AE2.jar MineAI.jar")
    print(json.dumps(audit(Path(sys.argv[1]),Path(sys.argv[2])),indent=2))
