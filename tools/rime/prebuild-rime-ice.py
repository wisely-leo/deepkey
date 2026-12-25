#!/usr/bin/env python3
"""Package the prebuilt rime-ice data shipped inside the IME APK.

The app no longer deploys rime-ice on the device. Instead it extracts this zip
to files/rime/shared, where librime's deployed-resource resolver finds
shared/build as its prebuilt_data_dir fallback.

The build directory is produced by librime itself. Generate it once on an
AVD/device by using the old deploy path, then run this script with --pull (or
--build-dir pointing at the pulled directory). Runtime-only shared files are
taken from the rime-ice source zip so the output is deterministic.

Run from the repository root:

    python tools/rime/prebuild-rime-ice.py --pull
    python tools/rime/prebuild-rime-ice.py --build-dir C:/tmp/rime-build
"""

from __future__ import annotations

import argparse
import hashlib
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_SOURCE = ROOT / "tools" / "rime" / "source" / "rime-ice.zip"
DEFAULT_PATCH = ROOT / "tools" / "rime" / "rime_ice.custom.yaml"
DEFAULT_T9_PATCH = ROOT / "tools" / "rime" / "t9.custom.yaml"
DEFAULT_OUTPUT = ROOT / "app" / "src" / "main" / "assets" / "rime" / "rime-ice-prebuilt.zip"
DEFAULT_MANIFEST = ROOT / "app" / "src" / "main" / "assets" / "rime" / "prebuilt-manifest.properties"
BUILD_SCRIPT = ROOT / "tools" / "rime" / "build_android.py"
MANIFEST_NAME = "manifest.properties"

# Runtime files taken verbatim from the rime-ice source zip. cn_dicts/,
# en_dicts/en*.dict.yaml, double-pinyin cn_en tables, and lua/ are excluded.
RUNTIME_FILES = (
    "custom_phrase.txt",
    "en_dicts/cn_en.txt",
    "LICENSE",
)
RUNTIME_DIRS = (
    "opencc",
)
REQUIRED_BUILD_FILES = (
    "build/default.yaml",
    "build/rime_ice.schema.yaml",
    "build/rime_ice.prism.bin",
    "build/rime_ice.table.bin",
    "build/rime_ice.reverse.bin",
    "build/rime_ice_exact.schema.yaml",
    "build/rime_ice_exact.prism.bin",
    "build/t9.schema.yaml",
    "build/t9.prism.bin",
    "build/t9_exact.schema.yaml",
    "build/t9_exact.prism.bin",
)
LEAKED_FUZZY_DERIVE_RULE = "derive/([tl])eng$/$1en/"
FORBIDDEN_UPSTREAM_ALGEBRA_MARKERS = (
    "derive/([zcs])h([aeiu])$/$1$2h/",
    "derive/([rtypsdghklzcbnm])ao$/$1oa/",
    "derive/([rtysdghklzcn])ong$/$1ogn/",
    "derive/(.+)ong$/$1on/",
    "derive/([rtsdghkzc])o(u|ng)$/$1o/",
    "derive/([qwrtypsdfghjklzxcbnm])([aeio])ng$/$1ng/",
)
REQUIRED_RUNTIME_FILES = (
    "opencc/emoji.json",
    "opencc/emoji.txt",
    "en_dicts/cn_en.txt",
)
FORBIDDEN_PREFIXES = (
    "build/melt_eng.",
    "build/radical_pinyin.",
)
FORBIDDEN_SCHEMA_TOKENS = (
    "melt_eng",
    "radical_pinyin",
    "radical_lookup",
)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_patch_rules(patch_path: Path) -> list[str]:
    """Reads all YAML list entries (`- ...`) declared in a Rime schema patch."""
    rules: list[str] = []
    for raw in patch_path.read_text(encoding="utf-8").splitlines():
        stripped = raw.strip()
        if stripped.startswith("- "):
            rule = stripped[2:].split("#", 1)[0].strip()
            if rule:
                rules.append(rule)
    if not rules:
        raise SystemExit(f"no patch rules found in {patch_path}")
    return rules


