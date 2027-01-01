#!/usr/bin/env python3
"""Run the Windows 1.21.1 checks against a local preview, never an installed profile."""
import argparse
from datetime import datetime
import json
import os
from pathlib import Path
import re
import shutil
import socket
import stat
import subprocess
import sys
import time
import uuid
import zipfile

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
MEK = {"machines", "power", "powerhere", "mekskill", "checkupae", "coachmix", "starsmek"}
OPTIONAL = {
    "booknight": ("Patchouli-1.21-88-NEOFORGE.jar",),
    "crewmaid": ("[车万女仆] touhoulittlemaid-1.5.0-neoforge+mc1.21.1-release.jar",),
    "checkupae": ("appliedenergistics2-19.2.11.jar", "guideme-21.1.9.jar"),
    "coachftb": ("architectury-13.0.8-neoforge.jar", "ftb-library-neoforge-2101.1.13.jar",
                 "ftb-teams-neoforge-2101.1.2.jar", "ftb-quests-neoforge-2101.1.9.jar"),
}
OPTIONAL["coachmix"] = OPTIONAL["coachftb"] + OPTIONAL["checkupae"]
OPTIONAL["coachftb"] += ("ftb-filter-system-neoforge-21.1.0.jar", "ftb-xmod-compat-neoforge-21.1.3.jar")
OPTIONAL["starsteam"] = OPTIONAL["coachftb"]
OPTIONAL["starspages"] = OPTIONAL["booknight"]
OPTIONAL["starsfield"] = ("ironfurnaces-neoforge-1.21.1-4.3.0.jar",)
SCENARIOS = sorted(MEK | {"reuse", "full", "guide", "compact", "shop", "visit", "wish", "wishes", "relay",
                          "skills", "journey", "challenge", "survival", "village", "door", "descent",
                          "divert", "bridge", "base", "shift", "kiln", "pantry", "checkup", "coach", "skillcard",
                          "blueprint", "desk", "deskcompact", "night", "together", "crew", "album", "story",
                          "souvenir", "lookout", "commission", "reroute", "outpost", "lanternvillage", "homecoming",
                          "takeaway", "native", "journalbook", "journalfirst", "journalvillage", "journalsettings",
                          "journalcompact", "journalguard", "journalswitch", "journalconsent", "journalaccess",
                          "journalupgrade", "journalpicker", "journalpocket", "journaltitle",
                          "starsatm", "starsworld", "starsworldshore", "starslens", "starslensworld", "starsbook", "starspocket", "starslab", "starstravel",
                          "starsdream", "starsmek", "starsline", "starsaltar", "starsguide", "starsrepeat",
                          "starsupgrade", "starsforget", "starsgraduate", "shore", "shoreold", "shoreatm"} | OPTIONAL.keys())

UPGRADES = {"journalupgrade": "night", "starsupgrade": "journalfirst", "shoreold": "journalfirst"}
COMPACT = {"compact", "deskcompact", "journalcompact", "journalpocket", "starspocket", "starsguide"}
API = "META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar"


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scenario", choices=SCENARIOS)
    parser.add_argument("--jar", type=Path, required=True, help="First-party mod JAR to check")
    parser.add_argument("--runtime", type=Path, required=True, help="Minecraft root with versions/ and libraries/")
    parser.add_argument("--libraries", type=Path, help="Complete launcher libraries if stored separately")
    parser.add_argument("--assets", type=Path, help="Launcher assets if stored separately")
    parser.add_argument("--inputs", type=Path, default=os.environ.get("CRAFTAI_INPUTS", REPO.parent / "inputs"))
    parser.add_argument("--out", type=Path, default=REPO / "build" / "trial")
    parser.add_argument("--from-trial", type=Path, help="A completed isolated night or journalfirst run for its upgrade")
    parser.add_argument("--mekanism", type=Path, help="Mekanism 10.7.14.79 or 10.7.19.85 JAR")
    parser.add_argument("--optional-mods", type=Path, help="Directory containing the named optional fixture jars")
    parser.add_argument("--world", type=Path, default=REPO.parent / "CraftAI-World", help="World source checkout")
    parser.add_argument("--world-package", type=Path, help="Unpacked World directory for the live bridge check")
    args = parser.parse_args()
    if os.name != "nt":
        parser.error("This fixture uses the Windows launcher dependency set.")
    if args.scenario in MEK and not args.mekanism:
        parser.error("This scenario needs --mekanism")
    if args.scenario in OPTIONAL and not args.optional_mods:
        parser.error("This scenario needs --optional-mods")
    if (args.scenario in UPGRADES) != bool(args.from_trial):
        parser.error("Use --from-trial only and always with " + ", ".join(UPGRADES))
    return args


