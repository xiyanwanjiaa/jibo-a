package com.haodaer.cinema.a

import android.content.Context
import android.net.Uri
import android.content.ContentValues
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

enum class DownloadState { QUEUED, RUNNING, PAUSED, FAILED, DONE }

class DownloadTask(val drama: Drama, val episode: Episode) {
    val key: String = "${drama.id}-${episode.index}"
    @Volatile var state: DownloadState = DownloadState.QUEUED
    @Volatile var doneBytes: Long = 0
    @Volatile var totalBytes: Long = -1
    @Volatile var speedBps: Long = 0
    @Volatile var error: String = ""
    @Volatile var note: String = ""
    @Volatile var gen: Int = 0
    val percent: Int get() = if (totalBytes > 0) (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100) else -1
}

/**
 * 下载队列：独立作用域后台跑，切页面不中断；顺序下载，
 * 暂停保留 .part、继续断点续传，失败可重试，已下载防重复。
 * 落点：用户选的 SAF 目录（TF 卡等）或默认本机应用目录，未选明说。
 */
class DownloadManager(
    private val context: Context,
    private val api: AnimeApi,
    private val store: Store
) {
    val tasks = mutableStateListOf<DownloadTask>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    private class DownloadStream(val stream: InputStream, val startByte: Long, val totalBytes: Long)

    /** 直链断点续传打开（TVBox 线路明文流，无解密链）：带 Range
     * 从 startByte 续；服务器不认 Range（回 200）时明说从头来
     * （startByte 回 0），调用方截断重写，不拼错位数据。 */
    private fun openStreamFrom(info: PlayInfo, startByte: Long): DownloadStream {
        val req = Request.Builder().url(info.url)
            .header("User-Agent", "JiboA/0.1.3 (Android)")
            .apply { if (startByte > 0) header("Range", "bytes=$startByte-") }
            .build()
        val resp = http.newCall(req).execute()
        val body = resp.body ?: run { resp.close(); throw IllegalStateException("下载无数据") }
        if (!resp.isSuccessful) {
            resp.close(); throw IllegalStateException("下载 HTTP ${resp.code}")
        }
        val resumed = startByte > 0 && resp.code == 206
        val actualStart = if (resumed) startByte else 0L
        val total = when {
            resp.header("Content-Range")?.substringAfter('/')?.toLongOrNull() != null ->
                resp.header("Content-Range")!!.substringAfter('/').toLong()
            body.contentLength() > 0 -> body.contentLength() + actualStart
            else -> -1L
        }
        val raw = body.byteStream()
        val stream = object : InputStream() {
            override fun read(): Int = raw.read()
            override fun read(buf: ByteArray, off: Int, len: Int): Int = raw.read(buf, off, len)
            override fun close() { try { raw.close() } catch (_: Exception) {}; resp.close() }
        }
        return DownloadStream(stream, actualStart, total)
    }
    private val jobs = mutableMapOf<String, Job>()

    fun downloadedKeys(): Set<String> =
        store.downloads().filter { it.episodeIndex > 0 }.map { "${it.dramaId}-${it.episodeIndex}" }.toSet()

    fun isDownloaded(dramaId: String, episodeIndex: Int): Boolean =
        downloadedKeys().contains("$dramaId-$episodeIndex")

    /** 入队，返回说明（已下载/已在队列的明说跳过）。 */
    fun enqueue(drama: Drama, episodes: List<Episode>): String {
        val done = downloadedKeys()
        var added = 0; var skippedDone = 0; var skippedQueued = 0
        for (ep in episodes) {
            val key = "${drama.id}-${ep.index}"
            when {
                key in done -> skippedDone++
                tasks.any { it.key == key && it.state != DownloadState.DONE } -> skippedQueued++
                else -> {
                    tasks.removeAll { it.key == key }
                    tasks.add(DownloadTask(drama, ep)); added++
                }
            }
        }
        kick()
        return buildString {
            if (added > 0) append("已加入下载队列 $added 集")
            if (skippedDone > 0) append(if (isEmpty()) "已下载过 $skippedDone 集，不重复下" else "，已下载跳过 $skippedDone 集")
            if (skippedQueued > 0) append(if (isEmpty()) "已在队列 $skippedQueued 集" else "，已在队列跳过 $skippedQueued 集")
            if (isEmpty()) append("没有可下载的集")
        }
    }

    fun pause(task: DownloadTask) {
        if (task.state == DownloadState.RUNNING) {
            task.gen++; task.state = DownloadState.PAUSED
            task.speedBps = 0
            jobs.remove(task.key)?.cancel()
            kick()
        } else if (task.state == DownloadState.QUEUED) {
            task.state = DownloadState.PAUSED
        }
    }

    fun resume(task: DownloadTask) {
        if (task.state == DownloadState.PAUSED || task.state == DownloadState.FAILED) {
            task.state = DownloadState.QUEUED; task.error = ""
            kick()
        }
    }

    fun retry(task: DownloadTask) = resume(task)

    fun delete(task: DownloadTask) {
        task.gen++
        jobs.remove(task.key)?.cancel()
        tasks.remove(task)
        scope.launch {
            runCatching { deleteArtifacts(task) }
            store.downloads().firstOrNull {
                it.dramaId == task.drama.id && it.episodeIndex == task.episode.index
            }?.let { store.removeDownload(it) }
        }
        kick()
    }

    /** 真并发：同时跑 store.dlConcurrency 个任务（默认2保守，源限流时
     * 失败可重试；直链 Range 打开无共享可变状态）。 */
    @Synchronized
    private fun kick() {
        val limit = store.dlConcurrency.coerceIn(1, 6)
        while (jobs.values.count { it.isActive } < limit) {
            val next = tasks.firstOrNull {
                it.state == DownloadState.QUEUED && jobs[it.key]?.isActive != true
            } ?: break
            next.state = DownloadState.RUNNING
            jobs[next.key] = scope.launch {
                try {
                    runTask(next)
                } catch (e: CancellationException) {
                    if (next.state == DownloadState.RUNNING) next.state = DownloadState.PAUSED
                } catch (e: Exception) {
                    next.state = DownloadState.FAILED
                    next.error = SourceHosts.mask(e.message).ifEmpty { "下载失败" }
                    next.speedBps = 0
                } finally {
                    synchronized(this@DownloadManager) { jobs.remove(next.key) }
                    kick()
                }
            }
        }
    }

    private suspend fun runTask(task: DownloadTask) {
        task.state = DownloadState.RUNNING
        task.error = ""
        // 默认画质：0自动=可播优先第一档；720/1080 取不超过该档的最高档，
        // 没有则取最低档（源站画质兜底），不编造不存在的档位
        val infos = api.playInfos(task.episode.id)
        val pref = store.dlQuality
        val info = if (pref <= 0) infos.first() else {
            val under = infos.filter { it.quality in 1..pref }
            if (under.isNotEmpty()) {
                val best = under.maxOf { it.quality }
                under.first { it.quality == best }
            } else infos.minByOrNull { if (it.quality > 0) it.quality else Int.MAX_VALUE } ?: infos.first()
        }
        task.note = "画质${if (info.quality > 0) "${info.quality}P" else "源站"} ${info.codec.uppercase()}"
        val fileName = MergePlan.episodeFileName(task.drama.title, task.episode.index)
        val treeUri = store.downloadDirUri
        if (treeUri.isNotEmpty()) {
            downloadToSaf(task, info, Uri.parse(treeUri), fileName)
        } else {
            task.note = "未选下载目录，存本机应用目录"
            downloadToFile(task, info, fileName)
        }
        if (store.dlCacheDanmaku) runCatching { cacheDanmaku(task, info.durationMs) }
            .onFailure { task.note += "；弹幕缓存失败：${SourceHosts.mask(it.message)}" }
        if (store.dlAutoExport) runCatching { exportToMovies(task) }
            .onFailure { task.note += "；自动导出失败：${SourceHosts.mask(it.message)}" }
        task.state = DownloadState.DONE
        task.speedBps = 0
    }

    /** 同时缓存弹幕：全集弹幕落 filesDir/danmaku-cache，离线播放优先读。 */
    private fun cacheDanmaku(task: DownloadTask, durationMs: Long) {
        val dur = if (durationMs > 0) durationMs else 3_600_000L
        val all = mutableListOf<DanmakuItem>()
        var from = 0L
        while (from < dur) {
            val page = api.danmaku(task.drama.id, task.episode.id, from, dur)
            val known = all.map { it.id }.toSet()
            all += page.items.filter { it.id !in known }
            if (page.nextMs <= from) break
            from = page.nextMs
        }
        val dir = File(context.filesDir, "danmaku-cache").apply { mkdirs() }
        val arr = org.json.JSONArray()
        all.sortedBy { it.timeMs }.forEach {
            arr.put(org.json.JSONObject().put("id", it.id).put("text", it.text)
                .put("time", it.timeMs).put("color", it.colorArgb))
        }
        File(dir, "${task.drama.id}-${task.episode.index}.json").writeText(arr.toString())
        task.note += "；弹幕已缓存${all.size}条"
    }

    /** 自动导出到 Movies/剧名/（MediaStore，卸载保留）；删副本开关开则
     * 删原下载文件并把账本路径换成导出件。 */
    private fun exportToMovies(task: DownloadTask) {
        if (Build.VERSION.SDK_INT < 29) throw IllegalStateException("安卓10以下不支持自动导出")
        val entry = store.downloads().firstOrNull {
            it.dramaId == task.drama.id && it.episodeIndex == task.episode.index
        } ?: throw IllegalStateException("没找到下载件")
        val fileName = MergePlan.episodeFileName(task.drama.title, task.episode.index)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/${safeDir(task.drama.title)}")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("建不了导出文件")
        try {
            val input = if (entry.filePath.startsWith("content://"))
                context.contentResolver.openInputStream(Uri.parse(entry.filePath))
            else File(entry.filePath).inputStream()
            input?.use { inp ->
                context.contentResolver.openOutputStream(uri)?.use { out -> inp.copyTo(out) }
                    ?: throw IllegalStateException("导出打不开")
            } ?: throw IllegalStateException("原文件打不开")
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        } catch (e: Exception) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw e
        }
        task.note += "；已导出到 Movies/${safeDir(task.drama.title)}"
        if (store.dlExportDeleteCopy) {
            if (entry.filePath.startsWith("content://")) runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(entry.filePath))
            } else runCatching { File(entry.filePath).delete() }
            store.addDownload(entry.copy(filePath = uri.toString()))
            task.note += "，原副本已删"
        }
    }

    private fun safeDir(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifEmpty { "未命名" }

    private fun downloadToFile(task: DownloadTask, info: PlayInfo, fileName: String) {
        val base = File(context.getExternalFilesDir(null), "downloads")
        val dir = (if (store.dlByDramaDir) File(base, safeDir(task.drama.title)) else base)
            .apply { mkdirs() }
        val target = File(dir, fileName)
        val part = File(dir, "$fileName.part")
        var offset = if (part.exists()) part.length() else 0L
        val opened = openStreamFrom(info, offset)
        if (opened.startByte == 0L && offset > 0) {
            task.note = "服务器不支持续传，本集从头下载"
            part.delete(); offset = 0
        }
        task.totalBytes = opened.totalBytes
        task.doneBytes = offset
        java.io.FileOutputStream(part, offset > 0).use { out ->
            copyWithProgress(task, opened.stream, out, offset, append = false, part = null)
        }
        check(AtomicFile.commit(part, target)) { "落盘失败" }
        store.addDownload(
            DownloadEntry(task.drama.id, task.drama.title, task.episode.index,
                target.absolutePath, target.length(), System.currentTimeMillis())
        )
        task.doneBytes = target.length()
        if (task.totalBytes < 0) task.totalBytes = target.length()
    }

    private fun downloadToSaf(task: DownloadTask, info: PlayInfo, treeUri: Uri, fileName: String) {
        val resolver = context.contentResolver
        var parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        if (store.dlByDramaDir) {
            val subName = safeDir(task.drama.title)
            val existing = findChild(treeUri, parentDocId, subName)
            val subUri = existing ?: DocumentsContract.createDocument(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId),
                DocumentsContract.Document.MIME_TYPE_DIR, subName
            ) ?: throw IllegalStateException("所选目录建不了剧名子目录")
            parentDocId = DocumentsContract.getDocumentId(subUri)
        }
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val partName = "$fileName.part"
        var partUri = findChild(treeUri, parentDocId, partName)
        var offset = partUri?.let { querySize(it) } ?: 0L
        val opened = openStreamFrom(info, offset)
        if (opened.startByte == 0L && offset > 0) {
            task.note = "服务器不支持续传，本集从头下载"
            partUri?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            partUri = null; offset = 0
        }
        if (partUri == null) {
            partUri = DocumentsContract.createDocument(resolver, parentUri, "video/mp4", partName)
                ?: throw IllegalStateException("所选目录建不了文件，去「我的」重选下载目录")
        }
        task.totalBytes = opened.totalBytes
        task.doneBytes = offset
        val mode = if (offset > 0) "wa" else "w"
        val out = resolver.openOutputStream(partUri, mode)
            ?: throw IllegalStateException("所选目录打不开，去「我的」重选下载目录")
        out.use { copyWithProgress(task, opened.stream, it, offset, append = offset > 0, part = null) }
        // 原子改名：.part → 正式名；同名旧文件先删（重下覆盖）
        findChild(treeUri, parentDocId, fileName)?.let {
            runCatching { DocumentsContract.deleteDocument(resolver, it) }
        }
        val finalUri = DocumentsContract.renameDocument(resolver, partUri, fileName)
            ?: throw IllegalStateException("下载文件改名失败，.part 已保留可重试")
        val size = querySize(finalUri)
        store.addDownload(
            DownloadEntry(task.drama.id, task.drama.title, task.episode.index,
                finalUri.toString(), size, System.currentTimeMillis())
        )
        task.doneBytes = size
        if (task.totalBytes < 0) task.totalBytes = size
        task.note = "已存所选目录${store.downloadDirName.takeIf { it.isNotEmpty() }?.let { "「$it」" } ?: ""}"
    }

    /** 拷贝并更新进度/速度；文件续传时用追加流重开。 */
    private fun copyWithProgress(
        task: DownloadTask, input: java.io.InputStream, firstOut: OutputStream,
        offset: Long, append: Boolean, part: File?
    ) {
        var out = firstOut
        if (append && part != null) {
            firstOut.close()
            out = java.io.FileOutputStream(part, true)
        }
        val myGen = task.gen
        var written = offset
        var windowBytes = 0L
        var windowStart = System.currentTimeMillis()
        input.use { stream ->
            out.use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (task.state == DownloadState.PAUSED || task.gen != myGen) throw CancellationException("已暂停")
                    val n = stream.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    written += n; windowBytes += n
                    task.doneBytes = written
                    val now = System.currentTimeMillis()
                    if (now - windowStart >= 1000) {
                        task.speedBps = windowBytes * 1000 / (now - windowStart)
                        windowBytes = 0; windowStart = now
                    }
                }
                output.flush()
            }
        }
        if (task.totalBytes > 0 && written < task.totalBytes) {
            throw IllegalStateException("下载中断（$written/${task.totalBytes} 字节），可继续续传")
        }
    }

    private fun deleteArtifacts(task: DownloadTask) {
        val fileName = MergePlan.episodeFileName(task.drama.title, task.episode.index)
        val dir = File(context.getExternalFilesDir(null), "downloads")
        for (d in listOf(dir, File(dir, safeDir(task.drama.title)))) {
            File(d, fileName).delete(); File(d, "$fileName.part").delete()
        }
        val treeUri = store.downloadDirUri
        if (treeUri.isNotEmpty()) {
            val uri = Uri.parse(treeUri)
            val parentDocId = DocumentsContract.getTreeDocumentId(uri)
            for (name in listOf(fileName, "$fileName.part")) {
                findChild(uri, parentDocId, name)?.let {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) }
                }
            }
        }
        store.downloads().firstOrNull {
            it.dramaId == task.drama.id && it.episodeIndex == task.episode.index
        }?.let { entry ->
            if (entry.filePath.startsWith("content://")) {
                runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(entry.filePath))
                }
            } else runCatching { File(entry.filePath).delete() }
        }
    }

    fun findChild(treeUri: Uri, parentDocId: String, name: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        context.contentResolver.query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == name) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                }
            }
        }
        return null
    }

    fun querySize(uri: Uri): Long {
        context.contentResolver.query(
            uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0)
        }
        return 0L
    }

    fun queryName(uri: Uri): String {
        context.contentResolver.query(
            uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0) ?: ""
        }
        return ""
    }
}
