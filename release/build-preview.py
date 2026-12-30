#!/usr/bin/env python3
"""Build the two first-party download assets, without publishing."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def run(*cmd, cwd, capture=False):
    return subprocess.run(cmd, cwd=cwd, check=True, text=True, stdout=subprocess.PIPE if capture else None).stdout


def commit(root):
    if run("git", "status", "--porcelain", cwd=root, capture=True).strip():
        raise ValueError(f"请先提交或移出未提交修改：{root}")
    return run("git", "rev-parse", "HEAD", cwd=root, capture=True).strip()


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def mod_info(jar):
    with zipfile.ZipFile(jar) as archive:
        names = archive.namelist()
        if archive.testzip() is not None or len(names) != len(set(names)):
            raise ValueError("模组 JAR 损坏或包含重复路径")
        allowed = ("longlong/", "assets/", "data/", "META-INF/")
        if any(not name.startswith(allowed) or ".." in PurePosixPath(name).parts or "\\" in name
               for name in names):
            raise ValueError("JAR 含预期之外的文件")
        if any(name.endswith(".jar") for name in names):
            raise ValueError("JAR 不应内嵌第三方模组")
        config = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode())
        mod, = config["mods"]
        if mod["modId"] != "longlong_worksite_observer":
            raise ValueError("不是 ourscraft 模组")
        required = {d["modId"]: d["versionRange"] for d in config["dependencies"][mod["modId"]]
                    if d["type"] == "required"}
        return {"version": mod["version"], "dependencies": required}


def pack_world(world, folder, tracked=None):
    npm = "npm.cmd" if os.name == "nt" else "npm"
    release = json.loads(run(npm, "pack", "--ignore-scripts", "--json",
                             "--cache", str(folder.parent / "npm-cache"),
                             "--pack-destination", str(folder), cwd=world, capture=True))
    entry, = release
    archive = folder / Path(entry["filename"]).name
    allowed = {
        "package/package.json", "package/README.md", "package/NOTICE.md",
        "package/LICENSE", "package/LICENSE.md", "package/CHANGELOG.md",
        "package/docs/first-use.md", "package/docs/game-chat.md", "package/docs/expedition.zh-CN.md",
        "package/docs/windows-install.md", "package/docs/dafeiyu-launcher.md",
        "package/scripts/Install-World.ps1", "package/scripts/windows-world-install.mjs",
        "package/src/dafeiyu-launcher.py", "package/src/GAME_CHAT_PROMPT.md",
        "package/voice/asr.js",
    }
    with tarfile.open(fileobj=io.BytesIO(archive.read_bytes()), mode="r:gz") as tar:
        files = {}
        for file in tar:
            name = file.name
            path = PurePosixPath(name)
            if not file.isfile() or name in files or ".." in path.parts or "\\" in name:
                raise ValueError(f"World 包中出现非普通文件或不合法路径：{name}")
            if tracked is not None and name.removeprefix("package/") not in tracked:
                raise ValueError(f"World 包中出现未跟踪文件：{name}")
            if name not in allowed and not (name.startswith(("package/src/", "package/webui/")) and
                    not any(part.startswith(".") for part in path.parts) and
                    path.suffix in {".js", ".mjs", ".json", ".css", ".svg", ".html"}):
                raise ValueError(f"World 包包含额外文件：{name}")
            files[name] = tar.extractfile(file).read()
        manifest = json.loads(files["package/package.json"])
        if (manifest.get("name") != "cortico-world-craftai" or
                manifest.get("cortico", {}).get("api") != 6 or
                "package/" + manifest["main"].removeprefix("./") not in files):
            raise ValueError("不是可加载的 Ours Craft World API 6 包")
    version = manifest["version"]
    if not re.fullmatch(r"[0-9A-Za-z.-]+", version):
        raise ValueError("World 版本不能用于生成下载文件名")
    output = folder / f"ourscraft-World-{version}.zip"
    with zipfile.ZipFile(output, "w") as preview:
        for name in sorted(files):
            dest = "ourscraft-World/" + name.removeprefix("package/")
            preview.writestr(zipfile.ZipInfo(dest), files[name], compress_type=zipfile.ZIP_DEFLATED)
    archive.unlink()
    return output, {"version": version, "corticoApi": 6}


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--world", type=Path, required=True, help="桌宠扩展仓库 CraftAI-World 的干净检出")
    cli.add_argument("--out", type=Path, required=True, help="尚不存在的候选包输出目录")
    args = cli.parse_args()
    world, out = args.world.resolve(), args.out.resolve()
    if out.exists() or not out.parent.is_dir():
        raise ValueError("请指定尚不存在的输出目录，且父目录已存在")
    mod_sha, world_sha = commit(ROOT), commit(world)
    log = run(sys.executable, "check", cwd=ROOT, capture=True)
    print(log, end="")
    last = log.strip().splitlines()[-1].split()
    if last[:4] != ["PASS", "full", "offline", "build"] or len(last) != 6:
        raise ValueError("正式构建未返回明确 JAR 回执")
    jar = ROOT / last[-1]
    info = mod_info(jar)
    if not re.fullmatch(r"[0-9A-Za-z.-]+", info["version"]):
        raise ValueError("模组版本不能用于生成下载文件名")
    if digest(jar) != last[-2]:
        raise ValueError("JAR 和构建回执不一致")
    with tempfile.TemporaryDirectory(prefix=".craftai-preview-", dir=out.parent) as tmp:
        folder = Path(tmp) / "assets"
        folder.mkdir()
        copied = folder / ("ourscraft-" + info["version"] + "-mc1.21.1.jar")
        shutil.copyfile(jar, copied)
        tracked = set(run("git", "ls-tree", "-r", "--name-only", "-z", world_sha,
                          cwd=world, capture=True).split("\0"))
        extension, ext_info = pack_world(world, folder, tracked)
        data = {"craftai": dict(info, commit=mod_sha, file=copied.name, sha256=digest(copied)),
                "world": dict(ext_info, commit=world_sha, file=extension.name, sha256=digest(extension)),
                "verification": "built; fresh-install acceptance not implied"}
        (folder / "versions.json").write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")
        (folder / "SHA256SUMS.txt").write_text("".join(f"{digest(p)}  {p.name}\n" for p in [copied, extension]))
        shutil.copyfile(ROOT / "docs" / "first-install.zh-CN.md", folder / "首次安装.md")
        if commit(ROOT) != mod_sha or commit(world) != world_sha:
            raise ValueError("打包期间源码发生变化")
        os.rename(folder, out)
    print("候选包构建完成；未发布，也不代表已通过全新实例验收。")


if __name__ == "__main__":
    main()