def runtime_files(opts):
    root = opts.runtime.resolve(strict=True)
    versions = root / "versions"
    mc = versions / "1.21.1" / "1.21.1.json"
    nf = versions / "neoforge-21.1.268" / "neoforge-21.1.268.json"
    vanilla = json.loads(mc.read_text(encoding="utf-8"))
    loader = json.loads(nf.read_text(encoding="utf-8"))
    libs = (opts.libraries or root / "libraries").resolve(strict=True)
    deps = {}
    # Resolve Minecraft's libraries first, then the loader's version overrides by G:A:classifier.
    for lib in vanilla["libraries"] + loader["libraries"]:
        group, artifact, _, *extra = lib["name"].split(":")
        classifier = extra[0] if extra else ""
        if "natives-" in classifier and classifier != "natives-windows":
            continue
        rel = lib["downloads"]["artifact"]["path"]
        if "linux-" not in rel and "java-objc" not in rel:
            deps[group, artifact, classifier] = (libs / rel).resolve(strict=True)
    return libs, list(deps.values()), loader, mc.with_suffix(".jar")


def paths(files):
    return os.pathsep.join(f.as_posix() for f in files)


def compile_sources(target, files, classpath):
    out = target / "classes"
    out.mkdir()
    subprocess.run(["javac", "-J-Xmx512m", "-proc:none", "-encoding", "UTF-8",
                    "-cp", paths(classpath), "-d", out, *files], check=True, cwd=target)
    return out


def native_checks(target, classpath):
    tests = sorted((REPO / "test/real-mc").glob("*Test.java"))
    out = compile_sources(target, tests, classpath)
    for test in tests:
        subprocess.run(["java", "-ea", "-Xmx768m", "-cp", paths([out, *classpath]),
                        "longlong.worksite." + test.stem], cwd=target, check=True)
        print("PASS", test.stem, flush=True)


def prepare(target, opts, sdk, runtime):
    game = target / "game"
    mods = game / "mods"
    mods.mkdir(parents=True)
    shutil.copyfile(sdk[0], mods / sdk[0].name)
    shutil.copyfile(opts.jar, mods / "ourscraft.jar")
    if opts.scenario in MEK:
        shutil.copyfile(opts.mekanism, mods / opts.mekanism.name)
    for name in OPTIONAL.get(opts.scenario, ()):
        shutil.copyfile(opts.optional_mods / name, mods / name)
    # The private chat test uses the actual HTTP client from the JAR being exercised.
    sources = sorted(HERE.glob("*.java"))
    if opts.scenario == "reuse":
        sources.extend(sorted((HERE / "mcptest").glob("*.java")))
    out = compile_sources(target, sources, [opts.jar.resolve(), *sdk, *runtime])
    with zipfile.ZipFile(mods / "ourscraft-trial.jar", "x") as trial:
        for f in out.rglob("*.class"):
            trial.write(f, f.relative_to(out).as_posix())
        if opts.scenario == "starslab":
            trial.writestr("data/ourstrial/tags/item/steak.json", '{"values":["minecraft:beef"]}')
        if opts.scenario == "reuse":
            for notice in ("LICENSE", "TEMPLATE_LICENSE.txt"):
                trial.write(HERE / "mcptest" / notice, "META-INF/mcptest/" + notice)
        trial.writestr("META-INF/neoforge.mods.toml", 'modLoader="javafml"\nloaderVersion="[4,)"\n'
                       'license="All Rights Reserved"\n[[mods]]\nmodId="ourstrial"\nversion="1.0"\n')
    compact = opts.scenario in COMPACT
    (game / "options.txt").write_text(
        "version:3955\nskipMultiplayerWarning:true\nshowAutosaveIndicator:false\nonboardAccessibility:false\ntutorialStep:none\n"
        "pauseOnLostFocus:false\nrenderDistance:4\nsimulationDistance:5\nmaxFps:40\nsoundCategory_master:0.0\n"
        + ("guiScale:3\nlang:en_us\n" if compact else "guiScale:2\nlang:zh_cn\n"), encoding="utf-8")
    (game / "scenario.txt").write_text(opts.scenario, encoding="utf-8")
    return game


