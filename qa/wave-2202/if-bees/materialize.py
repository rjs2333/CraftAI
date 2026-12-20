#!/usr/bin/env python3
"""Materialize and compile IF+Bees on the pinned shared runner. Never starts Minecraft."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tomllib
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
G = json.loads((HERE / "group.json").read_text())
MODE = G["suite"]
FIRST = "ars_occultism_readonly"
PRODUCT = "worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
WITNESS = "craftai-wave-shared-witness.jar"
MINEAI = "mineai-0.1.4-neoforge-1.21.1.jar"
MINEAI_SHA = "192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969"
CORE = "src/craftai/wave/SharedFixture.java"
MODULES = {
    "industrial": ("src/craftai/wave/industrial/IndustrialFluidLaserCases.java", "IndustrialFluidLaserCases.Case"),
    "bees": ("src/craftai/wave/bees/ProductiveBeesHiveCases.java", "ProductiveBeesHiveCases.Case"),
    "probe": ("src/craftai/wave/ReadonlyProbe.java", "ReadonlyProbe.Plan"),
}
BASE = ("build-witness.py", "check-staged-mods.py", "verify-shared.py", "read_native.py", "run-private.sh",
        "dependencies.sha256", "resources/META-INF/neoforge.mods.toml", CORE, "test-closeout.py")


def need(condition, code):
    if not condition:
        raise ValueError(code)


def sha_bytes(body):
    return hashlib.sha256(body).hexdigest()


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def replace(text, old, new):
    need(text.count(old) == 1, "unexpected_shared_template")
    return text.replace(old, new)


def slice_between(text, start, end, body):
    a = text.index(start)
    b = text.index(end, a)
    need(text.count(start) == 1, "unexpected_shared_template")
    return text[:a] + body + text[b:]


def validate_group():
    seen = set()
    denied = False
    for lane, name, case, status, expected in G["cases"]:
        need(lane in MODULES and re.fullmatch("[A-Z_]+", name) and re.fullmatch("[a-z_]+", case)
             and re.fullmatch("[a-z_]+", status) and case not in seen
             and len(expected) == len(G["result_keys"][lane]) and all(type(v) is int for v in expected),
             "bad_group_case")
        need(not denied or name == "DENIED", "denial_must_be_last")
        need((name == "DENIED") == (status == "unavailable"), "wrong_denial_status")
        denied |= name == "DENIED"
        seen.add(case)
    need(len(seen) == 11 and {r[0] for r in G["cases"] if r[1] == "DENIED"} == {"industrial", "bees"}, "bad_group_roster")


def render_core(text):
    text = replace(text, "import craftai.wave.ars.ArsApparatusCases;\n"
                         "import craftai.wave.occultism.OccultismRitualCases;",
                   "import craftai.wave.industrial.IndustrialFluidLaserCases;\n"
                   "import craftai.wave.bees.ProductiveBeesHiveCases;")
    text = replace(text, f'"{FIRST}"', f'"{MODE}"')
    # The shared contract changed from eager call to Supplier during review. Use the fixed
    # path exclusively; no module may resolve ClientNumenLookup on the logical server thread.
    if "Supplier<LlmToolCall>" not in text:
        text = replace(text, "import java.util.function.Function;", "import java.util.function.Function;\nimport java.util.function.Supplier;")
        text = replace(text, "Program(LlmToolCall call,", "Program(Supplier<LlmToolCall> call,")
        text = replace(text, "List.of(program.call)", "List.of(program.call.get())")
    need("List.of(program.call.get())" in text, "wrong_client_dispatch_contract")
    for name in ("Verify", "Prepare"):
        text = replace(text, "private interface " + name, "interface " + name)
    for name in ("Program", "Case"):
        text = replace(text, "private record " + name + "(", "record " + name + "(")
    rows = [f"            IndustrialBeesCases.{lane}({MODULES[lane][1]}.{name})" for lane, name, *_ in G["cases"]]
    text = slice_between(text, "    private static Case ars(", "    private volatile Binding",
                         "    private static final List<Case> CASES = List.of(\n" + ",\n".join(rows) + ");\n\n")
    text = replace(text, 'List.of("ars_nouveau", "occultism", "curios", "geckolib", "modonomicon", "smartbrainlib")',
                   'List.of("industrialforegoing", "titanium", "productivebees", "productivelib")')
    if '"bag_ledger_enabled", true' not in text:
        text = replace(text, '"sites", List.of(), "radius", 6));',
                       '"sites", List.of(), "radius", 6, "bag_ledger_enabled", true));')
    need(text.count('"bag_ledger_enabled", true') == 1, "wrong_bag_scope")
    return text


def render_verifier(text):
    # Preserve the common closed-save verifier and substitute only evidence fields and roster.
    group_cases = tuple((case, status, tuple(expected)) for _, _, case, status, expected in G["cases"])
    denied_at = next(i for i, r in enumerate(G["cases"]) if r[1] == "DENIED")
    keys = {case: tuple(G["result_keys"][lane]) for lane, _, case, _, _ in G["cases"]}
    text = slice_between(text, "CASES = (", "KEY = re.compile(",
            f"CASES = {group_cases!r}\nRESULT_KEYS = {keys!r}\nDENIED_AT = {denied_at}\n"
            "EVENTS = ['launch','summoned',*(['verified']*DENIED_AT),'revoked',"
            "*(['verified']*(len(CASES)-DENIED_AT)),'saved']\n")
    text = replace(text, f'suite="{FIRST}"', f'suite="{MODE}"')
    old_deny = "AUTHORIZED" if "(i>=AUTHORIZED)" in text else "6"
    text = replace(text, f"(i>={old_deny})", "(i>=DENIED_AT)")
    text = replace(text, f"if i<{old_deny} else", "if i<DENIED_AT else")
    text = slice_between(text, '        got = ((', '        need(got==expected,',
            '        got = tuple(r[k] for k in RESULT_KEYS[case])\n'
            '        need(all(type(value) is int for value in got),"wrong_case_field_type")\n')
    if "zlib.error" not in text and "except Exception:" not in text:
        text = replace(text, "import uuid\n", "import uuid\nimport zlib\n")
        text = replace(text, "struct.error,AttributeError)", "struct.error,AttributeError,zlib.error,RecursionError)")
    if '"bag_ledger_enabled":True' not in text:
        text = replace(text, '"companions":[str(body)],"sites":[],"radius":6}',
                       '"companions":[str(body)],"sites":[],"radius":6,"bag_ledger_enabled":True}')
    text = replace(text, '    need(not_locked(world/"session.lock"),"world_lock_changed")',
        '    need(not any(world.glob("craftai-bag-*.bin")) and not any(world.glob(".bag-*.tmp")),'
        '"readonly_bag_created_history")\n'
        '    need(not_locked(world/"session.lock"),"world_lock_changed")')
    return text


def render_test(text):
    text = replace(text, f'suite="{FIRST}"', f'suite="{MODE}"')
    base = "v.AUTHORIZED" if "if i==v.AUTHORIZED:" in text else "6"
    text = replace(text, f'if i=={base}:', 'if i==v.DENIED_AT:')
    text = replace(text, f'denied=i>={base}', 'denied=i>=v.DENIED_AT')
    if 'cases=8' in text: text = replace(text, 'cases=8', 'cases=len(v.CASES)')
    text = replace(text, 'PASS occultism_denied unavailable', 'PASS pb_scope_denied unavailable')
    if '"bag_ledger_enabled":True' not in text:
        text = replace(text, '"companions":[str(body)],"sites":[],"radius":6}',
                       '"companions":[str(body)],"sites":[],"radius":6,"bag_ledger_enabled":True}')
    text = replace(text, '    assert "PASS pb_scope_denied unavailable" in output.getvalue()',
        '    assert "PASS pb_scope_denied unavailable" in output.getvalue()\n'
        '    history = world/"craftai-bag-negative.bin"\n'
        '    history.write_bytes(b"fixture must not write history")\n'
        '    reject("readonly_bag_created_history")\n'
        '    history.unlink()\n'
        '    probes = {r["data"]["case"]:r["data"]["result"] for r in records if r["event"]=="verified"}\n'
        '    for case, field, bad, code in (("probe_ars_absent","status","unavailable","wrong_case_result"),\n'
        '                                   ("probe_bag_lookup","secondary",0,"wrong_case_data")):\n'
        '        row = probes[case]; before = row[field]; row[field] = bad; write_records()\n'
        '        reject(code)\n'
        '        row[field] = before; write_records()')
    return slice_between(text, '        keys=("pedestalRows"', '        r=dict(',
                         '        keys=v.RESULT_KEYS[case]\n')


def render_build(text):
    text = replace(text, 'len(args) == 8, "usage_EXPECT_INPUTS_OUT_ARS_CURIOS_GECKOLIB_OCCULTISM_MODONOMICON_SMARTBRAINLIB"',
                  'len(args) == 5, "usage_EXPECT_INPUTS_OUT_IF_TITANIUM_BEES"')
    text = replace(text, "len(pins)==6 and len(set(mods))==6", "len(pins)==3 and len(set(mods))==3")
    nested = G["nested_compile"]
    text = replace(text, '        out = temp/"class"',
        f'        with ZipFile(mods[-1]) as z:\n'
        f'            lib = temp/"productivelib.jar"\n'
        f'            lib.write_bytes(z.read({nested["entry"]!r}))\n'
        f'        need(sha(lib)=={nested["sha256"]!r},"wrong_nested_productivelib")\n'
        '        out = temp/"class"')
    text = replace(text, "*mods]", "*mods,lib]")
    text = replace(text, "and six upstream mods", "and three original upstream mods")
    return text


def write(path, body, executable=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x") as stream:
        stream.write(body)
    if executable:
        path.chmod(0o700)


def stage(args):
    validate_group()
    need(not args.output.exists() and not args.output.is_symlink(), "output_not_fresh")
    ref = json.loads((HERE / "source-lock.json").read_text())
    runner = {}
    for name in BASE:
        path = args.shared / name
        runner[name] = path.read_text()
        need(sha(path) == ref["shared"][name], "wrong_base_runner")
    mods = [args.industrial, args.titanium, args.bees]
    for spec, p in zip(G["mods"], mods, strict=True):
        need(p.is_file() and p.name == spec["name"] and sha(p) == spec["sha256"], "wrong_official_mod")
    with ZipFile(mods[-1]) as z:
        nested = G["nested_compile"]
        need(sha_bytes(z.read(nested["entry"])) == nested["sha256"], "wrong_nested_productivelib")
    bodies = {}
    for lane, path in (("industrial", args.industrial_case), ("bees", args.bees_case), ("probe", args.probe_case)):
        need(sha(path) == ref["case_modules"][lane]["sha256"], "wrong_witness_source")
        bodies[lane] = path.read_text()
    need(args.product.name == PRODUCT and sha(args.product) == ref["merged_product"]["sha256"], "wrong_product")
    with ZipFile(args.product) as z:
        metadata = tomllib.loads(z.read("META-INF/neoforge.mods.toml").decode())
        need(metadata["mods"][0]["modId"] == "longlong_worksite_observer"
             and {"longlong/worksite/IndustrialFluidLaserApi.class","longlong/worksite/ProductiveBeesHiveApi.class"}
             .issubset(z.namelist()), "wrong_product")
    input_mineai = args.inputs / "game" / "mods" / MINEAI
    need(sha(input_mineai) == MINEAI_SHA, "wrong_mineai")
    out = args.output
    out.mkdir(mode=0o700)
    overlays = {
        CORE: render_core(runner[CORE]),
        "build-witness.py": render_build(runner["build-witness.py"]),
        "verify-shared.py": render_verifier(runner["verify-shared.py"]),
        "test-closeout.py": render_test(runner["test-closeout.py"]),
        "run-private.sh": replace(replace(runner["run-private.sh"],"ars-occultism-shared-explicit",G["approval"]),FIRST,MODE),
        "check-staged-mods.py": replace(replace(replace(runner["check-staged-mods.py"],
                "len(need)==9","len(need)==6"),"len(staged)==9","len(staged)==6"),
                "shared_stage_exact_nine_mods","shared_stage_exact_six_mods"),
    }
    for name in BASE:
        write(out / name, overlays.get(name,runner[name]), name.endswith(".sh"))
    write(out / "mod-inputs.tsv", "".join(f'{m["id"]}\t{m["sha256"]}\n' for m in G["mods"]))
    write(out / "src/craftai/wave/IndustrialBeesCases.java", (HERE / "IndustrialBeesCases.java").read_text())
    for lane, body in bodies.items():
        write(out / MODULES[lane][0], body)
    game_mods = out / "game" / "mods"
    game_mods.mkdir(mode=0o700, parents=True)
    for p in (input_mineai,args.product,*mods):
        shutil.copyfile(p,game_mods / p.name)
    build = subprocess.run([sys.executable,"-B",str(out / "build-witness.py"),str(args.inputs),str(game_mods / WITNESS),
                            *map(str,mods)],capture_output=True,text=True,check=False)
    need(build.returncode == 0,"witness_compilation_failed")
    print("witness_sha256=" + sha(game_mods/WITNESS))
    print("merged_product_sha256=" + sha(game_mods/PRODUCT))
    print("PASS industrial_bees_offline_staged_only")


def main():
    parser=argparse.ArgumentParser()
    for name in ("shared","industrial-case","bees-case","probe-case","inputs","product","industrial","titanium","bees","output"):
        parser.add_argument("--"+name,type=lambda p:Path(p).absolute(),required=True)
    try:
        stage(parser.parse_args())
    except (OSError, ValueError, KeyError, TypeError, subprocess.CalledProcessError):
        print("FAIL industrial_bees_materialize",file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
