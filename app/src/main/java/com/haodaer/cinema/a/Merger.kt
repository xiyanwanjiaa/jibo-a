package com.haodaer.cinema.a

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.nio.ByteBuffer

/**
 * 合并同一剧多集为一个文件：同编码参数一致时 MediaMuxer 无损转封装拼接
 * （不重编码）；参数不一致明说哪一集、什么对不上，不硬拼。
 * 原子落盘：先写 .part，成功改名，失败删 .part、已有合集与源集都不动。
 * 结果进下载目录「合并视频」文件夹（SAF 所选目录或本机默认目录）。
 */
object Merger {
    data class Result(val entry: DownloadEntry, val plan: MergePlan.Plan, val durationMs: Long)

    fun merge(
        context: Context, store: Store, manager: DownloadManager,
        title: String, entries: List<DownloadEntry>,
        onProgress: (String) -> Unit
    ): Result {
        val byEpisode = entries.filter { it.episodeIndex > 0 }
            .groupBy { it.episodeIndex }
            .mapValues { it.value.first() } // 重复集只留一份
        val plan = MergePlan.plan(entries.filter { it.episodeIndex > 0 }.map { it.episodeIndex })
        if (!plan.canMerge) {
            throw IllegalStateException("至少下载 2 集才能合并（现在 ${plan.episodes.size} 集）")
        }
        val ordered = plan.episodes.map { byEpisode.getValue(it) }
        onProgress("合并计划：${plan.describe()}")
        val fileName = MergePlan.mergedFileName(title, plan)
        val treeUri = store.downloadDirUri
        return if (treeUri.isNotEmpty()) {
            mergeToSaf(context, store, manager, title, ordered, plan, fileName, Uri.parse(treeUri), onProgress)
        } else {
            mergeToFile(context, store, title, ordered, plan, fileName, onProgress)
        }
    }

    private fun mergeToFile(
        context: Context, store: Store, title: String,
        ordered: List<DownloadEntry>, plan: MergePlan.Plan, fileName: String,
        onProgress: (String) -> Unit
    ): Result {
        val dir = File(context.getExternalFilesDir(null), "downloads/合并视频").apply { mkdirs() }
        val target = File(dir, fileName)
        val part = File(dir, "$fileName.part")
        if (part.exists()) part.delete()
        val durationMs = try {
            remux(context, ordered, part.absolutePath, null, onProgress)
        } catch (e: Exception) {
            part.delete()
            throw e
        }
        check(AtomicFile.commit(part, target)) { "合并落盘失败，已有文件未动" }
        val entry = DownloadEntry(
            ordered.first().dramaId, title, 0, target.absolutePath,
            target.length(), System.currentTimeMillis()
        )
        store.addDownload(entry)
        onProgress("合并完成：${plan.describe()}，时长约 ${durationMs / 60000} 分 ${durationMs / 1000 % 60} 秒")
        return Result(entry, plan, durationMs)
    }

