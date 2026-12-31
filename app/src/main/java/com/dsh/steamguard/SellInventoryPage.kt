package com.dsh.steamguard

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val OrderQuantityColor = Color(0xFFD9E4EE)

private fun marginDiscountColor(ratio: Float): Color {
    val value = ratio.coerceAtLeast(0f)
    if (value <= 0.70f) {
        val progress = (value / 0.70f).coerceIn(0f, 1f)
        val saturation = 0.72f + 0.10f * progress
        val brightness = 1f - 0.05f * progress
        return Color.hsv(145f, saturation, brightness)
    }
    if (value <= 0.80f) {
        val progress = ((value - 0.70f) / 0.10f).coerceIn(0f, 1f)
        val hue = 145f - 85f * progress
        val saturation = 0.82f - 0.04f * progress
        val brightness = 0.95f + 0.05f * progress
        return Color.hsv(hue, saturation, brightness)
    }
    if (value <= 0.90f) {
        val progress = ((value - 0.80f) / 0.10f).coerceIn(0f, 1f)
        val hue = 60f * (1f - progress)
        val saturation = 0.78f + 0.07f * progress
        val brightness = 1f - 0.03f * progress
        return Color.hsv(hue, saturation, brightness)
    }
    if (value <= 1f) {
        val progress = ((value - 0.90f) / 0.10f).coerceIn(0f, 1f)
        return Color.hsv(
            hue = 0f,
            saturation = 0.85f + 0.03f * progress,
            value = 0.97f - 0.05f * progress
        )
    }
    val progress = ((value - 1f) / 2.5f).coerceIn(0f, 1f)
    return Color.hsv(
        hue = 0f,
        saturation = 0.88f + 0.02f * progress,
        value = 0.92f - 0.10f * progress
    )
}
private val SellCardIconSize = 88.dp
private val SellCardIconZoom = 1.08f

private data class LowSalePrice(
    val name: String, val quantity: Long, val buyerCents: Long, val lowestCents: Long
)

private data class SaleReview(
    val quotes: Map<String, MarketFeeQuote>,
    val warnings: List<LowSalePrice> = emptyList()
)

/**
 * 全屏上架页：售价按买家支付价格填写，底部显示扣除 Steam 手续费后的预计到手金额。
 * 多件不同物品时，每张行情卡默认折叠，点击后再加载社区市场在售/求购与价格走势。
 */
@Composable
fun SellInventoryPage(
    store: GuardStore,
    items: List<InventoryItem>,
    currencyId: Int,
    onDismiss: () -> Unit,
    queryOnly: Boolean = false,
    initialBuyerCents: Long? = null
) {
    val account = store.currentAccount
    val original = items.firstOrNull()
    var selectedVariant by remember(queryOnly, original?.appId, original?.marketHashName) {
        mutableStateOf<MarketSearchResult?>(null)
    }
    var variants by remember(queryOnly, original?.appId, original?.marketHashName) {
        mutableStateOf<List<MarketSearchResult>>(emptyList())
    }
    LaunchedEffect(queryOnly, original?.appId, original?.marketHashName, account?.key) {
        if (!queryOnly || original == null) {
            variants = emptyList()
            return@LaunchedEffect
        }
        variants = runCatching { store.fetchMarketVariants(original) }.getOrDefault(emptyList())
    }
    val activeItem = selectedVariant?.toInventoryItem() ?: original
    val activeItems = if (queryOnly && activeItem != null) listOf(activeItem) else items
    var calculatorVisible by remember { mutableStateOf(false) }
    var calculatorPriceText by remember { mutableStateOf("") }
    var calculatorFee by remember { mutableStateOf<MarketFeeStructure?>(null) }
    var calculatorOffset by remember { mutableStateOf<Offset?>(null) }
    var calculatorSize by remember { mutableStateOf(IntSize.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }
        val panelWidthPx = with(density) { 220.dp.toPx() }
        val marginPx = with(density) { 12.dp.toPx() }
        val defaultOffset = Offset(
            (maxWidthPx - panelWidthPx - marginPx).coerceAtLeast(0f),
            with(density) { 96.dp.toPx() }.coerceAtMost(
                (maxHeightPx - calculatorSize.height - marginPx).coerceAtLeast(0f)
            )
        )
        val currentOffset = calculatorOffset ?: defaultOffset
        LaunchedEffect(calculatorVisible, maxWidthPx, maxHeightPx, calculatorSize) {
            if (calculatorVisible && calculatorOffset != null) {
                val width = calculatorSize.width.takeIf { it > 0 } ?: panelWidthPx.toInt()
                val height = calculatorSize.height
                val current = calculatorOffset ?: return@LaunchedEffect
                calculatorOffset = Offset(
                    current.x.coerceIn(0f, (maxWidthPx - width).coerceAtLeast(0f)),
                    current.y.coerceIn(0f, (maxHeightPx - height).coerceAtLeast(0f))
                )
            }
        }
        key(account?.key, currencyId, activeItems, queryOnly, initialBuyerCents) {
            SellInventoryContent(
                store = store,
                items = activeItems,
                currencyId = currencyId,
                onDismiss = onDismiss,
                queryOnly = queryOnly,
                initialBuyerCents = initialBuyerCents,
                account = account,
                variants = variants,
                onSelectVariant = { selectedVariant = it },
                onOpenCalculator = { calculatorVisible = !calculatorVisible },
                onCalculatorStateChange = { price, fee ->
                    calculatorPriceText = price
                    calculatorFee = fee
                },
                calculatorVisible = calculatorVisible,
                onCloseCalculator = { calculatorVisible = false }
            )
        }
        if (calculatorVisible) {
            FloatingMarginCalculator(
                pagePriceText = calculatorPriceText,
                fee = calculatorFee,
                currencyId = currencyId,
                onClose = { calculatorVisible = false },
                onDrag = { dx, dy ->
                    val width = calculatorSize.width.takeIf { it > 0 } ?: panelWidthPx.toInt()
                    val height = calculatorSize.height
                    val base = calculatorOffset ?: defaultOffset
                    calculatorOffset = Offset(
                        (base.x + dx).coerceIn(0f, (maxWidthPx - width).coerceAtLeast(0f)),
                        (base.y + dy).coerceIn(0f, (maxHeightPx - height).coerceAtLeast(0f))
                    )
                },
                onSizeChanged = { calculatorSize = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(currentOffset.x.roundToInt(), currentOffset.y.roundToInt()) }
            )
        }
    }
}

