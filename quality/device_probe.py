"""Offline acceptance probe for a disposable M0_Verify emulator, never a user device."""
import argparse
import json
from pathlib import Path
import re
import sqlite3
import subprocess
import tempfile
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser()
parser.add_argument("--adb", default="adb")
parser.add_argument("--serial", default="emulator-5682")
parser.add_argument("--out", type=Path, default=Path(".local/probe"))
args = parser.parse_args()
package = "cn.shitu.game.dev"
if not __debug__:
    raise RuntimeError("Run with Python assertions enabled")


def adb(*parts):
    return subprocess.run([args.adb, "-s", args.serial, *parts], check=True,
                          timeout=35, stdout=subprocess.PIPE).stdout


def launch():
    text = adb("shell", "am", "start", "-W", "-n", package + "/cn.shitu.game.MainActivity")
    assert b"Status: ok" in text, text


def page(label):
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/m0-view.xml")
        raw = adb("exec-out", "cat", "/sdcard/m0-view.xml")
        nodes = [n.attrib for n in ET.fromstring(raw).iter("node") if n.get("package") == package]
        labels = {n["text"]: n["bounds"] for n in nodes if n.get("text")}
        if label in labels:
            return labels
    raise AssertionError((label, list(labels)))


def tap(label, twice=False):
    bounds = page(label)[label]
    x, y, x2, y2 = map(int, re.findall("[0-9]+", bounds))
    command = "input tap %d %d" % ((x+x2)//2, (y+y2)//2)
    adb("shell", command + ("; " + command if twice else ""))


def shot(name):
    png = adb("exec-out", "screencap", "-p")
    assert png[1:4] == b"PNG"
    (args.out / name).write_bytes(png)


def snapshot(extra=(), directory="databases", version=None):
    # Stop only this test package. Copy its database and WAL as a consistent pair.
    adb("shell", "am", "force-stop", package)
    files = adb("exec-out", "run-as", package, "ls", directory).decode().split()
    assert "shitu.db" in files, files
    with tempfile.TemporaryDirectory() as tmp:
        for name in ["shitu.db", "shitu.db-wal"]:
            if name in files:
                (Path(tmp) / name).write_bytes(adb("exec-out", "run-as", package, "cat", directory + "/" + name))
        db = sqlite3.connect(Path(tmp) / "shitu.db")
        try:
            assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
            if version is not None:
                assert db.execute("PRAGMA user_version").fetchone() == (version,)
            db.row_factory = sqlite3.Row
            return {t: [dict(row) for row in db.execute("SELECT * FROM " + t)]
                    for t in ["worlds", "notices", "receipts", "outbox", "audit", *extra]}
        finally:
            db.close()


def clock(snapshot):
    head = snapshot["worlds"][0]
    return tuple(head[key] for key in ["version", "year", "month", "phase", "sequence"])


assert re.fullmatch("emulator-[0-9]+", args.serial)
assert adb("emu", "avd", "name").decode().splitlines()[0].strip() == "M0_Verify"
args.out.mkdir(parents=True, exist_ok=True)


if __name__ == "__main__":
    launch()
    assert "待知悉" in page("知悉"), "Use an empty M0_Verify emulator"
    shot("desk.png")
    for label, expected in [("事项", "暂无需要办理的事项"), ("人物", "暂无可查人物"),
                            ("职业", "暂无任职记录"), ("生活", "暂无个人计划"),
                            ("案头", "本月通知"), ("档案", "通知档案")]:
        tap(label)
        page(expected)
    assert "知悉" not in page("通知档案")
    tap("返回")
    page("知悉")
    before = snapshot()
    assert len(before["worlds"]) == len(before["notices"]) == 1
    assert clock(before) == (0, 1, 12, "MONTH_CLOSE", 0)
    assert not any(before[t] for t in ["receipts", "outbox", "audit"])
    launch()
    tap("知悉", twice=True)
    page("知悉记录已存入本机")
    after = snapshot()
    assert all(len(rows) == 1 for rows in after.values())
    assert clock(after) == (1, 1, 12, "MONTH_CLOSE", 1)
    assert after["notices"][0]["acknowledged"] == 1
    event = json.loads(after["outbox"][0]["payload"])
    assert after["outbox"][0]["visibilityState"] == "PUBLISHED"
    assert event["eventId"] == after["receipts"][0]["eventId"] == after["audit"][0]["eventId"]
    assert event["causationId"] == after["receipts"][0]["commandId"] == after["audit"][0]["sourceCommandId"]
    launch()
    assert "知悉" not in page("已知悉")
    shot("restored.png")
    assert snapshot() == after
    print("PASS: read-only tabs/archive; double tap; version 0 -> 1; same month; one receipt, outbox and audit; restart stable")
    print("event:", event["eventId"])
