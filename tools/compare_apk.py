#!/usr/bin/env python3
"""Checks that two APKs hold the same files. Only the signature may differ.

  python3 tools/compare_apk.py published.apk built.apk
"""
import hashlib, re, sys, zipfile

SIGNATURE = re.compile(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$")

def files(path):
    with zipfile.ZipFile(path) as z:
        names = [n for n in z.namelist() if not SIGNATURE.match(n)]
        if len(names) != len(set(names)): sys.exit(f"{path}: has two files with the same name")
        return {n: hashlib.sha256(z.read(n)).hexdigest() for n in names}

a, b = files(sys.argv[1]), files(sys.argv[2])
different = sorted(n for n in a.keys() | b.keys() if a.get(n) != b.get(n))
if different or not a:
    print("DIFFERENT:", *different[:40], sep="\n  ")
    sys.exit(1)
print(f"SAME: all {len(a)} files")
