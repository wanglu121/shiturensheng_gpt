package cn.shitu.game

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.Process
import androidx.room.Room
import cn.shitu.domain.*
import cn.shitu.simulation.AdvancePlan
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
                "checks" -> verifyTransactions()
                "begin", "step", "stage", "publish" -> interrupt()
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

    // The host inspects DB + WAL after the abrupt death, then starts a new process per boundary.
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
