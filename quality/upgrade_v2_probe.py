"""On a separate M0_Verify: interrupt the original 0.2 APK, then upgrade without clearing."""
import re
from month_probe import EXTRA, adb, clock, launch, package, page, shot, snapshot, tap


def interrupt_old_plan():
    original = snapshot(EXTRA, version=2)
    assert clock(original) == (1, 1, 12, "MONTH_CLOSE", 1) and not original["month_runs"]
    launch()
    tap("推进时间")
    tap("12 个月")
    x, y, end_x, end_y = map(int, re.findall("[0-9]+", page("开始推进")["开始推进"]))
    adb("shell", "input tap %d %d; sleep 0.9; am force-stop %s" % ((x+end_x)//2, (y+end_y)//2, package))
    before = snapshot(EXTRA, version=2)
    active, = [r for r in before["month_runs"] if r["status"] != "COMMITTED"]
    assert 0 < active["ordinal"] < 12 and before["worlds"][0]["running"] == 1
    print("PASS interrupted actual v2 plan:", active["ordinal"], "complete months, cursor", active["cursor"])
    return before, active


def upgrade(before, active):
    assert b"Success" in adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
    launch()
    page("继续推进")
    shot("upgrade-v2.png")
    after = snapshot(EXTRA + ("decision_journal", "pending_decisions"), version=3)
    assert not after.pop("decision_journal") and not after.pop("pending_decisions")
    for row in after["month_runs"]:
        assert row.pop("stopAfterMonth") == 0
    assert after == before
    names = adb("shell", "run-as", package, "ls", "no_backup").decode().split()
    backup, = [n for n in names if re.fullmatch(r"before-v3-[0-9]+.ready", n)]
    assert snapshot(EXTRA, "no_backup/" + backup, version=2) == before
    print("PASS 2 -> 3: all eight original tables and separate verified v2 backup")
    launch()
    tap("继续推进")
    page("已完成 12 个月的推进。")
    result = snapshot(EXTRA + ("decision_journal", "pending_decisions"), version=3)
    assert clock(result) == (13, 2, 12, "MONTH_CLOSE", 1)
    assert len(result["month_reviews"]) == len(result["month_runs"]) == 12
    assert all(r["status"] == "COMMITTED" for r in result["month_runs"])
    assert active["runId"] in {r["runId"] for r in result["month_runs"]}
    assert not result["decision_journal"] and not result["pending_decisions"]
    print("PASS recovered original run, exactly 12 published months, no injected decision")


if __name__ == "__main__":
    upgrade(*interrupt_old_plan())
