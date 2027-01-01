#!/usr/bin/env python3
"""Writes phone/src/translate/assets/translate_models.json: which Firefox Translations models the app offers.

Every file is downloaded once here and its SHA-256 goes into the app, so the phone only accepts exactly these
files, whatever the server sends. Run it again to move to newer models, and test before you commit the result.

    python3 tools/firefox_models.py [folder to keep the downloads in]
"""
import gzip, hashlib, json, os, sys, urllib.request

LANGS = "tr ar fa ru uk fr de es it pt nl pl zh ja ko hi ur id".split()
INDEX = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json"
OUT = os.path.join(os.path.dirname(__file__), "..", "phone", "src", "translate", "assets", "translate_models.json")
# Name in Mozilla's index -> name of the file on the phone.
FILES = {"model": "model", "lexicalShortlist": "lex", "vocab": "vocab", "srcVocab": "src", "trgVocab": "trg"}


def get(url, path):
    if not os.path.exists(path):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with urllib.request.urlopen(url, timeout=120) as r, open(path + ".part", "wb") as f:
            while chunk := r.read(1 << 20):
                f.write(chunk)
        os.replace(path + ".part", path)
    return open(path, "rb").read()


def main():
    keep = sys.argv[1] if len(sys.argv) > 1 else "models"
    index = json.load(urllib.request.urlopen(INDEX, timeout=60))
    pairs = {}
    for lang in LANGS:
        for pair in (f"en-{lang}", f"{lang}-en"):
            done = [m for m in index["models"][pair] if m["releaseStatus"] in ("Release", "Release Android")]
            # Android's own choice first, then the better of the two sizes.
            m = max(done, key=lambda m: (m["releaseStatus"] == "Release Android", m["architecture"] != "tiny"))
            files = {}
            for key, f in m["files"].items():
                if key not in FILES:
                    sys.exit(f"{pair}: unknown file kind {key}")
                name = FILES[key]
                packed = get(f"{index['baseUrl']}/{f['path']}", os.path.join(keep, pair, name + ".gz"))
                data = gzip.decompress(packed)
                sha = hashlib.sha256(data).hexdigest()
                if f.get("uncompressedHash") not in (None, sha):
                    sys.exit(f"{pair}: {name} doesn't match Mozilla's own checksum")
                open(os.path.join(keep, pair, name), "wb").write(data)
                files[name] = {"path": f["path"], "size": len(data), "packed": len(packed), "sha256": sha}
            if "vocab" not in files and not ("src" in files and "trg" in files):
                sys.exit(f"{pair}: no vocabulary")
            pairs[pair] = files
            print(pair, m["architecture"], m["releaseStatus"], round(sum(x["packed"] for x in files.values()) / 1e6, 1), "MB")
    out = {"source": "https://github.com/mozilla/translations", "license": "MPL-2.0", "base": index["baseUrl"], "pairs": pairs}
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, indent=1)
        f.write("\n")


main()