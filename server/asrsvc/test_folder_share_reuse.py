#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""资料夹分享链接复用接口 + 聊天记录分享页「进入/分享资料夹」按钮（回归套件名：folder_share_reuse）。

用法：python test_folder_share_reuse.py   （无需网络/密钥，Flask test_client 直测）

沙箱式运行：把 app.py 复制进临时目录并配最小 config/users，不触碰真实数据目录。
覆盖：鉴权、无分享、新建后复用、过期/次数用尽/他人分享不复用、页面按钮与 JS 函数在页，
以及新按钮不破坏既有「移入资料夹」入口。
"""
import importlib.util
import json
import shutil
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOKEN = "tok-e2e-folder-share-0001"
USER = "tester"
OTHER = "intruder"
WX_SID = "aaaaaaa001"
FID = "ab12cd3401"


def make_sandbox():
    root = Path(tempfile.mkdtemp(prefix="folder_share_e2e_"))
    shutil.copy2(HERE / "app.py", root / "app.py")
    (root / "config.json").write_text(json.dumps({
        "token": "unused", "maas_host": "https://maas.invalid", "api_key": "k",
        "share_base_url": "http://127.0.0.1:9/s",
    }, ensure_ascii=False), encoding="utf-8")
    (root / "users.json").write_text(json.dumps(
        {"users": [{"user": USER, "token": TOKEN}]}, ensure_ascii=False), encoding="utf-8")
    spec = importlib.util.spec_from_file_location("asrsvc_app_folder_share", root / "app.py")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["asrsvc_app_folder_share"] = mod
    spec.loader.exec_module(mod)
    mod.wxchat_kick_ocr = lambda sid: None  # 打桩：测试不调 GLM
    return root, mod


def seed(mod):
    now = time.time()
    mod.save_share({
        "share_id": WX_SID, "pwd": "PWD20", "type": "wxchat", "owner": USER,
        "created_at": now, "expires_at": now + 3600, "max_opens": 0, "opens": 0,
        "chat": {"title": "测试聊天", "participants": ["甲"], "message_count": 1,
                 "time_start": "2026-11-30 10:00", "time_end": "2026-11-30 10:01",
                 "messages": [{"sender": "甲", "time": "2026-11-30 10:00",
                               "type": "text", "text": "你好"}]},
        "attachments": [],
    })
    mod.save_folder({"folder_id": FID, "name": "创新公司", "owner": USER,
                     "created_at": now, "items": [{"kind": "wxchat", "ref": WX_SID}]})


def add_folder(mod, fid, items=None):
    mod.save_folder({"folder_id": fid, "name": fid, "owner": USER,
                     "created_at": time.time(),
                     "items": items if items is not None else [{"kind": "wxchat", "ref": WX_SID}]})


def add_share(mod, fid, sid, **kw):
    now = time.time()
    sh = {"share_id": sid, "pwd": "PWD" + sid[:3], "type": "folder", "folder_id": fid,
          "owner": kw.get("owner", USER), "created_at": kw.get("created_at", now),
          "expires_at": kw.get("expires_at", now + 3600),
          "validity_hours": 24, "max_opens": kw.get("max_opens", 5),
          "opens": kw.get("opens", 0), "filename": fid}
    mod.save_share(sh)
    return sh


def main():
    root, mod = make_sandbox()
    seed(mod)
    c = mod.app.test_client()
    H = {"X-LZ-Token": TOKEN}
    base = "/api/asr/folders/%s/share" % FID

    # 鉴权
    r = c.get(base)
    assert r.status_code == 401, r.status_code
    print("PASS 无令牌查询返回 401")

    # 资料夹不存在
    r = c.get("/api/asr/folders/nosuchfid/share", headers=H)
    assert r.status_code == 404, r.status_code
    print("PASS 不存在/非本人的资料夹返回 404")

    # 还没有分享
    r = c.get(base, headers=H)
    j = r.get_json()
    assert r.status_code == 200 and j["exists"] is False, j
    print("PASS 无可用分享时 exists=false")

    # 新建后复用同一链接
    r = c.post(base, headers=H)
    j = r.get_json()
    assert r.status_code == 200 and j["share_id"] and j["url"].startswith("http://127.0.0.1:9/s/"), j
    first_sid = j["share_id"]
    r = c.get(base, headers=H)
    j2 = r.get_json()
    assert j2["exists"] is True and j2["share_id"] == first_sid and j2["url"] == j["url"], j2
    print("PASS 新建分享后查询复用同一 share_id/url")

    # 过期分享不复用；更早但仍有效的分享被选中
    fid2 = "ab12cd3402"
    add_folder(mod, fid2)
    add_share(mod, fid2, "expired01", created_at=time.time() + 5, expires_at=time.time() - 10)
    valid = add_share(mod, fid2, "valid0002", created_at=time.time() - 10)
    r = c.get("/api/asr/folders/%s/share" % fid2, headers=H)
    j = r.get_json()
    assert j["exists"] is True and j["share_id"] == valid["share_id"], j
    print("PASS 过期分享跳过，复用更早仍有效的分享")

    # 打开次数用尽不复用
    fid3 = "ab12cd3403"
    add_folder(mod, fid3)
    add_share(mod, fid3, "exhaust01", max_opens=1, opens=1)
    r = c.get("/api/asr/folders/%s/share" % fid3, headers=H)
    assert r.get_json()["exists"] is False
    print("PASS 打开次数用尽的分享不复用")

    # 他人 owner 的分享不复用（即使 folder_id 对本人的夹）
    fid4 = "ab12cd3404"
    add_folder(mod, fid4)
    add_share(mod, fid4, "othershare", owner=OTHER)
    r = c.get("/api/asr/folders/%s/share" % fid4, headers=H)
    assert r.get_json()["exists"] is False
    print("PASS 非本人 owner 的分享不复用")

    # 分享页顶部两个新按钮 + JS 函数在位，既有移入按钮保留
    r = c.get("/s/%s?pwd=PWD20" % WX_SID)
    page = r.get_data(as_text=True)
    assert r.status_code == 200
    assert 'id="lzEnterFolderBtn"' in page and "进入资料夹" in page
    assert 'id="lzShareFolderBtn"' in page and "分享资料夹" in page
    assert 'id="lzMoveBtn"' in page
    for fn in ("function enterFolder(", "function shareFolder(", "function lzGetFolderShare(",
               "function lzRefreshFolder(", "function lzCloseShareSheet("):
        assert fn in page, fn
    print("PASS 分享页含两个新按钮与实现函数，既有移入按钮保留")

    # 提取码错误时页面仍是门槛页，不渲染按钮
    r = c.get("/s/%s?pwd=WRONG" % WX_SID)
    assert 'id="lzEnterFolderBtn"' not in r.get_data(as_text=True)
    print("PASS 提取码错误不泄露按钮")

    shutil.rmtree(root, ignore_errors=True)
    print("\nALL PASS (folder_share_reuse)")


if __name__ == "__main__":
    main()