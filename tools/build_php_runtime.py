#!/usr/bin/env python3
"""Builds the PHP runtime zip for Hex Coder from Termux's aarch64 packages.

Termux binaries look for libraries in /data/data/com.termux/..., but Android's linker also
honours LD_LIBRARY_PATH, which the app sets to <runtime>/lib. So we only need to bundle
php and the shared libraries it needs (resolved from the DT_NEEDED entries).

Output:
  dist/php-arm64.zip   bin/php, lib/*.so*, php.ini
  runtimes.json        updated manifest with the sha256 of the zip

Needs: python3, dpkg-deb and readelf (both present on ubuntu runners).
"""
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
RELEASE_URL = "https://github.com/ToxinAU/Hex-Coder/releases/download/runtimes/php-arm64.zip"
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
    work = tempfile.mkdtemp()
    index = parse_index(fetch(f"{REPO}/dists/stable/main/binary-{ARCH}/Packages").decode())
    names = resolve(index, "php")
    print("packages:", ", ".join(names))

    extracted = os.path.join(work, "root")
    os.makedirs(extracted)
    for name in names:
        deb = os.path.join(work, name + ".deb")
        with open(deb, "wb") as f:
            f.write(fetch(f"{REPO}/{index[name]['Filename']}"))
        subprocess.run(["dpkg-deb", "-x", deb, extracted], check=True)

    usr = os.path.join(extracted, PREFIX)
    php = os.path.join(usr, "bin", "php")
    if not os.path.isfile(php):
        sys.exit("php binary not found in the Termux package")

    # Walk the library closure starting from php.
    libdir = os.path.join(usr, "lib")
    chosen, queue = {}, needed_libs(php)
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
    zip_path = os.path.join("dist", "php-arm64.zip")
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        z.write(php, "bin/php")
        for lib, real in sorted(chosen.items()):
            z.write(real, "lib/" + lib)
        z.writestr("php.ini", PHP_INI)

    digest = hashlib.sha256(open(zip_path, "rb").read()).hexdigest()
    version = index["php"]["Version"].split("-")[0]
    manifest = {
        "runtimes": [
            {
                "id": "php",
                "name": "PHP",
                "version": version,
                "abis": {ABI: {"url": RELEASE_URL, "sha256": digest, "entry": "bin/php"}},
            }
        ]
    }
    with open("runtimes.json", "w") as f:
        json.dump(manifest, f, indent=2)
        f.write("\n")
    print("php", version, "sha256", digest)
    shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
