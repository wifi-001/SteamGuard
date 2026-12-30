package com.dsh.steamguard

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 应用内静默 DNS/IP 优选（只在进程内起效，不开 VPN、不改系统 DNS/hosts、不挂后台服务）。
 *
 * 流程：并行查询国内 DoH，与系统解析结果一起去重；并行对候选 IP 做短超时 TLS+HTTP 探测，
 * 只保留探测成功的 IP 并按延迟排序，缓存 15 分钟并持久化。
 * 优先使用缓存（过期时先返回旧 IP 并在后台刷新），连接失败时移除该 IP 并重选。
 * 检测到系统已存在 VPN 时直接跳过，避免与其它加速器冲突。
 */
object SteamAcceleration {
    private const val TTL_MS = 15 * 60 * 1000L
    private const val STALE_MS = 24 * 60 * 60 * 1000L
    private const val WAIT_MS = 1_400L
    private const val DOH_OVERALL_MS = 1_000L
    private const val DOH_GRACE_MS = 150L
    private const val PROBE_TIMEOUT_MS = 800
    private const val PROBE_OVERALL_MS = 1_400L
    private const val PROBE_GRACE_MS = 220L
    private const val MAX_CANDIDATES = 8
    private const val PREFS = "steam_guard_accel"
    private const val KEY = "cache_v1"
    private const val FRONT_HOST = "steamcommunity-a.akamaihd.net"
    private val IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    private data class Entry(
        val primary: InetAddress,
        val addresses: List<InetAddress>,
        val expiresAt: Long
    )

