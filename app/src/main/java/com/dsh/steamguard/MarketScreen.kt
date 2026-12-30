package com.dsh.steamguard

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class ListScrollPosition {
    var anchor: String? = null
    var index = 0
    var offset = 0
}

/** 两种视图共享真实在售 ID，但各自记住滚动锚点，不在账号状态中持有界面对象。 */
internal class MarketTabState {
    val selectedIds = mutableStateOf<Set<String>>(emptySet())
    val mergedPosition = ListScrollPosition()
    val singlePosition = ListScrollPosition()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketTab(
    store: GuardStore,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onOpenQuery: (MarketListing) -> Unit,
    merged: Boolean
) {
    val account = store.currentAccount
    val scope = rememberCoroutineScope()
    val haptic = rememberLightHaptic()
    val tabState = store.marketTabState
    var refreshing by remember(tabState) { mutableStateOf(false) }
    var selectedIds by tabState.selectedIds
    var showDelistDialog by remember(tabState) { mutableStateOf(false) }
    val busy = store.isMarketBusy

    LaunchedEffect(account?.key, store.dataVersion) {
        if (account != null && !store.isMarketRefreshCoolingDown()) {
            store.loadMarketListings(silent = true, notifyNewTop = true)
        }
    }
    LaunchedEffect(tabState, selectedIds.isEmpty()) {
        if (selectedIds.isEmpty()) showDelistDialog = false
    }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                if (!refreshing && !busy) {
                    haptic()
                    refreshing = true
                    scope.launch { store.syncTime(force = true) }
                    scope.launch {
                        try {
                            if (store.marketLoading) {
                                // 已有同账号请求时等它结束，避免重复拉取或提前收起进度圈。
                                snapshotFlow { store.marketLoading && store.marketTabState === tabState }
                                    .first { !it }
                            } else {
                                store.loadMarketListings(silent = true, notifyNewTop = true)
                            }
                            if (store.marketTabState === tabState) store.startInventoryLoad(silent = true)
                        } finally {
                            refreshing = false
                        }
                    }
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
            } else {
                MarketContent(
                    accountKey = account?.key,
                    listings = store.marketListings,
                    merged = merged,
                    error = store.marketError,
                    loading = store.marketLoading,
                    selectedIds = selectedIds,
                    batchBusy = busy,
                    onToggleSelect = { ids ->
                        haptic()
                        val allSelected = ids.isNotEmpty() && ids.all { it in selectedIds }
                        selectedIds = if (allSelected) selectedIds - ids else selectedIds + ids
                    },
                    onToggleAll = {
                        haptic()
                        val allSelected = store.marketListings.all { it.listingId in selectedIds }
                        selectedIds = if (allSelected) {
                            emptySet()
                        } else {
                            store.marketListings.map { it.listingId }.toSet()
                        }
                    },
                    onCancelSelection = {
                        selectedIds = emptySet()
                    },
                    onDelist = { haptic(); showDelistDialog = true },
                    onOpenQuery = { listing -> haptic(); onOpenQuery(listing) },
                    position = if (merged) tabState.mergedPosition else tabState.singlePosition,
                    topRequest = store.marketTopRequest?.takeIf { it.accountKey == account.key },
                    onTopConsumed = store::consumeMarketTopRequest,
                    onRetry = {
                        haptic()
                        scope.launch { store.loadMarketListings(silent = false, notifyNewTop = true) }
                    }
                )
            }
        }

        MarketTaskBanner(
            store = store,
            kind = MarketTaskKind.DELIST,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }

    if (showDelistDialog) {
        val count = selectedIds.size
        AlertDialog(
            onDismissRequest = { if (!busy) showDelistDialog = false },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("批量下架？", color = SgColors.TextPrimary) },
            text = {
                Text(
                    "将下架选中的 $count 件在售物品",
                    color = SgColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && count > 0,
                    onClick = {
                        val ids = selectedIds
                        haptic()
                        showDelistDialog = false
                        store.startCancelMarketListings(ids)
                    }
                ) {
                    Text("下架", color = SgColors.Danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showDelistDialog = false }) {
                    Text("返回", color = SgColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun MarketContent(
    accountKey: String?,
    listings: List<MarketListing>,
    merged: Boolean,
    error: String?,
    loading: Boolean,
    selectedIds: Set<String>,
    batchBusy: Boolean,
    onToggleSelect: (Set<String>) -> Unit,
    onToggleAll: () -> Unit,
    onCancelSelection: () -> Unit,
    onDelist: () -> Unit,
    onOpenQuery: (MarketListing) -> Unit,
    position: ListScrollPosition,
    topRequest: MarketTopRequest?,
    onTopConsumed: (Long) -> Unit,
    onRetry: () -> Unit
) {
    val rows = remember(listings, merged) {
        if (merged) {
            groupMarketListings(listings).map { group ->
                MarketListingRow(
                    key = group.key.stableKey(),
                    listing = group.representative,
                    listingIds = group.listingIds,
                    displayAmount = group.totalAmount
                )
            }
        } else {
            listings.map { listing ->
                MarketListingRow(
                    key = "l:${listing.listingId}",
                    listing = listing,
                    listingIds = setOf(listing.listingId),
                    displayAmount = listing.amount
                )
            }
        }
    }
    val liveKeys = remember(rows) { rows.mapTo(hashSetOf()) { it.key } }
    val displayRows = rememberRemovalRows(rows, accountKey to merged) { it.key }
    var lastMerged by remember(accountKey) { mutableStateOf(merged) }
    val modeChanged = lastMerged != merged
    val listState = remember(position) {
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
    LaunchedEffect(listState, topRequest?.id) {
        if (topRequest == null) return@LaunchedEffect
        if (listings.isNotEmpty()) {
            if (topRequest.animate) listState.animateScrollToItem(0) else listState.scrollToItem(0)
        }
        onTopConsumed(topRequest.id)
    }
    Box(Modifier.fillMaxSize()) {
        if (displayRows.items.isEmpty()) {
            EmptyMarket(error = error, loading = loading, onRetry = onRetry)
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "在售",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SgColors.TextPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            listings.size.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = SgColors.Primary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "件",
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
                        "已选 ${selectedIds.size} 项",
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 70.dp)
                ) {
                    if (error != null) {
                        item(key = "error") {
                            Column {
                                InlineError(message = error, onRetry = onRetry)
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }
                    items(displayRows.items, key = { it.key }) { row ->
                        val visible = row.key in liveKeys
                        val selectedCount = row.listingIds.count { it in selectedIds }
                        Box(
                            Modifier.animateItem(
                                fadeInSpec = tween(180), placementSpec = null, fadeOutSpec = null
                            )
                        ) {
                            RemovalRow(visible, displayRows) {
                                MarketListingCard(
                                    listing = row.listing,
                                    selected = selectedCount > 0 && selectedCount == row.listingIds.size,
                                    enabled = visible && !batchBusy,
                                    onToggleSelect = { onToggleSelect(row.listingIds) },
                                    onLongClick = { onOpenQuery(row.listing) },
                                    displayAmount = row.displayAmount,
                                    indeterminate = selectedCount in 1 until row.listingIds.size
                                )
                            }
                        }
                    }
                }
            }
        }
        if (listings.isNotEmpty() && selectedIds.isNotEmpty()) {
            val allSelected = listings.all { it.listingId in selectedIds }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                MarketActionBar(
                    allSelected = allSelected,
                    partiallySelected = !allSelected,
                    busy = batchBusy,
                    onToggleAll = onToggleAll,
                    onCancel = onCancelSelection,
                    onDelist = onDelist
                )
            }
        }
    }
}

private data class MarketListingRow(
    val key: String,
    val listing: MarketListing,
    val listingIds: Set<String>,
    val displayAmount: Int
)

@Composable
private fun EmptyMarket(error: String?, loading: Boolean, onRetry: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (loading) {
                    CircularProgressIndicator(
                        color = SgColors.Primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "正在加载在售物品",
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.TextSecondary
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.empty_market),
                        contentDescription = null,
                        modifier = Modifier.width(178.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "暂无在售物品",
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.TextSecondary
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = SgColors.Warning,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onRetry) {
                        Text("重试", color = SgColors.Primary)
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun MarketListingCard(
    listing: MarketListing,
    selected: Boolean,
    enabled: Boolean,
    onToggleSelect: () -> Unit,
    onLongClick: () -> Unit,
    displayAmount: Int = listing.amount,
    indeterminate: Boolean = false
) {
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    val selection = selectionProgress(selected)
    val pressScale = cardPressScale(interaction)
    Surface(
        shape = shape,
        color = lerp(SgColors.Surface, selectedSurface, selection),
        border = BorderStroke(1.dp, cardBorderBrush(selection, lowKey = true)),
        modifier = Modifier
            .fillMaxWidth()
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
                onLongClick = onLongClick,
                onClick = onToggleSelect
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(124.dp)
                .drawBehind { drawRect(cardSurfaceBrush(selection, lowKey = true)) }
                .padding(start = 12.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConfirmationIcon(
                url = listing.iconUrl,
                type = 3,
                size = 96.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                if (listing.type.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = SgColors.Primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            listing.type,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Spacer(Modifier.height(20.dp))
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        listing.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (displayAmount > 1) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "×$displayAmount",
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(Modifier.height(1.dp))
                Box(Modifier.height(16.dp)) {
                    if (listing.timeCreated > 0) {
                        Text(
                            formatTime(listing.timeCreated),
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(Modifier.height(1.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "售价",
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary
                        )
                        Text(
                            listing.buyerPrice,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SgColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "到手",
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary
                        )
                        Text(
                            listing.sellerPrice,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SgColors.Success,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center
            ) {
                SelectionMark(checked = selected, indeterminate = indeterminate, enabled = enabled)
            }
        }
    }
}

@Composable
private fun MarketActionBar(
    allSelected: Boolean,
    partiallySelected: Boolean,
    busy: Boolean,
    onToggleAll: () -> Unit,
    onCancel: () -> Unit,
    onDelist: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = shape,
        color = SgColors.SurfaceHigh,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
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
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = !busy,
                        role = Role.Checkbox,
                        onClick = onToggleAll
                    )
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
                    color = if (busy) SgColors.TextSecondary.copy(alpha = 0.5f) else SgColors.TextPrimary
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onCancel,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text(
                    "取消",
                    color = if (busy) SgColors.TextSecondary.copy(alpha = 0.5f) else SgColors.Primary,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(4.dp))
            Button(
                onClick = onDelist,
                enabled = !busy,
                modifier = Modifier.height(36.dp),
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SgColors.Danger,
                    contentColor = SgColors.Background,
                    disabledContainerColor = SgColors.Danger.copy(alpha = 0.3f),
                    disabledContentColor = SgColors.Background.copy(alpha = 0.6f)
                )
            ) {
                Text(
                    "下架",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
