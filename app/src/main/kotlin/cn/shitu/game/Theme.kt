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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import cn.shitu.domain.GameDate

internal val day = lightColorScheme(
    background = Color(0xfff3f5f3), surface = Color.White, onSurface = Color(0xff182b25),
    onBackground = Color(0xff182b25), onSurfaceVariant = Color(0xff596860),
    primary = Color(0xff173f36), onPrimary = Color.White, outlineVariant = Color(0xffd8e0da),
    secondaryContainer = Color(0xffdeece4), tertiary = Color(0xff875220),
    tertiaryContainer = Color(0xfffbf1e1), error = Color(0xffa03634)
)
internal val night = darkColorScheme(
    background = Color(0xff14231d), surface = Color(0xff1b3027), onSurface = Color(0xffedf3ee),
    onBackground = Color(0xffedf3ee), onSurfaceVariant = Color(0xffb6c7ba),
    primary = Color(0xffc3dccb), onPrimary = Color(0xff173f36), outlineVariant = Color(0xff45624f),
    secondaryContainer = Color(0xff304d40), tertiary = Color(0xfff5c887),
    tertiaryContainer = Color(0xff403526), error = Color(0xffffb3a8)
)

@Composable
internal fun Brand() {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primary) {
        val ink = MaterialTheme.colorScheme.onPrimary
        Canvas(Modifier.size(30.dp)) {
            scale(size.width / 30, pivot = Offset.Zero) {
                for (i in 0..2) drawLine(ink, Offset(8f, 9f + i * 6), Offset(22f - i * 2, 9f + i * 6), 1.6f)
                drawLine(ink, Offset(11f, 7f), Offset(11f, 23f), 1.6f)
            }
        }
    }
}

@Composable
internal fun MonthBanner(date: GameDate) {
    Surface(shape = RoundedCornerShape(16.dp), color = Color(0xff173f36), contentColor = Color.White) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                drawCircle(Color(0xffe6c792), 12.dp.toPx(), Offset(w * .81f, h * .30f))
                fun ridge(x: Float, y: Float, end: Float, tint: Long) {
                    val path = Path().apply {
                        moveTo(x * w, h)
                        cubicTo((x+.11f)*w, .86f*h, .64f*w, y*h, .71f*w, (y+.14f)*h)
                        cubicTo(.76f*w, (y+.22f)*h, .83f*w, (end+.09f)*h, w, end*h)
                        lineTo(w, h); close()
                    }
                    drawPath(path, Color(tint))
                }
                ridge(.28f, .37f, .16f, 0xff45685b)
                ridge(.35f, .53f, .37f, 0xff325649)
                ridge(.50f, .73f, .53f, 0xff244b40)
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("第 ${date.year} 年", fontSize = 14.sp, color = Color(0xffd6e7df))
                Text("${date.month} 月", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun TabSymbol(index: Int) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.7f, cap = StrokeCap.Round)
            fun line(x: Int, y: Int, u: Int, v: Int) = drawLine(ink, Offset(x.toFloat(), y.toFloat()),
                Offset(u.toFloat(), v.toFloat()), 1.7f, StrokeCap.Round)
            when (index) {
                0 -> {
                    line(2, 10, 12, 3); line(12, 3, 22, 10); line(5, 9, 5, 20); line(19, 9, 19, 20)
                    line(5, 20, 19, 20); line(12, 15, 12, 20)
                }
                1 -> {
                    drawRect(ink, Offset(5f, 4f), Size(14f, 16f), style = stroke)
                    line(9, 9, 15, 9); line(9, 14, 13, 14)
                }
                2 -> {
                    drawCircle(ink, 4f, Offset(12f, 7f), style = stroke)
                    drawArc(ink, 180f, 180f, false, Offset(4f, 14f), Size(16f, 13f), style = stroke)
                }
                3 -> {
                    drawRect(ink, Offset(3f, 7f), Size(18f, 13f), style = stroke)
                    line(8, 7, 8, 4); line(8, 4, 16, 4); line(16, 4, 16, 7); line(3, 12, 21, 12); line(12, 12, 12, 14)
                }
                else -> {
                    drawPath(Path().apply {
                        moveTo(5f, 19f); cubicTo(2f, 8f, 10f, 6f, 20f, 4f)
                        cubicTo(21f, 17f, 14f, 21f, 5f, 19f); close()
                    }, ink, style = stroke)
                    line(4, 20, 14, 11)
                }
            }
        }
    }
}
