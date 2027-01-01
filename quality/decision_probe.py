"""After month_probe.py, use only its disposable offline emulator and separate test APK."""
import json
from month_probe import EXTRA, adb, launch, package, page, run, shot, snapshot, tap

TABLES = EXTRA + ("decision_journal", "pending_decisions")
LAB = "m0-decision-lab"
FIRST = "收到一份模拟记录，请选择处理方式。"
SECOND = "另有一份模拟附件需要回应。"
VERIFY = "核对并记录 · 用 1 份额度"
RECORD = "直接记录 · 不消耗额度"
DETAIL = "已回应 2 项决定，使用 1 份模拟额度。"


def world(data, name):
    return {k: [r for r in rows if r["worldId"] == name] for k, rows in data.items()}


def lab():
    data = snapshot(TABLES, version=3)
    assert world(data, "m0-notice") == original
    return world(data, LAB)


def interrupt(mode, version, revision):
    result = run(mode)
    marker = f"boundary={mode}:{version}:{revision}"
    assert marker in result and "Process crashed" in result, result
    print("KILL", marker)
    return lab()


def staged(data, revision, count, pending):
    head, = data["worlds"]
    assert head["running"] == 1 and head["version"] == 0 and head["month"] == 12
    for key in ("month_reviews", "receipts", "audit", "inbox"):
        assert not data[key], key
    row, = data["month_runs"]
    assert row["revision"] == revision and row["cursor"] == revision - count
    assert len(data["outbox"]) == count + (row["cursor"] == 7)
    assert all(e["visibilityState"] == "PENDING_PUBLICATION" for e in data["outbox"])
    assert len(data["decision_journal"]) == count
    if count:
        assert sum(r["cost"] for r in data["decision_journal"]) == 1
        assert all(r["balance"] == 0 for r in data["decision_journal"])
    if pending:
        p, = data["pending_decisions"]
        assert row["status"] == "PAUSED_FOR_PLAYER" and p["subject"] == pending
        assert p["revision"] == revision and p["runId"] == row["runId"]
        assert p["actions"] == ("RECORD" if count else "RECORD,VERIFY")
    else:
        assert not data["pending_decisions"]
    return row["runId"]


def check_published(data, months, projections):
    head, = data["worlds"]
    assert head["version"] == months and head["running"] == 0 and not data["pending_decisions"]
    assert len(data["month_reviews"]) == len(data["inbox"]) == projections
    assert len(data["receipts"]) == len(data["month_runs"]) == months
    assert all(row["status"] == "COMMITTED" for row in data["month_runs"])
    assert len(data["outbox"]) == len(data["audit"]) == 3 * months
    assert all(e["visibilityState"] == "PUBLISHED" for e in data["outbox"])
    assert {e["eventId"] for e in data["outbox"]} == {e["eventId"] for e in data["audit"]}
    for row in data["month_runs"]:
        events = sorted((e for e in data["outbox"] if e["correlationId"] == row["runId"]),
                        key=lambda e: e["eventSequence"])
        assert [e["eventSequence"] for e in events] == [1, 2, 3]
        assert [json.loads(e["payload"])["type"] for e in events] == ["PLAYER_RESPONDED"] * 2 + ["MONTH_CLOSED"]
        entries = [r for r in data["decision_journal"] if r["runId"] == row["runId"]]
        assert sorted(r["revision"] for r in entries) == [3, 4] and sum(r["cost"] for r in entries) == 1
        assert {r["eventId"] for r in entries} == {e["eventId"] for e in events[:2]}


def boundaries():
    run_id = staged(interrupt("beforePause", 0, 1), 1, 0, None)
    visible = interrupt("present", 0, 2)
    assert staged(visible, 2, 0, FIRST) == run_id
    launch()
    labels = page(FIRST)
    assert VERIFY in labels and SECOND not in labels
    shot("decision.png")
    tap(VERIFY)
    tap("暂时关闭")
    hidden = page("查看待决")
    assert "放弃进度" in hidden and not {"继续推进", "知悉", "推进时间", SECOND} & set(hidden)
    shot("hidden.png")
    tap("查看待决")
    page(FIRST)
    tap("确认回应")  # closed without saving: no option is selected now
    page(FIRST)
    assert lab() == visible
    print("PASS hide, reopen, no stale selection, no ordinary write and no future task")
    assert interrupt("inTransaction", 0, 3) == visible
    saved = interrupt("receipt", 0, 3)
    assert staged(saved, 3, 1, SECOND) == run_id
    launch()
    labels = page(SECOND)
    assert VERIFY not in labels and "本次回应已保存" in labels
    shot("saved.png")
    tap("暂时关闭")
    assert "放弃进度" not in page("查看待决")
    assert lab() == saved
    assert staged(interrupt("answered", 0, 4), 4, 2, None) == run_id
    ready = interrupt("beforePublish", 0, 9)
    assert staged(ready, 9, 2, None) == run_id
    launch()
    assert "放弃进度" not in page("继续推进")
    assert lab() == ready
    after = interrupt("afterPublish", 1, "null")
    check_published(after, 1, 0)
    assert interrupt("projecting", 1, "null") == after
    launch()
    tap("档案")
    page(DETAIL)
    shot("published.png")
    projected = lab()
    check_published(projected, 1, 1)
    launch()
    page("推进时间")
    assert lab() == projected
    print("PASS atomic confirmation, receipt restart, no abandon, publication and projection recovery")


def player():
    launch()
    tap("推进时间")
    tap("到下一个关键事件")
    tap("开始推进")
    page(FIRST)
    tap(VERIFY)
    tap("确认回应", twice=True)
    labels = page(SECOND)
    assert "本次回应已保存" in labels and VERIFY not in labels
    first_save = lab()
    assert len(first_save["decision_journal"]) == 3 and len(first_save["month_reviews"]) == 1
    launch()
    page(SECOND)
    tap(RECORD)
    tap("确认回应", twice=True)
    page("本次回应已保存 · 已处理关键决定，完成本月结算。")
    page(DETAIL)
    shot("review.png")
    tap("收起")
    tap("返回普通局")
    page("进入决定验证局")
    result = lab()
    check_published(result, 2, 2)
    launch()
    assert "已知悉" in page("进入决定验证局")
    assert lab() == result
    print("PASS two real UI responses with repeated taps, restart, same task order and unchanged ordinary world")


if __name__ == "__main__":
    data = snapshot(TABLES, version=3)
    original = world(data, "m0-notice")
    assert data == original and len(original["worlds"]) == 1
    launch()
    tap("进入决定验证局")
    page("返回普通局")
    assert lab()["worlds"][0]["version"] == 0
    boundaries()
    player()
