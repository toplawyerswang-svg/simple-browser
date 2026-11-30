#!/bin/bash
set -u
BASE=https://soft.orientlaw.cn
echo "== 1) latest 接口 =="
curl -s -m 15 "$BASE/api/software/2/latest"; echo
echo "== 2) 页面 200 =="
curl -s -m 15 -o /dev/null -w 'page=%{http_code}\n' "$BASE/software/2"
echo "== 3) 口令解锁（12368） =="
curl -s -m 20 -c /tmp/ck.txt -X POST "$BASE/api/unlock/2" -H 'Content-Type: application/json' -d '{"code":"12368"}' > /tmp/unlock.json
$(command -v python3 || command -v python) - <<'PY'
import json
d = json.load(open('/tmp/unlock.json'))
print('ok =', d.get('ok'), 'remaining =', d.get('remaining'))
for it in (d.get('downloads') or []):
    print('item:', {k: it.get(k) for k in ('id', 'label', 'version', 'size', 'unavailable')})
    print('href:', it.get('href'))
    open('/tmp/href.txt', 'w').write(it.get('href') or '')
PY
echo "== 4) 凭令牌下载并校验字节 =="
HREF=$(cat /tmp/href.txt)
if [ -n "$HREF" ]; then
  case "$HREF" in
    http*) URL="$HREF" ;;
    *) URL="$BASE$HREF" ;;
  esac
  curl -s -m 120 -o /tmp/dl.apk -w 'dl_http=%{http_code} bytes=%{size_download}\n' "$URL"
  sha256sum /tmp/dl.apk | cut -d' ' -f1
  ls -l /tmp/dl.apk | awk '{print "size="$5}'
else
  echo "没有拿到下载链接"
fi
rm -f /tmp/ck.txt /tmp/unlock.json /tmp/href.txt /tmp/dl.apk