"""Upgrade a disposable M0_Verify v1 save, then kill/relaunch after each durable step."""
import json
import re
from device_probe import adb, args, clock, launch, package, page, shot, snapshot, tap

EXTRA = ("month_runs", "inbox", "month_reviews")
RUNNER = "cn.shitu.game.dev.test/cn.shitu.game.MonthProbe"
assert adb("shell", "settings", "get", "global", "airplane_mode_on").strip() == b"1"


def run(mode):
    return adb("shell", "am", "instrument", "-w", "-r", "-e", "mode", mode, RUNNER).decode()


def interrupt(mode, version, cursor):
    result = run(mode)
    assert f"boundary={mode}:{version}:{cursor}" in result and "Process crashed" in result, result
    return snapshot(EXTRA, version=3)


def upgrade():
    before = snapshot(version=1)
    assert clock(before) == (1, 1, 12, "MONTH_CLOSE", 1)
    assert before["notices"][0]["acknowledged"] == 1
    for apk in ("app/build/outputs/apk/debug/app-debug.apk",
                "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"):
        assert b"Success" in adb("install", "-r", apk)
    launch()
    assert "已知悉" in page("推进时间")
    shot("upgraded.png")
    assert snapshot(version=3) == before
    return before


def verify_backup(before):
    names = adb("shell", "run-as", package, "ls", "no_backup").decode().split()
    backups = [name for name in names if re.fullmatch(r"before-v2-[0-9]+.ready", name)]
    assert len(backups) == 1, names
    assert snapshot(directory="no_backup/" + backups[0], version=1) == before
    print("PASS migration and readable v1 backup: every column of the five original tables")


def check_unpublished(data, cursor, before):
    head = dict(data["worlds"][0])
    assert head["running"] == 1
    head["running"] = 0
    assert head == before["worlds"][0]
    for table in ("notices", "receipts", "audit"):
        assert data[table] == before[table]
    assert not data["month_reviews"] and not data["inbox"]
    row, = data["month_runs"]
    assert row["revision"] == row["cursor"] == cursor
    assert row["targetVersion"] == 2 and row["baseVersion"] == 1
    assert len(data["outbox"]) == 1 + (cursor == 7)
    assert [e for e in data["outbox"] if e["visibilityState"] == "PUBLISHED"] == before["outbox"]
    if cursor == 7:
        event, = [e for e in data["outbox"] if e["visibilityState"] == "PENDING_PUBLICATION"]
        assert row["eventId"] == event["eventId"]
    return row["runId"]


