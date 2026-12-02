#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""任务列表/清理循环对旁支文件的 null 防护（回归套件名：list_tasks_null_guard）。

用法：python test_list_tasks_null_guard.py   （无需网络/密钥，Flask test_client 直测）

背景事故（2026-12-02）：list_tasks 扫 DATA.glob("*.json") 只排除 .share.json，
.folder.json（有 owner、无 task_id）混进任务列表成为 task_id=显式null 的假条目；
客户端 optString("task_id") 按 org.json null 陷阱得到字面 "null" 串，点开即
GET /api/asr/task/null → 404，"历史音频看不到解析结果"。

覆盖：列表不含 folder.json 假条目、列表不含无 task_id 的杂文件、正常任务原样返回；
清理循环（purge_expired_audio）不删 folder.json；人名同步（propagate_person）
不把 folder.json 当任务改写。
"""
import importlib.util
import json
import shutil
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOKEN = "tok-null-guard-0001"
USER = "tester"


def make_sandbox():
    root = Path(tempfile.mkdtemp(prefix="null_guard_"))
    shutil.copy2(HERE / "app.py", root / "app.py")
    (root / "config.json").write_text(json.dumps({
        "token": "unused", "maas_host": "https://maas.invalid", "api_key": "k",
        "share_base_url": "http://127.0.0.1:9/s",
    }, ensure_ascii=False), encoding="utf-8")
    (root / "users.json").write_text(json.dumps(
        {"users": [{"user": USER, "token": TOKEN}]}, ensure_ascii=False), encoding="utf-8")
    spec = importlib.util.spec_from_file_location("asrsvc_app_null_guard", root / "app.py")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["asrsvc_app_null_guard"] = mod
    spec.loader.exec_module(mod)
    return root, mod


def seed(mod, root: Path):
    now = time.time()
    # 1 个正常成功任务
    mod.save_task({"task_id": "tid-ok-1", "owner": USER, "status": "SUCCEEDED",
                   "stage": "", "filename": "a.mp3", "display_name": "正常任务",
                   "created_at": now, "is_video": False,
                   "result": {"segments": [{"text": "内容"}], "duration_ms": 1200}})
    # 2 个资料夹（有 owner、无 task_id——真实线上结构）
    (root / "data" / "f1.folder.json").write_text(json.dumps({
        "folder_id": "f1", "owner": USER, "name": "资料夹一",
        "items": [["task", "tid-ok-1"]], "created_at": now}, ensure_ascii=False), encoding="utf-8")
    (root / "data" / "f2.folder.json").write_text(json.dumps({
        "folder_id": "f2", "owner": USER, "name": "资料夹二", "items": [],
        "created_at": now}, ensure_ascii=False), encoding="utf-8")
    # 3 个杂文件（未来可能的旁支类型，无 task_id）
    (root / "data" / "zzz.misc.json").write_text("{}", encoding="utf-8")


def main():
    root, mod = make_sandbox()
    seed(mod, root)
    c = mod.app.test_client()
    hdr = {"X-LZ-Token": TOKEN}
    fails = []

    def check(name, cond, detail=""):
        print(("PASS " if cond else "FAIL ") + name + (("  " + detail) if detail and not cond else ""))
        if not cond:
            fails.append(name)

    # --- 列表：不出现 null 假条目，正常任务原样返回 ---
    r = c.get("/api/asr/tasks", headers=hdr)
    check("tasks http200", r.status_code == 200, str(r.status_code))
    items = r.get_json().get("tasks", [])
    ids = [t.get("task_id") for t in items]
    check("no null/false entries", all(ids), json.dumps(ids, ensure_ascii=False))
    check("normal task present", ids == ["tid-ok-1"], json.dumps(ids, ensure_ascii=False))
    check("no name-only entries", all(t.get("name") != "未命名录音" for t in items))

    # --- 清理循环：folder.json 不得被当任务清理 ---
    before = (root / "data" / "f1.folder.json").exists()
    mod.purge_expired_audio()
    after = (root / "data" / "f1.folder.json").exists()
    check("purge keeps folder.json", before and after)
    check("purge keeps normal task", (root / "data" / "tid-ok-1.json").exists())

    # --- 人名同步：folder.json 不被改写 ---
    mod.propagate_person(USER, {"person_id": "p1", "name": "张三", "gender": "男"})
    f1 = json.loads((root / "data" / "f1.folder.json").read_text(encoding="utf-8"))
    check("propagate leaves folder.json intact", f1.get("name") == "资料夹一")

    shutil.rmtree(root, ignore_errors=True)
    print("\n%d checks, %d failed" % (7, len(fails)))
    if fails:
        sys.exit(1)
    print("ALL GREEN")


if __name__ == "__main__":
    main()
