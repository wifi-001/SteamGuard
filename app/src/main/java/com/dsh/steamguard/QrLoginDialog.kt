package com.dsh.steamguard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrLoginDialog(store: GuardStore, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    QrLoginScreen(store = store, onDismiss = onDismiss)
}

@Composable
private fun QrLoginScreen(store: GuardStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = rememberLightHaptic()
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var challenge by remember { mutableStateOf<QrChallenge?>(null) }
    var info by remember { mutableStateOf<PendingLogin?>(null) }
    var infoLoading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var rememberDevice by remember { mutableStateOf(true) }
    val accepting = remember { AtomicBoolean(true) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun handleRaw(raw: String) {
        val parsed = QrChallengeParser.parse(raw)
        if (parsed == null) {
            scanError = "不是 Steam 登录二维码"
            accepting.set(true)
            return
        }
        haptic()
        scanError = null
        rememberDevice = true
        challenge = parsed
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            accepting.set(false)
            scope.launch {
                val text = withContext(Dispatchers.IO) { decodeQrFromUri(context, uri) }
                if (text != null) {
                    handleRaw(text)
                } else {
                    scanError = "未识别到二维码"
                    accepting.set(true)
                }
            }
        }
    }
    val pickFromGallery = {
        haptic()
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    DisposableEffect(hasPermission, previewView, lifecycleOwner) {
        if (!hasPermission) {
            onDispose { }
        } else {
            val executor = Executors.newSingleThreadExecutor()
            val future = ProcessCameraProvider.getInstance(context)
            var provider: ProcessCameraProvider? = null
            val listener = Runnable {
                try {
                    val p = future.get()
                    provider = p
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { proxy ->
                        if (!accepting.get()) {
                            proxy.close()
                            return@setAnalyzer
                        }
                        val text = decodeQr(proxy)
                        if (text != null && accepting.compareAndSet(true, false)) {
                            mainHandler.post { handleRaw(text) }
                        }
                    }
                    p.unbindAll()
                    p.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                } catch (e: Exception) {
                    mainHandler.post { cameraError = "无法打开相机" }
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
            onDispose {
                runCatching { provider?.unbindAll() }
                runCatching { future.cancel(true) }
                executor.shutdown()
            }
        }
    }

    LaunchedEffect(challenge) {
        val ch = challenge ?: return@LaunchedEffect
        infoLoading = true
        info = null
        info = store.fetchLoginSessionInfo(ch.clientId)
        infoLoading = false
    }

    fun submit(approve: Boolean) {
        val ch = challenge ?: return
        if (busy) return
        busy = true
        scope.launch {
            val err = store.approveLogin(ch.version, ch.clientId, approve, rememberDevice)
            busy = false
            if (err == null) {
                onDismiss()
            } else {
                scanError = err
                challenge = null
                info = null
                accepting.set(true)
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // 全屏页面覆盖在主界面之上，拦截空白处触摸，避免点到下层页面。
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() }
                    }
                }
            },
        color = SgColors.Background
    ) {
        Box(Modifier.fillMaxSize()) {
            if (hasPermission) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(SgColors.Background.copy(alpha = 0.72f))
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = SgColors.TextPrimary
                        )
                    }
                    Text(
                        "扫码登录",
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.TextPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(240.dp)
                        .border(
                            width = 2.dp,
                            color = SgColors.Primary,
                            shape = RoundedCornerShape(24.dp)
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(SgColors.Background.copy(alpha = 0.72f))
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = scanError
                            ?: cameraError
                            ?: "扫描 Steam 登录二维码",
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            scanError != null || cameraError != null -> SgColors.Warning
                            else -> SgColors.TextSecondary
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { pickFromGallery() },
                        modifier = Modifier.height(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        border = BorderStroke(1.dp, SgColors.Outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = SgColors.TextPrimary
                        )
                    ) {
                        Icon(
                            Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("从相册选择")
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = SgColors.TextSecondary,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "需要相机权限",
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.TextPrimary
                    )
                    scanError?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = SgColors.Warning
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            haptic()
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SgColors.Primary,
                            contentColor = SgColors.Background
                        )
                    ) {
                        Text("允许")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { pickFromGallery() },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SgColors.Outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = SgColors.TextPrimary
                        )
                    ) {
                        Icon(
                            Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("从相册选择")
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onDismiss) {
                        Text("关闭", color = SgColors.TextSecondary)
                    }
                }
            }

            val ch = challenge
            if (ch != null) {
                AlertDialog(
                    onDismissRequest = {
                        if (!busy) {
                            challenge = null
                            info = null
                            accepting.set(true)
                        }
                    },
                    containerColor = SgColors.SurfaceHigh,
                    title = { Text("Steam 登录确认", color = SgColors.TextPrimary) },
                    text = {
                        Column {
                            store.currentAccount?.let { acc ->
                                Text(
                                    acc.accountName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SgColors.TextSecondary
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            Text(
                                deviceSummary(info),
                                style = MaterialTheme.typography.bodyMedium,
                                color = SgColors.TextPrimary
                            )
                            if (infoLoading) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "正在获取设备信息…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SgColors.TextSecondary
                                )
                            }
                            if (info?.locationMismatch == true || info?.highUsage == true) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (info?.locationMismatch == true) {
                                        "位置与常用位置不同"
                                    } else {
                                        "该账号近期登录较频繁"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SgColors.Warning
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OptionCheckbox(
                                    checked = rememberDevice,
                                    onCheckedChange = {
                                        haptic()
                                        rememberDevice = it
                                    },
                                    enabled = !busy
                                )
                                Text(
                                    "在此设备上记住登录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SgColors.TextPrimary
                                )
                            }
                            if (busy) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "正在提交…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SgColors.TextSecondary
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                haptic()
                                submit(true)
                            }
                        ) {
                            Text("批准", color = if (busy) SgColors.TextSecondary else SgColors.Primary)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                haptic()
                                submit(false)
                            }
                        ) {
                            Text("拒绝", color = if (busy) SgColors.TextSecondary else SgColors.Danger)
                        }
                    }
                )
            }
        }
    }
}

private fun deviceSummary(info: PendingLogin?): String {
    val parts = buildList {
        info?.deviceName?.takeIf { it.isNotBlank() }?.let { add(it) }
        info?.location?.takeIf { it.isNotBlank() }?.let { add(it) }
        info?.ip?.takeIf { it.isNotBlank() }?.let { add("IP $it") }
    }
    return if (parts.isEmpty()) "未知设备" else parts.joinToString(" · ")
}

private fun decodeQr(proxy: ImageProxy): String? {
    try {
        val image = proxy.image ?: return null
        val plane = image.planes[0]
        val stride = plane.rowStride
        val height = image.height
        val bytes = ByteArray(stride * height)
        val buffer = plane.buffer.duplicate()
        buffer.position(0)
        val n = minOf(buffer.remaining(), bytes.size)
        buffer.get(bytes, 0, n)
        val source = PlanarYUVLuminanceSource(
            bytes,
            stride,
            height,
            0,
            0,
            image.width,
            height,
            false
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
                )
            )
        }
        return reader.decodeWithState(bitmap)?.text
    } catch (e: Exception) {
        return null
    } finally {
        proxy.close()
    }
}

private fun decodeQrFromUri(context: Context, uri: Uri): String? {
    return try {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sampleSize > 2000) sampleSize *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        val oriented = applyExifOrientation(context, uri, bitmap)
        val width = oriented.width
        val height = oriented.height
        val pixels = IntArray(width * height)
        oriented.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
                )
            )
        }
        reader.decodeWithState(binary)?.text
    } catch (e: Exception) {
        null
    }
}

private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}
