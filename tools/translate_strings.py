#!/usr/bin/env python3
"""Fills missing Android string translations with a local LLM (any OpenAI-compatible endpoint).

  python tools/translate_strings.py app/src/main/res tr es fr ar fa ru zh

Reads values/strings.xml (English), finds keys missing in each values-<lang>/strings.xml, asks the
model in batches, checks that placeholders (%1$s, %d, \\n) survived, and appends the good ones.
Anything that fails the check is left out, so Android falls back to English for it.
"""
import argparse, json, os, re, sys, urllib.request
from xml.sax.saxutils import escape, unescape

NAMES = {"tr": "Turkish", "es": "Spanish", "fr": "French", "ar": "Arabic", "fa": "Persian (Farsi)",
         "ru": "Russian", "zh": "Simplified Chinese"}
DIRS = {"zh": "values-zh-rCN"}
STR = re.compile(r'<string name="([^"]+)"([^>]*)>(.*?)</string>', re.S)
PH = re.compile(r'%(?:\d+\$)?[sdf]|%%|\\n')

def load(path):
    if not os.path.exists(path): return {}
    return {k: v for k, attrs, v in STR.findall(open(path, encoding="utf-8").read()) if 'translatable="false"' not in attrs}

def decode(v):   # resource text -> plain text the model sees (keeps \n as two characters)
    return unescape(v).replace("\\'", "'").replace('\\"', '"').lstrip("\\") if v[:2] in ("\\@", "\\?") else unescape(v).replace("\\'", "'").replace('\\"', '"')

def encode(t):   # plain text -> resource text
    t = escape(t).replace("'", "\\'").replace('"', '\\"')
    return "\\" + t if t[:1] in "@?" else t

def ask(endpoint, model, lang, batch):
    prompt = (f"Translate the values of this JSON object from English to {NAMES[lang]} for an Android app's UI "
              "(SimBridge: links a SIM phone to a main phone). Keep keys unchanged. Keep placeholders like %1$s, %2$s, %d "
              "and the two-character sequence \\n exactly. Keep product names (SimBridge, Shizuku, SIP, PBX, baresip, Wi-Fi, "
              "Tailscale, SMS, MMS, Android) as they are. Use short, natural wording. Reply with only the JSON object.\n\n"
              + json.dumps(batch, ensure_ascii=False, indent=0))
    body = {"model": model, "temperature": 0.2, "messages": [{"role": "user", "content": prompt}],
            "response_format": {"type": "json_object"}}
    req = urllib.request.Request(endpoint, json.dumps(body).encode(), {"Content-Type": "application/json"})
    out = json.load(urllib.request.urlopen(req, timeout=600))["choices"][0]["message"]["content"]
    out = out[out.find("{"): out.rfind("}") + 1]
    return json.loads(out)

def ok(src, dst):
    if not (isinstance(dst, str) and dst.strip()): return False
    if sorted(PH.findall(src)) != sorted(PH.findall(dst)): return False
    # Came back untranslated (and it is real text, not a name or symbol): try again.
    if dst.strip() == src.strip() and len(re.findall(r"[A-Za-z]", src)) > 3: return False
    return True

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("res"); ap.add_argument("langs", nargs="+")
    ap.add_argument("--endpoint", default="http://127.0.0.1:8089/v1/chat/completions")
    ap.add_argument("--model", default="auto"); ap.add_argument("--batch", type=int, default=25)
    ap.add_argument("--redo", action="store_true", help="translate every key again, replacing what is there")
    a = ap.parse_args()
    en = load(os.path.join(a.res, "values", "strings.xml"))
    for lang in a.langs:
        path = os.path.join(a.res, DIRS.get(lang, "values-" + lang), "strings.xml")
        have = {} if a.redo else load(path)
        todo = {k: decode(v) for k, v in en.items() if k not in have}
        done, bad = {}, []
        keys = list(todo)
        for i in range(0, len(keys), a.batch):
            chunk = {k: todo[k] for k in keys[i:i + a.batch]}
            try: res = ask(a.endpoint, a.model, lang, chunk)
            except Exception as e: print(lang, "batch failed:", e, flush=True); res = {}
            for k, src in chunk.items():
                if ok(src, res.get(k)): done[k] = res[k]
                else: bad.append(k)
            print(f"{lang}: {min(i + a.batch, len(keys))}/{len(keys)}", flush=True)
        # one retry, one string at a time, for the ones that failed the check
        for k in list(bad):
            try:
                r = ask(a.endpoint, a.model, lang, {k: todo[k]})
                if ok(todo[k], r.get(k)): done[k] = r[k]; bad.remove(k)
            except Exception: pass
        os.makedirs(os.path.dirname(path), exist_ok=True)
        s = open(path, encoding="utf-8").read() if os.path.exists(path) else '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n</resources>\n'
        if a.redo:   # replace in place what was re-translated, keep the rest
            s = STR.sub(lambda m: f'<string name="{m.group(1)}"{m.group(2)}>{encode(done.pop(m.group(1)))}</string>' if m.group(1) in done else m.group(0), s)
        add = "".join(f'    <string name="{k}">{encode(v)}</string>\n' for k, v in done.items())
        j = s.rindex("</resources>"); open(path, "w", encoding="utf-8").write(s[:j] + add + s[j:])
        print(f"{lang}: added {len(done)}, left in English {len(bad)}: {bad[:20]}", flush=True)

if __name__ == "__main__":
    main()
