package com.dsh.steamguard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class InventoryStack(
    val items: List<InventoryItem>,
    pendingKeys: Set<String>
) {
    val groupKey = items.first().groupKey
    val key = items.first().selectionKey
    val available = if (pendingKeys.isEmpty()) items else items.filterNot { it.selectionKey in pendingKeys }
    val pendingCount get() = items.size - available.size
}

private class SplitEntrance(val key: String) {
    val progress = Animatable(0f)
}

// 按资产标识而不是数量记住拆分，避免刷新排序或待确认状态变化把另一件物品移入已选卡片。
internal typealias InventoryChunks = List<List<String>>

private fun inventoryStacks(
    filteredItems: List<InventoryItem>,
    splitChunks: Map<String, InventoryChunks>,
    pendingKeys: Set<String>
): List<InventoryStack> = filteredItems.groupBy { it.groupKey }.flatMap { (groupKey, group) ->
    val chunks = splitChunks[groupKey]
    if (chunks == null || chunks.sumOf { it.size } != group.size) {
        listOf(InventoryStack(group, pendingKeys))
    } else {
        val byKey = group.associateBy { it.selectionKey }
        if (chunks.any { chunk -> chunk.any { it !in byKey } }) {
            listOf(InventoryStack(group, pendingKeys))
        } else {
            chunks.map { chunk -> InventoryStack(chunk.map { byKey.getValue(it) }, pendingKeys) }
        }
    }
}

/** 切换底部标签时组合会销毁，只为当前账号保留浏览状态，不持有界面对象。 */
internal class InventoryTabState {
    val selectedIds = mutableStateOf<Set<String>>(emptySet())
    val searchQuery = mutableStateOf("")
    val marketMode = mutableStateOf(false)
    val marketQuery = mutableStateOf("")
    val marketResults = mutableStateOf<List<MarketSearchResult>>(emptyList())
    val marketLoading = mutableStateOf(false)
    val marketError = mutableStateOf<String?>(null)
    val marketSearchNonce = mutableStateOf(0)
    var marketCompletedQuery: String? = null
    var marketCompletedNonce: Int = -1
    var marketFavoriteQuoteAccountKey: String? = null
    val lastMarketSearchRefreshAt = mutableStateOf(0L)
    var marketSearchFirstOpenHandled = false
    val splitChunks = mutableStateOf<Map<String, InventoryChunks>>(emptyMap())
    val mergeAllRequests = mutableStateOf(0L)
    var mergeAllHandledVersion = 0L

    fun requestMergeAllSplits() {
        mergeAllRequests.value += 1
    }
    var selectionResetVersion = 0L
    var gridIndex = 0
    var gridOffset = 0
    var gridAnchor: String? = null

    fun reconcile(items: List<InventoryItem>) {
        if (selectedIds.value.isNotEmpty()) {
            val available = items.mapTo(hashSetOf()) { it.selectionKey }
            selectedIds.value = selectedIds.value.intersect(available)
        }
        if (splitChunks.value.isNotEmpty()) {
            val groups = items.groupBy { it.groupKey }
            splitChunks.value = splitChunks.value.filter { (key, chunks) ->
                val keys = groups[key]?.mapTo(hashSetOf()) { it.selectionKey }
                keys != null && chunks.sumOf { it.size } == keys.size && chunks.all { keys.containsAll(it) }
            }
        }
    }
}

