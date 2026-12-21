"""Rebuild the frozen, opt-in .267 profile. Never reads the current main build files."""
import argparse
import hashlib
import io
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
PROFILE = Path("profiles/enrichment-owner-267")
BASE = "f27fabd71c34bed4b0c867e3eb8d7326d34392d5"
BASE_TREE = "91f391d3e551804e7c260bfaabe34b029c6e97e2"
OBSERVER = "src/longlong/worksite/Observer.java"
OBSERVER_AFTER = "40b0bc1565406f98356eda1d20d2e0c59379d5a1"
BASE_JAR = "worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
BASE_WITH_OVERLAY_SHA = "27dafc4e6f2e605b9730236fe4740ab4f2813c48f10c38e453cad3e573d61c82"
PRODUCT = "craftai-worksite-observer-0.2.1-flint-trial-enrichment-owner-267.jar"
PRODUCT_SHA = "c637f27e0b0fdffb6b0da6832c3c396389a78ae3e37010d147b787cefd8ab079"
BASE_PATHS = ("check", "ci/prepare-sdk-inputs.py", "dependencies.sha256", "origin-entries.sha256",
              "NOTICE.md", "licenses/mineai", "resources", "src", "test")
OVERLAY = (
    "src/longlong/learning/EnrichmentLocator.java",
    "src/longlong/worksite/EnrichmentLocatorLua.java",
    "src/longlong/worksite/LocatorOwnerInput.java",
    "src/longlong/worksite/LocatorOwnerLocalInput.java",
    "src/longlong/worksite/LocatorOwnerWindow.java",
    "src/longlong/worksite/LocatorServerLifecycle.java",
    "src/longlong/worksite/LocatorWorldBoundary.java",
    "test/AutomaticEnrichmentLocatorTest.java",
    "test/EnrichmentLocatorTest.java",
    "test/sdk/EnrichmentLocatorLuaTest.java",
    "test/sdk/LocatorOwnerWindowTest.java",
    "test/sdk/LocatorWorldBoundaryTest.java",
    *(str(PROFILE / path) for path in (
        "build_profile.py",
        "src/longlong/worksite/MekanismEnrichmentHostBridge.java",
        "src/longlong/worksite/MekanismEnrichmentOwnerProfile.java",
        "src/longlong/worksite/MekanismOwnerInputStation.java",
        "test/longlong/worksite/MekanismEnrichmentOwnerProfileTest.java",
    )),
)


def need(condition, explanation):
    if not condition:
        raise ValueError(explanation)


def git(*args, cwd=REPO, data=None):
    return subprocess.run(("git", "--no-replace-objects", *args), cwd=cwd,
                          input=data, capture_output=True, check=True).stdout


def digest(path):
    with path.open("rb") as fd:
        return hashlib.file_digest(fd, "sha256").hexdigest()


def archive(stage, paths):
    try:
        tree = git("rev-parse", "--verify", BASE + "^{tree}").decode("ascii").strip()
    except subprocess.CalledProcessError:
        raise ValueError("缺少固定的 #9 Git 对象；请用完整克隆或按 README 获取该提交") from None
    need(tree == BASE_TREE, "固定基线树不匹配")
    with tarfile.open(fileobj=io.BytesIO(git("archive", "--format=tar", BASE, *paths))) as snapshot:
        need(all(member.isfile() or member.isdir() for member in snapshot), "基线归档文件类型异常")
        snapshot.extractall(stage, filter="data")


def ordinary_file(root, relative):
    for part in Path(relative).parts:
        root /= part
        need(not root.is_symlink(), "profile 不使用链接")
    need(root.is_file(), "profile 文件缺失")
    return root


def stage_overlay(stage):
    root = HERE / "overlay"
    need(root.is_dir() and not root.is_symlink(), "profile overlay 缺失")
    for relative in OVERLAY:
        source = ordinary_file(root, relative)
        out = stage / relative
        out.parent.mkdir(parents=True, exist_ok=True)
        with out.open("xb") as fd:
            fd.write(source.read_bytes())
    patch = ordinary_file(HERE, "observer-registration.patch").read_bytes()
    git("apply", "--check", "--whitespace=error", "-", cwd=stage, data=patch)
    git("apply", "--whitespace=error", "-", cwd=stage, data=patch)
    need(git("hash-object", "--", OBSERVER, cwd=stage).decode("ascii").strip() == OBSERVER_AFTER,
         "Observer 注册不等于已验收源码")


def prepare_inputs(directory):
    need(directory.is_dir() and not directory.is_symlink() and
         directory.resolve() == directory.absolute() and not any(directory.iterdir()), "需要现成的新空 inputs 目录")
    with tempfile.TemporaryDirectory(prefix="craftai-267-inputs-") as temporary:
        stage = Path(temporary)
        archive(stage, ("ci/prepare-sdk-inputs.py", "dependencies.sha256"))
        subprocess.run((sys.executable, "-B", stage / "ci/prepare-sdk-inputs.py", directory.absolute()), check=True)


def build(args):
    output = args.output.absolute()
    need(output.name == PRODUCT and output.parent.is_dir() and output.parent.resolve() == output.parent and
         not output.exists() and not output.is_symlink(), "使用现有目录、固定 JAR 文件名且不要覆盖旧文件")
    with tempfile.TemporaryDirectory(prefix="craftai-267-profile-") as temporary:
        stage = Path(temporary)
        archive(stage, BASE_PATHS)
        stage_overlay(stage)
        inputs, mek, maven, runtime = (p.resolve(strict=True) for p in
                                      (args.inputs, args.mek, args.maven, args.test_runtime))
        subprocess.run((sys.executable, "-B", stage / "check", "all"), cwd=stage,
                       env={**os.environ, "CRAFTAI_INPUTS": str(inputs)}, check=True)
        need(digest(stage / "build" / BASE_JAR) == BASE_WITH_OVERLAY_SHA, "基础 .267 JAR 不等于冻结产物")
        product = stage / PRODUCT
        subprocess.run((sys.executable, "-B", stage / PROFILE / "build_profile.py",
                        "--inputs", inputs, "--mek", mek, "--maven", maven, "--test-runtime", runtime,
                        "--output", product), cwd=stage, check=True)
        need(digest(product) == PRODUCT_SHA, "profile JAR SHA-256 未命中，不交付")
        with output.open("xb") as out, product.open("rb") as source:
            shutil.copyfileobj(source, out)
    print("PASS frozen profile exact SHA-256 " + PRODUCT_SHA)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    prep = sub.add_parser("prepare-inputs", help="调用固定 #9 官方安装器准备空编译依赖目录，可联网，无游戏")
    prep.add_argument("directory", type=Path)
    builder = sub.add_parser("build", help="离线复建、跑普通和 profile 回归、核对准确产物")
    for name in ("inputs", "mek", "maven", "test-runtime", "output"):
        builder.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.action == "prepare-inputs":
            prepare_inputs(args.directory)
        else:
            build(args)
    except ValueError as error:
        raise SystemExit("FAIL frozen .267 profile: " + str(error)) from None
    except (OSError, subprocess.SubprocessError, tarfile.TarError):
        raise SystemExit("FAIL frozen .267 profile: 依赖准备、编译或文件操作失败") from None


if __name__ == "__main__":
    main()
