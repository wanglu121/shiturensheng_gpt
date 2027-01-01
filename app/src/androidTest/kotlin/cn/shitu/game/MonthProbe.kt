package cn.shitu.game

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.Process
import androidx.room.Room
import cn.shitu.domain.*
import cn.shitu.simulation.*
import cn.shitu.store.*

// Installed only as the separate androidTest APK on the disposable M0_Verify device.
class MonthProbe : Instrumentation() {
    private lateinit var mode: String

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        mode = arguments.getString("mode") ?: "checks"
        start()
    }

    override fun onStart() {
        try {
            check(BuildConfig.DEBUG && targetContext.packageName == "cn.shitu.game.dev")
            when (mode) {
                "checks" -> { verifyTransactions(); verifyDecisions() }
                "begin", "step", "stage", "publish" -> interrupt()
                "beforePause", "present", "inTransaction", "receipt", "answered", "beforePublish",
                "afterPublish", "projecting" -> interruptDecision()
                else -> error("Unknown test mode")
            }
            finish(Activity.RESULT_OK, Bundle().apply { putString("result", "PASS:$mode") })
        } catch (e: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("error", e.stackTraceToString()) })
        }
    }

    private val world = WorldId("m0-notice")
    private val actor = PersonId("reader-1")
    private val notice = NoticeId("notice-1")

    // Use the actual file, not a mock. An outer transaction lets the test kill after the nested
    // production write but before SQLite commits, without introducing hooks into the player APK.
    private fun interruptDecision(): Nothing {
        check(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        check(targetContext.getSharedPreferences("development", 0).getBoolean("decisionLab", false))
        val db = Room.databaseBuilder(targetContext, GameDatabase::class.java, "shitu.db").build()
        val lab = WorldId("m0-decision-lab")
        val m = RoomStore(db).months(lab, actor, notice, labRules(actor))
        fun current() = checkNotNull(m.snapshot().progress)
        fun kill(): Nothing {
            val state = m.snapshot()
            check(!state.recoveryRequired)
            sendStatus(1, Bundle().apply {
                putString("boundary", "$mode:${state.active.version.value}:${state.progress?.revision}")
            })
            Process.killProcess(Process.myPid())
            error("Process did not terminate")
        }
        fun answer(reply: Reply) {
            val cmd = checkNotNull(current().pending).command(reply)
            val saved = m.respond(cmd) as PauseResult.Saved
            check(m.respond(cmd) == saved && !m.deliverNext())
        }
        when (mode) {
            "beforePause" -> {
                val state = m.snapshot()
                val view = state.active
                val cmd = CommandEnvelope(state.nextCommand, lab, actor, view.moment, view.version, AdvancePlan.ONE_MONTH)
                check(m.begin(cmd).receipt != null)
                m.step(current())
            }
            "present" -> check(m.step(current())?.pending != null)
            "inTransaction" -> db.runInTransaction(Runnable { answer(Reply.VERIFY); kill() })
            "receipt" -> answer(Reply.VERIFY)
            "answered" -> answer(Reply.RECORD)
            "beforePublish" -> while (current().phase != null) m.step(current())
            "afterPublish" -> check(m.step(current()) == null)
            "projecting" -> db.runInTransaction(Runnable { check(m.deliverNext()); kill() })
        }
        kill()
    }

    private fun verifyDecisions() {
        val db = Room.inMemoryDatabaseBuilder(targetContext, GameDatabase::class.java).build()
        RoomStore(db).use { store ->
            val head = WorldHead(world, WorldVersion(0),
                SimulationMoment(GameDate(1, 12), MonthPhase.MONTH_CLOSE, 0), 0uL, RuleVersion(1))
            store.initialize(head, Notice(notice, actor, "Test", "Body"))
            val m = store.months(world, actor, notice, labRules(actor))
            fun current() = checkNotNull(m.snapshot().progress)
            val start = CommandEnvelope(CommandId("start"), world, actor, head.moment, head.version, AdvancePlan.THREE_MONTHS)
            check(m.begin(start).receipt != null)
            repeat(2) { m.step(current()) }
            val before = current()
            check(runCatching { m.step(before) }.isFailure)
            val cmd = before.pending!!.command(Reply.VERIFY)
            val sql = db.openHelper.writableDatabase
            for (op in listOf("INSERT ON outbox", "DELETE ON pending_decisions", "UPDATE ON month_runs")) {
                sql.execSQL("CREATE TRIGGER fault BEFORE $op BEGIN SELECT RAISE(ABORT, 'test'); END")
                check(runCatching { m.respond(cmd) }.isFailure)
                sql.execSQL("DROP TRIGGER fault")
                check(current() == before && db.decisions().entries(world.value, before.run.value).isEmpty())
            }
            check(m.respond(cmd.copy(decisionNonce = "old")) == PauseResult.Denied(PauseError.STALE_DECISION))
            val ack = CommandEnvelope(CommandId("ordinary"), world, actor, head.moment, head.version, Acknowledge(notice))
            check(AcknowledgeNotice(store)(ack) == Rejected(Rejection.WORLD_BUSY))
            check(m.begin(start.copy(commandId = CommandId("skip"))).rejection == Rejection.WORLD_BUSY)
            val result = m.respond(cmd) as PauseResult.Saved
            check(m.respond(cmd) == result && !m.deliverNext())
            check(m.respond(cmd.copy(payload = Reply.RECORD)) == PauseResult.Denied(PauseError.COMMAND_ID_REUSED))
            check(m.begin(start.copy(commandId = cmd.commandId)).rejection == Rejection.COMMAND_ID_REUSED)
            check(runCatching { m.abandon(current()) }.isFailure)
            check(current().pending!!.available == 0 && m.snapshot().active.version == head.version)
            check(m.respond(current().pending!!.command(Reply.RECORD)) is PauseResult.Saved)
            while (current().phase != null) m.step(current())
            val ready = current()
            sql.execSQL("CREATE TRIGGER fault BEFORE INSERT ON audit WHEN NEW.action='ADVANCE_TIME' BEGIN SELECT RAISE(ABORT, 'test'); END")
            check(runCatching { m.step(ready, true) }.isFailure)
            sql.execSQL("DROP TRIGGER fault")
            check(current() == ready && m.snapshot().active.version == head.version && !m.deliverNext())
            check(m.step(ready, true) == null && m.respond(cmd) == result)
            check(m.deliverNext() && !m.deliverNext())
            val review = m.snapshot().reviews.single()
            check(review.responses == 2 && review.spent == 1)
            check(AcknowledgeNotice(store)(ack.copy(commandId = cmd.commandId)) == Rejected(Rejection.COMMAND_ID_REUSED))
            val state = m.snapshot()
            val next = CommandEnvelope(state.nextCommand, world, actor, state.active.moment, state.active.version, start.payload)
            check(m.begin(next).receipt != null)
            repeat(2) { m.step(current(), stopAfterMonth = true) }
            val pending = checkNotNull(current().pending)
            m.abandon(current())
            check(m.respond(pending.command(Reply.RECORD)) == PauseResult.Denied(PauseError.STALE_DECISION))
            check(m.begin(next.copy(commandId = m.snapshot().nextCommand)).receipt != null)
            repeat(2) { m.step(current(), stopAfterMonth = true) }
            repeat(2) { check(m.respond(current().pending!!.command(Reply.RECORD)) is PauseResult.Saved) }
            while (current().phase != null) m.step(current())
            check(current().stopping && m.step(current()) == null)
            check(m.snapshot().active.version.value == 2L)
            check(m.begin(next.copy(commandId = m.snapshot().nextCommand, issuedAt = m.snapshot().active.moment,
                expectedWorldVersion = m.snapshot().active.version)).receipt != null)
            repeat(2) { m.step(current()) }
            check(m.respond(current().pending!!.command(Reply.RECORD)) is PauseResult.Saved)
            sql.execSQL("UPDATE decision_journal SET cost=99 WHERE runId=?", arrayOf(current().run.value))
            check(m.snapshot().recoveryRequired && m.snapshot().progress == null)
            check(m.snapshot().active.version.value == 2L && db.decisions().pending(world.value) != null)
        }
    }

    private fun interrupt(): Nothing {
        check(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val store = (targetContext.applicationContext as GameApp).store
        val months = store.months(world, actor, notice)
        val saved = months.snapshot()
        val view = saved.active
        if (mode == "step" || mode == "publish") {
            val progress = checkNotNull(saved.progress)
            check((mode == "publish") == (progress.phase == null))
            months.step(progress)
        } else {
            check(saved.progress == null && !saved.recoveryRequired)
            val cmd = CommandEnvelope(saved.nextCommand, world, actor, view.moment, view.version, AdvancePlan.ONE_MONTH)
            check(months.begin(cmd).receipt != null)
            if (mode == "stage") repeat(7) { months.step(checkNotNull(months.snapshot().progress)) }
        }
        val after = months.snapshot()
        check(mode == "publish" || !months.deliverNext())
        sendStatus(1, Bundle().apply {
            putString("boundary", "$mode:${after.active.version.value}:${after.progress?.revision}")
        })
        Process.killProcess(Process.myPid())
        error("Process did not terminate")
    }

    private fun verifyTransactions() {
        verifyWorld(damage = true)
        verifyWorld(damage = false)
    }

    private fun verifyWorld(damage: Boolean) {
        val database = Room.inMemoryDatabaseBuilder(targetContext, GameDatabase::class.java).build()
        RoomStore(database).use { store ->
            val head = WorldHead(world, WorldVersion(0),
                SimulationMoment(GameDate(1, 12), MonthPhase.MONTH_CLOSE, 0), 0uL, RuleVersion(1))
            store.initialize(head, Notice(notice, actor, "Test", "Body"))
            val months = store.months(world, actor, notice)
            val sql = database.openHelper.writableDatabase
            fun count(table: String) = sql.query("SELECT COUNT(*) FROM $table").use {
                check(it.moveToFirst()); it.getInt(0)
            }
            fun progress() = checkNotNull(months.snapshot().progress)
            fun command(plan: AdvancePlan): CommandEnvelope<AdvancePlan> {
                val saved = months.snapshot()
                return CommandEnvelope(saved.nextCommand, world, actor, saved.active.moment, saved.active.version, plan)
            }
            fun fault(table: String, operation: () -> Unit) {
                sql.execSQL("CREATE TRIGGER fail BEFORE INSERT ON $table BEGIN SELECT RAISE(ABORT, 'probe'); END")
                val failure = runCatching(operation).exceptionOrNull()
                sql.execSQL("DROP TRIGGER fail")
                check(failure != null && failure.message.orEmpty().contains("probe")) { "Unexpected failure: $failure" }
            }
            if (damage) {
                val one = command(AdvancePlan.ONE_MONTH)
                val ack = CommandEnvelope(CommandId("ack"), world, actor, head.moment, head.version, Acknowledge(notice))
                val acknowledge = AcknowledgeNotice(store)
                check(months.begin(one.copy(actor = PersonId("other"))).rejection == Rejection.NOT_AVAILABLE)
                val original = checkNotNull(months.begin(one).receipt)
                check(months.begin(one).receipt == original)
                check(months.begin(one.copy(payload = AdvancePlan.THREE_MONTHS)).rejection == Rejection.COMMAND_ID_REUSED)
                check(months.begin(one.copy(commandId = CommandId("parallel"))).rejection == Rejection.WORLD_BUSY)
                check(acknowledge(ack) == Rejected(Rejection.WORLD_BUSY))
                check(acknowledge(ack.copy(commandId = one.commandId)) == Rejected(Rejection.COMMAND_ID_REUSED))
                val first = progress()
                months.step(first)
                check(runCatching { months.step(first) }.isFailure)
                repeat(6) { months.step(progress()) }
                val prepared = months.snapshot()
                check(prepared.active.version.value == 0L && !months.deliverNext())
                check(count("outbox") == 1 && count("month_reviews") == 0)
                sql.execSQL("UPDATE month_runs SET cursor=4")
                check(months.snapshot().recoveryRequired && months.snapshot().progress == null)
                check(runCatching { months.step(prepared.progress!!) }.isFailure)
                sql.execSQL("UPDATE month_runs SET cursor=7")
                sql.execSQL("UPDATE outbox SET payload='damaged'")
                check(months.snapshot().recoveryRequired && !months.deliverNext())
                check(runCatching { months.abandon(prepared.progress!!) }.isFailure)
                check(count("outbox") == 1 && count("audit") == 0)
                return
            }
            val batch = command(AdvancePlan.THREE_MONTHS)
            val receipt = checkNotNull(months.begin(batch).receipt)
            repeat(7) { months.step(progress()) }
            val prepared = months.snapshot()
            for (table in listOf("audit", "receipts", "month_runs")) {
                fault(table) { months.step(progress()) }
                check(prepared == months.snapshot() && !months.deliverNext())
                check(count("receipts") == 0 && count("audit") == 0 && count("month_runs") == 1)
            }
            val boundary = checkNotNull(months.step(progress()))
            check(boundary.completed == 1 && boundary.revision == 0)
            check(months.step(boundary, stopAfterMonth = true) == null)
            check(months.begin(batch).receipt == receipt && months.snapshot().progress == null)
            check(months.snapshot().active.date == GameDate(2, 1))
            check(count("receipts") == 1 && count("audit") == 1)
            fault("month_reviews") { months.deliverNext() }
            check(count("inbox") == 0 && count("month_reviews") == 0)
            check(months.deliverNext() && !months.deliverNext())
            check(months.snapshot().reviews.single().date == GameDate(2, 1))
            check(months.begin(batch.copy(commandId = CommandId("stale"))).rejection == Rejection.WORLD_VERSION_CONFLICT)
            val abandoned = command(AdvancePlan.ONE_MONTH)
            checkNotNull(months.begin(abandoned).receipt)
            repeat(7) { months.step(progress()) }
            months.abandon(progress())
            check(count("outbox") == 1 && months.snapshot().active.version.value == 1L)
            check(command(AdvancePlan.ONE_MONTH).commandId != abandoned.commandId)
            checkNotNull(months.begin(command(AdvancePlan.TWELVE_MONTHS)).receipt)
            repeat(8) { months.step(progress(), stopAfterMonth = true) }
            check(months.snapshot().progress == null && months.snapshot().active.version.value == 2L)
            check(months.deliverNext() && !months.deliverNext())
            check(count("inbox") == 2 && count("month_reviews") == 2)
            // A late acknowledgement changes the current notice but not a historical review.
            val state = months.snapshot()
            val write = AcknowledgeNotice(store)
            val ack = CommandEnvelope(CommandId("late"), world, actor, state.active.moment,
                state.active.version, Acknowledge(notice))
            check(write(ack.copy(commandId = batch.commandId)) == Rejected(Rejection.COMMAND_ID_REUSED))
            check(write(ack) is CommandReceipt && months.snapshot().active.notice.acknowledged)
            check(months.snapshot().reviews.none { it.acknowledged })
            check(!months.deliverNext())
        }
    }
}
