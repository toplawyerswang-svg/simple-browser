# -*- coding: utf-8 -*-
"""假设③验证：ECS 上 Range 下载 douyinvod 音频轨/视频轨各 1MB"""
import json, time, requests

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
urls = json.load(open("/tmp/dy_urls.json"))

for kind, url in urls.items():
    print(f"== {kind} ==")
    try:
        t0 = time.time()
        r = requests.get(url, headers={"User-Agent": UA,
                                       "Referer": "https://www.douyin.com/",
                                       "Range": "bytes=0-1048575"}, timeout=30, stream=True)
        n = 0
        for c in r.iter_content(1 << 18):
            n += len(c)
            if n >= (1 << 20):
                break
        dt = time.time() - t0
        print(f"  HTTP {r.status_code}, {n} bytes, {n/max(dt,0.01)/1024:.0f} KB/s")
        print(f"  CT={r.headers.get('Content-Type','')[:40]} CR={r.headers.get('Content-Range','')[:60]}")
        head = b""
    except Exception as e:
        print("  EXC", type(e).__name__, str(e)[:200])
        continue
    # 再试 HEAD 拿总大小
    try:
        h = requests.head(url, headers={"User-Agent": UA, "Referer": "https://www.douyin.com/"},
                          timeout=15, allow_redirects=True)
        print(f"  HEAD {h.status_code} CL={h.headers.get('Content-Length','?')} AR={h.headers.get('Accept-Ranges','?')}")
    except Exception as e:
        print("  HEAD EXC", type(e).__name__, str(e)[:120])