private suspend fun refreshFavoriteQuotes(
    store: GuardStore,
    accountKey: String,
    favorites: List<MarketFavorite>,
    force: Boolean
): Boolean {
    if (favorites.isEmpty()) return true
    var failed = false
    for (favorite in favorites) {
        if (store.currentAccount?.key != accountKey) return false
        if (!force && store.marketFavoriteQuotes.containsKey(favorite.key)) continue
        try {
            val book = store.fetchOrderBook(favorite.appId, favorite.marketHashName)
            if (store.currentAccount?.key != accountKey) return false
            val lowest = book.sellOrders
                .filter { it.priceCents > 0 && it.quantity > 0 }
                .minOfOrNull { it.priceCents }
            val quote = MarketFavoriteQuote(
                priceText = lowest?.let { MarketParser.formatMoney(it, book.currencyId) },
                sellListings = book.sellOrderCount,
                priceCents = lowest,
                currencyId = book.currencyId
            )
            store.updateMarketFavoriteQuote(favorite.key, quote)
            delay(250)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    return !failed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryTab(
    store: GuardStore,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onSellItems: (List<InventoryItem>) -> Unit,
    onOpenQuery: (InventoryItem) -> Unit
) {
    val account = store.currentAccount
    val haptic = rememberLightHaptic()
    val scope = rememberCoroutineScope()
    val category = store.inventoryCategory
    val tabState = store.inventoryTabState
    var selectedIds by tabState.selectedIds
    var searchQuery by tabState.searchQuery
    var marketMode by tabState.marketMode
    var marketQuery by tabState.marketQuery
    var marketResults by tabState.marketResults
    var marketLoading by tabState.marketLoading
    var marketError by tabState.marketError
    var marketSearchNonce by tabState.marketSearchNonce
    val favorites = store.marketFavorites
    val mergeAllRequest by tabState.mergeAllRequests
    var showCategorySheet by remember(tabState) { mutableStateOf(false) }
    var refreshing by remember(tabState) { mutableStateOf(false) }
    var splitChunks by tabState.splitChunks
    var splitTarget by remember(tabState) { mutableStateOf<InventoryStack?>(null) }
    var entrance by remember(tabState) { mutableStateOf<SplitEntrance?>(null) }
    val pendingKeys = store.pendingInventoryKeys
    val keyboardController = LocalSoftwareKeyboardController.current
    BackHandler(enabled = showCategorySheet) { showCategorySheet = false }
    BackHandler(enabled = splitTarget != null && !showCategorySheet) { splitTarget = null }
    BackHandler(
        enabled = marketMode && marketQuery.isNotEmpty() &&
            !showCategorySheet && splitTarget == null
    ) {
        marketQuery = ""
    }
    BackHandler(
        enabled = !marketMode && searchQuery.isNotEmpty() &&
            !showCategorySheet && splitTarget == null
    ) {
        searchQuery = ""
        selectedIds = emptySet()
        splitChunks = emptyMap()
    }

    LaunchedEffect(account?.key, store.dataVersion, category) {
        if (account != null && store.needsInventoryAutoLoad() &&
            !store.isInventoryRefreshCoolingDown()
        ) {
            store.startInventoryLoad(silent = true)
        }
    }
    LaunchedEffect(tabState, marketQuery, marketSearchNonce, account?.key) {
        val keyword = marketQuery.trim()
        if (keyword.isEmpty()) {
            tabState.marketCompletedQuery = null
            tabState.marketCompletedNonce = -1
            marketResults = emptyList()
            marketError = null
            marketLoading = false
            return@LaunchedEffect
        }
        if (tabState.marketCompletedQuery == keyword &&
            tabState.marketCompletedNonce == marketSearchNonce
        ) {
            marketLoading = false
            return@LaunchedEffect
        }
        marketLoading = true
        marketError = null
        delay(350)
        try {
            marketResults = store.searchMarket(keyword)
            tabState.marketCompletedQuery = keyword
            tabState.marketCompletedNonce = marketSearchNonce
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            marketResults = emptyList()
            marketError = e.message ?: "搜索市场失败"
            tabState.marketCompletedQuery = keyword
            tabState.marketCompletedNonce = marketSearchNonce
        } finally {
            if (marketQuery.trim() == keyword) marketLoading = false
        }
    }
    LaunchedEffect(
        tabState,
        account?.key,
        marketMode,
        marketQuery.isBlank(),
        favorites.map { it.key }
    ) {
        if (!marketMode || marketQuery.isNotBlank() || account == null) return@LaunchedEffect
        val accountKey = account.key
        val accountChanged = tabState.marketFavoriteQuoteAccountKey != accountKey
        if (accountChanged) {
            tabState.marketFavoriteQuoteAccountKey = accountKey
        }
        val firstOpen = !tabState.marketSearchFirstOpenHandled
        if (firstOpen) {
            tabState.marketSearchFirstOpenHandled = true
        }
        val needsFullRefresh = accountChanged || firstOpen
        val ok = refreshFavoriteQuotes(
            store = store,
            accountKey = accountKey,
            favorites = favorites,
            force = needsFullRefresh
        )
        if (needsFullRefresh && ok) {
            tabState.lastMarketSearchRefreshAt.value = store.nowMillis()
        }
    }
    LaunchedEffect(tabState, store.inventorySelectionResetVersion) {
        if (tabState.selectionResetVersion != store.inventorySelectionResetVersion) {
            tabState.selectionResetVersion = store.inventorySelectionResetVersion
            selectedIds = emptySet()
            splitChunks = emptyMap()
        }
    }
    LaunchedEffect(tabState, mergeAllRequest) {
        if (mergeAllRequest > 0L && tabState.mergeAllHandledVersion != mergeAllRequest) {
            tabState.mergeAllHandledVersion = mergeAllRequest
            splitChunks = emptyMap()
            splitTarget = null
            entrance = null
            keyboardController?.hide()
        }
    }
    LaunchedEffect(tabState, store.inventoryItems, pendingKeys) {
        splitTarget = null
        if (selectedIds.isNotEmpty()) selectedIds = selectedIds - pendingKeys
    }
    LaunchedEffect(entrance) {
        val animation = entrance ?: return@LaunchedEffect
        animation.progress.animateTo(1f, tween(180))
        if (entrance === animation) entrance = null
    }
    val allItems = store.inventoryItems
    val categories = allItems.groupBy { it.category }.entries
        .sortedByDescending { it.value.size }
        .map { it.key }
    val categoryCounts = allItems.groupingBy { it.category }.eachCount()
    val favoriteQuotes = store.marketFavoriteQuotes
    val query = searchQuery.trim()
    val stacks = remember(allItems, query, category, splitChunks, pendingKeys) {
        val filteredItems = if (query.isEmpty()) {
            allItems.filter { it.category == category }
        } else {
            allItems.filter {
                it.displayName.contains(query, ignoreCase = true) ||
                    it.marketHashName.contains(query, ignoreCase = true)
            }
        }
        inventoryStacks(filteredItems, splitChunks, pendingKeys)
    }
    Box(
        Modifier
            .fillMaxSize()
            .imePadding()
    ) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            if (refreshing || store.isMarketBusy) {
                // 正在刷新或市场操作进行中，不重复触发。
            } else if (marketMode) {
                haptic()
                refreshing = true
                val keyword = marketQuery.trim()
                scope.launch {
                    try {
                        launch { store.syncTime(force = true) }
                        val acc = store.currentAccount
                        if (acc == null || store.inventoryTabState !== tabState) return@launch
                        if (keyword.isEmpty()) {
                            val ok = refreshFavoriteQuotes(
                                store = store,
                                accountKey = acc.key,
                                favorites = favorites,
                                force = true
                            )
                            if (ok && store.currentAccount?.key == acc.key &&
                                store.inventoryTabState === tabState
                            ) {
                                tabState.lastMarketSearchRefreshAt.value = store.nowMillis()
                            }
                        } else {
                            tabState.marketCompletedQuery = null
                            tabState.marketCompletedNonce = -1
                            marketSearchNonce += 1
                        }
                    } finally {
                        refreshing = false
                    }
                }
            } else {
                haptic()
                selectedIds = emptySet()
                splitChunks = emptyMap()
                splitTarget = null
                refreshing = true
                scope.launch {
                    try {
                        launch { store.syncTime(force = true) }
                        if (store.inventoryTabState !== tabState) return@launch
                        store.loadInventory(silent = true)
                        if (store.inventoryTabState !== tabState) return@launch
                        store.refreshMarketInBackground()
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
            InventoryContent(
                store = store,
                items = allItems,
                stacks = stacks,
                entrance = entrance,
                category = category,
                searchQuery = searchQuery,
                marketMode = marketMode,
                marketQuery = marketQuery,
                marketResults = marketResults,
                marketLoading = marketLoading,
                marketError = marketError,
                favorites = favorites,
                favoriteQuotes = favoriteQuotes,
                onReorderFavorites = { store.reorderMarketFavorites(it) },
                marketRefreshAt = tabState.lastMarketSearchRefreshAt.value,
                onMarketModeChange = { mode ->
                    if (mode != marketMode) {
                        haptic()
                        marketMode = mode
                        selectedIds = emptySet()
                        splitChunks = emptyMap()
                        splitTarget = null
                        keyboardController?.hide()
                    }
                },
                onMarketQueryChange = {
                    marketQuery = it
                    selectedIds = emptySet()
                    splitTarget = null
                    splitChunks = emptyMap()
                },
                onMarketRetry = { marketSearchNonce += 1 },
                onSearchChange = {
                    selectedIds = emptySet()
                    searchQuery = it
                    splitChunks = emptyMap()
                    splitTarget = null
                },
                onSearchFocus = {
                    selectedIds = emptySet()
                    splitTarget = null
                },
                onOpenFilter = {
                    if (splitTarget != null) {
                        haptic()
                        keyboardController?.hide()
                        splitTarget = null
                    } else {
                        haptic()
                        showCategorySheet = true
                    }
                },
                error = store.inventoryError,
                loading = store.inventoryLoading,
                selectedIds = selectedIds - pendingKeys,
                splitTarget = splitTarget,
                onOpenSplit = { stack ->
                    haptic()
                    selectedIds = emptySet()
                    splitTarget = stack
                },
                onConfirmSplit = { k ->
                    val target = splitTarget
                    if (target != null && target in stacks && k in 1 until target.available.size &&
                        !store.isMarketBusy && store.pendingInventoryKeys == pendingKeys
                    ) {
                        val group = stacks.filter { it.groupKey == target.groupKey }
                        val index = group.indexOf(target)
                        val moved = target.available.takeLast(k).map { it.selectionKey }
                        val chunks = group.map { stack -> stack.items.map { it.selectionKey } }.toMutableList()
                        chunks[index] = chunks[index] - moved.toSet()
                        chunks.add(index + 1, moved)
                        splitChunks = splitChunks + (target.groupKey to chunks)
                        entrance = SplitEntrance(moved.first())
                    }
                    keyboardController?.hide()
                    splitTarget = null
                },
                onCloseSplit = {
                    haptic()
                    keyboardController?.hide()
                    splitTarget = null
                },
                busy = store.isMarketBusy,
                sellingAssetId = store.sellProgress?.itemId,
                onToggleGroup = { items ->
                    haptic()
                    if (splitTarget != null) {
                        keyboardController?.hide()
                        splitTarget = null
                    } else {
                        val ids = items.map { it.selectionKey }.toSet() - store.pendingInventoryKeys
                        val allSelected = ids.all { it in selectedIds }
                        selectedIds = if (allSelected) selectedIds - ids else selectedIds + ids
                    }
                },
                onOpenQuery = { item ->
                    haptic()
                    onOpenQuery(item)
                },
                onClearSelection = { selectedIds = emptySet() },
                onSell = {
                    haptic()
                    val sellIds = selectedIds - store.pendingInventoryKeys
                    val items = store.inventoryItems.filter { it.selectionKey in sellIds }
                    if (items.isNotEmpty()) onSellItems(items)
                },
                onRetry = { haptic(); scope.launch { store.loadInventory(silent = false) } }
            )
        }
    }
    }

    if (showCategorySheet) {
        CategoryFilterSheet(
            categories = categories,
            counts = categoryCounts,
            selected = category,
            onSelect = {
                haptic()
                store.updateInventoryCategory(it)
                marketMode = false
                selectedIds = emptySet()
                splitChunks = emptyMap()
                splitTarget = null
                showCategorySheet = false
            },
            onDismiss = { showCategorySheet = false }
        )
    }

}

@Composable
private fun InventoryContent(
    store: GuardStore,
    items: List<InventoryItem>,
    stacks: List<InventoryStack>,
    entrance: SplitEntrance?,
    category: String,
    searchQuery: String,
    marketMode: Boolean,
    marketQuery: String,
    marketResults: List<MarketSearchResult>,
    marketLoading: Boolean,
    marketError: String?,
    favorites: List<MarketFavorite>,
    favoriteQuotes: Map<String, MarketFavoriteQuote>,
    onReorderFavorites: (List<MarketFavorite>) -> Unit,
    marketRefreshAt: Long,
    onMarketModeChange: (Boolean) -> Unit,
    onMarketQueryChange: (String) -> Unit,
    onMarketRetry: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSearchFocus: () -> Unit,
    onOpenFilter: () -> Unit,
    error: String?,
    loading: Boolean,
    selectedIds: Set<String>,
    splitTarget: InventoryStack?,
    onOpenSplit: (InventoryStack) -> Unit,
    onConfirmSplit: (Int) -> Unit,
    onCloseSplit: () -> Unit,
    busy: Boolean,
    sellingAssetId: String?,
    onToggleGroup: (List<InventoryItem>) -> Unit,
    onOpenQuery: (InventoryItem) -> Unit,
    onClearSelection: () -> Unit,
    onSell: () -> Unit,
    onRetry: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = if (marketMode) 1 else 0,
        pageCount = { 2 }
    )
    val latestMarketMode by rememberUpdatedState(marketMode)
    // 以 Pager 的落点作为库存/市场模式和搜索/刷新状态的同步时机。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val mode = page == 1
                if (mode != latestMarketMode) onMarketModeChange(mode)
            }
    }
    // 按钮和分类切换驱动外部状态，外部状态再驱动 Pager 动画。
    LaunchedEffect(marketMode) {
        val targetPage = if (marketMode) 1 else 0
        if (pagerState.settledPage != targetPage) {
            pagerState.animateScrollToPage(targetPage)
        }
    }
    val pageMode = pagerState.currentPage == 1
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(splitTarget) {
                if (splitTarget != null) {
                    detectTapGestures(onTap = { onCloseSplit() })
                }
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            InventorySearchRow(
                query = if (pageMode) marketQuery else searchQuery,
                onQueryChange = { if (pageMode) onMarketQueryChange(it) else onSearchChange(it) },
                onFocus = { if (!pageMode) onSearchFocus() },
                filterActive = !pageMode && category != InventoryParser.DEFAULT_CATEGORY,
                filterEnabled = !pageMode,
                onOpenFilter = onOpenFilter,
                marketMode = pageMode,
                onToggleMarketMode = { onMarketModeChange(!pageMode) }
            )
            Spacer(Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            ) {
                RefreshStrip(
                    timestamp = if (pageMode) marketRefreshAt
                    else store.lastInventoryRefreshAt
                )
                if (store.sellProgress != null) {
                    MarketTaskBanner(
                        store = store,
                        kind = MarketTaskKind.SELL,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 14.dp)
                            .wrapContentHeight(unbounded = true)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                userScrollEnabled = splitTarget == null,
                beyondViewportPageCount = 1
            ) { page ->
                if (page == 1) {
                    MarketSearchSection(
                        query = marketQuery,
                        results = marketResults,
                        favorites = favorites,
                        favoriteQuotes = favoriteQuotes,
                        loading = marketLoading,
                        error = marketError,
                        onRetry = onMarketRetry,
                        onOpen = { onOpenQuery(it.toInventoryItem()) },
                        onOpenFavorite = { onOpenQuery(it.toInventoryItem()) },
                        onRemoveFavorite = { store.removeMarketFavorite(it) },
                        onReorderFavorites = onReorderFavorites,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    InventoryGridPage(
                        store = store,
                        items = items,
                        stacks = stacks,
                        entrance = entrance,
                        searchQuery = searchQuery,
                        error = error,
                        loading = loading,
                        selectedIds = selectedIds,
                        splitTarget = splitTarget,
                        onOpenSplit = onOpenSplit,
                        onConfirmSplit = onConfirmSplit,
                        onCloseSplit = onCloseSplit,
                        busy = busy,
                        sellingAssetId = sellingAssetId,
                        onToggleGroup = onToggleGroup,
                        onOpenQuery = onOpenQuery,
                        onClearSelection = onClearSelection,
                        onSell = onSell,
                        onRetry = onRetry
                    )
                }
            }
        }
    }
}

@Composable
private fun InventoryGridPage(
    store: GuardStore,
    items: List<InventoryItem>,
    stacks: List<InventoryStack>,
    entrance: SplitEntrance?,
    searchQuery: String,
    error: String?,
    loading: Boolean,
    selectedIds: Set<String>,
    splitTarget: InventoryStack?,
    onOpenSplit: (InventoryStack) -> Unit,
    onConfirmSplit: (Int) -> Unit,
    onCloseSplit: () -> Unit,
    busy: Boolean,
    sellingAssetId: String?,
    onToggleGroup: (List<InventoryItem>) -> Unit,
    onOpenQuery: (InventoryItem) -> Unit,
    onClearSelection: () -> Unit,
    onSell: () -> Unit,
    onRetry: () -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (error != null) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    InlineError(message = error, onRetry = onRetry)
                }
            }
            when {
                stacks.isEmpty() && items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        EmptyInventory(loading = loading, error = error, onRetry = onRetry)
                    }
                }
                stacks.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(R.drawable.empty_market),
                                contentDescription = null,
                                modifier = Modifier.width(150.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (searchQuery.trim().isNotEmpty()) "没有找到匹配的物品" else "该分类暂无物品",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SgColors.TextSecondary
                            )
                        }
                    }
                }
                else -> {
                    val tabState = store.inventoryTabState
                    val gridState = remember(tabState) {
                        val anchor = tabState.gridAnchor
                        val index = if (anchor == null) -1 else stacks.indexOfFirst { it.key == anchor }
                        LazyGridState(if (index >= 0) index else tabState.gridIndex, tabState.gridOffset)
                    }
                    DisposableEffect(gridState) {
                        onDispose {
                            tabState.gridIndex = gridState.firstVisibleItemIndex
                            tabState.gridOffset = gridState.firstVisibleItemScrollOffset
                            tabState.gridAnchor = gridState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.index == tabState.gridIndex }?.key as? String
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = gridState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            end = 8.dp,
                            top = 4.dp,
                            bottom = 80.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            count = stacks.size,
                            key = { index -> stacks[index].key }
                        ) { index ->
                            val stack = stacks[index]
                            val item = stack.items.first()
                            val activeSplit = splitTarget === stack
                            val available = stack.available
                            InventoryItemCard(
                                store = store,
                                item = item,
                                selected = available.isNotEmpty() &&
                                    available.all { it.selectionKey in selectedIds },
                                enabled = !busy && available.isNotEmpty(),
                                processing = sellingAssetId != null &&
                                    stack.items.any { it.selectionKey == sellingAssetId },
                                availableCount = available.size,
                                pendingCount = stack.pendingCount,
                                entrance = entrance?.takeIf { it.key == stack.key },
                                splitActive = activeSplit,
                                onToggle = { onToggleGroup(available) },
                                onLongClick = { onOpenQuery(item) },
                                onSplit = if (!busy && available.size > 1) {
                                    {
                                        if (activeSplit) {
                                            onCloseSplit()
                                        } else {
                                            onOpenSplit(stack)
                                        }
                                    }
                                } else {
                                    null
                                },
                                onSplitConfirm = onConfirmSplit
                            )
                        }
                    }
                }
            }
        }
        if (selectedIds.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                InventoryActionBar(
                    busy = busy,
                    count = selectedIds.size,
                    onClearSelection = onClearSelection,
                    onSell = onSell
                )
            }
        }
    }
}