def arguments(game, opts, libs, runtime, loader):
    assets = (opts.assets or opts.runtime / "assets").resolve(strict=True)
    if not (assets / "indexes/17.json").is_file():
        raise SystemExit("Missing vanilla asset index 17")
    jvm = [a.replace("${library_directory}", libs.as_posix()).replace("${classpath_separator}", os.pathsep)
           .replace("${version_name}", "1.21.1") for a in loader["arguments"]["jvm"]]
    width, height = ("960", "720") if opts.scenario in COMPACT else ("1100", "650")
    return ["-Xmx3G", "-Xms512m", "-Dfile.encoding=UTF-8", "-Duser.language=en", "-Duser.country=US",
            "-Dourscraft.fixture=local-qa", *jvm, "-cp", paths(runtime), loader["mainClass"],
            "--username", "OursTrial", "--version", "1.21.1", "--gameDir", game.as_posix(),
            "--assetsDir", assets.as_posix(), "--assetIndex", "17",
            "--uuid", uuid.uuid5(uuid.NAMESPACE_DNS, "ourscraft.test.invalid").hex,
            "--accessToken", "", "--userType", "legacy", "--versionType", "release",
            "--width", width, "--height", height, *loader["arguments"]["game"]]


def background_client(game, argfile, env):
    """Launch GLFW on a private Windows desktop, never on the interactive desktop."""
    import msvcrt
    import pywintypes
    import win32con
    import win32event
    import win32gui
    import win32process
    import win32service as desktops

    def input_name():
        current = desktops.OpenInputDesktop(0, False, win32con.DESKTOP_READOBJECTS)
        try:
            return desktops.GetUserObjectInformation(current, desktops.UOI_NAME)
        finally:
            current.CloseDesktop()

    def has_game_window(pid):
        try:
            windows = desktop.EnumDesktopWindows()
        except pywintypes.error as error:
            if error.winerror != 0:
                raise
            return False
        return any(win32process.GetWindowThreadProcessId(hwnd)[1] == pid
                   and win32gui.IsWindowVisible(hwnd) and win32gui.GetClassName(hwnd) in ("GLFW", "GLFW30")
                   for hwnd in windows)

    def inherit(stream):
        handle = msvcrt.get_osfhandle(stream.fileno())
        os.set_handle_inheritable(handle, True)
        return handle

    name = "OursCraftTrial" + uuid.uuid4().hex
    desktop = desktops.CreateDesktop(name, 0, win32con.GENERIC_ALL, None)
    try:
        if desktops.GetUserObjectInformation(desktop, desktops.UOI_NAME) != name or name == input_name():
            raise RuntimeError("Could not isolate the trial desktop")
        startup = win32process.STARTUPINFO()
        startup.lpDesktop = name
        startup.dwFlags = win32con.STARTF_USESTDHANDLES
        java = shutil.which("java")
        if not java:
            raise FileNotFoundError("java")
        command = subprocess.list2cmdline([java, "@" + str(argfile)])
        with (game.parent / "desktop.log").open("x", encoding="utf-8") as proof, \
                (game.parent / "console.log").open("xb") as log, open(os.devnull, "rb") as null:
            startup.hStdOutput = startup.hStdError = inherit(log)
            startup.hStdInput = inherit(null)
            process, thread, pid, _ = win32process.CreateProcess(
                java, command, None, None, True, subprocess.CREATE_NO_WINDOW, env, str(game), startup)
            thread.Close()
            try:
                print("Isolated QA PID", pid, file=proof, flush=True)
                observed = False
                deadline = time.monotonic() + 540
                while win32event.WaitForSingleObject(process, 1000) == win32event.WAIT_TIMEOUT:
                    if not observed and has_game_window(pid):
                        if name == input_name():
                            raise RuntimeError("Unexpected input desktop")
                        observed = True
                        print("PASS game GLFW window on separate non-input desktop", file=proof, flush=True)
                    if time.monotonic() >= deadline:
                        raise subprocess.TimeoutExpired(command, 540)
                code = win32process.GetExitCodeProcess(process)
                print("exit=", code, file=proof)
                if not observed:
                    raise RuntimeError("No isolated GLFW window observed; check console.log")
                return code
            finally:
                if win32event.WaitForSingleObject(process, 0) == win32event.WAIT_TIMEOUT:
                    (game / "quit.flag").touch()
                    if win32event.WaitForSingleObject(process, 120000) == win32event.WAIT_TIMEOUT:
                        win32process.TerminateProcess(process, 1)
                process.Close()
    finally:
        desktop.CloseDesktop()


