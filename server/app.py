import json
import logging
import os
import sqlite3
import time
import uuid
from calendar import monthrange
from datetime import datetime, timedelta

from flask import Flask, g, jsonify, request, send_file
import waitress

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
with open(os.path.join(BASE_DIR, "config.json"), "r", encoding="utf-8-sig") as f:
    CONFIG = json.load(f)

DB_PATH = CONFIG["db_path"]
API_KEY = CONFIG["api_key"]
HOST = CONFIG.get("host", "127.0.0.1")
PORT = int(CONFIG.get("port", 8900))

REPEAT_TYPES = ("once", "weekly", "monthly", "yearly", "every_n_days")
TIME_FORMAT = "%Y-%m-%d %H:%M:%S"
MAX_LOOP = 5000
WATCH_MAX_TIMEOUT = 110

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [reminder] %(levelname)s %(message)s",
)
log = logging.getLogger("reminder")

app = Flask(__name__)


def get_db():
    conn = getattr(g, "_db", None)
    if conn is None:
        conn = sqlite3.connect(DB_PATH, timeout=10)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("PRAGMA busy_timeout=5000")
        g._db = conn
    return conn


@app.teardown_appcontext
def close_db(_exc):
    conn = getattr(g, "_db", None)
    if conn is not None:
        conn.close()


