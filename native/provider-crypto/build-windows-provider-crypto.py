"""Build the native provider JNI helper for the Windows desktop resources."""

import os
from pathlib import Path
import shutil
import subprocess
import sys


def build(output, arch):
    source = Path(__file__).resolve().parent
    work = output.parents[2] / "provider-security-work"
    work.mkdir(parents=True, exist_ok=True)
    output.parent.mkdir(parents=True, exist_ok=True)
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    ndk_bin = None
    if sdk:
        ndk_bin = next(iter(sorted(Path(sdk).glob("ndk/*/toolchains/llvm/prebuilt/windows-x86_64/bin"), reverse=True)), None)
    if ndk_bin and arch != "x86":
        header = work / "provider_keys_generated.h"
        subprocess.run([sys.executable, str(source / "generate-provider-key-shares.py"), str(header)], check=True)
        obj = work / "provider_jni.obj"
        cpu = "aarch64" if arch == "arm64" else "x86_64"
        subprocess.run([
            str(ndk_bin / "clang.exe"), f"--target={cpu}-pc-windows-msvc", "-O3",
            "-ffreestanding", "-fno-stack-protector", "-fvisibility=hidden",
            "-I", str(work), "-c", str(source / "provider_jni.c"), "-o", str(obj),
        ], check=True)
        subprocess.run([
            str(ndk_bin / "ld.lld.exe"), "-flavor", "link", "/dll", "/noentry",
            "/nodefaultlib", f"/out:{output}", f"/implib:{work / 'anivio_sec.lib'}", str(obj),
        ], check=True)
        return
    cmake = shutil.which("cmake")
    if not cmake:
        raise SystemExit("CMake and the Visual Studio C++ workload are required to build the Windows provider helper.")
    build_dir = work / "cmake"
    generator_arch = {"x64": "x64", "x86": "Win32", "arm64": "ARM64"}[arch]
    subprocess.run([
        cmake, "-S", str(source), "-B", str(build_dir), "-A", generator_arch,
        f"-DPython3_EXECUTABLE={sys.executable}",
    ], check=True)
    subprocess.run([cmake, "--build", str(build_dir), "--config", "Release", "--target", "anivio_sec"], check=True)
    shutil.copyfile(build_dir / "Release" / "anivio_sec.dll", output)


if __name__ == "__main__":
    build(Path(sys.argv[1]).resolve(), sys.argv[2])
