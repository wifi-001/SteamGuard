package com.dsh.steamguard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal class RemovalRows<T>(val items: List<T>) {
    val remaining = Animatable(1f)
}

/** 只在绘制列表中暂留已移除的行。数量、选中状态及操作目标仍由最新数据决定。 */
@Composable
internal fun <T> rememberRemovalRows(rows: List<T>, scopeKey: Any?, key: (T) -> String): RemovalRows<T> {
    var previous by remember(scopeKey) { mutableStateOf(rows) }
    val display = remember(scopeKey, previous, rows) {
        if (previous == rows) return@remember RemovalRows(rows)
        val liveKeys = rows.mapTo(hashSetOf(), key)
        val merged = buildList {
            val live = rows.iterator()
            previous.forEach { old ->
                if (key(old) !in liveKeys) add(old) else if (live.hasNext()) add(live.next())
            }
            while (live.hasNext()) add(live.next())
        }
        RemovalRows(merged)
    }
    LaunchedEffect(display) {
        if (display.items.size > rows.size) display.remaining.animateTo(0f, tween(220))
        previous = rows
    }
    return display
}

@Composable
internal fun RemovalRow(visible: Boolean, rows: RemovalRows<*>, content: @Composable () -> Unit) {
    // 整批共用同一时钟，连同行间距同步收拢，最后一项也能完整退场。
    val exit = if (visible) Modifier else Modifier.clipToBounds().layout { measurable, constraints ->
        val item = measurable.measure(constraints)
        val fraction = rows.remaining.value
        layout(item.width, (item.height * fraction).roundToInt()) {
            item.placeWithLayer((item.width * (fraction - 1f)).roundToInt(), 0) { alpha = fraction }
        }
    }
    Box(exit.padding(bottom = 10.dp)) { content() }
}

internal data class ConfirmationGroup(
    val key: String,
    val representative: Confirmation,
    val confirmationIds: Set<String>,
    val count: Int
)

internal class ConfirmationTabState {
    val mergedPosition = ListScrollPosition()
    val singlePosition = ListScrollPosition()
}

