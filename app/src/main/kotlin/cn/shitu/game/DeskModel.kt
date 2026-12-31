package cn.shitu.game

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.shitu.domain.*
import cn.shitu.store.RoomStore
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

data class DeskState(val view: NoticeView? = null, val busy: Boolean = false, val error: String? = null)

class GameApp : Application() {
    val store by lazy { RoomStore.open(this) }
}

class DeskModel(application: Application) : AndroidViewModel(application) {
    private val store get() = getApplication<GameApp>().store
    private val session by lazy { loadSession(application) }
    private val mutable = MutableStateFlow(DeskState())
    val screen = mutable.asStateFlow()

    init { reload() }

    fun reload() = perform(false)
    fun acknowledge() = perform(true)

    private fun perform(submit: Boolean) {
        val previous = mutable.value
        if (previous.busy || (submit && previous.view == null)) return
        if (!BuildConfig.DEBUG) {
            mutable.value = DeskState(error = "正式配置尚未通过验证，暂不能创建新局。")
            return
        }
        mutable.value = previous.copy(busy = true, error = null)
        viewModelScope.launch {
            mutable.value = try {
                withContext(Dispatchers.IO) {
                    val (head, notice) = session
                    store.initialize(head, notice)
                    val result = if (submit) {
                        val displayed = checkNotNull(previous.view)
                        val id = CommandId("ack:${notice.id.value}:${displayed.version.value}")
                        AcknowledgeNotice(store)(CommandEnvelope(id, head.worldId, notice.recipient,
                            displayed.moment, displayed.version, Acknowledge(notice.id)))
                    } else null
                    val current = checkNotNull(store.read(head.worldId, notice.recipient, notice.id))
                    DeskState(current, error = when (result) {
                        is Rejected -> "状态已变化，请核对最新记录。"
                        else -> null
                    })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.e("Desk", "Local transaction or read failed", error)
                previous.copy(busy = false, error = "未能确认本地记录，请重新读取。")
            }
        }
    }
}
