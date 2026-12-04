#!/usr/bin/env python3
"""Prefetch Minecraft asset objects via BMCLAPI into the NeoFormRuntime content-addressed cache.

Usage: python3 tools/prefetch-assets.py [index=17]
"""
import concurrent.futures
import hashlib
import json
import os
import sys
import time
import urllib.request

ROOT = os.path.expanduser("~/.gradle/caches/neoformruntime/assets")
INDEX = sys.argv[1] if len(sys.argv) > 1 else "17"
WORKERS = 24


def sha1(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def download(item):
    name, meta = item
    h = meta["hash"]
    d = os.path.join(ROOT, "objects", h[:2])
    path = os.path.join(d, h)
    if os.path.exists(path) and sha1(path) == h:
        return "skip"
    os.makedirs(d, exist_ok=True)
    url = f"https://bmclapi2.bangbang93.com/assets/{h[:2]}/{h}"
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "hhpps-asset-fetcher"})
            with urllib.request.urlopen(req, timeout=60) as resp:
                data = resp.read()
            if hashlib.sha1(data).hexdigest() != h:
                raise ValueError("hash mismatch")
            tmp = path + ".tmp"
            with open(tmp, "wb") as f:
                f.write(data)
            os.replace(tmp, path)
            os.chmod(path, 0o644)
            return "ok"
        except Exception as e:
            if attempt == 2:
                return f"fail {h}: {e}"
            time.sleep(0.4)
    return "fail"


def main():
    idx_path = os.path.join(ROOT, "indexes", f"{INDEX}.json")
    with open(idx_path, encoding="utf-8") as f:
        idx = json.load(f)
    items = list(idx["objects"].items())
    print(f"objects: {len(items)}", flush=True)
    ok = skip = fail = 0
    start = time.time()
    with concurrent.futures.ThreadPoolExecutor(max_workers=WORKERS) as ex:
        futs = [ex.submit(download, it) for it in items]
        for i, fut in enumerate(concurrent.futures.as_completed(futs)):
            r = fut.result()
            if r == "ok":
                ok += 1
            elif r == "skip":
                skip += 1
            else:
                fail += 1
            if (i + 1) % 400 == 0:
                print(f"{i+1}/{len(items)} ok={ok} skip={skip} fail={fail} elapsed={time.time()-start:.0f}s", flush=True)
    print(f"done: ok={ok} skip={skip} fail={fail} total={time.time()-start:.0f}s", flush=True)


if __name__ == "__main__":
    main()