    private fun mergeToSaf(
        context: Context, store: Store, manager: DownloadManager, title: String,
        ordered: List<DownloadEntry>, plan: MergePlan.Plan, fileName: String,
        treeUri: Uri, onProgress: (String) -> Unit
    ): Result {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        // 「合并视频」子文件夹，没有就建
        var folderUri = manager.findChild(treeUri, rootDocId, "合并视频")
        if (folderUri == null) {
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            folderUri = DocumentsContract.createDocument(
                resolver, rootUri, DocumentsContract.Document.MIME_TYPE_DIR, "合并视频"
            ) ?: throw IllegalStateException("所选目录建不了「合并视频」文件夹，去「我的」重选下载目录")
        }
        val folderDocId = DocumentsContract.getDocumentId(folderUri)
        val partName = "$fileName.part"
        manager.findChild(treeUri, folderDocId, partName)?.let {
            runCatching { DocumentsContract.deleteDocument(resolver, it) }
        }
        val partUri = DocumentsContract.createDocument(resolver, folderUri, "video/mp4", partName)
            ?: throw IllegalStateException("所选目录建不了合并文件，去「我的」重选下载目录")
        val durationMs = try {
            val pfd = resolver.openFileDescriptor(partUri, "w")
                ?: throw IllegalStateException("合并文件打不开")
            pfd.use { remux(context, ordered, null, it.fileDescriptor, onProgress) }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, partUri) }
            throw e
        }
        manager.findChild(treeUri, folderDocId, fileName)?.let {
            runCatching { DocumentsContract.deleteDocument(resolver, it) }
        }
        val finalUri = DocumentsContract.renameDocument(resolver, partUri, fileName)
            ?: throw IllegalStateException("合并文件改名失败，.part 已保留")
        val entry = DownloadEntry(
            ordered.first().dramaId, title, 0, finalUri.toString(),
            manager.querySize(finalUri), System.currentTimeMillis()
        )
        store.addDownload(entry)
        onProgress("合并完成：${plan.describe()}，时长约 ${durationMs / 60000} 分 ${durationMs / 1000 % 60} 秒")
        return Result(entry, plan, durationMs)
    }

    /**
     * 逐集转封装拼接。第一集轨道定输出；后续集轨道数/编码/分辨率/采样率
     * 对不上就明说第几集什么不一致（无损拼接前提），不转码硬拼。
     * 返回合并总时长 ms。
     */
    private fun remux(
        context: Context, ordered: List<DownloadEntry>,
        outPath: String?, outFd: java.io.FileDescriptor?,
        onProgress: (String) -> Unit
    ): Long {
        val muxer = if (outFd != null) {
            MediaMuxer(outFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else {
            MediaMuxer(outPath!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }
        var started = false
        try {
            // 第一集定轨道
            val firstFormats = trackFormats(context, ordered.first())
            if (firstFormats.isEmpty()) throw IllegalStateException("第 ${ordered.first().episodeIndex} 集读不到音视频轨")
            val outTracks = firstFormats.map { muxer.addTrack(it) }
            muxer.start(); started = true

            var timeOffsetUs = 0L
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            for ((fileIndex, entry) in ordered.withIndex()) {
                onProgress("合并中：第 ${entry.episodeIndex} 集（${fileIndex + 1}/${ordered.size}）")
                val extractor = MediaExtractor()
                try {
                    setSource(context, extractor, entry.filePath)
                    checkCompatible(entry, firstFormats, extractor)
                    var fileMaxEndUs = 0L
                    for (track in 0 until extractor.trackCount) {
                        extractor.selectTrack(track)
                    }
                    while (true) {
                        val track = extractor.sampleTrackIndex
                        if (track < 0) break
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) { extractor.advance(); continue }
                        val pts = extractor.sampleTime
                        info.set(0, size, pts + timeOffsetUs, extractor.sampleFlags)
                        muxer.writeSampleData(outTracks[track], buffer, info)
                        val end = pts + sampleDurationUs(extractor)
                        if (end > fileMaxEndUs) fileMaxEndUs = end
                        extractor.advance()
                    }
                    if (fileMaxEndUs == 0L) {
                        throw IllegalStateException("第 ${entry.episodeIndex} 集没有可合并的数据")
                    }
                    timeOffsetUs += fileMaxEndUs
                } finally {
                    extractor.release()
                }
            }
            muxer.stop()
            return timeOffsetUs / 1000
        } finally {
            runCatching { if (started) muxer.release() else muxer.release() }
        }
    }

    private fun sampleDurationUs(extractor: MediaExtractor): Long {
        // 无逐样本时长 API 时用 40ms 兜底估尾帧，避免下一集时间戳倒退
        return 40_000L
    }

    private fun setSource(context: Context, extractor: MediaExtractor, path: String) {
        if (path.startsWith("content://")) {
            extractor.setDataSource(context, Uri.parse(path), null)
        } else {
            extractor.setDataSource(path)
        }
    }

    private fun trackFormats(context: Context, entry: DownloadEntry): List<MediaFormat> {
        val extractor = MediaExtractor()
        try {
            setSource(context, extractor, entry.filePath)
            return (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
        } finally {
            extractor.release()
        }
    }

    private fun checkCompatible(entry: DownloadEntry, expected: List<MediaFormat>, extractor: MediaExtractor) {
        if (extractor.trackCount != expected.size) {
            throw IllegalStateException(
                "第 ${entry.episodeIndex} 集轨道数 ${extractor.trackCount} 与第一集 ${expected.size} 不一致，无法无损合并"
            )
        }
        for (track in expected.indices) {
            val want = expected[track]
            val got = extractor.getTrackFormat(track)
            val wantMime = want.getString(MediaFormat.KEY_MIME)
            val gotMime = got.getString(MediaFormat.KEY_MIME)
            if (wantMime != gotMime) {
                throw IllegalStateException(
                    "第 ${entry.episodeIndex} 集编码 $gotMime 与第一集 $wantMime 不一致，无法无损合并"
                )
            }
            for (key in listOf(MediaFormat.KEY_WIDTH, MediaFormat.KEY_HEIGHT, MediaFormat.KEY_SAMPLE_RATE, MediaFormat.KEY_CHANNEL_COUNT)) {
                val w = if (want.containsKey(key)) want.getInteger(key) else -1
                val g = if (got.containsKey(key)) got.getInteger(key) else -1
                if (w != g) {
                    throw IllegalStateException(
                        "第 ${entry.episodeIndex} 集参数 $key=$g 与第一集 $w 不一致，无法无损合并"
                    )
                }
            }
        }
    }
}