internal fun groupConfirmations(confirms: List<Confirmation>): List<ConfirmationGroup> {
    val groups = LinkedHashMap<String, MutableList<Confirmation>>()
    for (conf in confirms) {
        val summary = conf.summary.map { it.trim() }.filter { it.isNotEmpty() }
        val key = "g:${conf.type}:${conf.icon.length}:${conf.icon}:" +
            "${conf.headline.length}:${conf.headline}:${summary.joinToString("\u001f")}"
        groups.getOrPut(key) { mutableListOf() }.add(conf)
    }
    return groups.map { (key, items) ->
        ConfirmationGroup(
            key = key,
            representative = items.first(),
            confirmationIds = items.mapTo(linkedSetOf()) { it.id },
            count = items.size
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmationsTab(
    store: GuardStore,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onManualRefresh: () -> Unit = {},
    merged: Boolean = false
) {
    val account = store.currentAccount
    val haptic = rememberLightHaptic()
    val refreshing = store.confirmsLoading
    val batchBusy = store.actionIds.isNotEmpty() || refreshing
    val selectedIds = store.selectedConfirmationIds
    val confirms = store.confirms
    val error = store.confirmsError
    val tabState = store.confirmationTabState
    val rows = remember(confirms, merged) {
        if (merged) groupConfirmations(confirms)
        else confirms.map { ConfirmationGroup("c:${it.id}", it, setOf(it.id), 1) }
    }
    val displayRows = rememberRemovalRows(rows, account?.key to merged) { it.key }
    val liveKeys = remember(rows) { rows.mapTo(hashSetOf()) { it.key } }
    val position = if (merged) tabState.mergedPosition else tabState.singlePosition
    var lastMerged by remember(account?.key) { mutableStateOf(merged) }
    val modeChanged = lastMerged != merged
    val listState = remember(account?.key, merged) {
        if (modeChanged) {
            LazyListState(0, 0)
        } else {
            val anchor = position.anchor?.let { key -> rows.indexOfFirst { it.key == key } } ?: -1
            val index = if (anchor < 0) position.index else anchor + (if (error != null) 1 else 0)
            LazyListState(index, position.offset)
        }
    }
    LaunchedEffect(merged) {
        if (modeChanged) {
            position.anchor = null
            position.index = 0
            position.offset = 0
            lastMerged = merged
        }
    }
    DisposableEffect(listState) {
        onDispose {
            position.index = listState.firstVisibleItemIndex
            position.offset = listState.firstVisibleItemScrollOffset
            position.anchor = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == position.index }?.key as? String
        }
    }
    var seenConfirmationIds by remember(account?.key) { mutableStateOf<Set<String>?>(null) }
    var detailId by remember(account?.key, store.dataVersion, confirms) { mutableStateOf<String?>(null) }
    var batchTarget by remember(account?.key, store.dataVersion, confirms, selectedIds) {
        mutableStateOf<Boolean?>(null)
    }

    LaunchedEffect(account?.key, store.dataVersion) {
        if (account != null) store.startConfirmationsRefresh()
    }

    LaunchedEffect(confirms) {
        val ids = confirms.mapTo(hashSetOf()) { it.id }
        val previous = seenConfirmationIds
        seenConfirmationIds = ids
        if (previous != null && previous.isNotEmpty() && ids.any { it !in previous } &&
            displayRows.items.isNotEmpty() && account?.canConfirm == true
        ) {
            listState.animateScrollToItem(0)
        }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            if (!batchBusy && account?.canConfirm == true) {
                haptic()
                onManualRefresh()
                store.startConfirmationsRefresh(manual = true)
            }
        },
        modifier = Modifier.fillMaxSize()
    ) {
        if (account == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(6.dp))
                EmptyHome(onImportFile = onImportFile, onPaste = onPaste)
            }
        } else if (!account.canConfirm) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("需要手机令牌", style = MaterialTheme.typography.titleMedium, color = SgColors.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Text(
                    "登录后仍需导入该账号的完整手机令牌备份（maFile），才能查看和处理确认。",
                    color = SgColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                Button(onClick = onImportFile) { Text("导入令牌文件") }
                TextButton(onClick = onPaste) { Text("粘贴令牌内容") }
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                if (displayRows.items.isEmpty()) {
                    EmptyConfirmations(error = error, refreshing = refreshing, modifier = Modifier.fillMaxSize())
                } else {
                    Column(Modifier.fillMaxSize()) {
                        ConfirmationsHeader(
                            count = confirms.size,
                            selectedCount = selectedIds.size,
                            merged = merged
                        )
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = listState,
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 70.dp)
                        ) {
                            if (error != null) item {
                                InlineError(
                                    message = error,
                                    onRetry = {
                                        haptic()
                                        store.startConfirmationsRefresh(manual = true)
                                    }
                                )
                                Spacer(Modifier.height(10.dp))
                            }
                            items(displayRows.items, key = { it.key }) { row ->
                                val visible = row.key in liveKeys
                                val selectedCount = row.confirmationIds.count { it in selectedIds }
                                RemovalRow(visible, displayRows) {
                                    ConfirmationCard(
                                        confirmation = row.representative,
                                        selected = selectedCount > 0 && selectedCount == row.count,
                                        enabled = visible && !batchBusy,
                                        indeterminate = selectedCount in 1 until row.count,
                                        displayCount = row.count,
                                        onLongClick = { haptic(); detailId = row.representative.id },
                                        onToggleSelect = {
                                            haptic()
                                            val allSelected = row.confirmationIds.all { it in selectedIds }
                                            store.selectConfirmations(if (allSelected) {
                                                selectedIds - row.confirmationIds
                                            } else {
                                                selectedIds + row.confirmationIds
                                            })
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedIds.isNotEmpty() && confirms.isNotEmpty()) {
                    val allSelected = confirms.all { it.id in selectedIds }
                    val partial = !allSelected
                    SelectionActionBar(
                        allSelected = allSelected,
                        partiallySelected = partial,
                        busy = batchBusy,
                        needsRefresh = store.confirmationNeedsRefresh,
                        onRefresh = { haptic(); store.startConfirmationsRefresh(manual = true) },
                        onToggleAll = {
                            haptic()
                            store.selectConfirmations(if (allSelected) emptySet() else confirms.map { it.id }.toSet())
                        },
                        onReject = { haptic(); batchTarget = false },
                        onAccept = { haptic(); batchTarget = true },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .fillMaxWidth()
                    )
                }
            }
        }
    }

    if (account?.canConfirm == true && detailId != null) {
        confirms.firstOrNull { it.id == detailId }?.let { confirmation ->
            ConfirmationDetails(confirmation, onDismiss = { detailId = null })
        }
    }

    if (account?.canConfirm == true && selectedIds.isNotEmpty() && !store.confirmationNeedsRefresh) batchTarget?.let { accept ->
        val key = account.key
        val targets = confirms.filter { it.id in selectedIds }
        val summary = targets.groupingBy { confirmationTypeLabel(it.type) }.eachCount()
            .entries.joinToString("、") { "${it.key} ${it.value} 项" }
        AlertDialog(
            onDismissRequest = { if (!batchBusy) batchTarget = null },
            containerColor = SgColors.SurfaceHigh,
            title = {
                Text(
                    if (accept) "确认这 ${targets.size} 项？" else "拒绝这 ${targets.size} 项？",
                    color = SgColors.TextPrimary
                )
            },
            text = {
                Text(
                    "${account.accountName} · $summary\n请核对所选项目，操作后无法撤销。",
                    color = SgColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !batchBusy,
                    onClick = {
                        haptic()
                        batchTarget = null
                        store.startConfirmationAction(key, targets, accept)
                    }
                ) {
                    Text(
                        if (accept) "确认" else "拒绝",
                        color = if (accept) SgColors.Primary else SgColors.Danger
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { batchTarget = null },
                    enabled = !batchBusy
                ) {
                    Text("取消", color = SgColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ConfirmationsHeader(count: Int, selectedCount: Int, merged: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "待确认",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = SgColors.TextPrimary
            )
            Spacer(Modifier.width(6.dp))
            Text(
                count.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = SgColors.Primary
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "项",
                style = MaterialTheme.typography.labelMedium,
                color = SgColors.TextSecondary
            )
            if (merged) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "合并",
                    modifier = Modifier
                        .background(SgColors.Primary.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SgColors.Primary
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "已选 $selectedCount 项",
            style = MaterialTheme.typography.labelMedium,
            color = SgColors.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun EmptyConfirmations(error: String?, refreshing: Boolean, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 32.dp)
    ) {
        item {
            Box(
                modifier = Modifier.fillParentMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(R.drawable.empty_confirm),
                        contentDescription = null,
                        modifier = Modifier.width(190.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        when {
                            refreshing -> "正在读取确认…"
                            error != null -> "请下拉刷新核对"
                            else -> "暂无确认项目"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.TextSecondary
                    )
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = SgColors.Warning,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmationDetails(confirmation: Confirmation, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SgColors.SurfaceHigh
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypeBadge(confirmation.type)
                if (confirmation.creationTime > 0) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        formatTime(confirmation.creationTime),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                }
            }
            if (confirmation.icon.isNotBlank()) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ConfirmationIcon(confirmation.icon, confirmation.type, size = 148.dp)
                }
            }
            if (confirmation.headline.isNotBlank()) {
                Text(
                    text = remember(confirmation.headline) { highlightPrices(confirmation.headline) },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = SgColors.TextPrimary
                )
            }
            confirmation.summary.forEach { line ->
                if (line.isNotBlank()) {
                    Text(
                        text = remember(line) { highlightPrices(line) },
                        style = MaterialTheme.typography.bodyLarge,
                        color = SgColors.TextPrimary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConfirmationCard(
    confirmation: Confirmation,
    selected: Boolean,
    enabled: Boolean,
    indeterminate: Boolean = false,
    displayCount: Int = 1,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val cardHeight = 124.dp
    val interaction = remember { MutableInteractionSource() }
    val pressScale = cardPressScale(interaction)
    val summaryText = remember(confirmation.summary) {
        confirmation.summary
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
    }
    val headline = remember(confirmation.headline) {
        highlightPrices(confirmation.headline.ifBlank { "待确认操作" })
    }
    val selection = selectionProgress(selected)
    Surface(
        shape = shape,
        color = lerp(SgColors.Surface, selectedSurface, selection),
        border = BorderStroke(1.dp, cardBorderBrush(selection, lowKey = true)),
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .shadow(
                elevation = (1f + selection * 3f).dp,
                shape = shape,
                clip = false
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onLongClickLabel = "查看详情",
                onLongClick = onLongClick,
                onClick = onToggleSelect
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .drawBehind { drawRect(cardSurfaceBrush(selection, lowKey = true)) }
                .padding(start = 12.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConfirmationIcon(
                url = confirmation.icon,
                type = confirmation.type,
                size = 96.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                TypeBadge(confirmation.type)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (displayCount > 1) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "×$displayCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(Modifier.height(1.dp))
                Box(Modifier.height(16.dp)) {
                    if (confirmation.creationTime > 0) {
                        Text(
                            formatTime(confirmation.creationTime),
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(Modifier.height(1.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                ) {
                    if (summaryText.isNotEmpty()) {
                        AutoSizeTwoLineText(summaryText)
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            SelectionMark(checked = selected, indeterminate = indeterminate, enabled = enabled)
        }
    }
}

private val confirmationPricePattern = Regex(
    """(?:HK\$|US\$|NT\$|R\$|[¥￥$€£])\s?\d[\d,]*(?:\.\d+)?"""
)

private fun highlightPrices(raw: String) = buildAnnotatedString {
    append(raw)
    confirmationPricePattern.findAll(raw).forEach { match ->
        addStyle(
            SpanStyle(color = SgColors.Primary, fontWeight = FontWeight.Bold),
            match.range.first,
            match.range.last + 1
        )
    }
}

@Composable
private fun AutoSizeTwoLineText(text: String) {
    var fontSize by remember(text) { mutableStateOf(12.sp) }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = fontSize,
            lineHeight = fontSize * 1.35f
        ),
        color = SgColors.TextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result ->
            if (result.hasVisualOverflow && fontSize.value > 9f) {
                fontSize = (fontSize.value - 0.5f).coerceAtLeast(9f).sp
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SelectionActionBar(
    allSelected: Boolean,
    partiallySelected: Boolean,
    busy: Boolean,
    needsRefresh: Boolean,
    onRefresh: () -> Unit,
    onToggleAll: () -> Unit,
    onReject: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SgColors.SurfaceHigh,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        shadowElevation = 10.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                        enabled = !busy, role = Role.Checkbox, onClick = onToggleAll)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectionMark(
                    checked = allSelected,
                    indeterminate = partiallySelected && !allSelected,
                    enabled = !busy
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "全选",
                    style = MaterialTheme.typography.labelLarge,
                    color = SgColors.TextPrimary,
                    maxLines = 1
                )
            }
            Spacer(Modifier.weight(1f))
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = SgColors.Primary
                )
                Spacer(Modifier.width(8.dp))
            }
            if (needsRefresh) {
                TextButton(onClick = onRefresh, enabled = !busy) { Text("刷新核对") }
                return@Row
            }
            TextButton(
                onClick = onReject,
                enabled = !busy,
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Text(
                    "拒绝",
                    color = if (busy) SgColors.TextSecondary else SgColors.Danger,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.width(2.dp))
            Button(
                onClick = onAccept,
                enabled = !busy,
                modifier = Modifier.height(36.dp),
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SgColors.Primary,
                    contentColor = SgColors.Background,
                    disabledContainerColor = SgColors.Primary.copy(alpha = 0.3f)
                )
            ) {
                Text(
                    "确认",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun InlineError(message: String, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SgColors.Danger.copy(alpha = 0.10f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Warning,
                contentDescription = null,
                tint = SgColors.Danger,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = SgColors.TextSecondary
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    "重试",
                    color = SgColors.Primary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}