@Composable
private fun MarketSearchSection(
    query: String,
    results: List<MarketSearchResult>,
    favorites: List<MarketFavorite>,
    favoriteQuotes: Map<String, MarketFavoriteQuote>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onOpen: (MarketSearchResult) -> Unit,
    onOpenFavorite: (MarketFavorite) -> Unit,
    onRemoveFavorite: (MarketFavorite) -> Unit,
    onReorderFavorites: (List<MarketFavorite>) -> Unit,
    modifier: Modifier = Modifier
) {
    val keyword = query.trim()
    val haptic = rememberLightHaptic()
    val scope = rememberCoroutineScope()
    var removingKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    val listState = rememberLazyListState()
    var orderedFavorites by remember { mutableStateOf(favorites) }
    val reorderableState = rememberReorderableLazyListState(lazyListState = listState) { from, to ->
        val fromKey = (from.key as? String)?.removePrefix("fav:")
        val toKey = (to.key as? String)?.removePrefix("fav:")
        val fromIndex = orderedFavorites.indexOfFirst { it.key == fromKey }
        val toIndex = orderedFavorites.indexOfFirst { it.key == toKey }
        if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
            val moved = orderedFavorites.toMutableList()
            val item = moved.removeAt(fromIndex)
            moved.add(toIndex, item)
            orderedFavorites = moved
            haptic()
        }
    }
    LaunchedEffect(favorites) {
        if (!reorderableState.isAnyItemDragging) {
            orderedFavorites = favorites
        }
    }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        when {
            keyword.isEmpty() -> {
                if (favorites.isEmpty()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.StarBorder,
                            contentDescription = null,
                            tint = SgColors.TextSecondary.copy(alpha = 0.6f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "还没有收藏的物品",
                            style = MaterialTheme.typography.titleSmall,
                            color = SgColors.TextSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "在物品行情页点右上角星标即可收藏",
                            style = MaterialTheme.typography.bodySmall,
                            color = SgColors.TextSecondary.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            items = orderedFavorites,
                            key = { _, favorite -> "fav:${favorite.key}" }
                        ) { _, favorite ->
                            ReorderableItem(
                                state = reorderableState,
                                key = "fav:${favorite.key}"
                            ) { isDragging ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            scaleX = if (isDragging) 1.02f else 1f
                                            scaleY = if (isDragging) 1.02f else 1f
                                        }
                                        .longPressDraggableHandle(
                                            onDragStarted = { haptic() },
                                            onDragStopped = {
                                                if (orderedFavorites != favorites) {
                                                    onReorderFavorites(orderedFavorites)
                                                }
                                            }
                                        )
                                ) {
                                    AnimatedVisibility(
                                        visible = favorite.key !in removingKeys,
                                        exit = fadeOut(tween(160)) +
                                            scaleOut(tween(160), targetScale = 0.92f) +
                                            shrinkVertically(tween(180))
                                    ) {
                                        MarketFavoriteCard(
                                            favorite = favorite,
                                            quote = favoriteQuotes[favorite.key],
                                            onClick = { onOpenFavorite(favorite) },
                                            onRemove = {
                                                if (favorite.key !in removingKeys) {
                                                    haptic()
                                                    removingKeys = removingKeys + favorite.key
                                                    scope.launch {
                                                        delay(190)
                                                        onRemoveFavorite(favorite)
                                                        removingKeys = removingKeys - favorite.key
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            loading -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = SgColors.Primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "正在搜索…",
                        style = MaterialTheme.typography.bodySmall,
                        color = SgColors.TextSecondary
                    )
                }
            }
            error != null -> {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    InlineError(message = error, onRetry = onRetry)
                }
            }
            results.isEmpty() -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = SgColors.TextSecondary.copy(alpha = 0.5f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "没有找到相关物品",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SgColors.TextSecondary
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = results,
                        key = { result -> "search:${result.appId}:${result.marketHashName}" }
                    ) { result ->
                        MarketSearchResultCard(result = result, onClick = { onOpen(result) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketSearchResultCard(result: MarketSearchResult, onClick: () -> Unit) {
    MarketItemCard(
        name = result.name,
        iconUrl = result.iconUrl,
        priceText = result.priceText,
        sellListings = result.sellListings,
        type = result.type,
        onClick = onClick
    )
}

@Composable
private fun MarketFavoriteCard(
    favorite: MarketFavorite,
    quote: MarketFavoriteQuote?,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    var previousPrice by remember(favorite.key) { mutableStateOf(quote?.priceCents) }
    var previousCurrency by remember(favorite.key) { mutableStateOf(quote?.currencyId) }
    var flashColor by remember(favorite.key) { mutableStateOf<Color?>(null) }
    val flashAlpha = remember(favorite.key) { Animatable(0f) }
    val quotePrice = quote?.priceCents
    val quoteCurrency = quote?.currencyId
    LaunchedEffect(quotePrice, quoteCurrency) {
        val oldPrice = previousPrice
        if (oldPrice != null && quotePrice != null && quotePrice != oldPrice &&
            previousCurrency == quoteCurrency
        ) {
            flashColor = if (quotePrice > oldPrice) SgColors.Danger else SgColors.Success
            flashAlpha.snapTo(1f)
            flashAlpha.animateTo(0f, tween(900))
        }
        previousPrice = quotePrice
        previousCurrency = quoteCurrency
    }
    val flash = flashColor
    val priceColor = if (flash != null && flashAlpha.value > 0f) {
        lerp(SgColors.TextPrimary, flash, flashAlpha.value)
    } else {
        SgColors.TextPrimary
    }
    MarketItemCard(
        name = favorite.name.ifBlank { favorite.marketHashName },
        iconUrl = favorite.iconUrl,
        priceText = quote?.priceText,
        sellListings = quote?.sellListings,
        type = favorite.type.ifBlank { null },
        loading = quote == null,
        priceColor = priceColor,
        onClick = onClick,
        onRemove = onRemove
    )
}

@Composable
private fun MarketItemCard(
    name: String,
    iconUrl: String,
    priceText: String?,
    sellListings: Int?,
    type: String?,
    loading: Boolean = false,
    priceColor: Color = SgColors.TextPrimary,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(16.dp)
    val interaction = remember { MutableInteractionSource() }
    val removeInteraction = remember { MutableInteractionSource() }
    val haptic = rememberLightHaptic()
    Surface(
        shape = shape,
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic()
                    onClick()
                }
            )
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConfirmationIcon(url = iconUrl, type = 3, size = 64.dp)
                Spacer(Modifier.width(10.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .padding(end = if (onRemove != null) 26.dp else 0.dp)
                ) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!priceText.isNullOrBlank() || loading) {
                            Text(
                                priceText ?: "—",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = priceColor,
                                maxLines = 1
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            when {
                                loading -> "在售 —"
                                sellListings != null -> "在售 $sellListings"
                                else -> "暂无在售"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1
                        )
                    }
                    if (!type.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            type,
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onRemove == null) {
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = SgColors.TextSecondary
                    )
                }
            }
            if (onRemove != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(28.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(
                            interactionSource = removeInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = onRemove
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "移除收藏",
                        tint = SgColors.TextSecondary.copy(alpha = 0.5f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyInventory(loading: Boolean, error: String?, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (loading) {
            CircularProgressIndicator(color = SgColors.Primary, strokeWidth = 2.dp)
            Spacer(Modifier.height(12.dp))
            Text("正在加载库存", style = MaterialTheme.typography.bodySmall, color = SgColors.TextSecondary)
        } else {
            Icon(
                Icons.Rounded.Inventory2,
                contentDescription = null,
                tint = SgColors.TextSecondary,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                if (error != null) "无法加载库存" else "库存为空",
                style = MaterialTheme.typography.titleMedium,
                color = SgColors.TextSecondary
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = SgColors.Warning,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                TextButton(onClick = onRetry) {
                    Text("重试", color = SgColors.Primary)
                }
            }
        }
    }
}

@Composable
private fun RefreshStrip(timestamp: Long) {
    val refreshText = if (timestamp > 0L) {
        "上次刷新时间：${formatRefreshTime(timestamp)}"
    } else {
        "上次刷新时间：--"
    }
    Surface(
        shape = RoundedCornerShape(0.dp),
        color = SgColors.Surface.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = refreshText,
                style = MaterialTheme.typography.labelSmall,
                color = SgColors.TextSecondary
            )
        }
    }
}

private fun formatRefreshTime(timestamp: Long): String {
    return SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}

@Composable
private fun InventorySearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    onFocus: () -> Unit,
    filterActive: Boolean,
    filterEnabled: Boolean = true,
    onOpenFilter: () -> Unit,
    marketMode: Boolean = false,
    onToggleMarketMode: () -> Unit = {}
) {
    val haptic = rememberLightHaptic()
    val clearInteraction = remember { MutableInteractionSource() }
    val filterInteraction = remember { MutableInteractionSource() }
    val modeInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SgColors.Surface,
            border = BorderStroke(
                1.dp,
                if (query.isNotEmpty()) SgColors.Primary.copy(alpha = 0.45f)
                else SgColors.OutlineSoft
            ),
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = SgColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = SgColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(SgColors.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { state ->
                                if (state.isFocused) onFocus()
                            }
                    )
                    if (query.isEmpty()) {
                        Text(
                            when {
                                marketMode -> "搜索 Steam 社区市场"
                                else -> "搜索物品名称"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = SgColors.TextSecondary.copy(alpha = 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(
                                interactionSource = clearInteraction,
                                indication = null,
                                onClick = {
                                    haptic()
                                    onQueryChange("")
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "清除搜索",
                            tint = SgColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = SgColors.Surface,
            border = BorderStroke(1.dp, SgColors.OutlineSoft),
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(50))
                .clickable(
                    interactionSource = modeInteraction,
                    indication = null,
                    onClick = onToggleMarketMode
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.SwapHoriz,
                    contentDescription = if (marketMode) "切换到库存搜索" else "切换到市场搜索",
                    tint = SgColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (!filterEnabled) SgColors.Surface.copy(alpha = 0.6f)
            else if (filterActive) SgColors.Primary.copy(alpha = 0.14f) else SgColors.Surface,
            border = BorderStroke(
                1.dp,
                if (!filterEnabled) SgColors.OutlineSoft.copy(alpha = 0.5f)
                else if (filterActive) SgColors.Primary.copy(alpha = 0.55f) else SgColors.OutlineSoft
            ),
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = filterInteraction,
                    indication = null,
                    enabled = filterEnabled,
                    onClick = onOpenFilter
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.FilterList,
                    contentDescription = "筛选分类",
                    tint = if (!filterEnabled) SgColors.TextSecondary.copy(alpha = 0.35f)
                    else if (filterActive) SgColors.Primary else SgColors.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryFilterSheet(
    categories: List<String>,
    counts: Map<String, Int>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val pinned = InventoryParser.PINNED_CATEGORIES
    val cardCategories = categories.filter {
        InventoryParser.isCardCategory(it) && it !in pinned
    }
    val otherCategories = categories.filterNot { InventoryParser.isCardCategory(it) }
        .filterNot { it in pinned }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SgColors.SurfaceHigh,
        dragHandle = { BottomSheetDefaults.DragHandle(color = SgColors.Outline) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Text(
                "分类",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = SgColors.TextPrimary
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                item(key = "header_pinned") {
                    CategorySheetHeader("首选项")
                }
                items(pinned, key = { "pin_$it" }) { cat ->
                    CategoryOption(
                        label = cat,
                        count = counts[cat] ?: 0,
                        selected = selected == cat,
                        onClick = { onSelect(cat) }
                    )
                }
                if (cardCategories.isNotEmpty()) {
                    item(key = "header_cards") {
                        CategorySheetHeader("集换式卡牌")
                    }
                    items(cardCategories, key = { "card_$it" }) { cat ->
                        CategoryOption(
                            label = InventoryParser.categoryLabel(cat),
                            count = counts[cat] ?: 0,
                            selected = selected == cat,
                            onClick = { onSelect(cat) }
                        )
                    }
                }
                if (otherCategories.isNotEmpty()) {
                    item(key = "header_others") {
                        CategorySheetHeader("其它物品")
                    }
                    items(otherCategories, key = { "other_$it" }) { cat ->
                        CategoryOption(
                            label = InventoryParser.categoryLabel(cat),
                            count = counts[cat] ?: 0,
                            selected = selected == cat,
                            onClick = { onSelect(cat) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategorySheetHeader(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = SgColors.TextSecondary,
        modifier = Modifier.padding(start = 2.dp, top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun CategoryOption(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = shape,
        color = if (selected) SgColors.Primary.copy(alpha = 0.12f) else SgColors.Surface,
        border = BorderStroke(
            1.dp,
            if (selected) SgColors.Primary.copy(alpha = 0.45f) else SgColors.OutlineSoft
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) SgColors.Primary else SgColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "$count",
                style = MaterialTheme.typography.labelMedium,
                color = SgColors.TextSecondary
            )
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = SgColors.Primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun InventoryItemCard(
    store: GuardStore,
    item: InventoryItem,
    selected: Boolean,
    enabled: Boolean,
    processing: Boolean,
    onToggle: () -> Unit,
    onLongClick: () -> Unit,
    availableCount: Int,
    pendingCount: Int,
    entrance: SplitEntrance?,
    splitActive: Boolean = false,
    onSplit: (() -> Unit)? = null,
    onSplitConfirm: (Int) -> Unit = {},
    onRemoveFavorite: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(16.dp)
    val cardShape = if (splitActive) {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    } else {
        shape
    }
    val selection = selectionProgress(selected)
    val contentAlpha = if (availableCount == 0) 0.45f else 1f
    val interaction = remember { MutableInteractionSource() }
    val splitInteraction = remember { MutableInteractionSource() }
    val removeInteraction = remember { MutableInteractionSource() }
    val pressScale = cardPressScale(interaction)
    val priceState = store.inventoryPrices[item.priceKey]
    DisposableEffect(item.priceKey) {
        store.watchInventoryPrice(item)
        onDispose { store.unwatchInventoryPrice(item) }
    }
    Layout(
        content = {
    Surface(
        shape = cardShape,
        color = lerp(SgColors.Surface, selectedSurface, selection),
        border = BorderStroke(1.dp, cardBorderBrush(selection)),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = (1f + selection * 3f).dp,
                shape = cardShape,
                clip = false
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(cardShape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onLongClickLabel = "查看行情",
                onLongClick = onLongClick,
                onClick = onToggle
            )
    ) {
        Column(
            modifier = Modifier.drawBehind {
                drawRect(cardSurfaceBrush(selection))
            }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 2f)
                    .background(SgColors.SurfaceHigh)
            ) {
                InventoryItemImage(
                    url = item.iconUrl,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = contentAlpha
                            scaleX = 1.2f
                            scaleY = 1.2f
                            clip = true
                        },
                    contentScale = ContentScale.Fit
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pendingCount > 0) {
                        Text(
                            text = if (pendingCount == 1) "待确认" else "待确认 ×$pendingCount",
                            color = SgColors.Background,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier
                                .background(Color(0xFFFFA144), RoundedCornerShape(7.dp))
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
                if (onRemoveFavorite != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(28.dp)
                            .clip(RoundedCornerShape(50))
                            .background(SgColors.Background.copy(alpha = 0.5f))
                            .clickable(
                                interactionSource = removeInteraction,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = "移除行情关注",
                                onClick = onRemoveFavorite
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "移除行情关注",
                            tint = SgColors.TextSecondary.copy(alpha = 0.8f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (processing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(26.dp),
                        color = SgColors.Primary,
                        strokeWidth = 2.dp
                    )
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = lerp(SgColors.OutlineSoft, SgColors.Primary.copy(alpha = 0.35f), selection)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(contentAlpha)
                    .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        item.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (availableCount > 1 || (pendingCount > 0 && availableCount == 1)) {
                        Spacer(Modifier.width(2.dp))
                        val splitModifier = if (enabled && onSplit != null) {
                            Modifier.clickable(
                                interactionSource = splitInteraction,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = "拆分",
                                onClick = onSplit
                            )
                        } else Modifier
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (enabled) SgColors.Primary.copy(alpha = if (splitActive) 0.22f else 0.14f)
                                    else SgColors.SurfaceHigher)
                                .then(splitModifier)
                                .padding(horizontal = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "×$availableCount",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (enabled) SgColors.Primary else SgColors.TextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                val displayedPrice = priceState?.price
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val priceText = when {
                        !item.canFetchPrice -> "—"
                        displayedPrice != null -> displayedPrice
                        priceState?.failed == true -> "—"
                        else -> "···"
                    }
                    Text(
                        priceText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (displayedPrice != null) SgColors.TextPrimary else SgColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
            if (splitActive && availableCount > 1) {
                SplitInlineEditor(
                    total = availableCount,
                    onConfirm = onSplitConfirm,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(if (entrance == null) Modifier else Modifier.graphicsLayer {
                val progress = entrance.progress.value
                alpha = progress
                scaleY = 0.82f + 0.18f * progress
                transformOrigin = TransformOrigin(0.5f, 0f)
            })
            .zIndex(if (splitActive) 1f else 0f)
    ) { measurables, constraints ->
        val cardPlaceable = measurables.first().measure(constraints)
        val editorPlaceable = measurables.getOrNull(1)?.measure(
            Constraints(
                minWidth = cardPlaceable.width,
                maxWidth = cardPlaceable.width
            )
        )
        layout(cardPlaceable.width, cardPlaceable.height) {
            cardPlaceable.place(0, 0)
            editorPlaceable?.place(0, cardPlaceable.height)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SplitInlineEditor(
    total: Int,
    onConfirm: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var value by remember(total) { mutableStateOf("") }
    val parsed = value.toIntOrNull()
    val valid = parsed != null && parsed in 1 until total
    val haptic = rememberLightHaptic()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val bringRequester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val submit: () -> Unit = {
        if (parsed != null && parsed in 1 until total) {
            haptic()
            keyboard?.hide()
            onConfirm(parsed)
        }
    }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        withFrameNanos { }
        bringRequester.bringIntoView()
    }
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 0) {
            withFrameNanos { }
            bringRequester.bringIntoView()
        }
    }
    Surface(
        shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = modifier
            .bringIntoViewRequester(bringRequester)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SgColors.SurfaceHigher,
                border = BorderStroke(
                    1.dp,
                    if (value.isNotEmpty() && !valid) SgColors.Danger.copy(alpha = 0.7f)
                    else SgColors.OutlineSoft
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty()) {
                        Text(
                            "拆出数量",
                            style = MaterialTheme.typography.bodySmall,
                            color = SgColors.TextSecondary.copy(alpha = 0.55f),
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { next ->
                            if (next.length <= 6 && next.all { it.isDigit() }) {
                                value = next
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = SgColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(SgColors.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }
            }
            Button(
                onClick = { submit() },
                enabled = valid,
                modifier = Modifier
                    .width(52.dp)
                    .height(36.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SgColors.Primary,
                    contentColor = SgColors.Background,
                    disabledContainerColor = SgColors.Primary.copy(alpha = 0.3f),
                    disabledContentColor = SgColors.Background.copy(alpha = 0.6f)
                )
            ) {
                Text(
                    "确定",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun InventoryItemImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = RemoteImageCache.cached(url)?.asImageBitmap(),
        key1 = url
    ) {
        value = if (url.isBlank()) null else RemoteImageCache.load(context, url)?.asImageBitmap()
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Inventory2,
                contentDescription = null,
                tint = SgColors.TextSecondary.copy(alpha = 0.6f),
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
private fun InventoryActionBar(
    busy: Boolean,
    count: Int,
    onClearSelection: () -> Unit,
    onSell: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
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
            Text(
                "已选 $count 件",
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = SgColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                onClick = onClearSelection,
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
                onClick = onSell,
                enabled = !busy && count > 0,
                modifier = Modifier.height(36.dp),
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SgColors.Primary,
                    contentColor = SgColors.Background,
                    disabledContainerColor = SgColors.Primary.copy(alpha = 0.3f),
                    disabledContentColor = SgColors.Background.copy(alpha = 0.6f)
                )
            ) {
                Text(
                    "上架",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
