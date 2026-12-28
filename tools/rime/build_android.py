#!/usr/bin/env python3
"""Build libdeepkey_rime.so (rime_jni.cc + rime_bridge.cc over a static
librime, yaml-cpp, leveldb, marisa-trie, OpenCC, and Boost headers) for the
ABIs the app ships, and copy it into app/src/main/jniLibs/.

Adapted from wasi-master/wmkeyboard native/librime-jni/build.sh (MIT).
Auto-discovers NDK and CMake/Ninja under ANDROID_HOME (or ANDROID_SDK_ROOT)
when ANDROID_NDK / PATH are not explicitly set.

Usage:
    python tools/rime/build_android.py
    python tools/rime/build_android.py --abis arm64-v8a
    DEEPKEY_ABIS="arm64-v8a" python tools/rime/build_android.py
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
import tomllib
import urllib.request
from pathlib import Path
from typing import Callable

RIME_TAG = "1.19.0"
RIME_COMMIT = "49c36d6d1b637962900ac0be4e9fc78b5c09ef33"
# Dependencies pinned to librime's own submodule commits.
DEPS: tuple[tuple[str, str], ...] = (
    ("leveldb", "bb74ef739973a70ca9f0d90788a1da89b788c0ad"),
    ("marisa-trie", "3e87d53b78e15f2f43783d5e376561a8c9722051"),
    ("opencc", "025f371dc76b598d77384fbdab90c937471844d8"),
    ("yaml-cpp", "56e3bb550c91fd7005566f19c079cb7a503223cf"),
)
BOOST_VERSION = "1.92.0"
BOOST_SHA256 = "9bed76128d4e46755dbe818487788c6fceb6f72b378f4daa49b7e1e600d9088d"

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
SOURCE_DIR = (REPO / "native" / "rime").resolve()
VERSION_CATALOG = REPO / "gradle" / "libs.versions.toml"


def version_key(name: str) -> tuple[tuple[int, int | str], ...]:
    """Natural version sort key comparable to `sort -V`."""
    parts = re.split(r"(\d+)", name)
    return tuple((0, int(p)) if p.isdigit() else (1, p) for p in parts if p)


def read_min_sdk() -> int:
    if not VERSION_CATALOG.is_file():
        return 28
    data = tomllib.loads(VERSION_CATALOG.read_text(encoding="utf-8"))
    raw = data.get("versions", {}).get("minSdk")
    return int(raw) if raw is not None else 28


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def retry(label: str, func: Callable[[], None], attempts: int = 5) -> None:
    for attempt in range(1, attempts + 1):
        try:
            func()
            return
        except Exception as exc:
            if attempt == attempts:
                raise SystemExit(f"{label} failed after {attempts} attempts: {exc}") from exc
            wait_s = attempt * 30
            print(f"attempt {attempt} failed ({exc}), retrying in {wait_s} s: {label}", file=sys.stderr)
            time.sleep(wait_s)


def find_ndk(sdk_root: str | None) -> Path:
    ndk_env = os.environ.get("ANDROID_NDK") or os.environ.get("ANDROID_NDK_HOME")
    ndk: Path | None = Path(ndk_env) if ndk_env else None
    if ndk is None and sdk_root:
        ndk_root = Path(sdk_root) / "ndk"
        if ndk_root.is_dir():
            versions = sorted((p for p in ndk_root.iterdir() if p.is_dir()), key=lambda p: version_key(p.name))
            if versions:
                ndk = versions[-1]
    if ndk is None or not (ndk / "build" / "cmake" / "android.toolchain.cmake").is_file():
        raise SystemExit(
            "Android NDK not found. Install NDK (r27+) in ANDROID_HOME/ndk or set ANDROID_NDK."
        )
    return ndk.resolve()


def find_cmake_and_ninja(sdk_root: str | None) -> tuple[Path, Path, dict[str, str]]:
    env = os.environ.copy()
    cmake = shutil.which("cmake", path=env.get("PATH"))
    ninja = shutil.which("ninja", path=env.get("PATH"))
    if (cmake is None or ninja is None) and sdk_root:
        cmake_root = Path(sdk_root) / "cmake"
        if cmake_root.is_dir():
            versions = sorted((p for p in cmake_root.iterdir() if p.is_dir()), key=lambda p: version_key(p.name))
            if versions:
                bin_dir = versions[-1] / "bin"
                if bin_dir.is_dir():
                    env["PATH"] = str(bin_dir) + os.pathsep + env.get("PATH", "")
                    cmake = shutil.which("cmake", path=env["PATH"])
                    ninja = shutil.which("ninja", path=env["PATH"])
    if cmake is None:
        raise SystemExit("cmake not found on PATH or in ANDROID_HOME/cmake")
    if ninja is None:
        raise SystemExit("ninja not found on PATH or in ANDROID_HOME/cmake")
    return Path(cmake).resolve(), Path(ninja).resolve(), env


def find_llvm_strip(ndk: Path) -> Path:
    prebuilt_root = ndk / "toolchains" / "llvm" / "prebuilt"
    exe = "llvm-strip.exe" if os.name == "nt" else "llvm-strip"
    if prebuilt_root.is_dir():
        for cand in sorted(prebuilt_root.iterdir()):
            strip = cand / "bin" / exe
            if strip.is_file():
                return strip.resolve()
    raise SystemExit(f"Could not locate {exe} under {ndk}")


def git_rev_parse(repo_dir: Path) -> str:
    result = subprocess.run(
        ["git", "-C", str(repo_dir), "rev-parse", "HEAD"],
        check=True,
        capture_output=True,
        text=True,
    )
    return result.stdout.strip()


def ensure_librime(src: Path) -> None:
    if not (src / ".git").exists():
        def clone() -> None:
            if src.exists():
                shutil.rmtree(src)
            subprocess.run(
                ["git", "clone", "--quiet", "--depth", "1", "--branch", RIME_TAG,
                 "https://github.com/rime/librime", str(src)],
                check=True,
            )

        def submodules() -> None:
            subprocess.run(
                ["git", "-C", str(src), "submodule", "update", "--init", "--depth", "1",
                 "deps/leveldb", "deps/marisa-trie", "deps/opencc", "deps/yaml-cpp"],
                check=True,
            )

        retry("git clone librime", clone)
        retry("git submodule update", submodules)

    got = git_rev_parse(src)
    if got != RIME_COMMIT:
        raise SystemExit(f"librime is at {got}, expected {RIME_COMMIT}")
    for dep, commit in DEPS:
        dep_got = git_rev_parse(src / "deps" / dep)
        if dep_got != commit:
            raise SystemExit(f"deps/{dep} is at {dep_got}, expected {commit}")

    # Reset any previously applied local patches and re-apply cleanly from native/rime/patches/.
    subprocess.run(["git", "-C", str(src), "checkout", "--", "."], check=True)
    patches_dir = SOURCE_DIR / "patches"
    if patches_dir.is_dir():
        for patch_file in sorted(patches_dir.glob("*.patch")):
            print(f"Applying librime patch: {patch_file.name}")
            subprocess.run(["git", "-C", str(src), "apply", str(patch_file)], check=True)


def ensure_boost(boost_dir: Path, cache: Path, work: Path) -> None:
    if (boost_dir / "libs" / "config" / "include" / "boost" / "config.hpp").is_file():
        return
    tarball = work / f"boost-{BOOST_VERSION}-cmake.tar.xz"
    url = (
        f"https://github.com/boostorg/boost/releases/download/"
        f"boost-{BOOST_VERSION}/boost-{BOOST_VERSION}-cmake.tar.xz"
    )

    def download() -> None:
        with urllib.request.urlopen(url, timeout=120) as resp, tarball.open("wb") as out:
            shutil.copyfileobj(resp, out, length=1024 * 1024)

    retry(f"download {url}", download)
    actual_sha = sha256_file(tarball)
    if actual_sha != BOOST_SHA256:
        raise SystemExit(f"Boost tarball checksum mismatch: got {actual_sha}, expected {BOOST_SHA256}")
    with tarfile.open(tarball, "r:xz") as archive:
        archive.extractall(cache, filter="data")
    tarball.unlink(missing_ok=True)


def prefix_map_flags(work: Path, src: Path, boost: Path, ndk: Path) -> str:
    """Keep build-machine paths out of the library.

    Clang applies the last matching prefix map, so the temp work directory
    comes first.
    """
    mappings = (
        (work, "build"),
        (src, "librime"),
        (boost, "boost"),
        (SOURCE_DIR, "."),
        (ndk, "ndk"),
    )
    return " ".join(f"-ffile-prefix-map={path.resolve().as_posix()}={alias}" for path, alias in mappings)


def tail_file(path: Path, lines: int) -> str:
    if not path.is_file():
        return ""
    content = path.read_text(encoding="utf-8", errors="replace").splitlines()
    return "\n".join(content[-lines:])


def build_abi(
    abi: str,
    *,
    cmake: Path,
    llvm_strip: Path,
    ndk: Path,
    min_sdk: int,
    work: Path,
    src: Path,
    boost: Path,
    out_root: Path,
    env: dict[str, str],
) -> None:
    build_dir = work / f"build-{abi}"
    log_path = work / f"build-{abi}.log"
    map_flags = prefix_map_flags(work, src, boost, ndk)
    toolchain = (ndk / "build" / "cmake" / "android.toolchain.cmake").as_posix()

    configure_cmd = [
        str(cmake),
        "-S", SOURCE_DIR.as_posix(),
        "-B", build_dir.as_posix(),
        "-G", "Ninja",
        # Keeps CMake 4.x compatible with older cmake_minimum_required() inside librime submodules.
        "-DCMAKE_POLICY_VERSION_MINIMUM=3.5",
        f"-DCMAKE_TOOLCHAIN_FILE={toolchain}",
        f"-DANDROID_ABI={abi}",
        f"-DANDROID_PLATFORM=android-{min_sdk}",
        "-DANDROID_STL=c++_static",
        "-DCMAKE_BUILD_TYPE=Release",
        f"-DCMAKE_C_FLAGS={map_flags}",
        f"-DCMAKE_CXX_FLAGS={map_flags}",
        f"-DRIME_SRC={src.resolve().as_posix()}",
        f"-DBOOST_SRC={boost.resolve().as_posix()}",
        f"-DRIME_VERSION={RIME_TAG}",
    ]
    with log_path.open("w", encoding="utf-8") as log_file:
        result = subprocess.run(configure_cmd, stdout=log_file, stderr=subprocess.STDOUT, env=env)
    if result.returncode != 0:
        print(tail_file(log_path, 30), file=sys.stderr)
        raise SystemExit(result.returncode)

    build_cmd = [str(cmake), "--build", build_dir.as_posix(), "--target", "deepkey_rime"]
    with log_path.open("a", encoding="utf-8") as log_file:
        result = subprocess.run(build_cmd, stdout=log_file, stderr=subprocess.STDOUT, env=env)
    if result.returncode != 0:
        print(tail_file(log_path, 40), file=sys.stderr)
        raise SystemExit(result.returncode)

    dest_dir = out_root / abi
    dest_dir.mkdir(parents=True, exist_ok=True)
    dest_so = dest_dir / "libdeepkey_rime.so"
    built_so = build_dir / "libdeepkey_rime.so"
    subprocess.run(
        [str(llvm_strip), "--strip-unneeded", "-o", dest_so.as_posix(), built_so.as_posix()],
        check=True,
        env=env,
    )
    print(f"{abi} libdeepkey_rime.so: {dest_so.stat().st_size} bytes")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Build libdeepkey_rime.so for Android.")
    parser.add_argument(
        "--abis",
        nargs="+",
        help="Target Android ABIs (default: DEEPKEY_ABIS env var or 'arm64-v8a').",
    )
    args = parser.parse_args(argv)

    if args.abis:
        abis = args.abis
    else:
        raw_abis = os.environ.get("DEEPKEY_ABIS", "arm64-v8a")
        abis = [item for item in re.split(r"[\s,]+", raw_abis.strip()) if item]
    if not abis:
        raise SystemExit("No target ABIs specified.")

    min_sdk = read_min_sdk()
    sdk_root = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    ndk = find_ndk(sdk_root)
    cmake, _ninja, env = find_cmake_and_ninja(sdk_root)
    llvm_strip = find_llvm_strip(ndk)

    out_root = Path(os.environ.get("RIME_OUT") or (REPO / "app" / "src" / "main" / "jniLibs")).resolve()
    cache = Path(os.environ.get("RIME_CACHE") or (REPO / ".research" / "rime-cache")).resolve()
    cache.mkdir(parents=True, exist_ok=True)

    src = Path(os.environ.get("RIME_SRC") or (cache / "librime")).resolve()
    boost = Path(os.environ.get("BOOST_SRC") or (cache / f"boost-{BOOST_VERSION}")).resolve()

    cmake_version = subprocess.run(
        [str(cmake), "--version"],
        check=True,
        capture_output=True,
        text=True,
        env=env,
    ).stdout.splitlines()[0]
    print(f"Using NDK={ndk} | ANDROID_PLATFORM=android-{min_sdk} | {cmake_version}")

    with tempfile.TemporaryDirectory(prefix="deepkey-rime-") as tmp_dir:
        work = Path(tmp_dir).resolve()
        ensure_librime(src)
        ensure_boost(boost, cache, work)
        for abi in abis:
            build_abi(
                abi,
                cmake=cmake,
                llvm_strip=llvm_strip,
                ndk=ndk,
                min_sdk=min_sdk,
                work=work,
                src=src,
                boost=boost,
                out_root=out_root,
                env=env,
            )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
