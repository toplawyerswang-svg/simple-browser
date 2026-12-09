#!/bin/bash
set -euo pipefail
APK=/tmp/lightboat-browser-v1.28.0.apk
VER=1.28.0
CODE=89
NAME="lightboat-browser-v${VER}.apk"
DESC_LINE='v1.28.0：智能归档建议（转写后自动推荐资料夹）+ 全应用「拷贝到」多夹（一条录音可同时归入多个资料夹）'
ROLLBACK=/root/shareware-rollback-20261209-v${VER}.sql

[ -f "$APK" ] || { echo "缺少上传文件 $APK"; exit 1; }
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(stat -c %s "$APK")
UUID=$(python3 -c "import uuid;print(uuid.uuid4())")
DEST=/home/ecs-user/shareware-data/uploads/files/$UUID.apk
echo "incoming: ver=$VER code=$CODE size=$SIZE sha=$SHA -> $DEST"
[ "$SHA" = "4331a5628e633f687ff8c9d4316a9d441e0b8e070f4be6ec97aa657091aae010" ] || { echo "上传包哈希与本地构建不一致，中止"; exit 1; }

cp "$APK" "$DEST"
chown ecs-user:ecs-user "$DEST"
chmod 0644 "$DEST"
SHA2=$(sha256sum "$DEST" | cut -d' ' -f1)
if [ "$SHA" != "$SHA2" ]; then echo "落盘哈希不一致，中止"; rm -f "$DEST"; exit 1; fi
echo "file_ok: $DEST sha=$SHA2"

python3 - "$UUID" "$SHA" "$SIZE" "$VER" "$CODE" "$NAME" "$ROLLBACK" "$DESC_LINE" <<'PY'
import sqlite3, sys, json
uuid, sha, size, ver, code, name, rollback, line = (
    sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4],
    int(sys.argv[5]), sys.argv[6], sys.argv[7], sys.argv[8])
DB = '/home/ecs-user/shareware-data/shareware.db'
con = sqlite3.connect(DB, timeout=10, isolation_level=None)
con.execute('PRAGMA busy_timeout=8000')
cols = [d[0] for d in con.execute("SELECT * FROM downloads LIMIT 0").description]
row = con.execute("SELECT * FROM downloads WHERE software_id=2 ORDER BY version_code DESC, id DESC LIMIT 1").fetchone()
if row is None:
    raise SystemExit('downloads 里没有 software_id=2 的行，中止')
old = dict(zip(cols, row))
print('BEFORE:', json.dumps({k: old[k] for k in ('id','version','version_code','size','sha256','file_path')}, ensure_ascii=False))
with open(rollback, 'w', encoding='utf-8') as f:
    f.write("-- 回滚 v%s -> %s/%s（旧包 %s 仍在 uploads/files/）\n" % (ver, old['version'], old['version_code'], old['file_path']))
    f.write("UPDATE downloads SET file_path='%s', original_name='%s', version='%s', version_code=%s, size=%s, sha256='%s' WHERE id=%s;\n" % (
        old['file_path'], old['original_name'], old['version'], old['version_code'], old['size'], old['sha256'], old['id']))
    f.write("UPDATE software SET updated_at = datetime('now','localtime') WHERE id = 2;\n")
con.execute('BEGIN IMMEDIATE')
con.execute(
    "UPDATE downloads SET file_path=?, original_name=?, label=?, version=?, size=?, provider='server', version_code=?, sha256=? WHERE id=?",
    (uuid + '.apk', name, '安卓安装包', ver, size, code, sha, old['id']),
)
descr = con.execute("SELECT description FROM software WHERE id = 2").fetchone()[0] or ''
if ('v%s' % ver) not in descr:
    descr = (descr.rstrip() + '\n\n' + line).strip() if descr.strip() else line
    con.execute("UPDATE software SET description = ?, updated_at = datetime('now','localtime') WHERE id = 2", (descr,))
else:
    con.execute("UPDATE software SET updated_at = datetime('now','localtime') WHERE id = 2")
con.execute('COMMIT')
new = con.execute("SELECT id, version, version_code, size, sha256, file_path FROM downloads WHERE id=?", (old['id'],)).fetchone()
print('AFTER :', json.dumps(dict(zip(['id','version','version_code','size','sha256','file_path'], new)), ensure_ascii=False))
print('DESC_TAIL:', descr[-120:])
print('rollback_sql:', rollback)
PY