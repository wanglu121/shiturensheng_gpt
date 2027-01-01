package cn.shitu.game

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.shitu.domain.*
import cn.shitu.simulation.*
import cn.shitu.store.*
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.*

private data class Session(val head: WorldHead, val notice: Notice)

private fun loadSession(application: Application): Session {
    check(BuildConfig.DEBUG)
    val data = application.assets.open("notice.json").bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
    fun field(key: String) = data.getValue(key).jsonPrimitive.content
    check(field("scope") == "DEVELOPMENT_ONLY" && field("schemaVersion") == "1")
    val moment = SimulationMoment(GameDate(field("year").toInt(), field("month").toInt()), MonthPhase.MONTH_CLOSE, 0)
    val head = WorldHead(WorldId(field("worldId")), WorldVersion(0), moment, field("seedHex").toULong(16), RuleVersion(1))
    val notice = Notice(NoticeId(field("noticeId")), PersonId(field("actorId")), field("title"), field("body"))
    return Session(head, notice)
}

data class DeskState(
    val desk: DeskSnapshot? = null, val busy: Boolean = false, val stopping: Boolean = false,
    val error: String? = null, val outcome: String? = null, val page: Int = 0, val received: GameDate? = null, val lab: Boolean = false
) {
    val writable get() = desk != null && !desk.terminal && !desk.recoveryRequired &&
        desk.progress == null && error == null && !busy
}

class GameApp : Application() {
    val store by lazy { RoomStore.open(this) }
}

class DeskModel(application: Application) : AndroidViewModel(application) {
    private val store get() = getApplication<GameApp>().store
    private val prefs = application.getSharedPreferences("development", 0)
    private var lab = BuildConfig.DEBUG && prefs.getBoolean("decisionLab", false)
    private val normal by lazy { loadSession(application) }
    private val session get() = if (!lab) normal else normal.copy(
        head = normal.head.copy(worldId = WorldId("m0-decision-lab")))
    private val months get() = store.months(session.head.worldId, session.notice.recipient, session.notice.id,
        if (lab) labRules(session.notice.recipient) else emptyList())
    private val mutable = MutableStateFlow(DeskState())
    val screen = mutable.asStateFlow()

    init { reload() }

    fun reload() = perform {
        store.initialize(session.head, session.notice)
        readDesk()
    }

    fun switchWorld() = perform { state ->
        check(BuildConfig.DEBUG && state.writable)
        check(prefs.edit().putBoolean("decisionLab", !lab).commit())
        lab = !lab
        store.initialize(session.head, session.notice)
        readDesk()
    }

    fun respond(command: PauseCommandEnvelope) = perform {
        val result = months.respond(command)
        val fresh = readDesk()
        if (result !is PauseResult.Saved) return@perform fresh.copy(error = "资料有更新，请重新读取后再次确认。")
        val message = "本次回应已保存"
        if (fresh.desk?.progress?.pending != null || fresh.desk?.progress == null)
            return@perform fresh.copy(outcome = message)
        mutable.update { it.copy(outcome = message, desk = fresh.desk) }
        val end = advance(fresh.desk)
        end.copy(outcome = "$message · ${end.outcome.orEmpty()}")
    }

    fun showPage(page: Int) = perform { readDesk(page) }

    fun acknowledge() = perform { state ->
        check(state.writable)
        val view = checkNotNull(state.desk).active
        val id = CommandId("ack:${view.notice.id.value}:${view.version.value}")
        val result = AcknowledgeNotice(store)(CommandEnvelope(id, session.head.worldId, view.notice.recipient,
            view.moment, view.version, Acknowledge(view.notice.id)))
        readDesk().copy(error = if (result is Rejected) "资料有更新，请重新确认。" else null)
    }

    fun start(plan: AdvancePlan) = perform { state ->
        check(state.writable)
        val desk = checkNotNull(state.desk)
        val view = desk.active
        val command = CommandEnvelope(desk.nextCommand, session.head.worldId, view.notice.recipient,
            view.moment, view.version, plan)
        val result = months.begin(command)
        val saved = months.snapshot()
        if (result.rejection != null || saved.progress?.command != command.commandId) {
            DeskState(saved, error = "资料有更新，请重新确认。")
        } else advance(saved)
    }

    fun resume() = perform { advance(checkNotNull(it.desk)) }

    fun abandon() = perform { state ->
        months.abandon(checkNotNull(state.desk?.progress))
        readDesk().copy(outcome = "已放弃未完成的推进，完整月份已保留。")
    }

    fun stop() {
        val current = mutable.value
        if (current.busy && current.desk?.progress != null) mutable.update { it.copy(stopping = true) }
    }

    fun dismiss() { mutable.update { it.copy(outcome = null) } }

    private suspend fun advance(start: DeskSnapshot): DeskState {
        var desk = start
        val first = checkNotNull(start.progress)
        while (true) {
            currentCoroutineContext().ensureActive()
            val progress = desk.progress ?: break
            if (progress.pending != null) return DeskState(desk)
            mutable.update { it.copy(desk = desk, page = 0) }
            // Empty months can finish before Compose even presents the stop control.
            // Give the player a chance to stop between months, outside any DB transaction.
            if (progress.completed > 0 && progress.revision == 0 && !mutable.value.stopping) {
                delay(250)
            }
            val next = months.step(progress, stopAfterMonth = mutable.value.stopping)
            desk = if (next == null || next.run != progress.run) checkNotNull(readDesk().desk)
                else desk.copy(progress = next)
            check(desk.progress == next && !desk.recoveryRequired)
        }
        val completed = first.completed + GameCalendar.monthsBetween(start.active.date, desk.active.date)
        val summary = when {
            lab && first.plan == AdvancePlan.UNTIL_NEXT_PLAYER_DECISION -> "已处理关键决定，完成本月结算。"
            first.plan == AdvancePlan.UNTIL_NEXT_PLAYER_DECISION -> "没有需要决定的事件，已推进至下个月末。"
            completed < first.plan.months -> "已停止后续推进，共完成 $completed 个月。"
            else -> "已完成 $completed 个月的推进。"
        }
        return DeskState(desk, outcome = summary)
    }

    private suspend fun readDesk(page: Int = 0): DeskState {
        while (months.deliverNext()) currentCoroutineContext().ensureActive()
        return DeskState(months.snapshot(page), page = page)
    }

    private fun perform(operation: suspend (DeskState) -> DeskState) {
        val previous = mutable.value
        if (previous.busy) return
        if (!BuildConfig.DEBUG) {
            mutable.value = DeskState(error = "正式配置尚未通过验证，暂不能创建新局。")
            return
        }
        mutable.value = previous.copy(busy = true, stopping = false, error = null, outcome = null)
        viewModelScope.launch {
            mutable.value = try {
                withContext(Dispatchers.IO) { operation(previous).copy(received = session.head.moment.date, lab = lab) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.e("Desk", "Local transaction or read failed", error)
                // A commit may have succeeded. Do not redisplay stale controls or resubmit a command.
                val current = withContext(Dispatchers.IO) {
                    try { months.snapshot() } catch (_: Exception) { null }
                }
                DeskState(current, error = "未能完成操作，请重新读取本地记录后再继续。",
                    lab = lab, received = current?.let { session.head.moment.date })
            }
        }
    }
}
