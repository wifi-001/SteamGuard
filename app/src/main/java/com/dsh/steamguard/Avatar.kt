package com.dsh.steamguard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** 从 Steam 社区公开资料 XML 中解析头像地址，优先取 avatarFull。 */
fun parseSteamAvatarUrl(xml: String): String? {
    val patterns = listOf(
        Regex("""<avatarFull>\s*<!\[CDATA\[(.*?)]]>\s*</avatarFull>""", RegexOption.DOT_MATCHES_ALL),
        Regex("""<avatarFull>\s*(https?://[^<\s]+)\s*</avatarFull>"""),
        Regex("""<avatarMedium>\s*<!\[CDATA\[(.*?)]]>\s*</avatarMedium>""", RegexOption.DOT_MATCHES_ALL),
        Regex("""<avatarMedium>\s*(https?://[^<\s]+)\s*</avatarMedium>"""),
        Regex("""<avatar>\s*<!\[CDATA\[(.*?)]]>\s*</avatar>""", RegexOption.DOT_MATCHES_ALL)
    )
    for (pattern in patterns) {
        val url = pattern.find(xml)?.groupValues?.getOrNull(1)?.trim()
        if (!url.isNullOrEmpty() && url.startsWith("http")) return url
    }
    return null
}

/** 头像地址与图片的内存/磁盘缓存，只写入 App 私有目录。 */
object SteamAvatars {
    private const val PREFS_NAME = "steam_guard_avatar_urls"
    private const val KEY_PREFIX = "url_"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val urlCache = ConcurrentHashMap<String, String>()
    private val bitmapCache = LruCache<String, Bitmap>(32)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun resolveUrl(context: Context, steamId: String): String? = withContext(Dispatchers.IO) {
        if (steamId.isBlank()) return@withContext null
        urlCache[steamId]?.let { return@withContext it }
        val p = prefs(context)
        p.getString(KEY_PREFIX + steamId, null)?.takeIf { it.isNotBlank() }?.let {
            urlCache[steamId] = it
            return@withContext it
        }
        val fetched = runCatching {
            val response = SteamHttp.raw(
                "https://steamcommunity.com/profiles/$steamId/?xml=1",
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept" to "text/xml,application/xml,*/*"
                )
            )
            if (response.code !in 200..299) return@runCatching null
            parseSteamAvatarUrl(String(response.body, Charsets.UTF_8))
        }.getOrNull()
        if (fetched != null) {
            urlCache[steamId] = fetched
            p.edit().putString(KEY_PREFIX + steamId, fetched).apply()
        }
        fetched
    }

    suspend fun loadBitmap(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        bitmapCache.get(url)?.let { return@withContext it }
        val dir = File(context.applicationContext.cacheDir, "steam_avatars").apply { mkdirs() }
        val file = File(dir, sha1(url) + ".img")
        val cached = if (file.exists()) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        } else {
            null
        }
        if (cached != null) {
            bitmapCache.put(url, cached)
            return@withContext cached
        }
        val bitmap = runCatching {
            val response = SteamHttp.raw(
                url,
                headers = mapOf("User-Agent" to USER_AGENT)
            )
            if (response.code !in 200..299) return@runCatching null
            BitmapFactory.decodeByteArray(response.body, 0, response.body.size)
        }.getOrNull()
        if (bitmap != null) {
            bitmapCache.put(url, bitmap)
            runCatching {
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        }
        bitmap
    }

    private fun sha1(input: String): String =
        MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
}

/** Steam 正方形头像：圆角外观 + 暗蓝渐变细边框，并可显示在线状态圆点。 */
@Composable
fun SteamAvatar(
    account: Account?,
    size: Dp,
    statusColor: Color? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    loadRemote: Boolean = true
) {
    val context = LocalContext.current
    val steamId = if (loadRemote) account?.steamId.orEmpty() else ""
    var image by remember(steamId) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(steamId) {
        image = null
        if (steamId.isBlank()) return@LaunchedEffect
        val url = SteamAvatars.resolveUrl(context, steamId) ?: return@LaunchedEffect
        val bitmap = SteamAvatars.loadBitmap(context, url) ?: return@LaunchedEffect
        image = bitmap.asImageBitmap()
    }

    val outerShape = RoundedCornerShape(size * 0.22f)
    val innerShape = RoundedCornerShape(size * 0.16f)
    val clickable = if (onClick != null) {
        Modifier.clip(outerShape).clickable(onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .then(clickable),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF8BD3FF),
                            Color(0xFF3B86B5),
                            Color(0xFF1D3E56)
                        )
                    ),
                    shape = outerShape
                )
                .padding(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(innerShape)
                    .background(SgColors.SurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                val loaded = image
                when {
                    loaded != null -> Image(
                        bitmap = loaded,
                        contentDescription = "Steam 头像",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    account != null -> Text(
                        text = account.initial,
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.Primary,
                        fontWeight = FontWeight.Bold
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = "多账号管理",
                        tint = SgColors.Primary,
                        modifier = Modifier.size(size * 0.5f)
                    )
                }
            }
        }
        if (statusColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.28f)
                    .clip(CircleShape)
                    .background(SgColors.Background)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
        }
    }
}