@Composable
private fun SellInventoryContent(
    store: GuardStore,
    items: List<InventoryItem>,
    currencyId: Int,
    onDismiss: () -> Unit,
    queryOnly: Boolean,
    initialBuyerCents: Long?,
    account: Account?,
    variants: List<MarketSearchResult> = emptyList(),
    onSelectVariant: (MarketSearchResult) -> Unit = {},
    onOpenCalculator: () -> Unit = {},
    onCalculatorStateChange: (String, MarketFeeStructure?) -> Unit = { _, _ -> },
    calculatorVisible: Boolean = false,
    onCloseCalculator: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val floors = remember { mutableMapOf<String, SellMarketFloor>() }
    var review by remember { mutableStateOf<SaleReview?>(null) }
    var closed by remember { mutableStateOf(false) }
    fun closePage() {
        closed = true
        onDismiss()
    }
    BackHandler {
        if (calculatorVisible) onCloseCalculator() else closePage()
    }
    val haptic = rememberLightHaptic()
    val identityKeys = items.map { it.selectionKey }.toSet()
    val groups = remember(identityKeys) {
        items.groupBy { it.groupKey }.values.map { list ->
            val first = list.first()
            InventoryGroup(
                key = first.groupKey,
                name = first.displayName,
                marketHashName = first.marketHashName,
                iconUrl = first.iconUrl,
                type = first.type,
                category = first.category,
                items = list
            )
        }
    }
    val fees = remember(identityKeys, currencyId, account?.key) {
        mutableStateMapOf<String, MarketFeeStructure>()
    }
    var prices by rememberSaveable(identityKeys, initialBuyerCents, currencyId) {
        mutableStateOf(
            groups.associate { group ->
                group.key to (initialBuyerCents?.let {
                    MarketParser.formatInputAmount(it, currencyId)
                } ?: "")
            }
        )
    }
    val interactionSource = remember { MutableInteractionSource() }
    var calculatorGroupKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(identityKeys, currencyId, account?.key) {
        val appIds = groups.mapNotNull { it.items.firstOrNull()?.appId }.distinct()
        for (appId in appIds) {
            val feeKey = "$appId:$currencyId"
            if (!fees.containsKey(feeKey)) {
                try {
                    fees[feeKey] = store.fetchFeeStructure(appId, currencyId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    fun feeFor(appId: Int): MarketFeeStructure {
        val walletId = if (currencyId >= 2000) currencyId - 2000 else currencyId
        return fees["$appId:$currencyId"] ?: MarketFeeStructure(
            currencyId = currencyId,
            steamFeeRate = 0.05,
            publisherFeeRate = 0.10,
            walletMinimum = if (walletId == CNY_CURRENCY_ID) 7L else 1L
        )
    }

    fun normalizePrice(group: InventoryGroup) {
        if (review != null) return
        val buyerCents = MarketParser.parsePriceCents(prices[group.key].orEmpty(), currencyId) ?: return
        val fee = feeFor(group.items.firstOrNull()?.appId ?: 0)
        val quote = MarketFees.quoteFromBuyerNearest(buyerCents, fee) ?: return
        val text = MarketParser.formatInputAmount(quote.buyerCents, currencyId)
        if (prices[group.key] != text) {
            prices = prices + (group.key to text)
        }
    }

    val parsed = groups.associate { group ->
        group.key to MarketParser.parsePriceCents(prices[group.key].orEmpty(), currencyId)
    }
    val quotes = groups.associate { group ->
        val buyerCents = parsed[group.key]
        val fee = feeFor(group.items.firstOrNull()?.appId ?: 0)
        group.key to buyerCents?.let { MarketFees.quoteFromBuyerNearest(it, fee) }
    }
    val calculatorGroup = groups.firstOrNull { it.key == calculatorGroupKey } ?: groups.firstOrNull()
    val calculatorPrice = calculatorGroup?.let { prices[it.key].orEmpty() }.orEmpty()
    val calculatorFee = calculatorGroup?.let { feeFor(it.items.firstOrNull()?.appId ?: 0) }
    LaunchedEffect(calculatorPrice, calculatorFee) {
        onCalculatorStateChange(calculatorPrice, calculatorFee)
    }
    val allValid = groups.isNotEmpty() && groups.all { parsed[it.key] != null && quotes[it.key] != null }
    val totalSellerCents = groups.sumOf { group ->
        val quote = quotes[group.key] ?: return@sumOf 0L
        val quantity = group.items.sumOf { it.amount.toLong() }
        quote.sellerCents * quantity
    }

    fun isCurrent() = !closed && account != null && store.currentAccount?.key == account.key

    fun submit(approved: SaleReview) {
        if (review !== approved || !isCurrent()) return
        if (store.isMarketBusy) {
            review = null
            store.toast("正在处理市场任务，请稍候。")
            return
        }
        val requests = groups.flatMap { group ->
            val quote = approved.quotes.getValue(group.key)
            if (MarketFees.quoteFromSeller(quote.sellerCents, feeFor(group.items.first().appId)) != quote) {
                review = null
                store.toast("手续费已更新，请核对售价后重新上架。")
                return
            }
            group.items.map { item ->
                InventorySellRequest(
                    assetId = item.assetId,
                    appId = item.appId,
                    contextId = item.contextId,
                    amount = item.amount,
                    priceCents = quote.sellerCents,
                    displayName = item.displayName
                )
            }
        }
        closed = true
        haptic()
        store.startSellInventoryItems(requests)
        onDismiss()
    }

    fun checkPrices() {
        if (review != null || !isCurrent() || queryOnly || store.isMarketBusy || !allValid) return
        val batch = SaleReview(groups.associate { group ->
            val cents = MarketParser.parsePriceCents(prices[group.key].orEmpty(), currencyId) ?: return
            val fee = feeFor(group.items.first().appId)
            group.key to (MarketFees.quoteFromBuyerNearest(cents, fee) ?: return)
        })
        review = batch
        focusManager.clearFocus()
        prices = batch.quotes.mapValues { MarketParser.formatInputAmount(it.value.buyerCents, currencyId) }
        scope.launch {
            try {
                val requested = mutableSetOf<String>()
                for (group in groups) {
                    if (!isCurrent()) return@launch
                    val item = group.items.first()
                    if (!item.canFetchPrice) continue
                    val key = item.priceKey
                    val buyer = batch.quotes.getValue(group.key).buyerCents
                    val reference = store.inventoryPrices[key]?.price
                    val needsRefresh = SellPriceCheck.needsRefresh(
                        buyer, floors[key], reference, currencyId, SystemClock.elapsedRealtime()
                    )
                    if (needsRefresh && requested.add(key)) {
                        try {
                            val book = store.fetchOrderBook(item.appId, item.marketHashName)
                            currentCoroutineContext().ensureActive()
                            if (!isCurrent()) return@launch
                            val floor = SellPriceCheck.floor(book, currencyId, SystemClock.elapsedRealtime())
                            floors[key] = floor
                            floor.cents?.let { store.updateInventoryPriceFromOrderBook(item, it, currencyId) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // 复核失败不能把旧参考价当作当前最低价。
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!isCurrent()) return@launch
                // 补查期间展开的卡片也可能收到新行情；统一按当前最新的同币种卖盘判断。
                val nowMs = SystemClock.elapsedRealtime()
                val warnings = groups.mapNotNull { group ->
                    val item = group.items.first()
                    if (!item.canFetchPrice) return@mapNotNull null
                    val lowest = SellPriceCheck.freshCents(floors[item.priceKey], nowMs) ?: return@mapNotNull null
                    val buyer = batch.quotes.getValue(group.key).buyerCents
                    if (!SellPriceCheck.isLow(buyer, lowest)) return@mapNotNull null
                    LowSalePrice(group.name, group.items.sumOf { it.amount.toLong() }, buyer, lowest)
                }
                if (warnings.isEmpty()) submit(batch) else review = batch.copy(warnings = warnings)
            } finally {
                if (review === batch && !closed) review = null
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {},
        color = SgColors.Background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 73.dp,
                    end = 16.dp,
                    bottom = if (queryOnly) 24.dp else 80.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(groups, key = { it.key }) { group ->
                    InventorySellGroupCard(
                        store = store,
                        group = group,
                        price = prices[group.key].orEmpty(),
                        onPriceChange = { raw ->
                            calculatorGroupKey = group.key
                            val filtered = raw.filter { it.isDigit() || it == '.' }.take(10)
                            if (review == null && filtered.count { it == '.' } <= 1) {
                                prices = prices + (group.key to filtered)
                            }
                        },
                        onPriceCommit = { normalizePrice(group) },
                        editable = review == null,
                        onPricePicked = { cents ->
                            if (review == null) {
                                calculatorGroupKey = group.key
                                focusManager.clearFocus()
                                prices = prices + (group.key to MarketParser.formatInputAmount(cents, currencyId))
                            }
                        },
                        onFloor = { floors[group.items.first().priceKey] = it },
                        currencyId = currencyId,
                        quote = quotes[group.key],
                        parsed = parsed[group.key],
                        initiallyExpanded = groups.size == 1,
                        account = account,
                        queryOnly = queryOnly,
                        variants = variants,
                        onSelectVariant = onSelectVariant
                    )
                }
            }
            Surface(
                color = SgColors.Background,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { closePage() }) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回",
                                tint = SgColors.TextPrimary
                            )
                        }
                        Text(
                            if (queryOnly) "物品行情" else "上架物品",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = SgColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        val firstItem = items.firstOrNull()
                        val favoriteItem = firstItem?.takeIf { first ->
                            first.marketHashName.isNotBlank() && items.all {
                                it.appId == first.appId &&
                                    it.marketHashName == first.marketHashName
                            }
                        }
                        if (favoriteItem != null && favoriteItem.marketHashName.isNotBlank()) {
                            IconButton(onClick = {
                                haptic()
                                onOpenCalculator()
                            }) {
                                Icon(
                                    Icons.Rounded.Calculate,
                                    contentDescription = "挂刀计算器",
                                    tint = SgColors.TextSecondary
                                )
                            }
                            val isFavorite = store.marketFavorites.any {
                                it.appId == favoriteItem.appId &&
                                    it.marketHashName == favoriteItem.marketHashName
                            }
                            IconButton(onClick = {
                                haptic()
                                store.toggleMarketFavorite(favoriteItem)
                            }) {
                                Icon(
                                    if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = if (isFavorite) "取消收藏" else "收藏",
                                    tint = if (isFavorite) Color(0xFFF5C451) else SgColors.TextSecondary
                                )
                            }
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(SgColors.OutlineSoft)
                    )
                }
            }
            if (!queryOnly) {
            Surface(
                color = SgColors.SurfaceHigh,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "预计到手",
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary
                        )
                        Text(
                            if (allValid) {
                                MarketParser.formatMoney(totalSellerCents, currencyId)
                            } else {
                                "--"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (allValid) SgColors.Primary else SgColors.TextSecondary
                        )
                    }
                    Button(
                        onClick = {
                            haptic()
                            checkPrices()
                        },
                        enabled = allValid && review == null && isCurrent() && !store.isMarketBusy,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SgColors.Primary,
                            contentColor = SgColors.Background,
                            disabledContainerColor = SgColors.Primary.copy(alpha = 0.3f),
                            disabledContentColor = SgColors.Background.copy(alpha = 0.6f)
                        )
                    ) {
                        Text(
                            if (review?.warnings?.isEmpty() == true) "核价中…" else "上架",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            }
        }
    }
    review?.takeIf { it.warnings.isNotEmpty() }?.let { batch ->
        LowPriceDialog(
            warnings = batch.warnings,
            currencyId = currencyId,
            onEdit = { review = null },
            onContinue = { submit(batch) }
        )
    }
}

@Composable
private fun LowPriceDialog(
    warnings: List<LowSalePrice>,
    currencyId: Int,
    onEdit: () -> Unit,
    onContinue: () -> Unit
) {
    val haptic = rememberLightHaptic()
    AlertDialog(
        onDismissRequest = onEdit,
        containerColor = SgColors.SurfaceHigh,
        title = { Text("${warnings.size} 种物品售价偏低", color = SgColors.TextPrimary) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { Text("以下售价低于最低在售价的 70%，请核对后再上架。", color = SgColors.TextSecondary) }
                items(warnings) { warning ->
                    val buyer = MarketParser.formatMoney(warning.buyerCents, currencyId)
                    val lowest = MarketParser.formatMoney(warning.lowestCents, currencyId)
                    val difference = (warning.lowestCents - warning.buyerCents) * 100.0 / warning.lowestCents
                    Column {
                        Text("${warning.name} ×${warning.quantity}", color = SgColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text("当前售价 $buyer · 低 ${String.format(Locale.CHINA, "%.2f%%", difference)}", color = SgColors.Danger)
                        Text("最低在售价 $lowest", color = SgColors.TextSecondary)
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onEdit) { Text("返回修改", color = SgColors.Primary) } },
        confirmButton = {
            TextButton(onClick = {
                haptic()
                onContinue()
            }) { Text("继续上架", color = SgColors.Danger) }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InventorySellGroupCard(
    store: GuardStore,
    group: InventoryGroup,
    price: String,
    onPriceChange: (String) -> Unit,
    onPriceCommit: () -> Unit,
    editable: Boolean,
    onPricePicked: (Long) -> Unit,
    onFloor: (SellMarketFloor) -> Unit,
    currencyId: Int,
    quote: MarketFeeQuote?,
    parsed: Long?,
    initiallyExpanded: Boolean,
    account: Account?,
    queryOnly: Boolean = false,
    variants: List<MarketSearchResult> = emptyList(),
    onSelectVariant: (MarketSearchResult) -> Unit = {}
) {
    val haptic = rememberLightHaptic()
    var expanded by remember(group.key) { mutableStateOf(initiallyExpanded) }
    var selectedRange by remember(group.key) { mutableStateOf(PriceChartRange.WEEK) }
    var orderBook by remember(group.key) { mutableStateOf<MarketOrderBook?>(null) }
    var history by remember(group.key) { mutableStateOf<MarketPriceHistory?>(null) }
    var loadingBook by remember(group.key) { mutableStateOf(false) }
    var loadingHistory by remember(group.key) { mutableStateOf(false) }
    var bookInFlight by remember(group.key) { mutableStateOf(false) }
    var historyInFlight by remember(group.key) { mutableStateOf(false) }
    var bookError by remember(group.key) { mutableStateOf<String?>(null) }
    var historyError by remember(group.key) { mutableStateOf<String?>(null) }
    var flashId by remember(group.key) { mutableStateOf(0) }
    LaunchedEffect(flashId) {
        if (flashId != 0) {
            delay(300L)
            flashId = 0
        }
    }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val appId = group.items.firstOrNull()?.appId ?: 0
    val quantity = group.items.sumOf { it.amount.toLong() }
    val invalid = price.isNotBlank() && (parsed == null || quote == null)
    val referenceItem = group.items.firstOrNull()
    val referencePriceState = referenceItem?.let { store.inventoryPrices[it.priceKey] }
    DisposableEffect(referenceItem?.priceKey) {
        if (referenceItem != null) store.watchInventoryPrice(referenceItem)
        onDispose { if (referenceItem != null) store.unwatchInventoryPrice(referenceItem) }
    }

    suspend fun loadBook(showSpinner: Boolean, syncReference: Boolean = false): Boolean? {
        if (bookInFlight) return null
        bookInFlight = true
        if (showSpinner) loadingBook = true
        return try {
            val result = store.fetchOrderBook(appId, group.marketHashName)
            currentCoroutineContext().ensureActive()
            if (account == null || store.currentAccount?.key != account.key) return false
            orderBook = result
            bookError = null
            val floor = SellPriceCheck.floor(result, currencyId, SystemClock.elapsedRealtime())
            onFloor(floor)
            if (syncReference && referenceItem != null) {
                floor.cents?.let {
                    store.updateInventoryPriceFromOrderBook(referenceItem, it, currencyId)
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (orderBook == null) {
                bookError = e.message ?: "行情加载失败"
            }
            false
        } finally {
            bookInFlight = false
            if (showSpinner) loadingBook = false
        }
    }

    suspend fun loadHistory(showSpinner: Boolean): Boolean? {
        if (historyInFlight) return null
        historyInFlight = true
        if (showSpinner) loadingHistory = true
        return try {
            val result = store.fetchPriceHistory(appId, group.marketHashName)
            history = result
            historyError = null
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (history == null) {
                historyError = e.message ?: "价格历史加载失败"
            }
            false
        } finally {
            historyInFlight = false
            if (showSpinner) loadingHistory = false
        }
    }

    LaunchedEffect(expanded, group.key, lifecycleOwner, account?.key) {
        if (!expanded) return@LaunchedEffect
        var referenceSynced = false
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var failures = 0
            while (true) {
                val shouldSync = !referenceSynced
                val ok = loadBook(
                    showSpinner = orderBook == null && bookError == null,
                    syncReference = shouldSync
                )
                if (ok == true) {
                    referenceSynced = true
                    failures = 0
                } else if (ok == false) {
                    failures = (failures + 1).coerceAtMost(4)
                }
                val waitMs = if (failures == 0) {
                    5_000L
                } else {
                    minOf(5_000L * (1L shl (failures - 1).coerceAtMost(3)), 30_000L)
                }
                delay(waitMs)
            }
        }
    }
    LaunchedEffect(expanded, group.key, account?.key) {
        if (!expanded) return@LaunchedEffect
        if (history == null && !historyInFlight) {
            loadHistory(showSpinner = true)
        }
    }

    Box(Modifier.fillMaxWidth()) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConfirmationIcon(
                    url = group.iconUrl,
                    type = 3,
                    size = SellCardIconSize,
                    zoom = SellCardIconZoom
                )
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = if (queryOnly && variants.size > 1) 32.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            group.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SgColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!queryOnly) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "×$quantity",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = SgColors.Primary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val netText = quote?.let {
                            MarketParser.formatMoney(it.sellerCents, currencyId)
                        } ?: "--"
                        Text(
                            "到手：$netText",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (quote != null) SgColors.Primary else SgColors.TextSecondary,
                            maxLines = 1,
                            modifier = Modifier
                                .weight(1f)
                                .basicMarquee()
                        )
                        Spacer(Modifier.width(6.dp))
                        CompactPriceField(
                            value = price,
                            onValueChange = onPriceChange,
                            onCommit = onPriceCommit,
                            editable = editable,
                            highlighted = flashId != 0,
                            invalid = invalid
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(1.dp)
            ) {
                drawLine(
                    color = SgColors.OutlineSoft,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                        0f
                    )
                )
            }
            val referenceText = when {
                referenceItem == null || !referenceItem.canFetchPrice -> "—"
                referencePriceState?.price != null -> referencePriceState.price
                referencePriceState?.failed == true -> "—"
                else -> "···"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptic()
                        expanded = !expanded
                    }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "参考价：$referenceText",
                    style = MaterialTheme.typography.labelMedium,
                    color = SgColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "详细",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SgColors.Primary
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = SgColors.Primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (expanded) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(SgColors.OutlineSoft)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    when {
                        orderBook == null && loadingBook -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = SgColors.Primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        orderBook == null && bookError != null -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                bookError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = SgColors.Danger,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                scope.launch {
                                    loadBook(showSpinner = true, syncReference = true)
                                }
                            }) {
                                Text("重试", color = SgColors.Primary)
                            }
                        }
                        orderBook != null -> OrderBookTable(
                            book = orderBook!!,
                            currencyId = currencyId,
                            editable = editable,
                            onPricePicked = { cents ->
                                onPricePicked(cents)
                                flashId++
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "价格走势",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (range in PriceChartRange.values()) {
                            MarketTabButton(
                                text = range.label,
                                selected = selectedRange == range,
                                onClick = { selectedRange = range }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    when {
                        history == null && loadingHistory -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = SgColors.Primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        history == null && historyError != null -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                historyError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = SgColors.Danger,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { scope.launch { loadHistory(showSpinner = true) } }) {
                                Text("重试", color = SgColors.Primary)
                            }
                        }
                        history != null -> {
                            val data = history!!
                            val points = remember(data, selectedRange) {
                                MarketHistory.pointsForRange(
                                    history = data,
                                    range = selectedRange,
                                    nowSeconds = System.currentTimeMillis() / 1000L
                                )
                            }
                            PriceHistoryChart(
                                points = points,
                                currencyId = currencyId,
                                range = selectedRange
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
        if (queryOnly && variants.size > 1) {
            QualitySelector(
                variants = variants,
                currentHash = group.marketHashName,
                onSelect = onSelectVariant,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 10.dp)
            )
        }
    }
}

@Composable
private fun QualitySelector(
    variants: List<MarketSearchResult>,
    currentHash: String,
    onSelect: (MarketSearchResult) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberLightHaptic()
    var menuOpen by remember { mutableStateOf(false) }
    var selectedEdition by remember { mutableStateOf("") }
    val appId = variants.firstOrNull()?.appId ?: 0
    val isCs2 = appId == 730
    val wearOrder = remember {
        listOf("崭新出厂", "略有磨损", "久经沙场", "破损不堪", "战痕累累")
    }
    val editionOrder = remember {
        listOf("普通", "StatTrak™", "纪念品")
    }
    fun editionOf(variant: MarketSearchResult): String =
        MarketParser.variantEditionLabel(variant.appId, variant.marketHashName, variant.groupLabel)

    val editions = remember(variants, isCs2) {
        val present = variants.map { editionOf(it) }.distinct()
        if (isCs2) editionOrder.filter { it in present } else present
    }
    val wearsByEdition = remember(variants) {
        variants.groupBy { editionOf(it) }.mapValues { (_, list) ->
            list.mapNotNull { MarketParser.variantWearLabel(it.appId, it.marketHashName) }
                .distinct()
                .sortedBy { wearOrder.indexOf(it).let { rank -> if (rank < 0) Int.MAX_VALUE else rank } }
        }
    }
    val currentVariant = variants.firstOrNull { it.marketHashName == currentHash }
    val currentEdition = currentVariant?.let { editionOf(it) }
        ?: editions.firstOrNull().orEmpty()
    val currentWear = currentVariant?.let {
        MarketParser.variantWearLabel(it.appId, it.marketHashName)
    }

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(50),
            color = SgColors.SurfaceHigh.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, SgColors.OutlineSoft),
            shadowElevation = 2.dp,
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(50))
                .clickable {
                    haptic()
                    selectedEdition = currentEdition
                    menuOpen = true
                }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.FilterList,
                    contentDescription = "选择品质",
                    tint = SgColors.TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = SgColors.SurfaceHigh,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, SgColors.OutlineSoft),
            shadowElevation = 8.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.width(240.dp)
        ) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                if (editions.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "品质",
                            modifier = Modifier.width(28.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            editions.forEach { edition ->
                                QualityChip(
                                    text = edition,
                                    selected = edition == selectedEdition,
                                    onClick = {
                                        haptic()
                                        if (edition != selectedEdition) {
                                            val wears = wearsByEdition[edition].orEmpty()
                                            if (wears.isEmpty()) {
                                                val next = variants.firstOrNull { editionOf(it) == edition }
                                                menuOpen = false
                                                if (next != null && next.marketHashName != currentHash) {
                                                    onSelect(next)
                                                }
                                            } else {
                                                selectedEdition = edition
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                val selectedWears = wearsByEdition[selectedEdition].orEmpty()
                if (selectedWears.isNotEmpty()) {
                    if (editions.size > 1) Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "磨损",
                            modifier = Modifier.width(28.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            selectedWears.forEach { wear ->
                                QualityChip(
                                    text = wear,
                                    selected = selectedEdition == currentEdition && wear == currentWear,
                                    onClick = {
                                        haptic()
                                        val next = variants.firstOrNull {
                                            editionOf(it) == selectedEdition &&
                                                MarketParser.variantWearLabel(it.appId, it.marketHashName) == wear
                                        }
                                        menuOpen = false
                                        if (next != null && next.marketHashName != currentHash) {
                                            onSelect(next)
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
}

@Composable
private fun QualityChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) SgColors.Primary.copy(alpha = 0.18f) else SgColors.SurfaceHigher.copy(alpha = 0.78f),
        border = BorderStroke(
            1.dp,
            if (selected) SgColors.Primary.copy(alpha = 0.72f) else SgColors.Outline.copy(alpha = 0.55f)
        )
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) SgColors.Primary else SgColors.TextSecondary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun FloatingMarginCalculator(
    pagePriceText: String,
    fee: MarketFeeStructure?,
    currencyId: Int,
    onClose: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onSizeChanged: (IntSize) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberLightHaptic()
    var buyText by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf(pagePriceText) }
    LaunchedEffect(pagePriceText) {
        priceText = pagePriceText
    }
    val priceCents = remember(priceText, currencyId) {
        MarketParser.parsePriceCents(priceText, currencyId)
    }
    val netCents = remember(priceCents, fee) {
        if (priceCents != null && fee != null) {
            MarketFees.quoteFromBuyerNearest(priceCents, fee)?.sellerCents
        } else {
            null
        }
    }
    val buyValue = buyText.toDoubleOrNull()
    val netValue = netCents?.let { it / 100.0 }
    val valid = buyValue != null && netValue != null && buyValue > 0.0 && netValue > 0.0
    val ratio = if (valid) buyValue / netValue else 0.0
    val discountTint by animateColorAsState(
        targetValue = if (valid) marginDiscountColor(ratio.toFloat()) else SgColors.TextSecondary,
        animationSpec = tween(180),
        label = "marginDiscountColor"
    )
    val dragModifier = Modifier.pointerInput(Unit) {
        detectDragGestures(
            onDragStart = { haptic() },
            onDrag = { change, dragAmount ->
                change.consume()
                onDrag(dragAmount.x, dragAmount.y)
            }
        )
    }
    Surface(
        color = SgColors.SurfaceHigh.copy(alpha = 0.98f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        shadowElevation = 12.dp,
        modifier = modifier
            .width(220.dp)
            .onSizeChanged(onSizeChanged)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .then(dragModifier),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(SgColors.Outline)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .then(dragModifier),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.DragIndicator,
                        contentDescription = null,
                        tint = SgColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        "挂刀计算器",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            haptic()
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭计算器",
                        tint = SgColors.TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalculatorNumberField(
                    label = "购入价",
                    value = buyText,
                    placeholder = "0.00",
                    onValueChange = { buyText = it },
                    modifier = Modifier.weight(1f)
                )
                CalculatorNumberField(
                    label = "售价",
                    value = priceText,
                    placeholder = "0.00",
                    onValueChange = { priceText = it },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(7.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (valid) String.format(Locale.US, "%.3f", ratio) else "--",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = discountTint,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "到手：" + (netCents?.let { MarketParser.formatMoney(it, currencyId) } ?: "--"),
                    style = MaterialTheme.typography.labelMedium,
                    color = SgColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CalculatorNumberField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = SgColors.TextSecondary
        )
        Spacer(Modifier.height(2.dp))
        BasicTextField(
            value = value,
            onValueChange = { raw ->
                val filtered = raw.filter { it.isDigit() || it == '.' }.take(9)
                if (filtered.count { it == '.' } <= 1) onValueChange(filtered)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = SgColors.TextPrimary),
            cursorBrush = SolidColor(SgColors.Primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { innerTextField ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SgColors.Background.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, SgColors.OutlineSoft),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SgColors.TextSecondary.copy(alpha = 0.5f)
                            )
                        }
                        innerTextField()
                    }
                }
            }
        )
    }
}

@Composable
private fun CompactPriceField(
    value: String,
    onValueChange: (String) -> Unit,
    onCommit: () -> Unit,
    editable: Boolean,
    highlighted: Boolean,
    invalid: Boolean,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    val borderColor = when {
        highlighted -> SgColors.Primary
        invalid -> SgColors.Danger
        focused -> SgColors.Primary
        else -> SgColors.OutlineSoft
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SgColors.SurfaceHigh.copy(alpha = 0.6f),
        border = BorderStroke(if (highlighted) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .width(88.dp)
            .height(36.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "售价",
                style = MaterialTheme.typography.labelSmall,
                color = if (invalid) SgColors.Danger else SgColors.TextSecondary,
                maxLines = 1
            )
            BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        enabled = editable,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = SgColors.TextPrimary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        cursorBrush = SolidColor(SgColors.Primary),
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { state ->
                                if (hadFocus && !state.isFocused) onCommit()
                                hadFocus = state.isFocused
                                focused = state.isFocused
                            },
                        decorationBox = { inner ->
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (value.isEmpty()) {
                                    Text(
                                        "0.00",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SgColors.TextSecondary.copy(alpha = 0.5f),
                                        maxLines = 1
                                    )
                                }
                                inner()
                            }
                        }
            )
        }
    }
}

@Composable
private fun MarketTabButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val haptic = rememberLightHaptic()
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (selected) SgColors.Primary.copy(alpha = 0.16f) else SgColors.SurfaceHigh,
        border = BorderStroke(
            1.dp,
            if (selected) SgColors.Primary.copy(alpha = 0.6f) else SgColors.OutlineSoft
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable {
                haptic()
                onClick()
            }
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) SgColors.Primary else SgColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun OrderBookTable(
    book: MarketOrderBook,
    currencyId: Int,
    editable: Boolean,
    onPricePicked: (Long) -> Unit
) {
    val haptic = rememberLightHaptic()
    if (!SellPriceCheck.matchesCurrency(book, currencyId)) {
        Text("行情币种与售价币种不一致，无法填价。", color = SgColors.TextSecondary)
        return
    }
    fun Modifier.pickPrice(level: MarketOrderLevel?): Modifier =
        if (editable && level != null && level.priceCents > 0L) {
            clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "填入售价") {
                haptic()
                onPricePicked(level.priceCents)
            }
        } else this

    val sellOrders = book.sellOrders.take(20)
    val buyOrders = book.buyOrders.take(20)
    val rows = maxOf(sellOrders.size, buyOrders.size)
    if (rows == 0) {
        Text(
            "暂无挂单",
            style = MaterialTheme.typography.labelSmall,
            color = SgColors.TextSecondary,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        return
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SgColors.SurfaceHigh.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "在售",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = SgColors.Danger,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "求购",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = SgColors.Success,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(158.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(rows) { index ->
                    val sell = sellOrders.getOrNull(index)
                    val buy = buyOrders.getOrNull(index)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnimatedOrderValue(
                                text = sell?.let {
                                    MarketParser.formatMoney(it.priceCents, currencyId)
                                } ?: "—",
                                color = if (sell != null) SgColors.Danger else SgColors.TextSecondary.copy(alpha = 0.5f),
                                flashColor = SgColors.Danger,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).pickPrice(sell)
                            )
                            AnimatedOrderValue(
                                text = sell?.quantity?.toString() ?: "",
                                color = OrderQuantityColor,
                                flashColor = OrderQuantityColor,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(44.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnimatedOrderValue(
                                text = buy?.let {
                                    MarketParser.formatMoney(it.priceCents, currencyId)
                                } ?: "—",
                                color = if (buy != null) SgColors.Success else SgColors.TextSecondary.copy(alpha = 0.5f),
                                flashColor = SgColors.Success,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).pickPrice(buy)
                            )
                            AnimatedOrderValue(
                                text = buy?.quantity?.toString() ?: "",
                                color = OrderQuantityColor,
                                flashColor = OrderQuantityColor,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(44.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedOrderValue(
    text: String,
    color: Color,
    flashColor: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal
) {
    val flash = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(text) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        flash.snapTo(1f)
        flash.animateTo(0f, animationSpec = tween(420))
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        fontWeight = fontWeight,
        maxLines = 1,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(flashColor.copy(alpha = 0.16f * flash.value))
            .padding(horizontal = 2.dp, vertical = 1.dp)
    )
}

@Composable
private fun PriceHistoryChart(
    points: List<MarketPricePoint>,
    currencyId: Int,
    range: PriceChartRange
) {
    var touchIndex by remember(points) { mutableStateOf<Int?>(null) }
    if (points.isEmpty()) {
        Text(
            "暂无历史价格数据",
            style = MaterialTheme.typography.labelSmall,
            color = SgColors.TextSecondary,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        return
    }
    val rawMin = points.minOf { it.price }
    val rawMax = points.maxOf { it.price }
    val minPrice = rawMin
    val maxPrice = rawMax
    val priceSpan = (maxPrice - minPrice).takeIf { it > 1e-9 } ?: 1.0
    val activeIndex = touchIndex?.takeIf { it in points.indices }
    val shownPoint = activeIndex?.let { points[it] } ?: points.last()
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    formatHistoryTime(shownPoint.timeSeconds, range),
                    style = MaterialTheme.typography.labelSmall,
                    color = SgColors.TextSecondary
                )
                Text(
                    formatHistoryPrice(shownPoint.price, currencyId) + " · 售出 ${shownPoint.purchases} 件",
                    style = MaterialTheme.typography.labelMedium,
                    color = SgColors.Primary
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SgColors.SurfaceHigh.copy(alpha = 0.4f))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(points, range) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            var tracking = false
                            try {
                                while (true) {
                                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                                    if (change.id != down.id || !change.pressed || change.isConsumed) break
                                    // 越过系统滑动阈值后只判定一次方向，竖滑完全交给外层列表。
                                    if (!tracking) {
                                        val delta = change.position - down.position
                                        when (chartDragHorizontal(delta.x, delta.y, viewConfiguration.touchSlop)) {
                                            null -> continue
                                            false -> break
                                            true -> tracking = true
                                        }
                                    }
                                    touchIndex = nearestPointIndex(change.position.x, size.width, points.size)
                                    change.consume()
                                }
                            } finally {
                                touchIndex = null
                            }
                        }
                    }
            ) {
                val width = size.width
                val height = size.height
                if (width <= 0f || height <= 0f) return@Canvas
                val topPad = 12.dp.toPx()
                val bottomPad = 12.dp.toPx()
                val usable = (height - topPad - bottomPad).coerceAtLeast(1f)
                fun xAt(index: Int): Float =
                    if (points.size <= 1) width / 2f else width * index / (points.size - 1)
                fun yAt(price: Double): Float {
                    val ratio = ((price - minPrice) / priceSpan).toFloat().coerceIn(0f, 1f)
                    return topPad + usable * (1f - ratio)
                }
                for (i in 0..2) {
                    val y = topPad + usable * i / 2f
                    drawLine(
                        color = SgColors.OutlineSoft,
                        start = Offset(0f, y),
                        end = Offset(width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                val path = Path()
                points.forEachIndexed { index, point ->
                    val x = xAt(index)
                    val y = yAt(point.price)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = SgColors.Primary,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                activeIndex?.let { index ->
                    val x = xAt(index)
                    val point = points[index]
                    val y = yAt(point.price)
                    drawLine(
                        color = SgColors.Primary.copy(alpha = 0.45f),
                        start = Offset(x, 0f),
                        end = Offset(x, height),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(
                        color = SgColors.Warning,
                        radius = 4.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
            }
        }
    }
}

internal fun chartDragHorizontal(dx: Float, dy: Float, slop: Float): Boolean? {
    val x = kotlin.math.abs(dx)
    val y = kotlin.math.abs(dy)
    if (maxOf(x, y) <= slop) return null
    return x > y
}

internal fun nearestPointIndex(x: Float, width: Int, count: Int): Int? {
    if (width <= 0 || count <= 0) return null
    if (count == 1) return 0
    val ratio = (x / width.toFloat()).coerceIn(0f, 1f)
    return (ratio * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

private fun formatHistoryPrice(price: Double, currencyId: Int): String {
    val cents = (price * 100.0).roundToInt().toLong()
    return MarketParser.formatMoney(cents, currencyId)
}

private fun formatHistoryTime(seconds: Long, range: PriceChartRange): String {
    val pattern = if (range == PriceChartRange.WEEK || range == PriceChartRange.MONTH) {
        "MM/dd HH:mm"
    } else {
        "yyyy/MM/dd"
    }
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(seconds * 1000L))
}