def read_rime_version() -> str:
    text = BUILD_SCRIPT.read_text(encoding="utf-8")
    match = re.search(r'^RIME_TAG\s*=\s*"([^"]+)"\s*$', text, re.MULTILINE)
    if not match:
        raise SystemExit(f"could not read RIME_TAG from {BUILD_SCRIPT}")
    return match.group(1)


def pull_build_dir(package: str, adb: str) -> tuple[Path, Path]:
    """Pull a deployed build dir from a debuggable install into a temp dir.

    The first path is left by RimeDeployBuildTest, which is how new prebuilt
    trees are produced now. The second is the legacy on-device deploy output.
    """
    temp = Path(tempfile.mkdtemp(prefix="rime-prebuilt-"))
    for remote in (
        "cache/rime-deploy/user/build",
        "files/rime/user/build",
    ):
        tar_path = temp / (remote.replace("/", "_") + ".tar")
        command = [
            adb,
            "exec-out",
            "run-as",
            package,
            "tar",
            "-cf",
            "-",
            remote,
        ]
        print("running:", " ".join(command))
        with tar_path.open("wb") as output:
            result = subprocess.run(
                command,
                stdout=output,
                stderr=subprocess.DEVNULL,
            )
        if result.returncode != 0 or tar_path.stat().st_size == 0:
            tar_path.unlink(missing_ok=True)
            continue
        extract_root = temp / remote.replace("/", "_")
        extract_root.mkdir()
        try:
            with tarfile.open(tar_path) as archive:
                archive.extractall(extract_root, filter="data")
        except (tarfile.TarError, OSError) as error:
            # Toybox tar writes its "No such file or directory" error to stdout
            # and still exits 0, so the archive can be invalid.
            print(f"skipping {remote}: {error}")
            shutil.rmtree(extract_root, ignore_errors=True)
            tar_path.unlink(missing_ok=True)
            continue
        build = extract_root / remote
        if build.is_dir() and (build / "rime_ice.table.bin").is_file():
            print(f"pulled {remote} to {build}")
            return build, temp
        shutil.rmtree(extract_root, ignore_errors=True)
        tar_path.unlink(missing_ok=True)
    shutil.rmtree(temp, ignore_errors=True)
    raise SystemExit(
        "no deployed build found; run RimeDeployBuildTest after pushing "
        "tools/rime/source/rime-ice.zip to the app's external files dir",
    )


def copy_runtime_files(source: Path, staging: Path) -> None:
    with zipfile.ZipFile(source) as archive:
        names = archive.namelist()
        for name in RUNTIME_FILES:
            if name not in names:
                raise SystemExit(f"source zip is missing {name}")
            target = staging / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(name))
        for directory in RUNTIME_DIRS:
            prefix = directory + "/"
            entries = [name for name in names if name.startswith(prefix) and not name.endswith("/")]
            if not entries:
                raise SystemExit(f"source zip is missing {prefix}")
            for name in entries:
                target = staging / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(archive.read(name))


def copy_build_dir(build: Path, staging: Path) -> None:
    target = staging / "build"
    target.mkdir(parents=True, exist_ok=True)
    files = [path for path in build.rglob("*") if path.is_file()]
    if not files:
        raise SystemExit(f"build dir is empty: {build}")
    for path in files:
        relative = path.relative_to(build)
        destination = target / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, destination)


def build_sha256(build: Path) -> str:
    digest = hashlib.sha256()
    for path in sorted(p for p in build.rglob("*") if p.is_file()):
        relative = path.relative_to(build).as_posix()
        digest.update(relative.encode("utf-8"))
        digest.update(b"\0")
        with path.open("rb") as handle:
            for chunk in iter(lambda: handle.read(1024 * 1024), b""):
                digest.update(chunk)
        digest.update(b"\0")
    return digest.hexdigest()