def play(game, opts, args):
    target = game.parent
    argfile = target / "client.args"
    argfile.write_text("\n".join('"' + a + '"' for a in args), encoding="utf-8")
    bridge = None
    env = os.environ.copy()
    studio = opts.scenario in {"starsworld", "starsfield", "starsworldshore", "starslensworld"}
    if studio or opts.scenario in {"bridge", "together"}:
        check = "check-game-activities.mjs"
        if opts.scenario == "together":
            check = "check-together.mjs"
        if studio:
            check = "check-star-studio.mjs"
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            env["CRAFTAI_GAME_CHAT_PORT"] = str(listener.getsockname()[1])
        script = (HERE / "check-shore.mjs" if opts.scenario in {"starsworldshore", "starslensworld"}
                  else opts.world / "scripts" / check).resolve(strict=True)
        package = (opts.world_package or opts.world).resolve(strict=True)
        bridge = subprocess.Popen(["node", script, package], cwd=game, env=env, stdout=subprocess.PIPE,
                                  stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
    try:
        code = background_client(game, argfile, env)
    finally:
        if bridge:
            (game / ("starsworld.end" if studio else "bridge.end")).touch()
            report = bridge.communicate(timeout=30)[0]
            (target / "bridge.log").write_bytes(report)
            print(report.decode("utf-8", "replace"))
    record = game / "results.txt"
    results = record.read_text(encoding="utf-8") if record.is_file() else ""
    for line in results.splitlines():
        if line.startswith(("PASS ", "FAIL ", "starting ")):
            print(line)
    if code or "PASS trial complete" not in results or (bridge and bridge.returncode):
        reason = f"client exit {code}"
        if bridge:
            reason += f", World exit {bridge.returncode}"
        if not record.exists():
            reason += ", stopped before the first in-game receipt"
        raise SystemExit(f"Trial failed ({reason}). Inspect this run's console.log and game/results.txt.")


def carry_only(source, game):
    """No save, profile or approval follows these two explicit exports."""
    for relative, limit in (("carry_skill.txt", 128), ("ourscraft-blueprints/carry_gate.json", 8192)):
        path = source
        for part in [".", *Path(relative).parts]:
            path /= part
            if path.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT:
                raise ValueError("Refusing linked export")
        if not path.is_file() or not 0 < path.stat().st_size <= limit:
            raise ValueError("Invalid export size")
        output = game / relative
        if output.parent != game:
            output.parent.mkdir()
        data = path.read_bytes()
        if relative.endswith(".txt") and any(b < 33 or b > 126 for b in data):
            raise ValueError("Expected a single ASCII card")
        with output.open("xb") as stream:
            stream.write(data)


def copy_night(run, game, source_scene="night"):
    """Bring forward one completed survival fixture. Never open its original save."""
    run = run.resolve(strict=True)
    if source_scene not in UPGRADES.values() or not re.fullmatch(r"[0-9]{8}-[0-9]{6}-" + source_scene, run.name):
        raise ValueError("Expected a timestamped " + source_scene + " trial, not a profile or a save")
    source = run / "game"

    def check(path):
        if path.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT:
            raise ValueError("Linked trial files are not allowed")

    for path in (source, source / "scenario.txt", source / "results.txt", source / "mods",
                 source / "mods/ourscraft-trial.jar", source / "saves", source / "config"):
        check(path)
    lines = (source / "results.txt").read_text(encoding="utf-8").splitlines()
    start = re.match(r"init (Trial[0-9]+) ", lines[0]) if lines else None
    if ((source / "scenario.txt").read_text(encoding="utf-8").strip() != source_scene or not start
            or not any(line.startswith("PASS " + source_scene + " after ") for line in lines)
            or "PASS trial complete" not in lines or any(line.startswith("FAIL ") for line in lines)):
        raise ValueError("Only a successful " + source_scene + " QA run can be upgraded")
    old = source / "saves" / start[1]
    check(old)
    owner = uuid.uuid5(uuid.NAMESPACE_DNS, "ourscraft.test.invalid")
    for path in (old / "playerdata", old / "playerdata" / f"{owner}.dat", old / "level.dat"):
        check(path)

    def checked_files(folder, names):
        for name in names:
            check(Path(folder) / name)
        return {"session.lock"}

    target = game / "saves/TrialUpgrade"
    shutil.copytree(old, target, ignore=checked_files)
    settings = source / "config/craftai-server.toml"
    check(settings)
    (game / "config").mkdir()
    shutil.copyfile(settings, game / "config" / settings.name)
    if source_scene == "journalfirst":
        # Printed tickets live beside saves, not in the upgraded world.
        folder = source / "ourscraft-souvenirs"
        ticket = folder / "ticket-0001.png"
        check(folder)
        check(ticket)
        (game / folder.name).mkdir()
        shutil.copyfile(ticket, game / folder.name / ticket.name)
    (game / "upgrade.txt").write_text("OursTrial:" + source_scene, encoding="utf-8")
    print(f"Copied {run.name}/{start[1]} into the isolated TrialUpgrade slot", flush=True)


def run(opts, exports=None):
    libs, runtime, loader, client = runtime_files(opts)
    sdk = [(opts.inputs / line.split("  ", 1)[1]).resolve(strict=True)
           for line in (REPO / "dependencies.sha256").read_text().splitlines()]
    target = opts.out.resolve() / (datetime.now().strftime("%Y%m%d-%H%M%S-") + opts.scenario)
    target.mkdir(parents=True, exist_ok=False)
    print("Isolated run:", target, flush=True)
    api = target / "numen-api.jar"
    with zipfile.ZipFile(sdk[0]) as mineai:
        api.write_bytes(mineai.read(API))
    sdk.append(api)
    if opts.scenario == "native":
        native_checks(target, [opts.jar.resolve(strict=True), *sdk, *runtime, client.resolve(strict=True)])
        return
    game = prepare(target, opts, sdk, runtime)
    if opts.scenario in UPGRADES:
        copy_night(opts.from_trial, game, UPGRADES[opts.scenario])
    if exports is not None:
        carry_only(exports, game)
    play(game, opts, arguments(game, opts, libs, runtime, loader))
    return game


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    opts = parse_args()
    first = run(opts)
    if opts.scenario == "takeaway":
        if "PASS takeaway after " not in (first / "results.txt").read_text(encoding="utf-8"):
            raise ValueError("Missing in-game export confirmation")
        opts.scenario = "unpack"
        run(opts, first)


if __name__ == "__main__":
    main()
