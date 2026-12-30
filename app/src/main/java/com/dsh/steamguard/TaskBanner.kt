package com.dsh.steamguard

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 市场任务进度条，只在所属 tab 内展示。 */
@Composable
fun MarketTaskBanner(
    store: GuardStore,
    kind: MarketTaskKind,
    modifier: Modifier = Modifier
) {
    val progress = when (kind) {
        MarketTaskKind.DELIST -> store.delistProgress
        MarketTaskKind.SELL -> store.sellProgress
    } ?: return
    val label = if (progress.kind == MarketTaskKind.DELIST) "正在下架" else "正在上架"
    val transition = rememberInfiniteTransition(label = "market_task")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "task_pulse"
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SgColors.SurfaceHigh.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, SgColors.Primary.copy(alpha = 0.35f)),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = SgColors.Primary,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "$label ${progress.current + 1}/${progress.total}",
                style = MaterialTheme.typography.labelMedium,
                color = SgColors.TextPrimary,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Text(
                progress.itemName,
                style = MaterialTheme.typography.labelSmall,
                color = SgColors.TextSecondary.copy(alpha = pulse),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
