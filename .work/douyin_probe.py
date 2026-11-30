# -*- coding: utf-8 -*-
"""抖音解析三段假设探针（在 ECS 上跑，验证服务端直连可行性）
假设① iesdouyin.com share 页含 play_addr 可正则提取（iPhone UA）
假设② v.douyin.com 短链 302 可跟随
假设③ douyinvod.com CDN 可带 Referer Range 下载
每步输出 PASS/FAIL + 关键证据，一次取证覆盖全部疑问。
"""
import re, sys, time, json
import requests

UA_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Mobile/15E148 Safari/604.1"
UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

AWEME_ID = "7658157163897949466"  # 2026-07 旧项目实测可用的视频
OLD_SHORT_LINKS = [
    "https://v.douyin.com/sdtGOFrpz3M",   # 2026-01 需求文档里的示例链接
    "https://v.douyin.com/8sPZVNGnVfI",   # 旧项目测试短链
]

def probe_share_page():
    print("=" * 60)
    print("[假设①] share 页 play_addr 提取")
    url = f"https://www.iesdouyin.com/share/video/{AWEME_ID}/"
    for name, ua, referer in [("iphone", UA_IPHONE, "https://www.douyin.com/"),
                              ("desktop", UA_DESKTOP, None)]:
        try:
            headers = {"User-Agent": ua}
            if referer:
                headers["Referer"] = referer
            t0 = time.time()
            r = requests.get(url, headers=headers, timeout=15)
            body = r.text
            print(f"  UA={name}: HTTP {r.status_code}, len={len(body)}, {time.time()-t0:.1f}s")
            m = re.search(r'"play_addr"[^}]*?"url_list"\s*:\s*\[\s*"([^"]+)"', body)
            if not m:
                # 宽松一点： RENDER_DATA / route 里找 video url
                m2 = re.search(r'(https?://[^"\'\s]*?douyinvod\.com[^"\'\s]+)', body)
                m = m2 and type("M", (), {"group": staticmethod(lambda i=1: m2.group(1))})() or None
            title = re.search(r'"desc"\s*:\s*"([^"]{1,40})', body)
            author = re.search(r'"nickname"\s*:\s*"([^"]{1,30})', body)
            print(f"    play_addr: {'FOUND' if m else 'MISS'}")
            print(f"    title/nickname: {bool(title)}/{bool(author)}",
                  (title.group(1)[:30] if title else ""), (author.group(1) if author else ""))
            if m:
                print(f"    url[:150]: {m.group(1)[:150]}")
                return m.group(1)
        except Exception as e:
            print(f"  UA={name}: EXC {type(e).__name__}: {e}")
    return None

def probe_short_links():
    print("=" * 60)
    print("[假设②] v.douyin.com 短链 302")
    ok = 0
    for u in OLD_SHORT_LINKS:
        try:
            r = requests.head(u, allow_redirects=False, timeout=15,
                              headers={"User-Agent": UA_IPHONE})
            loc = r.headers.get("Location", "")
            print(f"  {u} -> {r.status_code} Location={loc[:100]}")
            if r.status_code in (301, 302) and loc:
                ok += 1
        except Exception as e:
            print(f"  {u} -> EXC {type(e).__name__}: {e}")
    print(f"  结论: {ok}/{len(OLD_SHORT_LINKS)} 条短链可 302")
    return ok

def probe_cdn_download(play_url):
    print("=" * 60)
    print("[假设③] douyinvod CDN Range 下载 1MB")
    if not play_url:
        print("  SKIP: 无直链（依赖假设①）")
        return False
    try:
        headers = {"User-Agent": UA_IPHONE, "Referer": "https://www.douyin.com/",
                   "Range": "bytes=0-1048575"}
        t0 = time.time()
        r = requests.get(play_url, headers=headers, timeout=30, stream=True)
        n = 0
        for chunk in r.iter_content(1 << 20):
            n += len(chunk)
            if n >= (1 << 20):
                break
        dt = time.time() - t0
        print(f"  HTTP {r.status_code}, got {n} bytes in {dt:.1f}s ({n/max(dt,0.01)/1024:.0f} KB/s)")
        ctype = r.headers.get("Content-Type", "")
        clen = r.headers.get("Content-Range", r.headers.get("Content-Length", "?"))
        print(f"  Content-Type={ctype}, Range={clen}")
        return n > 100000 and ("video" in ctype or r.status_code in (200, 206))
    except Exception as e:
        print(f"  EXC {type(e).__name__}: {e}")
        return False

if __name__ == "__main__":
    print("探针开始", time.strftime("%F %T"))
    play = probe_share_page()
    n_ok = probe_short_links()
    dl_ok = probe_cdn_download(play)
    print("=" * 60)
    print("汇总: share页=", "PASS" if play else "FAIL",
          "| 短链=", "PASS" if n_ok else "FAIL(可能全部过期,需新样本)",
          "| CDN下载=", "PASS" if dl_ok else "FAIL")