    private val cache = ConcurrentHashMap<String, Entry>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val threadIds = AtomicInteger()
    private val refreshExecutor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "steam-accel-refresh-${threadIds.incrementAndGet()}").apply { isDaemon = true }
    }
    private val probeExecutor = Executors.newCachedThreadPool { r ->
        Thread(r, "steam-accel-probe-${threadIds.incrementAndGet()}").apply { isDaemon = true }
    }
    private val waitLock = ReentrantLock()
    private val waitCondition = waitLock.newCondition()
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(700, TimeUnit.MILLISECONDS)
            .readTimeout(1_000, TimeUnit.MILLISECONDS)
            .callTimeout(1_500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        loadCache()
        warmup(listOf(FRONT_HOST))
    }

    fun warmup(hosts: List<String>) {
        if (vpnActive()) return
        hosts.forEach { scheduleRefresh(it) }
    }

    fun isSteamHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "steampowered.com" || h.endsWith(".steampowered.com") ||
            h == "steamcommunity.com" || h.endsWith(".steamcommunity.com") ||
            h == "steamstatic.com" || h.endsWith(".steamstatic.com") ||
            h == "steamcommunity-a.akamaihd.net" || h.endsWith(".steamcommunity-a.akamaihd.net") ||
            h == "steamcdn-a.akamaihd.net" || h.endsWith(".steamcdn-a.akamaihd.net")
    }

    /**
     * 立即返回可用缓存（即使已过期但未超过 STALE_MS，并在后台刷新）；
     * 没有缓存时最多等待 timeoutMs，让首次请求直接用上探测结果，避免先撞上系统 DNS 的坏 IP。
     */
    fun await(hostname: String, timeoutMs: Long = WAIT_MS): List<InetAddress> {
        if (vpnActive() || !isSteamHost(hostname)) return emptyList()
        val now = System.currentTimeMillis()
        val existing = cache[hostname]
        if (existing != null && existing.expiresAt > now - STALE_MS) {
            if (existing.expiresAt <= now) scheduleRefresh(hostname)
            return existing.addresses
        }
        scheduleRefresh(hostname)
        val deadline = now + timeoutMs
        waitLock.lock()
        try {
            while (true) {
                val entry = cache[hostname]
                if (entry != null && entry.expiresAt > System.currentTimeMillis() - STALE_MS) {
                    return entry.addresses
                }
                if (!inFlight.contains(hostname)) break
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0) break
                try {
                    waitCondition.await(remain, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        } finally {
            waitLock.unlock()
        }
        val entry = cache[hostname]
        return if (entry != null && entry.expiresAt > System.currentTimeMillis() - STALE_MS) {
            entry.addresses
        } else {
            emptyList()
        }
    }

    fun reportFailure(hostname: String, ip: String?) {
        if (vpnActive() || ip.isNullOrBlank()) return
        val entry = cache[hostname] ?: return
        if (entry.addresses.none { it.hostAddress == ip }) return
        val remaining = entry.addresses.filter { it.hostAddress != ip }
        if (remaining.isEmpty()) {
            cache.remove(hostname)
        } else {
            cache[hostname] = entry.copy(primary = remaining.first(), addresses = remaining)
        }
        saveCache()
        scheduleRefresh(hostname)
    }

    private fun scheduleRefresh(hostname: String) {
        if (!isSteamHost(hostname)) return
        if (vpnActive()) return
        if (!inFlight.add(hostname)) return
        runCatching {
            refreshExecutor.execute {
                try {
                    refresh(hostname)
                } catch (_: Throwable) {
                    // 静默失败，由 Dns 回退到系统解析
                } finally {
                    inFlight.remove(hostname)
                    notifyWaiters()
                }
            }
        }.onFailure {
            inFlight.remove(hostname)
            notifyWaiters()
        }
    }

    private fun notifyWaiters() {
        waitLock.lock()
        try {
            waitCondition.signalAll()
        } finally {
            waitLock.unlock()
        }
    }

    private fun refresh(hostname: String) {
        val systemFuture = probeExecutor.submit(Callable<List<InetAddress>> {
            runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
        })
        val doh = queryDoh(hostname)
        val system = if (systemFuture.isDone) {
            runCatching { systemFuture.get(50, TimeUnit.MILLISECONDS) }.getOrDefault(emptyList())
        } else {
            systemFuture.cancel(true)
            emptyList()
        }
        val candidates = (doh + system)
            .filter { it is Inet4Address }
            .distinctBy { it.hostAddress }
            .take(MAX_CANDIDATES)
        if (candidates.isEmpty()) return
        val probed = probeAll(hostname, candidates)
        if (probed.isEmpty()) return
        val addresses = probed.map { it.first }.distinctBy { it.hostAddress }
        if (addresses.isEmpty()) return
        cache[hostname] = Entry(
            primary = addresses.first(),
            addresses = addresses,
            expiresAt = System.currentTimeMillis() + TTL_MS
        )
        saveCache()
    }

    private fun queryDoh(hostname: String): List<InetAddress> {
        val endpoints = listOf(
            "https://dns.alidns.com/resolve?name=$hostname&type=A",
            "https://doh.pub/dns-query?name=$hostname&type=A"
        )
        val completion = ExecutorCompletionService<List<InetAddress>>(probeExecutor)
        val futures = endpoints.map { url ->
            completion.submit(Callable {
                runCatching {
                    val request = Request.Builder()
                        .url(url)
                        .header("Accept", "application/dns-json")
                        .build()
                    dohClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) emptyList() else {
                            parseDoh(response.body?.string().orEmpty())
                        }
                    }
                }.getOrDefault(emptyList())
            })
        }
        val deadline = System.currentTimeMillis() + DOH_OVERALL_MS
        var pending = futures.size
        var firstSuccessAt = 0L
        val out = LinkedHashMap<String, InetAddress>()
        while (pending > 0) {
            val now = System.currentTimeMillis()
            val limit = if (firstSuccessAt > 0L) {
                minOf(deadline, firstSuccessAt + DOH_GRACE_MS)
            } else {
                deadline
            }
            val remain = limit - now
            if (remain <= 0) break
            val future = completion.poll(remain, TimeUnit.MILLISECONDS) ?: break
            pending--
            val result = runCatching { future.get() }.getOrDefault(emptyList())
            if (result.isNotEmpty()) {
                for (address in result) out.putIfAbsent(address.hostAddress, address)
                if (firstSuccessAt == 0L) firstSuccessAt = now
            }
        }
        futures.forEach { if (!it.isDone) it.cancel(true) }
        return out.values.toList()
    }

    private fun parseDoh(body: String): List<InetAddress> {
        if (body.isBlank()) return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val answers = root.optJSONArray("Answer") ?: return emptyList()
        val out = ArrayList<InetAddress>()
        for (i in 0 until answers.length()) {
            val answer = answers.optJSONObject(i) ?: continue
            if (answer.optInt("type") != 1) continue
            val data = answer.optString("data").trim()
            if (!IPV4.matches(data)) continue
            runCatching { out.add(InetAddress.getByName(data)) }
        }
        return out.distinctBy { it.hostAddress }
    }

    private fun probeAll(
        hostname: String,
        candidates: List<InetAddress>
    ): List<Pair<InetAddress, Long>> {
        val completion = ExecutorCompletionService<Pair<InetAddress, Long?>>(probeExecutor)
        val futures = candidates.map { address ->
            completion.submit(Callable { address to probe(hostname, address) })
        }
        val deadline = System.currentTimeMillis() + PROBE_OVERALL_MS
        var pending = futures.size
        var firstSuccessAt = 0L
        val successes = ArrayList<Pair<InetAddress, Long>>()
        while (pending > 0) {
            val now = System.currentTimeMillis()
            val limit = if (firstSuccessAt > 0L) {
                minOf(deadline, firstSuccessAt + PROBE_GRACE_MS)
            } else {
                deadline
            }
            val remain = limit - now
            if (remain <= 0) break
            val future = completion.poll(remain, TimeUnit.MILLISECONDS) ?: break
            pending--
            val pair = runCatching { future.get() }.getOrNull() ?: continue
            val elapsed = pair.second
            if (elapsed != null) {
                successes.add(pair.first to elapsed)
                if (firstSuccessAt == 0L) firstSuccessAt = now
            }
        }
        futures.forEach { if (!it.isDone) it.cancel(true) }
        successes.sortBy { it.second }
        return successes
    }

    private fun probe(hostname: String, address: InetAddress): Long? {
        val start = System.nanoTime()
        return try {
            val raw = Socket()
            try {
                raw.connect(InetSocketAddress(address, 443), PROBE_TIMEOUT_MS)
                raw.soTimeout = PROBE_TIMEOUT_MS
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val ssl = factory.createSocket(raw, hostname, 443, true) as SSLSocket
                try {
                    ssl.soTimeout = PROBE_TIMEOUT_MS
                    val params = ssl.sslParameters
                    params.serverNames = listOf(SNIHostName(hostname))
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    ssl.sslParameters = params
                    ssl.startHandshake()
                    val hostHeader = if (hostname == FRONT_HOST) "steamcommunity.com" else hostname
                    val request =
                        "GET / HTTP/1.1\r\nHost: $hostHeader\r\nUser-Agent: SteamGuard\r\nConnection: close\r\n\r\n"
                    ssl.outputStream.write(request.toByteArray(Charsets.US_ASCII))
                    ssl.outputStream.flush()
                    val input = ssl.inputStream
                    val line = StringBuilder()
                    var count = 0
                    while (count < 128) {
                        val b = input.read()
                        if (b == -1 || b == '\n'.code) break
                        if (b != '\r'.code) line.append(b.toChar())
                        count++
                    }
                    if (line.startsWith("HTTP/")) {
                        (System.nanoTime() - start) / 1_000_000L
                    } else {
                        null
                    }
                } finally {
                    runCatching { ssl.close() }
                }
            } finally {
                runCatching { raw.close() }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun vpnActive(): Boolean {
        val context = appContext ?: return false
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
    }

    private fun loadCache() {
        val context = appContext ?: return
        val raw = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val host = obj.optString("host").lowercase()
                if (!isSteamHost(host)) continue
                val ips = obj.optJSONArray("addresses") ?: continue
                val addresses = ArrayList<InetAddress>()
                for (j in 0 until ips.length()) {
                    val ip = ips.optString(j).trim()
                    if (!IPV4.matches(ip)) continue
                    runCatching { addresses.add(InetAddress.getByName(ip)) }
                }
                val distinct = addresses.distinctBy { it.hostAddress }
                if (distinct.isNotEmpty()) {
                    cache[host] = Entry(
                        primary = distinct.first(),
                        addresses = distinct,
                        expiresAt = obj.optLong("expiresAt")
                    )
                }
            }
        }
    }

    @Synchronized
    private fun saveCache() {
        val context = appContext ?: return
        runCatching {
            val array = JSONArray()
            for ((host, entry) in cache) {
                val ips = JSONArray()
                entry.addresses.forEach { ips.put(it.hostAddress) }
                array.put(
                    JSONObject()
                        .put("host", host)
                        .put("addresses", ips)
                        .put("expiresAt", entry.expiresAt)
                )
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY, array.toString())
                .apply()
        }
    }
}

class SteamDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (!SteamAcceleration.isSteamHost(hostname)) return Dns.SYSTEM.lookup(hostname)
        val ready = SteamAcceleration.await(hostname)
        if (ready.isNotEmpty()) return ready
        return Dns.SYSTEM.lookup(hostname)
    }
}
