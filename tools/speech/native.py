"""Build the desktop JNI library using a trusted Unforget Beta source release."""
import argparse
import gzip
import hashlib
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

from cases import ROOT

MODELS = {
    "en-ru-uk.tzf": "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53",
    "silero_vad.onnx": "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--native-cpu", action="store_true", help="Tune for this host CPU (may change decoding)")
    args = parser.parse_args()
    windows = sys.platform == "win32"
    jni = Path(os.environ["JAVA_HOME"]) / "include"
    out = args.output.resolve()
    out.mkdir(exist_ok=True, parents=True)
    with zipfile.ZipFile(args.archive) as source:
        for name, sha in MODELS.items():
            body = source.read(f"app/src/main/assets/{name}.gz")
            if hashlib.sha256(body).hexdigest() != sha:
                raise ValueError(f"Unexpected model: {name}")
            (out / name).write_bytes(gzip.decompress(body))
        for name in source.namelist():
            if name.startswith(("tinyasr/src/", "tinyasr/include/")):
                source.extract(name, out)
    # Compile exactly the app's Rust review code and JNI bridge, with a host target.
    def run(*cmd):
        subprocess.run(cmd, check=True, cwd=out)

    rust = ["rustc", "--edition", "2024", "-C", "opt-level=3", "-C", "panic=abort"]
    if args.native_cpu:
        rust.extend(["-C", "target-cpu=native"])
    run(*rust, "--crate-name", "tinyasr", "--crate-type", "rlib", "--cfg", 'feature="std"',
        "--cfg", 'feature="c-api"', "tinyasr/src/lib.rs", "-o", "libtinyasr.rlib")
    run(*rust, "--extern", "tinyasr=libtinyasr.rlib", "--crate-type", "cdylib",
        ROOT / "native/review.rs", "-o", "review.dll" if windows else "libreview.so")
    bridge = ROOT / "native/bridge.c"
    if windows:
        if not shutil.which("cl"):
            parser.error("Use an x64 Visual Studio developer shell")
        run("cl", "/nologo", "/O2", "/LD", f"/I{jni}", f"/I{jni / 'win32'}", "/Itinyasr/include",
            bridge, "review.dll.lib", "/link", "/OUT:ufvoice.dll")
    else:
        run("cc", "-shared", "-fPIC", "-O2", f"-I{jni}", f"-I{jni / 'linux'}", "-Itinyasr/include",
            bridge, "-L.", "-lreview", "-Wl,-rpath,$ORIGIN", "-o", "libufvoice.so")


if __name__ == "__main__":
    main()