def uncompressed_bytes(staging: Path) -> int:
    return sum(path.stat().st_size for path in staging.rglob("*") if path.is_file())


def write_manifest(path: Path, values: dict[str, str]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="\n") as handle:
        for key, value in values.items():
            handle.write(f"{key}={value}\n")


def zip_staging(staging: Path, output: Path) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    files = sorted(path for path in staging.rglob("*") if path.is_file())
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for path in files:
            relative = path.relative_to(staging).as_posix()
            info = zipfile.ZipInfo(relative, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, path.read_bytes(), compresslevel=9)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=DEFAULT_SOURCE)
    parser.add_argument("--patch", type=Path, default=DEFAULT_PATCH)
    parser.add_argument("--t9-patch", type=Path, default=DEFAULT_T9_PATCH)
    parser.add_argument("--build-dir", type=Path)
    parser.add_argument("--pull", action="store_true", help="pull files/rime/user/build over adb")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--package", default="com.copydeep.deepkey")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--rime-version")
    parser.add_argument("--asset-version")
    args = parser.parse_args()

    source = args.source.resolve()
    if not source.is_file():
        raise SystemExit(f"source zip not found: {source}")
    patch = args.patch.resolve()
    if not patch.is_file():
        raise SystemExit(f"schema patch not found: {patch}")
    patch_rules = read_patch_rules(patch)
    t9_patch = args.t9_patch.resolve()
    if not t9_patch.is_file():
        raise SystemExit(f"t9 schema patch not found: {t9_patch}")
    t9_patch_rules = read_patch_rules(t9_patch)
    rime_version = args.rime_version or read_rime_version()

    temp_root: Path | None = None
    if args.pull:
        build, temp_root = pull_build_dir(args.package, args.adb)
    elif args.build_dir:
        build = args.build_dir.resolve()
    else:
        raise SystemExit("provide --build-dir or --pull")
    if not build.is_dir():
        raise SystemExit(f"build dir not found: {build}")

    staging = Path(tempfile.mkdtemp(prefix="rime-prebuilt-stage-"))
    try:
        copy_runtime_files(source, staging)
        copy_build_dir(build, staging)

        source_sha = sha256_file(source)
        patch_sha = sha256_file(patch)
        t9_patch_sha = sha256_file(t9_patch)
        build_sha = build_sha256(build)
        asset_version = args.asset_version or (
            f"rime-ice-prebuilt-{source_sha[:12]}-{rime_version}-{build_sha[:8]}"
        )
        size = uncompressed_bytes(staging)
        manifest = {
            "format": "1",
            "assetVersion": asset_version,
            "rimeVersion": rime_version,
            "sourceSha256": source_sha,
            "patchSha256": patch_sha,
            "t9PatchSha256": t9_patch_sha,
            "buildSha256": build_sha,
            "uncompressedBytes": str(size),
        }
        write_manifest(staging / MANIFEST_NAME, manifest)
        write_manifest(args.manifest, manifest)

        missing = [name for name in REQUIRED_BUILD_FILES + REQUIRED_RUNTIME_FILES if not (staging / name).is_file()]
        if missing:
            raise SystemExit(f"staging is missing required files: {missing}")

        compiled_schema = (staging / "build" / "rime_ice.schema.yaml").read_text(encoding="utf-8")
        missing_rules = [rule for rule in patch_rules if rule not in compiled_schema]
        if missing_rules:
            raise SystemExit(
                f"build/rime_ice.schema.yaml is missing patched rules: {missing_rules}; "
                "ensure rime_ice.custom.yaml was pushed before running RimeDeployBuildTest",
            )
        compiled_exact = (staging / "build" / "rime_ice_exact.schema.yaml").read_text(encoding="utf-8")
        missing_exact_rules = [
            rule for rule in patch_rules if not rule.startswith("fuzz/") and rule not in compiled_exact
        ]
        if missing_exact_rules:
            raise SystemExit(
                f"build/rime_ice_exact.schema.yaml is missing patched rules: {missing_exact_rules}",
            )
        for name, text in (
            ("build/rime_ice.schema.yaml", compiled_schema),
            ("build/rime_ice_exact.schema.yaml", compiled_exact),
        ):
            if LEAKED_FUZZY_DERIVE_RULE in text:
                raise SystemExit(f"{name} must not contain leaked fuzzy rule {LEAKED_FUZZY_DERIVE_RULE!r}")
            for marker in FORBIDDEN_UPSTREAM_ALGEBRA_MARKERS:
                if marker in text:
                    raise SystemExit(f"{name} must not contain pruned upstream rule {marker!r}")
        if "fuzz/" in compiled_exact:
            raise SystemExit("build/rime_ice_exact.schema.yaml must not contain fuzz/ rules")

        compiled_t9 = (staging / "build" / "t9.schema.yaml").read_text(encoding="utf-8")
        missing_t9_rules = [rule for rule in t9_patch_rules if rule not in compiled_t9]
        if missing_t9_rules:
            raise SystemExit(
                f"build/t9.schema.yaml is missing patched rules: {missing_t9_rules}; "
                "ensure t9.custom.yaml was pushed before running RimeDeployBuildTest",
            )
        compiled_t9_exact = (staging / "build" / "t9_exact.schema.yaml").read_text(encoding="utf-8")
        missing_t9_exact_rules = [
            rule for rule in t9_patch_rules if not rule.startswith("fuzz/") and rule not in compiled_t9_exact
        ]
        if missing_t9_exact_rules:
            raise SystemExit(
                f"build/t9_exact.schema.yaml is missing patched rules: {missing_t9_exact_rules}",
            )
        if "fuzz/" in compiled_t9_exact:
            raise SystemExit("build/t9_exact.schema.yaml must not contain fuzz/ rules")

        for name, text in (
            ("build/t9.schema.yaml", compiled_t9),
            ("build/t9_exact.schema.yaml", compiled_t9_exact),
        ):
            if "t9_processor" in text:
                raise SystemExit(f"{name} still references unavailable t9_processor")

        for name, text in (
            ("build/rime_ice.schema.yaml", compiled_schema),
            ("build/rime_ice_exact.schema.yaml", compiled_exact),
            ("build/t9.schema.yaml", compiled_t9),
            ("build/t9_exact.schema.yaml", compiled_t9_exact),
        ):
            for token in FORBIDDEN_SCHEMA_TOKENS:
                if token in text:
                    raise SystemExit(
                        f"{name} still references pruned component {token!r}; "
                        "ensure schema patches were applied",
                    )

        forbidden_files = [
            path.relative_to(staging).as_posix()
            for path in staging.rglob("*")
            if path.is_file() and path.relative_to(staging).as_posix().startswith(FORBIDDEN_PREFIXES)
        ]
        if forbidden_files:
            raise SystemExit(f"staging contains pruned build artifacts: {forbidden_files}")

        zip_staging(staging, args.output)
        print(f"assetVersion:    {asset_version}")
        print(f"source sha256:   {source_sha}")
        print(f"patch sha256:    {patch_sha}")
        print(f"t9 patch sha256: {t9_patch_sha}")
        print(f"build sha256:    {build_sha}")
        print(f"uncompressed:    {size / 1048576:.1f} MiB")
        print(f"prebuilt zip:    {args.output} ({args.output.stat().st_size / 1048576:.1f} MiB)")
        print(f"manifest:        {args.manifest}")
        return 0
    finally:
        shutil.rmtree(staging, ignore_errors=True)
        if temp_root is not None:
            shutil.rmtree(temp_root, ignore_errors=True)


if __name__ == "__main__":
    raise SystemExit(main())
