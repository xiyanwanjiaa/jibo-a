package com.haodaer.cinema.a

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * 极播A 在线更新（照极播I/直播形态）：启动静默查
 * github.com/xiyanwanjiaa/jibo-a Releases（releases.atom，
 * 官方直连优先、镜像兜底）。仓/Release 还没有时查不到明说不崩。
 * 有新版弹窗（下载更新/稍后/忽略此版本）；下载全速显进度与速度；
 * 下完校验包名/版本/签名/CRC 才弹系统安装，不静默强装。
 * 附件名 jibo-a-v{版本}.apk，tag 形态 v0.1.3。
 */
object UpdateCheck {
    const val REPO_URL = "https://github.com/xiyanwanjiaa/jibo-a"
    // 查更新多路并行竞速（印证逻辑不动）；已确认死的 ghfast/imciel/gitmirror
    // 三渠道清掉不白等超时。下载分层见 apkUrlTiers：国内镜像优先、国外兜底。
    private val FEED_URLS = listOf(
        "$REPO_URL/releases.atom",
        "https://gh-proxy.com/$REPO_URL/releases.atom",
        "https://fastgit.cc/$REPO_URL/releases.atom",
        "https://tvv.tw/$REPO_URL/releases.atom",
        "https://github.ednovas.xyz/$REPO_URL/releases.atom",
        "https://xsadwsd.kdns.fr/$REPO_URL/releases.atom"
    )
    private const val PREF = "jibo_a_update"
    private const val KEY_IGNORED = "ignored_tag"
    private const val MAX_APK_BYTES = 200L * 1024 * 1024
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private val downloading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val cancelRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    /** 最近一次下载失败的人话原因（存储不足/取消/校验不过），界面明说不含糊。 */
    @Volatile var lastFailureNote: String = ""
        private set

    // 在途下载连接登记：真取消时立即断连打断卡 read，不等读超时
    private val activeDownloadConns = java.util.Collections.synchronizedSet(
        mutableSetOf<HttpURLConnection>())

    /** 取消正在进行的更新下载：置标志+断开在途连接，已下分片/.part
     *  保留，下次续传。忽略此版本与稍后都走这里，不绑死。 */
    fun cancelDownload() {
        cancelRequested.set(true)
        synchronized(activeDownloadConns) { activeDownloadConns.toList() }
            .forEach { runCatching { it.disconnect() } }
    }

    enum class CheckFailKind { NETWORK, HTTP, PARSE, NO_RELEASE }

