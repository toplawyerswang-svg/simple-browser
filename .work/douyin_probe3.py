# -*- coding: utf-8 -*-
"""宽口径诊断 share 页：所有 URL 域名、ROUTER_DATA 顶层键、play/vid 相关字段变体"""
import re, json, collections

body = open("/tmp/dy_share.html", encoding="utf-8").read()
print("len:", len(body))

# 1) 页面全部 URL 的域名分布
domains = collections.Counter(re.findall(r'https?://([^/"\'\s\\]+)', body))
print("\n== domains ==")
for d, c in domains.most_common(20):
    print(f"  {c:3d} {d}")

# 2) play/vid 变体
print("\n== play-ish keys ==")
for pat in ["play", "Play", "vid", "uri", "video_id", "item_id", "video.", "video\":", "loadAddr"]:
    n = len(re.findall(re.escape(pat), body))
    if n:
        print(f"  {n:3d} {pat}")

# 3) ROUTER_DATA 顶层结构
m = re.search(r"window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*</script>", body, re.S)
if m:
    try:
        d = json.loads(m.group(1))
        print("\n== ROUTER_DATA top keys ==")
        print(" ", list(d.keys()))
        # loaderData 二层
        ld = d.get("loaderData") or {}
        print("== loaderData keys ==")
        for k, v in ld.items():
            print(f"  {k}: {list(v.keys()) if isinstance(v, dict) else type(v).__name__}")
            if isinstance(v, dict):
                for k2, v2 in v.items():
                    if isinstance(v2, dict):
                        print(f"    {k2}: {list(v2.keys())[:15]}")
                    elif isinstance(v2, (str, int)) and len(str(v2)) < 120:
                        print(f"    {k2} = {v2}")
    except Exception as e:
        print("ROUTER_DATA parse fail:", e)
        print("head:", m.group(1)[:400])
else:
    print("\nROUTER_DATA block not found; 附近上下文:")
    i = body.find("_ROUTER_DATA")
    print(body[i - 50:i + 400] if i >= 0 else "no marker at all")
