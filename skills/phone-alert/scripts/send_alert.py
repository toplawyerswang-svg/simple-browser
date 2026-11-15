#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""给用户手机发送强提醒/警告（PhoneReminder 服务，仅使用 Python 标准库）。

示例：
  python send_alert.py --title "⚠️ 生产库连接失败，请立即处理" --in-minutes 8
  python send_alert.py --title "任务完成" --at "2026-11-15 21:30:00"
  python send_alert.py --status 0123456789ab
  python send_alert.py --list
  python send_alert.py --cancel 0123456789ab

环境变量：
  PHONE_REMINDER_BASE_URL  默认 http://8.133.194.29:8800/api/reminder
  PHONE_REMINDER_API_KEY   默认内置个人密钥
"""

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta

DEFAULT_BASE = "http://8.133.194.29:8800/api/reminder"
DEFAULT_KEY = "01099b31cc604d8593d0010f596daf06"
TIME_FMT = "%Y-%m-%d %H:%M:%S"
MIN_LEAD_MINUTES = 6
REPEATS = ("once", "weekly", "monthly", "yearly", "every_n_days")


class CliError(Exception):
    pass


def base_url():
    return os.environ.get("PHONE_REMINDER_BASE_URL", DEFAULT_BASE).rstrip("/")


def api_key():
    return os.environ.get("PHONE_REMINDER_API_KEY", DEFAULT_KEY)


def request_json(method, path, body=None, auth=True, timeout=20):
    url = base_url() + path
    data = None
    headers = {"Accept": "application/json"}
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if auth and method != "GET":
        headers["X-Api-Key"] = api_key()
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            payload = resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as exc:
        payload = exc.read().decode("utf-8", "replace")
        message = payload
        try:
            parsed = json.loads(payload)
            if isinstance(parsed, dict) and parsed.get("error"):
                message = parsed["error"]
        except ValueError:
            pass
        raise CliError("请求失败（HTTP %s）：%s" % (exc.code, message.strip() or "无响应体"))
    except urllib.error.URLError as exc:
        raise CliError("无法连接提醒服务 %s：%s" % (url, exc.reason))
    try:
        root = json.loads(payload)
    except ValueError:
        raise CliError("服务端响应不是 JSON：%s" % payload[:200])
    if not isinstance(root, dict):
        raise CliError("服务端响应格式异常：%s" % payload[:200])
    if root.get("ok") is False:
        raise CliError("服务端返回错误：%s" % (root.get("error") or "未知错误"))
    return root


def server_now():
    root = request_json("GET", "/health", auth=False)
    raw = root.get("time")
    if not isinstance(raw, str):
        raise CliError("健康检查未返回服务器时间")
    try:
        return datetime.strptime(raw, TIME_FMT)
    except ValueError:
        raise CliError("无法解析服务器时间：%s" % raw)


def parse_time(raw):
    try:
        return datetime.strptime(raw.strip(), TIME_FMT)
    except ValueError:
        raise CliError("时间格式必须是 YYYY-MM-DD HH:MM:SS（北京时间），收到：%s" % raw)


def fmt(dt):
    return dt.strftime(TIME_FMT)


def print_json(value):
    print(json.dumps(value, ensure_ascii=False, indent=2))


def build_payload(args, now):
    title = (args.title or "").strip()
    if not 1 <= len(title) <= 100:
        raise CliError("title 必须为 1~100 字符（当前 %d 字）" % len(title))
    if args.repeat == "every_n_days" and not (args.interval_days and 1 <= args.interval_days <= 3650):
        raise CliError("repeat=every_n_days 时必须提供 --interval-days（1~3650）")

    target = parse_time(args.at) if args.at else now + timedelta(minutes=args.in_minutes)
    if target <= now:
        raise CliError("提醒时间必须晚于服务器当前时间（%s）" % fmt(now))
    lead = (target - now).total_seconds() / 60.0
    if lead < MIN_LEAD_MINUTES and not args.force:
        raise CliError(
            "提醒时间距服务器当前时间只有 %.0f 分钟，手机可能来不及同步。"
            "请改到至少 %d 分钟后，或加 --force 明确接受风险。" % (lead, MIN_LEAD_MINUTES)
        )

    payload = {"title": title, "time": fmt(target), "repeat": args.repeat}
    if args.repeat == "every_n_days":
        payload["interval_days"] = int(args.interval_days)
    if args.disabled:
        payload["enabled"] = False
    return payload, target, lead


def cmd_send(args):
    now = server_now()
    payload, target, lead = build_payload(args, now)
    if args.dry_run:
        print("将要发送（服务器当前时间 %s，约 %.0f 分钟后）：" % (fmt(now), lead))
        print_json(payload)
        return 0

    root = request_json("POST", "/reminders", body=payload)
    data = root.get("data") or {}
    if args.json:
        print_json(data)
        return 0

    print("已创建提醒：%s" % data.get("title"))
    print("编号：%s" % data.get("id"))
    print("响铃时间：%s（约 %.0f 分钟后）" % (data.get("time"), lead))
    print("下次触发：%s" % (data.get("next_trigger_at") or "—（已停用或已过期）"))
    if args.disabled:
        print("状态：已停用（测试用，不会响铃）")
    else:
        print("手机约 5 分钟内同步，到点全屏响铃 10 分钟。")
        print("核对送达：python send_alert.py --status %s" % data.get("id"))
    return 0


def cmd_status(args):
    root = request_json("GET", "/reminders/%s" % args.status)
    data = root.get("data") or {}
    report = data.get("report") or {}
    if args.json:
        print_json(data)
        return 0
    print("提醒：%s" % data.get("title"))
    print("编号：%s" % data.get("id"))
    print("原定时间：%s（%s）" % (data.get("time"), data.get("repeat")))
    print("状态：%s" % ("启用" if data.get("enabled") else "已停用"))
    print("下次触发：%s" % (data.get("next_trigger_at") or "—"))
    print("手机确认收到：%s" % ("是" if report.get("received") else "否（可能尚未同步）"))
    print("已响铃：%s 次，最近 %s" % (report.get("executed_count", 0), report.get("last_executed_at") or "—"))
    return 0


def cmd_list(args):
    root = request_json("GET", "/reminders?enabled=1")
    items = root.get("data") or []
    if args.json:
        print_json(items[: args.limit])
        return 0
    print("启用中的提醒：%d 条" % root.get("count", len(items)))
    for item in items[: args.limit]:
        when = item.get("next_trigger_at") or item.get("time")
        print("%s  %s  %s" % (item.get("id"), when, item.get("title")))
    if len(items) > args.limit:
        print("… 其余 %d 条已省略（--limit 可调整）" % (len(items) - args.limit))
    return 0


def cmd_cancel(args):
    root = request_json("DELETE", "/reminders/%s" % args.cancel)
    data = root.get("data") or {}
    if args.json:
        print_json(data)
        return 0
    print("已删除提醒：%s（%s），不可恢复。" % (data.get("title"), data.get("id")))
    return 0


def cmd_health(args):
    root = request_json("GET", "/health", auth=False)
    if args.json:
        print_json(root)
    else:
        print("服务正常：%s，服务器时间 %s" % (root.get("service", "reminder"), root.get("time")))
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description="给用户手机发送强提醒/警告（PhoneReminder）")
    parser.add_argument("--title", help="告警标题，1~100 字符（响铃页只显示它）")
    parser.add_argument("--in-minutes", type=int, default=8, help="相对服务器时间的提前量，默认 8，最小 6")
    parser.add_argument("--at", help="绝对时间 YYYY-MM-DD HH:MM:SS（北京时间），优先于 --in-minutes")
    parser.add_argument("--repeat", default="once", choices=REPEATS, help="重复规则，默认 once")
    parser.add_argument("--interval-days", type=int, help="every_n_days 的间隔天数")
    parser.add_argument("--disabled", action="store_true", help="创建为已停用（测试用，不会响铃）")
    parser.add_argument("--force", action="store_true", help="允许小于 6 分钟的提前量")
    parser.add_argument("--dry-run", action="store_true", help="只打印将要发送的 JSON，不创建")
    parser.add_argument("--status", metavar="ID", help="查询单条提醒的送达/响铃情况")
    parser.add_argument("--cancel", metavar="ID", help="永久删除一条提醒")
    parser.add_argument("--list", action="store_true", help="列出启用中的提醒")
    parser.add_argument("--limit", type=int, default=20, help="--list 最多显示条数，默认 20")
    parser.add_argument("--health", action="store_true", help="检查服务与服务器时间")
    parser.add_argument("--json", action="store_true", help="输出 JSON（便于程序解析）")
    args = parser.parse_args(argv)

    try:
        if args.status:
            return cmd_status(args)
        if args.cancel:
            return cmd_cancel(args)
        if args.list:
            return cmd_list(args)
        if args.health:
            return cmd_health(args)
        if args.title:
            return cmd_send(args)
        parser.error("需要 --title，或 --status / --cancel / --list / --health")
    except CliError as exc:
        print("错误：%s" % exc, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())