    fun currentVersion(ctx: Context): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
    }.getOrNull() ?: "0"

    fun segments(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V").split('.')
            .map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }

    fun isNewer(remote: String, local: String): Boolean {
        val r = segments(remote); val l = segments(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }; val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    fun ignoredTag(ctx: Context): String? =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_IGNORED, null)

    fun setIgnoredTag(ctx: Context, tag: String): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_IGNORED, tag).commit()

    /** atom 里版本号最大的发布条目 tag；无条目返回 null。 */
    fun parseLatest(atom: String): String? {
        var best: String? = null
        var pos = 0; var scanned = 0
        while (scanned < 20) {
            val entryStart = atom.indexOf("<entry>", pos)
            if (entryStart < 0) break
            scanned++
            val nextEntry = atom.indexOf("<entry>", entryStart + 7)
            val entry = atom.substring(entryStart, if (nextEntry >= 0) nextEntry else atom.length)
            pos = entryStart + 7
            val tagAt = entry.indexOf("/releases/tag/")
            if (tagAt < 0) continue
            val tagStart = tagAt + "/releases/tag/".length
            val tagEnd = entry.indexOf('"', tagStart)
            if (tagEnd <= tagStart) continue
            val tag = entry.substring(tagStart, tagEnd).trim()
            if (!tag.matches(Regex("^v?\\d{1,3}(\\.\\d{1,3}){1,3}$"))) continue
            if (best == null || isNewer(tag, best!!)) best = tag
        }
        return best
    }

    private data class RouteOutcome(
        val tag: String?, val official: Boolean, val fail: CheckFailKind?
    )

    /** 单路拉取：连接4秒/读5秒/整路6秒截止，超时断开判本路失败。 */
    private fun fetchRoute(
        feed: String, current: String,
        activeConns: MutableSet<HttpURLConnection>
    ): RouteOutcome {
        val official = feed.startsWith("https://github.com/")
        var conn: HttpURLConnection? = null
        try {
            conn = URL(feed).openConnection() as HttpURLConnection
            activeConns.add(conn)
            conn.connectTimeout = 4000; conn.readTimeout = 5000
            val routeDeadline = System.currentTimeMillis() + 6_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "JiboA-UpdateCheck")
            val code = conn.responseCode
            if (code == 404) return RouteOutcome(null, official, CheckFailKind.NO_RELEASE)
            if (code !in 200..299) return RouteOutcome(null, official, CheckFailKind.HTTP)
            val text = conn.inputStream.use { input ->
                val buf = ByteArray(256 * 1024); var total = 0
                while (total < buf.size) {
                    val remain = routeDeadline - System.currentTimeMillis()
                    if (remain <= 0) break
                    conn.readTimeout = remain.coerceIn(1000, 5000).toInt()
                    val n = input.read(buf, total, buf.size - total)
                    if (n < 0) break; total += n
                }
                String(buf, 0, total, Charsets.UTF_8)
            }
            val tag = parseLatest(text)
                ?: return RouteOutcome(null, official, CheckFailKind.PARSE)
            // 版本段离谱不采信，防镜像投毒假高版锁死真更新
            val seg = segments(tag); val cur = segments(current)
            if (seg.any { it !in 0..999 } ||
                (seg.firstOrNull() ?: 0) > (cur.firstOrNull() ?: 0) + 1
            ) {
                DiagLog.log("更新", "一路版本 $tag 离谱不采信")
                return RouteOutcome(null, official, CheckFailKind.PARSE)
            }
            DiagLog.log("更新", "查到最新 $tag${if (official) "（官方）" else "（镜像）"}")
            return RouteOutcome(tag, official, null)
        } catch (e: Exception) {
            DiagLog.log("更新", "检查一路失败 ${e.javaClass.simpleName}")
            return RouteOutcome(null, official, CheckFailKind.NETWORK)
        } finally {
            conn?.let { activeConns.remove(it) }
            runCatching { conn?.disconnect() }
        }
    }

    /**
     * 后台线程调用。9路并行竞速：官方到即停；两路印证（同新版，
     * 或两路都报新版取最低为共同下限，或两路同报已是最新）即停，
     * 不再串行挨个等。整体8秒截止。onLatest(tag) 查到最新版；
     * onFail(文案, 分类) 失败明说。自动检查调用方可静默只记日志。
     */
    fun check(ctx: Context, onLatest: (String) -> Unit, onFail: (String, CheckFailKind) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            onFail("正在检查更新，稍等一下", CheckFailKind.NETWORK); return
        }
        val t0 = System.currentTimeMillis()
        val activeConns = java.util.Collections.synchronizedSet(
            mutableSetOf<HttpURLConnection>())
        val executor = java.util.concurrent.Executors.newFixedThreadPool(FEED_URLS.size)
        try {
            val current = currentVersion(ctx)
            val completion = java.util.concurrent.ExecutorCompletionService<RouteOutcome>(executor)
            FEED_URLS.forEach { feed ->
                completion.submit(java.util.concurrent.Callable {
                    fetchRoute(feed, current, activeConns)
                })
            }
            val results = mutableListOf<Pair<String, Boolean>>() // tag, 是否官方
            var sawHttp = false; var sawParse = false; var saw404 = false
            var accepted: String? = null
            var remaining = FEED_URLS.size
            val overallDeadline = t0 + 8_000
            while (remaining > 0 && accepted == null) {
                val waitMs = overallDeadline - System.currentTimeMillis()
                if (waitMs <= 0) break
                val future = completion.poll(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    ?: break
                remaining--
                val outcome = runCatching { future.get() }.getOrNull() ?: continue
                if (outcome.tag == null) {
                    when (outcome.fail) {
                        CheckFailKind.HTTP -> sawHttp = true
                        CheckFailKind.PARSE -> sawParse = true
                        CheckFailKind.NO_RELEASE -> saw404 = true
                        else -> {}
                    }
                    continue
                }
                results.add(outcome.tag to outcome.official)
                val newer = results.filter { isNewer(it.first, current) }
                accepted = when {
                    // 官方是真相源，到即停
                    outcome.official -> outcome.tag
                    // 两路同报同一新版，印证即停
                    newer.groupBy { it.first }.entries
                        .filter { it.value.size >= 2 }
                        .maxByOrNull { segments(it.key).joinToString(".") { seg -> seg.toString().padStart(6, '0') } }
                        ?.key != null ->
                        newer.groupBy { it.first }.entries
                            .filter { it.value.size >= 2 }
                            .maxByOrNull { segments(it.key).joinToString(".") { seg -> seg.toString().padStart(6, '0') } }
                            ?.key
                    // 两路都报新版（一新一陈旧）：最低tag是共同印证下限，停
                    newer.size >= 2 -> newer.minByOrNull {
                        segments(it.first).joinToString(".") { seg -> seg.toString().padStart(6, '0') }
                    }?.first
                    // 两路同报同一非新版：已是最新，停
                    newer.isEmpty() && results.groupBy { it.first }
                        .any { it.value.size >= 2 } ->
                        results.groupBy { it.first }.entries
                            .filter { it.value.size >= 2 }
                            .maxByOrNull { segments(it.key).joinToString(".") { seg -> seg.toString().padStart(6, '0') } }
                            ?.key
                    else -> null
                }
            }
            DiagLog.log(
                "更新",
                "并行竞速完成 ${System.currentTimeMillis() - t0}ms，到达${results.size}路" +
                    (accepted?.let { "，采信 $it" } ?: "，未提前印证")
            )
            // 没提前印证时走原兜底：新版须官方确认或≥2路镜像一致才采信
            val newer = results.filter { isNewer(it.first, current) }
            val latest = accepted
                ?: newer.groupBy { it.first }.entries
                    .filter { (_, rs) -> rs.any { it.second } || rs.size >= 2 }
                    .maxByOrNull { segments(it.key).joinToString(".") { seg -> seg.toString().padStart(6, '0') } }
                    ?.key
                ?: if (newer.size >= 2) newer.groupBy { it.first }.entries
                    .minByOrNull { segments(it.key).joinToString(".") { seg -> seg.toString().padStart(6, '0') } }?.key
                else results.filter { !isNewer(it.first, current) }
                    .maxByOrNull { segments(it.first).joinToString(".") { seg -> seg.toString().padStart(6, '0') } }?.first
            when {
                latest != null && !(newer.isNotEmpty() && !isNewer(latest, current)) ->
                    onLatest(latest)
                newer.isNotEmpty() -> onFail("疑似有新版但没印证，稍后再试", CheckFailKind.PARSE)
                saw404 && !sawHttp && !sawParse ->
                    onFail("仓库还没有发布版本，暂时查不到更新", CheckFailKind.NO_RELEASE)
                sawParse -> onFail("发布信息解析不了，稍后再试", CheckFailKind.PARSE)
                sawHttp -> onFail("检查更新失败：服务器返回异常，稍后再试", CheckFailKind.HTTP)
                else -> onFail("检查更新失败：网络不通或超时，稍后再试", CheckFailKind.NETWORK)
            }
        } finally {
            // 提前印证即停：在途连接断开、线程池关停，不等慢路拖尾
            synchronized(activeConns) { activeConns.toList() }
                .forEach { runCatching { it.disconnect() } }
            executor.shutdownNow()
            running.set(false)
        }
    }

    /** 下载渠道分层（2026-12-29 老大定版：国内镜像优先、国外兜底）：
     *  第一层国内向加速镜像，第二层国外镜像+官方直连。
     *  已确认死的 ghfast/imciel/hub.gitmirror 已清掉，不再白等超时。 */
    fun apkUrlTiers(tag: String): Pair<List<String>, List<String>> {
        if (!tag.trim().matches(Regex("^v?\\d{1,3}(\\.\\d{1,3}){1,3}$")))
            return emptyList<String>() to emptyList()
        val ver = tag.trim().removePrefix("v").removePrefix("V")
        val gh = "$REPO_URL/releases/download/v$ver/jibo-a-v$ver.apk"
        val domestic = listOf(
            "https://gh-proxy.com/$gh", "https://fastgit.cc/$gh", "https://tvv.tw/$gh")
        val foreign = listOf(
            "https://github.ednovas.xyz/$gh", "https://xsadwsd.kdns.fr/$gh", gh)
        return domestic to foreign
    }

    fun apkUrls(tag: String): List<String> {
        val (d, f) = apkUrlTiers(tag); return d + f
    }

    fun downloadedApk(ctx: Context, tag: String): File {
        val ver = tag.trim().removePrefix("v").removePrefix("V").replace(Regex("[^0-9.]"), "")
        return File(File(ctx.cacheDir, "updates"), "jibo-a-v$ver.apk")
    }

    fun isDownloading(): Boolean = downloading.get()

    // ---- 渠道健康度落盘记忆：host|连续失败|测速EMA(KB/s)|最近成功时刻 ----
    // 上次快的下次先试，死渠道降权排后；已确认死的渠道条目读时直接清掉。
    private const val KEY_HEALTH = "channel_health"
    private val DEAD_HOSTS = listOf("ghfast.top", "ghproxy.imciel.com", "hub.gitmirror.com")
    private fun channelHost(url: String): String =
        runCatching { java.net.URI(url).host ?: url }.getOrDefault(url)

    private fun loadHealth(ctx: Context): MutableMap<String, Triple<Int, Double, Long>> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_HEALTH, "") ?: ""
        val map = mutableMapOf<String, Triple<Int, Double, Long>>()
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            if (p.size == 4 && p[0] !in DEAD_HOSTS) map[p[0]] = Triple(
                p[1].toIntOrNull() ?: 0, p[2].toDoubleOrNull() ?: 0.0,
                p[3].toLongOrNull() ?: 0L)
        }
        return map
    }

    @Synchronized
    private fun recordChannel(ctx: Context, url: String, ok: Boolean, speedKBs: Double = 0.0) {
        runCatching {
            val map = loadHealth(ctx); val host = channelHost(url)
            val old = map[host] ?: Triple(0, 0.0, 0L)
            map[host] = if (ok) Triple(0,
                if (speedKBs > 0) (if (old.second > 0) old.second * 0.6 + speedKBs * 0.4
                else speedKBs) else old.second,
                System.currentTimeMillis())
            else Triple((old.first + 1).coerceAtMost(20), old.second, old.third)
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(
                KEY_HEALTH,
                map.entries.joinToString("\n") {
                    "${it.key}|${it.value.first}|${it.value.second}|${it.value.third}"
                }).apply()
        }
    }

    /** 层内排序：健康分高的先试（历史快靠前、连续失败降权），探路实测再二次排序。 */
    private fun sortByHealth(ctx: Context, urls: List<String>): List<String> {
        val h = loadHealth(ctx)
        return urls.sortedByDescending { u ->
            val e = h[channelHost(u)]
            PureUpdate.channelScore(e?.first ?: 0, e?.second ?: 0.0)
        }
    }

    /** 分片下载状态：片位图跨层保留、落盘续传，切层/取消/进程被杀都不丢已下片。 */
    private class SegState(val total: Long, val ranges: List<Pair<Long, Long>>) {
        val done = BooleanArray(ranges.size)
        val claimed = BooleanArray(ranges.size)
        val downloaded = java.util.concurrent.atomic.AtomicLong(0)
        /** 原子抢一片未下未抢的片，抢不到返回 -1；同一片绝不被两个工人重复下。 */
        @Synchronized fun claim(): Int {
            for (i in ranges.indices) if (!done[i] && !claimed[i]) {
                claimed[i] = true; return i
            }
            return -1
        }
        @Synchronized fun release(idx: Int) { claimed[idx] = false }
        @Synchronized fun markDone(idx: Int): Long {
            claimed[idx] = false
            if (!done[idx]) {
                done[idx] = true
                downloaded.addAndGet(ranges[idx].second - ranges[idx].first + 1)
            }
            return downloaded.get()
        }
        @Synchronized fun allDone(): Boolean = done.all { it }
        @Synchronized fun bitmap(): String =
            done.joinToString("") { if (it) "1" else "0" }
    }

    /**
     * 后台线程全速下载，onProgress(百分比, MB/s瞬时滑动平均)；
     * 成功返回校验通过的包。国内镜像层分片并行优先，整层均速
     * <400KB/s 或失败切国外层+官方直连（已下片保留只补缺片），
     * 分片全不成回落单路串行 Range 续传兜底。
     */
    fun downloadApk(ctx: Context, tag: String, onProgress: (Int, Double) -> Unit): File? {
        if (!downloading.compareAndSet(false, true)) return null
        cancelRequested.set(false); lastFailureNote = ""
        try {
            val dest = downloadedApk(ctx, tag)
            dest.parentFile?.mkdirs()
            // 清 updates 目录里别的版本残包，只留当前 tag 的 dest/.part/.seg 续传件
            dest.parentFile?.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("jibo-a-v") &&
                    !f.name.startsWith(dest.name)) f.delete()
            }
            if (dest.isFile && dest.length() > 1_000_000 && isValidApk(ctx, dest, tag)) {
                // 整包已在手：续传残件一并清掉不常驻占存储
                File(dest.parentFile, dest.name + ".part").delete()
                File(dest.parentFile, dest.name + ".seg").delete()
                File(dest.parentFile, dest.name + ".seg.meta").delete()
                return dest
            }
            if (dest.isFile) dest.delete()
            // 存储预检：剩余空间连 60MB 包都放不下就明说，不白跑各层
            val usable = runCatching { dest.parentFile?.usableSpace ?: Long.MAX_VALUE }
                .getOrDefault(Long.MAX_VALUE)
            if (usable in 1 until 70L * 1024 * 1024) {
                lastFailureNote = "存储空间不足，先清出空间再更新"
                DiagLog.log("更新", lastFailureNote)
                return null
            }
            val seg = segmentedDownload(ctx, tag, dest, onProgress)
            if (seg != null) return seg
            if (cancelRequested.get()) {
                if (lastFailureNote.isEmpty())
                    lastFailureNote = "已取消下载，下次从已下部分续传"
                DiagLog.log("更新", lastFailureNote)
                return null
            }
            // 分片已下了一部分但各层都没补齐：保留片位图点重试续传，
            // 不回落串行把已下字节全浪费掉重下整包
            val segFile = File(dest.parentFile, dest.name + ".seg")
            if (segFile.isFile && segFile.length() > 0 &&
                File(dest.parentFile, dest.name + ".seg.meta").isFile) {
                if (lastFailureNote.isEmpty())
                    lastFailureNote = "下载未完成，已下部分保留，点重试续传"
                DiagLog.log("更新", lastFailureNote)
                return null
            }
            return serialDownload(ctx, tag, dest, onProgress)
        } finally {
            downloading.set(false)
        }
    }

    /**
     * 分层分片并行：国内镜像层先下（8 工人抢 1MB 片拼同一文件），
     * 整层均速 <400KB/s 或整层失败切国外层+官方直连补缺片。
     * 探路并行验 Range 与总长、按实测延迟排序；总长取多数一致者，
     * 异长渠道剔除防拼不同构建。每片核 Content-Range 起止总长全对
     * 才收，拼完校验包名/版本/签名/CRC 才 rename 成正式包。
     * 任一环节不成返回 null 由调用方决定续传保留或串行兜底。
     */
    private fun segmentedDownload(
        ctx: Context, tag: String, dest: File, onProgress: (Int, Double) -> Unit
    ): File? {
        val (domestic, foreign) = apkUrlTiers(tag)
        if (domestic.isEmpty() && foreign.isEmpty()) return null
        val segFile = File(dest.parentFile, dest.name + ".seg")
        val metaFile = File(dest.parentFile, dest.name + ".seg.meta")
        var state: SegState? = null
        var raf: java.io.RandomAccessFile? = null
        val meter = PureUpdate.SpeedMeter()
        var maxPctShown = 0
        fun reportProgress() {
            val st = state ?: return
            val doneBytes = st.downloaded.get()
            val pct = maxOf(maxPctShown,
                (doneBytes * 100 / st.total).toInt().coerceAtMost(99))
            maxPctShown = pct
            onProgress(pct, meter.add(System.currentTimeMillis(), doneBytes))
        }
        fun persistMeta() {
            val st = state ?: return
            runCatching { metaFile.writeText("${st.total}\n${st.bitmap()}") }
        }
        try {
            val layers = listOf(
                Triple(sortByHealth(ctx, domestic), "国内镜像", true),
                Triple(sortByHealth(ctx, foreign), "国外兜底", false)
            )
            for ((urls, layerName, enforceMinSpeed) in layers) {
                if (cancelRequested.get()) return null
                if (state?.allDone() == true) break
                if (urls.isEmpty()) continue
                // 并行探路：Range 0-0 验 206 与总长、记延迟，慢渠道不串行拖起步
                val probeResults = java.util.Collections.synchronizedList(
                    mutableListOf<Triple<String, Long, Long>>()) // url,总长,延迟ms
                val probeThreads = urls.map { url -> Thread {
                    var c: HttpURLConnection? = null
                    val p0 = System.currentTimeMillis()
                    try {
                        val conn = URL(url).openConnection() as HttpURLConnection
                        c = conn; activeDownloadConns.add(conn)
                        conn.connectTimeout = 5_000; conn.readTimeout = 8_000
                        conn.instanceFollowRedirects = true
                        conn.setRequestProperty("User-Agent", "JiboA-Update")
                        conn.setRequestProperty("Range", "bytes=0-0")
                        if (conn.responseCode == 206) {
                            val total = conn.getHeaderField("Content-Range")
                                ?.substringAfter('/')?.trim()?.toLongOrNull()
                            if (total != null && total in 1_000_001..MAX_APK_BYTES) {
                                probeResults.add(
                                    Triple(url, total, System.currentTimeMillis() - p0))
                                recordChannel(ctx, url, ok = true)
                            } else recordChannel(ctx, url, ok = false)
                        } else recordChannel(ctx, url, ok = false)
                    } catch (_: Exception) {
                        if (!cancelRequested.get()) recordChannel(ctx, url, ok = false)
                    } finally {
                        c?.let { activeDownloadConns.remove(it) }
                        runCatching { c?.disconnect() }
                    }
                }.apply { isDaemon = true; start() } }
                val probeDeadline = System.currentTimeMillis() + 12_000
                while (probeThreads.any { it.isAlive } &&
                    System.currentTimeMillis() < probeDeadline && !cancelRequested.get())
                    probeThreads.firstOrNull { it.isAlive }?.join(200)
                if (cancelRequested.get()) {
                    synchronized(activeDownloadConns) { activeDownloadConns.toList() }
                        .forEach { runCatching { it.disconnect() } }
                    return null
                }
                // 总长取多数一致者（已有状态时以状态总长为准），异长渠道剔除
                val total = state?.total ?: probeResults.groupBy { it.second }
                    .maxByOrNull { it.value.size }?.key
                if (total == null) {
                    DiagLog.log("更新", "更新下载${layerName}层探路全灭，切下一层")
                    continue
                }
                // 层内按探路实测延迟排序，快渠道先被工人轮到
                val goodUrls = probeResults.filter { it.second == total }
                    .sortedBy { it.third }.map { it.first }.distinct()
                if (goodUrls.isEmpty()) {
                    DiagLog.log("更新", "更新下载${layerName}层无同长渠道，切下一层")
                    continue
                }
                if (state == null) {
                    val ranges = PureUpdate.segmentRanges(total, 1024L * 1024)
                    val st = SegState(total, ranges)
                    // 续传恢复：seg 文件长与 meta 总长/片数全对才认位图，
                    // 对不上（附件被换/残件损坏）删掉从零下，不拼坏包
                    val meta = runCatching { metaFile.readText().lines() }.getOrNull()
                    val savedTotal = meta?.getOrNull(0)?.trim()?.toLongOrNull()
                    val savedBitmap = meta?.getOrNull(1)?.trim().orEmpty()
                    if (segFile.isFile && segFile.length() == total &&
                        savedTotal == total && savedBitmap.length == ranges.size &&
                        savedBitmap.all { it == '0' || it == '1' }) {
                        savedBitmap.forEachIndexed { i, ch ->
                            if (ch == '1') st.markDone(i)
                        }
                        if (st.downloaded.get() > 0) DiagLog.log("更新",
                            "更新下载分片续传：已下 ${st.downloaded.get()}/$total 字节，只补缺片")
                    } else {
                        segFile.delete(); metaFile.delete()
                    }
                    state = st
                    raf = java.io.RandomAccessFile(segFile, "rw")
                    if (segFile.length() != total) raf.setLength(total)
                    persistMeta()
                    reportProgress()
                }
                val st = state!!
                if (st.allDone()) break
                DiagLog.log("更新", "更新下载${layerName}层分片并行起步：" +
                    "${goodUrls.size}路渠道，总长${total}字节，已下${st.downloaded.get()}，8工人抢1MB片")
                val layerConns = java.util.Collections.synchronizedSet(
                    mutableSetOf<HttpURLConnection>())
                val badUrls = java.util.Collections.synchronizedSet(mutableSetOf<String>())
                val channelBytes = java.util.concurrent.ConcurrentHashMap<String,
                    java.util.concurrent.atomic.AtomicLong>()
                val layerStartBytes = st.downloaded.get()
                val layerT0 = System.currentTimeMillis()
                val layerDeadline = layerT0 + 240_000L
                val abortLayer = java.util.concurrent.atomic.AtomicBoolean(false)
                val workers = (0 until 8).map { w -> Thread {
                    while (!cancelRequested.get() && !abortLayer.get() &&
                        System.currentTimeMillis() < layerDeadline) {
                        val idx = st.claim(); if (idx < 0) break
                        val (start, end) = st.ranges[idx]
                        val len = (end - start + 1).toInt()
                        var ok = false
                        val order = goodUrls.indices
                            .map { (w + idx + it) % goodUrls.size }
                            .sortedBy { if (goodUrls[it] in badUrls) 1 else 0 }
                        for (attemptIdx in order) {
                            if (cancelRequested.get() || abortLayer.get()) break
                            val url = goodUrls[attemptIdx]
                            var c: HttpURLConnection? = null
                            try {
                                val conn = URL(url).openConnection() as HttpURLConnection
                                c = conn
                                activeDownloadConns.add(conn); layerConns.add(conn)
                                conn.connectTimeout = 8_000; conn.readTimeout = 20_000
                                conn.instanceFollowRedirects = true
                                conn.setRequestProperty("User-Agent", "JiboA-Update")
                                conn.setRequestProperty("Range", "bytes=$start-$end")
                                if (conn.responseCode != 206)
                                    throw java.io.IOException("http")
                                val cr = conn.getHeaderField("Content-Range")?.let {
                                    Regex("bytes (\\d+)-(\\d+)/(\\d+)").find(it)
                                }
                                // 起止总长全对才收：异长构建的片拼进来
                                // 只会被最后 CRC 打回，白下整包
                                if (cr == null ||
                                    cr.groupValues[1].toLong() != start ||
                                    cr.groupValues[2].toLong() != end ||
                                    cr.groupValues[3].toLong() != total)
                                    throw java.io.IOException("range")
                                val data = ByteArray(len); var got = 0
                                conn.inputStream.use { input ->
                                    while (got < len) {
                                        if (cancelRequested.get() || abortLayer.get())
                                            throw java.io.IOException("abort")
                                        val n = input.read(data, got, len - got)
                                        if (n < 0) break; got += n
                                    }
                                }
                                if (got != len) throw java.io.IOException("short")
                                val rafLocal = raf!!; synchronized(rafLocal) { rafLocal.seek(start); rafLocal.write(data) }
                                channelBytes.getOrPut(url) {
                                    java.util.concurrent.atomic.AtomicLong(0)
                                }.addAndGet(len.toLong())
                                ok = true; break
                            } catch (_: Exception) {
                            } finally {
                                c?.let {
                                    activeDownloadConns.remove(it); layerConns.remove(it)
                                }
                                runCatching { c?.disconnect() }
                            }
                            if (ok) badUrls.remove(url)
                            else if (!cancelRequested.get() && !abortLayer.get())
                                badUrls.add(url)
                        }
                        if (ok) {
                            st.markDone(idx); persistMeta(); reportProgress()
                        } else {
                            st.release(idx)
                            // 本层渠道全试过还拿不到这片：本层到头，切下一层补
                            if (!cancelRequested.get()) abortLayer.set(true)
                            break
                        }
                    }
                }.apply { isDaemon = true; start() } }
                // 监控：真取消/慢层切层都断连打断卡 read，不等读超时
                while (workers.any { it.isAlive }) {
                    workers.firstOrNull { it.isAlive }?.join(250)
                    if (cancelRequested.get()) {
                        synchronized(layerConns) { layerConns.toList() }
                            .forEach { runCatching { it.disconnect() } }
                        break
                    }
                    if (enforceMinSpeed && !abortLayer.get() &&
                        PureUpdate.shouldSwitchLayer(
                            System.currentTimeMillis() - layerT0,
                            st.downloaded.get() - layerStartBytes,
                            total - st.downloaded.get())) {
                        DiagLog.log("更新", "更新下载${layerName}层均速低于400KB/s" +
                            "（已下${st.downloaded.get()}/$total），切国外兜底层补缺片")
                        abortLayer.set(true)
                        synchronized(layerConns) { layerConns.toList() }
                            .forEach { runCatching { it.disconnect() } }
                    }
                    if (System.currentTimeMillis() > layerDeadline + 25_000) break
                }
                // 渠道健康落盘：本层真供过字节的按实测速度记功，
                // 一片没供上又在坏名单的记失败降权
                val layerSec = (System.currentTimeMillis() - layerT0) / 1000.0
                goodUrls.forEach { url ->
                    val bytes = channelBytes[url]?.get() ?: 0L
                    when {
                        bytes > 0 && layerSec > 0.5 ->
                            recordChannel(ctx, url, ok = true,
                                speedKBs = bytes / 1024.0 / layerSec)
                        url in badUrls && !cancelRequested.get() ->
                            recordChannel(ctx, url, ok = false)
                    }
                }
                if (cancelRequested.get()) {
                    persistMeta()
                    lastFailureNote = "已取消下载，下次从已下部分续传"
                    return null
                }
                if (!st.allDone()) DiagLog.log("更新",
                    "更新下载${layerName}层未下满（${st.downloaded.get()}/$total），已下片保留切下一层")
            }
            val st = state ?: return null
            if (!st.allDone() || st.downloaded.get() != st.total) return null
            raf?.let { synchronized(it) { runCatching { it.close() } } }; raf = null
            if (!isValidApk(ctx, segFile, tag)) {
                // 拼包校验不过（包名/版本/签名/CRC）：删分片件不弹安装，
                // 回落串行整包重下再验，不拿坏包冒充下好
                segFile.delete(); metaFile.delete()
                lastFailureNote = "下载包校验不过（包名/版本/签名），已拦下，点重试重新下载"
                DiagLog.log("更新", "更新下载分片拼包校验不过，已删回落串行重下")
                return null
            }
            if (dest.exists()) dest.delete()
            val moved = segFile.renameTo(dest) || runCatching {
                segFile.inputStream().use { input ->
                    java.io.FileOutputStream(dest).use { input.copyTo(it) }
                }
                segFile.delete(); dest.isFile && isValidApk(ctx, dest, tag)
            }.getOrDefault(false)
            if (!moved) return null
            metaFile.delete()
            File(dest.parentFile, dest.name + ".part").delete()
            onProgress(100, 0.0)
            DiagLog.log("更新", "更新下载分片并行完成并校验通过 $tag")
            return dest
        } catch (e: Exception) {
            DiagLog.log("更新", "更新下载分片异常 ${e.javaClass.simpleName}")
            if (cancelRequested.get())
                lastFailureNote = "已取消下载，下次从已下部分续传"
            return null
        } finally {
            raf?.let { synchronized(it) { runCatching { it.close() } } }
        }
    }

    /** 单路串行兜底（分片探路全灭时）：国内层在前、国外层+官方在后，
     *  层内按健康度排序；.part Range 续传，慢路看门狗 400KB/s 换路，
     *  最后一路再慢也下到底。 */
    private fun serialDownload(
        ctx: Context, tag: String, dest: File, onProgress: (Int, Double) -> Unit
    ): File? {
        val (domestic, foreign) = apkUrlTiers(tag)
        val urls = sortByHealth(ctx, domestic) + sortByHealth(ctx, foreign)
        var expectedTotal = -1L
        var maxPctShown = 0
        val meter = PureUpdate.SpeedMeter()
        for ((laneIdx, url) in urls.withIndex()) {
            if (cancelRequested.get()) {
                lastFailureNote = "已取消下载，下次从已下部分续传"
                DiagLog.log("更新", lastFailureNote)
                return null
            }
            val tmp = File(dest.parentFile, dest.name + ".part")
            var conn: HttpURLConnection? = null
            try {
                var have = if (tmp.isFile) tmp.length() else 0L
                if (have > MAX_APK_BYTES) { tmp.delete(); have = 0 }
                conn = URL(url).openConnection() as HttpURLConnection
                activeDownloadConns.add(conn)
                conn.connectTimeout = 8000; conn.readTimeout = 12000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "JiboA-Update")
                if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
                val code = conn.responseCode
                if (code !in 200..299) {
                    DiagLog.log("更新", "下载一路失败 HTTP $code")
                    recordChannel(ctx, url, ok = false)
                    continue
                }
                // 206 必须核 Content-Range 起点 == 已下偏移，
                // 起点对不上续拼必坏包：删 .part 本路重下
                if (code == 206 && have > 0) {
                    val range = conn.getHeaderField("Content-Range") ?: ""
                    val start = Regex("bytes\\s+(\\d+)-").find(range)
                        ?.groupValues?.get(1)?.toLongOrNull()
                    if (start != have) {
                        DiagLog.log("更新", "一路 Content-Range 起点 $start != 已下 $have，不续拼")
                        tmp.delete(); continue
                    }
                }
                val append = code == 206 && have > 0
                if (!append) have = 0
                val clen = conn.contentLengthLong
                val total = if (clen > 0) have + clen else -1L
                if (total > MAX_APK_BYTES) { tmp.delete(); continue }
                // 各路总大小须一致：镜像给的总量与先前对不上，
                // 说明不是同一份包，.part 不能续拼，删掉本路重下
                if (total > 0 && expectedTotal > 0 && total != expectedTotal) {
                    DiagLog.log("更新", "一路总大小 $total 与先前 $expectedTotal 不一致，不续拼")
                    tmp.delete(); continue
                }
                if (total > 0) expectedTotal = total
                val t0 = System.currentTimeMillis(); var done = have; var lastPct = -1
                var lastByteAt = t0
                conn.inputStream.use { input ->
                    java.io.FileOutputStream(tmp, append).use { out ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            if (cancelRequested.get())
                                throw IllegalStateException("用户取消")
                            val n = input.read(buf); if (n < 0) break
                            if (done + n > MAX_APK_BYTES)
                                throw IllegalStateException("包超限")
                            out.write(buf, 0, n); done += n
                            val nowMs = System.currentTimeMillis()
                            // 慢路看门狗：宽限后均速 <400KB/s 且还要下很久，
                            // 断路换下一家，.part 保留 Range 续传；最后一路不换
                            if (PureUpdate.shouldAbortLane(
                                    nowMs - t0, done - have,
                                    if (total > 0) total - done else -1,
                                    nowMs - lastByteAt,
                                    isLastLane = laneIdx == urls.lastIndex
                                )
                            ) throw IllegalStateException("慢路换路")
                            lastByteAt = nowMs
                            if (total > 0) {
                                val pct = maxOf(maxPctShown,
                                    (done * 100 / total).toInt().coerceAtMost(99))
                                if (pct != lastPct) {
                                    lastPct = pct; maxPctShown = pct
                                    onProgress(pct, meter.add(nowMs, done))
                                }
                            }
                        }
                    }
                }
                val laneSec = (System.currentTimeMillis() - t0) / 1000.0
                if (tmp.length() > 1_000_000 && isValidApk(ctx, tmp, tag)) {
                    if (laneSec > 0.5) recordChannel(ctx, url, ok = true,
                        speedKBs = (tmp.length() - have) / 1024.0 / laneSec)
                    if (dest.exists()) dest.delete()
                    val moved = tmp.renameTo(dest) || runCatching {
                        tmp.inputStream().use { input ->
                            java.io.FileOutputStream(dest).use { input.copyTo(it) }
                        }
                        tmp.delete(); dest.isFile && isValidApk(ctx, dest, tag)
                    }.getOrDefault(false)
                    if (moved) {
                        File(dest.parentFile, dest.name + ".seg").delete()
                        File(dest.parentFile, dest.name + ".seg.meta").delete()
                        onProgress(100, 0.0)
                        DiagLog.log("更新", "下载完成并校验通过 $tag")
                        return dest
                    }
                } else if (total > 0 && tmp.length() < total) {
                    DiagLog.log("更新", "一路未下完（${tmp.length()}/$total），保留续传换下一路")
                } else {
                    lastFailureNote = "下载包校验不过（包名/版本/签名），已拦下，点重试重新下载"
                    DiagLog.log("更新", "下载一路校验不过，删包换下一路重下")
                    tmp.delete()
                }
            } catch (e: Exception) {
                DiagLog.log("更新", "下载一路失败 ${e.javaClass.simpleName} ${e.message ?: ""}")
                val msg = e.message ?: ""
                when {
                    cancelRequested.get() ->
                        lastFailureNote = "已取消下载，下次从已下部分续传"
                    msg.contains("No space", true) || msg.contains("ENOSPC", true) -> {
                        lastFailureNote = "存储空间不足，先清出空间再更新"
                        return null // 空间不够换哪路都一样，不白跑
                    }
                    msg == "慢路换路" -> recordChannel(ctx, url, ok = false)
                }
            } finally {
                conn?.let { activeDownloadConns.remove(it) }
                runCatching { conn?.disconnect() }
            }
        }
        if (lastFailureNote.isEmpty()) lastFailureNote = "下载失败，检查网络后重试"
        return null
    }

    /** 校验：包名一致、versionCode 大于已装、签名证书一致、zip CRC 可读。 */
    fun isValidApk(ctx: Context, file: File, tag: String): Boolean {
        return runCatching {
            val pm = ctx.packageManager
            val flags = if (Build.VERSION.SDK_INT >= 28)
                PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
            val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
            if (archive.packageName != ctx.packageName) return false
            val installed = pm.getPackageInfo(ctx.packageName, flags)
            val newCode = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode
                else @Suppress("DEPRECATION") archive.versionCode.toLong()
            val oldCode = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode
                else @Suppress("DEPRECATION") installed.versionCode.toLong()
            if (newCode <= oldCode) return false
            if (!isNewer(archive.versionName ?: "0", installed.versionName ?: "0")) return false
            fun certs(info: android.content.pm.PackageInfo): Set<String> {
                val sigs = if (Build.VERSION.SDK_INT >= 28)
                    info.signingInfo?.apkContentsSigners?.toList() ?: emptyList()
                else @Suppress("DEPRECATION") info.signatures?.toList() ?: emptyList()
                return sigs.map {
                    MessageDigest.getInstance("SHA-256").digest(it.toByteArray())
                        .joinToString("") { b -> "%02x".format(b) }
                }.toSet()
            }
            val newCerts = certs(archive); val oldCerts = certs(installed)
            if (newCerts.isEmpty() || newCerts != oldCerts) return false
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    // 流式读验 CRC，不整条目进内存（大 .so 条目防 OOM）
                    if (!e.isDirectory) zip.getInputStream(e).use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (input.read(buf) >= 0) { /* 读完触发 CRC 校验 */ }
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(ctx: Context): Boolean = runCatching {
        ctx.startActivity(
            Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)

    enum class InstallResult { OPENED, NO_PERMISSION, INVALID_PACKAGE, FAILED }

    /** 弹系统安装器，用户点确认才装。 */
    fun installApk(ctx: Context, file: File, tag: String): InstallResult {
        if (!file.isFile || !isValidApk(ctx, file, tag)) return InstallResult.INVALID_PACKAGE
        if (!canInstall(ctx)) return InstallResult.NO_PERMISSION
        return runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            InstallResult.OPENED
        }.getOrDefault(InstallResult.FAILED)
    }
}
