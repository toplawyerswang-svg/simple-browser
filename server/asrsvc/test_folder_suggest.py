#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""智能归档建议（回归套件名：folder_suggest）。

用法：python test_folder_suggest.py   （无需网络/真实密钥，Flask test_client 直测）

覆盖：
- 规则精确命中（联系人=夹名）时不调用 LLM；
- LLM 非法 folder_id 被丢弃；new_folder 只建议不建夹；
- LLM 失败降级为规则建议（degraded）；
- 已归夹/失败/他人任务不生成建议；
- list_tasks 携带 folder_suggestion 且旧字段不变；
- dismiss 记住、reset 清除；
- /folders/suggest 只调度未归夹任务；
- 建议过程不改 folder.json（字节级）；
- 提示词不含 embedding；
- 多夹 copy 语义与 move 收敛（服务端既有能力回归）。
"""
import importlib.util
import json
import shutil
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOKEN = "tok-folder-suggest-0001"
TOKEN_B = "tok-folder-suggest-0002"
USER = "tester"
USER_B = "other"

F1 = "aaaaaaa001"
F2 = "bbbbbbb002"
F3 = "ccccccc003"


def make_sandbox():
    root = Path(tempfile.mkdtemp(prefix="folder_suggest_"))
    shutil.copy2(HERE / "app.py", root / "app.py")
    (root / "config.json").write_text(json.dumps({
        "token": "unused", "maas_host": "https://maas.invalid", "api_key": "k",
        "share_base_url": "http://127.0.0.1:9/s",
        "deepseek_api_key": "dummy-key", "deepseek_model": "test-model",
        "deepseek_base": "https://ds.invalid",
    }, ensure_ascii=False), encoding="utf-8")
    (root / "users.json").write_text(json.dumps({"users": [
        {"user": USER, "token": TOKEN},
        {"user": USER_B, "token": TOKEN_B},
    ]}, ensure_ascii=False), encoding="utf-8")
    spec = importlib.util.spec_from_file_location("asrsvc_app_folder_suggest", root / "app.py")
    mod = importlib.util.module_from_spec(spec)
    sys.modules["asrsvc_app_folder_suggest"] = mod
    spec.loader.exec_module(mod)
    return root, mod


def seed(mod):
    now = time.time()
    # 已归夹任务
    mod.save_task({"task_id": "tid-filed", "owner": USER, "status": "SUCCEEDED",
                   "stage": "", "filename": "a.m4a", "display_name": "通话-张三-202612091000.m4a",
                   "created_at": now - 100, "is_video": False,
                   "result": {"segments": [{"text": "合同争议"}], "duration_ms": 60000,
                              "speaker_names": {"0": {"name": "张三"}}}})
    # 未归夹：联系人精确命中夹名（规则快路）
    mod.save_task({"task_id": "tid-rule", "owner": USER, "status": "SUCCEEDED",
                   "stage": "", "filename": "b.m4a", "display_name": "通话-张三-202612091100.m4a",
                   "created_at": now - 50, "is_video": False,
                   "result": {"segments": [{"text": "合同付款节点"}], "duration_ms": 120000,
                              "speaker_names": {"0": {"name": "张三"},
                                                "1": {"name": "李四", "embedding": [0.1, 0.2]}}}})
    # 未归夹：无匹配，走 LLM
    mod.save_task({"task_id": "tid-llm", "owner": USER, "status": "SUCCEEDED",
                   "stage": "", "filename": "c.m4a", "display_name": "通话-王五-202612091200.m4a",
                   "created_at": now - 40, "is_video": False,
                   "result": {"segments": [{"text": "房屋租赁押金纠纷"}], "duration_ms": 180000,
                              "speaker_names": {"0": {"name": "王五"}}}})
    # 失败任务
    mod.save_task({"task_id": "tid-failed", "owner": USER, "status": "FAILED",
                   "stage": "", "created_at": now - 30})
    # 他人任务
    mod.save_task({"task_id": "tid-other", "owner": USER_B, "status": "SUCCEEDED",
                   "stage": "", "created_at": now - 20,
                   "result": {"segments": [{"text": "别人的录音"}], "duration_ms": 1000}})
    mod.save_folder({"folder_id": F1, "name": "张三-合同纠纷", "owner": USER,
                     "created_at": now - 500,
                     "items": [{"kind": "task", "ref": "tid-filed"}]})
    mod.save_folder({"folder_id": F2, "name": "李四离婚案", "owner": USER,
                     "created_at": now - 400, "items": []})
    mod.save_folder({"folder_id": F3, "name": "租赁事务", "owner": USER,
                     "created_at": now - 300, "items": []})


def main():
    root, mod = make_sandbox()
    seed(mod)
    c = mod.app.test_client()
    hdr = {"X-LZ-Token": TOKEN}
    fails = []

    def check(name, cond, detail=""):
        print(("PASS " if cond else "FAIL ") + name + (("  " + detail) if detail and not cond else ""))
        if not cond:
            fails.append(name)

    # ---------- 规则快路：不调用 LLM ----------
    calls = []
    orig_chat = mod.ds_chat

    def spy_chat(*a, **kw):
        calls.append(kw)
        raise AssertionError("rule fast path must not call LLM")

    mod.ds_chat = spy_chat
    mod.generate_folder_suggestion("tid-rule")
    mod.ds_chat = orig_chat
    st = mod.load_task("tid-rule")
    sug = st.get("folder_suggestion") or {}
    check("rule fast path no LLM", calls == [], json.dumps(calls))
    check("rule suggestion ready", sug.get("state") == "ready", json.dumps(sug, ensure_ascii=False))
    check("rule top = expected folder", (sug.get("suggestions") or [{}])[0].get("folder_id") == F1,
          json.dumps(sug.get("suggestions"), ensure_ascii=False))
    check("rule model tag", sug.get("model") == "rule", str(sug.get("model")))

    # ---------- LLM 非法 id 过滤 ----------
    caps = []

    def fake_bad(messages, **kw):
        caps.append(json.dumps(messages, ensure_ascii=False))
        return json.dumps({"suggestions": [
            {"folder_id": "fake-folder-id", "confidence": 0.99, "reason": "编造"},
            {"folder_id": F3, "confidence": 0.7, "reason": "租赁相关"}],
            "new_folder": None})

    mod.ds_chat = fake_bad
    mod.generate_folder_suggestion("tid-llm")
    mod.ds_chat = orig_chat
    sug2 = (mod.load_task("tid-llm").get("folder_suggestion") or {})
    ids = [s.get("folder_id") for s in sug2.get("suggestions") or []]
    check("invalid folder id dropped", "fake-folder-id" not in ids, json.dumps(ids))
    check("valid folder id kept", F3 in ids, json.dumps(ids))
    check("prompt has no embedding", all("embedding" not in x and "0.1" not in x for x in caps),
          caps[0][:200] if caps else "no prompt")
    check("LLM model tag", sug2.get("model") == "test-model", str(sug2.get("model")))

    # ---------- LLM 失败降级 ----------
    def broken_chat(*a, **kw):
        raise RuntimeError("network down")

    mod.ds_chat = broken_chat
    mod.save_task({"task_id": "tid-fallback", "owner": USER, "status": "SUCCEEDED",
                   "stage": "", "filename": "d.m4a", "display_name": "通话-王五-202612091300.m4a",
                   "created_at": time.time(), "is_video": False,
                   "result": {"segments": [{"text": "租赁纠纷"}], "duration_ms": 1000,
                              "speaker_names": {"0": {"name": "王五"}}}})
    mod.generate_folder_suggestion("tid-fallback")
    mod.ds_chat = orig_chat
    sug3 = (mod.load_task("tid-fallback").get("folder_suggestion") or {})
    check("LLM failure degraded", sug3.get("degraded") is True, json.dumps(sug3, ensure_ascii=False))
    check("degraded suggests new folder by contact", any(
        s.get("kind") == "new" and s.get("name") == "王五"
        for s in sug3.get("suggestions") or []),
        json.dumps(sug3.get("suggestions"), ensure_ascii=False))

    # ---------- 已归夹/失败/他人任务不生成 ----------
    before = mod.load_task("tid-filed").get("folder_suggestion")
    mod.generate_folder_suggestion("tid-filed")
    check("filed task skipped", mod.load_task("tid-filed").get("folder_suggestion") == before)
    mod.generate_folder_suggestion("tid-failed")
    check("failed task skipped", mod.load_task("tid-failed").get("folder_suggestion") is None)
    rows_user = mod._unfiled_task_rows(USER)
    check("other owner not visible to user", all(tid != "tid-other" for _, tid, _ in rows_user),
          json.dumps(rows_user, ensure_ascii=False))

    # ---------- list_tasks 兼容 + 建议字段 ----------
    r = c.get("/api/asr/tasks", headers=hdr)
    check("tasks http200", r.status_code == 200, str(r.status_code))
    items = r.get_json().get("tasks") or []
    by_id = {t.get("task_id"): t for t in items}
    check("old fields intact", all("name" in t and "status" in t for t in items))
    check("list carries suggestion", "folder_suggestion" in by_id.get("tid-rule", {}))
    check("filed task still listed (server list is not root filter)",
          "tid-filed" in by_id)

    # ---------- GET / dismiss / reset ----------
    r = c.get("/api/asr/task/tid-rule/suggestion", headers=hdr)
    check("get suggestion 200", r.status_code == 200, str(r.status_code))
    check("get suggestion state", r.get_json().get("folder_suggestion", {}).get("state") == "ready")
    r = c.get("/api/asr/task/tid-other/suggestion", headers=hdr)
    check("other task suggestion 404", r.status_code == 404, str(r.status_code))

    r = c.post("/api/asr/task/tid-rule/suggestion/dismiss", headers=hdr, json={})
    check("dismiss ok", r.status_code == 200 and r.get_json().get("dismissed") is True)
    check("dismiss persisted",
          mod.load_task("tid-rule")["folder_suggestion"]["state"] == "dismissed")

    scheduled = []
    mod.schedule_folder_suggestion = lambda tid: scheduled.append(tid) or True
    r = c.post("/api/asr/task/tid-rule/suggestion/reset", headers=hdr, json={})
    check("reset ok", r.status_code == 200 and r.get_json().get("scheduled") is True)
    check("reset cleared suggestion", "folder_suggestion" not in mod.load_task("tid-rule"))

    # ---------- /folders/suggest 只调度未归夹 ----------
    scheduled.clear()
    r = c.post("/api/asr/folders/suggest", headers=hdr,
               json={"max_tasks": 20, "refresh": True})
    body = r.get_json()
    check("folders/suggest 202", r.status_code == 202, str(r.status_code))
    check("scheduled unfiled only", set(scheduled) >= {"tid-llm", "tid-fallback"}
          and "tid-filed" not in scheduled, json.dumps(scheduled))
    check("unfiled total excludes filed", body.get("unfiled_total", 0) >= 2,
          json.dumps(body, ensure_ascii=False))

    # ---------- 建议不改 folder.json（字节级） ----------
    f1_bytes = (root / "data" / (F1 + ".folder.json")).read_bytes()
    mod.ds_chat = fake_bad
    mod.generate_folder_suggestion("tid-llm")
    mod.ds_chat = orig_chat
    check("folder.json unchanged", (root / "data" / (F1 + ".folder.json")).read_bytes() == f1_bytes)
    check("no auto-created folder", len(list((root / "data").glob("*.folder.json"))) == 3)

    # ---------- 多夹 copy / move 收敛（服务端既有能力） ----------
    r = c.post("/api/asr/folders/%s/items/batch" % F2, headers=hdr,
               json={"items": [{"kind": "task", "ref": "tid-filed"}], "copy": True})
    check("copy to second folder ok", r.status_code == 200 and r.get_json().get("added") == 1,
          r.get_data(as_text=True)[:200])
    f1 = json.loads((root / "data" / (F1 + ".folder.json")).read_text(encoding="utf-8"))
    f2 = json.loads((root / "data" / (F2 + ".folder.json")).read_text(encoding="utf-8"))
    check("copy keeps first membership", any(i.get("ref") == "tid-filed" for i in f1["items"]))
    check("copy adds second membership", any(i.get("ref") == "tid-filed" for i in f2["items"]))
    # 已在目标夹（F2）时再 move：仍应把 F1 的重复归属收敛掉，F2 保留
    r = c.post("/api/asr/folders/%s/items/batch" % F2, headers=hdr,
               json={"items": [{"kind": "task", "ref": "tid-filed"}]})
    f1 = json.loads((root / "data" / (F1 + ".folder.json")).read_text(encoding="utf-8"))
    f2 = json.loads((root / "data" / (F2 + ".folder.json")).read_text(encoding="utf-8"))
    check("move to existing target detaches others",
          not any(i.get("ref") == "tid-filed" for i in f1["items"]))
    check("move to existing target keeps target",
          any(i.get("ref") == "tid-filed" for i in f2["items"]))
    r = c.post("/api/asr/folders/%s/items/batch" % F3, headers=hdr,
               json={"items": [{"kind": "task", "ref": "tid-filed"}]})
    f1 = json.loads((root / "data" / (F1 + ".folder.json")).read_text(encoding="utf-8"))
    f2 = json.loads((root / "data" / (F2 + ".folder.json")).read_text(encoding="utf-8"))
    f3 = json.loads((root / "data" / (F3 + ".folder.json")).read_text(encoding="utf-8"))
    check("move detaches old copies",
          all(not any(i.get("ref") == "tid-filed" for i in f["items"]) for f in (f1, f2)))
    check("move adds target", any(i.get("ref") == "tid-filed" for i in f3["items"]))

    shutil.rmtree(root, ignore_errors=True)
    total = 31
    print("\n%d checks, %d failed" % (total, len(fails)))
    if fails:
        sys.exit(1)
    print("ALL GREEN")


if __name__ == "__main__":
    main()