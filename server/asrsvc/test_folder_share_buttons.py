#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""聊天记录分享页「进入资料夹 / 分享资料夹」按钮（回归套件名：folder_share_buttons）。

用法：python test_folder_share_buttons.py   （无需网络/密钥，Flask test_client 直测）

沙箱式运行：把 app.py 复制进临时目录并配最小 config/users，不触碰真实数据目录。
覆盖：页面按钮与深链 JS 在位、旧网页版分享弹层已移除、提取码错误不泄露、
既有「移入资料夹」入口保留、旧查询接口已下线（GET 405）。
两个按钮的实际交互（唤起原生资料夹详情 / 原生分享参数框）由 APP 侧
FolderDeepLinkTest + 真机验收负责。
"""
import importlib.util
import json
import shutil
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOKEN = "tok-e2e-folder-buttons-0001"
USER = "tester"
WX_SID = "aaaaaaa001"
FID = "ab12cd3401"


def make_sandbox():
    root = Path(tempfile.mkdtemp(prefix="folder_buttons_e2e_"))
    shutil.copy2(HERE / "app.py", root / "app.py")
    (root / "config.json").write_text(json.dumps({
        "token": "unused", "maas_host": "https://maas.invalid", "api_key": "k",
        "share_base_url": "http://127.0.0.1:9/s",
    }, ensure_ascii=False), encoding="utf-8")
    (root / "users.json").write_text(json.dumps(
        {"users": [{"user": USER, "token": TOKEN}]}, ensure_ascii=False), encoding="utf-8")
    spec = importlib.util.spec_from_file_location("asrsvc_app_folder_buttons", root / "app.py")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["asrsvc_app_folder_buttons"] = mod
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


def main():
    root, mod = make_sandbox()
    seed(mod)
    c = mod.app.test_client()

    # 分享页顶部两个新按钮 + 原生深链 JS 在位，既有移入按钮保留
    r = c.get("/s/%s?pwd=PWD20" % WX_SID)
    page = r.get_data(as_text=True)
    assert r.status_code == 200
    assert 'id="lzEnterFolderBtn"' in page and "进入资料夹" in page
    assert 'id="lzShareFolderBtn"' in page and "分享资料夹" in page
    assert 'id="lzMoveBtn"' in page
    assert "lightboat://asr/folder/" in page
    assert "__lzFolderNative" in page
    for fn in ("function enterFolder(", "function shareFolder(", "function lzOpenNativeFolder(",
               "function lzRefreshFolder(", "function lzFolderOf("):
        assert fn in page, fn
    print("PASS 分享页含两个原生按钮与深链实现，既有移入按钮保留")

    # 旧的网页版分享弹层/查询接口痕迹不应再出现（用户在 2026-11-30 明确要求走原生界面）
    for gone in ("lzfsmask", "lzGetFolderShare", "/api/asr/folders/%s/share" % FID):
        assert gone not in page, gone
    print("PASS 旧网页版分享弹层与查询调用已移除")

    r = c.get("/api/asr/folders/%s/share" % FID)
    assert r.status_code == 405, r.status_code
    print("PASS 旧 GET 查询接口已下线（405）")

    # 提取码错误时页面仍是门槛页，不渲染按钮
    r = c.get("/s/%s?pwd=WRONG" % WX_SID)
    assert 'id="lzEnterFolderBtn"' not in r.get_data(as_text=True)
    print("PASS 提取码错误不泄露按钮")

    shutil.rmtree(root, ignore_errors=True)
    print("\nALL PASS (folder_share_buttons)")


if __name__ == "__main__":
    main()