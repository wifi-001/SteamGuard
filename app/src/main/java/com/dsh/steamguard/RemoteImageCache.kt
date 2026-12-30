package com.dsh.steamguard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 远程图片（确认页图标）缓存：内存 LruCache 按字节数限制，磁盘缓存留在 App 私有 cacheDir。
 * 文件 mtime 记录最近一次被使用的时间；超过 3 天未访问的文件在启动和后续使用时自动删除。
 */
object RemoteImageCache {
    private const val DIR_NAME = "confirmation_icons"
    private const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000
    private const val CLEANUP_INTERVAL_MS = 6L * 60 * 60 * 1000
    private const val TOUCH_THROTTLE_MS = 10L * 60 * 1000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val memory = object : LruCache<String, Bitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }
    private val lastTouch = ConcurrentHashMap<String, Long>()

    @Volatile
    private var lastCleanupAt = 0L

    /** 同步读取内存缓存，供 Compose 首帧直接显示，避免切换页面时闪占位图。 */
    fun cached(url: String): Bitmap? = memory.get(url)

    suspend fun load(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank() || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            return@withContext null
        }
        val app = context.applicationContext
        val dir = File(app.cacheDir, DIR_NAME)
        val file = File(dir, sha1(url) + ".img")
        memory.get(url)?.let { cached ->
            touch(url, file, throttled = true)
            return@withContext cached
        }
        if (file.exists()) {
            val cached = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            if (cached != null) {
                touch(url, file, throttled = false)
                memory.put(url, cached)
                maybeCleanup(app)
                return@withContext cached
            }
            runCatching { file.delete() }
        }
        val bytes = runCatching {
            SteamHttp.getBytes(url, mapOf("User-Agent" to USER_AGENT))
        }.getOrNull()
        if (bytes != null) {
            val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
            if (bitmap != null) {
                memory.put(url, bitmap)
                runCatching {
                    dir.mkdirs()
                    val tmp = File(dir, file.name + ".tmp")
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(file)) {
                        file.writeBytes(bytes)
                        tmp.delete()
                    }
                    file.setLastModified(System.currentTimeMillis())
                }
                maybeCleanup(app)
                return@withContext bitmap
            }
        }
        maybeCleanup(app)
        null
    }

    /** App 启动时调用，清理超过 3 天没有被用过的图标文件。 */
    @Synchronized
    fun cleanupExpired(context: Context) {
        val dir = File(context.applicationContext.cacheDir, DIR_NAME)
        val now = System.currentTimeMillis()
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && now - f.lastModified() > MAX_AGE_MS) f.delete()
            }
        }
        lastCleanupAt = now
    }

    private fun maybeCleanup(app: Context) {
        val now = System.currentTimeMillis()
        if (now - lastCleanupAt >= CLEANUP_INTERVAL_MS) {
            cleanupExpired(app)
        }
    }

    private fun touch(url: String, file: File, throttled: Boolean) {
        val now = System.currentTimeMillis()
        if (throttled) {
            val prev = lastTouch[url] ?: 0L
            if (now - prev < TOUCH_THROTTLE_MS) return
        }
        lastTouch[url] = now
        if (file.exists()) runCatching { file.setLastModified(now) }
    }

    private fun sha1(input: String): String =
        MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
