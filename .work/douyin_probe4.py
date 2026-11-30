# -*- coding: utf-8 -*-
"""候选解析通道探针：iteminfo API / m.douyin.com 移动页 / CDN 下载验证"""
import re, time, requests

UA_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Mobile/15E148 Safari/604.1"
UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
AWEME_ID = "7658157163897949466"
AWEME_ID2 = "7551013562999754010"  # 短链302拿到的 2026-01 视频

def try_iteminfo(aid):
    print(f"== iteminfo API (id={aid}) ==")
    u = f"https://www.iesdouyin.com/web/api/v2/aweme/iteminfo/?item_ids={aid}"
    try:
        r = requests.get(u, headers={"User-Agent": UA_IPHONE}, timeout=15)
        print(f"  HTTP {r.status_code}, len={len(r.text)}")
        j = r.json()
        items = j.get("item_list") or []
        if not items:
            print("  item_list empty:", r.text[:200])
            return None
        it = items[0]
        pa = (it.get("video") or {}).get("play_addr") or {}
        urls = pa.get("url_list") or []
        desc = it.get("desc", "")[:40]
        author = (it.get("author") or {}).get("nickname", "")
        print(f"  desc={desc} | author={author} | play urls={len(urls)}")
        for u2 in urls[:3]:
            print("   ", u2[:160])
        return urls[0] if urls else None
    except Exception as e:
        print("  EXC", type(e).__name__, str(e)[:150])
        return None

def try_mobile_page(aid):
    print(f"== m.douyin.com 移动页 (id={aid}) ==")
    for u in [f"https://m.douyin.com/share/video/{aid}/",
              f"https://www.douyin.com/video/{aid}"]:
        try:
            r = requests.get(u, headers={"User-Agent": UA_IPHONE}, timeout=15,
                             allow_redirects=True)
            has = re.findall(r'(https?://[^"\'\s\\]*?(?:douyinvod|aweme\.snssdk|bytecdn)[^"\'\s\\]*)', r.text)
            rd = re.search(r'"playAddr"\s*:\s*"([^"]+)', r.text) or re.search(r'play_addr[^}]*?url_list[^]]*?"(https?://[^"]+)', r.text)
            print(f"  {u} -> {r.status_code} len={len(r.text)} douyinvod命中={len(has)} playAddr={bool(rd)}")
            if rd:
                print("   ", rd.group(1)[:160])
                return rd.group(1).replace("\\u002F", "/")
        except Exception as e:
            print(f"  {u} EXC", type(e).__name__, str(e)[:120])
    return None

def probe_cdn(play_url):
    print("== 假设③ CDN Range 下载 1MB ==")
    if not play_url:
        print("  SKIP 无直链")
        return False
    try:
        r = requests.get(play_url, headers={"User-Agent": UA_IPHONE,
                                            "Referer": "https://www.douyin.com/",
                                            "Range": "bytes=0-1048575"}, timeout=30, stream=True)
        n = sum(len(c) for c in r.iter_content(1 << 20))
        print(f"  HTTP {r.status_code}, {n} bytes, CT={r.headers.get('Content-Type','')[:30]}")
        return n > 100000 and "video" in r.headers.get("Content-Type", "")
    except Exception as e:
        print("  EXC", type(e).__name__, str(e)[:150])
        return False

print("探针4", time.strftime("%F %T"))
p1 = try_iteminfo(AWEME_ID)
if not p1:
    p1 = try_iteminfo(AWEME_ID2)
p2 = None
if not p1:
    p2 = try_mobile_page(AWEME_ID)
ok = probe_cdn(p1 or p2)
print("汇总: iteminfo=", bool(p1), " mobile=", bool(p2), " CDN=", ok)