def init_db():
    os.makedirs(os.path.dirname(DB_PATH), exist_ok=True)
    conn = sqlite3.connect(DB_PATH)
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS reminders (
            id            TEXT PRIMARY KEY,
            title         TEXT NOT NULL,
            time          TEXT NOT NULL,
            repeat        TEXT NOT NULL,
            interval_days INTEGER,
            enabled       INTEGER NOT NULL DEFAULT 1,
            created_at    TEXT NOT NULL,
            updated_at    TEXT NOT NULL
        )
        """
    )
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS receipts (
            reminder_id TEXT NOT NULL,
            device_id   TEXT NOT NULL,
            received_at TEXT NOT NULL,
            reported_at TEXT NOT NULL,
            PRIMARY KEY (reminder_id, device_id)
        )
        """
    )
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS executions (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            reminder_id TEXT NOT NULL,
            device_id   TEXT NOT NULL,
            occurred_at TEXT NOT NULL,
            reported_at TEXT NOT NULL,
            UNIQUE (reminder_id, device_id, occurred_at)
        )
        """
    )
    # 变更版本号：提醒新建/更新/删除时递增，供 /watch 长轮询即时唤醒手机
    conn.execute(
        "CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value INTEGER NOT NULL)"
    )
    conn.execute("INSERT OR IGNORE INTO meta(key, value) VALUES('version', 0)")
    conn.commit()
    conn.close()


def now_str():
    return datetime.now().strftime(TIME_FORMAT)


def read_version(conn):
    row = conn.execute("SELECT value FROM meta WHERE key='version'").fetchone()
    return int(row["value"]) if row is not None else 0


def bump_version(conn):
    """提醒列表发生变更时递增版本号（与业务写入在同一事务内提交）"""
    cur = conn.execute("UPDATE meta SET value=value+1 WHERE key='version'")
    if cur.rowcount == 0:
        conn.execute("INSERT INTO meta(key, value) VALUES('version', 1)")


def parse_time(s):
    if not isinstance(s, str):
        raise ValueError("time 必须是字符串")
    return datetime.strptime(s.strip(), TIME_FORMAT)


def add_months(dt, k):
    total = dt.month - 1 + k
    year = dt.year + total // 12
    month = total % 12 + 1
    day = min(dt.day, monthrange(year, month)[1])
    return dt.replace(year=year, month=month, day=day)


def add_years(dt, k):
    try:
        return dt.replace(year=dt.year + k)
    except ValueError:
        return dt.replace(year=dt.year + k, day=28)


def next_occurrence(time_str, repeat, interval_days, ref=None):
    base = parse_time(time_str)
    ref = ref or datetime.now()
    if repeat == "once":
        return base if base > ref else None
    step_days = int(interval_days or 0)
    for k in range(1, MAX_LOOP + 1):
        if repeat == "weekly":
            candidate = base + timedelta(days=7 * k)
        elif repeat == "monthly":
            candidate = add_months(base, k)
        elif repeat == "yearly":
            candidate = add_years(base, k)
        elif repeat == "every_n_days":
            candidate = base + timedelta(days=step_days * k)
        else:
            raise ValueError(f"不支持的 repeat: {repeat}")
        if candidate > ref:
            return candidate
    return None


def validate(data, partial=False):
    errors = []
    if "title" in data or not partial:
        title = data.get("title")
        if not isinstance(title, str) or not (1 <= len(title.strip()) <= 100):
            errors.append("title 必须为 1~100 字符的字符串")
    if "time" in data or not partial:
        try:
            parse_time(data.get("time"))
        except (ValueError, TypeError):
            errors.append("time 格式必须为 YYYY-MM-DD HH:MM:SS（北京时间）")
    repeat = data.get("repeat")
    if repeat in data or not partial:
        if repeat not in REPEAT_TYPES:
            errors.append("repeat 必须是 once/weekly/monthly/yearly/every_n_days 之一")
    interval = data.get("interval_days")
    if interval is not None:
        if not isinstance(interval, int) or isinstance(interval, bool) or not (1 <= interval <= 3650):
            errors.append("interval_days 必须为 1~3650 的整数")
    if (repeat in data or not partial) and data.get("repeat") == "every_n_days":
        if not isinstance(interval, int) or isinstance(interval, bool) or not (1 <= interval <= 3650):
            errors.append("repeat=every_n_days 时 interval_days 必填（1~3650）")
    if "enabled" in data and not isinstance(data.get("enabled"), bool):
        errors.append("enabled 必须为布尔值")
    return errors


REPORT_EMPTY = {
    "received": False,
    "received_count": 0,
    "last_received_at": None,
    "executed_count": 0,
    "last_executed_at": None,
}


def report_summary(reminder_ids):
    ids = list(dict.fromkeys(reminder_ids))
    result = {rid: dict(REPORT_EMPTY) for rid in ids}
    if not ids:
        return result
    conn = get_db()
    marks = ",".join("?" * len(ids))
    for row in conn.execute(
        f"SELECT reminder_id, COUNT(*) AS cnt, MAX(received_at) AS last_at "
        f"FROM receipts WHERE reminder_id IN ({marks}) GROUP BY reminder_id",
        ids,
    ):
        if row["reminder_id"] in result:
            result[row["reminder_id"]].update(
                received=True, received_count=row["cnt"], last_received_at=row["last_at"]
            )
    for row in conn.execute(
        f"SELECT reminder_id, COUNT(*) AS cnt, MAX(occurred_at) AS last_at "
        f"FROM executions WHERE reminder_id IN ({marks}) GROUP BY reminder_id",
        ids,
    ):
        if row["reminder_id"] in result:
            result[row["reminder_id"]].update(
                executed_count=row["cnt"], last_executed_at=row["last_at"]
            )
    return result


def row_to_dict(row, report=None):
    enabled = bool(row["enabled"])
    next_trigger = None
    if enabled:
        try:
            occ = next_occurrence(row["time"], row["repeat"], row["interval_days"])
            next_trigger = occ.strftime(TIME_FORMAT) if occ else None
        except (ValueError, OverflowError):
            next_trigger = None
    return {
        "id": row["id"],
        "title": row["title"],
        "time": row["time"],
        "repeat": row["repeat"],
        "interval_days": row["interval_days"],
        "enabled": enabled,
        "created_at": row["created_at"],
        "updated_at": row["updated_at"],
        "next_trigger_at": next_trigger,
        "report": report if report is not None else dict(REPORT_EMPTY),
    }


def validate_report_item(item, index):
    if not isinstance(item, dict):
        return "第%d项必须是 JSON 对象" % index
    rid = item.get("reminder_id")
    if not isinstance(rid, str) or not rid.strip():
        return "reminder_id 必须为非空字符串"
    device_id = item.get("device_id")
    if not isinstance(device_id, str) or not (1 <= len(device_id.strip()) <= 100):
        return "device_id 必须为 1~100 字符的字符串"
    if item.get("event") not in ("received", "executed"):
        return "event 必须为 received/executed"
    if item.get("at") is not None:
        try:
            parse_time(item["at"])
        except (ValueError, TypeError):
            return "at 格式必须为 YYYY-MM-DD HH:MM:SS（北京时间）"
    return None


def check_api_key():
    key = request.headers.get("X-Api-Key") or request.args.get("api_key")
    return key == API_KEY


def fetch_row(rid):
    return get_db().execute("SELECT * FROM reminders WHERE id=?", (rid,)).fetchone()


@app.get("/")
def index():
    return jsonify(
        {
            "service": "reminder",
            "description": "手机提醒管理 API",
            "prefix": "/api/reminder",
            "endpoints": [
                "GET  /api/reminder/health",
                "GET  /api/reminder/reminders?enabled=1",
                "POST /api/reminder/reminders",
                "GET  /api/reminder/reminders/{id}",
                "PUT  /api/reminder/reminders/{id}",
                "DELETE /api/reminder/reminders/{id}",
                "GET  /api/reminder/app/version",
                "GET  /api/reminder/app/apk",
            ],
        }
    )


@app.get("/api/reminder/health")
def health():
    return jsonify({"status": "ok", "service": "reminder", "time": now_str()})


@app.get("/api/reminder/reminders")
def list_reminders():
    enabled = request.args.get("enabled")
    sql = "SELECT * FROM reminders"
    params = []
    if enabled in ("1", "true", "True"):
        sql += " WHERE enabled=1"
    rows = get_db().execute(sql + " ORDER BY time ASC, id ASC", params).fetchall()
    summaries = report_summary([r["id"] for r in rows])
    items = [row_to_dict(r, summaries[r["id"]]) for r in rows]
    return jsonify({"ok": True, "count": len(items), "data": items})


@app.get("/api/reminder/version")
def reminder_version():
    return jsonify({"ok": True, "version": read_version(get_db())})


@app.get("/api/reminder/watch")
def watch_reminders():
    """
    长轮询实时通道：版本号变化立即返回，否则挂起至 timeout（默认 30s，最大 110s）。
    手机端保持一条挂起请求即可在提醒变化后秒级获知，无需高频轮询。
    """
    try:
        client_version = int(request.args.get("version", "-1"))
    except (TypeError, ValueError):
        return jsonify({"ok": False, "error": "version 必须为整数"}), 400
    try:
        timeout = float(request.args.get("timeout", "30"))
    except (TypeError, ValueError):
        timeout = 30.0
    timeout = max(0.0, min(timeout, WATCH_MAX_TIMEOUT))
    deadline = time.monotonic() + timeout
    conn = get_db()
    while True:
        current = read_version(conn)
        if client_version != current:
            return jsonify({"ok": True, "changed": True, "version": current})
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            return jsonify({"ok": True, "changed": False, "version": current})
        time.sleep(min(0.5, remaining))


@app.post("/api/reminder/reminders")
def create_reminder():
    if not check_api_key():
        return jsonify({"ok": False, "error": "缺少或错误的 X-Api-Key"}), 401
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return jsonify({"ok": False, "error": "请求体必须为 JSON 对象"}), 400
    errors = validate(data, partial=False)
    if errors:
        return jsonify({"ok": False, "error": "；".join(errors)}), 400
    rid = uuid.uuid4().hex[:12]
    now = now_str()
    get_db().execute(
        "INSERT INTO reminders(id,title,time,repeat,interval_days,enabled,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)",
        (
            rid,
            data["title"].strip(),
            data["time"].strip(),
            data["repeat"],
            data.get("interval_days"),
            1 if data.get("enabled", True) else 0,
            now,
            now,
        ),
    )
    bump_version(get_db())
    get_db().commit()
    row = fetch_row(rid)
    log.info("created reminder id=%s title=%s time=%s repeat=%s", rid, data["title"], data["time"], data["repeat"])
    return jsonify({"ok": True, "data": row_to_dict(row)}), 201


@app.get("/api/reminder/reminders/<rid>")
def get_reminder(rid):
    row = fetch_row(rid)
    if row is None:
        return jsonify({"ok": False, "error": f"提醒不存在: {rid}"}), 404
    return jsonify({"ok": True, "data": row_to_dict(row, report_summary([rid])[rid])})


@app.put("/api/reminder/reminders/<rid>")
def update_reminder(rid):
    if not check_api_key():
        return jsonify({"ok": False, "error": "缺少或错误的 X-Api-Key"}), 401
    row = fetch_row(rid)
    if row is None:
        return jsonify({"ok": False, "error": f"提醒不存在: {rid}"}), 404
    data = request.get_json(silent=True)
    if not isinstance(data, dict) or not data:
        return jsonify({"ok": False, "error": "请求体必须为非空 JSON 对象"}), 400
    errors = validate(data, partial=True)
    if errors:
        return jsonify({"ok": False, "error": "；".join(errors)}), 400

    merged = {
        "title": data.get("title", row["title"]),
        "time": data.get("time", row["time"]),
        "repeat": data.get("repeat", row["repeat"]),
        "interval_days": data.get("interval_days", row["interval_days"]),
        "enabled": data.get("enabled", bool(row["enabled"])),
    }
    errors = validate(merged, partial=False)
    if errors:
        return jsonify({"ok": False, "error": "；".join(errors)}), 400
    get_db().execute(
        "UPDATE reminders SET title=?,time=?,repeat=?,interval_days=?,enabled=?,updated_at=? WHERE id=?",
        (
            merged["title"].strip() if isinstance(merged["title"], str) else merged["title"],
            merged["time"],
            merged["repeat"],
            merged["interval_days"],
            1 if merged["enabled"] else 0,
            now_str(),
            rid,
        ),
    )
    bump_version(get_db())
    get_db().commit()
    log.info("updated reminder id=%s fields=%s", rid, sorted(data.keys()))
    return jsonify({"ok": True, "data": row_to_dict(fetch_row(rid))})


@app.delete("/api/reminder/reminders/<rid>")
def delete_reminder(rid):
    if not check_api_key():
        return jsonify({"ok": False, "error": "缺少或错误的 X-Api-Key"}), 401
    row = fetch_row(rid)
    if row is None:
        return jsonify({"ok": False, "error": f"提醒不存在: {rid}"}), 404
    conn = get_db()
    summary = report_summary([rid])[rid]
    conn.execute("DELETE FROM receipts WHERE reminder_id=?", (rid,))
    conn.execute("DELETE FROM executions WHERE reminder_id=?", (rid,))
    conn.execute("DELETE FROM reminders WHERE id=?", (rid,))
    bump_version(conn)
    conn.commit()
    log.info("deleted reminder id=%s", rid)
    return jsonify({"ok": True, "data": row_to_dict(row, summary), "deleted": True})


@app.post("/api/reminder/reports")
def post_reports():
    if not check_api_key():
        return jsonify({"ok": False, "error": "缺少或错误的 X-Api-Key"}), 401
    data = request.get_json(silent=True)
    if isinstance(data, dict) and "reports" in data:
        data = data["reports"]
    if isinstance(data, dict):
        data = [data]
    if not isinstance(data, list) or not data:
        return jsonify({"ok": False, "error": '请求体必须为上报对象、对象数组或 {"reports": [...]}，且不能为空'}), 400
    if len(data) > 200:
        return jsonify({"ok": False, "error": "单次最多上报 200 条"}), 400

    conn = get_db()
    now = now_str()
    results = []
    accepted = 0
    for index, item in enumerate(data):
        err = validate_report_item(item, index)
        if err:
            results.append({"index": index, "accepted": False, "reason": err})
            continue
        rid = item["reminder_id"].strip()
        device_id = item["device_id"].strip()
        event = item["event"]
        if fetch_row(rid) is None:
            results.append({"index": index, "accepted": False, "reason": f"提醒不存在: {rid}"})
            continue
        at = parse_time(item["at"]).strftime(TIME_FORMAT) if item.get("at") else now
        if event == "received":
            conn.execute(
                "INSERT INTO receipts(reminder_id,device_id,received_at,reported_at) VALUES(?,?,?,?) "
                "ON CONFLICT(reminder_id,device_id) DO UPDATE SET received_at=excluded.received_at, reported_at=excluded.reported_at",
                (rid, device_id, at, now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO executions(reminder_id,device_id,occurred_at,reported_at) VALUES(?,?,?,?)",
                (rid, device_id, at, now),
            )
        accepted += 1
        results.append({"index": index, "accepted": True, "event": event, "reminder_id": rid, "device_id": device_id})
    conn.commit()
    log.info("reports: accepted=%d rejected=%d", accepted, len(data) - accepted)
    return jsonify({"ok": True, "data": {"accepted": accepted, "rejected": len(data) - accepted, "results": results}})


@app.get("/api/reminder/reminders/<rid>/reports")
def reminder_reports(rid):
    row = fetch_row(rid)
    if row is None:
        return jsonify({"ok": False, "error": f"提醒不存在: {rid}"}), 404
    conn = get_db()
    receipts = [
        {"device_id": r["device_id"], "received_at": r["received_at"], "reported_at": r["reported_at"]}
        for r in conn.execute(
            "SELECT device_id, received_at, reported_at FROM receipts WHERE reminder_id=? "
            "ORDER BY received_at DESC, device_id ASC",
            (rid,),
        ).fetchall()
    ]
    executions = [
        {"device_id": r["device_id"], "occurred_at": r["occurred_at"], "reported_at": r["reported_at"]}
        for r in conn.execute(
            "SELECT device_id, occurred_at, reported_at FROM executions WHERE reminder_id=? "
            "ORDER BY occurred_at DESC, id DESC LIMIT 200",
            (rid,),
        ).fetchall()
    ]
    return jsonify({"ok": True, "data": {"reminder_id": rid, "receipts": receipts, "executions": executions}})


# ---------------------------------------------------------------- APP 自更新（只读）

APK_DIR = CONFIG.get("apk_dir") or os.path.join(BASE_DIR, "apk")
APK_MIME = "application/vnd.android.package-archive"


def read_apk_manifest():
    """读取 APP 更新清单；未发布或文件损坏返回 None。

    清单由 publish_apk.py 发布时写入 <apk_dir>/manifest.json，本服务只读不写，
    因此发布新版本无需重启服务。
    """
    path = os.path.join(APK_DIR, "manifest.json")
    try:
        with open(path, "r", encoding="utf-8-sig") as f:
            data = json.load(f)
    except (OSError, ValueError):
        return None
    return data if isinstance(data, dict) else None


@app.get("/api/reminder/app/version")
def app_update_manifest():
    if not check_api_key():
        return jsonify({"ok": False, "error": "缺少或错误的 X-Api-Key"}), 401
    return jsonify({"ok": True, "data": read_apk_manifest()})


@app.get("/api/reminder/app/apk")
def app_update_apk():
    if not check_api_key():
        return jsonify({"ok": False, "error": "缺少或错误的 X-Api-Key"}), 401
    manifest = read_apk_manifest()
    if not manifest:
        return jsonify({"ok": False, "error": "尚未发布更新"}), 404
    # 文件名只取 basename，清单即使被写入相对路径也不会穿越出 apk_dir
    name = os.path.basename(str(manifest.get("file") or ""))
    path = os.path.join(APK_DIR, name) if name else ""
    if not name or not os.path.isfile(path):
        return jsonify({"ok": False, "error": "更新包文件缺失"}), 404
    log.info("apk download: file=%s", name)
    return send_file(path, mimetype=APK_MIME)


@app.errorhandler(404)
def not_found(_e):
    return jsonify({"ok": False, "error": "接口不存在，请参考 GET /"}), 404


@app.errorhandler(405)
def method_not_allowed(_e):
    return jsonify({"ok": False, "error": "HTTP 方法不允许"}), 405


@app.errorhandler(Exception)
def internal_error(e):
    log.exception("internal error: %s", e)
    return jsonify({"ok": False, "error": f"服务器内部错误: {e}"}), 500


if __name__ == "__main__":
    init_db()
    log.info("reminder API 启动: %s:%s db=%s", HOST, PORT, DB_PATH)
    waitress.serve(app, host=HOST, port=PORT, threads=16)
