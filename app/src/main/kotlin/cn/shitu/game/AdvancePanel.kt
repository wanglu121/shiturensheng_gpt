package cn.shitu.game

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.shitu.domain.*
import cn.shitu.simulation.*
import cn.shitu.store.MonthReview
import cn.shitu.store.Progress

private fun GameDate.label() = "第 $year 年 $month 月"

@Composable
internal fun TimeControl(state: DeskState, model: DeskModel) {
    val desk = state.desk ?: return
    if (desk.terminal || desk.recoveryRequired || state.error != null) return
    val progress = desk.progress
    var choosing by remember(desk.active.version) { mutableStateOf(false) }
    Surface(shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (progress == null) {
                Button(onClick = { choosing = true }, enabled = state.writable,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
                    Text("推进时间", fontSize = 16.sp)
                }
            } else if (state.busy && progress.pending != null) {
                Text("正在保存回应…")
            } else if (state.busy) {
                OutlinedButton(onClick = model::stop, enabled = !state.stopping, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.stopping) "将在整月结束时停止" else "停止后续推进")
                }
            } else {
                var confirm by remember(progress.run) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (progress.canAbandon) OutlinedButton(onClick = { confirm = true }, modifier = Modifier.weight(1f)) { Text("放弃进度") }
                    val pending = progress.pending
                    if (pending == null) {
                        Button(onClick = model::resume, modifier = Modifier.weight(1f)) { Text("继续推进") }
                    } else {
                        DecisionPanel(pending, state.outcome, model, Modifier.weight(1f))
                    }
                }
                if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                    title = { Text("放弃未完成的推进？") },
                    text = { Text("未结算的进度将丢失。已完成的月份和通知记录不会改变。") },
                    confirmButton = { TextButton(onClick = { confirm = false; model.abandon() }) { Text("确认放弃") } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
            }
        }
    }
    if (choosing && state.writable) PlanDialog(desk.active, { choosing = false }) {
        choosing = false
        model.start(it)
    }
}

@Composable
private fun DecisionPanel(p: PendingPlayerDecision, outcome: String?, model: DeskModel, modifier: Modifier) {
    var open by remember(p.id) { mutableStateOf(true) }
    var choice by remember(p.id) { mutableStateOf<Reply?>(null) }
    fun hide() { choice = null; open = false }
    Button({ open = true }, modifier) { Text("查看待决") }
    if (!open) return
    AlertDialog(onDismissRequest = { hide() }, title = { Text("推进已暂停") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (outcome != null || p.issuedAt.sequence > 0) Text("本次回应已保存", color = MaterialTheme.colorScheme.primary)
            Text("决定验证局 · ${p.issuedAt.date.label()}")
            Text(p.visibleSubject)
            Text("由你办理 · 本月可用模拟额度 ${p.available} 份。选择只影响本次模拟记录和剩余额度，确认后不能撤回。")
            for (action in p.allowed) {
                val label = if (action == Reply.VERIFY) "核对并记录 · 用 1 份额度" else "直接记录 · 不消耗额度"
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(choice == action,
                    role = Role.RadioButton, onClick = { choice = action }), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(choice == action, onClick = null)
                    Text(label, Modifier.padding(start = 8.dp))
                }
            }
            Text("关闭只会收起面板，不会跳过本次决定。")
        }
    }, confirmButton = {
        Button(onClick = { choice?.let { model.respond(p.command(it)) } }, enabled = choice != null) { Text("确认回应") }
    }, dismissButton = { TextButton({ hide() }) { Text("暂时关闭") } })
}

@Composable
private fun PlanDialog(view: NoticeView, cancel: () -> Unit, start: (AdvancePlan) -> Unit) {
    var plan by rememberSaveable { mutableStateOf(AdvancePlan.ONE_MONTH) }
    val target = GameCalendar.addMonths(view.date, plan.months.toLong())
    AlertDialog(onDismissRequest = cancel, title = { Text("推进时间") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${view.date.label()}  →  ${target.label()}", color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Column(Modifier.selectableGroup()) {
                AdvancePlan.entries.forEach { option ->
                    val selected = option == plan
                    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { plan = option }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, onClick = null)
                        Text(if (option == AdvancePlan.UNTIL_NEXT_PLAYER_DECISION) "到下一个关键事件"
                            else "${option.months} 个月", Modifier.padding(start = 12.dp), fontSize = 16.sp)
                    }
                }
            }
            HorizontalDivider()
            if (plan == AdvancePlan.UNTIL_NEXT_PLAYER_DECISION) Text("若没有需要决定的事件，将停在下个月末。")
            Text(if (view.notice.acknowledged) "暂无临近期限的事项。" else "有 1 份通知待知悉，无办理期限，不影响推进。")
            Text("按月保存，停止后不会撤销已经完成的月份。")
        }
    }, confirmButton = { Button(onClick = { start(plan) }) { Text("开始推进") } },
        dismissButton = { TextButton(onClick = cancel) { Text("取消") } })
}

@Composable
internal fun RunStatus(progress: Progress, busy: Boolean) {
    val stage = when (progress.phase) {
        MonthPhase.MONTH_OPEN -> "准备月初安排"
        MonthPhase.ORG_AND_APPOINTMENT -> "核对任职情况"
        MonthPhase.MATTER_AND_PROJECT -> "检查事项与期限"
        MonthPhase.NPC_ACTION -> "处理人物安排"
        MonthPhase.INFORMATION_DELIVERY -> "整理消息"
        MonthPhase.ASSESSMENT_AND_HOUSEHOLD -> "核对考核与家庭记录"
        MonthPhase.MONTH_CLOSE -> "整理月度回顾"
        null -> "保存完整月份"
    }
    val from = GameCalendar.addMonths(progress.goal, 1L - progress.plan.months)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val title = when {
            busy -> "正在推进"
            progress.pending != null -> "推进已暂停"
            else -> "上次推进尚未完成"
        }
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text("${from.label()} 至 ${progress.goal.label()}")
        Text("已完成 ${progress.completed} 个月 · $stage", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (progress.pending != null) Text("请查看待决并回应，当前显示的是最近完整月份。")
        else Text("上方是最近完整月份。继续时将从保存的位置接着处理。")
        if (!busy && !progress.canAbandon) Text("已保存的回应不能撤回。")
        if (progress.stopping) Text("将在本月结束时停止后续推进。")
    }
}

@Composable
internal fun ReviewCard(review: MonthReview, title: String, summary: String? = null, close: (() -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(review.date.label() + " · 月度回顾", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (close != null) TextButton(onClick = close) { Text("收起") }
            }
            if (summary != null) Text(summary)
            val detail = if (review.responses == 0) "本月没有新增事项或长期变化。"
                else "已回应 ${review.responses} 项决定，使用 ${review.spent} 份模拟额度。"
            Text(detail, fontSize = 15.sp)
            val status = if (review.acknowledged) "已知悉" else "待知悉"
            Text("月末记录 · 《$title》$status", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}