def check_committed(data, count, plans, delivered=True):
    assert clock(data) == (count + 1, 2 + (count - 1) // 12, 1 + (count - 1) % 12, "MONTH_CLOSE", 1)
    assert data["worlds"][0]["running"] == 0
    assert len(data["receipts"]) == plans + 1
    assert len(data["outbox"]) == len(data["audit"]) == count + 1
    events = {e["eventId"]: e for e in data["outbox"]}
    assert set(events) == {a["eventId"] for a in data["audit"]}
    assert all(e["visibilityState"] == "PUBLISHED" for e in events.values())
    rows = [row for row in data["month_runs"] if row["status"] == "COMMITTED"]
    assert sorted(row["targetVersion"] for row in rows) == list(range(2, count + 2))
    for row in rows:
        event = events[row["eventId"]]
        payload = json.loads(event["payload"])
        assert payload["runId"] == row["runId"] and payload["worldVersion"] == row["targetVersion"]
        assert payload["acknowledged"] and payload["type"] == "MONTH_CLOSED"
    projected = {row["eventId"] for row in rows} if delivered else set()
    for table in ("inbox", "month_reviews"):
        assert len(data[table]) == len(projected)
        assert {r["eventId"] for r in data[table]} == projected


def phases(before, initial):
    first = check_unpublished(initial, 0, before)
    for cursor in range(1, 8):
        data = interrupt("step", 1, cursor)
        assert check_unpublished(data, cursor, before) == first
    launch()
    labels = page("继续推进")
    assert "12 月" in labels and "推进时间" not in labels and "月度回顾" not in labels
    shot("recovery.png")
    assert snapshot(EXTRA) == data
    published = interrupt("publish", 2, "null")
    check_committed(published, 1, 1, delivered=False)
    launch()
    assert "1 月" in page("推进时间")
    tap("档案")
    page("月度回顾")
    shot("archive.png")
    saved = snapshot(EXTRA)
    check_committed(saved, 1, 1)
    launch()
    page("推进时间")
    assert snapshot(EXTRA) == saved
    print("PASS 9 process deaths: begin, phases 1..7, publish; exactly one projection on restart")


def resume_or_abandon():
    interrupted = interrupt("stage", 2, 7)
    launch()
    page("继续推进")
    tap("放弃进度")
    tap("取消")
    assert snapshot(EXTRA) == interrupted
    launch()
    tap("放弃进度")
    tap("确认放弃")
    page("推进时间")
    abandoned = snapshot(EXTRA)
    check_committed(abandoned, 1, 1)
    assert sum(r["status"] == "ABANDONED" for r in abandoned["month_runs"]) == 1
    interrupted = interrupt("stage", 2, 7)
    run_id, = [r["runId"] for r in interrupted["month_runs"] if r["status"] == "COMMITTING"]
    launch()
    tap("继续推进")
    page("已完成 1 个月的推进。")
    saved = snapshot(EXTRA)
    check_committed(saved, 2, 2)
    assert [r["status"] for r in saved["month_runs"] if r["runId"] == run_id] == ["COMMITTED"]
    print("PASS cancel abandon; abandon only staging; restart and resume same run")


def plans():
    before = snapshot(EXTRA)
    launch()
    tap("推进时间")
    page("第 2 年 2 月  →  第 2 年 3 月")
    shot("plan.png")
    tap("12 个月")
    page("第 2 年 2 月  →  第 3 年 2 月")
    tap("取消")
    page("推进时间")
    assert snapshot(EXTRA) == before
    count = 2
    for n, (option, length) in enumerate([("3 个月", 3), ("12 个月", 12),
                                          ("到下一个关键事件", 1), (None, 1)], 3):
        launch()
        tap("推进时间")
        if count == 17:
            page("第 3 年 5 月  →  第 3 年 6 月")
        if option:
            tap(option)
        tap("开始推进", twice=True)
        outcome = ("没有需要决定的事件，已推进至下个月末。" if option == "到下一个关键事件"
                   else f"已完成 {length} 个月的推进。")
        page(outcome)
        if length == 3:
            shot("review.png")
        tap("收起")
        assert outcome not in page("推进时间")
        count += length
        saved = snapshot(EXTRA)
        check_committed(saved, count, n)
    launch()
    tap("档案")
    page("较早")
    tap("较早")
    page("第 2 年 7 月 · 月度回顾")
    tap("较新")
    page("第 3 年 7 月 · 月度回顾")
    assert snapshot(EXTRA) == saved
    print("PASS default/cancel, double confirm, all four plans, pagination, 19 months, 6 advance receipts")


def stop_batch():
    # Use the button positions actually rendered on this disposable emulator.
    def center(bounds):
        x, y, x2, y2 = map(int, re.findall("[0-9]+", bounds))
        return (x + x2) // 2, (y + y2) // 2

    launch()
    stop = center(page("推进时间")["推进时间"])
    tap("推进时间")
    tap("12 个月")
    begin = center(page("开始推进")["开始推进"])
    # A user tapping the same bottom control after reacting to the first published month.
    adb("shell", "input tap %d %d; sleep 0.8; input tap %d %d" % (*begin, *stop))
    labels = page("推进时间")
    assert any("已停止后续推进" in label for label in labels), list(labels)
    shot("stopped.png")
    after = snapshot(EXTRA)
    count = after["worlds"][0]["version"] - 1
    assert 19 < count < 31, count
    check_committed(after, count, 7)
    launch()
    page("推进时间")
    assert snapshot(EXTRA) == after
    print(f"PASS UI stop after {count - 19} of 12 whole months; unchanged after restart")


if __name__ == "__main__":
    original = upgrade()
    verify_backup(original)
    checks = run("checks")
    assert "result=PASS:checks" in checks, checks
    print("PASS real Room transaction faults, damaged checkpoints, stale commands, safe stops and redelivery")
    phases(original, interrupt("begin", 1, 0))
    resume_or_abandon()
    plans()
    stop_batch()
