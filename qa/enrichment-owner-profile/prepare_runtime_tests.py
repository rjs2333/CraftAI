"""Only locked SDK unit-test runtime additions from verified official Minecraft/NeoForge metadata."""
import runpy
from pathlib import Path
import sys

ROOT=Path(__file__).resolve().parents[2]

def prepare(stage):
    if not stage.is_absolute() or not stage.is_dir() or stage.resolve()!=stage:
        raise ValueError("invalid stage")
    locked=runpy.run_path(str(ROOT/"profiles/enrichment-owner-267/build_profile.py"))["TEST_RUNTIME"]
    sdk=runpy.run_path(str(ROOT/"ci/prepare-sdk-inputs.py"))
    upstream=sdk["metadata"](stage)
    for rel,sha in locked.items():
        path=stage/"mc/libraries"/rel
        if path.resolve()!=path or path.is_symlink(): raise ValueError("path")
        if not path.exists():
            url=upstream.get(rel)
            if url not in {f'{sdk["MC_BASE"]}/{rel}',f'{sdk["NF_BASE"]}/{rel}'}:
                raise ValueError("origin")
            sdk["get"](stage,"mc/libraries/"+rel,url,sha)
        if not sdk["verified"](path,sha): raise ValueError("digest")
    print("PASS pinned official SDK test-only libraries")

if __name__=="__main__":
    try:
        if len(sys.argv)!=2: raise ValueError("input")
        prepare(Path(sys.argv[1]))
    except (ValueError,OSError,KeyError): raise SystemExit("FAIL owner_profile_test_runtime") from None
