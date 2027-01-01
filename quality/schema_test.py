"""Exercise the exported Room constraints against a disposable SQLite database."""
import json
from pathlib import Path
import sqlite3
import unittest


class SchemaTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        directory = Path(__file__).resolve().parents[1] / "core/persistence-room/schemas/cn.shitu.store.GameDatabase"

        def schema(version):
            tables = json.loads((directory / f"{version}.json").read_text(encoding="utf-8"))["database"]["entities"]
            return {t["tableName"]: t for t in tables}

        first, previous, current = schema(1), schema(2), schema(3)
        self.assertEqual(set(first), {"worlds", "notices", "receipts", "outbox", "audit"})
        self.assertEqual(set(previous), set(first) | {"month_runs", "month_reviews", "inbox"})
        self.assertEqual(set(current), set(previous) | {"pending_decisions", "decision_journal"})
        for name in set(previous) - {"month_runs"}:
            self.assertEqual(previous[name], current[name])
        self.assertEqual(previous["month_runs"]["fields"], current["month_runs"]["fields"][:-1])
        self.assertEqual(current["month_runs"]["fields"][-1]["defaultValue"], "0")
        for name, table in first.items():
            self.assertEqual(table, current[name])
        for table in current.values():
            self.assertIn("worldId", table["primaryKey"]["columnNames"])
            for item in [table] + table.get("indices", []):
                self.db.execute(item["createSql"].replace("${TABLE_NAME}", table["tableName"]))

    def test_decision_unique_by_command_pending_and_revision(self):
        sql = ("INSERT INTO decision_journal VALUES (?,?,'run',?,?,'nonce','reader','VERIFY',"
               "'task','event',1,0,2,1,0,'hash',1)")
        with self.db:
            for world in ("A", "B"):
                self.db.execute(sql, (world, "key", "pending", 3))
        for collision in [("key", "other", 4), ("new", "pending", 4), ("new", "other", 3)]:
            with self.assertRaises(sqlite3.IntegrityError), self.db:
                self.db.execute(sql, ("A", *collision))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM decision_journal").fetchone(), (2,))

    def test_inbox_partition_and_duplicate_delivery(self):
        sql = "INSERT INTO inbox VALUES (?, ?, 'event', 1)"
        with self.db:
            self.db.executemany(sql, [("A", "c"), ("B", "c"), ("A", "d")])
        with self.assertRaises(sqlite3.IntegrityError), self.db:
            self.db.execute(sql, ("A", "c"))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM inbox").fetchone(), (3,))

    def test_projection_failure_cannot_advance_inbox(self):
        sql = "INSERT INTO month_reviews VALUES (?, ?, 'viewer', 3, 2, 1, 'notice', 0, 1)"
        with self.db:
            self.db.executemany(sql, [("A", "event"), ("B", "event")])
        with self.assertRaises(sqlite3.IntegrityError), self.db:
            self.db.execute("INSERT INTO inbox VALUES ('A', 'c', 'other', 1)")
            self.db.execute(sql, ("A", "other"))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM inbox").fetchone(), (0,))

    def event(self, world, event_id):
        self.db.execute("INSERT INTO outbox VALUES (?,?,1,1,1,1,?,?,?,?,?,1)",
                        (world, event_id, "cmd", "cmd", "1:12:MONTH_CLOSE:1", "{}", "PUBLISHED"))

    def test_event_identity_and_order_are_world_scoped(self):
        with self.db:
            self.event("A", "first")
            self.event("B", "first")
        with self.assertRaises(sqlite3.IntegrityError), self.db:
            self.event("A", "second")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM outbox").fetchone(), (2,))

    def test_duplicate_receipt_rolls_back_whole_batch(self):
        receipt = "INSERT INTO receipts VALUES (?,?,?,?,1,?,?,1,?,1)"
        row = ("A", "cmd", "actor", "hash", "notice", "first", "ACTIVE")
        with self.db:
            self.db.execute(receipt, row)
        with self.assertRaises(sqlite3.IntegrityError), self.db:
            self.event("A", "first")
            self.db.execute(receipt, row)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM outbox").fetchone(), (0,))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM receipts").fetchone(), (1,))


if __name__ == "__main__":
    unittest.main()
