# -*- coding: utf-8 -*-
"""解析已落盘的 share 页 _ROUTER_DATA，定位视频直链真实字段路径"""
import re, json

body = open("/tmp/dy_share.html", encoding="utf-8").read()
m = re.search(r"window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*</script>", body, re.S)
if not m:
    print("ROUTER_DATA script block not found")
    raise SystemExit(1)
raw = m.group(1)
# 贪婪到 </script> 已含完整 JSON；直接解析
try:
    d = json.loads(raw)
except Exception as e:
    print("parse fail:", e, "| head:", raw[:200])
    raise SystemExit(1)

def find(o, path=""):
    hits = []
    if isinstance(o, dict):
        for k, v in o.items():
            pv = path + "/" + k
            if isinstance(v, str):
                if "douyinvod" in v or v.startswith("http") and "/video/" in v:
                    hits.append((pv, v[:220]))
            elif k in ("playAddr", "play_addr", "playApi", "desc", "nickname", "uri"):
                hits.append((pv, str(v)[:220]))
            hits += find(v, pv)
    elif isinstance(o, list):
        for i, v in enumerate(o[:8]):
            hits += find(v, path + f"[{i}]")
    return hits

seen = set()
for p, v in find(d):
    key = p.rsplit("/", 1)[-1]
    if key in seen:
        continue
    seen.add(key)
    print(p, "=>", v)
