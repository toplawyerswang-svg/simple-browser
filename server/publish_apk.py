#!/usr/bin/env python3
"""发布 APP 更新包到 ser8 提醒服务端（APP 自更新通道）。

用法（在仓库根或 server/ 目录运行）：
    python publish_apk.py <apk路径> --notes "更新说明，一行或 \\n 分隔"
    python publish_apk.py <apk路径> --notes-file 更新说明.txt

流程：
  1. 用 aapt2 从 APK 里读 versionCode / versionName（不依赖手工传参）；
  2. 计算 sha256 与大小，生成 manifest.json；
  3. scp APK 到 <host>:/opt/reminder/apk/，原子写 manifest.json；
  4. 回读公网清单与完整下载包逐一校验（清单一致 + sha256 一致）才算成功。

前置：目标机 app.py 已含 /api/reminder/app/version 与 /api/reminder/app/apk 两个接口；
     本机 ~/.ssh/config 已配置 <host> 别名（默认 ser8）。
"""
import argparse
import glob
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import urllib.request
from datetime import datetime

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REMOTE_DIR = "/opt/reminder/apk"
MANIFEST_REMOTE = f"{REMOTE_DIR}/manifest.json"
APK_MIME_PATH = "/api/reminder/app/apk"


def repo_file(*parts):
    return os.path.join(REPO, *parts)


def read_api_key():
    src = open(repo_file("app", "src", "main", "java", "com", "trae", "reminder", "Api.kt"),
               encoding="utf-8").read()
    for line in src.splitlines():
        if "API_KEY" in line and "=" in line:
            return line.split('"')[1]
    sys.exit("无法从 Api.kt 解析 API_KEY")


def read_base_url():
    src = open(repo_file("app", "src", "main", "java", "com", "trae", "reminder", "Api.kt"),
               encoding="utf-8").read()
    for line in src.splitlines():
        if "BASE_URL" in line and "=" in line:
            return line.split('"')[1]
    sys.exit("无法从 Api.kt 解析 BASE_URL")


def find_aapt2():
    # sdk.dir 记在 local.properties（指向本机 android-tools/sdk）
    props = {}
    for line in open(repo_file("local.properties"), encoding="utf-8"):
        line = line.strip()
        if "=" in line and not line.startswith("#"):
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip().replace("\\:", ":")
    sdk = props.get("sdk.dir", "")
    cands = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2.exe")))
    cands += sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2")))
    if not cands:
        sys.exit("找不到 aapt2，请确认 local.properties 的 sdk.dir")
    return cands[-1]


def apk_version(apk):
    out = subprocess.run(
        [find_aapt2(), "dump", "badging", apk],
        capture_output=True, text=True, check=True, encoding="utf-8", errors="replace",
    ).stdout
    code = name = None
    for line in out.splitlines():
        if line.startswith("package:"):
            for token in line.split():
                if token.startswith("versionCode="):
                    code = int(token.split("=")[1].strip("'"))
                elif token.startswith("versionName="):
                    name = token.split("=", 1)[1].strip("'")
            break
    if not code or not name:
        sys.exit("无法从 APK 读取 versionCode/versionName")
    return code, name


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def run(cmd, **kw):
    print("+", " ".join(cmd))
    return subprocess.run(cmd, check=True, **kw)


def http_get_json(url, api_key):
    req = urllib.request.Request(url, headers={"X-Api-Key": api_key})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def main():
    ap = argparse.ArgumentParser(description="发布 APP 更新包到提醒服务端")
    ap.add_argument("apk", help="要发布的 APK 文件路径")
    ap.add_argument("--notes", default="", help="更新说明（显示在 APP 更新弹窗）")
    ap.add_argument("--notes-file", default=None, help="更新说明文本文件（UTF-8）")
    ap.add_argument("--host", default="ser8", help="SSH 目标别名（默认 ser8）")
    ap.add_argument("--skip-download-verify", action="store_true",
                    help="跳过公网完整下载校验（仅校验清单，调试用）")
    args = ap.parse_args()

    apk = os.path.abspath(args.apk)
    if not os.path.isfile(apk):
        sys.exit(f"APK 不存在: {apk}")
    if apk.lower().endswith(".apk") is False:
        sys.exit("文件扩展名必须是 .apk")
    notes = args.notes
    if args.notes_file:
        notes = open(args.notes_file, encoding="utf-8").read().strip()

    code, name = apk_version(apk)
    size = os.path.getsize(apk)
    sha = sha256_of(apk)
    manifest = {
        "versionCode": code,
        "versionName": name,
        "sha256": sha,
        "size": size,
        "url": APK_MIME_PATH,
        "file": os.path.basename(apk),
        "notes": notes,
        "publishedAt": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
    }
    print(f"待发布: v{name} (code={code}) {size} 字节 sha256={sha[:16]}…")
    if notes:
        print(f"更新说明: {notes[:60]}{'…' if len(notes) > 60 else ''}")
    answer = input("确认发布？(y/N) ").strip().lower()
    if answer != "y":
        sys.exit("已取消")

    api_key = read_api_key()
    base = read_base_url()

    # 1) 上传 APK：远端目录是 root 属主，deploy 用户不能直写，统一走 /tmp 中转再 sudo 落位
    tmp_apk_remote = f"/tmp/{os.path.basename(apk)}"
    run(["scp", apk, f"{args.host}:{tmp_apk_remote}"])
    run(["ssh", args.host, f"sudo mkdir -p {REMOTE_DIR} && sudo mv {tmp_apk_remote} {REMOTE_DIR}/"])

    # 2) 原子写清单（临时文件 + rename，避免读到半截 JSON）
    tmp_remote = "/tmp/.reminder-manifest.json.tmp"
    mjson = json.dumps(manifest, ensure_ascii=False, indent=2)
    p = subprocess.Popen(
        ["ssh", args.host,
         f"cat > {tmp_remote} && sudo mv {tmp_remote} {MANIFEST_REMOTE}"],
        stdin=subprocess.PIPE,
    )
    p.communicate(mjson.encode("utf-8"))
    if p.returncode != 0:
        sys.exit("写入远端清单失败")

    # 3) 回读公网清单逐一校验
    remote_manifest = http_get_json(f"{base}/api/reminder/app/version", api_key)
    if not remote_manifest.get("ok") or remote_manifest.get("data") != manifest:
        print("远端清单与本地不一致:", json.dumps(remote_manifest, ensure_ascii=False)[:400])
        sys.exit("清单校验失败")

    if not args.skip_download_verify:
        req = urllib.request.Request(f"{base}{APK_MIME_PATH}", headers={"X-Api-Key": api_key})
        h = hashlib.sha256()
        n = 0
        with tempfile.NamedTemporaryFile(delete=False, suffix=".apk") as f:
            tmp_path = f.name
        with urllib.request.urlopen(req, timeout=300) as resp, open(tmp_path, "wb") as f:
            for chunk in iter(lambda: resp.read(1 << 20), b""):
                h.update(chunk)
                n += len(chunk)
                f.write(chunk)
        if n != size or h.hexdigest() != sha:
            os.unlink(tmp_path)
            sys.exit(f"下载校验失败：{n} 字节（期望 {size}），sha256={h.hexdigest()[:16]}…")
        os.unlink(tmp_path)

    print(f"发布完成：v{name} (code={code})")
    print(f"清单: {base}/api/reminder/app/version")
    print(f"安装包: {base}{APK_MIME_PATH}")


if __name__ == "__main__":
    main()
