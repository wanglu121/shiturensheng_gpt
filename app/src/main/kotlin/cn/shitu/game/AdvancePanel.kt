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
import cn.shitu.simulation.AdvancePlan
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
            } else if (state.busy) {
                OutlinedButton(onClick = model::stop, enabled = !state.stopping, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.stopping) "将在整月结束时停止" else "停止后续推进")
                }
            } else {
                var confirm by remember(progress.run) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { confirm = true }, modifier = Modifier.weight(1f)) { Text("放弃进度") }
                    Button(onClick = model::resume, modifier = Modifier.weight(1f)) { Text("继续推进") }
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
        Text(if (busy) "正在推进" else "上次推进尚未完成", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text("${from.label()} 至 ${progress.goal.label()}")
        Text("已完成 ${progress.completed} 个月 · $stage", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Text("上方是最近完整月份。继续时将从保存的位置接着处理。")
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
            Text("本月没有新增事项或长期变化。", fontSize = 15.sp)
            val status = if (review.acknowledged) "已知悉" else "待知悉"
            Text("月末记录 · 《$title》$status", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}
