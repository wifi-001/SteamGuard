package com.dsh.steamguard

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp as pointAt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

// 先合成实际底色再过渡，避免从不透明卡片插值到半透明蓝色时中途闪亮。
internal val selectedSurface = SgColors.Primary.copy(alpha = 0.10f).compositeOver(SgColors.Background)

@Composable
internal fun selectionProgress(selected: Boolean): Float {
    val progress by animateFloatAsState(
        if (selected) 1f else 0f, tween(140, easing = FastOutSlowInEasing),
        label = "选中渐变"
    )
    return progress
}

@Composable
internal fun cardPressScale(interaction: MutableInteractionSource): Float {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.98f else 1f,
        tween(if (pressed) 90 else 140, easing = FastOutSlowInEasing),
        label = "卡片按压"
    )
    return scale
}

/** 卡片顶部略带高光、向下回归普通描边的 1dp 边框。 */
internal fun cardBorderBrush(selection: Float, lowKey: Boolean = false): Brush {
    val base = lerp(SgColors.OutlineSoft, SgColors.Primary.copy(alpha = 0.55f), selection)
    return Brush.verticalGradient(
        0f to lerp(base, Color.White, if (lowKey) 0.05f else 0.12f),
        0.20f to base,
        0.80f to base,
        1f to lerp(base, Color.Black, if (lowKey) 0.32f else 0.24f)
    )
}

/** 卡片表面自带的轻微纵向明暗，让平面的卡片看起来有一点厚度。 */
internal fun cardSurfaceBrush(selection: Float, lowKey: Boolean = false): Brush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = if (lowKey) 0.014f + 0.006f * selection else 0.032f + 0.012f * selection),
    0.35f to Color.Transparent,
    1f to Color.Black.copy(alpha = if (lowKey) 0.12f + 0.05f * selection else 0.08f + 0.03f * selection)
)

@Composable
internal fun SelectionMark(
    checked: Boolean,
    modifier: Modifier = Modifier,
    indeterminate: Boolean = false,
    enabled: Boolean = true
) {
    val active = checked || indeterminate
    val reveal by animateFloatAsState(if (active) 1f else 0f, tween(if (active) 210 else 150), label = "勾选笔画")
    // 取消时沿原笔画收回，只有在半选与全选互换时才变形。
    val lastCheck = remember { mutableStateOf(checked) }
    SideEffect { if (active) lastCheck.value = checked }
    val showCheck = if (active) checked else lastCheck.value
    val tick by animateFloatAsState(
        if (showCheck) 1f else 0f,
        tween(if (reveal == 0f) 0 else 155), label = "半选过渡"
    )
    val accent = if (enabled) SgColors.Primary else SgColors.Outline
    val idle = SgColors.TextSecondary.copy(alpha = if (enabled) 0.62f else 0.35f)
    Canvas(modifier.size(22.dp)) {
        val unit = size.minDimension / 22f
        val fill = (reveal / 0.65f).coerceIn(0f, 1f)
        val radius = CornerRadius(6f * unit)
        val origin = Offset(unit, unit)
        val box = Size(20f * unit, 20f * unit)
        drawRoundRect(accent.copy(alpha = accent.alpha * fill), origin, box, radius)
        drawRoundRect(lerp(idle, accent, fill), origin, box, radius, style = Stroke(2f * unit))
        val ink = ((reveal - 0.26f) / 0.74f).coerceIn(0f, 1f)
        if (ink <= 0f) return@Canvas
        val a = Offset(5.5f, 11f) * unit
        val b = Offset(9.5f, 11f + 4f * tick) * unit
        val c = Offset(16.5f, 11f - 4f * tick) * unit
        fun segment(from: Offset, to: Offset, fraction: Float) {
            if (fraction > 0f) drawLine(SgColors.Background, from, pointAt(from, to, fraction.coerceAtMost(1f)),
                strokeWidth = 2.3f * unit, cap = StrokeCap.Round)
        }
        segment(a, b, ink / 0.36f)
        segment(b, c, (ink - 0.36f) / 0.64f)
    }
}

@Composable
internal fun OptionCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(48.dp).toggleable(
            value = checked, enabled = enabled, role = Role.Checkbox,
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onValueChange = onCheckedChange
        ), contentAlignment = Alignment.Center
    ) { SelectionMark(checked = checked, enabled = enabled) }
}
