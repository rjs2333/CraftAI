#!/usr/bin/env python3
"""Project verified archived native rows into the production-module's offline harness."""
from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path
import json
import subprocess
import sys
from tempfile import TemporaryDirectory

COMMIT="8f385b8d1270e46aa9db18b14869b9fa236ee370"
SNAPSHOT="77ef7b86718d9e6daa9c897e6b5083a82b7d9034bcb33d4085e5e675008b0ee5"
SOURCE={"repo":"rjs2333/CraftAI-Test-Lab","run":"50634533833","commit":COMMIT,"attempt":1,
        "schema":"craftai-same-world-learning-triad/v1","profile":"locator-seam"}
ROOT=Path(__file__).resolve().parents[2]
VALIDATOR_FILES={
    "locator_seam_capture.py":"5ec5000a995fd88d0343e414a92b166bfddc262b8b6881f6651198cbce6aa514",
    "native_study.py":"e312d7ff853a2644c6e55090f35b8b5d9c3072fd1bf84a175879e4a9513790b2",
    "study.py":"18e01bd28c0e82ad52d1dee2f6ff4e40dc5bf32618297300052b721e62438144",
    "FROZEN-ROUTES.json":"4869351688a9c1bbd679a920a62537ce895e82555c5b099560f1d3848e29fe39",
}


def run(snapshot, reviewed_validator, automatic=False):
    with snapshot.open("rb") as handle:
        raw=handle.read(8193)
    if len(raw)>8192 or sha256(raw).hexdigest()!=SNAPSHOT:
        raise SystemExit("REJECTED unexpected archived snapshot")
    safe=reviewed_validator.resolve()
    for name,expected in VALIDATOR_FILES.items():
        file=safe/name
        if file.is_symlink() or sha256(file.read_bytes()).hexdigest()!=expected:
            raise SystemExit("REJECTED unexpected archived validator")
    sys.path.insert(0,str(safe))
    import locator_seam_capture as previous
    data=previous.decode(raw,SOURCE)
    assert data["triad"]["verified_native_save"] is True and data["revocation"]["lookup_executed"] is False
    views=data["triad"]["observations"]
    assert [x["generation"] for x in views]==[0,0,1] and [x["arm"] for x in views]==["cold","warm","stale-warm"]
    routes=[next(r for r in x["rows"] if r["status"]=="effective_exact") for x in views]
    assert routes[0]==routes[1] and routes[0]["recipe_id"]==routes[2]["recipe_id"]
    assert routes[0]["input_id"]!=routes[2]["input_id"]
    args=[str(r[key]) for r in (routes[0],routes[2]) for key in ("recipe_id","input_id","consume","output","yield")]
    name="AutomaticEnrichmentLocatorTest" if automatic else "EnrichmentLocatorTest"
    with TemporaryDirectory(prefix="enrichment-locator-") as d:
        subprocess.run(["java","--module","jdk.compiler/com.sun.tools.javac.Main","-source","21","-target","21","-proc:none","-d",d,
                        str(ROOT/"src/longlong/learning/EnrichmentLocator.java"),
                        str(ROOT/"test"/f"{name}.java")],check=True)
        subprocess.run(["java","-ea","-cp",d,name,*args],check=True)
    print(json.dumps({"source":"already_closed_native_recipe_projection_with_offline_port_and_scripted_choices",
                      "source_run":int(SOURCE["run"]),"model_requests":0,"new_game_starts":0,
                      "native_history_verified":True,"live_product_bridge_verified":False,
                      "program_auto_registered_in_offline_controller":automatic,"autonomous_model_migration_tested":False}))


if __name__=="__main__":
    cli=ArgumentParser()
    cli.add_argument("snapshot",type=Path)
    cli.add_argument("reviewed_validator",type=Path)
    cli.add_argument("--automatic",action="store_true")
    args=cli.parse_args()
    run(args.snapshot,args.reviewed_validator,args.automatic)
