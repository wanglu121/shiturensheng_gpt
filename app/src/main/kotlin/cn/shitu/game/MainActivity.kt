package cn.shitu.game

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.shitu.domain.NoticeView

class MainActivity : ComponentActivity() {
    private val model by viewModels<DeskModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) night else day) {
                val state by model.screen.collectAsStateWithLifecycle()
                Home(state, model::acknowledge, model::reload)
            }
        }
    }
}

private val tabs = listOf("案头", "事项", "人物", "职业", "生活")
private val emptyNotes = listOf("", "暂无需要办理的事项", "暂无可查人物", "暂无任职记录", "暂无个人计划")

@Composable
private fun Home(state: DeskState, submit: () -> Unit, retry: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var archive by rememberSaveable { mutableStateOf(false) }
    BackHandler(archive || tab != 0) { if (archive) archive = false else tab = 0 }
    val colors = MaterialTheme.colorScheme
    val margin = if (LocalConfiguration.current.screenWidthDp < 360) 16.dp else 20.dp
    Scaffold(bottomBar = {
        if (!archive) NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
            tabs.forEachIndexed { index, label ->
                NavigationBarItem(selected = tab == index, onClick = { tab = index },
                    icon = { TabSymbol(index) }, label = { Text(label, fontSize = 14.sp) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = colors.secondaryContainer,
                        selectedIconColor = colors.primary, selectedTextColor = colors.primary))
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = margin)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Brand()
                Text("仕途人生", modifier = Modifier.padding(start = 10.dp).weight(1f),
                    fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = 2.sp)
                TextButton(onClick = { archive = !archive }) {
                    Text(if (archive) "返回" else "档案", fontSize = 15.sp)
                }
            }
            key(tab, archive) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    val view = state.view
                    Text(if (archive) "通知档案" else tabs[tab], fontWeight = FontWeight.SemiBold,
                        fontSize = 28.sp, lineHeight = 36.sp)
                    if (state.error != null) {
                        Text(state.error, color = colors.error)
                        if (BuildConfig.DEBUG) OutlinedButton(onClick = retry, enabled = !state.busy) { Text("重新读取") }
                    }
                    if (view == null && state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (view != null) {
                        if (!archive && tab == 0) MonthBanner(view.date)
                        if (archive || tab == 0) {
                            if (!archive) Text("本月通知", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            NoticeCard(view, state.busy, if (archive || state.error != null) null else submit)
                        } else {
                            Text(emptyNotes[tab], color = colors.onSurfaceVariant)
                        }
                        Text("开发验证局 · 仅用于检验通知与本地存档", color = colors.onSurfaceVariant,
                            fontSize = 13.sp, lineHeight = 21.sp, modifier = Modifier.padding(bottom = 16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(view: NoticeView, busy: Boolean, submit: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val notice = view.notice
            Text(if (notice.acknowledged) "已知悉" else "待知悉",
                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                color = if (notice.acknowledged) colors.primary else colors.tertiary,
                modifier = Modifier.background(if (notice.acknowledged) colors.secondaryContainer else colors.tertiaryContainer,
                    RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 4.dp))
            Text(notice.title, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 26.sp)
            Text(notice.body, fontSize = 16.sp, lineHeight = 26.sp, color = colors.onSurfaceVariant)
            if (!notice.acknowledged && submit != null) {
                Button(onClick = submit, enabled = !busy, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (busy) "正在保存…" else "知悉", fontSize = 16.sp)
                }
            } else if (notice.acknowledged) {
                HorizontalDivider(color = colors.outlineVariant)
                Text("知悉记录已存入本机", fontSize = 14.sp, color = colors.primary)
            }
        }
    }
}
