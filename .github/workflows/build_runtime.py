#!/usr/bin/env python3
"""Builds a runtime zip (PHP, Node.js, ...) for Hex Coder from Termux's aarch64 packages.

Usage:
  build_runtime.py                      PHP (default)
  build_runtime.py --package nodejs --id node --name Node.js --entry bin/node
  build_runtime.py --package python --id python --name Python --entry bin/python3

Termux binaries look for libraries in /data/data/com.termux/..., but Android's linker also
honours LD_LIBRARY_PATH, which the app sets to <runtime>/lib. So we only need to bundle
php and the shared libraries it needs (resolved from the DT_NEEDED entries).

Output:
  dist/<id>-arm64.zip  bin/..., lib/*.so*, php.ini (PHP only)
  runtimes.json        manifest, this runtime's entry is added or replaced

Needs: python3, dpkg-deb and readelf (both present on ubuntu runners).
"""
import argparse
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

REPO = "https://packages.termux.dev/apt/termux-main"
ARCH = "aarch64"
ABI = "arm64-v8a"
RELEASE_BASE = "https://github.com/ToxinAU/Hex-Coder/releases/download/runtimes/"
PREFIX = "data/data/com.termux/files/usr"

PHP_INI = """display_errors=1
error_reporting=E_ALL
date.timezone=UTC
memory_limit=256M
"""


def fetch(url):
    with urllib.request.urlopen(url, timeout=120) as r:
        return r.read()


def parse_index(text):
    packages = {}
    for block in text.split("\n\n"):
        fields = {}
        key = None
        for line in block.splitlines():
            if line.startswith((" ", "\t")) and key:
                fields[key] += "\n" + line
            elif ":" in line:
                key, value = line.split(":", 1)
                fields[key.strip()] = value.strip()
        if "Package" in fields:
            packages[fields["Package"]] = fields
    return packages


def dependencies(fields):
    names = []
    for part in fields.get("Depends", "").split(","):
        part = part.strip()
        if not part:
            continue
        first = part.split("|")[0].strip()
        names.append(re.sub(r"\s*\(.*\)", "", first))
    return names


def resolve(index, root):
    wanted, queue = [], [root]
    while queue:
        name = queue.pop(0)
        if name in wanted or name not in index:
            continue
        wanted.append(name)
        queue.extend(dependencies(index[name]))
    return wanted


def needed_libs(path):
    out = subprocess.run(["readelf", "-d", path], capture_output=True, text=True).stdout
    return re.findall(r"\(NEEDED\)\s+Shared library: \[(.+?)\]", out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--package", default="php", help="Termux package name")
    ap.add_argument("--id", default="php", help="runtime id used by the app")
    ap.add_argument("--name", default="PHP", help="display name")
    ap.add_argument("--entry", default="bin/php", help="executable inside the zip")
    args = ap.parse_args()
    exe_name = os.path.basename(args.entry)

    work = tempfile.mkdtemp()
    index = parse_index(fetch(f"{REPO}/dists/stable/main/binary-{ARCH}/Packages").decode())
    names = resolve(index, args.package)
    print("packages:", ", ".join(names))

    extracted = os.path.join(work, "root")
    os.makedirs(extracted)
    for name in names:
        deb = os.path.join(work, name + ".deb")
        with open(deb, "wb") as f:
            f.write(fetch(f"{REPO}/{index[name]['Filename']}"))
        subprocess.run(["dpkg-deb", "-x", deb, extracted], check=True)

    usr = os.path.join(extracted, PREFIX)
    php = os.path.join(usr, "bin", exe_name)
    if not os.path.isfile(php):
        sys.exit(exe_name + " binary not found in the Termux package")

    # Walk the library closure starting from php.
    libdir = os.path.join(usr, "lib")
    queue = needed_libs(php)

    # Python also needs its standard library; its extension modules (lib-dynload/*.so) pull in
    # more shared libraries, so they are part of the closure too.
    stdlib = None
    if args.id == "python":
        found = sorted(glob.glob(os.path.join(libdir, "python3.*")))
        found = [f for f in found if os.path.isdir(f)]
        if not found:
            sys.exit("python standard library not found in the Termux package")
        stdlib = found[0]
        for so in glob.glob(os.path.join(stdlib, "lib-dynload", "*.so")):
            queue.extend(needed_libs(so))
    chosen = {}
    while queue:
        lib = queue.pop()
        if lib in chosen:
            continue
        candidate = os.path.join(libdir, lib)
        if not os.path.exists(candidate):
            continue  # provided by Android itself (libc, libm, libdl, ...)
        chosen[lib] = os.path.realpath(candidate)
        queue.extend(needed_libs(chosen[lib]))
    print("bundled libraries:", len(chosen))

    os.makedirs("dist", exist_ok=True)
    zip_name = f"{args.id}-arm64.zip"
    zip_path = os.path.join("dist", zip_name)
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        z.write(php, args.entry)
        for lib, real in sorted(chosen.items()):
            z.write(real, "lib/" + lib)
        if args.id == "php":
            z.writestr("php.ini", PHP_INI)
        if stdlib:
            skip = {"test", "tests", "idlelib", "tkinter", "turtledemo", "lib2to3",
                    "__pycache__", "ensurepip", "site-packages"}
            base = os.path.basename(stdlib)
            for dirpath, dirnames, filenames in os.walk(stdlib):
                dirnames[:] = [d for d in dirnames if d not in skip]
                for name in filenames:
                    full = os.path.join(dirpath, name)
                    if os.path.isfile(full):
                        rel = os.path.relpath(full, stdlib)
                        z.write(full, "lib/" + base + "/" + rel)

    digest = hashlib.sha256(open(zip_path, "rb").read()).hexdigest()
    version = index[args.package]["Version"].split("-")[0]
    try:
        manifest = json.load(open("runtimes.json"))
    except (OSError, ValueError):
        manifest = {"runtimes": []}
    manifest["runtimes"] = [r for r in manifest.get("runtimes", []) if r.get("id") != args.id]
    manifest["runtimes"].append({
        "id": args.id,
        "name": args.name,
        "version": version,
        "abis": {ABI: {"url": RELEASE_BASE + zip_name, "sha256": digest, "entry": args.entry}},
    })
    with open("runtimes.json", "w") as f:
        json.dump(manifest, f, indent=2)
        f.write("\n")
    print(args.id, version, "sha256", digest)
    shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
