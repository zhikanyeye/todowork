package com.yangshizi.todo.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A landscape digital-clock presentation, fed by the same session state as portrait. */
@Composable
fun LandscapeFocusClock(
    formattedTime: String,
    isCountUp: Boolean,
    isBreak: Boolean,
    isLongBreak: Boolean,
    taskTitle: String,
    quote: String,
    progress: Float,
    modifier: Modifier = Modifier,
    onQuoteClick: () -> Unit = {}
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val clockColumnWidth = (maxWidth - 64.dp).coerceAtLeast(0.dp).value * (1.25f / 2.25f)
        val widthLimitedFontSize = clockColumnWidth / (formattedTime.length.coerceAtLeast(1) * 0.62f * fontScale)
        val heightLimitedFontSize = maxHeight.value * 0.34f / fontScale
        val clockFontSize = minOf(76f, widthLimitedFontSize, heightLimitedFontSize)
            .coerceAtLeast(24f).sp

        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1.25f)
            ) {
                Text(
                    text = formattedTime,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = clockFontSize,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip
                )
                Text(
                    text = when {
                        isLongBreak -> "长休息 · 深度恢复"
                        isBreak -> "短休息 · 调整呼吸"
                        isCountUp -> "正向计时 · 保持心流"
                        else -> "倒计时 · 专注进行中"
                    },
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                Text("当前状态", color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Text(
                    taskTitle,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!isCountUp) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "剩余 ${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    "“$quote”",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onQuoteClick)
                )
            }
        }
    }
}
